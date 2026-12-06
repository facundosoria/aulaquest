import type { COURSE_IMPORT_FORMAT, ImportCohort, ImportUnit } from './course-import.schema';

/**
 * Wire contract of the Courses endpoints that create a course from one import document
 * (`/course/course-imports`). The global case converter sends the bodies in snake_case and reads the
 * answers back in camelCase, so these types are camelCase. Map keys are the exception: the converter
 * camel-cases them too, which is why the orchestrator reads ref-keyed maps through `refValue`.
 */

/** Status of the import as Courses keeps it. A dry run answers `valid` and `violations` instead. */
export type CourseImportStatus =
  'QUEUED' | 'CREATING' | 'IN_PROGRESS' | 'INCOMPLETE' | 'COMPLETED' | 'FAILED';

/**
 * Status of one step. Only `COMPLETED` and `SKIPPED` resolve a step for `complete`. The front sends
 * `SKIPPED` only for a `publish:{ref}` step that was meant to leave the challenge unpublished (the
 * teacher turned the publication off, or a practical is not publishable yet). An element that is
 * blocked by a failed dependency is reported as `FAILED`.
 */
export type CourseImportStepStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'SKIPPED';

/** Service that runs a step, as the backend plan names it. */
export type CourseImportStepService = 'course' | 'engine' | 'theoretical' | 'practical' | 'roadmap';

/** Kind of element the run reports: the course itself and each step of the plan. */
export type CourseImportElementKind =
  | 'course'
  | 'github'
  | 'material'
  | 'quiz'
  | 'roadmap-sync'
  | 'challenge'
  | 'theory-item'
  | 'theory-content'
  | 'practical'
  | 'template'
  | 'roadmap-node'
  | 'publish';

/** One step as Courses keeps it: its key, its service, its status and what it created. */
export interface CourseImportStepRecord {
  readonly stepKey: string;
  readonly service: CourseImportStepService;
  readonly status: CourseImportStepStatus;
  /** Id of what the step created (challenge id, item version id, content id...). */
  readonly resourceId?: string | null;
  readonly errorCode?: string | null;
}

/** Body of `PUT /course-imports/{importId}/steps/{stepKey}`. */
export interface CourseImportStepUpdate {
  readonly service: CourseImportStepService;
  readonly status: CourseImportStepStatus;
  readonly resourceId?: string;
  readonly errorCode?: string;
}

/** A subject created together with the course. */
export interface CourseImportSubjectCreate {
  readonly name: string;
  readonly shortName?: string;
  readonly shortDescription?: string;
  readonly longDescription?: string;
}

/** The subject of the course: an existing course base, or one to create with the course. */
export type CourseImportSubjectRef =
  { readonly id: string } | { readonly create: CourseImportSubjectCreate };

/**
 * Cohort of the payload (`CourseImportPayloadDto.Cohort`): the canonical cohort, overridden by the
 * values the teacher reviewed in the form. `professors` are the emails (kept for the report);
 * `professorIds` are the professors the front resolved.
 */
export interface CourseImportCohortPayload extends ImportCohort {
  readonly professorIds?: readonly string[];
}

/**
 * A unit of the payload. Courses does not know the unit's own materials and pending files: the
 * front keeps them out of the payload and creates them after the import.
 */
export type CourseImportPayloadUnit = Omit<ImportUnit, 'materials' | 'pendingFiles'>;

/**
 * Payload of the import (`CourseImportPayloadDto`, format `tpi.course-create/v1`). The request carries
 * the one `buildCourseImportPayload` builds; the answer carries the stored one, which
 * `documentOfPayload` maps back to a document.
 */
export interface CourseImportPayload {
  readonly format: typeof COURSE_IMPORT_FORMAT;
  readonly subject: CourseImportSubjectRef;
  readonly cohort: CourseImportCohortPayload;
  readonly units: readonly CourseImportPayloadUnit[];
}

/** Body of `POST /course/course-imports`. */
export interface CourseImportCreateRequest {
  /** UUID chosen by the front. Repeating the call with it is a replay, never a second course. */
  readonly importId: string;
  readonly payload: CourseImportPayload;
}

/** Answer of `POST` and `GET /course/course-imports/{importId}`. */
export interface CourseImportResponse {
  readonly importId: string;
  readonly cohortId: string;
  /**
   * Course base (subject) of the cohort. Practical challenges are provisioned for it, so the
   * practical step cannot run without it.
   */
  readonly courseBaseId?: string | null;
  readonly status: CourseImportStatus;
  /** Unit and section refs mapped to the course section ids Courses created. */
  readonly sectionIds: Readonly<Record<string, string>>;
  /** Material refs mapped to the content ids Courses created. */
  readonly materialIds: Readonly<Record<string, string>>;
  readonly steps: readonly CourseImportStepRecord[];
  /** Violations of a failed creation, so the modal can explain it. */
  readonly violations?: readonly CourseImportViolation[];
  /** Code of the failed creation, when `status` is `FAILED`. */
  readonly lastErrorCode?: string | null;
  /** Step keys required to complete the import, as Courses derived them. */
  readonly expectedSteps?: readonly string[];
  /** The stored payload; present on reads, where the orchestrator rebuilds the plan from it. */
  readonly payload?: CourseImportPayload | null;
  readonly payloadHash?: string;
  /**
   * True when an AI agent created the import (`created_by_agent` on the wire). The teacher finishes
   * it from the cohort page; an absent value reads as false.
   */
  readonly createdByAgent?: boolean;
}

/**
 * One problem a validation found. `code` is the stable `COURSE_IMPORT_*` code. `params` carries the
 * values the text of the code interpolates (`min`, `max`...); the global case converter has already
 * camel-cased its keys, and the values are scalars.
 */
export interface CourseImportViolation {
  readonly code: string;
  readonly path: string;
  readonly message?: string;
  readonly params?: Readonly<Record<string, string | number>>;
}

/** Answer of `POST /course/course-imports?dryRun=true`: nothing is created. */
export interface CourseImportDryRunResponse {
  readonly valid: boolean;
  readonly violations: readonly CourseImportViolation[];
}

/**
 * Endpoints of the import, all under `/course/course-imports`:
 * - `POST /course-imports` creates the course (`dryRun=true` only validates).
 * - `GET /course-imports/{importId}` reads the import with its stored payload.
 * - `GET /course-imports?cohortId={cohortId}&status=IN_PROGRESS,INCOMPLETE` lists the open imports
 *   of a cohort (the cohort page's resume banner). Not served yet: a missing endpoint reads as none.
 * - `PUT /course-imports/{importId}/steps/{stepKey}` records one step.
 * - `POST /course-imports/{importId}/complete` closes the import.
 */

/** Params of a `complete` answered with 409 (`COURSE_IMPORT_STEPS_INCOMPLETE`): the steps still open. */
export interface CourseImportMissingStepsParams {
  readonly missing: readonly string[];
}

/** Service of each step kind, as the backend plan names it. */
export const COURSE_IMPORT_SERVICE = {
  course: 'course',
  engine: 'engine',
  theoretical: 'theoretical',
  practical: 'practical',
  roadmap: 'roadmap',
} as const satisfies Record<string, CourseImportStepService>;

/**
 * Step keys of the plan. The shape of each key is part of the contract with Courses. `roadmap-sync`
 * is not a Courses step: the front calls the sync and never records it.
 */
export const ROADMAP_SYNC_STEP_KEY = 'roadmap-sync';

export const stepKeys = {
  github: (materialRef: string): string => `github:${materialRef}`,
  material: (materialRef: string): string => `material:${materialRef}`,
  quiz: (quizRef: string): string => `quiz:${quizRef}`,
  challenge: (challengeRef: string): string => `challenge:${challengeRef}`,
  theoryItem: (questionRef: string): string => `theory-item:${questionRef}`,
  theoryContent: (challengeRef: string): string => `theory-content:${challengeRef}`,
  practical: (challengeRef: string): string => `practical:${challengeRef}`,
  /** Loads the code and tests of a practical into its repository; runs after `practical:{ref}`. */
  template: (challengeRef: string): string => `template:${challengeRef}`,
  roadmapNode: (challengeRef: string): string => `roadmap-node:${challengeRef}`,
  /** Publishes the challenge in the Motor and enables its node; runs after `roadmap-node`. */
  publish: (challengeRef: string): string => `publish:${challengeRef}`,
} as const;

/** Shortest and longest Idempotency-Key the backend accepts, in ASCII characters. */
export const IDEMPOTENCY_KEY_MIN_LENGTH = 8;
export const IDEMPOTENCY_KEY_MAX_LENGTH = 128;

/**
 * Idempotency-Key of one remote call of an import: `imp-{importId}-{suffix}`. The suffix is the ref
 * the call creates for, plus a letter when one ref has two calls (`-c` content, `-n` roadmap node).
 * @param importId the import UUID
 * @param suffix what the call creates for
 * @returns the key
 * @throws RangeError when the key is outside the length or character range the backend accepts
 */
export function idempotencyKey(importId: string, suffix: string): string {
  const key = `imp-${importId}-${suffix}`;
  if (
    key.length < IDEMPOTENCY_KEY_MIN_LENGTH ||
    key.length > IDEMPOTENCY_KEY_MAX_LENGTH ||
    !/^[\x21-\x7E]+$/.test(key)
  ) {
    throw new RangeError(`Invalid Idempotency-Key for suffix "${suffix}"`);
  }
  return key;
}
