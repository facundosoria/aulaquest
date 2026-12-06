/**
 * Post-apocalypse models of the zombie biome (`decoration/zombie/`, with its LICENSE.txt, next to
 * the other biome kits). They come from a different pack than the Hexagon kit, so their native size is unrelated to a tile:
 * `ZOMBIE_FIT` normalizes each one so the engine can drop it on a hex without per-model code.
 */

const BASE = '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/zombie';
const DECO = `${BASE}/props`;
const CHARS = `${BASE}/characters`;

export const ZOMBIE_MODELS = {
  containerGreen: `${DECO}/container-green.glb`,
  containerRed: `${DECO}/container-red.glb`,
  waterTower: `${DECO}/water-tower.glb`,
  trafficBarrier: `${DECO}/traffic-barrier.glb`,
  plasticBarrier: `${DECO}/plastic-barrier.glb`,
  trafficCone: `${DECO}/traffic-cone.glb`,
  barrel: `${DECO}/barrel.glb`,
  trashBags: `${DECO}/trash-bags.glb`,
  wheelsStack: `${DECO}/wheels-stack.glb`,
  streetLight: `${DECO}/street-light.glb`,
  damagedCouch: `${DECO}/damaged-couch.glb`,
  palletBroken: `${DECO}/pallet-broken.glb`,
  brokenCar: `${DECO}/broken-car.glb`,
  bloodSplat: `${DECO}/blood-splat.glb`,
  streetStraight: `${DECO}/street-straight.glb`,
  streetCracked: `${DECO}/street-cracked.glb`,
  crosswalk: `${DECO}/crosswalk.glb`,
  zombieGreen: `${CHARS}/zombie-green.glb`,
  zombieBlue: `${CHARS}/zombie-blue.glb`,
  zombieHalf: `${CHARS}/zombie-half.glb`,
} as const;

/** Ruined city blocks (Kenney City Kit Commercial, CC0) used as the backdrop skyline. */
const CITY = `${BASE}/city`;
export const ZOMBIE_CITY_LOW: readonly string[] = [
  'low-detail-building-a',
  'low-detail-building-b',
  'low-detail-building-c',
  'low-detail-building-d',
  'low-detail-building-g',
  'low-detail-building-h',
  'low-detail-building-wide-a',
  'low-detail-building-wide-b',
].map(n => `${CITY}/${n}.glb`);
export const ZOMBIE_CITY_TALL: readonly string[] = [
  'building-skyscraper-a',
  'building-skyscraper-c',
  'building-skyscraper-e',
].map(n => `${CITY}/${n}.glb`);

/**
 * Wrecked cars. They keep their `proc:` ids (saved layouts reference them), but the engine builds
 * them from the `brokenCar` model; the procedural car is only the fallback if that file fails.
 * Dead wood is built by the engine from primitives.
 */
export const ZOMBIE_WRECK = 'proc:coche';
export const ZOMBIE_WRECK_FIRE = 'proc:coche_fuego';
export const ZOMBIE_DEAD_TREE = 'proc:arbol_muerto';
export const ZOMBIE_TRUNK = 'proc:tronco';

/** Procedural animated campfire (built by the engine: logs, flames, light and sparks). */
export const ZOMBIE_CAMPFIRE = 'proc:fogata';

/** Procedural model: two containers stacked crosswise (the "tower" of a challenge). */
export const ZOMBIE_CONTAINER_STACK = 'proc:container_stack';

export interface ZombieFit {
  /** Target size in world units of the longest side (or of the height with `byHeight`). */
  size: number;
  byHeight?: boolean;
  /** Raise it off the floor (flat decals would z-fight with the tile). */
  lift?: number;
}

const FIT: Record<string, ZombieFit> = {
  [ZOMBIE_MODELS.containerGreen]: { size: 1.9 },
  [ZOMBIE_MODELS.containerRed]: { size: 1.9 },
  [ZOMBIE_MODELS.waterTower]: { size: 3.4, byHeight: true },
  [ZOMBIE_MODELS.trafficBarrier]: { size: 1.2 },
  [ZOMBIE_MODELS.plasticBarrier]: { size: 1.0 },
  [ZOMBIE_MODELS.trafficCone]: { size: 0.6, byHeight: true },
  [ZOMBIE_MODELS.barrel]: { size: 0.75, byHeight: true },
  [ZOMBIE_MODELS.trashBags]: { size: 0.8 },
  [ZOMBIE_MODELS.wheelsStack]: { size: 0.7 },
  [ZOMBIE_MODELS.streetLight]: { size: 3.2, byHeight: true },
  [ZOMBIE_MODELS.damagedCouch]: { size: 1.5 },
  [ZOMBIE_MODELS.palletBroken]: { size: 1.0 },
  [ZOMBIE_MODELS.brokenCar]: { size: 1.9 },
  [ZOMBIE_MODELS.bloodSplat]: { size: 1.3, lift: 0.03 },
  [ZOMBIE_MODELS.streetStraight]: { size: 3.6, lift: 0.03 },
  [ZOMBIE_MODELS.streetCracked]: { size: 3.6, lift: 0.03 },
  [ZOMBIE_MODELS.crosswalk]: { size: 3.6, lift: 0.03 },
  [ZOMBIE_MODELS.zombieGreen]: { size: 1.05, byHeight: true },
  [ZOMBIE_MODELS.zombieBlue]: { size: 1.05, byHeight: true },
  [ZOMBIE_MODELS.zombieHalf]: { size: 0.6, byHeight: true },
};

for (const m of ZOMBIE_CITY_LOW) FIT[m] = { size: 1.8 };
for (const m of ZOMBIE_CITY_TALL) FIT[m] = { size: 3.4, byHeight: true };

/** Fit of a zombie-pack model, or `undefined` when `model` belongs to another pack. */
export function zombieFitOf(model: string): ZombieFit | undefined {
  return FIT[model];
}

/** Backdrop city blocks (they get the "ruin" tint instead of the soot cap). */
export function isZombieBuilding(model: string): boolean {
  return model.includes('/zombie/city/');
}

/** The rigged characters (they need precise bounds and must never be frustum-culled). */
export function isZombieCharacter(model: string): boolean {
  return model.includes('/zombie/characters/');
}

/** Static zombies scattered over the world, in rotation. */
export const ZOMBIE_CHARACTER_POOL: readonly string[] = [
  ZOMBIE_MODELS.zombieGreen,
  ZOMBIE_MODELS.zombieBlue,
  ZOMBIE_MODELS.zombieHalf,
];

/** Wrecks scattered over the asphalt wasteland that replaces the water. */
export const ZOMBIE_WASTELAND: readonly string[] = [
  ZOMBIE_WRECK,
  ZOMBIE_WRECK_FIRE,
  ZOMBIE_TRUNK,
  ZOMBIE_MODELS.wheelsStack,
  ZOMBIE_MODELS.containerRed,
  ZOMBIE_MODELS.barrel,
  ZOMBIE_MODELS.trashBags,
  ZOMBIE_MODELS.trafficBarrier,
  ZOMBIE_MODELS.bloodSplat,
  ZOMBIE_MODELS.palletBroken,
  ZOMBIE_MODELS.damagedCouch,
];

/** Junk scattered on the free grass (the zombie counterpart of trees and rocks). */
export const ZOMBIE_JUNK: readonly string[] = [
  ZOMBIE_DEAD_TREE,
  ZOMBIE_WRECK,
  ZOMBIE_MODELS.barrel,
  ZOMBIE_MODELS.trashBags,
  ZOMBIE_MODELS.wheelsStack,
  ZOMBIE_MODELS.trafficCone,
  ZOMBIE_MODELS.palletBroken,
  ZOMBIE_MODELS.plasticBarrier,
  ZOMBIE_MODELS.streetLight,
  ZOMBIE_MODELS.damagedCouch,
  ZOMBIE_MODELS.bloodSplat,
];

/** The biome carries 15% fewer props than it used to, so the path and the street read clearer. */
export const ZOMBIE_DENSITY = 0.85;

/** `count` thinned to the biome's density (never below one prop). */
export function zombieThin(count: number): number {
  return Math.max(1, Math.round(count * ZOMBIE_DENSITY));
}

/** Static zombies standing in the wasteland, away from the path and off the street. */
export const ZOMBIE_BACKDROP_MAX = 3;
