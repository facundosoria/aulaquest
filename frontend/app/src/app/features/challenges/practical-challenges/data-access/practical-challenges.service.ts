import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';

import { AttemptLifecycleResponse } from '../../types/challenge-response';
import {
  AttemptDetail,
  AttemptOpenContext,
  EvaluationResult,
  PracticalChallengeDetail,
  SubmitResult,
  TutorMessageRequest,
  TutorMaterialsResponse,
  TutorMessageResponse,
  TutorSessionResponse,
  WorkspaceFileDto,
  WorkspaceSyncRequest,
  WorkspaceSyncResult,
  WorkspaceVersion,
} from './practical-challenges.models';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/**
 * API path of the practical-challenge microservice. `HttpGenericService`
 * prefixes it with `environment.apiUrl` (`/api`), and the dev proxy / gateway
 * routes it to the service.
 */
export const PRACTICAL_CHALLENGE_API_PATH = '/practical-challenge';

/**
 * Branch of the student repository that holds the original files generated from
 * the challenge template. Manual saves commit to the attempt branch, so the
 * default branch of the repository stays at the original content.
 */
export const ORIGINAL_FILES_REF = 'main';

/**
 * Builds the endpoint that retrieves an attempt context by attempt id.
 * @param intentoId attempt identifier
 * @returns the attempt endpoint
 */
export const attemptEndpoint = (intentoId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${intentoId}`;

/**
 * Builds the endpoint that retrieves the editor files of an attempt Git
 * workspace, projected to the editor root only.
 * @param intentoId attempt identifier
 * @returns the workspace files endpoint
 */
export const workspaceFilesEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/workspace/files`;

/**
 * Builds the endpoint that commits a manual save on the attempt branch.
 * @param intentoId attempt identifier
 * @returns the workspace sync endpoint
 */
export const workspaceSyncEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/workspace/sync`;

/**
 * Builds the endpoint that retrieves saved workspace versions, newest first.
 * @param intentoId attempt identifier
 * @param limit optional maximum number of versions
 * @returns the workspace versions endpoint
 */
export const workspaceVersionsEndpoint = (intentoId: string, limit?: number): string => {
  const endpoint = `${attemptEndpoint(intentoId)}/workspace/versions`;
  return limit === undefined ? endpoint : `${endpoint}?limit=${limit}`;
};

/**
 * Builds the endpoint that commits, freezes and dispatches the delivered
 * attempt for evaluation.
 * @param intentoId attempt identifier
 * @returns the attempt submit endpoint
 */
export const workspaceSubmitEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/submit`;

/**
 * Builds the endpoint that retrieves the correction of a submitted attempt. It
 * is polled until the evaluation reaches a final status.
 * @param intentoId attempt identifier
 * @returns the attempt correction endpoint
 */
export const attemptResultEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/correction`;

/**
 * Builds the endpoint that triggers the evaluation of a submitted attempt. The
 * submission endpoint only freezes the attempt, so the workspace asks the
 * engine to evaluate the delivered snapshot explicitly.
 * @returns the engine evaluation endpoint
 */
export const engineEvaluationEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/engine/evaluate`;

/**
 * Builds the endpoint that sends a question to the tutor session associated
 * with an attempt.
 * @param intentoId attempt identifier
 * @returns the tutor messages endpoint
 */
export const tutorMessagesEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/tutor/messages`;

/**
 * Builds the endpoint that lists the course material the student can choose
 * for the tutor of an attempt.
 * @param intentoId attempt identifier
 * @returns the tutor materials endpoint
 */
export const tutorMaterialsEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/tutor/materials`;

/**
 * Builds the endpoint that retrieves or initializes the tutor session associated
 * with an attempt.
 * @param intentoId attempt identifier
 * @returns the tutor session endpoint
 */
export const tutorSessionEndpoint = (intentoId: string): string =>
  `${attemptEndpoint(intentoId)}/tutor/session`;

/**
 * Builds the endpoint that retrieves a practical challenge by id.
 * @param desafioId challenge identifier
 * @returns the challenge endpoint
 */
export const challengeEndpoint = (desafioId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/challenges/${desafioId}`;

/**
 * Access to the practical-challenge attempt context.
 *
 * Reads are declarative `httpResource` queries: the attempt context, the
 * challenge resource and the editor files of the attempt Git workspace. The
 * attempt is created upstream (Motor de desafíos) and this service only retrieves it.
 */
@Injectable({ providedIn: 'root' })
export class PracticalChallengesService {
  private readonly httpService = inject(HttpGenericService);
  private readonly attemptId = signal<string | undefined>(undefined);
  private readonly challengeId = signal<string | undefined>(undefined);

  /**
   * Attempt whose evaluation result is being polled, or undefined while no
   * polling is active. It gates the result resource so a missing endpoint is
   * never requested before the attempt is submitted.
   */
  private readonly resultAttemptId = signal<string | undefined>(undefined);

  /**
   * Attempt context resource. Disabled while no attempt id is selected.
   */
  readonly attempt = this.httpService.resource<AttemptDetail>(() => {
    const intentoId = this.attemptId();
    return intentoId ? attemptEndpoint(intentoId) : undefined;
  });

  /**
   * Challenge modality/resource resource. Disabled while no challenge id is
   * selected.
   */
  readonly challenge = this.httpService.resource<PracticalChallengeDetail>(() => {
    const desafioId = this.challengeId();
    return desafioId ? challengeEndpoint(desafioId) : undefined;
  });

  /**
   * Editor files of the attempt Git workspace. Enabled only once the attempt
   * context has been loaded, so a missing attempt never triggers a workspace
   * read.
   */
  readonly files = this.httpService.resource<WorkspaceFileDto[]>(() => {
    if (!this.attempt.hasValue()) {
      return undefined;
    }
    const intentoId = this.attemptId();
    return intentoId ? workspaceFilesEndpoint(intentoId) : undefined;
  });

  /**
   * Evaluation result of the submitted attempt. Disabled until result polling
   * is started, so an attempt still in progress never queries the endpoint.
   */
  readonly result = this.httpService.resource<EvaluationResult>(() => {
    const intentoId = this.resultAttemptId();
    return intentoId ? attemptResultEndpoint(intentoId) : undefined;
  });

  /**
   * Selects the attempt and challenge to load. Repeated selections of the same
   * identifiers are safe: they resolve to the same single context.
   * @param context opening identifiers to select
   */
  select(context: AttemptOpenContext): void {
    this.attemptId.set(context.intentoId);
    this.challengeId.set(context.desafioId);
  }

  /**
   * Attempt context of the attempt the caller chooses, independent of the one selected with
   * {@link select}. Pages that only know the attempt id (the launch page) use it to read the
   * challenge title and statement without touching the workspace selection. Call it from an
   * injection context, like any `httpResource`. Its failure is not toasted: every caller shows
   * its own error (the inline attempt callout, the launch brief) or falls back on its own.
   * @param attemptId attempt to read, or undefined to keep the resource idle
   * @returns the attempt detail resource
   */
  attemptContextResource(
    attemptId: () => string | undefined,
  ): HttpResourceRef<AttemptDetail | undefined> {
    return this.httpService.resource<AttemptDetail>(() => {
      const id = attemptId();
      return id ? { url: attemptEndpoint(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * Challenge detail of the challenge the caller chooses, independent of the one selected with
   * {@link select}. Call it from an injection context. Its failure is not toasted: every caller
   * shows its own notice (the statement callout of the launch brief) or falls back on its own.
   * @param challengeId challenge to read, or undefined to keep the resource idle
   * @returns the challenge detail resource
   */
  challengeContextResource(
    challengeId: () => string | undefined,
  ): HttpResourceRef<PracticalChallengeDetail | undefined> {
    return this.httpService.resource<PracticalChallengeDetail>(() => {
      const id = challengeId();
      return id ? { url: challengeEndpoint(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * Motor's lifecycle read of an attempt: the identity truth while Practical has no row yet, and
   * the only truth for the technical compensation of an aborted attempt. Preparation phase detail
   * still comes from Practical's session status once it answers. It is quiet: the launch page
   * shows its own reason and never a toast. Call it from an injection context, like any
   * `httpResource`.
   * @param challengeId challenge of the attempt, or undefined while unknown
   * @param attemptId attempt to read, or undefined to keep the resource idle
   * @returns the lifecycle resource
   */
  attemptLifecycleResource(
    challengeId: () => string | undefined,
    attemptId: () => string | undefined,
  ): HttpResourceRef<AttemptLifecycleResponse | undefined> {
    return this.httpService.resource<AttemptLifecycleResponse>(() => {
      const challenge = challengeId();
      const attempt = attemptId();
      if (!challenge || !attempt) {
        return undefined;
      }
      return {
        url:
          `/engine-challenge/challenges/${encodeURIComponent(challenge)}` +
          `/intentos/${encodeURIComponent(attempt)}`,
        context: skipErrorToast(),
      };
    });
  }

  /**
   * Reloads the resources, used by the transient-error retry action.
   */
  reload(): void {
    this.attempt.reload();
    this.challenge.reload();
    this.files.reload();
  }

  /**
   * Starts polling the evaluation result of the selected attempt. It only
   * enables the result resource; the polling cadence is owned by the caller.
   */
  startResultPolling(): void {
    const intentoId = this.attemptId();
    if (intentoId) {
      this.resultAttemptId.set(intentoId);
    }
  }

  /**
   * Stops polling the evaluation result, disabling the result resource.
   */
  stopResultPolling(): void {
    this.resultAttemptId.set(undefined);
  }

  /**
   * Re-fetches the evaluation result, used by the polling loop while the
   * evaluation is still pending.
   */
  reloadResult(): void {
    if (this.resultAttemptId() !== undefined) {
      this.result.reload();
    }
  }

  /**
   * Reads the original files of the attempt, from the default branch of the
   * student repository, which holds the content generated from the challenge
   * template before any save.
   * @returns the original files under the editor root
   */
  originalFiles(): Observable<WorkspaceFileDto[]> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    // The workspace says a failed reset itself (resetError).
    return this.httpService.get<WorkspaceFileDto[]>(
      `${workspaceFilesEndpoint(intentoId)}?ref=${ORIGINAL_FILES_REF}`,
      { context: skipErrorToast() },
    );
  }

  /**
   * Commits a manual save of the given files on the attempt branch.
   * @param files current content of every file in the resolution space
   * @returns the resulting commit
   */
  sync(files: readonly WorkspaceFileDto[]): Observable<WorkspaceSyncResult> {
    return this.write<WorkspaceSyncResult>(workspaceSyncEndpoint, files);
  }

  /**
   * Retrieves saved versions for the selected attempt, newest first. The
   * backend returns version metadata only and enforces attempt ownership.
   * @param limit optional maximum number of versions to retrieve
   * @returns the saved version summaries
   */
  getVersions(limit?: number): Observable<WorkspaceVersion[]> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    return this.httpService.get<WorkspaceVersion[]>(workspaceVersionsEndpoint(intentoId, limit));
  }

  /**
   * Commits the delivered attempt, freezes it and dispatches it for evaluation
   * in a single call. A second submit is rejected by the backend with a 409.
   * @param files final content of every file in the resolution space
   * @returns the resulting commit and the evaluation it triggered
   */
  submit(files: readonly WorkspaceFileDto[]): Observable<SubmitResult> {
    return this.write<SubmitResult>(workspaceSubmitEndpoint, files);
  }

  /**
   * Triggers the engine evaluation of the delivered snapshot again. The submit
   * endpoint already dispatches the first evaluation, so this is only for the
   * manual retry after a failed or exhausted evaluation. The correction is
   * polled through the result resource.
   * @param files final content of every file in the resolution space
   * @returns an observable that completes once the engine accepted the job
   */
  evaluate(files: readonly WorkspaceFileDto[]): Observable<void> {
    const intentoId = this.attemptId();
    const challenge = this.challenge.value();
    if (!intentoId || !challenge) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    const request = {
      submissionId: intentoId,
      challengeId: challenge.id,
      language: challenge.language,
      files,
    };
    return this.writeJson<unknown>(engineEvaluationEndpoint(), request).pipe(map(() => undefined));
  }

  /**
   * Sends a student question and the current workspace context to the tutor of
   * the selected attempt.
   * @param content normalized student question
   * @param currentCode serialized current workspace, when available
   * @param documentIds material chosen by the student; omitted from the body when empty
   * @returns the tutor message accepted by the backend
   */
  sendTutorMessage(
    content: string,
    currentCode?: string,
    documentIds?: readonly string[],
  ): Observable<TutorMessageResponse> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    const request: TutorMessageRequest = {
      content,
      currentCode,
      ...(documentIds && documentIds.length > 0 ? { documentIds } : {}),
    };
    return this.writeJson<TutorMessageResponse>(tutorMessagesEndpoint(intentoId), request);
  }

  /**
   * Lists the course material the student can restrict the tutor to for the
   * selected attempt (its unit and the previous ones).
   * @returns the available material, possibly empty
   */
  getTutorMaterials(): Observable<TutorMaterialsResponse> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    const path = tutorMaterialsEndpoint(intentoId);
    return this.httpService
      .get<TutorMaterialsResponse>(path, { context: skipErrorToast() })
      .pipe(catchError(error => throwError(() => this.toWriteError(error, `GET ${path}`))));
  }

  /**
   * Retrieves the tutor conversation session for the selected attempt.
   * Throws a {@link WorkspaceWriteError} with status 409 if uninitialized.
   * @returns the active tutor session
   */
  getTutorSession(): Observable<TutorSessionResponse> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    const path = tutorSessionEndpoint(intentoId);
    return this.httpService
      .get<TutorSessionResponse>(path)
      .pipe(catchError(error => throwError(() => this.toWriteError(error, `GET ${path}`))));
  }

  /**
   * Initializes or retrieves the tutor conversation session for the selected attempt.
   * Idempotent on the backend: returns the existing session if one already exists,
   * or provisions a new one.
   * @returns the active tutor session
   */
  initTutorSession(): Observable<TutorSessionResponse> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    return this.writeJson<TutorSessionResponse>(tutorSessionEndpoint(intentoId), {});
  }

  /**
   * Ensures an active tutor session exists for the selected attempt.
   * @returns the active tutor session
   */
  ensureTutorSession(): Observable<TutorSessionResponse> {
    return this.initTutorSession();
  }

  private write<T>(
    endpointFor: (intentoId: string) => string,
    files: readonly WorkspaceFileDto[],
  ): Observable<T> {
    const intentoId = this.attemptId();
    if (!intentoId) {
      return throwError(() => new Error('No attempt selected: call select() first'));
    }
    const request: WorkspaceSyncRequest = { files };
    return this.writeJson<T>(endpointFor(intentoId), request);
  }

  // The practical-challenge backend travels snake_case on the wire (org
  // convention), so every call goes through the shared case-converter
  // interceptor: this code keeps camelCase. Requests still go through
  // `HttpGenericService`, so the auth interceptor applies too. Failures are
  // normalized back to a WorkspaceWriteError so callers keep branching on
  // 409/429/400.
  private writeJson<T>(path: string, body: unknown): Observable<T> {
    const operation = `POST ${path}`;
    // Quiet for every caller: the workspace tells each write (save, submit, evaluate, tutor) with
    // the reason the WriteHttpError carries, and check:error-toasts holds every caller to it.
    return this.httpService.post<T>(path, body, { context: skipErrorToast() }).pipe(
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
  ): WorkspaceWriteError | WriteHttpResponseError {
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new WorkspaceWriteError(status, message, details),
    );
  }
}

/**
 * Error thrown by the temporary fetch-based write path when the backend
 * responds with a non-2xx status. Carries the HTTP status so callers can
 * branch on 409 (write conflict, or an attempt already submitted) without
 * depending on Angular's HttpErrorResponse, which this path does not
 * produce.
 */
export class WorkspaceWriteError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'WorkspaceWriteError';
  }
}
