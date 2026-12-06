/* eslint-disable @typescript-eslint/require-await -- Async test doubles preserve their port contracts. */
import { describe, expect, it, vi } from 'vitest';

import type { AttachedProcess, AttachRequest } from '@tpi/core';
import type { AgentSnapshotStore, EditorSealOutcome } from '@tpi/agent';

import { createTelemetryAgentHost, EDITOR_SEAL_TIMEOUT_MS } from './telemetry-agent-host';

const SESSION_ID = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

/** A child that answers the bootstrap with the session the test chooses. */
class ScriptedAgent implements AttachedProcess {
  readonly writes: string[] = [];
  /** Answer of the fixed deadline command; an unanswered request keeps it pending. */
  sealOutcome: unknown = { kind: 'sealed', dirtyBefore: 1 };
  sealSilent = false;
  private finish!: (result: { readonly exitCode: number | null }) => void;
  readonly done = new Promise<{ readonly exitCode: number | null }>((resolve) => {
    this.finish = resolve;
  });

  constructor(
    readonly request: AttachRequest,
    private readonly readySessionId: string,
  ) {}

  write(text: string): void {
    this.writes.push(text);
    const frame = JSON.parse(text) as { t?: string; sessionId?: string; requestId?: string };
    if (frame.t === 'bootstrap') {
      this.emit({ t: 'ready', sessionId: this.readySessionId });
    } else if (frame.t === 'capture' && frame.requestId !== undefined) {
      this.emit({ t: 'capture-result', requestId: frame.requestId, ok: true });
    } else if (frame.t === 'flush' && frame.requestId !== undefined) {
      this.emit({ t: 'flush-result', requestId: frame.requestId, ok: true });
    } else if (frame.t === 'seal-editor' && frame.requestId !== undefined && !this.sealSilent) {
      this.emit({ t: 'seal-result', requestId: frame.requestId, outcome: this.sealOutcome });
    } else if (frame.t === 'shutdown') {
      this.emit({ t: 'stopped', queuedEvents: 0 });
    }
  }

  emit(value: unknown): void {
    this.request.onStdout(`${JSON.stringify(value)}\n`);
  }

  endInput(): void {
    this.finish({ exitCode: 0 });
  }

  stop(): void {
    this.finish({ exitCode: 0 });
  }
}

function snapshotStore(): AgentSnapshotStore {
  return {
    load: async () => undefined,
    save: async () => undefined,
    clear: async () => undefined,
  };
}

function hostWith(readySessionId: string, onWarning = vi.fn()) {
  const children: ScriptedAgent[] = [];
  const host = createTelemetryAgentHost({
    engine: {
      attachProcess: async (request: AttachRequest) => {
        const child = new ScriptedAgent(request, readySessionId);
        children.push(child);
        return child;
      },
    },
    snapshots: snapshotStore(),
    transport: {
      sendBatch: async () => {
        throw new Error('unexpected');
      },
      isReachable: async () => false,
    },
    credentials: async (sessionId) => ({
      sessionId,
      keyId: 'f'.repeat(64),
      privateKeyPkcs8Base64: 'private-key-der',
      heartbeatIntervalSec: 20,
      limits: { maxBatchBytes: 1_048_576, maxEventsPerBatch: 10, maxPayloadBytes: 262_144 },
    }),
    onWarning,
  });
  return { host, children, onWarning };
}

describe('telemetry agent control frames', () => {
  it('warns about a control frame without a type and keeps the agent running', async () => {
    const { host, children, onWarning } = hostWith(SESSION_ID);
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });

    children[0]?.emit({ payload: 'no type' });

    expect(onWarning).toHaveBeenCalledWith('The telemetry agent sent an invalid control frame.');
    expect(host.running).toBe(true);
    await host.stop(SESSION_ID);
  });

  it('refuses to start when the agent reports readiness for another session', async () => {
    const { host } = hostWith('11111111-2222-4333-8444-555555555555');

    await expect(host.start({ sessionId: SESSION_ID, containerId: 'container-1' })).rejects.toThrow(
      'telemetry-agent-session-mismatch',
    );
    expect(host.running).toBe(false);
  });

  it('starts when the agent reports readiness for its own session', async () => {
    const { host } = hostWith(SESSION_ID);
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    expect(host.running).toBe(true);
    await host.stop(SESSION_ID);
  });
});

describe('deadline save-and-lock command', () => {
  it('sends only the fixed command frame and reports the editor acknowledgement', async () => {
    const { host, children } = hostWith(SESSION_ID);
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });

    await expect(host.sealEditor(SESSION_ID)).resolves.toEqual({ kind: 'sealed', dirtyBefore: 1 });

    const frames = (children[0]?.writes ?? []).map(
      (text) => JSON.parse(text) as Record<string, unknown>,
    );
    const command = frames.find((frame) => frame['t'] === 'seal-editor');
    expect(Object.keys(command ?? {}).sort()).toEqual(['requestId', 't']);
    await host.stop(SESSION_ID);
  });

  it('is no editor when there is no running agent for the session', async () => {
    const { host } = hostWith(SESSION_ID);
    await expect(host.sealEditor(SESSION_ID)).resolves.toBeUndefined();

    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    await expect(host.sealEditor('d9428888-122b-4a3b-8b5a-55b1e3f6a104')).resolves.toBeUndefined();
    await host.stop(SESSION_ID);
  });

  it('keeps an editor that does not answer pending until the seal bound, and calls it unacknowledged', async () => {
    vi.useFakeTimers();
    try {
      const { host, children } = hostWith(SESSION_ID);
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
      const child = children[0];
      if (child === undefined) throw new Error('agent process did not start');
      child.sealSilent = true;
      let settled: EditorSealOutcome | undefined;
      void host.sealEditor(SESSION_ID).then((outcome) => (settled = outcome));

      await vi.advanceTimersByTimeAsync(EDITOR_SEAL_TIMEOUT_MS - 1_000);
      expect(settled).toBeUndefined();
      await vi.advanceTimersByTimeAsync(2_000);
      expect(settled).toEqual({ kind: 'unacknowledged' });
    } finally {
      vi.useRealTimers();
    }
  });

  it('never reports an invalid or partial editor answer as a seal', async () => {
    const { host, children } = hostWith(SESSION_ID);
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    const child = children[0];
    if (child === undefined) throw new Error('agent process did not start');

    for (const outcome of [
      { kind: 'sealed' },
      { kind: 'sealed', dirtyBefore: -1 },
      { kind: 'unsaved', dirtyBefore: 2 },
      { kind: 'unknown' },
      null,
    ]) {
      child.sealOutcome = outcome;
      await expect(host.sealEditor(SESSION_ID)).resolves.toEqual({ kind: 'unacknowledged' });
    }

    child.sealOutcome = { kind: 'unsaved', dirtyBefore: 2, dirtyAfter: 1 };
    await expect(host.sealEditor(SESSION_ID)).resolves.toEqual({
      kind: 'unsaved',
      dirtyBefore: 2,
      dirtyAfter: 1,
    });
    await host.stop(SESSION_ID);
  });
});
