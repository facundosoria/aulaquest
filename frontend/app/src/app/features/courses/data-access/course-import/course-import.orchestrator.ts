import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import {
  EMPTY,
  Observable,
  catchError,
  concat,
  concatMap,
  defer,
  from,
  map,
  mergeMap,
  of,
  retry,
  scan,
  startWith,
  switchMap,
  tap,
  throwError,
  timer,
} from 'rxjs';

import { errorCode, errorDetail, errorStatus } from '../../../../core/http';
import type {
  BackendRoadmapResponse,
  BackendSectionResponse,
} from '../../../roadmap/data-access/roadmap-http/backend-roadmap.dto';
import type { ChallengeContentStatus } from '../../../challenges/practical-challenges/data-access/challenge-authoring.models';
import type { CreateCourseContentRequest } from '../course-content.models';

import { CourseImportApi, missingStepsOf } from './course-import.api';
import type {
  CourseImportCreateRequest,
  CourseImportElementKind,
  CourseImportResponse,
  CourseImportStepRecord,
  CourseImportStepService,
  CourseImportStepStatus,
} from './course-import.api.models';
import {
  COURSE_IMPORT_SERVICE,
  ROADMAP_SYNC_STEP_KEY,
  idempotencyKey,
  stepKeys,
} from './course-import.api.models';
import {
  buildCourseImportPlan,
  documentOfPayload,
  isExpectedStep,
  mapChallengeToMotor,
  mapPracticalRequest,
  mapRoadmapNode,
  mapTheoryContent,
  mapTheoryQuestion,
  type CourseImportPlanStep,
} from './course-import.mapper';
import type {
  CourseImportDocument,
  ImportChallenge,
  ImportMaterial,
  ImportPracticalChallenge,
  ImportPracticalTemplate,
  ImportTheoryQuestion,
} from './course-import.schema';
import {
  CourseImportStepsClient,
  CoursePracticalProvisioningFailedError,
  CoursePracticalTemplateNotReadyError,
  CoursePracticalTemplateStaleError,
  CoursePublishNotReadyError,
  CoursePublishRefusedError,
  type CourseImportRecoveryReconcileResponse,
} from './course-import.steps.client';
import type { CourseImportTemplateBase } from './course-import.template';
import {
  buildTemplateSyncRequest,
  isTemplateInPlace,
  sameTemplateRefs,
} from './course-import.template';

export type { CourseImportElementKind } from './course-import.api.models';

/**
 * Where an element of the run stands. `waiting` before its turn, `running` while its call is in
 * flight, `done` once recorded in Courses, `pending` when it can be retried later without changing
 * anything else (the run goes on), `blocked` when something it needs failed, `failed` when Courses or
 * the Motor refused it.
 */
export type CourseImportElementStatus =
  'waiting' | 'running' | 'done' | 'pending' | 'blocked' | 'failed';

/** One element the run reports: the course, or one remote step of the plan. */
export interface CourseImportElementState {
  readonly stepKey: string;
  /** The document ref the element is about (the material, challenge or question); empty for singletons. */
  readonly ref: string;
  readonly kind: CourseImportElementKind;
  readonly status: CourseImportElementStatus;
  /** Id of what the element created, once done. */
  readonly resourceId?: string;
  /** `COURSE_IMPORT_*` code of a pending or failed element. */
  readonly errorCode?: string;
  /** Untranslated detail the backend gave for the refusal, shown as plain text. */
  readonly errorDetail?: string;
  /**
   * True once the repository of a practical challenge is READY, whatever the publication outcome.
   * It counts the practicals that are ready; the publication outcome is the status of the element.
   */
  readonly provisioned?: boolean;
}

/**
 * Phase of the run. `interrupted` means it stopped on a network failure or a refusal it cannot
 * continue after: call `resume` with the same import id to finish it.
 */
export type CourseImportRunPhase = 'idle' | 'running' | 'completed' | 'incomplete' | 'interrupted';

/** Why an interrupted run stopped. */
export interface CourseImportFatalError {
  readonly code: string;
  readonly status?: number;
}

/** What the run reports after every change. */
export interface CourseImportRunState {
  readonly importId: string;
  readonly cohortId?: string;
  readonly phase: CourseImportRunPhase;
  readonly elements: readonly CourseImportElementState[];
  readonly fatalError?: CourseImportFatalError;
  /** Step keys Courses still misses after a refused `complete` (its 409 `missing` param). */
  readonly missingSteps?: readonly string[];
  /** Outcome of the recovery reconcile; absent when it did not run (nothing was published). */
  readonly recovery?: CourseImportRecoveryOutcome;
}

/**
 * Outcome of the best-effort recovery reconcile. It is not a Courses step (an unknown step key is
 * refused with COURSE_IMPORT_UNKNOWN_STEP), so it lives only in the run report. A failure never
 * fails the import: it comes as `warningCode`.
 */
export type CourseImportRecoveryOutcome =
  | ({ readonly ok: true } & CourseImportRecoveryReconcileResponse)
  | { readonly ok: false; readonly warningCode: string };

/** Warning code of a reconcile that could not be done. */
export const COURSE_IMPORT_RECOVERY_RECONCILE_FAILED = 'COURSE_IMPORT_RECOVERY_RECONCILE_FAILED';

/** One change of the run; the reducer turns it into the next state. */
export type CourseImportChange =
  | {
      readonly kind: 'load';
      readonly cohortId: string;
      readonly elements: readonly CourseImportElementState[];
    }
  | {
      readonly kind: 'element';
      readonly stepKey: string;
      readonly status: CourseImportElementStatus;
      readonly resourceId?: string;
      readonly errorCode?: string;
      readonly errorDetail?: string;
      readonly provisioned?: boolean;
    }
  | {
      readonly kind: 'phase';
      readonly phase: CourseImportRunPhase;
      readonly missingSteps?: readonly string[];
    }
  | { readonly kind: 'recovery'; readonly outcome: CourseImportRecoveryOutcome }
  | { readonly kind: 'fatal'; readonly code: string; readonly status?: number };

/** What the teacher chose for a run. */
export interface CourseImportRunOptions {
  /** Publish the challenges and enable their nodes. Left out means yes. */
  readonly publish?: boolean;
  /**
   * The teacher chose to go on without the practicals that need GitHub linked: they stay pending
   * and everything else is created. Left out, the run stops when a practical finds GitHub missing
   * (see {@link COURSE_IMPORT_GIT_LINK_COURSE} and {@link COURSE_IMPORT_GIT_LINK_PROFESSOR}), so
   * the teacher can link it and resume.
   */
  readonly continueWithoutPracticals?: boolean;
}

/** Interruption codes: a practical needs the GitHub organization of the course, or the teacher's account. */
export const COURSE_IMPORT_GIT_LINK_COURSE = 'COURSE_IMPORT_GIT_LINK_COURSE';
export const COURSE_IMPORT_GIT_LINK_PROFESSOR = 'COURSE_IMPORT_GIT_LINK_PROFESSOR';

/** Where this browser keeps the publication choice of an import, so a retry keeps it. */
const publishChoiceKey = (importId: string): string => `educa.course-import.publish.${importId}`;

function rememberPublishChoice(importId: string, publish: boolean): void {
  try {
    localStorage.setItem(publishChoiceKey(importId), publish ? '1' : '0');
  } catch {
    /* Blocked storage: a retry falls back to the default. */
  }
}

function recalledPublishChoice(importId: string): boolean | undefined {
  try {
    const stored = localStorage.getItem(publishChoiceKey(importId));
    return stored === null ? undefined : stored === '1';
  } catch {
    return undefined;
  }
}

/** Key of the element of the course itself: created by the atomic call, never retried. */
export const COURSE_IMPORT_COURSE_STEP_KEY = 'course';

/** Maximum GitHub materials published at the same time. */
export const COURSE_IMPORT_GITHUB_CONCURRENCY = 2;

/** Practical publications waiting for their repository at once, after every chain has run. */
export const COURSE_IMPORT_PRACTICAL_PUBLISH_CONCURRENCY = 4;

/** Attempts of one remote call before it is treated as failed (network, 5xx, or 429). */
const MAX_ATTEMPTS = 3;

/** Wait before a retry of a 429 without a usable `Retry-After`, multiplied by the retry number. */
const RETRY_AFTER_FALLBACK_MS = 1000;

/**
 * Thrown when a remote call cannot be completed for now (no answer, or 5xx after its retries). It
 * stops the run; the steps recorded so far keep, and `resume` continues from them.
 */
export class CourseImportInterruption extends Error {
  readonly code: string;
  readonly status: number | undefined;

  constructor(code: string, status?: number) {
    super(code);
    this.name = 'CourseImportInterruption';
    this.code = code;
    this.status = status;
  }
}

/** A step Courses counts as resolved: created (COMPLETED) or deliberately left out (SKIPPED). */
function isResolvedRecord(record: CourseImportStepRecord): boolean {
  return record.status === 'COMPLETED' || record.status === 'SKIPPED';
}

/** The element list of a run: the course, then each planned step, with the steps already done. */
export function courseImportElements(
  plan: readonly CourseImportPlanStep[],
  records: readonly CourseImportStepRecord[],
  cohortId: string,
): CourseImportElementState[] {
  const done = new Map(records.filter(isResolvedRecord).map(record => [record.stepKey, record]));
  return [
    {
      stepKey: COURSE_IMPORT_COURSE_STEP_KEY,
      ref: '',
      kind: 'course',
      status: 'done',
      resourceId: cohortId,
    },
    ...plan.map((step): CourseImportElementState => {
      const record = done.get(step.stepKey);
      if (!record)
        return { stepKey: step.stepKey, ref: step.ref, kind: step.kind, status: 'waiting' };
      return {
        stepKey: step.stepKey,
        ref: step.ref,
        kind: step.kind,
        status: 'done',
        ...(record.resourceId ? { resourceId: record.resourceId } : {}),
      };
    }),
  ];
}

/**
 * Next state of a run after one change. Pure: the orchestrator folds every change through it.
 * An interruption turns the elements that were running back to waiting, so none of them looks busy.
 * @param state the state so far
 * @param change the change to apply
 * @returns the new state
 */
export function reduceCourseImportState(
  state: CourseImportRunState,
  change: CourseImportChange,
): CourseImportRunState {
  switch (change.kind) {
    case 'load':
      return {
        ...state,
        phase: 'running',
        cohortId: change.cohortId,
        elements: [...change.elements],
      };
    case 'element':
      return {
        ...state,
        elements: state.elements.map(element =>
          element.stepKey === change.stepKey ? applyElementChange(element, change) : element,
        ),
      };
    case 'phase':
      return {
        ...state,
        phase: change.phase,
        ...(change.missingSteps !== undefined ? { missingSteps: change.missingSteps } : {}),
      };
    case 'recovery':
      return { ...state, recovery: change.outcome };
    case 'fatal':
      return {
        ...state,
        phase: 'interrupted',
        fatalError: {
          code: change.code,
          ...(change.status !== undefined ? { status: change.status } : {}),
        },
        elements: state.elements.map(element =>
          element.status === 'running' ? { ...element, status: 'waiting' } : element,
        ),
      };
  }
}

function applyElementChange(
  element: CourseImportElementState,
  change: Extract<CourseImportChange, { kind: 'element' }>,
): CourseImportElementState {
  const resourceId = change.resourceId ?? element.resourceId;
  const provisioned = change.provisioned ?? element.provisioned;
  return {
    stepKey: element.stepKey,
    ref: element.ref,
    kind: element.kind,
    status: change.status,
    ...(resourceId !== undefined ? { resourceId } : {}),
    ...(change.errorCode !== undefined ? { errorCode: change.errorCode } : {}),
    ...(change.errorDetail !== undefined ? { errorDetail: change.errorDetail } : {}),
    ...(provisioned !== undefined ? { provisioned } : {}),
  };
}

function elementChange(
  stepKey: string,
  status: CourseImportElementStatus,
  resourceId?: string,
  errorCode?: string,
  errorDetail?: string,
  provisioned?: boolean,
): CourseImportChange {
  return {
    kind: 'element',
    stepKey,
    status,
    ...(resourceId !== undefined ? { resourceId } : {}),
    ...(errorCode !== undefined ? { errorCode } : {}),
    ...(errorDetail !== undefined ? { errorDetail } : {}),
    ...(provisioned !== undefined ? { provisioned } : {}),
  };
}

/**
 * Service that runs a step kind, which Courses records. Undefined for the steps Courses resolves
 * itself (GitHub repositories, materials, quizzes) and for the roadmap sync, which is not a step.
 */
function serviceOf(kind: CourseImportElementKind): CourseImportStepService | undefined {
  switch (kind) {
    case 'challenge':
    case 'publish':
      return COURSE_IMPORT_SERVICE.engine;
    case 'theory-item':
    case 'theory-content':
      return COURSE_IMPORT_SERVICE.theoretical;
    case 'practical':
    case 'template':
      return COURSE_IMPORT_SERVICE.practical;
    case 'roadmap-node':
      return COURSE_IMPORT_SERVICE.roadmap;
    default:
      return undefined;
  }
}

/** A 503 Practical answers while its workspace is not configured: no retry can succeed. */
const PRACTICAL_WORKSPACE_NOT_CONFIGURED = 'PRACTICAL_WORKSPACE_NOT_CONFIGURED';

/**
 * Problem codes of a 422 that refuses a practical until GitHub is linked: the Motor needs the course
 * cohort's Git organization, Practical needs the professor's account (with its author user and email).
 * The professor links them outside the import, so the element is pending work, not a problem of the
 * document; a retry after linking succeeds because the step is idempotent. Mapped to the code the
 * report shows.
 */
const GIT_MISSING_CODES: ReadonlyMap<string, string> = new Map([
  ['PRACTICAL_COURSE_GIT_NOT_CONFIGURED', 'COURSE_IMPORT_COURSE_GIT_MISSING'],
  ['PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED', 'COURSE_IMPORT_PROFESSOR_GIT_MISSING'],
]);

/** Code of a step left out because the roadmap now generates life recovery nodes itself. */
export const RECOVERY_SYSTEM_MANAGED_CODE = 'COURSE_IMPORT_RECOVERY_SYSTEM_MANAGED';

/** Same, when archiving the recovery challenge an earlier run created in the Motor failed. */
export const RECOVERY_ARCHIVE_FAILED_CODE = 'COURSE_IMPORT_RECOVERY_ARCHIVE_FAILED';

/**
 * Whether a challenge of the document is a life recovery one. New documents are refused with it by
 * the validator; a document stored by an import started before (resumed from Courses) still has it.
 */
function isSystemManagedRecovery(challenge: { readonly livesPolicy?: string }): boolean {
  return challenge.livesPolicy === 'RECOVERY';
}

/**
 * Element codes of a publication the Motor refused for a reason waiting will not fix. Any other
 * refusal is reported with the generic code, and its backend code as the detail.
 */
/**
 * Codes of the template of a practical (`template:{ref}`). Incomplete content keeps the step pending, with the
 * missing pieces as its detail; a refused template is failed, with the backend's detail.
 */
const TEMPLATE_INCOMPLETE_CODE = 'COURSE_IMPORT_PRACTICAL_CONTENT_INCOMPLETE';
const TEMPLATE_REJECTED_CODE = 'COURSE_IMPORT_PRACTICAL_CONTENT_REJECTED';
/** The template branches moved under the sync: the next run reads them again. */
const TEMPLATE_STALE_CODE = 'COURSE_IMPORT_PRACTICAL_TEMPLATE_STALE';
/**
 * Wait before the same sync is sent again after a 409 that left the refs where they were. Courses
 * answers 409 while the first attempt of the same operation is still in flight.
 */
const TEMPLATE_IN_FLIGHT_WAIT_MS = 2000;

const PUBLISH_REFUSED_CODES: ReadonlyMap<string, string> = new Map([
  ['TEMPLATE_VERSION_PENDING', 'COURSE_IMPORT_PUBLISH_TEMPLATE_VERSION_PENDING'],
  ['ENGINE_CHALLENGE_INCOMPLETE', 'COURSE_IMPORT_PUBLISH_CONTENT_INCOMPLETE'],
  ['CHALLENGE_MATERIAL_MISSING', 'COURSE_IMPORT_PUBLISH_MATERIAL_MISSING'],
]);

/**
 * Network failures and 5xx answers are worth another attempt; anything else is the answer. A 503
 * of an unconfigured Practical workspace is an answer too, as it stays so until an admin acts. The
 * publication outcomes of a practical are answers as well: waiting is already done inside the step.
 */
function isTransient(error: unknown): boolean {
  if (
    error instanceof CoursePublishNotReadyError ||
    error instanceof CoursePublishRefusedError ||
    error instanceof CoursePracticalProvisioningFailedError ||
    error instanceof CoursePracticalTemplateNotReadyError ||
    error instanceof CoursePracticalTemplateStaleError
  ) {
    return false;
  }
  const status = errorStatus(error);
  if (status === 503 && errorCode(error) === PRACTICAL_WORKSPACE_NOT_CONFIGURED) return false;
  return status === 0 || status >= 500;
}

/**
 * Seconds a 429 asks to wait: its `Retry-After` header, or else the body's
 * `params.retry_after_seconds` (`retryAfterSeconds` once the case converter read it). Undefined
 * when neither is a usable number.
 */
function retryAfterSeconds(error: unknown): number | undefined {
  if (!(error instanceof HttpErrorResponse)) return undefined;
  const usable = (value: unknown): number | undefined => {
    if (value === null || value === undefined || value === '') return undefined;
    const seconds = Number(value);
    return Number.isFinite(seconds) && seconds >= 0 ? seconds : undefined;
  };
  const fromHeader = usable(error.headers.get('Retry-After'));
  if (fromHeader !== undefined) return fromHeader;
  const body: unknown = error.error;
  const params =
    typeof body === 'object' && body !== null
      ? (body as Record<string, unknown>)['params']
      : undefined;
  if (typeof params !== 'object' || params === null) return undefined;
  const record = params as Record<string, unknown>;
  return usable(record['retry_after_seconds'] ?? record['retryAfterSeconds']);
}

/** Wait before the next attempt of a 429: the seconds it asks for, or a growing fallback. */
function retryDelayMs(error: unknown, retryNumber: number): number {
  if (errorStatus(error) !== 429) return 0;
  const seconds = retryAfterSeconds(error);
  return seconds !== undefined ? seconds * 1000 : RETRY_AFTER_FALLBACK_MS * retryNumber;
}

/**
 * Runs a remote call again on a transient failure or a 429, up to {@link MAX_ATTEMPTS} attempts. Each
 * call carries its Idempotency-Key, so a repeated call that succeeded before is a replay.
 */
function withRetries<T>(request: () => Observable<T>): Observable<T> {
  return defer(request).pipe(
    retry({
      count: MAX_ATTEMPTS - 1,
      delay: (error: unknown, retryNumber: number) => {
        if (!isTransient(error) && errorStatus(error) !== 429) return throwError(() => error);
        const delay = retryDelayMs(error, retryNumber);
        return delay > 0 ? timer(delay) : of(0);
      },
    }),
  );
}

/** Answer of one remote call: its value, or the refusal Courses or the Motor gave. */
type Attempt<T> =
  { readonly ok: true; readonly value: T } | { readonly ok: false; readonly error: unknown };

/**
 * Makes a remote call that may be refused. A refusal (4xx) is an answer; a network failure or a 5xx
 * after the retries interrupts the run.
 */
function attempt<T>(request: () => Observable<T>): Observable<Attempt<T>> {
  return withRetries(request).pipe(
    map((value): Attempt<T> => ({ ok: true, value })),
    catchError((error: unknown): Observable<Attempt<T>> => {
      if (!isTransient(error)) return of({ ok: false, error });
      return throwError(
        () => new CourseImportInterruption('COURSE_IMPORT_UNREACHABLE', errorStatus(error)),
      );
    }),
  );
}

/** Reads a ref from a map keyed by ref, verbatim: the case converter keeps those keys as sent. */
function refValue(
  record: Readonly<Partial<Record<string, string>>>,
  ref: string | undefined,
): string | undefined {
  if (ref === undefined) return undefined;
  return record[ref];
}

function flattenRoadmapSections(
  sections: readonly BackendSectionResponse[],
): BackendSectionResponse[] {
  return sections.flatMap(section => [
    section,
    ...flattenRoadmapSections(section.subsections ?? []),
  ]);
}

function fatalChange(error: unknown): CourseImportChange {
  if (error instanceof CourseImportInterruption) {
    return { kind: 'fatal', code: error.code, ...(error.status ? { status: error.status } : {}) };
  }
  const status = errorStatus(error);
  return {
    kind: 'fatal',
    code: errorCode(error) ?? 'COURSE_IMPORT_UNEXPECTED',
    ...(status ? { status } : {}),
  };
}

/** A challenge of the document with the unit it is placed in and its roadmap position. */
interface PlannedChallenge {
  readonly challenge: ImportChallenge;
  readonly unitRef: string;
  /** 1-based position among the challenges of its unit. */
  readonly sortOrder: number;
}

/** Everything one run needs: the document, the plan, what is already done and the ids so far. */
interface RunContext {
  readonly importId: string;
  readonly cohortId: string;
  readonly courseId?: string;
  readonly doc: CourseImportDocument;
  readonly plan: readonly CourseImportPlanStep[];
  readonly sectionIds: Readonly<Partial<Record<string, string>>>;
  readonly materials: ReadonlyMap<string, ImportMaterial>;
  readonly challenges: readonly PlannedChallenge[];
  /** Step keys recorded as done, in this run or an earlier one. */
  readonly done: Set<string>;
  /** Whether the challenges are published and their nodes enabled (the teacher's switch). */
  readonly publish: boolean;
  /** The teacher chose to go on without the practicals that need GitHub linked. */
  readonly withoutPracticals: boolean;
  /**
   * Step keys an earlier run already sent: recorded FAILED, or PENDING with a code. Courses creates
   * every step PENDING without a code, so PENDING without one was never attempted.
   */
  readonly attempted: Set<string>;
  /** Challenge ref -> Motor challenge id. */
  readonly challengeIds: Map<string, string>;
  /** Challenge ref -> roadmap node id, from the node step of this run or an earlier one. */
  readonly nodeIds: Map<string, string>;
  /** Question ref -> item version id, as the composition needs it. */
  readonly itemVersionIds: Map<string, number>;
  /** Course section id -> roadmap section id, read from the roadmap. */
  readonly roadmapSections: Map<string, string>;
  /** True once the roadmap sections are known; nodes wait for it. */
  roadmapReady: boolean;
}

/**
 * Creates a course from one import document, and runs the remote steps that complete it. Every step
 * is recorded in Courses as soon as its outcome is known, so `resume` can finish an interrupted run
 * without repeating a step that is done. The state is reported after every change.
 */
@Injectable({ providedIn: 'root' })
export class CourseImportOrchestrator {
  private readonly api = inject(CourseImportApi);
  private readonly client = inject(CourseImportStepsClient);

  /**
   * Creates the course and runs every remote step of its plan.
   * @param request the import body built from the document and the reviewed form
   * @returns the state after every change; the last one is completed, incomplete or interrupted
   */
  start(
    request: CourseImportCreateRequest,
    options: CourseImportRunOptions = {},
  ): Observable<CourseImportRunState> {
    const publish = options.publish ?? true;
    rememberPublishChoice(request.importId, publish);
    const doc = documentOfPayload(request.payload);
    const changes = this.createCourse(request).pipe(
      switchMap(response =>
        this.runFrom(response, doc, publish, options.continueWithoutPracticals ?? false),
      ),
    );
    return this.statesOf(request.importId, changes);
  }

  /**
   * Continues an import from what Courses recorded: done steps are skipped and their ids reused.
   * @param importId the import UUID
   * @param options the publication switch; left out, the choice this browser remembered for the
   *   import, or on if there is none (Courses has nowhere to keep it)
   * @returns the state after every change
   */
  resume(importId: string, options: CourseImportRunOptions = {}): Observable<CourseImportRunState> {
    const publish = options.publish ?? recalledPublishChoice(importId) ?? true;
    const changes = withRetries(() => this.api.get(importId)).pipe(
      switchMap(response => {
        if (!response.payload) {
          return throwError(() => new CourseImportInterruption('COURSE_IMPORT_DOCUMENT_MISSING'));
        }
        return this.runFrom(
          response,
          documentOfPayload(response.payload),
          publish,
          options.continueWithoutPracticals ?? false,
        );
      }),
    );
    return this.statesOf(importId, changes);
  }

  private statesOf(
    importId: string,
    changes: Observable<CourseImportChange>,
  ): Observable<CourseImportRunState> {
    const initial: CourseImportRunState = { importId, phase: 'running', elements: [] };
    return changes.pipe(
      catchError(error => of(fatalChange(error))),
      scan(reduceCourseImportState, initial),
      startWith(initial),
    );
  }

  /** Creates the course. A lost answer is recovered with one read of the import. */
  private createCourse(request: CourseImportCreateRequest): Observable<CourseImportResponse> {
    return withRetries(() => this.api.create(request)).pipe(
      catchError((error: unknown) => {
        if (!isTransient(error)) return throwError(() => error);
        return this.api
          .get(request.importId)
          .pipe(
            catchError(() =>
              throwError(
                () =>
                  new CourseImportInterruption(
                    'COURSE_IMPORT_CREATE_INTERRUPTED',
                    errorStatus(error),
                  ),
              ),
            ),
          );
      }),
    );
  }

  /** The changes of a run, from an import as Courses holds it, over the plan of its document. */
  private runFrom(
    response: CourseImportResponse,
    doc: CourseImportDocument,
    publish: boolean,
    withoutPracticals: boolean,
  ): Observable<CourseImportChange> {
    const plan = buildCourseImportPlan(doc);
    const ctx = contextOf(response, doc, plan, publish, withoutPracticals);
    return concat(
      of<CourseImportChange>({
        kind: 'load',
        cohortId: response.cohortId,
        elements: courseImportElements(plan, response.steps, response.cohortId),
      }),
      this.githubChanges(ctx),
      this.roadmapChanges(ctx),
      this.challengeChanges(ctx),
      this.practicalPublishChanges(ctx),
      this.recoveryChanges(ctx),
      this.completeChange(ctx),
    );
  }

  /* ---------------------------------------------------------------- GitHub materials */

  private githubChanges(ctx: RunContext): Observable<CourseImportChange> {
    const steps = ctx.plan.filter(step => step.kind === 'github');
    return from(steps).pipe(
      mergeMap(step => this.githubChange(ctx, step), COURSE_IMPORT_GITHUB_CONCURRENCY),
    );
  }

  private githubChange(
    ctx: RunContext,
    step: CourseImportPlanStep,
  ): Observable<CourseImportChange> {
    return defer(() => {
      if (ctx.done.has(step.stepKey)) return EMPTY;
      const material = ctx.materials.get(step.ref);
      const sectionId = refValue(ctx.sectionIds, step.sectionRef);
      if (!material || sectionId === undefined) {
        return this.settle(ctx, step, 'pending', 'COURSE_IMPORT_GITHUB_UNRESOLVED');
      }
      const body: CreateCourseContentRequest = {
        type: 'GITHUB_REPO',
        title: material.title,
        externalUrl: material.url,
        courseSectionId: sectionId,
      };
      return this.runStep(ctx, {
        stepKey: step.stepKey,
        kind: 'github',
        failure: { status: 'pending', code: 'COURSE_IMPORT_GITHUB_UNRESOLVED' },
        request: () =>
          this.client.createGithubContent(ctx.cohortId, body, ctx.importId, material.ref),
        resourceOf: created => created.content.id,
      });
    });
  }

  /* ---------------------------------------------------------------- Roadmap */

  /**
   * The roadmap sync runs on every run, not only the first: it is idempotent by its key, and it is
   * the only way to find the roadmap sections again on resume. It is not a Courses step, so it is
   * never recorded.
   */
  private roadmapChanges(ctx: RunContext): Observable<CourseImportChange> {
    const sync = this.runStep(ctx, {
      stepKey: ROADMAP_SYNC_STEP_KEY,
      kind: 'roadmap-sync',
      failure: { status: 'pending', code: 'COURSE_IMPORT_ROADMAP_UNPLACED' },
      request: () =>
        this.client
          .syncRoadmap(ctx.cohortId, idempotencyKey(ctx.importId, ROADMAP_SYNC_STEP_KEY))
          .pipe(tap(envelope => indexRoadmap(ctx, envelope.data))),
      resourceOf: envelope => envelope.data.id,
    });
    return concat(
      sync,
      defer(() => (ctx.roadmapReady ? EMPTY : this.unplacedNodes(ctx))),
    );
  }

  /** Without the roadmap sections no node can be placed: every node waits, the run goes on. */
  private unplacedNodes(ctx: RunContext): Observable<CourseImportChange> {
    const nodes = ctx.plan.filter(
      step => step.kind === 'roadmap-node' && !ctx.done.has(step.stepKey),
    );
    return from(nodes).pipe(
      concatMap(step => this.settle(ctx, step, 'pending', 'COURSE_IMPORT_ROADMAP_UNPLACED')),
    );
  }

  /* ---------------------------------------------------------------- Challenges */

  private challengeChanges(ctx: RunContext): Observable<CourseImportChange> {
    return from(ctx.challenges).pipe(concatMap(entry => this.challengeChain(ctx, entry)));
  }

  /**
   * The publication of the practical challenges, after every chain: each one waits for its
   * repository to be provisioned (minutes, at worst), so they run in parallel and never hold up the
   * rest of the import. A practical without a Motor challenge was already blocked by its chain.
   */
  private practicalPublishChanges(ctx: RunContext): Observable<CourseImportChange> {
    const entries = ctx.challenges.filter(
      entry => entry.challenge.type === 'PRACTICAL' && !isSystemManagedRecovery(entry.challenge),
    );
    return from(entries).pipe(
      mergeMap(entry => {
        const challengeId = ctx.challengeIds.get(entry.challenge.ref);
        if (challengeId === undefined) return EMPTY;
        return this.publish(
          ctx,
          entry,
          challengeId,
          ctx.done.has(stepKeys.practical(entry.challenge.ref)),
        );
      }, COURSE_IMPORT_PRACTICAL_PUBLISH_CONCURRENCY),
    );
  }

  /** A challenge, then what depends on it: in order, so a failure is known before its dependents. */
  private challengeChain(ctx: RunContext, entry: PlannedChallenge): Observable<CourseImportChange> {
    const { challenge } = entry;
    if (isSystemManagedRecovery(challenge)) return this.recoveryChain(ctx, challenge);
    const motorKey = stepKeys.challenge(challenge.ref);
    const motor = ctx.done.has(motorKey)
      ? EMPTY
      : this.runStep(ctx, {
          stepKey: motorKey,
          kind: 'challenge',
          failure: { status: 'failed', code: 'COURSE_IMPORT_STEP_FAILED' },
          request: () =>
            this.client
              .createChallenge(
                mapChallengeToMotor(challenge, ctx.cohortId),
                idempotencyKey(ctx.importId, challenge.ref),
              )
              .pipe(tap(created => ctx.challengeIds.set(challenge.ref, created.id))),
          resourceOf: created => created.id,
        });
    return concat(
      motor,
      defer(() => {
        const challengeId = ctx.challengeIds.get(challenge.ref);
        if (challengeId === undefined) return this.blockDependents(ctx, challenge.ref);
        return challenge.type === 'THEORETICAL'
          ? this.theoryChain(ctx, entry, challengeId)
          : this.practicalChain(ctx, entry, challengeId, challenge);
      }),
    );
  }

  /** Items in order, then the composition, then the node (blocked if the composition is missing). */
  private theoryChain(
    ctx: RunContext,
    entry: PlannedChallenge,
    challengeId: string,
  ): Observable<CourseImportChange> {
    const { challenge } = entry;
    if (challenge.type !== 'THEORETICAL') return EMPTY;
    const questions = challenge.questions;
    return concat(
      from(questions).pipe(concatMap(question => this.theoryItem(ctx, question))),
      this.theoryContent(ctx, challenge.ref, challengeId, questions),
      defer(() =>
        this.roadmapNode(
          ctx,
          entry,
          challengeId,
          ctx.done.has(stepKeys.theoryContent(challenge.ref)),
        ),
      ),
      defer(() =>
        this.publish(ctx, entry, challengeId, ctx.done.has(stepKeys.theoryContent(challenge.ref))),
      ),
    );
  }

  private theoryItem(
    ctx: RunContext,
    question: ImportTheoryQuestion,
  ): Observable<CourseImportChange> {
    return defer(() => {
      const key = stepKeys.theoryItem(question.ref);
      if (ctx.done.has(key)) return EMPTY;
      const body = mapTheoryQuestion(question, { aiCorrection: ctx.doc.cohort.aiEnabled });
      return this.runStep(ctx, {
        stepKey: key,
        kind: 'theory-item',
        failure: { status: 'failed', code: 'COURSE_IMPORT_STEP_FAILED' },
        request: () =>
          this.client
            .createTheoryItem(ctx.cohortId, body, idempotencyKey(ctx.importId, question.ref))
            .pipe(tap(item => ctx.itemVersionIds.set(question.ref, item.itemVersionId))),
        resourceOf: item => String(item.itemVersionId),
      });
    });
  }

  private theoryContent(
    ctx: RunContext,
    challengeRef: string,
    challengeId: string,
    questions: readonly ImportTheoryQuestion[],
  ): Observable<CourseImportChange> {
    return defer(() => {
      const key = stepKeys.theoryContent(challengeRef);
      if (ctx.done.has(key)) return EMPTY;
      const versions = questions.map(question => ctx.itemVersionIds.get(question.ref));
      if (versions.some(version => version === undefined)) {
        return this.settle(ctx, { stepKey: key, kind: 'theory-content' }, 'blocked', BLOCKED_CODE);
      }
      const body = mapTheoryContent({
        challengeId,
        courseCohortId: ctx.cohortId,
        itemVersionIds: versions.filter((version): version is number => version !== undefined),
      });
      return this.runStep(ctx, {
        stepKey: key,
        kind: 'theory-content',
        failure: { status: 'failed', code: 'COURSE_IMPORT_STEP_FAILED' },
        request: () =>
          this.client.composeTheoryContent(body, idempotencyKey(ctx.importId, `${challengeRef}-c`)),
        resourceOf: composed => composed.contentId,
      });
    });
  }

  /**
   * A practical challenge is provisioned; its node is still attempted when that is pending. Its
   * publication is a later phase (`practicalPublishChanges`).
   */
  private practicalChain(
    ctx: RunContext,
    entry: PlannedChallenge,
    challengeId: string,
    challenge: ImportChallenge,
  ): Observable<CourseImportChange> {
    return concat(
      challenge.type === 'PRACTICAL' ? this.practical(ctx, challengeId, challenge) : EMPTY,
      defer(() =>
        this.roadmapNode(
          ctx,
          entry,
          challengeId,
          // `ctx.done` comes from all resolved Courses records, including earlier import runs.
          challenge.type !== 'PRACTICAL' || ctx.done.has(stepKeys.practical(challenge.ref)),
        ),
      ),
    );
  }

  private practical(
    ctx: RunContext,
    challengeId: string,
    challenge: ImportPracticalChallenge,
  ): Observable<CourseImportChange> {
    return defer(() => {
      const key = stepKeys.practical(challenge.ref);
      if (ctx.done.has(key)) return EMPTY;
      if (!ctx.courseId) {
        return this.settle(
          ctx,
          { stepKey: key, kind: 'practical' },
          'pending',
          'COURSE_IMPORT_PRACTICAL_PROVISIONING',
        );
      }
      const body = mapPracticalRequest(challenge, {
        challengeId,
        courseId: ctx.courseId,
        courseCohortId: ctx.cohortId,
      });
      return this.runStep(ctx, {
        stepKey: key,
        kind: 'practical',
        failure: { status: 'pending', code: 'COURSE_IMPORT_PRACTICAL_PROVISIONING' },
        request: () => this.client.createPracticalChallenge(body),
        resourceOf: () => challengeId,
      });
    });
  }

  /**
   * The node of a challenge in its unit's roadmap section. `prerequisitesDone` is false when the
   * composition it needs failed, and then the node stays blocked.
   */
  private roadmapNode(
    ctx: RunContext,
    entry: PlannedChallenge,
    challengeId: string,
    prerequisitesDone: boolean,
  ): Observable<CourseImportChange> {
    return defer(() => {
      const key = stepKeys.roadmapNode(entry.challenge.ref);
      if (ctx.done.has(key) || !ctx.roadmapReady) return EMPTY;
      if (!prerequisitesDone) {
        return this.settle(ctx, { stepKey: key, kind: 'roadmap-node' }, 'blocked', BLOCKED_CODE);
      }
      const sectionId = roadmapSectionOf(ctx, entry.unitRef);
      if (sectionId === undefined) {
        return this.settle(
          ctx,
          { stepKey: key, kind: 'roadmap-node' },
          'pending',
          'COURSE_IMPORT_ROADMAP_UNPLACED',
        );
      }
      const body = mapRoadmapNode(entry.challenge, challengeId, entry.sortOrder);
      return this.runStep(ctx, {
        stepKey: key,
        kind: 'roadmap-node',
        failure: { status: 'failed', code: 'COURSE_IMPORT_STEP_FAILED' },
        request: () =>
          this.client
            .createRoadmapNode(
              sectionId,
              body,
              idempotencyKey(ctx.importId, `${entry.challenge.ref}-n`),
            )
            .pipe(tap(node => ctx.nodeIds.set(entry.challenge.ref, node.data.id))),
        resourceOf: node => node.data.id,
      });
    });
  }

  /**
   * Publishes the challenge in the Motor and enables its node. The node is created disabled, so the
   * student only sees an openable node once its challenge can be opened.
   *
   * The step is recorded SKIPPED (resolved, no message, node left disabled) only when the teacher
   * turned the publication off. A practical whose repository is not ready is never skipped: the step
   * stays PENDING (COURSE_IMPORT_PRACTICAL_NOT_READY, ..._PROVISIONING_FAILED, or a COURSE_IMPORT_PUBLISH_*
   * refusal), so the import is incomplete and a resume publishes it. `contentReady` false on a practical means its provisioning
   * was not requested; on a theoretical challenge it means its composition failed, so the step is
   * blocked.
   */
  private publish(
    ctx: RunContext,
    entry: PlannedChallenge,
    challengeId: string,
    contentReady: boolean,
  ): Observable<CourseImportChange> {
    return defer(() => {
      const { challenge } = entry;
      const key = stepKeys.publish(challenge.ref);
      if (ctx.done.has(key)) {
        // Published by an earlier run that did not know the template: its code and tests still load.
        return challenge.type === 'PRACTICAL' &&
          challenge.template !== undefined &&
          contentReady &&
          !ctx.done.has(stepKeys.template(challenge.ref))
          ? this.templateOnly(ctx, challenge, challengeId, challenge.template)
          : EMPTY;
      }
      const step: StepRef = { stepKey: key, kind: 'publish' };
      if (
        challenge.type === 'PRACTICAL' &&
        challenge.template !== undefined &&
        contentReady &&
        !ctx.done.has(stepKeys.template(challenge.ref))
      ) {
        return this.publishWithTemplate(
          ctx,
          entry,
          challengeId,
          challenge,
          challenge.template,
          step,
        );
      }
      if (!ctx.publish) return this.skip(ctx, step);
      if (!contentReady) {
        return challenge.type === 'PRACTICAL'
          ? this.settle(ctx, step, 'pending', 'COURSE_IMPORT_PRACTICAL_NOT_READY')
          : this.settle(ctx, step, 'blocked', BLOCKED_CODE);
      }
      if (!ctx.nodeIds.has(challenge.ref)) return this.settle(ctx, step, 'blocked', BLOCKED_CODE);
      const spec: StepSpec<void> = {
        ...step,
        failure: { status: 'failed', code: 'COURSE_IMPORT_STEP_FAILED' },
        request: () => this.client.publishChallenge(challengeId, challenge.type),
        resourceOf: () => challengeId,
      };
      return challenge.type === 'PRACTICAL'
        ? this.publishPractical(ctx, spec, challengeId)
        : this.runStep(ctx, spec);
    });
  }

  /**
   * Waits for the repository of a practical, then publishes it. The element is marked provisioned as
   * soon as its repository is READY, so the report counts it as ready even when the Motor then
   * refuses the publication, which is reported as the outcome of the element.
   */
  private publishPractical(
    ctx: RunContext,
    spec: StepSpec<void>,
    challengeId: string,
    afterReady: () => Observable<CourseImportChange> = () => this.runStep(ctx, spec),
  ): Observable<CourseImportChange> {
    const { stepKey } = spec;
    return concat(
      of(elementChange(stepKey, 'running')),
      attempt(() => this.client.awaitRepository(challengeId)).pipe(
        concatMap(waited => {
          if (!waited.ok) return this.refusalChange(ctx, spec, waited.error);
          return concat(
            of(elementChange(stepKey, 'running', undefined, undefined, undefined, true)),
            afterReady(),
          );
        }),
      ),
    );
  }

  /**
   * Publishes a practical that carries a template, once its repository is READY and its template is
   * loaded (`template:{ref}`, which runs first). The publication is only attempted after a COMPLETED
   * template; otherwise it stays PENDING with the template's code, and the next run loads it again.
   */
  private publishWithTemplate(
    ctx: RunContext,
    entry: PlannedChallenge,
    challengeId: string,
    challenge: ImportPracticalChallenge,
    template: ImportPracticalTemplate,
    step: StepRef,
  ): Observable<CourseImportChange> {
    const spec: StepSpec<void> = {
      ...step,
      failure: { status: 'failed', code: 'COURSE_IMPORT_STEP_FAILED' },
      request: () => this.client.publishChallenge(challengeId, challenge.type),
      resourceOf: () => challengeId,
    };
    return this.publishPractical(ctx, spec, challengeId, () =>
      concat(
        this.templateChange(ctx, challenge, challengeId, template),
        defer(() => this.publishAfterTemplate(ctx, entry, spec)),
      ),
    );
  }

  /**
   * Loads the template of a practical whose publication is already recorded: waits for its repository
   * and runs `template:{ref}` alone, leaving the publication as it is.
   */
  private templateOnly(
    ctx: RunContext,
    challenge: ImportPracticalChallenge,
    challengeId: string,
    template: ImportPracticalTemplate,
  ): Observable<CourseImportChange> {
    const spec: StepSpec<void> = {
      stepKey: stepKeys.template(challenge.ref),
      kind: 'template',
      failure: { status: 'failed', code: TEMPLATE_REJECTED_CODE },
      request: () => this.client.awaitRepository(challengeId),
    };
    return this.publishPractical(ctx, spec, challengeId, () =>
      this.templateChange(ctx, challenge, challengeId, template),
    );
  }

  /** The publication after its template: attempted only when the template is COMPLETED. */
  private publishAfterTemplate(
    ctx: RunContext,
    entry: PlannedChallenge,
    spec: StepSpec<void>,
  ): Observable<CourseImportChange> {
    if (!ctx.done.has(stepKeys.template(entry.challenge.ref))) {
      return this.settle(ctx, spec, 'pending', TEMPLATE_INCOMPLETE_CODE);
    }
    if (!ctx.publish) return this.skip(ctx, spec);
    if (!ctx.nodeIds.has(entry.challenge.ref))
      return this.settle(ctx, spec, 'blocked', BLOCKED_CODE);
    return this.runStep(ctx, spec);
  }

  /**
   * Step `template:{ref}`: loads the code and tests of a practical into its READY repository. Complete
   * content is COMPLETED. Incomplete content stays PENDING, with the missing pieces as its detail. A
   * template not served yet is PENDING too, and a refused one is FAILED with the backend's detail.
   */
  private templateChange(
    ctx: RunContext,
    challenge: ImportPracticalChallenge,
    challengeId: string,
    template: ImportPracticalTemplate,
  ): Observable<CourseImportChange> {
    return defer(() => {
      const key = stepKeys.template(challenge.ref);
      if (ctx.done.has(key)) return EMPTY;
      const step: StepRef = { stepKey: key, kind: 'template' };
      const spec: StepSpec<ChallengeContentStatus> = {
        ...step,
        failure: { status: 'failed', code: TEMPLATE_REJECTED_CODE },
        request: () => this.loadTemplate(ctx, challenge, challengeId, template),
      };
      return concat(
        of(elementChange(key, 'running')),
        attempt(spec.request).pipe(
          concatMap(result => {
            if (!result.ok) return this.refusalChange(ctx, spec, result.error);
            if (result.value.complete) {
              return this.record(ctx, step, { status: 'COMPLETED' }, elementChange(key, 'done'));
            }
            return this.settle(
              ctx,
              step,
              'pending',
              TEMPLATE_INCOMPLETE_CODE,
              result.value.missing.join(', '),
            );
          }),
        ),
      );
    });
  }

  /**
   * Reads the base template at its commits, commits the files of the document over it and reads the
   * content status. The operation id is derived from the import, the document and the commits read,
   * so a repeat of the same sync is the same operation. A 409 is never rotated on its own (see
   * {@link afterSyncConflict}).
   */
  private loadTemplate(
    ctx: RunContext,
    challenge: ImportPracticalChallenge,
    challengeId: string,
    template: ImportPracticalTemplate,
  ): Observable<ChallengeContentStatus> {
    const sync = (base: CourseImportTemplateBase, retryToken?: string): Observable<void> =>
      this.client.syncTemplate(
        challengeId,
        buildTemplateSyncRequest(
          base,
          template,
          `Import del curso: contenido de ${challenge.title}`,
          ctx.importId,
          challenge.ref,
          retryToken,
        ),
      );
    return this.client.getTemplateFiles(challengeId).pipe(
      switchMap(base =>
        sync(base).pipe(
          catchError((error: unknown) =>
            errorStatus(error) === 409
              ? this.afterSyncConflict(challengeId, base, template, sync)
              : throwError(() => error),
          ),
        ),
      ),
      switchMap(() => this.client.contentStatus(challengeId)),
    );
  }

  /**
   * Decides what a 409 of the template sync means, from the refs read again. The backend answers
   * 409 with the same code for every case, so the refs are the only evidence:
   * - the refs moved: the write may have landed (the files are already the document's: done), or the
   *   base is stale, which is a clear error for the next run;
   * - the refs did not move: the operation of this id is still in flight, or it FAILED for good. The
   *   same body is sent once more after a wait; a 409 again means FAILED, and only then a new
   *   operation id is sent, once.
   * @param challengeId the Motor challenge
   * @param base the template read the refused sync was built from
   * @param template the code and tests of the document
   * @param sync sends the sync of a base, with an optional new operation id
   * @returns completes when the template is in place; errors with the refusal otherwise
   */
  private afterSyncConflict(
    challengeId: string,
    base: CourseImportTemplateBase,
    template: ImportPracticalTemplate,
    sync: (base: CourseImportTemplateBase, retryToken?: string) => Observable<void>,
  ): Observable<void> {
    const settleMoved = (current: CourseImportTemplateBase): Observable<void> =>
      isTemplateInPlace(current.files, template)
        ? of(undefined)
        : throwError(() => new CoursePracticalTemplateStaleError());
    return this.client.getTemplateFiles(challengeId).pipe(
      switchMap(current => {
        if (!sameTemplateRefs(base, current)) return settleMoved(current);
        return timer(TEMPLATE_IN_FLIGHT_WAIT_MS).pipe(
          switchMap(() =>
            sync(base).pipe(
              catchError((replayError: unknown) => {
                if (errorStatus(replayError) !== 409) return throwError(() => replayError);
                return this.client
                  .getTemplateFiles(challengeId)
                  .pipe(
                    switchMap(again =>
                      sameTemplateRefs(base, again)
                        ? sync(base, crypto.randomUUID())
                        : settleMoved(again),
                    ),
                  );
              }),
            ),
          ),
        );
      }),
    );
  }

  /**
   * A life recovery challenge of a document written before the roadmap took over recovery nodes
   * (tpi-roadmap#479): the roadmap refuses its node (`node.recovery-system-managed`) and generates
   * the recovery itself. Nothing more is created for it. When an earlier run already created it in
   * the Motor it is archived, so no orphan draft stays behind; an archive that fails is logged in the
   * step and never holds the import. Every open step of the challenge is then SKIPPED, which Courses
   * counts as resolved, so an import stuck on these nodes completes on its next run.
   */
  private recoveryChain(
    ctx: RunContext,
    challenge: PlannedChallenge['challenge'],
  ): Observable<CourseImportChange> {
    return defer(() => {
      const open = ctx.plan.filter(
        step => step.challengeRef === challenge.ref && !ctx.done.has(step.stepKey),
      );
      // Settled by an earlier run: nothing to record, and the Motor is not asked again.
      if (open.length === 0) return EMPTY;
      const challengeId = ctx.challengeIds.get(challenge.ref);
      // Best effort: any failure, a 5xx or a network one included, is recorded and never stops the
      // run (`attempt` would interrupt it on those).
      const archive: Observable<string | undefined> =
        challengeId === undefined
          ? of(undefined)
          : withRetries(() => this.client.archiveChallenge(challengeId, challenge.type)).pipe(
              map((): string | undefined => undefined),
              catchError(() => of(RECOVERY_ARCHIVE_FAILED_CODE)),
            );
      return archive.pipe(
        concatMap(archiveFailure => {
          return from(open).pipe(
            concatMap(step =>
              this.record(
                ctx,
                step,
                { status: 'SKIPPED', errorCode: archiveFailure ?? RECOVERY_SYSTEM_MANAGED_CODE },
                elementChange(step.stepKey, 'done'),
              ),
            ),
          );
        }),
      );
    });
  }

  /** The challenge did not reach Courses or the Motor: everything that depends on it is blocked. */
  private blockDependents(ctx: RunContext, challengeRef: string): Observable<CourseImportChange> {
    const dependents = ctx.plan.filter(
      step =>
        step.challengeRef === challengeRef &&
        step.kind !== 'challenge' &&
        !ctx.done.has(step.stepKey),
    );
    return from(dependents).pipe(
      concatMap(step => this.settle(ctx, step, 'blocked', BLOCKED_CODE)),
    );
  }

  /* ---------------------------------------------------------------- Recovery */

  /**
   * Asks the roadmap to create the recovery nodes its asynchronous provisioning missed. It runs on
   * every run (a resume repeats it, the call is idempotent) and only when challenges were published.
   * It never fails or stalls the import: any error becomes a warning in the report. It is not
   * recorded in Courses, which would refuse the unknown step key.
   */
  private recoveryChanges(ctx: RunContext): Observable<CourseImportChange> {
    if (!ctx.publish) return EMPTY;
    return defer(() => this.client.reconcileRecovery(ctx.cohortId)).pipe(
      map((summary): CourseImportChange => ({
        kind: 'recovery',
        outcome: { ok: true, ...summary },
      })),
      catchError(() =>
        of<CourseImportChange>({
          kind: 'recovery',
          outcome: { ok: false, warningCode: COURSE_IMPORT_RECOVERY_RECONCILE_FAILED },
        }),
      ),
    );
  }

  /* ---------------------------------------------------------------- Closing */

  /**
   * Closes the import. A refusal (409, steps still open) keeps the import incomplete and carries the
   * steps Courses misses, from the `missing` param of the problem.
   */
  private completeChange(ctx: RunContext): Observable<CourseImportChange> {
    return attempt(() => this.api.complete(ctx.importId)).pipe(
      map((result): CourseImportChange => {
        if (result.ok) {
          return { kind: 'phase', phase: allDone(ctx) ? 'completed' : 'incomplete' };
        }
        return {
          kind: 'phase',
          phase: 'incomplete',
          missingSteps: missingStepsOf(result.error),
        };
      }),
    );
  }

  /* ---------------------------------------------------------------- Shared step mechanics */

  /**
   * Runs one remote step: marks it running, makes the call, records the outcome in Courses (for the
   * steps Courses records), and reports the element. A refusal is recorded as PENDING or FAILED with
   * its code, and the backend detail is kept for the report. A 409 is always FAILED, and its code
   * depends on whether an earlier run already sent the step: on a replay it is a body that does not
   * match what was stored (COURSE_IMPORT_IDEMPOTENCY_CONFLICT); on a first attempt it is a validation
   * refusal, as Practical answers an invalid composition (COURSE_IMPORT_PRACTICAL_INVALID for a
   * practical, COURSE_IMPORT_STEP_FAILED for any other step).
   */
  private runStep<T>(ctx: RunContext, spec: StepSpec<T>): Observable<CourseImportChange> {
    const { stepKey } = spec;
    return concat(
      of(elementChange(stepKey, 'running')),
      attempt(spec.request).pipe(
        concatMap(result => {
          if (result.ok) {
            const resourceId = spec.resourceOf?.(result.value);
            return this.record(
              ctx,
              spec,
              {
                status: 'COMPLETED',
                ...(resourceId !== undefined ? { resourceId } : {}),
              },
              elementChange(stepKey, 'done', resourceId),
            );
          }
          return this.refusalChange(ctx, spec, result.error);
        }),
      ),
    );
  }

  /**
   * Records a refused step (or a refused wait for its repository) as its outcome, and reports it.
   * See {@link runStep} for the codes of a 409 and of the other refusals.
   */
  private refusalChange<T>(
    ctx: RunContext,
    spec: StepSpec<T>,
    error: unknown,
  ): Observable<CourseImportChange> {
    const status = errorStatus(error);
    const gitCode = status === 422 ? errorCode(error) : null;
    const gitMissing = gitCode === null ? undefined : GIT_MISSING_CODES.get(gitCode);
    if (gitMissing !== undefined) {
      // Without the teacher's word to go on, the run stops here: nothing is recorded for the
      // step, so the resume after linking GitHub creates the practical.
      if (!ctx.withoutPracticals) {
        return throwError(
          () =>
            new CourseImportInterruption(
              gitMissing === 'COURSE_IMPORT_COURSE_GIT_MISSING'
                ? COURSE_IMPORT_GIT_LINK_COURSE
                : COURSE_IMPORT_GIT_LINK_PROFESSOR,
            ),
        );
      }
      return this.settle(ctx, spec, 'pending', gitMissing);
    }
    if (error instanceof CoursePublishNotReadyError) {
      return this.settle(
        ctx,
        spec,
        'pending',
        error.baselinePending
          ? 'COURSE_IMPORT_PRACTICAL_BASELINE_NOT_READY'
          : 'COURSE_IMPORT_PRACTICAL_NOT_READY',
      );
    }
    if (error instanceof CoursePublishRefusedError) {
      // Waiting will not fix it: the step stays pending for the teacher, with its specific text.
      const known = PUBLISH_REFUSED_CODES.get(error.code);
      return known !== undefined
        ? this.settle(ctx, spec, 'pending', known)
        : this.settle(ctx, spec, 'pending', 'COURSE_IMPORT_PUBLISH_REFUSED', error.code);
    }
    if (error instanceof CoursePracticalProvisioningFailedError) {
      return this.settle(ctx, spec, 'pending', 'COURSE_IMPORT_PRACTICAL_PROVISIONING_FAILED');
    }
    if (error instanceof CoursePracticalTemplateNotReadyError) {
      return this.settle(ctx, spec, 'pending', 'COURSE_IMPORT_PRACTICAL_NOT_READY');
    }
    if (error instanceof CoursePracticalTemplateStaleError) {
      // The branches moved under the sync: a new run reads them again, so the step waits.
      return this.settle(ctx, spec, 'pending', TEMPLATE_STALE_CODE);
    }
    const conflict = status === 409;
    // GitHub still limiting after the retries is worth another run, not a missing material.
    if (status === 429 && spec.kind === 'github') {
      return this.settle(ctx, spec, 'pending', 'COURSE_IMPORT_GITHUB_RATE_LIMITED');
    }
    const failed = conflict || spec.failure.status === 'failed';
    const code = conflict ? conflictCode(ctx, spec) : refinedCode(spec.failure.code, status);
    const detail =
      code === 'COURSE_IMPORT_STEP_FORBIDDEN' ? undefined : (errorDetail(error) ?? undefined);
    return this.settle(ctx, spec, failed ? 'failed' : 'pending', code, detail);
  }

  /**
   * Records a refusal, a blocked element or a missing dependency as the step's outcome, without
   * calling anything. A blocked element is FAILED in Courses (SKIPPED would count as resolved).
   */
  private settle(
    ctx: RunContext,
    step: StepRef,
    status: 'pending' | 'failed' | 'blocked',
    errorCode: string,
    errorDetail?: string,
  ): Observable<CourseImportChange> {
    const wire: CourseImportStepStatus = status === 'pending' ? 'PENDING' : 'FAILED';
    // A blocked element says why in the report through its own text, not through the code.
    const shownCode = status === 'blocked' ? undefined : errorCode;
    return this.record(
      ctx,
      step,
      { status: wire, errorCode },
      elementChange(step.stepKey, status, undefined, shownCode, errorDetail),
    );
  }

  /**
   * Records a step as SKIPPED, which Courses counts as resolved: nothing was meant to happen, and
   * nothing is said about it in the report (the element is reported as done).
   */
  private skip(ctx: RunContext, step: StepRef): Observable<CourseImportChange> {
    return this.record(ctx, step, { status: 'SKIPPED' }, elementChange(step.stepKey, 'done'));
  }

  /**
   * Writes the outcome of a step to Courses (when Courses records the step), then reports it. A step
   * that cannot be recorded interrupts the run: the next run repeats it with the same key, which
   * Courses answers as a replay.
   */
  private record(
    ctx: RunContext,
    step: StepRef,
    outcome: StepOutcome,
    change: CourseImportChange,
  ): Observable<CourseImportChange> {
    const service = serviceOf(step.kind);
    const persist: Observable<unknown> =
      service === undefined
        ? of(undefined)
        : withRetries(() =>
            this.api.putStep(ctx.importId, step.stepKey, {
              service,
              status: outcome.status,
              ...(outcome.resourceId !== undefined ? { resourceId: outcome.resourceId } : {}),
              ...(outcome.errorCode !== undefined ? { errorCode: outcome.errorCode } : {}),
            }),
          ).pipe(
            catchError((error: unknown) => {
              if (error instanceof CourseImportInterruption) return throwError(() => error);
              return throwError(
                () =>
                  new CourseImportInterruption(
                    'COURSE_IMPORT_STEP_RECORD_FAILED',
                    errorStatus(error) || undefined,
                  ),
              );
            }),
          );
    return persist.pipe(
      map(() => {
        if (outcome.status === 'COMPLETED' || outcome.status === 'SKIPPED') {
          ctx.done.add(step.stepKey);
        }
        return change;
      }),
    );
  }
}

/** Code of an element that did not run because something it depends on failed. */
const BLOCKED_CODE = 'COURSE_IMPORT_BLOCKED';

/** The step an outcome is about: its key, and its kind (which tells the service that records it). */
type StepRef = Pick<CourseImportPlanStep, 'stepKey' | 'kind'>;

/** What Courses is told about a step: its status, and what it created or why it failed. */
interface StepOutcome {
  readonly status: CourseImportStepStatus;
  readonly resourceId?: string;
  readonly errorCode?: string;
}

/** What {@link CourseImportOrchestrator} needs to make one remote call and record its outcome. */
interface StepSpec<T> extends StepRef {
  readonly failure: { readonly status: 'pending' | 'failed'; readonly code: string };
  readonly request: () => Observable<T>;
  /** Id of what the call created, recorded and reported as the resource of the step. */
  readonly resourceOf?: (value: T) => string | undefined;
}

/**
 * Code of a 409. Practical answers COMPOSITION_CONFLICT both to a replay with a different body and
 * to an invalid composition, so only a step an earlier run already sent is an idempotency conflict.
 */
function conflictCode(ctx: RunContext, step: StepRef): string {
  // The publication has no idempotency key, so a 409 there is never a replay with other data.
  if (step.kind === 'publish') return 'COURSE_IMPORT_STEP_FAILED';
  if (ctx.attempted.has(step.stepKey)) return 'COURSE_IMPORT_IDEMPOTENCY_CONFLICT';
  return step.kind === 'practical'
    ? 'COURSE_IMPORT_PRACTICAL_INVALID'
    : 'COURSE_IMPORT_STEP_FAILED';
}

/**
 * The generic step failure blames the document ("check the document data"), which misleads when the
 * request never got to judge it because the identity was refused (401/403). Those get their own
 * code; any specific code is kept as it is. A network failure or a 5xx never gets here: it
 * interrupts the run (see {@link attempt}).
 */
function refinedCode(code: string, status: number): string {
  if (code !== 'COURSE_IMPORT_STEP_FAILED') return code;
  return status === 401 || status === 403 ? 'COURSE_IMPORT_STEP_FORBIDDEN' : code;
}

/** Whether every step Courses expects is done in this run or in an earlier one. */
function allDone(ctx: RunContext): boolean {
  return ctx.plan.filter(isExpectedStep).every(step => ctx.done.has(step.stepKey));
}

function indexRoadmap(ctx: RunContext, roadmap: BackendRoadmapResponse): void {
  for (const section of flattenRoadmapSections(roadmap.sections)) {
    if (section.courseSectionId) ctx.roadmapSections.set(section.courseSectionId, section.id);
  }
  ctx.roadmapReady = true;
}

function roadmapSectionOf(ctx: RunContext, unitRef: string): string | undefined {
  const courseSectionId = refValue(ctx.sectionIds, unitRef);
  return courseSectionId === undefined ? undefined : ctx.roadmapSections.get(courseSectionId);
}

/**
 * Builds the context of a run from the import as Courses holds it: the steps already done, and the
 * ids they created, so a dependent step can use them without the step running again.
 */
function contextOf(
  response: CourseImportResponse,
  doc: CourseImportDocument,
  plan: readonly CourseImportPlanStep[],
  publish: boolean,
  withoutPracticals: boolean,
): RunContext {
  const done = new Set(response.steps.filter(isResolvedRecord).map(record => record.stepKey));
  const attempted = new Set(
    response.steps
      .filter(
        record => record.status === 'FAILED' || (record.status === 'PENDING' && !!record.errorCode),
      )
      .map(record => record.stepKey),
  );
  const challengeIds = new Map<string, string>();
  const nodeIds = new Map<string, string>();
  const itemVersionIds = new Map<string, number>();
  for (const step of plan) {
    if (!done.has(step.stepKey)) continue;
    const resourceId = response.steps.find(record => record.stepKey === step.stepKey)?.resourceId;
    if (!resourceId) continue;
    if (step.kind === 'challenge') challengeIds.set(step.ref, resourceId);
    if (step.kind === 'roadmap-node') nodeIds.set(step.ref, resourceId);
    if (step.kind === 'theory-item') itemVersionIds.set(step.ref, Number(resourceId));
  }
  const materials = new Map<string, ImportMaterial>();
  const challenges: PlannedChallenge[] = [];
  for (const unit of doc.units) {
    for (const section of unit.sections) {
      for (const material of section.materials) {
        if (material.type === 'GITHUB_REPO') materials.set(material.ref, material);
      }
    }
    unit.challenges.forEach((challenge, index) =>
      challenges.push({ challenge, unitRef: unit.ref, sortOrder: index + 1 }),
    );
  }
  return {
    importId: response.importId,
    cohortId: response.cohortId,
    ...(response.courseBaseId ? { courseId: response.courseBaseId } : {}),
    doc,
    plan,
    sectionIds: response.sectionIds,
    materials,
    challenges,
    done,
    publish,
    withoutPracticals,
    attempted,
    challengeIds,
    nodeIds,
    itemVersionIds,
    roadmapSections: new Map<string, string>(),
    roadmapReady: false,
  };
}
