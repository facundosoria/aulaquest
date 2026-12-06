export interface ReturnPosition {
  x: number;
  z: number;
  rotY: number;
  camYaw?: number;
  /** Challenge node to show the item-use recap for after returning from its attempt. */
  challengeNodeId?: string;
  /** The attempt opened at that node, whose items the recap shows (not the counted one). */
  challengeAttemptId?: string;
}

const RETURN_POS_PREFIX = 'educa_return_pos';

/** Generates the storage key for a course and section return position. */
export function returnPosKey(courseId: string, sectionId: string): string {
  return `${RETURN_POS_PREFIX}:${courseId}:${sectionId}`;
}

/**
 * Saves the character and camera return pose in storage (defaults to sessionStorage)
 * when leaving for an external challenge attempt.
 */
export function saveReturnPosition(
  courseId: string,
  sectionId: string,
  pose: ReturnPosition,
  storage?: Storage,
): void {
  if (!courseId || !sectionId) return;
  try {
    const store = storage ?? (typeof window !== 'undefined' ? window.sessionStorage : null);
    if (!store) return;
    store.setItem(returnPosKey(courseId, sectionId), JSON.stringify(pose));
  } catch {
    /* Storage unavailable (e.g. private mode, quota reached): ignore */
  }
}

/**
 * Consumes the saved return pose for a course and section, immediately removing it
 * from storage to ensure one-shot restoration upon returning from an attempt.
 */
export function consumeReturnPosition(
  courseId: string,
  sectionId: string,
  storage?: Storage,
): ReturnPosition | null {
  if (!courseId || !sectionId) return null;
  let store: Storage | null | undefined;
  const key = returnPosKey(courseId, sectionId);
  try {
    store = storage ?? (typeof window !== 'undefined' ? window.sessionStorage : null);
    if (!store) return null;
    const raw = store.getItem(key);
    if (!raw) return null;
    store.removeItem(key);
    const parsed = JSON.parse(raw) as Partial<ReturnPosition>;
    if (
      typeof parsed.x === 'number' &&
      Number.isFinite(parsed.x) &&
      typeof parsed.z === 'number' &&
      Number.isFinite(parsed.z) &&
      typeof parsed.rotY === 'number' &&
      Number.isFinite(parsed.rotY)
    ) {
      return {
        x: parsed.x,
        z: parsed.z,
        rotY: parsed.rotY,
        ...(typeof parsed.challengeNodeId === 'string'
          ? { challengeNodeId: parsed.challengeNodeId }
          : {}),
        ...(typeof parsed.challengeAttemptId === 'string'
          ? { challengeAttemptId: parsed.challengeAttemptId }
          : {}),
        camYaw:
          typeof parsed.camYaw === 'number' && Number.isFinite(parsed.camYaw)
            ? parsed.camYaw
            : undefined,
      };
    }
    return null;
  } catch {
    try {
      store?.removeItem(key);
    } catch {
      /* ignore */
    }
    return null;
  }
}
