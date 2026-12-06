import { randomBytes } from 'node:crypto';
import { join } from 'node:path';
import { performance } from 'node:perf_hooks';
import type { AgentSnapshotStore, AgentToHostFrame } from '@tpi/agent';
import type { RunEvent, Stack } from '@tpi/contracts';
import {
  createSessionResourceCleaner,
  deriveIdeEgressPolicy,
  ideEgressWarning,
  type ContainerEnginePort,
  type DeviceProofBridge,
  type EgressGatewayPort,
  type EgressPolicy,
  type IdeEgressPort,
  PortError,
  type ReadinessProbePort,
  type ServiceSupervisorDeps,
  type RunSummary,
  type SessionResourceCleaner,
  type SessionTokenAccessor,
  type ToolchainExecutorPort,
  type WorkingTreeCommitOutcome,
} from '@tpi/core';
import { createDevIdeImageSource } from './adapters/dev-ide-image';
import {
  createDockerApiGateway,
  createDockerEditorGateway,
  createDockerPreviewGateway,
} from './adapters/docker-editor-gateway';
import { createDockerEgressGateway } from './adapters/docker-egress-gateway';
import { createDockerEngine } from './adapters/docker-engine';
import { createDockerIdeEgress } from './adapters/docker-ide-egress';
import { createDockerIdeProvider, type IdeImageSource } from './adapters/docker-ide-provider';
import { createDockerServiceSupervisor } from './adapters/docker-service-supervisor';
import { createDockerToolchainExecutor } from './adapters/docker-toolchain-executor';
import { createLoopbackReadinessProbe } from './adapters/loopback-readiness-probe';
import { createEnvironmentReportedEvent } from './adapters/environment-reporter';
import { AssessmentTelemetryTransport } from './adapters/assessment-telemetry-transport';
import { runCommand } from './adapters/exec';
import { probeHttp } from './adapters/http-probe';
import type { LoopbackForwarder } from './adapters/loopback-forwarder';
import { findFreeLoopbackPort } from './adapters/loopback-port';
import {
  withLoopbackRelay,
  type AppNetworkJoin,
  type RelayTarget,
} from './adapters/relayed-editor-gateway';
import {
  createTelemetryAgentHost,
  type TelemetryAgentCredentials,
  type TelemetryAgentHost,
} from './adapters/telemetry-agent-host';
import { loadExampleStack } from './example-stack';
import { createRunnerAwareIdeProvider, type RunnerAwareIdeProvider } from './runner-session';
import type { AssistantBridgeHandler } from './ai-assistant-controller';
import type { AssistantChatsBridgeHandler } from './assistant-chats-controller';
import type { RobotSkinsBridgeHandler } from './robot-skins-controller';
import type { TutorBridgeHandler } from './tutor-controller';

/**
 * Longest wait for the libraries before the editor opens (the toolchains are fetched in parallel, each with this limit). Past it the
 * session starts anyway and the libraries arrive with the student's first `mvn`.
 */
const DEPENDENCY_PREFETCH_TIMEOUT_MS = 180_000;

export interface IdeRuntimeOptions {
  readonly tutor?: TutorBridgeHandler;
  readonly assistant?: AssistantBridgeHandler;
  /** The saved assistant chats (`chats` frames of the bridge). */
  readonly chats?: AssistantChatsBridgeHandler;
  /** The robot skins (`robot-skins` frames of the bridge). */
  readonly robotSkins?: RobotSkinsBridgeHandler;
  /** The display language the IDE starts in (`es`, `en` or `pt-br`), read when a container is created. */
  readonly ideLanguage?: () => string;
  /** Whether the attempt is the guided IDE tutorial, read when a container is created (see `ide-tutorial.ts`). */
  readonly ideTutorial?: () => boolean | Promise<boolean>;
  /** Where the IDE image comes from. */
  readonly image: IdeImageSource;
  /** Session-scoped proof and bearer custody for the long-lived IDE Git relay. */
  readonly gitControl?: () =>
    | {
        readonly origin: string;
        readonly proof: DeviceProofBridge;
        readonly credentials: SessionTokenAccessor;
      }
    | undefined;
  /** The session `stack`. Defaults to the built-in example (one Maven toolchain). */
  readonly stack?: Stack;
  /**
   * Development only (`TPI_DEV_LOCAL_STACK_LAYER`): use the signed stack layer built in this checkout
   * when the gateway serves none. Ignored by a packaged app.
   */
  readonly devLocalStackLayer?: boolean;
  /**
   * Where the egress proxy image comes from. Defaults to the locally built `tpi-egress-proxy:dev`
   * (built from `images/egress-proxy` when missing: development only).
   */
  readonly egressImage?: IdeImageSource;
  /**
   * Where the editor gateway image comes from. Defaults to the locally built
   * `tpi-editor-gateway:dev` (built from `images/editor-gateway` when missing: development only).
   */
  readonly editorGatewayImage?: IdeImageSource;
  /**
   * `API_GATEWAY_URL` of the typed config: the host and port of the backend are the ONLY thing the
   * IDE may reach (IDE-009). Without it the IDE has no exit at all.
   */
  readonly apiGatewayUrl?: string;
  /**
   * The app (not the stack, not the student) runs unpackaged: a backend on the developer's own
   * machine (`localhost`) is then reachable from the IDE through `host.docker.internal`. A packaged
   * app never sets this.
   */
  readonly developmentEgressException?: boolean;
  /**
   * The app is packaged: a missing image reads as a broken installation to the student, and no
   * developer instruction reaches the screen.
   */
  readonly packaged?: boolean;
  /**
   * The runtime has no backend on purpose (the equipment tutorial): an empty allowlist is expected,
   * so it is not reported as a broken `API_GATEWAY_URL`. Never set for a real session.
   */
  readonly withoutBackend?: boolean;
  /** CON-110 aggregation window of `EGRESS_BLOCKED`. Default 5 s. */
  readonly egressWindowMs?: number;
  /** `RUN_STARTED`/`RUN_FINISHED` (CON-104) and `EGRESS_BLOCKED` (CON-110). */
  readonly onRunEvent?: (event: RunEvent) => void;
  /** Called on every state change of a run, for the run log. */
  readonly onRunUpdate?: (summary: RunSummary) => void;
  readonly onWarning?: (message: string) => void;
  /** Credential/storage access stays in Electron main; only the device signing key reaches the agent. */
  readonly telemetry?: {
    readonly apiGatewayUrl: string;
    readonly contractVersion: string;
    readonly appVersion: string;
    readonly os: string;
    readonly credentials: (sessionId: string) => Promise<TelemetryAgentCredentials | undefined>;
    readonly getSessionToken: () => Promise<string | undefined>;
    readonly snapshots: AgentSnapshotStore;
    readonly onStatus?: (status: Extract<AgentToHostFrame, { t: 'status' }>) => void;
  };
  /**
   * A proxy's denials can no longer be reported (its log follower gave up). Sticky: the app keeps the
   * message next to the IDE status.
   */
  readonly onDegraded?: (message: string) => void;
  /** Preferred host port of the editor (falls back to another free loopback port). */
  readonly preferredPort?: number;
  /**
   * Preview gateway configuration. When provided, a second gateway instance is started for the
   * preview window using the same hardened image and policy, but with its own upstream and relay.
   */
  readonly previewGateway?: {
    /** Where the preview gateway image comes from. Defaults to the editor gateway image. */
    readonly image?: IdeImageSource;
    /** The preview upstream host (e.g., the preview server container name). */
    readonly upstreamHost: string;
    /** The preview upstream port. */
    readonly upstreamPort: number;
    /** Preferred host port for the preview gateway (falls back to another free loopback port). */
    readonly preferredPort?: number;
    /**
     * Container mode: relays the preview gateway's published port onto this process's loopback.
     * Uses the same relay function as the editor gateway.
     */
    readonly relay?: (port: number, target?: RelayTarget) => Promise<LoopbackForwarder | undefined>;
    /**
     * Container mode: what lets the app container join the preview gateway's network.
     * Uses the same join config as the editor gateway.
     */
    readonly relayJoin?: Pick<AppNetworkJoin, 'containerId' | 'relayNeeded'>;
  };
  /**
   * Container mode: relays the editor's published port onto this process's loopback when the app
   * does not share the host network (`adapters/relayed-editor-gateway.ts`). Absent elsewhere.
   */
  readonly editorRelay?: (
    port: number,
    target?: RelayTarget,
  ) => Promise<LoopbackForwarder | undefined>;
  /**
   * Container mode: what lets the app container join the gateway's own network, so the relay can
   * target the gateway by name instead of the Docker host (a native Linux engine cannot route a
   * bridge container to a loopback-only published port). Absent: the relay keeps its default target.
   */
  readonly editorRelayJoin?: Pick<AppNetworkJoin, 'containerId' | 'relayNeeded'>;
}

export interface IdeRuntime {
  readonly engine: ContainerEnginePort;
  readonly cleaner: SessionResourceCleaner;
  /** Internal network + allowlist proxy of the toolchains (RUN-015). */
  readonly egress: EgressGatewayPort;
  /**
   * The toolchain executor the Runner of a session uses. Exposed so a main-process caller that runs
   * a composition outside the IDE flow (reviewer mode) uses exactly the same executor.
   */
  readonly executor: ToolchainExecutorPort;
  /** The only exit of the IDE: internal network + allowlist proxy to the backend (IDE-009). */
  readonly ideEgress: IdeEgressPort;
  /** What the IDE may reach: the backend, nothing else. */
  readonly ideEgressPolicy: EgressPolicy;
  /** Set when that allowlist is empty (an unusable `API_GATEWAY_URL`): shown next to the status. */
  readonly ideEgressWarning: string | undefined;
  /** The IDE provider that also hosts the Runner: IDE start brings the bridge up. */
  readonly provider: RunnerAwareIdeProvider;
  /**
   * Checks the readiness a component declares. Present in the container runtime; absent elsewhere,
   * where nothing can be verified and therefore nothing is ever reported ready.
   */
  readonly readiness?: ReadinessProbePort;
  /** The preview gateway for the preview window (HU24-D-T01). */
  readonly previewGateway:
    | ReturnType<typeof createDockerPreviewGateway>
    | ReturnType<typeof withLoopbackRelay>
    | undefined;
  /** Tercer gateway, con rol propio `api`: aislado del editor y de la vista previa. */
  readonly apiGateway:
    ReturnType<typeof createDockerApiGateway> | ReturnType<typeof withLoopbackRelay> | undefined;
  readonly telemetryAgent?: TelemetryAgentHost;
  readonly flushTelemetry: (sessionId: string) => Promise<boolean>;
  readonly pushAttempt: (
    sessionId: string,
    branch: string,
    trigger?: 'SUBMIT' | 'AUTO_PERIODIC',
  ) => Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  /**
   * Pushes the commit sealed for an academic deadline under the server-issued upload claim. Present in
   * the container runtime only: the VM guest has no app-owned arming seam for the claim, so a build that
   * omits it never advertises the deadline capability.
   */
  readonly pushDeadlineAttempt?: (
    sessionId: string,
    branch: string,
    uploadId: string,
    expectedSha: string,
    remainingMs?: () => number,
  ) => Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  readonly commitWorkingTree: (
    sessionId: string,
    captureSha?: boolean,
  ) => Promise<WorkingTreeCommitOutcome>;
}

const sleep = (ms: number): Promise<void> =>
  new Promise((done) => {
    setTimeout(done, ms);
  });

/**
 * Assembles the real adapters: Docker engine, IDE provider, toolchain executor and the Runner
 * bridge, behind one `IdeProviderPort`. Used by the app and by the demo/integration tests, so they
 * exercise exactly the same wiring.
 */
export function createIdeRuntime(options: IdeRuntimeOptions): IdeRuntime {
  const schedule = (callback: () => void, delayMs: number): (() => void) => {
    const timer = setTimeout(callback, delayMs);
    return () => {
      clearTimeout(timer);
    };
  };
  const onRunEvent = options.onRunEvent ?? (() => undefined);
  const deps = { platform: process.platform, run: runCommand };
  const engine = createDockerEngine(deps);
  const cleaner = createSessionResourceCleaner(engine);
  const telemetry = options.telemetry;
  let armSubmitPush: (
    sessionId: string,
    requestId: string,
    trigger: 'SUBMIT' | 'AUTO_PERIODIC' | 'DEADLINE',
    deadlineUploadId?: string,
  ) => void = () => {
    throw new Error('Git submit push is unavailable.');
  };
  const telemetryAgent =
    telemetry === undefined
      ? undefined
      : createTelemetryAgentHost({
          engine,
          snapshots: telemetry.snapshots,
          credentials: telemetry.credentials,
          onSubmitPush: (sessionId, requestId, trigger, deadlineUploadId) => {
            armSubmitPush(sessionId, requestId, trigger, deadlineUploadId);
          },
          environmentReport: async (target) => {
            const { stack, ideImageDigest } = target;
            if (stack === undefined || ideImageDigest === undefined) {
              throw new Error(
                'Environment reporting requires the paired stack and resolved IDE image digest.',
              );
            }
            const docker = await engine.version();
            return createEnvironmentReportedEvent({
              appVersion: telemetry.appVersion,
              os: telemetry.os,
              dockerVersion: docker.engineVersion,
              ideImageDigest,
              stack,
              ...(target.reportedStack === undefined
                ? {}
                : { reportedStack: target.reportedStack }),
            });
          },
          transport: new AssessmentTelemetryTransport({
            apiGatewayUrl: telemetry.apiGatewayUrl,
            contractVersion: telemetry.contractVersion,
            getSessionToken: telemetry.getSessionToken,
          }),
          ...(telemetry.onStatus === undefined ? {} : { onStatus: telemetry.onStatus }),
          ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
        });

  /** Runner and IDE egress events enter the signed chain when the telemetry host is present. */
  const relayRunEvent = (event: RunEvent): void => {
    onRunEvent(event);
    if (telemetryAgent !== undefined) {
      void telemetryAgent.captureCurrent(event).catch(() => {
        options.onWarning?.('The telemetry agent could not durably capture an IDE egress event.');
      });
    }
  };

  const proxyImage =
    options.egressImage ??
    createDevIdeImageSource({
      run: runCommand,
      contextDir: join('images', 'egress-proxy'),
      tag: 'tpi-egress-proxy:dev',
      label: 'egress proxy',
      buildCommand: 'npm run egress:build',
      buildIfMissing: true,
      rebuild: true,
    });
  const proxyDeps = {
    engine,
    image: proxyImage,
    schedule,
    onEvent: relayRunEvent,
    ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
    ...(options.onDegraded === undefined ? {} : { onDegraded: options.onDegraded }),
    ...(options.egressWindowMs === undefined ? {} : { windowMs: options.egressWindowMs }),
  };
  // IDE-009: the IDE has the session internal network and ONE proxy to the backend, nothing else.
  const ideEgress = createDockerIdeEgress(proxyDeps);
  const ideEgressPolicy = deriveIdeEgressPolicy({
    apiGatewayUrl: options.apiGatewayUrl,
    developmentException: options.developmentEgressException === true,
  });
  // An empty allowlist is valid (everything is blocked and reported) but the student must be told.
  const emptyAllowlistWarning =
    options.withoutBackend === true ? undefined : ideEgressWarning(ideEgressPolicy);
  if (emptyAllowlistWarning !== undefined) options.onWarning?.(emptyAllowlistWarning);
  // IDE-016: the editor is published by its own gateway, never by the IDE container.
  const gatewayImage =
    options.editorGatewayImage ??
    createDevIdeImageSource({
      run: runCommand,
      contextDir: join('images', 'editor-gateway'),
      tag: 'tpi-editor-gateway:dev',
      label: 'editor gateway',
      buildCommand: 'npm run editor-gateway:build',
      buildIfMissing: true,
      rebuild: true,
    });
  const publishedEditorGateway = createDockerEditorGateway({
    engine,
    image: gatewayImage,
    findPort: findFreeLoopbackPort,
  });
  // Container mode without host networking (C3): the published port is relayed onto this
  // container's loopback, so the editor URL and the gateway's loopback checks stay as they are.
  const editorRelay = options.editorRelay;
  const editorRelayJoin = options.editorRelayJoin;
  const editorGateway =
    editorRelay === undefined
      ? publishedEditorGateway
      : withLoopbackRelay(publishedEditorGateway, {
          relay: editorRelay,
          ...(editorRelayJoin === undefined
            ? {}
            : {
                join: {
                  ...editorRelayJoin,
                  engine,
                  onWarning: (message: string) => options.onWarning?.(message),
                },
              }),
        });

  // Preview gateway (HU24-C): second gateway instance for preview window, same hardening, own relay.
  const previewGatewayConfig = options.previewGateway;
  let previewGateway:
    | ReturnType<typeof createDockerPreviewGateway>
    | ReturnType<typeof withLoopbackRelay>
    | undefined;
  let previewImage: IdeImageSource | undefined;
  if (previewGatewayConfig) {
    previewImage = previewGatewayConfig.image ?? gatewayImage; // reuse editor gateway image by default
    const publishedPreviewGateway = createDockerPreviewGateway({
      engine,
      image: previewImage,
      findPort: findFreeLoopbackPort,
    });
    const previewRelay = previewGatewayConfig.relay ?? editorRelay;
    const previewRelayJoin = previewGatewayConfig.relayJoin ?? editorRelayJoin;
    previewGateway =
      previewRelay === undefined
        ? publishedPreviewGateway
        : withLoopbackRelay(publishedPreviewGateway, {
            role: 'preview-gateway',
            relay: previewRelay,
            ...(previewRelayJoin === undefined
              ? {}
              : {
                  join: {
                    ...previewRelayJoin,
                    engine,
                    onWarning: (message: string) => options.onWarning?.(message),
                  },
                }),
          });
  }

  // Pestaña API: tercer rol con la misma imagen endurecida y su propio relay. Se crea siempre
  // (es perezoso: `start` sólo se invoca cuando hay un backend HTTP_SERVICE activo), sin variables
  // de entorno nuevas. Al ser una instancia separada, su dispose nunca toca editor ni preview.
  const publishedApiGateway = createDockerApiGateway({
    engine,
    image: gatewayImage,
    findPort: findFreeLoopbackPort,
  });
  const apiGateway:
    ReturnType<typeof createDockerApiGateway> | ReturnType<typeof withLoopbackRelay> =
    editorRelay === undefined
      ? publishedApiGateway
      : withLoopbackRelay(publishedApiGateway, {
          role: 'api-gateway',
          relay: editorRelay,
          ...(editorRelayJoin === undefined
            ? {}
            : {
                join: {
                  ...editorRelayJoin,
                  engine,
                  onWarning: (message: string) => options.onWarning?.(message),
                },
              }),
        });

  const preflightImages: { label: string; source: IdeImageSource }[] = [
    { label: 'editor gateway', source: gatewayImage },
    { label: 'egress proxy', source: proxyImage },
  ];
  if (previewGatewayConfig && previewImage) {
    preflightImages.push({ label: 'preview gateway', source: previewImage });
  }

  const ide = createDockerIdeProvider({
    engine,
    cleaner,
    image: options.image,
    ...(options.gitControl === undefined ? {} : { gitControl: options.gitControl }),
    // Every image the session needs is checked up front. The toolchain proxy uses the same image
    // as the IDE proxy, so one entry covers both; toolchain images are pulled by digest on first use.
    preflightImages,
    ...(options.packaged === undefined ? {} : { packaged: options.packaged }),
    egress: ideEgress,
    egressPolicy: ideEgressPolicy,
    gateway: editorGateway,
    ...(previewGateway !== undefined ? { previewGateway } : {}),
    probe: (url) => probeHttp(url),
    ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
    generateSecret: () => randomBytes(24).toString('base64url'),
    ...(options.ideLanguage === undefined ? {} : { language: options.ideLanguage }),
    ...(options.ideTutorial === undefined ? {} : { ideTutorial: options.ideTutorial }),
    sleep,
    now: () => Date.now(),
    ...(options.preferredPort === undefined ? {} : { preferredPort: options.preferredPort }),
  });
  armSubmitPush = (sessionId, requestId, trigger, deadlineUploadId) => {
    ide.setSubmitPushTrigger(sessionId, requestId, trigger, deadlineUploadId);
  };
  const egress = createDockerEgressGateway(proxyDeps);
  // RUN-010/RUN-006: declared services and their published ports are brought up before a run. The
  // forwarders reuse the platform node image (the egress proxy image carries `forward.mjs`).
  const serviceSupervisor = createDockerServiceSupervisor({
    engine,
    image: proxyImage,
    clock: { monotonicMs: () => performance.now() },
    schedule,
    ...(options.editorRelayJoin === undefined
      ? {}
      : { appNetwork: appForwarderNetwork(engine, options.editorRelayJoin) }),
  });
  const executor = createDockerToolchainExecutor({ engine, egress, services: serviceSupervisor });
  const readiness = createLoopbackReadinessProbe((hostPort) =>
    serviceSupervisor.appEndpointOf?.(hostPort),
  );
  const provider = createRunnerAwareIdeProvider({
    ...(options.tutor === undefined ? {} : { tutor: options.tutor }),
    ...(options.assistant === undefined ? {} : { assistant: options.assistant }),
    ...(options.chats === undefined ? {} : { chats: options.chats }),
    ...(options.robotSkins === undefined ? {} : { robotSkins: options.robotSkins }),
    provider: ide,
    setSubmitPushTrigger: (sessionId, requestId) => {
      ide.setSubmitPushTrigger(sessionId, requestId);
    },
    engine,
    executor,
    readiness,
    egress,
    stack: options.stack ?? loadExampleStack(),
    clock: { monotonicMs: () => performance.now() },
    schedule,
    newRunId: () => `r-${randomBytes(4).toString('hex')}`,
    // Code completion knows the libraries of the stack when the editor opens (dependency-prefetch.ts).
    dependencyPrefetch: { timeoutMs: DEPENDENCY_PREFETCH_TIMEOUT_MS },
    generateSecret: () => randomBytes(32).toString('base64url'),
    ...(telemetryAgent === undefined ? {} : { telemetryAgent }),
    onRunEvent,
    onRunUpdate: options.onRunUpdate ?? (() => undefined),
    ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
  });
  return {
    engine,
    cleaner,
    egress,
    executor,
    ideEgress,
    ideEgressPolicy,
    ideEgressWarning: emptyAllowlistWarning,
    provider,
    readiness,
    previewGateway,
    apiGateway,
    ...(telemetryAgent === undefined ? {} : { telemetryAgent }),
    flushTelemetry: (sessionId) => telemetryAgent?.flush(sessionId) ?? Promise.resolve(false),
    pushAttempt: (sessionId, branch, trigger) =>
      telemetryAgent?.pushAttempt(sessionId, branch, trigger) ?? Promise.resolve('unconfirmed'),
    pushDeadlineAttempt: (sessionId, branch, uploadId, expectedSha, remainingMs) =>
      telemetryAgent?.pushDeadlineAttempt(sessionId, branch, uploadId, expectedSha, remainingMs) ??
      Promise.resolve('unconfirmed'),
    commitWorkingTree: (sessionId, captureSha) =>
      telemetryAgent?.commitWorkingTree(sessionId, captureSha) ??
      Promise.resolve({ kind: 'failed', reason: 'commit-failed' }),
  };
}

/**
 * Container mode: the app joins the session forwarder network while a server run is published, so
 * its readiness probe dials the forwarder by address instead of a host loopback that is not its own.
 */
function appForwarderNetwork(
  engine: ContainerEnginePort,
  join: Pick<AppNetworkJoin, 'containerId' | 'relayNeeded'>,
): NonNullable<ServiceSupervisorDeps['appNetwork']> {
  return {
    join: async (network, sessionId) => {
      if (!(await join.relayNeeded())) return false;
      const containerId = await join.containerId();
      if (containerId === undefined || engine.connectContainerToEditorNetwork === undefined) {
        throw new PortError(
          'configuration',
          'The app container cannot join the forwarder network, so the servers cannot be verified.',
        );
      }
      await engine.connectContainerToEditorNetwork(containerId, network, sessionId);
      return true;
    },
    leave: async (network, sessionId) => {
      const containerId = await join.containerId();
      if (containerId === undefined) return;
      await engine.disconnectContainerFromEditorNetwork?.(containerId, network, sessionId);
    },
  };
}
