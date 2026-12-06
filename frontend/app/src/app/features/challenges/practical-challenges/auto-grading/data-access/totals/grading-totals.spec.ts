import { TestCard } from '../cards/test-card.model';

import {
  computeTotals,
  MAX_TESTS,
  methodsCount,
  splitEvenly,
  totalsLimitErrors,
  weightsSumError,
} from './grading-totals';

/**
 * Builds a card with neutral defaults; each test overrides only what it checks.
 * @param overrides fields that differ from the defaults
 * @returns a complete test card
 */
function card(overrides: Partial<TestCard> = {}): TestCard {
  return {
    uid: 'uid-1',
    typeId: 'methods',
    name: 'Prueba 1',
    id: 'prueba-1',
    idEdited: false,
    points: null,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'ar.edu.utn.Foo',
    methods: ['testOne'],
    collapsed: false,
    ...overrides,
  };
}

describe('splitEvenly', () => {
  const cardsWith = (weights: readonly number[]): TestCard[] =>
    weights.map(points => card({ points }));

  for (const n of [1, 2, 3, 4, 6, 7, 9, 11, 100]) {
    it(`gives all ${n} tests the same weight, round(100 / n, 5), and the sum is accepted`, () => {
      const weights = splitEvenly(n) ?? [];
      const expected = Math.round((100 / n) * 1e5) / 1e5;

      expect(weights).toEqual(Array.from({ length: n }, () => expected));
      expect(weightsSumError(cardsWith(weights))).toBeNull();
    });
  }

  it('keeps five decimals and does not hand the remainder to the first tests', () => {
    expect(splitEvenly(3)).toEqual([33.33333, 33.33333, 33.33333]);
    expect(splitEvenly(7)).toEqual(Array.from({ length: 7 }, () => 14.28571));
    expect(splitEvenly(MAX_TESTS)).toEqual(Array.from({ length: MAX_TESTS }, () => 1));
  });

  it('stays within 0.0005 of 100 for every count up to the tests cap', () => {
    for (let n = 1; n <= MAX_TESTS; n++) {
      const weights = splitEvenly(n) ?? [];
      const total = weights.reduce((sum, weight) => sum + weight, 0);
      expect(Math.abs(total - 100)).toBeLessThanOrEqual(0.0005);
    }
  });

  it('returns null for 0, for non-integers and for more than the tests cap', () => {
    expect(splitEvenly(0)).toBeNull();
    expect(splitEvenly(1.5)).toBeNull();
    expect(splitEvenly(MAX_TESTS + 1)).toBeNull();
  });
});

describe('weightsSumError', () => {
  it('is null when the weights add up to 100, so 51 + 49 is valid', () => {
    expect(weightsSumError([card({ points: 51 }), card({ points: 49 })])).toBeNull();
  });

  it('says how much is over when the sum passes 100: 51 + 50', () => {
    expect(weightsSumError([card({ points: 51 }), card({ points: 50 })])).toEqual({
      kind: 'over',
      total: 101,
      amount: 1,
    });
  });

  it('says how much is missing when the sum is below 100', () => {
    expect(weightsSumError([card({ points: 60 }), card({ points: 35 })])).toEqual({
      kind: 'missing',
      total: 95,
      amount: 5,
    });
  });

  it('tolerates a 0.01 rounding gap: 33.33 x 3 = 99.99 is valid, 99.98 is not', () => {
    const three = [33.33, 33.33, 33.33].map(points => card({ points }));
    expect(weightsSumError(three)).toBeNull();
    expect(weightsSumError([33.33, 33.33, 33.32].map(points => card({ points })))).toEqual({
      kind: 'missing',
      total: 99.98,
      amount: 0.02,
    });
  });

  it('rejects sums whose gap exceeds WEIGHT_TOLERANCE with 5 decimals: 50 + 49.98501', () => {
    const cards = [card({ points: 50 }), card({ points: 49.98501 })];
    expect(weightsSumError(cards)).toEqual({
      kind: 'missing',
      total: 99.99,
      amount: 0.01499,
    });
  });

  it('shows the total of a 99.99999 split as 100 and accepts weights with 5 decimals', () => {
    const three = [33.33333, 33.33333, 33.33333].map(points => card({ points }));
    expect(computeTotals(three).points).toBe(100);
    expect(weightsSumError(three)).toBeNull();
  });

  it('is null without cards, and counts a card without a weight as 0', () => {
    expect(weightsSumError([])).toBeNull();
    expect(weightsSumError([card({ points: null })])).toEqual({
      kind: 'missing',
      total: 0,
      amount: 100,
    });
  });
});

describe('methodsCount', () => {
  it('ignores whole-class cards', () => {
    const cards = [
      card({ methods: ['a', 'b'] }),
      card({ typeId: 'class', methods: ['leftover'] }),
      card({ methods: ['c'] }),
    ];

    expect(methodsCount(cards)).toBe(3);
  });
});

describe('computeTotals', () => {
  it('counts tests, methods, classes and points (null counts 0)', () => {
    const cards = [
      card({ points: 30, methods: ['a', 'b'] }),
      card({ typeId: 'class', points: null, methods: [] }),
      card({ points: 40, className: '', methods: ['c'] }),
      card({ points: NaN }),
    ];

    expect(computeTotals(cards)).toEqual({ tests: 4, methods: 4, classes: 3, points: 70 });
  });
});

describe('totalsLimitErrors', () => {
  it('flags more than 500 methods or more than 500 classes', () => {
    expect(totalsLimitErrors({ tests: 1, methods: 500, classes: 500, points: 0 })).toEqual([]);
    expect(totalsLimitErrors({ tests: 1, methods: 501, classes: 501, points: 0 })).toEqual([
      'tooManyMethods',
      'tooManyClasses',
    ]);
  });
});
