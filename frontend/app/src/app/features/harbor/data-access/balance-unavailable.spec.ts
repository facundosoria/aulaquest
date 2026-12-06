import { describe, expect, it } from 'vitest';

import type { StudentCourse } from '../../courses/data-access/student-courses.models';
import { markBalanceUnavailable } from './balance-unavailable';

function course(id: string, overrides: Partial<StudentCourse> = {}): StudentCourse {
  return {
    id,
    name: id,
    subject: id,
    period: '',
    startDate: '',
    endDate: '',
    active: true,
    status: 'ACTIVE',
    ...overrides,
  };
}

describe('markBalanceUnavailable', () => {
  it('marks the course whose account could not be read, and only that one', () => {
    const marked = markBalanceUnavailable([course('c-1'), course('c-2')], new Set(['c-2']));

    expect(marked.map(item => item.balanceUnavailable ?? false)).toEqual([false, true]);
  });

  it('does not mark a course that already has its stats', () => {
    const withStats = course('c-1', {
      stats: { lives: 3, maxLives: 5, coins: 10, xp: 1, level: 1, currentXp: 1 },
    });

    expect(markBalanceUnavailable([withStats], new Set(['c-1']))[0].balanceUnavailable).toBeFalsy();
  });

  it('returns the same courses when nothing failed', () => {
    const list = [course('c-1')];

    expect(markBalanceUnavailable(list, new Set())).toEqual(list);
  });
});
