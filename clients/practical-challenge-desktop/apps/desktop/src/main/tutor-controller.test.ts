import { describe, expect, it, vi } from 'vitest';
import {
  TutorError,
  type TutorConversationOpening,
  type TutorMaterial,
  type TutorResponse,
} from '@tpi/core';
import { createTutorController, toTutorView } from './tutor-controller';

function setup() {
  const api = {
    listMaterials: vi.fn((): Promise<readonly TutorMaterial[]> => Promise.resolve([])),
    openConversation: vi.fn((): Promise<TutorConversationOpening> => Promise.resolve({})),
    ask: vi.fn((): Promise<TutorResponse> =>
      Promise.resolve({
        state: 'completed',
        message: 'Consider a smaller example.',
        conversationId: 'c1',
      }),
    ),
  };
  const controller = createTutorController({ api, newRequestId: () => 'request-1' });
  controller.setSession('s1', 'SOCRATIC_TUTOR');
  return { controller, api };
}

describe('IDE tutor controller', () => {
  it('takes the session from the trusted host and preserves the conversation on reopen', async () => {
    const { controller, api } = setup();
    await controller.handle('s1', { action: 'send', message: 'Help me think.' });
    expect(api.ask).toHaveBeenCalledWith({
      sessionId: 's1',
      clientRequestId: 'request-1',
      message: 'Help me think.',
    });
    expect(await controller.handle('s1', { action: 'state' })).toMatchObject({
      status: 'completed',
      messages: [
        { role: 'user', content: 'Help me think.' },
        { role: 'assistant', content: 'Consider a smaller example.' },
      ],
    });
  });

  it('seeds the welcome on the first state request and never duplicates it on reopen', async () => {
    const { controller, api } = setup();
    api.openConversation.mockResolvedValue({
      conversationId: 'c0',
      welcomeMessage: 'Welcome!\nAsk away.',
    });
    const first = await controller.handle('s1', { action: 'state' });
    expect(first.messages).toEqual([{ role: 'assistant', content: 'Welcome!\nAsk away.' }]);
    await controller.handle('s1', { action: 'state' });
    const again = await controller.handle('s1', { action: 'state' });
    expect(again.messages).toHaveLength(1);
    expect(api.openConversation).toHaveBeenCalledTimes(1);
    expect(api.openConversation).toHaveBeenCalledWith('s1');
  });

  it('serves the chat without a welcome when opening fails', async () => {
    const { controller, api } = setup();
    api.openConversation.mockRejectedValue(new TutorError('unavailable'));
    const state = await controller.handle('s1', { action: 'state' });
    expect(state).toMatchObject({ messages: [], failure: undefined, status: 'idle' });
    await controller.handle('s1', { action: 'send', message: 'Hi' });
    expect(api.ask).toHaveBeenCalledTimes(1);
  });

  it('does not open a conversation for a disabled tutor', async () => {
    const { controller, api } = setup();
    controller.setSession('s2', 'NONE');
    await controller.handle('s2', { action: 'state' });
    expect(api.openConversation).not.toHaveBeenCalled();
  });

  it.each([
    null,
    [],
    { action: 'send' },
    { action: 'send', message: 1 },
    { action: 'state', sessionId: 's2' },
    { action: 'delete' },
  ])('rejects malformed or augmented commands: %j', async (request) => {
    const { controller, api } = setup();
    await expect(controller.handle('s1', request)).rejects.toThrow();
    expect(api.ask).not.toHaveBeenCalled();
  });

  it('denies a different or ended session and clears its local history', async () => {
    const { controller, api } = setup();
    await expect(controller.handle('s2', { action: 'send', message: 'Hi' })).rejects.toThrow();
    expect(api.ask).not.toHaveBeenCalled();
    await controller.handle('s1', { action: 'send', message: 'Hi' });
    controller.setSession(undefined);
    await expect(controller.handle('s1', { action: 'state' })).rejects.toThrow();
    controller.setSession('s2', 'SOCRATIC_TUTOR');
    expect((await controller.handle('s2', { action: 'state' })).messages).toEqual([]);
  });

  it('exposes waiting to another view and drops a late reply after session loss', async () => {
    const { controller, api } = setup();
    let resolve!: (response: TutorResponse) => void;
    api.ask.mockImplementation(
      () =>
        new Promise((done) => {
          resolve = done;
        }),
    );
    const pending = controller.handle('s1', { action: 'send', message: 'Hi' });
    expect((await controller.handle('s1', { action: 'state' })).status).toBe('waiting');
    await controller.handle('s1', { action: 'send', message: 'Duplicate' });
    expect(api.ask).toHaveBeenCalledTimes(1);
    controller.setSession('s2', 'SOCRATIC_TUTOR');
    resolve({ state: 'completed', message: 'Old reply', conversationId: 'c1' });
    await expect(pending).rejects.toThrow();
    expect((await controller.handle('s2', { action: 'state' })).messages).toEqual([]);
  });

  it('retries the original request without duplicating the student message', async () => {
    const { controller, api } = setup();
    api.ask.mockRejectedValueOnce(new TutorError('timeout'));
    expect(await controller.handle('s1', { action: 'send', message: 'Hi' })).toMatchObject({
      status: 'error',
      failure: { retryable: true },
    });
    const state = await controller.handle('s1', { action: 'retry' });
    expect(api.ask.mock.calls[1]).toEqual(api.ask.mock.calls[0]);
    expect(state.messages).toHaveLength(2);
  });

  describe('toTutorView projection', () => {
    it('drops sessionId and conversationId and projects state fields', () => {
      const view = toTutorView({
        sessionId: 'session-xyz',
        conversationId: 'conv-123',
        online: true,
        status: 'completed',
        messages: [{ role: 'user', content: 'test' }],
        failure: undefined,
        materials: [],
        selectedMaterialIds: [],
      });

      expect(view).toEqual({
        status: 'completed',
        messages: [{ role: 'user', content: 'test' }],
        retryOnly: false,
      });
      expect(view).not.toHaveProperty('sessionId');
      expect(view).not.toHaveProperty('conversationId');
      expect(view).not.toHaveProperty('online');
    });

    it('maps sessionId === undefined to status "closed" with empty messages', () => {
      const view = toTutorView({
        sessionId: undefined,
        conversationId: 'conv-123',
        online: true,
        status: 'completed',
        messages: [
          { role: 'user', content: 'Hello' },
          { role: 'assistant', content: 'World' },
        ],
        failure: undefined,
        materials: [],
        selectedMaterialIds: [],
      });

      expect(view).toEqual({
        status: 'closed',
        messages: [],
        retryOnly: false,
      });
    });

    it('sets retryOnly=true only for timeout, unavailable, and result-uncertain failure codes', () => {
      const retryCodes = ['timeout', 'unavailable', 'result-uncertain'] as const;
      for (const code of retryCodes) {
        const view = toTutorView({
          sessionId: 's1',
          conversationId: 'c1',
          online: true,
          status: 'error',
          messages: [],
          failure: { code, message: 'fail', retryable: true },
          materials: [],
          selectedMaterialIds: [],
        });
        expect(view.retryOnly).toBe(true);
        expect(view.failure).toEqual({ code, retryable: true });
      }

      const nonRetryOnlyCodes = [
        'rate-limited',
        'denied',
        'invalid-message',
        'invalid-response',
        'session-ended',
        'offline',
        'unknown',
      ] as const;
      for (const code of nonRetryOnlyCodes) {
        const view = toTutorView({
          sessionId: 's1',
          conversationId: 'c1',
          online: true,
          status: 'error',
          messages: [],
          failure: { code, message: 'fail', retryable: false, retryAfterSec: 30 },
          materials: [],
          selectedMaterialIds: [],
        });
        expect(view.retryOnly).toBe(false);
        expect(view.failure).toEqual({ code, retryable: false, retryAfterSec: 30 });
      }
    });
  });

  describe('subscribe and change notifications', () => {
    it('subscribes to conversation changes and receives updates', async () => {
      const { controller } = setup();
      const listener = vi.fn();
      const unsubscribe = controller.subscribe(listener);

      await controller.handle('s1', { action: 'send', message: 'Hi' });
      expect(listener).toHaveBeenCalled();

      const callCount = listener.mock.calls.length;
      unsubscribe();
      await controller.handle('s1', { action: 'send', message: 'Another' });
      expect(listener).toHaveBeenCalledTimes(callCount);
    });

    it('emits to subscribers when setSession(undefined) is called', () => {
      const { controller } = setup();
      const listener = vi.fn();
      controller.subscribe(listener);

      controller.setSession(undefined);
      expect(listener).toHaveBeenCalledWith(
        expect.objectContaining({
          sessionId: undefined,
        }),
      );
    });
  });

  describe('handle command validation', () => {
    it.each([null, undefined, [], [1, 2], 'string', 123, true])(
      'rejects non-object or array request: %j',
      async (req) => {
        const { controller } = setup();
        await expect(controller.handle('s1', req)).rejects.toThrow(new TutorError('denied'));
      },
    );

    it.each([
      { action: 'send', extraKey: true },
      { action: 'send', message: 'hi', extraKey: 'foo' },
      { action: 'state', extra: 1 },
      { action: 'retry', foo: 'bar' },
      { action: 'unknown' },
      { action: 123 },
      { action: null },
      {},
    ])('rejects unknown action or extra keys: %j', async (req) => {
      const { controller } = setup();
      await expect(controller.handle('s1', req)).rejects.toThrow(new TutorError('denied'));
    });

    it.each([
      { action: 'send' },
      { action: 'send', message: 123 },
      { action: 'send', message: null },
      { action: 'send', message: {} },
      { action: 'send', message: [] },
      { action: 'send', message: false },
    ])('rejects non-string message in send action: %j', async (req) => {
      const { controller } = setup();
      await expect(controller.handle('s1', req)).rejects.toThrow(new TutorError('invalid-message'));
    });
  });

  describe('disabled tutor AI policy', () => {
    it('sets status to disabled with NONE aiPolicy and cuts off send in main process', async () => {
      const { controller, api } = setup();
      controller.setSession('s1', 'NONE');

      const state = await controller.handle('s1', { action: 'state' });
      expect(state).toMatchObject({
        status: 'disabled',
        failure: {
          code: 'disabled',
          message: 'Este desafío no tiene tutor habilitado.',
          retryable: false,
        },
      });

      await expect(
        controller.handle('s1', { action: 'send', message: 'Can you help?' }),
      ).rejects.toMatchObject({
        code: 'disabled',
        message: 'Este desafío no tiene tutor habilitado.',
      });
      expect(api.ask).not.toHaveBeenCalled();

      await expect(controller.handle('s1', { action: 'retry' })).rejects.toMatchObject({
        code: 'disabled',
      });
      expect(api.ask).not.toHaveBeenCalled();
    });

    it('fails closed for unknown or undefined aiPolicy', async () => {
      const { controller, api } = setup();
      controller.setSession('s1', 'CUSTOM_UNKNOWN_POLICY');

      expect(await controller.handle('s1', { action: 'state' })).toMatchObject({
        status: 'disabled',
      });
      await expect(controller.handle('s1', { action: 'send', message: 'Hello' })).rejects.toThrow();
      expect(api.ask).not.toHaveBeenCalled();

      controller.setSession('s1', undefined);
      expect(await controller.handle('s1', { action: 'state' })).toMatchObject({
        status: 'disabled',
      });
      await expect(controller.handle('s1', { action: 'send', message: 'Hello' })).rejects.toThrow();
    });
  });
});

describe('IDE tutor material selection', () => {
  const MATERIAL = [
    { id: 'doc-1', name: 'Unit 1 slides' },
    { id: 'doc-2', name: 'Lab guide' },
  ];

  async function withMaterial() {
    const ctx = setup();
    ctx.api.listMaterials.mockResolvedValue(MATERIAL);
    await ctx.controller.handle('s1', { action: 'state' });
    await vi.waitFor(async () => {
      expect((await ctx.controller.handle('s1', { action: 'state' })).materials).toHaveLength(2);
    });
    return ctx;
  }

  it('exposes the listed material in the state', async () => {
    const { controller } = await withMaterial();
    expect(await controller.handle('s1', { action: 'state' })).toMatchObject({
      materials: MATERIAL,
      selectedMaterialIds: [],
    });
  });

  it('applies a selection and sends it with the next question', async () => {
    const { controller, api } = await withMaterial();
    const state = await controller.handle('s1', { action: 'select', document_ids: ['doc-2'] });
    expect(state.selectedMaterialIds).toEqual(['doc-2']);
    await controller.handle('s1', { action: 'send', message: 'Help me think.' });
    expect(api.ask).toHaveBeenCalledWith({
      sessionId: 's1',
      clientRequestId: 'request-1',
      message: 'Help me think.',
      documentIds: ['doc-2'],
    });
  });

  it('ignores ids that were not listed', async () => {
    const { controller } = await withMaterial();
    const state = await controller.handle('s1', {
      action: 'select',
      document_ids: ['doc-1', 'forged'],
    });
    expect(state.selectedMaterialIds).toEqual(['doc-1']);
  });

  it.each([
    ['a missing list', { action: 'select' }],
    ['a list that is not an array', { action: 'select', document_ids: 'doc-1' }],
    ['a non-string id', { action: 'select', document_ids: [1] }],
    ['an empty id', { action: 'select', document_ids: [''] }],
    ['an oversized id', { action: 'select', document_ids: ['a'.repeat(129)] }],
    [
      'more than 100 ids',
      { action: 'select', document_ids: Array.from({ length: 101 }, (_, i) => `d${i}`) },
    ],
    ['an extra field', { action: 'select', document_ids: [], sessionId: 'other' }],
    ['a selection on another action', { action: 'state', document_ids: ['doc-1'] }],
  ])('refuses %s', async (_name, request) => {
    const { controller } = await withMaterial();
    await expect(controller.handle('s1', request)).rejects.toMatchObject({ code: 'denied' });
  });

  it('does not accept a selection when the tutor is disabled', async () => {
    const { controller } = setup();
    controller.setSession('s1', 'NONE');
    await expect(
      controller.handle('s1', { action: 'select', document_ids: ['doc-1'] }),
    ).rejects.toMatchObject({ code: 'disabled' });
  });
});

describe('IDE tutor controller policy and mode view', () => {
  it('adds the effective policy and the attempt mode to every reply, for the panel indicator', async () => {
    const { controller } = setup();
    controller.setSession('s1', 'SOCRATIC_TUTOR', 'EVALUATION');
    expect(await controller.handle('s1', { action: 'state' })).toMatchObject({
      aiPolicy: 'SOCRATIC_TUTOR',
      attemptMode: 'EVALUATION',
    });
  });

  it('reads an absent mode as PRACTICE and an unknown policy as NONE (disabled)', async () => {
    const { controller } = setup();
    controller.setSession('s1', 'SOMETHING_NEW');
    expect(await controller.handle('s1', { action: 'state' })).toMatchObject({
      status: 'disabled',
      aiPolicy: 'NONE',
      attemptMode: 'PRACTICE',
    });
  });

  it('keeps the own tutor disabled for the Copilot policies', async () => {
    const { controller, api } = setup();
    controller.setSession('s1', 'ASSISTED');
    await expect(controller.handle('s1', { action: 'send', message: 'hi' })).rejects.toMatchObject({
      code: 'disabled',
    });
    expect(api.ask).not.toHaveBeenCalled();
  });
});
