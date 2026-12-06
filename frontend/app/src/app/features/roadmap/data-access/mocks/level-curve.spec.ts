import { describe, expect, it } from 'vitest';

import { levelFromCurve } from './level-curve';

// Curve with level 2 starting at 500 XP: the HU-38 BDD scenarios.
const CURVE = [0, 500, 1200, 2000];

describe('levelFromCurve', () => {
  it('below the threshold: stays on the level and reports the missing XP', () => {
    expect(levelFromCurve(450, CURVE)).toEqual({
      level: 1,
      totalXp: 450,
      currentLevelXp: 0,
      nextLevelXp: 500,
      xpToNextLevel: 50,
      maxLevel: false,
    });
  });

  it('exactly on a threshold: already shows the new level', () => {
    expect(levelFromCurve(500, CURVE)).toMatchObject({
      level: 2,
      currentLevelXp: 500,
      nextLevelXp: 1200,
      xpToNextLevel: 700,
    });
  });

  it('on the last level: max level with no next level, even far beyond the last threshold', () => {
    for (const xp of [2000, 99999]) {
      expect(levelFromCurve(xp, CURVE)).toMatchObject({
        level: 4,
        nextLevelXp: null,
        xpToNextLevel: null,
        maxLevel: true,
      });
    }
  });

  it('negative XP is treated as zero', () => {
    expect(levelFromCurve(-10, CURVE)).toMatchObject({ level: 1, totalXp: 0 });
  });
});
