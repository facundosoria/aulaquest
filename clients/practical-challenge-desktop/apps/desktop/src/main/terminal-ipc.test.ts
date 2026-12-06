import { describe, expect, it, vi, beforeEach, afterEach, type Mock } from 'vitest';
import { IPC_CHANNELS } from '../shared/ipc';
import {
  registerWorkbenchTerminalIpc,
  type RegisterWorkbenchTerminalIpcDeps,
  type PairedSessionLike,
  type GuestVmChannelLike,
} from './terminal-ipc';

function createMockBus() {
  const handlers = new Map<string, (...args: unknown[]) => unknown>();
  const broadcasts: { channel: string; payload: unknown }[] = [];

  return {
    handlers,
    broadcasts,
    bus: {
      handle(channel: string, fn: (...args: unknown[]) => unknown) {
        handlers.set(channel, fn);
      },
      broadcast(channel: string, payload?: unknown) {
        broadcasts.push({ channel, payload });
      },
    },
    async invoke(channel: string, ...args: unknown[]) {
      const handler = handlers.get(channel);
      if (!handler) throw new Error(`No handler registered for channel: ${channel}`);
      return await handler(...args);
    },
  };
}

describe('workbench terminal IPC (terminal-ipc)', () => {
  let mockBus: ReturnType<typeof createMockBus>;
  let sentFrames: unknown[];
  let messageListeners: ((frame: unknown) => void)[];
  let channel: GuestVmChannelLike;
  let sendMock: Mock<(frame: unknown) => void>;
  let defaultSession: PairedSessionLike;
  let isSubmissionFrozen: boolean;
  let isDeadlinePassed: boolean;

  beforeEach(() => {
    mockBus = createMockBus();
    sentFrames = [];
    messageListeners = [];
    sendMock = vi.fn((frame: unknown) => {
      sentFrames.push(frame);
    });
    channel = {
      send: (frame: unknown) => {
        sendMock(frame);
      },
      onMessage: (listener: (frame: unknown) => void) => {
        messageListeners.push(listener);
        return () => {
          const idx = messageListeners.indexOf(listener);
          if (idx !== -1) messageListeners.splice(idx, 1);
        };
      },
    };
    defaultSession = {
      view: () => ({ kind: 'active', sessionId: 'session-123' }),
    };
    isSubmissionFrozen = false;
    isDeadlinePassed = false;
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  const setupIpc = (
    overrides: Partial<RegisterWorkbenchTerminalIpcDeps> = {},
  ): (() => void) | undefined => {
    return registerWorkbenchTerminalIpc({
      bus: mockBus.bus,
      pairedSession: defaultSession,
      isSubmissionFrozen: () => isSubmissionFrozen,
      isDeadlinePassed: () => isDeadlinePassed,
      executionRuntime: 'vm',
      getChannel: () => Promise.resolve(channel),
      ...overrides,
    });
  };

  it('does not register terminal channels when executionRuntime is docker', () => {
    const unsub = setupIpc({ executionRuntime: 'docker' });
    expect(unsub).toBeUndefined();
    expect(mockBus.handlers.has(IPC_CHANNELS.workbenchTerminalExec)).toBe(false);
    expect(mockBus.handlers.has(IPC_CHANNELS.workbenchTerminalCancel)).toBe(false);
  });

  it('registers terminal channels when executionRuntime is vm', () => {
    const unsub = setupIpc({ executionRuntime: 'vm' });
    expect(unsub).toBeDefined();
    expect(mockBus.handlers.has(IPC_CHANNELS.workbenchTerminalExec)).toBe(true);
    expect(mockBus.handlers.has(IPC_CHANNELS.workbenchTerminalCancel)).toBe(true);
  });

  it('rejects exec when session is not active', async () => {
    setupIpc({
      pairedSession: { view: () => ({ kind: 'idle' }) },
    });

    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'ls' }),
    ).rejects.toThrow(/active/i);
    expect(sentFrames).toHaveLength(0);
  });

  it('rejects exec when submission is frozen', async () => {
    isSubmissionFrozen = true;
    setupIpc();

    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'ls' }),
    ).rejects.toThrow(/frozen|delivered/i);
    expect(sentFrames).toHaveLength(0);
  });

  it('rejects exec when deadline has passed', async () => {
    isDeadlinePassed = true;
    setupIpc();

    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'ls' }),
    ).rejects.toThrow(/deadline/i);
    expect(sentFrames).toHaveLength(0);
  });

  it('rejects invalid payloads for exec (non-string, empty, null bytes, >512 bytes UTF-8)', async () => {
    setupIpc();

    // Not an object or line not string
    await expect(mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, undefined)).rejects.toThrow();
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 123 }),
    ).rejects.toThrow();
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: '' }),
    ).rejects.toThrow();
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: '   ' }),
    ).rejects.toThrow();

    // Contains NUL byte
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'echo hello\0world' }),
    ).rejects.toThrow(/nul|control/i);

    // Exceeds 512 bytes
    const longAscii = 'a'.repeat(513);
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: longAscii }),
    ).rejects.toThrow(/512 bytes/i);

    const longUtf8 = 'á'.repeat(257); // 514 bytes
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: longUtf8 }),
    ).rejects.toThrow(/512 bytes/i);

    expect(sentFrames).toHaveLength(0);
  });

  it('sends valid exec frame { v: 1, s: "runner", t: "exec", line } to guest channel', async () => {
    setupIpc();

    const result = await mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, {
      line: 'tpi-run test',
    });
    expect(result).toBeDefined();
    expect(sentFrames).toHaveLength(1);
    expect(sentFrames[0]).toEqual(
      expect.objectContaining({
        v: 1,
        s: 'runner',
        t: 'exec',
        line: 'tpi-run test',
      }),
    );
  });

  it('rejects concurrent exec with "ocupado" when an exec is already in flight', async () => {
    setupIpc();

    // First exec starts and remains in flight (not done yet)
    await mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'tpi-run build' });

    // Second exec immediately attempted
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'ls' }),
    ).rejects.toThrow(/ocupado/i);

    expect(sentFrames).toHaveLength(1);

    // Guest finishes the first execution
    messageListeners.forEach((l) => {
      l({
        v: 1,
        s: 'runner',
        t: 'exec-done',
        execId: 'exec-1',
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      });
    });

    // Now a subsequent exec is allowed
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'ls' }),
    ).resolves.not.toThrow();
    expect(sentFrames).toHaveLength(2);
  });

  it('enforces rate limit of 2 exec/s', async () => {
    setupIpc();

    // 1st exec
    await mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'cmd 1' });
    messageListeners.forEach((l) => {
      l({
        v: 1,
        s: 'runner',
        t: 'exec-done',
        execId: '1',
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      });
    });

    // 2nd exec within same second
    await mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'cmd 2' });
    messageListeners.forEach((l) => {
      l({
        v: 1,
        s: 'runner',
        t: 'exec-done',
        execId: '2',
        exitCode: 0,
        terminatedBy: 'EXIT',
        truncated: false,
      });
    });

    // 3rd exec within same second -> rate limit rejection
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'cmd 3' }),
    ).rejects.toThrow(/rate limit|too many/i);

    // Advance clock past 1 second window
    vi.advanceTimersByTime(1001);

    // Now it succeeds
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'cmd 4' }),
    ).resolves.not.toThrow();
  });

  it('validates and sends cancel frame { v: 1, s: "runner", t: "cancel", execId }', async () => {
    setupIpc();

    // Invalid cancel payload
    await expect(mockBus.invoke(IPC_CHANNELS.workbenchTerminalCancel, {})).rejects.toThrow();
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalCancel, { execId: '' }),
    ).rejects.toThrow();
    await expect(
      mockBus.invoke(IPC_CHANNELS.workbenchTerminalCancel, { execId: 'bad\nid' }),
    ).rejects.toThrow();

    // Valid cancel payload
    await mockBus.invoke(IPC_CHANNELS.workbenchTerminalCancel, { execId: 'exec-123' });
    expect(sentFrames).toContainEqual(
      expect.objectContaining({
        v: 1,
        s: 'runner',
        t: 'cancel',
        execId: 'exec-123',
      }),
    );
  });

  it('forwards only whitelisted frames (exec-output, exec-done) to workbench:output', async () => {
    setupIpc();

    // Trigger getChannel to subscribe listener
    await mockBus.invoke(IPC_CHANNELS.workbenchTerminalExec, { line: 'ls' });

    // Send unknown / non-whitelisted frames from guest
    messageListeners.forEach((l) => {
      l({ v: 1, s: 'runner', t: 'other-frame', data: 'ignored' });
      l({ v: 1, s: 'sys', t: 'exec-output', data: 'wrong stream' });
      l({ v: 1, s: 'runner', t: 'run-output', data: 'legacy run' });
      l({ not: 'even a frame' });
    });

    expect(
      mockBus.broadcasts.filter((b) => b.channel === IPC_CHANNELS.workbenchOutput),
    ).toHaveLength(0);

    // Send whitelisted exec-output
    const outFrame = {
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-1',
      stream: 'stdout',
      data: 'file1.txt\n',
    };
    messageListeners.forEach((l) => {
      l(outFrame);
    });

    // Send whitelisted exec-done
    const doneFrame = {
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: 'exec-1',
      exitCode: 0,
      terminatedBy: 'EXIT',
      truncated: false,
    };
    messageListeners.forEach((l) => {
      l(doneFrame);
    });

    const outputs = mockBus.broadcasts.filter((b) => b.channel === IPC_CHANNELS.workbenchOutput);
    expect(outputs).toHaveLength(2);
    expect(outputs[0]?.payload).toEqual(outFrame);
    expect(outputs[1]?.payload).toEqual(doneFrame);
  });
});
