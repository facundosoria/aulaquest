import type { Biome } from '../domain/world-gen/world-types';
import type { EnvironmentTheme } from '../data-access/theme/theme.service';

const CUSTOM_SKY_BIOMES: ReadonlySet<Biome> = new Set([]);

/** Returns the room background used by a biome and theme, or null when the biome draws its own sky. */
export function worldBackgroundAsset(biome: Biome, theme: EnvironmentTheme): string | null {
  if (CUSTOM_SKY_BIOMES.has(biome)) return null;
  return theme === 'arcade'
    ? '/assets/roadmap/world/arcade_bg.jpg'
    : '/assets/roadmap/world/game_store_bg.jpg';
}
