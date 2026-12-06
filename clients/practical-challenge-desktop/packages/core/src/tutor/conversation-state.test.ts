import { describe, expect, it, vi } from 'vitest';
import type { TutorRequest, TutorResponse } from '../ports/ai-tutor';
import {
  isAssistantPolicyEnabled,
  isTutorPolicyEnabled,
  type TutorConversationState,
} from './conversation-state';
import { createTutorConversation } from './send-message';
import { TutorError } from './tutor-errors';

const INITIAL: TutorConversationState = {
  sessionId: undefined,
  online: true,
  status: 'idle',
  messages: [],
  conversationId: undefined,
  failure: undefined,
  materials: [],
  selectedMaterialIds: [],
};

function conversation(
  options: {
    ask?: (request: TutorRequest) => Promise<TutorResponse>;
    newRequestId?: () => string;
  } = {},
) {
  const requests: TutorRequest[] = [];
  const ask =
    options.ask ??
    ((request: TutorRequest): Promise<TutorResponse> => {
      requests.push({ ...request });
      return Promise.resolve({
        state: 'completed',
        message: 'Answer.',
        conversationId: 'conversation-1',
      });
    });
  const chat = createTutorConversation({
    api: {
      ask: (request) => ask(request),
      openConversation: () => Promise.resolve({}),
      listMaterials: () => Promise.resolve([]),
    },
    newRequestId: options.newRequestId ?? (() => 'request-1'),
  });
  return { chat, requests };
}

describe('TutorConversation state contract', () => {
  it('get() returns the initial local state, with no session and no messages', () => {
    const { chat } = conversation();
    expect(chat.get()).toEqual(INITIAL);
  });

  it('setSession changes the session and clears the local conversation', async () => {
    const { chat } = conversation();
    chat.setSession('session-a');
    expect(await chat.send('First')).toBe(true);
    expect(chat.get()).toMatchObject({
      sessionId: 'session-a',
      status: 'completed',
      messages: [{ role: 'user' }, { role: 'assistant' }],
    });

    chat.setSession('session-b');
    expect(chat.get()).toMatchObject({
      sessionId: 'session-b',
      status: 'idle',
      messages: [],
      conversationId: undefined,
    });
  });

  it('setOnline only changes the online flag and keeps a failure', async () => {
    const { chat } = conversation({
      ask: (() => {
        throw new TutorError('denied');
      }) as unknown as (request: TutorRequest) => Promise<TutorResponse>,
    });
    chat.setSession('session-a');
    expect(await chat.send('Question')).toBe(false);
    expect(chat.get().failure?.code).toBe('denied');

    chat.setOnline(false);
    expect(chat.get()).toMatchObject({ online: false, failure: { code: 'denied' } });
    chat.setOnline(true);
    expect(chat.get().online).toBe(true);
  });

  it('send() returns false without a session and never calls the adapter', async () => {
    const { chat, requests } = conversation();
    expect(await chat.send('Question')).toBe(false);
    expect(chat.get().failure?.code).toBe('session-ended');
    expect(requests).toHaveLength(0);
  });

  it('send() returns false when the adapter fails', async () => {
    const { chat } = conversation({
      ask: (() => {
        throw new TutorError('unavailable');
      }) as unknown as (request: TutorRequest) => Promise<TutorResponse>,
    });
    chat.setSession('session-a');
    expect(await chat.send('Question')).toBe(false);
    expect(chat.get().failure?.code).toBe('unavailable');
    expect(chat.get().failure?.retryable).toBe(true);
  });

  it('retry() resends the original request with the same clientRequestId', async () => {
    const ask = vi
      .fn()
      .mockRejectedValueOnce(new TutorError('result-uncertain'))
      .mockResolvedValue({
        state: 'completed',
        message: 'Recovered',
        conversationId: 'conversation-1',
      });
    const newRequestId = vi.fn().mockReturnValue('request-1');
    const { chat } = conversation({ ask, newRequestId });
    chat.setSession('session-a');

    expect(await chat.send('Question')).toBe(false);
    expect(await chat.retry()).toBe(true);
    expect(ask.mock.calls[1]).toEqual(ask.mock.calls[0]);
    expect(newRequestId).toHaveBeenCalledTimes(1);
    expect(chat.get().messages).toHaveLength(2);
  });

  it('subscribe() notifies listeners until unsubscribed', async () => {
    const { chat } = conversation();
    const seen: TutorConversationState[] = [];
    const unsubscribe = chat.subscribe((state) => seen.push(state));

    chat.setSession('session-a');
    await chat.send('Question');
    unsubscribe();

    const count = seen.length;
    chat.setOnline(false);
    expect(seen).toHaveLength(count);
    expect(seen.some((state) => state.sessionId === 'session-a')).toBe(true);
  });

  describe('isTutorPolicyEnabled policy and disabled behavior', () => {
    it.each([
      ['SOCRATIC_TUTOR', true],
      ['NONE', false],
      ['UNKNOWN', false],
      ['ALLOW', false],
      ['', false],
      [undefined, false],
    ])('isTutorPolicyEnabled(%s) -> %s (fails closed)', (policy, expected) => {
      expect(isTutorPolicyEnabled(policy)).toBe(expected);
    });

    it('setSession with NONE aiPolicy sets state to disabled and sets failure notice', async () => {
      const { chat, requests } = conversation();
      chat.setSession('session-a', 'NONE');
      expect(chat.get()).toMatchObject({
        sessionId: 'session-a',
        status: 'disabled',
        messages: [],
        failure: {
          code: 'disabled',
          message: 'Este desafío no tiene tutor habilitado.',
          retryable: false,
        },
      });

      expect(await chat.send('Should be blocked')).toBe(false);
      expect(requests).toHaveLength(0);
      expect(await chat.retry()).toBe(false);
      expect(requests).toHaveLength(0);
    });

    it('setSession with unknown aiPolicy treats it as disabled (fails closed)', async () => {
      const { chat, requests } = conversation();
      chat.setSession('session-a', 'UNRECOGNIZED_POLICY');
      expect(chat.get().status).toBe('disabled');
      expect(chat.get().failure?.code).toBe('disabled');
      expect(await chat.send('Blocked')).toBe(false);
      expect(requests).toHaveLength(0);
    });

    it('adapter returning disabled error updates state to disabled', async () => {
      const { chat } = conversation({
        ask: () => {
          throw new TutorError('disabled');
        },
      });
      chat.setSession('session-a', 'SOCRATIC_TUTOR');
      expect(await chat.send('Hello')).toBe(false);
      expect(chat.get()).toMatchObject({
        status: 'disabled',
        failure: {
          code: 'disabled',
          message: 'Este desafío no tiene tutor habilitado.',
          retryable: false,
        },
      });
    });
  });
});

describe('which policy enables which AI surface (contract 3.5 ui_rule)', () => {
  it.each([undefined, '', 'agent', 'FUTURE', 'ASSISTED '])(
    'unknown %j fails closed: neither the tutor nor the assistant',
    (p) => {
      expect(isTutorPolicyEnabled(p)).toBe(false);
      expect(isAssistantPolicyEnabled(p)).toBe(false);
    },
  );

  it('only the tutor policy enables the own tutor; only ASSISTED and AGENT enable the assistant', () => {
    expect(['NONE', 'SOCRATIC_TUTOR', 'ASSISTED', 'AGENT', 'x'].map(isTutorPolicyEnabled)).toEqual([
      false,
      true,
      false,
      false,
      false,
    ]);
    expect(
      ['NONE', 'SOCRATIC_TUTOR', 'ASSISTED', 'AGENT', 'x', undefined].map(isAssistantPolicyEnabled),
    ).toEqual([false, false, true, true, false, false]);
  });
});
