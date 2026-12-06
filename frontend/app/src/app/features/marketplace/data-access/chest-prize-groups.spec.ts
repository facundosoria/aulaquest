import { describe, expect, it } from 'vitest';

import { ChestRarity, ChestRarityWeights } from './chest.models';
import { ChestGroupablePrize, chestPrizeSummary, chestRarityWeight } from './chest-prize-groups';

function prize(
  rarity: ChestRarity,
  itemValue: number | null,
  probability: number,
  position: number,
): ChestGroupablePrize {
  return { rarity, itemValue, probability, position };
}

function weights(
  common: number,
  rare: number,
  epic: number,
  legendary: number,
): ChestRarityWeights {
  return { common, rare, epic, legendary };
}

describe('chestPrizeSummary', () => {
  it('groups the prizes from Legendary to Common, each in the order the professor chose', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(60, 25, 12, 3),
      prizes: [
        prize('COMMON', 20, 34.09, 0),
        prize('RARE', 60, 28.41, 1),
        prize('COMMON', 10, 34.09, 2),
        prize('LEGENDARY', 200, 3.41, 3),
      ],
    });

    expect(summary.groups.map(g => g.rarity)).toEqual(['LEGENDARY', 'RARE', 'COMMON']);
    expect(summary.groups[2].prizes.map(p => p.position)).toEqual([0, 2]);
    expect(summary.groups.map(g => g.weight)).toEqual([3, 25, 60]);
  });

  it('leaves out a rarity with weight and no prizes, as the draw does', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(60, 25, 12, 3),
      prizes: [prize('COMMON', 10, 70.59, 0), prize('RARE', 60, 29.41, 1)],
    });

    expect(summary.groups.map(g => g.rarity)).toEqual(['RARE', 'COMMON']);
    // 60 / 85 * 10 + 25 / 85 * 60 = 2100 / 85 = 24.705...: the epic and legendary weights do not count.
    expect(summary.average?.valueHundredths).toBe(2471);
  });

  it('takes the share of a group from the probabilities of its prizes, so it adds up to 100 %', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(1, 0, 0, 0),
      prizes: [
        prize('COMMON', 10, 33.34, 0),
        prize('COMMON', 10, 33.33, 1),
        prize('COMMON', 10, 33.33, 2),
      ],
    });

    expect(summary.groups[0].shareHundredths).toBe(10_000);
  });

  it('adds the floored probabilities of the backend, not weight over total', () => {
    // Weights 9999 / 1 with two common prizes: the legendary keeps its 0.01 and the commons give it.
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(9999, 0, 0, 1),
      prizes: [
        prize('COMMON', 10, 49.99, 0),
        prize('COMMON', 10, 50, 1),
        prize('LEGENDARY', 900, 0.01, 2),
      ],
    });

    expect(summary.groups.map(g => g.shareHundredths)).toEqual([1, 9999]);
    expect(summary.groups.reduce((sum, g) => sum + g.shareHundredths, 0)).toBe(10_000);
  });

  it('marks a rarity with weight 0 as not drawable, with a share of 0', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(10, 0, 0, 0),
      prizes: [prize('COMMON', 10, 100, 0), prize('LEGENDARY', 500, 0, 1)],
    });

    expect(summary.groups[0]).toMatchObject({
      rarity: 'LEGENDARY',
      weight: 0,
      drawable: false,
      shareHundredths: 0,
    });
    expect(summary.groups[1].drawable).toBe(true);
    expect(summary.average).toEqual({
      valueHundredths: 1000,
      percentOfPriceHundredths: 2000,
      abovePrice: false,
    });
  });

  it('counts an XP prize, which has no coin value, as 0 in the average, like tpi-market', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(60, 25, 12, 3),
      prizes: [prize('COMMON', 20, 34.09, 0), prize('COMMON', null, 34.09, 1)],
    });

    // Only Common is drawn: (20 + 0) / 2 = 10, 20 % of the price.
    expect(summary.average).toEqual({
      valueHundredths: 1000,
      percentOfPriceHundredths: 2000,
      abovePrice: false,
    });
  });

  it('computes the average from the weights, like the AVERAGE_RETURN_ABOVE_PRICE warning', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(60, 25, 12, 3),
      prizes: [
        prize('COMMON', 20, 34.09, 0),
        prize('RARE', 60, 28.41, 1),
        prize('COMMON', 10, 34.09, 2),
        prize('LEGENDARY', 200, 3.41, 3),
      ],
    });

    // (60 * 30 / 2 + 25 * 60 + 3 * 200) / 88 = 3000 / 88 = 34.0909...
    expect(summary.average).toEqual({
      valueHundredths: 3409,
      percentOfPriceHundredths: 6818,
      abovePrice: false,
    });
  });

  it('is not above the price when the exact average equals it, even if the rounded probabilities say so', () => {
    // 0.3334 * 52 + 0.3333 * 49 * 2 = 50.0002, but the exact average is 150 / 3 = 50.
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(1, 0, 0, 0),
      prizes: [
        prize('COMMON', 52, 33.34, 0),
        prize('COMMON', 49, 33.33, 1),
        prize('COMMON', 49, 33.33, 2),
      ],
    });

    expect(summary.average).toEqual({
      valueHundredths: 5000,
      percentOfPriceHundredths: 10_000,
      abovePrice: false,
    });
  });

  it('rounds an average just above the price up, so it never shows equal to it', () => {
    // (999 * 50 + 1 * 51) / 1000 = 50.001
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(999, 0, 0, 1),
      prizes: [prize('COMMON', 50, 99.9, 0), prize('LEGENDARY', 51, 0.1, 1)],
    });

    expect(summary.average).toEqual({
      valueHundredths: 5001,
      percentOfPriceHundredths: 10_001,
      abovePrice: true,
    });
  });

  it('rounds an average below the price half up', () => {
    // (50 + 50 + 49) / 3 = 49.666...
    const below = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(1, 0, 0, 0),
      prizes: [
        prize('COMMON', 50, 33.34, 0),
        prize('COMMON', 50, 33.33, 1),
        prize('COMMON', 49, 33.33, 2),
      ],
    });

    expect(below.average).toEqual({
      valueHundredths: 4967,
      percentOfPriceHundredths: 9933,
      abovePrice: false,
    });
  });

  it('has no average when no rarity with prizes has weight', () => {
    const summary = chestPrizeSummary({
      coinPrice: 50,
      rarityWeights: weights(0, 10, 0, 0),
      prizes: [prize('COMMON', 10, 0, 0)],
    });

    expect(summary.average).toBeNull();
  });

  it('has no groups and no average for a chest without prizes', () => {
    expect(
      chestPrizeSummary({ coinPrice: 50, rarityWeights: weights(60, 25, 12, 3), prizes: [] }),
    ).toEqual({ groups: [], average: null });
  });

  it('keeps the exact comparison with large counts and values', () => {
    const many = Array.from({ length: 49 }, (_, i) => prize('COMMON', 99_999, 1, i));
    const summary = chestPrizeSummary({
      coinPrice: 99_999,
      rarityWeights: weights(1_000_000, 1_000_000, 1_000_000, 1_000_000),
      prizes: [
        ...many,
        ...Array.from({ length: 47 }, (_, i) => prize('RARE', 99_999, 1, 49 + i)),
        ...Array.from({ length: 43 }, (_, i) => prize('EPIC', 99_999, 1, 96 + i)),
        prize('LEGENDARY', 100_000, 1, 139),
      ],
    });

    expect(summary.average?.abovePrice).toBe(true);
    expect(summary.average?.valueHundredths).toBe(9_999_925);
  });
});

describe('chestRarityWeight', () => {
  it('reads the weight of each rarity', () => {
    const w = weights(60, 25, 12, 3);
    expect(
      ['COMMON', 'RARE', 'EPIC', 'LEGENDARY'].map(r => chestRarityWeight(w, r as ChestRarity)),
    ).toEqual([60, 25, 12, 3]);
  });
});
