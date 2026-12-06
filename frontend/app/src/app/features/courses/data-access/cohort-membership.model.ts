import { CohortMembershipResponse } from './cohort-detail.models';

export type { CohortMembershipRole } from './cohort-detail.models';

/**
 * Effective membership and permission the authenticated user has over a
 * Course Cohort. Mirrors the backend contract of
 * `GET /course/course-cohorts/{id}/membership`.
 */
export type CohortMembership = CohortMembershipResponse;
