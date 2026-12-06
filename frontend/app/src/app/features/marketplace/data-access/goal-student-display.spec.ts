import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed } from '@angular/core/testing';
import { beforeAll, beforeEach, describe, expect, it } from 'vitest';

import { SystemSettingsService } from '../../../core/config/system-settings';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../core/format';

import { GoalStudentView } from './course-goals-student.models';
import {
  GOAL_MIN_VISIBLE_PROGRESS,
  allowanceBlockReason,
  formatGoalDate,
  goalOutcomeText,
  goalProgressBarValue,
  goalProgressPercentLabel,
  hasContributed,
  studentGoalTab,
} from './goal-student-display';

describe('studentGoalTab', () => {
  it.each(['OPEN', 'SETTLING', 'FORFEITING'] as const)('keeps %s under the open tab', status => {
    expect(studentGoalTab(status)).toBe('inProgress');
  });

  it.each(['FUNDED', 'FAILED', 'CANCELLED'] as const)('moves %s to the finished tab', status => {
    expect(studentGoalTab(status)).toBe('finished');
  });
});

describe('formatGoalDate', () => {
  let settings: SystemSettingsStub;
  let format: RegionalFormatService;

  beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

  beforeEach(() => {
    settings = createSystemSettingsStub();
    TestBed.configureTestingModule({
      providers: [{ provide: SystemSettingsService, useValue: settings }],
    });
    format = TestBed.inject(RegionalFormatService);
  });

  it('keeps an unparseable value as is', () => {
    expect(formatGoalDate('not-a-date', format)).toBe('not-a-date');
  });

  it('reads a zoneless date as UTC and shows it in the SYS-02 zone', () => {
    expect(formatGoalDate('2026-11-20T12:00:00', format)).toBe('20/11/2026 09:00');
  });

  it('follows the SYS-03 pattern and the SYS-02 zone', () => {
    settings.settings.update(current => ({
      ...current,
      timeZone: 'Asia/Tokyo',
      dateTimeFormat: 'yyyy-MM-dd hh:mm a',
    }));

    expect(formatGoalDate('2026-11-20T12:00:00', format)).toBe('2026-11-20 09:00 p.\u202fm.');
  });
});

describe('hasContributed', () => {
  it('is false without a contribution', () => {
    expect(hasContributed(null)).toBe(false);
    expect(
      hasContributed({ confirmedAmount: 0, pendingAmount: 0, status: null, remainingAllowance: 5 }),
    ).toBe(false);
  });

  it('is false when the first contribution was rejected', () => {
    expect(
      hasContributed({
        confirmedAmount: 0,
        pendingAmount: 0,
        status: 'REJECTED',
        remainingAllowance: 5,
      }),
    ).toBe(false);
  });

  it('is true for returned or charged contributions', () => {
    expect(
      hasContributed({
        confirmedAmount: 0,
        pendingAmount: 0,
        status: 'RELEASED',
        remainingAllowance: 0,
      }),
    ).toBe(true);
    expect(
      hasContributed({
        confirmedAmount: 40,
        pendingAmount: 0,
        status: 'CHARGED',
        remainingAllowance: 0,
      }),
    ).toBe(true);
  });
});

const openGoal: GoalStudentView = {
  goalId: 1,
  title: 'Meta',
  status: 'OPEN',
  benefitType: 'ITEM',
  contributionMode: 'FREE',
  onFailure: 'REFUND',
  targetAmount: 100,
  confirmedAmount: 40,
  progressPercent: 40,
  contributorsCount: 2,
  closesAt: '2026-11-20T12:00:00',
  remainingSeconds: 3600,
  myContribution: { confirmedAmount: 0, pendingAmount: 0, status: null, remainingAllowance: 60 },
};

const contributor = {
  confirmedAmount: 30,
  pendingAmount: 0,
  status: 'CHARGED' as const,
  remainingAllowance: 0,
};

describe('goalOutcomeText', () => {
  const key = 'marketplace.goals.student.detail.terminal';

  it('has nothing to say while the goal is open', () => {
    expect(goalOutcomeText(openGoal)).toBeNull();
  });

  it('tells contributors and non contributors apart on a funded item goal', () => {
    const funded = { ...openGoal, status: 'FUNDED' as const };
    expect(goalOutcomeText({ ...funded, myContribution: contributor })?.descriptionKey).toBe(
      `${key}.fundedItemContributor`,
    );
    expect(goalOutcomeText(funded)?.descriptionKey).toBe(`${key}.fundedItemNonContributor`);
  });

  it('names the external benefit', () => {
    const outcome = goalOutcomeText({
      ...openGoal,
      status: 'FUNDED',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Punto extra' },
    });
    expect(outcome).toMatchObject({
      tone: 'success',
      descriptionKey: `${key}.fundedExternal`,
      params: { title: 'Punto extra' },
    });
  });

  it('follows the failure policy and the student participation', () => {
    const failed = { ...openGoal, status: 'FAILED' as const };
    expect(goalOutcomeText(failed)?.descriptionKey).toBe(`${key}.failedRefundGeneric`);
    expect(
      goalOutcomeText({ ...failed, onFailure: 'FORFEIT', myContribution: contributor })
        ?.descriptionKey,
    ).toBe(`${key}.failedForfeitContributor`);
  });

  it('covers settling, forfeiting and cancelled goals', () => {
    expect(goalOutcomeText({ ...openGoal, status: 'SETTLING' })?.tone).toBe('info');
    expect(goalOutcomeText({ ...openGoal, status: 'FORFEITING' })?.tone).toBe('warning');
    expect(goalOutcomeText({ ...openGoal, status: 'CANCELLED' })?.descriptionKey).toBe(
      `${key}.cancelledGeneric`,
    );
  });
});

describe('allowanceBlockReason', () => {
  const blocked = (patch: Partial<GoalStudentView>): GoalStudentView => ({
    ...openGoal,
    ...patch,
    myContribution: { ...openGoal.myContribution, remainingAllowance: 0, ...patch.myContribution },
  });

  it('is null while the student can contribute or the goal is not open', () => {
    expect(allowanceBlockReason(openGoal)).toBeNull();
    expect(allowanceBlockReason(blocked({ status: 'FUNDED' }))).toBeNull();
  });

  it('detects a paid fixed quota', () => {
    expect(
      allowanceBlockReason(
        blocked({ contributionMode: 'FIXED', myContribution: { ...contributor, status: 'HELD' } }),
      ),
    ).toBe('fixedPaid');
  });

  it('detects the per-student cap', () => {
    expect(
      allowanceBlockReason(
        blocked({ maxPerStudent: 30, myContribution: { ...contributor, status: 'HELD' } }),
      ),
    ).toBe('maxReached');
  });

  it('otherwise blames the contributions in flight that already cover the goal', () => {
    expect(allowanceBlockReason(blocked({}))).toBe('goalCommitted');
  });
});

describe('goalProgressPercentLabel and goalProgressBarValue (A18)', () => {
  it('shows "<1" and minimum visible bar fill when confirmed > 0 rounds to 0%', () => {
    expect(goalProgressPercentLabel(134, 676767, 0)).toBe('<1');
    expect(goalProgressPercentLabel(1, 1000, 0.1)).toBe('<1');
    expect(goalProgressBarValue(134, 676767, 0)).toBe(GOAL_MIN_VISIBLE_PROGRESS);
  });

  it('keeps "0" and 0 fill when no coins have been confirmed yet', () => {
    expect(goalProgressPercentLabel(0, 1000, 0)).toBe('0');
    expect(goalProgressBarValue(0, 1000, 0)).toBe(0);
  });

  it('clamps normal and over-target percentages into [0, 100]', () => {
    expect(goalProgressPercentLabel(400, 1000, 40)).toBe('40');
    expect(goalProgressBarValue(400, 1000, 40)).toBe(40);
    expect(goalProgressPercentLabel(1200, 1000, 120)).toBe('100');
    expect(goalProgressBarValue(1200, 1000, 120)).toBe(100);
  });
});
