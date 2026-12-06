/**
 * Cyberpunk biome catalog (Quaternius kit plus Kenney City Kit Commercial buildings): which GLB plays which role in the
 * generated world, and how each one is fitted onto a hex tile (~2 units wide).
 * The world generator picks models from here; the 3D engine applies `cyberFitOf` and the neon palette.
 */

import { G } from './auto-tiler';

const BASE = `${G}/decoration/cyberpunk`;
const CITY_BASE = `${G}/decoration/zombie/city`;

const glb = (name: string): string => `${BASE}/${name}.glb`;
const cityGlb = (name: string): string => `${CITY_BASE}/${name}.glb`;

type Tower = 'blue' | 'green' | 'red' | 'yellow';

export const CYBER = {
  streetlight: glb('streetlight'),
  /** Section flag at the spawn. */
  flag: glb('light-square'),
  /** Market next to the spawn: the Cyberpunk Bar (Nick Slough, Poly Pizza). */
  market: glb('bar'),
  /** Library (the librarian's building): a data archive building. */
  library: cityGlb('low-detail-building-c'),
  /** Final building (castle slot): apex corporate skyscraper with spire. */
  castle: cityGlb('building-skyscraper-e'),
  /** Challenge towers: commercial skyscrapers instead of exposed floating platforms. */
  towers: {
    blue: cityGlb('building-skyscraper-a'),
    green: cityGlb('building-skyscraper-c'),
    red: cityGlb('building-skyscraper-a'),
    yellow: cityGlb('building-skyscraper-c'),
  } satisfies Record<Tower, string>,
  /** Robots posted around each tower (ground) and hovering next to it (flying). */
  robots: {
    ground: [glb('robot-legs-gun'), glb('robot-large')],
    flying: [glb('robot-flying')],
  },
  /** Attachment buildings, used in turn (BIOME_BUILDINGS in world-gen.ts): coherent city buildings. */
  homes: [
    cityGlb('low-detail-building-a'),
    cityGlb('low-detail-building-b'),
    cityGlb('low-detail-building-c'),
    cityGlb('low-detail-building-d'),
    cityGlb('low-detail-building-g'),
    cityGlb('low-detail-building-h'),
  ],
  /** Floating decks used only as scenery around the island, never as buildings. */
  platforms: [glb('platform-a'), glb('platform-b')],
  /** Standalone props scattered over the map: turrets, streetlights and antennas. */
  decor: [
    glb('turret-gun'),
    glb('turret-gun-b'),
    glb('turret-cannon'),
    glb('streetlight'),
    glb('antenna'),
    glb('antenna-dish'),
  ],
  /** Standalone supplies, lighting and security next to the market. */
  marketProps: [glb('lootbox'), glb('streetlight'), glb('turret-gun')],
  /** Small pieces on the outer islets (instead of rocks). */
  isletProps: [glb('antenna'), glb('streetlight'), glb('turret-gun')],
} as const;

/** Neon palette: tiles cycle through `tiles`, roads glow with `road`, water is deep indigo. */
export const CYBER_NEON = {
  tiles: [0x140f4f, 0x1a1470, 0x2b1566, 0x10307a],
  tileGlow: [0x3b5bdb, 0x7c3aed, 0x2563eb, 0x9333ea],
  road: 0x00e5ff,
  roadBase: 0x120a2e,
  water: 0x07031a,
  waterGlow: 0x6d28d9,
  sky: 0x0a0221,
  hemiGround: 0x3b0f6b,
  /** Tube colours cycled along the path and the island rim. */
  tubes: [0x00e5ff, 0xff2bd6, 0x8b5cf6, 0x3b82f6],
  /** Dim grid drawn on the interior hex edges. */
  grid: 0x5b3fd6,
} as const;

interface Fit {
  /** Uniform scale multiplier. */
  s: number;
  /** Additional vertical scale, leaving the walkable footprint unchanged. */
  height?: number;
  /** Absolute height limit for playable buildings; their footprint stays unchanged. */
  maxHeight?: number;
  /** Extra height (the GLB origins differ: some sink below y=0, some must hover). */
  lift: number;
}

// Only models that differ from the default; derived from each GLB's measured bounding box.
const FIT: Record<string, Fit> = {
  [glb('antenna-dish')]: { s: 1.2, lift: 0.43 },
  [glb('turret-gun')]: { s: 1.3, lift: 0.01 },
  [glb('turret-gun-b')]: { s: 1.2, lift: 0.01 },
  [glb('turret-cannon')]: { s: 1.2, lift: 0.01 },
  [glb('lootbox')]: { s: 1.6, lift: 0 },
  // 6x6 footprint, base 2.15 below the origin: shrink to one hex and rest it on the tile.
  [glb('bar')]: { s: 0.34, lift: 0.73 },
  [glb('light-square')]: { s: 2.2, lift: 0.02 },
  [glb('streetlight')]: { s: 0.75, lift: 0.01 },
  [glb('robot-legs-gun')]: { s: 1.3, lift: 0 },
  [glb('robot-large')]: { s: 1.1, lift: 0 },
  [glb('robot-flying')]: { s: 0.8, lift: 0.6 },
  // Platforms are exported with the deck near y=0 and the body hanging 2.7-4.5 below.
  [glb('platform-a')]: { s: 0.3, lift: 1.4 },
  [glb('platform-b')]: { s: 0.3, lift: 1.84 },
  // Kenney bases sit at y=0. Stretch upward only: roads, door approaches and colliders stay put.
  [cityGlb('building-skyscraper-a')]: { s: 0.8, height: 2.6, maxHeight: 4.4, lift: 0 },
  [cityGlb('building-skyscraper-c')]: { s: 0.8, height: 2.6, maxHeight: 5.2, lift: 0 },
  // The end landmark still clears the tallest challenge tower at the castle's 1.5 layout scale.
  [cityGlb('building-skyscraper-e')]: { s: 1, height: 2.4, maxHeight: 6.6, lift: 0 },
  // Low-detail buildings are 0.5 units wide; give the annexes a slender city silhouette.
  [cityGlb('low-detail-building-a')]: { s: 2, height: 1.45, maxHeight: 3.2, lift: 0 },
  [cityGlb('low-detail-building-b')]: { s: 2, height: 1.45, maxHeight: 3.6, lift: 0 },
  [cityGlb('low-detail-building-c')]: { s: 2, height: 1.45, maxHeight: 3.4, lift: 0 },
  [cityGlb('low-detail-building-d')]: { s: 2, height: 1.45, maxHeight: 3.6, lift: 0 },
  [cityGlb('low-detail-building-g')]: { s: 2, height: 1.45, maxHeight: 3.2, lift: 0 },
  [cityGlb('low-detail-building-h')]: { s: 2, height: 1.45, maxHeight: 3.4, lift: 0 },
};

export function cyberFitOf(model: string): Fit {
  return FIT[model] ?? { s: 1, lift: 0 };
}

export const isCyberModel = (model: string): boolean =>
  model.startsWith(`${BASE}/`) || model.startsWith(`${CITY_BASE}/`);
