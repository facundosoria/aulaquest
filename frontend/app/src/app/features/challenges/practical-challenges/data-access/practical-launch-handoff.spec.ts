import { computed } from '@angular/core';

import { type Mock, describe, expect, it, vi } from 'vitest';

import { PracticalLaunchHandoff } from './practical-launch-handoff';

const RULES = {
  retries: 2,
  timeLimitMinutes: 0,
  used: 1,
  isExam: true,
  livesPolicy: 'RECOVERY',
  itemsAllowed: false,
  llmAllowed: false,
};

describe('PracticalLaunchHandoff', () => {
  const handlers = (): { retry: Mock<() => void>; leave: Mock<() => void> } => ({
    retry: vi.fn(),
    leave: vi.fn(),
  });

  it('carries the introduction rules through staging and binds them to the attempt and session', () => {
    const handoff = new PracticalLaunchHandoff();
    const rules = {
      retries: 2,
      timeLimitMinutes: 0,
      used: 1,
      isExam: true,
      livesPolicy: 'RECOVERY',
      itemsAllowed: false,
      llmAllowed: false,
    };
    handoff.bindSession('student');
    handoff.begin('c-1', handlers(), rules);
    expect(handoff.introRulesOf()).toEqual(rules);
    handoff.stageAttempt('att-1', 'c-1');
    expect(handoff.introRulesOf('att-1')).toEqual(rules);
    handoff.leave();
    handoff.finish('att-1');
    expect(handoff.introRulesOf('att-1')).toEqual(rules);
    expect(handoff.introRulesOf('other')).toBeUndefined();
    handoff.bindSession('other');
    expect(handoff.introRulesOf('att-1')).toBeUndefined();
  });

  it('carries the introduction statement through staging, finish and its expiration window', () => {
    vi.useFakeTimers();
    try {
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('c-1', handlers(), undefined, '<p>Consigna</p>');
      expect(handoff.introStatementOf()).toBe('<p>Consigna</p>');
      handoff.stageAttempt('att-1', 'c-1');
      expect(handoff.introStatementOf('att-1')).toBe('<p>Consigna</p>');
      handoff.leave();
      expect(handoff.introStatementOf('att-1')).toBe('<p>Consigna</p>');
      expect(handoff.introStatementOf('other')).toBeUndefined();
      vi.advanceTimersByTime(10_000);
      expect(handoff.introStatementOf('att-1')).toBeUndefined();

      handoff.begin('c-1', handlers(), undefined, '<p>Consigna</p>');
      handoff.finish('att-2');
      expect(handoff.introStatementOf('att-2')).toBe('<p>Consigna</p>');
      handoff.bindSession('student');
      expect(handoff.introStatementOf('att-2')).toBeUndefined();
    } finally {
      vi.useRealTimers();
    }
  });

  it('starts preparing, fails with a reason and goes back to preparing', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.begin('c-1', handlers());
    expect(handoff.progress()).toEqual({ challengeId: 'c-1', phase: 'preparing', failure: null });

    handoff.fail('No se pudo');
    expect(handoff.progress()).toEqual({
      challengeId: 'c-1',
      phase: 'failed',
      failure: 'No se pudo',
      gitLinkRequired: false,
      retryIsSecondary: false,
    });

    handoff.resume();
    expect(handoff.progress()?.phase).toBe('preparing');
  });

  it('remembers that the refusal asks to link a Git account until the student retries', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.begin('c-1', handlers());

    handoff.fail('Falta la cuenta de Git', true);
    expect(handoff.progress()?.gitLinkRequired).toBe(true);

    handoff.resume();
    expect(handoff.progress()?.gitLinkRequired).toBe(false);
  });

  it('retries only after a failure', () => {
    const handoff = new PracticalLaunchHandoff();
    const h = handlers();
    handoff.begin('c-1', h);

    handoff.retry();
    expect(h.retry).not.toHaveBeenCalled();

    handoff.fail('x');
    handoff.retry();
    expect(h.retry).toHaveBeenCalledTimes(1);
  });

  it('tells the starter once that the screen was left and forgets everything', () => {
    const handoff = new PracticalLaunchHandoff();
    const h = handlers();
    handoff.begin('c-1', h);

    handoff.leave();
    handoff.leave();

    expect(h.leave).toHaveBeenCalledTimes(1);
    expect(handoff.progress()).toBeNull();
  });

  it('does not notify the starter of a request that already finished', () => {
    const handoff = new PracticalLaunchHandoff();
    const h = handlers();
    handoff.begin('c-1', h);
    handoff.finish('att-1');

    handoff.leave();

    expect(h.leave).not.toHaveBeenCalled();
  });

  it('grants the automatic code request once, and only for the attempt just created', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.begin('c-1', handlers());
    handoff.finish('att-1');

    expect(handoff.consumeCodeRequest('other')).toBe(false);
    expect(handoff.consumeCodeRequest('att-1')).toBe(true);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
  });

  it('follows another challenge when the gate names one', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.begin('c-1', handlers());

    handoff.rebind('c-2');

    expect(handoff.progress()?.challengeId).toBe('c-2');
  });

  it('keeps a late attempt until it is opened, then grants one automatic code request', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-9', queryParams: { desafioId: 'c-1' } });
    expect(handoff.lateAttempt()?.attemptId).toBe('att-9');
    expect(handoff.consumeCodeRequest('att-9')).toBe(false);

    const taken = handoff.takeLate();

    expect(taken).toEqual({ attemptId: 'att-9', queryParams: { desafioId: 'c-1' } });
    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.consumeCodeRequest('att-9')).toBe(true);
    expect(handoff.takeLate()).toBeNull();
  });

  it('keeps a late attempt until the navigation is confirmed, releasing the code request if not', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-9', queryParams: { desafioId: 'c-1' } });

    const prepared = handoff.prepareLateOpen();

    expect(prepared).toEqual({ attemptId: 'att-9', queryParams: { desafioId: 'c-1' } });
    expect(handoff.lateAttempt()?.attemptId).toBe('att-9');

    handoff.cancelLateOpen('att-9');

    expect(handoff.lateAttempt()?.attemptId).toBe('att-9');
    expect(handoff.consumeCodeRequest('att-9')).toBe(false);

    handoff.prepareLateOpen();
    handoff.confirmLateOpen('att-9');

    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.consumeCodeRequest('att-9')).toBe(true);
    expect(handoff.consumeCodeRequest('att-9')).toBe(false);
  });

  it('does not consume a quarantined notice when a stale navigation succeeds after re-login', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    handoff.prepareLateOpen('att-1');
    handoff.bindSession(null);
    handoff.bindSession('stu-1');

    // The navigation started before the logout resolves only now, in a new session of the same
    // student: it must not spend the notice or arm a code request nobody asked for.
    handoff.confirmLateOpen('att-1');

    expect(handoff.lateAttempt()?.attemptId).toBe('att-1');
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
  });

  it('ignores a stale confirmation for a different late attempt than the staged one', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });
    handoff.announceLate({ attemptId: 'att-2', queryParams: { alumnoId: 'stu-1' } });

    handoff.prepareLateOpen('att-2');
    handoff.confirmLateOpen('att-1');

    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-1', 'att-2']);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    handoff.confirmLateOpen('att-2');

    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-1']);
    expect(handoff.consumeCodeRequest('att-2')).toBe(true);
  });

  it('never arms the code request while the late navigation is still pending', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-9', queryParams: {} });
    handoff.prepareLateOpen();

    expect(handoff.consumeCodeRequest('att-9')).toBe(false);

    handoff.cancelLateOpen('att-9');

    expect(handoff.lateAttempt()?.attemptId).toBe('att-9');
    expect(handoff.consumeCodeRequest('att-9')).toBe(false);
  });

  it('releases a staged code request when the late attempt is dismissed', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-9', queryParams: {} });
    handoff.prepareLateOpen();

    handoff.dismissLate('att-9');

    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.consumeCodeRequest('att-9')).toBe(false);
  });

  it('keeps every consecutive late attempt instead of overwriting the previous one', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'c-1' } });
    handoff.announceLate({ attemptId: 'att-2', queryParams: { desafioId: 'c-1' } });

    expect(handoff.lateAttempt()?.attemptId).toBe('att-1');

    const first = handoff.takeLate();
    expect(first?.attemptId).toBe('att-1');
    expect(handoff.consumeCodeRequest('att-1')).toBe(true);

    const second = handoff.takeLate();
    expect(second?.attemptId).toBe('att-2');
    expect(handoff.consumeCodeRequest('att-2')).toBe(true);
    expect(handoff.takeLate()).toBeNull();
  });

  it('lists every late attempt in arrival order and resolves them individually', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'c-1' } });
    handoff.announceLate({ attemptId: 'att-2', queryParams: { desafioId: 'c-2' } });
    handoff.announceLate({ attemptId: 'att-3', queryParams: { desafioId: 'c-3' } });

    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual([
      'att-1',
      'att-2',
      'att-3',
    ]);
    expect(handoff.lateAttempt()?.attemptId).toBe('att-1');

    expect(handoff.takeLate('att-2')?.attemptId).toBe('att-2');
    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-1', 'att-3']);
    expect(handoff.consumeCodeRequest('att-2')).toBe(true);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    expect(handoff.takeLate('missing')).toBeNull();
    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-1', 'att-3']);
  });

  it('dismisses only the late attempt the student closed', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-1', queryParams: {} });
    handoff.announceLate({ attemptId: 'att-2', queryParams: {} });

    handoff.dismissLate('att-1');

    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-2']);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);

    handoff.dismissLate();

    expect(handoff.lateAttempts()).toEqual([]);
  });

  it('does not duplicate a late attempt announced more than once', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-1', queryParams: {} });
    handoff.announceLate({ attemptId: 'att-1', queryParams: { desafioId: 'c-1' } });

    expect(handoff.lateAttempts()).toEqual([
      { attemptId: 'att-1', queryParams: { desafioId: 'c-1' } },
    ]);
  });

  it('makes every late attempt of the previous student unavailable on logout', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    handoff.bindSession(null);

    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.lateAttempts()).toEqual([]);
    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
  });

  it('keeps the late attempts of the same student across a session refresh', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    handoff.bindSession('stu-1');

    expect(handoff.lateAttempt()?.attemptId).toBe('att-1');
  });

  it('never shows one student the late attempt of another after an account switch', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    handoff.bindSession('stu-2');

    expect(handoff.lateAttempt()).toBeNull();
    handoff.announceLate({ attemptId: 'att-2', queryParams: { alumnoId: 'stu-2' } });
    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-2']);
  });

  it('quarantines a completion that arrives after logout instead of handing it to the next one', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.bindSession(null);

    // The Motor answers after the student signed out: it belongs to stu-1, not to whoever comes next.
    handoff.announceLate({ attemptId: 'att-late', queryParams: { alumnoId: 'stu-1' } });
    expect(handoff.lateAttempt()).toBeNull();

    handoff.bindSession('stu-2');
    expect(handoff.lateAttempt()).toBeNull();
    handoff.announceLate({ attemptId: 'att-2', queryParams: { alumnoId: 'stu-2' } });
    expect(handoff.lateAttempts().map(attempt => attempt.attemptId)).toEqual(['att-2']);

    handoff.bindSession('stu-1');
    expect(handoff.lateAttempt()?.attemptId).toBe('att-late');
    expect(handoff.consumeCodeRequest('att-late')).toBe(false);
    expect(handoff.consumeCodeRequest('att-2')).toBe(false);
  });

  it('never shows a delayed completion of the previous student to the one now signed in', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-2');

    handoff.announceLate({ attemptId: 'att-1', queryParams: { alumnoId: 'stu-1' } });

    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.lateAttempts()).toEqual([]);
  });

  it('tells the starter the screen was left when the session changes, then hides the state', () => {
    const handoff = new PracticalLaunchHandoff();
    const h = handlers();
    handoff.bindSession('stu-1');
    handoff.begin('c-1', h);

    handoff.bindSession('stu-2');
    handoff.leave();

    expect(handoff.progress()).toBeNull();
    expect(h.leave).toHaveBeenCalledTimes(1);
  });

  it('does not grant the previous session the automatic code request of an attempt', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.bindSession('stu-1');
    handoff.begin('c-1', handlers());
    handoff.finish('att-1');

    handoff.bindSession('stu-2');

    expect(handoff.consumeCodeRequest('att-1')).toBe(false);
  });

  it('forgets a dismissed late attempt without asking for a code', () => {
    const handoff = new PracticalLaunchHandoff();
    handoff.announceLate({ attemptId: 'att-9', queryParams: {} });

    handoff.dismissLate();

    expect(handoff.lateAttempt()).toBeNull();
    expect(handoff.consumeCodeRequest('att-9')).toBe(false);
  });

  describe('challenge that launched an attempt', () => {
    it('only names the explicitly staged attempt while preparing', () => {
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-1', { retry: vi.fn(), leave: vi.fn() });

      expect(handoff.launchedChallengeOf('a-1')).toBeNull();
      handoff.stageAttempt('a-1', 'other-challenge');
      expect(handoff.launchedChallengeOf('a-1')).toBeNull();
      handoff.stageAttempt('a-1', 'ch-1');
      expect(handoff.launchedChallengeOf('a-1')).toBe('ch-1');
      expect(handoff.launchedChallengeOf('a-2')).toBeNull();
    });

    it('expires the matching recently left attempt reactively after ten seconds', () => {
      vi.useFakeTimers();
      try {
        const handoff = new PracticalLaunchHandoff();
        handoff.begin('ch-1', handlers());
        handoff.stageAttempt('a-1', 'ch-1');
        handoff.leave();
        const launched = computed(() => handoff.launchedChallengeOf('a-1'));

        expect(launched()).toBe('ch-1');
        expect(handoff.launchedChallengeOf('a-2')).toBeNull();
        vi.advanceTimersByTime(9_999);
        expect(launched()).toBe('ch-1');
        vi.advanceTimersByTime(1);
        expect(launched()).toBeNull();
        handoff.finish('a-1');
        expect(launched()).toBeNull();
      } finally {
        vi.useRealTimers();
      }
    });

    it('does not associate a different finished attempt with a recently left launch', () => {
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-1', handlers());
      handoff.stageAttempt('a-1', 'ch-1');
      handoff.leave();
      handoff.finish('a-2');
      expect(handoff.launchedChallengeOf('a-2')).toBeNull();
    });

    it('never gives the rules or statement of another challenge to a finished attempt', () => {
      const rulesA = { ...RULES, retries: 1 };
      const rulesB = { ...RULES, retries: 9 };
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-a', handlers(), rulesA, 'statement A');
      handoff.stageAttempt('a-1', 'ch-a');
      handoff.leave();
      handoff.begin('ch-b', handlers(), rulesB, 'statement B');
      handoff.finish('a-1');

      expect(handoff.introRulesOf('a-1')).toBe(rulesA);
      expect(handoff.introStatementOf('a-1')).toBe('statement A');
      expect(handoff.launchedChallengeOf('a-1')).toBe('ch-a');
    });

    it('leaves the launch in flight alone when an attempt of the screen just left arrives', () => {
      const rulesA = { ...RULES, retries: 1 };
      const rulesB = { ...RULES, retries: 9 };
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-a', handlers(), rulesA, 'statement A');
      handoff.stageAttempt('a-1', 'ch-a');
      handoff.leave();
      handoff.begin('ch-b', handlers(), rulesB, 'statement B');
      handoff.stageAttempt('b-1', 'ch-b');

      handoff.finish('a-1');

      // B keeps its preparing state and its staged attempt.
      expect(handoff.progress()?.challengeId).toBe('ch-b');
      expect(handoff.launchedChallengeOf('b-1')).toBe('ch-b');
      // The code request is A's, not B's.
      expect(handoff.codeRequestAttemptId()).toBe('a-1');

      handoff.finish('b-1');
      expect(handoff.launchedChallengeOf('b-1')).toBe('ch-b');
      expect(handoff.introRulesOf('b-1')).toBe(rulesB);
      expect(handoff.introStatementOf('b-1')).toBe('statement B');
    });

    it('keeps the handlers of the launch in flight when an attempt just left arrives', () => {
      const handlersB = handlers();
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-a', handlers());
      handoff.stageAttempt('a-1', 'ch-a');
      handoff.leave();
      handoff.begin('ch-b', handlersB);

      handoff.finish('a-1');
      handoff.leave();

      expect(handlersB.leave).toHaveBeenCalledTimes(1);
    });

    it('names it for the handed-over attempt only, once the preparing screen is done', () => {
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-1', { retry: vi.fn(), leave: vi.fn() });
      handoff.finish('a-1');

      expect(handoff.launchedChallengeOf('a-1')).toBe('ch-1');
      expect(handoff.launchedChallengeOf('a-2')).toBeNull();
      expect(handoff.launchedChallengeOf(undefined)).toBeNull();
    });

    it('names nothing for a refused start', () => {
      const handoff = new PracticalLaunchHandoff();
      handoff.begin('ch-1', { retry: vi.fn(), leave: vi.fn() });
      handoff.fail('No te quedan intentos');

      expect(handoff.launchedChallengeOf('a-1')).toBeNull();
    });
  });
});
