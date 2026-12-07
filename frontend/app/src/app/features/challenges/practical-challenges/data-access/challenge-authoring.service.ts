import { Injectable, computed, inject, signal, untracked } from '@angular/core';
import { HttpContext, HttpHeaders } from '@angular/common/http';

import {
  Observable,
  TimeoutError,
  catchError,
  exhaustMap,
  filter,
  map,
  of,
  retry,
  switchMap,
  take,
  finalize,
  tap,
  throwError,
  timeout,
  timer,
} from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';

import {
  BugFixBaseline,
  BugFixPreview,
  BugFixPreviewTestSource,
  ChallengeContentStatus,
  ChallengeProvisioningHint,
  ChallengeProvisioningStatusResponse,
  PracticalChallengeResponse,
  PracticalChallengeUpdateRequest,
  RefactoringBaseline,
  RefactoringPreview,
  TemplateBaselineRead,
  TemplateSource,
  TemplateRefExpectation,
  TemplateSyncRequest,
  TemplateSavePending,
} from './challenge-authoring.models';
import {
  ChallengeType,
  WorkspaceFileDto,
  WorkspaceSyncResult,
} from './practical-challenges.models';
import {
  TEMPLATE_SYNC_RETRY_BUDGET_MS,
  isRepeatableSaveFailure,
  repeatSameSave,
} from './template-sync-retry';
import { generateUuidV4 } from '../../../../core/utils/secure-random-uuid';
import { PRACTICAL_CHALLENGE_API_PATH, challengeEndpoint } from './practical-challenges.service';
import { ChallengeComposition } from './technology-selection.models';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/**
 * Endpoint of the practical challenge collection: lists the challenges of the
 * calling professor and materializes the one Motor hands over.
 * @returns the challenge collection endpoint
 */
export const challengeListEndpoint = (): string => `${PRACTICAL_CHALLENGE_API_PATH}/challenges`;

/** Answers of the idempotent creation that are worth one more try: a dependency briefly unavailable or slow. */
const ENSURE_RETRY_STATUSES: ReadonlySet<number> = new Set([503, 504]);

/** Wait before the creation is asked once more, in milliseconds. */
const ENSURE_RETRY_DELAY_MS = 1500;

/**
 * Endpoint that reads the authoring template files of a challenge, without the
 * editor projection, so the creator sees the tests too.
 * @param challengeId challenge identifier
 * @returns the template files endpoint
 */
export const templateFilesEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/template/files`;

/**
 * Endpoint that commits the professor content and removes the deleted paths.
 * The commit message travels in the JSON body, never as a query parameter.
 * @param challengeId challenge identifier
 * @returns the template sync endpoint
 */
export const templateSyncEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/template/sync`;

/**
 * Endpoint that reports the authoring content readiness of a challenge.
 * @param challengeId challenge identifier
 * @returns the content status endpoint
 */
export const contentStatusEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/content/status`;

export const bugFixBaselineEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/bug-fix-baseline`;

export const bugFixPreviewEndpoint = (challengeId: string, previewId: string): string =>
  `${bugFixBaselineEndpoint(challengeId)}/previews/${previewId}`;

export const refactoringBaselineEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/refactoring-baseline`;

export const refactoringPreviewEndpoint = (challengeId: string, previewId: string): string =>
  `${refactoringBaselineEndpoint(challengeId)}/previews/${previewId}`;

/**
 * Endpoint that reports the repository provisioning state of a challenge.
 * @param challengeId challenge identifier
 * @returns the provisioning status endpoint
 */
export const provisioningStatusEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/provisioning-status`;

/**
 * Endpoint that retries the repository provisioning of a FAILED challenge.
 * @param challengeId challenge identifier
 * @returns the provisioning retry endpoint
 */
export const provisioningRetryEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/provisioning/retry`;

/** Response header that says the template files come from the base template snapshot. */
export const TEMPLATE_SOURCE_HEADER = 'X-Template-Source';

/** Response header with the observed `main` commit of the template. */
export const TEMPLATE_MAIN_SHA_HEADER = 'X-Template-Main-Sha';

/** Response header with the observed `tests` commit, absent when that branch does not exist. */
export const TEMPLATE_TESTS_SHA_HEADER = 'X-Template-Tests-Sha';

const MAIN_REF = 'refs/heads/main';
const TESTS_REF = 'refs/heads/tests';

/**
 * Refs a template read was served at. A read that carries no ref headers (the template
 * snapshot, or a branch that does not exist yet) reports a null sha for them.
 * @param headers response headers of a template files read
 * @returns the observed `main` and `tests` refs
 */
export function templateRefsFromHeaders(
  headers: HttpHeaders | null | undefined,
): TemplateRefExpectation[] {
  return [
    { ref: MAIN_REF, sha: headers?.get(TEMPLATE_MAIN_SHA_HEADER) ?? null },
    { ref: TESTS_REF, sha: headers?.get(TEMPLATE_TESTS_SHA_HEADER) ?? null },
  ];
}

/**
 * Professor authoring of a practical challenge (el equipo del módulo).
 *
 * Reads are declarative `httpResource` queries: the selected challenge detail,
 * its authoring template files and its content readiness. Mutations (import the
 * challenge Motor hands over, edit the statement, sync the template) are
 * event-driven Observables.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeAuthoringService {
  private readonly permissions = inject(PermissionsService);
  private readonly httpService = inject(HttpGenericService);
  private readonly challengeId = signal<string | undefined>(undefined);
  private readonly provisioningHintState = signal<ChallengeProvisioningHint | undefined>(undefined);
  private readonly bugFixPreviewId = signal<string | undefined>(undefined);
  /**
   * Refs of the baseline the editor holds. Set explicitly by whoever installs a baseline, never
   * derived from the live resource: a reload can advance the headers while the editor keeps its
   * old files, and a save with the new sha over the old content would overwrite another writer.
   */
  private baselineRefs: readonly TemplateRefExpectation[] | undefined;
  /**
   * Save whose retry budget ran out without a final answer: a manual save of the very same
   * payload reuses its operation id so the backend replays it instead of committing again.
   */
  /** True while a save waits to send the same request again. */
  readonly saveRetrying = signal(false);
  private unresolvedSave: { fingerprint: string; operationId: string } | undefined;
  private readonly refactoringPreviewId = signal<string | undefined>(undefined);
  private readonly refactoringPreviewSignatureState = signal<string | null>(null);
  /** Whether an editor preview is the one currently shown for the selected challenge. */
  readonly hasRefactoringPreview = computed(() => this.refactoringPreviewId() !== undefined);
  /**
   * Draft the shown preview was computed from. It lives next to the preview because both must be
   * forgotten together, and it survives a page re-entry so an unsaved edit stays detectable.
   */
  readonly refactoringPreviewSignature = this.refactoringPreviewSignatureState.asReadonly();

  /**
   * Provisioning state announced by the create response (`POST /challenges`),
   * known before the first read of the challenge returns. Undefined when the
   * backend does not report it, which means READY.
   */
  readonly provisioningHint = this.provisioningHintState.asReadonly();

  /**
   * Selected challenge detail. Disabled while no challenge id is selected.
   */
  readonly challenge = this.httpService.resource<PracticalChallengeResponse>(() => {
    const id = this.challengeId();
    return id
      ? {
          url: challengeEndpoint(id),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  /**
   * Authoring template files of the selected challenge. Disabled while no
   * challenge id is selected. It does not wait for the challenge detail: both
   * reads run in parallel, and a missing challenge answers 404 on either one.
   * That 404 is owned by the page (it redirects to the setup screen), so both
   * reads skip the global error toast. Any other failure is reported by the page, which also
   * shows the error state with a retry.
   */
  readonly templateFiles = this.httpService.resource<WorkspaceFileDto[]>(() => {
    const id = this.challengeId();
    return id
      ? {
          url: templateFilesEndpoint(id),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  /**
   * Where the loaded template files came from. The backend marks the answer
   * with `X-Template-Source: SNAPSHOT` while the repository is being created;
   * an absent header (legacy challenge, or a proxy that strips it) means the repository. The
   * header is only a hint: the page also treats every other sign of a repository that was not
   * ready as a snapshot, and verifies the content once it is.
   */
  readonly templateSource = computed<TemplateSource>(() =>
    this.templateFiles.headers()?.get(TEMPLATE_SOURCE_HEADER)?.toUpperCase() === 'SNAPSHOT'
      ? 'SNAPSHOT'
      : 'REPOSITORY',
  );

  /**
   * Authoring content readiness of the selected challenge. Disabled while no
   * challenge id is selected. Right after creation the repository is still being provisioned and
   * the backend answers a transient 409 `challenge-provisioning`, which is an expected state and
   * not a failure. The content page owns this read's errors, so it skips the global error toast.
   */
  readonly contentStatus = this.httpService.resource<ChallengeContentStatus>(() => {
    const id = this.challengeId();
    return id && this.challenge.hasValue()
      ? {
          url: contentStatusEndpoint(id),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  /**
   * Where the baseline of the selected challenge is read, or undefined while it must not be. It is
   * a computed string on purpose: the capabilities snapshot is refreshed on a timer and publishes
   * a new permission set each time, and the resource would cancel its in-flight read and send it
   * again for every such refresh, endlessly for a challenge whose baseline answers 404.
   */
  private readonly bugFixBaselineUrl = computed<string | undefined>(() => {
    const id = this.challengeId();
    const isBugFixing =
      this.challenge.hasValue() && this.challenge.value()?.type === ChallengeType.BugFixing;
    return id && isBugFixing && this.permissions.can('readBugFixBaseline')
      ? bugFixBaselineEndpoint(id)
      : undefined;
  });

  /**
   * Last run of the hidden tests against the original code of the selected challenge. Only a
   * bug-fixing challenge has one; a `404` means it was never run (its template was never saved).
   */
  readonly bugFixBaseline = this.httpService.resource<BugFixBaseline>(() => {
    const url = this.bugFixBaselineUrl();
    return url
      ? {
          url,
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  readonly bugFixPreview = this.httpService.resource<BugFixPreview>(() => {
    const id = this.challengeId();
    const previewId = this.bugFixPreviewId();
    return id && previewId && this.permissions.can('readBugFixBaseline')
      ? {
          url: bugFixPreviewEndpoint(id, previewId),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  /**
   * Last run of the hidden regression suite against the starter of the selected refactoring
   * challenge. Only a refactoring challenge has one; a `404` means it was never run.
   */
  readonly refactoringBaseline = this.httpService.resource<RefactoringBaseline>(() => {
    const id = this.challengeId();
    const isRefactoring =
      this.challenge.hasValue() && this.challenge.value()?.type === ChallengeType.Refactoring;
    return id && isRefactoring && this.permissions.can('readRefactoringBaseline')
      ? {
          url: refactoringBaselineEndpoint(id),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  readonly refactoringPreview = this.httpService.resource<RefactoringPreview>(() => {
    const id = this.challengeId();
    const previewId = this.refactoringPreviewId();
    return id && previewId && this.permissions.can('readRefactoringBaseline')
      ? {
          url: refactoringPreviewEndpoint(id, previewId),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });

  /**
   * Selects the challenge to author. Repeated selections of the same identifier
   * are safe: they resolve to the same single context. Selecting another challenge forgets the
   * draft preview of the previous one, which belongs to that challenge only.
   * @param challengeId challenge identifier, or undefined to clear the selection
   */
  select(challengeId: string | undefined): void {
    if (untracked(this.challengeId) !== challengeId) {
      this.bugFixPreviewId.set(undefined);
      this.baselineRefs = undefined;
      this.refactoringPreviewId.set(undefined);
      this.refactoringPreviewSignatureState.set(null);
    }
    this.challengeId.set(challengeId);
  }

  /**
   * Reloads every resource, used after a mutation or by a retry action.
   */
  reload(): void {
    this.challenge.reload();
    this.templateFiles.reload();
    this.contentStatus.reload();
    this.bugFixBaseline.reload();
    this.bugFixPreview.reload();
    this.refactoringBaseline.reload();
    this.refactoringPreview.reload();
  }

  /**
   * Runs the hidden tests against the original code of the selected bug-fixing challenge again,
   * whatever the state of the last run. Saving the template already requests one by itself; this
   * is the way out of a run that failed or stayed pending. Not toasted: the page explains the
   * failure in its own words.
   * @returns the new run, still pending
   */
  retryStoredBugFixBaseline(): Observable<BugFixBaseline> {
    const id = this.challengeId();
    if (!id) return throwError(() => new Error('No challenge selected: call select() first'));
    return this.writeJson<BugFixBaseline>(
      'POST',
      `${bugFixBaselineEndpoint(id)}/runs`,
      {},
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    ).pipe(tap(() => this.bugFixBaseline.reload()));
  }

  /**
   * Runs the tests against the editor files without saving them. With `draft` (the default) the
   * files are the complete authoring snapshot (sources, visible tests, private tests and
   * `tests/grading.yml`) and nothing is read from the saved tests; with `saved` they are the
   * sources only and the saved private tests run. It never changes the saved validation. Not
   * toasted: the page explains the failure in its own words.
   * @param files the files of the snapshot
   * @param testSource where the executed tests come from
   * @returns the preview, still pending
   */
  rerunBugFixBaseline(
    files: readonly WorkspaceFileDto[],
    testSource: BugFixPreviewTestSource = 'draft',
  ): Observable<BugFixPreview> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    this.bugFixPreviewId.set(undefined);
    return this.writeJson<BugFixPreview>(
      'POST',
      `${bugFixBaselineEndpoint(id)}/previews`,
      {
        files,
        testSource,
      },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    ).pipe(
      tap(preview => {
        this.bugFixPreviewId.set(preview.previewId);
        this.bugFixPreview.reload();
      }),
    );
  }

  /**
   * Runs the hidden regression suite against the starter of the selected refactoring challenge
   * again, whatever the state of the last run. Saving the template already requests one by itself;
   * this is the way out of a run that failed or stayed pending.
   * @returns the new run, still pending
   */
  retryStoredRefactoringBaseline(): Observable<RefactoringBaseline> {
    const id = this.challengeId();
    if (!id) return throwError(() => new Error('No challenge selected: call select() first'));
    return this.writeJson<RefactoringBaseline>(
      'POST',
      `${refactoringBaselineEndpoint(id)}/runs`,
      {},
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    ).pipe(tap(() => this.refactoringBaseline.reload()));
  }

  /**
   * Runs the hidden regression suite against the unsaved refactoring draft and computes its
   * metrics, without changing the stored baseline or the attempt gate.
   * @param files non-test editor files
   * @param signature draft signature the preview is computed from
   * @param testSource `draft` runs the complete editor snapshot (sources, visible and private tests,
   *   grading configuration and refactoring policy); `saved` sends the non-test files only
   * @returns the new preview, still pending
   */
  rerunRefactoringBaseline(
    files: readonly WorkspaceFileDto[],
    signature: string | null = null,
    testSource: BugFixPreviewTestSource = 'draft',
  ): Observable<RefactoringPreview> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    return this.writeJson<RefactoringPreview>(
      'POST',
      `${refactoringBaselineEndpoint(id)}/previews`,
      { files, testSource },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    ).pipe(
      tap(preview => {
        // A response from a challenge that is no longer selected must not open its preview here.
        if (this.challengeId() !== id) return;
        // The previous preview stays visible until the new one exists: a failed request must not
        // discard a result that still describes the draft.
        this.refactoringPreviewId.set(preview.previewId);
        this.refactoringPreviewSignatureState.set(signature);
        this.refactoringPreview.reload();
      }),
    );
  }

  /**
   * Forgets the editor preview currently shown. The page calls it when the draft is replaced or
   * saved, so metrics from an older snapshot are not presented as the current draft's.
   */
  clearRefactoringPreview(): void {
    this.refactoringPreviewId.set(undefined);
    this.refactoringPreviewSignatureState.set(null);
  }

  /**
   * Materializes the challenge Motor hands over, reusing the identifier Motor
   * generated so both services share it. The service reads the metadata from
   * Motor's authoring context, and the course (and, optionally, the course
   * cohort) the professor is authoring for travel with the request: they
   * resolve the Git configuration of the challenge template, using the cohort
   * when present and falling back to the course. The challenge type is the one
   * the professor chose in the authoring screen (Motor does not carry the
   * practical modality); absent language keeps the legacy Java contract. The call is idempotent: a
   * challenge that already exists is answered as it is.
   * @param challengeId challenge identifier carried by the hand-off
   * @param courseId course the professor is authoring the challenge for
   * @param type practical challenge type chosen by the professor
   * @param courseCohortId optional course cohort (comisión) that resolves the
   *        Git configuration; absent it falls back to the course id
   * @param language optional programming language when the challenge type supports more than one
   * @param frontendKind optional frontend catalog value, sent as the current backend enum
   * @param composition the technologies the backend resolved for the challenge, with the version and
   *        execution function of that answer; the service resolves them again and refuses fields
   *        that disagree with them. It also carries the web stack the professor chose for the
   *        backend, sent as `stack_id` only when one was chosen.
   * @param ideTutorial true when the Motor challenge was created with `ide_tutorial`: the same mark goes to
   *        Practical so the desktop opens the guided IDE. It must match what Motor was given (Motor is the
   *        side that guarantees no rewards), so the caller passes the value it created the draft with.
   * @returns the challenge as the service knows it. Not toasted: the setup page and the create
   *          page explain a failure in their own words.
   */
  ensureFromMotor(
    challengeId: string,
    courseId: string,
    type: ChallengeType,
    courseCohortId?: string,
    language?: string,
    frontendKind?: string,
    composition?: ChallengeComposition,
    ideTutorial = false,
  ): Observable<PracticalChallengeResponse> {
    const selectedFrontend = frontendKind?.toUpperCase();
    return this.writeJson<PracticalChallengeResponse>(
      'POST',
      challengeListEndpoint(),
      {
        challengeId,
        courseId,
        type,
        ...(courseCohortId ? { courseCohortId } : {}),
        ...(ideTutorial ? { ideTutorial: true } : {}),
        ...(language ? { language } : {}),
        ...(selectedFrontend && selectedFrontend !== 'NONE'
          ? { frontendKind: selectedFrontend }
          : {}),
        ...(composition
          ? {
              technologies: composition.technologies,
              ...(composition.compositionVersion != null
                ? { compositionVersion: composition.compositionVersion }
                : {}),
              ...(composition.executionFunction
                ? { executionFunction: composition.executionFunction }
                : {}),
              ...(composition.persistenceKind
                ? { persistenceKind: composition.persistenceKind }
                : {}),
              ...(composition.stackId ? { stackId: composition.stackId } : {}),
            }
          : {}),
      },
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    ).pipe(
      // The call is idempotent, so a dependency that was briefly unavailable (503) or slow (504) is asked once more
      // before the professor sees "the challenge was created but its content was not prepared".
      retry({
        count: 1,
        delay: (error: unknown) =>
          error instanceof WriteHttpError && ENSURE_RETRY_STATUSES.has(error.status)
            ? timer(ENSURE_RETRY_DELAY_MS)
            : throwError(() => error),
      }),
      tap(created => {
        this.provisioningHintState.set(
          created.provisioningStatus
            ? {
                challengeId,
                status: created.provisioningStatus,
                errorCode: created.provisioningErrorCode ?? null,
              }
            : undefined,
        );
      }),
    );
  }

  /**
   * Reads the repository provisioning state of a challenge.
   * @param challengeId challenge identifier
   * @returns the current provisioning status
   */
  provisioningStatus(challengeId: string): Observable<ChallengeProvisioningStatusResponse> {
    return this.httpService.get<ChallengeProvisioningStatusResponse>(
      provisioningStatusEndpoint(challengeId),
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Asks the backend to retry the repository creation of a FAILED challenge. Not toasted: the
   * provisioning banner says when the retry failed, and its 409 `challenge-not-failed` only means
   * the repository already moved on.
   * @param challengeId challenge identifier
   * @returns the provisioning status after the retry was accepted
   */
  retryProvisioning(challengeId: string): Observable<ChallengeProvisioningStatusResponse> {
    return this.writeJson<ChallengeProvisioningStatusResponse>(
      'POST',
      provisioningRetryEndpoint(challengeId),
      {},
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Reads the template files of a challenge once, outside the declarative
   * resource, together with the refs they were served at. Used after the repository
   * is ready, or after a save, to reconcile the editor with the real content.
   * @param challengeId challenge identifier
   * @returns the template files the backend serves now and their refs
   */
  readTemplateBaseline(challengeId: string): Observable<TemplateBaselineRead> {
    return this.httpService
      .getResponse<WorkspaceFileDto[]>(templateFilesEndpoint(challengeId), {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        map(response => ({
          files: response.body ?? [],
          refs: templateRefsFromHeaders(response.headers),
        })),
      );
  }

  /**
   * Refs of the template resource as it is loaded now. A page adopts them in the same step in
   * which it installs the resource files as its baseline.
   * @returns the refs the files resource was served at
   */
  templateResourceRefs(): TemplateRefExpectation[] {
    return templateRefsFromHeaders(this.templateFiles.headers());
  }

  /**
   * Refs of the baseline the editor holds now, the ones a save would send.
   * @returns the adopted refs, or null refs when no baseline was adopted yet
   */
  editorBaselineRefs(): TemplateRefExpectation[] {
    return [...(this.baselineRefs ?? templateRefsFromHeaders(undefined))];
  }

  /**
   * Records the refs of the baseline the editor holds. Call it atomically with installing the
   * files those refs belong to, and never with refs whose files were not incorporated.
   * @param refs refs served together with the installed baseline files
   */
  adoptBaselineRefs(refs: readonly TemplateRefExpectation[]): void {
    this.baselineRefs = refs;
  }

  /**
   * Whether the editor baseline was read from the repository: its `main` ref carries a commit.
   * A baseline read from the template snapshot (or none adopted yet) has no `main` commit, and a
   * save with it is always rejected once the repository exists.
   * @returns true when the adopted refs name the observed `main` commit
   */
  holdsRepositoryRefs(): boolean {
    return !!this.baselineRefs?.some(
      expectation => expectation.ref === MAIN_REF && expectation.sha,
    );
  }

  /**
   * Edits the statement of the selected challenge. The backend re-derives the
   * `consigna.md` file on the challenge template. Not toasted: the setup page reports the
   * failure of its save itself.
   * @param statement new statement written by the professor
   * @returns the challenge updated
   */
  updateStatement(statement: string): Observable<PracticalChallengeResponse> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    const body: PracticalChallengeUpdateRequest = { statement };
    return this.writeJson<PracticalChallengeResponse>('PATCH', challengeEndpoint(id), body, {
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }

  /**
   * Commits the professor content of the selected challenge and removes the
   * given paths. Removing the only required piece is rejected by the backend
   * with a `400`. A save without a nonblank message is never sent. Not toasted (the save and
   * the reads of its validation): every caller shows the failure of the save itself.
   * @param files current content of every authoring file
   * @param deletedPaths repository relative paths to remove
   * @param commitMessage message the professor wrote for this save
   * @returns the resulting commit
   */
  syncTemplate(
    files: readonly WorkspaceFileDto[],
    deletedPaths: readonly string[],
    commitMessage: string,
  ): Observable<WorkspaceSyncResult> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    if (!commitMessage?.trim()) {
      return throwError(() => new Error('A commit message is required'));
    }
    // The body is the snapshot of this save: a caller that keeps editing the same arrays while the
    // fresh validation runs cannot change what the continuation sends.
    const content = {
      files: files.map(file => ({ ...file })),
      deletedPaths: [...deletedPaths],
      expectedRefs: (this.baselineRefs ?? templateRefsFromHeaders(undefined)).map(ref => ({
        ...ref,
      })),
      commitMessage,
    };
    const fingerprint = JSON.stringify(content);
    // One id per save: every repeat of this request carries it, so the backend answers the
    // stored result instead of committing twice. A new save is a new id, except a manual repeat
    // of a save whose retries ran out with an identical payload.
    const operationId =
      this.unresolvedSave?.fingerprint === fingerprint
        ? this.unresolvedSave.operationId
        : generateUuidV4();
    this.unresolvedSave = { fingerprint, operationId };
    const body: TemplateSyncRequest = { ...content, operationId };
    const path = templateSyncEndpoint(id);
    const quiet = (): RequestOptions => ({
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
    const markRetrying = (): void => this.saveRetrying.set(true);
    return repeatSameSave(
      () => this.writeJson<WorkspaceSyncResult | TemplateSavePending>('POST', path, body, quiet()),
      TEMPLATE_SYNC_RETRY_BUDGET_MS,
      markRetrying,
    ).pipe(
      switchMap(result => {
        if (!('validationId' in result)) return of(result);
        this.unresolvedSave = { fingerprint, operationId: result.operationId };
        const validationEndpoint =
          this.challenge.value()?.type === ChallengeType.Refactoring
            ? refactoringPreviewEndpoint(id, result.validationId)
            : bugFixPreviewEndpoint(id, result.validationId);
        return timer(0, 4000).pipe(
          exhaustMap(() => this.httpService.get<BugFixPreview>(validationEndpoint, quiet())),
          filter(validation => validation.status !== 'PENDING'),
          take(1),
          timeout({ first: 330_000 }),
          switchMap(() =>
            repeatSameSave(
              () =>
                this.writeJson<WorkspaceSyncResult>(
                  'POST',
                  path,
                  { ...body, operationId: result.operationId },
                  quiet(),
                ),
              TEMPLATE_SYNC_RETRY_BUDGET_MS,
              markRetrying,
            ),
          ),
          catchError((failure: unknown) => {
            if (failure instanceof TimeoutError) {
              return throwError(
                () =>
                  new ChallengeAuthoringWriteError(408, 'Save validation timed out', {
                    code: 'PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT',
                    type: undefined,
                    title: undefined,
                    detail: undefined,
                    retryAfter: undefined,
                  }),
              );
            }
            return throwError(() =>
              failure instanceof WriteHttpError
                ? failure
                : this.toWriteError(failure, 'Save validation'),
            );
          }),
        );
      }),
      finalize(() => this.saveRetrying.set(false)),
      tap({
        next: () => (this.unresolvedSave = undefined),
        error: (failure: unknown) => {
          // Only an answer that says nothing about whether the save landed keeps its id.
          if (!isRepeatableSaveFailure(failure)) this.unresolvedSave = undefined;
        },
      }),
    );
  }

  // The practical-challenge backend travels snake_case on the wire (org
  // convention), so every call goes through the shared case-converter
  // interceptor: this code keeps camelCase. Requests still go through
  // `HttpGenericService`, so the auth interceptor applies too. Failures are
  // normalized back to a ChallengeAuthoringWriteError so callers keep branching
  // on 400/409.
  private writeJson<T>(
    method: 'POST' | 'PATCH',
    path: string,
    body: unknown,
    options?: RequestOptions,
  ): Observable<T> {
    const operation = `${method} ${path}`;
    const request$ =
      method === 'POST'
        ? this.httpService.post<T>(path, body, options)
        : this.httpService.patch<T>(path, body, options);
    return request$.pipe(
      timeout({ first: 330_000 }),
      catchError(error => throwError(() => this.toWriteError(error, operation))),
      map(value => {
        if (value === null || value === undefined) {
          throw new WriteHttpResponseError('empty-body', operation);
        }
        return value;
      }),
    );
  }

  /**
   * Maps a failed request to the feature's write error via the shared
   * normalizer, keeping the HTTP status callers branch on.
   * @param error rejection from an `HttpGenericService` call
   * @param operation description of the request for diagnostics
   * @returns the write error surfaced to callers
   */
  private toWriteError(
    error: unknown,
    operation: string,
  ): ChallengeAuthoringWriteError | WriteHttpResponseError {
    if (error instanceof TimeoutError) {
      return new ChallengeAuthoringWriteError(
        408,
        'The authoring request exceeded its waiting time',
      );
    }
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new ChallengeAuthoringWriteError(status, message, details),
    );
  }
}

/**
 * Error thrown by the temporary fetch-based write path when the backend
 * responds with a non-2xx status. Carries the HTTP status so callers can branch
 * on `400` (incomplete content, with the missing pieces in the body) or `409`
 * without depending on Angular's HttpErrorResponse, which this path does not
 * produce.
 */
export class ChallengeAuthoringWriteError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'ChallengeAuthoringWriteError';
  }
}
