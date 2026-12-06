import { CohortMembershipResponse } from './cohort-detail.models';
import { MembershipRole } from './course-cohort.models';

/** Platform roles that read the dashboard of any cohort (Courses and Roadmap both let them in). */
const PLATFORM_READERS: ReadonlySet<string> = new Set(['ADMIN', 'GESTOR']);

/** Cohort roles that read it, as long as their assignment can write. */
const COHORT_READERS: ReadonlySet<string> = new Set<string>([
  MembershipRole.Manager,
  MembershipRole.Professor,
]);

/**
 * Whether the user can read the summary tab of a cohort. It follows the backends so the tab is
 * neither offered to someone who will get a 403 nor hidden from someone who will not: Courses
 * answers ADMIN, GESTOR and the PROFESSOR with a write assignment, and rejects the read-only one;
 * Roadmap answers ADMIN, GESTOR and the owner of the cohort.
 *
 * It does not use the cohort's write capability: an archived cohort remains readable, and summary
 * access is independent from the operation-specific permissions used for editing. The backend
 * stays the authority; this only decides what the navigation offers.
 *
 * @param membership the user's membership in the cohort, or `null` when it is not known yet
 * @param authRole the platform role of the signed-in user
 * @returns whether the summary tab should be offered
 */
export function canViewCohortDashboard(
  membership: CohortMembershipResponse | null | undefined,
  authRole: string | null | undefined,
): boolean {
  if (authRole && PLATFORM_READERS.has(authRole.toUpperCase())) {
    return true;
  }
  return !!membership && COHORT_READERS.has(membership.role) && membership.canWrite;
}
