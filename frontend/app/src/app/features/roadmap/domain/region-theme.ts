import type { GenericIconName } from '@2026-p4-fe/ui';
import type { NodeType } from '../data-access/roadmap/roadmap.models';
import type { Biome } from '../data-access/roadmap/biomes';

/**
 * Accent of a learning-map region. Each value maps to a theme token in CSS (never a literal
 * colour), so the region reads as its own zone while red stays reserved for real errors.
 */
export type RegionAccent = 'primary' | 'secondary' | 'success' | 'gold' | 'warning' | 'neutral';

/** Visual identity of a region, derived only from its stored biome (icons match BIOME_LABEL). */
export interface RegionTheme {
  /** Decorative glyph; the region's name always carries the meaning. */
  readonly icon: string;
  /** Accent of the region's border and tint, set on the region as `data-accent`. */
  readonly accent: RegionAccent;
}

/**
 * Theme of every stored biome. Typed as a full `Record<Biome, …>`, so a new biome without a theme
 * fails to compile.
 */
const THEMES: Record<Biome, RegionTheme> = {
  Forest: { icon: '🌲', accent: 'success' },
  Desert: { icon: '🏜️', accent: 'gold' },
  Sandstone: { icon: '🏰', accent: 'gold' },
  Snow: { icon: '❄️', accent: 'primary' },
  Nether: { icon: '🌋', accent: 'warning' },
  Space: { icon: '🚀', accent: 'secondary' },
  Japan: { icon: '⛩️', accent: 'secondary' },
  Cyberpunk: { icon: '🌃', accent: 'primary' },
  Zombie: { icon: '🧟', accent: 'success' },
  Cemetery: { icon: '🪦', accent: 'neutral' },
  pirate: { icon: '🏴‍☠️', accent: 'gold' },
};

/** A region without a biome stays neutral: it is still a place on the map, just untinted. */
const NEUTRAL: RegionTheme = { icon: '🗺️', accent: 'neutral' };

/**
 * Theme of a region by its stored biome. A missing or blank biome, or a value the front end does
 * not know, falls back to the neutral theme. Only own keys of the table count, so a stored string
 * such as `constructor` or `__proto__` never resolves to an `Object.prototype` member.
 */
export function regionThemeOf(biome: Biome | undefined): RegionTheme {
  return biome && Object.hasOwn(THEMES, biome) ? THEMES[biome] : NEUTRAL;
}

/**
 * Kit icon of a node card by its stored type. Only the type decides it: a node without
 * prerequisites is a possible entry point, never an assumed «start». A missing or unknown type
 * gets a plain diamond.
 */
export function nodeGlyphOf(type: NodeType | undefined): GenericIconName {
  switch (type) {
    case 'theory':
      return 'book';
    case 'theoretical-challenge':
      return 'quiz';
    case 'practical-challenge':
      return 'swords';
    case 'boss':
      return 'medal';
    case 'milestone':
      return 'trophy';
    default:
      return 'map';
  }
}

/** Types that are landmarks of a region: they stay visible when the region is summarised. */
export function isLandmarkType(type: NodeType | undefined): boolean {
  return type === 'boss' || type === 'milestone';
}
