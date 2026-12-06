import { describe, expect, it } from 'vitest';

import { GoalMyContribution, GoalStudentView } from './course-goals-student.models';
import {
  clampContribution,
  contributionAmountError,
  contributionBlockReason,
  contributionCap,
  fixedContribution,
  minimumApplies,
} from './goal-contribution-rules';

const noContribution: GoalMyContribution = {
  confirmedAmount: 0,
  pendingAmount: 0,
  status: null,
  remainingAllowance: 200,
};

function freeGoal(
  patch: Partial<GoalStudentView> = {},
  mine: Partial<GoalMyContribution> = {},
): GoalStudentView {
  return {
    goalId: 1,
    title: 'Meta',
    status: 'OPEN',
    benefitType: 'ITEM',
    contributionMode: 'FREE',
    minContribution: 20,
    maxPerStudent: 200,
    fixedAmount: null,
    onFailure: 'REFUND',
    targetAmount: 1000,
    confirmedAmount: 400,
    progressPercent: 40,
    contributorsCount: 3,
    closesAt: '2026-11-20T12:00:00',
    remainingSeconds: 3600,
    ...patch,
    myContribution: { ...noContribution, ...mine },
  };
}

function fixedGoal(
  patch: Partial<GoalStudentView> = {},
  mine: Partial<GoalMyContribution> = {},
): GoalStudentView {
  return freeGoal(
    {
      contributionMode: 'FIXED',
      fixedAmount: 50,
      minContribution: null,
      maxPerStudent: null,
      ...patch,
    },
    { remainingAllowance: 50, ...mine },
  );
}

describe('contributionCap (D6)', () => {
  it('is the remaining allowance', () => {
    expect(contributionCap(freeGoal())).toBe(200);
  });

  it('never exceeds what the goal is missing', () => {
    expect(contributionCap(freeGoal({ confirmedAmount: 950 }))).toBe(50);
  });

  it('is zero when the goal is not open or nothing is left', () => {
    expect(contributionCap(freeGoal({ status: 'SETTLING' }))).toBe(0);
    expect(contributionCap(freeGoal({}, { remainingAllowance: 0 }))).toBe(0);
    expect(contributionCap(freeGoal({ confirmedAmount: 1000 }))).toBe(0);
  });
});

describe('contributionCap by available balance (Task-11814)', () => {
  it('is the lowest of the goal rule and the available balance', () => {
    expect(contributionCap(freeGoal(), 94)).toBe(94);
    expect(contributionCap(freeGoal(), 500)).toBe(200);
  });

  it('floors a fractional balance to whole coins', () => {
    expect(contributionCap(freeGoal(), 94.9)).toBe(94);
  });

  it('is zero without balance', () => {
    expect(contributionCap(freeGoal(), 0)).toBe(0);
  });

  it('ignores an unknown balance, as before', () => {
    expect(contributionCap(freeGoal(), null)).toBe(200);
    expect(contributionCap(freeGoal(), undefined)).toBe(200);
  });
});

describe('clampContribution by available balance (Task-11814)', () => {
  it('lowers an amount above the balance to the balance', () => {
    expect(clampContribution('200', freeGoal(), 94)).toEqual({ amount: 94, clamped: true });
  });

  it('keeps an amount within the balance', () => {
    expect(clampContribution('90', freeGoal(), 94)).toEqual({ amount: 90, clamped: false });
  });

  it('does not limit by balance when it is unknown', () => {
    expect(clampContribution('200', freeGoal(), null)).toEqual({ amount: 200, clamped: false });
    expect(clampContribution('200', freeGoal())).toEqual({ amount: 200, clamped: false });
  });
});

describe('clampContribution', () => {
  it('keeps an amount within the cap', () => {
    expect(clampContribution('120', freeGoal())).toEqual({ amount: 120, clamped: false });
  });

  it('lowers an amount above the cap', () => {
    expect(clampContribution('500', freeGoal())).toEqual({ amount: 200, clamped: true });
  });

  it('drops decimals, which the backend rejects', () => {
    expect(clampContribution('30.7', freeGoal())).toEqual({ amount: 30, clamped: true });
  });

  it('treats empty, zero, negative or invalid values as no amount', () => {
    for (const raw of ['', '  ', '0', '-5', 'abc', '0.4']) {
      expect(clampContribution(raw, freeGoal()).amount).toBeNull();
    }
  });
});

describe('minimumApplies (D14)', () => {
  it('applies to a first free contribution', () => {
    expect(minimumApplies(freeGoal())).toBe(true);
  });

  it('does not apply once the student contributed', () => {
    expect(minimumApplies(freeGoal({}, { confirmedAmount: 30 }))).toBe(false);
  });

  it('does not apply to the contribution that completes the goal', () => {
    expect(minimumApplies(freeGoal({ confirmedAmount: 990 }))).toBe(false);
  });

  it('does not apply without a minimum or in fixed mode', () => {
    expect(minimumApplies(freeGoal({ minContribution: null }))).toBe(false);
    expect(minimumApplies(fixedGoal())).toBe(false);
  });
});

describe('contributionAmountError', () => {
  it('requires an amount', () => {
    expect(contributionAmountError(null, freeGoal())).toBe('required');
  });

  it('enforces the minimum on a first contribution', () => {
    expect(contributionAmountError(10, freeGoal())).toBe('belowMinimum');
    expect(contributionAmountError(20, freeGoal())).toBeNull();
  });

  it('lets the last contribution go below the minimum', () => {
    expect(contributionAmountError(10, freeGoal({ confirmedAmount: 990 }))).toBeNull();
  });
});

describe('fixedContribution (D8)', () => {
  it('charges the whole quota', () => {
    expect(fixedContribution(fixedGoal())).toEqual({ amount: 50, isRemainder: false });
  });

  it('charges only what is missing when that is less than the quota', () => {
    expect(
      fixedContribution(fixedGoal({ confirmedAmount: 970 }, { remainingAllowance: 30 })),
    ).toEqual({
      amount: 30,
      isRemainder: true,
    });
  });

  it('is null once the quota was paid or in free mode', () => {
    expect(
      fixedContribution(fixedGoal({}, { confirmedAmount: 50, remainingAllowance: 0 })),
    ).toBeNull();
    expect(fixedContribution(freeGoal())).toBeNull();
  });
});

describe('contributionBlockReason', () => {
  it('is null while the student can contribute', () => {
    expect(contributionBlockReason(freeGoal())).toBeNull();
  });

  it('blocks a goal that is not open', () => {
    expect(contributionBlockReason(freeGoal({ status: 'FUNDED' }))).toBe('notOpen');
  });

  it('blocks while a contribution is in flight (D15)', () => {
    expect(contributionBlockReason(freeGoal({}, { pendingAmount: 20 }))).toBe('inFlight');
  });

  it('explains a zero allowance', () => {
    expect(
      contributionBlockReason(fixedGoal({}, { confirmedAmount: 50, remainingAllowance: 0 })),
    ).toBe('fixedPaid');
    expect(
      contributionBlockReason(freeGoal({}, { confirmedAmount: 200, remainingAllowance: 0 })),
    ).toBe('maxReached');
    expect(contributionBlockReason(freeGoal({}, { remainingAllowance: 0 }))).toBe('goalCommitted');
  });

  describe('insufficientBalance (Task-11814)', () => {
    it('blocks a free goal when the balance is zero', () => {
      expect(contributionBlockReason(freeGoal(), 0)).toBe('insufficientBalance');
    });

    it('blocks a free first contribution when the balance is below the minimum', () => {
      expect(contributionBlockReason(freeGoal(), 19)).toBe('insufficientBalance');
    });

    it('does not block when the balance just reaches the minimum', () => {
      expect(contributionBlockReason(freeGoal(), 20)).toBeNull();
    });

    it('does not apply the minimum once the student contributed', () => {
      expect(contributionBlockReason(freeGoal({}, { confirmedAmount: 30 }), 5)).toBeNull();
    });

    it('still blocks a student who already contributed when the balance is zero', () => {
      const contributed = freeGoal({}, { confirmedAmount: 30, remainingAllowance: 170 });
      expect(contributionBlockReason(contributed, 0)).toBe('insufficientBalance');
      expect(contributionBlockReason(contributed, 1)).toBeNull();
    });

    it('does not apply the minimum to the contribution that completes the goal', () => {
      expect(
        contributionBlockReason(freeGoal({ confirmedAmount: 990 }, { remainingAllowance: 10 }), 10),
      ).toBeNull();
    });

    it('blocks a fixed goal when the balance is below the quota', () => {
      expect(contributionBlockReason(fixedGoal(), 49)).toBe('insufficientBalance');
    });

    it('does not block a fixed goal when the balance just covers the quota', () => {
      expect(contributionBlockReason(fixedGoal(), 50)).toBeNull();
    });

    it('blocks a fixed goal when the balance is below what is missing', () => {
      const goal = fixedGoal({ confirmedAmount: 970 }, { remainingAllowance: 30 });
      expect(contributionBlockReason(goal, 29)).toBe('insufficientBalance');
      expect(contributionBlockReason(goal, 30)).toBeNull();
    });

    it('does not block when the balance is unknown', () => {
      expect(contributionBlockReason(freeGoal(), null)).toBeNull();
      expect(contributionBlockReason(freeGoal(), undefined)).toBeNull();
      expect(contributionBlockReason(fixedGoal(), null)).toBeNull();
    });

    it('keeps the more specific reasons first', () => {
      expect(contributionBlockReason(freeGoal({ status: 'FUNDED' }), 0)).toBe('notOpen');
      expect(contributionBlockReason(freeGoal({}, { pendingAmount: 20 }), 0)).toBe('inFlight');
      expect(
        contributionBlockReason(freeGoal({}, { confirmedAmount: 200, remainingAllowance: 0 }), 0),
      ).toBe('maxReached');
    });
  });
});
