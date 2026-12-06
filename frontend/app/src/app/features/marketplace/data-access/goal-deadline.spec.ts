import { GoalSummary } from './course-goals-manage.models';
import { goalDeadlineState, goalOverTargetPercent, goalRemainingMs } from './goal-deadline';

const NOW = new Date(Date.UTC(2026, 9, 20, 12, 0, 0));
const HOUR_MS = 3_600_000;

/** A LocalDateTime string, as tpi-market serializes it, `ms` away from NOW. */
function closesIn(ms: number): string {
  return new Date(NOW.getTime() + ms).toISOString().slice(0, 19);
}

function goal(overrides: Partial<GoalSummary> = {}): GoalSummary {
  return {
    goalId: 1,
    title: 'Proyector',
    status: 'OPEN',
    benefitType: 'ITEM',
    contributionMode: 'FREE',
    targetAmount: 200,
    confirmedAmount: 50,
    progressPercent: 25,
    contributorsCount: 2,
    closesAt: closesIn(3 * 24 * HOUR_MS),
    remainingSeconds: 0,
    ...overrides,
  };
}

describe('goalDeadlineState', () => {
  it('is RUNNING while more than 24 hours remain', () => {
    expect(goalDeadlineState(goal({ closesAt: closesIn(24 * HOUR_MS + 1000) }), NOW)).toBe(
      'RUNNING',
    );
  });

  it('is CLOSING_SOON from exactly 24 hours before the deadline', () => {
    expect(goalDeadlineState(goal({ closesAt: closesIn(24 * HOUR_MS) }), NOW)).toBe('CLOSING_SOON');
    expect(goalDeadlineState(goal({ closesAt: closesIn(1000) }), NOW)).toBe('CLOSING_SOON');
  });

  it('is CLOSING once the deadline is reached or passed', () => {
    expect(goalDeadlineState(goal({ closesAt: closesIn(0) }), NOW)).toBe('CLOSING');
    expect(goalDeadlineState(goal({ closesAt: closesIn(-HOUR_MS) }), NOW)).toBe('CLOSING');
  });

  it('reads a deadline without offset as UTC, not as browser local time', () => {
    // 11:30 UTC is already past NOW (12:00 UTC); read as local time it could look 3 h ahead.
    expect(goalDeadlineState(goal({ closesAt: '2026-10-20T11:30:00' }), NOW)).toBe('CLOSING');
  });

  it('honours an explicit offset', () => {
    // 10:00 at -03:00 is 13:00 UTC: one hour ahead of NOW.
    expect(goalDeadlineState(goal({ closesAt: '2026-10-20T10:00:00-03:00' }), NOW)).toBe(
      'CLOSING_SOON',
    );
  });

  it('is null for any goal that is not OPEN, even with a past deadline', () => {
    for (const status of ['DRAFT', 'SETTLING', 'FUNDED', 'FAILED', 'CANCELLED'] as const) {
      expect(goalDeadlineState(goal({ status, closesAt: closesIn(-HOUR_MS) }), NOW)).toBeNull();
    }
  });

  it('is RUNNING when the deadline cannot be read', () => {
    expect(goalDeadlineState(goal({ closesAt: 'not a date' }), NOW)).toBe('RUNNING');
  });
});

describe('goalRemainingMs', () => {
  it('measures the time left against the given clock', () => {
    expect(goalRemainingMs(goal({ closesAt: closesIn(5 * HOUR_MS) }), NOW)).toBe(5 * HOUR_MS);
  });

  it('is negative once the deadline has passed', () => {
    expect(goalRemainingMs(goal({ closesAt: closesIn(-HOUR_MS) }), NOW)).toBe(-HOUR_MS);
  });

  it('is undefined when the deadline cannot be read', () => {
    expect(goalRemainingMs(goal({ closesAt: '' }), NOW)).toBeUndefined();
  });
});

describe('goalOverTargetPercent', () => {
  it('is null while the confirmed amount has not passed the target', () => {
    expect(goalOverTargetPercent(goal({ confirmedAmount: 150 }))).toBeNull();
  });

  it('is null when the target is reached exactly', () => {
    expect(goalOverTargetPercent(goal({ confirmedAmount: 200 }))).toBeNull();
  });

  it('returns the real percentage once the target is passed', () => {
    expect(goalOverTargetPercent(goal({ confirmedAmount: 500 }))).toBe(250);
  });

  it('rounds down like tpi-market', () => {
    expect(goalOverTargetPercent(goal({ targetAmount: 300, confirmedAmount: 401 }))).toBe(133);
  });

  it('is null when the target is not positive', () => {
    expect(goalOverTargetPercent(goal({ targetAmount: 0, confirmedAmount: 10 }))).toBeNull();
  });
});
