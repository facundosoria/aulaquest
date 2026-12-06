import type { StudentLevel } from '../roadmap/roadmap.models';

/**
 * Stand-in for the PAR-09 level curve (a Backoffice parameter): XP at which each level starts,
 * level 1 first. Only the in-memory adapter uses it, acting as the server; the real backend
 * resolves the level itself (`LevelService`), so this goes away with the adapter.
 */
export const MOCK_LEVEL_CURVE: readonly number[] = [
  0, 250, 600, 1100, 1800, 2800, 4200, 6000, 8500, 12000,
];

/** Same rule as the backend: highest level whose threshold is <= XP; no next level past the last. */
export function levelFromCurve(
  totalXp: number,
  curve: readonly number[] = MOCK_LEVEL_CURVE,
): StudentLevel {
  const xp = Math.max(0, totalXp);
  let index = 0;
  while (index + 1 < curve.length && xp >= curve[index + 1]) index++;
  const nextLevelXp = index + 1 < curve.length ? curve[index + 1] : null;
  return {
    level: index + 1,
    totalXp: xp,
    currentLevelXp: curve[index],
    nextLevelXp,
    xpToNextLevel: nextLevelXp === null ? null : nextLevelXp - xp,
    maxLevel: nextLevelXp === null,
  };
}
