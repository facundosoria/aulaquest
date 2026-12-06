import { Criterion } from './authoring-criteria';

/**
 * A platform AI request still running, kept per course in this browser so the teacher can leave
 * or reload and pick it up from the calibration hub. It holds what the flow needs to rebuild the
 * screen; no account data. The server cannot list the active request yet (pending P4), so another
 * browser or device does not see it.
 */
export interface PendingAuthoringJob {
  kind: 'preflight' | 'proposal';
  id?: string;
  idempotencyKey?: string;
  /** The preflight the proposal came from, when `kind` is `proposal`. */
  preflightId?: string;
  rubricName: string;
  caseCount: number;
  userPrompt: string;
  criteria: Criterion[];
  templateId: string;
  startedAt: number;
}

const storageKey = (courseId: string): string => `aiRequest.${courseId}`;

/** Browser storage that may be missing or throw (private mode, blocked site data). */
export type StorageLike = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/** The feature of `OrganizationScopedStorageService` where the pending request lives. */
export const PENDING_JOB_FEATURE = 'calibration';

/** One feature of the account-scoped browser storage (`OrganizationScopedStorageService`). */
export interface ScopedStorage {
  getItem(feature: string, key: string): string | null;
  setItem(feature: string, key: string, value: string): void;
  removeItem(feature: string, key: string): void;
}

/**
 * @param storage the account-scoped browser storage
 * @returns the pending requests of this account and organization as plain browser storage, so a
 *   request started by one account is never resumed by another on the same browser
 */
export function pendingJobStorage(storage: ScopedStorage): StorageLike {
  return {
    getItem: key => storage.getItem(PENDING_JOB_FEATURE, key),
    setItem: (key, value) => storage.setItem(PENDING_JOB_FEATURE, key, value),
    removeItem: key => storage.removeItem(PENDING_JOB_FEATURE, key),
  };
}

export function savePendingJob(
  courseId: string,
  job: PendingAuthoringJob,
  storage: StorageLike | null,
): void {
  try {
    storage?.setItem(storageKey(courseId), JSON.stringify(job));
  } catch {
    // Without storage the request still runs; it just cannot be resumed after leaving.
  }
}

/** @returns the request left running in this course, or null (also when the data is damaged) */
export function readPendingJob(
  courseId: string,
  storage: StorageLike | null,
): PendingAuthoringJob | null {
  try {
    const raw = storage?.getItem(storageKey(courseId));
    if (!raw) return null;
    const value: unknown = JSON.parse(raw);
    return isPendingJob(value) ? value : null;
  } catch {
    return null;
  }
}

export function clearPendingJob(courseId: string, storage: StorageLike | null): void {
  try {
    storage?.removeItem(storageKey(courseId));
  } catch {
    // Nothing to clean when storage is not available.
  }
}

function isPendingJob(value: unknown): value is PendingAuthoringJob {
  if (typeof value !== 'object' || value === null) return false;
  const job = value as Partial<PendingAuthoringJob>;
  return (
    (job.kind === 'preflight' || job.kind === 'proposal') &&
    (typeof job.id === 'string' || typeof job.idempotencyKey === 'string') &&
    typeof job.rubricName === 'string' &&
    typeof job.caseCount === 'number' &&
    typeof job.userPrompt === 'string' &&
    Array.isArray(job.criteria)
  );
}
