import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { AGENT_CHAT_MAX_SOURCES, AgentChatMessage } from '../../data-access/agent-chat.models';
import { AgentChatState, agentChatFailure, policyMessageKey } from './course-agent-chat.state';

const message = (id: string, role: 'student' | 'agent'): AgentChatMessage => ({
  id,
  role,
  text: id,
  kind: role === 'agent' ? 'material' : null,
  citations: [],
  createdAt: '2026-11-06T10:00:00Z',
});

function state(remaining = 3): AgentChatState {
  let next = 0;
  const chat = new AgentChatState(() => `key-${++next}`);
  chat.load({ available: true, remainingQuestions: remaining, messages: [message('m1', 'agent')] });
  return chat;
}

const httpError = (status: number, code?: string): HttpErrorResponse =>
  new HttpErrorResponse({ status, error: code ? { code } : null });

describe('AgentChatState', () => {
  it('appends the turn and takes one question off', () => {
    const chat = state();
    chat.setDraft(' Hola ');
    expect(chat.begin()).toEqual({ text: 'Hola', key: 'key-1', documentIds: undefined });
    expect(chat.canSend()).toBe(false);

    chat.succeed({ question: message('q', 'student'), reply: message('r', 'agent') });

    expect(chat.messages().map(m => m.id)).toEqual(['m1', 'q', 'r']);
    expect(chat.remaining()).toBe(2);
    expect(chat.draft()).toBe('');
    expect(chat.pending()).toBeNull();
  });

  it('does not repeat a turn the history already shows', () => {
    const chat = state();
    chat.load({
      available: true,
      remainingQuestions: 3,
      messages: [message('m1', 'agent'), message('q', 'student'), message('r', 'agent')],
    });
    chat.setDraft('Hola');
    chat.begin();
    chat.succeed({ question: message('q', 'student'), reply: message('r', 'agent') });

    expect(chat.messages().map(m => m.id)).toEqual(['m1', 'q', 'r']);
    expect(chat.remaining()).toBe(3);
  });

  it('disables the composer with no questions left', () => {
    const chat = state(1);
    chat.setDraft('Hola');
    chat.begin();
    chat.succeed({ question: message('q', 'student'), reply: message('r', 'agent') });
    chat.setDraft('Otra');

    expect(chat.outOfQuestions()).toBe(true);
    expect(chat.canSend()).toBe(false);
    expect(chat.begin()).toBeNull();
  });

  it('retries a failed question with the same key', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('failed');

    expect(chat.canRetry()).toBe(true);
    expect(chat.begin()?.key).toBe('key-1');
  });

  it('uses a new key once the pending text is edited', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('failed');
    chat.setDraft('Hola, profe');

    expect(chat.pending()).toBeNull();
    expect(chat.begin()?.key).toBe('key-2');
  });

  it('drops the key on a definitive failure and keeps the draft', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('blocked');

    expect(chat.pending()).toBeNull();
    expect(chat.draft()).toBe('Hola');
  });

  it('keeps the backend detail of a blocked question and drops it on the next send', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('blocked', 'Tu pregunta excede el límite');

    expect(chat.failureDetail()).toBe('Tu pregunta excede el límite');

    chat.begin();
    expect(chat.failureDetail()).toBeNull();
  });

  it('ignores the detail of failures other than blocked', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('failed', 'Algo');

    expect(chat.failureDetail()).toBeNull();
  });

  it('dismisses a blocked or failed message when the text is edited, not when it is unchanged', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('blocked', 'Detalle');

    chat.setDraft('Hola');
    expect(chat.failure()).toBe('blocked');

    chat.setDraft('Hola!');
    expect(chat.failure()).toBeNull();
    expect(chat.failureDetail()).toBeNull();
  });

  it('keeps failures that do not depend on the text while it is edited', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('balanceExhausted');

    chat.setDraft('Hola!');
    expect(chat.failure()).toBe('balanceExhausted');
  });

  it('leaves no questions after a quota failure', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.begin();
    chat.fail('quotaExceeded');

    expect(chat.remaining()).toBe(0);
  });

  it('resets everything for another course', () => {
    const chat = state();
    chat.setDraft('Hola');
    chat.open.set(true);
    chat.begin();
    chat.fail('failed');
    chat.reset();

    expect(chat.messages()).toEqual([]);
    expect(chat.draft()).toBe('');
    expect(chat.pending()).toBeNull();
    expect(chat.failure()).toBeNull();
    expect(chat.open()).toBe(false);
  });
});

describe('agentChatFailure', () => {
  it.each([
    [httpError(429, 'LLM_QUOTA_EXCEEDED'), 'quotaExceeded'],
    [httpError(429, 'LLM_AI_BALANCE_EXHAUSTED'), 'balanceExhausted'],
    [httpError(409, 'LLM_AGENT_CHAT_UNAVAILABLE'), 'unavailable'],
    [httpError(409, 'LLM_IDEMPOTENCY_KEY_REUSED'), 'failed'],
    [httpError(409, 'LLM_AGENT_MENTION_IN_PROGRESS'), 'failed'],
    [httpError(400, 'LLM_AGENT_GUARDRAIL_BLOCKED'), 'blocked'],
    [httpError(400), 'blocked'],
    [httpError(403, 'LLM_STUDENT_NOT_ACTIVE'), 'forbidden'],
    [httpError(503), 'failed'],
    [httpError(504), 'failed'],
    [httpError(0), 'failed'],
  ])('maps %o to %s', (error, failure) => {
    expect(agentChatFailure(error)).toBe(failure);
  });
  describe('sources', () => {
    const sources = [
      { id: 'd1', name: 'pilas.pdf', unit: 'Unidad 1' },
      { id: 'd2', name: 'colas.pdf', unit: null },
    ];

    it('ticks every source and asks with all the material while all are ticked', () => {
      const chat = state();
      chat.loadSources(sources);

      expect(chat.selectedCount()).toBe(2);
      expect(chat.documentIds()).toBeUndefined();
      chat.setDraft('Hola');
      expect(chat.begin()?.documentIds).toBeUndefined();
    });

    it('asks only from the ticked ones, and not at all with none ticked', () => {
      const chat = state();
      chat.loadSources(sources);
      chat.setSource('d2', false);
      expect(chat.documentIds()).toEqual(['d1']);

      chat.setAllSources(false);
      chat.setDraft('Hola');
      expect(chat.noSourceSelected()).toBe(true);
      expect(chat.canSend()).toBe(false);
      expect(chat.begin()).toBeNull();

      chat.setAllSources(true);
      expect(chat.noSourceSelected()).toBe(false);
      expect(chat.canSend()).toBe(true);
    });

    it('without sources to pick, nothing blocks the question', () => {
      const chat = state();
      chat.setDraft('Hola');
      expect(chat.noSourceSelected()).toBe(false);
      expect(chat.begin()?.documentIds).toBeUndefined();
    });

    it('keeps the unticked ones still there and forgets the rest', () => {
      const chat = state();
      chat.loadSources(sources, ['d2', 'gone']);
      expect([...chat.unselected()]).toEqual(['d2']);

      chat.loadSources([sources[0]]);
      expect(chat.unselected().size).toBe(0);
    });

    it('forgets nothing when the list comes back empty', () => {
      const chat = state();
      chat.loadSources(sources, ['d2']);
      chat.loadSources([]);
      expect([...chat.unselected()]).toEqual(['d2']);
      expect(chat.noSourceSelected()).toBe(false);

      chat.loadSources(sources);
      expect([...chat.unselected()]).toEqual(['d2']);
    });

    it('maps a rejected document_ids to its own failure, dismissed by picking', () => {
      const rejected = new HttpErrorResponse({
        status: 400,
        error: { code: 'VALIDATION_ERROR', errors: [{ field: 'documentIds', code: 'X' }] },
      });
      expect(agentChatFailure(rejected)).toBe('tooManySources');
      expect(agentChatFailure(httpError(400, 'VALIDATION_ERROR'))).toBe('blocked');

      const chat = state();
      chat.loadSources(sources);
      chat.setDraft('Hola');
      chat.begin();
      chat.fail('tooManySources');
      expect(chat.pending()).toBeNull();
      chat.setSource('d1', false);
      expect(chat.failure()).toBeNull();
    });

    it('makes other sources another question, with another key', () => {
      const chat = state();
      chat.loadSources(sources);
      chat.setDraft('Hola');
      chat.begin();
      chat.fail('failed');

      expect(chat.begin()?.key).toBe('key-1');
      chat.fail('failed');
      chat.setSource('d2', false);
      expect(chat.begin()).toEqual({ text: 'Hola', key: 'key-2', documentIds: ['d1'] });
    });

    it('maps no available source to its own failure, without retry, dismissed by picking', () => {
      const chat = state();
      chat.loadSources(sources);
      expect(agentChatFailure(httpError(422, 'LLM_AGENT_CHAT_NO_SOURCES'))).toBe('noSources');
      chat.setDraft('Hola');
      chat.begin();
      chat.fail('noSources');

      expect(chat.pending()).toBeNull();
      expect(chat.canRetry()).toBe(false);
      chat.setSource('d1', true);
      expect(chat.failure()).toBeNull();
    });

    it('drops the "pick at least one" notice when the reloaded list leaves a source ticked', () => {
      const chat = state();
      chat.loadSources(sources, ['d2']);
      chat.setDraft('Hola');
      chat.begin();
      chat.fail('noSources');

      // d1 is gone: d2 is still unticked, so the notice stays.
      chat.loadSources([sources[1]]);
      expect(chat.failure()).toBe('noSources');

      // A new source comes in ticked: there is one to ask from now.
      chat.loadSources([sources[1], { id: 'd3', name: 'arboles.pdf', unit: null }]);
      expect(chat.failure()).toBeNull();
    });

    it('holds the question back while the list of sources is on its way', () => {
      const chat = state();
      chat.sourcesStatus.set('loading');
      chat.setDraft('Hola');
      expect(chat.canSend()).toBe(false);
      expect(chat.begin()).toBeNull();

      chat.sourcesStatus.set('unavailable');
      expect(chat.canSend()).toBe(true);

      chat.begin();
      chat.fail('failed');
      chat.sourcesStatus.set('loading');
      expect(chat.canRetry()).toBe(false);
    });

    it('holds the question back with more ticked sources than a question takes', () => {
      const chat = state();
      const many = Array.from({ length: AGENT_CHAT_MAX_SOURCES + 2 }, (_, i) => ({
        id: `d${i}`,
        name: `${i}.pdf`,
        unit: null,
      }));
      chat.loadSources(many, ['d0']);
      chat.setDraft('Hola');
      expect(chat.tooManySources()).toBe(true);
      expect(chat.canSend()).toBe(false);
      expect(chat.begin()).toBeNull();

      // All ticked goes without the field: nothing to limit.
      chat.setAllSources(true);
      expect(chat.tooManySources()).toBe(false);
      chat.setSource('d1', false);
      chat.setSource('d2', false);
      expect(chat.documentIds()).toHaveLength(AGENT_CHAT_MAX_SOURCES);
      expect(chat.canSend()).toBe(true);
    });

    it('forgets the sources on a change of course', () => {
      const chat = state();
      chat.loadSources(sources, ['d1']);
      chat.reset();
      expect(chat.sources()).toEqual([]);
      expect(chat.unselected().size).toBe(0);
    });
  });
});

describe('policy codes', () => {
  const CODES: readonly [string, string][] = [
    ['LLM_FUNCTION_OFF', 'courses.aiPolicy.student.off'],
    ['LLM_FUNCTION_REQUIRES_TEACHER_KEY', 'courses.aiPolicy.student.requiresTeacherKey'],
    ['LLM_FUNCTION_DEPENDENCY_UNAVAILABLE', 'courses.aiPolicy.student.dependencyUnavailable'],
    ['LLM_TEACHER_KEY_UNAVAILABLE', 'courses.aiPolicy.student.unavailable'],
    ['LLM_TEACHER_KEY_STUDENT_CAP_REACHED', 'courses.aiPolicy.student.studentCapReached'],
    ['LLM_FALLBACK_CAP_REACHED', 'courses.aiPolicy.student.fallbackCapReached'],
  ];

  for (const [code, key] of CODES) {
    for (const status of [409, 429, 503]) {
      it(`${code} with ${status} is its own failure, neutral and never retried`, () => {
        const error = httpError(status, code);
        expect(agentChatFailure(error)).toBe('policy');
        expect(policyMessageKey(error)).toBe(key);

        const chat = state(3);
        chat.setDraft('hola');
        chat.begin();
        chat.fail(agentChatFailure(error), null, policyMessageKey(error));
        expect(chat.failure()).toBe('policy');
        expect(chat.policyMessageKey()).toBe(key);
        expect(chat.canRetry()).toBe(false);
        expect(chat.pending()).toBeNull();
        expect(chat.remaining()).toBe(3);
        expect(chat.draft()).toBe('hola');
      });
    }
  }

  it('keeps the old rules for a 409 or a 429 without a policy code', () => {
    expect(agentChatFailure(httpError(409))).toBe('failed');
    expect(agentChatFailure(httpError(429))).toBe('quotaExceeded');
    expect(policyMessageKey(httpError(409))).toBeNull();
    expect(policyMessageKey(httpError(429, 'LLM_QUOTA_EXCEEDED'))).toBeNull();
  });

  it('still retries a plain 409 with the same key', () => {
    const chat = state(3);
    chat.setDraft('hola');
    const first = chat.begin();
    chat.fail(agentChatFailure(httpError(409)));
    expect(chat.canRetry()).toBe(true);
    expect(chat.begin()?.key).toBe(first?.key);
  });

  it('clears the policy message when a new question starts', () => {
    const chat = state(3);
    chat.setDraft('hola');
    chat.begin();
    chat.fail('policy', null, 'courses.aiPolicy.student.off');
    chat.begin();
    expect(chat.policyMessageKey()).toBeNull();
  });
});
