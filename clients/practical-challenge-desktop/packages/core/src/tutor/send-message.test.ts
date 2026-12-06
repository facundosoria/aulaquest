import { describe, expect, it, vi } from 'vitest';
import type { TutorRequest } from '../ports/ai-tutor';
import { createFakeTime } from '../testing/fakes';
import { createFakeAiTutor } from '../testing/fake-ai-tutor';
import { createTutorConversation } from './send-message';
import { TutorError } from './tutor-errors';

function setup(
  mode: 'completed' | 'blocked' | 'unavailable' | 'timeout' | 'rate-limited' = 'completed',
) {
  const time = createFakeTime();
  const api = createFakeAiTutor({ mode, schedule: time.schedule, delayMs: 100 });
  let id = 0;
  const chat = createTutorConversation({ api, newRequestId: () => `request-${++id}` });
  chat.setSession('session-a');
  return { chat, api, time };
}

describe('tutor conversation', () => {
  it('keeps the original ID while an uncertain result is explicitly recovered', async () => {
    const ask = vi
      .fn()
      .mockRejectedValueOnce(new TutorError('result-uncertain'))
      .mockResolvedValue({
        message: 'Recovered',
        state: 'completed',
        conversationId: 'conversation',
      });
    const newRequestId = vi.fn().mockReturnValue('original-id');
    const chat = createTutorConversation({
      api: {
        ask,
        openConversation: () => Promise.resolve({}),
        listMaterials: () => Promise.resolve([]),
      },
      newRequestId,
    });
    chat.setSession('session');
    expect(await chat.send('Original question')).toBe(false);
    expect(await chat.send('Another question')).toBe(false);
    expect(ask).toHaveBeenCalledTimes(1);
    chat.setOnline(false);
    expect(await chat.retry()).toBe(false);
    chat.setOnline(true);
    expect(await chat.send('Another question')).toBe(false);
    expect(await chat.retry()).toBe(true);
    expect(ask.mock.calls[1]).toEqual(ask.mock.calls[0]);
    expect(newRequestId).toHaveBeenCalledTimes(1);
    expect(chat.get().messages).toHaveLength(2);
  });
  it('publishes a trimmed question immediately and a complete answer after the delay', async () => {
    const { chat, api, time } = setup();
    const listener = vi.fn();
    const unsubscribe = chat.subscribe(listener);
    const sending = chat.send('  Where should I start?  ');
    expect(chat.get()).toMatchObject({ status: 'waiting', messages: [{ role: 'user' }] });
    expect(api.requests[0]).toEqual({
      sessionId: 'session-a',
      clientRequestId: 'request-1',
      message: 'Where should I start?',
    });
    time.advance(100);
    expect(await sending).toBe(true);
    expect(chat.get()).toMatchObject({
      status: 'completed',
      messages: [{ role: 'user' }, { role: 'assistant' }],
    });
    expect(listener).toHaveBeenCalledTimes(2);
    unsubscribe();
    chat.setOnline(false);
    expect(listener).toHaveBeenCalledTimes(2);
  });

  it('ignores a double send while preserving the pending question', async () => {
    const { chat, api, time } = setup();
    const sending = chat.send('First');
    expect(await chat.send('Second')).toBe(false);
    expect(await chat.retry()).toBe(false);
    expect(api.requests).toHaveLength(1);
    expect(chat.get().status).toBe('waiting');
    time.advance(100);
    await sending;
  });

  it.each(['', '   ', 'x'.repeat(2001)])(
    'rejects invalid input before calling the adapter',
    async (message) => {
      const { chat, api } = setup();
      expect(await chat.send(message)).toBe(false);
      expect(chat.get().failure?.code).toBe('invalid-message');
      expect(api.requests).toHaveLength(0);
      expect(chat.get().messages).toHaveLength(0);
    },
  );

  it.each(['offline', 'session-ended'] as const)('refuses sends when %s', async (code) => {
    const { chat, api } = setup();
    if (code === 'offline') chat.setOnline(false);
    else chat.setSession(undefined);
    expect(await chat.send('Question')).toBe(false);
    expect(chat.get().failure?.code).toBe(code);
    expect(api.requests).toHaveLength(0);
  });

  it.each(['blocked', 'unavailable'] as const)(
    'preserves a %s application response',
    async (mode) => {
      const { chat, time } = setup(mode);
      const sending = chat.send('Question');
      time.advance(100);
      expect(await sending).toBe(true);
      expect(chat.get().status).toBe(mode);
      expect(await chat.retry()).toBe(false);
    },
  );

  it('retries an uncertain timeout with the same ID and without duplicating the question', async () => {
    const { chat, api, time } = setup('timeout');
    const sending = chat.send('Question');
    time.advance(100);
    expect(await sending).toBe(false);
    expect(chat.get().failure).toMatchObject({ code: 'timeout', retryable: true });
    chat.setOnline(false);
    expect(await chat.retry()).toBe(false);
    chat.setOnline(true);
    api.mode = 'completed';
    const retry = chat.retry();
    time.advance(100);
    expect(await retry).toBe(true);
    expect(api.requests[1]).toEqual(api.requests[0]);
    expect(chat.get().messages).toHaveLength(2);
  });

  it('keeps quota metadata and does not retry automatically', async () => {
    const { chat, api, time } = setup('rate-limited');
    const sending = chat.send('Question');
    time.advance(100);
    await sending;
    expect(chat.get().failure).toMatchObject({ code: 'rate-limited', retryAfterSec: 30 });
    expect(api.requests).toHaveLength(1);
    expect(chat.get().messages).toHaveLength(1);
  });

  it.each([undefined, 'session-b'])('drops late replies after switching to %s', async (session) => {
    const { chat, time } = setup();
    const old = chat.send('Old question');
    chat.setSession(session);
    const next = session === undefined ? undefined : chat.send('New question');
    time.advance(100);
    expect(await old).toBe(false);
    if (next !== undefined) expect(await next).toBe(true);
    expect(chat.get().messages.some((m) => m.content === 'Old question')).toBe(false);
  });

  it('preserves history for the same session and assigns a new ID to a new question', async () => {
    const { chat, api, time } = setup();
    for (const question of ['First', 'Second']) {
      const sending = chat.send(question);
      time.advance(100);
      await sending;
      chat.setSession('session-a');
    }
    expect(chat.get().messages).toHaveLength(4);
    expect(api.requests.map((r) => r.clientRequestId)).toEqual(['request-1', 'request-2']);
  });

  it('does not expose adapter exception text and ignores late failures', async () => {
    let reject: (error: unknown) => void = () => undefined;
    const chat = createTutorConversation({
      api: {
        openConversation: () => Promise.resolve({}),
        listMaterials: () => Promise.resolve([]),
        ask: () =>
          new Promise((_resolve, fail) => {
            reject = fail;
          }),
      },
      newRequestId: () => 'id',
    });
    chat.setSession('a');
    const first = chat.send('Question');
    reject(new Error('secret upstream detail'));
    await first;
    expect(chat.get().failure).toMatchObject({ code: 'unknown', retryable: false });
    expect(JSON.stringify(chat.get())).not.toContain('secret');
    expect(await chat.retry()).toBe(false);
    const second = chat.send('Question');
    chat.setSession(undefined);
    reject(new TutorError('denied'));
    expect(await second).toBe(false);
    expect(chat.get().status).toBe('idle');
  });
});

describe('tutor welcome message', () => {
  const welcomeSetup = (welcome: string | null = 'Hello!\nAsk me anything.') => {
    const api = createFakeAiTutor();
    api.welcomeMessage = welcome ?? undefined;
    const warn = vi.fn();
    const chat = createTutorConversation({ api, newRequestId: () => 'id', warn });
    chat.setSession('session-a');
    return { api, chat, warn };
  };

  it('seeds the welcome as the first tutor message and stores the conversation id', async () => {
    const { chat, api } = welcomeSetup();
    await chat.open();
    expect(chat.get().messages).toEqual([
      { role: 'assistant', content: 'Hello!\nAsk me anything.' },
    ]);
    expect(chat.get().conversationId).toBe('00000000-0000-4000-8000-000000000001');
    expect(api.openedSessions).toEqual(['session-a']);
  });

  it('calls the platform once per session even when open is requested repeatedly', async () => {
    const { chat, api } = welcomeSetup();
    await Promise.all([chat.open(), chat.open()]);
    await chat.open();
    expect(api.openedSessions).toHaveLength(1);
    expect(chat.get().messages).toHaveLength(1);
  });

  it('opens again after the session changes', async () => {
    const { chat, api } = welcomeSetup();
    await chat.open();
    chat.setSession('session-b');
    await chat.open();
    expect(api.openedSessions).toEqual(['session-a', 'session-b']);
    expect(chat.get().messages).toHaveLength(1);
  });

  it('adds no message when the platform returns no welcome', async () => {
    const { chat } = welcomeSetup(null);
    await chat.open();
    expect(chat.get().messages).toEqual([]);
  });

  it('swallows a failed open: warns, no failure state, chat still works', async () => {
    const { chat, api, warn } = welcomeSetup();
    api.failOpen = true;
    await chat.open();
    expect(warn).toHaveBeenCalledTimes(1);
    expect(chat.get()).toMatchObject({ status: 'idle', failure: undefined, messages: [] });
    expect(await chat.send('Question')).toBe(true);
  });

  it('does not call the platform without a session or when the tutor is disabled', async () => {
    const api = createFakeAiTutor();
    const chat = createTutorConversation({ api, newRequestId: () => 'id' });
    await chat.open();
    chat.setSession('session-a', false);
    await chat.open();
    expect(api.openedSessions).toEqual([]);
  });

  it('ignores a late welcome from a replaced session', async () => {
    let resolve: (value: { welcomeMessage: string }) => void = () => undefined;
    const api = {
      ...createFakeAiTutor(),
      openConversation: () =>
        new Promise<{ welcomeMessage: string }>((r) => {
          resolve = r;
        }),
    };
    const chat = createTutorConversation({ api, newRequestId: () => 'id' });
    chat.setSession('session-a');
    const opening = chat.open();
    chat.setSession('session-b');
    resolve({ welcomeMessage: 'stale' });
    await opening;
    expect(chat.get().messages).toEqual([]);
  });

  it('keeps the welcome first when the student sends after it', async () => {
    const { chat } = welcomeSetup('Welcome');
    await chat.open();
    await chat.send('Question');
    expect(chat.get().messages.map((m) => m.role)).toEqual(['assistant', 'user', 'assistant']);
  });
});

describe('fake tutor', () => {
  it('responds immediately by default and keeps input as plain text', async () => {
    const api = createFakeAiTutor();
    const request = { sessionId: 'a', clientRequestId: 'id', message: '<script>test</script>' };
    expect(await api.ask(request)).toMatchObject({ state: 'completed' });
    expect(api.requests[0]?.message).toBe(request.message);
  });

  it('requires an injected scheduler for a delay', () => {
    expect(() => createFakeAiTutor({ delayMs: 1 })).toThrow();
    expect(() => createFakeAiTutor({ delayMs: -1 })).toThrow();
  });
});

describe('tutor material selection', () => {
  const MATERIAL = [
    { id: 'doc-1', name: 'Unit 1 slides' },
    { id: 'doc-2', name: 'Lab guide' },
    { id: 'doc-3', name: 'Previous unit' },
  ];

  async function opened(
    configure: (api: ReturnType<typeof createFakeAiTutor>) => void = () => undefined,
  ) {
    const api = createFakeAiTutor();
    api.materials = MATERIAL;
    configure(api);
    let id = 0;
    const chat = createTutorConversation({ api, newRequestId: () => `request-${++id}` });
    chat.setSession('session-a');
    await chat.open();
    await vi.waitFor(() => {
      expect(chat.get().materials.length > 0 || api.failMaterials).toBe(true);
    });
    return { chat, api };
  }

  it('lists the material when the chat opens, with nothing selected', async () => {
    const { chat } = await opened();
    expect(chat.get().materials).toEqual(MATERIAL);
    expect(chat.get().selectedMaterialIds).toEqual([]);
  });

  it('never makes a question wait for the material list', async () => {
    const api = createFakeAiTutor();
    api.listMaterials = () => new Promise(() => undefined);
    const chat = createTutorConversation({ api, newRequestId: () => 'request-1' });
    chat.setSession('session-a');
    await chat.open();
    expect(await chat.send('Where do I start?')).toBe(true);
    expect(chat.get().materials).toEqual([]);
  });

  it('keeps working without a selector when the list fails', async () => {
    const warn = vi.fn();
    const api = createFakeAiTutor();
    api.failMaterials = true;
    const chat = createTutorConversation({ api, newRequestId: () => 'request-1', warn });
    chat.setSession('session-a');
    await chat.open();
    await vi.waitFor(() => {
      expect(warn).toHaveBeenCalled();
    });
    expect(chat.get().materials).toEqual([]);
    expect(await chat.send('Hello')).toBe(true);
  });

  it('requests the list once per session', async () => {
    const api = createFakeAiTutor();
    const listMaterials = vi.spyOn(api, 'listMaterials');
    const chat = createTutorConversation({ api, newRequestId: () => 'request-1' });
    chat.setSession('session-a');
    await chat.open();
    await chat.open();
    expect(listMaterials).toHaveBeenCalledTimes(1);
    chat.setSession('session-b');
    await chat.open();
    expect(listMaterials).toHaveBeenCalledTimes(2);
  });

  it('ignores a late list from a replaced session', async () => {
    let resolve: (value: typeof MATERIAL) => void = () => undefined;
    const api = createFakeAiTutor();
    api.listMaterials = () =>
      new Promise((r) => {
        resolve = r;
      });
    const chat = createTutorConversation({ api, newRequestId: () => 'id' });
    chat.setSession('session-a');
    await chat.open();
    chat.setSession('session-b');
    resolve(MATERIAL);
    await Promise.resolve();
    expect(chat.get().materials).toEqual([]);
  });

  it('keeps only listed ids, without duplicates, and goes back to all with an empty list', async () => {
    const { chat } = await opened();
    chat.selectMaterials(['doc-2', 'unknown', 'doc-2', 'doc-1']);
    expect(chat.get().selectedMaterialIds).toEqual(['doc-2', 'doc-1']);
    chat.selectMaterials([]);
    expect(chat.get().selectedMaterialIds).toEqual([]);
  });

  it('caps the selection at 100 ids', async () => {
    const many = Array.from({ length: 120 }, (_, index) => ({
      id: `doc-${index}`,
      name: `Doc ${index}`,
    }));
    const { chat } = await opened((api) => {
      api.materials = many;
    });
    chat.selectMaterials(many.map((item) => item.id));
    expect(chat.get().selectedMaterialIds).toHaveLength(100);
  });

  it('sends the chosen material with every question and nothing when none is chosen', async () => {
    const { chat, api } = await opened();
    expect(await chat.send('First')).toBe(true);
    chat.selectMaterials(['doc-1', 'doc-3']);
    expect(await chat.send('Second')).toBe(true);
    expect(await chat.send('Third')).toBe(true);
    expect(api.requests[0]).not.toHaveProperty('documentIds');
    expect(api.requests[1]?.documentIds).toEqual(['doc-1', 'doc-3']);
    expect(api.requests[2]?.documentIds).toEqual(['doc-1', 'doc-3']);
  });

  it('retries an uncertain question with the selection it was sent with', async () => {
    const ask = vi
      .fn()
      .mockRejectedValueOnce(new TutorError('timeout'))
      .mockResolvedValue({ message: 'Ok', state: 'completed', conversationId: 'c' });
    const api = { ...createFakeAiTutor(), ask, listMaterials: () => Promise.resolve(MATERIAL) };
    const chat = createTutorConversation({ api, newRequestId: () => 'request-1' });
    chat.setSession('session-a');
    await chat.open();
    await vi.waitFor(() => {
      expect(chat.get().materials).toHaveLength(3);
    });
    chat.selectMaterials(['doc-1']);
    expect(await chat.send('Question')).toBe(false);
    chat.selectMaterials(['doc-2']);
    expect(await chat.retry()).toBe(true);
    expect(ask.mock.calls[1]).toEqual(ask.mock.calls[0]);
    expect((ask.mock.calls[1]?.[0] as TutorRequest).documentIds).toEqual(['doc-1']);
  });

  it('takes a question back out of the chat when the selection is rejected', async () => {
    const ask = vi.fn().mockRejectedValue(new TutorError('invalid-selection'));
    const api = { ...createFakeAiTutor(), ask, listMaterials: () => Promise.resolve(MATERIAL) };
    const chat = createTutorConversation({ api, newRequestId: () => 'request-1' });
    chat.setSession('session-a');
    await chat.open();
    expect(await chat.send('Question')).toBe(false);
    expect(chat.get()).toMatchObject({
      status: 'error',
      messages: [],
      failure: { code: 'invalid-selection', retryable: false },
    });
    expect(await chat.retry()).toBe(false);
  });

  it('forgets the list and the selection when the session changes or the tutor is disabled', async () => {
    const { chat } = await opened();
    chat.selectMaterials(['doc-1']);
    chat.setSession('session-b');
    expect(chat.get()).toMatchObject({ materials: [], selectedMaterialIds: [] });
    chat.setSession('session-c', 'NONE');
    expect(chat.get()).toMatchObject({
      status: 'disabled',
      materials: [],
      selectedMaterialIds: [],
    });
    chat.setSession(undefined);
    expect(chat.get()).toMatchObject({ materials: [], selectedMaterialIds: [] });
  });
});
