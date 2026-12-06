import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';

export type CourseAiPermission = 'none' | 'checking' | 'allowed' | 'denied' | 'unknown';

export interface CourseAiPermissionState {
  loading: boolean;
  error: unknown;
  value: CourseCohortDetail | undefined;
}

/**
 * Pure evaluation of the course AI permission based on the requested cohort id
 * and the reactive HTTP query state.
 */
export function courseAiPermission(
  requestedId: string | null | undefined,
  state: CourseAiPermissionState,
): CourseAiPermission {
  if (!requestedId) {
    return 'none';
  }
  if (state.loading) {
    return 'checking';
  }
  if (state.error != null) {
    return 'unknown';
  }
  if (state.value?.id !== requestedId) {
    return 'unknown';
  }
  if (typeof state.value.aiEnabled !== 'boolean') {
    return 'unknown';
  }
  return state.value.aiEnabled ? 'allowed' : 'denied';
}

/**
 * Whether the course was read but whether it has AI could not be told: the read failed, or it came
 * back without `aiEnabled` (the courses service falls back to the professor's list of courses when
 * the detail fails, and that list does not say it). Not while it is read, and not when the context
 * holds no course or another one: then the course simply has not been read yet.
 * @param requestedId the course the page is about
 * @param state the read of that course
 * @returns true when a new open question would be created without AI for want of the course
 */
export function courseAiUnreadable(
  requestedId: string | null | undefined,
  state: CourseAiPermissionState,
): boolean {
  if (!requestedId || state.loading) {
    return false;
  }
  return (
    state.error != null ||
    (state.value?.id === requestedId && typeof state.value.aiEnabled !== 'boolean')
  );
}

/** The course context as {@link cohortContextAiPermission} reads it (`CohortContextFacade`). */
export interface CohortContextAiState {
  cohort: () => CourseCohortDetail | null;
  isLoading: () => boolean;
  error: () => unknown;
}

/**
 * HU123: the same evaluation, read from the course context the course guards load. Pages under a
 * course use it instead of reading the cohort again.
 * @param cohortId the course the page is about
 * @param context the course context
 * @returns the AI permission of that course
 */
export function cohortContextAiPermission(
  cohortId: string | null | undefined,
  context: CohortContextAiState,
): CourseAiPermission {
  return courseAiPermission(cohortId, {
    loading: context.isLoading(),
    error: context.error(),
    value: context.cohort() ?? undefined,
  });
}

/**
 * The same {@link courseAiUnreadable}, read from the course context.
 * @param cohortId the course the page is about
 * @param context the course context
 * @returns true when the course was read but whether it has AI could not be told
 */
export function cohortContextAiUnreadable(
  cohortId: string | null | undefined,
  context: CohortContextAiState,
): boolean {
  return courseAiUnreadable(cohortId, {
    loading: context.isLoading(),
    error: context.error(),
    value: context.cohort() ?? undefined,
  });
}
