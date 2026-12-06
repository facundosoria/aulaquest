/**
 * Validation status of a student Enrollment.
 * Aligned with tpi-course backend enum ('PENDING', 'VALIDATED', 'REJECTED').
 */
export type EnrollmentStatus = 'PENDING' | 'VALIDATED' | 'REJECTED';

/**
 * A single enrollment request, as returned by the Enrollments API.
 * `studentId` is an opaque identifier: this microservice does not resolve
 * student names or emails, that belongs to the Users domain. `studentNumber`
 * is the legajo declared when enrolling; it is null on enrollments created
 * before this field existed on the backend. `institutionalEmail` is the
 * address the enrollment was created for and the only stable join key with
 * the roster when the legajo is missing.
 */
export interface EnrollmentResponse {
  id: string;
  courseCohortId: string;
  studentId: string;
  studentNumber?: string;
  institutionalEmail?: string;
  status: EnrollmentStatus;
  enrollmentType: string;
  finalAcademicStatus?: string;
  decisionReason?: string;
  active: boolean;
  createdAt: string;
}

/**
 * Raw Spring Boot paginated response from GET /course-cohorts/{id}/enrollments.
 */
export interface EnrollmentPageResponse {
  content: EnrollmentResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Codes of the `FINAL_ACADEMIC_STATUS` catalog the Courses backend accepts (seeded by its
 * migration `V6__add_system_parameters.sql`). The catalog is only readable service to service,
 * so the front keeps this copy; a code the backend drops answers 400 with `params.allowed`.
 */
export const FINAL_ACADEMIC_STATUSES = [
  'PROMOTED',
  'REGULAR',
  'NOT_REGULAR',
  'DROPPED_OUT',
] as const;

/** Final academic status of a validated enrollment, required before the cohort is archived. */
export type FinalAcademicStatus = (typeof FINAL_ACADEMIC_STATUSES)[number];

/** One enrollment and the final academic status to set on it. */
export interface FinalAcademicStatusItem {
  enrollmentId: string;
  finalAcademicStatus: FinalAcademicStatus;
}

/**
 * Body of `PUT /course-cohorts/{id}/final-academic-statuses`: at least one item and at most one
 * per enrollment. The batch is atomic: when one item fails, nothing is saved.
 */
export interface FinalAcademicStatusBatchRequest {
  items: FinalAcademicStatusItem[];
}

/** Answer of the batch: the updated enrollments, in the order of the request. */
export interface FinalAcademicStatusBatchResponse {
  items: EnrollmentResponse[];
}

/**
 * Payload to approve by exception or reject a pending enrollment.
 * The reason is mandatory on the backend.
 */
export interface EnrollmentDecisionRequest {
  reason: string;
}
