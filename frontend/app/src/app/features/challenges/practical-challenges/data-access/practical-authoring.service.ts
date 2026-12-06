import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { I18nPort, LangCode, SUPPORTED_LANGS } from '../../../../core/i18n';
import {
  SKIP_ERROR_TOAST,
  SKIP_SERVICE_UNAVAILABLE_RETRY,
} from '../../../../core/interceptors/auth.interceptor';
import { generateUuidV4 } from '../../../../core/utils/secure-random-uuid';

import {
  PracticalAuthoringDecision,
  PracticalAuthoringDraftFile,
  PracticalAuthoringOperation,
  PracticalAuthoringProposal,
  PracticalAuthoringStartRequest,
} from './practical-authoring.models';
import { PracticalAuthoringSnapshot } from './practical-authoring-snapshot';
import { WriteHttpError, WriteHttpErrorDetails, toWriteHttpError } from './write-http-error';
import { challengeEndpoint } from './practical-challenges.service';
import { BACKEND_COMPONENT_ROOT } from './language-registry';

/** Header that identifies one professor authoring intent. */
export const PRACTICAL_AUTHORING_IDEMPOTENCY_HEADER = 'Idempotency-Key';

/** LLM authoring request limit enforced by the backend contract. */
export const PRACTICAL_AUTHORING_INSTRUCTION_MAX_CHARS = 4_000;

/**
 * The authoritative layout rules around the rules of the test roots, which depend on the layout of the challenge.
 * @param testRoots the rules that say where the hidden and visible tests go
 * @returns the rules prepended to the professor instruction
 */
function layoutRules(testRoots: readonly string[]): string {
  return [
    'Repository layout rules (authoritative):',
    '- Keep the challenge language and its existing project layout; do not move existing files or change their language-specific roots.',
    '- All new private or hidden test sources belong under the repository root tests/ tree (the tests wrapper).',
    ...testRoots,
    '- For a TypeScript challenge, private or hidden tests go at tests/hidden/<name>.test.ts and public or visible tests at visible/<name>.test.ts.',
    '- Never create a private or hidden test under src/test/ or test/, and never duplicate a tests/ file in the student source tree.',
    '- The grading configuration always goes at tests/grading.yml; never create a root grading.yml or grading.yaml.',
    '- Treat every path already present in the snapshot as existing: use MODIFY (or DELETE) for it, never CREATE. Use CREATE only for a path that does not exist yet, and do not duplicate or rename an existing file.',
    '- Preserve valid public or visible tests and every other language-specific test location; do not move them into the hidden wrapper.',
    '- Keep student or source files in their existing project layout; the Java main source remains under src/main/, but do not apply the Java layout to other languages.',
    '- In the summary, name each file by its basename only; never write directory paths.',
    '- Keep code identifiers, file paths, JSON or schema keys and enum values exactly as the contract defines them; never translate them.',
    '- If the instruction conflicts with these rules, keep files in the valid roots and explain the conflict in the summary.',
    '',
    'Professor instruction:',
  ].join('\n');
}

/**
 * Repository layout rules prepended to every copilot instruction. They follow
 * the challenge language's existing layout: private/hidden tests and the
 * grading configuration stay in the root tests/ wrapper, Java hidden and
 * visible tests have their explicit roots, and valid public/visible tests or
 * other language roots are preserved rather than moved.
 */
export const PRACTICAL_AUTHORING_LAYOUT_RULES = layoutRules([
  '- For a Java challenge, private or hidden tests go at tests/src/test/java/ar/edu/utn/hidden/<Name>Test.java; never at src/test/java/ar/edu/utn/hidden/.',
  '- For a Java challenge, public or visible tests go at src/test/java/ar/edu/utn/visible/<Name>Test.java; never at src/test/java/ar/edu/utn/public/.',
]);

/**
 * Layout rules of a stack challenge, whose backend project lives under components/api/. Its hidden tests are graded
 * per component, so they live under tests/components/api/: at the classic tests/src/ path no component receives them
 * and the publication refuses the template (HIDDEN_TEST_OUTSIDE_COMPONENT).
 */
export const PRACTICAL_AUTHORING_STACK_LAYOUT_RULES = layoutRules([
  '- This is a stack challenge: its backend project lives under components/api/. Private or hidden Java tests go at tests/components/api/src/test/java/ar/edu/utn/hidden/<Name>Test.java; never at tests/src/test/java/ nor under components/api/src/test/.',
  '- Public or visible Java tests go at components/api/src/test/java/ar/edu/utn/visible/<Name>Test.java, and the backend sources stay under components/api/src/main/.',
  '- A hidden test found under tests/src/ is misplaced: to move it, DELETE it at its old path and CREATE it with the same content under tests/components/api/src/test/java/; this is the one allowed relocation.',
]);

/**
 * Rule that asks the copilot for the summary and every human-facing
 * explanation in the active interface language. It names the language instead
 * of guessing from the browser.
 */
const PRACTICAL_AUTHORING_LANGUAGE_RULES: Record<LangCode, string> = {
  es: '- Write the summary and every human-facing explanation in the active interface language: Spanish (es).',
  en: '- Write the summary and every human-facing explanation in the active interface language: English (en).',
  pt: '- Write the summary and every human-facing explanation in the active interface language: Portuguese (pt).',
};

const PRACTICAL_AUTHORING_LANGUAGE_RULE_MAX_LENGTH = Math.max(
  ...SUPPORTED_LANGS.map(lang => PRACTICAL_AUTHORING_LANGUAGE_RULES[lang].length),
);

/**
 * Largest professor instruction that still fits once the language and layout
 * rules are prepended, leaving room for the separating newlines.
 */
export const PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS =
  PRACTICAL_AUTHORING_INSTRUCTION_MAX_CHARS -
  PRACTICAL_AUTHORING_LANGUAGE_RULE_MAX_LENGTH -
  1 -
  Math.max(PRACTICAL_AUTHORING_LAYOUT_RULES.length, PRACTICAL_AUTHORING_STACK_LAYOUT_RULES.length) -
  1;

/**
 * Prepends the language and authoritative layout rules without altering the
 * professor text. The caller must keep the result within the LLM limit; this
 * helper never truncates the original text.
 * @param instruction professor instruction exactly as the page sent it
 * @param lang active interface language, used for the summary and explanations
 * @param draftFiles the frozen editor draft; a stack draft gets the stack layout rules
 * @returns the deterministic instruction sent to the backend
 */
export function withPracticalAuthoringLayoutRules(
  instruction: string,
  lang: LangCode = 'es',
  draftFiles?: readonly PracticalAuthoringDraftFile[],
): string {
  const layout = isStackDraft(draftFiles)
    ? PRACTICAL_AUTHORING_STACK_LAYOUT_RULES
    : PRACTICAL_AUTHORING_LAYOUT_RULES;
  return `${PRACTICAL_AUTHORING_LANGUAGE_RULES[lang]}\n${layout}\n${instruction}`;
}

/**
 * Whether the draft is the one of a stack challenge. It is read from the frozen draft itself, so a retry of the same
 * intent sends the same rules and keeps its idempotency key valid.
 * @param draftFiles the frozen editor draft, absent for the legacy saved-template snapshot
 * @returns true when the backend project lives under components/api/
 */
function isStackDraft(draftFiles?: readonly PracticalAuthoringDraftFile[]): boolean {
  return (draftFiles ?? []).some(
    file =>
      file.path.startsWith(`${BACKEND_COMPONENT_ROOT}/`) ||
      file.path.startsWith(`tests/${BACKEND_COMPONENT_ROOT}/`),
  );
}

/**
 * Authoring branch of one practical challenge.
 * @param challengeId challenge identifier
 * @returns the authoring base endpoint
 */
export const practicalAuthoringEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/authoring`;

/**
 * Collection of durable authoring operations of one challenge.
 * @param challengeId challenge identifier
 * @returns the operations endpoint
 */
export const practicalAuthoringOperationsEndpoint = (challengeId: string): string =>
  `${practicalAuthoringEndpoint(challengeId)}/operations`;

/**
 * One durable authoring operation.
 * @param challengeId challenge identifier
 * @param operationId operation identifier
 * @returns the operation endpoint
 */
export const practicalAuthoringOperationEndpoint = (
  challengeId: string,
  operationId: string,
): string =>
  `${practicalAuthoringOperationsEndpoint(challengeId)}/${encodeURIComponent(operationId)}`;

/**
 * Frozen effective snapshot of one operation, used to prove the generation base.
 * @param challengeId challenge identifier
 * @param operationId operation identifier
 * @returns the snapshot endpoint
 */
export const practicalAuthoringSnapshotEndpoint = (
  challengeId: string,
  operationId: string,
): string => `${practicalAuthoringOperationEndpoint(challengeId, operationId)}/snapshot`;

/**
 * Current pending proposal of the professor and challenge. It never takes an
 * identifier, so the static `pending` segment cannot be confused with a
 * proposal id.
 * @param challengeId challenge identifier
 * @returns the pending proposal discovery endpoint
 */
export const practicalAuthoringPendingProposalEndpoint = (challengeId: string): string =>
  `${practicalAuthoringEndpoint(challengeId)}/proposals/pending`;

/**
 * One reviewable proposal.
 * @param challengeId challenge identifier
 * @param proposalId proposal identifier
 * @returns the proposal endpoint
 */
export const practicalAuthoringProposalEndpoint = (
  challengeId: string,
  proposalId: string,
): string =>
  `${practicalAuthoringEndpoint(challengeId)}/proposals/${encodeURIComponent(proposalId)}`;

/**
 * Decision endpoint of one reviewable proposal.
 * @param challengeId challenge identifier
 * @param proposalId proposal identifier
 * @returns the proposal decision endpoint
 */
export const practicalAuthoringDecisionEndpoint = (
  challengeId: string,
  proposalId: string,
): string => `${practicalAuthoringProposalEndpoint(challengeId, proposalId)}/decision`;

/**
 * Creates a fresh identifier for one professor authoring intent. A retry of an
 * ambiguous creation reuses the same key and body; a new intent uses a new key.
 * @returns a UUID suitable for the Idempotency-Key header
 */
export function newPracticalAuthoringIdempotencyKey(): string {
  return generateUuidV4();
}

/** Input of a new authoring operation. */
export interface PracticalAuthoringStartInput {
  readonly challengeId: string;
  readonly instruction: string;
  readonly baseRevision: string;
  readonly idempotencyKey: string;
  /**
   * Complete editor draft frozen for this intent. Omitted keeps the legacy
   * saved-template snapshot; an explicit empty list is the complete empty draft.
   */
  readonly draftFiles?: readonly PracticalAuthoringDraftFile[];
  /**
   * Interface language frozen by the retry owner for this intent. Retries pass
   * the first value so the body does not change after a language switch; a new
   * intent omits it and the active language is used.
   */
  readonly language?: LangCode;
}

/** Input of a proposal decision. */
export interface PracticalAuthoringDecisionInput {
  readonly challengeId: string;
  readonly proposalId: string;
  readonly decision: PracticalAuthoringDecision;
  readonly acceptedPaths: readonly string[];
}

/** Error surfaced by the practical authoring client. */
export class PracticalAuthoringError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'PracticalAuthoringError';
  }
}

/**
 * Maps a rejected request to the feature error, keeping the HTTP status and the
 * backend problem code so callers can branch on them without exposing provider
 * details.
 * @param error rejection from an HTTP call or from an `httpResource`
 * @param operation description of the request for diagnostics
 * @returns the normalized authoring error
 */
export function toPracticalAuthoringError(
  error: unknown,
  operation: string,
): PracticalAuthoringError {
  if (error instanceof PracticalAuthoringError) return error;
  const mapped = toWriteHttpError(
    error,
    operation,
    (status, message, details) => new PracticalAuthoringError(status, message, details),
  );
  return mapped instanceof PracticalAuthoringError
    ? mapped
    : new PracticalAuthoringError(0, mapped.message);
}

/**
 * HTTP client of the practical authoring copilot.
 *
 * Reads stay declarative: the proposal is an `httpResource` keyed by the
 * selected challenge and proposal, and the poller owns the operation read (also
 * an `httpResource`). Mutations are event-driven Observables. Creation carries
 * an `Idempotency-Key`; decisions never retry automatically because a second
 * `POST` answers 409 and a lost response is an uncertain state.
 */
@Injectable({ providedIn: 'root' })
export class PracticalAuthoringService {
  private readonly httpService = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);
  private readonly challengeId = signal<string | undefined>(undefined);
  private readonly proposalId = signal<string | undefined>(undefined);
  private readonly operationChallengeId = signal<string | undefined>(undefined);
  private readonly operationId = signal<string | undefined>(undefined);
  private readonly pendingChallengeId = signal<string | undefined>(undefined);
  private readonly snapshotChallengeId = signal<string | undefined>(undefined);
  private readonly snapshotOperationId = signal<string | undefined>(undefined);

  /**
   * One operation read by id. It is the fallback for an in-flight generation
   * that has no proposal to discover yet: the page keys it with the non-secret
   * id kept locally and the canonical GET revalidates ownership. Disabled until
   * both ids are selected; errors stay in the resource for the page to map.
   */
  readonly operation: HttpResourceRef<PracticalAuthoringOperation | undefined> =
    this.httpService.resource<PracticalAuthoringOperation>(() => {
      const challengeId = this.operationChallengeId();
      const operationId = this.operationId();
      return challengeId && operationId
        ? {
            url: practicalAuthoringOperationEndpoint(challengeId, operationId),
            context: silentContext().set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
          }
        : undefined;
    });

  /**
   * Authoritative discovery of the current pending proposal of the selected
   * challenge. It needs no local id, so entering or reloading the screen finds
   * a proposal even when this browser kept no tracking. `null` is the settled
   * 204 answer: there is no actionable pending proposal. Errors stay in the
   * resource for the page to map without a global toast.
   */
  readonly pendingProposal: HttpResourceRef<PracticalAuthoringProposal | null | undefined> =
    this.httpService.resource<PracticalAuthoringProposal | null>(() => {
      const challengeId = this.pendingChallengeId();
      return challengeId
        ? {
            url: practicalAuthoringPendingProposalEndpoint(challengeId),
            context: silentContext().set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
          }
        : undefined;
    });

  /**
   * Exact snapshot the backend froze for one operation. It proves the
   * generation base before a proposal is shown or accepted; a missing route or
   * a mismatch must block review instead of falling back to the saved template.
   */
  readonly snapshot: HttpResourceRef<PracticalAuthoringSnapshot | undefined> =
    this.httpService.resource<PracticalAuthoringSnapshot>(() => {
      const challengeId = this.snapshotChallengeId();
      const operationId = this.snapshotOperationId();
      return challengeId && operationId
        ? {
            url: practicalAuthoringSnapshotEndpoint(challengeId, operationId),
            context: silentContext().set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
          }
        : undefined;
    });

  /**
   * Selects the operation whose frozen snapshot is read.
   * @param challengeId challenge identifier
   * @param operationId operation identifier
   */
  selectSnapshot(challengeId: string, operationId: string): void {
    this.snapshotChallengeId.set(challengeId);
    this.snapshotOperationId.set(operationId);
  }

  /**
   * Clears the snapshot read, disabling it.
   */
  clearSnapshot(): void {
    this.snapshotOperationId.set(undefined);
  }

  /**
   * Reloads the selected snapshot after a transient failure.
   */
  reloadSnapshot(): void {
    this.snapshot.reload();
  }

  /**
   * Selects the challenge whose current pending proposal is discovered.
   * @param challengeId challenge identifier
   */
  selectPendingProposal(challengeId: string): void {
    this.pendingChallengeId.set(challengeId);
  }

  /**
   * Clears the discovery read, disabling it.
   */
  clearPendingProposal(): void {
    this.pendingChallengeId.set(undefined);
  }

  /**
   * Repeats the discovery after a transient failure.
   */
  reloadPendingProposal(): void {
    this.pendingProposal.reload();
  }

  /**
   * Reviewable proposal of the selected challenge. Disabled until both ids are
   * selected. The global error toast is skipped because the panel explains the
   * failure with the translated, safe backend code.
   */
  readonly proposal: HttpResourceRef<PracticalAuthoringProposal | undefined> =
    this.httpService.resource<PracticalAuthoringProposal>(() => {
      const challengeId = this.challengeId();
      const proposalId = this.proposalId();
      return challengeId && proposalId
        ? {
            url: practicalAuthoringProposalEndpoint(challengeId, proposalId),
            context: silentContext(),
          }
        : undefined;
    });

  /**
   * Selects the proposal to read. Selecting another proposal forgets the
   * previous one; reselecting the same pair is a no-op for the resource.
   * @param challengeId challenge identifier
   * @param proposalId proposal identifier
   */
  selectProposal(challengeId: string, proposalId: string): void {
    this.challengeId.set(challengeId);
    this.proposalId.set(proposalId);
  }

  /**
   * Clears the selected proposal, disabling the read.
   */
  clearProposal(): void {
    this.proposalId.set(undefined);
  }

  /**
   * Reloads the selected proposal after a mutation or a retry.
   */
  reloadProposal(): void {
    this.proposal.reload();
  }

  /**
   * Selects the operation to read for reload recovery.
   * @param challengeId challenge identifier
   * @param operationId operation identifier
   */
  selectOperation(challengeId: string, operationId: string): void {
    this.operationChallengeId.set(challengeId);
    this.operationId.set(operationId);
  }

  /**
   * Clears the operation read, disabling it.
   */
  clearOperation(): void {
    this.operationId.set(undefined);
  }

  /**
   * Reloads the selected operation after a transient recovery failure.
   */
  reloadOperation(): void {
    this.operation.reload();
  }

  /**
   * Starts a durable authoring operation. The same key with the same
   * instruction and base revision replays the existing operation (200); a
   * different payload with the same key is rejected. A retry passes the
   * language frozen for that intent, so switching the interface language never
   * sends a different body for the same key; a new intent omits it and uses the
   * active language. This method never retries by itself: a failed attempt is
   * retried explicitly with the same inputs.
   * @param input challenge, instruction, seen revision, intent key and optional frozen language
   * @returns the new or replayed operation
   */
  createOperation(input: PracticalAuthoringStartInput): Observable<PracticalAuthoringOperation> {
    const body: PracticalAuthoringStartRequest = {
      instruction: withPracticalAuthoringLayoutRules(
        input.instruction,
        input.language ?? this.i18n.lang(),
        input.draftFiles,
      ),
      baseRevision: input.baseRevision,
      ...(input.draftFiles === undefined ? {} : { draftFiles: input.draftFiles }),
    };
    if (
      input.instruction.length > PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS ||
      body.instruction.length > PRACTICAL_AUTHORING_INSTRUCTION_MAX_CHARS
    ) {
      return throwError(
        () =>
          new PracticalAuthoringError(400, 'The instruction exceeds the enriched request limit', {
            code: 'invalid_authoring_request',
            type: undefined,
            title: undefined,
            detail: undefined,
            retryAfter: undefined,
          }),
      );
    }
    return this.write<PracticalAuthoringOperation>(
      practicalAuthoringOperationsEndpoint(input.challengeId),
      body,
      {
        headers: { [PRACTICAL_AUTHORING_IDEMPOTENCY_HEADER]: input.idempotencyKey },
        context: silentContext(),
      },
    );
  }

  /**
   * Records an ACCEPT or REJECT decision. A second decision answers 409, so this
   * request is never retried automatically; a lost response leaves the caller
   * in the uncertain state the contract requires it to present.
   * @param input proposal and selected paths
   * @returns the decided proposal; ACCEPT carries only the selected operations
   */
  decideProposal(input: PracticalAuthoringDecisionInput): Observable<PracticalAuthoringProposal> {
    const body = {
      decision: input.decision,
      acceptedPaths: input.acceptedPaths,
    };
    return this.write<PracticalAuthoringProposal>(
      practicalAuthoringDecisionEndpoint(input.challengeId, input.proposalId),
      body,
      {
        context: silentContext().set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
      },
    );
  }

  private write<T>(path: string, body: unknown, options?: RequestOptions): Observable<T> {
    const operation = `POST ${path}`;
    return this.httpService.post<T>(path, body, options).pipe(
      catchError(error => throwError(() => toPracticalAuthoringError(error, operation))),
      map(value => {
        if (value === null || value === undefined) {
          throw new PracticalAuthoringError(0, `${operation} returned an empty response body`);
        }
        return value;
      }),
    );
  }
}

/**
 * Context that keeps the global error toast out of the authoring panel.
 * @returns a request context with the error toast suppressed
 */
export function silentContext(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}
