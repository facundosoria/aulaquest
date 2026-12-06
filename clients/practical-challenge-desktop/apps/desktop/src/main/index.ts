import { randomBytes, randomUUID } from 'node:crypto';
import { existsSync } from 'node:fs';
import { readFile, stat, writeFile } from 'node:fs/promises';
import { release } from 'node:os';
import { join, resolve } from 'node:path';
import { createRequire } from 'node:module';
import { performance } from 'node:perf_hooks';
import {
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORING_LIMITS,
  consentCoversConsoleLog,
  consentCoversDevtoolsConsole,
  consentCoversPreview,
  err,
  type EgressBlockedPayload,
  type Result,
  type SessionLifecycleStatus,
} from '@tpi/contracts';
import {
  ARCHIVE_LIMITS,
  PortError,
  createAssessmentSession,
  createSubmit,
  createPeriodicPush,
  DEFAULT_PERIODIC_PUSH_INTERVAL_MS,
  createChallengeAuthoring,
  createDeviceProofBridge,
  describeError,
  type AppEventSink,
  type ContainerEnginePort,
  type ContainerRuntimeProbe,
  type DeviceProofBridge,
  type ImageSourcePort,
  type PlatformImageSources,
  type PlatformImageRequirement,
  type SessionResourceCleaner,
  type SetupOrchestrator,
  type SubmitOutcome,
  type ToolchainExecutorPort,
  type WorkingTreeCommitOutcome,
  type GuestVmFrame,
  type GuestVmPort,
  type RequirementsReport,
} from '@tpi/core';
import { DEFAULT_AGENT_BUFFER_LIMIT_BYTES } from '@tpi/agent';
import {
  BrowserWindow,
  app,
  clipboard,
  crashReporter,
  dialog,
  Menu,
  ipcMain,
  nativeTheme,
  powerMonitor,
  safeStorage,
  session,
  shell,
} from 'electron';
import { parseAppearance } from '../shared/appearance';
import { IDE_LANGUAGE } from '../shared/locale';
import { installApplicationMenu } from './app-menu';
import { createLocaleState } from './locale-state';
import { appInfoOf, openWebOutcome } from './app-info';
import { forceDarkTheme } from './dark-theme';
import { mergeBlocked } from '../shared/blocked-log';
import { REVIEW_PREVIEW_CHANNELS } from '../shared/review-preview';
import {
  IPC_CHANNELS,
  allowsDeadlineWorkspaceRecovery,
  type DeadlineSubmissionView,
  type SessionView,
  type StarterPick,
  type TelemetryStatus,
  type ZipPick,
} from '../shared/ipc';
import { createBackendConnectivity } from './adapters/backend-connectivity';
import { createAppSetup } from './app-setup';
import { setupFailureFields } from './setup-failure-log';
import { createHttpChallengeApi } from './adapters/challenge-api-http';
import { collectEngineDiagnostics } from './adapters/docker-diagnostics';
import { createFflateArchiveReader } from './adapters/fflate-archive';
import { createNodeLogFs } from './adapters/file-log';
import { createDevIdeImageSource, DEV_IDE_TAG } from './adapters/dev-ide-image';
import { createDeviceKeyCustody } from './adapters/device-proof-custody';
import { createDockerProbe } from './adapters/docker-probe';
import { createHttpGitChallengeApi } from './adapters/git-challenge-http';
import { runCommand } from './adapters/exec';
import { startLoopbackForwarder, type LoopbackForwarder } from './adapters/loopback-forwarder';
import {
  containerIdFromMountinfo,
  createContainerRuntimeProbe,
  nodeContainerRuntimeDeps,
} from './adapters/container-runtime-probe';
import { createHostSystem, diskPathDeps, toHostOs } from './adapters/host-system';
import {
  createPlatformImageSources,
  toIdeImageSource,
  type DevImageSources,
} from './adapters/image-sources';
import { createNodeDeviceCrypto } from './adapters/node-device-crypto';
import { createSecretStorage, selectSecretBackend } from './adapters/container-volume-storage';
import { createSafeSecureStorage } from './adapters/safe-secure-storage';
import { createSafeTelemetrySnapshotStore } from './adapters/safe-telemetry-snapshot-store';
import { createDeadlineEditorSeal } from './adapters/deadline-editor-seal';
import { deadlineUploadCapability } from './deadline-capability';
import { createPrepareDeadlineWorkspace } from './prepare-deadline-workspace';
import { createHttpDeadlineUploadApi } from './adapters/deadline-upload-api-http';
import { createHttpSessionApi, createHttpSessionLifecycle } from './adapters/session-api-http';
import { createHttpSubmitApi } from './adapters/submit-api-http';
import { ensureGeneratedOutputExcluded, WORKSPACE_PATH } from './adapters/workspace-commit';
import { createSqlAssessmentHttp, SQL_REQUEST_TIMEOUT_MS } from './adapters/sql-assessment-http';
import { createSqlAnswerWorkspace } from './adapters/sql-answer-workspace';
import { runDocker, streamDocker } from './adapters/sql-local-docker';
import {
  createSqlEnvironment,
  sqlImageReference,
  type SqlImageSource,
} from './adapters/sql-environment';
import { createSqlLocalRunner, SQL_LOCAL_IMAGE_DEV } from './adapters/sql-local-runner';
import { sqlFallbackSourceOf, sqlImageSourceOfStack, sqlStackOf } from './sql-image-source';
import { editorWindowModeOf, exerciseTargetOf } from './exercise-target';
import type { SqlAnswerWorkspace } from './sql-answer-session';
import { createSqlExerciseController } from './sql-exercise-controller';
import { createHttpAiAssistant } from './adapters/ai-assistant-http';
import { createHttpAiTutor } from './adapters/ai-tutor-http';
import { createHttpConsentText } from './adapters/consent-http';
import { createAuthoringController, type AuthoringController } from './authoring-controller';
import {
  createReviewController,
  reviewEngineAcceptance,
  type ReviewController,
  type ReviewEngineFacts,
} from './review-controller';
import { createHttpReviewExchange } from './adapters/review-api-http';
import { createHttpReviewAuthoring } from './adapters/review-authoring-http';
import { createReviewWorkspace } from './review-workspace';
import { createReviewRunner } from './review-runner';
import { createReviewCodeWindow } from './review-code-window';
import { createReviewTests } from './review-tests';
import {
  createReviewPreview,
  waitForPreviewOrigin,
  type ReviewPreviewWindow,
  type ReviewPreviewWindowOptions,
} from './review-preview';
import { runAppRequirementChecks } from './packaged-readiness';
import { bundledImageLock } from './bundled-image-lock';
import { ConfigError, loadConfig, type AppConfig } from './config';
import { isDevBuild } from './dev-build';
import {
  CONTAINER_NETWORK_MODES,
  DOCKER_HOST_ALIAS,
  RUNTIME_ENV,
  needsEditorRelay,
  bakedContainerBuild,
  demoBackendRelay,
  flavourPolicy,
  registersProtocolHandler,
  resolveRuntimeFlavour,
  bakedExecutionRuntime,
} from './runtime-flavour';
import { currentConsentText } from './consent';
import { createNodeCrashDumpFs, pruneCrashDumps, startLocalCrashReporter } from './crash-dumps';
import { createDiagnosticsService, type DiagnosticsImageFacts } from './diagnostics';
import { registerDiagnosticsIpc } from './diagnostics-ipc';
import { createFocusTracker } from './focus-transitions';
import { createMainLogging } from './main-logging';
import { createDeadlineSubmission } from './deadline-submission';
import { createPeriodicPushWiring } from './periodic-push-wiring';
import { createProofSessionEndObserver } from './proof-session-end';
import { clearEndedSessionTelemetry } from './session-telemetry-cleanup';
import { createPeriodicContextLifecycle } from './periodic-context-generation';
import { createIdeController, type IdeController } from './ide-controller';
import { createIdeTutorialResolver } from './ide-tutorial';
import { registerTutorial, type TutorialWiring } from './tutorial/register-tutorial';
import { createSetupIdeCommands } from './setup-ide-commands';
import { createDesktopAppEventSink } from './app-event-sink';
import { createPreviewTelemetry, type PreviewTelemetryDeps } from './preview-telemetry';
import { createIntegratedEditorWindow } from './integrated-editor-window';
import {
  createFrontendPreviewController,
  type FrontendPreviewController,
} from './frontend-preview-controller';
import { createApiClientController, type ApiClientController } from './api-client-controller';
import { createEngineBackendProbe } from './api-backend-probe';
import { createEngineSourceReader } from './api-source-reader';
import { createGrammarLoader, resolveGrammarAssets } from './api-scanner/grammar';
import { createRouteScanner } from './api-scanner/scanner';
import {
  idleApiStatus,
  noDocumentDiscovery,
  refusedApiResponse,
  type ApiShellHandlers,
} from '../shared/api';
import { createBrowserEditor } from './browser-editor';
import { createElectronIpcBus, type IpcBus } from './ipc-bus';
import { assertTrustedSender } from './ipc-guard';
import { routeLaunchUri } from './launch-router';
import { describeOs } from './os-description';
import {
  findLaunchUri,
  protocolSchemeFor,
  registerProtocolClient,
  takeLaunchUriFromEnv,
} from './protocol';
import { createQuitCoordinator } from './quit-coordinator';
import {
  selectRepositoryProvisioner,
  selectRuntimeRepositoryProvisioner,
} from './repository-provider';
import { createEditorStep } from './setup-steps';
import { createRequirementsGate, type RequirementsGate } from './requirements-gate';
import { createAiAssistantController } from './ai-assistant-controller';
import { createAssistantChatsController } from './assistant-chats-controller';
import { createRobotSkinsController } from './robot-skins-controller';
import { createHttpRobotSkins } from './adapters/robot-skins-http';
import { chatScope, createAssistantChatStore } from './adapters/assistant-chat-store';
import { selectRuntimeAdapters } from './runtime-registry';
import type { IdeRuntime, IdeRuntimeOptions } from './runtime';
import type * as VmCompositionModule from './composition/vm';
import { registerWorkbenchTutorIpc } from './tutor-ipc';

declare const __TPI_RUNTIME__: string;
type VmComposition = typeof VmCompositionModule;
let vmComposition: VmComposition | undefined;
function requiredVmComposition(): VmComposition {
  if (vmComposition === undefined) throw new Error('VM composition is unavailable.');
  return vmComposition;
}
import { createTutorController } from './tutor-controller';
import { createTutorSessionSync } from './tutor-session-sync';
import { createFakeAiTutor } from '../../../../packages/core/src/testing/fake-ai-tutor';
import { createSessionController, type SessionController } from './session-controller';
import { createFileSetupStateStore } from './setup-state-file';
import {
  closesAttempt,
  createRememberSubmission,
  createSubmittedSessions,
  type SubmittedSessions,
} from './submitted-sessions';
import type { TelemetryAgentHost } from './adapters/telemetry-agent-host';
import { readStarterFile, readStarterUpload, type StarterFiles } from './starter-file';
import { createStarterZipSession } from './starter-zip';
import { uploadBodyLimit } from './upload-bytes';
import { webUrlFor } from './web-url';
import { resolveWebConfig, type WebConfig } from './web-config';
import { createWebIpcBus } from './web-ipc-bus';
import { createWebServer } from './web-server';
import { startWebUi, type WebUi } from './web-ui';
import {
  createStartupRecoveryCoordinator,
  createRecoveryChecksRecorded,
  type StartupRecoveryCoordinator,
} from './startup-recovery-coordinator';
import { createToolchainProxyProbe } from './adapters/toolchain-proxy-probe';
import { createDaemonReturnWatcher } from './daemon-return-watcher';
import { createEngineReturnedRecovery } from './engine-returned-recovery';
import { createPowerHandling, guardPowerSource } from './power-handling';
import { isSessionActive, isSessionAuthenticated } from './session-activity';
import { createLocalDataStore } from './adapters/local-data-store';
import { createCleanupCommand, parseRemovalRequest } from './cleanup-command';
import { shouldWipeSetupState, wipeSetupStateAfterLogout } from './logout-setup-wipe';
import { createFatalErrorHandlers, runGuardedStart } from './startup-guard';
import { announceQuit, quitDuring } from './quit-event';
import { m, setMessageLocale } from '@tpi/core';

/** The leftover-scan coordinator, set once it exists: supervision calls it when Docker returns. */
let startupRecoveryRef: StartupRecoveryCoordinator | null = null;
/** The shared event sink, once `start()` created it (a quit before that has no event to record). */
let appEventSink: AppEventSink | undefined;

const scheduleTimeout = (callback: () => void, delayMs: number): (() => void) => {
  const handle = setTimeout(callback, delayMs);
  return () => {
    clearTimeout(handle);
  };
};

/**
 * `TPI_UI=web` runs the UI in the student's browser: no window, the renderer and the IPC are served
 * over HTTP. Decided once, here; an invalid setting stops the process before anything starts.
 */
let webConfig: WebConfig | undefined;
try {
  webConfig = resolveWebConfig(process.env);
} catch (error) {
  process.stderr.write(`${error instanceof Error ? error.message : 'Invalid web settings'}\n`);
  process.exit(1);
}
let webUi: WebUi | undefined;
/** The web mode editor; `undefined` in the Electron flavour. */
const browserEditor = webConfig === undefined ? undefined : createBrowserEditor();

let mainWindow: BrowserWindow | null = null;
/** A push that failed is logged with the channel only: the payload may hold secrets. */
const onBusError = (channel: string): void => {
  log.child('ipc').warn('an event could not be delivered', { channel });
};
/** Invoke handlers and push events of the renderer API; Electron-backed unless `TPI_UI=web`. */
const webBus = webConfig === undefined ? undefined : createWebIpcBus({ onError: onBusError });
const bus: IpcBus =
  webBus ??
  createElectronIpcBus({
    ipcMain,
    getMainWindow: () => mainWindow,
    assertTrustedSender,
    onError: onBusError,
  });
let ideController: IdeController | null = null;
/** The language the student chose: the renderer reports it; the IDE and its window speak it too. */
const localeState = createLocaleState();
// The finished sentences the core and the main process build follow the same language.
localeState.subscribe((locale) => {
  setMessageLocale(locale);
});
// The menu bar (File, Edit, View, Window) is worded again after the messages follow the new language.
// Only a window has one: the container and web flavours have none to draw.
localeState.subscribe(() => {
  if (app.isReady() && webConfig === undefined)
    installApplicationMenu(Menu, process.platform === 'darwin');
});
let sessionController: SessionController | null = null;
/** The "prepare my equipment" tutorial; set once `registerIdeIpc` built it. Quit shuts it down. */
let tutorialWiring: TutorialWiring | null = null;
/** Flushes the pending telemetry of a session; set once the IDE runtime exists. */
let flushTelemetryOfSession: ((sessionId: string) => Promise<boolean>) | undefined;
let stopPeriodicPush: () => void = () => undefined;
let stopPeriodicContext: () => void = () => {
  stopPeriodicPush();
};
let gitProofBridge: DeviceProofBridge | undefined;
/** Notes when the Git device proof reports the session ended, so the periodic push can stop (see start()). */
const proofSessionEnd = createProofSessionEndObserver();
let telemetryStatus: TelemetryStatus = {
  state: 'stopped',
  queuedEvents: 0,
  queuedBytes: 0,
  capacityBytes: DEFAULT_AGENT_BUFFER_LIMIT_BYTES,
};
let authoringController: AuthoringController | null = null;
/** Reviewer mode: one review at a time, started by a `tpi-assessment://review` link or a typed code. */
let reviewController: ReviewController | null = null;
let setupOrchestrator: SetupOrchestrator | null = null;
/**
 * A pairing link that arrived before the app was ready (first launch from the browser), or the
 * `TPI_PAIRING_CODE` of a container start, which stands for the same link. A link in the command
 * line wins; the variable is removed from the environment either way.
 */
const launchScheme = protocolSchemeFor(bakedExecutionRuntime());
const envLaunchUri = takeLaunchUriFromEnv(process.env, launchScheme);
let pendingLaunchUri: string | undefined =
  findLaunchUri(process.argv, launchScheme) ?? envLaunchUri;

/**
 * The runtime flavour of this run (`runtime-flavour.ts`): development, packaged, container or
 * container-demo. The BUILD decides it (`__TPI_DEV_BUILD__`, `__TPI_CONTAINER_BUILD__`); the
 * environment's `TPI_RUNTIME` can only disagree (logged) or claim a container flavour the bundle does
 * not have (refused in `start`). A refused flavour falls back to the packaged rules (fail closed).
 */
const flavourResult = resolveRuntimeFlavour({
  appIsPackaged: app.isPackaged,
  devBuild: isDevBuild(),
  container: bakedContainerBuild(),
  envRuntime: process.env[RUNTIME_ENV],
});
const policy = flavourPolicy(flavourResult.ok ? flavourResult.value.flavour : 'packaged');

/**
 * Whether the production rules apply. Every development path (local image build, http loopback, the
 * `TPI_DEV_*` variables, the fixture provisioner, the egress exception) needs BOTH locks open: an
 * unpackaged Electron AND a bundle built as a development build (`__TPI_DEV_BUILD__`). A container
 * build applies them too, except the demo variant (fixture and loopback mock, see `flavourPolicy`).
 */
function productionRules(): boolean {
  return policy.productionRules;
}

let containerRuntimeProbe: ContainerRuntimeProbe | undefined;

/** The facts of the container flavours (checks, network mode); `undefined` in any other flavour. */
function containerProbe(): ContainerRuntimeProbe | undefined {
  if (!policy.bakedConfig) return undefined;
  containerRuntimeProbe ??= createContainerRuntimeProbe(
    nodeContainerRuntimeDeps(runCommand, app.getPath('userData')),
  );
  return containerRuntimeProbe;
}

/**
 * Container flavours without host networking (C3): relays the editor's published port from the
 * Docker host onto this container's loopback, so the editor still loads from `127.0.0.1:<port>`.
 */
async function editorRelayNeeded(): Promise<boolean> {
  const mode = await containerProbe()
    ?.networkMode()
    .catch(() => undefined);
  return needsEditorRelay(mode);
}

/**
 * `target` is the gateway on its own bridge, once this container has joined it (a native Linux
 * engine cannot route a bridge container to the host's loopback); by default the Docker host.
 */
async function editorRelay(
  port: number,
  target?: { host: string; port: number },
): Promise<LoopbackForwarder | undefined> {
  const mode = await containerProbe()
    ?.networkMode()
    .catch(() => undefined);
  if (!needsEditorRelay(mode)) return undefined;
  const targetHost = target?.host ?? DOCKER_HOST_ALIAS;
  const targetPort = target?.port ?? port;
  const relay = await startLoopbackForwarder({
    listenPort: port,
    targetHost,
    targetPort,
    onError: (message) => {
      log.child('relay').warn(message);
    },
  });
  log
    .child('relay')
    .info(
      `editor 127.0.0.1:${String(port)} -> ${targetHost}:${String(targetPort)} (network ${mode ?? 'unknown'})`,
    );
  return relay;
}

/** This container's own id, read from its mountinfo; `undefined` when it cannot be told. */
async function appContainerId(): Promise<string | undefined> {
  try {
    return containerIdFromMountinfo(await readFile('/proc/self/mountinfo', 'utf8'));
  } catch {
    return undefined;
  }
}

/**
 * The logger of the main process (DSK-025): redacted JSON lines under `userData/logs`, rotated and
 * bounded, plus the console in a development run. Every `console.*` call of the main process goes through it
 * (a container flavour also prints the redacted records, so they reach `docker logs`).
 * In container mode `userData` lives on the data volume, so the logs survive a container restart.
 */
const logging = createMainLogging({
  dir: join(app.getPath('userData'), 'logs'),
  fs: createNodeLogFs(),
  now: () => Date.now(),
  schedule: (callback, delayMs) => {
    const timer = setTimeout(callback, delayMs);
    return () => {
      clearTimeout(timer);
    };
  },
  development: !productionRules(),
  // `docker logs` shows stdout; the log file may sit on tmpfs, so a container flavour also prints.
  containerConsole: policy.bakedConfig,
  console,
  env: process.env,
});
const log = logging.log;

/** The `--user-data-dir` this run was started with, to be repeated when the OS starts the app. */
function devSwitches(): string[] {
  const userDataDir = app.commandLine.getSwitchValue('user-data-dir');
  return userDataDir === '' ? [] : [`--user-data-dir=${userDataDir}`];
}

function focusMainWindow(): void {
  if (mainWindow !== null) {
    if (mainWindow.isMinimized()) {
      mainWindow.restore();
    }
    mainWindow.focus();
  }
}

/**
 * A `tpi-assessment://` link reached the app (DSK-001). The link is only ever handed to the strict
 * parser of the pairing flow: nothing in it is opened, navigated to or executed.
 */
function handleLaunchUri(uri: string): void {
  if (sessionController === null || authoringController === null || reviewController === null) {
    pendingLaunchUri = uri;
    return;
  }
  dispatchLaunch(uri, sessionController, authoringController, reviewController);
  focusMainWindow();
}

/** Reparte el link por su host: `pair` es del alumno, `author` del profesor, `review` del revisor. */
function dispatchLaunch(
  uri: string,
  session: SessionController,
  authoring: AuthoringController,
  review: ReviewController,
): void {
  routeLaunchUri(uri, {
    pair: (pairUri) => {
      session.launch(pairUri);
    },
    author: (code) => {
      void authoring.launch(code);
    },
    invalidAuthor: () => {
      authoring.rejectLink();
    },
    review: (code, ticket) => {
      void review.launch(code, ticket);
    },
    invalidReview: () => {
      review.rejectLink();
    },
    open: () => undefined,
  });
}

function createWindow(): BrowserWindow {
  const appearance = process.env['TPI_APPEARANCE'];
  const initialAppearance = parseAppearance(appearance) === undefined ? undefined : appearance;
  const window = new BrowserWindow({
    width: 1100,
    height: 760,
    // La pantalla SQL es una mesa de trabajo de dos zonas: por debajo de esto no entra sin apretarse.
    minWidth: 1024,
    minHeight: 640,
    show: false,
    webPreferences: {
      preload: join(__dirname, '../preload/index.js'),
      additionalArguments:
        initialAppearance !== undefined ? [`--tpi-appearance=${initialAppearance}`] : [],
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: true,
      allowRunningInsecureContent: false,
    },
  });

  window.once('ready-to-show', () => {
    window.show();
  });

  // No remote content and no extra windows: block every navigation away from the app shell.
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  window.webContents.on('will-navigate', (event) => {
    event.preventDefault();
  });

  const devServerUrl = process.env['ELECTRON_RENDERER_URL'];
  if (policy.developmentAffordances && devServerUrl !== undefined) {
    void window.loadURL(devServerUrl);
  } else {
    void window.loadFile(join(__dirname, '../renderer/index.html'));
  }
  return window;
}

/**
 * The platform images the preflight can weigh before a challenge arrives: the bundled lock, only in
 * a build that pulls by lock. A development build resolves local `*:dev` images instead, so the lock
 * would name images that are not the ones it runs.
 */
function platformImageRequirements(): readonly PlatformImageRequirement[] | undefined {
  if (policy.imageSource !== 'lock' || !bundledImageLock.ok) return undefined;
  const images = bundledImageLock.value.images;
  return (['ide', 'editorGateway', 'egressProxy'] as const).map((role) => {
    const entry = images[role];
    return {
      reference: `${entry.repository}@${entry.digest}`,
      role,
      ...(entry.sizeBytes === undefined ? {} : { sizeBytes: entry.sizeBytes }),
    };
  });
}

/** Wires the real adapters into the checks use case and exposes it over IPC (DSK-002). */
function registerChecksIpc(
  config: AppConfig,
  gate: RequirementsGate,
  onRecorded: () => Promise<void>,
): void {
  const host = createHostSystem({ platform: process.platform, run: runCommand });
  const connectivity = createBackendConnectivity({ apiGatewayUrl: config.apiGatewayUrl });
  const runtime = bakedExecutionRuntime();
  // VM builds never even construct the Docker probe. This keeps the Docker engine outside the
  // VM requirement path, including for tests that install a throwing engine double.
  // Container flavours: the host checks describe the Docker VM there, so the container ones replace
  // them (engine OS and memory, Docker data disk, WSLg display, network mode, data volume).
  const probe = containerProbe();
  const container =
    probe === undefined
      ? undefined
      : {
          probe,
          networkModes: CONTAINER_NETWORK_MODES,
          ui: webConfig === undefined ? ('wslg' as const) : ('web' as const),
        };

  bus.handle(IPC_CHANNELS.runChecks, async () => {
    let report: RequirementsReport;
    if (runtime === 'vm') {
      report = await requiredVmComposition().runVmRequirementChecks(host, connectivity);
    } else {
      const engine = createDockerProbe({ platform: process.platform, run: runCommand });
      const images = platformImageRequirements();
      report = await runAppRequirementChecks(
        {
          host,
          engine,
          connectivity,
          ...(container === undefined ? {} : { container }),
          ...(images === undefined ? {} : { platformImages: images }),
        },
        {
          packaged: productionRules(),
          label: policy.bakedConfig ? 'container' : 'packaged',
          lock: bundledImageLock,
          provisioner: selectRepositoryProvisioner({
            packaged: productionRules(),
            demoBuild: policy.flavour === 'container-demo',
            fixtureDir: join(
              resolve(app.getAppPath(), '..', '..'),
              'mock-server',
              'fixtures',
              'repository',
              'default',
            ),
          }),
        },
      );
    }
    gate.record(report);
    // A gate that passes later (Docker was started) also triggers the setup (DSK-005).
    await onRecorded();
    return report;
  });
}

/**
 * Wires the Docker engine, the IDE provider and the editor window into the IDE controller and
 * exposes it over IPC (DSK-005, DSK-006). The renderer only ever gets status values, never the
 * editor secret.
 */
function registerIdeIpc(
  config: AppConfig,
  pairedSession: SessionController,
  events: AppEventSink,
  deadline: {
    view(): DeadlineSubmissionView;
    locked(): boolean;
    working(): boolean;
    recovering(): boolean;
  },
): {
  controller: IdeController;
  cleaner: SessionResourceCleaner;
  engine: ContainerEnginePort;
  imageSources: PlatformImageSources;
  telemetryAgent: TelemetryAgentHost;
  flushTelemetry: (sessionId: string) => Promise<boolean>;
  pushAttempt: (
    sessionId: string,
    branch: string,
    trigger?: 'SUBMIT' | 'AUTO_PERIODIC',
  ) => Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  commitWorkingTree: (sessionId: string, captureSha?: boolean) => Promise<WorkingTreeCommitOutcome>;
  pushDeadlineAttempt: IdeRuntime['pushDeadlineAttempt'];
  quiesceDeadlineWriters: () => Promise<void>;
  publishDeadlineSubmit: () => void;
  cutOffSubmittedSession: (sessionId?: string) => Promise<void>;
  /** The toolchain executor and the preview gateway of this runtime, for reviewer mode. */
  executor: ToolchainExecutorPort;
  readiness: IdeRuntime['readiness'];
  previewGateway: IdeRuntime['previewGateway'];
  guestVm?: GuestVmPort;
  tutorial: TutorialWiring;
} {
  // Destinations the egress proxy blocked in this session, for the Runner panel (RUN-015).
  let blockedLog: readonly EgressBlockedPayload[] = [];
  const repoRoot = resolve(app.getAppPath(), '..', '..');
  const telemetrySnapshots = createSafeTelemetrySnapshotStore({
    dir: app.getPath('userData'),
    safeStorage: selectSecretBackend(config.secretStore, safeStorage),
  });
  const imageLog = log.child('image');
  const runnerLog = log.child('runner');
  const warnImage = (message: string): void => {
    imageLog.warn(message);
  };
  const tutor = createTutorController({
    api:
      !policy.developmentAffordances ||
      config.nodeEnv !== 'development' ||
      process.env['TPI_TUTOR_FAKE_MODE'] === undefined
        ? createHttpAiTutor({
            baseUrl: config.apiGatewayUrl,
            token: async (sessionId) => {
              const view = pairedSession.view();
              return view.kind === 'active' && view.sessionId === sessionId
                ? pairedSession.sessionToken()
                : undefined;
            },
          })
        : createFakeAiTutor({
            mode:
              (['completed', 'blocked', 'unavailable', 'timeout', 'rate-limited'] as const).find(
                (mode) => mode === process.env['TPI_TUTOR_FAKE_MODE'],
              ) ?? 'completed',
            delayMs: 700,
            materials: [
              { id: 'demo-unit-1', name: 'Unit 1 - Slides (demo)' },
              { id: 'demo-unit-2', name: 'Unit 2 - Lab guide (demo)' },
            ],
            schedule: (callback, delayMs) => {
              const timer = setTimeout(callback, delayMs);
              return () => {
                clearTimeout(timer);
              };
            },
          }),
    newRequestId: randomUUID,
    warn: (message) => {
      log.child('tutor').warn(message);
    },
  });
  // The submitted state belongs to one session, not to the process: the container is reused between attempts.
  // The AI assistant (`tpi.assistant`): same token accessor as the tutor, never reachable by the IDE.
  const assistant = createAiAssistantController({
    api: createHttpAiAssistant({
      baseUrl: config.apiGatewayUrl,
      token: async (sessionId) => {
        const view = pairedSession.view();
        return view.kind === 'active' && view.sessionId === sessionId
          ? pairedSession.sessionToken()
          : undefined;
      },
    }),
    warn: (message) => {
      log.child('assistant').warn(message);
    },
  });
  const tutorSessionSync = createTutorSessionSync(pairedSession, {
    setSession(sessionId, aiPolicy, attemptMode, assistantRequiresStudentKey, aiBudget) {
      tutor.setSession(sessionId, aiPolicy, attemptMode, assistantRequiresStudentKey, aiBudget);
      assistant.setSession(sessionId, aiPolicy);
    },
  });
  // The saved assistant chats: one encrypted file per attempt, named by the app from the session it
  // paired with (`sha256(gateway:student:attempt)`). The OS `safeStorage` only: the container volume
  // store does not encrypt, so there the chats stay in memory. A submitted attempt has no chats.
  const assistantChatStore = createAssistantChatStore({
    dir: app.getPath('userData'),
    safeStorage,
    warn: (message) => {
      log.child('assistant').warn(message);
    },
  });
  const assistantChatScope = async (sessionId?: string): Promise<string | undefined> => {
    const view = pairedSession.view();
    if (view.kind !== 'active' || (sessionId !== undefined && view.sessionId !== sessionId)) {
      return undefined;
    }
    const session = await pairedSession.pairedSession();
    if (session?.attemptId === undefined || session.sessionId !== view.sessionId) return undefined;
    const student = session.repo.authorEmail ?? session.repo.authorLogin ?? '';
    return chatScope(config.apiGatewayUrl, student, session.attemptId);
  };
  const assistantChats = createAssistantChatsController({
    store: assistantChatStore,
    scope: async (sessionId) =>
      tutorSessionSync.isCurrentSessionFrozen() ? undefined : assistantChatScope(sessionId),
  });
  // The robot skins: the IDE asks the app, the app asks Practical with the session token (the IDE never sees it).
  const robotSkins = createRobotSkinsController({
    api: createHttpRobotSkins({
      baseUrl: config.apiGatewayUrl,
      token: async (sessionId) => {
        const view = pairedSession.view();
        return view.kind === 'active' && view.sessionId === sessionId
          ? pairedSession.sessionToken()
          : undefined;
      },
    }),
  });
  // The Docker engine, the IDE provider, the toolchain executor and the Runner bridge (W5): starting
  // the IDE also brings the bridge up. The stack and the session id of every start come from the
  // paired session through the setup sequence (DSK-016), never from a constant.
  // Where the platform images come from (DSK-016, IDE-001). An unpackaged build builds them from
  // `images/` when missing; a packaged build pulls them by digest from the lockfile compiled into the
  // bundle and never builds. The setup pulls and verifies them (PULLING_IMAGES) before the provider
  // resolves them again, so the provider only finds them present. A container demo uses the local
  // `*:dev` images already on the Docker host and NEVER builds (the image has no `images/` contexts).
  const buildLocally = policy.imageSource === 'local-build';
  const devSources = (): DevImageSources => ({
    ide: createDevIdeImageSource({
      run: runCommand,
      contextDir: join(repoRoot, 'images', 'ide'),
      requiredLabel: { key: 'tpi.ide.telemetry-agent', value: '2' },
      prepareBuild: async (signal) => {
        const result = await runCommand('node', [join(repoRoot, 'agent', 'build.mjs')], {
          timeoutMs: 15 * 60_000,
          signal,
        });
        if (result.failure === 'aborted' || signal.aborted) {
          throw new PortError('unavailable', 'Preparing the telemetry agent was cancelled.');
        }
        if (result.exitCode !== 0 || result.failure !== undefined) {
          throw new PortError('unknown', 'Preparing the telemetry agent and extensions failed.');
        }
      },
      buildIfMissing: buildLocally,
      rebuild: buildLocally,
      onWarning: warnImage,
    }),
    egressProxy: createDevIdeImageSource({
      run: runCommand,
      contextDir: join(repoRoot, 'images', 'egress-proxy'),
      tag: 'tpi-egress-proxy:dev',
      label: 'egress proxy',
      buildCommand: 'npm run egress:build',
      buildIfMissing: buildLocally,
      rebuild: buildLocally,
      onWarning: warnImage,
    }),
    editorGateway: createDevIdeImageSource({
      run: runCommand,
      contextDir: join(repoRoot, 'images', 'editor-gateway'),
      tag: 'tpi-editor-gateway:dev',
      label: 'editor gateway',
      buildCommand: 'npm run editor-gateway:build',
      buildIfMissing: buildLocally,
      rebuild: buildLocally,
      onWarning: warnImage,
    }),
  });
  const imageSources = createPlatformImageSources({
    packaged: policy.imageSource === 'lock',
    lock: bundledImageLock,
    dev: devSources,
    onWarning: warnImage,
  });
  const runtimeOptions: IdeRuntimeOptions = {
    tutor,
    assistant,
    chats: assistantChats,
    robotSkins,
    ideLanguage: () => IDE_LANGUAGE[localeState.get()],
    ideTutorial: createIdeTutorialResolver({
      session: pairedSession,
      env: process.env,
      nodeEnv: config.nodeEnv,
    }),
    telemetry: {
      apiGatewayUrl: config.apiGatewayUrl,
      contractVersion: ASSESSMENT_CONTRACT_VERSION,
      appVersion: app.getVersion(),
      os: describeOs(process.platform, release()),
      credentials: (sessionId) =>
        pairedSession
          .telemetryCredentials()
          .then((credentials) => (credentials?.sessionId === sessionId ? credentials : undefined)),
      getSessionToken: () => pairedSession.sessionToken(),
      snapshots: telemetrySnapshots,
      onStatus: (status) => {
        telemetryStatus = status;
        bus.broadcast(IPC_CHANNELS.telemetryStatusChanged, status);
      },
    },
    image: toIdeImageSource(imageSources.ide),
    gitControl: () =>
      sessionController === null || gitProofBridge === undefined
        ? undefined
        : {
            origin: config.apiGatewayUrl,
            proof: gitProofBridge,
            credentials: sessionController.tokens,
          },
    egressImage: toIdeImageSource(imageSources.egressProxy),
    editorGatewayImage: toIdeImageSource(imageSources.editorGateway),
    // The composed demo declares the Node toolchain's frontend on port 4200.
    // The controller still resolves the target from the delivered stack; this
    // config only enables the hardened preview gateway and its container relay.
    previewGateway: {
      upstreamHost: 'node',
      upstreamPort: 4200,
      ...(policy.bakedConfig
        ? {
            relay: editorRelay,
            relayJoin: { containerId: appContainerId, relayNeeded: editorRelayNeeded },
          }
        : {}),
    },
    // IDE-009: the backend is the only thing the IDE may reach. A backend on localhost (dev) is
    // reachable through host.docker.internal only because THIS app is unpackaged; the stack and the
    // student have no say in it.
    apiGatewayUrl: config.apiGatewayUrl,
    developmentEgressException: !productionRules(),
    packaged: productionRules(),
    ...(policy.bakedConfig
      ? {
          editorRelay,
          editorRelayJoin: { containerId: appContainerId, relayNeeded: editorRelayNeeded },
        }
      : {}),
    onRunEvent: (event) => {
      // Run payloads can contain student commands; keep their contents out of logs.
      runnerLog.info('run event', { type: event.type, runId: event.payload.runId ?? '-' });
      if (event.type === 'EGRESS_BLOCKED') {
        blockedLog = mergeBlocked(blockedLog, event.payload);
        bus.broadcast(IPC_CHANNELS.runnerEgressBlocked, event.payload);
      }
    },
    onRunUpdate: (summary) => {
      bus.broadcast(IPC_CHANNELS.runnerRunChanged, summary);
    },
    onWarning: (message) => {
      runnerLog.warn(message);
    },
    // The proxy log follower gave up: say so next to the IDE status, it is not an error to retry.
    onDegraded: (message) => {
      controller.addNotice(message);
    },
  };
  const executionRuntime = bakedExecutionRuntime();
  const runtime = selectRuntimeAdapters(
    executionRuntime,
    runtimeOptions,
    vmComposition?.createVmRuntimePlaceholders,
  );
  const provider = runtime.provider;

  // VM workbench IPC is a thin, request-correlated bridge over the one guest channel. The
  // renderer never receives a channel handle and cannot select a VM or stream directly.
  const vmRuntime =
    executionRuntime === 'vm' ? (runtime as typeof runtime & { guestVm?: GuestVmPort }) : undefined;
  // Run output is forwarded once per guest channel, not once per run request.
  const forwardedRunChannels = new WeakSet<object>();
  const guestRequest = async (
    stream: GuestVmFrame['s'],
    type: string,
    payload: Record<string, unknown> = {},
  ): Promise<unknown> => {
    if (vmRuntime?.guestVm === undefined) throw new Error('VM guest channel is unavailable.');
    const view = pairedSession.view();
    if (view.kind !== 'active') throw new Error('No active assessment session.');
    const vmId = `vm-${view.sessionId}`;
    if ((await vmRuntime.guestVm.health(vmId)) !== 'healthy')
      throw new Error('VM guest is not healthy.');
    const channel = vmRuntime.guestVm.channel(vmId);
    if (stream === 'runner' && type === 'run' && !forwardedRunChannels.has(channel)) {
      forwardedRunChannels.add(channel);
      channel.onMessage((frame) => {
        if (frame.s === 'runner' && (frame.t === 'run-output' || frame.t === 'run-done')) {
          bus.broadcast(IPC_CHANNELS.workbenchOutput, frame);
        }
      });
    }
    const id = randomUUID();
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        unsubscribe();
        reject(new Error('VM guest request timed out.'));
      }, 20_000);
      const unsubscribe = channel.onMessage((frame) => {
        if (frame.id !== id) return;
        clearTimeout(timer);
        unsubscribe();
        if (frame.t === 'error')
          reject(
            new Error(
              typeof frame.message === 'string' ? frame.message : 'VM guest request failed.',
            ),
          );
        else resolve(frame);
      });
      void Promise.resolve(channel.send({ v: 1, s: stream, t: type, id, ...payload })).catch(
        (error: unknown) => {
          clearTimeout(timer);
          unsubscribe();
          reject(error instanceof Error ? error : new Error(String(error)));
        },
      );
    });
  };
  if (executionRuntime === 'vm') {
    bus.handle(IPC_CHANNELS.workbenchListFiles, async (path?: unknown) => {
      const frame = (await guestRequest('fs', 'list', {
        path: typeof path === 'string' ? path : '.',
      })) as GuestVmFrame;
      return Array.isArray(frame.paths)
        ? frame.paths.filter((path): path is string => typeof path === 'string')
        : [];
    });
    bus.handle(IPC_CHANNELS.workbenchReadFile, async (path: unknown) => {
      const frame = (await guestRequest('fs', 'read', { path })) as GuestVmFrame;
      return typeof frame.text === 'string' ? frame.text : '';
    });
    bus.handle(IPC_CHANNELS.workbenchWriteFile, (path: unknown, content: unknown) =>
      guestRequest('fs', 'write', { path, content }).then(() => undefined),
    );
    bus.handle(IPC_CHANNELS.workbenchRenameFile, (oldPath: unknown, newPath: unknown) =>
      guestRequest('fs', 'rename', { oldPath, newPath }).then(() => undefined),
    );
    bus.handle(IPC_CHANNELS.workbenchDeleteFile, (path: unknown) =>
      guestRequest('fs', 'delete', { path }).then(() => undefined),
    );
    bus.handle(IPC_CHANNELS.workbenchRun, (command?: unknown) =>
      guestRequest('runner', 'run', { command }),
    );
    bus.handle(IPC_CHANNELS.workbenchLsp, (message: unknown) =>
      guestRequest('lsp', 'request', { message }),
    );
    bus.handle(IPC_CHANNELS.workbenchCapture, async (event: unknown) => {
      const view = pairedSession.view();
      if (view.kind !== 'active') throw new Error('No active assessment session.');
      if (
        typeof event === 'object' &&
        event !== null &&
        Reflect.get(event, 't') === 'editor-insertion'
      ) {
        await runtime.telemetryAgent?.captureWorkbenchInsertion(view.sessionId, event);
        return;
      }
      await runtime.telemetryAgent?.captureInput(view.sessionId, event as never);
    });
    bus.handle(IPC_CHANNELS.workbenchState, () => ({
      state: vmRuntime?.guestVm === undefined ? 'error' : 'ready',
    }));
    registerWorkbenchTutorIpc({
      bus,
      tutor,
      pairedSession,
      isSubmissionFrozen: () => tutorSessionSync.isCurrentSessionFrozen(),
      executionRuntime,
    });
    requiredVmComposition().registerWorkbenchTerminalIpc({
      bus,
      pairedSession,
      isSubmissionFrozen: () => tutorSessionSync.isCurrentSessionFrozen(),
      isDeadlinePassed: () => tutorSessionSync.isCurrentSessionFrozen(),
      executionRuntime,
      getChannel: async () => {
        if (vmRuntime?.guestVm === undefined) throw new Error('VM guest channel is unavailable.');
        const view = pairedSession.view();
        if (view.kind !== 'active') throw new Error('No active assessment session.');
        const vmId = `vm-${view.sessionId}`;
        if ((await vmRuntime.guestVm.health(vmId)) !== 'healthy') {
          throw new Error('VM guest is not healthy.');
        }
        return vmRuntime.guestVm.channel(vmId);
      },
    });
  }

  // The preview reports to the telemetry agent, but only for a session whose accepted consent
  // discloses it (version 3 on): a session paired under an older text, or by a build that did not keep
  // the version, reports nothing about the preview.
  const previewTelemetryDeps: PreviewTelemetryDeps = {
    capture: async (event) => {
      await runtime.telemetryAgent?.captureCurrentInput(event);
    },
    enabled: async () =>
      consentCoversPreview((await pairedSession.pairedSession())?.consentVersion),
    // The messages of the console need the consent that discloses them (version 5 on).
    consoleLogEnabled: async () =>
      consentCoversConsoleLog((await pairedSession.pairedSession())?.consentVersion),
    // What the student types in the console of the developer tools needs the consent that discloses it (7 on).
    devtoolsConsoleEnabled: async () =>
      consentCoversDevtoolsConsole((await pairedSession.pairedSession())?.consentVersion),
    onError: (message) => {
      log.child('telemetry').warn(message);
    },
  };
  let frontendPreview: FrontendPreviewController | undefined;
  // El controller de la API se crea después del editor; el bridge estable delega en él. Así el
  // shell nunca posee host, puerto ni contenedor: sólo métodos, ruta relativa, headers y body.
  let apiClient: ApiClientController | undefined;
  const apiBridge: ApiShellHandlers = {
    status: () => Promise.resolve(apiClient?.status() ?? idleApiStatus()),
    endpoints: () => apiClient?.endpoints() ?? Promise.resolve(noDocumentDiscovery()),
    send: (request) =>
      apiClient?.send(request) ?? Promise.resolve(refusedApiResponse('unavailable')),
    cancel: () => {
      apiClient?.cancel();
      return Promise.resolve();
    },
    choose: (id) => apiClient?.choose(id) ?? Promise.resolve(),
    select: (id) => apiClient?.select(id) ?? Promise.resolve(),
  };
  const editor =
    executionRuntime === 'vm'
      ? requiredVmComposition().createVmEditor()
      : (browserEditor ??
        createIntegratedEditorWindow({
          shellFile: join(__dirname, '../renderer/editor-shell.html'),
          locale: () => localeState.get(),
          deadlineSubmit: () => deadline.view(),
          api: apiBridge,
          onApiTab: (visible) => {
            apiClient?.setVisible(visible);
          },
          ...(policy.developmentAffordances && process.env['ELECTRON_RENDERER_URL'] !== undefined
            ? { devServerUrl: process.env['ELECTRON_RENDERER_URL'] }
            : {}),
          shellPreload: join(__dirname, '../preload/editor-shell.js'),
          onClosePreview: (id) => {
            void frontendPreview?.closePreview(id);
          },
          onClosed: () => {
            void frontendPreview?.stop();
          },
          telemetry: () => createPreviewTelemetry(previewTelemetryDeps),
          // La ventana del editor muestra code-server salvo en una sesión SQL, donde muestra la vista SQL.
          editorMode: async () => editorWindowModeOf(await pairedSession.pairedSession()),
          log: log.child('sql-mode'),
          // The countdown of the editor bar (DSK-006): the activation's deadline is the authoritative
          // one (the academic clock starts at activation); a peer without activation has the exchange's.
          attemptClock: {
            deadline: async () =>
              setupOrchestrator?.view().activation?.deadline ??
              (await pairedSession.pairedSession())?.attemptDeadline ??
              undefined,
            serverNowMs: () => pairedSession.serverNowMs(),
            acceptsLateDelivery: () =>
              Promise.resolve(setupOrchestrator?.view().activation?.acceptsLateDelivery === true),
          },
        }));
  if (browserEditor === undefined && runtime.previewGateway !== undefined) {
    frontendPreview = createFrontendPreviewController({
      provider,
      editor: editor as ReturnType<typeof createIntegratedEditorWindow>,
      gateway: runtime.previewGateway,
      schedule: scheduleTimeout,
      warn: (message) => {
        log.child('preview').warn(message);
      },
      // The controller adds the closed backend previews the student can still reopen.
      publish: () => {
        bus.broadcast(IPC_CHANNELS.previewStatusChanged, controller.previewStatus());
      },
    });
  }
  // Tercer rol de gateway, aislado: la pestaña API se crea y se cierra sin tocar preview ni editor.
  if (browserEditor === undefined && runtime.apiGateway !== undefined) {
    apiClient = createApiClientController({
      gateway: runtime.apiGateway,
      backend: createEngineBackendProbe(runtime.engine),
      sources: createEngineSourceReader(runtime.engine),
      // tree-sitter (WASM) se carga la primera vez que hace falta, no al arrancar la app.
      scanner: createRouteScanner(
        createGrammarLoader(
          resolveGrammarAssets(createRequire(join(app.getAppPath(), 'package.json')).resolve),
        ),
      ),
      schedule: scheduleTimeout,
      publish: (state) => {
        (editor as ReturnType<typeof createIntegratedEditorWindow>).publishApiState(state);
      },
    });
  }
  const controller = createIdeController({
    provider,
    editor,
    ...(frontendPreview === undefined ? {} : { frontendPreview }),
    ...(apiClient === undefined ? {} : { apiClient }),
    ...(runtime.ideEgressWarning === undefined ? {} : { notice: runtime.ideEgressWarning }),
    publish: (status) => {
      bus.broadcast(IPC_CHANNELS.ideStatusChanged, status);
    },
    publishPreview: (status) => {
      bus.broadcast(IPC_CHANNELS.previewStatusChanged, status);
    },
    schedule: scheduleTimeout,
    // Runtime supervision (DSK-015, DSK-024): the engine ping, the restarts within budgets, the
    // events through the same sink as the setup, and the leftover scan when Docker returns.
    supervision: {
      events,
      now: () => Date.now(),
      random: Math.random,
      ...(executionRuntime === 'vm'
        ? {
            runtime: 'vm' as const,
            guestVm: (runtime as typeof runtime & { guestVm: GuestVmPort }).guestVm,
          }
        : {
            engine: runtime.engine,
            extraProbes: [createToolchainProxyProbe({ engine: runtime.engine })],
            onEngineReturned: createEngineReturnedRecovery({
              recovery: () => startupRecoveryRef,
              liveSessionId: () => {
                const view = sessionController?.view();
                return view !== undefined && 'sessionId' in view ? view.sessionId : undefined;
              },
              tutorial: () => tutorialWiring,
            }),
          }),
      log: (message) => {
        log.child('supervision').info(message);
      },
    },
  });

  const setupCommands = createSetupIdeCommands(controller, () => setupOrchestrator);
  const routes = {
    // There is no Start: the setup sequence starts the IDE by itself once the session is active and
    // the checks passed (DSK-005); the student's way back after an error is Retry (`setup:retry`).
    [IPC_CHANNELS.ideStop]: () => (deadline.working() ? controller.status() : setupCommands.stop()),
    [IPC_CHANNELS.ideResume]: () =>
      deadline.locked() && !deadline.recovering() ? controller.status() : setupCommands.resume(),
    [IPC_CHANNELS.ideClose]: () =>
      deadline.working() ? controller.status() : setupCommands.close(),
    [IPC_CHANNELS.ideOpen]: () =>
      deadline.locked() && !deadline.recovering() ? controller.status() : controller.open(),
    [IPC_CHANNELS.ideStatus]: () => Promise.resolve(controller.status()),
    [IPC_CHANNELS.telemetryStatus]: () => Promise.resolve(telemetryStatus),
    [IPC_CHANNELS.previewStatus]: () => Promise.resolve(controller.previewStatus()),
  };
  // The only preview call with an argument: the opaque id of a closed backend preview. Main checks it
  // against the previews the session declared, so the renderer never names a host, port or URL.
  bus.handle(IPC_CHANNELS.previewOpen, async (id: unknown) => {
    if (typeof id !== 'string') throw new Error('A preview id is a string.');
    await controller.reopenCompositionPreview(id);
  });
  bus.handle(IPC_CHANNELS.runnerRuns, () => provider.runs());
  // The only runner call with an argument: whatever arrives goes to the composition validation,
  // which refuses anything but `{commands}` and starts nothing.
  bus.handle(IPC_CHANNELS.runnerStartComposition, async (request: unknown) => {
    if (deadline.locked())
      return err({ code: 'no-session', message: 'The academic deadline has passed.' });
    const result = await provider.startCurrentComposition(request);
    // The composition declares what the preview shows, and a component without a run of its own (a
    // Spring backend and its Swagger UI) has no other way to reach the window. The renderer never
    // waits for the probe: the answer is the composition's.
    if (result.ok) void controller.openCompositionPreview(result.value).catch(() => undefined);
    return result;
  });
  // No argument: it only aborts the start in flight and stops the runs compositions left up.
  bus.handle(IPC_CHANNELS.runnerStopComposition, async () => {
    const result = await provider.stopCurrentComposition();
    // The backend previews belong to the composition: close them once it is stopped, without making
    // the stop wait for the windows (the frontend preview stays).
    void controller.closeCompositionPreviews().catch((error: unknown) => {
      console.warn('Could not close the backend previews', error);
    });
    return result;
  });
  bus.handle(IPC_CHANNELS.runnerBlocked, () => blockedLog);
  for (const [channel, handler] of Object.entries(routes)) {
    bus.handle(channel, () => handler());
  }
  // The renderer reports the student's language: refuse anything that is not one of ours, and let a
  // running IDE follow it (it applies on the next page load of the editor).
  bus.handle(IPC_CHANNELS.appSetLocale, (locale) => {
    if (!localeState.set(locale)) throw new Error('Unsupported language.');
  });
  localeState.subscribe((locale) => {
    editor.setLocale?.(locale);
    void controller.setLanguage(IDE_LANGUAGE[locale]);
  });
  if (runtime.telemetryAgent === undefined) {
    throw new Error('The IDE runtime must include its assessment telemetry agent.');
  }
  // "Prepare my equipment": its own IDE runtime with no telemetry, tutor, assistant, Git relay or
  // backend exit (see tutorial/register-tutorial.ts). It shares only the images, the editor window and
  // this build's container relay. The real session never reads it.
  const tutorial = registerTutorial({
    bus,
    apiGatewayUrl: config.apiGatewayUrl,
    session: pairedSession,
    editor,
    imageSources,
    host: createHostSystem({
      platform: process.platform,
      run: runCommand,
      ...diskPathDeps(policy.bakedConfig, app.getPath('userData')),
    }),
    lock: bundledImageLock,
    packaged: productionRules(),
    ideLanguage: () => IDE_LANGUAGE[localeState.get()],
    ...(runtimeOptions.editorRelay === undefined
      ? {}
      : { editorRelay: runtimeOptions.editorRelay }),
    ...(runtimeOptions.editorRelayJoin === undefined
      ? {}
      : { editorRelayJoin: runtimeOptions.editorRelayJoin }),
    ...(runtimeOptions.previewGateway === undefined
      ? {}
      : { previewGateway: runtimeOptions.previewGateway }),
    log: (message) => {
      log.child('tutorial').warn(message);
    },
    quit: () => {
      app.quit();
    },
  });
  return {
    tutorial,
    controller,
    ...(vmRuntime?.guestVm === undefined ? {} : { guestVm: vmRuntime.guestVm }),
    cleaner: runtime.cleaner,
    engine: runtime.engine,
    executor: runtime.executor,
    readiness: runtime.readiness,
    previewGateway: runtime.previewGateway,
    imageSources,
    telemetryAgent: runtime.telemetryAgent,
    flushTelemetry: runtime.flushTelemetry,
    pushAttempt: runtime.pushAttempt,
    commitWorkingTree: runtime.commitWorkingTree,
    pushDeadlineAttempt: runtime.pushDeadlineAttempt,
    quiesceDeadlineWriters: async () => {
      tutorSessionSync.freezeCurrentSession();
      apiClient?.cancel();
      await provider.stopCurrentComposition();
    },
    publishDeadlineSubmit: () => {
      if (executionRuntime === 'docker' && browserEditor === undefined) {
        (editor as ReturnType<typeof createIntegratedEditorWindow>).publishDeadlineSubmit();
      }
    },
    cutOffSubmittedSession: async (sessionId) => {
      const isCurrent = (): boolean => {
        const view = pairedSession.view();
        return sessionId === undefined || (view.kind === 'active' && view.sessionId === sessionId);
      };
      if (!isCurrent()) return;
      // The chats of a submitted attempt are not kept: resolve its file before the session is frozen.
      const chatScopeOfAttempt = await assistantChatScope().catch(() => undefined);
      if (!isCurrent()) return;
      tutorSessionSync.freezeCurrentSession();
      if (chatScopeOfAttempt !== undefined) {
        await assistantChatStore.removeScope(chatScopeOfAttempt).catch(() => undefined);
      }
      if (isCurrent()) await controller.stop();
    },
  };
}

let submittedSessionsStore: SubmittedSessions | undefined;

/**
 * Whether this build may advertise `supports_deadline_upload` and run the deadline submission. The
 * IDE image that will run decides (its label, read from the image lock or from the local image),
 * never a launch parameter.
 */
async function deadlineUploadEnabled(): Promise<boolean> {
  return deadlineUploadCapability({
    runtime: bakedExecutionRuntime(),
    imageSource: policy.imageSource,
    lock: bundledImageLock,
    localImageLabel: async (key) => {
      const image = await runCommand(
        'docker',
        ['image', 'inspect', '--format', `{{index .Config.Labels "${key}"}}`, DEV_IDE_TAG],
        { timeoutMs: 5_000 },
      );
      return image.exitCode === 0 ? image.stdout.toString('utf8').trim() : undefined;
    },
  });
}

/** The sessions whose attempt was submitted, kept in `userData` so the next launch does not resume them. */
function submittedSessions(): SubmittedSessions {
  submittedSessionsStore ??= createSubmittedSessions(
    join(app.getPath('userData'), 'submitted-sessions.json'),
  );
  return submittedSessionsStore;
}

/**
 * Wires pairing, consent, token renewal and logout (DSK-001, DSK-003, DSK-004, DSK-006, DSK-009)
 * and exposes them over IPC. The renderer only gets the session state, never the token, the key,
 * the pairing code or the consent payload.
 */
function registerSessionIpc(
  config: AppConfig,
  gate: RequirementsGate,
  deadlineEnabled: boolean,
): SessionController {
  const sessionLog = log.child('session');
  if (config.secretStore === 'volume') {
    sessionLog.warn(
      'TPI_SECRET_STORE=volume: session secrets are stored UNENCRYPTED (0600 files) in the user data volume',
    );
  }
  const storage = createSecretStorage({
    dir: app.getPath('userData'),
    secretStore: config.secretStore,
    safeStorage,
  });
  const assessment = createAssessmentSession({
    api: createHttpSessionApi({
      baseUrl: config.apiGatewayUrl,
      supportsDeadlineUpload: deadlineEnabled,
    }),
    storage,
    crypto: createNodeDeviceCrypto(),
    consentText:
      policy.developmentAffordances &&
      config.nodeEnv === 'development' &&
      process.env['TPI_TUTOR_FAKE_MODE'] !== undefined
        ? currentConsentText()
        : createHttpConsentText({ baseUrl: config.apiGatewayUrl }),
    clock: { nowMs: () => Date.now(), monotonicMs: () => performance.now() },
    schedule: (callback, delayMs) => {
      const timer = setTimeout(callback, delayMs);
      return () => {
        clearTimeout(timer);
      };
    },
    random: () => Math.random(),
    newInstallId: () => randomUUID(),
    appVersion: app.getVersion(),
    os: describeOs(process.platform, release()),
    onWarning: (message) => {
      sessionLog.warn(message);
    },
  });
  const controller = createSessionController({
    session: assessment,
    storage,
    assertChecksPassed: () => {
      gate.assertPassed();
    },
    onWarning: (message) => {
      sessionLog.warn(message);
    },
    submittedSessions: submittedSessions(),
    lifecycle: createHttpSessionLifecycle({ baseUrl: config.apiGatewayUrl }),
    // The telemetry runtime is built after the session controller: it is read when the flush happens.
    flushTelemetry: (sessionId) => flushTelemetryOfSession?.(sessionId) ?? Promise.resolve(),
  });

  bus.handle(IPC_CHANNELS.sessionState, () => controller.view());
  bus.handle(IPC_CHANNELS.pairingConsent, () => controller.consent());
  bus.handle(IPC_CHANNELS.pairingAccept, () => controller.accept());
  bus.handle(IPC_CHANNELS.pairingDecline, () => controller.decline());
  // The only pairing call with an argument: the typed code. Anything but a string is an empty code,
  // which the core refuses like any malformed code.
  bus.handle(IPC_CHANNELS.pairingSubmitCode, (typed: unknown) => {
    return controller.submitCode(typeof typed === 'string' ? typed : '');
  });
  bus.handle(IPC_CHANNELS.sessionLogout, () => controller.logout());
  // Decision B: the student restarts pairing on the web, on the page of the attempt this app was
  // paired with when it is known. The URL comes from the typed config and the paired session; the
  // renderer cannot choose it. The attempt id is remembered in memory because a lost session wipes
  // the stored one. In a container there is no browser: the address comes back to be shown with a
  // Copy button that copies the same URL (C5).
  const info = {
    ...appInfoOf({
      flavour: policy.flavour,
      ...(config.secretStore === undefined ? {} : { secretStore: config.secretStore }),
      forceCopyLinks: webConfig !== undefined,
    }),
    ...(parseAppearance(process.env['TPI_APPEARANCE']) === undefined
      ? {}
      : { appearance: process.env['TPI_APPEARANCE'] }),
  };
  let pairedAttemptId: string | undefined;
  const webUrl = (): string => webUrlFor(config.webAppUrl, pairedAttemptId);
  bus.handle(IPC_CHANNELS.appInfo, () => info);
  bus.handle(IPC_CHANNELS.sessionOpenWeb, () =>
    openWebOutcome(info.webLinks, webUrl(), (url) => shell.openExternal(url)),
  );
  // The typings of this Electron version declare a promise here: awaited, so a failure reaches the
  // renderer (which then asks the student to select and copy the address by hand).
  bus.handle(IPC_CHANNELS.sessionCopyWebUrl, async () => {
    await clipboard.writeText(webUrl());
  });
  const rememberAttempt = (view: SessionView): void => {
    if (view.kind !== 'active') return;
    void controller.pairedSession().then(
      (paired) => {
        if (paired?.attemptId !== undefined) pairedAttemptId = paired.attemptId;
      },
      () => undefined,
    );
  };
  rememberAttempt(controller.view());
  controller.onChange(rememberAttempt);

  controller.onChange((view) => {
    bus.broadcast(IPC_CHANNELS.sessionStateChanged, view);
  });
  controller.onNotice((message) => {
    bus.broadcast(IPC_CHANNELS.pairingNotice, message);
  });
  return controller;
}

/**
 * Wires the environment setup that runs by itself after pairing (DSK-005, DSK-006, DSK-012, DSK-016,
 * DSK-020): it listens to the session state, re-reads the checks gate here in the main process, and
 * pushes a `SetupView` (no URL, token, stack or raw engine output) to the renderer.
 */
function registerSetupIpc(
  config: AppConfig,
  gate: RequirementsGate,
  ide: IdeController,
  session: SessionController,
  startupRecovery: StartupRecoveryCoordinator,
  environment: {
    engine: ContainerEnginePort;
    imageSources: PlatformImageSources;
    runtime: 'docker' | 'vm';
    guestVm?: GuestVmPort;
    /** Resolves once the tutorial has no work in progress: a real session never starts beside it. */
    tutorialIdle: () => Promise<void>;
  },
  events: AppEventSink,
  deadline?: {
    onLifecycleStatus: (status: SessionLifecycleStatus, serverDateMs?: number) => void;
    isDeadlineLocked: (sessionId?: string) => boolean;
    working: () => boolean;
  },
): SetupOrchestrator {
  // The repository provisioner of this build (DSK-018): the REAL Git proxy adapter unless the build
  // is an explicitly labelled demo. It clones from the proxy and needs the Corte D1 credential bridge,
  // so the bridge is wired here from the same secure storage and device crypto the app uses.
  const proof = proofSessionEnd.observe(
    createDeviceProofBridge({
      challenges: createHttpGitChallengeApi({ baseUrl: config.apiGatewayUrl }),
      credentials: session.tokens,
      custody: createDeviceKeyCustody({
        storage: createSecretStorage({
          dir: app.getPath('userData'),
          secretStore: config.secretStore,
          safeStorage,
        }),
        crypto: createNodeDeviceCrypto(),
      }),
      now: () => Date.now(),
    }),
  );
  gitProofBridge = proof;
  const provisioner = selectRuntimeRepositoryProvisioner(
    environment.runtime,
    environment.guestVm,
    (options) => requiredVmComposition().createVmRepositoryProvisioner(options),
    {
      packaged: productionRules(),
      demoBuild: policy.flavour === 'container-demo',
      proof,
      fixtureDir: join(
        resolve(app.getAppPath(), '..', '..'),
        'mock-server',
        'fixtures',
        'repository',
        'default',
      ),
      ...(config.devProvisionerScript === undefined
        ? {}
        : { failureScript: config.devProvisionerScript }),
    },
  );
  const orchestrator = createAppSetup({
    ...(environment.runtime === 'vm'
      ? {
          runtime: 'vm' as const,
          vmEngineVersion: () => Promise.resolve('vm-engine-injected'),
          resolveVmGuestImageDigest: requiredVmComposition().resolveGuestImageDigest,
        }
      : {}),
    session: session.state,
    paired: { load: () => session.pairedSession() },
    checksPassed: () => gate.isPassed(),
    // A real session waits for the tutorial to have no work in progress. A tutorial IDE still open is
    // ended by the session change that precedes any real start (`onSessionChanged`).
    startupReady: () =>
      Promise.all([startupRecovery.ready(), environment.tutorialIdle()]).then(() => undefined),
    ide,
    store: createFileSetupStateStore(join(app.getPath('userData'), 'setup-state.json')),
    engine: environment.engine,
    host: createHostSystem({
      platform: process.platform,
      run: runCommand,
      ...diskPathDeps(policy.bakedConfig, app.getPath('userData')),
    }),
    imageSources: environment.imageSources,
    events,
    provisioner,
    credentials: session.tokens,
    verifySession: () => session.verifySession(),
    markSessionLost: () => session.markSessionLost(),
    apiGatewayUrl: config.apiGatewayUrl,
    ...(deadline === undefined
      ? {}
      : {
          onLifecycleStatus: deadline.onLifecycleStatus,
          isDeadlineLocked: deadline.isDeadlineLocked,
        }),
    appVersion: app.getVersion(),
    os: describeOs(process.platform, release()),
    devStackSubstitute: config.devStackSubstitute !== undefined,
    devStackExample: config.devStackSubstitute === 'example-node' ? 'node' : 'maven',
    packaged: productionRules(),
    // Igual que el paso por defecto, más el log de por qué falló el arranque del IDE (la UI muestra solo el código).
    // Una sesión SQL conserva el contenedor del IDE (allí vive el agente que hace commit de la respuesta) y abre
    // la ventana del editor como cualquier otra; la ventana muestra la vista SQL en lugar de code-server.
    steps: {
      editor: createEditorStep(ide, log.child('setup'), {
        read: () => session.pairedSession(),
        log: log.child('sql-mode'),
      }),
    },
    onWarning: (message) => {
      log.child('setup').warn(message);
    },
    onStepFailure: (step, failure) => {
      log.child('setup').warn('setup step failed', setupFailureFields(step, failure));
    },
  });
  orchestrator.subscribe((view) => {
    bus.broadcast(IPC_CHANNELS.setupStateChanged, view);
  });
  bus.handle(IPC_CHANNELS.setupState, () => orchestrator.view());
  // Retry and Cancel are asked, not trusted: the orchestrator re-checks the session and the gate.
  bus.handle(IPC_CHANNELS.setupRetry, () =>
    deadline?.isDeadlineLocked() === true ? orchestrator.view() : orchestrator.retry(),
  );
  bus.handle(IPC_CHANNELS.setupCancel, () =>
    deadline?.working() === true ? orchestrator.view() : orchestrator.cancel('user'),
  );
  return orchestrator;
}

/**
 * Autoría del profesor (etapa 1, todo contra el mock): el exchange del deep link `author`, la
 * creación del desafío y la subida del starter. El renderer solo ve el estado; el token de
 * autoría se queda en el main y viaja en `X-Authoring-Token`.
 *
 * TODO: en Etapa 2 el gating por rol (ocultar la vista a alumnos / rutear según el rol del deep
 * link) y la identidad real de PROFESSOR reemplazan a este mock.
 */
function registerAuthoringIpc(config: AppConfig): AuthoringController {
  const authoring = createChallengeAuthoring({
    api: createHttpChallengeApi({
      baseUrl: config.apiGatewayUrl,
      basePath: config.challengeApiBasePath,
    }),
    nowMs: () => Date.now(),
  });
  const controller = createAuthoringController({
    authoring,
    // El botón de dev solo existe en desarrollo, nunca en la app empaquetada.
    devEntry: policy.developmentAffordances && config.nodeEnv === 'development',
  });

  bus.handle(IPC_CHANNELS.authoringState, () => controller.view());
  bus.handle(IPC_CHANNELS.authoringDevStart, () => controller.startDev());
  bus.handle(IPC_CHANNELS.authoringEnd, () => controller.end());
  bus.handle(IPC_CHANNELS.authoringPublish, (input: unknown) => controller.publish(input));
  // El disco lo lee el main: el renderer solo recibe contenido o un motivo de rechazo.
  const diskFiles: StarterFiles = {
    stat: async (file) => {
      const info = await stat(file);
      return { size: info.size, isFile: info.isFile() };
    },
    readFile: (file) => readFile(file),
  };
  const zipSession = createStarterZipSession({
    reader: createFflateArchiveReader(),
    files: diskFiles,
  });
  /** Abre el diálogo de archivo del sistema; `undefined` si el profesor cancela. */
  const chooseFile = async (
    title: string,
    filter: Electron.FileFilter,
  ): Promise<string | undefined> => {
    const options: Electron.OpenDialogOptions = {
      title,
      properties: ['openFile'],
      filters: [filter],
    };
    const picked =
      mainWindow === null
        ? await dialog.showOpenDialog(options)
        : await dialog.showOpenDialog(mainWindow, options);
    return picked.canceled ? undefined : picked.filePaths[0];
  };
  // Web mode: the browser sends the bytes it picked (`{ name, base64 }`) and no path is ever opened.
  // A non-web process ignores that argument, so a compromised renderer cannot drive Electron with
  // bytes; with no argument the system dialog opens, and in web mode there is no dialog to open.
  bus.handle(IPC_CHANNELS.authoringPickStarter, async (upload?: unknown): Promise<StarterPick> => {
    if (webConfig !== undefined) {
      return upload === undefined ? { kind: 'canceled' } : readStarterUpload(upload);
    }
    const path = await chooseFile('Choose the starter code', {
      name: 'Java source',
      extensions: ['java'],
    });
    return path === undefined ? { kind: 'canceled' } : readStarterFile(path, diskFiles);
  });
  bus.handle(IPC_CHANNELS.authoringPickZip, async (upload?: unknown): Promise<ZipPick> => {
    if (webConfig !== undefined) {
      return upload === undefined ? { kind: 'canceled' } : zipSession.pickUpload(upload);
    }
    const path = await chooseFile('Choose the project (.zip)', {
      name: 'Zip project',
      extensions: ['zip'],
    });
    return path === undefined ? { kind: 'canceled' } : zipSession.pick(path);
  });

  controller.onChange((view) => {
    bus.broadcast(IPC_CHANNELS.authoringStateChanged, view);
  });
  controller.onPublishProgress((progress) => {
    bus.broadcast(IPC_CHANNELS.authoringPublishProgress, progress);
  });
  return controller;
}

/**
 * Reviewer mode (see `docs/review-mode.md`): exchanges the code of a review link, prepares the
 * submitted package in its own workspace volume, runs its composition with the existing Runner and
 * opens its preview in the isolated preview window. The review token never leaves this process and
 * nothing here touches a student session, the submit, the tutor or the telemetry.
 */
function registerReviewIpc(
  config: AppConfig,
  environment: {
    readonly engine: ContainerEnginePort;
    readonly executor: ToolchainExecutorPort;
    readonly readiness?: IdeRuntime['readiness'];
    readonly previewGateway: IdeRuntime['previewGateway'];
    readonly initImageSource: ImageSourcePort;
    readonly runtime: 'docker' | 'vm';
  },
): ReviewController {
  const reviewLog = log.child('review');
  // Late-bound: the Runner reports its first run before the controller below is assigned.
  let controller: ReviewController | null = null;

  const workspace = createReviewWorkspace({
    engine: environment.engine,
    reader: createFflateArchiveReader(),
    initImageSource: environment.initImageSource,
    fetch: (url, init) => fetch(url, init),
    newNonce: () => randomBytes(8).toString('hex'),
  });
  const runner = createReviewRunner({
    executor: environment.executor,
    ...(environment.readiness === undefined ? {} : { readiness: environment.readiness }),
    clock: { monotonicMs: () => performance.now() },
    schedule: scheduleTimeout,
    newRunId: () => `rr-${randomBytes(4).toString('hex')}`,
    onRunUpdate: (summary) => controller?.recordRun(summary),
  });
  const codeWindow = createReviewCodeWindow({
    locale: () => localeState.get(),
    warn: (message) => {
      reviewLog.warn(message);
    },
    // The code window is a second HTML entry: a dev build serves it from Vite, never from out/.
    ...(policy.developmentAffordances && process.env['ELECTRON_RENDERER_URL'] !== undefined
      ? { devServerUrl: process.env['ELECTRON_RENDERER_URL'] }
      : {}),
  });
  const tests = createReviewTests({
    executor: environment.executor,
    clock: { monotonicMs: () => performance.now() },
    schedule: scheduleTimeout,
    newRunId: () => `tr-${randomBytes(4).toString('hex')}`,
  });
  // The preview gateway is the container runtime's; the microVM build has none, and reviewer mode
  // says so instead of showing a window it cannot sandbox.
  const realPreview =
    environment.previewGateway === undefined
      ? undefined
      : createReviewPreview({
          gateway: environment.previewGateway,
          waitUntilServing: (origin) => waitForPreviewOrigin(origin),
          locale: () => localeState.get(),
          ...(process.env['ELECTRON_RENDERER_URL'] === undefined
            ? {}
            : { devServerUrl: process.env['ELECTRON_RENDERER_URL'] }),
          preload: join(__dirname, '../preload/review-preview.js'),
          createWindow: (options: ReviewPreviewWindowOptions): ReviewPreviewWindow => {
            return new BrowserWindow({
              width: 1200,
              height: 800,
              show: false,
              webPreferences: {
                partition: options.partition,
                ...options.webPreferences,
              },
            });
          },
          warn: (message) => {
            reviewLog.warn(message);
          },
        });
  const preview = realPreview ?? {
    open: () =>
      Promise.resolve(
        err({
          message:
            'This build has no preview sandbox, so the submission can be reviewed without its preview.',
        }),
      ),
    close: () => Promise.resolve(),
    get origin() {
      return undefined;
    },
  };
  if (realPreview !== undefined) {
    const fromPreview = (sender: unknown): boolean => realPreview.owns(sender);
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.tabs, (event) =>
      fromPreview(event.sender) ? realPreview.tabs() : { tabs: [], api: false },
    );
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.apiStatus, (event) =>
      fromPreview(event.sender) ? realPreview.apiStatus() : undefined,
    );
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.apiEndpoints, (event) =>
      fromPreview(event.sender) ? realPreview.apiEndpoints() : undefined,
    );
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.apiSend, (event, request: unknown) =>
      fromPreview(event.sender) ? realPreview.apiSend(request) : undefined,
    );
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.apiCancel, (event) => {
      if (fromPreview(event.sender)) realPreview.apiCancel();
    });
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.apiChoose, (event, id: unknown) =>
      fromPreview(event.sender) ? realPreview.apiChoose(id) : undefined,
    );
    ipcMain.handle(REVIEW_PREVIEW_CHANNELS.apiSelect, (event, id: unknown) =>
      fromPreview(event.sender) ? realPreview.apiSelect(id) : undefined,
    );
  }

  const docker = async (): Promise<Result<ReviewEngineFacts, string>> => {
    if (webConfig !== undefined) {
      return err(
        'Reviewer mode needs the desktop window: the browser flavour has no isolated preview window to sandbox the submission.',
      );
    }
    if (environment.runtime !== 'docker') {
      return err(
        'Reviewer mode runs the submission with Docker. This build uses the microVM runtime, which has no container composition.',
      );
    }
    const alive = await environment.engine.ping().catch(() => false);
    if (!alive) {
      return err(
        'Docker is not running. Start Docker Desktop (Windows or macOS) or the Docker service (Linux), wait until it reports it is running, and open the review link again.',
      );
    }
    // Rootless is not activated: the R-01…R-06 gate has not run on a real Linux host, so reviewer
    // mode refuses it instead of running a composition whose workspace, ports and egress are unproven.
    // Docker Desktop reports its own Linux VM; a rootful Linux engine is accepted with the warning
    // the ready view carries.
    const info = await environment.engine.info?.().catch(() => undefined);
    if (info !== undefined) {
      return reviewEngineAcceptance({ osType: info.osType, rootless: info.rootless });
    }
    const version = await environment.engine.version().catch(() => undefined);
    return reviewEngineAcceptance({ osType: version?.os ?? 'unknown', rootless: false });
  };

  controller = createReviewController({
    exchange: createHttpReviewExchange({ baseUrl: config.apiGatewayUrl }),
    authoring: ({ token, attemptId }) =>
      createHttpReviewAuthoring({ baseUrl: config.apiGatewayUrl, attemptId, token }),
    docker,
    workspace,
    runner,
    preview,
    code: codeWindow,
    tests,
    clock: { nowMs: () => Date.now() },
    schedule: scheduleTimeout,
    newReviewId: () => randomUUID(),
    newAttemptKey: (reviewId) => `a-${reviewId}`,
    onWarning: (message) => {
      reviewLog.warn(message);
    },
    ...(config.devExtractionImage === undefined
      ? {}
      : { devExtractionImage: config.devExtractionImage }),
  });

  bus.handle(IPC_CHANNELS.reviewState, () => controller.view());
  bus.handle(IPC_CHANNELS.reviewStop, () => controller.stop());
  bus.handle(IPC_CHANNELS.reviewOpenPreview, () => controller.openPreview());
  bus.handle(IPC_CHANNELS.reviewOpenCode, () => controller.openCode());
  bus.handle(IPC_CHANNELS.reviewClose, () => controller.close());
  bus.handle(IPC_CHANNELS.reviewLogs, () => controller.logs());
  bus.handle(IPC_CHANNELS.reviewSession, () => controller.session());
  bus.handle(IPC_CHANNELS.reviewSessionExtend, () => controller.extendSession());
  controller.onChange((view) => {
    bus.broadcast(IPC_CHANNELS.reviewStateChanged, view);
  });
  controller.onSessionChange((status) => {
    bus.broadcast(IPC_CHANNELS.reviewSessionChanged, status);
  });
  return controller;
}

/**
 * Records that something died: an uncaught exception or rejection, a renderer or a child process that
 * went away (DSK-025). The exception handlers only log (review F3); having a listener also keeps
 * Electron from opening its blocking native error dialog over an app that is still working.
 */
function watchProcessHealth(): void {
  const fatal = createFatalErrorHandlers({
    log: log.child('process'),
    describeError,
    flush: () => {
      logging.file.flushSync();
    },
  });
  process.on('uncaughtException', fatal.onUncaughtException);
  process.on('unhandledRejection', fatal.onUnhandledRejection);
  app.on('render-process-gone', (_event, _contents, details) => {
    log
      .child('process')
      .error('renderer process gone', { reason: details.reason, exitCode: details.exitCode });
  });
  app.on('child-process-gone', (_event, details) => {
    log.child('process').error('child process gone', {
      type: details.type,
      reason: details.reason,
      exitCode: details.exitCode,
    });
  });
}

/**
 * "Copy diagnostics" and "Save diagnostics zip" (DSK-025): the main process gathers the facts, the
 * redacted log tail and, only on the student's opt-in, local crash dumps. The renderer sends nothing
 * but that opt-in.
 */
function registerDiagnostics(gate: RequirementsGate): void {
  const lock = bundledImageLock.ok ? bundledImageLock.value : undefined;
  const lockFacts: DiagnosticsImageFacts | undefined =
    lock === undefined
      ? undefined
      : {
          lockId: lock.lockId,
          stub: lock.stub,
          images: (['ide', 'editorGateway', 'egressProxy'] as const).map((name) => ({
            name,
            ref: `${lock.images[name].repository}@${lock.images[name].digest}`,
          })),
        };
  const setupStore = createFileSetupStateStore(join(app.getPath('userData'), 'setup-state.json'));
  const service = createDiagnosticsService({
    now: () => Date.now(),
    app: {
      version: app.getVersion(),
      flavour: productionRules() ? 'release' : 'development',
      electron: process.versions.electron,
      chrome: process.versions.chrome,
      node: process.versions.node,
      os: describeOs(process.platform, release()),
      arch: process.arch,
    },
    checks: () => gate.report(),
    engine: () =>
      // The VM build has no Docker CLI on the host, so there is nothing to collect from it.
      bakedExecutionRuntime() === 'vm'
        ? Promise.resolve([])
        : collectEngineDiagnostics({
            run: runCommand,
            hostOs: toHostOs(process.platform),
            imageRefs: lockFacts?.images.map((image) => image.ref) ?? [],
          }),
    setup: async () => ({
      ...(setupOrchestrator === null ? {} : { view: setupOrchestrator.view() }),
      ...(await setupStore.load().then((record) => (record === undefined ? {} : { record }))),
    }),
    imageLock: () => lockFacts,
    supervision: () => ideController?.supervisionSnapshot(),
    sessionIds: () => {
      const view = sessionController?.view();
      const id = view !== undefined && 'sessionId' in view ? view.sessionId : undefined;
      return id === undefined ? [] : [id];
    },
    installId: () =>
      createSafeSecureStorage({ dir: app.getPath('userData'), safeStorage }).getInstallId(),
    readLogTail: (count) => logging.file.readTail(count),
  });
  registerDiagnosticsIpc({
    bus,
    service,
    clipboard,
    chooseSavePath: async (defaultFileName) => {
      const options: Electron.SaveDialogOptions = {
        title: m('mainIndex.guardar-diagnostico'),
        defaultPath: join(app.getPath('downloads'), defaultFileName),
        filters: [{ name: m('mainIndex.archivo-zip'), extensions: ['zip'] }],
      };
      const picked =
        mainWindow === null
          ? await dialog.showSaveDialog(options)
          : await dialog.showSaveDialog(mainWindow, options);
      return picked.canceled ? undefined : picked.filePath;
    },
    writeFile: (path, data) => writeFile(path, data),
    now: () => Date.now(),
    log: log.child('diagnostics'),
    webMode: webConfig !== undefined,
  });
}

/**
 * "Remove app data" (DSK-009): the dry-run inventory, the run and the final quit. Refused while a
 * session is active; labelled resources only; a workspace goes only when chosen and confirmed. In
 * container mode the user data folder is the data volume (`--user-data-dir=/data`), so the files it
 * lists are the ones on that volume; Docker resources are found by the app's own labels.
 */
function registerDataRemoval(engine: ContainerEnginePort, session: SessionController): void {
  const lock = bundledImageLock.ok ? bundledImageLock.value : undefined;
  const command = createCleanupCommand({
    engine,
    localData: createLocalDataStore({
      userDataDir: app.getPath('userData'),
      crashDumpsDir: app.getPath('crashDumps'),
    }),
    imageRefs:
      lock === undefined
        ? []
        : (['ide', 'editorGateway', 'egressProxy'] as const).map(
            (name) => `${lock.images[name].repository}@${lock.images[name].digest}`,
          ),
    sessionActive: () => isSessionActive(session.view()),
    log: log.child('data-removal'),
    quit: () => {
      app.quit();
    },
  });
  bus.handle(IPC_CHANNELS.dataRemovalInventory, () => command.inventory());
  bus.handle(IPC_CHANNELS.dataRemovalRun, (payload) => command.run(parseRemovalRequest(payload)));
  bus.handle(IPC_CHANNELS.dataRemovalFinish, () => command.finish());
}

/** A startup failure: an error box, or stderr when there is no window to show one over (web mode). */
function showStartupError(title: string, content: string): void {
  if (webConfig === undefined) dialog.showErrorBox(title, content);
  else process.stderr.write(`${title}: ${content}\n`);
}

async function start(): Promise<void> {
  if (__TPI_RUNTIME__ === 'vm') {
    vmComposition = await import('./composition/vm');
    vmComposition.assertDarwinVmPlatform(process.platform);
  }
  if (!flavourResult.ok) {
    showStartupError('Invalid build', flavourResult.error);
    app.exit(1);
    return;
  }
  forceDarkTheme(nativeTheme);
  const flavour = flavourResult.value;
  log.info(
    `runtime flavour: ${flavour.flavour}${flavour.container === undefined ? '' : ` (environment ${flavour.container.environment})`}`,
  );
  for (const warning of flavour.warnings) log.warn(warning);

  // Development only: the repository-root .env (git-ignored) feeds the typed config below.
  const envFile = resolve(app.getAppPath(), '..', '..', '.env');
  if (policy.developmentAffordances && existsSync(envFile)) {
    process.loadEnvFile(envFile);
  }

  let config: AppConfig;
  try {
    config = loadConfig(process.env, {
      packaged: productionRules(),
      platform: process.platform,
      ...(flavour.container === undefined ? {} : { container: flavour.container }),
    });
  } catch (error) {
    if (error instanceof ConfigError) {
      showStartupError('Invalid configuration', error.message);
      app.exit(1);
      return;
    }
    throw error;
  }
  if (config.ignoredEnvironment !== undefined) {
    // Names only: a value could be a URL the student typed, never worth logging.
    log
      .child('config')
      .warn(
        `this build fixes these settings, the environment values were ignored: ${config.ignoredEnvironment.join(', ')}`,
      );
  }
  // Container demo: the loopback mock backend lives on the student's computer, not in this
  // container. Relay its loopback port to host.docker.internal before anything talks to it.
  const relay = demoBackendRelay(policy.flavour, config.apiGatewayUrl);
  if (relay !== undefined) {
    try {
      const started = await startLoopbackForwarder({
        ...relay,
        onError: (message) => {
          log.child('relay').warn(message);
        },
      });
      app.once('will-quit', () => {
        void started.close();
      });
      log
        .child('relay')
        .info(
          `127.0.0.1:${String(started.port)} -> ${relay.targetHost}:${String(relay.targetPort)} (demo backend)`,
        );
    } catch (error) {
      // The port may already be served (Docker Desktop's host networking reaching the host): the
      // connectivity check tells the student either way.
      log.child('relay').warn(error instanceof Error ? error.message : 'could not start');
    }
  }

  log.info('app started', {
    version: app.getVersion(),
    build: productionRules() ? 'release' : 'development',
    platform: process.platform,
    arch: process.arch,
    electron: process.versions.electron,
  });
  // Dumps older than 30 days are removed (design 8.7); best effort, off the startup path.
  void pruneCrashDumps({
    fs: createNodeCrashDumpFs(app.getPath('crashDumps')),
    now: () => Date.now(),
  }).then((removed) => {
    if (removed > 0) log.child('crash').info('old crash dumps removed', { removed });
  });

  session.defaultSession.setPermissionRequestHandler((_webContents, _permission, callback) => {
    callback(false);
  });
  const gate = createRequirementsGate();
  const deadlineEnabled = await deadlineUploadEnabled();
  sessionController = registerSessionIpc(config, gate, deadlineEnabled);
  // The events the app produces about the environment (ENV_REPORTED, ENV_DEGRADED, IDE_RESTARTED).
  // Telemetry's transport is another owner's (desktop PR #9): until it attaches, events wait in this
  // queue and are written to the log (an allow-list of fields, never a secret). The setup and the
  // runtime supervisor share it.
  const eventsLog = log.child('events');
  const events = createDesktopAppEventSink({
    info: (line) => {
      eventsLog.info(line);
    },
    warn: (line) => {
      eventsLog.warn(line);
    },
  });
  appEventSink = events;
  let deadlineSubmission: ReturnType<typeof createDeadlineSubmission> | undefined;
  const deadline = {
    view: (): DeadlineSubmissionView =>
      deadlineSubmission?.view() ?? { phase: 'idle', locked: false },
    locked: () => deadlineSubmission?.locked() === true,
    working: () => {
      const phase = deadlineSubmission?.view().phase;
      return (
        phase === 'sealing' ||
        phase === 'uploading' ||
        phase === 'waiting' ||
        (phase === 'armed' && deadlineSubmission?.locked() === true)
      );
    },
    recovering: () => allowsDeadlineWorkspaceRecovery(deadlineSubmission?.view()),
  };
  const {
    controller,
    cleaner,
    engine,
    executor,
    readiness,
    previewGateway,
    imageSources,
    telemetryAgent,
    flushTelemetry,
    pushAttempt,
    pushDeadlineAttempt,
    commitWorkingTree,
    quiesceDeadlineWriters,
    publishDeadlineSubmit,
    cutOffSubmittedSession,
    guestVm,
    tutorial,
  } = registerIdeIpc(config, sessionController, events, deadline);
  ideController = controller;
  tutorialWiring = tutorial;
  flushTelemetryOfSession = flushTelemetry;
  const pairedSessionController = sessionController;
  let periodicContext:
    | {
        readonly sessionId: string;
        readonly attemptId: string;
        readonly branch: string;
        readonly active: boolean;
      }
    | undefined;
  let manualInFlight: { sessionId?: string; result: Promise<SubmitOutcome> } | undefined;
  // The wiring is built first; its resume and stop reach the loop only when called, after it exists.
  const periodicWiring = createPeriodicPushWiring({
    pushAttempt,
    proofSessionEnd,
    verifySession: () => pairedSessionController.verifySession(),
    resume: () => {
      if (!deadline.locked()) periodicPush.refresh();
    },
    stop: () => {
      periodicPush.stop();
    },
    log: log.child('git'),
  });
  const periodicPush = createPeriodicPush({
    intervalMs: DEFAULT_PERIODIC_PUSH_INTERVAL_MS,
    schedule: scheduleTimeout,
    context: () => (deadline.locked() ? undefined : periodicContext),
    push: (context) => periodicWiring.push(context),
    onOutcome: (outcome) => {
      log.child('git').info(`periodic push outcome: ${outcome}`);
    },
    onSessionEnded: (context) => {
      if (!deadline.locked()) periodicWiring.onSessionEnded(context);
    },
  });
  stopPeriodicPush = function stopPeriodicPushCoordinator() {
    periodicPush.stop();
  };
  if (pushDeadlineAttempt !== undefined) {
    const editorSeal = createDeadlineEditorSeal({
      agent: telemetryAgent,
      locale: () => localeState.get(),
    });
    deadlineSubmission = createDeadlineSubmission({
      session: pairedSessionController,
      api: createHttpDeadlineUploadApi({ baseUrl: config.apiGatewayUrl }),
      lifecycle: createHttpSessionLifecycle({ baseUrl: config.apiGatewayUrl }),
      schedule: scheduleTimeout,
      prepare: createPrepareDeadlineWorkspace({
        stopPeriodic: (sessionId) => {
          periodicWiring.submitStarted(sessionId);
        },
        stopWriters: quiesceDeadlineWriters,
        sealEditor: (sessionId) => editorSeal.seal(sessionId),
        pairedSession: () => pairedSessionController.pairedSession(),
      }),
      async sealCommit(sessionId) {
        const result = await commitWorkingTree(sessionId, true);
        return result.kind === 'failed' ? undefined : result.commitSha;
      },
      push: (job, branch, uploadId, sha, boundMs) =>
        pushDeadlineAttempt(job.sessionId, branch, uploadId, sha, () =>
          job.signal.aborted ? 0 : boundMs - pairedSessionController.serverNowMs(),
        ),
      finishSubmission(sessionId, editorSaved) {
        periodicWiring.submitFinished(sessionId, true);
        stopPeriodicContext();
        void submittedSessions()
          .mark(sessionId)
          .catch(() => {
            log.child('session').warn('the submitted session could not be remembered');
          });
        // A fallback receipt must not destroy an editor that still has unacknowledged buffers.
        if (editorSaved) {
          void cutOffSubmittedSession(sessionId).catch(() => {
            log.child('ide').warn('the IDE did not stop after the deadline receipt');
          });
        }
      },
      onChange(view) {
        if (view.locked) periodicPush.stop();
        bus.broadcast(IPC_CHANNELS.deadlineSubmitStateChanged, view);
        publishDeadlineSubmit();
      },
    });
  }
  bus.handle(IPC_CHANNELS.deadlineSubmitState, () => deadline.view());
  app.once('before-quit', () => deadlineSubmission?.dispose());
  // Keep the configurable seam typed and visible; release policy must confirm this value.
  log.child('git').info(`periodic push interval: ${String(DEFAULT_PERIODIC_PUSH_INTERVAL_MS)}ms`);
  // Submit (CON-208, DSK-013): no renderer arguments cross the boundary. The main process flushes
  // signed telemetry, pushes the stored attempt branch through the app-owned Git proxy, then freezes.
  const submit = createSubmit({
    api: createHttpSubmitApi({ baseUrl: config.apiGatewayUrl }),
    tokens: pairedSessionController.tokens,
    attemptId: async () => (await pairedSessionController.pairedSession())?.attemptId,
    sessionId: async () => (await pairedSessionController.pairedSession())?.sessionId,
    flushTelemetry,
    branch: async () => (await pairedSessionController.pairedSession())?.repo.branch,
    commitWorkingTree,
    pushAttempt: async (sessionId, branch) =>
      (await pushAttempt(sessionId, branch, 'SUBMIT')) !== 'unconfirmed',
    proof: (sessionId) => pairedSessionController.signSubmit(sessionId),
    observeServerTime: (serverDateMs) => {
      pairedSessionController.observeServerTime(serverDateMs);
    },
  });
  // Marks the session only when the submit closed the attempt (same condition as the cut-off below).
  const rememberSubmission = createRememberSubmission({
    store: submittedSessions,
    pairedSession: () => pairedSessionController.pairedSession(),
    onFailure: () => {
      log.child('session').warn('the submitted session could not be remembered');
    },
  });
  const tooLateToSubmit = (): SubmitOutcome => ({
    kind: 'failed',
    reason: 'session-ended',
    message: m('submit.tu-sesion-termino-asi-que'),
  });
  bus.handle(IPC_CHANNELS.sessionSubmit, async () => {
    if (deadline.locked()) return tooLateToSubmit();
    const current = pairedSessionController.view();
    const sessionId = current.kind === 'active' ? current.sessionId : undefined;
    if (manualInFlight !== undefined && manualInFlight.sessionId === sessionId)
      return manualInFlight.result;
    const result = periodicWiring.runSubmit(
      () => Promise.resolve(sessionId),
      async () => {
        if (deadline.locked()) return tooLateToSubmit();
        const outcome = await submit.run();
        if (outcome.kind === 'submitted') {
          await rememberSubmission(outcome.submission);
          periodicContext = undefined;
          stopPeriodicContext();
          if (closesAttempt(outcome.submission)) {
            if (sessionId !== undefined) {
              deadlineSubmission?.noteReceipt(sessionId, outcome.submission);
            }
            await cutOffSubmittedSession(sessionId).catch(() => undefined);
          }
        }
        return outcome;
      },
      (outcome) => outcome.kind === 'submitted',
    );
    const run = { ...(sessionId === undefined ? {} : { sessionId }), result };
    manualInFlight = run;
    try {
      return await result;
    } finally {
      if (manualInFlight === run) manualInFlight = undefined;
    }
  });
  bus.handle(IPC_CHANNELS.workbenchPush, async () => {
    const session = await pairedSessionController.pairedSession();
    if (deadline.locked() || !session || !session.sessionId || !session.repo.branch) {
      return false;
    }
    const outcome = await pushAttempt(session.sessionId, session.repo.branch);
    return outcome !== 'unconfirmed';
  });
  // SQL exercise (answer kept in Git): the screen only ever talks to this controller. The attempt is the one of
  // the paired session, the token is the assessment token of the session and Git stays in the main process.
  const sqlSubmit = createSubmit({
    api: createHttpSubmitApi({ baseUrl: config.apiGatewayUrl, timeoutMs: SQL_REQUEST_TIMEOUT_MS }),
    tokens: pairedSessionController.tokens,
    attemptId: async () => (await pairedSessionController.pairedSession())?.attemptId,
    sessionId: async () => (await pairedSessionController.pairedSession())?.sessionId,
    flushTelemetry,
    branch: async () => (await pairedSessionController.pairedSession())?.repo.branch,
    commitWorkingTree,
    pushAttempt: async (sessionId, branch) =>
      (await pushAttempt(sessionId, branch, 'SUBMIT')) !== 'unconfirmed',
    proof: (sessionId) => pairedSessionController.signSubmit(sessionId),
    observeServerTime: (serverDateMs) => {
      pairedSessionController.observeServerTime(serverDateMs);
    },
  });
  let sqlWorkspace:
    { readonly sessionId: string; readonly workspace: SqlAnswerWorkspace } | undefined;
  // Fallback of a development build: build the image from a Sandbox checkout (TPI_SQL_IMAGE_CONTEXT).
  // A packaged build without a delivered runner image has no source and says so. Nothing here is published.
  const sqlFallbackSource = sqlFallbackSourceOf(
    app.isPackaged,
    process.env['TPI_SQL_IMAGE_CONTEXT'],
  );
  const sqlImageLog = log.child('sql-image');
  // The VM build has no Docker CLI on the host: nothing to clean, and the SQL channels answer an error.
  const sqlUnavailableInVm = bakedExecutionRuntime() === 'vm';
  if (!sqlUnavailableInVm) {
    void createSqlLocalRunner({ image: SQL_LOCAL_IMAGE_DEV, docker: runDocker })
      .cleanOrphans()
      .catch(() => 0);
  }
  interface SqlRuntime {
    readonly key: string;
    readonly local: ReturnType<typeof createSqlLocalRunner>;
    readonly environment: ReturnType<typeof createSqlEnvironment>;
    readonly exercise: ReturnType<typeof createSqlExerciseController>;
  }
  let sqlRuntime: SqlRuntime | undefined;
  let sqlRuntimeBuilding: Promise<SqlRuntime> | undefined;

  /** The image source of the paired session: the delivered runner image wins over the build fallback. */
  async function sqlSourceForPairing(): Promise<{
    readonly source: SqlImageSource;
    readonly fromSession: boolean;
  }> {
    const paired = await pairedSessionController.pairedSession();
    const target = exerciseTargetOf(paired);
    const delivered =
      target.kind === 'sql' ? sqlImageSourceOfStack(sqlStackOf(paired?.stackWire)) : undefined;
    return delivered === undefined
      ? { source: sqlFallbackSource, fromSession: false }
      : { source: delivered, fromSession: true };
  }

  /**
   * El runtime SQL depende de la sesión: un intento SQL puede traer la imagen del runner en su stack. Se
   * recrea al cambiar de fuente; los handlers IPC siempre leen el runtime vigente.
   */
  async function currentSqlRuntime(): Promise<SqlRuntime> {
    const { source, fromSession } = await sqlSourceForPairing();
    // Una sola referencia para el pull/build y para la inspección.
    const image = sqlImageReference(source, SQL_LOCAL_IMAGE_DEV);
    const key = `${source.kind}:${image}`;
    if (sqlRuntime?.key === key) return sqlRuntime;
    if (sqlRuntimeBuilding !== undefined) return sqlRuntimeBuilding;
    sqlRuntimeBuilding = (async () => {
      const previous = sqlRuntime;
      sqlRuntime = undefined;
      if (previous !== undefined) await previous.local.cancel().catch(() => undefined);
      sqlImageLog.info('SQL image source selected', {
        kind: source.kind,
        image,
        fromSession,
        ...(source.kind === 'local-build' ? { contextDir: source.contextDir } : {}),
        ...(source.kind === 'not-published' ? { detail: source.detail } : {}),
        isPackaged: app.isPackaged,
      });
      const local = createSqlLocalRunner({
        image,
        docker: runDocker,
        onCheck: ({ image: checked, outcome, stderr }) => {
          if (outcome === undefined) {
            sqlImageLog.info('SQL image inspect: ready', { image: checked });
            return;
          }
          const detail =
            outcome.kind === 'unavailable' && outcome.detail !== undefined
              ? outcome.detail
              : stderr.trim().slice(-300);
          sqlImageLog.warn('SQL image inspect: unavailable', {
            image: checked,
            reason: outcome.kind === 'unavailable' ? outcome.reason : outcome.kind,
            ...(detail === '' ? {} : { detail }),
          });
        },
      });
      void local.cleanOrphans().catch(() => 0);
      const environment = createSqlEnvironment({
        image,
        source,
        runner: local,
        stream: streamDocker,
        docker: runDocker,
      });
      const exercise = createSqlExerciseController({
        local,
        target: async () => exerciseTargetOf(await pairedSessionController.pairedSession()),
        http: createSqlAssessmentHttp({
          baseUrl: config.apiGatewayUrl,
          sessionToken: () => pairedSessionController.sessionToken(),
        }),
        workspace: async () => {
          const paired = await pairedSessionController.pairedSession();
          const target = exerciseTargetOf(paired);
          if (paired === undefined || target.kind !== 'sql') return undefined;
          if (sqlWorkspace?.sessionId === paired.sessionId) return sqlWorkspace.workspace;
          const run = telemetryAgent.workspaceRunner(paired.sessionId);
          if (run === undefined) return undefined;
          // Safety net applied when the workspace of the attempt is prepared for the first time: the
          // local excludes protect even the student's own `git add` between syncs. Best effort.
          await ensureGeneratedOutputExcluded(run, WORKSPACE_PATH);
          const workspace = createSqlAnswerWorkspace({
            run,
            answerPath: target.answerPath,
            branch: paired.repo.branch,
            // The screen falls back to the starter of the exercise when the file does not exist yet.
            starter: '',
            commit: () => commitWorkingTree(paired.sessionId),
            push: () => pushAttempt(paired.sessionId, paired.repo.branch, 'SUBMIT'),
          });
          sqlWorkspace = { sessionId: paired.sessionId, workspace };
          return workspace;
        },
        submit: () =>
          periodicWiring.runSubmit(
            async () => (await pairedSessionController.pairedSession())?.sessionId,
            async () => {
              const outcome = await sqlSubmit.run();
              if (outcome.kind !== 'submitted') return undefined;
              await rememberSubmission(outcome.submission);
              // The SQL screen lives in its own view: tell the main window, or it keeps offering to
              // resume an attempt that was delivered.
              bus.broadcast(IPC_CHANNELS.sessionSubmitted, outcome);
              periodicContext = undefined;
              stopPeriodicContext();
              if (closesAttempt(outcome.submission)) {
                await cutOffSubmittedSession().catch(() => undefined);
              }
              return {
                submittedSha: outcome.submission.submittedSha,
                alreadyFrozen: outcome.submission.alreadyFrozen,
              };
            },
            (receipt) => receipt !== undefined,
          ),
      });
      const runtime = { key, local, environment, exercise };
      sqlRuntime = runtime;
      return runtime;
    })().finally(() => {
      sqlRuntimeBuilding = undefined;
    });
    return sqlRuntimeBuilding;
  }
  // La vista SQL vive en la ventana del editor (otro WebContentsView), no en la ventana principal.
  // Estos canales se registran sin el guard de emisor; el controlador revalida el target por sesión y
  // ninguna otra view del editor tiene preload con ipcRenderer. El transporte web ignora el flag.
  const sqlHandle = (channel: string, fn: (...args: unknown[]) => unknown): void => {
    bus.handle(
      channel,
      sqlUnavailableInVm
        ? () => Promise.reject(new Error('SQL exercises are not available in this app.'))
        : fn,
      { trusted: false },
    );
  };
  sqlHandle(IPC_CHANNELS.sqlTarget, async () => {
    const target = exerciseTargetOf(await pairedSessionController.pairedSession());
    log.child('sql-mode').info('target asked by an SQL view', { target: target.kind });
    if (target.kind === 'sql') return { kind: 'sql', answerPath: target.answerPath };
    return { kind: target.kind };
  });
  sqlHandle(IPC_CHANNELS.sqlView, async () => {
    // La vista SQL del editor pide la consigna al montar.
    log.child('sql-mode').info('SQL view requested by the editor window');
    return (await currentSqlRuntime()).exercise.view();
  });
  sqlHandle(IPC_CHANNELS.sqlRun, async (sql: unknown) =>
    (await currentSqlRuntime()).exercise.run(sql),
  );
  sqlHandle(IPC_CHANNELS.sqlVerify, async (sql: unknown) =>
    (await currentSqlRuntime()).exercise.verify(sql),
  );
  sqlHandle(IPC_CHANNELS.sqlCancel, async () => (await currentSqlRuntime()).exercise.cancel());
  sqlHandle(IPC_CHANNELS.sqlOpen, async () => (await currentSqlRuntime()).exercise.open());
  sqlHandle(IPC_CHANNELS.sqlEdit, async (text: unknown) =>
    (await currentSqlRuntime()).exercise.edit(text),
  );
  sqlHandle(IPC_CHANNELS.sqlSave, async () => (await currentSqlRuntime()).exercise.save());
  sqlHandle(IPC_CHANNELS.sqlSubmit, async () => (await currentSqlRuntime()).exercise.submit());
  sqlHandle(IPC_CHANNELS.sqlResolveConflict, async (choice: unknown) =>
    (await currentSqlRuntime()).exercise.resolveConflict(choice),
  );
  sqlHandle(IPC_CHANNELS.sqlUnsaved, async () =>
    (await currentSqlRuntime()).exercise.hasUnsavedChanges(),
  );
  sqlHandle(IPC_CHANNELS.sqlEnvStatus, async () =>
    (await currentSqlRuntime()).environment.status(),
  );
  sqlHandle(IPC_CHANNELS.sqlEnvPrepare, async () =>
    (await currentSqlRuntime()).environment.prepare(),
  );
  sqlHandle(IPC_CHANNELS.sqlEnvCancel, async () =>
    (await currentSqlRuntime()).environment.cancel(),
  );
  // Crash recovery (DSK-012): remove what a previous run left behind. It starts before the stored
  // session is restored and the setup waits for it (design 2.3), so setup never races the cleanup of
  // the same session's leftovers. It never rejects: a daemon that is down is logged and skipped.
  const startupRecovery = createStartupRecoveryCoordinator({
    cleaner,
    schedule: scheduleTimeout,
    log: (message) => {
      log.child('recovery').warn(message);
    },
  });
  startupRecoveryRef = startupRecovery;
  const daemonWatcher = createDaemonReturnWatcher({
    ping: () => engine.ping(),
    recovery: startupRecovery,
    schedule: scheduleTimeout,
    log: (message) => {
      log.child('recovery').info(message);
    },
  });
  void startupRecovery.start().then(() => {
    // Docker was down at start: wait for it and repeat the scan before anything is prepared (DSK-012).
    daemonWatcher.start();
    // Once, after the general recovery: the tutorial's own leftovers (its ids only, never a session's).
    void tutorial.recover();
  });
  // Sleep and wake (DSK-015, DSK-024): probes pause while the machine sleeps and restart after a
  // grace period; the session is re-checked after the wake (an expired token, a changed clock).
  // In a container there is usually no logind or D-Bus: the guard keeps that from throwing and the
  // supervisor simply runs without sleep and wake hints.
  const sessionForPower = sessionController;
  const powerLog = log.child('power');
  createPowerHandling({
    source: guardPowerSource(
      () => powerMonitor,
      (message) => {
        powerLog.info(message);
      },
    ),
    controller,
    daemonWatcher,
    resyncSession: async () => {
      if (isSessionAuthenticated(sessionForPower.view())) await sessionForPower.verifySession();
      deadlineSubmission?.reevaluate();
    },
    schedule: scheduleTimeout,
    log: (message) => {
      powerLog.info(message);
    },
  });
  registerChecksIpc(
    config,
    gate,
    createRecoveryChecksRecorded({
      recovery: startupRecovery,
      checksPassed: () => gate.isPassed(),
      setup: () => setupOrchestrator,
    }),
  );
  setupOrchestrator = registerSetupIpc(
    config,
    gate,
    controller,
    sessionController,
    startupRecovery,
    {
      engine,
      imageSources,
      runtime: bakedExecutionRuntime(),
      ...(guestVm === undefined ? {} : { guestVm }),
      tutorialIdle: () => tutorial.whenReadyForSession(),
    },
    events,
    deadlineSubmission === undefined
      ? undefined
      : {
          onLifecycleStatus: deadlineSubmission.observe.bind(deadlineSubmission),
          isDeadlineLocked: deadline.locked,
          working: deadline.working,
        },
  );
  authoringController = registerAuthoringIpc(config);
  reviewController = registerReviewIpc(config, {
    engine,
    executor,
    ...(readiness === undefined ? {} : { readiness }),
    previewGateway,
    initImageSource: imageSources.ide,
    runtime: bakedExecutionRuntime(),
  });
  registerDiagnostics(gate);
  registerDataRemoval(engine, sessionController);
  let lastActiveSessionId: string | undefined;
  const periodicContextLifecycle = createPeriodicContextLifecycle(
    periodicPush,
    (context) => {
      periodicContext = context;
    },
    () => pairedSessionController.pairedSession(),
  );
  stopPeriodicContext = periodicContextLifecycle.stop;
  // A tutorial run ends as soon as a real session exists: its controller checks the session itself.
  sessionController.onChange(() => {
    void tutorial.onSessionChanged();
  });
  let previousViewKind: string | undefined;
  sessionController.onChange((view) => {
    const previousKind = previousViewKind;
    previousViewKind = view.kind;
    deadlineSubmission?.sessionChanged(view.kind === 'active' ? view.sessionId : undefined);
    if (view.kind === 'active') {
      lastActiveSessionId = view.sessionId;
      periodicContextLifecycle.onActive(view);
      return;
    }
    periodicContextLifecycle.onInactive();
    if (view.kind === 'lost' || view.kind === 'unpaired') {
      const endedSessionId = view.kind === 'lost' ? view.sessionId : lastActiveSessionId;
      lastActiveSessionId = undefined;
      void (async () => {
        if (setupOrchestrator === null) return;
        if (endedSessionId !== undefined) {
          await clearEndedSessionTelemetry(setupOrchestrator, telemetryAgent, endedSessionId);
        }
        // A logout also wipes the stored setup state (a lost session keeps it to be resumed), and so
        // does a lost session discarded straight to unpaired at launch (no `active` in between).
        if (view.kind === 'unpaired' && shouldWipeSetupState({ endedSessionId, previousKind })) {
          await wipeSetupStateAfterLogout(
            setupOrchestrator,
            createFileSetupStateStore(join(app.getPath('userData'), 'setup-state.json')),
          );
        }
      })();
    }
  });
  if (webConfig === undefined) {
    installApplicationMenu(Menu, process.platform === 'darwin');
    mainWindow = createWindow();
  } else if (webBus !== undefined && browserEditor !== undefined) {
    try {
      webUi = await startWebUi({
        config: webConfig,
        bus: webBus,
        createServer: createWebServer,
        rendererRoot: join(__dirname, '../renderer'),
        allowedChannels: new Set<string>(Object.values(IPC_CHANNELS)),
        // The professor's files travel as base64 in the JSON body: only those two channels may be big.
        bodyLimits: {
          [IPC_CHANNELS.authoringPickStarter]: uploadBodyLimit(AUTHORING_LIMITS.maxStarterBytes),
          [IPC_CHANNELS.authoringPickZip]: uploadBodyLimit(ARCHIVE_LIMITS.maxArchiveBytes),
        },
        ideLogin: () => browserEditor.prepareLogin(),
        // The token is shown here and nowhere else: straight to stdout, never through the logger.
        writeLine: (line) => {
          process.stdout.write(`${line}\n`);
        },
        onError: (message) => {
          log.child('web').warn(message);
        },
      });
    } catch (startError) {
      // The error goes to the redacted log (never the token), so "see the log" below is true.
      log.child('web').error('the web UI could not start', describeError(startError));
      // The quit coordinator does not exist yet: release what was started the way its shutdown does.
      process.stderr.write('The web UI could not start. See the log for details.\n');
      try {
        await setupOrchestrator.cancel('app-quit');
        await ideController.shutdown();
      } catch (error) {
        log.child('ide').warn('shutdown failed', describeError(error));
      }
      logging.file.flushSync();
      app.exit(1);
      return;
    }
  }
  const focusTracker = createFocusTracker();
  const updateAppFocus = (): void => {
    // The aggregate of the app's own windows is read at event time: a step between own windows is
    // not a loss, and every real transition is reported with no threshold or timer.
    const capture = focusTracker.transition(BrowserWindow.getFocusedWindow() !== null);
    if (capture === undefined) return;
    void telemetryAgent.captureCurrentInput(capture).catch(() => {
      log.child('telemetry').warn('app-focus evidence could not be durably captured');
    });
  };
  app.on('browser-window-focus', updateAppFocus);
  app.on('browser-window-blur', updateAppFocus);
  // Reattach to a stored session (DSK-012). A link that arrives meanwhile (including the one that
  // launched the app) is held by the controller until the restore has finished.
  // The saved session is read back here: the tutorial waits for that before it may open (register-tutorial).
  void sessionController.start().finally(() => {
    tutorial.markSessionRestored();
  });
  if (pendingLaunchUri !== undefined) {
    const uri = pendingLaunchUri;
    pendingLaunchUri = undefined;
    dispatchLaunch(uri, sessionController, authoringController, reviewController);
  }
  // The editor is a second window: without this, closing the shell would leave it (and the app) alive.
  mainWindow?.on('closed', () => {
    mainWindow = null;
    app.quit();
  });
}

if (app.requestSingleInstanceLock()) {
  // Crash dumps stay on this computer: `uploadToServer: false` and no URL (DSK-025).
  if (!startLocalCrashReporter(crashReporter)) {
    log.child('crash').warn('the local crash reporter could not be started');
  }
  watchProcessHealth();
  // Windows and Linux deliver the link in the command line of a second instance.
  app.on('second-instance', (_event, argv) => {
    const uri = findLaunchUri(argv, launchScheme);
    if (uri === undefined) {
      focusMainWindow();
    } else {
      handleLaunchUri(uri);
    }
  });
  // macOS delivers it as an event, possibly before the app is ready.
  app.on('open-url', (event, url) => {
    event.preventDefault();
    handleLaunchUri(url);
  });
  // A container has no desktop to register a link handler with: the code arrives as
  // TPI_PAIRING_CODE instead (see `takeLaunchUriFromEnv`).
  if (registersProtocolHandler(flavourResult)) {
    const registered = registerProtocolClient(app, {
      isPackaged: app.isPackaged,
      execPath: process.execPath,
      appPath: app.getAppPath(),
      // Development: a custom --user-data-dir must reach the instance the OS starts for a link.
      extraArgs: devSwitches(),
      scheme: launchScheme,
    });
    if (!registered) {
      log.child('protocol').warn(`the ${launchScheme}:// handler could not be registered`);
    }
  }

  // A start that throws must not leave a windowless process holding the single-instance lock (review
  // F3): it is logged, shown with a short code, the lock is released and the app exits 1.
  void app.whenReady().then(() =>
    runGuardedStart(
      async () => {
        await start();
        if (webConfig === undefined) {
          app.on('activate', () => {
            if (BrowserWindow.getAllWindows().length === 0) {
              mainWindow = createWindow();
            }
          });
        }
      },
      {
        log: log.child('startup'),
        showError: showStartupError,
        releaseLock: () => {
          app.releaseSingleInstanceLock();
        },
        exit: (code) => {
          logging.file.flushSync();
          app.exit(code);
        },
        describeError,
      },
    ),
  );

  // Closing the app removes the session's containers and networks; the workspace volume stays.
  // (Running in the tray is a later unit.) Every quit request is held until that cleanup ends:
  // closing the last window asks to quit a second time, and that one must not cut it short.
  const quit = createQuitCoordinator({
    hasWork: () => ideController !== null,
    shutdown: async () => {
      // The teacher is told WHY the evidence stops, before the release removes anything (bounded,
      // review F11). The event stays local (queue and log): its type is not in CON-111 yet.
      await announceQuit(
        quitDuring({
          sessionActive:
            sessionController === null ? false : isSessionActive(sessionController.view()),
          setupRunning: setupOrchestrator?.view().state === 'running',
        }),
        {
          sink: appEventSink,
          now: () => Date.now(),
          schedule: scheduleTimeout,
          onError: (error) => {
            log.child('events').warn('the quit event was not recorded', describeError(error));
          },
        },
      );
      // A setup in flight is cancelled first (recorded as `app-quit`), then everything is removed.
      await setupOrchestrator?.cancel('app-quit');
      // A review is not a student session, but its containers and workspace must not outlive the app.
      await reviewController?.close().catch(() => undefined);
      // The tutorial's IDE and its resources go too; it never shares containers with the session.
      // A failure here must not skip the session's own release below.
      try {
        await tutorialWiring?.shutdown();
      } catch (error) {
        log.child('tutorial').warn('shutdown failed', describeError(error));
      }
      await ideController?.shutdown();
    },
    quit: () => {
      app.quit();
    },
    // A wedged release (a hung daemon) must not leave an app that cannot be closed: after the
    // deadline the app exits and the next start's leftover scan removes whatever was left.
    exit: () => {
      logging.file.flushSync();
      app.exit(0);
    },
    onError: (error) => {
      log.child('ide').warn('shutdown failed', describeError(error));
    },
  });
  app.on('before-quit', (event) => {
    quit.beforeQuit(event);
  });
  // Whatever the log still buffers is written before the process ends.
  let webUiClosed = false;
  app.on('will-quit', (event) => {
    // Web mode: hold the exit until the open event streams and the listener are closed (`close`
    // never rejects), then quit again. The Electron window has no `webUi` and takes the plain path.
    if (webUi !== undefined && !webUiClosed) {
      webUiClosed = true;
      event.preventDefault();
      void webUi.close().then(() => {
        app.quit();
      });
      return;
    }
    stopPeriodicContext();
    logging.file.flushSync();
  });
  if (webConfig !== undefined) {
    // A container stop sends SIGTERM: go through the same quit path so the IDE shutdown runs.
    for (const signal of ['SIGTERM', 'SIGINT'] as const) {
      process.on(signal, () => {
        app.quit();
      });
    }
  }

  app.on('window-all-closed', () => {
    // Web mode has no windows: the process lives until a signal or the quit flows end it.
    if (webConfig === undefined && process.platform !== 'darwin') {
      app.quit();
    }
  });
} else {
  app.quit();
}
