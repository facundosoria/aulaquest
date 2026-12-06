/**
 * Possible lifecycle statuses for a course cohort.
 */
export type CohortStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED';

/** Evaluation status of the AI calibration of a cohort. */
export type CalibrationStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export type CohortModality = 'PRESENTIAL' | 'VIRTUAL' | 'HYBRID';

/**
 * Roles a professor can hold within a course cohort.
 * Aligned with tpi-course backend enum ('GESTOR', 'PROFESSOR', 'PROFESSOR_READ_ONLY').
 * Reference the roles through the `CohortRole` constants instead of writing the literals by hand.
 */
export type CohortProfessorRole = 'GESTOR' | 'PROFESSOR' | 'PROFESSOR_READ_ONLY';

/**
 * English handles for the cohort roles, so feature code stops repeating
 * Spanish literals. The values are the wire literals, which is what keeps
 * comparisons and Set lookups correct against a real API payload.
 *
 * `Manager` stays `GESTOR` on purpose: the institutional role name is part of
 * the platform contract and is kept in Spanish.
 */
export const CohortRole = {
  Manager: 'GESTOR',
  Professor: 'PROFESSOR',
  ReadOnlyProfessor: 'PROFESSOR_READ_ONLY',
} as const satisfies Record<string, CohortProfessorRole>;

/** Roles a member can hold on a cohort, as returned by the membership endpoint. */
export const MembershipRole = {
  ...CohortRole,
  Student: 'STUDENT',
} as const;

/**
 * Cohort summary item returned for the authenticated professor.
 */
export interface CourseCohortItem {
  id: string;
  courseBaseName: string;
  status: CohortStatus;
  startDate: string;
  endDate: string;
  professorRole: CohortProfessorRole;
  invitationCode?: string;
  settings?: Record<string, unknown>;
  aiEnabled?: boolean;
  authoringEnabled?: boolean;
  calibrationStatus?: CalibrationStatus;
  shortDescription?: string;
  longDescription?: string;
  courseBaseShortDescription?: string;
  courseBaseLongDescription?: string;
}

/**
 * Cohort as GET /course/course-cohorts/me returns it to ANY role. Students get the
 * shared fields and `settings`, where the cohort keeps its own name; `professorRole`
 * and `invitationCode` may be left out or null for them, so those are optional here.
 */
export type MyCohortSummary = Pick<
  CourseCohortItem,
  'id' | 'courseBaseName' | 'status' | 'startDate' | 'endDate'
> &
  Partial<Pick<CourseCohortItem, 'professorRole' | 'settings' | 'invitationCode'>>;

/**
 * Paginated response containing cohort items and pagination metadata.
 */
export interface CourseCohortPageResponse {
  content: CourseCohortItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** Payload accepted by the Course Cohort creation endpoint. */
export interface CreateCourseCohortRequest {
  courseBaseId: string;
  startDate: string;
  endDate: string;
  professorId?: string;
  professorIds?: string[];
  professors?: { professorId: string; role?: CohortProfessorRole }[];
  organization?: string;
  settings?: Record<string, unknown>;
  aiEnabled?: boolean;
}

/** Payload accepted by the endpoint that sets a custom invitation code. */
export interface SetInvitationCodeRequest {
  /** 1 to 20 letters, digits, '-' or '_'; the backend stores it trimmed and upper-cased. */
  invitationCode: string;
}

/** Payload accepted by the Course Cohort clone endpoint. */
export interface CloneCourseCohortRequest {
  startDate: string;
  endDate: string;
  name: string;
  organization?: string;
  gitOrganization?: string;
  settings?: Record<string, unknown>;
  inheritSettings?: boolean;
  inheritModality?: boolean;
  inheritSchedule?: boolean;
  inheritCapacity?: boolean;
  inheritDescription?: boolean;
  inheritColor?: boolean;
  inheritTags?: boolean;
  inheritVisibility?: boolean;
  inheritProfessors?: boolean;
  inheritSections?: boolean;
  inheritMaterials?: boolean;
  /** @deprecated The clone endpoint now calls this option `inheritMaterials`. */
  inheritActivities?: boolean;
  inheritRestrictions?: boolean;
  professors?: { professorId: string; role?: CohortProfessorRole }[];
}

/** Course Cohort returned by the courses microservice. */
export interface CourseCohortResponse {
  id: string;
  courseBaseId: string;
  courseBaseName?: string;
  professorId?: string;
  status: CohortStatus;
  invitationCode?: string;
  isActive?: boolean;
  courseCohortOriginId?: string;
  startDate: string;
  endDate: string;
  createdAt?: string;
  settings?: Record<string, unknown>;
  aiEnabled?: boolean;
  authoringEnabled?: boolean;
  calibrationStatus?: CalibrationStatus;
  /** Moment the teacher asked for AI while there was no active calibration; AI stays off. */
  aiRequestedAt?: string | null;
}

/** Maps an origin section or material identifier to the identifier created by a clone. */
export type CloneIdMap = Readonly<Record<string, string>>;

/** Body returned with HTTP 201 by the Course Cohort clone endpoint. */
export interface CloneCourseCohortResponse {
  cohort: CourseCohortResponse;
  sectionIdMap: CloneIdMap;
  materialIdMap: CloneIdMap;
}

/**
 * Clone result exposed to feature callers. The destination cohort stays available both under
 * `cohort` (the endpoint contract) and through its direct fields while existing callers migrate.
 */
export type CloneCourseCohortResult = CourseCohortResponse & CloneCourseCohortResponse;

/** The two cohort flags the authoring policy reads; either may be missing on older responses. */
export interface CohortAuthoringFlags {
  readonly aiEnabled?: boolean | null;
  readonly authoringEnabled?: boolean | null;
}

/**
 * Whether the cohort may use practical authoring. The backend authorizes it only when both
 * flags are explicitly `true`; an omitted, null or unknown value never enables it.
 */
export function isCohortAuthoringAvailable(
  cohort: CohortAuthoringFlags | null | undefined,
): boolean {
  return cohort?.aiEnabled === true && cohort?.authoringEnabled === true;
}
