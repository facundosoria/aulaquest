import { Injectable, inject } from '@angular/core';
import {
  TimeoutError,
  catchError,
  defer,
  map,
  of,
  retry,
  switchMap,
  throwError,
  timeout,
  timer,
  type Observable,
} from 'rxjs';

import {
  HttpGenericService,
  errorBody,
  errorCode,
  errorStatus,
  skipErrorToast,
} from '../../../../core/http';
import { pollUntil } from '../../../../core/http/polling';
import { ChallengesService } from '../../../challenges/data-access/challenges.service';
import { PublicationFreezeRejectedError } from '../../../challenges/data-access/publication-freeze-rejected.error';
import type { Challenge, ChallengeType } from '../../../challenges/types/challenge-response';
import type {
  ChallengeContentStatus,
  ChallengeProvisioningStatusResponse,
  TemplateSyncRequest,
} from '../../../challenges/practical-challenges/data-access/challenge-authoring.models';
import {
  ChallengeAuthoringService,
  TEMPLATE_SOURCE_HEADER,
  challengeListEndpoint,
  contentStatusEndpoint,
  templateFilesEndpoint,
  templateRefsFromHeaders,
  templateSyncEndpoint,
} from '../../../challenges/practical-challenges/data-access/challenge-authoring.service';
import type { WorkspaceFileDto } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import { isChallengeProvisioningConflict } from '../../../challenges/practical-challenges/data-access/challenge-provisioning.poller';
import { CONTENTS_PATH } from '../../../challenges/theoretical-challenges/data-access/content-catalog.service';
import type {
  ComposedContent,
  ComposeContentRequest,
} from '../../../challenges/theoretical-challenges/data-access/content-catalog.models';
import { COHORT_PARAM } from '../../../challenges/theoretical-challenges/data-access/course-bank';
import type {
  TheoryItem,
  TheoryItemRequest,
} from '../../../challenges/theoretical-challenges/data-access/theory-bank.models';
import { ITEMS_PATH } from '../../../challenges/theoretical-challenges/data-access/theory-bank.service';
import type {
  BackendNodeResponse,
  BackendRoadmapResponse,
  BackendSyncJobResponse,
} from '../../../roadmap/data-access/roadmap-http/backend-roadmap.dto';
import type { CourseContentCreated, CreateCourseContentRequest } from '../course-content.models';

import type {
  CourseImportMotorBody,
  PracticalChallengeCreateBody,
  RoadmapNodeCreateBody,
} from './course-import.mapper';
import type { CourseImportTemplateBase } from './course-import.template';

/** Header of the Idempotency-Key the backend reads on the create endpoints. */
const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';

/** Headers that make a GitHub material create idempotent per (import, material ref). */
const COURSE_IMPORT_ID_HEADER = 'X-Course-Import-Id';
const COURSE_IMPORT_MATERIAL_REF_HEADER = 'X-Course-Import-Material-Ref';

/** Roadmap endpoints are served under this prefix; the same one the Roadmap adapter uses. */
const ROADMAP_PATH = '/roadmap';

/** Polling of the asynchronous sync job: one second, up to five minutes. */
const SYNC_POLL_MS = 1000;
const SYNC_MAX_POLLS = 300;
const SYNC_TIMEOUT_MS = 300_000;

/** Longest a practical publication waits for its repository and for the Motor to accept it. */
export const COURSE_IMPORT_PRACTICAL_PUBLISH_TIMEOUT_MS = 15 * 60_000;

/** Provisioning reads: first wait and longest wait. */
export const COURSE_IMPORT_PROVISIONING_POLL_INITIAL_MS = 2000;
export const COURSE_IMPORT_PROVISIONING_POLL_MAX_MS = 5000;

/** Publish retries while the Motor has not yet confirmed the content: first wait and longest wait. */
export const COURSE_IMPORT_PUBLISH_RETRY_INITIAL_MS = 3000;
export const COURSE_IMPORT_PUBLISH_RETRY_MAX_MS = 10_000;

const BACKOFF_FACTOR = 1.5;

/** 404 answers right after the creation that are still waited out (the status row may lag). */
const MAX_PROVISIONING_NOT_FOUND = 5;

/** Wait of the nth retry: grows by a factor from `initialMs`, never past `maxMs`. */
function backoff(initialMs: number, maxMs: number, attempt: number): number {
  return Math.min(maxMs, Math.round(initialMs * BACKOFF_FACTOR ** attempt));
}

/** Envelope of the Roadmap responses: the payload sits under `data`. */
export interface CourseImportRoadmapEnvelope {
  readonly data: BackendRoadmapResponse;
}

/** Why a section was left without a recovery node by the reconcile (roadmap contract). */
export type CourseImportRecoverySkipReason =
  'has-recovery' | 'no-published-challenge' | 'section-hidden' | 'courses-unavailable';

/** Answer of the recovery reconcile, after the case converter (sections keep their roadmap ids). */
export interface CourseImportRecoveryReconcileResponse {
  readonly created: number;
  readonly jobs: number;
  readonly skipped: readonly {
    readonly sectionId: string;
    readonly reason: CourseImportRecoverySkipReason;
  }[];
}

/** Longest the best-effort reconcile is waited for. */
const RECONCILE_TIMEOUT_MS = 60_000;

/** Envelope of the asynchronous sync job. */
export interface CourseImportSyncJobEnvelope {
  readonly data: BackendSyncJobResponse;
}

/** Envelope of a created roadmap node: the payload sits under `data`. */
export interface CourseImportNodeEnvelope {
  readonly data: BackendNodeResponse;
}

/**
 * Body of a CONTENT node created after the import; its material is linked by `linkNodeContent`. The
 * node is created unavailable: the roadmap refuses an available CONTENT node that has no material
 * or resource URL yet (`ROADMAP_CONTENT_REQUIRED`), so `setNodeAvailable` enables it once linked.
 */
export interface ContentNodeCreateBody {
  readonly type: 'CONTENT';
  readonly name: string;
  readonly sortOrder: number;
  readonly mandatory: true;
  readonly available: false;
}

/**
 * A practical challenge the Motor refuses to publish yet: its publication freeze was rejected, or the
 * status change was answered with a client error, because its template or hidden tests are missing or
 * its provisioning did not finish. It is work for the professor, not a failure of the import.
 * `baselinePending` tells that the wait is for the bug-fix or refactoring baseline run, not the template.
 */
export class CoursePublishNotReadyError extends Error {
  constructor(
    readonly reason: unknown,
    readonly baselinePending = false,
  ) {
    super('The challenge is not ready to be published');
    this.name = 'CoursePublishNotReadyError';
  }
}

/**
 * A practical challenge the Motor refuses to publish for a reason waiting will not fix: its template
 * version is pending, its content is incomplete, or its freeze was rejected with another diagnostic.
 * The publication is not repeated; the teacher fixes the challenge and publishes it again.
 */
export class CoursePublishRefusedError extends Error {
  /** @param code the backend diagnostic or problem code that refused the publication */
  constructor(readonly code: string) {
    super('The challenge publication was refused');
    this.name = 'CoursePublishRefusedError';
  }
}

/**
 * The template of a practical challenge is still the base snapshot, or its `main` commit is not
 * served yet: the repository is not really READY for its content, so the step waits for a new run.
 */
export class CoursePracticalTemplateNotReadyError extends Error {
  constructor() {
    super('The practical challenge template is not served yet');
    this.name = 'CoursePracticalTemplateNotReadyError';
  }
}

/**
 * The repository of a practical challenge could not be provisioned: the backend marked it FAILED and
 * it cannot be retried, or it failed again after the one retry the import makes.
 */
export class CoursePracticalProvisioningFailedError extends Error {
  constructor(readonly errorCode: string | null) {
    super('The practical challenge repository could not be provisioned');
    this.name = 'CoursePracticalProvisioningFailedError';
  }
}

/**
 * The template branches moved while the template was being loaded, and the files that are there are
 * not the document's. The base is stale: the run must read it again, so nothing is rotated.
 */
export class CoursePracticalTemplateStaleError extends Error {
  constructor() {
    super('The practical challenge template changed while it was being loaded');
    this.name = 'CoursePracticalTemplateStaleError';
  }
}

/**
 * Sha of a branch that does not exist. The backend reads a missing ref as this value, so a missing
 * `tests` branch is sent as it is. A missing `main` is never sent: a READY repository has one.
 */
const NO_COMMIT_SHA = '0'.repeat(40);

/** Statuses that are an answer about the identity or the pace, not about the content. */
const NOT_A_CONTENT_REFUSAL: ReadonlySet<number> = new Set([401, 403, 429]);

/** Freeze diagnostic of a template whose provisioning has not finished: waiting can fix it. */
const TEMPLATE_NOT_PROVISIONED = 'TEMPLATE_NOT_PROVISIONED';

/**
 * Freeze diagnostic of a bug-fix or refactoring practical whose baseline run is still pending right
 * after it turned READY: waiting can fix it.
 */
const BASELINE_NOT_READY = 'BASELINE_NOT_READY';

/** Freeze diagnostics that waiting can fix. A freeze with any other diagnostic is not transient. */
const WAITING_DIAGNOSTICS: ReadonlySet<string> = new Set([
  TEMPLATE_NOT_PROVISIONED,
  BASELINE_NOT_READY,
]);

/** Motor's code for a challenge that cannot be published because something is missing. */
const ENGINE_CHALLENGE_INCOMPLETE = 'ENGINE_CHALLENGE_INCOMPLETE';

/** `params.reason` of an incomplete challenge that has no academic material linked. */
const CHALLENGE_MATERIAL_MISSING = 'CHALLENGE_MATERIAL_MISSING';

/** Code a freeze refusal carries when it has no diagnostic of its own. */
const PUBLICATION_FREEZE_REJECTED = 'PUBLICATION_FREEZE_REJECTED';

/**
 * One method per remote step of a course import. Each call takes the Idempotency-Key of its step (see
 * `idempotencyKey`), so a retry of a call that already succeeded is a replay, not a duplicate. The
 * practical provisioning has no key: it is idempotent by its challenge id.
 *
 * The global error toast is skipped: the orchestrator reports each failure on its element.
 */
@Injectable({ providedIn: 'root' })
export class CourseImportStepsClient {
  private readonly httpService = inject(HttpGenericService);
  private readonly challenges = inject(ChallengesService);
  private readonly authoring = inject(ChallengeAuthoringService);

  /**
   * Step `github:{ref}`: publishes a GITHUB_REPO material in its section. Courses resolves the step
   * itself, so the front does not record it. The call is idempotent per (import, material ref): the
   * import id and the material ref travel in headers, not in an Idempotency-Key.
   * @param cohortId the course cohort
   * @param body the content (type GITHUB_REPO, its section and its URL)
   * @param importId the import the material belongs to
   * @param materialRef the material ref inside the document
   */
  createGithubContent(
    cohortId: string,
    body: CreateCourseContentRequest,
    importId: string,
    materialRef: string,
  ): Observable<CourseContentCreated> {
    return this.httpService.post<CourseContentCreated, CreateCourseContentRequest>(
      `/course/course-cohorts/${encodeURIComponent(cohortId)}/contents`,
      body,
      {
        headers: {
          [COURSE_IMPORT_ID_HEADER]: importId,
          [COURSE_IMPORT_MATERIAL_REF_HEADER]: materialRef,
        },
        context: skipErrorToast(),
      },
    );
  }

  /**
   * Calls the roadmap sync of the course, which reconciles the roadmap units with the course
   * sections. It is not a Courses step, so the front never records it.
   * @param cohortId the course cohort
   * @param key the Idempotency-Key of the call
   */
  syncRoadmap(cohortId: string, key: string): Observable<CourseImportRoadmapEnvelope> {
    // The sync is queued: poll the job and, when it finishes, read the reconciled roadmap.
    return this.httpService
      .post<CourseImportSyncJobEnvelope, Record<string, never>>(
        `${ROADMAP_PATH}/courses/${encodeURIComponent(cohortId)}/sections/sync`,
        {},
        this.keyed(key),
      )
      .pipe(
        map(envelope => envelope.data),
        switchMap(job => this.awaitRoadmapSync(cohortId, job)),
        switchMap(() =>
          this.httpService.get<CourseImportRoadmapEnvelope>(
            `${ROADMAP_PATH}/courses/${encodeURIComponent(cohortId)}`,
            { context: skipErrorToast() },
          ),
        ),
      );
  }

  /**
   * Asks the roadmap to create the recovery nodes the asynchronous provisioning missed. Best effort:
   * the caller treats any failure as a warning. No body, and re-running it is harmless.
   * @param cohortId the course cohort
   */
  reconcileRecovery(cohortId: string): Observable<CourseImportRecoveryReconcileResponse> {
    return this.httpService
      .post<CourseImportRecoveryReconcileResponse, Record<string, never>>(
        `${ROADMAP_PATH}/courses/${encodeURIComponent(cohortId)}/recovery/reconcile`,
        {},
        { context: skipErrorToast() },
      )
      .pipe(timeout(RECONCILE_TIMEOUT_MS));
  }

  /** Waits for the sync job; a failed job becomes an error with its status and code. */
  private awaitRoadmapSync(
    cohortId: string,
    job: BackendSyncJobResponse,
  ): Observable<BackendSyncJobResponse> {
    if (job.status === 'FAILED') return this.failedSyncJob(job);
    if (job.status === 'DONE') return of(job);
    return pollUntil(
      () =>
        this.httpService
          .get<CourseImportSyncJobEnvelope>(
            `${ROADMAP_PATH}/courses/${encodeURIComponent(cohortId)}/sections/sync/${job.id}`,
            { context: skipErrorToast() },
          )
          .pipe(map(envelope => envelope.data)),
      current => current.status === 'QUEUED' || current.status === 'RUNNING',
      {
        intervalMs: SYNC_POLL_MS,
        maxPolls: SYNC_MAX_POLLS,
        timeoutMs: SYNC_TIMEOUT_MS,
        timeoutValue: () => job,
      },
    ).pipe(
      switchMap(current =>
        current.status === 'DONE' ? of(current) : this.failedSyncJob(current, true),
      ),
    );
  }

  /** Failed job as an error the orchestrator can report with its code. */
  private failedSyncJob(
    job: BackendSyncJobResponse,
    timedOut = false,
  ): Observable<BackendSyncJobResponse> {
    const status = timedOut ? (job.lastErrorStatus ?? 504) : (job.lastErrorStatus ?? 500);
    const code = timedOut
      ? (job.lastErrorCode ?? 'SYNC_TIMEOUT')
      : (job.lastErrorCode ?? 'INTERNAL_ERROR');
    return throwError(() => Object.assign(new Error('Roadmap sync failed'), { status, code }));
  }

  /**
   * Step `challenge:{ref}`: creates the challenge in the Motor, as a draft.
   * @param body the Motor body, with `autoPublish: false`
   * @param key the Idempotency-Key of the step
   */
  createChallenge(body: CourseImportMotorBody, key: string): Observable<Challenge> {
    return this.httpService.post<Challenge, CourseImportMotorBody>(
      '/engine-challenge/challenges',
      body,
      this.keyed(key),
    );
  }

  /**
   * Step `theory-item:{questionRef}`: creates one question in the bank of the course.
   * @param cohortId the course cohort the question belongs to
   * @param body the question
   * @param key the Idempotency-Key of the step
   */
  createTheoryItem(cohortId: string, body: TheoryItemRequest, key: string): Observable<TheoryItem> {
    return this.httpService.post<TheoryItem, TheoryItemRequest>(ITEMS_PATH, body, {
      ...this.keyed(key),
      params: { [COHORT_PARAM]: cohortId },
    });
  }

  /**
   * Step `theory-content:{ref}`: composes the quiz of a Motor challenge from its items.
   * @param body the composition: the challenge, the items in order and the course
   * @param key the Idempotency-Key of the step
   */
  composeTheoryContent(body: ComposeContentRequest, key: string): Observable<ComposedContent> {
    return this.httpService.post<ComposedContent, ComposeContentRequest>(
      CONTENTS_PATH,
      body,
      this.keyed(key),
    );
  }

  /**
   * Step `practical:{ref}`: provisions the practical challenge for the Motor challenge. Idempotent by
   * the challenge id, so it has no Idempotency-Key.
   * @param body the body of the practical creation
   */
  createPracticalChallenge(body: PracticalChallengeCreateBody): Observable<unknown> {
    return this.httpService.post<unknown, PracticalChallengeCreateBody>(
      challengeListEndpoint(),
      body,
      { context: skipErrorToast() },
    );
  }

  /**
   * Step `roadmap-node:{ref}`: places the challenge as a node of its unit's roadmap section.
   * @param roadmapSectionId the roadmap section (not the course section) of the unit
   * @param body the node
   * @param key the Idempotency-Key of the step
   */
  createRoadmapNode(
    roadmapSectionId: string,
    body: RoadmapNodeCreateBody,
    key: string,
  ): Observable<CourseImportNodeEnvelope> {
    return this.httpService.post<CourseImportNodeEnvelope, RoadmapNodeCreateBody>(
      `${ROADMAP_PATH}/sections/${encodeURIComponent(roadmapSectionId)}/nodes`,
      body,
      this.keyed(key),
    );
  }

  /**
   * Post-import, not a Courses step: places a material (link, video or file) as a CONTENT node of a
   * roadmap section (a unit or one of its subsections). The material is linked on its own call, see
   * `linkNodeContent`.
   * @param roadmapSectionId the roadmap section of the course section that holds the material
   * @param body the node
   * @param key the Idempotency-Key of the call
   */
  createContentNode(
    roadmapSectionId: string,
    body: ContentNodeCreateBody,
    key: string,
  ): Observable<CourseImportNodeEnvelope> {
    return this.httpService.post<CourseImportNodeEnvelope, ContentNodeCreateBody>(
      `${ROADMAP_PATH}/sections/${encodeURIComponent(roadmapSectionId)}/nodes`,
      body,
      this.keyed(key),
    );
  }

  /**
   * Links a CONTENT node to the material Courses holds for it (`PATCH /roadmap/nodes/{id}/content`).
   * @param nodeId the roadmap node
   * @param contentId the Courses content (link, video or file) the node shows
   */
  linkNodeContent(nodeId: string, contentId: string): Observable<unknown> {
    return this.httpService.patch<unknown, { contentId: string }>(
      `${ROADMAP_PATH}/nodes/${encodeURIComponent(nodeId)}/content`,
      { contentId },
      { context: skipErrorToast() },
    );
  }

  /**
   * Makes a node startable (`PATCH /roadmap/nodes/{id}/availability`). A CONTENT node is enabled only
   * after its material is linked.
   * @param nodeId the roadmap node
   */
  setNodeAvailable(nodeId: string): Observable<unknown> {
    return this.httpService.patch<unknown, { available: true }>(
      `${ROADMAP_PATH}/nodes/${encodeURIComponent(nodeId)}/availability`,
      { available: true },
      { context: skipErrorToast() },
    );
  }

  /**
   * Reads the roadmap of the course, with its sections, subsections and their nodes. Used after the
   * import to place the materials and to skip the ones that already have a node.
   * @param cohortId the course cohort
   */
  readRoadmap(cohortId: string): Observable<BackendRoadmapResponse> {
    return this.httpService
      .get<CourseImportRoadmapEnvelope>(`${ROADMAP_PATH}/courses/${encodeURIComponent(cohortId)}`, {
        context: skipErrorToast(),
      })
      .pipe(map(envelope => envelope.data));
  }

  /**
   * Step `publish:{ref}`: publishes the challenge in the Motor. The roadmap node is created on and
   * opens by itself once the challenge is published, so nothing touches the node here. Every call is
   * repeatable: the status change of a practical freezes its publication first (see
   * `ChallengesService.updateChallengeStatus`); when it is refused but the challenge is already
   * PUBLISHED (an earlier attempt got that far) the step is done.
   *
   * A practical is published only once its repository is READY (see `awaitRepository`). A refusal
   * that waiting can fix (the template is not provisioned yet) is asked again, up to the deadline
   * (`COURSE_IMPORT_PRACTICAL_PUBLISH_TIMEOUT_MS`); any other refusal stops at once.
   * @param challengeId the Motor challenge
   * @param type its type, which decides whether a publication freeze is asked and whether it is retried
   * @throws CoursePublishNotReadyError when a practical is still not provisioned at the deadline
   * @throws CoursePublishRefusedError when the Motor refuses the publication for a reason waiting will not fix
   */
  publishChallenge(challengeId: string, type: ChallengeType): Observable<void> {
    return type === 'PRACTICAL'
      ? this.publishPractical(challengeId, type)
      : this.publishOnce(challengeId, type);
  }

  /**
   * Waits until the repository of a practical challenge is READY: polls its provisioning status and
   * retries a retryable failure once. Fails with `CoursePublishNotReadyError` at the deadline.
   * @param challengeId the Motor challenge
   * @throws CoursePracticalProvisioningFailedError when its repository cannot be provisioned
   */
  awaitRepository(challengeId: string): Observable<void> {
    return this.awaitProvisioned(challengeId).pipe(
      timeout({ first: COURSE_IMPORT_PRACTICAL_PUBLISH_TIMEOUT_MS }),
      catchError((error: unknown) =>
        error instanceof TimeoutError
          ? throwError(() => new CoursePublishNotReadyError(error))
          : throwError(() => error),
      ),
    );
  }

  /**
   * Reads the base template of a practical challenge with the commits it is served at. A snapshot,
   * or a read without a `main` commit, is not the repository yet: it fails with
   * `CoursePracticalTemplateNotReadyError`. A missing `tests` commit is the branch not existing.
   * @param challengeId the Motor challenge
   * @throws CoursePracticalTemplateNotReadyError when the template is not served yet
   */
  getTemplateFiles(challengeId: string): Observable<CourseImportTemplateBase> {
    return this.httpService
      .getResponse<WorkspaceFileDto[]>(templateFilesEndpoint(challengeId), {
        context: skipErrorToast(),
      })
      .pipe(
        map(response => {
          const [main, tests] = templateRefsFromHeaders(response.headers);
          const snapshot =
            response.headers.get(TEMPLATE_SOURCE_HEADER)?.toUpperCase() === 'SNAPSHOT';
          if (snapshot || main.sha === null) throw new CoursePracticalTemplateNotReadyError();
          return {
            files: response.body ?? [],
            mainSha: main.sha,
            testsSha: tests.sha ?? NO_COMMIT_SHA,
          };
        }),
      );
  }

  /**
   * Commits the template files of a practical challenge over the commits they were read at. The
   * backend answers a stale commit with 409; the caller reads the template again.
   * @param challengeId the Motor challenge
   * @param body the composed files, the expected commits and the operation id
   */
  syncTemplate(challengeId: string, body: TemplateSyncRequest): Observable<void> {
    return this.httpService
      .post<unknown, TemplateSyncRequest>(templateSyncEndpoint(challengeId), body, {
        context: skipErrorToast(),
      })
      .pipe(map((): void => undefined));
  }

  /**
   * Reads whether the authoring content of a practical challenge is complete, and what is missing.
   * @param challengeId the Motor challenge
   */
  contentStatus(challengeId: string): Observable<ChallengeContentStatus> {
    return this.httpService.get<ChallengeContentStatus>(contentStatusEndpoint(challengeId), {
      context: skipErrorToast(),
    });
  }

  /**
   * Archives a challenge the import created and no longer uses, such as a life recovery challenge
   * from a document written before the roadmap took over recovery nodes. A challenge already
   * ARCHIVED (an earlier run got that far) counts as archived.
   * @param challengeId the Motor challenge
   * @param type its type
   */
  archiveChallenge(challengeId: string, type: ChallengeType): Observable<void> {
    return this.challenges
      .updateChallengeStatus(
        challengeId,
        'ARCHIVED',
        undefined,
        { context: skipErrorToast() },
        type,
      )
      .pipe(
        map((): void => undefined),
        catchError((error: unknown) =>
          this.challenges.getChallenge(challengeId, { context: skipErrorToast() }).pipe(
            catchError(() => throwError(() => error)),
            switchMap(current =>
              current.status === 'ARCHIVED' ? of(undefined) : throwError(() => error),
            ),
          ),
        ),
      );
  }

  private publishOnce(challengeId: string, type: ChallengeType): Observable<void> {
    return (
      this.challenges
        // The import asks again itself while the template or the baseline is not ready, so the service does not wait.
        .updateChallengeStatus(challengeId, 'PUBLISHED', undefined, undefined, type, false)
        .pipe(
          map((): void => undefined),
          catchError((error: unknown) => this.publishedOrRefused(challengeId, type, error)),
        )
    );
  }

  /**
   * Publishes a practical, asking again while its template or its baseline is not ready, up to the
   * deadline. At the deadline the last wait is reported, so a baseline still running keeps its own text.
   */
  private publishPractical(challengeId: string, type: ChallengeType): Observable<void> {
    return defer(() => {
      let lastWait: CoursePublishNotReadyError | null = null;
      return this.publishOnce(challengeId, type).pipe(
        retry({
          delay: (error: unknown, count: number) => {
            if (!(error instanceof CoursePublishNotReadyError)) return throwError(() => error);
            lastWait = error;
            return timer(
              backoff(
                COURSE_IMPORT_PUBLISH_RETRY_INITIAL_MS,
                COURSE_IMPORT_PUBLISH_RETRY_MAX_MS,
                count - 1,
              ),
            );
          },
        }),
        timeout({ first: COURSE_IMPORT_PRACTICAL_PUBLISH_TIMEOUT_MS }),
        catchError((error: unknown) =>
          error instanceof TimeoutError
            ? throwError(() => lastWait ?? new CoursePublishNotReadyError(error))
            : throwError(() => error),
        ),
      );
    });
  }

  /**
   * Polls the provisioning status until READY. A retryable FAILED is retried once per call; any other
   * FAILED is an error. A 409 `challenge-provisioning` (and a few early 404) mean "still going".
   */
  private awaitProvisioned(challengeId: string): Observable<void> {
    return defer(() => {
      let retried = false;
      let notFound = 0;
      const poll = (attempt: number): Observable<void> => {
        const next = (): Observable<void> =>
          timer(
            backoff(
              COURSE_IMPORT_PROVISIONING_POLL_INITIAL_MS,
              COURSE_IMPORT_PROVISIONING_POLL_MAX_MS,
              attempt,
            ),
          ).pipe(switchMap(() => poll(attempt + 1)));
        return this.authoring.provisioningStatus(challengeId).pipe(
          catchError((error: unknown) => {
            if (isChallengeProvisioningConflict(error)) return of(null);
            if (errorStatus(error) === 404 && ++notFound <= MAX_PROVISIONING_NOT_FOUND) {
              return of(null);
            }
            return throwError(() => error);
          }),
          switchMap((status: ChallengeProvisioningStatusResponse | null) => {
            if (status === null || status.status === 'PROVISIONING') return next();
            if (status.status === 'READY') return of(undefined);
            if (!status.retryable || retried) {
              return throwError(() => new CoursePracticalProvisioningFailedError(status.errorCode));
            }
            retried = true;
            return this.authoring.retryProvisioning(challengeId).pipe(
              // 409 challenge-not-failed: the repository already moved on, so read it again.
              catchError((error: unknown) =>
                errorStatus(error) === 409 ? of(undefined) : throwError(() => error),
              ),
              switchMap(() => next()),
            );
          }),
        );
      };
      return poll(0);
    });
  }

  /** A refused publication is fine when the challenge is already published; else it is the refusal. */
  private publishedOrRefused(
    challengeId: string,
    type: ChallengeType,
    error: unknown,
  ): Observable<void> {
    const refusal = type === 'PRACTICAL' ? practicalRefusalOf(error) : null;
    return this.challenges.getChallenge(challengeId, { context: skipErrorToast() }).pipe(
      map(current => current.status === 'PUBLISHED'),
      catchError(() => of(false)),
      switchMap(published => (published ? of(undefined) : throwError(() => refusal ?? error))),
    );
  }

  private keyed(key: string): {
    headers: Record<string, string>;
    context: ReturnType<typeof skipErrorToast>;
  } {
    return { headers: { [IDEMPOTENCY_KEY_HEADER]: key }, context: skipErrorToast() };
  }
}

/**
 * Classifies a refused publication of a practical. Waiting fixes a repository that is not READY yet
 * (a 409 `challenge-provisioning`) and a freeze whose diagnostics are all waiting ones: a template not
 * provisioned yet (TEMPLATE_NOT_PROVISIONED) or a bug-fix/refactoring baseline still running
 * (BASELINE_NOT_READY). Those are `CoursePublishNotReadyError`. Any other refusal of the content or the
 * template, including a freeze that mixes a waiting diagnostic with another one, is
 * `CoursePublishRefusedError`, which only the teacher can fix. Identity, pace and network or server
 * failures are not refusals of the content: `null`, so they keep their own handling.
 */
function practicalRefusalOf(error: unknown): Error | null {
  if (isChallengeProvisioningConflict(error)) return new CoursePublishNotReadyError(error);
  if (error instanceof PublicationFreezeRejectedError) {
    const { diagnostics } = error;
    const waitingOnly =
      diagnostics.length > 0 &&
      diagnostics.every(diagnostic => WAITING_DIAGNOSTICS.has(diagnostic));
    if (waitingOnly) {
      return new CoursePublishNotReadyError(error, diagnostics.includes(BASELINE_NOT_READY));
    }
    const other = diagnostics.find(diagnostic => !WAITING_DIAGNOSTICS.has(diagnostic));
    return new CoursePublishRefusedError(other ?? diagnostics[0] ?? PUBLICATION_FREEZE_REJECTED);
  }
  const status = errorStatus(error);
  if (status < 400 || status >= 500 || NOT_A_CONTENT_REFUSAL.has(status)) return null;
  const code = errorCode(error);
  // Motor names why a challenge is incomplete: missing material is not missing tests.
  if (
    code === ENGINE_CHALLENGE_INCOMPLETE &&
    incompleteReasonOf(error) === CHALLENGE_MATERIAL_MISSING
  ) {
    return new CoursePublishRefusedError(CHALLENGE_MATERIAL_MISSING);
  }
  return new CoursePublishRefusedError(code ?? `HTTP_${status}`);
}

/** The `params.reason` Motor sends with `ENGINE_CHALLENGE_INCOMPLETE`, or null. */
function incompleteReasonOf(error: unknown): string | null {
  const params = errorBody(error)?.['params'];
  if (typeof params !== 'object' || params === null) return null;
  const reason = (params as Record<string, unknown>)['reason'];
  return typeof reason === 'string' ? reason : null;
}
