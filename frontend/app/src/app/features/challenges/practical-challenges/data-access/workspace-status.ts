import { AssessmentSessionStatus, WorkspaceStatus } from './assessment-pairing.models';

/** How often the session status is read while the repository is still being created. */
export const WORKSPACE_PROVISIONING_POLL_MS = 2_000;

const KNOWN_WORKSPACE_STATUSES: ReadonlySet<string> = new Set<WorkspaceStatus>([
  'PROVISIONING',
  'READY',
  'FAILED',
]);

/**
 * The repository state worth showing. A missing, `null` or unknown value is not a state: the page
 * then behaves as before the field existed.
 * @param status session status read from the backend, or null before the first read
 * @returns the repository state, or null when there is nothing to show
 */
export function knownWorkspaceStatus(
  status: AssessmentSessionStatus | null,
): WorkspaceStatus | null {
  const raw = status?.workspaceStatus;
  return raw && KNOWN_WORKSPACE_STATUSES.has(raw) ? raw : null;
}

/**
 * Time between two session status reads: fast while the repository is being created, so the chip
 * flips soon after it is ready, and the regular cadence otherwise.
 * @param status session status read from the backend, or null before the first read
 * @param idleMs regular cadence
 * @returns milliseconds until the next read
 */
export function sessionPollIntervalMs(
  status: AssessmentSessionStatus | null,
  idleMs: number,
): number {
  return knownWorkspaceStatus(status) === 'PROVISIONING' ? WORKSPACE_PROVISIONING_POLL_MS : idleMs;
}
