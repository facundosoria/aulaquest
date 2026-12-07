import { describe, expect, it } from 'vitest';
import {
  addCalendarMonths,
  goalMaxClosesAt,
  isRewardItemAllowed,
  isWholeCoin,
  MAX_GOAL_COIN_AMOUNT,
  parseGoalAmountText,
  toDateTimeLocalValue,
  validateGoalCreate,
  validateGoalUpdate,
  validateRestrictedUpdate,
} from './course-goals-manage-rules';
import { GoalCreateRequest, GoalProfessorView } from './course-goals-manage.models';
import { toMarketDateTime } from './goal-closes-at';

describe('course-goals-manage-rules', () => {
  describe('isWholeCoin', () => {
    it('accepts null, undefined and integers', () => {
      expect(isWholeCoin(null)).toBe(true);
      expect(isWholeCoin(undefined)).toBe(true);
      expect(isWholeCoin(0)).toBe(true);
      expect(isWholeCoin(100)).toBe(true);
      expect(isWholeCoin(-5)).toBe(true);
    });

    it('rejects decimal numbers', () => {
      expect(isWholeCoin(10.5)).toBe(false);
      expect(isWholeCoin(0.01)).toBe(false);
    });
  });

  describe('isRewardItemAllowed (CA2, D28)', () => {
    it('accepts SHIELD items', () => {
      expect(isRewardItemAllowed('SHIELD', undefined)).toBe(true);
    });

    it('accepts PER_EXAM boosts', () => {
      expect(isRewardItemAllowed('BOOST_XP', 'PER_EXAM')).toBe(true);
      expect(isRewardItemAllowed('BOOST_COINS', 'PER_EXAM')).toBe(true);
    });

    it('rejects TTL boosts', () => {
      expect(isRewardItemAllowed('BOOST_XP', 'TTL')).toBe(false);
      expect(isRewardItemAllowed('BOOST_COINS', 'TTL')).toBe(false);
    });

    it('rejects LIFE items', () => {
      expect(isRewardItemAllowed('LIFE', undefined)).toBe(false);
    });

    it('rejects undefined itemType', () => {
      expect(isRewardItemAllowed(undefined, undefined)).toBe(false);
    });
  });

  describe('validateGoalCreate (CA1, §3.1)', () => {
    const fixedNow = new Date('2026-10-18T12:00:00Z');
    const validFuture = '2026-11-18T12:00:00Z';

    it('validates required title and bounds', () => {
      expect(validateGoalCreate({ title: '' }, fixedNow)['title']).toBe(
        'marketplace.goals.validation.titleRequired',
      );

      expect(validateGoalCreate({ title: '   ' }, fixedNow)['title']).toBe(
        'marketplace.goals.validation.titleRequired',
      );

      expect(validateGoalCreate({ title: 'a'.repeat(151) }, fixedNow)['title']).toBe(
        'marketplace.goals.validation.titleTooLong',
      );
    });

    it('validates targetAmount', () => {
      expect(validateGoalCreate({ targetAmount: undefined }, fixedNow)['targetAmount']).toBe(
        'marketplace.goals.validation.targetAmountRequired',
      );

      expect(validateGoalCreate({ targetAmount: 0 }, fixedNow)['targetAmount']).toBe(
        'marketplace.goals.validation.targetAmountPositive',
      );

      expect(validateGoalCreate({ targetAmount: -10 }, fixedNow)['targetAmount']).toBe(
        'marketplace.goals.validation.targetAmountPositive',
      );

      expect(validateGoalCreate({ targetAmount: 50.5 }, fixedNow)['targetAmount']).toBe(
        'marketplace.goals.validation.targetAmountWhole',
      );
    });

    it('validates benefitType ITEM exclusivity', () => {
      const missingReward = validateGoalCreate(
        { benefitType: 'ITEM', rewardItem: undefined },
        fixedNow,
      );
      expect(missingReward['rewardItem']).toBe('marketplace.goals.validation.rewardItemRequired');

      const withExternal = validateGoalCreate(
        {
          benefitType: 'ITEM',
          rewardItem: { sourceOfferId: 10, itemType: 'SHIELD' },
          externalBenefit: { title: 'Extra benefit' },
        },
        fixedNow,
      );
      expect(withExternal['externalBenefit']).toBe(
        'marketplace.goals.validation.externalBenefitForbidden',
      );
    });

    it('validates benefitType EXTERNAL exclusivity', () => {
      const missingExternal = validateGoalCreate(
        { benefitType: 'EXTERNAL', externalBenefit: undefined },
        fixedNow,
      );
      expect(missingExternal['externalBenefit']).toBe(
        'marketplace.goals.validation.externalBenefitRequired',
      );

      const withReward = validateGoalCreate(
        {
          benefitType: 'EXTERNAL',
          externalBenefit: { title: 'Exam Bonus' },
          rewardItem: { sourceOfferId: 10, itemType: 'SHIELD' },
        },
        fixedNow,
      );
      expect(withReward['rewardItem']).toBe('marketplace.goals.validation.rewardItemForbidden');
    });

    it('validates FREE contribution mode parameters', () => {
      const fixedInFree = validateGoalCreate(
        {
          contributionMode: 'FREE',
          targetAmount: 100,
          fixedAmount: 20,
        },
        fixedNow,
      );
      expect(fixedInFree['fixedAmount']).toBe(
        'marketplace.goals.validation.fixedAmountForbiddenInFree',
      );

      const invalidMin = validateGoalCreate(
        {
          contributionMode: 'FREE',
          targetAmount: 100,
          minContribution: 0,
        },
        fixedNow,
      );
      expect(invalidMin['minContribution']).toBe(
        'marketplace.goals.validation.minContributionPositive',
      );

      const minExceedsTarget = validateGoalCreate(
        {
          contributionMode: 'FREE',
          targetAmount: 100,
          minContribution: 150,
        },
        fixedNow,
      );
      expect(minExceedsTarget['minContribution']).toBe(
        'marketplace.goals.validation.minContributionExceedsTarget',
      );

      const maxBelowMin = validateGoalCreate(
        {
          contributionMode: 'FREE',
          targetAmount: 100,
          minContribution: 20,
          maxPerStudent: 10,
        },
        fixedNow,
      );
      expect(maxBelowMin['maxPerStudent']).toBe(
        'marketplace.goals.validation.maxPerStudentBelowMin',
      );
    });

    it('validates FIXED contribution mode parameters', () => {
      const missingFixed = validateGoalCreate(
        {
          contributionMode: 'FIXED',
          targetAmount: 100,
        },
        fixedNow,
      );
      expect(missingFixed['fixedAmount']).toBe(
        'marketplace.goals.validation.fixedAmountRequiredInFixed',
      );

      const minInFixed = validateGoalCreate(
        {
          contributionMode: 'FIXED',
          targetAmount: 100,
          fixedAmount: 20,
          minContribution: 10,
        },
        fixedNow,
      );
      expect(minInFixed['minContribution']).toBe(
        'marketplace.goals.validation.minContributionForbiddenInFixed',
      );

      const maxInFixed = validateGoalCreate(
        {
          contributionMode: 'FIXED',
          targetAmount: 100,
          fixedAmount: 20,
          maxPerStudent: 50,
        },
        fixedNow,
      );
      expect(maxInFixed['maxPerStudent']).toBe(
        'marketplace.goals.validation.maxPerStudentForbiddenInFixed',
      );

      const fixedExceedsTarget = validateGoalCreate(
        {
          contributionMode: 'FIXED',
          targetAmount: 50,
          fixedAmount: 100,
        },
        fixedNow,
      );
      expect(fixedExceedsTarget['fixedAmount']).toBe(
        'marketplace.goals.validation.fixedAmountExceedsTarget',
      );
    });

    it('validates closesAt future and max duration', () => {
      const pastClosesAt = validateGoalCreate({ closesAt: '2026-10-17T12:00:00Z' }, fixedNow);
      expect(pastClosesAt['closesAt']).toBe('marketplace.goals.validation.closesAtMustBeFuture');

      const exceedsClosesAt = validateGoalCreate({ closesAt: '2027-01-01T12:00:00Z' }, fixedNow);
      expect(exceedsClosesAt['closesAt']).toBe(
        'marketplace.goals.validation.closesAtDurationExceeded',
      );
    });

    it('returns empty errors for a completely valid payload', () => {
      const errors = validateGoalCreate(
        {
          title: 'Laboratorio de Redes',
          description: 'Financiamiento de switches Cisco',
          targetAmount: 1000,
          benefitType: 'ITEM',
          rewardItem: { sourceOfferId: 1, itemType: 'SHIELD' },
          contributionMode: 'FREE',
          minContribution: 10,
          maxPerStudent: 100,
          closesAt: validFuture,
        },
        fixedNow,
      );
      expect(Object.keys(errors)).toHaveLength(0);
    });
  });

  describe('validateRestrictedUpdate (CA3, D12)', () => {
    const baseGoal: GoalProfessorView = {
      goalId: 1,
      title: 'Meta original',
      description: 'Desc',
      status: 'OPEN',
      benefitType: 'ITEM',
      rewardItem: { sourceOfferId: 1, itemType: 'SHIELD' },
      contributionMode: 'FREE',
      minContribution: 50,
      maxPerStudent: 200,
      onFailure: 'FORFEIT',
      targetAmount: 1000,
      confirmedAmount: 300,
      committedAmount: 350,
      progressPercent: 30,
      contributorsCount: 3,
      closesAt: '2026-11-20T12:00:00Z',
      remainingSeconds: 10000,
      hasContributions: true,
    };

    it('returns no errors when there are no contributions', () => {
      const noContributionsGoal = { ...baseGoal, hasContributions: false, committedAmount: 0 };
      const errors = validateRestrictedUpdate(noContributionsGoal, {
        targetAmount: 2000,
        benefitType: 'EXTERNAL',
      });
      expect(Object.keys(errors)).toHaveLength(0);
    });

    it('prevents changing immutable fields with contributions', () => {
      const errors = validateRestrictedUpdate(baseGoal, {
        benefitType: 'EXTERNAL',
        rewardItem: { sourceOfferId: 2 },
        contributionMode: 'FIXED',
        closesAt: '2026-12-01T12:00:00Z',
      });

      expect(errors['benefitType']).toBe('marketplace.goals.validation.immutableWithContributions');
      expect(errors['rewardItem']).toBe('marketplace.goals.validation.immutableWithContributions');
      expect(errors['contributionMode']).toBe(
        'marketplace.goals.validation.immutableWithContributions',
      );
      expect(errors['closesAt']).toBe(
        'marketplace.goals.validation.immutableClosesAtWithContributions',
      );
    });

    it('only permits onFailure transition from FORFEIT to REFUND', () => {
      const validTransition = validateRestrictedUpdate(baseGoal, {
        onFailure: 'REFUND',
      });
      expect(validTransition['onFailure']).toBeUndefined();

      const refundGoal = { ...baseGoal, onFailure: 'REFUND' as const };
      const invalidTransition = validateRestrictedUpdate(refundGoal, {
        onFailure: 'FORFEIT',
      });
      expect(invalidTransition['onFailure']).toBe(
        'marketplace.goals.validation.onFailureOnlyRefundWithContributions',
      );
    });

    it('only permits targetAmount reduction, bounded by committed amount', () => {
      const increaseAttempt = validateRestrictedUpdate(baseGoal, {
        targetAmount: 1500,
      });
      expect(increaseAttempt['targetAmount']).toBe(
        'marketplace.goals.validation.targetAmountOnlyDownward',
      );

      const belowCommitted = validateRestrictedUpdate(baseGoal, {
        targetAmount: 200, // committed is 350
      });
      expect(belowCommitted['targetAmount']).toBe(
        'marketplace.goals.validation.targetAmountBelowCommitted',
      );

      const validReduction = validateRestrictedUpdate(baseGoal, {
        targetAmount: 800,
      });
      expect(validReduction['targetAmount']).toBeUndefined();
    });

    it('only permits minContribution reduction', () => {
      const increaseMin = validateRestrictedUpdate(baseGoal, {
        minContribution: 80, // original is 50
      });
      expect(increaseMin['minContribution']).toBe(
        'marketplace.goals.validation.minContributionOnlyDownward',
      );

      const validMinReduction = validateRestrictedUpdate(baseGoal, {
        minContribution: 30,
      });
      expect(validMinReduction['minContribution']).toBeUndefined();

      const goalWithoutMin = { ...baseGoal, minContribution: undefined };
      const addMinAttempt = validateRestrictedUpdate(goalWithoutMin, {
        minContribution: 20,
      });
      expect(addMinAttempt['minContribution']).toBe(
        'marketplace.goals.validation.cannotAddMinContribution',
      );
    });

    it('only permits maxPerStudent increase', () => {
      const decreaseMax = validateRestrictedUpdate(baseGoal, {
        maxPerStudent: 150, // original is 200
      });
      expect(decreaseMax['maxPerStudent']).toBe(
        'marketplace.goals.validation.maxPerStudentOnlyUpward',
      );

      const validMaxIncrease = validateRestrictedUpdate(baseGoal, {
        maxPerStudent: 300,
      });
      expect(validMaxIncrease['maxPerStudent']).toBeUndefined();

      const goalWithoutMax = { ...baseGoal, maxPerStudent: undefined };
      const addMaxAttempt = validateRestrictedUpdate(goalWithoutMax, {
        maxPerStudent: 500,
      });
      expect(addMaxAttempt['maxPerStudent']).toBe(
        'marketplace.goals.validation.cannotAddMaxPerStudent',
      );
    });
  });

  describe('max closing date, precise to the minute (issue #11153)', () => {
    /** The form works on local times picked with minute precision; the clock has seconds. */
    const reference = new Date(2026, 9, 18, 12, 0, 30, 500);
    // The rules get tpi-market values (UTC, no offset); the input value is converted first.
    const atMax = toMarketDateTime('2026-12-18T12:00');
    const oneMinuteAfterMax = toMarketDateTime('2026-12-18T12:01');

    it('is two calendar months after the reference, floored to the minute', () => {
      expect(goalMaxClosesAt(null, reference)).toEqual(new Date(2026, 11, 18, 12, 0, 0, 0));
    });

    it('counts from the publication date once the goal is published', () => {
      expect(goalMaxClosesAt(new Date(2026, 9, 1, 9, 15, 42), reference)).toEqual(
        new Date(2026, 11, 1, 9, 15, 0, 0),
      );
    });

    it('accepts the max itself and rejects one minute after it on create', () => {
      expect(validateGoalCreate({ closesAt: atMax }, reference)['closesAt']).toBeUndefined();
      expect(validateGoalCreate({ closesAt: oneMinuteAfterMax }, reference)['closesAt']).toBe(
        'marketplace.goals.validation.closesAtDurationExceeded',
      );
    });

    it('accepts the max itself and rejects one minute after it on update', () => {
      const published: GoalProfessorView = {
        goalId: 1,
        title: 'Meta',
        status: 'OPEN',
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Bono' },
        contributionMode: 'FREE',
        targetAmount: 100,
        confirmedAmount: 0,
        committedAmount: 0,
        progressPercent: 0,
        contributorsCount: 0,
        closesAt: '2026-11-01T12:00',
        remainingSeconds: 1000,
        onFailure: 'REFUND',
        hasContributions: false,
        // The reference clock, as tpi-market sends it: UTC without offset.
        publishedAt: `${toMarketDateTime('2026-10-18T12:00:30')}.500`,
      };

      expect(validateGoalUpdate(published, { closesAt: atMax }, reference)['closesAt']).toBe(
        undefined,
      );
      expect(
        validateGoalUpdate(published, { closesAt: oneMinuteAfterMax }, reference)['closesAt'],
      ).toBe('marketplace.goals.validation.closesAtDurationExceeded');
    });

    it('clips a month-end reference to the last day of February', () => {
      const max = goalMaxClosesAt(null, new Date(2026, 11, 31, 18, 30, 15));
      expect(toDateTimeLocalValue(max)).toBe('2027-02-28T18:30');

      const leap = goalMaxClosesAt(null, new Date(2027, 11, 31, 18, 30, 15));
      expect(toDateTimeLocalValue(leap)).toBe('2028-02-29T18:30');
    });

    it('formats the max as a datetime-local value in local time', () => {
      expect(toDateTimeLocalValue(new Date(2026, 0, 5, 7, 3, 59))).toBe('2026-01-05T07:03');
    });
  });

  describe('addCalendarMonths', () => {
    it('clips days to month end for 31-day months overflowing into 30-day months', () => {
      const oct31 = new Date(Date.UTC(2026, 9, 31, 12, 0, 0)); // Oct 31, 2026
      const apr30 = addCalendarMonths(oct31, 6);
      expect(apr30.getUTCFullYear()).toBe(2027);
      expect(apr30.getUTCMonth()).toBe(3); // April (0-indexed)
      expect(apr30.getUTCDate()).toBe(30);
    });

    it('clips days to 28/29 for February', () => {
      const jan31Leap = new Date(Date.UTC(2024, 0, 31, 10, 0, 0));
      const febLeap = addCalendarMonths(jan31Leap, 1);
      expect(febLeap.getUTCFullYear()).toBe(2024);
      expect(febLeap.getUTCMonth()).toBe(1); // Feb
      expect(febLeap.getUTCDate()).toBe(29);

      const jan31Normal = new Date(Date.UTC(2025, 0, 31, 10, 0, 0));
      const febNormal = addCalendarMonths(jan31Normal, 1);
      expect(febNormal.getUTCFullYear()).toBe(2025);
      expect(febNormal.getUTCMonth()).toBe(1);
      expect(febNormal.getUTCDate()).toBe(28);
    });
  });

  describe('validateGoalUpdate', () => {
    const draftGoal: GoalProfessorView = {
      goalId: 10,
      title: 'Draft Goal',
      status: 'DRAFT',
      benefitType: 'ITEM',
      rewardItem: {
        itemType: 'SHIELD',
        customName: 'Escudo',
        sourceOfferId: 1,
      },
      contributionMode: 'FREE',
      targetAmount: 500,
      confirmedAmount: 0,
      committedAmount: 0,
      progressPercent: 0,
      contributorsCount: 0,
      closesAt: '2026-12-01T23:59:59Z',
      remainingSeconds: 10000,
      onFailure: 'REFUND',
      hasContributions: false,
    };

    const contributedGoal: GoalProfessorView = {
      ...draftGoal,
      status: 'OPEN',
      confirmedAmount: 200,
      committedAmount: 200,
      contributorsCount: 2,
      hasContributions: true,
    };

    it('allows changing benefit and amounts when there are NO contributions', () => {
      const errors = validateGoalUpdate(draftGoal, {
        title: 'New Title',
        targetAmount: 1000,
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Bono parcial', description: 'Desc' },
      });
      expect(Object.keys(errors)).toHaveLength(0);
    });

    it('rejects changes to immutable fields when there ARE contributions', () => {
      const errors = validateGoalUpdate(contributedGoal, {
        targetAmount: 1500, // Attempted upward increase
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'New external benefit' },
        fixedAmount: 50,
        closesAt: '2027-01-01T00:00:00Z',
      });

      expect(errors['targetAmount']).toBe('marketplace.goals.validation.targetAmountOnlyDownward');
      expect(errors['benefitType']).toBe('marketplace.goals.validation.immutableWithContributions');
      expect(errors['externalBenefit']).toBe(
        'marketplace.goals.validation.immutableWithContributions',
      );
      expect(errors['fixedAmount']).toBe('marketplace.goals.validation.immutableWithContributions');
      expect(errors['closesAt']).toBe(
        'marketplace.goals.validation.immutableClosesAtWithContributions',
      );
    });

    it('validates effective required fields on mode and benefit updates (R1-3)', () => {
      // Switching from FREE to FIXED without fixedAmount is rejected
      const missingFixed = validateGoalUpdate(draftGoal, {
        contributionMode: 'FIXED',
      });
      expect(missingFixed['fixedAmount']).toBe(
        'marketplace.goals.validation.fixedAmountRequiredInFixed',
      );

      // Switching to EXTERNAL with empty title is rejected
      const emptyExternal = validateGoalUpdate(draftGoal, {
        benefitType: 'EXTERNAL',
        externalBenefit: { title: '   ', description: '' },
      });
      expect(emptyExternal['externalBenefit']).toBe(
        'marketplace.goals.validation.externalBenefitRequired',
      );

      // Switching from EXTERNAL to ITEM without reward is rejected
      const externalOriginal: GoalProfessorView = {
        ...draftGoal,
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Bono', description: 'Desc' },
        rewardItem: undefined,
      };
      const missingReward = validateGoalUpdate(externalOriginal, {
        benefitType: 'ITEM',
      });
      expect(missingReward['rewardItem']).toBe('marketplace.goals.validation.rewardItemRequired');
    });

    it('validates multiplier boundaries on create and update (N1)', () => {
      const fixedNow = new Date('2026-10-18T12:00:00Z');
      const baseBoostPayload = (multiplier: number): GoalCreateRequest => ({
        title: 'Meta con boost',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl-1',
          itemType: 'BOOST_XP',
          customName: 'Boost XP',
          configuration: {
            boostMode: 'PER_EXAM',
            multiplier,
            attempts: 1,
          },
        },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-12-01T23:59:59Z',
      });

      // 1.09 rejected
      const res109 = validateGoalCreate(baseBoostPayload(1.09), fixedNow);
      expect(res109['rewardMultiplier']).toBe('marketplace.goals.validation.multiplierMin');

      // 1.10, 1.50, 1.99 accepted
      expect(
        validateGoalCreate(baseBoostPayload(1.1), fixedNow)['rewardMultiplier'],
      ).toBeUndefined();
      expect(
        validateGoalCreate(baseBoostPayload(1.5), fixedNow)['rewardMultiplier'],
      ).toBeUndefined();
      expect(
        validateGoalCreate(baseBoostPayload(1.99), fixedNow)['rewardMultiplier'],
      ).toBeUndefined();
      // @Digits(integer = 2, fraction = 2): a third decimal is rejected.
      expect(validateGoalCreate(baseBoostPayload(1.105), fixedNow)['rewardMultiplier']).toBe(
        'marketplace.goals.validation.multiplierMin',
      );

      // On update without contributions
      const update109 = validateGoalUpdate(draftGoal, {
        rewardItem: {
          templateId: 'tpl-1',
          itemType: 'BOOST_XP',
          customName: 'Boost XP',
          configuration: {
            boostMode: 'PER_EXAM',
            multiplier: 1.09,
            attempts: 1,
          },
        },
      });
      expect(update109['rewardMultiplier']).toBe('marketplace.goals.validation.multiplierMin');

      const update150 = validateGoalUpdate(draftGoal, {
        rewardItem: {
          templateId: 'tpl-1',
          itemType: 'BOOST_XP',
          customName: 'Boost XP',
          configuration: {
            boostMode: 'PER_EXAM',
            multiplier: 1.5,
            attempts: 1,
          },
        },
      });
      expect(update150['rewardMultiplier']).toBeUndefined();
    });

    it('requires a description on template copies, accepting it empty (GoalRewardItemDto)', () => {
      const fixedNow = new Date('2026-10-18T12:00:00Z');
      const shield = (customDescription?: string): GoalCreateRequest => ({
        title: 'Meta con escudo',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl-shield',
          itemType: 'SHIELD',
          customName: 'Escudo',
          customDescription,
          configuration: { charges: 2 },
        },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-12-01T23:59:59Z',
      });

      expect(validateGoalCreate(shield(undefined), fixedNow)['rewardCustomDescription']).toBe(
        'marketplace.goals.validation.rewardCustomDescriptionRequired',
      );
      // A complete template request is valid as a whole, with an empty description.
      expect(validateGoalCreate(shield(''), fixedNow)).toEqual({});
    });

    it('validates required mechanics for SHIELD charges', () => {
      const fixedNow = new Date('2026-10-18T12:00:00Z');
      const shieldNoCharges: GoalCreateRequest = {
        title: 'Meta con escudo',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl-shield',
          itemType: 'SHIELD',
          customName: 'Escudo',
          configuration: {
            charges: 0,
          },
        },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-12-01T23:59:59Z',
      };
      const res = validateGoalCreate(shieldNoCharges, fixedNow);
      expect(res['rewardCharges']).toBe('marketplace.goals.validation.chargesPositive');

      const tooManyCharges: Partial<GoalCreateRequest> = {
        title: 'Meta con escudo',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl',
          itemType: 'SHIELD',
          customName: 'Escudo',
          customDescription: '',
          configuration: { charges: 100 },
        },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-12-01T23:59:59Z',
      };
      expect(validateGoalCreate(tooManyCharges, fixedNow)['rewardCharges']).toBe(
        'marketplace.goals.validation.chargesMax',
      );
    });

    it('rejects a reward multiplier and attempts above the caps', () => {
      const boost = (multiplier: number, attempts: number): Partial<GoalCreateRequest> => ({
        title: 'Meta',
        benefitType: 'ITEM',
        rewardItem: {
          templateId: 'tpl',
          itemType: 'BOOST_XP',
          customName: 'Boost',
          customDescription: '',
          configuration: { multiplier, attempts, boostMode: 'PER_EXAM' },
        },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-12-01T23:59:59Z',
      });

      const now = new Date('2026-11-01T12:00:00Z');
      const within = validateGoalCreate(boost(10, 99), now);
      expect(within['rewardMultiplier']).toBeUndefined();
      expect(within['rewardAttempts']).toBeUndefined();

      const above = validateGoalCreate(boost(10.01, 100), now);
      expect(above['rewardMultiplier']).toBe('marketplace.goals.validation.multiplierMax');
      expect(above['rewardAttempts']).toBe('marketplace.goals.validation.attemptsMax');
    });
  });

  describe('coin amount cap (el equipo del módulo)', () => {
    const CAP = MAX_GOAL_COIN_AMOUNT;
    const fixedNow = new Date('2026-10-18T12:00:00Z');
    // Only what the amount rules read; the rest of the view does not take part.
    const draft = {
      contributionMode: 'FREE',
      targetAmount: 500,
      committedAmount: 0,
      hasContributions: false,
    } as GoalProfessorView;
    const fields = [
      ['targetAmount', 'FREE'],
      ['minContribution', 'FREE'],
      ['maxPerStudent', 'FREE'],
      ['fixedAmount', 'FIXED'],
    ] as const;
    const amounts = (
      field: string,
      mode: 'FREE' | 'FIXED',
      amount: number,
    ): Partial<GoalCreateRequest> => ({
      contributionMode: mode,
      targetAmount: CAP,
      [field]: amount,
    });

    it('matches the back-end ceiling of ten whole digits', () => {
      expect(CAP).toBe(9_999_999_999);
    });

    it.each(fields)('accepts %s at the cap and rejects anything above it', (field, mode) => {
      const overflow = parseGoalAmountText('9'.repeat(400))!; // Infinity
      const results = [CAP, CAP + 1, overflow].flatMap(amount => [
        validateGoalCreate(amounts(field, mode, amount), fixedNow)[field],
        validateGoalUpdate(draft, amounts(field, mode, amount), fixedNow)[field],
      ]);
      const max = `marketplace.goals.validation.${field}Max`;
      expect(results).toEqual([undefined, undefined, max, max, max, max]);
    });

    it('a goal with contributions can raise the cap per student up to the ceiling only', () => {
      const contributed = { ...draft, maxPerStudent: 200, committedAmount: 300 };
      const raise = (maxPerStudent: number): string | undefined =>
        validateRestrictedUpdate(contributed, { maxPerStudent })['maxPerStudent'];

      expect(raise(CAP)).toBeUndefined();
      expect(raise(CAP + 1)).toBe('marketplace.goals.validation.maxPerStudentMax');
    });
  });

  describe('parseGoalAmountText (el equipo del módulo)', () => {
    it.each([
      ['1', 1, true],
      ['9999999999', 9_999_999_999, true],
      [' 12', 12, true],
      ['1000\n', 1000, true],
      ['10000000000', 10_000_000_000, false],
      ['0', 0, false],
      ['', undefined, false],
      ['  ', undefined, false],
      ['1e3', NaN, false],
      ['-5', NaN, false],
      ['1.5', NaN, false],
      ['1 000', NaN, false],
      ['+7', NaN, false],
      ['0x10', NaN, false],
    ])('reads %j as %s (a valid target: %s)', (text, parsed, valid) => {
      const errors = validateGoalCreate({ targetAmount: parseGoalAmountText(text) });
      expect(parseGoalAmountText(text)).toBe(parsed);
      expect(errors['targetAmount'] === undefined).toBe(valid);
    });
  });
});

// tpi-market reads closes_at and published_at as UTC without offset (#11165).
// Every value below has no offset, so the expectations hold in any time zone.
describe('goal closing time in UTC', () => {
  const now = new Date(Date.UTC(2026, 9, 19, 18, 1, 0)); // 15:01 in Argentina

  const openGoal: GoalProfessorView = {
    goalId: 20,
    title: 'Meta',
    status: 'OPEN',
    benefitType: 'EXTERNAL',
    externalBenefit: { title: 'Bono' },
    contributionMode: 'FREE',
    targetAmount: 500,
    confirmedAmount: 0,
    committedAmount: 0,
    progressPercent: 0,
    contributorsCount: 0,
    closesAt: '2026-11-01T23:00:00',
    publishedAt: '2026-10-19T02:00:00',
    remainingSeconds: 0,
    onFailure: 'REFUND',
    hasContributions: false,
  };

  it('accepts a closing time a few minutes ahead', () => {
    expect(
      validateGoalCreate({ closesAt: '2026-10-19T18:03:00' }, now)['closesAt'],
    ).toBeUndefined();
  });

  it('rejects a closing time that is already past in UTC', () => {
    expect(validateGoalCreate({ closesAt: '2026-10-19T17:59:00' }, now)['closesAt']).toBe(
      'marketplace.goals.validation.closesAtMustBeFuture',
    );
  });

  it('measures the 2 months of a new goal from now', () => {
    expect(
      validateGoalCreate({ closesAt: '2026-12-19T18:01:00' }, now)['closesAt'],
    ).toBeUndefined();
    expect(validateGoalCreate({ closesAt: '2026-12-19T18:02:00' }, now)['closesAt']).toBe(
      'marketplace.goals.validation.closesAtDurationExceeded',
    );
  });

  it('measures the 2 months of a published goal from published_at in UTC', () => {
    expect(
      validateGoalUpdate(openGoal, { closesAt: '2026-12-19T02:00:00' }, now)['closesAt'],
    ).toBeUndefined();
    expect(validateGoalUpdate(openGoal, { closesAt: '2026-12-19T02:01:00' }, now)['closesAt']).toBe(
      'marketplace.goals.validation.closesAtDurationExceeded',
    );
  });

  it('adds the months on the UTC date, as tpi-market does', () => {
    const published = { ...openGoal, publishedAt: '2026-12-01T01:00:00' };

    expect(
      validateGoalUpdate(published, { closesAt: '2027-02-01T00:30:00' }, now)['closesAt'],
    ).toBeUndefined();
  });

  it('does not count the same instant written with an offset as a change', () => {
    const contributed: GoalProfessorView = {
      ...openGoal,
      confirmedAmount: 100,
      committedAmount: 100,
      contributorsCount: 1,
      hasContributions: true,
    };

    expect(
      validateGoalUpdate(contributed, { closesAt: '2026-11-01T23:00:00Z' }, now)['closesAt'],
    ).toBeUndefined();
    expect(
      validateGoalUpdate(contributed, { closesAt: '2026-11-01T23:00:00.000' }, now)['closesAt'],
    ).toBeUndefined();
  });
});

describe('addCalendarMonths in UTC', () => {
  it('adds months to the UTC date, not to the local one', () => {
    const published = new Date(Date.UTC(2026, 11, 1, 1, 0, 0)); // Nov 30 22:00 in Argentina

    expect(addCalendarMonths(published, 2).getTime()).toBe(Date.UTC(2027, 1, 1, 1, 0, 0));
  });
});
