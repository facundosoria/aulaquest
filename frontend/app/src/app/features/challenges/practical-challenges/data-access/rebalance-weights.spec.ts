import { distributeCents, makeRoomFor, setGroupWeight } from './rebalance-weights';

const sum = (weights: readonly number[]): number =>
  Math.round(weights.reduce((total, weight) => total + weight, 0) * 100) / 100;
const decimals = (value: number): number => (String(value).split('.')[1] ?? '').length;

describe('rebalance weights', () => {
  describe('distributeCents', () => {
    it('spreads an amount in proportion and adds up exactly', () => {
      expect(distributeCents([1, 1, 1], 10_000, 1)).toEqual([3334, 3333, 3333]);
      expect(distributeCents([60, 40], 5_000, 1)).toEqual([3000, 2000]);
    });

    it('lifts a tiny share to the floor with cents taken from the biggest one', () => {
      const cents = distributeCents([99, 0.001], 10_000, 100);
      expect(cents[1]).toBe(100);
      expect(cents.reduce((a, b) => a + b, 0)).toBe(10_000);
    });

    it('shares evenly when every weight is zero', () => {
      expect(distributeCents([0, 0], 100, 1)).toEqual([50, 50]);
    });
  });

  describe('setGroupWeight with the total kept at 100', () => {
    it('moves one item and spreads the difference over the others in proportion', () => {
      const next = setGroupWeight([60, 30, 10], [0], 80, true);
      expect(next[0]).toBe(80);
      expect(next[1]).toBe(15);
      expect(next[2]).toBe(5);
      expect(sum(next)).toBe(100);
    });

    it('keeps two decimals and an exact total of 100', () => {
      const next = setGroupWeight([50, 25, 25, 0.5], [0], 33.333, true);
      expect(next[0]).toBe(33.33);
      next.forEach(weight => expect(decimals(weight)).toBeLessThanOrEqual(2));
      expect(sum(next)).toBe(100);
    });

    it('clamps the edited value so every other item keeps at least 1', () => {
      const next = setGroupWeight([40, 30, 30], [0], 100, true);
      expect(next).toEqual([98, 1, 1]);
      expect(sum(next)).toBe(100);
    });

    it('never gives an item 0', () => {
      const next = setGroupWeight([50, 50], [0], 0, true);
      expect(next[0]).toBe(0.01);
      expect(next[1]).toBe(99.99);
    });

    it('keeps a lone item at 100', () => {
      expect(setGroupWeight([40], [0], 70, true)).toEqual([100]);
    });

    it('scales the members of a group in proportion and the rest of the plan takes what is left', () => {
      // Correctness 60 and a quality group of 30 + 10.
      const next = setGroupWeight([60, 30, 10], [1, 2], 20, true);
      expect(next[1]).toBe(15);
      expect(next[2]).toBe(5);
      expect(next[0]).toBe(80);
      expect(sum(next)).toBe(100);
    });

    it('keeps every member of a group above 0 when the group shrinks a lot', () => {
      const next = setGroupWeight([50, 49, 1], [1, 2], 0.02, true);
      expect(next[1]).toBeGreaterThan(0);
      expect(next[2]).toBeGreaterThan(0);
      expect(sum(next)).toBe(100);
    });
  });

  describe('setGroupWeight without keeping the total', () => {
    it('changes only the edited item', () => {
      expect(setGroupWeight([60, 30, 10], [0], 50, false)).toEqual([50, 30, 10]);
    });

    it('scales a group but leaves the rest alone', () => {
      expect(setGroupWeight([60, 30, 10], [1, 2], 80, false)).toEqual([60, 60, 20]);
    });

    it('clamps to the range of a weight', () => {
      expect(setGroupWeight([60, 40], [0], 250, false)).toEqual([100, 40]);
      expect(setGroupWeight([60, 40], [0], -5, false)).toEqual([0.01, 40]);
    });
  });

  it('ignores positions that are not in the plan', () => {
    expect(setGroupWeight([60, 40], [5], 10, true)).toEqual([60, 40]);
  });

  it('makes room for a new item with its default weight', () => {
    const next = makeRoomFor([100, 10], 1);
    expect(next).toEqual([90, 10]);
    expect(sum(makeRoomFor([33.33, 33.33, 33.34, 10], 3))).toBe(100);
  });
});
