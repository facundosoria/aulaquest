import { parsePinnedImage, type RunKind } from '@tpi/contracts';
import {
  PortError,
  toolchainFamily,
  type CancellationToken,
  type GuestVmFrame,
  type GuestVmPort,
  type LogChunk,
  type ServiceSupervisorPort,
  type ToolchainExecution,
  type ToolchainExecutorPort,
  type ToolchainFamily,
  type ToolchainOutcome,
  type ToolchainRunSpec,
} from '@tpi/core';

export interface VmToolchainExecutorDeps {
  readonly guestVm: GuestVmPort;
  readonly services?: ServiceSupervisorPort;
  readonly getVmId?: (sessionId: string) => string;
}

const RUN_SUBCOMMAND: Readonly<Record<RunKind, string>> = {
  BUILD: 'build',
  TEST: 'test',
  RUN: 'run',
};

const MAVEN_TEST_SELECTOR = '-Dtest=';

/**
 * The terminal line the guest runs for a RunnerService request (C2 grammar). The kind and the
 * toolchain are explicit: the command argv is never executed, the guest maps the kind to its own
 * commands. A Maven `-Dtest=` selector becomes `--class`/`--method`, which the grammar validates.
 */
export function buildRunnerLine(
  kind: RunKind,
  family: ToolchainFamily,
  command: readonly string[],
): string {
  const parts = ['tpi-run', RUN_SUBCOMMAND[kind], '--toolchain', family];
  if (kind === 'TEST' && family === 'maven') {
    const selector = command
      .find((arg) => arg.startsWith(MAVEN_TEST_SELECTOR))
      ?.slice(MAVEN_TEST_SELECTOR.length);
    if (selector) {
      const [cls = '', method] = selector.split('#');
      if (cls !== '') parts.push('--class', cls);
      if (method !== undefined && method !== '') parts.push('--method', method);
    }
  }
  return parts.join(' ');
}

/**
 * `ToolchainExecutorPort` for the microVM runtime (RUN-016, RUN-017, RUN-018).
 *
 * Runs one `exec` frame per RunnerService request inside the guest, without network. The guest
 * answers with `exec-output` and `exec-done` frames for its `execId`; output streams to
 * `onOutput(LogChunk)` and the run settles with `ToolchainOutcome`.
 */
export function createVmToolchainExecutor(deps: VmToolchainExecutorDeps): ToolchainExecutorPort {
  const getVmId = deps.getVmId ?? ((sessionId: string) => `vm-${sessionId}`);

  return {
    async start(
      spec: ToolchainRunSpec,
      onOutput: (chunk: LogChunk) => void,
      signal?: CancellationToken,
    ): Promise<ToolchainExecution> {
      // RUN-016: Verify image digest before handing to the guest.
      const pinned = parsePinnedImage(spec.toolchain.image);
      if (!pinned.ok) {
        throw new PortError('denied', pinned.error);
      }

      if (signal?.aborted) {
        throw new PortError('timeout', 'The run was cancelled before the toolchain started.');
      }

      // RUN-018: Start stack services inside the guest before the toolchain container runs.
      if (deps.services) {
        await deps.services.ensureStarted(spec.sessionId, spec.services, spec.ports, signal);
      }

      if (signal?.aborted) {
        throw new PortError('timeout', 'The run was cancelled before the toolchain started.');
      }

      const vmId = getVmId(spec.sessionId);
      const health = await deps.guestVm.health(vmId);
      if (health === 'unhealthy' || health === 'stopped') {
        throw new PortError('unavailable', `Guest VM is ${health}`);
      }

      const channel = deps.guestVm.channel(vmId);
      const family = toolchainFamily(spec.toolchain);
      const line = buildRunnerLine(spec.kind, family, spec.command);

      let settleFinished!: (outcome: ToolchainOutcome) => void;
      let rejectFinished!: (error: Error) => void;
      let settled = false;
      // The guest names the exec in its first frame; a cancel before that waits for the name.
      let execId: string | undefined;
      let cancelPending = false;

      const finished = new Promise<ToolchainOutcome>((resolve, reject) => {
        settleFinished = (outcome) => {
          if (settled) return;
          settled = true;
          resolve(outcome);
        };
        rejectFinished = (error) => {
          if (settled) return;
          settled = true;
          reject(error);
        };
      });

      // The subscription lives until the guest ends the exec, even after a kill: a late cancel
      // still needs the exec name the guest sends with its next frame.
      let unsubscribe = (): void => undefined;

      const sendCancel = (id: string): void => {
        try {
          // A closed channel has nothing left to cancel.
          void Promise.resolve(channel.send({ v: 1, s: 'runner', t: 'cancel', execId: id })).catch(
            () => undefined,
          );
        } catch {
          // The channel may already be closed.
        }
      };

      const handleRunnerFrame = (rawFrame: GuestVmFrame): void => {
        if (rawFrame.s !== 'runner') return;
        if (rawFrame.t === 'error') {
          unsubscribe();
          const message = rawFrame['message'];
          rejectFinished(
            new PortError(
              'unknown',
              typeof message === 'string' ? message : 'Toolchain run failed in guest',
            ),
          );
          return;
        }
        if (rawFrame.t !== 'exec-output' && rawFrame.t !== 'exec-done') return;

        const frameExecId = rawFrame['execId'];
        if (typeof frameExecId !== 'string') return;
        if (execId === undefined) {
          execId = frameExecId;
          if (cancelPending) sendCancel(execId);
        }
        if (frameExecId !== execId) return;

        if (rawFrame.t === 'exec-output') {
          if (settled) return;
          const stream = rawFrame['stream'] === 'stderr' ? 'stderr' : 'stdout';
          const text = typeof rawFrame['data'] === 'string' ? rawFrame['data'] : '';
          onOutput({ stream, text });
          return;
        }

        unsubscribe();
        const exitCode = typeof rawFrame['exitCode'] === 'number' ? rawFrame['exitCode'] : null;
        const terminatedBy = rawFrame['terminatedBy'];
        // A rejected line never started; a signal (session end, cancel) has no exit code.
        const code = exitCode ?? (terminatedBy === 'REJECTED' ? 1 : 137);
        settleFinished({
          exitCode: code,
          oomKilled: terminatedBy === 'OOM' || code === 137,
        });
      };

      unsubscribe = channel.onMessage(handleRunnerFrame);

      // The stack limits of the toolchain: the guest gives them to a session server's cgroup (build keeps its own).
      const { cpus, memoryMb, pids } = spec.toolchain.limits;
      await channel.send({
        v: 1,
        s: 'runner',
        t: 'exec',
        line,
        toolchain: family,
        limits: { cpus, memoryMb, pids },
      });

      const kill = (): Promise<void> => {
        if (execId === undefined) {
          cancelPending = true;
        } else {
          sendCancel(execId);
        }
        settleFinished({ exitCode: 137, oomKilled: false });
        return Promise.resolve();
      };

      if (signal) {
        signal.onAbort(() => {
          void kill();
        });
      }

      return {
        finished,
        kill,
      };
    },
  };
}
