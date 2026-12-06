import {
  deriveEgressPolicy,
  PortError,
  type ContainerEnginePort,
  type EgressGatewayPort,
  type EgressPolicy,
  type GuestVmPort,
  type GuestVmFrame,
  type IdeEgressPort,
  type SessionResourceCleaner,
  type CompositionRejection,
  type CompositionResult,
  type CompositionStopResult,
  type ToolchainExecutorPort,
} from '@tpi/core';
import { err } from '@tpi/contracts';
import { createVmEgressRelay } from '../adapters/vm-egress-relay';
import { attachGuestChannelProcess } from '../adapters/guest-channel-process';
import { getVmPortMux } from '../adapters/vm-port-mux';
import type { RunnerAwareIdeProvider } from '../runner-session';
import { createVmEgressGateway } from '../adapters/vm-egress-gateway';
import { createVmIdeEgress } from '../adapters/vm-ide-egress';
import { createVmSessionResourceCleaner } from '../adapters/vm-session-resource-cleaner';
import { createVmWorkspaceProvider } from '../adapters/vm-workspace-provider';
import { type IdeRuntime, type IdeRuntimeOptions } from '../runtime';
import { createTelemetryAgentHost } from '../adapters/telemetry-agent-host';
import { AssessmentTelemetryTransport } from '../adapters/assessment-telemetry-transport';
import { createEnvironmentReportedEvent } from '../adapters/environment-reporter';
import { DeviceProofRelay } from '../../../../../packages/broker/integration/device-proof-relay';
import type { Stack, VmEnvelope } from '@tpi/contracts';
import type { Result } from '@tpi/contracts';
import { allowDeclaredNodePorts } from '../adapters/vm-declared-ports';
import { MacosGuestVmLauncher } from '../../../../../launcher/macos/src/macos-launcher';
import { guestImageErrorToPortError, resolveVmGuestImage } from '../adapters/vm-guest-image';
import { bakedReleasePublicKeys } from '../baked-release-keys';
import {
  createStackDiskResolver,
  createStackLayerClient,
} from '../stack-layer/stack-disk-resolver';
import { join, resolve } from 'node:path';
import { app } from 'electron';
import { randomUUID } from 'node:crypto';
import { release as osRelease } from 'node:os';
import type { WorkingTreeCommitOutcome } from '@tpi/core';
import { formatVmEngineVersion } from '../adapters/vm-image-source';

const VM_COMMIT_TIMEOUT_MS = 30_000;

/** Run the guest's fixed-author `git commit` operation through its bounded workbench command. */
function commitVmWorkingTree(
  guestVm: GuestVmPort,
  sessionId: string,
): Promise<WorkingTreeCommitOutcome> {
  const channel = guestVm.channel(`vm-${sessionId}`);
  if (channel.isClosed) return Promise.resolve({ kind: 'failed', reason: 'commit-failed' });
  const execId = randomUUID();
  return new Promise((resolve) => {
    let stderr = '';
    let settled = false;
    const finish = (outcome: WorkingTreeCommitOutcome): void => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      unsubscribe();
      resolve(outcome);
    };
    const unsubscribe = channel.onMessage((frame) => {
      if (frame.s !== 'runner' || frame.execId !== execId) return;
      if (
        frame.t === 'exec-output' &&
        frame.stream === 'stderr' &&
        typeof frame.data === 'string'
      ) {
        stderr += frame.data;
        return;
      }
      if (frame.t !== 'exec-done') return;
      if (frame.exitCode === 0 && frame.terminatedBy === 'EXIT') {
        finish({ kind: 'committed' });
      } else if (frame.exitCode === 1 && stderr.trim() === 'sin-cambios') {
        finish({ kind: 'clean' });
      } else {
        finish({ kind: 'failed', reason: 'commit-failed' });
      }
    });
    const timer = setTimeout(() => {
      finish({ kind: 'failed', reason: 'commit-failed' });
    }, VM_COMMIT_TIMEOUT_MS);
    timer.unref();
    void Promise.resolve(
      channel.send({ v: 1, s: 'runner', t: 'exec', execId, line: 'git commit' }),
    ).catch(() => {
      finish({ kind: 'failed', reason: 'commit-failed' });
    });
  });
}

/**
 * Null Container Engine adapter used in VM mode (DSK-035, DSK-042).
 * The guest does not mount docker.sock and has no container engine on the host.
 */
export function createNullContainerEngine(): ContainerEnginePort {
  const disabled = () => {
    return Promise.reject(new Error('Container operations are disabled in VM runtime'));
  };
  return {
    ping: () => Promise.resolve(false),
    version: () =>
      Promise.resolve({
        engineVersion: '0.0.0-vm',
        apiVersion: '0.0',
        os: 'linux',
        arch: process.arch,
      }),
    dataRoot: () => Promise.resolve(undefined),
    pullByDigest: disabled,
    hasImage: () => Promise.resolve(false),
    inspectImage: () => Promise.resolve(undefined),
    createContainer: disabled,
    startContainer: disabled,
    stopContainer: () => Promise.resolve(),
    killContainer: () => Promise.resolve(),
    waitContainer: () => Promise.resolve(0),
    containerLogs: () => Promise.resolve({ stdout: '', stderr: '' }),
    streamLogs: () => ({
      stop: () => {
        // No container log stream exists in VM mode.
      },
      done: Promise.resolve(),
    }),
    inspectContainer: disabled,
    removeContainer: () => Promise.resolve(),
    listContainers: () => Promise.resolve([]),
    attachProcess: disabled,
    createNetwork: disabled,
    inspectNetwork: disabled,
    removeNetwork: () => Promise.resolve(),
    listNetworks: () => Promise.resolve([]),
    createVolume: disabled,
    inspectVolume: disabled,
    removeVolume: () => Promise.resolve(),
    listVolumes: () => Promise.resolve([]),
  };
}

/**
 * Null toolchain executor of the VM runtime: the guest runs its own commands, so nothing on the
 * host may start a container for a run. Reviewer mode is Docker-only and reports the refusal.
 */
export function createNullToolchainExecutor(): ToolchainExecutorPort {
  return {
    start: () =>
      Promise.reject(
        new PortError(
          'unavailable',
          'Reviewer mode needs Docker; the VM runtime has no container executor.',
        ),
      ),
  };
}

/**
 * VM IDE provider backed by the selected GuestVmPort and the single guest channel.
 */
function createVmIdeProvider(
  guestVm: GuestVmPort,
  options: IdeRuntimeOptions,
  sessionStacks: Map<string, Stack>,
  telemetryAgent?: ReturnType<typeof createTelemetryAgentHost>,
): RunnerAwareIdeProvider {
  const provider = createVmWorkspaceProvider({
    guestVm,
    // The guest image is the signed, verified one; never the Docker image source.
    imageSource: { resolve: async () => guestImageReference(await resolveGuestImageDigest()) },
    diskPathResolver: (attemptKey) => `${app.getPath('userData')}/vm/workspaces/${attemptKey}.img`,
  });
  const activePushTriggers = new Map<string, 'SUBMIT' | 'AUTO_PERIODIC'>();
  const brokerUnsubscribers = new Map<string, () => void>();
  const rememberSessionStack = (request: { sessionId: string; stack?: Stack }): void => {
    if (request.stack !== undefined) sessionStacks.set(request.sessionId, request.stack);
  };

  /** C1 `allow` with the node ports of THIS session's stack. Unknown stack: an empty allow (fail closed). */
  const allowSessionPorts = async (handle: { sessionId: string; vmId?: string }): Promise<void> => {
    if (handle.vmId === undefined) return;
    await allowDeclaredNodePorts({
      guestVm,
      vmId: handle.vmId,
      stack: sessionStacks.get(handle.sessionId),
    });
  };

  /**
   * C6: the guest reaches the network only through its egress relay, which enforces the policy of
   * the session stack. A session whose stack is not known (or whose policy cannot be derived) gets
   * NONE: nothing is reachable.
   */
  const egressPolicyOf = (stack: Stack | undefined): EgressPolicy => {
    if (stack === undefined) return { mode: 'NONE' };
    try {
      return deriveEgressPolicy(stack.network);
    } catch {
      return { mode: 'NONE' };
    }
  };
  const egressRelays = new Map<string, () => void>();
  const startEgressRelay = (handle: { sessionId: string; vmId?: string }): void => {
    if (handle.vmId === undefined) return;
    egressRelays.get(handle.vmId)?.();
    const relay = createVmEgressRelay({
      policy: egressPolicyOf(sessionStacks.get(handle.sessionId)),
      onEvent: (event) => {
        options.onRunEvent?.(event);
        if (telemetryAgent !== undefined) {
          void telemetryAgent.capture(handle.sessionId, event).catch(() => {
            options.onWarning?.('The telemetry agent could not durably capture a Runner event.');
          });
        }
      },
      schedule: (callback, delayMs) => {
        const timer = setTimeout(callback, delayMs);
        return () => {
          clearTimeout(timer);
        };
      },
      ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
    });
    const unsubscribe = getVmPortMux(guestVm, handle.vmId).onToHost('egress', (stream) => {
      relay.handle(stream);
    });
    egressRelays.set(handle.vmId, () => {
      unsubscribe();
      relay.stop();
    });
  };
  const stopEgressRelay = (sessionId: string): void => {
    const vmId = `vm-${sessionId}`;
    egressRelays.get(vmId)?.();
    egressRelays.delete(vmId);
  };

  const imageDigest = async (): Promise<string> => {
    const image = await resolveGuestImageDigest();
    const match = /(?:@)?(sha256:[a-f0-9]{64})/i.exec(image);
    if (match?.[1] !== undefined) return match[1];
    throw new Error('The VM guest image is not digest pinned.');
  };

  const bindGitBroker = (sessionId: string, vmId: string): void => {
    const control = options.gitControl?.();
    if (control === undefined || brokerUnsubscribers.has(vmId)) return;
    const relay = new DeviceProofRelay({
      origin: control.origin,
      sessionId,
      proof: control.proof,
      credentials: control.credentials,
      pushTriggerProvider: () => activePushTriggers.get(sessionId) ?? 'AUTO_PERIODIC',
    });
    const channel = guestVm.channel(vmId);
    const unsubscribe = channel.onMessage((frame) => {
      if (frame.s !== 'git' || frame.t !== 'git-request') return;
      void relay.handleVmGitRequest(frame as unknown as VmEnvelope).then((outcome) => {
        void Promise.resolve(channel.send(outcome.envelope as unknown as GuestVmFrame)).catch(
          () => undefined,
        );
      });
    });
    brokerUnsubscribers.set(vmId, unsubscribe);
  };

  const startTelemetry = async (handle: { sessionId: string; vmId?: string }): Promise<void> => {
    if (telemetryAgent === undefined || handle.vmId === undefined) return;
    const digest = await imageDigest();
    bindGitBroker(handle.sessionId, handle.vmId);
    // Without a remembered session stack the environment report refuses: no example stack is sent.
    const sessionStack = sessionStacks.get(handle.sessionId);
    await telemetryAgent.start({
      sessionId: handle.sessionId,
      vmId: handle.vmId,
      ...(sessionStack === undefined ? {} : { stack: sessionStack }),
      ideImageDigest: digest,
    });
  };

  const stopTelemetry = async (sessionId: string): Promise<void> => {
    await telemetryAgent?.stop(sessionId);
    const vmId = `vm-${sessionId}`;
    brokerUnsubscribers.get(vmId)?.();
    brokerUnsubscribers.delete(vmId);
  };
  const basePrepare = provider.prepare.bind(provider);
  const baseStart = provider.start.bind(provider);
  const baseLaunch = provider.launch.bind(provider);
  const baseResume = provider.resume.bind(provider);
  const baseStop = provider.stop.bind(provider);
  const baseShutdown = provider.shutdown.bind(provider);
  // RunnerSession's legacy bridge is Docker-specific; VM runs use the workbench runner channel.
  // Keep the provider shape stable for the IDE controller while exposing no host execution path.
  return Object.assign(provider, {
    runs: () => [],
    setSubmitPushTrigger: (
      sessionId: string,
      _requestId: string,
      trigger: 'SUBMIT' | 'AUTO_PERIODIC' = 'SUBMIT',
    ) => {
      activePushTriggers.set(sessionId, trigger);
    },
    // The legacy Runner bridge is unavailable in VM mode; VM workbench runs use the guest channel.
    discoverFrontendListener: () => {
      throw new PortError('unavailable', 'Frontend session is not available in VM mode.');
    },
    subscribeFrontendRuns: () => () => undefined,
    cancelFrontendRun: () => false,
    startComposition: (): Promise<Result<CompositionResult, CompositionRejection>> =>
      Promise.resolve(
        err({ code: 'no-session', message: 'The legacy Runner is unavailable in VM mode.' }),
      ),
    startCurrentComposition: (): Promise<Result<CompositionResult, CompositionRejection>> =>
      Promise.resolve(
        err({ code: 'no-session', message: 'The legacy Runner is unavailable in VM mode.' }),
      ),
    stopCurrentComposition: (): Promise<CompositionStopResult> => Promise.resolve({ stopped: [] }),
    // prepare boots the guest; the repository step clones through the git stream before launch.
    async prepare(request: Parameters<typeof provider.prepare>[0]) {
      rememberSessionStack(request);
      const prepared = await basePrepare(request);
      bindGitBroker(request.sessionId, `vm-${request.sessionId}`);
      return prepared;
    },
    async start(request: Parameters<typeof provider.start>[0]) {
      rememberSessionStack(request);
      const handle = await baseStart(request);
      try {
        await allowSessionPorts(handle);
        startEgressRelay(handle);
        await startTelemetry(handle);
      } catch (error) {
        await baseStop(handle.sessionId).catch(() => undefined);
        throw error;
      }
      return handle;
    },
    async launch(sessionId: string, onProgress?: Parameters<typeof provider.launch>[1]) {
      const handle = await baseLaunch(sessionId, onProgress);
      try {
        await allowSessionPorts(handle);
        startEgressRelay(handle);
        await startTelemetry(handle);
      } catch (error) {
        await baseStop(handle.sessionId).catch(() => undefined);
        throw error;
      }
      return handle;
    },
    async resume(sessionId: string) {
      const handle = await baseResume(sessionId);
      try {
        await allowSessionPorts(handle);
        startEgressRelay(handle);
        await startTelemetry(handle);
      } catch (error) {
        await baseStop(handle.sessionId).catch(() => undefined);
        throw error;
      }
      return handle;
    },
    async stop(sessionId: string) {
      stopEgressRelay(sessionId);
      await stopTelemetry(sessionId);
      return baseStop(sessionId);
    },
    async shutdown(sessionId: string) {
      sessionStacks.delete(sessionId);
      stopEgressRelay(sessionId);
      await stopTelemetry(sessionId);
      return baseShutdown(sessionId);
    },
  });
}

/** Repository root of an unpackaged build (`apps/desktop` is the app path). */
function guestImageRepoRoot(): string {
  return resolve(app.getAppPath(), '..', '..');
}

/** Verified digest of the guest image this build boots (ENV_REPORTED.ideImageDigest). */
export async function resolveGuestImageDigest(): Promise<string> {
  return (await resolveVmGuestImage({ repoRoot: guestImageRepoRoot() })).digest;
}

/** The workspace contract carries a pinned image reference, while image verification returns a digest. */
export function guestImageReference(digest: string): string {
  return `tpi-guest@${digest}`;
}

export function assertDarwinVmPlatform(platform: NodeJS.Platform): void {
  if (platform !== 'darwin')
    throw new Error(`VM runtime is supported only on macOS; received ${platform}.`);
}

function createPlatformGuestVm(
  resolveStackDisk?: (sessionId: string) => Promise<
    | readonly {
        family: string;
        path: string;
        isV1?: boolean | undefined;
        serial?: string | undefined;
      }[]
    | string
    | undefined
  >,
): GuestVmPort {
  assertDarwinVmPlatform(process.platform);
  switch (process.platform) {
    case 'darwin':
      return new MacosGuestVmLauncher({
        configOptions: { serialLogPath: `${app.getPath('userData')}/logs/vm-serial.log` },
        resolveImage: async () => {
          try {
            return await resolveVmGuestImage({ repoRoot: guestImageRepoRoot() });
          } catch (error) {
            // A missing or tampered guest image fails the launch with a classified error, so the
            // student sees the environment step fail instead of a generic internal error.
            throw guestImageErrorToPortError(error);
          }
        },
        ...(resolveStackDisk === undefined
          ? {}
          : { resolveStackDisk: (request) => resolveStackDisk(request.sessionId) }),
      });
    default:
      throw new Error(`VM runtime is unsupported on platform ${process.platform}.`);
  }
}

/**
 * Creates VM adapters for the build-fixed TPI_RUNTIME=vm runtime.
 */
export function createVmRuntimePlaceholders(
  options: IdeRuntimeOptions,
): IdeRuntime & { guestVm: GuestVmPort } {
  assertDarwinVmPlatform(process.platform);
  const suppliedGuestVm = (options as IdeRuntimeOptions & { guestVm?: GuestVmPort }).guestVm;
  // VM builds always use the platform launcher, including unpackaged development builds.
  // The fake guest is accepted only when explicitly injected by tests.
  const stackTelemetry = options.telemetry;
  const stackArch = process.arch === 'arm64' ? 'aarch64' : 'x86_64';
  // The stack each session was prepared or started with: the one its pairing exchange delivered. A
  // launch or resume carries only the session id, so it reads the stack from here. The stack-layer
  // resolver and the provider share it: the layers of a session come from its own stack too.
  const sessionStacks = new Map<string, Stack>();
  const guestVm =
    suppliedGuestVm ??
    createPlatformGuestVm(
      stackTelemetry === undefined
        ? undefined
        : createStackDiskResolver({
            client: createStackLayerClient({
              gatewayOrigin: stackTelemetry.apiGatewayUrl,
              contractVersion: stackTelemetry.contractVersion,
              tokenProvider: async () => (await stackTelemetry.getSessionToken()) ?? '',
              appDataDir: app.getPath('userData'),
              packaged: app.isPackaged,
              publicKeys: bakedReleasePublicKeys(),
              devPublicKeyPath: join(
                guestImageRepoRoot(),
                'out',
                'guest',
                stackArch,
                'keys',
                'dev-public.pem',
              ),
            }),
            arch: stackArch,
            stack: (sessionId) => sessionStacks.get(sessionId),
            // Development only: never in a packaged app, whatever the option says.
            ...(options.devLocalStackLayer === true && !app.isPackaged
              ? {
                  localLayer: {
                    manifestPath: join(
                      guestImageRepoRoot(),
                      'out',
                      'guest',
                      stackArch,
                      `stack-manifest-${stackArch}.json`,
                    ),
                    layerPath: join(
                      guestImageRepoRoot(),
                      'out',
                      'guest',
                      stackArch,
                      'stack.squashfs',
                    ),
                  },
                }
              : {}),
            ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
          }),
    );
  const engine = createNullContainerEngine();
  const telemetry = options.telemetry;
  const telemetryAgent =
    telemetry === undefined
      ? undefined
      : createTelemetryAgentHost({
          guestVm,
          attachGuestProcess: attachGuestChannelProcess,
          snapshots: telemetry.snapshots,
          credentials: telemetry.credentials,
          transport: new AssessmentTelemetryTransport({
            apiGatewayUrl: telemetry.apiGatewayUrl,
            contractVersion: telemetry.contractVersion,
            getSessionToken: telemetry.getSessionToken,
          }),
          environmentReport: (target) => {
            const image = target.ideImageDigest;
            if (image === undefined) throw new Error('VM telemetry requires a guest image digest.');
            // The report describes the session's own stack; never the example one.
            if (target.stack === undefined)
              throw new Error('VM telemetry requires the session stack.');
            return Promise.resolve(
              createEnvironmentReportedEvent({
                appVersion: telemetry.appVersion,
                os: telemetry.os,
                // CON-101 retains the Docker-named field; identify the verified VM guest image here.
                dockerVersion: formatVmEngineVersion(
                  'apple-virtualization',
                  osRelease(),
                  'microvm',
                ),
                ideImageDigest: image,
                stack: target.stack,
                ...(target.reportedStack === undefined
                  ? {}
                  : { reportedStack: target.reportedStack }),
              }),
            );
          },
          ...(telemetry.onStatus === undefined ? {} : { onStatus: telemetry.onStatus }),
          ...(options.onWarning === undefined ? {} : { onWarning: options.onWarning }),
        });
  const provider = createVmIdeProvider(guestVm, options, sessionStacks, telemetryAgent);

  const cleaner: SessionResourceCleaner = createVmSessionResourceCleaner();
  const nullEgress: EgressGatewayPort = createVmEgressGateway();
  const nullIdeEgress: IdeEgressPort = createVmIdeEgress();

  const ideEgressPolicy: EgressPolicy = {
    mode: 'ALLOWLIST',
    destinations: [],
  };

  return {
    engine,
    cleaner,
    egress: nullEgress,
    executor: createNullToolchainExecutor(),
    ideEgress: nullIdeEgress,
    ideEgressPolicy,
    ideEgressWarning: undefined,
    provider,
    // The microVM runtime has no preview window gateway (the preview belongs to the container runtime).
    previewGateway: undefined,
    // Same for the API tab: it reaches the exercise through a Docker gateway the VM runtime lacks.
    apiGateway: undefined,
    guestVm,
    ...(telemetryAgent === undefined ? {} : { telemetryAgent }),
    flushTelemetry: (sessionId) => telemetryAgent?.flush(sessionId) ?? Promise.resolve(false),
    pushAttempt: (sessionId, branch, trigger) =>
      telemetryAgent?.pushAttempt(sessionId, branch, trigger) ?? Promise.resolve('unconfirmed'),
    // VM commits run inside the guest through the same bounded git command used by the workbench.
    commitWorkingTree: (sessionId) => commitVmWorkingTree(guestVm, sessionId),
  };
}

export { runVmRequirementChecks } from '../vm-requirements';
export { createVmRepositoryProvisioner } from '../adapters/vm-repository-provisioner';
export { createVmEditor } from '../vm-editor';
export { registerWorkbenchTerminalIpc } from '../terminal-ipc';
