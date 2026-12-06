import { randomBytes } from 'node:crypto';
import { mkdir, open } from 'node:fs/promises';
import { dirname } from 'node:path';
import {
  IdeStartupError,
  PortError,
  isSafeResourceRef,
  isValidSessionId,
  type CleanupReport,
  type GuestVmFrame,
  type GuestVmHandle,
  type GuestVmHealth,
  type GuestVmPort,
  type GuestVmStartRequest,
  type IdeHandle,
  type IdeHealth,
  type IdeHealthReport,
  type IdeProviderPort,
  type IdeStartRequest,
  type IdeStartStep,
  type PreparedWorkspace,
  type RunSummary,
  type SessionResourceCleaner,
} from '@tpi/core';

export const DEFAULT_VM_IMAGE =
  'tpi-guest@sha256:0000000000000000000000000000000000000000000000000000000000000000';

export function keyTag(attemptKey: string): string {
  return attemptKey.length > 8 ? `…${attemptKey.slice(-4)}` : '…';
}

export const sessionAttemptKey = (sessionId: string): string => `s-${sessionId}`;

export function vmWorkspaceResourceNames(
  sessionId: string,
  attemptKey = sessionAttemptKey(sessionId),
) {
  return {
    vmId: `vm-${sessionId}`,
    workspace: `vm-ws-${attemptKey}`,
  };
}

export interface VmImageSource {
  resolve(): Promise<string>;
  cancel?(): void;
}

export interface VmWorkspaceProviderDeps {
  readonly guestVm: GuestVmPort;
  readonly generateSecret?: () => string;
  readonly imageSource?: VmImageSource;
  readonly diskPathResolver?: (attemptKey: string) => string;
  readonly readyTimeoutMs?: number;
  readonly pollIntervalMs?: number;
  readonly now?: () => number;
  readonly sleep?: (ms: number) => Promise<void>;
  readonly onWarning?: (message: string) => void;
  readonly cleaner?: SessionResourceCleaner;
}

export interface VmWorkspaceProvider extends IdeProviderPort {
  runs?(): readonly RunSummary[];
  setSubmitPushTrigger?(
    sessionId: string,
    requestId: string,
    trigger?: 'SUBMIT' | 'AUTO_PERIODIC',
  ): void;
}

interface SessionState {
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly image: string;
  readonly secret: string;
  readonly diskPath: string | undefined;
  vmHandle: GuestVmHandle | undefined;
  status: 'prepared' | 'running' | 'stopped' | 'failed';
  cancelled: boolean;
}

function defaultSleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Creates a VM workspace provider adapting IdeProviderPort to the microVM runtime.
 *
 * Security invariants:
 * - No host mounts: only the per-attempt persistent workspace disk is passed.
 * - No NIC: guest runs without virtual network interfaces; prepared workspace does not expose ideEgress.
 * - Runtime fixed: all handles carry `runtime: 'vm'`.
 */
export function createVmWorkspaceProvider(deps: VmWorkspaceProviderDeps): VmWorkspaceProvider {
  const sessions = new Map<string, SessionState>();
  const readyTimeoutMs = deps.readyTimeoutMs ?? 30_000;
  const pollIntervalMs = deps.pollIntervalMs ?? 50;
  const now = deps.now ?? Date.now;
  const sleep = deps.sleep ?? defaultSleep;

  function assertSessionId(sessionId: string): void {
    if (!isValidSessionId(sessionId) || !isSafeResourceRef(`vm-ws-${sessionId}`)) {
      throw new PortError('denied', `"${sessionId}" is not a valid session id.`);
    }
  }

  function assertAttemptKey(attemptKey: string): void {
    if (!/^[as]-[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/.test(attemptKey)) {
      throw new PortError('denied', `The attempt key ${keyTag(attemptKey)} is not valid.`);
    }
  }

  async function releaseAttempt(sessionId: string, attemptKey: string): Promise<void> {
    for (const [otherSessionId, otherState] of sessions.entries()) {
      if (otherSessionId !== sessionId && otherState.attemptKey === attemptKey) {
        otherState.cancelled = true;
        if (otherState.vmHandle !== undefined) {
          try {
            await deps.guestVm.stop(otherState.vmHandle.vmId);
          } catch {
            throw new PortError(
              'conflict',
              `The workspace of attempt ${keyTag(attemptKey)} is still in use by another session.`,
            );
          }
        }
        sessions.delete(otherSessionId);
      }
    }
  }

  async function waitReady(state: SessionState, vmId: string): Promise<void> {
    const deadline = now() + readyTimeoutMs;
    for (;;) {
      if (state.cancelled) {
        throw new PortError('unavailable', 'The IDE start was cancelled.');
      }
      let health: GuestVmHealth;
      try {
        health = await deps.guestVm.health(vmId);
      } catch {
        health = 'unhealthy';
      }
      if (health === 'healthy') {
        return;
      }
      if (health === 'stopped' || health === 'unhealthy') {
        throw new IdeStartupError(
          'ide-exited',
          `The microVM guest stopped while starting (health: ${health}).`,
        );
      }
      if (now() >= deadline) {
        throw new PortError('timeout', 'The microVM guest did not answer in time.');
      }
      await sleep(pollIntervalMs);
    }
  }

  async function prepare(request: IdeStartRequest): Promise<PreparedWorkspace> {
    const { sessionId } = request;
    assertSessionId(sessionId);
    const attemptKey = request.attemptKey ?? sessionAttemptKey(sessionId);
    assertAttemptKey(attemptKey);
    const progress = request.onProgress;

    const previous = sessions.get(sessionId);
    if (previous !== undefined) {
      previous.cancelled = true;
      if (previous.vmHandle !== undefined) {
        try {
          await deps.guestVm.stop(previous.vmHandle.vmId);
        } catch {
          // Ignore failure during prior session VM termination
        }
      }
    }

    await releaseAttempt(sessionId, attemptKey);

    progress?.('image');
    let image = DEFAULT_VM_IMAGE;
    if (deps.imageSource) {
      image = await deps.imageSource.resolve();
    }

    progress?.('workspace');
    if (deps.cleaner) {
      try {
        await deps.cleaner.cleanup(sessionId);
      } catch {
        // Ignore cleaner cleanup error during prepare
      }
    }

    const diskPath = deps.diskPathResolver ? deps.diskPathResolver(attemptKey) : undefined;
    if (diskPath !== undefined) {
      await mkdir(dirname(diskPath), { recursive: true });
      const handle = await open(diskPath, 'a+');
      try {
        if ((await handle.stat()).size === 0) await handle.truncate(2 * 1024 * 1024 * 1024);
      } finally {
        await handle.close();
      }
    }
    const secret = deps.generateSecret ? deps.generateSecret() : randomBytes(16).toString('hex');

    const state: SessionState = {
      sessionId,
      attemptKey,
      image,
      secret,
      diskPath,
      vmHandle: undefined,
      status: 'prepared',
      cancelled: false,
    };
    sessions.set(sessionId, state);

    // Boot during preparation so repository provisioning can use the guest channel before launch.
    state.vmHandle = await deps.guestVm.start({
      sessionId,
      attemptKey,
      ...(diskPath === undefined ? {} : { diskPath }),
      timeoutMs: readyTimeoutMs,
    });

    const names = vmWorkspaceResourceNames(sessionId, attemptKey);
    return {
      sessionId,
      attemptKey,
      volume: names.workspace,
      ideImage: image,
    };
  }

  async function launch(
    sessionId: string,
    onProgress?: (step: IdeStartStep) => void,
  ): Promise<IdeHandle> {
    assertSessionId(sessionId);
    const state = sessions.get(sessionId);
    if (state === undefined) {
      throw new PortError('not-found', `No IDE was prepared for session ${sessionId}.`);
    }
    if (state.cancelled) {
      throw new PortError('unavailable', 'The IDE start was cancelled.');
    }

    onProgress?.('container');

    try {
      const startRequest: GuestVmStartRequest = {
        sessionId,
        attemptKey: state.attemptKey,
        ...(state.diskPath !== undefined ? { diskPath: state.diskPath } : {}),
        timeoutMs: readyTimeoutMs,
      };

      const vmHandle = state.vmHandle ?? (await deps.guestVm.start(startRequest));
      state.vmHandle = vmHandle;

      onProgress?.('waiting');

      const channel = deps.guestVm.channel(vmHandle.vmId);
      if (!channel.isClosed) {
        try {
          const helloFrame: GuestVmFrame = {
            v: 1,
            s: 'sys',
            id: `hello-${sessionId}`,
            t: 'hello',
            secret: state.secret,
            payload: { secret: state.secret, hostTimeMs: Date.now() },
          };
          await channel.send(helloFrame);
        } catch (err) {
          throw new IdeStartupError(
            'ide-exited',
            `The VM channel failed during handshake: ${err instanceof Error ? err.message : String(err)}`,
          );
        }
      }

      await waitReady(state, vmHandle.vmId);
      state.status = 'running';

      const handle: IdeHandle = {
        runtime: 'vm',
        sessionId,
        vmId: vmHandle.vmId,
        containerId: '',
        url: '',
        port: 0,
        secret: state.secret,
      };
      return handle;
    } catch (error) {
      if (state.vmHandle !== undefined) {
        try {
          await deps.guestVm.stop(state.vmHandle.vmId);
        } catch {
          // Ignore error during cleanup
        }
        state.vmHandle = undefined;
      }
      state.status = 'failed';
      throw error;
    }
  }

  async function start(request: IdeStartRequest): Promise<IdeHandle> {
    await prepare(request);
    return launch(request.sessionId, request.onProgress);
  }

  async function healthReport(sessionId: string): Promise<IdeHealthReport> {
    const state = sessions.get(sessionId);
    if (state === undefined || state.vmHandle === undefined || state.status !== 'running') {
      return { health: 'stopped' };
    }
    try {
      const h = await deps.guestVm.health(state.vmHandle.vmId);
      if (h === 'healthy') {
        return { health: 'healthy' };
      }
      if (h === 'stopped') {
        state.status = 'stopped';
        return { health: 'stopped' };
      }
      if (h === 'starting') {
        return { health: 'starting' };
      }
      return { health: 'unhealthy', failing: 'editor' };
    } catch {
      return { health: 'stopped' };
    }
  }

  async function health(sessionId: string): Promise<IdeHealth> {
    return (await healthReport(sessionId)).health;
  }

  async function stop(sessionId: string): Promise<void> {
    assertSessionId(sessionId);
    const state = sessions.get(sessionId);
    if (state === undefined) {
      throw new PortError('not-found', `No IDE was started for session ${sessionId}.`);
    }
    if (state.vmHandle !== undefined) {
      await deps.guestVm.stop(state.vmHandle.vmId);
      state.status = 'stopped';
    }
  }

  async function resume(sessionId: string): Promise<IdeHandle> {
    assertSessionId(sessionId);
    const state = sessions.get(sessionId);
    if (state === undefined) {
      throw new PortError('not-found', `No IDE was started for session ${sessionId}.`);
    }
    if (state.vmHandle !== undefined) {
      try {
        await deps.guestVm.stop(state.vmHandle.vmId);
      } catch {
        // Ignore error during stop before restart
      }
      state.vmHandle = undefined;
    }
    try {
      const startRequest: GuestVmStartRequest = {
        sessionId,
        attemptKey: state.attemptKey,
        ...(state.diskPath !== undefined ? { diskPath: state.diskPath } : {}),
        timeoutMs: readyTimeoutMs,
      };
      const vmHandle = await deps.guestVm.start(startRequest);
      state.vmHandle = vmHandle;

      const channel = deps.guestVm.channel(vmHandle.vmId);
      if (!channel.isClosed) {
        await channel.send({
          v: 1,
          s: 'sys',
          id: `hello-${sessionId}-resume`,
          t: 'hello',
          secret: state.secret,
          payload: { secret: state.secret },
        });
      }

      await waitReady(state, vmHandle.vmId);
      state.status = 'running';

      return {
        runtime: 'vm',
        sessionId,
        vmId: vmHandle.vmId,
        containerId: '',
        url: '',
        port: 0,
        secret: state.secret,
      };
    } catch (error) {
      if (state.vmHandle !== undefined) {
        try {
          await deps.guestVm.stop(state.vmHandle.vmId);
        } catch {
          // Ignore error during recovery
        }
        state.vmHandle = undefined;
      }
      state.status = 'failed';
      throw error;
    }
  }

  async function shutdown(sessionId: string): Promise<CleanupReport> {
    assertSessionId(sessionId);
    const state = sessions.get(sessionId);
    if (state !== undefined) {
      state.cancelled = true;
      if (state.vmHandle !== undefined) {
        try {
          await deps.guestVm.stop(state.vmHandle.vmId);
        } catch {
          // Ignore error during VM stop on shutdown
        }
      }
      sessions.delete(sessionId);
    }
    deps.imageSource?.cancel?.();

    if (deps.cleaner) {
      return deps.cleaner.cleanup(sessionId);
    }

    return {
      sessionId,
      removed: { containers: [], networks: [], volumes: [] },
      preservedVolumes: state ? [`vm-ws-${state.attemptKey}`] : [],
      failures: [],
    };
  }

  return {
    prepare,
    launch,
    start,
    health,
    healthReport,
    stop,
    resume,
    shutdown,
    runs: () => [],
    setSubmitPushTrigger: () => {},
  };
}
