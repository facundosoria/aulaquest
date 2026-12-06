/**
 * One-time pairing code issued for an attempt (CON-205). The code is valid for a few minutes,
 * can be used once, and requesting another one invalidates it.
 */
export interface PairingCode {
  /** The code shown to the student, `XXXX-XXXX`. */
  readonly code: string;
  /** ISO-8601 instant after which the code no longer works. */
  readonly expiresAt: string;
  /** Ready-made `tpi-assessment://pair?code=...` link (installed apps; unused in container mode). */
  readonly launchUri: string;
  /**
   * Pinned image of the desktop app for the `docker run` of container mode; absent while the
   * backend has no image configured.
   */
  readonly desktopImageRef?: string | null;
  /**
   * One-line PowerShell command that pulls the pinned image and starts the app detached; absent
   * unless the backend has a launch script base URL configured.
   */
  readonly windowsLaunchCommand?: string | null;
  /** One-line `curl | sh` equivalent for Linux; absent under the same condition. */
  readonly unixLaunchCommand?: string | null;
}

/** Newest session of the attempt (SES-008). */
export type AssessmentSessionState = 'NONE' | 'ACTIVE' | 'ENDED' | 'REVOKED' | 'EXPIRED';

/** Connection flag of an active session: offline is never a penalty (SES-008). */
export type AssessmentConnection = 'ONLINE' | 'OFFLINE';

/** Why the attempt closed. */
export type AttemptCloseReason = 'SUBMIT' | 'EXPIRED';

/**
 * State of the student repository while it is created in the background. A missing value means the
 * repository is ready (legacy attempts or a backend that does not report it).
 */
export type WorkspaceStatus = 'PROVISIONING' | 'READY' | 'FAILED';

/**
 * Applied activation state of an async practical attempt (contract revision 1). `NOT_REQUIRED` is
 * a legacy or inline attempt: the academic start is not gated by the desktop.
 */
export type ActivationState = 'PENDING' | 'ACTIVE' | 'ABORTED' | 'NOT_REQUIRED';

/** Where the repository cleanup of an aborted attempt stands; Practical owns it. */
export type CleanupState = 'NOT_REQUIRED' | 'PENDING' | 'CONFIRMED' | 'PRESERVED';

/**
 * Why an async practical attempt was closed technically. An unknown value is tolerated and shown
 * with the generic text, never as the raw code.
 */
export type TechnicalAbortReason =
  | 'PREPARATION_TIMEOUT'
  | 'PROVIDER_TERMINAL_FAILURE'
  | 'ABSOLUTE_DEADLINE_BEFORE_ACTIVATION'
  | 'ACTIVATION_REFUSED'
  | 'ACTIVATION_IDENTITY_MISMATCH'
  | 'DESKTOP_WAIT_LIFETIME_EXPIRED';

const ACTIVATION_STATES: ReadonlySet<string> = new Set<ActivationState>([
  'PENDING',
  'ACTIVE',
  'ABORTED',
  'NOT_REQUIRED',
]);

const CLEANUP_STATES: ReadonlySet<string> = new Set<CleanupState>([
  'NOT_REQUIRED',
  'PENDING',
  'CONFIRMED',
  'PRESERVED',
]);

/**
 * The activation state worth acting on. A missing, `null` or unknown value means a peer that does
 * not report the activation contract: the screen keeps the legacy behavior.
 * @param status session status read from the backend, or null before the first read
 * @returns the known activation state, or null when there is nothing to act on
 */
export function knownActivationState(
  status: AssessmentSessionStatus | null,
): ActivationState | null {
  const raw = status?.activationState;
  return raw && ACTIVATION_STATES.has(raw) ? raw : null;
}

/**
 * The cleanup state worth showing. Unknown values are ignored, like a missing field.
 * @param status session status read from the backend, or null before the first read
 * @returns the known cleanup state, or null when there is nothing to show
 */
export function knownCleanupState(status: AssessmentSessionStatus | null): CleanupState | null {
  const raw = status?.cleanupState;
  return raw && CLEANUP_STATES.has(raw) ? raw : null;
}

/**
 * What the web shows about the desktop session of an attempt (SWF-005). Every field but
 * `session` may be absent or `null`: the backend sends `null` for the ones that do not apply, so
 * callers check them by value, never against `undefined` alone.
 */
export interface AssessmentSessionStatus {
  readonly session: AssessmentSessionState;
  /** Only while the session is active. */
  readonly connection?: AssessmentConnection | null;
  /** Last signal received from the app, only while the session is active. */
  readonly lastSignalAt?: string | null;
  /** Deadline of the attempt, never moved by the connection (SES-009). */
  readonly deadline?: string | null;
  readonly closedAt?: string | null;
  readonly closeReason?: AttemptCloseReason | null;
  /** Until when pending activity is still accepted after the close. */
  readonly acceptingPendingActivityUntil?: string | null;
  /** Repository state; absent or `null` when the backend does not report it (no chip then). */
  readonly workspaceStatus?: WorkspaceStatus | null;

  // Async activation contract (revision 1). Every field is optional: an older Practical or a
  // legacy attempt omits them and the launch screen keeps its previous behavior.
  /** Practical supports activation; absent on an older peer. */
  readonly activationSupported?: boolean | null;
  /** The attempt was opened with activation_required=true. */
  readonly activationRequired?: boolean | null;
  /** Practical-applied activation state; absent on a legacy attempt or peer. */
  readonly activationState?: ActivationState | null;
  /** Server instant of the applied activation; null while pending. */
  readonly activatedAt?: string | null;
  /** Authoritative academic deadline after activation; null before it. */
  readonly activationDeadline?: string | null;
  /** End of the 120 s repository preparation window; null once READY/FAILED. */
  readonly preparationDeadlineAt?: string | null;
  /** Earlier of preparation and absolute deadlines; null once activated. */
  readonly technicalDeadlineAt?: string | null;
  /** Instant the repository became READY; null while preparing or failed. */
  readonly workspaceReadyAt?: string | null;
  readonly technicalAbortedAt?: string | null;
  readonly technicalAbortReason?: TechnicalAbortReason | null;
  /** Repository cleanup state; Practical truth, never a compensation claim. */
  readonly cleanupState?: CleanupState | null;
  readonly cleanupReason?: string | null;
}
