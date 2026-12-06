import { describe, expect, it } from 'vitest';
import { TutorError, type TutorErrorCode } from '@tpi/core';
import {
  createFakeAiTutor as createCoreFakeAiTutor,
  type FakeAiTutor,
} from '../../../../packages/core/src/testing/fake-ai-tutor';
import { IPC_CHANNELS, type TutorView } from '../shared/ipc';
import { createTutorController } from './tutor-controller';
import { registerWorkbenchTutorIpc, type PairedSessionLike } from './tutor-ipc';
import { createTutorSessionSync, type TutorSessionSource } from './tutor-session-sync';

function createFakeAiTutor(options?: Parameters<typeof createCoreFakeAiTutor>[0]): FakeAiTutor {
  const fake = createCoreFakeAiTutor(options);
  const origAsk = fake.ask.bind(fake);
  fake.ask = async (req) => {
    try {
      return await origAsk(req);
    } catch (err: unknown) {
      if (err && typeof err === 'object' && 'code' in err) {
        const errorRecord = err as { code: unknown; retryAfterSec?: unknown };
        if (typeof errorRecord.code === 'string') {
          const retryAfter =
            typeof errorRecord.retryAfterSec === 'number' ? errorRecord.retryAfterSec : undefined;
          throw new TutorError(errorRecord.code as TutorErrorCode, retryAfter);
        }
      }
      throw err;
    }
  };
  return fake;
}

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

describe('workbench tutor IPC wiring (tutor-ipc)', () => {
  it('integrates VM policy, submission freeze, and a fresh next session fail-closed', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    let view: { kind: string; sessionId?: string } = { kind: 'unpaired' };
    let stored: { sessionId: string; aiPolicy?: string } | undefined;
    const listeners = new Set<() => void>();
    const pairedSession: TutorSessionSource & PairedSessionLike = {
      view: () => view,
      pairedSession: () => Promise.resolve(stored),
      onChange: (listener) => {
        listeners.add(listener);
        return () => listeners.delete(listener);
      },
    };
    const sync = createTutorSessionSync(pairedSession, tutor);
    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      isSubmissionFrozen: () => sync.isCurrentSessionFrozen(),
      executionRuntime: 'vm',
    });

    const pair = async (sessionId: string, aiPolicy?: string): Promise<void> => {
      view = { kind: 'active', sessionId };
      stored = { sessionId, ...(aiPolicy === undefined ? {} : { aiPolicy }) };
      listeners.forEach((listener) => {
        listener();
      });
      await Promise.resolve();
      await Promise.resolve();
    };
    const send = () =>
      mock.invoke(IPC_CHANNELS.workbenchTutor, {
        action: 'send',
        message: 'Question',
      }) as Promise<TutorView>;

    await pair('allowed', 'SOCRATIC_TUTOR');
    expect((await send()).status).toBe('completed');
    expect(fakeApi.requests.at(-1)?.sessionId).toBe('allowed');

    await pair('other-policy', 'NONE');
    expect((await send()).status).toBe('error');
    expect(fakeApi.requests).toHaveLength(1);
    await pair('missing-policy');
    expect((await send()).status).toBe('error');
    expect(fakeApi.requests).toHaveLength(1);

    await pair('submitted', 'SOCRATIC_TUTOR');
    sync.freezeCurrentSession();
    expect(sync.isCurrentSessionFrozen()).toBe(true);
    expect((await send()).status).toBe('closed');
    expect(fakeApi.requests).toHaveLength(1);

    view = { kind: 'unpaired' };
    stored = undefined;
    listeners.forEach((listener) => {
      listener();
    });
    await pair('next', 'SOCRATIC_TUTOR');
    expect(sync.isCurrentSessionFrozen()).toBe(false);
    expect((await send()).status).toBe('completed');
    expect(fakeApi.requests.at(-1)?.sessionId).toBe('next');
  });

  it('does not register workbench:tutor or workbench:tutor-changed when executionRuntime is docker', () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };

    const unsub = registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'docker',
    });

    expect(unsub).toBeUndefined();
    expect(mock.handlers.has(IPC_CHANNELS.workbenchTutor)).toBe(false);
  });

  it('registers workbench:tutor and broadcasts workbench:tutor-changed on VM runtime', () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    let reqCount = 0;
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => `req-${++reqCount}` });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };

    tutor.setSession('s1', 'SOCRATIC_TUTOR');

    const unsub = registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    expect(unsub).toBeDefined();
    expect(mock.handlers.has(IPC_CHANNELS.workbenchTutor)).toBe(true);
  });

  it('takes the session id from pairedSession, NEVER from the command payload', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    let reqCount = 0;
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => `req-${++reqCount}` });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 'trusted-session' }),
    };

    tutor.setSession('trusted-session', 'SOCRATIC_TUTOR');

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    // Send a payload attempting to supply or override sessionId: should be rejected by tutor-controller
    // if payload contains extra properties, or even if clean, it must use trusted-session.
    const res = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'Hello tutor',
      sessionId: 'hacker-session',
    })) as TutorView;

    // Because extra keys are rejected with TutorError('denied'), it maps to error view
    expect(res.status).toBe('error');
    expect(res.failure?.code).toBe('denied');

    // Now send clean command; verify request sent to fakeApi used trusted-session
    const validRes = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'Legitimate question',
    })) as TutorView;

    expect(validRes.status).toBe('completed');
    expect(fakeApi.requests.at(-1)?.sessionId).toBe('trusted-session');
  });

  it('returns closed without active session or when submission is frozen (never throws to renderer)', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    let sessionKind = 'idle';
    let isFrozen = false;

    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: sessionKind, sessionId: sessionKind === 'active' ? 's1' : undefined }),
    };

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      isSubmissionFrozen: () => isFrozen,
      executionRuntime: 'vm',
    });

    // 1. Session idle
    const resIdle = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'test',
    })) as TutorView;
    expect(resIdle).toEqual({
      status: 'closed',
      messages: [],
      retryOnly: false,
    });

    // 2. Session active but submission frozen
    sessionKind = 'active';
    isFrozen = true;
    const resFrozen = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'test',
    })) as TutorView;
    expect(resFrozen).toEqual({
      status: 'closed',
      messages: [],
      retryOnly: false,
    });
  });

  it('maps TutorError to a TutorView with status "error" and failure {code, retryable} without error message text', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };
    tutor.setSession('s1', 'SOCRATIC_TUTOR');

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    // Sending invalid payload (e.g. invalid action) throws TutorError('denied')
    const res = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'invalid-action',
    })) as TutorView;

    expect(res.status).toBe('error');
    expect(res.failure).toBeDefined();
    expect(res.failure?.code).toBe('denied');
    expect(res.failure?.retryable).toBe(false);
    expect((res.failure as Record<string, unknown>)['message']).toBeUndefined();
  });

  it('broadcasts workbench:tutor-changed on tutor state changes', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor();
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };
    tutor.setSession('s1', 'SOCRATIC_TUTOR');

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    expect(mock.broadcasts).toHaveLength(0);

    // Sending a message triggers waiting then completed
    await mock.invoke(IPC_CHANNELS.workbenchTutor, { action: 'send', message: 'Hi' });

    // Broadcasts should contain tutor changes
    const tutorBroadcasts = mock.broadcasts.filter(
      (b) => b.channel === IPC_CHANNELS.workbenchTutorChanged,
    );
    expect(tutorBroadcasts.length).toBeGreaterThan(0);
    const lastBroadcast = tutorBroadcasts.at(-1)?.payload as TutorView;
    expect(lastBroadcast.status).toBe('completed');
  });

  it('integration with createFakeAiTutor: send -> waiting -> completed', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor({ mode: 'completed' });
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };
    tutor.setSession('s1', 'SOCRATIC_TUTOR');

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    const res = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'Help me',
    })) as TutorView;

    expect(res.status).toBe('completed');
    expect(res.messages).toHaveLength(2);
    expect(res.messages[0]).toEqual({ role: 'user', content: 'Help me' });
    expect(res.messages[1]?.role).toBe('assistant');

    const waitingBroadcast = mock.broadcasts.find(
      (b) => (b.payload as TutorView).status === 'waiting',
    );
    expect(waitingBroadcast).toBeDefined();
  });

  it('integration with createFakeAiTutor: rate-limited retryAfterSec 30', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor({ mode: 'rate-limited' });
    const tutor = createTutorController({ api: fakeApi, newRequestId: () => 'req-1' });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };
    tutor.setSession('s1', 'SOCRATIC_TUTOR');

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    const res = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'Help me',
    })) as TutorView;

    expect(res.status).toBe('error');
    expect(res.failure).toEqual({
      code: 'rate-limited',
      retryable: true,
      retryAfterSec: 30,
    });
    expect(res.retryOnly).toBe(false);
  });

  it('integration with createFakeAiTutor: timeout -> retry with same clientRequestId', async () => {
    const mock = createMockBus();
    const fakeApi = createFakeAiTutor({ mode: 'timeout' });
    let reqCounter = 0;
    const tutor = createTutorController({
      api: fakeApi,
      newRequestId: () => `req-${++reqCounter}`,
    });
    const pairedSession: PairedSessionLike = {
      view: () => ({ kind: 'active', sessionId: 's1' }),
    };
    tutor.setSession('s1', 'SOCRATIC_TUTOR');

    registerWorkbenchTutorIpc({
      bus: mock.bus,
      tutor,
      pairedSession,
      executionRuntime: 'vm',
    });

    const res = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'send',
      message: 'Help me with timeout',
    })) as TutorView;

    expect(res.status).toBe('error');
    expect(res.failure?.code).toBe('timeout');
    expect(res.retryOnly).toBe(true);
    expect(fakeApi.requests).toHaveLength(1);
    const originalReq = fakeApi.requests[0];

    // Now switch fake tutor to completed mode and call retry
    fakeApi.mode = 'completed';
    const retryRes = (await mock.invoke(IPC_CHANNELS.workbenchTutor, {
      action: 'retry',
    })) as TutorView;

    expect(retryRes.status).toBe('completed');
    expect(fakeApi.requests).toHaveLength(2);
    expect(fakeApi.requests[1]).toEqual(originalReq);
  });
});
