import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { AgentChat, AgentChatMessage } from '../../data-access/agent-chat.models';
import {
  NOTEBOOK_MAX_NOTE_CHARS,
  NotebookLimits,
  NotebookSource,
} from '../../data-access/notebook.models';
import {
  NotebookState,
  isTurnInProgress,
  notebookAddFailure,
  notebookAddFailureMb,
  notebookFailure,
  notebookFailureDetail,
  notebookPdfFailure,
  notebookPdfFailureMax,
  notebookPlanFailure,
} from './notebook.state';

const source = (id: string, patch: Partial<NotebookSource> = {}): NotebookSource => ({
  id,
  name: id,
  origin: 'course',
  kind: 'file',
  unit: 'Unidad 1',
  state: 'ready',
  labels: [],
  failure: null,
  ...patch,
});
const own = (id: string, patch: Partial<NotebookSource> = {}): NotebookSource =>
  source(id, { origin: 'own', unit: null, ...patch });
const message = (id: string, role: 'student' | 'agent'): AgentChatMessage => ({
  id,
  role,
  text: id,
  kind: role === 'agent' ? 'material' : null,
  citations: [],
  createdAt: '2026-11-16T10:00:00Z',
});
const error = (status: number, code?: string): unknown =>
  new HttpErrorResponse({ status, error: code ? { code, status } : {} });

function ready(): NotebookState {
  let n = 0;
  const state = new NotebookState(() => `key-${++n}`);
  state.remaining.set(5);
  state.loadSources([source('c1'), source('c2'), own('o1'), own('o2', { state: 'running' })], []);
  state.setDraft('Hola');
  return state;
}

describe('NotebookState sources', () => {
  it('asks from every course source as undefined, and only from ready own ones', () => {
    const state = ready();
    expect(state.documentIds()).toBeUndefined();
    expect(state.ownSourceIds()).toEqual(['o1']);
    expect(state.selectedCount()).toBe(3);
    expect(state.totalCount()).toBe(3);
  });

  it('lists the chosen course sources once one is unticked', () => {
    const state = ready();
    state.setSource('c1', false);
    expect(state.documentIds()).toEqual(['c2']);
    state.setSource('c1', true);
    expect(state.documentIds()).toBeUndefined();
  });

  it('cannot send with nothing ticked, and says so on selection again', () => {
    const state = ready();
    state.setAllSources(false);
    expect(state.noSourceSelected()).toBe(true);
    expect(state.canSend()).toBe(false);
    state.fail('noSources');
    state.setSource('c1', true);
    expect(state.failure()).toBeNull();
    expect(state.canSend()).toBe(true);
  });

  it('toggles the sources of one unit', () => {
    const state = new NotebookState();
    state.loadSources([source('a', { unit: 'U1' }), source('b', { unit: 'U2' })], []);
    state.setUnit('U1', false);
    expect(state.documentIds()).toEqual(['b']);
    state.setUnit('U1', true);
    expect(state.documentIds()).toBeUndefined();
  });

  it('forgets unticked sources that are gone, but keeps the choice over an empty list', () => {
    const state = ready();
    state.setSource('c1', false);
    state.loadSources([source('c2')], []);
    expect(state.unselected().size).toBe(0);

    state.setSource('c2', false);
    state.loadSources([], []);
    expect(state.unselected().has('c2')).toBe(true);
  });

  it('polls while an own source is being read, and stops when all are final', () => {
    const state = ready();
    expect(state.polling()).toBe(true);
    state.loadSources([own('o1'), own('o2', { state: 'failed' })], []);
    expect(state.polling()).toBe(false);
  });

  it('filters own sources by label and drops a label that is gone', () => {
    const state = new NotebookState();
    const labels = [{ id: 'l1', name: 'parcial', color: null }];
    state.loadSources([own('a', { labels: ['parcial'] }), own('b')], labels);
    state.labelFilter.set('parcial');
    expect(state.visibleOwnSources().map(s => s.id)).toEqual(['a']);
    state.loadSources([own('a'), own('b')], []);
    expect(state.labelFilter()).toBeNull();
  });

  it('knows when the notebook is full', () => {
    const state = new NotebookState();
    state.limits.set({ ...state.limits(), maxOwnSources: 2, maxFileBytes: 1 });
    state.loadSources([own('a'), own('b')], []);
    expect(state.sourceCounters()).toMatchObject({ canAddFile: false, canAddLinkOrNote: false });
  });
});

describe('NotebookState questions', () => {
  it('reuses the key for the same text and sources, and renews it for others', () => {
    const state = ready();
    const first = state.begin();
    state.fail('failed');
    expect(state.canRetry()).toBe(true);
    expect(state.begin()?.key).toBe(first?.key);

    state.fail('failed');
    state.setSource('c1', false);
    expect(state.begin()?.key).not.toBe(first?.key);
  });

  it('does not begin while sending, without questions or without text', () => {
    const state = ready();
    state.begin();
    expect(state.begin()).toBeNull();
    state.sending.set(false);
    state.remaining.set(0);
    expect(state.begin()).toBeNull();
    state.remaining.set(1);
    state.setDraft('   ');
    expect(state.begin()).toBeNull();
  });

  it('adds the turn once, counts it, and clears the draft', () => {
    const state = ready();
    state.begin();
    const turn = { question: message('q', 'student'), reply: message('r', 'agent') };
    state.succeed(turn);
    state.succeed(turn);
    expect(state.messages().map(m => m.id)).toEqual(['q', 'r']);
    expect(state.remaining()).toBe(4);
    expect(state.draft()).toBe('');
  });

  it('empties the questions on quota, and drops the key on a failure that is not retryable', () => {
    const state = ready();
    state.begin();
    state.fail('quotaExceeded');
    expect(state.remaining()).toBe(0);
    expect(state.pending()).toBeNull();
  });

  it('keeps the neutral message of a policy cut and the detail of a block, and clears them on send', () => {
    const state = ready();
    state.begin();
    state.fail('policy', 'La función está apagada en la organización', 'aiPolicy.student.off');
    expect(state.failure()).toBe('policy');
    expect(state.policyMessageKey()).toBe('aiPolicy.student.off');
    expect(state.failureDetail()).toBeNull();
    expect(state.pending()).toBeNull();

    state.begin();
    expect(state.policyMessageKey()).toBeNull();
    state.fail('blocked', 'Estás enviando consultas demasiado rápido', 'ignored');
    expect(state.failureDetail()).toBe('Estás enviando consultas demasiado rápido');
    expect(state.policyMessageKey()).toBeNull();
    state.leaveConversation();
    expect(state.failureDetail()).toBeNull();
  });

  it('dismisses a failure about the text when the text changes', () => {
    const state = ready();
    state.begin();
    state.fail('blocked');
    state.setDraft('Otra');
    expect(state.failure()).toBeNull();
  });

  it('resets for another course', () => {
    const state = ready();
    state.reset();
    expect(state.sources()).toEqual([]);
    expect(state.draft()).toBe('');
    // The questions left of the next course are unknown until it answers, not zero.
    expect(state.remaining()).toBeNull();
    expect(state.outOfQuestions()).toBe(false);
  });

  it('does not say the questions ran out before the server tells', () => {
    const state = new NotebookState();
    expect(state.remaining()).toBeNull();
    expect(state.outOfQuestions()).toBe(false);
  });

  it('takes the questions left from the info until a history answers', () => {
    const state = new NotebookState();
    const limits = {
      maxOwnSources: 3,
      maxFileBytes: 10,
      acceptedTypes: ['pdf'],
      maxNoteChars: 500,
    };
    state.loadInfo({ available: true, remainingQuestions: 7, dailyQuota: 10, limits });
    expect(state.limits()).toEqual(limits);
    expect(state.remaining()).toBe(7);

    state.load({ available: true, messages: [], remainingQuestions: 6 });
    state.loadInfo({ available: true, remainingQuestions: 7, dailyQuota: 10, limits });
    expect(state.remaining()).toBe(6);
  });

  it('keeps the default of a limit an older backend does not send', () => {
    const state = new NotebookState();
    const limits = {
      maxOwnSources: 3,
      maxFileBytes: 10,
      acceptedTypes: [],
    } as unknown as NotebookLimits;
    state.loadInfo({ available: true, remainingQuestions: 7, dailyQuota: 10, limits });
    expect(state.limits().maxNoteChars).toBe(NOTEBOOK_MAX_NOTE_CHARS);
    expect(state.limits().maxOwnSources).toBe(3);
  });

  it('undoes a question still waiting, keeping its text, and nothing else', () => {
    const state = ready();
    expect(state.undo()).toBe(false);
    state.begin();
    state.queued.set(true);
    expect(state.canSend()).toBe(false);
    expect(state.undo()).toBe(true);
    expect([state.queued(), state.sending(), state.pending()]).toEqual([false, false, null]);
    expect(state.draft()).toBe('Hola');
    expect(state.canSend()).toBe(true);
  });

  it('takes the checklist of another conversation as a whole', () => {
    const state = ready();
    state.setSource('c1', false);
    state.restoreSelection(['c2']);
    expect(state.documentIds()).toEqual(['c1']);
    state.restoreSelection([]);
    expect(state.documentIds()).toBeUndefined();
  });

  it('leaving a conversation drops its pending question, so the next one gets a new key', () => {
    const state = ready();
    const first = state.begin();
    state.fail('failed');
    state.leaveConversation();
    expect(state.pending()).toBeNull();
    expect(state.failure()).toBeNull();
    expect(state.messages()).toEqual([]);
    expect(state.begin()?.key).not.toBe(first?.key);
  });
});

describe('notebook failures', () => {
  it('maps the question failures', () => {
    expect(notebookFailure(error(404, 'LLM_NOTEBOOK_SOURCE_NOT_FOUND'))).toBe('sourcesNotReady');
    expect(notebookFailure(error(429, 'LLM_QUOTA_EXCEEDED'))).toBe('quotaExceeded');
    expect(notebookFailure(error(429, 'LLM_AI_BALANCE_EXHAUSTED'))).toBe('balanceExhausted');
    expect(notebookFailure(error(500))).toBe('failed');
    // A policy cut (the function is off) is not a 409 to retry with the same key.
    expect(notebookFailure(error(409, 'LLM_FUNCTION_OFF'))).toBe('policy');
  });

  it('maps the upload failures', () => {
    expect(notebookAddFailure(error(409, 'LLM_NOTEBOOK_SOURCE_LIMIT_REACHED'))).toBe(
      'limitReached',
    );
    expect(notebookAddFailure(error(413))).toBe('tooLarge');
    expect(notebookAddFailure(error(422, 'LLM_NOTEBOOK_UNSUPPORTED_SOURCE'))).toBe('notAccepted');
    expect(notebookAddFailure(error(409, 'LLM_AGENT_CHAT_UNAVAILABLE'))).toBe('unavailable');
    expect(notebookAddFailure(error(0))).toBe('failed');
  });

  it('cancels a question already sent: drops its key and keeps the text', () => {
    const state = new NotebookState(() => 'key-1');
    state.loadSources(
      [
        { id: 'd1', name: 'U1', origin: 'course', kind: 'file', state: 'ready', labels: [] },
      ] as never,
      [],
    );
    state.remaining.set(3);
    state.setDraft('¿Qué es una clase?');
    const pending = state.begin();

    expect(state.cancel()).toEqual(pending);
    expect(state.sending()).toBe(false);
    expect(state.pending()).toBeNull();
    expect(state.failure()).toBe('cancelled');
    expect(state.draft()).toBe('¿Qué es una clase?');
    // Nothing to cancel once it is over.
    expect(state.cancel()).toBeNull();
  });

  it('tells a reused cancelled key apart', () => {
    expect(
      notebookFailure(
        new HttpErrorResponse({ status: 409, error: { code: 'LLM_NOTEBOOK_TURN_CANCELLED' } }),
      ),
    ).toBe('cancelled');
  });
});

describe('notebook failures of the course limits and the own key', () => {
  const problem = (status: number, body: Record<string, unknown>): unknown =>
    new HttpErrorResponse({ status, error: { status, ...body } });

  it('tells the interaction limit with when it starts over', () => {
    const limit = problem(429, {
      code: 'LLM_NOTEBOOK_INTERACTION_LIMIT_REACHED',
      params: { limit: 40, period: 'DAILY', resets_at: '2026-11-19T03:00:00Z' },
    });
    expect(notebookFailure(limit)).toBe('interactionLimit');
    expect(notebookFailureDetail(limit).resetsAt).toBe('2026-11-19T03:00:00Z');
    // The case converter may have turned it into camelCase, in the body itself.
    expect(
      notebookFailureDetail(
        problem(429, {
          code: 'LLM_NOTEBOOK_INTERACTION_LIMIT_REACHED',
          resetsAt: '2026-11-20T03:00:00Z',
        }),
      ).resetsAt,
    ).toBe('2026-11-20T03:00:00Z');
  });

  it('tells a 429 that carries the credits left as the credits, not the interactions', () => {
    expect(notebookFailure(problem(429, { params: { available_credits: '0.00' } }))).toBe(
      'balanceExhausted',
    );
    expect(notebookFailure(problem(429, { code: 'LLM_QUOTA_EXCEEDED' }))).toBe('quotaExceeded');
  });

  it('tells a failed own key with its provider and reason, and drops the pending question', () => {
    const failed = problem(424, {
      code: 'LLM_STUDENT_KEY_FAILED',
      params: { provider: 'openai', reason: 'invalid_key' },
    });
    expect(notebookFailure(failed)).toBe('studentKeyFailed');
    expect(notebookFailure(problem(424, {}))).toBe('studentKeyFailed');
    expect(notebookFailureDetail(failed)).toEqual({
      resetsAt: null,
      provider: 'openai',
      reason: 'invalid_key',
      lane: null,
      retryAfterSeconds: null,
    });
    for (const reason of ['rate_limited', 'quota_exhausted']) {
      const other = problem(424, { code: 'LLM_STUDENT_KEY_FAILED', params: { reason } });
      expect(notebookFailure(other)).toBe('studentKeyFailed');
      expect(notebookFailureDetail(other).reason).toBe(reason);
    }
    const state = ready();
    state.begin();
    state.fail('studentKeyFailed');
    expect(state.pending()).toBeNull();
    expect(state.canRetry()).toBe(false);
  });

  it('tells the course file limit apart from the own sources limit', () => {
    expect(notebookAddFailure(error(409, 'LLM_NOTEBOOK_FILE_LIMIT_REACHED'))).toBe(
      'fileLimitReached',
    );
    expect(notebookAddFailure(error(409, 'LLM_NOTEBOOK_SOURCE_LIMIT_REACHED'))).toBe(
      'limitReached',
    );
  });

  it('reads the source limit as links and notes once they have their own limit', () => {
    expect(notebookAddFailure(error(409, 'LLM_NOTEBOOK_SOURCE_LIMIT_REACHED'), true)).toBe(
      'linksAndNotesLimitReached',
    );
    expect(notebookAddFailure(error(409, 'LLM_NOTEBOOK_FILE_LIMIT_REACHED'), true)).toBe(
      'fileLimitReached',
    );
  });

  it('tells the 413 with the MB the backend takes, when it says', () => {
    const large = problem(413, { code: 'LLM_NOTEBOOK_FILE_TOO_LARGE', params: { maxFileMb: 24 } });
    expect(notebookAddFailure(large)).toBe('tooLarge');
    expect(notebookAddFailureMb(large)).toBe(24);
    expect(notebookAddFailureMb(problem(413, {}))).toBeNull();
  });

  it('tells whose limit ran out, and the wait of Retry-After without a reset', () => {
    const own = new HttpErrorResponse({
      status: 429,
      error: {
        status: 429,
        code: 'LLM_NOTEBOOK_INTERACTION_LIMIT_REACHED',
        params: { limit: 300, period: 'DAILY', lane: 'STUDENT_KEY' },
      },
      headers: new HttpHeaders({ 'Retry-After': '120' }),
    });
    expect(notebookFailure(own)).toBe('interactionLimit');
    expect(notebookFailureDetail(own)).toMatchObject({
      lane: 'STUDENT_KEY',
      resetsAt: null,
      retryAfterSeconds: 120,
    });
    // The interceptor keeps the header in the problem it hands over.
    const kept = problem(429, {
      code: 'LLM_NOTEBOOK_INTERACTION_LIMIT_REACHED',
      retryAfterSeconds: 30,
      params: { lane: 'COURSE' },
    });
    expect(notebookFailureDetail(kept)).toMatchObject({ lane: 'COURSE', retryAfterSeconds: 30 });
    expect(notebookFailureDetail(problem(429, { params: { lane: 'OTHER' } })).lane).toBeNull();
  });

  it('never blames the own key for a 503 or a 504', () => {
    expect(notebookFailure(problem(503, { code: 'LLM_AGENT_CHAT_UNAVAILABLE' }))).not.toBe(
      'studentKeyFailed',
    );
    expect(notebookFailure(problem(504, {}))).not.toBe('studentKeyFailed');
  });

  it('knows a turn already being answered', () => {
    expect(isTurnInProgress(error(409, 'LLM_NOTEBOOK_TURN_IN_PROGRESS'))).toBe(true);
    expect(isTurnInProgress(error(409, 'LLM_NOTEBOOK_TURN_CANCELLED'))).toBe(false);
  });
});

describe('NotebookState awaiting a turn in progress', () => {
  /** With the own key the backend sends no questions left (4.107.0); `AgentChat` still types a number. */
  const NO_COUNT = null as unknown as number;
  const chat = (messages: AgentChatMessage[]): AgentChat => ({
    available: true,
    remainingQuestions: NO_COUNT,
    messages,
  });
  const said = (id: string, role: 'student' | 'agent', text: string): AgentChatMessage => ({
    ...message(id, role),
    text,
  });

  it('keeps thinking with no failure, and ends when the history has the answer', () => {
    const state = ready();
    const pending = state.begin();
    state.awaitTurn();
    expect(state.sending()).toBe(true);
    expect(state.awaitingTurn()).toBe(true);
    expect(state.failure()).toBeNull();
    expect(state.pending()).toEqual(pending);

    // The question is stored but not answered yet: still waiting.
    state.load(chat([said('q1', 'student', 'Hola')]));
    expect(state.sending()).toBe(true);

    state.load(chat([said('q1', 'student', 'Hola'), said('a1', 'agent', 'Respuesta')]));
    expect(state.awaitingTurn()).toBe(false);
    expect(state.sending()).toBe(false);
    expect(state.pending()).toBeNull();
    expect(state.draft()).toBe('');
    expect(state.messages()).toHaveLength(2);
  });

  it('does not take an older identical question for the awaited turn', () => {
    const state = ready();
    const before = [said('q0', 'student', 'Hola'), said('a0', 'agent', 'Vieja')];
    state.load(chat(before));
    state.begin();
    state.awaitTurn();

    // The history still has only the old pair: the turn is not answered yet.
    state.load(chat(before));
    expect(state.awaitingTurn()).toBe(true);
    expect(state.sending()).toBe(true);

    state.load(chat([...before, said('q1', 'student', 'Hola'), said('a1', 'agent', 'Nueva')]));
    expect(state.awaitingTurn()).toBe(false);
    expect(state.sending()).toBe(false);
  });

  it('ends the wait when the question was already stored before the 409', () => {
    const state = ready();
    state.begin();
    // A failed first send was stored by the server; the retry gets TURN_IN_PROGRESS.
    state.load(chat([said('q1', 'student', 'Hola')]));
    state.awaitTurn();
    state.load(chat([said('q1', 'student', 'Hola'), said('a1', 'agent', 'Respuesta')]));
    expect(state.awaitingTurn()).toBe(false);
    expect(state.sending()).toBe(false);
  });

  it('stops waiting when it is cancelled, fails or the conversation changes', () => {
    const state = ready();
    state.begin();
    state.awaitTurn();
    state.fail('failed');
    expect(state.awaitingTurn()).toBe(false);
    expect(state.canRetry()).toBe(true);

    state.begin();
    state.awaitTurn();
    state.cancel();
    expect(state.awaitingTurn()).toBe(false);

    state.setDraft('Otra');
    state.begin();
    state.awaitTurn();
    state.leaveConversation();
    expect(state.awaitingTurn()).toBe(false);
  });

  it('does nothing without a question on its way', () => {
    const state = ready();
    state.awaitTurn();
    expect(state.awaitingTurn()).toBe(false);
    expect(state.sending()).toBe(false);
  });
});

describe('NotebookState with the course limits', () => {
  const limits: NotebookLimits = {
    maxOwnSources: 10,
    maxFileBytes: 20 * 1024 * 1024,
    acceptedTypes: [],
    maxNoteChars: NOTEBOOK_MAX_NOTE_CHARS,
  };
  const usage = {
    unlimited: false,
    limit: 100,
    used: 40,
    remaining: 60,
    period: 'WEEKLY' as const,
    resetsAt: null,
  };

  it('counts the interactions of usage, read again after every question, over the history', () => {
    const state = new NotebookState();
    state.loadInfo({ available: true, remainingQuestions: 7, dailyQuota: 10, limits, usage });
    expect(state.remaining()).toBe(60);
    state.load({ available: true, remainingQuestions: 7, messages: [] });
    expect(state.remaining()).toBe(60);
    state.loadInfo({
      available: true,
      remainingQuestions: 7,
      dailyQuota: 10,
      limits,
      usage: { ...usage, remaining: 59 },
    });
    expect(state.remaining()).toBe(59);
  });

  it('never says the interactions ran out with the own key or without a limit', () => {
    const state = new NotebookState();
    state.remaining.set(0);
    state.loadInfo({
      available: true,
      remainingQuestions: null,
      dailyQuota: null,
      limits,
      key: { source: 'student', hasKey: true, applicable: true, reason: null, courseProviders: [] },
    });
    expect(state.remaining()).toBeNull();
    expect(state.outOfQuestions()).toBe(false);
  });

  it('sends nothing while the interactions are blocked until they start over', () => {
    const state = ready();
    expect(state.canSend()).toBe(true);
    state.blockedUntil.set('2026-11-19T03:00:00Z');
    expect(state.canSend()).toBe(false);
    state.fail('interactionLimit');
    expect(state.remaining()).toBe(0);
    state.reset();
    expect(state.blockedUntil()).toBeNull();
  });

  it('counts own files apart from notes and links', () => {
    const state = new NotebookState();
    state.loadSources(
      [
        own('f1'),
        own('f2'),
        own('n1', { kind: 'note' }),
        own('l1', { kind: 'link' }),
        source('c1'),
      ],
      [],
    );
    expect(state.ownFileCount()).toBe(2);
    expect(state.ownLinkAndNoteCount()).toBe(2);
  });

  it('closes files and links-and-notes each by its own limit', () => {
    const state = new NotebookState();
    state.loadInfo({
      available: true,
      remainingQuestions: null,
      dailyQuota: null,
      limits: { ...limits, maxFiles: 2, maxLinksAndNotes: 3 },
    });
    state.loadSources([own('f1'), own('f2'), own('n1', { kind: 'note' })], []);
    expect(state.sourceCounters()).toMatchObject({
      files: { used: 2, max: 2 },
      linksAndNotes: { used: 1, max: 3 },
      canAddFile: false,
      canAddLinkOrNote: true,
    });
  });

  it('counts the daily cap of the own key, and stops at zero; null questions never block', () => {
    const state = ready();
    const key = {
      source: 'student' as const,
      hasKey: true,
      applicable: true,
      reason: null,
      courseProviders: [],
    };
    state.loadInfo({
      available: true,
      remainingQuestions: null,
      dailyQuota: null,
      limits,
      key,
      usage: { ...usage, lane: 'STUDENT_KEY', limit: 300, remaining: 287, period: 'DAILY' },
    });
    expect(state.remaining()).toBe(287);
    expect(state.canSend()).toBe(true);
    // A history of the own key sends `remaining_questions` null: it never overwrites the cap.
    state.load({ available: true, remainingQuestions: null as unknown as number, messages: [] });
    expect(state.remaining()).toBe(287);
    state.loadInfo({
      available: true,
      remainingQuestions: null,
      dailyQuota: null,
      limits,
      key,
      usage: { ...usage, lane: 'STUDENT_KEY', limit: 300, remaining: 0, period: 'DAILY' },
    });
    expect(state.outOfQuestions()).toBe(true);
  });

  it('counts generated PDF sources as files against maxFiles', () => {
    const state = ready();
    state.loadSources(
      [own('f1', { kind: 'file' }), own('pdf1', { kind: 'pdf' }), own('note1', { kind: 'note' })],
      [],
    );
    expect(state.ownFileCount()).toBe(2);
    expect(state.ownLinkAndNoteCount()).toBe(1);
    expect(state.ownCounts().files).toBe(2);
  });

  it('counts the chosen sources that are generated PDFs', () => {
    const state = ready();
    state.loadSources(
      [own('pdf1', { kind: 'pdf', generated: true }), own('f1', { kind: 'file' })],
      [],
    );
    expect(state.generatedSelected()).toBe(1);
    state.setSource('pdf1', false);
    expect(state.generatedSelected()).toBe(0);
  });

  it('computes latest summary message, version count and allows plan override', () => {
    const state = ready();
    const plan = {
      title: 'Plan Microservicios',
      goal: 'Parcial',
      level: 'intermediate' as const,
      sections: [],
      emphasis: [],
      exclude: [],
      version: 1,
    };
    const s1: AgentChatMessage = { ...message('m1', 'agent'), kind: 'summary', text: 'Resumen v1' };
    const s2: AgentChatMessage = {
      ...message('m2', 'agent'),
      kind: 'summary',
      text: 'Resumen v2',
      plan,
    };
    const q: AgentChatMessage = message('m3', 'student');

    state.load({ available: true, remainingQuestions: 10, messages: [s1, q, s2] });
    expect(state.summaryVersion()).toBe(2);
    expect(state.latestSummaryMessage()).toEqual(s2);
    expect(state.summaryPlan()).toEqual(plan);

    const retouched = { ...plan, version: 2, title: 'Plan Retocado' };
    state.activePlanOverride.set({ messageId: 'm2', plan: retouched });
    expect(state.summaryPlan()).toEqual(retouched);

    // A retouch of another summary never replaces the plan of the latest one.
    state.activePlanOverride.set({ messageId: 'm1', plan: retouched });
    expect(state.summaryPlan()).toEqual(plan);
    state.activePlanOverride.set({ messageId: 'm2', plan: retouched });

    state.leaveConversation();
    expect(state.activePlanOverride()).toBeNull();
    expect(state.summaryPlan()).toBeNull();
  });
});

describe('notebookPdfFailure', () => {
  const problem = (status: number, code?: string, params?: Record<string, unknown>): unknown =>
    new HttpErrorResponse({
      status,
      error: { status, ...(code ? { code } : {}), ...(params ? { params } : {}) },
    });

  it('maps each answer of POST .../summary-pdf to its sentence', () => {
    expect(notebookPdfFailure(problem(409, 'LLM_NOTEBOOK_PDF_IN_PROGRESS'))).toBe('inProgress');
    expect(notebookPdfFailure(problem(409, 'LLM_NOTEBOOK_FILE_LIMIT_REACHED'))).toBe('fileLimit');
    expect(notebookPdfFailure(problem(409, 'LLM_NOTEBOOK_PDF_DISABLED'))).toBe('disabled');
    expect(notebookPdfFailure(problem(422, 'LLM_NOTEBOOK_PLAN_EMPTY'))).toBe('planEmpty');
    expect(notebookPdfFailure(problem(429))).toBe('interactions');
    const pages = problem(422, 'VALIDATION_ERROR', { max: 6 });
    expect(notebookPdfFailure(pages)).toBe('pages');
    expect(notebookPdfFailureMax(pages)).toBe(6);
    expect(notebookPdfFailure(problem(500))).toBe('failed');
  });

  it('maps the conflicts of a retouch of the plan', () => {
    expect(notebookPlanFailure(problem(409, 'LLM_NOTEBOOK_PLAN_VERSION_CONFLICT'))).toBe(
      'conflict',
    );
    expect(notebookPlanFailure(problem(409, 'LLM_NOTEBOOK_PLAN_NOT_LATEST'))).toBe('notLatest');
    expect(notebookPlanFailure(problem(500))).toBe('failed');
  });
});
