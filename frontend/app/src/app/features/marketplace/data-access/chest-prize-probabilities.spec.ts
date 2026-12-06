import { describe, expect, it } from 'vitest';

import { ChestRarity, ChestRarityWeights } from './chest.models';
import { chestPrizeProbabilities } from './chest-prize-probabilities';

function weights(
  common: number,
  rare: number,
  epic: number,
  legendary: number,
): ChestRarityWeights {
  return { common, rare, epic, legendary };
}

function prizes(...rarities: ChestRarity[]): { rarity: ChestRarity }[] {
  return rarities.map(rarity => ({ rarity }));
}

function repeat(rarity: ChestRarity, count: number): ChestRarity[] {
  return Array.from({ length: count }, () => rarity);
}

function total(values: readonly number[]): number {
  return Math.round(values.reduce((sum, value) => sum + value * 100, 0));
}

// The expected values are the ones of tpi-market `ChestEvaluatorTest`, so both sides show the same.
describe('chestPrizeProbabilities', () => {
  it('gives each rarity its weight with one prize per rarity', () => {
    expect(
      chestPrizeProbabilities(
        prizes('COMMON', 'RARE', 'EPIC', 'LEGENDARY'),
        weights(60, 25, 12, 3),
      ),
    ).toEqual([60, 25, 12, 3]);
  });

  it('splits a rarity among its prizes and leaves out the rarities without prizes', () => {
    expect(
      chestPrizeProbabilities(prizes('COMMON', 'COMMON', 'COMMON', 'RARE'), weights(60, 25, 12, 3)),
    ).toEqual([23.53, 23.53, 23.53, 29.41]);
  });

  it('gives the leftover hundredth to the first in the list', () => {
    expect(chestPrizeProbabilities(prizes('EPIC', 'EPIC', 'EPIC'), weights(60, 25, 12, 3))).toEqual(
      [33.34, 33.33, 33.33],
    );
    expect(chestPrizeProbabilities(prizes('COMMON', 'RARE', 'EPIC'), weights(1, 1, 1, 0))).toEqual([
      33.34, 33.33, 33.33,
    ]);
  });

  it('adds up to exactly 100 with prizes of one rarity that differ by one hundredth at most', () => {
    const result = chestPrizeProbabilities(prizes(...repeat('COMMON', 7)), weights(60, 25, 12, 3))!;
    expect(result).toEqual([14.29, 14.29, 14.29, 14.29, 14.28, 14.28, 14.28]);
    expect(total(result)).toBe(10_000);
  });

  it('follows the list order for equal remainders across rarities', () => {
    expect(
      chestPrizeProbabilities(
        prizes('COMMON', 'COMMON', 'COMMON', 'RARE', 'RARE', 'RARE'),
        weights(1, 1, 0, 0),
      ),
    ).toEqual([16.67, 16.67, 16.67, 16.67, 16.66, 16.66]);
  });

  it('raises a drawable prize to 0.01, taken from the most probable prize at that moment', () => {
    const result = chestPrizeProbabilities(
      prizes('COMMON', 'RARE', ...repeat('LEGENDARY', 98)),
      weights(1000, 1000, 0, 1),
    )!;
    expect(result.slice(0, 2)).toEqual([49.51, 49.51]);
    expect(result.slice(2).every(value => value === 0.01)).toBe(true);
    expect(total(result)).toBe(10_000);
  });

  it('never shows a more probable prize below a less probable one', () => {
    const result = chestPrizeProbabilities(
      prizes('COMMON', 'RARE', ...repeat('LEGENDARY', 97)),
      weights(1000, 999, 0, 1),
    )!;
    expect(result.slice(0, 2)).toEqual([49.52, 49.51]);
  });

  it('never empties the most probable prize with the maximum of prizes', () => {
    const result = chestPrizeProbabilities(
      prizes('COMMON', ...repeat('LEGENDARY', 99)),
      weights(1000, 0, 0, 1),
    )!;
    expect(result[0]).toBe(99.01);
    expect(result.slice(1).every(value => value === 0.01)).toBe(true);
  });

  it('shows 0 for a prize in a rarity with weight 0', () => {
    expect(chestPrizeProbabilities(prizes('COMMON', 'RARE'), weights(60, 0, 12, 3))).toEqual([
      100, 0,
    ]);
  });

  it('returns null when no rarity with prizes has weight, or there are no prizes', () => {
    expect(chestPrizeProbabilities(prizes('COMMON', 'RARE'), weights(0, 0, 12, 3))).toBeNull();
    expect(chestPrizeProbabilities([], weights(60, 25, 12, 3))).toBeNull();
  });

  it('handles the largest weights the backend accepts', () => {
    const result = chestPrizeProbabilities(
      prizes('COMMON', 'RARE', 'EPIC', 'LEGENDARY'),
      weights(1000, 1000, 1000, 1000),
    )!;
    expect(result).toEqual([25, 25, 25, 25]);
  });
});
