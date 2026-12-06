import {
  validateExecRequest,
  validateExecCancel,
  validateExecFrame,
} from '../../../../images/guest/protocol/src/index';
import { IPC_CHANNELS } from '../shared/ipc';
import type { IpcBus } from './ipc-bus';

export interface PairedSessionLike {
  view(): { readonly kind: string; readonly sessionId?: string | undefined };
}

export interface GuestVmChannelLike {
  send(frame: unknown): Promise<void> | void;
  onMessage(listener: (frame: unknown) => void): () => void;
}

export interface RegisterWorkbenchTerminalIpcDeps {
  readonly bus: Pick<IpcBus, 'handle' | 'broadcast'>;
  readonly pairedSession: PairedSessionLike;
  readonly isSubmissionFrozen: () => boolean;
  readonly isDeadlinePassed: () => boolean;
  readonly executionRuntime: 'docker' | 'vm';
  readonly getChannel: () => Promise<GuestVmChannelLike>;
}

/** Rate limiter: maximum 2 executions per 1 second sliding window. */
const RATE_LIMIT_COUNT = 2;
const RATE_LIMIT_WINDOW_MS = 1000;

/** Slightly above the guest's 10 min command timeout. */
const EXEC_WATCHDOG_MS = 11 * 60 * 1000;

/** Whitelisted runner frame types forwarded to renderer over workbench:output. */
const WHITELISTED_OUTPUT_TYPES = new Set(['exec-output', 'exec-done']);

/**
 * Registers workbench:terminal-exec and workbench:terminal-cancel channels on the IPC bus.
 * Registered only when executionRuntime === 'vm'.
 */
export function registerWorkbenchTerminalIpc(
  deps: RegisterWorkbenchTerminalIpcDeps,
): (() => void) | undefined {
  if (deps.executionRuntime !== 'vm') {
    return undefined;
  }

  const { bus, pairedSession, isSubmissionFrozen, isDeadlinePassed, getChannel } = deps;

  let activeExecInFlight = false;
  let execWatchdog: ReturnType<typeof setTimeout> | undefined;
  const releaseExec = (): void => {
    activeExecInFlight = false;
    if (execWatchdog !== undefined) clearTimeout(execWatchdog);
    execWatchdog = undefined;
  };
  const execTimestamps: number[] = [];
  const forwardedChannels = new WeakSet<object>();

  const ensureChannelListening = (channel: GuestVmChannelLike): void => {
    if (forwardedChannels.has(channel)) {
      return;
    }
    forwardedChannels.add(channel);

    channel.onMessage((rawFrame: unknown) => {
      // Validate frame structure against protocol validators
      if ((rawFrame as { s?: unknown } | null)?.s !== 'runner') {
        return;
      }
      const validated = validateExecFrame(rawFrame);
      if (!validated.ok) {
        return;
      }

      const frame = validated.value;
      if (WHITELISTED_OUTPUT_TYPES.has(frame.t)) {
        if (frame.t === 'exec-done') {
          releaseExec();
        }
        // Forward the validated copy so unknown fields never reach the renderer.
        bus.broadcast(IPC_CHANNELS.workbenchOutput, { v: 1, s: 'runner', ...frame });
      }
    });
  };

  const assertSessionExecutable = (): void => {
    const session = pairedSession.view();
    if (session.kind !== 'active' || session.sessionId === undefined) {
      throw new Error('No active assessment session.');
    }
    if (isSubmissionFrozen()) {
      throw new Error('The assessment submission is frozen.');
    }
    if (isDeadlinePassed()) {
      throw new Error('The challenge deadline has passed.');
    }
  };

  bus.handle(IPC_CHANNELS.workbenchTerminalExec, async (payload: unknown): Promise<unknown> => {
    assertSessionExecutable();

    if (typeof payload !== 'object' || payload === null) {
      throw new Error('Invalid exec payload: must be an object.');
    }

    const rawLine = (payload as Record<string, unknown>)['line'];
    if (typeof rawLine !== 'string') {
      throw new Error('Invalid exec line: must be a string.');
    }

    // Fail-closed validation: no NUL byte allowed
    if (rawLine.includes('\0')) {
      throw new Error('Command contains invalid control or NUL characters.');
    }

    // Validate using @tpi/guest-protocol validator
    const validation = validateExecRequest({ t: 'exec', line: rawLine });
    if (!validation.ok) {
      throw new Error(`Validation failed: ${validation.error}`);
    }

    // 1 exec in flight check
    if (activeExecInFlight) {
      throw new Error('Terminal is busy: comando ocupado.');
    }

    // Rate limit: 2 exec / second
    const now = Date.now();
    while (execTimestamps.length > 0 && now - (execTimestamps[0] ?? 0) >= RATE_LIMIT_WINDOW_MS) {
      execTimestamps.shift();
    }
    if (execTimestamps.length >= RATE_LIMIT_COUNT) {
      throw new Error('Rate limit exceeded: maximum 2 commands per second.');
    }
    execTimestamps.push(now);

    const channel = await getChannel();
    ensureChannelListening(channel);

    activeExecInFlight = true;
    // A guest that dies without sending exec-done must not leave the terminal busy forever.
    execWatchdog = setTimeout(releaseExec, EXEC_WATCHDOG_MS);
    execWatchdog.unref();
    try {
      await channel.send({
        v: 1,
        s: 'runner',
        t: 'exec',
        line: validation.value.line,
      });
      return { ok: true };
    } catch (error) {
      releaseExec();
      throw error;
    }
  });

  bus.handle(IPC_CHANNELS.workbenchTerminalCancel, async (payload: unknown): Promise<unknown> => {
    if (typeof payload !== 'object' || payload === null) {
      throw new Error('Invalid cancel payload: must be an object.');
    }

    const validation = validateExecCancel({
      t: 'cancel',
      execId: (payload as Record<string, unknown>)['execId'],
    });

    if (!validation.ok) {
      throw new Error(`Validation failed: ${validation.error}`);
    }

    const channel = await getChannel();
    ensureChannelListening(channel);

    await channel.send({
      v: 1,
      s: 'runner',
      t: 'cancel',
      execId: validation.value.execId,
    });
    return { ok: true };
  });

  return () => {
    // Unsubscribe cleanup if needed
  };
}
