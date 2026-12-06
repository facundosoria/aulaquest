import { describe, expect, it } from 'vitest';
import {
  ZOMBIE_CHARACTER_POOL,
  ZOMBIE_CITY_LOW,
  ZOMBIE_CITY_TALL,
  ZOMBIE_MODELS,
  isZombieBuilding,
  isZombieCharacter,
  zombieFitOf,
} from './zombie-assets';

describe('zombie-assets', () => {
  it('recognizes every skyline block as a building and nothing else', () => {
    for (const m of [...ZOMBIE_CITY_LOW, ...ZOMBIE_CITY_TALL])
      expect(isZombieBuilding(m)).toBe(true);
    expect(isZombieBuilding(ZOMBIE_MODELS.containerRed)).toBe(false);
    expect(isZombieBuilding(ZOMBIE_MODELS.zombieGreen)).toBe(false);
  });

  it('recognizes every rigged zombie as a character and nothing else', () => {
    for (const m of ZOMBIE_CHARACTER_POOL) expect(isZombieCharacter(m)).toBe(true);
    expect(isZombieCharacter(ZOMBIE_CITY_LOW[0])).toBe(false);
    expect(isZombieCharacter(ZOMBIE_MODELS.barrel)).toBe(false);
  });

  it('gives a fit to every model of the pack', () => {
    for (const m of Object.values(ZOMBIE_MODELS)) expect(zombieFitOf(m)).toBeDefined();
    for (const m of [...ZOMBIE_CITY_LOW, ...ZOMBIE_CITY_TALL]) expect(zombieFitOf(m)).toBeDefined();
  });
});
