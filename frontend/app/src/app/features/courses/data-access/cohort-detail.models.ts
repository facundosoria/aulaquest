import { CalibrationStatus, CohortProfessorRole, CohortStatus } from './course-cohort.models';

/**
 * Detailed representation of a course cohort for the cohort layout.
 */
export interface CourseCohortDetail {
  id: string;
  courseBaseId: string;
  courseBaseName: string;
  professorId?: string;
  status: CohortStatus;
  invitationCode?: string;
  startDate: string;
  endDate: string;
  professorRole?: CohortProfessorRole;
  isActive?: boolean;
  courseCohortOriginId?: string;
  createdAt?: string;
  settings?: Record<string, unknown>;
  aiEnabled?: boolean;
  authoringEnabled?: boolean;
  calibrationStatus?: CalibrationStatus;
  /** Moment the teacher asked for AI while there was no active calibration; AI stays off. */
  aiRequestedAt?: string | null;
  /** `calibrate` when the update recorded an AI request that needs a calibration (202). */
  nextStep?: string | null;
  shortDescription?: string;
  longDescription?: string;
  courseBaseShortDescription?: string;
  courseBaseLongDescription?: string;
}

/**
 * Valid roles returned by the backend membership endpoint.
 * Mirrors the wire contract; reference them through `MembershipRole`.
 */
export type CohortMembershipRole = CohortProfessorRole | 'STUDENT';

/**
 * Membership resolution response from GET /course-cohorts/{id}/membership.
 */
export interface CohortMembershipResponse {
  courseCohortId: string;
  role: CohortMembershipRole;
  canRead: boolean;
  canWrite: boolean;
}
