import type { Stack } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import type { ProvisionFailureClass } from '../repository-provisioning';
import type { PreparedWorkspace } from '../ports/ide-provider';
import type { StoredSession } from '../ports/secure-storage';
import type { SessionStateStore } from '../session-state';
import type { ImageRole, VerifiedImage } from './image-provisioner';
import type { SetupDiskFacts } from './disk-facts';
import type { AttemptIdentity, AttemptKeySource } from './attempt';

/**
 * Types of the environment setup sequence that runs after pairing (DSK-005, DSK-020; design
 * `environment-setup`, sections 2 and 10). Nothing here knows Docker, Electron or Git: the sequence
 * reaches them through the step ports below.
 */

/** The six steps of the sequence, in order. The renderer shows them with these ids. */
export const SETUP_STEP_IDS = [
  'validate',
  'images',
  'workspace',
  'repository',
  'editor',
  'report',
] as const;
export type SetupStepId = (typeof SETUP_STEP_IDS)[number];

export type SetupStepStatus = 'pending' | 'active' | 'done' | 'failed' | 'skipped';

/** The state machine of design section 2.1. A running state is named after its step. */
export type SetupRunningKind =
  | 'VALIDATING'
  | 'PULLING_IMAGES'
  | 'PREPARING_WORKSPACE'
  | 'PROVISIONING_REPOSITORY'
  | 'STARTING_IDE'
  | 'REPORTING';

export const STEP_OF_STATE: Readonly<Record<SetupRunningKind, SetupStepId>> = {
  VALIDATING: 'validate',
  PULLING_IMAGES: 'images',
  PREPARING_WORKSPACE: 'workspace',
  PROVISIONING_REPOSITORY: 'repository',
  STARTING_IDE: 'editor',
  REPORTING: 'report',
};

export const STATE_OF_STEP: Readonly<Record<SetupStepId, SetupRunningKind>> = {
  validate: 'VALIDATING',
  images: 'PULLING_IMAGES',
  workspace: 'PREPARING_WORKSPACE',
  repository: 'PROVISIONING_REPOSITORY',
  editor: 'STARTING_IDE',
  report: 'REPORTING',
};

/**
 * What the student is asked to do about a failure (design section 8): the provisioning classes plus
 * `CHALLENGE_CONFIG` (the delivered challenge is wrong: contact the teacher). `CANCELLED` is a state,
 * not a failure.
 */
export type SetupFailureClass = Exclude<ProvisionFailureClass, 'CANCELLED'> | 'CHALLENGE_CONFIG';

/** Why the sequence was cancelled. Only `user` is the student's own decision. */
export type SetupCancelCause = 'user' | 'session-ended' | 'app-quit';

export interface SetupFailure {
  readonly step: SetupStepId;
  /** Machine-readable reason (`stack-invalid`, `network`, `workspace-conflict`, ...). Never shown as is. */
  readonly reason: string;
  readonly failureClass: SetupFailureClass;
  /** True when the student can sensibly try again (a manual Retry); in-step retries came before. */
  readonly retryable: boolean;
  readonly retryAfterSec?: number;
  /** Only for a disk-full failure: the measured amounts, to word an actionable message. */
  readonly disk?: SetupDiskFacts;
}

export type SetupState =
  | { readonly kind: 'IDLE' }
  | { readonly kind: SetupRunningKind }
  | { readonly kind: 'READY' }
  | { readonly kind: 'FAILED'; readonly failure: SetupFailure }
  | { readonly kind: 'CANCELLED'; readonly cause: SetupCancelCause };

/** Progress inside a step. Numbers and phases only: no URL, path or secret (DSK-020). */
export type SetupDetail =
  | {
      readonly kind: 'images';
      readonly done: number;
      /** Images in the set; 0 while the platform images are still being resolved ("checking"). */
      readonly total: number;
      /** The role of the image being downloaded right now; absent while nothing downloads. */
      readonly current?: ImageRole;
      readonly bytesDone?: number;
      readonly bytesTotal?: number;
    }
  | {
      readonly kind: 'repository';
      readonly phase: 'connecting' | 'transferring' | 'finalizing';
      readonly percent?: number;
    }
  | {
      readonly kind: 'editor';
      readonly phase: 'image' | 'workspace' | 'container' | 'waiting';
    }
  /** The setup is waiting for the authoritative READY + desktop activation, before any clone. */
  | {
      readonly kind: 'activation';
      readonly phase: ActivationWaitPhase;
    };

/** Where the pre-repository activation wait is. */
export type ActivationWaitPhase = 'preparing-repository' | 'waiting-desktop' | 'activating';

/**
 * What the server says about activation and the repository cleanup (revision 1). The desktop shows a
 * timer only when `state` is ACTIVE and `deadline` is present; PENDING means the repository may be
 * READY but the academic start/data plane are not open yet. Compensation is Motor truth and is never
 * claimed here.
 */
export interface SetupActivationView {
  readonly state: 'PENDING' | 'ACTIVE' | 'ABORTED' | 'NOT_REQUIRED';
  readonly phase?: ActivationWaitPhase;
  /** The authoritative academic deadline: present only once activated. */
  readonly deadline?: string;
  readonly technicalAbortReason?: string;
  readonly cleanupState?: 'NOT_REQUIRED' | 'PENDING' | 'CONFIRMED' | 'PRESERVED';
  readonly cleanupReason?: string;
  readonly technicalDeadlineAt?: string;
  /** The attempt stays open past its deadline for a late delivery (MARK_LATE). */
  readonly acceptsLateDelivery?: boolean;
}

/**
 * What the renderer may know about the setup (design section 2.6). It never carries a token, a
 * secret, the repository URL, raw engine or provisioner output, or the stack.
 */
export interface SetupView {
  /** Abort, cleanup or cancellation persistence is still pending. */
  readonly cancelling?: boolean;
  readonly state: 'idle' | 'running' | 'ready' | 'failed' | 'cancelled';
  readonly steps: readonly { readonly id: SetupStepId; readonly status: SetupStepStatus }[];
  readonly detail?: SetupDetail;
  /** A failure inside the step is being retried automatically (IDE-019); the student only waits. */
  readonly retrying?: { readonly step: SetupStepId; readonly attempt: number; readonly of: number };
  /**
   * The backend is still creating the attempt's repository and the step keeps asking (its own time
   * budget, not the `retrying` attempts). Numbers only; the renderer words it.
   */
  readonly preparing?: {
    readonly step: SetupStepId;
    /** Tries made so far (1 after the first "not ready" answer). */
    readonly attempt: number;
    /** Whole seconds since the first "not ready" answer. */
    readonly elapsedSec: number;
    /** Whole seconds the step waits in total before giving up. */
    readonly budgetSec: number;
  };
  readonly failure?: {
    readonly step: SetupStepId;
    readonly class: SetupFailureClass;
    /** Written by the app per failure class, never copied from Docker, a provisioner or the server. */
    readonly message: string;
    /** `step/reason` (for example `repository/workspace-conflict`): a code to quote to support, never free text. */
    readonly code: string;
    readonly retryable: boolean;
    readonly retryAfterSec?: number;
  };
  readonly cancelCause?: SetupCancelCause;
  /** For example a development stack substitution, a session-keyed workspace or the fixture mock. */
  readonly notice?: string;
  /** Activation/technical-abort truth from the server; absent for legacy attempts. */
  readonly activation?: SetupActivationView;
  readonly canCancel: boolean;
  readonly canRetry: boolean;
}

// ---------------------------------------------------------------------------------------------
// Steps (the ports of the sequence)
// ---------------------------------------------------------------------------------------------

/** What a step may use. Built by the orchestrator in `VALIDATING`; nothing in it is secret. */
export interface SetupContext {
  /** The paired session id: the `tpi.session` label of every container and network. */
  readonly sessionId: string;
  readonly attempt: AttemptIdentity;
  /** The attempt repository. `authorLogin`/`authorEmail` are the optional delivered identity. */
  readonly repo: {
    readonly url: string;
    readonly branch: string;
    readonly authorLogin?: string | undefined;
    readonly authorEmail?: string | undefined;
  };
  /**
   * The stack that RUNS: the delivered one, or the example stack when the images step substituted it
   * (development only, behind `TPI_DEV_STACK_SUBSTITUTE`, and only for an image that does not exist).
   */
  readonly stack: Stack;
  /** The delivered stack, parsed. Equal to `stack` unless the images step substituted it. */
  readonly deliveredStack: Stack;
  /** The delivered stack exactly as it came over the wire (input of `stackHash`, read only). */
  readonly stackWire: Readonly<Record<string, unknown>>;
  /** Lowercase hex SHA-256 of the JCS bytes of `stackWire`. */
  readonly stackHash: string;
  /** The images the `images` step ensured (platform images and the stack's), for the steps after it. */
  readonly images?: readonly VerifiedImage[];
  /**
   * The attempt's workspace, as the `workspace` step left it: the volume exists, the networks and the
   * IDE proxy are up and nothing mounts it. The `repository` step provisions into it (P3 to P5).
   */
  readonly workspace?: PreparedWorkspace;
  /**
   * Diagnostic hash from an earlier report. It is not delivery evidence: the report step owns
   * de-duplication in memory and never trusts a supplied or persisted hash.
   */
  readonly reportedHash?: string;
  /**
   * When the IDE of this attempt started the last time, if it ever did (an earlier run of the app):
   * the report step emits `IDE_RESTARTED` from it (DSK-015).
   */
  readonly previousIdeStartedAt?: string;
  /**
   * When the repository was provisioned into this attempt's workspace before, if it ever was: a
   * `provisioned` outcome after that means the workspace was empty again (DSK-012).
   */
  readonly previousProvisionedAt?: string;
}

export interface SetupStepOptions {
  /** Aborted on cancel: the step stops, cleans what it created and settles (design section 2.5). */
  readonly signal: CancellationToken;
  readonly onDetail: (detail: SetupDetail) => void;
}

/** How a step failed. `retry` is the IDE-019 policy: `yes` inside the step, `once` after verifying the session. */
export interface StepFailure {
  /** Diagnostic only; never persisted or sent to the renderer. */
  readonly detail?: string;
  readonly reason: string;
  readonly failureClass: SetupFailureClass;
  readonly retry: 'yes' | 'once' | 'no';
  readonly retryAfterSec?: number;
  /** Only for `disk-full`: measured amounts for the actionable message (never Docker output). */
  readonly disk?: SetupDiskFacts;
}

/**
 * The Docker daemon refused this user midway (DSK-031): a configuration failure, never retried and
 * never an `ENV_DEGRADED` (the daemon did not stop). Every step maps the `permission` code to it.
 */
export const DOCKER_PERMISSION_FAILURE: StepFailure = {
  reason: 'docker-permission',
  failureClass: 'DOCKER_PERMISSION',
  retry: 'no',
};

export type StepOutcome =
  /**
   * Finished. `notice` is shown next to the steps (for example "the repository is a local fixture").
   * What a step learned travels on in the context of the steps after it: `stack` is the stack that
   * RUNS when the step substituted it, `images` what the engine confirmed, `workspace` what the
   * workspace step prepared, `reportedHash` the report that was handed over (and is kept in the
   * record).
   */
  | {
      readonly kind: 'done';
      /** Worded each time the view is built, so it follows a change of language. */
      readonly notice?: () => string;
      readonly stack?: Stack;
      readonly images?: readonly VerifiedImage[];
      readonly workspace?: PreparedWorkspace;
      readonly reportedHash?: string;
    }
  /** Not part of this build or not needed: the step is listed as skipped and the sequence goes on. */
  | { readonly kind: 'skipped'; readonly notice?: () => string }
  | { readonly kind: 'failed'; readonly failure: StepFailure }
  /** The session is no longer active (a provisioner's `session-ended`, a rejected token accessor). */
  | { readonly kind: 'session-ended' };

/**
 * One step of the sequence. It resolves with an outcome for every EXPECTED result; rejecting is for
 * programming errors (the orchestrator maps it to `internal`, or to the end of the session for a
 * `SessionEndedError`). Every step is idempotent: running it twice skips finished work (design 2.4).
 */
export interface SetupStepPort {
  run(context: SetupContext, options: SetupStepOptions): Promise<StepOutcome>;
}

/** The five steps after `validate`, which the orchestrator itself performs. */
export interface SetupSteps {
  readonly images: SetupStepPort;
  readonly workspace: SetupStepPort;
  readonly repository: SetupStepPort;
  readonly editor: SetupStepPort;
  readonly report: SetupStepPort;
}

// ---------------------------------------------------------------------------------------------
// Persistence
// ---------------------------------------------------------------------------------------------

/**
 * The small index kept in `userData/setup-state.json` (design section 2.3): no secrets, no URL, no
 * stack. Docker is the source of truth; this only de-duplicates and explains.
 */
export interface SetupRecord {
  readonly version: 1;
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly attemptKeySource: AttemptKeySource;
  readonly workspaceVolume: string;
  /** Lowercase hex SHA-256 of the JCS of the delivered stack. Absent when the stack could not be hashed. */
  readonly stackHash?: string;
  /** The last step the sequence entered. */
  readonly lastStep: SetupStepId;
  readonly failure?: {
    readonly step: SetupStepId;
    readonly reason: string;
    readonly failureClass: SetupFailureClass;
    readonly retryable: boolean;
  };
  readonly cancelled?: SetupCancelCause;
  /** ISO instants. */
  readonly provisionedAt?: string;
  readonly ideStartedAt?: string;
  readonly reportedHash?: string;
  readonly updatedAt: string;
}

/**
 * Where the record lives. One record: the app has one session at a time. `load` returns whatever is
 * stored (another session's record included: the orchestrator compares), or `undefined`. Never
 * rejects for a missing or unreadable file: that is `undefined`.
 */
export interface SetupStateStorePort {
  load(): Promise<SetupRecord | undefined>;
  save(record: SetupRecord): Promise<void>;
  clear(): Promise<void>;
}

/** Removes every container and network of the session, keeping volumes (design 2.5, DSK-009). */
export interface SetupCleanupPort {
  shutdown(sessionId: string): Promise<void>;
}

/** What the orchestrator needs to read of the pairing: its state machine. */
export type SetupSessionSource = Pick<SessionStateStore, 'get' | 'subscribe'>;

/** The paired session as stored by the exchange (without the token). */
export interface SetupSessionLoader {
  load(): Promise<StoredSession | undefined>;
}
