/**
 * Storage key used to track the latest access timestamps for courses (cohorts)
 * in client-side storage (per user session/browser).
 */
export const COURSE_LAST_ACCESS_KEY = 'tpi-courses-last-access';

/**
 * Returns a record mapping cohortId to access timestamp (in ms).
 */
export function getCourseAccessTimestamps(): Record<string, number> {
  try {
    if (typeof localStorage === 'undefined') {
      return {};
    }
    const raw = localStorage.getItem(COURSE_LAST_ACCESS_KEY);
    if (!raw) return {};
    const parsed: unknown = JSON.parse(raw);
    return typeof parsed === 'object' && parsed !== null ? (parsed as Record<string, number>) : {};
  } catch {
    return {};
  }
}

/**
 * Records an access to a course cohort by storing the current timestamp.
 */
export function recordCourseAccess(cohortId: string): void {
  try {
    if (typeof localStorage === 'undefined' || !cohortId) {
      return;
    }
    const current = getCourseAccessTimestamps();
    current[cohortId] = Date.now();
    localStorage.setItem(COURSE_LAST_ACCESS_KEY, JSON.stringify(current));
  } catch {
    // Ignore storage quota or access errors gracefully.
  }
}

/** Id of the cohort accessed last, or `undefined` when none was. */
export function lastAccessedCourseId(
  timestamps: Record<string, number> = getCourseAccessTimestamps(),
): string | undefined {
  return Object.keys(timestamps).sort((a, b) => timestamps[b] - timestamps[a])[0];
}
