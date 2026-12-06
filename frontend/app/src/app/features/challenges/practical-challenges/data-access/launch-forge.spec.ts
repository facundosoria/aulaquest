import { forgeProgress, nextPhraseIndex } from './launch-forge';

describe('launch forge', () => {
  it('starts at zero, only rises and never claims to be done', () => {
    expect(forgeProgress(0)).toBe(0);
    let last = 0;
    for (const ms of [1_000, 5_000, 10_000, 20_000, 60_000, 600_000]) {
      const value = forgeProgress(ms);
      expect(value).toBeGreaterThanOrEqual(last);
      expect(value).toBeLessThan(100);
      last = value;
    }
    expect(forgeProgress(600_000)).toBe(94);
  });

  it('ignores a clock that went backwards', () => {
    expect(forgeProgress(-5_000)).toBe(0);
  });

  it('moves to the next phrase and wraps, never repeating the one shown', () => {
    expect(nextPhraseIndex(0, 5)).toBe(1);
    expect(nextPhraseIndex(4, 5)).toBe(0);
    expect(nextPhraseIndex(0, 1)).toBe(0);
  });
});
