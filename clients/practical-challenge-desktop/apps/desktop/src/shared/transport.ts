// The transport seam of `window.tpi`: how a call or a push event reaches the main process. The whole
// channel mapping lives in `buildApi`, so the Electron preload (ipcRenderer) and any other flavour
// (for example a browser over a socket) expose the very same API.
import type { EgressBlockedPayload, Result, SqlGitAttemptView } from '@tpi/contracts';
import type { SqlSaveResult, SqlSubmitResult } from '../main/sql-answer-session';
import type { SqlEnvironmentState } from '../main/adapters/sql-environment';
import type { ReviewSessionStatus } from './review-authoring';
import type {
  CompositionRejection,
  CompositionResult,
  CompositionStopResult,
  RequirementsReport,
  RunSummary,
  SetupView,
  SubmitOutcome,
} from '@tpi/core';
import {
  IPC_CHANNELS,
  type AppInfo,
  type AuthoringView,
  type CodeEntryView,
  type OpenWebResult,
  type ConsentView,
  type DataRemovalInventoryView,
  type DataRemovalResultView,
  type DeadlineSubmissionView,
  type DiagnosticsCopyResult,
  type DiagnosticsSaveResult,
  type IdeStatus,
  type SqlIpcResult,
  type SqlTrialResult,
  type SqlTargetView,
  type LogoutView,
  type PreviewStatus,
  type PublishProgressView,
  type PublishView,
  type ReviewLogsView,
  type ReviewView,
  type SessionView,
  type StarterPick,
  type TelemetryStatus,
  type TpiApi,
  type TutorView,
  type WorkbenchStateView,
  type ZipPick,
} from './ipc';
import type { TutorialView } from './tutorial';

/** A name from `IPC_CHANNELS`. */
export type IpcChannel = (typeof IPC_CHANNELS)[keyof typeof IPC_CHANNELS];

/**
 * Moves calls to the main process and push events back. It knows nothing about the shape of the
 * payloads: `buildApi` types them. `on` hands the listener the event payload only (never a
 * transport-specific event object) and returns the unsubscribe function.
 */
export interface TpiTransport {
  invoke(channel: IpcChannel, ...args: unknown[]): Promise<unknown>;
  on(channel: IpcChannel, listener: (payload: unknown) => void): () => void;
}

/** Builds the API the renderer gets (`window.tpi`) on top of a transport. */
export const buildApi = (transport: TpiTransport, initialAppearance?: string): TpiApi => {
  const invokeIde = (channel: IpcChannel): Promise<IdeStatus> =>
    transport.invoke(channel) as Promise<IdeStatus>;

  // `T` documents the payload type of each event; the transport itself only carries `unknown`.
  const subscribe =
    // eslint-disable-next-line @typescript-eslint/no-unnecessary-type-parameters
    <T>(channel: IpcChannel) =>
      (listener: (payload: T) => void): (() => void) =>
        transport.on(channel, (payload) => {
          listener(payload as T);
        });

  return {
    checks: {
      run: () => transport.invoke(IPC_CHANNELS.runChecks) as Promise<RequirementsReport>,
    },
    setup: {
      state: () => transport.invoke(IPC_CHANNELS.setupState) as Promise<SetupView>,
      onState: subscribe<SetupView>(IPC_CHANNELS.setupStateChanged),
      retry: () => transport.invoke(IPC_CHANNELS.setupRetry) as Promise<SetupView>,
      cancel: () => transport.invoke(IPC_CHANNELS.setupCancel) as Promise<SetupView>,
    },
    ide: {
      stop: () => invokeIde(IPC_CHANNELS.ideStop),
      resume: () => invokeIde(IPC_CHANNELS.ideResume),
      close: () => invokeIde(IPC_CHANNELS.ideClose),
      open: () => invokeIde(IPC_CHANNELS.ideOpen),
      status: () => invokeIde(IPC_CHANNELS.ideStatus),
      onStatus: subscribe<IdeStatus>(IPC_CHANNELS.ideStatusChanged),
    },
    preview: {
      status: () => transport.invoke(IPC_CHANNELS.previewStatus) as Promise<PreviewStatus>,
      onStatus: subscribe<PreviewStatus>(IPC_CHANNELS.previewStatusChanged),
      open: (id) => transport.invoke(IPC_CHANNELS.previewOpen, id) as Promise<void>,
    },
    session: {
      state: () => transport.invoke(IPC_CHANNELS.sessionState) as Promise<SessionView>,
      onState: subscribe<SessionView>(IPC_CHANNELS.sessionStateChanged),
      onSubmitted: subscribe<SubmitOutcome>(IPC_CHANNELS.sessionSubmitted),
      logout: () => transport.invoke(IPC_CHANNELS.sessionLogout) as Promise<LogoutView>,
      submit: () => transport.invoke(IPC_CHANNELS.sessionSubmit) as Promise<SubmitOutcome>,
      deadlineSubmitState: () =>
        transport.invoke(IPC_CHANNELS.deadlineSubmitState) as Promise<DeadlineSubmissionView>,
      onDeadlineSubmitState: subscribe<DeadlineSubmissionView>(
        IPC_CHANNELS.deadlineSubmitStateChanged,
      ),
      openWeb: () => transport.invoke(IPC_CHANNELS.sessionOpenWeb) as Promise<OpenWebResult>,
      copyWebUrl: () => transport.invoke(IPC_CHANNELS.sessionCopyWebUrl) as Promise<void>,
    },
    app: {
      info: () => transport.invoke(IPC_CHANNELS.appInfo) as Promise<AppInfo>,
      setLocale: (locale) => transport.invoke(IPC_CHANNELS.appSetLocale, locale) as Promise<void>,
      ...(initialAppearance !== undefined ? { initialAppearance } : {}),
    },
    pairing: {
      consent: () => transport.invoke(IPC_CHANNELS.pairingConsent) as Promise<ConsentView>,
      accept: () => transport.invoke(IPC_CHANNELS.pairingAccept) as Promise<SessionView>,
      decline: () => transport.invoke(IPC_CHANNELS.pairingDecline) as Promise<SessionView>,
      submitCode: (code: string) =>
        transport.invoke(IPC_CHANNELS.pairingSubmitCode, code) as Promise<CodeEntryView>,
      onNotice: subscribe<string>(IPC_CHANNELS.pairingNotice),
    },
    authoring: {
      state: () => transport.invoke(IPC_CHANNELS.authoringState) as Promise<AuthoringView>,
      onState: subscribe<AuthoringView>(IPC_CHANNELS.authoringStateChanged),
      startDev: () => transport.invoke(IPC_CHANNELS.authoringDevStart) as Promise<AuthoringView>,
      end: () => transport.invoke(IPC_CHANNELS.authoringEnd) as Promise<AuthoringView>,
      publish: (input) =>
        transport.invoke(IPC_CHANNELS.authoringPublish, input) as Promise<PublishView>,
      onPublishProgress: subscribe<PublishProgressView>(IPC_CHANNELS.authoringPublishProgress),
      // Without an upload nothing extra is sent: Electron keeps opening the system dialog.
      pickStarter: (upload) =>
        transport.invoke(
          IPC_CHANNELS.authoringPickStarter,
          ...(upload === undefined ? [] : [upload]),
        ) as Promise<StarterPick>,
      pickZip: (upload) =>
        transport.invoke(
          IPC_CHANNELS.authoringPickZip,
          ...(upload === undefined ? [] : [upload]),
        ) as Promise<ZipPick>,
    },
    review: {
      state: () => transport.invoke(IPC_CHANNELS.reviewState) as Promise<ReviewView>,
      onState: subscribe<ReviewView>(IPC_CHANNELS.reviewStateChanged),
      stop: () => transport.invoke(IPC_CHANNELS.reviewStop) as Promise<ReviewView>,
      openPreview: () => transport.invoke(IPC_CHANNELS.reviewOpenPreview) as Promise<void>,
      openCode: () => transport.invoke(IPC_CHANNELS.reviewOpenCode) as Promise<void>,
      close: () => transport.invoke(IPC_CHANNELS.reviewClose) as Promise<ReviewView>,
      logs: () => transport.invoke(IPC_CHANNELS.reviewLogs) as Promise<ReviewLogsView>,
      session: () => transport.invoke(IPC_CHANNELS.reviewSession) as Promise<ReviewSessionStatus>,
      extendSession: () =>
        transport.invoke(IPC_CHANNELS.reviewSessionExtend) as Promise<ReviewSessionStatus>,
      onSession: subscribe<ReviewSessionStatus>(IPC_CHANNELS.reviewSessionChanged),
    },
    runner: {
      runs: () => transport.invoke(IPC_CHANNELS.runnerRuns) as Promise<readonly RunSummary[]>,
      startComposition: (request) =>
        transport.invoke(IPC_CHANNELS.runnerStartComposition, request) as Promise<
          Result<CompositionResult, CompositionRejection>
        >,
      stopComposition: () =>
        transport.invoke(IPC_CHANNELS.runnerStopComposition) as Promise<CompositionStopResult>,
      onRun: subscribe<RunSummary>(IPC_CHANNELS.runnerRunChanged),
      blocked: () =>
        transport.invoke(IPC_CHANNELS.runnerBlocked) as Promise<readonly EgressBlockedPayload[]>,
      onBlocked: subscribe<EgressBlockedPayload>(IPC_CHANNELS.runnerEgressBlocked),
    },
    sql: {
      target: () => transport.invoke(IPC_CHANNELS.sqlTarget) as Promise<SqlTargetView>,
      view: () =>
        transport.invoke(IPC_CHANNELS.sqlView) as Promise<SqlIpcResult<SqlGitAttemptView>>,
      run: (sql) =>
        transport.invoke(IPC_CHANNELS.sqlRun, sql) as Promise<SqlIpcResult<SqlTrialResult>>,
      verify: (sql) =>
        transport.invoke(IPC_CHANNELS.sqlVerify, sql) as Promise<SqlIpcResult<SqlTrialResult>>,
      cancel: () => transport.invoke(IPC_CHANNELS.sqlCancel) as Promise<SqlIpcResult<null>>,
      open: () => transport.invoke(IPC_CHANNELS.sqlOpen) as Promise<SqlIpcResult<string>>,
      edit: (text) => transport.invoke(IPC_CHANNELS.sqlEdit, text) as Promise<SqlIpcResult<null>>,
      save: () => transport.invoke(IPC_CHANNELS.sqlSave) as Promise<SqlIpcResult<SqlSaveResult>>,
      submit: () =>
        transport.invoke(IPC_CHANNELS.sqlSubmit) as Promise<SqlIpcResult<SqlSubmitResult>>,
      resolveConflict: (choice) =>
        transport.invoke(IPC_CHANNELS.sqlResolveConflict, choice) as Promise<
          SqlIpcResult<{ text: string; saved: SqlSaveResult }>
        >,
      hasUnsavedChanges: () => transport.invoke(IPC_CHANNELS.sqlUnsaved) as Promise<boolean>,
      environmentStatus: () =>
        transport.invoke(IPC_CHANNELS.sqlEnvStatus) as Promise<SqlEnvironmentState>,
      environmentPrepare: () =>
        transport.invoke(IPC_CHANNELS.sqlEnvPrepare) as Promise<SqlEnvironmentState>,
      environmentCancel: () =>
        transport.invoke(IPC_CHANNELS.sqlEnvCancel) as Promise<SqlEnvironmentState>,
    },
    telemetry: {
      status: () => transport.invoke(IPC_CHANNELS.telemetryStatus) as Promise<TelemetryStatus>,
      onStatus: subscribe<TelemetryStatus>(IPC_CHANNELS.telemetryStatusChanged),
    },
    diagnostics: {
      copy: () => transport.invoke(IPC_CHANNELS.diagnosticsCopy) as Promise<DiagnosticsCopyResult>,
      save: () => transport.invoke(IPC_CHANNELS.diagnosticsSave) as Promise<DiagnosticsSaveResult>,
    },
    dataRemoval: {
      inventory: () =>
        transport.invoke(IPC_CHANNELS.dataRemovalInventory) as Promise<DataRemovalInventoryView>,
      run: (request) =>
        transport.invoke(IPC_CHANNELS.dataRemovalRun, request) as Promise<DataRemovalResultView>,
      finish: () => transport.invoke(IPC_CHANNELS.dataRemovalFinish) as Promise<void>,
    },
    tutorial: {
      state: () => transport.invoke(IPC_CHANNELS.tutorialState) as Promise<TutorialView>,
      open: () => transport.invoke(IPC_CHANNELS.tutorialOpen) as Promise<void>,
      setIncludeNodeAndCsharp: (include: boolean) =>
        transport.invoke(IPC_CHANNELS.tutorialSetIncludeExtra, include) as Promise<void>,
      accept: () => transport.invoke(IPC_CHANNELS.tutorialAccept) as Promise<void>,
      cancel: () => transport.invoke(IPC_CHANNELS.tutorialCancel) as Promise<void>,
      finishEditor: () => transport.invoke(IPC_CHANNELS.tutorialFinishEditor) as Promise<void>,
      leave: () => transport.invoke(IPC_CHANNELS.tutorialLeave) as Promise<void>,
      retryCleanup: () => transport.invoke(IPC_CHANNELS.tutorialRetryCleanup) as Promise<void>,
      quit: () => transport.invoke(IPC_CHANNELS.tutorialQuit) as Promise<void>,
      onChange: subscribe<TutorialView>(IPC_CHANNELS.tutorialChanged),
    },
    workbench: {
      listFiles: () =>
        transport.invoke(IPC_CHANNELS.workbenchListFiles) as Promise<readonly string[]>,
      readFile: (path: string) =>
        transport.invoke(IPC_CHANNELS.workbenchReadFile, path) as Promise<string>,
      writeFile: (path: string, content: string) =>
        transport.invoke(IPC_CHANNELS.workbenchWriteFile, path, content) as Promise<void>,
      renameFile: (oldPath: string, newPath: string) =>
        transport.invoke(IPC_CHANNELS.workbenchRenameFile, oldPath, newPath) as Promise<void>,
      deleteFile: (path: string) =>
        transport.invoke(IPC_CHANNELS.workbenchDeleteFile, path) as Promise<void>,
      run: (command?: unknown) =>
        transport.invoke(IPC_CHANNELS.workbenchRun, ...(command === undefined ? [] : [command])),
      onRun: subscribe<unknown>(IPC_CHANNELS.workbenchRunChanged),
      onOutput: subscribe<unknown>(IPC_CHANNELS.workbenchOutput),
      lsp: (message: unknown) => transport.invoke(IPC_CHANNELS.workbenchLsp, message),
      capture: (event: unknown) =>
        transport.invoke(IPC_CHANNELS.workbenchCapture, event) as Promise<void>,
      state: () => transport.invoke(IPC_CHANNELS.workbenchState) as Promise<WorkbenchStateView>,
      onState: subscribe<WorkbenchStateView>(IPC_CHANNELS.workbenchStateChanged),
      tutor: (command) =>
        transport.invoke(IPC_CHANNELS.workbenchTutor, command) as Promise<TutorView>,
      onTutor: subscribe<TutorView>(IPC_CHANNELS.workbenchTutorChanged),
      terminal: {
        exec: (line: string) => transport.invoke(IPC_CHANNELS.workbenchTerminalExec, { line }),
        cancel: (execId: string) =>
          transport.invoke(IPC_CHANNELS.workbenchTerminalCancel, { execId }),
        onOutput: subscribe<unknown>(IPC_CHANNELS.workbenchOutput),
      },
      push: () => transport.invoke(IPC_CHANNELS.workbenchPush) as Promise<boolean>,
    },
  };
};
