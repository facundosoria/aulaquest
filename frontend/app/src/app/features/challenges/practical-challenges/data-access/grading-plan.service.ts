import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../core/interceptors/case-converter.interceptor';

import {
  GradingPlanDocument,
  GradingPlanRequest,
  GradingPlanSimulationRequest,
  GradingPlanSimulationResponse,
  PlanSimulationCaseInput,
  GradingPlanState,
  PlanPrompt,
  PlanPromptEntry,
} from './grading-plan.models';
import { challengeEndpoint } from './practical-challenges.service';
import {
  criteriaCatalogEndpoint,
  criteriaPresetsEndpoint,
  issuesOf,
} from './rubric-authoring.service';
import { CriteriaCatalog, CriteriaPresetsResponse, RubricIssue } from './rubric-document.models';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/** @returns the hybrid grading plan of a challenge */
export const gradingPlanEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/grading-plan`;

/** @returns the side-effect-free simulation endpoint for an unsaved plan draft */
export const gradingPlanSimulationEndpoint = (challengeId: string): string =>
  `${gradingPlanEndpoint(challengeId)}/simulations`;

/** @returns the prompts the AI items of an unsaved plan draft would send, without saving it */
export const gradingPlanPromptPreviewEndpoint = (challengeId: string): string =>
  `${gradingPlanEndpoint(challengeId)}/prompt-previews`;

/** @returns the prompts the AI items of a plan version would send */
export const planPromptsEndpoint = (challengeId: string, planVersionId: string): string =>
  `${gradingPlanEndpoint(challengeId)}/versions/${encodeURIComponent(planVersionId)}/prompts`;

/** @returns the approval of the prompt of one AI item */
export const planPromptApprovalEndpoint = (
  challengeId: string,
  planVersionId: string,
  itemId: string,
): string =>
  `${gradingPlanEndpoint(challengeId)}/versions/${encodeURIComponent(planVersionId)}` +
  `/items/${encodeURIComponent(itemId)}/prompt/approval`;

/** @returns the approval of every pending prompt of a saved plan, in one transaction */
export const planPromptsApprovalEndpoint = (challengeId: string, planVersionId: string): string =>
  `${gradingPlanEndpoint(challengeId)}/versions/${encodeURIComponent(planVersionId)}/prompts/approval`;

/** Code of the 400 that rejects the plan itself (weights, references, parameters, language). */
export const PLAN_INVALID_CODE = 'PRACTICAL_EVALUATION_RUBRIC_INVALID';

/** The screen explains authoring failures, so the global toast stays off. */
const silent = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Failure of a plan request. `issues` lists the `errors[]` of a `VALIDATION_ERROR` with the path
 * of each field; `409` means the candidate changed meanwhile.
 */
export class GradingPlanWriteError extends WriteHttpError {
  constructor(
    status: number,
    message: string,
    details?: WriteHttpErrorDetails,
    readonly issues: readonly RubricIssue[] = [],
  ) {
    super(status, message, details);
    this.name = 'GradingPlanWriteError';
  }

  /** The candidate the edit started from is not the current one any more. */
  get isConflict(): boolean {
    return this.status === 409;
  }

  /** The plan is rejected as a whole (generic 400 without per-field errors). */
  get isSemantic(): boolean {
    const code = (this.code ?? this.type ?? '')
      .split('/')
      .pop()
      ?.toUpperCase()
      .replaceAll('-', '_');
    return this.status === 400 && code === PLAN_INVALID_CODE;
  }
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const text = (value: unknown): string =>
  typeof value === 'string' ? value : value === undefined ? '' : JSON.stringify(value, null, 2);

/** Reads one prompt entry of the raw (snake_case) answer; the JSON stays exactly as the server sent it. */
function promptEntryOf(raw: unknown): PlanPromptEntry | null {
  if (!isRecord(raw) || !isRecord(raw['prompt'])) return null;
  const prompt = raw['prompt'];
  const read: PlanPrompt = {
    rubricVersionId: text(prompt['rubric_version_id']),
    promptTemplateVersion: text(prompt['prompt_template_version']),
    previewSha256: text(prompt['preview_sha256']),
    systemInstructions: text(prompt['system_instructions']),
    inputJson: text(prompt['input_json']),
    outputSchemaJson: text(prompt['output_schema_json']),
    editableInstructions:
      typeof prompt['editable_instructions'] === 'string'
        ? prompt['editable_instructions']
        : undefined,
    defaultInstructions:
      typeof prompt['default_instructions'] === 'string'
        ? prompt['default_instructions']
        : undefined,
    approvalStatus: text(prompt['approval_status']),
    approvedBy: typeof prompt['approved_by'] === 'string' ? prompt['approved_by'] : null,
    approvedAt: typeof prompt['approved_at'] === 'string' ? prompt['approved_at'] : null,
  };
  return {
    planVersionId: text(raw['plan_version_id']),
    itemId: text(raw['item_id']),
    editableInstructions: read.editableInstructions,
    defaultInstructions: read.defaultInstructions,
    prompt: read,
  };
}

/** Status of a prompt that only exists as a preview of the draft: nothing to approve yet. */
export const DRAFT_PROMPT_STATUS = 'DRAFT';

/** Reads one preview of the draft; the answer goes through the case converter, so keys are camelCase. */
function draftEntryOf(raw: unknown): PlanPromptEntry | null {
  if (!isRecord(raw)) return null;
  return {
    planVersionId: '',
    itemId: text(raw['itemId']),
    editableInstructions:
      typeof raw['editableInstructions'] === 'string' ? raw['editableInstructions'] : undefined,
    defaultInstructions:
      typeof raw['defaultInstructions'] === 'string' ? raw['defaultInstructions'] : undefined,
    prompt: {
      rubricVersionId: '',
      promptTemplateVersion: '',
      previewSha256: '',
      // The draft answers only the rules the teacher may write: the contract, the data and the schema
      // are not part of it.
      systemInstructions: '',
      inputJson: '',
      outputSchemaJson: '',
      approvalStatus: DRAFT_PROMPT_STATUS,
      approvedBy: null,
      approvedAt: null,
    },
  };
}

/**
 * Hybrid grading plan of a practical challenge: one document with system-checked and AI-graded
 * items, saved as a candidate version that the backend activates once no AI item waits for a
 * prompt approval. Reads are declarative resources; saving and approving are Observables.
 */
@Injectable({ providedIn: 'root' })
export class GradingPlanService {
  private readonly http = inject(HttpGenericService);

  /** @param challengeId selected challenge, or undefined while none is */
  state(challengeId: () => string | undefined): HttpResourceRef<GradingPlanState | undefined> {
    return this.http.resource<GradingPlanState>(() => {
      const id = challengeId();
      return id ? { url: gradingPlanEndpoint(id), context: silent() } : undefined;
    });
  }

  /**
   * The closed catalog of criteria. It is asked WITHOUT a language (as the legacy rubric does): the
   * criteria a language cannot grade stay listed and the screen explains why from `support`.
   */
  catalog(needed: () => boolean): HttpResourceRef<CriteriaCatalog | undefined> {
    return this.http.resource<CriteriaCatalog>(() =>
      needed() ? { url: criteriaCatalogEndpoint(), context: silent() } : undefined,
    );
  }

  /** Ready-made levels of `language`, offered as starting points. */
  presets(
    language: () => string | undefined,
  ): HttpResourceRef<CriteriaPresetsResponse | undefined> {
    return this.http.resource<CriteriaPresetsResponse>(() => {
      const code = language();
      return code
        ? { url: criteriaPresetsEndpoint(), params: { language: code }, context: silent() }
        : undefined;
    });
  }

  /** Reads the plan now (after a conflict, a save or an approval). */
  read(challengeId: string): Observable<GradingPlanState> {
    const path = gradingPlanEndpoint(challengeId);
    return this.http
      .get<GradingPlanState>(path, { context: silent() })
      .pipe(this.failWith(`GET ${path}`));
  }

  /**
   * Saves the document as the new candidate.
   * @param expectedCandidateVersionId candidate the edit started from, null when there was none
   * @param approvePrompts also approves the prompts of the AI items in the same request
   */
  save(
    challengeId: string,
    expectedCandidateVersionId: string | null,
    document: GradingPlanDocument,
    approvePrompts = false,
  ): Observable<GradingPlanState> {
    const path = gradingPlanEndpoint(challengeId);
    const body: GradingPlanRequest = approvePrompts
      ? { expectedCandidateVersionId, document, approvePrompts }
      : { expectedCandidateVersionId, document };
    return this.http
      .put<GradingPlanState>(path, body, { context: silent() })
      .pipe(this.failWith(`PUT ${path}`));
  }

  /** Calculates hypothetical case outcomes against the current draft without persisting it. */
  simulate(
    challengeId: string,
    document: GradingPlanDocument,
    cases: readonly PlanSimulationCaseInput[],
  ): Observable<GradingPlanSimulationResponse> {
    const path = gradingPlanSimulationEndpoint(challengeId);
    const body: GradingPlanSimulationRequest = { document, cases };
    return this.http
      .post<GradingPlanSimulationResponse>(path, body, { context: silent() })
      .pipe(this.failWith(`POST ${path}`));
  }

  /** Prompts the AI items of the unsaved draft would send; nothing is saved or approved. */
  previewPrompts(
    challengeId: string,
    document: GradingPlanDocument,
  ): Observable<readonly PlanPromptEntry[]> {
    const path = gradingPlanPromptPreviewEndpoint(challengeId);
    return this.http.post<unknown>(path, { document }, { context: silent() }).pipe(
      this.failWith(`POST ${path}`),
      map(raw =>
        (Array.isArray(raw) ? raw : [])
          .map(draftEntryOf)
          .filter((entry): entry is PlanPromptEntry => entry !== null),
      ),
    );
  }

  /** Prompts of the AI items of a version, with their JSON untouched by the case converter. */
  prompts(challengeId: string, planVersionId: string): Observable<readonly PlanPromptEntry[]> {
    const path = planPromptsEndpoint(challengeId, planVersionId);
    return this.http
      .get<unknown>(path, {
        // SKIP_CASE_CONVERSION: prompt wire keys are snake_case; promptEntryOf maps them and leaves the JSON strings untouched
        context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        this.failWith(`GET ${path}`),
        map(raw =>
          (Array.isArray(raw) ? raw : [])
            .map(promptEntryOf)
            .filter((entry): entry is PlanPromptEntry => entry !== null),
        ),
      );
  }

  /** Approves the prompt the teacher reviewed; idempotent. */
  approvePrompt(
    challengeId: string,
    planVersionId: string,
    itemId: string,
    prompt: Pick<PlanPrompt, 'rubricVersionId' | 'previewSha256'>,
  ): Observable<void> {
    const path = planPromptApprovalEndpoint(challengeId, planVersionId, itemId);
    return this.http
      .put<unknown>(
        path,
        { rubricVersionId: prompt.rubricVersionId, previewSha256: prompt.previewSha256 },
        { context: silent() },
      )
      .pipe(
        this.failWith(`PUT ${path}`),
        map(() => undefined),
      );
  }

  /**
   * Approves every prompt of a saved plan that still waits, in one transaction. Each approval is
   * still bound to the rendered prompt of its item; the screen confirms the plan prompt once.
   * @returns plan state after the approvals, with the candidate active when it became runnable
   */
  approveAllPrompts(challengeId: string, planVersionId: string): Observable<GradingPlanState> {
    const path = planPromptsApprovalEndpoint(challengeId, planVersionId);
    return this.http
      .put<GradingPlanState>(path, {}, { context: silent() })
      .pipe(this.failWith(`PUT ${path}`));
  }

  private failWith<T>(operation: string): (source: Observable<T>) => Observable<T> {
    return source =>
      source.pipe(
        catchError(error =>
          throwError(() =>
            toWriteHttpError(
              error,
              operation,
              (status, message, details) =>
                new GradingPlanWriteError(status, message, details, issuesOf(error)),
            ),
          ),
        ),
        map(value => {
          if (value === null || value === undefined) {
            throw new WriteHttpResponseError('empty-body', operation);
          }
          return value;
        }),
      );
  }
}
