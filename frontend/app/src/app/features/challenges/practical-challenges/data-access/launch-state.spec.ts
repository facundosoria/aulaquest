import { describe, expect, it } from 'vitest';

import { AssessmentSessionStatus } from './assessment-pairing.models';
import {
  LaunchStateFacts,
  deriveLaunchState,
  isAppConnected,
  launchStepProgress,
  secondsUntil,
} from './launch-state';

const facts = (overrides: Partial<LaunchStateFacts> = {}): LaunchStateFacts => ({
  closed: false,
  connected: false,
  hasCode: false,
  codeExpired: false,
  ...overrides,
});

describe('deriveLaunchState', () => {
  it('is empty before any code is requested', () => {
    expect(deriveLaunchState(facts())).toBe('empty');
  });

  it('is live while the code is valid', () => {
    expect(deriveLaunchState(facts({ hasCode: true }))).toBe('live');
  });

  it('is expired once the code on screen ran out', () => {
    expect(deriveLaunchState(facts({ hasCode: true, codeExpired: true }))).toBe('expired');
  });

  it('is connected when the app reports so, whatever the code says', () => {
    expect(deriveLaunchState(facts({ connected: true }))).toBe('connected');
    expect(deriveLaunchState(facts({ connected: true, hasCode: true, codeExpired: true }))).toBe(
      'connected',
    );
  });

  it('is closed over everything else', () => {
    expect(
      deriveLaunchState(facts({ closed: true, connected: true, hasCode: true, codeExpired: true })),
    ).toBe('closed');
  });
});

describe('isAppConnected', () => {
  const status = (value: AssessmentSessionStatus): AssessmentSessionStatus => value;

  it('is true only for an active session reported online', () => {
    expect(isAppConnected(status({ session: 'ACTIVE', connection: 'ONLINE' }))).toBe(true);
    expect(isAppConnected(status({ session: 'ACTIVE', connection: 'OFFLINE' }))).toBe(false);
    expect(isAppConnected(status({ session: 'ACTIVE' }))).toBe(false);
    expect(isAppConnected(status({ session: 'ACTIVE', connection: null }))).toBe(false);
    expect(isAppConnected(status({ session: 'NONE' }))).toBe(false);
    expect(isAppConnected(status({ session: 'ENDED', connection: 'ONLINE' }))).toBe(false);
  });

  it('is false before the first read and once the attempt closed', () => {
    expect(isAppConnected(null)).toBe(false);
    expect(
      isAppConnected(
        status({ session: 'ACTIVE', connection: 'ONLINE', closedAt: 'x', closeReason: 'SUBMIT' }),
      ),
    ).toBe(false);
  });
});

describe('launchStepProgress', () => {
  it('has the student on step 2 while the code is live and waiting on step 3', () => {
    expect(launchStepProgress('live')).toEqual({ pull: 'done', run: 'active', consent: 'todo' });
  });

  it('blocks step 2 when the code expired', () => {
    expect(launchStepProgress('expired')).toEqual({
      pull: 'done',
      run: 'blocked',
      consent: 'todo',
    });
  });

  it('completes every step once the app is connected', () => {
    expect(launchStepProgress('connected')).toEqual({
      pull: 'done',
      run: 'done',
      consent: 'done',
    });
  });
});

describe('secondsUntil', () => {
  it('counts whole seconds and never goes negative', () => {
    const now = Date.parse('2026-10-07T12:00:00Z');
    expect(secondsUntil('2026-10-07T12:05:00Z', now)).toBe(300);
    expect(secondsUntil('2026-10-07T11:00:00Z', now)).toBe(0);
    expect(secondsUntil('not a date', now)).toBe(0);
  });
});
