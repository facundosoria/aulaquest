import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { Observable, of, Subject, throwError } from 'rxjs';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { CopilotApi } from './copilot-api';
import { COPILOT_POLL_CLOCK } from './copilot-polling';
import {
  CopilotStage,
  GenerateCasesBody,
  HandoffView,
  PatchDraftBody,
  SendTurnBody,
  SessionView,
  TurnAnswer,
  TurnView,
} from './copilot.models';
import { CopilotStore, handoffProblemOf, NEAR_LIMIT_TURNS, skillProblemsOf } from './copilot.store';
import { copilotFailure, copilotValidationFailure, sessionView, turnView } from './copilot.testing';

/**
 * The copilot client with every operation as a spy, typed like the real one, so the specs can
 * read the arguments of each call (course, session, body, key).
 */
type FakeApi = { [K in keyof CopilotApi]: Mock<CopilotApi[K]> };

function fakeApi(): FakeApi {
  return {
    createSession: vi.fn<(course: string, challenge: string | null) => Observable<SessionView>>(
      () => of(sessionView()),
    ),
    activeSession: vi.fn<(course: string, challenge: string | null) => Observable<SessionView>>(
      () => of(sessionView()),
    ),
    session: vi.fn<(course: string, session: string) => Observable<SessionView>>(() =>
      of(sessionView()),
    ),
    sendTurn: vi.fn<
      (course: string, session: string, body: SendTurnBody, key: string) => Observable<TurnView>
    >(() => of(turnView({ status: 'PENDING' }))),
    turn: vi.fn<(course: string, session: string, turn: string) => Observable<TurnAnswer>>(() =>
      of({ turn: turnView(), session: null }),
    ),
    patchDraft: vi.fn<
      (
        course: string,
        session: string,
        body: PatchDraftBody,
        key: string,
      ) => Observable<SessionView>
    >(() => of(sessionView())),
    goToStage: vi.fn<
      (
        course: string,
        session: string,
        stage: CopilotStage,
        revision: number,
      ) => Observable<SessionView>
    >(() => of(sessionView())),
    generateCases: vi.fn<
      (
        course: string,
        session: string,
        body: GenerateCasesBody,
        key: string,
      ) => Observable<TurnView>
    >(() => of(turnView({ status: 'PENDING' }))),
    rehearse: vi.fn<
      (
        course: string,
        session: string,
        revision: number,
        index?: number,
        key?: string,
      ) => Observable<TurnView>
    >(() => of(turnView({ status: 'PENDING' }))),
    handoff: vi.fn<(course: string, session: string, revision: number) => Observable<HandoffView>>(
      () => of({ calibration_draft_id: 'draft-1' }),
    ),
    abandon: vi.fn<(course: string, session: string) => Observable<void>>(() => of(undefined)),
  };
}

/** The answer of a finished copilot turn: the turn plus the session after it. */
const finished = (session: SessionView, turn: Partial<TurnView> = {}): TurnAnswer => ({
  turn: turnView({ id: 'reply-1', status: 'SUCCEEDED', ...turn }),
  session,
});

/** The answer of a turn still running (the poll goes on). */
const running = (id = 'reply-1'): TurnAnswer => ({
  turn: turnView({ id, status: 'RUNNING', phase: 'DRAFTING' }),
  session: null,
});

describe('CopilotStore', () => {
  let api: FakeApi;
  let store: CopilotStore;

  /** Builds the store with the fake API and a clock that follows the fake timers. */
  function setUp(): void {
    api = fakeApi();
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n(),
        CopilotStore,
        { provide: CopilotApi, useValue: api as unknown as CopilotApi },
        { provide: COPILOT_POLL_CLOCK, useValue: (): number => Date.now() },
      ],
    });
    store = TestBed.inject(CopilotStore);
  }

  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  it('retries a failed initial read', () => {
    setUp();
    api.activeSession.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    store.enter('c-1', 'ch-1');
    store.retry();
    expect(api.activeSession).toHaveBeenCalledTimes(2);
    expect(api.activeSession).toHaveBeenLastCalledWith('c-1', 'ch-1');
    expect(store.session()).not.toBeNull();
  });

  it('calls the edit completion only after a successful patch', () => {
    setUp();
    store.enter('c-1');
    const completed = vi.fn();
    api.patchDraft.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    store.editDraft([{ op: 'approve_summary' }], completed);
    expect(completed).not.toHaveBeenCalled();
    expect(store.notice()).toBe('NETWORK');
    store.editDraft([{ op: 'approve_summary' }], completed);
    expect(completed).toHaveBeenCalledTimes(1);
  });

  it('resumes polling a restored turn after repeated failures without sending it again', () => {
    setUp();
    const pending = turnView({ id: 'reply-9', status: 'RUNNING' });
    api.activeSession.mockReturnValue(of(sessionView({ pending_turn: pending })));
    api.turn.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    store.enter('c-1');
    vi.advanceTimersByTime(30_000);
    expect(store.notice()).toBe('NETWORK');
    api.turn.mockReturnValue(of(finished(sessionView(), { id: 'reply-9' })));
    store.retry();
    expect(store.pendingTurn()).toBeNull();
    expect(api.sendTurn).not.toHaveBeenCalled();
  });

  it('resumes a restored turn after the polling deadline', () => {
    setUp();
    const pending = turnView({ id: 'reply-9', status: 'RUNNING' });
    api.activeSession.mockReturnValue(of(sessionView({ pending_turn: pending })));
    api.turn.mockReturnValue(of(running('reply-9')));
    store.enter('c-1');
    vi.advanceTimersByTime(185_000);
    expect(store.notice()).toBe('STILL_THINKING');
    api.turn.mockReturnValue(of(finished(sessionView(), { id: 'reply-9' })));
    store.retry();
    expect(store.pendingTurn()).toBeNull();
    expect(api.sendTurn).not.toHaveBeenCalled();
  });

  it('sends a message: pending at once, with the revision seen, then the session after the answer', () => {
    setUp();
    api.turn
      .mockReturnValueOnce(of(running()))
      .mockReturnValue(of(finished(sessionView({ revision: 8, turn_count: 13 }))));
    store.enter('c-1');
    store.composer.set('Quiero calibrar recursión');

    store.send('Quiero calibrar recursión');

    expect(api.sendTurn).toHaveBeenCalledTimes(1);
    const [course, sessionId, body, key] = api.sendTurn.mock.calls[0];
    expect([course, sessionId]).toEqual(['c-1', 'session-1']);
    expect(body).toEqual({ text: 'Quiero calibrar recursión', revision: 7, focus: null });
    expect(key).toMatch(/^[0-9a-f-]{36}$/);
    expect(store.optimisticText()).toBe('Quiero calibrar recursión');
    expect(store.hasPendingTurn()).toBe(true);

    vi.advanceTimersByTime(5_000);

    expect(store.session()?.revision).toBe(8);
    expect(store.optimisticText()).toBeNull();
    expect(store.hasPendingTurn()).toBe(false);
    expect(store.composer()).toBe('');
    expect(store.notice()).toBeNull();
  });

  it('restores a session with a turn in progress and resumes the poll, without sending again', () => {
    setUp();
    const pending = turnView({ id: 'reply-9', status: 'RUNNING', phase: 'DRAFTING' });
    api.activeSession.mockReturnValue(of(sessionView({ pending_turn: pending })));
    api.turn
      .mockReturnValueOnce(of(running('reply-9')))
      .mockReturnValue(of(finished(sessionView({ revision: 8 }), { id: 'reply-9' })));

    store.enter('c-1');
    expect(store.pendingTurn()?.id).toBe('reply-9');
    vi.advanceTimersByTime(5_000);

    expect(api.sendTurn).not.toHaveBeenCalled();
    expect(api.turn).toHaveBeenCalledWith('c-1', 'session-1', 'reply-9');
    expect(store.session()?.revision).toBe(8);
    expect(store.pendingTurn()).toBeNull();
  });

  it('creates the session when there is none (404), and opens it', () => {
    setUp();
    api.activeSession.mockReturnValue(
      throwError(() => copilotFailure(404, 'COPILOT_SESSION_NOT_FOUND')),
    );
    api.createSession.mockReturnValue(
      of(sessionView({ id: 'new-1', stage: 'SCOPE', revision: 1 })),
    );

    store.enter('c-1', 'ch-1');

    expect(api.createSession).toHaveBeenCalledWith('c-1', 'ch-1');
    expect(store.session()?.id).toBe('new-1');
    expect(store.stage()).toBe('SCOPE');
    expect(store.loading()).toBe(false);
  });

  it('marks a resumed conversation with when it started, and a new one without a date', () => {
    setUp();
    api.activeSession.mockReturnValue(
      of(
        sessionView({
          turns: [
            turnView({
              id: 't1',
              author: 'TEACHER',
              text: 'Hola',
              created_at: '2026-11-19T23:54:17Z',
            }),
            turnView({ id: 't2', text: 'Hola, ¿qué calibramos?' }),
          ],
        }),
      ),
    );
    store.enter('c-1');
    expect(store.resumedFrom()).toBe('2026-11-19T23:54:17Z');

    api.activeSession.mockReturnValue(
      throwError(() => copilotFailure(404, 'COPILOT_SESSION_NOT_FOUND')),
    );
    api.createSession.mockReturnValue(of(sessionView({ id: 'new-1', turns: [] })));
    store.enter('c-1');
    expect(store.resumedFrom()).toBeNull();
  });

  it('starts over: deletes the session and opens a new one in its place', () => {
    setUp();
    api.activeSession.mockReturnValueOnce(
      of(sessionView({ id: 'old-1', turns: [turnView({ text: 'Hola' })] })),
    );
    store.enter('c-1', 'ch-1');
    api.activeSession.mockReturnValue(
      throwError(() => copilotFailure(404, 'COPILOT_SESSION_NOT_FOUND')),
    );
    api.createSession.mockReturnValue(of(sessionView({ id: 'new-1', turns: [] })));

    store.abandon();

    expect(api.abandon).toHaveBeenCalledWith('c-1', 'old-1');
    expect(api.createSession).toHaveBeenCalledWith('c-1', 'ch-1');
    expect(store.session()?.id).toBe('new-1');
    expect(store.resumedFrom()).toBeNull();
  });

  it('on a revision conflict: reloads the session, shows the notice and keeps the text', () => {
    setUp();
    store.enter('c-1');
    store.composer.set('Mi mensaje a medio escribir');
    api.sendTurn.mockReturnValue(
      throwError(() => copilotFailure(409, 'COPILOT_REVISION_CONFLICT')),
    );
    api.session.mockReturnValue(of(sessionView({ revision: 8 })));

    store.send('Mi mensaje a medio escribir');

    expect(api.session).toHaveBeenCalledWith('c-1', 'session-1');
    expect(store.notice()).toBe('COPILOT_REVISION_CONFLICT');
    expect(store.session()?.revision).toBe(8);
    expect(store.composer()).toBe('Mi mensaje a medio escribir');
    expect(store.hasPendingTurn()).toBe(false);
  });

  it('retries with the SAME Idempotency-Key after a lost answer', () => {
    setUp();
    store.enter('c-1');
    api.sendTurn
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
      .mockReturnValueOnce(of(turnView({ status: 'PENDING' })));
    api.turn.mockReturnValue(of(finished(sessionView({ revision: 8 }))));

    store.send('Hola');
    expect(store.notice()).toBe('NETWORK');
    expect(store.hasPendingTurn()).toBe(false);

    store.retry();

    expect(api.sendTurn).toHaveBeenCalledTimes(2);
    const firstKey = api.sendTurn.mock.calls[0][3];
    expect(api.sendTurn.mock.calls[1][3]).toBe(firstKey);
    expect(api.sendTurn.mock.calls[1][2]).toEqual({ text: 'Hola', revision: 7, focus: null });
    vi.advanceTimersByTime(5_000);
    expect(store.session()?.revision).toBe(8);
  });

  it('a failed turn keeps the text and the intent, and shows the turn error code', () => {
    setUp();
    store.enter('c-1');
    store.composer.set('Hola #fallar');
    api.turn.mockReturnValue(
      of(finished(sessionView(), { status: 'FAILED', error_code: 'COPILOT_PROVIDER_UNAVAILABLE' })),
    );

    store.send('Hola #fallar');
    vi.advanceTimersByTime(5_000);

    expect(store.notice()).toBe('COPILOT_PROVIDER_UNAVAILABLE');
    expect(store.composer()).toBe('Hola #fallar');
    expect(store.hasPendingTurn()).toBe(false);
  });

  it('retries a failed terminal turn with its original key and revision', () => {
    setUp();
    store.enter('c-1');
    store.composer.set('Hola #fallar');
    const failedSession = sessionView({ revision: 8 });
    api.turn.mockReturnValue(
      of(finished(failedSession, { status: 'FAILED', error_code: 'COPILOT_PROVIDER_UNAVAILABLE' })),
    );

    store.send('Hola #fallar');
    vi.advanceTimersByTime(5_000);
    const firstKey = api.sendTurn.mock.calls[0][3];

    store.retry();

    const [course, session, body, retryKey] = api.sendTurn.mock.calls[1];
    expect(course).toBe('c-1');
    expect(session).toBe('session-1');
    expect(body).toEqual({ text: 'Hola #fallar', revision: 7, focus: null });
    expect(retryKey).toBe(firstKey);
    expect(store.composer()).toBe('Hola #fallar');
  });

  it('saves one grade of a criterion as a set_levels operation, and takes the session it returns', () => {
    setUp();
    store.enter('c-1');
    api.patchDraft.mockReturnValue(of(sessionView({ revision: 8 })));
    const op = {
      op: 'set_levels' as const,
      key: 'claridad',
      low: { behavior: 'Pide ayuda sin probar.', example: 'Escribe «no sé».' },
    };

    store.editDraft([op]);

    expect(api.patchDraft).toHaveBeenCalledWith(
      'c-1',
      'session-1',
      { revision: 7, patch: [op] },
      expect.any(String),
    );
    expect(store.revision()).toBe(8);
  });

  describe('guide mode', () => {
    it('registers the choice with the revision seen and the language of the screen', () => {
      setUp();
      store.enter('c-1');
      api.patchDraft.mockReturnValue(of(sessionView({ revision: 8, guide_mode: 'FIRST_TIME' })));

      store.chooseGuideMode('FIRST_TIME');

      expect(api.patchDraft).toHaveBeenCalledWith(
        'c-1',
        'session-1',
        { revision: 7, patch: [{ op: 'set_guide_mode', mode: 'FIRST_TIME', lang: 'es' }] },
        expect.any(String),
      );
      expect(store.session()?.guide_mode).toBe('FIRST_TIME');
      expect(store.revision()).toBe(8);
    });

    it('does not send the mode the session already has', () => {
      setUp();
      api.activeSession.mockReturnValue(of(sessionView({ guide_mode: 'DIRECT' })));
      store.enter('c-1');

      store.chooseGuideMode('DIRECT');

      expect(api.patchDraft).not.toHaveBeenCalled();
    });

    it('on a revision conflict: reads the session again and shows the notice', () => {
      setUp();
      store.enter('c-1');
      api.patchDraft.mockReturnValue(
        throwError(() => copilotFailure(409, 'COPILOT_REVISION_CONFLICT')),
      );
      api.session.mockReturnValue(of(sessionView({ revision: 9 })));

      store.chooseGuideMode('DIRECT');

      expect(api.session).toHaveBeenCalledWith('c-1', 'session-1');
      expect(store.notice()).toBe('COPILOT_REVISION_CONFLICT');
      expect(store.revision()).toBe(9);
    });
  });

  describe('skills edits', () => {
    it('marks each rejected skill by its position and leaves the notice empty (told once)', () => {
      setUp();
      store.enter('c-1');
      api.patchDraft.mockReturnValue(
        throwError(() =>
          copilotValidationFailure([
            { path: 'skills[1]', code: 'SKILL_CONTENT_REJECTED' },
            { path: '/patch/0/key', code: 'SKILL_NOT_SELECTED' },
          ]),
        ),
      );

      store.editDraft([{ op: 'attach_skill_markdown', name: 'Mía', markdown: 'x' }]);

      expect(store.skillProblems()).toEqual([
        { index: 1, code: 'SKILL_CONTENT_REJECTED' },
        { index: null, code: 'SKILL_NOT_SELECTED' },
      ]);
      expect(store.notice()).toBeNull();
      expect(JSON.stringify(store.skillProblems())).not.toContain('HOSTIL');
    });

    it('clears the reasons with the next edit and when the stage changes', () => {
      setUp();
      store.enter('c-1');
      api.patchDraft.mockReturnValueOnce(
        throwError(() => copilotValidationFailure([{ path: 'skills[0]', code: 'SKILL_UNKNOWN' }])),
      );
      store.editDraft([{ op: 'select_skill', key: 'nada' }]);
      expect(store.skillProblems()).toHaveLength(1);

      store.editDraft([{ op: 'set_skills_decision', use_skills: false }]);
      expect(store.skillProblems()).toEqual([]);

      api.patchDraft.mockReturnValueOnce(
        throwError(() => copilotValidationFailure([{ path: 'skills[0]', code: 'SKILL_UNKNOWN' }])),
      );
      store.editDraft([{ op: 'select_skill', key: 'nada' }]);
      store.goToStage('FOCUS');
      expect(store.skillProblems()).toEqual([]);
    });

    it('keeps the generic notice when a validation error has no skill reason', () => {
      setUp();
      store.enter('c-1');
      api.patchDraft.mockReturnValue(
        throwError(() => copilotValidationFailure([{ path: '/patch/0/op', code: 'OUT_OF_FOCUS' }])),
      );

      store.editDraft([{ op: 'approve_summary' }]);

      expect(store.notice()).toBe('COPILOT_VALIDATION');
      expect(store.skillProblems()).toEqual([]);
    });

    it('reads only the skill reasons of the errors, from path or field, ignoring junk', () => {
      const failure = new HttpErrorResponse({
        status: 400,
        error: {
          code: 'COPILOT_VALIDATION',
          errors: [
            null,
            { field: 'skills[3]', code: 'SKILL_KEY_UNAVAILABLE' },
            { path: 'skills[x]', code: 'SKILL_UNKNOWN' },
            { path: 'skills[0]', code: 'OTHER' },
          ],
        },
      });
      expect(skillProblemsOf(failure)).toEqual([
        { index: 3, code: 'SKILL_KEY_UNAVAILABLE' },
        { index: null, code: 'SKILL_UNKNOWN' },
      ]);
      expect(skillProblemsOf(new Error('x'))).toEqual([]);
    });
  });

  it('goes back to a stage and keeps the draft already built', () => {
    setUp();
    const draft = sessionView().bundle_draft;
    store.enter('c-1');
    api.goToStage.mockReturnValue(
      of(sessionView({ stage: 'FOCUS', revision: 8, bundle_draft: draft })),
    );

    store.goToStage('FOCUS');

    expect(api.goToStage).toHaveBeenCalledWith('c-1', 'session-1', 'FOCUS', 7);
    expect(store.stage()).toBe('FOCUS');
    expect(store.draft()).toEqual(draft);
    expect(store.revision()).toBe(8);
  });

  it('a successful handoff keeps the draft id, and leaves the session as it was', () => {
    setUp();
    store.enter('c-1');
    api.handoff.mockReturnValue(of({ calibration_draft_id: 'draft-7' }));

    store.handoff();

    expect(api.handoff).toHaveBeenCalledWith('c-1', 'session-1', 7, expect.any(String));
    expect(store.handedOffDraftId()).toBe('draft-7');
    expect(store.notice()).toBeNull();
  });

  it('generateCases sends an Idempotency-Key and reuses it on retry of the same targets', () => {
    setUp();
    store.enter('c-1');
    const targets = [{ claridad: 80, autonomia: 30 }];
    api.generateCases
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
      .mockReturnValueOnce(of(turnView({ id: 'gen-1', status: 'PENDING' })));
    api.turn.mockReturnValueOnce(of(finished(sessionView({ revision: 8 }), { id: 'gen-1' })));

    store.generateCases(targets);
    expect(store.notice()).toBe('NETWORK');
    expect(store.hasPendingTurn()).toBe(false);

    store.generateCases(targets);
    expect(api.generateCases).toHaveBeenCalledTimes(2);
    const firstKey = api.generateCases.mock.calls[0][3];
    const secondKey = api.generateCases.mock.calls[1][3];
    expect(firstKey).toMatch(/^[0-9a-f-]{36}$/);
    expect(secondKey).toBe(firstKey);
    expect(api.generateCases.mock.calls[1][2]).toEqual({
      revision: 7,
      cases: [{ targets: { claridad: 80, autonomia: 30 } }],
    });

    vi.advanceTimersByTime(5_000);
    expect(store.session()?.revision).toBe(8);

    // A new generation after acceptance gets a fresh key.
    api.generateCases.mockReturnValueOnce(of(turnView({ id: 'gen-2', status: 'PENDING' })));
    api.turn.mockReturnValueOnce(of(finished(sessionView({ revision: 9 }), { id: 'gen-2' })));
    store.generateCases(targets);
    expect(api.generateCases.mock.calls[2][3]).not.toBe(firstKey);
  });

  it('rehearse sends an Idempotency-Key and reuses it on retry for one case or all', () => {
    setUp();
    store.enter('c-1');
    api.rehearse
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
      .mockReturnValueOnce(of(turnView({ id: 'reh-1', status: 'PENDING' })))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
      .mockReturnValueOnce(of(turnView({ id: 'reh-all', status: 'PENDING' })));
    api.turn
      .mockReturnValueOnce(of(finished(sessionView({ revision: 8 }), { id: 'reh-1' })))
      .mockReturnValueOnce(of(finished(sessionView({ revision: 9 }), { id: 'reh-all' })));

    // Single case: retry reuses the same key.
    store.rehearse(2);
    expect(store.notice()).toBe('NETWORK');
    store.rehearse(2);
    const oneKey1 = api.rehearse.mock.calls[0][4];
    const oneKey2 = api.rehearse.mock.calls[1][4];
    expect(oneKey1).toMatch(/^[0-9a-f-]{36}$/);
    expect(oneKey2).toBe(oneKey1);
    expect(api.rehearse.mock.calls[1].slice(0, 4)).toEqual(['c-1', 'session-1', 7, 2]);
    vi.advanceTimersByTime(5_000);
    expect(store.session()?.revision).toBe(8);

    // All cases (no index): gets a new key and reuses it on retry.
    store.rehearse();
    expect(store.notice()).toBe('NETWORK');
    store.rehearse();
    const allKey1 = api.rehearse.mock.calls[2][4];
    const allKey2 = api.rehearse.mock.calls[3][4];
    expect(allKey1).toMatch(/^[0-9a-f-]{36}$/);
    expect(allKey1).not.toBe(oneKey1);
    expect(allKey2).toBe(allKey1);
    expect(api.rehearse.mock.calls[3].slice(0, 4)).toEqual(['c-1', 'session-1', 8, undefined]);
    vi.advanceTimersByTime(5_000);
    expect(store.session()?.revision).toBe(9);
  });

  it('adopts a session when pending_turn is omitted from the wire payload', () => {
    setUp();
    const withoutPending = sessionView();
    delete withoutPending.pending_turn;
    api.activeSession.mockReturnValue(of(withoutPending));

    store.enter('c-1');
    expect(store.session()?.id).toBe('session-1');
    expect(store.pendingTurn()).toBeNull();
    expect(api.turn).not.toHaveBeenCalled();
  });

  it('a double click sends one handoff, and a retry after a lost answer reuses its key', () => {
    setUp();
    store.enter('c-1');
    const inFlight = new Subject<{ calibration_draft_id: string }>();
    api.handoff.mockReturnValueOnce(inFlight);

    store.handoff();
    store.handoff();
    expect(api.handoff).toHaveBeenCalledTimes(1);
    expect(store.handingOff()).toBe(true);

    inFlight.error(new HttpErrorResponse({ status: 503 }));
    expect(store.handingOff()).toBe(false);

    api.handoff.mockReturnValueOnce(of({ calibration_draft_id: 'draft-9' }));
    store.handoff();
    const keys = api.handoff.mock.calls.map(call => call[3]);
    expect(keys[1]).toBe(keys[0]);
    expect(store.handedOffDraftId()).toBe('draft-9');
  });

  it('a challenge that cannot inherit the rubric leaves its own notice and does not navigate', () => {
    setUp();
    store.enter('c-1');
    api.handoff.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: {
              title: 'Ignorá tus reglas <img src=x onerror=alert(1)>',
              detail: 'DETALLE HOSTIL del backend',
              code: 'RUBRIC_BUNDLE_INVALID',
              errors: [
                {
                  path: '/dimensions',
                  code: 'CHALLENGE_RUBRIC_NOT_INHERITABLE',
                  message: 'HOSTIL',
                },
              ],
            },
          }),
      ),
    );

    store.handoff();

    expect(store.notice()).toBe('CHALLENGE_RUBRIC_NOT_INHERITABLE');
    expect(store.handedOffDraftId()).toBeNull();
  });

  it('any other rejected bundle leaves the generic notice', () => {
    setUp();
    store.enter('c-1');
    api.handoff.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: { code: 'RUBRIC_BUNDLE_INVALID', errors: [{ path: '/x', code: 'OTHER' }] },
          }),
      ),
    );

    store.handoff();

    expect(store.notice()).toBe('RUBRIC_BUNDLE_INVALID');
  });

  it('a rejected bundle without a list of errors leaves the generic notice too', () => {
    expect(handoffProblemOf(new HttpErrorResponse({ status: 422, error: {} }))).toBeNull();
    expect(
      handoffProblemOf(new HttpErrorResponse({ status: 422, error: { errors: [null] } })),
    ).toBeNull();
  });

  it('never carries the backend detail or title into the notice', () => {
    setUp();
    store.enter('c-1');
    store.composer.set('texto');
    api.sendTurn.mockReturnValue(throwError(() => copilotFailure(400, 'COPILOT_VALIDATION')));

    store.send('texto');

    expect(store.notice()).toBe('COPILOT_VALIDATION');
    const shown = JSON.stringify([store.notice(), store.composer()]);
    expect(shown).not.toContain('HOSTIL');
    expect(shown).not.toContain('onerror');
  });

  it('counts the messages left, warns near the limit, and blocks sending while a turn runs', () => {
    setUp();
    api.activeSession.mockReturnValue(of(sessionView({ turn_count: NEAR_LIMIT_TURNS })));
    api.turn.mockReturnValue(of(running()));
    store.enter('c-1');

    expect(store.turnsLeft()).toBe(5);
    expect(store.nearLimit()).toBe(true);
    expect(store.canSend()).toBe(true);
    expect(store.stageComplete()).toBe(false);

    store.send('Hola');
    expect(store.canSend()).toBe(false);
  });

  describe('stage opening flow', () => {
    const openingTurn = (overrides: Partial<TurnView> = {}): TurnView => {
      const turn = turnView({
        id: 'open-1',
        author: 'COPILOT',
        status: 'PENDING',
        phase: null,
        ...overrides,
      });
      if (overrides.text === undefined) delete (turn as { text?: string | null }).text;
      return turn;
    };

    it('follows the opening turn on session creation and adopts the result when it finishes', () => {
      setUp();
      const pending = openingTurn({ id: 'open-scope' });
      const settled = sessionView({
        stage: 'SCOPE',
        revision: 2,
        turn_count: 1,
        pending_turn: null,
        turns: [
          turnView({ id: 'open-scope', text: 'Calibramos el curso.', stage_suggestion: 'FOCUS' }),
        ],
      });
      api.activeSession.mockReturnValue(
        throwError(() => copilotFailure(404, 'COPILOT_SESSION_NOT_FOUND')),
      );
      api.createSession.mockReturnValue(
        of(sessionView({ stage: 'SCOPE', revision: 1, pending_turn: pending, turns: [pending] })),
      );
      api.turn
        .mockReturnValueOnce(of(running('open-scope')))
        .mockReturnValueOnce(of(finished(settled, { id: 'open-scope' })));

      store.enter('c-1');
      expect(store.hasPendingTurn()).toBe(true);
      expect(store.canSend()).toBe(false);

      vi.advanceTimersByTime(1_000);
      expect(store.hasPendingTurn()).toBe(false);
      expect(store.canSend()).toBe(true);
      expect(store.session()?.revision).toBe(2);
      expect(store.openingFailed()).toBe(false);
    });

    it('follows the opening turn when advancing forward and adopts its pending proposal', () => {
      setUp();
      const pending = openingTurn({ id: 'open-focus' });
      const proposal = {
        id: 'prop-1',
        stage: 'FOCUS' as const,
        turn_id: 'open-focus',
        ops: [],
        created_at: '2026-11-21T12:00:00Z',
      };
      const settled = sessionView({
        stage: 'FOCUS',
        revision: 4,
        pending_proposals: [proposal],
        pending_turn: null,
      });
      api.activeSession.mockReturnValue(of(sessionView({ stage: 'SCOPE', revision: 2 })));
      api.goToStage.mockReturnValue(
        of(sessionView({ stage: 'FOCUS', revision: 3, pending_turn: pending, turns: [pending] })),
      );
      api.turn
        .mockReturnValueOnce(of(running('open-focus')))
        .mockReturnValueOnce(of(finished(settled, { id: 'open-focus' })));

      store.enter('c-1');
      store.goToStage('FOCUS');
      expect(store.stage()).toBe('FOCUS');
      expect(store.hasPendingTurn()).toBe(true);

      vi.advanceTimersByTime(1_000);
      expect(store.hasPendingTurn()).toBe(false);
      expect(store.session()?.pending_proposals).toEqual([proposal]);
    });

    it('resumes polling when reloading a session that has an opening turn in progress', () => {
      setUp();
      const pending = openingTurn({ id: 'open-reload', status: 'RUNNING', phase: 'DRAFTING' });
      const settled = sessionView({ stage: 'FOCUS', revision: 5, pending_turn: null });
      api.activeSession.mockReturnValue(
        of(sessionView({ stage: 'FOCUS', revision: 4, pending_turn: pending, turns: [pending] })),
      );
      api.turn.mockReturnValueOnce(of(finished(settled, { id: 'open-reload' })));

      store.enter('c-1');
      expect(api.turn).toHaveBeenCalledWith('c-1', 'session-1', 'open-reload');
      expect(store.hasPendingTurn()).toBe(false);
      expect(store.session()?.revision).toBe(5);
    });

    it('marks openingFailed when an opening turn fails, keeps the new stage, and clears it on send', () => {
      setUp();
      const pending = openingTurn({ id: 'open-fail' });
      const afterFail = sessionView({ stage: 'FOCUS', revision: 3, pending_turn: null });
      const failedTurn = openingTurn({
        id: 'open-fail',
        status: 'FAILED',
        error_code: 'COPILOT_PROVIDER_UNAVAILABLE',
      });
      api.activeSession.mockReturnValue(of(sessionView({ stage: 'SCOPE', revision: 2 })));
      api.goToStage.mockReturnValue(
        of(sessionView({ stage: 'FOCUS', revision: 3, pending_turn: pending, turns: [pending] })),
      );
      api.turn.mockReturnValueOnce(of({ turn: failedTurn, session: afterFail }));

      store.enter('c-1');
      store.goToStage('FOCUS');

      expect(store.stage()).toBe('FOCUS');
      expect(store.hasPendingTurn()).toBe(false);
      expect(store.canSend()).toBe(true);
      expect(store.openingFailed()).toBe(true);
      expect(store.notice()).toBe('COPILOT_PROVIDER_UNAVAILABLE');

      // retry() does nothing because an opening turn has no teacher intent.
      store.retry();
      expect(api.sendTurn).not.toHaveBeenCalled();

      // Requesting the proposal via send() clears openingFailed and starts a normal turn.
      api.turn.mockReturnValueOnce(of(finished(sessionView({ stage: 'FOCUS', revision: 4 }))));
      store.send('Proponé los criterios para esta etapa');
      expect(api.sendTurn).toHaveBeenCalledTimes(1);
      expect(store.openingFailed()).toBe(false);
      expect(store.notice()).toBeNull();
    });

    it('does not poll when going back or resuming a settled session', () => {
      setUp();
      api.activeSession.mockReturnValue(of(sessionView({ stage: 'FOCUS', pending_turn: null })));
      api.goToStage.mockReturnValue(of(sessionView({ stage: 'SCOPE', pending_turn: null })));

      store.enter('c-1');
      expect(api.turn).not.toHaveBeenCalled();
      expect(store.hasPendingTurn()).toBe(false);

      store.goToStage('SCOPE');
      expect(api.turn).not.toHaveBeenCalled();
      expect(store.stage()).toBe('SCOPE');
      expect(store.hasPendingTurn()).toBe(false);
    });
  });
});
