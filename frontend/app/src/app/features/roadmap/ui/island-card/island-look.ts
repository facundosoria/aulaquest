import {
  biomeMotion,
  biomeStyle,
  type BiomeMotion,
  type BiomeStyle,
} from '../../data-access/badges/badge-biome';
import type { Biome } from '../../data-access/roadmap/biomes';
import type { Biome as WorldBiome } from '../../domain/world-gen/world-types';
import { floraUrl } from './island-flora';
import { islandThemeStyle } from './island-theme';

/** The biome of the roadmap that each palette of the 3D world stands for. */
const ROADMAP_BIOME: Readonly<Record<WorldBiome, Biome>> = {
  meadow: 'Forest',
  desert: 'Desert',
  snow: 'Snow',
  lava: 'Nether',
  space: 'Space',
  japan: 'Japan',
  zombie: 'Zombie',
  cemetery: 'Cemetery',
  cyberpunk: 'Cyberpunk',
  pirate: 'pirate',
};

/**
 * The stone of the card in each biome: sandstone in the desert, ice in the snow, dark basalt in the
 * lava... `ink` is the colour of the text on it, `danger` the one of the lock message.
 *
 * TODO(ui-kit#340): literal colours, kept here until the kit takes a tone from its caller.
 */
const STONES: Readonly<
  Record<WorldBiome, { stone: string; edge: string; ink: string; shadow: string; danger: string }>
> = {
  meadow: {
    stone: '#d9cfa8',
    edge: '#5f5a34',
    ink: '#fbefd5',
    shadow: 'rgba(0, 0, 0, 0.55)',
    danger: '#ffb4a8',
  },
  desert: {
    stone: '#ecd8a6',
    edge: '#8a6a30',
    ink: '#473213',
    shadow: 'rgba(255, 255, 255, 0.55)',
    danger: '#8f1d1d',
  },
  snow: {
    stone: '#e6f0f8',
    edge: '#8aa6bd',
    ink: '#1d3a55',
    shadow: 'rgba(255, 255, 255, 0.7)',
    danger: '#8f1d1d',
  },
  lava: {
    stone: '#4d3b38',
    edge: '#1c1312',
    ink: '#f6e5d6',
    shadow: 'rgba(0, 0, 0, 0.55)',
    danger: '#ffb4a2',
  },
  space: {
    stone: '#2e2c56',
    edge: '#110f2a',
    ink: '#e8e6ff',
    shadow: 'rgba(0, 0, 0, 0.55)',
    danger: '#ffb4c2',
  },
  japan: {
    stone: '#7a1420',
    edge: '#8a5a0a',
    ink: '#ffeccb',
    shadow: 'rgba(40, 0, 6, 0.65)',
    danger: '#ffd0c4',
  },
  zombie: {
    stone: '#4a5634',
    edge: '#232c10',
    ink: '#f3f9da',
    shadow: 'rgba(10, 20, 0, 0.6)',
    danger: '#ffc9b8',
  },
  cemetery: {
    stone: '#aeb5c4',
    edge: '#4b5163',
    ink: '#1d2131',
    shadow: 'rgba(255, 255, 255, 0.45)',
    danger: '#8f1d1d',
  },
  cyberpunk: {
    stone: '#262b52',
    edge: '#0d1130',
    ink: '#d8f5ff',
    shadow: 'rgba(0, 0, 0, 0.6)',
    danger: '#ffb0d8',
  },
  pirate: {
    stone: '#dcc08a',
    edge: '#5e3f1c',
    ink: '#3b2410',
    shadow: 'rgba(255, 255, 255, 0.5)',
    danger: '#8f1d1d',
  },
};

/** What a finished island changes in its card, whatever its biome. */
const COMPLETE_LOOK: Readonly<Record<string, string>> = {
  '--rim': 'linear-gradient(180deg, #ffe48a, #d9a21f 50%, #8a5a0a)',
  '--glow': 'rgba(255, 196, 60, 0.7)',
  '--energy': '#f5b82e',
  '--star-filter': 'hue-rotate(0deg)',
  // the medal on the ring and its ribbon
  '--medal-hi': '#fff2a8',
  '--medal-mid': '#f2b01e',
  '--medal-lo': '#c98a0a',
  '--medal-edge': '#8a5a0a',
  '--medal-ink': '#5a3600',
  '--medal-ribbon': '#c9303c',
};

/**
 * The colours of the card of an island, in the biome of its unit, as CSS custom properties (the
 * same palettes as the badge celebration).
 * @param biome the biome of the unit in the 3D world, when it has one
 * @param complete whether the unit is finished: its card turns gold
 * @returns CSS custom properties for the scene of the emblem, the stone and the text on it
 */
export function islandLook(biome: WorldBiome | undefined, complete = false): BiomeStyle {
  const key = biome ?? 'meadow';
  const stone = STONES[key];
  const look: Record<string, string> = {
    ...biomeStyle(ROADMAP_BIOME[key]),
    '--stone': stone.stone,
    '--stone-edge': stone.edge,
    '--ink': stone.ink,
    '--ink-shadow': stone.shadow,
    '--danger-ink': stone.danger,
    '--flora': floraUrl(key),
    ...islandThemeStyle(key),
    // the button to go in is the same juicy orange in every biome
    '--btn-hi': '#ffd36a',
    '--btn-mid': '#ff9d1a',
    '--btn-lo': '#e0620a',
    '--btn-ink': '#4a2300',
  };
  // a finished island: a gold rim and halo, and the progress in gold with a gold star
  return complete ? { ...look, ...COMPLETE_LOOK } : look;
}

/**
 * The image of the biome of a unit for the emblem of its card, rendered from a model of its world.
 * @param biome the biome of the unit in the 3D world, when it has one
 * @returns the path of the image
 */
export function islandImage(biome: WorldBiome | undefined): string {
  return `assets/roadmap/ui/biome_${biome ?? 'meadow'}.png`;
}

/**
 * How the specks of the weather of a biome move inside its card: snow and petals fall, embers,
 * sparks and fireflies rise.
 * @param biome the biome of the unit in the 3D world, when it has one
 * @returns the motion
 */
export function islandMotion(biome: WorldBiome | undefined): BiomeMotion {
  return biomeMotion(ROADMAP_BIOME[biome ?? 'meadow']);
}
