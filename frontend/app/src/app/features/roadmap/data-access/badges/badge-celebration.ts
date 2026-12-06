/** Prefix of the key where a student's already-seen badges of a course are remembered. */
const SEEN_PREFIX = 'tpi.badges.seen.';

/**
 * Key under which the badges a student has already seen are kept, one per student and course.
 * @param courseCohortId course-cohort
 * @param studentId student
 * @returns the storage key
 */
export function seenKey(courseCohortId: string, studentId: string): string {
  return `${SEEN_PREFIX}${courseCohortId}.${studentId}`;
}

/**
 * The badges already seen, or null the first time (nothing was stored yet) or when the storage
 * cannot be read. Never throws: a blocked storage must not break the page.
 * @param storage browser storage, if there is one
 * @param key storage key
 * @returns the ids already seen, or null
 */
export function readSeen(
  storage: Pick<Storage, 'getItem'> | undefined,
  key: string,
): Set<string> | null {
  try {
    const raw = storage?.getItem(key);
    if (!raw) return null;
    const ids: unknown = JSON.parse(raw);
    return Array.isArray(ids)
      ? new Set(ids.filter((id): id is string => typeof id === 'string'))
      : null;
  } catch {
    return null;
  }
}

/**
 * Remembers the badges seen so far.
 * @param storage browser storage, if there is one
 * @param key storage key
 * @param ids every badge id seen so far
 * @returns false when it could not be written (blocked or full storage)
 */
export function writeSeen(
  storage: Pick<Storage, 'setItem'> | undefined,
  key: string,
  ids: Iterable<string>,
): boolean {
  try {
    if (!storage) return false;
    storage.setItem(key, JSON.stringify([...ids]));
    return true;
  } catch {
    return false;
  }
}

/**
 * The badges earned that the student was not told about yet. The first time there is nothing to
 * compare with, so none is new: the ones earned long ago must not all be celebrated at once.
 * @param earned the badges the student has earned
 * @param seen the ids already seen, or null the first time
 * @returns the new ones, in the order they came
 */
export function newlyEarned<T extends { badgeId: string }>(
  earned: T[],
  seen: Set<string> | null,
): T[] {
  return seen ? earned.filter(b => !seen.has(b.badgeId)) : [];
}

/** Margin for a browser clock a little behind the server's when telling what was just earned. */
export const CLOCK_SKEW_MS = 2 * 60 * 1000;

/**
 * The badges earned since a moment that the student was not told about yet. Unlike
 * {@link newlyEarned} it needs no earlier reading to compare with: a badge awarded after the
 * session began is new whether or not the browser has any history, and one awarded before is not.
 * @param earned the badges the student has earned, with the instant each was awarded
 * @param seen the ids already celebrated
 * @param sinceMs epoch milliseconds the badge must have been awarded at or after
 * @returns the new ones, in the order they came
 */
export function earnedSince<T extends { badgeId: string; grantedIn?: string }>(
  earned: readonly T[],
  seen: ReadonlySet<string>,
  sinceMs: number,
): T[] {
  return earned.filter(badge => {
    if (seen.has(badge.badgeId) || !badge.grantedIn) return false;
    const at = Date.parse(badge.grantedIn);
    return !Number.isNaN(at) && at >= sinceMs;
  });
}

/** The badges of one course waiting to be celebrated, with the roadmap nodes that name them. */
export interface PendingCelebration<B extends { badgeId: string }, N> {
  courseId: string;
  badges: B[];
  nodes: N;
}

/**
 * Adds badges to the celebrations waiting. Badges of a course stay together with their own
 * course and nodes, so one course's badges are never taken to another course's page: a new
 * course gets a celebration of its own, which comes after the ones already waiting.
 * @param queue the celebrations waiting, the first being the one on screen
 * @param courseId course the badges belong to
 * @param badges the badges to add
 * @param nodes the nodes of that course
 * @returns the queue with the badges added
 */
export function enqueueCelebration<B extends { badgeId: string }, N>(
  queue: readonly PendingCelebration<B, N>[],
  courseId: string,
  badges: readonly B[],
  nodes: N,
): PendingCelebration<B, N>[] {
  const existing = queue.find(item => item.courseId === courseId);
  if (!existing) return [...queue, { courseId, badges: [...badges], nodes }];
  const added = badges.filter(b => !existing.badges.some(item => item.badgeId === b.badgeId));
  return queue.map(item =>
    item === existing ? { ...item, badges: [...item.badges, ...added], nodes } : item,
  );
}
