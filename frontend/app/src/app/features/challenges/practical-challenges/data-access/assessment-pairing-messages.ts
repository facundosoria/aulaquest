import { I18nPort } from '../../../../core/i18n';

import {
  AssessmentSessionStatus,
  knownActivationState,
  knownCleanupState,
} from './assessment-pairing.models';
import { AssessmentPairingError } from './assessment-pairing.service';
import { isAppConnected } from './launch-state';
import { languageFailureKey } from './write-http-error';

/** What the launch page shows when a pairing call failed. */
export interface PairingFailureView {
  /** Text for the student, in the active language, chosen by the problem `type`. */
  readonly message: string;
  /** False when asking for another code cannot help (the attempt is not theirs, closed or unsafe). */
  readonly canRequestCode: boolean;
  /** Seconds to wait before asking again, when the backend said so. */
  readonly retryAfterSeconds?: number;
}

const KEY = 'attemptLaunch.failure';

/**
 * Explains a failed pairing call by its problem `type` (CON-600), never by the backend message.
 * @param i18n translation port, read in the active language
 * @param error rejection of {@link AssessmentPairingService}
 * @returns the text and whether another code can be requested
 */
export function describePairingFailure(i18n: I18nPort, error: unknown): PairingFailureView {
  const generic: PairingFailureView = { message: i18n.t(`${KEY}.generic`), canRequestCode: true };
  if (!(error instanceof AssessmentPairingError)) {
    return generic;
  }
  const language_message = languageFailureKey(error.code ?? error.type);
  if (language_message) return { message: i18n.t(language_message), canRequestCode: false };
  switch (error.type?.split('/').pop()) {
    case 'access-denied':
      return { message: i18n.t(`${KEY}.accessDenied`), canRequestCode: false };
    case 'attempt-not-active':
      return { message: i18n.t(`${KEY}.attemptNotActive`), canRequestCode: false };
    case 'environment-not-eligible':
      return { message: i18n.t(`${KEY}.environmentNotEligible`), canRequestCode: false };
    case 'rate-limited':
      return rateLimited(i18n, error);
    case 'assessment-disabled':
      return { message: i18n.t(`${KEY}.assessmentDisabled`), canRequestCode: true };
    case 'assessment-not-configured':
      return { message: i18n.t(`${KEY}.assessmentNotConfigured`), canRequestCode: true };
    case 'pairing-code-conflict':
      return { message: i18n.t(`${KEY}.pairingCodeConflict`), canRequestCode: true };
    default:
      return generic;
  }
}

function rateLimited(i18n: I18nPort, error: AssessmentPairingError): PairingFailureView {
  const seconds = Number(error.retryAfter);
  if (!Number.isFinite(seconds) || seconds <= 0) {
    return { message: i18n.t(`${KEY}.rateLimited`), canRequestCode: true };
  }
  const wait = Math.ceil(seconds);
  return {
    message: i18n.t(`${KEY}.rateLimitedWait`, { wait: formatWait(i18n, wait) }),
    canRequestCode: true,
    retryAfterSeconds: wait,
  };
}

function formatWait(i18n: I18nPort, seconds: number): string {
  if (seconds < 60) {
    return seconds === 1
      ? i18n.t(`${KEY}.oneSecond`)
      : i18n.t(`${KEY}.seconds`, { count: seconds });
  }
  const minutes = Math.ceil(seconds / 60);
  return minutes === 1 ? i18n.t(`${KEY}.oneMinute`) : i18n.t(`${KEY}.minutes`, { count: minutes });
}

/** What the launch page shows about the desktop session (SWF-005). */
export interface SessionStatusView {
  readonly label: string;
  readonly tone: 'neutral' | 'success' | 'gold' | 'danger';
  /** True when the attempt is closed and the app cannot be opened for it anymore. */
  readonly closed: boolean;
}

/**
 * Describes the desktop session of the attempt. Offline is shown plainly: it is never a penalty
 * and the deadline keeps running (SES-008, SES-009).
 * @param i18n translation port, read in the active language
 * @param status the status read from the backend
 * @returns label, tone and whether the attempt is closed
 */
export function describeSessionStatus(
  i18n: I18nPort,
  status: AssessmentSessionStatus,
): SessionStatusView {
  const view = (
    key: string,
    tone: SessionStatusView['tone'],
    closed = false,
  ): SessionStatusView => ({
    label: i18n.t(`attemptLaunch.status.${key}`),
    tone,
    closed,
  });
  if (status.closedAt) {
    return view(status.closeReason === 'EXPIRED' ? 'expired' : 'submitted', 'neutral', true);
  }
  switch (status.session) {
    case 'ACTIVE':
      return describeConnection(view, status.connection);
    case 'REVOKED':
      return view('revoked', 'neutral');
    case 'ENDED':
    case 'EXPIRED':
      return view('ended', 'neutral');
    default:
      // Nothing linked yet: the next move is the student's, so it reads as attention.
      return view('none', 'gold');
  }
}

/** Only a reported `ONLINE` is shown as connected; a missing flag is not a connection. */
function describeConnection(
  view: (key: string, tone: SessionStatusView['tone']) => SessionStatusView,
  connection: AssessmentSessionStatus['connection'],
): SessionStatusView {
  switch (connection) {
    case 'ONLINE':
      return view('online', 'success');
    case 'OFFLINE':
      return view('offline', 'gold');
    default:
      return view('unknown', 'neutral');
  }
}

/** Moment of the async activation, which decides the truthful note under the session status. */
export type AttemptLifecyclePhase =
  'legacy' | 'preparing' | 'waitingDesktop' | 'activating' | 'active' | 'aborted';

/** What the launch page says about the academic timer and the technical end of the attempt. */
export interface AttemptLifecycleView {
  readonly phase: AttemptLifecyclePhase;
  /** Note about the academic timer, or null when there is nothing to add (legacy/aborted). */
  readonly note: string | null;
  /** True only when Practical applied the activation and reported its instant. */
  readonly timerStarted: boolean;
  /** Whether the attempt opted into activation: until it is active no deadline exists. */
  readonly activationRequired: boolean;
  readonly aborted: boolean;
  /** Repository cleanup still running; the page keeps reading the status to show its outcome. */
  readonly cleanupPending: boolean;
  /** Why the attempt was closed technically, in words; null when it was not aborted. */
  readonly abortReason: string | null;
  /** Where the repository cleanup stands; null when there is nothing to say. */
  readonly cleanup: string | null;
}

const TECHNICAL_ABORT_REASONS: ReadonlySet<string> = new Set([
  'PREPARATION_TIMEOUT',
  'PROVIDER_TERMINAL_FAILURE',
  'ABSOLUTE_DEADLINE_BEFORE_ACTIVATION',
  'ACTIVATION_REFUSED',
  'ACTIVATION_IDENTITY_MISMATCH',
  'DESKTOP_WAIT_LIFETIME_EXPIRED',
]);

const LEGACY_LIFECYCLE: AttemptLifecycleView = {
  phase: 'legacy',
  note: null,
  timerStarted: false,
  activationRequired: false,
  aborted: false,
  cleanupPending: false,
  abortReason: null,
  cleanup: null,
};

/**
 * Describes the async activation without inventing states: a missing or unknown field keeps the
 * previous screen; the timer is only declared started when `activation_state=ACTIVE` and
 * `activated_at` are both present (contract revision 1).
 * @param i18n translation port, read in the active language
 * @param status session status read from the backend, or null before the first read
 * @returns the phase, the timer note and the abort/cleanup texts
 */
export function describeAttemptLifecycle(
  i18n: I18nPort,
  status: AssessmentSessionStatus | null,
): AttemptLifecycleView {
  if (!status) return LEGACY_LIFECYCLE;
  const activation = knownActivationState(status);
  if (status.activationSupported !== true || activation === null) return LEGACY_LIFECYCLE;
  // A submitted or expired attempt is over: the existing closed status says so, and no timer note
  // may claim it is still running.
  if (status.closedAt) return LEGACY_LIFECYCLE;
  const activationRequired = status.activationRequired !== false;
  if (activation === 'NOT_REQUIRED') return LEGACY_LIFECYCLE;
  if (activation === 'ABORTED') return abortedLifecycle(i18n, status);
  if (activation === 'ACTIVE') {
    return {
      ...LEGACY_LIFECYCLE,
      phase: status.activatedAt ? 'active' : 'activating',
      note: i18n.t(
        status.activatedAt
          ? 'attemptLaunch.activation.active'
          : 'attemptLaunch.activation.activating',
      ),
      timerStarted: status.activatedAt !== null && status.activatedAt !== undefined,
      activationRequired,
    };
  }
  if (!activationRequired) return LEGACY_LIFECYCLE;
  if (status.workspaceStatus === 'FAILED') {
    // An activation-required attempt whose repository failed has no academic deadline either, even
    // before Practical reports the abort state: keep the legacy failed callout and hide the timer.
    return { ...LEGACY_LIFECYCLE, activationRequired: true };
  }
  if (status.workspaceStatus === 'READY' || status.workspaceReadyAt) {
    const activating = isAppConnected(status);
    return {
      ...LEGACY_LIFECYCLE,
      phase: activating ? 'activating' : 'waitingDesktop',
      note: i18n.t(
        activating
          ? 'attemptLaunch.activation.activating'
          : 'attemptLaunch.activation.waitingDesktop',
      ),
      activationRequired,
    };
  }
  return {
    ...LEGACY_LIFECYCLE,
    phase: 'preparing',
    note: i18n.t('attemptLaunch.activation.preparing'),
    activationRequired,
  };
}

function abortedLifecycle(i18n: I18nPort, status: AssessmentSessionStatus): AttemptLifecycleView {
  return {
    ...LEGACY_LIFECYCLE,
    phase: 'aborted',
    activationRequired: true,
    aborted: true,
    cleanupPending: knownCleanupState(status) === 'PENDING',
    abortReason: describeTechnicalAbort(i18n, status.technicalAbortReason),
    cleanup: describeCleanup(i18n, status.cleanupState, status.cleanupReason),
  };
}

/**
 * Explains a technical abort by its stable reason, never by a raw code. An unknown reason uses the
 * generic text, so a new backend reason does not break the screen.
 * @param i18n translation port, read in the active language
 * @param reason stable reason or an unknown value
 * @returns the text for the student
 */
export function describeTechnicalAbort(i18n: I18nPort, reason: unknown): string {
  const key =
    typeof reason === 'string' && TECHNICAL_ABORT_REASONS.has(reason) ? reason : 'generic';
  return i18n.t(`attemptLaunch.aborted.reasons.${key}`);
}

const WORKSPACE_START_FAILURE_CODES: ReadonlySet<string> = new Set([
  'PRACTICAL_BUG_FIX_BASELINE_NOT_READY',
  'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
]);

/**
 * Whether Motor's start failure code has its own text. Any other code keeps the generic text and
 * is shown in small print by the launch page.
 * @param code `workspace_preparation_error` as Motor reports it
 * @returns true when {@link describeWorkspaceStartFailure} explains the code
 */
export function isKnownWorkspaceStartFailure(code: string | null | undefined): boolean {
  return typeof code === 'string' && WORKSPACE_START_FAILURE_CODES.has(code);
}

/**
 * Explains why Practical refused to prepare the repository of an attempt start, by its stable code.
 * @param i18n translation port, read in the active language
 * @param code `workspace_preparation_error` as Motor reports it, or null when there is none
 * @returns the text, or null when there is no known code to explain
 */
export function describeWorkspaceStartFailure(
  i18n: I18nPort,
  code: string | null | undefined,
): string | null {
  if (!isKnownWorkspaceStartFailure(code)) return null;
  return i18n.t(`attemptLaunch.aborted.startFailures.${code}`);
}

/**
 * Explains where the repository cleanup stands, using Practical's own truth. `NOT_REQUIRED` and
 * unknown values say nothing; the page never claims a compensation it cannot prove.
 * @param i18n translation port, read in the active language
 * @param state cleanup state reported by Practical
 * @returns the text, or null when there is nothing to say
 */
export function describeCleanup(
  i18n: I18nPort,
  state: string | null | undefined,
  reason?: string | null,
): string | null {
  switch (state) {
    case 'PENDING':
      return i18n.t(
        reason === 'CLEANUP_RETRY_PENDING'
          ? 'attemptLaunch.aborted.cleanup.PENDING_RETRY'
          : 'attemptLaunch.aborted.cleanup.PENDING',
      );
    case 'CONFIRMED':
      return i18n.t('attemptLaunch.aborted.cleanup.CONFIRMED');
    case 'PRESERVED':
      if (reason === 'REPOSITORY_HAS_STUDENT_WORK') {
        return i18n.t('attemptLaunch.aborted.cleanup.PRESERVED_STUDENT_WORK');
      }
      if (reason === 'OWNERSHIP_UNPROVEN') {
        return i18n.t('attemptLaunch.aborted.cleanup.PRESERVED_OWNERSHIP');
      }
      return i18n.t('attemptLaunch.aborted.cleanup.PRESERVED');
    default:
      return null;
  }
}

/**
 * Explains the technical compensation of an aborted attempt with Motor's own phase. A missing
 * phase says nothing; `REJECTED` is shown as unresolved, never as restored. This is the only
 * compensation truth the frontend reads (Practical owns session/cleanup, Motor owns resources).
 * @param i18n translation port, read in the active language
 * @param phase Motor provisioning phase, or null while unknown
 * @returns the text, or null when there is nothing to say
 */
export function describeCompensation(
  i18n: I18nPort,
  phase: string | null | undefined,
): string | null {
  switch (phase) {
    case 'COMPENSATION_NOT_REQUIRED':
      return i18n.t('attemptLaunch.aborted.compensation.NOT_REQUIRED');
    case 'COMPENSATION_PENDING':
      return i18n.t('attemptLaunch.aborted.compensation.PENDING');
    case 'COMPENSATION_CONFIRMED':
      return i18n.t('attemptLaunch.aborted.compensation.CONFIRMED');
    case 'COMPENSATION_REJECTED':
      return i18n.t('attemptLaunch.aborted.compensation.REJECTED');
    default:
      return null;
  }
}

/** Whether Motor's phase can still change for an aborted attempt, so the page keeps reading it. */
export function compensationStillPending(phase: string | null | undefined): boolean {
  return phase === null || phase === undefined || phase === 'COMPENSATION_PENDING';
}
