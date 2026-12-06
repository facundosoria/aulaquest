import { describe, expect, it, vi } from 'vitest';
import { createTutorSessionSync, type TutorSessionSource } from './tutor-session-sync';

type View = { kind: string; sessionId?: string };

function setup(initial: View = { kind: 'unpaired' }) {
  let view: View = initial;
  let stored:
    | {
        sessionId: string;
        aiPolicy?: string;
        attemptMode?: string;
        aiBudget?: {
          turnsUsed: number;
          turnsMax: number | null;
          stepsUsed: number;
        };
      }
    | undefined;
  const listeners = new Set<() => void>();
  const source: TutorSessionSource = {
    view: () => view,
    pairedSession: () => Promise.resolve(stored),
    onChange: (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
  };
  const tutor = { setSession: vi.fn() };
  const sync = createTutorSessionSync(source, tutor);
  const pair = async (
    sessionId: string,
    aiPolicy: string,
    attemptMode?: string,
    requiresStudentKey?: boolean,
    aiBudget?: NonNullable<typeof stored>['aiBudget'],
  ): Promise<void> => {
    view = { kind: 'active', sessionId };
    stored = {
      sessionId,
      aiPolicy,
      ...(attemptMode === undefined ? {} : { attemptMode }),
      ...(requiresStudentKey === undefined
        ? {}
        : { assistantRequiresStudentKey: requiresStudentKey }),
      ...(aiBudget === undefined ? {} : { aiBudget }),
    };
    listeners.forEach((listener) => {
      listener();
    });
    await Promise.resolve();
  };
  const unpair = (): void => {
    view = { kind: 'unpaired' };
    stored = undefined;
    listeners.forEach((listener) => {
      listener();
    });
  };
  return { sync, tutor, pair, unpair };
}

describe('tutor session sync', () => {
  it('binds the tutor to the paired session with its AI policy', async () => {
    const { tutor, pair } = setup();
    await pair('s1', 'SOCRATIC_TUTOR');
    expect(tutor.setSession).toHaveBeenLastCalledWith(
      's1',
      'SOCRATIC_TUTOR',
      undefined,
      undefined,
      undefined,
    );
  });

  it('passes the attempt mode along with the policy', async () => {
    const { tutor, pair } = setup();
    await pair('s1', 'ASSISTED', 'EVALUATION');
    expect(tutor.setSession).toHaveBeenLastCalledWith(
      's1',
      'ASSISTED',
      'EVALUATION',
      undefined,
      undefined,
    );
  });

  it('passes the student-key flag of the session to the tutor', async () => {
    const { tutor, pair } = setup();
    await pair('s1', 'ASSISTED', undefined, true);
    expect(tutor.setSession).toHaveBeenLastCalledWith('s1', 'ASSISTED', undefined, true, undefined);
  });

  it('passes the budget of the pairing to the tutor', async () => {
    const { tutor, pair } = setup();
    const aiBudget = { turnsUsed: 1, turnsMax: 5, stepsUsed: 2 };
    await pair('s1', 'AGENT', undefined, undefined, aiBudget);
    expect(tutor.setSession).toHaveBeenLastCalledWith(
      's1',
      'AGENT',
      undefined,
      undefined,
      aiBudget,
    );
  });

  it('unbinds the tutor when the pairing ends', async () => {
    const { tutor, pair, unpair } = setup();
    await pair('s1', 'SOCRATIC_TUTOR');
    unpair();
    expect(tutor.setSession).toHaveBeenLastCalledWith(undefined);
  });

  it('keeps the tutor of a submitted session cut off even when the pairing changes again', async () => {
    const { tutor, pair, sync } = setup();
    await pair('s1', 'SOCRATIC_TUTOR');
    sync.freezeCurrentSession();
    expect(tutor.setSession).toHaveBeenLastCalledWith(undefined);
    tutor.setSession.mockClear();
    sync.sync();
    await Promise.resolve();
    expect(tutor.setSession).toHaveBeenCalledTimes(1);
    expect(tutor.setSession).toHaveBeenLastCalledWith(undefined);
  });

  it('gives the next session of the same process its own tutor after a submit', async () => {
    const { tutor, pair, unpair, sync } = setup();
    await pair('s1', 'NONE');
    sync.freezeCurrentSession();
    unpair();
    await pair('s2', 'SOCRATIC_TUTOR');
    expect(tutor.setSession).toHaveBeenLastCalledWith(
      's2',
      'SOCRATIC_TUTOR',
      undefined,
      undefined,
      undefined,
    );
  });

  it('does not freeze a session that is no longer paired and leaves later sessions alone', async () => {
    const { tutor, pair, unpair, sync } = setup();
    await pair('s1', 'SOCRATIC_TUTOR');
    unpair();
    sync.freezeCurrentSession();
    await pair('s2', 'SOCRATIC_TUTOR');
    expect(tutor.setSession).toHaveBeenLastCalledWith(
      's2',
      'SOCRATIC_TUTOR',
      undefined,
      undefined,
      undefined,
    );
  });

  it('ignores a stored session that is not the live one anymore', async () => {
    let view: View = { kind: 'active', sessionId: 's1' };
    const tutor = { setSession: vi.fn() };
    const source: TutorSessionSource = {
      view: () => view,
      pairedSession: () => {
        view = { kind: 'active', sessionId: 's2' };
        return Promise.resolve({ sessionId: 's1', aiPolicy: 'SOCRATIC_TUTOR' });
      },
      onChange: () => () => undefined,
    };
    createTutorSessionSync(source, tutor);
    await Promise.resolve();
    await Promise.resolve();
    expect(tutor.setSession).not.toHaveBeenCalledWith(
      's1',
      'SOCRATIC_TUTOR',
      undefined,
      undefined,
      undefined,
    );
  });
  it('reports the frozen state of the session paired now, not of the process', async () => {
    const { pair, unpair, sync } = setup();
    await pair('s1', 'SOCRATIC_TUTOR');
    expect(sync.isCurrentSessionFrozen()).toBe(false);
    sync.freezeCurrentSession();
    expect(sync.isCurrentSessionFrozen()).toBe(true);
    unpair();
    expect(sync.isCurrentSessionFrozen()).toBe(false);
    await pair('s2', 'SOCRATIC_TUTOR');
    expect(sync.isCurrentSessionFrozen()).toBe(false);
  });
});
