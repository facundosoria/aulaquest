import { describe, expect, it } from 'vitest';
import type { AttemptSettlementStep } from './attempt-settlement.service';
import { ABSORB_FAILURE_EFFECT, ConsumedItem } from './attempt-summary';
import { itemRowsOf, noGainOf } from './item-rows';

describe('noGainOf', () => {
  it('returns false for all effects when the attempt was settled with an adjustment (grade change)', () => {
    const adjustedStep: AttemptSettlementStep = {
      kind: 'settled',
      coins: 0,
      lives: 0,
      xp: 0,
      adjusted: true,
      passed: false,
      verdict: 'failed',
      lifeOutcome: 'lost',
      livesNow: 3,
      maxLives: 3,
      facts: {
        attemptNumber: 1,
        submittedAt: '2026-11-22T20:00:00Z',
        durationSeconds: 120,
        courseId: 'cohort-1',
      },
    };
    const noGain = noGainOf(adjustedStep);

    expect(noGain('BOOST_COINS')).toBe(false);
    expect(noGain('BOOST_XP')).toBe(false);
  });

  it('returns false for all effects when a nothing settlement nets to 0 through a grade change', () => {
    const step: AttemptSettlementStep = {
      kind: 'nothing',
      verdict: 'failed',
      xp: 0,
      adjusted: true,
      coinsUnavailable: false,
      lifeOutcome: 'unchanged',
      livesNow: 3,
      maxLives: 3,
      facts: {
        attemptNumber: 1,
        submittedAt: '2026-11-22T20:00:00Z',
        durationSeconds: 120,
        courseId: 'cohort-1',
      },
    };
    const noGain = noGainOf(step);

    expect(noGain('BOOST_COINS')).toBe(false);
    expect(noGain('BOOST_XP')).toBe(false);
  });

  it('returns false for BOOST_COINS when coins are unavailable in a nothing settlement', () => {
    const step: AttemptSettlementStep = {
      kind: 'nothing',
      verdict: 'failed',
      coinsUnavailable: true,
      lifeOutcome: 'lost',
      livesNow: 2,
      maxLives: 3,
      facts: {
        attemptNumber: 1,
        submittedAt: '2026-11-22T20:00:00Z',
        durationSeconds: 120,
        courseId: 'cohort-1',
      },
    };
    const noGain = noGainOf(step);

    expect(noGain('BOOST_COINS')).toBe(false);
  });

  it('returns true for BOOST_COINS when a nothing settlement has coins available (0 coins)', () => {
    const step: AttemptSettlementStep = {
      kind: 'nothing',
      verdict: 'failed',
      coinsUnavailable: false,
      lifeOutcome: 'unchanged',
      livesNow: 3,
      maxLives: 3,
      facts: {
        attemptNumber: 1,
        submittedAt: '2026-11-22T20:00:00Z',
        durationSeconds: 120,
        courseId: 'cohort-1',
      },
    };
    const noGain = noGainOf(step);

    expect(noGain('BOOST_COINS')).toBe(true);
    expect(noGain('BOOST_XP')).toBe(false);
  });

  it('reports noGain for coin boost when settled coins are 0 or negative', () => {
    const step: AttemptSettlementStep = {
      kind: 'settled',
      coins: 0,
      lives: 0,
      xp: 50,
      adjusted: false,
      passed: true,
      verdict: 'passed',
      lifeOutcome: 'unchanged',
      livesNow: 3,
      maxLives: 3,
      facts: {
        attemptNumber: 1,
        submittedAt: '2026-11-22T20:00:00Z',
        durationSeconds: 120,
        courseId: 'cohort-1',
      },
    };
    const noGain = noGainOf(step);

    expect(noGain('BOOST_COINS')).toBe(true);
    expect(noGain('BOOST_XP')).toBe(false);
  });

  it('does not report noGain for coin boost when settled coins are positive', () => {
    const step: AttemptSettlementStep = {
      kind: 'settled',
      coins: 75,
      lives: 0,
      xp: 0,
      adjusted: false,
      passed: true,
      verdict: 'passed',
      lifeOutcome: 'unchanged',
      livesNow: 3,
      maxLives: 3,
      facts: {
        attemptNumber: 1,
        submittedAt: '2026-11-22T20:00:00Z',
        durationSeconds: 120,
        courseId: 'cohort-1',
      },
    };
    const noGain = noGainOf(step);

    expect(noGain('BOOST_COINS')).toBe(false);
    expect(noGain('BOOST_XP')).toBe(true);
  });

  it('returns false while correcting or settling', () => {
    expect(noGainOf({ kind: 'correcting' })('BOOST_COINS')).toBe(false);
    expect(noGainOf({ kind: 'settling' })('BOOST_COINS')).toBe(false);
  });
});

describe('itemRowsOf', () => {
  const dummyArt = { kind: 'shield' as const, tier: 1 };

  it('marks a shield as shielded when shielded is true', () => {
    const shield: ConsumedItem = {
      id: 'shield-1',
      effect: ABSORB_FAILURE_EFFECT,
      name: 'Escudo',
      art: dummyArt,
      remainingUses: 1,
      maxCharges: 2,
    };

    const rows = itemRowsOf([shield], true);
    expect(rows).toEqual([
      {
        item: shield,
        nameKey: 'challengeItemRecap.itemNames.ABSORB_FAILURE',
        hintKey: 'attemptResult.reward.lives.shielded',
      },
    ]);
  });

  it('marks a boost with noGain when noGain returns true for that effect', () => {
    const boost: ConsumedItem = {
      id: 'boost-1',
      effect: 'BOOST_COINS',
      name: 'Boost de monedas',
      art: dummyArt,
      remainingUses: 0,
      maxCharges: 1,
    };

    const rows = itemRowsOf([boost], false, effect => effect === 'BOOST_COINS');
    expect(rows).toEqual([
      {
        item: boost,
        nameKey: 'challengeItemRecap.itemNames.BOOST_COINS',
        hintKey: 'challengeItemRecap.itemStatus.BOOST_COINS.noGain',
      },
    ]);
  });

  it('shows charges or consumed when noGain is false', () => {
    const consumedItem: ConsumedItem = {
      id: 'boost-1',
      effect: 'BOOST_COINS',
      name: 'Boost de monedas',
      art: dummyArt,
      remainingUses: 0,
      maxCharges: 1,
    };
    const chargedItem: ConsumedItem = {
      id: 'boost-2',
      effect: 'BOOST_XP',
      name: 'Boost de XP',
      art: dummyArt,
      remainingUses: 1,
      maxCharges: 2,
    };

    const rows = itemRowsOf([consumedItem, chargedItem], false, () => false);
    expect(rows[0].hintKey).toBe('attemptResult.reward.items.consumed');
    expect(rows[1].hintKey).toBe('attemptResult.reward.items.charge');
  });
});
