import type { EgressBlockedPayload, Result, SqlGitAttemptView, SqlRun } from '@tpi/contracts';
import type { SqlSaveResult, SqlSubmitResult } from '../main/sql-answer-session';
import type { SqlEnvironmentState } from '../main/adapters/sql-environment';
import type { Locale } from './locale';
import type { TutorialView } from './tutorial';
import type { ReviewSessionStatus } from './review-authoring';

/** What crosses the SQL IPC: a value, or the failure as data (status and Retry-After). */
export type SqlIpcResult<T> =
  | { readonly ok: true; readonly value: T }
  | { readonly ok: false; readonly status: number; readonly retryAfterSeconds?: number };

/** Why a trial could not run on this machine. There is never a silent fallback to another engine. */
export type SqlLocalUnavailableReason =
  | 'docker-missing'
  | 'image-missing'
  | 'engine-mismatch'
  | 'docker-error'
  | 'unsupported-kind'
  | 'cancelled'
  | 'failed';

/** A trial: run here (local image) or on the server (Practical to Sandbox); or why it could not run here. */
export type SqlTrialResult =
  | { readonly source: 'local' | 'server'; readonly run: SqlRun }
  | {
      readonly source: 'local';
      readonly unavailable: SqlLocalUnavailableReason;
      /** Causa de Docker cuando no es una imagen ausente (`docker-error`). */
      readonly detail?: string;
    };

/** What the renderer opens after pairing: the usual flow or the SQL screen. */
export type SqlTargetView =
  | { readonly kind: 'workspace' }
  | { readonly kind: 'sql'; readonly answerPath: string }
  | { readonly kind: 'unavailable' };
import type {
  ArchiveRejection,
  AuthoringFailure,
  ChallengeContext,
  CompositionRejection,
  CompositionResult,
  CompositionStopResult,
  PublishProgress,
  PublishStep,
  TemplateSummary,
  IdeStartStep,
  RequirementsReport,
  RunSummary,
  SessionLostReason,
  SessionState,
  SubmitOutcome,
  SetupView,
  SupervisedComponent,
  TutorErrorCode,
} from '@tpi/core';

/** IPC channel names shared by main, preload and renderer. */
export const IPC_CHANNELS = {
  runChecks: 'checks:run',
  /** Renderer to main: the current `SetupView` of the environment setup. */
  setupState: 'setup:state',
  /** Main to renderer event carrying a `SetupView` on every change of the setup. */
  setupStateChanged: 'setup:state-changed',
  /** Renderer to main: Retry after a failed or cancelled setup (the main process re-checks the gate). */
  setupRetry: 'setup:retry',
  setupCancel: 'setup:cancel',
  ideStop: 'ide:stop',
  ideResume: 'ide:resume',
  ideClose: 'ide:close',
  ideOpen: 'ide:open',
  ideStatus: 'ide:status',
  /** Main to renderer event carrying an `IdeStatus`. */
  ideStatusChanged: 'ide:status-changed',
  /** Renderer to main: get the current preview status (HU24-D-T01). */
  previewStatus: 'preview:status',
  /** Main to renderer event carrying a `PreviewStatus` (HU24-D-T01). */
  previewStatusChanged: 'preview:status-changed',
  /** Renderer to main: reopen a closed backend preview; carries only its opaque id (`preview:<alias>`). */
  previewOpen: 'preview:open',
  /** Renderer to main: the runs of the current session (the run log). */
  runnerRuns: 'runner:runs',
  /** Renderer to main: start the server components of the session stack (stack v2). */
  runnerStartComposition: 'runner:start-composition',
  /** Renderer to main: abort a composition start in flight and stop the runs compositions left up. */
  runnerStopComposition: 'runner:stop-composition',
  /** Main to renderer event carrying a `RunSummary` whenever a run changes state. */
  runnerRunChanged: 'runner:run-changed',
  /** Renderer to main: destinations the egress proxy blocked in this session (RUN-015). */
  runnerBlocked: 'runner:blocked',
  /** Main to renderer event carrying an `EgressBlockedPayload` (CON-110). */
  runnerEgressBlocked: 'runner:egress-blocked',
  /** Renderer to main: current local telemetry buffer and agent health. */
  telemetryStatus: 'telemetry:status',
  /** Renderer to main: the SQL exercise of the session (the attempt is the one of the paired session). */
  sqlTarget: 'sql:target',
  sqlView: 'sql:view',
  sqlRun: 'sql:run',
  sqlVerify: 'sql:verify',
  sqlCancel: 'sql:cancel',
  sqlOpen: 'sql:open',
  sqlEdit: 'sql:edit',
  sqlSave: 'sql:save',
  sqlSubmit: 'sql:submit',
  sqlResolveConflict: 'sql:resolve-conflict',
  sqlUnsaved: 'sql:unsaved',
  sqlEnvStatus: 'sql:env-status',
  sqlEnvPrepare: 'sql:env-prepare',
  sqlEnvCancel: 'sql:env-cancel',
  /** Main to renderer event carrying the current telemetry buffer state. */
  telemetryStatusChanged: 'telemetry:status-changed',
  /** Renderer to main: the current `SessionView`. */
  sessionState: 'session:state',
  /** Main to renderer event carrying a `SessionView` on every change. */
  sessionStateChanged: 'session:state-changed',
  /** Main to renderer event carrying the `SubmitOutcome` of a submit made from the SQL screen. */
  sessionSubmitted: 'session:submitted',
  sessionLogout: 'session:logout',
  /** Renderer to main: submit the attempt (CON-208). No argument: the attempt and the token are main's. */
  sessionSubmit: 'session:submit',
  /** Renderer to main: the automatic submission at the academic deadline, as the main process knows it. */
  deadlineSubmitState: 'deadline:submit-state',
  /** Main to renderer event carrying a `DeadlineSubmissionView` on every change of it. */
  deadlineSubmitStateChanged: 'deadline:submit-state-changed',
  /** Opens the configured web app in the browser (the renderer passes no URL). */
  sessionOpenWeb: 'session:open-web',
  /** Copies the configured web app URL to the clipboard (the renderer passes no text). */
  sessionCopyWebUrl: 'session:copy-web-url',
  /** Renderer to main: the `AppInfo` of this run (static for the life of the app). */
  appInfo: 'app:info',
  /** Renderer to main: the language the student chose (`es`, `en` or `pt`); main refuses anything else. */
  appSetLocale: 'app:set-locale',
  pairingConsent: 'pairing:consent',
  pairingAccept: 'pairing:accept',
  pairingDecline: 'pairing:decline',
  /** Renderer to main: the code the student typed (the link did not open the app, SWF-003). */
  pairingSubmitCode: 'pairing:submit-code',
  /** Main to renderer event with a student-friendly text about a link that was ignored. */
  pairingNotice: 'pairing:notice',
  /** Renderer to main: the current `AuthoringView`. */
  authoringState: 'authoring:state',
  /** Main to renderer event carrying an `AuthoringView` on every change. */
  authoringStateChanged: 'authoring:state-changed',
  /** Dev fallback: enters the professor view with a mock authoring session. */
  authoringDevStart: 'authoring:dev-start',
  authoringEnd: 'authoring:end',
  /** Renderer to main: creates the challenge and uploads its template (the two steps). */
  authoringPublish: 'authoring:publish',
  /** Main to renderer event carrying a `PublishProgress` while `authoringPublish` runs. */
  authoringPublishProgress: 'authoring:publish-progress',
  authoringPickStarter: 'authoring:pick-starter',
  authoringPickZip: 'authoring:pick-zip',
  /** Renderer to main: the current `ReviewView` of reviewer mode. */
  reviewState: 'review:state',
  /** Main to renderer event carrying a `ReviewView` on every change. */
  reviewStateChanged: 'review:state-changed',
  /** Renderer to main: stop the review and remove everything it created. */
  reviewStop: 'review:stop',
  /** Renderer to main: reopen the preview of the ready review. */
  reviewOpenPreview: 'review:open-preview',
  /** Renderer to main: open the read-only code window of the ready review. */
  reviewOpenCode: 'review:open-code',
  /** Renderer to main: leave reviewer mode (stop first). */
  reviewClose: 'review:close',
  /** Renderer to main: the run log of the review. */
  reviewLogs: 'review:logs',
  /** Renderer to main: token lifecycle of the review. */
  reviewSession: 'review:session',
  /** Renderer to main: extend the review token by one step. */
  reviewSessionExtend: 'review:session-extend',
  /** Main to renderer event carrying the review session status on every change. */
  reviewSessionChanged: 'review:session-changed',
  /** Renderer to main: copy the short text summary of the diagnostics to the clipboard. */
  diagnosticsCopy: 'diagnostics:copy',
  /** Renderer to main: ask where to save the diagnostics zip and write it there. */
  diagnosticsSave: 'diagnostics:save',
  /** Renderer to main: what "Remove app data" would remove (a dry run, nothing is changed). */
  dataRemovalInventory: 'data-removal:inventory',
  /** Renderer to main: run "Remove app data" with the workspaces the student chose and confirmed. */
  dataRemovalRun: 'data-removal:run',
  /** Renderer to main: the current `TutorialView` of "prepare my equipment". */
  tutorialState: 'tutorial:state',
  /** Renderer to main: open the tutorial (review screen); only while there is no session. */
  tutorialOpen: 'tutorial:open',
  /** Renderer to main: the Node and C# checkbox of the review screen (one boolean argument). */
  tutorialSetIncludeExtra: 'tutorial:set-include-extra',
  /** Renderer to main: accept the reviewed plan and start the downloads. */
  tutorialAccept: 'tutorial:accept',
  /** Renderer to main: cancel the downloads or the preparation in progress. */
  tutorialCancel: 'tutorial:cancel',
  /** Renderer to main: the student is done with the tutorial IDE; tear it down. */
  tutorialFinishEditor: 'tutorial:finish-editor',
  /** Renderer to main: leave a finished, failed or unavailable tutorial screen. */
  tutorialLeave: 'tutorial:leave',
  /** Renderer to main: try again to close the tutorial IDE and remove what its cleanup left. */
  tutorialRetryCleanup: 'tutorial:retry-cleanup',
  /** Renderer to main: quit the app from the finished tutorial screen. */
  tutorialQuit: 'tutorial:quit',
  /** Main to renderer event carrying a `TutorialView` on every change. */
  tutorialChanged: 'tutorial:changed',
  /** Renderer to main: the removal is over, quit the app. */
  dataRemovalFinish: 'data-removal:finish',
  /** Workbench IPC channels (TPI_RUNTIME=vm) */
  workbenchListFiles: 'workbench:list-files',
  workbenchReadFile: 'workbench:read-file',
  workbenchWriteFile: 'workbench:write-file',
  workbenchRenameFile: 'workbench:rename-file',
  workbenchDeleteFile: 'workbench:delete-file',
  workbenchRun: 'workbench:run',
  workbenchRunChanged: 'workbench:run-changed',
  workbenchOutput: 'workbench:output',
  workbenchLsp: 'workbench:lsp',
  workbenchCapture: 'workbench:capture',
  workbenchState: 'workbench:state',
  workbenchStateChanged: 'workbench:state-changed',
  workbenchTutor: 'workbench:tutor',
  workbenchTutorChanged: 'workbench:tutor-changed',
  workbenchTerminalExec: 'workbench:terminal-exec',
  workbenchTerminalCancel: 'workbench:terminal-cancel',
  /** Renderer to main: triggers Git push relay from host for current session attempt branch. */
  workbenchPush: 'workbench:push',
} as const;

/** A workspace volume the student may choose to delete. Unchecked by default. */
export interface DataRemovalWorkspaceView {
  readonly name: string;
  /**
   * The last 4 characters of the attempt (or session) key (the whole key when it is shorter): what the
   * student types to confirm. The key itself never reaches the renderer.
   */
  readonly keySuffix: string;
}

/** What "Remove app data" would do. Versioned for docker and vm runtimes. */
export interface DataRemovalInventoryView {
  /** Execution runtime flavour ('docker' or 'vm'). */
  readonly runtime?: 'docker' | 'vm';
  /** A session is active: the command is refused until the student logs out. */
  readonly sessionActive: boolean;
  readonly dockerAvailable: boolean;
  /** Plain labels of the app's own files that would be removed. */
  readonly appData: readonly string[];
  /**
   * How many files of assessment evidence still wait to be sent to the platform. They are part of
   * `appData`; removing them means the teacher never receives that evidence.
   */
  readonly pendingEvidence: number;
  readonly containers: number;
  readonly networks: number;
  readonly scratchVolumes: number;
  readonly workspaces: readonly DataRemovalWorkspaceView[];
  /** The platform images the app uses: listed so the student can remove them, never removed here. */
  readonly images: readonly { readonly ref: string; readonly present: boolean }[];
  /** In VM mode (TPI_RUNTIME=vm), workspace disk images */
  readonly workspaceDisks?: number;
  /** The unpushed-work warning, present whenever a workspace exists. */
  readonly warning: string | null;
  readonly notes: readonly string[];
}

export type DataRemovalInventoryDockerView = DataRemovalInventoryView & {
  readonly runtime?: 'docker';
};

export type DataRemovalInventoryVmView = DataRemovalInventoryView & {
  readonly runtime: 'vm';
};

/** What the renderer sends to run it. Validated again, strictly, by the main process. */
export interface DataRemovalRequest {
  readonly workspaceVolumes: readonly { readonly name: string; readonly confirmation: string }[];
}

export type DataRemovalResultView =
  | { readonly kind: 'refused'; readonly message: string }
  | {
      readonly kind: 'done';
      readonly removed: number;
      /** Items that could not be removed; the rest was removed anyway. */
      readonly failures: readonly { readonly name: string; readonly message: string }[];
      /** Workspaces that were kept (not chosen, or chosen with a wrong confirmation). */
      readonly keptWorkspaces: readonly string[];
      readonly rejected: readonly { readonly name: string; readonly reason: string }[];
    };

/** One preview tab: the frontend run preview or the preview of a backend component. */
export interface PreviewEntryStatus {
  /** The opaque tab id: `preview` for the frontend, `preview:<alias lowercased>` for a backend. */
  readonly id: string;
  readonly alias: string;
  readonly kind: 'frontend' | 'backend';
  readonly state: 'starting' | 'ready' | 'error' | 'closed';
  readonly message?: string;
}

/**
 * Preview state (HU24-D-T01). Owned by the main process; the renderer only displays it. One entry
 * per preview in tab order; an empty list means no preview is available.
 */
export interface PreviewStatus {
  readonly previews: readonly PreviewEntryStatus[];
}

/**
 * What the renderer may know about the IDE. It never carries the editor secret: the main process
 * logs the editor window in by itself.
 */
export type IdeStatus =
  | { readonly state: 'idle' }
  | { readonly state: 'starting'; readonly step: IdeStartStep | 'resuming' }
  | {
      readonly state: 'running';
      readonly runtime?: 'docker' | 'vm';
      readonly url: string;
      readonly port: number;
      /**
       * Whether the session stack declares server components (v2 with a non-console component). When
       * `false` there is nothing for "start the servers" to start and the card does not offer it.
       */
      readonly serversAvailable?: boolean;
      /** Last health poll result (DSK-015); absent until the first poll. */
      readonly health?: 'healthy' | 'unhealthy';
      /** A standing advisory about the setup (for example an unusable backend address). */
      readonly notice?: string;
      /** With `unhealthy`: the part that stopped working (the editor, its gateway or its proxy). */
      readonly failing?: 'editor' | 'editor-gateway' | 'ide-proxy' | 'git-relay';
    }
  | {
      /**
       * The supervisor found the environment down (DSK-015, DSK-024). `waiting`: the engine is lost and
       * the app only waits for it; `recovering`: a restart is under way or waiting for its backoff;
       * `failed`: automatic attempts stopped, "Restart the environment" is the student's way on.
       * `title` and `detail` are fixed sentences from the core, never engine output.
       */
      readonly state: 'degraded';
      readonly component: SupervisedComponent;
      readonly phase: 'waiting' | 'recovering' | 'failed';
      readonly title: string;
      readonly detail: string;
    }
  | { readonly state: 'stopped' }
  | { readonly state: 'closing' }
  | { readonly state: 'error'; readonly message: string };

/**
 * What the renderer may know about the session: the state, the session id, the expiry and texts.
 * It never carries the token, the device key, the pairing code or the consent payload; a pairing
 * state only has a masked `codeHint` (`7K••-••XP`).
 */
export type SessionView =
  | Exclude<SessionState, { readonly kind: 'lost' }>
  | {
      readonly kind: 'lost';
      readonly reason: SessionLostReason;
      readonly sessionId?: string;
      /** Student-friendly explanation, written by the core from the problem type. */
      readonly message: string;
    };

/**
 * The automatic submission at the academic deadline, as the renderer may know it. The main process
 * owns the timer, the seal and the upload; the renderer only displays this. For one attempt the
 * phase never goes back and `locked` stays true from the deadline on, whatever the outcome; a
 * replacement session starts from `idle` or `armed`.
 *
 * `delivery` is absent when the server receipt does not say how the attempt was frozen, so the UI
 * must not present that case as a snapshot delivery.
 */
export type DeadlineSubmissionPhase =
  'idle' | 'armed' | 'sealing' | 'uploading' | 'waiting' | 'verified' | 'failed';

/** How the server froze the attempt: the sealed snapshot, an earlier eligible tip, or nothing. */
export type DeadlineDelivery = 'snapshot' | 'fallback' | 'no-commit';

export interface DeadlineSubmissionView {
  readonly phase: DeadlineSubmissionPhase;
  /** The deadline has passed: no new runs or manual submissions are allowed. */
  readonly locked: boolean;
  readonly delivery?: DeadlineDelivery;
  /** The SHA of a confirmed receipt, when the server reported one. */
  readonly submittedSha?: string;
}

export function allowsDeadlineWorkspaceRecovery(view: DeadlineSubmissionView | undefined): boolean {
  return (
    view?.phase === 'failed' ||
    (view?.phase === 'verified' && (view.delivery === 'no-commit' || view.delivery === 'fallback'))
  );
}

/** What the window should tell the student about this run (container mode, C5). */
export interface AppInfo {
  /** Validated launch appearance; no credentials or arbitrary CSS. */
  readonly appearance?: string;
  /** `unencrypted-volume`: the session secrets are plain 0600 files in the app's Docker volume. */
  readonly secretStorage: 'system' | 'unencrypted-volume';
  /** `copy`: no browser can be opened from here (a container); links are shown to copy. */
  readonly webLinks: 'browser' | 'copy';
}

/** What "Open the web page" did: opened the browser, or handed back the address to show. */
export type OpenWebResult =
  { readonly kind: 'opened' } | { readonly kind: 'copy'; readonly url: string };

export interface ConsentView {
  readonly version: string;
  /** Exactly the text that is hashed and sent as accepted. */
  readonly text: string;
}

/**
 * Answer to a typed pairing code. It never echoes the code: `accepted` moves the screen to the
 * consent through the usual state event, and a refusal carries a student-friendly text.
 */
export type CodeEntryView =
  { readonly accepted: true } | { readonly accepted: false; readonly message: string };

export interface LogoutView {
  readonly backendNotified: boolean;
  readonly wiped: boolean;
}

export interface TelemetryStatus {
  readonly state: 'starting' | 'online' | 'offline' | 'blocked' | 'stopped';
  readonly queuedEvents: number;
  readonly queuedBytes: number;
  readonly capacityBytes: number;
  /** Capturers the agent knows are interrupted; absent when every capturer records. */
  readonly capturers?: readonly {
    readonly component: string;
    readonly status: 'interrupted';
    readonly reason?: string;
  }[];
}

/**
 * What the renderer may know about the professor (authoring) session: never the token. `devEntry`
 * says whether the development fallback button may be shown.
 */
export type AuthoringView =
  | { readonly kind: 'none'; readonly devEntry: boolean }
  | { readonly kind: 'launching' }
  | {
      readonly kind: 'active';
      readonly role: 'PROFESSOR';
      readonly expiresAt: string;
      /** The Motor context of the challenge being authored: shown read-only, never edited. */
      readonly challenge: ChallengeContext;
    }
  | { readonly kind: 'failed'; readonly failure: AuthoringFailure };

/** Outcome of publishing the content (the template sync of the session challenge). */
export type PublishView =
  | {
      readonly ok: true;
      readonly challengeId: string;
      /** The commit the template sync left in the template repository. */
      readonly commitSha: string;
      readonly branch: string;
      readonly committedAt: string;
      readonly summary: TemplateSummary;
    }
  | {
      readonly ok: false;
      readonly failure: AuthoringFailure;
      readonly step: PublishStep;
    };

/** Progress of a publish, as the main process reports it. */
export type PublishProgressView = PublishProgress;

// ---------------------------------------------------------------------------------------------
// Reviewer mode
// ---------------------------------------------------------------------------------------------

/** One component of the reviewed composition, as the screen lists it. */
export interface ReviewComponentView {
  readonly alias: string;
  /** `HTTP_SERVICE`, `BROWSER_DEV_SERVER` or `CONSOLE` of the package stack. */
  readonly mode: string;
  readonly outcome: 'ready' | 'failed' | 'skipped' | 'cancelled';
  readonly reason?: string;
}

/** One run of the review's Runner, for the log panel. Never carries output or a secret. */
export interface ReviewRunLogView {
  readonly runId: string;
  readonly alias: string;
  readonly command: string;
  readonly status: string;
  readonly exitCode?: number;
  readonly terminatedBy?: string;
  readonly durationMs?: number;
}

export type ReviewFailureReason =
  | 'invalid-code'
  | 'code-used'
  | 'docker-unavailable'
  | 'exchange'
  | 'network'
  | 'unsupported-stack'
  | 'workspace'
  | 'composition'
  | 'internal';

/**
 * What the renderer may know about reviewer mode. It never carries the review token, the archive
 * URL with its query, a container id or a host path: only what the screen shows.
 */
export type ReviewView =
  | { readonly kind: 'idle' }
  | { readonly kind: 'launching' }
  | {
      readonly kind: 'preparing';
      readonly attemptId: string;
      readonly submittedSha: string;
      readonly archiveBytes: number;
    }
  | {
      readonly kind: 'starting';
      readonly attemptId: string;
      readonly submittedSha: string;
      readonly components: readonly ReviewComponentView[];
    }
  | {
      readonly kind: 'ready';
      readonly attemptId: string;
      readonly submittedSha: string;
      readonly components: readonly ReviewComponentView[];
      readonly files: number;
      readonly bytes: number;
      readonly expiresAt: string;
      readonly previewAvailable: boolean;
      /** A standing advisory about this machine (a rootful Linux engine). */
      readonly notice?: string;
    }
  | { readonly kind: 'stopping' }
  | { readonly kind: 'stopped'; readonly reason: 'user' | 'ttl' | 'failed' }
  | {
      readonly kind: 'failed';
      readonly reason: ReviewFailureReason;
      readonly message: string;
      readonly components?: readonly ReviewComponentView[];
    };

/** The log panel of the review: the run summaries and the controller's own lines (no secrets). */
export interface ReviewLogsView {
  readonly runs: readonly ReviewRunLogView[];
  readonly lines: readonly string[];
}

/** One test of the reviewed submission, as the tests panel lists it. */
export interface ReviewTestView {
  /** Stable id of the test inside the review: component and name. */
  readonly id: string;
  readonly name: string;
  readonly component: string;
  readonly status: 'running' | 'pass' | 'fail';
}

/** The tests panel of the review. `total` is absent while the runner has not declared it. */
export interface ReviewTestsView {
  readonly kind: 'idle' | 'running' | 'done' | 'failed' | 'unavailable';
  readonly passed: number;
  readonly failed: number;
  readonly tests: readonly ReviewTestView[];
  readonly total?: number;
  /** Why there is nothing to run, when `kind` is `unavailable`. */
  readonly detail?: string;
}

/** A file the browser read itself (web mode): its base name and its bytes as canonical base64. */
export interface FileUpload {
  readonly name: string;
  readonly base64: string;
}

/** What the file dialog returns for the starter code: never the full disk path. */
export type StarterPick =
  | { readonly kind: 'picked'; readonly name: string; readonly content: string }
  | { readonly kind: 'canceled' }
  | { readonly kind: 'too-large'; readonly maxBytes: number }
  | { readonly kind: 'invalid'; readonly reason: 'not-java' | 'not-text' | 'unreadable' };

/** One text file of the starter project, with its path inside the project. */
export interface StarterFileView {
  readonly path: string;
  readonly content: string;
}

/**
 * What opening a project .zip returns: the whole project tree (text files only; a single top folder
 * shared by every file is removed), how many entries were left out, or why the zip was refused. The
 * renderer never sees the disk path, only the name of the archive and the paths INSIDE it.
 */
export type ZipPick =
  | {
      readonly kind: 'project';
      readonly archive: string;
      readonly files: readonly StarterFileView[];
      /** Entries left out: too big, or not text (binaries). */
      readonly skipped: number;
    }
  | { readonly kind: 'canceled' }
  | { readonly kind: 'rejected'; readonly reason: ArchiveRejection | 'unreadable' };

/**
 * The summary is copied by the main process: the text itself never crosses to the renderer. Only in
 * web mode (the page runs in the student's browser) `text` carries the redacted summary for the page
 * to copy.
 */
export type DiagnosticsCopyResult =
  { readonly kind: 'copied'; readonly text?: string } | { readonly kind: 'failed' };

/**
 * What saving the zip returns: the file NAME only, never the path or any content. Only in web mode
 * `base64` carries the redacted zip for the page to download under the server-chosen `fileName`.
 */
export type DiagnosticsSaveResult =
  | {
      readonly kind: 'saved';
      readonly fileName: string;
      readonly bytes: number;
      readonly base64?: string;
    }
  | { readonly kind: 'canceled' }
  | { readonly kind: 'failed' };

/** The only surface the renderer gets from the preload script (`window.tpi`). */
export interface TpiApi {
  readonly checks: {
    /** Runs the DSK-002 requirement checks on this machine. Never rejects for a failed check. */
    run(): Promise<RequirementsReport>;
  };
  readonly setup: {
    /** The environment setup that runs by itself after pairing (DSK-005, DSK-020). */
    state(): Promise<SetupView>;
    /** Subscribes to setup changes; returns the unsubscribe function. */
    onState(listener: (view: SetupView) => void): () => void;
    /** Runs the setup again after a failure or a cancel. Refused by the main process without an active session. */
    retry(): Promise<SetupView>;
    /** Cancels a setup in progress; the workspace is kept. */
    cancel(): Promise<SetupView>;
  };
  readonly ide: {
    /** Stops the IDE container; the workspace is kept (DSK-006). */
    stop(): Promise<IdeStatus>;
    /** Starts the IDE again over the same workspace and reopens the editor. */
    resume(): Promise<IdeStatus>;
    /** Ends the session: removes its containers and networks, keeps the workspace (DSK-009). */
    close(): Promise<IdeStatus>;
    /** Brings the editor window back (it may have been closed while the IDE keeps running). */
    open(): Promise<IdeStatus>;
    status(): Promise<IdeStatus>;
    /** Subscribes to status changes; returns the unsubscribe function. */
    onStatus(listener: (status: IdeStatus) => void): () => void;
  };
  readonly preview: {
    /** Gets the current preview status (HU24-D-T01). */
    status(): Promise<PreviewStatus>;
    /** Subscribes to preview status changes; returns the unsubscribe function. */
    onStatus(listener: (status: PreviewStatus) => void): () => void;
    /**
     * Reopens a closed backend preview by its opaque id. Main validates the id against the previews
     * the session declared; the renderer never sends a host, port or URL.
     */
    open(id: string): Promise<void>;
  };
  readonly session: {
    state(): Promise<SessionView>;
    /** Subscribes to session changes; returns the unsubscribe function. */
    onState(listener: (view: SessionView) => void): () => void;
    /**
     * Subscribes to a submit done from another screen (the SQL exercise): the main window shows the
     * delivered attempt too. Returns the unsubscribe function.
     */
    onSubmitted(listener: (outcome: SubmitOutcome) => void): () => void;
    /** Wipes the token and the device key (the install id stays) and notifies the backend if possible. */
    logout(): Promise<LogoutView>;
    /**
     * Submits the attempt (CON-208, HU-25): the server freezes the head of the delivery branch and
     * hands it to the Sandbox. Never rejects for a refusal: the outcome says what happened. The
     * renderer sends nothing; the attempt and the token never leave the main process.
     */
    submit(): Promise<SubmitOutcome>;
    /** The automatic submission at the academic deadline; `idle` when the attempt is not eligible. */
    deadlineSubmitState(): Promise<DeadlineSubmissionView>;
    /** Subscribes to changes of the automatic submission; returns the unsubscribe function. */
    onDeadlineSubmitState(listener: (view: DeadlineSubmissionView) => void): () => void;
    /**
     * Opens the web app in the browser (decision B: the student restarts pairing there). In a
     * container there is no browser to open: the configured address comes back to be shown.
     */
    openWeb(): Promise<OpenWebResult>;
    /** Copies the configured web app address to the clipboard. */
    copyWebUrl(): Promise<void>;
  };
  readonly app: {
    info(): Promise<AppInfo>;
    /** Tells the main process the language of the student, so the IDE and its window speak it too. */
    setLocale(locale: Locale): Promise<void>;
    readonly initialAppearance?: string;
  };
  readonly pairing: {
    /** The consent text to show. Only available while a pairing is in progress. */
    consent(): Promise<ConsentView>;
    /** The student accepted: exchanges the code. Refused by the main process until the checks passed. */
    accept(): Promise<SessionView>;
    /** The student declined: ends the flow and sends nothing (DSK-004). */
    decline(): Promise<SessionView>;
    /** The student typed the code shown on the web, because the link did not open the app. */
    submitCode(code: string): Promise<CodeEntryView>;
    /** Subscribes to notices about links that were ignored; returns the unsubscribe function. */
    onNotice(listener: (message: string) => void): () => void;
  };
  readonly authoring: {
    state(): Promise<AuthoringView>;
    /** Subscribes to authoring session changes; returns the unsubscribe function. */
    onState(listener: (view: AuthoringView) => void): () => void;
    /** Dev fallback: authoring session from the mock with the fixed dev code. */
    startDev(): Promise<AuthoringView>;
    /** Leaves professor mode and forgets the authoring session. */
    end(): Promise<AuthoringView>;
    /**
     * Publishes the content: the template sync of the challenge of the session (the only write of the
     * app). The input is validated again in main and the template files are built there.
     */
    publish(input: unknown): Promise<PublishView>;
    /** Subscribes to the progress of `publish`; returns the unsubscribe function. */
    onPublishProgress(listener: (progress: PublishProgressView) => void): () => void;
    /**
     * Opens the file dialog and reads the chosen `.java` in the main process. In web mode the page
     * passes the file it picked in the browser instead (`upload`); the Electron app ignores it.
     */
    pickStarter(upload?: FileUpload): Promise<StarterPick>;
    /**
     * Opens the file dialog for a project .zip and reads the project in the main process: the whole
     * tree is kept under `starter/` (single-file support is the same as a project of one file). In
     * web mode the page passes the zip it picked in the browser (`upload`); Electron ignores it.
     */
    pickZip(upload?: FileUpload): Promise<ZipPick>;
  };
  /** Reviewer mode: a professor reviews one submitted attempt without a student session. */
  readonly review: {
    /** The current view of reviewer mode. */
    state(): Promise<ReviewView>;
    /** Subscribes to reviewer-mode changes; returns the unsubscribe function. */
    onState(listener: (view: ReviewView) => void): () => void;
    /** Stops the review: preview, components and every resource it created. */
    stop(): Promise<ReviewView>;
    /** Reopens the preview of the ready review. */
    openPreview(): Promise<void>;
    /** Opens the read-only code window of the ready review. */
    openCode(): Promise<void>;
    /** Leaves reviewer mode (stops it first). */
    close(): Promise<ReviewView>;
    /** The run log and the controller's own lines of the review. */
    logs(): Promise<ReviewLogsView>;
    /** Lifecycle of the review token. */
    session(): Promise<ReviewSessionStatus>;
    /** Extends the review token by one step. */
    extendSession(): Promise<ReviewSessionStatus>;
    /** Subscribes to token lifecycle changes. */
    onSession(listener: (status: ReviewSessionStatus) => void): () => void;
  };
  readonly runner: {
    /** Runs of the current session, oldest first (the Runner panel's initial content). */
    runs(): Promise<readonly RunSummary[]>;
    /** Subscribes to run state changes; returns the unsubscribe function. */
    onRun(listener: (summary: RunSummary) => void): () => void;
    /**
     * Starts the server components of the session stack in dependency order and resolves with the
     * outcome per component. `request.commands` maps each component alias to its argv; the main
     * process validates it like any run and refuses the whole composition before starting any.
     */
    startComposition(request: {
      readonly commands: Readonly<Record<string, readonly string[]>>;
    }): Promise<Result<CompositionResult, CompositionRejection>>;
    /**
     * Tears the composition down: aborts a start in flight and cancels every run a composition
     * start left active. Resolves with the components it stopped (empty when nothing was running).
     */
    stopComposition(): Promise<CompositionStopResult>;
    /** Destinations the egress proxy blocked so far, newest first (the "Blocked" list). */
    blocked(): Promise<readonly EgressBlockedPayload[]>;
    /** Subscribes to blocked connections; returns the unsubscribe function. */
    onBlocked(listener: (blocked: EgressBlockedPayload) => void): () => void;
  };
  /** The SQL exercise of the session. Every call is answered as data: `ok` or the HTTP status that failed. */
  readonly sql: {
    target(): Promise<SqlTargetView>;
    view(): Promise<SqlIpcResult<SqlGitAttemptView>>;
    /** Trial on this machine with the local SQL image (queries). */
    run(sql: string): Promise<SqlIpcResult<SqlTrialResult>>;
    /** The same trial on the server (Practical to Sandbox): the only one that matches the correction for DML/DDL. */
    verify(sql: string): Promise<SqlIpcResult<SqlTrialResult>>;
    cancel(): Promise<SqlIpcResult<null>>;
    open(): Promise<SqlIpcResult<string>>;
    edit(text: string): Promise<SqlIpcResult<null>>;
    save(): Promise<SqlIpcResult<SqlSaveResult>>;
    submit(): Promise<SqlIpcResult<SqlSubmitResult>>;
    resolveConflict(
      choice: 'keep-mine' | 'take-remote',
    ): Promise<SqlIpcResult<{ text: string; saved: SqlSaveResult }>>;
    /** Whether the editor has text that is not yet a pushed commit (for the close-window warning). */
    hasUnsavedChanges(): Promise<boolean>;
    /** The local SQL environment (Docker and the runner image): its state, and preparing it. */
    environmentStatus(): Promise<SqlEnvironmentState>;
    environmentPrepare(): Promise<SqlEnvironmentState>;
    environmentCancel(): Promise<SqlEnvironmentState>;
  };
  readonly telemetry: {
    status(): Promise<TelemetryStatus>;
    onStatus(listener: (status: TelemetryStatus) => void): () => void;
  };
  readonly diagnostics: {
    /** Copies the short text summary (no secrets) to the clipboard. */
    copy(): Promise<DiagnosticsCopyResult>;
    /** Opens the save dialog and writes the diagnostics zip there. */
    save(): Promise<DiagnosticsSaveResult>;
  };
  readonly dataRemoval: {
    /** Dry run: what would be removed and which workspaces exist. Changes nothing. */
    inventory(): Promise<DataRemovalInventoryView>;
    /** Removes app data and session resources, plus the confirmed workspaces. Refused with a session. */
    run(request: DataRemovalRequest): Promise<DataRemovalResultView>;
    /** Quits the app once the student has read the result. */
    finish(): Promise<void>;
  };
  /**
   * "Prepare my equipment": a local tutorial that runs with no backend session. The controller does
   * nothing while a real assessment session exists.
   */
  readonly tutorial: {
    /** The current view of the tutorial. */
    state(): Promise<TutorialView>;
    /** Opens the review screen (reads the toolchain list). */
    open(): Promise<void>;
    /** Ticks or unticks the Node and C# toolchains on the review screen. */
    setIncludeNodeAndCsharp(include: boolean): Promise<void>;
    /** Accepts the reviewed plan and starts the downloads and the preparation. */
    accept(): Promise<void>;
    /** Cancels the downloads or the preparation in progress. */
    cancel(): Promise<void>;
    /** Ends the tutorial IDE and removes its resources. */
    finishEditor(): Promise<void>;
    /** Leaves a finished, failed or unavailable screen. */
    leave(): Promise<void>;
    /** Tries the closing and the cleanup again after "cleanup pending". */
    retryCleanup(): Promise<void>;
    /** Quits the app from the finished screen. */
    quit(): Promise<void>;
    /** Subscribes to view changes; returns the unsubscribe function. */
    onChange(listener: (view: TutorialView) => void): () => void;
  };
  readonly workbench: {
    /** Lists relative paths of files in the workspace (WBK-002). */
    listFiles(): Promise<readonly string[]>;
    /** Reads the text of a workspace file. */
    readFile(path: string): Promise<string>;
    /** Writes text to a workspace file. */
    writeFile(path: string, content: string): Promise<void>;
    /** Renames or moves a workspace file. */
    renameFile(oldPath: string, newPath: string): Promise<void>;
    /** Deletes a workspace file. */
    deleteFile(path: string): Promise<void>;
    /** Runs a toolchain command in the guest. */
    run(command?: unknown): Promise<unknown>;
    /** Subscribes to run changes; returns the unsubscribe function. */
    onRun(listener: (run: unknown) => void): () => void;
    /** Subscribes to output chunks; returns the unsubscribe function. */
    onOutput(listener: (output: unknown) => void): () => void;
    /** Sends an LSP request or notification to JDT LS in the guest. */
    lsp(message: unknown): Promise<unknown>;
    /** Sends an editor capture event to the telemetry agent. */
    capture(event: unknown): Promise<void>;
    /** Current workbench state. */
    state(): Promise<WorkbenchStateView>;
    /** Subscribes to workbench state changes; returns the unsubscribe function. */
    onState(listener: (state: WorkbenchStateView) => void): () => void;
    /** Sends a tutor command; main owns the session and answers with the new view. */
    tutor(command: TutorCommand): Promise<TutorView>;
    /** Subscribes to tutor view changes; returns the unsubscribe function. */
    onTutor(listener: (view: TutorView) => void): () => void;
    /** Terminal commands and output subscription in the guest (TPI_RUNTIME=vm). */
    readonly terminal: {
      exec(line: string): Promise<unknown>;
      cancel(execId: string): Promise<unknown>;
      onOutput(listener: (output: unknown) => void): () => void;
    };
    /** Triggers host push relay for student attempt branch. */
    push(): Promise<boolean>;
  };
}

/** Renderer request. Unknown keys are refused by main (TutorError 'denied'). */
export type TutorCommand =
  | { readonly action: 'state' }
  | { readonly action: 'send'; readonly message: string }
  | { readonly action: 'retry' };

/** Projection of TutorConversationState for the renderer: no session id, no conversation id. */
export interface TutorView {
  /** `closed`: no active session or frozen delivery. */
  readonly status:
    'idle' | 'waiting' | 'error' | 'completed' | 'blocked' | 'unavailable' | 'closed' | 'disabled';
  readonly messages: readonly {
    readonly role: 'user' | 'assistant';
    readonly content: string;
  }[];
  readonly failure?: {
    readonly code: TutorErrorCode;
    readonly retryable: boolean;
    readonly retryAfterSec?: number;
  };
  /** True when only `retry` is accepted (timeout, unavailable, result-uncertain). */
  readonly retryOnly: boolean;
}

export type WorkbenchStateView =
  | { readonly state: 'loading' }
  | { readonly state: 'ready'; readonly activeFile?: string }
  | { readonly state: 'error'; readonly message: string }
  | { readonly state: 'closed' };
