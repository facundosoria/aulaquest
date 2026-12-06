import { describe, expect, it, vi } from 'vitest';
import { AssistantError, type AiAssistantPort, type AssistantCompletion } from '@tpi/core';
import { createAiAssistantController } from './ai-assistant-controller';

const completion: AssistantCompletion = {
  id: 'step_1',
  object: 'chat.completion',
  created: 1,
  model: 'tpi-assistant',
  choices: [{ index: 0, message: { role: 'assistant', content: 'ok' }, finish_reason: 'stop' }],
};

const frame = (stream = false) => ({
  step_id: 'step-1',
  turn_id: 'turn-1',
  body: { model: 'x', stream, messages: [{ role: 'user', content: 'hi' }] },
});

function setup(policy: string | null = 'ASSISTED') {
  const api = {
    complete: vi.fn<AiAssistantPort['complete']>(() => Promise.resolve(completion)),
    stream: vi.fn<AiAssistantPort['stream']>(() => Promise.resolve()),
    cancel: vi.fn<AiAssistantPort['cancel']>(() => Promise.resolve()),
  };
  const warn = vi.fn();
  const controller = createAiAssistantController({ api, warn });
  controller.setSession('s1', policy ?? undefined);
  return { controller, api, warn };
}

describe('AI assistant controller', () => {
  it.each(['ASSISTED', 'AGENT'])(
    'forwards %s with the host session and the validated body',
    async (policy) => {
      const { controller, api } = setup(policy);
      await expect(controller.handle('s1', frame())).resolves.toBe(completion);
      expect(api.complete).toHaveBeenCalledWith(
        {
          sessionId: 's1',
          stepId: 'step-1',
          turnId: 'turn-1',
          body: {
            model: 'tpi-assistant',
            stream: false,
            messages: [{ role: 'user', content: 'hi' }],
          },
        },
        undefined,
      );
    },
  );

  it.each(['NONE', 'SOCRATIC_TUTOR', 'FUTURE', null])(
    'rejects %s locally, without network',
    async (policy) => {
      const { controller, api, warn } = setup(policy);
      await expect(controller.handle('s1', frame())).rejects.toMatchObject({
        code: 'policy-denied',
      });
      await expect(
        controller.stream('s1', frame(true), vi.fn(), new AbortController().signal),
      ).rejects.toMatchObject({ code: 'policy-denied' });
      expect(api.complete).not.toHaveBeenCalled();
      expect(api.stream).not.toHaveBeenCalled();
      expect(warn).toHaveBeenCalled();
    },
  );

  it('refuses another session, an unbound controller and extra keys', async () => {
    const { controller, api } = setup();
    await expect(controller.handle('other', frame())).rejects.toMatchObject({
      code: 'session-ended',
    });
    await expect(controller.handle('s1', { ...frame(), session_id: 'x' })).rejects.toMatchObject({
      code: 'invalid-request',
    });
    controller.setSession(undefined);
    await expect(controller.handle('s1', frame())).rejects.toMatchObject({ code: 'session-ended' });
    expect(api.complete).not.toHaveBeenCalled();
  });

  it('keeps the phases apart: stream=true on handle and stream=false on stream are refused', async () => {
    const { controller } = setup();
    await expect(controller.handle('s1', frame(true))).rejects.toMatchObject({
      code: 'stream-not-available',
    });
    await expect(
      controller.stream('s1', frame(false), vi.fn(), new AbortController().signal),
    ).rejects.toMatchObject({ code: 'invalid-request' });
  });

  it('refuses a streamed step without a turn id, before any network call', async () => {
    const { controller, api } = setup('AGENT');
    const withoutTurn = { step_id: 'step-1', body: frame(true).body };
    await expect(
      controller.stream('s1', withoutTurn, vi.fn(), new AbortController().signal),
    ).rejects.toMatchObject({ code: 'invalid-request' });
    expect(api.stream).not.toHaveBeenCalled();
  });

  it('hands the signal of a phase 2 step to the port and cancels the step when it is aborted', async () => {
    const { controller, api } = setup('AGENT');
    const abort = new AbortController();
    api.complete.mockImplementation(
      (_request, signal) =>
        new Promise((_resolve, reject) => {
          signal?.addEventListener('abort', () => {
            reject(new AssistantError('cancelled'));
          });
        }),
    );
    const pending = controller.handle('s1', frame(), abort.signal);
    await vi.waitFor(() => {
      expect(api.complete).toHaveBeenCalled();
    });
    expect(api.complete.mock.calls[0]?.[1]).toBe(abort.signal);
    abort.abort();
    await expect(pending).rejects.toMatchObject({ code: 'cancelled' });
    expect(api.cancel).toHaveBeenCalledWith('s1', 'step-1');
  });

  it('does not cancel a phase 2 step that already answered', async () => {
    const { controller, api } = setup('AGENT');
    const abort = new AbortController();
    await expect(controller.handle('s1', frame(), abort.signal)).resolves.toBe(completion);
    abort.abort();
    expect(api.cancel).not.toHaveBeenCalled();
  });

  it('does not deliver an answer when the session ended while in flight', async () => {
    const { controller, api } = setup();
    api.complete.mockImplementation(() => {
      controller.setSession(undefined);
      return Promise.resolve(completion);
    });
    await expect(controller.handle('s1', frame())).rejects.toMatchObject({ code: 'session-ended' });
  });

  it('relays stream events in order and cancels the step on the platform when aborted', async () => {
    const { controller, api } = setup('AGENT');
    const seen: string[] = [];
    api.stream.mockImplementation((_request, onEvent) => {
      onEvent({ type: 'text_delta', stepId: 'a', text: '1' });
      onEvent({ type: 'end', stepId: 'a', finishReason: 'stop' });
      return Promise.resolve();
    });
    await controller.stream(
      's1',
      frame(true),
      (event) => seen.push(event.type),
      new AbortController().signal,
    );
    expect(seen).toEqual(['text_delta', 'end']);
    expect(api.cancel).not.toHaveBeenCalled();

    const abort = new AbortController();
    api.stream.mockImplementation(() => {
      abort.abort();
      return Promise.resolve();
    });
    await controller.stream('s1', frame(true), vi.fn(), abort.signal);
    expect(api.cancel).toHaveBeenCalledWith('s1', 'step-1');
  });
});
