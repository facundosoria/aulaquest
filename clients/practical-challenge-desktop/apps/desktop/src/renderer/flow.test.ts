import { describe, expect, it } from 'vitest';
import type { SetupView } from '@tpi/core';
import type { IdeStatus, SessionView } from '../shared/ipc';
import {
  AUTO_ADVANCE_DELAY_MS,
  DOCKER_RECHECK_DELAY_MS,
  DOCKER_RECHECK_LIMIT,
  deriveFlow,
  planAutoAdvance,
  planDockerRecheck,
  stepOfLostSession,
  stepperOf,
  type ChecksPhase,
  type FlowInput,
} from './flow';

const setup = (state: SetupView['state']): SetupView => ({
  state,
  steps: [],
  canCancel: false,
  canRetry: false,
});

const active: SessionView = {
  kind: 'active',
  sessionId: 's-1',
  expiresAt: '2099-01-01T00:00:00Z',
  renewal: 'ok',
};
const lost: SessionView = { kind: 'lost', reason: 'revoked', message: 'x' };
const idle: IdeStatus = { state: 'idle' };

const input = (overrides: Partial<FlowInput> = {}): FlowInput => ({
  checks: 'passed',
  acknowledged: true,
  session: { kind: 'unpaired' },
  setup: undefined,
  ide: idle,
  ...overrides,
});

describe('deriveFlow: the step comes from the state', () => {
  it('step 1 while the checks run, fail or have not been acknowledged', () => {
    for (const checks of ['running', 'failed'] as ChecksPhase[]) {
      expect(deriveFlow(input({ checks })).step).toBe(1);
    }
    expect(deriveFlow(input({ acknowledged: false })).step).toBe(1);
  });

  it('step 1 even with a running session when the checks do not pass (setup needs them)', () => {
    expect(deriveFlow(input({ checks: 'failed', session: active })).step).toBe(1);
  });

  it('step 2 while unpaired, and when the app version is blocked', () => {
    expect(deriveFlow(input()).step).toBe(2);
    expect(deriveFlow(input({ session: { kind: 'blocked', appVersion: '0.0.1' } })).step).toBe(2);
  });

  it('step 3 for every phase of the pairing: consent, exchange and retry', () => {
    for (const phase of ['consent', 'exchanging', 'retry'] as const) {
      expect(deriveFlow(input({ session: { kind: 'pairing', phase } })).step).toBe(3);
    }
  });

  it('step 4 while the environment is not ready, whatever happened to it', () => {
    for (const state of ['idle', 'running', 'failed', 'cancelled'] as const) {
      expect(deriveFlow(input({ session: active, setup: setup(state) })).step).toBe(4);
    }
    expect(deriveFlow(input({ session: active })).step).toBe(4);
  });

  it('step 5 once the environment is ready', () => {
    expect(deriveFlow(input({ session: active, setup: setup('ready') })).step).toBe(5);
  });

  it('marks the steps before the current one as completed', () => {
    expect(deriveFlow(input({ session: active, setup: setup('running') })).completed).toEqual([
      1, 2, 3,
    ]);
    expect(deriveFlow(input({ checks: 'running' })).completed).toEqual([]);
  });

  it('shows a lost session where the student was: editor, preparation or pairing', () => {
    expect(stepOfLostSession(setup('ready'), idle)).toBe(5);
    expect(stepOfLostSession(undefined, { state: 'running', url: 'u', port: 1 })).toBe(5);
    expect(stepOfLostSession(setup('cancelled'), idle)).toBe(4);
    expect(stepOfLostSession(setup('running'), idle)).toBe(4);
    expect(stepOfLostSession(setup('idle'), idle)).toBe(2);
    expect(stepOfLostSession(undefined, idle)).toBe(2);
    expect(deriveFlow(input({ session: lost, setup: setup('cancelled') })).step).toBe(4);
  });
});

describe('stepperOf', () => {
  it('marks one current step and the earlier ones as done', () => {
    const items = stepperOf({ step: 3, completed: [1, 2] }, false);
    expect(items.map((i) => [i.id, i.done, i.current])).toEqual([
      [1, true, false],
      [2, true, false],
      [3, false, true],
      [4, false, false],
      [5, false, false],
    ]);
  });

  it('marks the last step done but still current once the attempt is delivered', () => {
    const last = stepperOf({ step: 5, completed: [1, 2, 3, 4] }, true)[4];
    expect(last).toEqual({ id: 5, done: true, current: true });
  });
});

describe('planAutoAdvance (step 1 to 2)', () => {
  const base = {
    checks: 'passed' as ChecksPhase,
    allPassed: true,
    acknowledged: false,
    cancelled: false,
    session: { kind: 'unpaired' } as SessionView,
  };

  it('waits a moment when every check passed, then goes on', () => {
    expect(planAutoAdvance(base)).toEqual({ kind: 'wait', delayMs: AUTO_ADVANCE_DELAY_MS });
    expect(AUTO_ADVANCE_DELAY_MS).toBe(1500);
  });

  it('NEVER advances while anything failed, was skipped or is still running', () => {
    expect(planAutoAdvance({ ...base, allPassed: false })).toEqual({ kind: 'none' });
    expect(planAutoAdvance({ ...base, checks: 'failed', allPassed: false })).toEqual({
      kind: 'none',
    });
    expect(planAutoAdvance({ ...base, checks: 'running' })).toEqual({ kind: 'none' });
    // A failed phase stays blocked even if allPassed were wrong.
    expect(planAutoAdvance({ ...base, checks: 'failed' })).toEqual({ kind: 'none' });
  });

  it('can be cancelled by the student and then the countdown never runs again', () => {
    expect(planAutoAdvance({ ...base, cancelled: true })).toEqual({ kind: 'none' });
  });

  it('a cancel does not block the step a pairing link or a running session needs', () => {
    expect(
      planAutoAdvance({
        ...base,
        cancelled: true,
        session: { kind: 'pairing', phase: 'consent' },
      }),
    ).toEqual({ kind: 'advance-now' });
    expect(planAutoAdvance({ ...base, cancelled: true, session: active })).toEqual({
      kind: 'advance-now',
    });
  });

  it('does nothing once the student already went on', () => {
    expect(planAutoAdvance({ ...base, acknowledged: true })).toEqual({ kind: 'none' });
  });

  it('goes straight on when a link already arrived or a session is already running', () => {
    expect(planAutoAdvance({ ...base, session: { kind: 'pairing', phase: 'consent' } })).toEqual({
      kind: 'advance-now',
    });
    expect(planAutoAdvance({ ...base, session: active })).toEqual({ kind: 'advance-now' });
  });
});

describe('the consent, the editor and the submission are never automatic', () => {
  it('does not derive a step past the consent without a session the main process created', () => {
    // Only the main process moving the session to `active` (after the explicit Accept) leaves step 3.
    expect(deriveFlow(input({ session: { kind: 'pairing', phase: 'consent' } })).step).toBe(3);
    expect(deriveFlow(input({ session: { kind: 'pairing', phase: 'exchanging' } })).step).toBe(3);
    expect(deriveFlow(input({ session: active })).step).toBe(4);
  });
});

describe('planDockerRecheck', () => {
  it('looks again by itself while Docker is starting, a bounded number of times', () => {
    expect(planDockerRecheck(true, 0)).toEqual({ kind: 'wait', delayMs: DOCKER_RECHECK_DELAY_MS });
    expect(planDockerRecheck(true, DOCKER_RECHECK_LIMIT - 1).kind).toBe('wait');
    expect(planDockerRecheck(true, DOCKER_RECHECK_LIMIT)).toEqual({ kind: 'none' });
  });

  it('does nothing when Docker is not starting', () => {
    expect(planDockerRecheck(false, 0)).toEqual({ kind: 'none' });
  });
});
