import { PaginatedResponse, PaginationMeta } from '../../../core/models';
import { PAGE_SIZE } from '../../../core/pagination';

/**
 * Channel a student entered the cohort through, mirroring the backend
 * `OriginChannel` enum. It records where the alta came from, which is what
 * keeps the roster traceable across channels.
 */
export type RosterOriginChannel = 'MANUAL_PROFESOR' | 'CSV_PROFESOR' | 'AUTO_ENROLLMENT_STUDENT';

/**
 * Lifecycle status of a student inside the cohort roster, mirroring the
 * backend `EnrollmentRequestStatus` enum: REQUESTED awaits a professor
 * decision, APPROVED means listed in the roster but not enrolled yet,
 * ENROLLED means both, and EXPIRED released the email for a reentry.
 */
export type RosterStatus = 'REQUESTED' | 'APPROVED' | 'ENROLLED' | 'EXPIRED';

/**
 * Student row of the official cohort roster, in the unified structure
 * served by the API. The institutional email is the only datum the user
 * provides and the dedup key inside the cohort; the legajo
 * (`studentNumber`) is system generated and read only.
 */
export interface RosterStudent {
  institutionalEmail: string;
  /**
   * Legajo institucional. Null until the system generates it, which is why
   * the table renders a placeholder instead of assuming a value.
   */
  studentNumber?: string | null;
  /**
   * Optional first name, only present when the roster was uploaded with names.
   * The unified padron is keyed by institutional email, so consumers must
   * tolerate a missing value (e.g. fall back to the email).
   */
  firstName?: string | null;
  /** Optional family name; present together with `firstName`. */
  lastName?: string | null;
  /** Channel the student entered the cohort through; null on older rows. */
  originChannel?: RosterOriginChannel | null;
  status: RosterStatus;
}

/**
 * Raw Spring Boot paginated response contract returned by the
 * "official roster of the cohort" endpoint.
 */
export interface CohortRosterPageResponse {
  content: RosterStudent[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Endpoint that lists one page of the official cohort roster.
 * The `{cohortId}` placeholder is interpolated by the data-access service.
 * Returns the unified padron rows: one principal `institutional_email` per
 * student, along with the system generated `student_number` (legajo), the
 * `origin_channel` that traces where the alta came from and the `status`
 * driving the row badges. The `search` query parameter filters rows by
 * institutional email.
 * Consumes the unified ENROLLMENT_REQUESTS entity for roster consultation.
 */
export const COHORT_ROSTER_ENDPOINT = '/course/course-cohorts/{cohortId}/students';

/**
 * Endpoint that streams the full roster as a CSV file. The backend generates
 * the CSV payload, so no client-side serialization is required.
 * The `{cohortId}` placeholder is interpolated by the service.
 */
export const COHORT_ROSTER_EXPORT_ENDPOINT = '/course/course-cohorts/{cohortId}/student-roster';

/** Fallback page size used by the paged roster query. */
export const ROSTER_DEFAULT_PAGE_SIZE = PAGE_SIZE.list;

/**
 * Adapts a Spring Page response into the repository standard
 * PaginatedResponse contract.
 */
export function toCohortRosterPaginatedResponse(
  raw: CohortRosterPageResponse | undefined,
): PaginatedResponse<RosterStudent> {
  const content = raw?.content ?? [];
  const meta: PaginationMeta = {
    page: raw?.page ?? 0,
    pageSize: raw?.size ?? ROSTER_DEFAULT_PAGE_SIZE,
    totalItems: raw?.totalElements ?? content.length,
    totalPages: raw?.totalPages ?? (content.length > 0 ? 1 : 0),
  };

  return {
    data: content,
    pagination: meta,
    success: true,
    timestamp: new Date().toISOString(),
  };
}
