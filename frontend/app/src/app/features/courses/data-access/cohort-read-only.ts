import { CohortStatus } from './course-cohort.models';

/**
 * i18n key of why the cohort settings cannot be edited, or an empty string when they can.
 * An archived cohort is frozen for everyone; otherwise it depends on the write role.
 *
 * Pass the role-based access (`CohortContextFacade.hasWriteRole()`), not `canWrite()`: the
 * latter is also false while the cohort reloads, and a reload is not a lack of access. Screens
 * lock their controls with `canWrite()` and explain the lock with this key.
 */
export function cohortReadOnlyReasonKey(
  status: CohortStatus | undefined,
  hasWriteRole: boolean,
): string {
  if (status === 'ARCHIVED') return 'courses.settings.readOnlyArchived';
  if (!hasWriteRole) return 'courses.settings.readOnlyAccess';
  return '';
}
