import { Injectable, NgZone, inject } from '@angular/core';
import { AudioService } from './audio.service';
import * as THREE from 'three';
import { RewardChest, REWARD_CHEST_MODEL } from './reward-chest';
import { RewardChestAura } from './reward-chest-aura';
import { ClickDestinationMarker } from './click-destination-marker';
import { InteractionMarker } from './interaction-marker';
import { BoundarySign, type BoundarySignSpec } from './boundary-sign';
import type { NodeBoundary } from '../data-access/roadmap/roadmap.models';
import type { WorldInteractionTarget } from '../domain/world-interaction';
import type { MinimapPoint, WorldMinimapSnapshot } from '../domain/world-minimap';
import { findDesertDuelSite } from './desert-duel-site';
import { AssetCacheService } from './asset-cache.service';
import { worldModelUrls } from './world-asset-preload';
import { AssetLoadCancelledError, isAssetLoadCancelled } from './asset-load-cancelled';
import { disposeModelSkeletons } from './model-resources';
import { NodeBarriers, type BarrierTarget } from './node-barriers';
import { WorldTextures } from './world-3d.textures';
import { buildDesertDuel, type DesertDuel } from './desert-duel';
import { buildDesertScenery, DESERT_DAY, type DesertScenery } from './desert-scenery';
import { buildLavaScenery, LAVA_ATMOSPHERE, type LavaScenery } from './lava-scenery';
import { buildSnowScenery, SNOW_NIGHT, type SnowScenery } from './snow-scenery';
import { RAIL_TIME_CAR_ASSET } from './rail-time-car';
import { buildCityTerrain, cityGroundHeight } from './city-terrain';
import {
  buildHexTerrain,
  organicGroundHeight,
  HEX_TERRAIN_PALETTES,
  type BuiltHexTerrain,
} from './hex-terrain';
import { buildingCollider, isBuildingModel } from './building-collider';
import type { CyberpunkRoadLighting } from './cyberpunk-road-lighting';
import { hexTerrainCanStep } from '../domain/world-gen/hex-terrain-data';
import { cityCanStep } from '../domain/world-gen/city-world';
import { batchCityDecor } from './city-decor';
import { buildJapanScenery, JAPAN_ATMOSPHERE, type JapanScenery } from './japan-scenery';
import { worldFootprint, type WorldFootprint } from './world-footprint';
import {
  buildCemeteryScenery,
  CEMETERY_ATMOSPHERE,
  type CemeteryScenery,
} from './cemetery-scenery';
import {
  DESERT_DUEL_CLASSES,
  DESERT_DUEL_CLIPS,
  DESERT_DUEL_WEAPONS,
  desertCharacterAsset,
} from './desert-assets';
import {
  applyVolcanoMaterial,
  buildProcedural,
  buildProceduralBird,
  buildProceduralFish,
  trailRoad,
} from './world-3d.procedural';
import { CameraController, sizeWorldRenderer } from './camera-controller';
import { releaseRenderer } from '../../../core/three/release-renderer';
import { CharacterController, type Collider } from './character-controller';
import { NpcController, type NpcReaction } from './npc-controller';
import { ProfessorNpcController } from './professor-npc-controller';
import type { ProfessorCharacter } from '../data-access/professor-character/professor-character.service';
import { fitSpaceAnnex } from './space-annex-fit';
import { fitDesertBuilding, isDesertBuilding } from './desert-buildings';
import { fitLavaBuilding, isLavaBuilding } from './lava-buildings';
import { fitSnowBuilding, isSnowBuilding } from './snow-buildings';
import { fitPirateBuilding, isPirateBuilding } from './pirate-buildings';
import { fitCemeteryBuilding, isCemeteryBuilding } from './cemetery-buildings';
import { fitFinalCastle } from './final-castle-fit';
import type { AvatarBuild } from './avatar-modular.service';
import { sanitizeModularConfig } from '../../harbor/data-access/avatar-config';
import { yawMovement, type View } from './camera-controller';
import { TabletopBuilder, ArcadeBuilder } from './tabletop-props';
import {
  buildOcean,
  OCEAN_Y,
  MEADOW_LAKE_PALETTE,
  pickWanderTarget,
  pickWanderTargetArc,
  stepShipToward,
  WANDER_ARC_SWING,
  type Ocean,
} from './ocean-3d';
import { buildOceanShore } from './ocean-shore';
import {
  buildDeadTree,
  buildFallenTrunk,
  buildFire,
  buildWreckedCar,
  disposeSmokeTexture,
  seededRand,
} from './zombie-props';
import { LoggerService } from '../../../core/logger/logger.service';
import type { EnvironmentTheme } from '../data-access/theme/theme.service';
import {
  type AttachmentMarker,
  type Avatar,
  type Biome,
  ADVENTURER_NPC_MODEL,
  LIBRARY_ID,
  type ModulePlaced,
  type Placed,
  type NpcSpot,
  type PortalPlaced,
  type WorldLayout,
} from '../domain/world-gen/world-gen';
import { AvatarModularService } from './avatar-modular.service';
import { buildPortal, portalLabel, type PortalState, type ZonePortal } from './zone-portal';
import {
  TOWER_MARK_MODELS,
  TOWER_MARK_MODELS_BY_STATE,
  HALO_SHARE,
  MARK_UNIT,
  changedStates,
  createTowerMark,
  footprintOutline,
  tintTower,
  type TowerMark,
  type TowerMarkModels,
  type TowerMarkState,
} from './tower-state-marks';
import { fogNodeOf } from '../domain/world-gen/fog-spots';
import { worldBackgroundAsset } from './world-background-assets';
import type { NpcKind } from '../domain/npc/npc-dialogue';
import { biomeAccessory, type MentorProp, mentorAvatarConfig } from '../domain/npc/mentor-look';
import {
  ZOMBIE_CAMPFIRE,
  ZOMBIE_WRECK,
  ZOMBIE_WRECK_FIRE,
  ZOMBIE_CITY_LOW,
  ZOMBIE_CITY_TALL,
  ZOMBIE_CONTAINER_STACK,
  ZOMBIE_MODELS,
  isZombieBuilding,
  isZombieCharacter,
  zombieFitOf,
  zombieThin,
  type ZombieFit,
} from '../domain/world-gen/zombie-assets';
import type { TileRef } from '../domain/world-gen/hex-math';
import { hexPath } from '../domain/world-gen/hex-path';
import {
  insideAny,
  obstacleDistance,
  standSpot,
  type GroundPoint,
} from '../domain/world-gen/stand-spot';
import { buildNeonOutlines } from './cyberpunk-neon';
import {
  buildCyberpunkArchitectureFx,
  type CyberpunkArchitectureFx,
  type CyberpunkArchitecturePlacement,
} from './cyberpunk-architecture-fx';
import { buildSkyline, driftClouds } from './cyberpunk-skyline';
import {
  buildCyberpunkTraffic,
  type CyberpunkTraffic,
  type CyberpunkTrafficBounds,
} from './cyberpunk-traffic';
import { CYBER, CYBER_NEON, cyberFitOf } from '../domain/world-gen/cyberpunk-kit';
import { JAPAN_KIT, isJapanProp, japanFitOf } from '../domain/world-gen/japan-kit';
import { colorizePanda } from './panda-color';
import { buildContentIconObject } from '../ui/icon-3d/content-icons-3d';
import { iconAnchorOf } from './content-icon-anchor';
import { buildIconObject, buildPlaceIconObject } from '../ui/icon-3d/icon-3d-geometries';
import { type ContentKind, defaultContentKindOf } from '../domain/world-gen/content-kind';
import {
  UNLOCK_PULSE_SECONDS,
  UNLOCK_TRAVEL_SECONDS,
  advanceUnlockRing,
  createUnlockRing,
  createSelectionRing,
  SELECTION_RING_SECONDS,
  disposeUnlockRing,
  projectToCanvas,
  type UnlockRing,
} from './unlock-ring';

interface VolcanoState {
  x: number;
  y: number;
  z: number;
  r: number;
  nextEruption: number;
  isErupting: boolean;
  burstTimer: number;
  burstDuration: number;
  light: THREE.PointLight;
  uniforms: {
    uTime: { value: number };
    uEruptionIntensity: { value: number };
  };
}

/** A rooted zombie: idles in place and reaches for the player when they walk past. */
interface ZombieActor {
  root: THREE.Group;
  mixer: THREE.AnimationMixer;
  idle: THREE.AnimationAction;
  reach: THREE.AnimationAction;
  baseYaw: number;
  near: boolean;
  /** Walkers only: they pace back and forth along their heading while the player is away. */
  patrol?: ZombiePatrol;
}

/** Back-and-forth stretch of a walking zombie: start point, unit heading, length and position. */
interface ZombiePatrol {
  x0: number;
  z0: number;
  dx: number;
  dz: number;
  len: number;
  /** Distance already walked from the start point, and the way it is going (1 or -1). */
  t: number;
  dir: 1 | -1;
}

/** A zone's portal standing on the island (HU-58), with the spot it stands on and its state. */
interface PlacedPortal extends ZonePortal {
  readonly spot: PortalPlaced;
  readonly state: PortalState;
  readonly label: THREE.Sprite;
  readonly portalTop: number;
}

/** Anything three.js can release from the GPU (geometries, materials, textures). */
interface Disposable {
  dispose(): void;
}

/** The procedural wreck is 1.25 long: this scale brings it to the 1.9 of the "Broken Car" model. */
const PROCEDURAL_CAR_SCALE = 1.5;
/** Scale of the icon floating above a content node (the towers' icons use 0.5). */
const CONTENT_ICON_SCALE = 0.55;
/** Height of the icon's centre over the top of its building: half the icon, its bob and some air. */
const CONTENT_ICON_CLEARANCE = 0.75;
/** Wasteland wrecks are drawn about 13% larger than the decor ones (as they were before the model). */
const WASTELAND_CAR_SCALE = 1.7 / 1.5;

/** Resting intensity of a campfire's light (it flickers around it). */
const CAMPFIRE_LIGHT = 7;

/** Walking speed of a patrolling zombie (world units per second). */
const ZOMBIE_WALK_SPEED = 0.55;

/** Color of the night sky in the ruined zombie landscape. */
const ZOMBIE_SKY_COLOR = 0x2a302e;

/** Color of the post-apocalyptic fog and horizon haze. */
const ZOMBIE_HAZE_COLOR = 0x6f7873;

/** Biomes with custom or animated skies that must not be covered by delayed room textures when FX is ON. */
const IMMERSIVE_SKY_BIOMES: ReadonlySet<Biome> = new Set([
  'desert',
  'space',
  'japan',
  'zombie',
  'cyberpunk',
  'pirate',
]);

/** Animated campfire: flickering flames, a warm light and rising sparks. */
interface Campfire {
  flames: THREE.Mesh[];
  light?: THREE.PointLight;
  sparks: THREE.Points;
  smoke?: THREE.Points;
  phase: number;
  /** Group that owns it (the backdrop), so a rebuild can drop its fires. */
  owner?: THREE.Object3D;
}

interface LavaBomb {
  mesh: THREE.Mesh;
  active: boolean;
  vx: number;
  vy: number;
  vz: number;
  rotVx: number;
  rotVy: number;
  rotVz: number;
  life: number;
  maxLife: number;
  baseScale: number;
}

interface JumpingFish {
  mesh: THREE.Group;
  active: boolean;
  startX: number;
  startZ: number;
  targetX: number;
  targetZ: number;
  t: number;
  duration: number;
  peakHeight: number;
  waterY: number;
}

interface WaterCoastSpot {
  wx: number;
  wz: number;
  nx: number;
  nz: number;
  tx: number;
  tz: number;
}

interface WaterRipple {
  mesh: THREE.Mesh;
  active: boolean;
  t: number;
  maxT: number;
  maxScale: number;
}

interface FlockBirdMember {
  group: THREE.Group;
  wingLeft: THREE.Object3D;
  wingRight: THREE.Object3D;
  flapOffset: number;
}

const G = '/assets/roadmap/world/Hexagon/Assets/gltf';
const TILE_GRASS = `${G}/tiles/base/hex_grass.gltf`;
const TILE_WATER = `${G}/tiles/base/hex_water.gltf`;
const TUMBLEWEED = `${G}/decoration/nature/tumbleweed_lowpoly.glb`;
const TUMBLEWEED_SCALE = 0.2;
// Scales normalized to equal height (~1.2u = 60% of the previous proportion)
/** Faded paint jobs for the ruined city blocks (brick, mustard, teal, slate blue, olive...). */
const ZOMBIE_PAINT = [
  0xa5604f, 0xb8964f, 0x5c8c90, 0x7487aa, 0x869a5c, 0xb06e4e, 0x94739a, 0xa3a8a0,
];

const CACTUS_SCALE: Record<string, number> = {
  [`${G}/decoration/nature/cactus_1.glb`]: 0.06,
  [`${G}/decoration/nature/cactus_2.glb`]: 0.06,
  [`${G}/decoration/nature/cactus_3.glb`]: 0.2316,
  [`${G}/decoration/nature/cactus_4.glb`]: 1.939,
};
// cactus_4 has its base below the origin (min y = -0.464): it must be lifted
const CACTUS_LIFT: Record<string, number> = {
  [`${G}/decoration/nature/cactus_4.glb`]: 0.464,
};
const isCactus = (m: string): boolean => m.includes('/cactus_');
// Snow scales (all 3 sink the base below the origin: they must be lifted)
const SNOW_SCALE: Record<string, number> = {
  [`${G}/decoration/nature/snowman.glb`]: 1.0,
  [`${G}/decoration/nature/pine_snow.glb`]: 1.85,
  [`${G}/decoration/nature/tree_snow.glb`]: 1.79,
};
const SNOW_LIFT: Record<string, number> = {
  [`${G}/decoration/nature/snowman.glb`]: 0.585,
  [`${G}/decoration/nature/pine_snow.glb`]: 0.454,
  [`${G}/decoration/nature/tree_snow.glb`]: 0.402,
};
const isSnowProp = (m: string): boolean =>
  m.includes('/snowman') || m.includes('/pine_snow') || m.includes('/tree_snow');
// Space kit (Quaternius) is 4-8x the hexagon pack: scales measured from each .glb's bounding box so
// mountains match mountain_A's footprint (~1.9u), small rocks ~0.45u and buildings fit a tile.
const SPACE = `${G}/decoration/space`;
const SPACE_SCALE: Record<string, number> = {
  [`${SPACE}/rock_large_1.glb`]: 0.245,
  [`${SPACE}/rock_large_2.glb`]: 0.2, // tall spire: capped by height, not footprint
  [`${SPACE}/rock_large_3.glb`]: 0.22,
  [`${SPACE}/rock_1.glb`]: 0.164,
  [`${SPACE}/rock_2.glb`]: 0.145,
  [`${SPACE}/rock_3.glb`]: 0.136,
  [`${SPACE}/rock_4.glb`]: 0.21,
  [`${SPACE}/tree_light_1.glb`]: 0.48,
  [`${SPACE}/solar_panel_ground_1.glb`]: 0.36,
  [`${SPACE}/solar_panel_structure_1.glb`]: 0.3,
  [`${SPACE}/geodesic_dome_1.glb`]: 0.176,
  [`${SPACE}/house_cylinder_1.glb`]: 0.214,
  // Castle and market come from free packs and are far from the hexagon pack's size: the rocket is
  // ~24u raw and the lander ~1.2u tall, so each one gets its own factor (castle adds its 1.5x)
  [`${SPACE}/rocket_ship.glb`]: 0.09,
  [`${SPACE}/lander_a.glb`]: 0.8,
  [`${SPACE}/rover_1.glb`]: 0.174,
  [`${SPACE}/round_rover_1.glb`]: 0.155,
  [`${SPACE}/pickup_crate_1.glb`]: 0.45,
  // Radar tower (world-gen BIOME_BUILDINGS): 4u wide module → a tower's footprint (~1.15u); its
  // stilts and roof radar are children, scaled along
  [`${SPACE}/house_single_1.glb`]: 0.29,
};
// Rocks sink a little on purpose (half-buried looks natural); the crate sits centered on its origin.
const SPACE_LIFT: Record<string, number> = {
  [`${SPACE}/pickup_crate_1.glb`]: 0.429,
};
const isSpaceProp = (m: string): boolean => m.startsWith(`${SPACE}/`);
// SPACE_SCALE sizes the kit as scenery; the building of a node is what the student looks for, so it
// draws larger (the round rover ~1.7u and the ground panel ~1.1u, inside a ~1.9u tile).
const SPACE_ANNEX_BOOST = 1.6;
// Graveyard kit (Kenney) is close to the hexagon pack's size: scales measured from each .glb's
// bounding box so a gravestone reaches the student's waist (~0.7u), a pine ~1.8u and the crypt
// fits a tile. A model without an entry takes CEMETERY_DEFAULT_SCALE.
const CEMETERY = `${G}/decoration/cemetery`;
const CEMETERY_DEFAULT_SCALE = 1.2;
const CEMETERY_SCALE: Record<string, number> = {
  [`${CEMETERY}/gravestone_bevel.glb`]: 1.3,
  [`${CEMETERY}/gravestone_round.glb`]: 1.3,
  [`${CEMETERY}/gravestone_roof.glb`]: 1.3,
  [`${CEMETERY}/gravestone_decorative.glb`]: 1.3,
  [`${CEMETERY}/gravestone_broken.glb`]: 1.3,
  [`${CEMETERY}/gravestone_cross.glb`]: 1.1,
  [`${CEMETERY}/cross.glb`]: 1.0,
  [`${CEMETERY}/cross_wood.glb`]: 1.0,
  [`${CEMETERY}/cross_column.glb`]: 1.0,
  [`${CEMETERY}/crypt.glb`]: 1.4,
  [`${CEMETERY}/lantern_candle.glb`]: 1.5,
  [`${CEMETERY}/lightpost_single.glb`]: 1.1,
  [`${CEMETERY}/pine_fall.glb`]: 0.8,
  [`${CEMETERY}/pine_fall_crooked.glb`]: 0.8,
  [`${CEMETERY}/rocks.glb`]: 0.8,
  [`${CEMETERY}/rocks_tall.glb`]: 0.8,
  [`${CEMETERY}/trunk.glb`]: 1.0,
  [`${CEMETERY}/urn_round.glb`]: 1.3,
  [`${CEMETERY}/shovel_dirt.glb`]: 1.1,
  // Node buildings: the crypt with its roof is 1.5u wide and 1.74u tall, the tombs 1.12u long
  [`${CEMETERY}/crypt_small.glb`]: 0.8,
  [`${CEMETERY}/crypt_a.glb`]: 1.2,
  [`${CEMETERY}/crypt_b.glb`]: 1.2,
  [`${CEMETERY}/altar_stone.glb`]: 1.1,
};
// The pines have their base below the origin (min y = -0.10): they must be lifted
const CEMETERY_LIFT: Record<string, number> = {
  [`${CEMETERY}/pine_fall.glb`]: 0.1,
  [`${CEMETERY}/pine_fall_crooked.glb`]: 0.1,
};
/** Kit pieces that sit on top of their building instead of sharing its origin (the crypt's roof). */
const CEMETERY_ROOFS: ReadonlySet<string> = new Set([`${CEMETERY}/crypt_small_roof.glb`]);
const isCemeteryProp = (m: string): boolean => m.startsWith(`${CEMETERY}/`);
/** Lit props of the cemetery and the height of their flame in the model (before scaling). */
const CEMETERY_FLAME_HEIGHT: Record<string, number> = {
  [`${CEMETERY}/lightpost_single.glb`]: 1.05,
  [`${CEMETERY}/lantern_candle.glb`]: 0.22,
};
// Pirate kit (Quaternius) runs bigger than the hexagon pack, like the space kit:
// palms come out ~2.6-3.6u tall, the chest ~1.4u wide. A model without an entry
// keeps its raw size (PIRATE_DEFAULT_SCALE).
const PIRATE = `${G}/decoration/pirate`;
const PIRATE_DEFAULT_SCALE = 1.0;
const PIRATE_SCALE: Record<string, number> = {
  [`${PIRATE}/palm_tree.glb`]: 0.6,
  [`${PIRATE}/palm_tree_a6ckjyfsib.glb`]: 0.6,
  [`${PIRATE}/palm_tree_p0tgwyxbgr.glb`]: 0.6,
  [`${PIRATE}/rock.glb`]: 0.75,
  [`${PIRATE}/chest_closed.glb`]: 0.7,
  [`${PIRATE}/cannon.glb`]: 0.8,
  [`${PIRATE}/dock.glb`]: 0.53, // width 2.18u matches one hex face (2/sqrt(3))
  [`${PIRATE}/small_ship.glb`]: 0.55,
  [`${PIRATE}/ship.glb`]: 0.61, // same shrink factor as the small ship (0.55/0.9)
  [`${PIRATE}/tentacle.glb`]: 0.3,
};
const isPirateProp = (m: string): boolean => m.startsWith(`${PIRATE}/`);
/** Absolute Y drop per model (world units, not scaled): piles sink into the shore. */
const PIRATE_SINK: Record<string, number> = {
  [`${PIRATE}/dock.glb`]: -0.14,
};
const PIRATE_SHIP = `${PIRATE}/small_ship.glb`;
const PIRATE_SHIP_BIG = `${PIRATE}/ship.glb`;

const PIRATE_TENTACLE = `${PIRATE}/tentacle.glb`;
const PIRATE_TENTACLE_Y = -0.25; // arms rise from just below the ocean surface
const PIRATE_PRINT_Y = 0.05; // decals float above the sand tiles, polygon offset as backup
const PIRATE_SHIP_SPEED = 1.1; // world units per second
const PIRATE_SHIP_BIG_SPEED = 0.9; // the large ship drifts slower
// The model sails bow-first toward +Z after this correction (flip sign if a
// browser pass shows it stern-first).
const PIRATE_SHIP_YAW = Math.PI / 2;
/** Hull clearance above the ocean surface. */
const PIRATE_SHIP_FLOAT = 0.08;
/** Outer wander ring stays inside the ocean plane and the fog. */
const PIRATE_WANDER_MAX_R = 65;
/** Flickering lights at most (each one is a real point light: kept low for performance). */
const CEMETERY_LIGHTS_MAX = 3;
const CEMETERY_LIGHT_INTENSITY = 2.2;
/** Ground mist banks drifting over the island, and will-o'-the-wisps floating above it. */
const MIST_COUNT = 16;
const MIST_OPACITY = 0.2;
const WISP_COUNT = 36;

// Planets floating around the board (ambience only: no collision, not part of the seed).
const SPACE_PLANETS = [
  { model: `${SPACE}/planet_5.glb`, angle: 0.6, y: 6.5, scale: 1.1, spin: 0.08 },
  { model: `${SPACE}/planet_2.glb`, angle: 2.7, y: 7.5, scale: 0.8, spin: -0.12 },
  { model: `${SPACE}/planet_8.glb`, angle: 4.6, y: 6, scale: 1.2, spin: 0.05 },
];
const STAR_COUNT = 450;
/** Recovery node marker: red of the lives, not a scene decoration, so it never follows the biome. */
const RECOVERY_RING_COLOR = 0xef4444;
/** Space sky dome: radius (inside the camera's far plane) and color left when effects are off. */
const SPACE_SKY_RADIUS = 150;
const SPACE_SKY_COLOR = 0x020108;
/** Earth hanging in the moon sky: direction (low over the horizon), distance and size. */
const EARTH_DIRECTION = new THREE.Vector3(-0.62, 0.3, -0.72).normalize();
const EARTH_DISTANCE = 120;
const EARTH_RADIUS = 13;
/** Value noise shared by the sky and the Earth shaders (3D hash + 4-octave fbm in 0..1). */
const SKY_NOISE_GLSL = `
  float skyHash(vec3 p) {
    p = fract(p * 0.3183099 + 0.1);
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
  }
  float skyNoise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
      mix(mix(skyHash(i), skyHash(i + vec3(1, 0, 0)), f.x),
          mix(skyHash(i + vec3(0, 1, 0)), skyHash(i + vec3(1, 1, 0)), f.x), f.y),
      mix(mix(skyHash(i + vec3(0, 0, 1)), skyHash(i + vec3(1, 0, 1)), f.x),
          mix(skyHash(i + vec3(0, 1, 1)), skyHash(i + vec3(1, 1, 1)), f.x), f.y),
      f.z);
  }
  float skyFbm(vec3 p) {
    float v = 0.0;
    float a = 0.5;
    for (int k = 0; k < 4; k++) {
      v += a * skyNoise(p);
      p *= 2.03;
      a *= 0.5;
    }
    return v / 0.9375;
  }`;
/** `0xRRGGBB` as a GLSL `vec3` body ("r, g, b" in 0..1). */
const hexToGlsl = (hex: number): string =>
  [(hex >> 16) & 255, (hex >> 8) & 255, hex & 255].map(c => (c / 255).toFixed(4)).join(', ');
/** The student asked the OS/browser for less motion (`prefers-reduced-motion: reduce`). */
const prefersReducedMotion = (): boolean => {
  try {
    return (
      typeof window !== 'undefined' &&
      !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
    );
  } catch {
    return false;
  }
};
/** Moon dust puffs: how many at most, and how long each one lasts (seconds). */
const MOON_DUST_MAX = 24;
const MOON_DUST_LIFE = 0.9;
/** How long the arrow over a character asked for stays up (seconds). */
const NPC_HIGHLIGHT_SECONDS = 8;
/** How far from a character the node list leaves the student (characters have no collider). */
const NPC_STAND_RING = 1.3;
/** Radius of the magenta ring at the base of an unlocked node. */
const UNLOCK_NODE_RING_RADIUS = 2.5;

/**
 * What happened when the node list asked to go to a node: the character is walking there, the
 * node's stretch is still under the fog, the node has no place in this world (a milestone), or the
 * world or the character are not loaded yet (nothing to say: the trip is just not possible yet).
 */
export type NodeTrip = 'walking' | 'fogged' | 'nowhere' | 'notReady';
// Moon characters, all brought to ~1.45u (a bit taller than the student): the alien is ~3.8u
// tall in the kit, the astronauts ~3.2u and the mechs ~3.5u
const NPC_SCALE: Record<Exclude<NpcKind, 'adventurer'>, number> = {
  alien: 0.38,
  astronaut: 0.45,
  mech: 0.41,
};
/**
 * Models of the guide's biome props and how they sit: in the right hand, or on the guide
 * at `at` (share of its height: side, up, forward). `share` is the prop's size as a share of the
 * guide's height and `turn` its rotation in radians.
 */
const MENTOR_PROP_MODELS: Record<
  MentorProp,
  {
    file: string;
    hand: boolean;
    share: number;
    at: [number, number, number];
    turn: [number, number, number];
  }
> = {
  cutlass: {
    file: `${PIRATE}/cutlass.glb`,
    hand: true,
    share: 0.4,
    at: [0, 0, 0],
    turn: [0, 0, 0],
  },
};
const LIBRARIAN_BOOK =
  '/assets/roadmap/world-3d/Assets/CharacterV2/Assets/gltf/spellbook_open.gltf';
/**
 * Extra light on the guide's face, hands and robe. The world lights him less than the portrait of
 * the dialogue does, and his skin then reads grey: this brings the skin color back without
 * touching the materials the student's avatar shares.
 */
const GUIDE_LIGHT_LIFT = 0.5;

/** Parts of the guide whose color is the hair/beard tint, not the skin: they must not be lifted. */
const TINTED_GUIDE_PARTS = new Set([
  'modular_hair',
  'modular_beard',
  'modular_head_mask',
  'modular_mask',
]);

/** Transform of the open spellbook so pages face upwards in the librarian's hand. */
const LIBRARIAN_BOOK_SCALE = 0.7;
const LIBRARIAN_BOOK_POS: [number, number, number] = [-0.08, 0.05, -0.08];
const LIBRARIAN_BOOK_ROT: [number, number, number] = [Math.PI, 0, -Math.PI / 2];

/** Left arm reading pose rotations (quaternion [x, y, z, w]) for the librarian holding the book forward. */
const LIBRARIAN_ARM_LEFT_POSE: Record<string, [number, number, number, number]> = {
  'upperarm.l': [0.7199, -0.0757, -0.0795, 0.6853],
  'lowerarm.l': [0, 0, -0.1098, 0.994],
  'wrist.l': [0, 0, 0.027, 0.9996],
  'hand.l': [0, 0, 0, 1],
};
/** Animations of the student's avatar rig, shared by the librarian. */
const ADVENTURER_CLIPS = [
  '/assets/roadmap/world/characters/Rig_Medium_MovementBasic.glb',
  '/assets/roadmap/world/characters/Rig_Medium_General.glb',
];
/** Distance at which "press E to talk" shows up. */
const NPC_TALK_RADIUS = 2.6;

const BIOME_STYLE: Record<
  Biome,
  { sky: number; hemiGround: number; sand: number; road: number; water: number }
> = {
  meadow: { sky: 0x87ceeb, hemiGround: 0x668866, sand: 0, road: 0, water: 0 },
  desert: { sky: 0xf5a45b, hemiGround: 0x8c4320, sand: 0xe5aa54, road: 0xba6832, water: 0xd48842 },
  snow: { sky: 0xdcecf5, hemiGround: 0xb9c8d4, sand: 0xeef3f6, road: 0x6b7280, water: 0xa8cdea },
  lava: { sky: 0x2b0f0a, hemiGround: 0x7a2d12, sand: 0x2e2a28, road: 0x5a514d, water: 0xff5a1a },
  space: { sky: 0x0b1026, hemiGround: 0x3a3f4b, sand: 0xb8b8c0, road: 0x5c5f6b, water: 0x24124a },
  japan: { sky: 0x9fd8f5, hemiGround: 0x7fa382, sand: 0xded7c8, road: 0x69584b, water: 0x2a9d8f },
  // Ruined city: muddy olive ground, light cracked-concrete trail and grass field instead of water.
  zombie: { sky: 0x5b6b4f, hemiGround: 0x4a5240, sand: 0x5d634f, road: 0x959380, water: 0x6e8560 },
  // Night graveyard: withered grass, dark earth path and murky water
  cemetery: {
    sky: 0x232838,
    hemiGround: 0x3d4450,
    sand: 0x5b6152,
    road: 0x2e2a26,
    water: 0x1f3a3d,
  },
  // Pirate island: bright sky, palm green light, beach sand, wooden path, turquoise water
  pirate: { sky: 0x7fd4f2, hemiGround: 0x6fae7f, sand: 0xe8d8a0, road: 0x8a5a2b, water: 0x1fb6c9 },
  cyberpunk: {
    sky: CYBER_NEON.sky,
    hemiGround: CYBER_NEON.hemiGround,
    sand: CYBER_NEON.roadBase,
    road: CYBER_NEON.road,
    water: CYBER_NEON.water,
  },
};

const SNOW_COUNT = 500;
const SNOW_HEIGHT = 14;
const EMBER_COUNT = 300;
const EMBER_HEIGHT = 12;
/** Cherry-blossom petals drifting around the Japan plum trees. */
const PETAL_COUNT = 96;
const PETAL_HEIGHT = 3.5;

export interface WorldCallbacks {
  onNearRewardChest?: (near: boolean) => void;
  onProgress: (pct: number) => void;
  onNearAttachment: (attachment: AttachmentMarker | null) => void;
  onNearTower: (tower: ModulePlaced | null) => void;
  onNearMarket: (market: ModulePlaced | null) => void;
  onAtCastle: (atCastle: boolean) => void;
  /** The student came close to, or left, the sign of the unit's start or end (HU-64); null = none. */
  onNearBoundary?: (boundary: NodeBoundary | null) => void;
  /** The student came close to, or left, the portal to a zone of the unit (HU-58); null = none. */
  onNearPortal?: (portal: PortalPlaced | null) => void;
  /** The student entered/left the talking range of a character (space only); null = none. */
  onNearNpc?: (npc: NpcSpot | null) => void;
  /**
   * Whether a node is revealed: a tower by its own prerequisite graph and progress, a chest by its
   * own rule when it has one and by its tower otherwise.
   */
  isOpenNode: (nodeId: string) => boolean;
}

@Injectable()
export class World3dService {
  private readonly worldAudio = inject(AudioService);
  private avatarRefreshGeneration = 0;

  /** Replaces the player's appearance without rebuilding the stage or moving the character. */
  async refreshAvatar(): Promise<void> {
    const controller = this.charController;
    const config = this.avatarModular.read();
    if (!controller?.char || !config || !this.renderer) return;
    const generation = ++this.avatarRefreshGeneration;
    try {
      const avatar = await this.avatarModular.buildAvatar(config);
      if (
        generation !== this.avatarRefreshGeneration ||
        controller !== this.charController ||
        !this.renderer
      ) {
        avatar.detach();
        return;
      }
      await controller.setAvatar(avatar, this.scene);
      controller.setViewFirst(this.camController?.view === 'first');
    } catch (error: unknown) {
      this.logger.error('Could not refresh the player avatar', error);
    }
  }

  /** Makes the student's character play an emote; false when it cannot (moving, reduced motion). */
  playEmote(clip: THREE.AnimationClip): boolean {
    if (this.reducedMotion) return false;
    return this.charController?.playEmote(clip) ?? false;
  }

  /**
   * Where the top of the student's character falls on the canvas, in CSS pixels from its corner;
   * null when there is no character yet or it is behind the camera.
   *
   * The top is the character's normalized height (the same the controller scales the body to),
   * not the bounding box of the group: that box takes in the orbiting pet, the avatar FX and the
   * idle animation, so it changes every frame and the emote wheel anchored here shook with it.
   */
  headScreenPoint(): { x: number; y: number } | null {
    const char = this.charController?.char;
    const camera = this.camController?.camera;
    const canvas = this.renderer?.domElement;
    if (!char || !camera || !canvas) return null;
    const top = char.position.y + this.sx * 0.5625;
    const ndc = new THREE.Vector3(char.position.x, top, char.position.z).project(camera);
    if (ndc.z > 1) return null;
    return {
      x: ((ndc.x + 1) / 2) * canvas.clientWidth,
      y: ((1 - ndc.y) / 2) * canvas.clientHeight,
    };
  }

  // Persist overlay state across async initialization and unit reloads.
  private controlsBlocked = false;

  setControlsBlocked(blocked: boolean): void {
    this.controlsBlocked = blocked;
    this.charController?.setInputBlocked(blocked);
  }

  /** Every new controller inherits the current overlay lock before input is bound. */
  private createCharacterController(): CharacterController {
    const controller = new CharacterController(this.assets, this.sx, this.sz, running =>
      this.worldAudio.playFootstep(running),
    );
    controller.setInputBlocked(this.controlsBlocked);
    return controller;
  }

  private readonly textures = new WorldTextures();
  private ngZone = inject(NgZone);
  private assets = inject(AssetCacheService);
  private avatarModular = inject(AvatarModularService);
  private logger = inject(LoggerService);

  private renderer: THREE.WebGLRenderer | null = null;
  private scene = new THREE.Scene();
  private readonly nodeBarriers = new NodeBarriers(this.scene);
  /** Registered after asset normalization; only architecture and its indicators belong to a seal. */
  private readonly barrierTargets = new Map<string, BarrierTarget>();
  private camController: CameraController | null = null;
  private charController: CharacterController | null = null;

  private currentTheme: EnvironmentTheme = 'tabletop';
  private zombieSkyline: THREE.Group | null = null;
  /** GPU resources the current zombie backdrop built itself (never the shared model cache's). */
  private zombieOwned = new Set<Disposable>();
  /** Time uniform of the storm sky shader, advanced by the render loop. */
  private stormSkyTime: THREE.IUniform<number> | null = null;
  /** Island the current skyline was built around (center and radius), to skip useless rebuilds. */
  private zombieSkylineKey = '';
  private tabletopBg: THREE.Texture | null = null;
  private arcadeBg: THREE.Texture | null = null;
  private readonly requestedBackgrounds = new Set<string>();

  private hemiLight: THREE.HemisphereLight | null = null;
  private dirLight: THREE.DirectionalLight | null = null;
  private accentLight1: THREE.PointLight | null = null;
  private accentLight2: THREE.PointLight | null = null;
  private environmentGroup: THREE.Group | null = null;
  /** Open ocean replacing the store table under the pirate map. */
  private ocean: Ocean | null = null;

  private sx = 2;
  private sz = 1.73;
  private colliders: Collider[] = [];
  private walk = new Set<string>();
  /** Road tiles (`q,r`): the route to a node prefers them. */
  private roadKeys = new Set<string>();
  private castleXZ = { x: 0, z: 0 };
  private groups = new Map<string, THREE.Object3D[]>();
  private floaters: { s: THREE.Sprite; y: number; p: number }[] = [];
  private spinners: THREE.Object3D[] = [];
  // Challenge icon above each tower (HU-43, T-43.4): real 3D geometry (buildIconObject), not a
  // flat sprite — bobs and spins slowly so a small shape still reads as 3D from any angle.
  private iconFloaters: { obj: THREE.Object3D; baseY: number; phase: number }[] = [];
  // Icon of each content node by id, so its kind can change once Courses says what the node holds.
  private contentIcons = new Map<string, { holder: THREE.Group; kind: ContentKind }>();
  // What each content node holds, by node id, as Courses reports it: read when an icon is built.
  private contentKinds: ReadonlyMap<string, ContentKind> = new Map();
  // Recovery node (livesPolicy RECOVERY): a red ring around its tower that breathes. It is a
  // marker, not decoration: it stays when effects are off, and only stops moving with reduced
  // motion.
  private recoveryRings: { ring: THREE.Mesh; phase: number }[] = [];
  // Result of each node: ring, flag and a floating symbol over a challenge tower (attempt) or a
  // content chest (read). The states come from the page; the spots are where the nodes stood when
  // the layout was built.
  private nodeSpots = new Map<
    string,
    {
      x: number;
      z: number;
      rotY: number;
      half: number;
      /** Height of the floating symbol, clear of the node's own icon. */
      signY: number;
      /** Size of one mark unit: the same for a tower and for a content node. */
      unit: number;
      /** A content node: its halo follows its base only, a tower's follows its roofs too. */
      content: boolean;
      model: THREE.Object3D;
    }
  >();
  private nodeMarks = new Map<string, TowerMark>();
  private nodeMarkStates = new Map<string, TowerMarkState>();
  private nodeMarkGeneration = 0;
  /** Nodes whose result changed after the island settled: their mark plays the entrance. */
  private nodeMarksToAnimate = new Set<string>();
  /** Results that arrive before this instant belong to the load, so they appear without playing. */
  private nodeMarksSettleAt = 0;
  private clouds: THREE.Object3D[] = [];
  private tumbleweeds: THREE.Group[] = [];
  private snow: THREE.Points | null = null;
  private snowVel: Float32Array | null = null;
  private embers: THREE.Points | null = null;
  private emberVel: Float32Array | null = null;
  private magmaMats: THREE.MeshStandardMaterial[] = [];
  private lavaScenery: LavaScenery | null = null;
  private snowScenery: SnowScenery | null = null;
  private snowCameraFar: number | null = null;
  /** Original projection belongs to the room; the volcanic sky borrows a wider far plane. */
  private lavaCameraFar: number | null = null;
  private lavaSurfaces: { mesh: THREE.Mesh; material: THREE.Material | THREE.Material[] }[] = [];
  /** Space void shader (see `starryVoid`): time, and 1/0 for the effects toggle. */
  private voidUniforms = { uVoidTime: { value: 0 }, uVoidOn: { value: 1 } };
  /** Space: moon dust puffs at the student's feet while walking (pooled sprites). */
  private dust: { s: THREE.Sprite; age: number; vx: number; vz: number }[] = [];
  private dustTimer = 0;
  private lastCharXZ: { x: number; z: number } | null = null;
  private neonGlow: THREE.MeshBasicMaterial[] = [];
  private neonObjs: THREE.Object3D[] = [];
  private cyberpunkRoadLighting: CyberpunkRoadLighting | null = null;
  private skylineClouds: THREE.Sprite[] = [];
  private cyberpunkArchitectureFx: CyberpunkArchitectureFx | null = null;
  private cyberpunkArchitecturePlacements: readonly CyberpunkArchitecturePlacement[] = [];
  private cyberpunkVisibleArchitecture: readonly THREE.Object3D[] = [];
  private cyberpunkTraffic: CyberpunkTraffic | null = null;
  private cyberpunkTrafficBounds: CyberpunkTrafficBounds | null = null;
  private cyberpunkSkylineShell: THREE.InstancedMesh | null = null;
  private tileTop = 0.5;
  private cityTerrain: THREE.Group | null = null;
  private originalHexTerrain: BuiltHexTerrain | null = null;
  private cityDecor: THREE.Group | null = null;

  private groundY(x: number, z: number): number {
    if (this.layout?.terrain) return organicGroundHeight(this.layout, x, z, this.sx, this.sz);
    return cityGroundHeight(this.layout, x, z, this.sx, this.sz);
  }

  private disposeCityTerrain(): void {
    if (this.originalHexTerrain) {
      this.originalHexTerrain.dispose();
      this.originalHexTerrain = null;
      this.cityTerrain = null;
    }
    this.cityDecor?.removeFromParent();
    this.cityDecor?.traverse(object => {
      if (object instanceof THREE.InstancedMesh) object.dispose();
    });
    this.cityDecor = null;
    this.cityTerrain?.removeFromParent();
    this.cityTerrain?.traverse(object => {
      if (object instanceof THREE.Mesh) {
        const mesh = object as THREE.Mesh;
        mesh.geometry.dispose();
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        materials.forEach(material => material.dispose());
        if (object instanceof THREE.InstancedMesh) object.dispose();
      }
    });
    this.cityTerrain = null;
  }
  private volcanoSmoke: { s: THREE.Sprite; seed: number; bx: number; by: number; bz: number }[] =
    [];
  private volcanoes: VolcanoState[] = [];
  private lavaBombs: LavaBomb[] = [];
  private zombieActors: ZombieActor[] = [];
  private campfires: Campfire[] = [];
  private desertSceneryGroup: THREE.Group | null = null;
  private desertScenery: DesertScenery | null = null;
  private desertSceneryGeneration = 0;
  private desertDuelGroup: THREE.Group | null = null;
  private desertDuelState: DesertDuel | null = null;
  private desertDuelGeneration = 0;
  private cancelDesertDuelLoad: (() => void) | null = null;
  private bombGeo: THREE.BufferGeometry | null = null;
  private bombMat: THREE.Material | null = null;
  private eruptionSparks: THREE.Points | null = null;
  private sparkVel: Float32Array | null = null;
  private sparkLife: Float32Array | null = null;
  private meadowFish: JumpingFish[] = [];
  private meadowRipples: WaterRipple[] = [];
  private meadowBirds: FlockBirdMember[] = [];
  private birdFlockRoot: THREE.Group | null = null;
  private flockAngle = 0;
  private flockCenter = { x: 0, z: 0 };
  private rippleGeo: THREE.BufferGeometry | null = null;
  private rippleMat: THREE.Material | null = null;
  private nextFishJump = 0;
  private waterCoastData: WaterCoastSpot[] = [];
  /** Pirate ships wandering the open ocean (single ambient prop each, no lights). */
  private pirateShips: {
    mesh: THREE.Group;
    heading: number;
    speed: number;
    targetX: number;
    targetZ: number;
    cx: number;
    cz: number;
    minR: number;
    maxR: number;
  }[] = [];
  /** Each coastal kraken arm owns its idle mixer; the cache owns its model and clips. */
  private pirateTentacles: {
    mesh: THREE.Group;
    seed: number;
    mixer: THREE.AnimationMixer | null;
  }[] = [];
  /** Foam rings pool on the pirate water (expanding, fading). */
  private pirateFoam: {
    mesh: THREE.Mesh;
    active: boolean;
    t: number;
    maxT: number;
    maxScale: number;
  }[] = [];
  private pirateFoamGeo: THREE.BufferGeometry | null = null;
  private pirateFoamMat: THREE.MeshBasicMaterial | null = null;
  private nextFoam = 0;
  /** Footprints pool on the pirate sand (dark soft ellipses, fading). */
  private piratePrints: { mesh: THREE.Mesh; active: boolean; t: number; maxT: number }[] = [];
  private piratePrintGeo: THREE.BufferGeometry | null = null;
  private piratePrintMat: THREE.MeshBasicMaterial | null = null;
  private lastPrint: { x: number; z: number } | null = null;
  private printSide = 1;
  /** Talking characters; `top` is the height of their head (for the highlight arrow). */
  private npcs: { ctl: NpcController | ProfessorNpcController; spot: NpcSpot; top: number }[] = [];
  private professorNpcs: {
    ctl: ProfessorNpcController;
    spot: NpcSpot;
    top: number;
    root: THREE.Group;
    build?: AvatarBuild;
  }[] = [];
  private professorGen = 0;
  /** Character within talking range (outside a conversation), and the one being talked to. */
  private nearNpc: { ctl: NpcController | ProfessorNpcController; spot: NpcSpot } | null = null;
  /** Arrow bobbing over a character the student is told to talk to, until `until` (clock time). */
  private npcArrow: {
    mesh: THREE.Mesh;
    npc: NpcController | ProfessorNpcController;
    top: number;
    until: number;
  } | null = null;
  private talkingNpc: NpcController | ProfessorNpcController | null = null;
  private clickMarker: ClickDestinationMarker | null = null;
  private interactionMarker: InteractionMarker | null = null;
  private interactionTarget: WorldInteractionTarget | null = null;
  private readonly interactionBuildings = new Map<string, THREE.Object3D>();
  /** Floating icons are scene siblings of their models; keep explicit ownership for replacement. */
  private readonly interactionSymbols = new Map<THREE.Object3D, readonly THREE.Object3D[]>();
  private stars: THREE.Points | null = null;
  /** Cemetery: mist banks low over the ground (sprites drifting around their base point). */
  private mist: { s: THREE.Sprite; bx: number; bz: number; seed: number }[] = [];
  /** Cemetery: will-o'-the-wisps (one draw call) hovering around `wispBase` (x, y, z per point). */
  private wisps: THREE.Points | null = null;
  private wispBase: Float32Array | null = null;
  /** Cemetery: flickering lights of the lampposts and lanterns, each with its glow sprite. */
  private graveLights: { light: THREE.PointLight; glow: THREE.Sprite; seed: number }[] = [];
  private cemeteryScenery: CemeteryScenery | null = null;
  private cemeteryTabletopRidge: THREE.Object3D[] = [];
  private cemeterySceneReady = false;
  private cemeteryFlames: THREE.Vector3[] = [];
  private readonly cemeterySkyColor = new THREE.Color(CEMETERY_ATMOSPHERE.sky);
  /** Space sky dome + Earth (space only): follows the camera so it reads as infinitely far. */
  private spaceSky: THREE.Group | null = null;
  private earth: THREE.Mesh | null = null;
  private skyUniforms = { uSkyTime: { value: 0 }, uSkyOn: { value: 1 } };
  /**
   * The student prefers reduced motion (read when the world is built): the moon scenery (stars,
   * planets, void, sky, Earth, guide arrow) stays still and there is no dust.
   */
  private reducedMotion = false;
  private planets: { g: THREE.Group; baseY: number; spin: number; phase: number }[] = [];
  private effectsOn = true;
  private biome: Biome = 'meadow';
  private meadowSceneryGroup: THREE.Group | null = null;
  private meadowCloudsGroup: THREE.Group | null = null;
  private meadowGeneration = 0;
  private japanSceneryFailed = false;
  private japanCityGroup: THREE.Group | null = null;
  private japanScenery: JapanScenery | null = null;
  private japanTabletopRidge: THREE.Object3D[] = [];
  private japanApartmentGroup: THREE.Group | null = null;
  /** Japan sky clouds (soft sprites over the island) and their group, for teardown. */
  private japanCloudGroup: THREE.Group | null = null;
  /** Japan cherry-blossom petals: the points cloud, fall speeds and per-petal tree anchor. */
  private petals: THREE.Points | null = null;
  private petalVel: Float32Array | null = null;
  private petalBase: Float32Array | null = null;
  private apartmentBuildPromise: Promise<void> | null = null;
  private inStore = false;
  private islandRadius = 28;
  /** Centro of the island: aligns the Japan apartment with the skyline instead of the origin. */
  private islandCenterX = 0;
  private islandCenterZ = 0;
  private clickCleanups: (() => void)[] = [];
  private grow: { o: THREE.Object3D; base: THREE.Vector3; t0: number }[] = [];
  private booted = false;
  private clock = new THREE.Clock();
  private raf = 0;
  private isDestroyed = false;

  private party: { s: THREE.Sprite; vx: number; vy: number; vz: number }[] = [];
  private partying = false;
  private partyT = 0;

  /**
   * Unlock animation playing now: camera trip to the node, magenta ring at its base and the sign the
   * page draws when the camera arrives. Null when nothing is celebrating.
   */
  private unlockCelebration: {
    readonly point: THREE.Vector3;
    ring: UnlockRing | null;
    arrived: boolean;
    onArrive: () => void;
    onDone: () => void;
  } | null = null;

  private layout: WorldLayout | null = null;
  private selectedNodeId: string | null = null;
  private selectionRing: UnlockRing | null = null;
  private selectionRingTimer: ReturnType<typeof setTimeout> | null = null;
  /** The walk to a node, held while the camera shows the node; dropped if it never starts. */
  private pendingWalk: { walk: () => void; until: number } | null = null;
  private callbacks: WorldCallbacks | null = null;

  // Track last dispatched proximity states to avoid redundant NgZone.run invocations
  private lastNearAttachmentId: string | null = null;
  private lastNearTowerId: string | null = null;
  private lastNearMarketId: string | null = null;
  private rewardChest: RewardChest | null = null;
  private rewardChestAura: RewardChestAura | null = null;
  private rewardChestAvailable = false;
  private rewardChestGeneration = 0;
  private motionPreference: MediaQueryList | null = null;
  private lastNearRewardChest = false;
  /** Portals to the unit's zones on this island (HU-58), by zone id. */
  private readonly portals = new Map<string, PlacedPortal>();
  private lastNearPortalId: string | null = null;
  private lastAtCastle = false;
  /** Signs of the unit's start and end (HU-64), with the name each one shows. */
  private readonly boundarySigns = new Map<NodeBoundary, BoundarySign>();
  private boundarySpecs: Partial<Record<NodeBoundary, BoundarySignSpec>> = {};
  private lastNearBoundary: NodeBoundary | null = null;

  // Navigation ring around character's legs/feet pointing to the next section/tower/annex
  private guideIndicator: {
    group: THREE.Group;
    ringMesh: THREE.Mesh;
    arrowMesh: THREE.Mesh;
    ringBlockedMesh: THREE.Mesh;
    arrowBlockedMesh: THREE.Mesh;
    material: THREE.MeshBasicMaterial;
  } | null = null;
  private guideTarget: { nodeId: string; status: 'blocked' | 'ready' } | null = null;

  ax(q: number, r: number, ox = 0, oz = 0): [number, number] {
    return [this.sx * (q + r / 2 + ox), this.sz * (r + oz)];
  }

  groupKey(id: string): string {
    return id.startsWith('__') ? '__start' : id;
  }

  /** Red breathing ring on the ground around the tower that gives a life back. */
  private addRecoveryRing(x: number, z: number, moduleId: string): void {
    const ring = new THREE.Mesh(
      new THREE.RingGeometry(this.sx * 0.5, this.sx * 0.7, 48),
      new THREE.MeshBasicMaterial({
        color: RECOVERY_RING_COLOR,
        transparent: true,
        opacity: 0.55,
        side: THREE.DoubleSide,
        depthWrite: false,
      }),
    );
    ring.rotation.x = -Math.PI / 2;
    ring.position.set(x, this.groundY(x, z) + 0.05, z);
    this.scene.add(ring);
    // Grouped with the tower: a fogged node hides its ring with the rest of the module.
    this.groupAdd(moduleId, ring);
    this.recoveryRings.push({ ring, phase: Math.random() * 6 });
  }

  private groupAdd(key: string, o: THREE.Object3D): void {
    const arr = this.groups.get(key) ?? [];
    arr.push(o);
    this.groups.set(key, arr);
  }

  private groupRemove(o: THREE.Object3D): void {
    for (const [key, arr] of this.groups) {
      const idx = arr.indexOf(o);
      if (idx !== -1) {
        arr.splice(idx, 1);
        if (arr.length === 0) this.groups.delete(key);
      }
    }
  }

  /** Tints a tile by cloning materials (SkeletonUtils.clone shares materials). */
  private sand(g: THREE.Group, hex: number, flat: boolean): void {
    if (!hex) return;
    const tint = new THREE.Color(hex);
    g.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mat = (mesh.material as THREE.MeshStandardMaterial).clone();
      if (flat) {
        mat.map = null;
        mat.color.setHex(hex);
      } else {
        mat.color.multiply(tint);
      }
      mat.needsUpdate = true;
      mesh.material = mat;
    });
  }

  /** Neon tile: flat dark base plus a soft emissive glow (cyberpunk floor and water). */
  private neon(g: THREE.Group, baseHex: number, glowHex: number, glow: number): void {
    g.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mat = (mesh.material as THREE.MeshStandardMaterial).clone();
      mat.map = null;
      mat.color.setHex(baseHex);
      mat.emissive = new THREE.Color(glowHex);
      mat.emissiveIntensity = glow;
      mat.needsUpdate = true;
      mesh.material = mat;
    });
  }

  /** Neon colours of a hex, cycling the palette by position so the floor reads as a lit grid. */
  private neonTile(g: THREE.Group, q: number, r: number): void {
    const n = CYBER_NEON.tiles.length;
    const i = (((q + 2 * r) % n) + n) % n;
    this.neon(g, CYBER_NEON.tiles[i], CYBER_NEON.tileGlow[i], 0.32);
  }

  /** Cyberpunk kit pieces differ in size and origin: scale and lift them onto the tile. */
  private fitCyber(g: THREE.Group, model: string): void {
    if (this.biome !== 'cyberpunk') return;
    const f = cyberFitOf(model);
    g.scale.multiplyScalar(f.s);
    g.scale.y *= f.height ?? 1;
    if (f.maxHeight) {
      const height = new THREE.Box3().setFromObject(g).getSize(new THREE.Vector3()).y;
      if (height > f.maxHeight) g.scale.y *= f.maxHeight / height;
    }
    g.position.y += f.lift;
  }

  /** Graveyard kit buildings (crypt, tombs): scaled to fit a tile like the medieval ones. */
  private fitCemetery(g: THREE.Group, model: string): void {
    if (!isCemeteryProp(model)) return;
    g.scale.multiplyScalar(CEMETERY_SCALE[model] ?? CEMETERY_DEFAULT_SCALE);
  }

  /**
   * Kit pieces that snap onto a building, as children so its scale carries them along. A roof is
   * seated on top of what is already there, measured from the model (not a copied height).
   */
  private async addParts(g: THREE.Group, parts: string[]): Promise<void> {
    for (const part of parts) {
      const piece = await this.assets.load(part);
      if (CEMETERY_ROOFS.has(part)) piece.position.y += new THREE.Box3().setFromObject(g).max.y;
      g.add(piece);
    }
  }

  /** Magma rivers: dark base + pulsing orange emissive (see loop). */
  private magma(g: THREE.Group, hex = 0xff5a1a): void {
    g.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mat = (mesh.material as THREE.MeshStandardMaterial).clone();
      mat.map = null;
      mat.color.setHex(0x3a0d02);
      mat.emissive = new THREE.Color(hex);
      mat.emissiveIntensity = 1;
      mat.needsUpdate = true;
      mesh.material = mat;
      this.magmaMats.push(mat);
      this.lavaSurfaces.push({ mesh, material: mat });
    });
  }

  /**
   * Space void: near-black with a faint violet-blue nebula and twinkling stars, drawn by the shader from the
   * world position, so neighbouring tiles join into one sky. Every tile shares `voidUniforms`
   * (time from the loop; off with the effects, which leaves the plain dark color).
   */
  private starryVoid(g: THREE.Group): void {
    g.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mat = (mesh.material as THREE.MeshStandardMaterial).clone();
      mat.map = null;
      mat.color.setHex(0x040309); // near-black: the void is deep space, not neon
      mat.roughness = 1; // matte: the tile's glossy finish turned the black into a lit grey
      mat.onBeforeCompile = (shader): void => {
        shader.uniforms['uVoidTime'] = this.voidUniforms.uVoidTime;
        shader.uniforms['uVoidOn'] = this.voidUniforms.uVoidOn;
        shader.vertexShader = shader.vertexShader
          .replace('#include <common>', '#include <common>\nvarying vec3 vVoidPos;')
          .replace(
            '#include <begin_vertex>',
            '#include <begin_vertex>\nvVoidPos = (modelMatrix * vec4(transformed, 1.0)).xyz;',
          );
        shader.fragmentShader = shader.fragmentShader
          .replace(
            '#include <common>',
            `#include <common>
            varying vec3 vVoidPos;
            uniform float uVoidTime;
            uniform float uVoidOn;
            float voidHash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
            vec3 voidSky(vec2 p) {
              float n = 0.5 + 0.5 * sin(p.x * 0.35 + uVoidTime * 0.25) * sin(p.y * 0.3 - uVoidTime * 0.18);
              vec3 nebula = mix(vec3(0.035, 0.015, 0.06), vec3(0.01, 0.02, 0.055), n);
              vec2 cell = floor(p * 3.0);
              vec2 f = fract(p * 3.0) - 0.5;
              float h = voidHash(cell);
              float star = 0.0;
              if (h > 0.82) {
                vec2 off = vec2(voidHash(cell + 1.7), voidHash(cell + 4.3)) - 0.5;
                float twinkle = 0.55 + 0.45 * sin(uVoidTime * (1.5 + h * 3.0) + h * 40.0);
                star = (1.0 - smoothstep(0.0, 0.09, length(f - off * 0.6))) * twinkle;
              }
              return nebula + vec3(star);
            }`,
          )
          .replace(
            '#include <emissivemap_fragment>',
            '#include <emissivemap_fragment>\ntotalEmissiveRadiance += voidSky(vVoidPos.xz) * uVoidOn;',
          );
      };
      mat.needsUpdate = true;
      mesh.material = mat;
    });
  }

  /** Paints a model with a faded `hex` (cloned materials; keeps the texture detail). */
  private ruin(g: THREE.Group, hex: number): void {
    const paint = new THREE.Color(hex);
    g.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mat = (mesh.material as THREE.MeshStandardMaterial).clone();
      mat.color.copy(paint);
      mat.needsUpdate = true;
      mesh.material = mat;
    });
  }

  /** Snow layer: mixes white on upward-facing faces (mountains and rocks). */
  private snowcap(g: THREE.Group, snowHex = 0xeef3f6): void {
    const w = ((snowHex >> 16) & 255) / 255;
    const v = ((snowHex >> 8) & 255) / 255;
    const b = (snowHex & 255) / 255;
    g.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mat = (
        mesh.material as THREE.MeshStandardMaterial
      ).clone() as THREE.MeshStandardMaterial & {
        onBeforeCompile: (s: { fragmentShader: string; vertexShader: string }) => void;
      };
      mat.onBeforeCompile = (s): void => {
        s.vertexShader = s.vertexShader.replace(
          '#include <common>',
          `#include <common>
          varying vec3 vSnowNormal;`,
        );
        s.vertexShader = s.vertexShader.replace(
          '#include <defaultnormal_vertex>',
          `#include <defaultnormal_vertex>
          vSnowNormal = normalize(transformedNormal);`,
        );
        s.fragmentShader = s.fragmentShader.replace(
          '#include <common>',
          `#include <common>
          varying vec3 vSnowNormal;`,
        );
        s.fragmentShader = s.fragmentShader.replace(
          '#include <color_fragment>',
          `#include <color_fragment>
          {
            float k = smoothstep(0.45, 0.65, normalize(vSnowNormal).y);
            diffuseColor.rgb = mix(diffuseColor.rgb, vec3(${w}, ${v}, ${b}), k);
          }`,
        );
      };
      mat.needsUpdate = true;
      mesh.material = mat;
    });
  }

  /** Resets the reward chest animation state between game rounds. */
  resetRewardChest(): void {
    this.rewardChest?.reset();
  }

  /**
   * Start and end nodes of the unit (HU-64): each one present gets a sign with its name, tied to a
   * node of the route (`anchorId`: the first one for the start, the last one for the end). Without
   * an anchor, or when the anchor is not drawn, the start stands by the spawn and the end in front
   * of the final castle. An absent one (a zone uses its unit's) gets none. Safe to call before or
   * after the world is built.
   */
  setBoundarySigns(signs: Partial<Record<NodeBoundary, BoundarySignSpec>>): void {
    this.boundarySpecs = { ...signs };
    if (this.layout && this.charController?.char && !this.isDestroyed) this.placeBoundarySigns();
  }

  private disposeBoundarySigns(): void {
    for (const sign of this.boundarySigns.values()) sign.dispose();
    this.boundarySigns.clear();
    this.lastNearBoundary = null;
  }

  /** Builds the signs for the current specs where the student can walk up to them. */
  private placeBoundarySigns(): void {
    this.disposeBoundarySigns();
    const layout = this.layout;
    if (!layout || !this.charController?.char) return;
    const [spawnX, spawnZ] = this.ax(layout.spawn.q, layout.spawn.r);
    for (const boundary of ['start', 'end'] as const) {
      const spec = this.boundarySpecs[boundary];
      const label = spec?.label.trim();
      if (!spec || !label) continue;
      const spot =
        this.boundaryAnchorSpot(spec.anchorId, spawnX, spawnZ) ??
        this.boundaryFallbackSpot(boundary, spawnX, spawnZ);
      if (spot) this.addBoundarySign(boundary, label, spot, spawnX, spawnZ);
    }
  }

  /**
   * Beside the node the sign is tied to, on the side the student comes from (the spawn), far
   * enough that walking up to the node still selects the node and not the sign.
   */
  private boundaryAnchorSpot(
    anchorId: string | undefined,
    spawnX: number,
    spawnZ: number,
  ): { x: number; z: number } | null {
    const anchor = anchorId ? this.nodeSpots.get(anchorId) : undefined;
    if (!anchor) return null;
    return this.boundarySignSpot(anchor.x, anchor.z, spawnX, spawnZ, anchor.half + this.sx * 1.5);
  }

  /** Without a drawn anchor: the start by the spawn, the end in front of the final castle. */
  private boundaryFallbackSpot(
    boundary: NodeBoundary,
    spawnX: number,
    spawnZ: number,
  ): { x: number; z: number } | null {
    const { x: castleX, z: castleZ } = this.castleXZ;
    if (boundary === 'start') {
      return this.boundarySignSpot(spawnX, spawnZ, castleX, castleZ, this.sx * 1.3);
    }
    const castle = this.colliders.find(c => Math.hypot(c.x - castleX, c.z - castleZ) < 0.01);
    const reach = (castle?.r ?? this.sx) + this.sx * 1.1;
    return this.boundarySignSpot(castleX, castleZ, spawnX, spawnZ, reach);
  }

  /**
   * A free, walkable point at `reach` world units from (x, z), trying first the direction of (towardX,
   * towardZ) and then turning around it; null when the island has no room.
   */
  private boundarySignSpot(
    x: number,
    z: number,
    towardX: number,
    towardZ: number,
    reach: number,
  ): { x: number; z: number } | null {
    const base = Math.atan2(towardZ - z, towardX - x);
    const clearance = this.sx * 0.45;
    const ctl = this.charController;
    for (const turn of [0.6, -0.6, 1.2, -1.2, 0, 1.8, -1.8, Math.PI]) {
      const angle = base + turn;
      const px = x + Math.cos(angle) * reach;
      const pz = z + Math.sin(angle) * reach;
      const free = this.colliders.every(c => Math.hypot(px - c.x, pz - c.z) > c.r + clearance);
      const walkable = this.layout?.city === true || !ctl || this.walk.has(ctl.hexAt(px, pz));
      if (free && walkable) return { x: px, z: pz };
    }
    return null;
  }

  private addBoundarySign(
    boundary: NodeBoundary,
    label: string,
    spot: { x: number; z: number },
    faceX: number,
    faceZ: number,
  ): void {
    const sign = new BoundarySign(boundary, label);
    const ground = this.groundY(spot.x, spot.z) + (this.layout?.city ? 0 : this.tileTop);
    sign.group.position.set(spot.x, ground, spot.z);
    // The board faces the way the student comes from.
    sign.group.rotation.y = Math.atan2(faceX - spot.x, faceZ - spot.z);
    this.scene.add(sign.group);
    this.boundarySigns.set(boundary, sign);
  }

  /** The sign the student stands next to, if any. */
  private nearestBoundarySign(from: GroundPoint): NodeBoundary | null {
    let nearest: NodeBoundary | null = null;
    let best = this.sx * 0.8;
    for (const [boundary, sign] of this.boundarySigns) {
      const d = Math.hypot(from.x - sign.group.position.x, from.z - sign.group.position.z);
      if (d < best) {
        best = d;
        nearest = boundary;
      }
    }
    return nearest;
  }

  /** Cached even before the GLB loads; proximity never controls readiness. */
  setRewardChestAvailable(available: boolean): void {
    this.rewardChestAvailable = available;
    this.rewardChestAura?.setState(available, this.effectsOn, this.reducedMotion);
  }

  private disposeRewardChest(): void {
    this.rewardChestGeneration++;
    const chest = this.rewardChest;
    const aura = this.rewardChestAura;
    this.rewardChest = null;
    this.rewardChestAura = null;
    chest?.dispose();
    aura?.dispose();
  }

  private updateRewardChest(dt: number): void {
    const reducedMotion = this.motionPreference?.matches ?? prefersReducedMotion();
    if (reducedMotion !== this.reducedMotion) {
      this.reducedMotion = reducedMotion;
      this.setRewardChestAvailable(this.rewardChestAvailable);
    }
    this.rewardChest?.update(dt);
    this.rewardChestAura?.update(dt);
  }

  /** Plays the victory opening animation of the reward chest. */
  revealRewardChest(): void {
    this.rewardChest?.reveal(this.reducedMotion);
  }

  /** Uses the reserved clearing; older layout fixtures retain their market approach fallback. */
  private async addRewardChest(market: ModulePlaced): Promise<void> {
    const scene = this.scene;
    const layout = this.layout;
    this.disposeRewardChest();
    const generation = this.rewardChestGeneration;
    try {
      const [model, clips] = await Promise.all([
        this.assets.load(REWARD_CHEST_MODEL),
        this.assets.loadClips(REWARD_CHEST_MODEL),
      ]);
      if (
        this.isDestroyed ||
        this.scene !== scene ||
        this.layout !== layout ||
        generation !== this.rewardChestGeneration
      )
        return;
      const spot = layout?.rewardChestArea?.chest;
      const [x, z] = spot ? this.ax(spot.q, spot.r) : this.ax(market.q, market.r + 1, 0.4);
      model.position.set(x, this.groundY(x, z) + (this.layout?.city ? 0 : this.tileTop) + 0.02, z);
      model.scale.setScalar(0.8);
      const entry = layout?.rewardChestArea?.entry;
      if (entry) {
        const [entryX, entryZ] = this.ax(entry.q, entry.r);
        // The chest opens toward local +Z; keep its hinge opposite the approach.
        model.rotation.y = Math.atan2(entryX - x, entryZ - z);
      }
      scene.add(model);
      this.rewardChest = new RewardChest(model, clips);
      this.rewardChestAura = new RewardChestAura();
      this.rewardChestAura.root.position.set(
        x,
        this.groundY(x, z) + (this.layout?.city ? 0 : this.tileTop) + 0.04,
        z,
      );
      scene.add(this.rewardChestAura.root);
      this.setRewardChestAvailable(this.rewardChestAvailable);
    } catch (error) {
      if (!this.isDestroyed) this.logger.warn('Failed to load the reward chest', error);
    }
  }

  /**
   * Loads a model for the world. Models of the zombie pack come from another kit, so they are
   * normalized to the hex scale (wrapped in a group: callers set position/rotation/scale on it).
   */
  private async loadModel(model: string): Promise<THREE.Group> {
    if (model === ZOMBIE_CONTAINER_STACK) return this.buildContainerStack();
    if (isDesertBuilding(model)) return this.assets.loadDesertBuilding(model);
    if (
      isLavaBuilding(model) ||
      isSnowBuilding(model) ||
      isPirateBuilding(model) ||
      isCemeteryBuilding(model)
    )
      return this.assets.loadStaticBuilding(model);
    if (this.layout?.city && isJapanProp(model) && model !== JAPAN_KIT.panda)
      return this.assets.loadStaticBuilding(model);
    const g = await this.assets.load(model);
    const fit = zombieFitOf(model);
    return fit ? this.fitToHex(g, model, fit) : g;
  }

  private fitToHex(g: THREE.Group, model: string, fit: ZombieFit): THREE.Group {
    if (isZombieCharacter(model)) {
      // Rigged meshes report a bogus rest-pose bounds: never cull them.
      g.traverse(o => {
        o.frustumCulled = false;
      });
    }
    g.updateMatrixWorld(true);
    const dim = new THREE.Box3().setFromObject(g, true).getSize(new THREE.Vector3());
    const ref = fit.byHeight ? dim.y : Math.max(dim.x, dim.y, dim.z);
    g.scale.setScalar(fit.size / (ref || 1));
    g.updateMatrixWorld(true);
    const box = new THREE.Box3().setFromObject(g, true);
    const center = box.getCenter(new THREE.Vector3());
    g.position.set(-center.x, -box.min.y + (fit.lift ?? 0), -center.z);
    const wrap = new THREE.Group();
    wrap.add(g);
    return wrap;
  }

  /**
   * Wrecked car of the zombie biome, built from the "Broken Car" model (random heading). Burning
   * ones carry the shared fire on the roof. If `load` cannot provide the model (it returns
   * `null`), the procedural wreck takes its place so the biome never loses its cars.
   *
   * `owned` receives only what this call creates (the fire, or the whole procedural fallback):
   * the model's geometry and materials are shared with the asset cache.
   *
   * Both the model and the fallback come out at the same size (`scale` 1 = the size of a decor
   * car, about 1.9 units long), so callers only say how much bigger they want it.
   */
  private async buildBrokenCar(
    load: (model: string) => Promise<THREE.Group | null>,
    rand: () => number,
    burning: boolean,
    withLight: boolean,
    owned?: Set<Disposable>,
    scale = 1,
  ): Promise<THREE.Group> {
    const car = await load(ZOMBIE_MODELS.brokenCar);
    if (!car) {
      const wreck = buildWreckedCar(rand, burning, withLight);
      wreck.scale.setScalar(PROCEDURAL_CAR_SCALE * scale);
      if (owned) this.ownZombieTree(owned, wreck);
      return wreck;
    }
    car.rotation.y = rand() * Math.PI * 2;
    const root = new THREE.Group();
    root.scale.setScalar(scale);
    root.add(car);
    if (burning) {
      const roof = new THREE.Box3().setFromObject(car).max.y;
      const fire = buildFire(1.0, withLight, true);
      fire.position.set(0, roof * 0.8, 0);
      root.add(fire);
      if (owned) this.ownZombieTree(owned, fire);
    }
    return root;
  }

  /**
   * Loads a model, logging a failure once per model and returning `null` instead of throwing.
   * Models in `failed` (shared with whoever else loads them) are skipped without trying again.
   */
  private createSafeLoader(
    failed = new Set<string>(),
  ): (model: string) => Promise<THREE.Group | null> {
    return async model => {
      if (failed.has(model)) return null;
      try {
        return await this.loadModel(model);
      } catch (err) {
        if (isAssetLoadCancelled(err)) throw err;
        failed.add(model);
        this.logger.warn(`Zombie model skipped: ${model}`, err);
        return null;
      }
    };
  }

  /** Challenge "tower" of the zombie biome: two shipping containers stacked crosswise. */
  private async buildContainerStack(): Promise<THREE.Group> {
    const bottom = await this.loadModel(ZOMBIE_MODELS.containerGreen);
    const top = await this.loadModel(ZOMBIE_MODELS.containerRed);
    const height = new THREE.Box3().setFromObject(bottom).getSize(new THREE.Vector3()).y;
    top.position.set(0, height, 0);
    top.rotation.y = Math.PI / 2;
    const stack = new THREE.Group();
    stack.add(bottom, top);
    return stack;
  }

  /** Same seed for the same piece of decor on every visit: its tile, offset and model. */
  private decorSeed(d: { q: number; r: number; ox?: number; oz?: number; model: string }): number {
    let h = Math.imul(d.q, 73856093) ^ Math.imul(d.r, 19349663);
    h ^= Math.imul(Math.round((d.ox ?? 0) * 1000), 83492791);
    h ^= Math.imul(Math.round((d.oz ?? 0) * 1000), 2654435761);
    for (let i = 0; i < d.model.length; i++) h = Math.imul(h ^ d.model.charCodeAt(i), 16777619);
    return h;
  }

  /** Procedural vegetation (`proc:` models — no assets). */

  /**
   * Gives a zombie its idle loop and the arms-out reach used when the player is near. With a
   * `wander` length it paces that far along its heading instead (Walk clip) and stops to reach
   * when the player comes close.
   */
  private async rootZombie(
    root: THREE.Group,
    model: string,
    yaw: number,
    wander?: number,
  ): Promise<void> {
    const clips = await this.assets.loadClips(model);
    const find = (...names: string[]): THREE.AnimationClip | undefined =>
      clips.find(c => names.includes(c.name.split('|').pop() ?? ''));
    const idleClip = (wander ? find('Walk') : undefined) ?? find('Idle') ?? clips[0];
    // The half-zombie has no attack clip: it drags itself toward you (Crawl) instead.
    const reachClip = find('Idle_Attack', 'Crawl') ?? idleClip;
    if (!idleClip || !reachClip || this.isDestroyed) return;
    const mixer = new THREE.AnimationMixer(root);
    const idle = mixer.clipAction(idleClip);
    const reach = mixer.clipAction(reachClip);
    idle.play();
    // Desynchronize the idle loops so the pack does not sway in unison.
    idle.time = Math.random() * idleClip.duration;
    const actor: ZombieActor = { root, mixer, idle, reach, baseYaw: yaw, near: false };
    if (wander) {
      // Start where it was placed, in the middle of its stretch, heading along its yaw.
      const dx = Math.sin(yaw);
      const dz = Math.cos(yaw);
      actor.patrol = {
        x0: root.position.x - (dx * wander) / 2,
        z0: root.position.z - (dz * wander) / 2,
        dx,
        dz,
        len: wander,
        t: wander / 2,
        dir: 1,
      };
    }
    this.zombieActors.push(actor);
    this.applyZombieFx(actor);
  }

  private updateZombies(dt: number, px: number, pz: number): void {
    // Reduced motion: the pack stays in its rest pose, like the rest of the animated scenery
    if (!this.effectsOn || this.reducedMotion) return;
    for (const z of this.zombieActors) {
      const dx = px - z.root.position.x;
      const dz = pz - z.root.position.z;
      const d = Math.hypot(dx, dz);
      if (d > 45) continue; // far away: not worth animating
      const wasNear = z.near;
      z.near = d < (wasNear ? 6.5 : 4.5); // hysteresis: no flicker at the edge
      if (z.near !== wasNear) {
        const [from, to] = z.near ? [z.idle, z.reach] : [z.reach, z.idle];
        to.reset().play();
        from.crossFadeTo(to, 0.25, false);
      }
      const patrol = z.patrol;
      if (patrol && !z.near) {
        patrol.t += patrol.dir * ZOMBIE_WALK_SPEED * dt;
        if (patrol.t >= patrol.len) [patrol.t, patrol.dir] = [patrol.len, -1];
        else if (patrol.t <= 0) [patrol.t, patrol.dir] = [0, 1];
        z.root.position.x = patrol.x0 + patrol.dx * patrol.t;
        z.root.position.z = patrol.z0 + patrol.dz * patrol.t;
      }
      // Turn toward the player (fixed feet), face the way it paces, or settle back to its pose.
      const heading = patrol
        ? Math.atan2(patrol.dx * patrol.dir, patrol.dz * patrol.dir)
        : z.baseYaw;
      const target = z.near ? Math.atan2(dx, dz) : heading;
      let diff = target - z.root.rotation.y;
      diff = Math.atan2(Math.sin(diff), Math.cos(diff));
      z.root.rotation.y += diff * Math.min(1, dt * (z.near ? 6 : 2));
      z.mixer.update(dt);
    }
  }

  private registerCampfire(g: THREE.Object3D, owner?: THREE.Object3D): void {
    const flames: THREE.Mesh[] = [];
    let light: THREE.PointLight | undefined;
    let sparks: THREE.Points | undefined;
    let smoke: THREE.Points | undefined;
    g.traverse(o => {
      if (o.userData['flame']) flames.push(o as THREE.Mesh);
      if ((o as THREE.PointLight).isPointLight) light = o as THREE.PointLight;
      if (o.userData['sparks']) sparks = o as THREE.Points;
      if (o.userData['smoke']) smoke = o as THREE.Points;
    });
    // Flames and sparks are emissive: they must not cast or receive shadows.
    for (const f of flames) f.castShadow = false;
    if (sparks) {
      const fire: Campfire = { flames, light, sparks, smoke, phase: Math.random() * 10, owner };
      this.campfires.push(fire);
      this.applyCampfireFx(fire);
    }
  }

  private updateCampfires(t: number, dt: number): void {
    if (!this.effectsOn || this.reducedMotion) return;
    for (const c of this.campfires) {
      const n = Math.sin(t * 13 + c.phase) * 0.5 + Math.sin(t * 7.3 + c.phase * 2) * 0.5;
      c.flames.forEach((f, i) => {
        const k = 1 + n * 0.22 + Math.sin(t * (9 + i * 3) + i) * 0.18;
        f.scale.set(1 - n * 0.08, k, 1 - n * 0.08);
        f.rotation.y += dt * (1.5 + i);
      });
      if (c.light) c.light.intensity = CAMPFIRE_LIGHT + n * 2.2;
      const sc = (c.sparks.userData['scale'] as number | undefined) ?? 1;
      const attr = c.sparks.geometry.getAttribute('position') as THREE.BufferAttribute;
      const arr = attr.array as Float32Array;
      for (let i = 0; i < arr.length; i += 3) {
        arr[i + 1] += dt * (0.7 + (i % 5) * 0.12) * sc;
        arr[i] += Math.sin(t * 3 + i) * dt * 0.15;
        if (arr[i + 1] > 2.2 * sc) {
          arr[i] = (Math.random() - 0.5) * 0.3 * sc;
          arr[i + 1] = 0.45 * sc;
          arr[i + 2] = (Math.random() - 0.5) * 0.3 * sc;
        }
      }
      attr.needsUpdate = true;
      if (c.smoke) {
        const ssc = (c.smoke.userData['scale'] as number | undefined) ?? 1;
        const sAttr = c.smoke.geometry.getAttribute('position') as THREE.BufferAttribute;
        const sArr = sAttr.array as Float32Array;
        for (let i = 0; i < sArr.length; i += 3) {
          sArr[i + 1] += dt * (0.9 + (i % 4) * 0.15) * ssc;
          sArr[i] += dt * 0.35 * ssc; // the wind leans the column over
          if (sArr[i + 1] > 4 * ssc) {
            sArr[i] = (Math.random() - 0.5) * 0.4 * ssc;
            sArr[i + 1] = 0.5 * ssc;
            sArr[i + 2] = (Math.random() - 0.5) * 0.4 * ssc;
          }
        }
        sAttr.needsUpdate = true;
      }
    }
  }

  private twMinX = 0;
  private twMinZ = 0;
  private twMaxZ = 0;

  /** Limits of the playable island for the tumbleweeds' entry corridor. */
  private computeTumbleweedBounds(): void {
    const pts = [...(this.layout?.tiles ?? []), ...(this.layout?.roads ?? [])];
    if (!pts.length) {
      this.twMinX = 0;
      this.twMinZ = -5;
      this.twMaxZ = 5;
      return;
    }
    let minX = Infinity;
    let minZ = Infinity;
    let maxZ = -Infinity;
    for (const t of pts) {
      const [x, z] = this.ax(t.q, t.r);
      if (x < minX) minX = x;
      if (z < minZ) minZ = z;
      if (z > maxZ) maxZ = z;
    }
    this.twMinX = minX;
    this.twMinZ = minZ;
    this.twMaxZ = maxZ;
  }

  private twCount = 4;

  /** Own lane per tumbleweed + different speed: they never pile up. */
  private placeTumbleweed(g: THREE.Group, initial: boolean): void {
    const lane = (g.userData['lane'] as number) ?? 0;
    const range = Math.max(1, this.twMaxZ - this.twMinZ);
    const z = this.twMinZ + ((lane + 0.5) / this.twCount) * range + (Math.random() - 0.5) * 1.5;
    const x = initial
      ? this.twMinX - (5 + lane * 7 + Math.random() * 3)
      : this.twMinX - (4 + Math.random() * 4);
    g.position.set(x, 0, z);
  }

  /** Right click / tap → ground destination and a short-lived confirmation marker. */
  private moveToScreenPoint(cx: number, cy: number, canvas: HTMLCanvasElement): void {
    const cam = this.camController?.camera;
    const ch = this.charController;
    if (
      !cam ||
      !ch ||
      !this.layout ||
      this.controlsBlocked ||
      this.camController?.mode !== 'follow'
    )
      return;
    const move = (x: number, z: number): void => {
      if (!this.walk.has(ch.hexAt(x, z)) || insideAny({ x, z }, this.colliders, this.charPad()))
        return;
      if (this.layout?.city) this.walkTo(x, z);
      else ch.setTarget(x, z);
      if (!ch.hasTarget()) return;
      this.clickMarker ??= new ClickDestinationMarker(this.scene, (px, pz) => this.groundY(px, pz));
      this.clickMarker.show(x, z, this.clock.elapsedTime);
    };
    const rect = canvas.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0) return;
    const ndc = new THREE.Vector2(
      ((cx - rect.left) / rect.width) * 2 - 1,
      -((cy - rect.top) / rect.height) * 2 + 1,
    );
    const ray = new THREE.Raycaster();
    ray.setFromCamera(ndc, cam);
    if (this.layout.city) {
      const surface = this.cityTerrain?.getObjectByName('city-walkable-surface');
      const point = surface ? ray.intersectObject(surface)[0]?.point : null;
      if (point) move(point.x, point.z);
      return;
    }
    const dy = ray.ray.direction.y;
    if (Math.abs(dy) < 1e-6) return;
    const t = -ray.ray.origin.y / dy;
    if (!isFinite(t) || t < 0) return;
    const p = ray.ray.origin.clone().add(ray.ray.direction.clone().multiplyScalar(t));
    move(p.x, p.z);
  }

  /** Biome effects (snowfall / tumbleweeds / smoke, volcanoes, fauna and embers): visible or not. */
  setEffectsEnabled(on: boolean): void {
    this.effectsOn = on;
    this.setRewardChestAvailable(this.rewardChestAvailable);
    if (this.snow) this.snow.visible = on;
    if (this.petals) this.petals.visible = on;
    if (this.embers) this.embers.visible = on;
    if (this.stars) this.stars.visible = on;
    for (const m of this.mist) m.s.visible = on;
    if (this.wisps) this.wisps.visible = on;
    // Intensity instead of `visible`: hiding a light changes the light count and recompiles shaders
    for (const l of this.graveLights) {
      l.light.intensity = on ? CEMETERY_LIGHT_INTENSITY : 0;
      l.glow.visible = on;
    }
    for (const p of this.planets) p.g.visible = on;
    this.voidUniforms.uVoidOn.value = on ? 1 : 0;
    this.skyUniforms.uSkyOn.value = on ? 1 : 0;
    if (this.earth) this.earth.visible = on;
    if (!on) for (const d of this.dust) d.s.visible = false;
    if (this.eruptionSparks) this.eruptionSparks.visible = on;
    for (const tw of this.tumbleweeds) tw.visible = on;
    // Cyberpunk: neon halo and cloud sea (the outlines and skyline are scenery, they stay)
    for (const m of this.neonGlow) m.visible = on;
    for (const c of this.skylineClouds) c.visible = on;
    this.syncCyberpunkArchitectureFx();
    this.syncCyberpunkTraffic();
    for (const p of this.volcanoSmoke) p.s.visible = on;
    this.applyJapanVisibility();
    for (const v of this.volcanoes) v.light.visible = on;
    for (const b of this.lavaBombs) {
      if (!on) b.mesh.visible = false;
      else if (b.active) b.mesh.visible = true;
    }
    for (const f of this.meadowFish) {
      if (!on) f.mesh.visible = false;
      else if (f.active) f.mesh.visible = true;
    }
    if (this.birdFlockRoot) this.birdFlockRoot.visible = on;
    for (const r of this.meadowRipples) {
      if (!on) r.mesh.visible = false;
      else if (r.active) r.mesh.visible = true;
    }
    for (const ship of this.pirateShips) ship.mesh.visible = on;
    for (const arm of this.pirateTentacles) arm.mesh.visible = on;
    for (const f of this.pirateFoam) {
      if (!on) f.mesh.visible = false;
      else if (f.active) f.mesh.visible = true;
    }
    for (const p of this.piratePrints) {
      if (!on) p.mesh.visible = false;
      else if (p.active) p.mesh.visible = true;
    }
    if (this.ocean) this.ocean.mesh.visible = on;
    this.syncOceanWaterTiles();
    for (const c of this.campfires) this.applyCampfireFx(c);
    for (const z of this.zombieActors) this.applyZombieFx(z);
    this.applyMeadowEffectsState(on);
    this.applyDesertEffectsState(on);
    this.applyLavaEffectsState(on);
    this.applySnowEffectsState(on);
    this.applySpaceEffectsState(on);
    this.applyJapanEffectsState(on);
    this.applyZombieEffectsState(on);
    this.applyCyberpunkEffectsState(on);
    this.applyPirateEffectsState(on);
    this.applyCemeteryEffectsState(on);
  }

  /** Fires, their sparks, smoke and glow only exist with the effects on (logs and stones stay). */
  private applyCampfireFx(c: Campfire): void {
    const on = this.effectsOn;
    for (const f of c.flames) f.visible = on;
    c.sparks.visible = on;
    if (c.smoke) c.smoke.visible = on;
    // Intensity instead of `visible`: hiding a light changes the light count and recompiles shaders
    if (c.light) c.light.intensity = on ? CAMPFIRE_LIGHT : 0;
  }

  /** With the effects off the zombies freeze in their rest pose, facing where they were placed. */
  private applyZombieFx(z: ZombieActor): void {
    if (this.effectsOn) return;
    z.near = false;
    z.reach.stop();
    z.idle.reset().play();
    z.mixer.update(0);
    z.root.rotation.y = z.baseYaw;
    const patrol = z.patrol;
    if (patrol) {
      // Back to the placed spot (the middle of the stretch), facing the way it was placed.
      patrol.t = patrol.len / 2;
      patrol.dir = 1;
      z.root.position.x = patrol.x0 + patrol.dx * patrol.t;
      z.root.position.z = patrol.z0 + patrol.dz * patrol.t;
    }
  }

  /**
   * Applies the biome atmosphere without overriding the background (the store image is kept),
   * except in space and pirate: the board floats in its own sky, with no table under it.
   */
  private applyBiome(): void {
    const style = BIOME_STYLE[this.biome];
    if (!style) return;
    if (this.biome === 'meadow') {
      this.applyMeadowEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'desert') {
      this.applyDesertEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'lava') {
      this.applyLavaEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'snow') {
      this.applySnowEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'space') {
      this.applySpaceEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'japan') {
      this.applyJapanEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'zombie') {
      this.applyZombieBackdrop();
      return;
    }
    if (this.biome === 'cyberpunk') {
      this.applyCyberpunkEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'pirate') {
      this.applyPirateEffectsState(this.effectsOn);
      return;
    }
    if (this.biome === 'cemetery') {
      this.applyCemeteryEffectsState(this.effectsOn);
    }
  }

  /** Center and radius (world units) of the board: the tiles and the roads, from their mean. */
  private islandBounds(): { cx: number; cz: number; radius: number } {
    const layout = this.layout;
    const pts = layout ? [...layout.tiles, ...layout.roads].map(t => this.ax(t.q, t.r)) : [];
    if (!pts.length) return { cx: 0, cz: 0, radius: 14 * this.sx };
    const cx = pts.reduce((n, [x]) => n + x, 0) / pts.length;
    const cz = pts.reduce((n, [, z]) => n + z, 0) / pts.length;
    return { cx, cz, radius: Math.max(...pts.map(([x, z]) => Math.hypot(x - cx, z - cz))) };
  }

  /** Full hex footprints in world coordinates; decorative offsets are not axial coordinates. */
  private environmentFootprint(includeWater = false): WorldFootprint {
    const layout = this.layout;
    const tiles = layout
      ? [...layout.tiles, ...layout.roads, ...layout.islets, ...(includeWater ? layout.waters : [])]
      : [];
    return worldFootprint(
      tiles.map(tile => {
        const [x, z] = this.ax(tile.q, tile.r);
        return { x, z, radius: this.sx * 0.8 };
      }),
    );
  }

  /** Match the skyline's center while reserving space for tile edges and tower footprints. */
  private configureCyberpunkTraffic(layout: WorldLayout): void {
    const skylineTiles = [...layout.tiles, ...layout.islets, ...layout.ridge];
    if (!skylineTiles.length) return;
    const points = skylineTiles.map(tile => this.ax(tile.q, tile.r));
    const centerX = points.reduce((sum, point) => sum + point[0], 0) / points.length;
    const centerZ = points.reduce((sum, point) => sum + point[1], 0) / points.length;
    const skylineReach = Math.max(
      ...points.map(point => Math.hypot(point[0] - centerX, point[1] - centerZ)),
    );
    const playableTiles = [...layout.tiles, ...layout.islets, ...layout.roads, ...layout.waters];
    const playableReach = Math.max(
      skylineReach,
      ...playableTiles.map(tile => {
        const [x, z] = this.ax(tile.q, tile.r);
        return Math.hypot(x - centerX, z - centerZ);
      }),
    );
    const playableRadius = playableReach + this.sz / 1.5;
    // The first tower centers are at skylineReach + 10 and can be seven units wide.
    const skylineInnerRadius = skylineReach + 8;
    if (skylineInnerRadius - playableRadius < 6) return;
    this.cyberpunkTrafficBounds = {
      centerX,
      centerZ,
      playableRadius,
      skylineInnerRadius,
      altitude: 11,
      seed: layout.tiles.length * 7919 + layout.roads.length,
    };
    this.syncCyberpunkTraffic();
  }

  /** Attach lazily on FX ON; detaching on OFF retains each car's paused lane phase. */
  private syncCyberpunkTraffic(): void {
    if (this.biome !== 'cyberpunk' || !this.cyberpunkTrafficBounds) return;
    if (!this.effectsOn) {
      this.cyberpunkTraffic?.group.removeFromParent();
      return;
    }
    this.cyberpunkTraffic ??= buildCyberpunkTraffic(this.cyberpunkTrafficBounds);
    if (this.cyberpunkTraffic.group.parent !== this.scene) {
      this.scene.add(this.cyberpunkTraffic.group);
    }
  }

  private advanceCyberpunkTraffic(dt: number): void {
    if (this.effectsOn && !this.reducedMotion) this.cyberpunkTraffic?.advance(dt);
  }

  private disposeCyberpunkTraffic(): void {
    this.cyberpunkTraffic?.dispose();
    this.cyberpunkTraffic = null;
    this.cyberpunkTrafficBounds = null;
  }

  private disposeCyberpunkArchitectureFx(): void {
    this.cyberpunkArchitectureFx?.dispose();
    this.cyberpunkArchitectureFx = null;
    this.cyberpunkArchitecturePlacements = [];
    this.cyberpunkVisibleArchitecture = [];
  }

  private syncCyberpunkArchitectureFx(): void {
    if (this.biome !== 'cyberpunk') return;
    if (!this.effectsOn) {
      this.cyberpunkArchitectureFx?.setEnabled(false);
      return;
    }
    // Facade accents are independently instanced: hiding a GLB alone would leave its roof lit.
    const placements = this.cyberpunkArchitecturePlacements.filter(
      placement => placement.object.visible,
    );
    const previous = this.cyberpunkVisibleArchitecture ?? [];
    if (
      placements.length !== previous.length ||
      placements.some((placement, i) => placement.object !== previous[i])
    ) {
      this.cyberpunkArchitectureFx?.dispose();
      this.cyberpunkArchitectureFx = null;
      this.cyberpunkVisibleArchitecture = placements.map(placement => placement.object);
    }
    if (!this.cyberpunkArchitectureFx && placements.length) {
      this.cyberpunkArchitectureFx = buildCyberpunkArchitectureFx(this.scene, placements);
    }
    this.cyberpunkArchitectureFx?.setEnabled(true);
  }

  private configureCyberpunkArchitectureFx(
    placements: readonly CyberpunkArchitecturePlacement[],
  ): void {
    this.disposeCyberpunkArchitectureFx();
    if (this.biome !== 'cyberpunk') return;
    this.cyberpunkArchitecturePlacements = [...placements];
    this.syncCyberpunkArchitectureFx();
  }

  /**
   * Zombie biome backdrop: no tabletop/arcade scenery, a black night and a ruined skyline
   * standing on a dark plain around the island (the store image does not fit the apocalypse).
   */
  /** Builds the storm sky and ruined city skyline lazily when FX is active. */
  private ensureZombieSkyline(): void {
    const { cx, cz, radius: islandR } = this.islandBounds();
    const radius = islandR + 60;
    const key = `${cx}|${cz}|${islandR}`;
    if (!this.zombieSkyline || this.zombieSkylineKey !== key) {
      this.disposeZombieBackdrop();
      this.disposeDesertScenery();
      this.disposeDesertDuel();
      this.zombieSkylineKey = key;
      const root = new THREE.Group();
      root.position.set(cx, 0, cz);
      root.visible = this.effectsOn;
      this.zombieSkyline = root;
      const owned = new Set<Disposable>();
      this.zombieOwned = owned;
      this.scene.add(root);
      root.add(this.buildStormSky(owned));
      // Fire and forget, but never unhandled: a model that fails to load must not leave a rejection.
      this.buildZombieSkyline(root, radius, islandR, owned).catch((err: unknown) => {
        if (isAssetLoadCancelled(err)) return;
        this.logger.error('Zombie skyline could not be built', err);
      });
    }
  }

  /**
   * Zombie biome backdrop: no tabletop/arcade scenery, a black night and a ruined skyline
   * standing on a dark plain around the island (the store image does not fit the apocalypse).
   */
  private applyZombieBackdrop(): void {
    if (this.effectsOn) {
      this.ensureZombieSkyline();
    }

    if (this.biome === 'zombie') {
      this.applyZombieEffectsState(this.effectsOn);
    } else {
      const { radius: islandR } = this.islandBounds();
      const radius = islandR + 60;
      this.scene.background = new THREE.Color(ZOMBIE_SKY_COLOR);
      this.scene.fog = new THREE.Fog(ZOMBIE_HAZE_COLOR, radius * 0.5, radius * 2.2);
    }
  }

  /** Marks `item` as built by the zombie backdrop, so its teardown releases it. */
  private ownZombie<T extends Disposable>(owned: Set<Disposable>, item: T): T {
    owned.add(item);
    return item;
  }

  /** Marks the geometry and materials of every mesh and point cloud under `obj` as owned. */
  private ownZombieTree(owned: Set<Disposable>, obj: THREE.Object3D): void {
    obj.traverse(o => {
      if (!(o as THREE.Mesh).isMesh && !(o as THREE.Points).isPoints) return;
      const m = o as THREE.Mesh | THREE.Points;
      owned.add(m.geometry);
      if (Array.isArray(m.material)) m.material.forEach(mat => owned.add(mat));
      else owned.add(m.material);
    });
  }

  /**
   * Removes the zombie backdrop (skyline, sky, fires) and releases what it built: the canvas
   * textures, the cloned materials, the procedural props and the fires' particles and lights.
   * Cached model geometries are shared with the asset cache, which releases them on its own.
   */
  private disposeZombieBackdrop(): void {
    const old = this.zombieSkyline;
    if (old) {
      for (const c of this.campfires) if (c.owner === old) this.disposeCampfire(c);
      this.campfires = this.campfires.filter(c => c.owner !== old);
      this.scene.remove(old);
      this.zombieSkyline = null;
    }
    this.stormSkyTime = null;
    this.zombieSkylineKey = '';
    for (const item of this.zombieOwned) item.dispose();
    this.zombieOwned = new Set<Disposable>();
  }

  /** Releases a campfire's flames, particles and light (the animation loop stops with it). */
  private disposeCampfire(c: Campfire): void {
    const parts: (THREE.Mesh | THREE.Points)[] = [...c.flames, c.sparks];
    if (c.smoke) parts.push(c.smoke);
    for (const p of parts) {
      p.geometry.dispose();
      const mats = Array.isArray(p.material) ? p.material : [p.material];
      mats.forEach(mat => mat.dispose());
      p.parent?.remove(p);
    }
    if (c.light) {
      c.light.parent?.remove(c.light);
      c.light.dispose();
    }
  }

  /** Stops every zombie's animation and frees the mixer's cached bindings. */
  private disposeZombieActors(): void {
    for (const z of this.zombieActors) {
      z.mixer.stopAllAction();
      z.mixer.uncacheRoot(z.root);
    }
    this.zombieActors = [];
  }

  /** Overcast storm sky: dark slate overhead, pale haze at the horizon, drifting clouds. */
  private buildStormSky(owned: Set<Disposable>): THREE.Mesh {
    const mat = new THREE.ShaderMaterial({
      side: THREE.BackSide,
      depthWrite: false,
      fog: false,
      uniforms: { uTime: { value: 0 } },
      vertexShader: `varying vec3 vDir;
        void main() { vDir = normalize(position); gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }`,
      fragmentShader: `varying vec3 vDir; uniform float uTime;
        float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float noise(vec2 p) {
          vec2 i = floor(p); vec2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
          return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
        }
        float fbm(vec2 p) { float v = 0.0; float a = 0.5; for (int i = 0; i < 5; i++) { v += a * noise(p); p *= 2.03; a *= 0.5; } return v; }
        void main() {
          float h = clamp(vDir.y, 0.0, 1.0);
          vec3 zenith = vec3(0.10, 0.12, 0.12);
          vec3 horizon = vec3(0.44, 0.47, 0.45);
          vec3 col = mix(horizon, zenith, pow(h, 0.45));
          vec2 uv = vDir.xz / (h + 0.28) * 1.4 + vec2(uTime * 0.004, 0.0);
          float c = smoothstep(0.35, 0.8, fbm(uv));
          vec3 cloudDark = vec3(0.07, 0.08, 0.08);
          vec3 cloudLight = vec3(0.50, 0.53, 0.51);
          vec3 cloud = mix(cloudDark, cloudLight, fbm(uv * 1.7 + 4.0));
          col = mix(col, cloud, c * smoothstep(0.0, 0.18, h) * 0.9);
          gl_FragColor = vec4(col, 1.0);
        }`,
    });
    const sky = new THREE.Mesh(new THREE.SphereGeometry(250, 32, 16), mat);
    sky.renderOrder = -1;
    sky.frustumCulled = false;
    this.ownZombie(owned, sky.geometry);
    this.ownZombie(owned, mat);
    this.stormSkyTime = mat.uniforms['uTime'] as THREE.IUniform<number>;
    return sky;
  }

  private async buildZombieSkyline(
    root: THREE.Group,
    radius: number,
    islandR: number,
    owned: Set<Disposable>,
  ): Promise<void> {
    const own = <T extends Disposable>(item: T): T => this.ownZombie(owned, item);
    const aborted = (): boolean => this.isDestroyed || this.zombieSkyline !== root;
    /** The backdrop was replaced or the world closed while loading: free what this build made. */
    const release = (): void => {
      for (const item of owned) item.dispose();
    };
    // Deterministic jitter (no Math.random): the skyline looks the same on every visit.
    const jitter = (i: number, k: number): number => {
      const v = Math.sin(i * 12.9898 + k * 78.233) * 43758.5453;
      return v - Math.floor(v);
    };
    const GROUND_Y = -0.3;
    const canvasTex = (
      w: number,
      h: number,
      draw: (ctx: CanvasRenderingContext2D) => void,
      repeat?: [number, number],
    ): THREE.CanvasTexture => own(this.textures.canvasTexture(w, h, draw, repeat));

    // Cracked asphalt instead of a flat plane
    const asphalt = canvasTex(
      512,
      512,
      ctx => {
        ctx.fillStyle = '#45494a';
        ctx.fillRect(0, 0, 512, 512);
        for (let i = 0; i < 2600; i++) {
          const g = 55 + Math.floor(jitter(i, 11) * 40);
          ctx.fillStyle = `rgba(${g},${g + 3},${g},0.55)`;
          ctx.fillRect(jitter(i, 12) * 512, jitter(i, 13) * 512, 2, 2);
        }
        ctx.strokeStyle = 'rgba(15,17,16,0.7)';
        ctx.lineWidth = 1.5;
        for (let c = 0; c < 14; c++) {
          let x = jitter(c, 21) * 512;
          let y = jitter(c, 22) * 512;
          ctx.beginPath();
          ctx.moveTo(x, y);
          for (let s = 0; s < 7; s++) {
            x += (jitter(c * 9 + s, 23) - 0.5) * 70;
            y += (jitter(c * 9 + s, 24) - 0.5) * 70;
            ctx.lineTo(x, y);
          }
          ctx.stroke();
        }
      },
      [26, 26],
    );
    const plain = new THREE.Mesh(
      own(new THREE.CircleGeometry(radius * 3, 48)),
      own(new THREE.MeshStandardMaterial({ map: asphalt, roughness: 1 })),
    );
    plain.rotation.x = -Math.PI / 2;
    plain.position.y = GROUND_Y;
    plain.receiveShadow = true;
    root.add(plain);

    // Avenues running from the island out to the skyline: they tie ground and buildings together
    const avenueAngles = [0.45, 0.45 + Math.PI / 2, 0.45 + Math.PI, 0.45 + (3 * Math.PI) / 2];
    const avenueTex = canvasTex(
      64,
      256,
      ctx => {
        ctx.fillStyle = '#2b2e2e';
        ctx.fillRect(0, 0, 64, 256);
        ctx.fillStyle = '#9a9a82';
        ctx.fillRect(2, 0, 3, 256);
        ctx.fillRect(59, 0, 3, 256);
        ctx.fillStyle = '#b8b07a';
        for (let y = 0; y < 256; y += 64) ctx.fillRect(30, y, 4, 32);
      },
      [1, radius / 10],
    );
    const r0 = radius * 0.3;
    const r1 = radius * 2.4;
    const avenueMat = own(new THREE.MeshStandardMaterial({ map: avenueTex, roughness: 1 }));
    const avenueGeo = own(new THREE.PlaneGeometry(7, r1 - r0));
    for (const ang of avenueAngles) {
      const road = new THREE.Mesh(avenueGeo, avenueMat);
      road.rotation.x = -Math.PI / 2;
      road.rotation.z = Math.PI / 2 - ang;
      road.position.set(
        (Math.cos(ang) * (r0 + r1)) / 2,
        GROUND_Y + 0.02,
        (Math.sin(ang) * (r0 + r1)) / 2,
      );
      road.receiveShadow = true;
      root.add(road);
    }

    // Contact shadow: soft dark pool under every building
    const shadowTex = canvasTex(128, 128, ctx => {
      const g = ctx.createRadialGradient(64, 64, 4, 64, 64, 62);
      g.addColorStop(0, 'rgba(0,0,0,0.85)');
      g.addColorStop(0.6, 'rgba(0,0,0,0.5)');
      g.addColorStop(1, 'rgba(0,0,0,0)');
      ctx.fillStyle = g;
      ctx.fillRect(0, 0, 128, 128);
    });

    // The pieces repeated at every block (shadow pools, rubble, snapped slabs and rebar) are
    // collected as matrices and drawn as four instanced meshes instead of ~1,800 loose ones.
    const poolMatrices: THREE.Matrix4[] = [];
    const rockMatrices: THREE.Matrix4[] = [];
    const slabMatrices: THREE.Matrix4[] = [];
    const rebarMatrices: THREE.Matrix4[] = [];
    const flat = new THREE.Quaternion().setFromEuler(new THREE.Euler(-Math.PI / 2, 0, 0));

    const nudge = (a0: number): number => {
      let a = a0;
      for (const av of avenueAngles) {
        const d = Math.atan2(Math.sin(a - av), Math.cos(a - av));
        if (Math.abs(d) < 0.09) a = av + Math.sign(d || 1) * 0.09;
      }
      return a;
    };

    // Models that cannot be loaded (network error, 404, damaged file) are skipped, not fatal
    const failed = new Set<string>();
    const loadSafe = this.createSafeLoader(failed);

    /** Places one city block: leaning and/or snapped, with a shadow pool and rubble at its base. */
    const addBlock = async (
      model: string,
      x: number,
      z: number,
      scale: number,
      yaw: number,
      seed: number,
      damage: number,
    ): Promise<void> => {
      const rnd = seededRand(seed);
      const b = await loadSafe(model);
      if (!b || aborted()) return;
      const local = new THREE.Box3().setFromObject(b).getSize(new THREE.Vector3());
      const lh = local.y;
      const sunk = rnd() < damage * 0.5 ? 0.25 + rnd() * 0.5 : 0;
      b.position.set(x, GROUND_Y - sunk, z);
      b.rotation.order = 'YXZ';
      b.rotation.y = yaw;
      if (rnd() < damage) {
        // leaning: it settled badly when the neighbours fell
        b.rotation.x = (rnd() - 0.5) * 0.2;
        b.rotation.z = (rnd() - 0.5) * 0.2;
      }
      b.scale.setScalar(scale);
      this.ruin(b, ZOMBIE_PAINT[Math.floor(rnd() * ZOMBIE_PAINT.length)]);
      // ruin() cloned the materials: they are ours to release (the geometry is the cache's)
      b.traverse(o => {
        const mesh = o as THREE.Mesh;
        if (mesh.isMesh) own(mesh.material as THREE.Material);
      });
      b.updateMatrix();
      root.add(b);

      if (rnd() < damage) {
        // snapped: clip the top off, cap it with a dark slab and bristle it with rebar
        const frac = 0.45 + rnd() * 0.4;
        const cutWorld = b.position.y + lh * scale * frac;
        const plane = new THREE.Plane(new THREE.Vector3(0, -1, 0), cutWorld);
        b.traverse(o => {
          const m = o as THREE.Mesh;
          if (!m.isMesh) return;
          const mat = m.material as THREE.MeshStandardMaterial;
          mat.clippingPlanes = [plane];
          mat.clipShadows = true;
          mat.side = THREE.DoubleSide;
        });
        slabMatrices.push(
          new THREE.Matrix4().multiplyMatrices(
            b.matrix,
            new THREE.Matrix4().compose(
              new THREE.Vector3(0, lh * frac - 0.02, 0),
              new THREE.Quaternion(),
              new THREE.Vector3(local.x * 0.9, 0.06, local.z * 0.9),
            ),
          ),
        );
        for (let k = 0; k < 6; k++) {
          const h = 0.25 + rnd() * 0.5;
          const pos = new THREE.Vector3(
            (rnd() - 0.5) * local.x * 0.8,
            lh * frac + h / 2,
            (rnd() - 0.5) * local.z * 0.8,
          );
          const tilt = new THREE.Quaternion().setFromEuler(
            new THREE.Euler((rnd() - 0.5) * 0.5, 0, (rnd() - 0.5) * 0.5),
          );
          rebarMatrices.push(
            new THREE.Matrix4().multiplyMatrices(
              b.matrix,
              new THREE.Matrix4().compose(pos, tilt, new THREE.Vector3(1, h, 1)),
            ),
          );
        }
      }

      const foot = Math.max(local.x, local.z) * scale;
      poolMatrices.push(
        new THREE.Matrix4().compose(
          new THREE.Vector3(x, GROUND_Y + 0.03, z),
          flat,
          new THREE.Vector3(foot * 2.2, foot * 2.2, 1),
        ),
      );
      for (let k = 0; k < 7; k++) {
        const ra = rnd() * Math.PI * 2;
        const rr = foot * (0.55 + rnd() * 0.35);
        const s = 0.25 + rnd() * 0.5;
        rockMatrices.push(
          new THREE.Matrix4().compose(
            new THREE.Vector3(x + Math.cos(ra) * rr, GROUND_Y + s * 0.35, z + Math.sin(ra) * rr),
            new THREE.Quaternion().setFromEuler(new THREE.Euler(ra, ra * 2, 0)),
            new THREE.Vector3(s, s * 0.6, s),
          ),
        );
      }
    };

    const junk = [
      ZOMBIE_MODELS.wheelsStack,
      ZOMBIE_MODELS.trafficBarrier,
      ZOMBIE_MODELS.plasticBarrier,
      ZOMBIE_MODELS.containerRed,
      ZOMBIE_MODELS.trashBags,
      ZOMBIE_MODELS.bloodSplat,
      ZOMBIE_MODELS.damagedCouch,
      ZOMBIE_MODELS.palletBroken,
      ZOMBIE_MODELS.trafficCone,
      ZOMBIE_MODELS.barrel,
    ];
    const pool = [...ZOMBIE_CITY_LOW, ...ZOMBIE_CITY_TALL];

    // Fetch every distinct model once, in parallel: the ~200 placements below then clone from the
    // cache instead of waiting on the network one by one, and a failed model only drops itself.
    const distinct = [...new Set([...pool, ...junk, ZOMBIE_MODELS.streetLight])];
    const loads = await Promise.allSettled(distinct.map(m => this.assets.load(m)));
    loads.forEach((res, i) => {
      if (res.status === 'rejected') {
        failed.add(distinct[i]);
        this.logger.warn(`Zombie model skipped: ${distinct[i]}`, res.reason);
      }
    });
    if (aborted()) return release();

    // Skyline in depth: a far ring of towers, a middle ring that mixes towers and blocks, and a
    // near ring of low, heavily damaged blocks. Each ring is smaller and denser than the one
    // behind it, so the blocks overlap and the haze (fog) separates them like real distance.
    const count = zombieThin(46);
    for (let i = 0; i < count; i++) {
      const model = pool[Math.floor(jitter(i, 1) * pool.length)];
      const a = nudge((i / count) * Math.PI * 2 + (jitter(i, 2) - 0.5) * 0.12);
      const r = islandR + 50 + jitter(i, 3) * 55;
      await addBlock(
        model,
        Math.cos(a) * r,
        Math.sin(a) * r,
        2.4 + jitter(i, 5) * 2.4,
        -a + Math.PI / 2 + (jitter(i, 4) - 0.5) * 0.4,
        100 + i,
        0.4,
      );
      if (aborted()) return release();
    }
    const midCount = zombieThin(36);
    for (let i = 0; i < midCount; i++) {
      const model = pool[Math.floor(jitter(i, 51) * pool.length)];
      const a = nudge((i / midCount) * Math.PI * 2 + (jitter(i, 52) - 0.5) * 0.2);
      const r = islandR + 26 + jitter(i, 53) * 26;
      await addBlock(
        model,
        Math.cos(a) * r,
        Math.sin(a) * r,
        1.8 + jitter(i, 55) * 1.8,
        -a + Math.PI / 2 + (jitter(i, 54) - 0.5) * 0.5,
        300 + i,
        0.5,
      );
      if (aborted()) return release();
    }
    const innerCount = zombieThin(34);
    for (let i = 0; i < innerCount; i++) {
      const model = ZOMBIE_CITY_LOW[Math.floor(jitter(i, 41) * ZOMBIE_CITY_LOW.length)];
      const a = nudge((i / innerCount) * Math.PI * 2 + (jitter(i, 42) - 0.5) * 0.25);
      const r = islandR + 12 + jitter(i, 43) * 12;
      await addBlock(
        model,
        Math.cos(a) * r,
        Math.sin(a) * r,
        1.4 + jitter(i, 45) * 1.4,
        -a + Math.PI / 2 + (jitter(i, 44) - 0.5) * 0.6,
        500 + i,
        0.65,
      );
      if (aborted()) return release();
    }

    // Wasteland dressing: wrecks, dead trees, fallen poles and junk, along the avenues and loose
    let burning = 0;
    for (let j = 0; j < zombieThin(82); j++) {
      const rnd = seededRand(900 + j);
      let x: number;
      let z: number;
      if (rnd() < 0.45) {
        // beside / on an avenue
        const av = avenueAngles[Math.floor(rnd() * avenueAngles.length)];
        const t = r0 + 6 + rnd() * (r1 * 0.75 - r0);
        const lat = (rnd() - 0.5) * 6;
        x = Math.cos(av) * t - Math.sin(av) * lat;
        z = Math.sin(av) * t + Math.cos(av) * lat;
      } else {
        const a = rnd() * Math.PI * 2;
        const rr = islandR * 1.2 + rnd() * (radius * 1.35 - islandR * 1.2);
        x = Math.cos(a) * rr;
        z = Math.sin(a) * rr;
      }
      if (Math.hypot(x, z) < islandR * 1.15) continue;
      const kind = rnd();
      let prop: THREE.Group | null;
      if (kind < 0.3) {
        const burn = burning < 7 && rnd() < 0.5;
        if (burn) burning++;
        prop = await this.buildBrokenCar(
          loadSafe,
          rnd,
          burn,
          burn && burning <= 2,
          owned,
          WASTELAND_CAR_SCALE,
        );
        if (burn) this.registerCampfire(prop, root);
      } else if (kind < 0.5) {
        prop = rnd() < 0.75 ? buildDeadTree(rnd) : buildFallenTrunk(rnd);
        prop.scale.setScalar(1.6 + rnd() * 1.2);
        this.ownZombieTree(owned, prop);
      } else if (kind < 0.62) {
        // fallen lamp post: the pack's street light, lying down
        prop = await loadSafe(ZOMBIE_MODELS.streetLight);
        if (prop) {
          prop.rotation.z = 1.38 + rnd() * 0.12;
          prop.rotation.y = rnd() * Math.PI * 2;
        }
      } else {
        prop = await loadSafe(junk[Math.floor(rnd() * junk.length)]);
        if (prop) {
          prop.rotation.y = rnd() * Math.PI * 2;
          prop.scale.setScalar(1.2 + rnd() * 0.8);
        }
      }
      if (aborted()) return release();
      if (!prop) continue;
      prop.position.set(x, GROUND_Y, z);
      root.add(prop);
    }

    // One instanced mesh per repeated piece (see the matrix lists above)
    const addInstanced = (
      geo: THREE.BufferGeometry,
      mat: THREE.Material,
      matrices: THREE.Matrix4[],
    ): void => {
      if (!matrices.length) return;
      const mesh = own(new THREE.InstancedMesh(own(geo), own(mat), matrices.length));
      matrices.forEach((m, i) => mesh.setMatrixAt(i, m));
      mesh.instanceMatrix.needsUpdate = true;
      mesh.frustumCulled = false;
      root.add(mesh);
    };
    addInstanced(
      new THREE.PlaneGeometry(1, 1),
      new THREE.MeshBasicMaterial({ map: shadowTex, transparent: true, depthWrite: false }),
      poolMatrices,
    );
    addInstanced(
      new THREE.DodecahedronGeometry(1, 0),
      new THREE.MeshStandardMaterial({ color: 0x5a5d58, flatShading: true, roughness: 1 }),
      rockMatrices,
    );
    addInstanced(
      new THREE.BoxGeometry(1, 1, 1),
      new THREE.MeshStandardMaterial({ color: 0x232524, roughness: 1 }),
      slabMatrices,
    );
    addInstanced(
      new THREE.CylinderGeometry(0.012, 0.012, 1, 4),
      new THREE.MeshStandardMaterial({ color: 0x5a3b2a, roughness: 0.9 }),
      rebarMatrices,
    );

    // Low ground mist hugging the base of the skyline (hides where buildings meet the plain)
    const mistTex = canvasTex(8, 128, ctx => {
      const g = ctx.createLinearGradient(0, 0, 0, 128);
      g.addColorStop(0, 'rgba(150,160,155,0)');
      g.addColorStop(0.55, 'rgba(150,160,155,0.35)');
      g.addColorStop(1, 'rgba(150,160,155,0.75)');
      ctx.fillStyle = g;
      ctx.fillRect(0, 0, 8, 128);
    });
    const mistMat = own(
      new THREE.MeshBasicMaterial({
        map: mistTex,
        transparent: true,
        depthWrite: false,
        side: THREE.DoubleSide,
        fog: false,
      }),
    );
    for (const k of [1.1, 1.45, 1.85]) {
      const mist = new THREE.Mesh(
        own(new THREE.CylinderGeometry(radius * k, radius * k, 8, 48, 1, true)),
        mistMat,
      );
      mist.position.y = GROUND_Y + 4;
      root.add(mist);
    }
  }

  /** Rejects on cancellation to stop the build; the page's completeWorldInitialization handles it. */
  async init(
    canvas: HTMLCanvasElement,
    layout: WorldLayout,
    avatar: Avatar | AvatarBuild,
    callbacks: WorldCallbacks,
    initialTheme: EnvironmentTheme = 'tabletop',
  ): Promise<void> {
    this.disposeRewardChest();
    this.disposeBoundarySigns();
    this.disposeCityTerrain();
    this.layout = layout;
    this.nodeBarriers.dispose();
    this.barrierTargets.clear();
    this.callbacks = callbacks;
    this.isDestroyed = false;
    this.cemeteryScenery?.dispose();
    this.cemeteryScenery = null;
    this.cemeteryTabletopRidge = [];
    this.cemeterySceneReady = false;
    this.cemeteryFlames = [];
    this.disposeLavaScenery();
    this.disposeSnowScenery();
    this.lavaSurfaces = [];
    this.disposeDesertScenery();
    this.disposeDesertDuel();
    this.disposeCyberpunkTraffic();
    this.disposeCyberpunkArchitectureFx();
    this.resetJapanState();
    this.cyberpunkRoadLighting?.dispose();
    this.cyberpunkRoadLighting = null;
    this.stopJapanClouds();
    this.stopOcean();
    this.stopMeadowClouds();
    this.currentTheme = initialTheme;
    this.biome = layout.biome ?? 'meadow';
    this.motionPreference = window.matchMedia?.('(prefers-reduced-motion: reduce)') ?? null;
    this.reducedMotion = this.motionPreference?.matches ?? prefersReducedMotion();
    this.tumbleweeds = [];
    this.magmaMats = [];
    this.neonGlow = [];
    this.neonObjs = [];
    this.cyberpunkSkylineShell = null;
    this.volcanoSmoke = [];

    const w = canvas.clientWidth || window.innerWidth;
    const h = canvas.clientHeight || window.innerHeight;

    this.renderer = new THREE.WebGLRenderer({ canvas, antialias: true });
    sizeWorldRenderer(this.renderer, w, h);
    // Snapped zombie-city buildings are cut with clipping planes: no other biome pays for it
    this.renderer.localClippingEnabled = this.biome === 'zombie';
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = THREE.PCFSoftShadowMap;

    this.camController = new CameraController(w / h);
    if (this.biome === 'japan') {
      this.camController.dist = 18;
      this.camController.height = 6;
    }
    this.camController.bindInput(canvas, (nw, nh) => {
      if (this.renderer) sizeWorldRenderer(this.renderer, nw, nh);
    });

    // Configure base lights
    this.hemiLight = new THREE.HemisphereLight(0xfff1e0, 0x3d271d, 1.1);
    this.scene.add(this.hemiLight);

    this.dirLight = new THREE.DirectionalLight(0xffedd5, 1.8);
    this.dirLight.position.set(15, 35, 12);
    this.dirLight.castShadow = true;
    this.dirLight.shadow.mapSize.width = 2048;
    this.dirLight.shadow.mapSize.height = 2048;
    this.dirLight.shadow.camera.left = -35;
    this.dirLight.shadow.camera.right = 35;
    this.dirLight.shadow.camera.top = 35;
    this.dirLight.shadow.camera.bottom = -35;
    this.dirLight.shadow.bias = -0.0005;
    this.scene.add(this.dirLight);

    this.accentLight1 = new THREE.PointLight(0xf59e0b, 0.6, 70);
    this.accentLight1.position.set(0, 15, 0);
    this.scene.add(this.accentLight1);

    this.accentLight2 = new THREE.PointLight(0xec4899, 0, 70);
    this.accentLight2.position.set(15, 12, 10);
    this.accentLight2.visible = false;
    this.scene.add(this.accentLight2);

    // Ask for every model of the island at once: the build below still awaits them in order,
    // but each one is then already downloading instead of starting when the previous one ends.
    this.assets.preload(worldModelUrls(layout, this.engineModelUrls(layout)));

    // Measure the tile's real dimensions
    const probe = await this.assets.load(TILE_GRASS);
    const box = new THREE.Box3().setFromObject(probe);
    const size = box.getSize(new THREE.Vector3());
    this.sx = size.x;
    this.sz = size.z * 0.75;
    this.tileTop = box.max.y;

    // Maritime colors need the layout center before the initial theme builds the ocean.
    const islandPoints = this.layout.tiles.map(tile => this.ax(tile.q, tile.r));
    this.islandCenterX =
      islandPoints.reduce((sum, point) => sum + point[0], 0) / (islandPoints.length || 1);
    this.islandCenterZ =
      islandPoints.reduce((sum, point) => sum + point[1], 0) / (islandPoints.length || 1);

    // Apply the initial theme (table, lighting and accessories)
    this.applyTheme(initialTheme);

    this.charController = this.createCharacterController();
    this.charController.terrainHeight = (x, z) => this.groundY(x, z);
    this.charController.bindInput(canvas);

    // Click-to-move: right click or tap (dragging does not move)
    {
      let downX = 0;
      let downY = 0;
      let downBtn = -1;
      const clickDown = (e: PointerEvent): void => {
        downX = e.clientX;
        downY = e.clientY;
        downBtn = e.button;
      };
      const clickUp = (e: PointerEvent): void => {
        const isTap = e.pointerType !== 'mouse';
        const isRight = e.pointerType === 'mouse' && e.button === 2;
        if (!isTap && !isRight) return;
        if (!isTap && downBtn !== e.button) return;
        if (Math.hypot(e.clientX - downX, e.clientY - downY) > 6) return;
        this.moveToScreenPoint(e.clientX, e.clientY, canvas);
      };
      canvas.addEventListener('pointerdown', clickDown);
      canvas.addEventListener('pointerup', clickUp);
      this.clickCleanups.push(() => {
        canvas.removeEventListener('pointerdown', clickDown);
        canvas.removeEventListener('pointerup', clickUp);
      });
    }

    const total =
      layout.tiles.length +
      layout.waters.length +
      layout.roads.length +
      layout.hqs.length +
      layout.modules.length +
      layout.islets.length +
      layout.ridge.length +
      3;
    let done = 0;
    const tick = (): void => {
      done++;
      callbacks.onProgress(Math.round((done / total) * 100));
    };

    const shadowed = (g: THREE.Group): void => {
      g.traverse(o => {
        if ((o as THREE.Mesh).isMesh) {
          o.castShadow = true;
          o.receiveShadow = true;
        }
      });
    };

    const snow = this.biome === 'snow';
    const lava = this.biome === 'lava';
    const space = this.biome === 'space';
    const zombie = this.biome === 'zombie';
    const cemetery = this.biome === 'cemetery';
    const cyber = this.biome === 'cyberpunk';
    const pirate = this.biome === 'pirate';
    const tinted =
      this.biome === 'desert' ||
      snow ||
      lava ||
      space ||
      zombie ||
      cemetery ||
      cyber ||
      pirate ||
      this.biome === 'japan';
    const style = BIOME_STYLE[this.biome];

    if (layout.terrain) {
      const palette = HEX_TERRAIN_PALETTES[layout.terrain.style];
      this.originalHexTerrain = await buildHexTerrain(
        layout,
        this.sx,
        this.sz,
        model => this.assets.load(model),
        (root, kind) => {
          if (kind === 'water') {
            if (lava) this.magma(root);
            else if (space) this.starryVoid(root);
            else if (cyber) this.neon(root, style.water, CYBER_NEON.waterGlow, 0.32);
            else this.sand(root, style.water, false);
          } else
            trailRoad(
              root,
              kind === 'ice' ? 0x90c5d8 : kind === 'garden' ? palette.garden : palette.land,
              kind === 'road' ? palette.path : kind === 'ice' ? 0x6799b7 : palette.rock,
              true,
              true,
            );
          root.traverse(o => {
            if ((o as THREE.Mesh).isMesh) {
              const mesh = o as THREE.Mesh;
              const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
              for (const m of materials)
                m.customProgramCacheKey = () => `organic:${this.biome}:${kind}`;
            }
          });
        },
      );
      this.cityTerrain = this.originalHexTerrain.group;
      this.syncOceanWaterTiles();
      this.scene.add(this.cityTerrain);
    } else if (layout.city) {
      this.cityTerrain = buildCityTerrain(layout, this.sx, this.sz);
      this.scene.add(this.cityTerrain);
    }
    for (const t of layout.tiles) {
      if (layout.city) {
        tick();
        continue;
      }
      const [x, z] = this.ax(t.q, t.r);
      const m = await this.assets.load(TILE_GRASS);
      m.position.set(x, 0, z);
      if (cyber) this.neonTile(m, t.q, t.r);
      else if (tinted) this.sand(m, style.sand, true);
      shadowed(m);
      this.scene.add(m);
      tick();
    }

    for (const t of layout.waters) {
      if (layout.city) {
        tick();
        continue;
      }
      const [x, z] = this.ax(t.q, t.r);
      // Zombie: a field of real grass tiles instead of water (same level as the island).
      const m = await this.assets.load(zombie ? TILE_GRASS : TILE_WATER);
      m.position.set(x, zombie ? -0.04 : -0.15, z);
      if (lava) this.magma(m);
      else if (this.biome === 'space') this.starryVoid(m);
      else if (zombie)
        this.sand(m, style.water, false); // real grass texture, darkened
      else if (cyber) this.neon(m, style.water, CYBER_NEON.waterGlow, 0.32);
      else if (tinted) this.sand(m, style.water, true);
      shadowed(m);
      this.scene.add(m);
      tick();
    }

    for (const t of layout.islets) {
      if (layout.city) {
        tick();
        continue;
      }
      const [x, z] = this.ax(t.q, t.r);
      const m = await this.assets.load(TILE_GRASS);
      m.position.set(x, 0, z);
      if (cyber) this.neonTile(m, t.q, t.r);
      else if (tinted) this.sand(m, style.sand, true);
      this.scene.add(m);
      tick();
    }

    // Only static placed models reserve snow decoration space; actors and scene containers do not.
    const snowStructures: THREE.Object3D[] = [];
    const volcanoTops: {
      x: number;
      y: number;
      z: number;
      r: number;
      uniforms: { uTime: { value: number }; uEruptionIntensity: { value: number } };
    }[] = [];
    for (const p of layout.ridge) {
      const [x, z] = this.ax(p.q, p.r, p.ox, p.oz);
      const m = zombie ? await this.loadModel(p.model) : await this.assets.load(p.model);
      m.position.set(x, 0, z);
      if (layout.terrain) m.position.y = this.groundY(x, z);
      m.rotation.y = p.rotY;
      if (p.s) m.scale.setScalar(p.s);
      if (isSpaceProp(p.model)) this.normalizeSpaceProp(m, p.model);
      this.fitCyber(m, p.model);
      if (isJapanProp(p.model)) this.normalizeJapanProp(m, p.model);
      if (snow) this.snowcap(m);
      if (zombie) {
        // Dead skyline: city blocks wear faded paint; backdrop mountains get soot, not snow
        if (isZombieBuilding(p.model))
          this.ruin(m, ZOMBIE_PAINT[Math.abs(p.q * 7 + p.r * 13) % ZOMBIE_PAINT.length]);
        else this.snowcap(m, 0x3f4538);
      }
      if (cemetery) this.sand(m, 0x8a8f9c, false); // cold, darker rock under the night sky
      if (this.biome === 'desert') this.sand(m, 0xb85435, false); // warm reddish-terracotta sandstone mesas
      if (lava) {
        const isVolcano = (layout.volcanoes ?? []).some(v => v.q === p.q && v.r === p.r);
        if (isVolcano) {
          const uniforms = {
            uTime: { value: Math.random() * 10 },
            uEruptionIntensity: { value: 1.0 },
          };
          applyVolcanoMaterial(m, uniforms);
          const topY = new THREE.Box3().setFromObject(m).max.y;
          volcanoTops.push({
            x,
            y: Math.max(0.5, topY * 0.92),
            z,
            r: 0.35 * (p.s ?? 2),
            uniforms,
          });
        } else {
          this.snowcap(m, 0x4a4440); // ash instead of snow on standard rocks
        }
      }
      this.scene.add(m);
      if (this.biome === 'japan') {
        this.japanTabletopRidge.push(m);
        m.visible = !this.effectsOn;
      }
      if (cemetery) this.cemeteryTabletopRidge.push(m);
      if (snow) snowStructures.push(m);
      tick();
    }

    for (const t of layout.roads) {
      if (layout.city) {
        tick();
        continue;
      }
      const [x, z] = this.ax(t.q, t.r);
      const m = await this.assets.load(t.model);
      m.position.set(x, tinted ? 0.02 : 0, z);
      m.rotation.y = t.rotY;
      // Zombie: light trail over the dark ground (the trail is the darker part of the road tile).
      if (zombie) trailRoad(m, style.sand, style.road, true, true);
      else if (tinted) trailRoad(m, style.sand, style.road, false, false, cyber ? 0.4 : 0);
      shadowed(m);
      this.scene.add(m);
      this.groupAdd(this.groupKey(t.group ?? '__start'), m);
      tick();
    }
    if (cyber) {
      const neon = buildNeonOutlines({
        scene: this.scene,
        layout,
        ax: (q, r) => this.ax(q, r),
        radius: this.sz / 1.5,
        tileTop: this.tileTop,
        groundHeight: (x, z) => this.groundY(x, z),
      });
      this.neonGlow = neon.glow;
      this.neonObjs = neon.objs;
      this.cyberpunkRoadLighting = neon.roadLighting ?? null;
      this.cyberpunkRoadLighting?.setEnabled(this.effectsOn);
      const sky = buildSkyline({
        scene: this.scene,
        layout,
        ax: (q, r) => this.ax(q, r),
        cloudTexture: this.textures.fogTexture(),
      });
      this.skylineClouds = sky.clouds;
      this.neonObjs.push(...sky.objs);
      this.cyberpunkSkylineShell = sky.shell ?? null;
      if (this.cyberpunkSkylineShell) this.cyberpunkSkylineShell.visible = this.effectsOn;
      for (const m of this.neonGlow) m.visible = this.effectsOn;
      for (const c of this.skylineClouds) c.visible = this.effectsOn;
      this.configureCyberpunkTraffic(layout);
    }

    // Street pieces laid over the field (zombie): the junk and barricades stand on them.
    for (const st of layout.streets ?? []) {
      const [x, z] = this.ax(st.q, st.r, st.ox, st.oz);
      const m = await this.loadModel(st.model);
      m.position.set(x, 0, z);
      m.rotation.y = st.rotY;
      shadowed(m);
      this.scene.add(m);
    }

    const architecturePlacements: CyberpunkArchitecturePlacement[] = [];
    const solid = async (
      q: number,
      r: number,
      ox: number,
      oz: number,
      model: string,
      rot: number,
      rad = this.sx * 0.42,
      scale = 1,
      finalCastle = false,
    ): Promise<THREE.Group> => {
      const [x, z] = this.ax(q, r, ox, oz);
      const m = await this.loadModel(model);
      m.position.set(x, 0, z);
      m.rotation.y = rot;
      if (scale !== 1) m.scale.setScalar(scale);
      fitDesertBuilding(m, model);
      fitLavaBuilding(m, model, this.tileTop);
      fitSnowBuilding(m, model, this.tileTop);
      fitPirateBuilding(m, model, this.tileTop);
      fitCemeteryBuilding(m, model, this.tileTop);
      if (isSpaceProp(model)) this.normalizeSpaceProp(m, model);
      this.fitCyber(m, model);
      if (isJapanProp(model)) this.normalizeJapanProp(m, model);
      if (finalCastle) fitFinalCastle(m, this.tileTop);
      m.position.y += this.groundY(x, z);
      shadowed(m);
      this.scene.add(m);
      this.colliders.push(
        layout.terrain || finalCastle ? buildingCollider(m, rad) : { x, z, r: rad },
      );
      if (snow) snowStructures.push(m);
      return m;
    };

    const castleScale = layout.castle.s ?? 1.3;
    const castleObject = await solid(
      layout.castle.q,
      layout.castle.r,
      layout.castle.ox,
      layout.castle.oz,
      layout.castle.model,
      layout.castle.rotY,
      this.sx * 1.1 * castleScale,
      castleScale,
      true,
    );
    this.interactionBuildings.set('castle', castleObject);
    if (cyber) architecturePlacements.push({ model: layout.castle.model, object: castleObject });
    const [ccx, ccz] = this.ax(layout.castle.q, layout.castle.r);
    this.castleXZ = { x: ccx, z: ccz };
    tick();

    for (const u of layout.hqs) {
      await solid(u.q, u.r, u.ox, u.oz, u.model, u.rotY);
      tick();
    }

    this.clearNodeMarks();
    this.nodeSpots.clear();
    let chestMarket: ModulePlaced | null = null;
    for (const m of layout.modules) {
      // Space: a theoretical challenge is its keeper character, standing on this tile instead
      if (this.isNpcChallenge(m)) continue;
      const [x, z] = this.ax(m.q, m.r, m.ox, m.oz);
      const g = await this.loadModel(m.model);
      // Kit pieces that snap onto the building (moon radar tower): children in the kit's own
      // units, so the building's normalization scales them along
      await this.addParts(g, m.parts ?? []);
      if (isSpaceProp(m.model)) this.normalizeSpaceProp(g, m.model);
      if (isJapanProp(m.model)) this.normalizeJapanProp(g, m.model);
      g.position.x = x;
      g.position.z = z;
      g.rotation.y = m.rotY;
      if (m.s) g.scale.setScalar(m.s);
      this.fitCyber(g, m.model);
      this.fitCemetery(g, m.model);
      fitDesertBuilding(g, m.model);
      fitLavaBuilding(g, m.model, this.tileTop);
      fitSnowBuilding(g, m.model, this.tileTop);
      fitPirateBuilding(g, m.model, this.tileTop);
      g.position.y += this.groundY(g.position.x, g.position.z);
      shadowed(g);
      this.scene.add(g);
      if (m.moduleId.startsWith('__market')) {
        chestMarket ??= m;
        this.interactionBuildings.set(m.moduleId, g);
      }
      if (!m.moduleId.startsWith('__')) {
        this.barrierTargets.set(`module:${m.moduleId}`, {
          id: `module:${m.moduleId}`,
          nodeId: m.moduleId,
          model: g,
          adornments: [],
        });
      }
      if (!m.moduleId.startsWith('__')) {
        const box = new THREE.Box3().setFromObject(g);
        const size = box.getSize(new THREE.Vector3());
        this.nodeSpots.set(m.moduleId, {
          x,
          z,
          rotY: m.rotY,
          half: Math.max(size.x, size.z) / 2,
          signY: box.max.y + 1.5,
          unit: MARK_UNIT * this.sx,
          content: false,
          model: g,
        });
      }
      if (snow) snowStructures.push(g);
      if (cyber && m.model !== CYBER.market) {
        architecturePlacements.push({ model: m.model, object: g });
      }
      if (!m.moduleId.startsWith('__flag')) {
        this.colliders.push(
          layout.terrain ? buildingCollider(g, this.sx * 0.42) : { x, z, r: this.sx * 0.42 },
        );
        // Market and Biblioteca live in the start stretch: never fogged
        if (!m.moduleId.startsWith('__')) this.groupAdd(m.moduleId, g);
      }
      if (m.iconKey) {
        const topY = new THREE.Box3().setFromObject(g).max.y;
        const icon = buildIconObject(m.recovery ? 'recovery-heart' : m.iconKey);
        icon.scale.setScalar(0.5);
        const iy = topY + 0.5;
        icon.position.set(x, iy, z);
        this.scene.add(icon);
        this.groupAdd(m.moduleId, icon);
        this.iconFloaters.push({ obj: icon, baseY: iy, phase: Math.random() * 6 });
        this.interactionSymbols.set(g, [icon]);
        const target = this.barrierTargets.get(`module:${m.moduleId}`);
        if (target) this.barrierTargets.set(target.id, { ...target, adornments: [icon] });
      }
      if (m.recovery) this.addRecoveryRing(x, z, m.moduleId);
      if (m.moduleId.startsWith('__market') || m.moduleId === LIBRARY_ID) {
        // Same floating 3D icon as the towers (not a flat emoji), so the skyline reads as one set.
        // Not grouped: the market and the library are never fogged.
        const topY = new THREE.Box3().setFromObject(g).max.y;
        const icon = buildPlaceIconObject(m.moduleId === LIBRARY_ID ? 'library' : 'market');
        icon.scale.setScalar(0.5);
        const iy = topY + 0.5;
        icon.position.set(x, iy, z);
        this.scene.add(icon);
        this.iconFloaters.push({ obj: icon, baseY: iy, phase: Math.random() * 6 });
        this.interactionSymbols.set(g, [...(this.interactionSymbols.get(g) ?? []), icon]);
      }
      tick();
    }

    this.nodeMarksSettleAt = performance.now() + 4000;
    void this.syncNodeMarks();

    // One chest per world, loaded off the placement path so the GLB does not delay the modules.
    if (chestMarket) void this.addRewardChest(chestMarket);

    if (cyber) this.configureCyberpunkArchitectureFx(architecturePlacements);

    for (const x of layout.attachments) {
      const [px, pz] = this.ax(x.q, x.r, x.ox, x.oz);
      // Space: characters hand the annexes, so their spot only gets scenery (no chest, no emoji)
      if (layout.annexesByNpc) {
        const prop = await this.assets.load(x.model);
        if (isSpaceProp(x.model)) this.normalizeSpaceProp(prop, x.model);
        if (isJapanProp(x.model)) this.normalizeJapanProp(prop, x.model);
        prop.position.x += px;
        prop.position.z += pz;
        prop.rotation.y = x.rotY;
        this.barrierTargets.set(`attachment:${x.attachmentId}`, {
          id: `attachment:${x.attachmentId}`,
          nodeId: fogNodeOf(x, x.moduleId),
          model: prop,
        });
        prop.position.y += this.groundY(px, pz);
        shadowed(prop);
        this.scene.add(prop);
        if (layout.terrain && isBuildingModel(x.model))
          this.colliders.push(buildingCollider(prop, this.sx * 0.42));
        this.groupAdd(x.moduleId, prop);
        continue;
      }
      const g = await this.loadModel(x.model);
      if (isJapanProp(x.model)) this.normalizeJapanProp(g, x.model);
      g.position.set(px, 0, pz);
      g.rotation.y = x.rotY;
      this.fitCyber(g, x.model);
      this.fitCemetery(g, x.model);
      fitDesertBuilding(g, x.model);
      fitLavaBuilding(g, x.model, this.tileTop);
      fitSnowBuilding(g, x.model, this.tileTop);
      fitPirateBuilding(g, x.model, this.tileTop);
      // Space kit: its models are not the hexagon pack's size and may be off-centre
      if (isSpaceProp(x.model)) {
        fitSpaceAnnex(g, (SPACE_SCALE[x.model] ?? 0.2) * SPACE_ANNEX_BOOST);
      }
      g.position.y += this.groundY(g.position.x, g.position.z);
      shadowed(g);
      this.scene.add(g);
      if (snow) snowStructures.push(g);
      g.traverse(o => {
        if (o.name.toLowerCase().includes('fan')) this.spinners.push(o);
      });
      this.colliders.push(
        layout.terrain ? buildingCollider(g, this.sx * 0.42) : { x: px, z: pz, r: this.sx * 0.42 },
      );
      this.groupAdd(x.moduleId, g);

      // Over the roof of the building, whatever its height or what hangs at its side, like the
      // towers' icons: it bobs and turns without sinking into the roof or hanging beside it. Never
      // lower than the old fixed height above the ground.
      const roof = iconAnchorOf(g);
      const iconY = Math.max(this.groundY(px, pz) + 1.6, roof.y + CONTENT_ICON_CLEARANCE);
      // Floats above the building and turns like the towers' icons: a real 3D toy per kind of
      // content, not a flat emoji. The kind is the node's own until Courses says what it holds.
      const iconHolder = new THREE.Group();
      iconHolder.position.set(roof.x, iconY, roof.z);
      iconHolder.scale.setScalar(CONTENT_ICON_SCALE);
      const iconKind = this.contentKinds.get(x.attachmentId) ?? defaultContentKindOf(x.type);
      iconHolder.add(buildContentIconObject(iconKind));
      this.scene.add(iconHolder);
      this.groupAdd(x.moduleId, iconHolder);
      this.iconFloaters.push({ obj: iconHolder, baseY: iconY, phase: Math.random() * 6 });
      this.contentIcons.set(x.attachmentId, { holder: iconHolder, kind: iconKind });
      // The interaction arrow reads where the icon is from here (see interactionSymbols).
      this.interactionSymbols.set(g, [iconHolder]);
      // A read content node gets the same mark as a passed tower, smaller (see setNodeStates)
      const annexBox = new THREE.Box3().setFromObject(g);
      const annexSize = annexBox.getSize(new THREE.Vector3());
      this.nodeSpots.set(x.attachmentId, {
        x: px,
        z: pz,
        rotY: g.rotation.y,
        half: Math.max(annexSize.x, annexSize.z) / 2,
        signY: Math.max(annexBox.max.y + 1.5, iconY + 1),
        unit: MARK_UNIT * this.sx,
        content: true,
        model: g,
      });
      this.barrierTargets.set(`attachment:${x.attachmentId}`, {
        id: `attachment:${x.attachmentId}`,
        nodeId: fogNodeOf(x, x.moduleId),
        model: g,
        adornments: [iconHolder],
      });
    }

    /** Flames of the cemetery's lampposts and lanterns (world position), for `startGraveLights`. */
    const flames: THREE.Vector3[] = [];
    /** Japan plum trees (world position), to drop cherry petals around them. */
    const japanTrees: { x: number; z: number }[] = [];
    const loadCarModel = this.createSafeLoader();
    const cityDecor: THREE.Group[] = [];
    for (const d of layout.decor) {
      const [x, z] = this.ax(d.q, d.r, d.ox, d.oz);
      const g =
        d.model === ZOMBIE_WRECK || d.model === ZOMBIE_WRECK_FIRE
          ? await this.buildBrokenCar(
              loadCarModel,
              seededRand(this.decorSeed(d)),
              d.model === ZOMBIE_WRECK_FIRE,
              false,
            )
          : d.model.startsWith('proc:')
            ? buildProcedural(d.model, seededRand(this.decorSeed(d)))
            : await this.loadModel(d.model);
      g.position.set(x, 0, z);
      g.rotation.y = d.rotY;
      if (d.s) g.scale.setScalar(d.s);
      if (d.y) g.position.y += d.y;
      this.fitCyber(g, d.model);
      if (d.model === TUMBLEWEED) g.scale.multiplyScalar(TUMBLEWEED_SCALE);
      else if (isCactus(d.model)) {
        g.scale.multiplyScalar(CACTUS_SCALE[d.model] ?? 0.06);
        g.position.y += (CACTUS_LIFT[d.model] ?? 0) * g.scale.x;
      } else if (isSnowProp(d.model)) {
        g.scale.multiplyScalar(SNOW_SCALE[d.model] ?? 1);
        g.position.y += (SNOW_LIFT[d.model] ?? 0) * g.scale.x;
      } else if (isSpaceProp(d.model)) {
        this.normalizeSpaceProp(g, d.model);
      } else if (isCemeteryProp(d.model)) {
        g.scale.multiplyScalar(CEMETERY_SCALE[d.model] ?? CEMETERY_DEFAULT_SCALE);
        g.position.y += (CEMETERY_LIFT[d.model] ?? 0) * g.scale.x;
        const flame = CEMETERY_FLAME_HEIGHT[d.model];
        if (flame !== undefined)
          flames.push(new THREE.Vector3(x, this.groundY(x, z) + flame * g.scale.x, z));
      } else if (isJapanProp(d.model)) {
        this.normalizeJapanProp(g, d.model);
        if (d.model === JAPAN_KIT.tree) japanTrees.push({ x, z });
      } else if (isPirateProp(d.model)) {
        g.scale.multiplyScalar(PIRATE_SCALE[d.model] ?? PIRATE_DEFAULT_SCALE);
        g.position.y += PIRATE_SINK[d.model] ?? 0;
      } else if (snow && d.model.includes('rock_single_')) {
        this.snowcap(g);
      } else if (lava && d.model.includes('rock_single_')) {
        this.snowcap(g, 0x4a4440);
      }
      g.position.y += this.groundY(g.position.x, g.position.z);
      shadowed(g);
      this.scene.add(g);
      if (layout.terrain && isBuildingModel(d.model))
        this.colliders.push(buildingCollider(g, this.sx * 0.42));
      if (isZombieCharacter(d.model)) await this.rootZombie(g, d.model, d.rotY, d.wander);
      else if (d.model === ZOMBIE_CAMPFIRE || d.model === ZOMBIE_WRECK_FIRE)
        this.registerCampfire(g);
      if (snow) snowStructures.push(g);
      if (
        layout.city &&
        !d.model.startsWith('proc:') &&
        !isZombieCharacter(d.model) &&
        d.model !== ZOMBIE_CAMPFIRE &&
        d.model !== ZOMBIE_WRECK_FIRE
      )
        cityDecor.push(g);
    }
    if (layout.city) {
      this.cityDecor = batchCityDecor(cityDecor);
      this.scene.add(this.cityDecor);
    }

    // Portals to the unit's zones (HU-58), open until the page passes the student's progress
    this.placePortals(layout);

    if (this.biome === 'meadow') {
      this.stopMeadowClouds();
      const cloudGroup = new THREE.Group();
      for (const c of layout.clouds) {
        const m = await this.assets.load(c.model);
        m.position.set(c.x, c.y + 5.5, c.z);
        m.scale.setScalar(1.35);
        m.traverse(node => {
          if ((node as THREE.Mesh).isMesh) {
            const mesh = node as THREE.Mesh;
            const mat = (mesh.material as THREE.MeshStandardMaterial).clone();
            mat.color.setHex(0xffffff);
            mat.emissive.setHex(0xdbeafe);
            mat.emissiveIntensity = 0.35;
            mat.roughness = 0.9;
            mat.userData['ownedByWorld'] = true;
            mesh.material = mat;
            mesh.castShadow = true;
            mesh.receiveShadow = false;
          }
        });
        cloudGroup.add(m);
        this.clouds.push(m);
      }
      cloudGroup.visible = this.effectsOn && this.currentTheme === 'tabletop';
      this.meadowCloudsGroup = cloudGroup;
      this.scene.add(cloudGroup);
    }

    // Talking characters: the librarian (every biome) and, on the moon, a keeper per challenge,
    // patrolling next to its stretch and fogged with it
    for (const spot of layout.npcs) {
      const { kind, tint, size } = spot.character;
      // The librarian is Archibaldo, the guide of every course and every biome: the same mage, with
      // the accessory of the biome. The keepers of the moon are kit characters
      const isGuide = spot.role === 'librarian';
      const [model, clips] =
        isGuide || spot.model === ADVENTURER_NPC_MODEL
          ? await this.buildLibrarian()
          : await Promise.all([this.assets.load(spot.model), this.assets.loadClips(spot.model)]);
      // The guide is already sized like the student: the kit models' own scale and colors do
      // not apply to it
      const baseScale = isGuide ? undefined : this.npcBaseScale(kind, spot.model);
      if (baseScale !== undefined) model.scale.setScalar(baseScale * (size ?? 1));
      if (tint !== undefined && !isGuide) this.tintNpc(model, tint);
      if (spot.model === JAPAN_KIT.panda && !isGuide) colorizePanda(model);
      shadowed(model);
      const [ax, az] = this.ax(spot.q, spot.r);
      const [bx, bz] = this.ax(spot.patrolTo.q, spot.patrolTo.r);
      const ctl = new NpcController(model, clips, [
        new THREE.Vector3(ax, this.groundY(ax, az), az),
        new THREE.Vector3(bx, this.groundY(bx, bz), bz),
      ]);
      // Head height for the guide arrow. updateMatrixWorld(true) is REQUIRED, do not remove it: a
      // freshly cloned space kit rig has stale bone matrices and measures ~10 units tall instead
      // of ~1.4 (its armature carries a huge internal scale). `precise` measures the skinned
      // vertices with their bones, so the height also holds for a rig already posed (the rough
      // box gave -121 there).
      model.updateMatrixWorld(true);
      const top = new THREE.Box3().setFromObject(model, true).max.y;
      this.npcs.push({ ctl, spot, top });
      this.groupAdd(this.groupKey(spot.moduleId), model);
      this.scene.add(model);
      if (
        spot.role === 'keeper' &&
        layout.modules.some(m => m.moduleId === spot.moduleId && this.isNpcChallenge(m))
      ) {
        this.barrierTargets.set(`module:${spot.moduleId}`, {
          id: `module:${spot.moduleId}`,
          nodeId: spot.moduleId,
          model,
        });
      }
    }

    // Tumbleweeds with wind (desert only, ambience: no collision, no seed)
    // They enter from behind the left edge; 4 staggered units.
    if (this.biome === 'desert') {
      this.computeTumbleweedBounds();
      for (let i = 0; i < this.twCount; i++) {
        const g = await this.assets.load(TUMBLEWEED);
        g.scale.setScalar(TUMBLEWEED_SCALE);
        g.userData['lane'] = i;
        g.userData['speed'] = 0.85 + (i % 3) * 0.15;
        this.placeTumbleweed(g, true);
        g.userData['ph'] = i * 2.1;
        this.scene.add(g);
        this.tumbleweeds.push(g);
      }
    }

    // Snowfall (snow only): 1 draw call following the character
    if (this.biome === 'snow') {
      this.startSnowfall((layout.boundR ?? 14) * this.sx);
    }
    // Cherry blossoms (japan only): petals falling around the plum trees
    if (this.biome === 'japan' && japanTrees.length) {
      this.startPetals(japanTrees);
    }

    // Cemetery: ground mist + will-o'-the-wisps over the island, and flickering lamp lights
    if (cemetery) {
      // applyTheme runs before props finish loading. Only permit lazy construction after flame anchors exist.
      this.cemeteryFlames = flames;
      this.cemeterySceneReady = true;
      this.applyCemeteryEffectsState(this.effectsOn);
    }

    // Volcanoes (lava only): glowing crater + smoke column + embers + eruptions
    if (lava) {
      const smokeTex = this.textures.fogTexture();
      this.initVolcanoSystem(volcanoTops, smokeTex);
      this.startEmbers((layout.boundR ?? 14) * this.sx);
      this.initLavaScenery();
    }

    // Space: twinkling starfield + planets slowly spinning around the board
    if (space) {
      // Centered on the island itself: boundR is measured from the spawn, not from the island center
      const pts = layout.tiles.map(t => this.ax(t.q, t.r));
      const cx = pts.reduce((n, [x]) => n + x, 0) / pts.length;
      const cz = pts.reduce((n, [, z]) => n + z, 0) / pts.length;
      const radius = Math.max(...pts.map(([x, z]) => Math.hypot(x - cx, z - cz)));
      this.startStarfield(cx, cz, radius);
      this.startSpaceSky();
      await this.addPlanets(cx, cz, radius);
      this.applySpaceEffectsState(this.effectsOn);
    }

    // Japan: layered coastal landscape and water-only sailing routes.
    if (this.biome === 'japan') {
      const pts = layout.tiles.map(t => this.ax(t.q, t.r));
      const cx = pts.reduce((n, [x]) => n + x, 0) / pts.length;
      const cz = pts.reduce((n, [, z]) => n + z, 0) / pts.length;
      const radius = Math.max(...pts.map(([x, z]) => Math.hypot(x - cx, z - cz)));
      this.islandCenterX = cx;
      this.islandCenterZ = cz;
      await this.addDistantCities(
        cx,
        cz,
        radius,
        pts.map(([x, z], i) => ({ x, z, q: layout.tiles[i].q, r: layout.tiles[i].r })),
        // Detached decorative islets are land too; omitting them lets ships cross their hexes.
        [...layout.tiles, ...layout.roads, ...layout.islets].map(tile => {
          const [x, z] = this.ax(tile.q, tile.r);
          return { x, z, radius: this.sx * 0.8 };
        }),
      );
      this.applyJapanEffectsState(this.effectsOn);
    }

    // Meadow fauna: little fish jumping in the water and a flock of birds
    if (this.biome === 'meadow') {
      this.initMeadowWildlife(layout);
    }

    // Pirate seas: a small ship looping the open coastal water
    if (this.biome === 'pirate') {
      await this.initPirateSeas(layout);
    }

    if (this.biome === 'desert') {
      const { cx, cz, radius } = this.islandBounds();
      this.islandCenterX = cx;
      this.islandCenterZ = cz;
      this.initDesertAmbience(cx, cz, radius);
    }

    this.refreshVisibility();
    this.walk = new Set([...layout.tiles, ...layout.roads].map(t => `${t.q},${t.r}`));
    this.roadKeys = new Set(layout.roads.map(t => `${t.q},${t.r}`));

    await this.charController.loadAnimations();
    await this.charController.setAvatar(avatar, this.scene);

    // Reserve skating space only after the structures have their actual world-space bounds.
    if (this.biome === 'snow') this.initSnowScenery(snowStructures);

    // Safe spawn outside colliders
    const free = (wx: number, wz: number): boolean =>
      this.colliders.every(c => Math.hypot(wx - c.x, wz - c.z) > c.r + this.sx * 0.6);
    let [sx0, sz0] = this.ax(layout.spawn.q, layout.spawn.r);
    outer: for (let ring = 0; ring < 4; ring++) {
      for (let dq = -ring; dq <= ring; dq++) {
        for (let dr = -ring; dr <= ring; dr++) {
          const [wx, wz] = this.ax(layout.spawn.q + dq, layout.spawn.r + dr);
          if (free(wx, wz)) {
            sx0 = wx;
            sz0 = wz;
            break outer;
          }
        }
      }
    }
    this.charController.char?.position.set(sx0, this.groundY(sx0, sz0), sz0);
    this.placeBoundarySigns();
    this.initGuideIndicator();
    // Eyes for first person: 90% of the character's normalized height.
    if (this.camController) this.camController.eyeHeight = this.sx * 0.5625 * 0.9;

    // Run the render loop outside NgZone for maximum efficiency
    this.ngZone.runOutsideAngular(() => {
      this.startLoop();
    });
  }

  applyTheme(theme: EnvironmentTheme): void {
    this.currentTheme = theme;
    this.loadBackground(theme);
    const islandRadius = (this.layout?.boundR ?? 14) * this.sx;
    this.islandRadius = islandRadius;

    // 1. Remove and dispose of the previous environment
    if (this.environmentGroup) {
      this.scene.remove(this.environmentGroup);
      this.environmentGroup.traverse(obj => {
        if ((obj as THREE.Mesh).isMesh) {
          const m = obj as THREE.Mesh;
          m.geometry?.dispose();
          if (Array.isArray(m.material)) m.material.forEach(mat => mat.dispose());
          else m.material?.dispose();
        }
      });
      this.environmentGroup = null;
    }
    this.stopOcean();
    this.resetMeadowScenery();
    if (this.biome !== 'meadow') {
      this.stopMeadowClouds();
    }
    this.stopJapanClouds();

    // 2. Instantiate a new environment according to the theme
    if (theme === 'arcade') {
      if (this.meadowCloudsGroup) this.meadowCloudsGroup.visible = false;
      this.environmentGroup = ArcadeBuilder.buildArcadeEnvironment(islandRadius);
      this.scene.add(this.environmentGroup);

      this.setupMaritimeEnvironment(islandRadius);

      this.applyRoomLighting('arcade');
    } else if (this.biome === 'meadow') {
      this.environmentGroup = TabletopBuilder.buildTabletopEnvironment(islandRadius);
      this.scene.add(this.environmentGroup);

      const { cx, cz, span } = this.environmentFootprint(true).surface(
        Math.max(330, (this.camController?.camera.far ?? 300) + 30),
      );
      const ocean = buildOcean(
        span,
        MEADOW_LAKE_PALETTE,
        buildOceanShore(this.layout, this.sx, this.sz),
      );
      this.ocean = ocean;
      ocean.mesh.position.set(cx, OCEAN_Y, cz);
      this.scene.add(ocean.mesh);
      this.syncOceanWaterTiles();

      const generation = ++this.meadowGeneration;
      this.buildMeadowSurroundings(cx, cz, islandRadius)
        .then(g => {
          if (
            this.isDestroyed ||
            this.meadowGeneration !== generation ||
            this.biome !== 'meadow' ||
            this.currentTheme !== 'tabletop'
          ) {
            this.disposeGroup(g);
            return;
          }
          this.meadowSceneryGroup = g;
          this.scene.add(g);
          g.visible = this.effectsOn;
        })
        .catch((err: unknown) => {
          if (isAssetLoadCancelled(err)) return;
          this.logger.error('Failed to build meadow surroundings', err);
        });

      this.applyMeadowEffectsState(this.effectsOn);
    } else {
      this.environmentGroup = TabletopBuilder.buildTabletopEnvironment(islandRadius);
      this.scene.add(this.environmentGroup);

      if (this.biome === 'japan' || this.biome === 'pirate') {
        this.setupMaritimeEnvironment(islandRadius);
      } else {
        this.applyTabletopLighting();
      }
    }
    this.applyBiome();
    this.syncOceanWaterTiles();
  }

  /** Shared builder for ocean water and clouds in Japan and Pirate archipelagos. */
  private setupMaritimeEnvironment(islandRadius: number): void {
    if (this.biome !== 'japan' && this.biome !== 'pirate') return;
    const footprint = this.environmentFootprint(true);
    const { cx, cz, span } = footprint.surface(
      Math.max(330, (this.camController?.camera.far ?? 300) + 30),
    );
    const ocean = buildOcean(
      span,
      this.biome === 'japan' ? JAPAN_ATMOSPHERE.sea : undefined,
      buildOceanShore(this.layout, this.sx, this.sz),
    );
    ocean.mesh.position.set(cx, OCEAN_Y, cz);
    if (this.biome === 'japan') {
      const geometry = ocean.mesh.geometry;
      const positions = geometry.getAttribute('position');
      const colors = geometry.getAttribute('color');
      const near = new THREE.Color(JAPAN_ATMOSPHERE.sea.shore);
      const far = new THREE.Color(JAPAN_ATMOSPHERE.sea.deep);
      const color = new THREE.Color();
      for (let i = 0; i < positions.count; i++) {
        const distance = Math.hypot(
          positions.getX(i) + cx - this.islandCenterX,
          positions.getZ(i) + cz - this.islandCenterZ,
        );
        color.copy(near).lerp(far, THREE.MathUtils.smoothstep(distance, 8, 150));
        colors.setXYZ(i, color.r, color.g, color.b);
      }
      colors.needsUpdate = true;
      const material = ocean.mesh.material as THREE.MeshStandardMaterial;
      material.roughness = 0.36;
      material.metalness = 0.12;
    }
    this.ocean = ocean;
    this.scene.add(ocean.mesh);
    this.syncOceanWaterTiles();
    if (this.biome === 'japan') {
      this.buildJapanClouds(islandRadius);
    }
  }

  /** Loads only the active room image, and none for biomes that draw their own sky. */
  private loadBackground(theme: EnvironmentTheme): void {
    const url = worldBackgroundAsset(this.biome, theme);
    if (!url || this.requestedBackgrounds.has(url)) return;
    this.requestedBackgrounds.add(url);

    new THREE.TextureLoader().load(
      url,
      texture => {
        texture.mapping = THREE.EquirectangularReflectionMapping;
        texture.colorSpace = THREE.SRGBColorSpace;
        texture.generateMipmaps = false;
        texture.minFilter = THREE.LinearFilter;
        texture.magFilter = THREE.LinearFilter;
        if (theme === 'arcade') this.arcadeBg = texture;
        else this.tabletopBg = texture;
        if (worldBackgroundAsset(this.biome, this.currentTheme) === url) {
          if (this.hasActiveImmersiveSky()) {
            return;
          }
          this.scene.background = texture;
        }
      },
      undefined,
      () => this.requestedBackgrounds.delete(url),
    );
  }

  /** Toggles first/third person / free camera (hides the body in first). */
  toggleView(): View {
    const next = this.camController?.toggleView() ?? 'free';
    return this.setView(next);
  }

  /** Sets a specific camera view: first, third, or free (hides the body in first). */
  setView(view: View): View {
    const active = this.camController?.setView(view) ?? 'free';
    this.charController?.setViewFirst(active === 'first');
    return active;
  }

  /** Current character position, orientation, and camera yaw. */
  characterPose(): { x: number; z: number; rotY: number; camYaw: number } | null {
    const char = this.charController?.char;
    if (!char) return null;
    return {
      x: char.position.x,
      z: char.position.z,
      rotY: char.rotation.y,
      camYaw: this.camController?.yaw ?? 0,
    };
  }

  /**
   * Places the character at a specific position if the tile is walkable, and immediately
   * aligns the camera without swoop/interpolation from spawn.
   */
  placeCharacter(x: number, z: number, rotY: number, camYaw?: number): boolean {
    const ctl = this.charController;
    const char = ctl?.char;
    if (!ctl || !char) return false;
    if (!this.walk.has(ctl.hexAt(x, z))) return false;

    ctl.clearTarget();
    char.position.set(x, this.groundY(x, z), z);
    char.rotation.y = rotY;

    if (this.guideIndicator?.group.visible) {
      this.guideIndicator.group.position.set(x, this.groundY(x, z) + 0.05, z);
    }

    if (this.camController) {
      if (typeof camYaw === 'number') {
        this.camController.yaw = camYaw;
      }
      this.camController.snapTo(char);
    }
    return true;
  }

  /**
   * Locate any map node, including locked ones, without changing access or progress. A walk that
   * was asked for meanwhile (see {@link goToNode}) starts when the camera is back on the character.
   */
  focusNode(nodeId: string): boolean {
    const point = this.nodeRingPoint(nodeId);
    if (!point || this.isDestroyed || !this.camController) return false;
    this.pendingWalk = null;
    this.camController.focusOn(point, { duration: this.reducedMotion ? 0 : 0.45, hold: 2 });
    return true;
  }

  /**
   * While the camera shows something (and while it comes back) the character is held and its route
   * is cleared on every frame, so a walk has to start once the camera is back on the character.
   */
  private startPendingWalk(): void {
    if (this.pendingWalk && this.camController?.mode === 'follow') this.runPendingWalk();
  }

  private runPendingWalk(): void {
    const pending = this.pendingWalk;
    this.pendingWalk = null;
    if (pending && performance.now() < pending.until) pending.walk();
  }

  /**
   * Marks the node picked from the list or by a link, independent of the temporary unlock ring and
   * hover guide. The ring goes away by itself after {@link SELECTION_RING_SECONDS}; picking the same
   * node again brings it back.
   */
  setSelectedNode(nodeId: string | null): void {
    if (nodeId === this.selectedNodeId && this.selectionRing) return;
    this.clearSelectionRing();
    this.selectedNodeId = nodeId;
    const point = nodeId ? this.nodeRingPoint(nodeId) : null;
    if (!point || this.isDestroyed) return;
    // Outside the unlock pulse, so both states remain visible without coplanar overlap.
    this.selectionRing = createSelectionRing(point, 1.8);
    this.scene.add(this.selectionRing.mesh);
    this.selectionRingTimer = setTimeout(
      () => this.clearSelectionRing(),
      SELECTION_RING_SECONDS * 1000,
    );
  }

  private clearSelectionRing(): void {
    if (this.selectionRingTimer) clearTimeout(this.selectionRingTimer);
    this.selectionRingTimer = null;
    if (this.selectionRing) disposeUnlockRing(this.selectionRing);
    this.selectionRing = null;
  }

  /**
   * Walks the character to any node of the unit's list (HU-05, T-05.4), along the road: a content
   * node to its chest (or, on the moon, to the character holding it); a challenge to its tower (or,
   * on the moon, to the character that is the theoretical challenge). A character it goes to waves
   * under the arrow. On arrival the proximity check opens the same panel as walking there by hand.
   * A node under the fog is walked to as well, to show where it is, and the result says it is
   * locked so the page can tell why. It says there is no place for a node the map does not have
   * (e.g. a milestone). If the camera is showing a node, the character sets off when it is done.
   */
  goToNode(nodeId: string): NodeTrip {
    if (!this.layout || !this.charController?.char) return 'notReady';
    const spot = this.nodeSpot(nodeId);
    if (!spot) return 'nowhere';
    const open = Boolean(this.callbacks?.isOpenNode(spot.fogNode));
    // A node under the fog is walked to as well, to show where it is: its road stays open and only
    // the node itself is sealed. The camera shows the node first and the character sets off after.
    const walk = (): void => {
      this.walkTo(spot.x, spot.z);
      if (open && spot.npcModuleId) this.highlightNpc(spot.npcModuleId);
    };
    if (this.camController && this.camController.mode !== 'follow') {
      this.pendingWalk = { walk, until: performance.now() + 8000 };
    } else {
      walk();
    }
    return open ? 'walking' : 'fogged';
  }

  /**
   * Unlock animation of a node of the open unit (HU-14 / the node list): a camera trip to its
   * chest or tower, then a magenta ring pulsing for a couple of seconds while the page shows the
   * sign. It only plays for a node that has a place in this world; the page decides when, from the
   * progress diff and the screen context.
   *
   * `prefers-reduced-motion` keeps the ring and the sign and skips the camera trip, and a camera
   * already framing something else (a reading, a dialogue) is never stolen: the node still lights
   * up where it is. The caller is told when to show the sign (`onArrive`) and when to take it down
   * (`onDone`), and `cancelUnlockCelebration` stops both halves.
   */
  celebrateUnlockNode(
    nodeId: string,
    callbacks: { onArrive: () => void; onDone: () => void },
  ): boolean {
    const point = this.nodeRingPoint(nodeId);
    if (!point) return false;
    this.cancelUnlockCelebration();
    const ring = createUnlockRing(point, UNLOCK_NODE_RING_RADIUS);
    this.unlockCelebration = {
      point,
      // Put the marker on the destination before the camera starts moving so the student can
      // follow where it is headed. Its pulse timer starts only after the camera arrives.
      ring,
      arrived: false,
      onArrive: callbacks.onArrive,
      onDone: callbacks.onDone,
    };
    this.scene.add(ring.mesh);
    // The navigation guide is deliberately drawn at the character's feet, so it would otherwise
    // look like the unlock pulse is still attached to the character during the camera trip.
    if (this.guideIndicator) this.guideIndicator.group.visible = false;
    const cam = this.camController;
    // Progress can arrive during the short return after a reading closes. That return is no longer
    // an active reading/dialogue, so the unlock trip may smoothly take over and reveal its node.
    if (this.reducedMotion || (cam?.mode !== 'follow' && cam?.mode !== 'returning')) {
      this.arriveUnlockCelebration();
      return true;
    }
    cam.focusOn(point, {
      duration: UNLOCK_TRAVEL_SECONDS,
      hold: UNLOCK_PULSE_SECONDS,
      onArrive: () => this.arriveUnlockCelebration(),
      onDone: () => this.finishUnlockCelebration(),
    });
    return true;
  }

  /**
   * Screen point (canvas pixels) to anchor the unlock sign over its node; null when no celebration
   * is on screen or the node is outside the camera.
   */
  unlockBannerAnchor(): { x: number; y: number } | null {
    const state = this.unlockCelebration;
    const camera = this.camController?.camera;
    const canvas = this.renderer?.domElement;
    if (!state || !camera || !canvas) return null;
    const above = state.point.clone();
    above.y += 2.2;
    return projectToCanvas(camera, above, canvas.clientWidth, canvas.clientHeight);
  }

  /** Stops the unlock animation (Escape, another unit, another screen) and takes the sign down. */
  cancelUnlockCelebration(): void {
    this.finishUnlockCelebration();
  }

  /** Where the unlock ring sits: the chest, the tower or the character that holds the node. */
  private nodeRingPoint(nodeId: string): THREE.Vector3 | null {
    const layout = this.layout;
    if (!layout) return null;
    const chest = layout.attachments.find(x => x.attachmentId === nodeId);
    if (chest) {
      const [x, z] = this.ax(chest.q, chest.r, chest.ox, chest.oz);
      return new THREE.Vector3(x, this.groundY(x, z), z);
    }
    const module = layout.modules.find(x => x.moduleId === nodeId);
    if (!module || nodeId.startsWith('__')) return null;
    if (this.isNpcChallenge(module)) {
      const keeper = this.npcs.find(n => n.spot.role === 'keeper' && n.spot.moduleId === nodeId);
      if (!keeper) return null;
      return new THREE.Vector3(keeper.ctl.root.position.x, 0, keeper.ctl.root.position.z);
    }
    const [x, z] = this.ax(module.q, module.r, module.ox, module.oz);
    return new THREE.Vector3(x, this.groundY(x, z), z);
  }

  /** The camera got there (or there was no trip): the ring starts and the page shows the sign. */
  private arriveUnlockCelebration(): void {
    const state = this.unlockCelebration;
    if (!state || state.arrived) return;
    state.arrived = true;
    const arrive = state.onArrive;
    state.onArrive = (): void => undefined;
    arrive();
  }

  /** Ends the celebration once: ring out, camera back and the page told to take the sign down. */
  private finishUnlockCelebration(): void {
    const state = this.unlockCelebration;
    if (!state) return;
    this.unlockCelebration = null;
    if (state.ring) disposeUnlockRing(state.ring);
    this.camController?.cancelFocus();
    // Restore the live guide target; its position and pulse are updated by the normal render loop.
    if (this.guideIndicator && this.guideTarget) this.guideIndicator.group.visible = true;
    const done = state.onDone;
    state.onArrive = (): void => undefined;
    state.onDone = (): void => undefined;
    done();
  }

  /** Pulse of the ring; when its time is over, the celebration ends. */
  private updateUnlockCelebration(dt: number): void {
    const state = this.unlockCelebration;
    if (!state?.ring) return;
    if (advanceUnlockRing(state.ring, dt)) this.finishUnlockCelebration();
  }

  /** Where the character stands to reach a node, the node whose fog gates it and who to wave. */
  private nodeSpot(
    nodeId: string,
  ): { fogNode: string; x: number; z: number; npcModuleId?: string } | null {
    const chest = this.layout?.attachments.find(x => x.attachmentId === nodeId);
    if (chest) {
      const fogNode = fogNodeOf(chest, chest.moduleId);
      // Space: no chests; the student goes to the character holding the annex
      if (this.layout?.annexesByNpc) {
        const holder = this.holderOf(chest.moduleId);
        if (!holder) return null;
        const n = holder.ctl.root.position;
        const npcModuleId = holder.spot.moduleId;
        return { fogNode, ...this.standBy(n.x, n.z, NPC_STAND_RING), npcModuleId };
      }
      const [px, pz] = this.ax(chest.q, chest.r, chest.ox, chest.oz);
      return { fogNode, ...this.standBy(px, pz, this.outsideCollider()) };
    }
    const m = this.layout?.modules.find(x => x.moduleId === nodeId);
    if (!m || nodeId.startsWith('__')) return null;
    if (this.isNpcChallenge(m)) {
      const keeper = this.npcs.find(n => n.spot.role === 'keeper' && n.spot.moduleId === nodeId);
      if (!keeper) return null;
      const n = keeper.ctl.root.position;
      return {
        fogNode: nodeId,
        ...this.standBy(n.x, n.z, NPC_STAND_RING),
        npcModuleId: nodeId,
      };
    }
    const [x, z] = this.ax(m.q, m.r, m.ox, m.oz);
    return { fogNode: nodeId, ...this.standBy(x, z, this.outsideCollider()) };
  }

  /** The character's own radius in the collision check (CharacterController pushes out to r + this). */
  private charPad(): number {
    return this.sx * 0.25;
  }

  /**
   * Distance from a tower or chest center that the collision lets the character reach (collider
   * `sx * 0.42` + its own radius + a margin): still inside the radius that opens their panel
   * (2.2 for towers, `sx * 1.02` for chests).
   */
  private outsideCollider(): number {
    return this.sx * 0.42 + this.charPad() + 0.15;
  }

  /**
   * A point at `ring` from a target where the character can actually stand: on a walkable hex and
   * outside every collider. Without one (should not happen) it falls back to the target itself,
   * which `walkTo` never teleports onto when it is not walkable.
   */
  private standBy(x: number, z: number, ring: number): GroundPoint {
    const ctl = this.charController;
    const char = ctl?.char;
    if (!ctl || !char) return { x, z };
    const from = { x: char.position.x, z: char.position.z };
    for (let extra = 0; extra <= this.sx * 2; extra += this.sx * 0.25) {
      const spot = standSpot({ x, z }, ring + extra, from, p => {
        const tile = ctl.hexAt(p.x, p.z);
        if (!this.walk.has(tile)) return false;
        if (this.layout?.terrain) {
          // Routing crosses hex centers. A free point on the edge of an occupied hex
          // is not a reachable destination beside a large castle.
          const [q, r] = tile.split(',').map(Number);
          const [cx, cz] = this.ax(q, r);
          if (insideAny({ x: cx, z: cz }, this.colliders, this.charPad())) return false;
        }
        return !insideAny(p, this.colliders, this.charPad());
      });
      if (spot) return spot;
    }
    return { x, z };
  }

  /** Reach a large building from its wall, without having to enter its footprint. */
  private interactionDistance(from: GroundPoint, x: number, z: number): number {
    const centerDistance = Math.hypot(from.x - x, from.z - z);
    if (!this.layout?.terrain) return centerDistance;
    const obstacle = this.colliders.find(c => c.bounds && Math.hypot(c.x - x, c.z - z) < 0.01);
    return obstacle
      ? Math.min(centerDistance, obstacleDistance(from, obstacle) + this.sx * 0.42)
      : centerDistance;
  }

  /**
   * Walks to a point following the hexes of the road (it prefers road tiles), instead of a straight
   * line that would get stuck on the void or a building. With no walkable way there it places the
   * character on the spot, but only if that spot is walkable: otherwise every step would be
   * reverted and the character would stay stuck there.
   */
  private walkTo(x: number, z: number): void {
    const ctl = this.charController,
      char = ctl?.char;
    if (!ctl || !char) return;
    const route = this.movementPath(x, z);
    if (route) ctl.setRoute(route);
    else {
      ctl.clearTarget();
      if (!this.layout?.city && this.walk.has(ctl.hexAt(x, z)))
        char.position.set(x, this.groundY(x, z), z);
    }
  }

  private movementPath(x: number, z: number): GroundPoint[] | null {
    const ctl = this.charController;
    const char = ctl?.char;
    if (!ctl || !char) return null;
    const tileAt = (px: number, pz: number): TileRef => {
      const [q, r] = ctl.hexAt(px, pz).split(',').map(Number);
      return { q, r };
    };
    const path = hexPath(tileAt(char.position.x, char.position.z), tileAt(x, z), {
      walkable: this.walk,
      road: this.roadKeys,
      blocked: tile => {
        if (!this.layout?.terrain) return false;
        const [x, z] = this.ax(tile.q, tile.r);
        return insideAny({ x, z }, this.colliders, this.charPad());
      },
      canStep: (a, b) => {
        if (this.layout?.terrain) {
          if (!hexTerrainCanStep(this.layout.terrain, a, b)) return false;
          const [ax, az] = this.ax(a.q, a.r),
            [bx, bz] = this.ax(b.q, b.r);
          for (let i = 1; i <= 3; i++)
            if (
              insideAny(
                { x: ax + ((bx - ax) * i) / 4, z: az + ((bz - az) * i) / 4 },
                this.colliders,
                this.charPad(),
              )
            )
              return false;
          return true;
        }
        return !this.layout?.city || cityCanStep(a, b);
      },
    });
    if (!path) return null;
    // Through the center of every hex on the way, and the exact spot at the end. A center inside a
    // collider (a tower set off its hex center) is skipped: the character could never reach it.
    const waypoints = path
      .slice(0, -1)
      .map((t): GroundPoint => {
        const [px, pz] = this.ax(t.q, t.r);
        return { x: px, z: pz };
      })
      .filter(p => !insideAny(p, this.colliders, this.charPad()));
    return [...waypoints, { x, z }];
  }

  /** Read-only radar state: no second 3D render, backend request or route search.
   * This is sampled up to 30 times per second. Keep nodeSpot()/movementPath() out of it;
   * the route below comes from the controller's already-computed movement command.
   */
  minimapSnapshot(): WorldMinimapSnapshot | null {
    const layout = this.layout,
      ctl = this.charController,
      char = ctl?.char;
    if (!layout || !ctl || !char || this.isDestroyed) return null;
    const player = { x: char.position.x, z: char.position.z, heading: char.rotation.y };
    const points: MinimapPoint[] = [];
    const add = (
      id: string,
      kind: MinimapPoint['kind'],
      p: { q: number; r: number; ox?: number; oz?: number },
      title: string,
      locked = false,
      nodeId?: string,
    ): void => {
      const [x, z] = this.ax(p.q, p.r, p.ox, p.oz);
      points.push({
        id,
        kind,
        x,
        z,
        title: locked ? '' : title,
        locked,
        completed: nodeId ? this.nodeMarkStates.get(nodeId) === 'passed' : false,
      });
    };
    for (const m of layout.modules) {
      if (m.moduleId.startsWith('__market'))
        add(`market:${m.moduleId}`, 'market', m, 'worldMinimap.market');
      else if (!m.moduleId.startsWith('__'))
        add(
          `tower:${m.moduleId}`,
          m.challenge ? 'challenge' : 'content',
          m,
          m.title,
          !this.callbacks?.isOpenNode(m.moduleId),
          m.moduleId,
        );
    }
    for (const a of layout.attachments)
      add(
        `content:${a.attachmentId}`,
        'content',
        a,
        a.title,
        !this.callbacks?.isOpenNode(fogNodeOf(a, a.moduleId)),
        a.attachmentId,
      );
    for (const npc of this.npcs) {
      if (!npc.ctl.root.visible) continue;
      const p = npc.ctl.root.position;
      points.push({
        id: `npc:${npc.spot.moduleId}`,
        kind: 'npc',
        x: p.x,
        z: p.z,
        title: npc.spot.character.displayName ?? npc.spot.character.name,
        locked: false,
      });
    }
    add('castle', 'castle', layout.castle, 'worldMinimap.castle');
    for (const portal of layout.portals ?? [])
      add(
        `portal:${portal.zoneId}`,
        'portal',
        portal,
        portal.title,
        this.portals.get(portal.zoneId)?.state === 'locked',
      );
    if (this.rewardChest)
      points.push({
        id: 'reward',
        kind: 'reward',
        x: this.rewardChest.model.position.x,
        z: this.rewardChest.model.position.z,
        title: 'chestGame.title',
        locked: false,
      });
    const target = this.guideTarget;
    const targetId = target
      ? `${layout.attachments.some(a => a.attachmentId === target.nodeId) ? 'content' : 'tower'}:${target.nodeId}`
      : null;
    const active = ctl.remainingRoute();
    // Observe the route already owned by the character. A radar refresh must never run A*.
    const route: GroundPoint[] = active.length ? [player, ...active] : [];
    return { player, sx: this.sx, sz: this.sz, points, route, targetId };
  }

  /** Space: theoretical challenges are characters, not towers. */
  /**
   * Models the build picks itself rather than reading them from the layout: the ground tiles
   * (the probe tile is always grass), the planets of space and the tumbleweeds of the desert.
   */
  private engineModelUrls(layout: WorldLayout): string[] {
    // The zombie field lays grass where water would be, and a flat city lays no tiles at all.
    const water = this.biome !== 'zombie' && (!layout.city || !!layout.terrain);
    const urls = water ? [TILE_GRASS, TILE_WATER] : [TILE_GRASS];
    if (this.biome === 'space') urls.push(...SPACE_PLANETS.map(p => p.model));
    if (this.biome === 'desert') urls.push(TUMBLEWEED);
    return urls;
  }

  private isNpcChallenge(m: ModulePlaced): boolean {
    return !!this.layout?.annexesByNpc && m.challenge === 'theoretical';
  }

  /** Character who hands the annexes of a stretch: its keeper, or the librarian if it has none. */
  private holderOf(moduleId: string): (typeof this.npcs)[number] | undefined {
    return (
      this.npcs.find(n => n.spot.role === 'keeper' && n.spot.moduleId === moduleId) ??
      this.npcs.find(n => n.spot.role === 'librarian')
    );
  }

  /**
   * Points a character out from afar: an arrow bobs over its head for a few seconds and it waves.
   * `moduleId` is the challenge it guards (or `LIBRARY_ID`); false if there is no such character.
   */
  highlightNpc(moduleId: string): boolean {
    const npc = this.npcs.find(n => n.spot.moduleId === moduleId);
    if (!npc) return false;
    npc.ctl.react('wave');
    if (!this.npcArrow) {
      const mesh = new THREE.Mesh(
        new THREE.ConeGeometry(0.16, 0.36, 4),
        new THREE.MeshBasicMaterial({ color: 0xffd23f, depthTest: false }),
      );
      mesh.rotation.x = Math.PI; // tip down, at the character's head
      mesh.renderOrder = 999;
      this.scene.add(mesh);
      this.npcArrow = { mesh, npc: npc.ctl, top: npc.top, until: 0 };
    }
    this.npcArrow.npc = npc.ctl;
    this.npcArrow.top = npc.top;
    this.npcArrow.until = this.clock.elapsedTime + NPC_HIGHLIGHT_SECONDS;
    this.npcArrow.mesh.visible = true;
    return true;
  }

  /** Select the same nearby destination that the page offers in its interaction prompt. */
  setInteractionTarget(target: WorldInteractionTarget | null): void {
    this.interactionTarget = target;
    this.updateInteractionMarker(this.clock.elapsedTime);
  }

  private updateInteractionMarker(t: number): void {
    const target = this.interactionTarget;
    let object: THREE.Object3D | null = null;
    if (target) {
      switch (target.kind) {
        case 'npc':
          object = this.npcs.find(n => n.spot.moduleId === target.id)?.ctl.root ?? null;
          break;
        case 'tower':
        case 'attachment':
          object = this.nodeSpots.get(target.id)?.model ?? null;
          break;
        case 'market':
          object = this.interactionBuildings.get(target.id) ?? null;
          break;
        case 'castle':
          object = this.interactionBuildings.get('castle') ?? null;
          break;
        case 'boundary':
          object = this.boundarySigns.get(target.id as NodeBoundary)?.group ?? null;
          break;
        case 'portal':
          object = this.portals.get(target.id)?.group ?? null;
          break;
        case 'chest':
          object = this.rewardChest?.model ?? null;
          break;
      }
    }
    if (!object && !this.interactionMarker) return;
    this.interactionMarker ??= new InteractionMarker(this.scene);
    this.interactionMarker.setTarget(
      object,
      object ? this.interactionSymbols.get(object) : undefined,
      this.effectsOn && !this.reducedMotion,
    );
    this.interactionMarker.update(t, this.effectsOn && !this.reducedMotion);
  }

  /**
   * Updates the navigation ring target pointing to the next annex or challenge tower.
   * Beyond color (#ef4444 vs #22c55e), 'blocked' and 'ready' use distinct geometries
   * (segmented dashed ring + stop-gate bar >| vs continuous ring + double chevron >>)
   * so students with protanopia or deuteranopia can clearly distinguish both states.
   */
  setGuideNode(nodeId: string | null, status: 'blocked' | 'ready' = 'ready'): void {
    if (!nodeId) {
      this.guideTarget = null;
      if (this.guideIndicator) {
        this.guideIndicator.group.visible = false;
      }
      return;
    }
    this.guideTarget = { nodeId, status };
    if (!this.guideIndicator && this.scene) {
      this.initGuideIndicator();
    }
    if (this.guideIndicator) {
      const isBlocked = status === 'blocked';
      const color = isBlocked ? 0xef4444 : 0x22c55e;
      this.guideIndicator.material.color.setHex(color);
      this.guideIndicator.ringMesh.visible = !isBlocked;
      this.guideIndicator.arrowMesh.visible = !isBlocked;
      this.guideIndicator.ringBlockedMesh.visible = isBlocked;
      this.guideIndicator.arrowBlockedMesh.visible = isBlocked;
    }
  }

  /** Builds the 3D floor ring and directional chevron arrow around the character's feet/legs. */
  private initGuideIndicator(): void {
    if (this.guideIndicator || !this.scene) return;

    const group = new THREE.Group();
    group.name = 'character-guide-indicator';
    group.visible = false;

    // 1. 'ready' geometries: continuous solid ring + double forward chevron (>>)
    const ringGeo = new THREE.RingGeometry(0.42, 0.52, 32);
    ringGeo.rotateX(-Math.PI / 2);

    const arrowGeo = new THREE.BufferGeometry();
    const readyVertices = new Float32Array([
      // Inner chevron (first >)
      -0.18, 0, 0.46, 0, 0, 0.56, 0, 0, 0.76, 0, 0, 0.56, 0.18, 0, 0.46, 0, 0, 0.76,
      // Outer leading chevron (second >)
      -0.14, 0, 0.68, 0, 0, 0.76, 0, 0, 0.94, 0, 0, 0.76, 0.14, 0, 0.68, 0, 0, 0.94,
    ]);
    arrowGeo.setAttribute('position', new THREE.BufferAttribute(readyVertices, 3));
    arrowGeo.computeVertexNormals();

    // 2. 'blocked' geometries: 8-segment dashed ring + chevron with perpendicular stop/gate bar (>|)
    const ringBlockedGeo = new THREE.BufferGeometry();
    const dashCount = 8;
    const subSteps = 3;
    const innerR = 0.42;
    const outerR = 0.52;
    const dashVerts: number[] = [];
    for (let d = 0; d < dashCount; d++) {
      const aStart = (d / dashCount) * Math.PI * 2;
      const aEnd = ((d + 0.62) / dashCount) * Math.PI * 2;
      for (let s = 0; s < subSteps; s++) {
        const a0 = aStart + ((aEnd - aStart) * s) / subSteps;
        const a1 = aStart + ((aEnd - aStart) * (s + 1)) / subSteps;
        const c0 = Math.cos(a0);
        const s0 = Math.sin(a0);
        const c1 = Math.cos(a1);
        const s1 = Math.sin(a1);
        dashVerts.push(
          c0 * innerR,
          0,
          s0 * innerR,
          c1 * innerR,
          0,
          s1 * innerR,
          c1 * outerR,
          0,
          s1 * outerR,
          c0 * innerR,
          0,
          s0 * innerR,
          c1 * outerR,
          0,
          s1 * outerR,
          c0 * outerR,
          0,
          s0 * outerR,
        );
      }
    }
    ringBlockedGeo.setAttribute('position', new THREE.Float32BufferAttribute(dashVerts, 3));
    ringBlockedGeo.computeVertexNormals();

    const arrowBlockedGeo = new THREE.BufferGeometry();
    const blockedVertices = new Float32Array([
      // Left wing triangle
      -0.18, 0, 0.46, 0, 0, 0.56, 0, 0, 0.8,
      // Right wing triangle
      0, 0, 0.56, 0.18, 0, 0.46, 0, 0, 0.8,
      // Perpendicular gate/stop bar across the tip (two triangles forming a horizontal bar)
      -0.22, 0, 0.84, 0.22, 0, 0.84, 0.22, 0, 0.91, -0.22, 0, 0.84, 0.22, 0, 0.91, -0.22, 0, 0.91,
    ]);
    arrowBlockedGeo.setAttribute('position', new THREE.BufferAttribute(blockedVertices, 3));
    arrowBlockedGeo.computeVertexNormals();

    const material = new THREE.MeshBasicMaterial({
      color: 0xef4444,
      transparent: true,
      opacity: 0.85,
      side: THREE.DoubleSide,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -3,
      polygonOffsetUnits: -3,
    });

    const ringMesh = new THREE.Mesh(ringGeo, material);
    ringMesh.renderOrder = 25;
    ringMesh.visible = false;
    group.add(ringMesh);

    const arrowMesh = new THREE.Mesh(arrowGeo, material);
    arrowMesh.renderOrder = 25;
    arrowMesh.visible = false;
    group.add(arrowMesh);

    const ringBlockedMesh = new THREE.Mesh(ringBlockedGeo, material);
    ringBlockedMesh.renderOrder = 25;
    group.add(ringBlockedMesh);

    const arrowBlockedMesh = new THREE.Mesh(arrowBlockedGeo, material);
    arrowBlockedMesh.renderOrder = 25;
    group.add(arrowBlockedMesh);

    this.scene.add(group);
    this.guideIndicator = {
      group,
      ringMesh,
      arrowMesh,
      ringBlockedMesh,
      arrowBlockedMesh,
      material,
    };
    if (this.guideTarget) {
      const isBlocked = this.guideTarget.status === 'blocked';
      material.color.setHex(isBlocked ? 0xef4444 : 0x22c55e);
      ringMesh.visible = !isBlocked;
      arrowMesh.visible = !isBlocked;
      ringBlockedMesh.visible = isBlocked;
      arrowBlockedMesh.visible = isBlocked;
    }
  }

  startReading(): void {
    this.camController?.startReading();
  }

  /**
   * Starts a conversation with the character in range: both face each other, the camera frames the
   * pair and the student cannot move until `finishDialogue`. Null if there is no one to talk to;
   * otherwise the character's spot (who it is and which challenge it guards). `moduleId` picks a
   * given character instead, e.g. to come back to it after reading the annex it handed.
   */
  startDialogue(moduleId?: string): NpcSpot | null {
    const char = this.charController?.char;
    const npc =
      moduleId === undefined
        ? this.nearNpc
        : (this.npcs.find(n => n.spot.moduleId === moduleId) ?? null);
    if (!npc || !char || !this.camController) return null;
    // Found the character it was told to talk to: the arrow is done
    if (this.npcArrow?.npc === npc.ctl) this.npcArrow.until = 0;
    const n = npc.ctl.root.position;
    this.charController?.clearTarget();
    char.rotation.y = Math.atan2(n.x - char.position.x, n.z - char.position.z);
    this.charController?.setViewFirst(false);
    npc.ctl.startTalk();
    this.camController.startDialogue(char, n);
    this.talkingNpc = npc.ctl;
    this.nearNpc = null;
    this.ngZone.run(() => this.callbacks?.onNearNpc?.(null));
    return npc.spot;
  }

  finishDialogue(): void {
    this.talkingNpc?.endTalk();
    this.talkingNpc = null;
    this.camController?.finishDialogue();
    this.charController?.setViewFirst(this.camController?.view === 'first');
  }

  /** The character being talked to reacts (nodding / shaking its head / waving). */
  npcReact(reaction: NpcReaction): void {
    this.talkingNpc?.react(reaction);
  }

  /** Despawns any wandering course professors. */
  despawnProfessors(): void {
    this.professorGen++;
    for (const p of this.professorNpcs) {
      if (this.nearNpc?.ctl === p.ctl) {
        this.nearNpc = null;
        this.ngZone.run(() => this.callbacks?.onNearNpc?.(null));
      }
      if (this.talkingNpc === p.ctl) {
        this.talkingNpc = null;
      }
      if (this.npcArrow?.npc === p.ctl) {
        this.npcArrow.until = 0;
        this.npcArrow.mesh.visible = false;
      }
      p.ctl.dispose();
      p.build?.detach();
      if (p.build?.groundPet) {
        this.groupRemove(p.build.groundPet);
        this.scene?.remove(p.build.groundPet);
      }
      this.groupRemove(p.root);
      this.scene?.remove(p.root);
      const idx = this.npcs.findIndex(n => n.ctl === p.ctl);
      if (idx !== -1) this.npcs.splice(idx, 1);
    }
    this.professorNpcs = [];
  }

  /**
   * Spawns assigned course professors as autonomous wandering NPCs on walkable hexes.
   */
  async spawnProfessors(professors: ProfessorCharacter[]): Promise<void> {
    this.despawnProfessors();
    const gen = ++this.professorGen;
    if (!this.scene || !this.layout || professors.length === 0) return;

    const reserved = new Set(
      [
        ...(this.layout.rewardChestArea?.tiles ?? []),
        ...(this.layout.rewardChestArea?.connection ?? []),
      ].map(t => `${t.q},${t.r}`),
    );
    const walkableTiles = (
      this.layout.city ? this.layout.roads : [...this.layout.tiles, ...this.layout.roads]
    ).filter(t => !reserved.has(`${t.q},${t.r}`));
    if (walkableTiles.length === 0) return;

    const roadMap = new Map<string, Placed>();
    for (const r of this.layout.roads) roadMap.set(`${r.q},${r.r}`, r);

    const hexDirs: [number, number][] = [
      [1, 0],
      [1, -1],
      [0, -1],
      [-1, 0],
      [-1, 1],
      [0, 1],
    ];

    const isHexUnlocked = (q: number, r: number): boolean => {
      const road = roadMap.get(`${q},${r}`);
      if (road?.group) {
        if (road.group === '__start') return true;
        return Boolean(this.callbacks?.isOpenNode?.(road.group));
      }
      for (const [dq, dr] of hexDirs) {
        const adj = roadMap.get(`${q + dq},${r + dr}`);
        if (adj?.group && adj.group !== '__start' && !this.callbacks?.isOpenNode?.(adj.group)) {
          return false;
        }
      }
      return true;
    };

    const decorColliders = (this.layout.decor ?? []).map(d => {
      const [x, z] = this.ax(d.q, d.r, d.ox, d.oz);
      return { x, z, r: this.sx * 0.35 };
    });
    const obstacles: readonly Collider[] = [...this.colliders, ...decorColliders];

    const isPointFree = (x: number, z: number, margin = this.sx * 0.35): boolean => {
      return obstacles.every(c => Math.hypot(x - c.x, z - c.z) > c.r + margin);
    };

    const structureFreeTiles = walkableTiles.filter(t => {
      const [tx, tz] = this.ax(t.q, t.r);
      return isPointFree(tx, tz);
    });
    const unlockedTiles = structureFreeTiles.filter(t => isHexUnlocked(t.q, t.r));
    const poolOfTiles =
      unlockedTiles.length > 0
        ? unlockedTiles
        : structureFreeTiles.length > 0
          ? structureFreeTiles
          : walkableTiles;

    const [spawnX, spawnZ] = this.ax(this.layout.spawn.q, this.layout.spawn.r);
    const farTiles = poolOfTiles.filter(t => {
      const [tx, tz] = this.ax(t.q, t.r);
      return Math.hypot(tx - spawnX, tz - spawnZ) >= 8.0;
    });
    const candidateTiles =
      farTiles.length > 0
        ? farTiles
        : poolOfTiles.filter(t => {
            const [tx, tz] = this.ax(t.q, t.r);
            return Math.hypot(tx - spawnX, tz - spawnZ) >= 4.0;
          });
    const pool = candidateTiles.length > 0 ? candidateTiles : poolOfTiles;

    const clipSets = await Promise.all(
      ADVENTURER_CLIPS.map(url =>
        this.assets.loadClips(url).catch(() => [] as THREE.AnimationClip[]),
      ),
    );
    if (gen !== this.professorGen || !this.scene) return;
    const clips = clipSets.flat();

    for (let i = 0; i < professors.length; i++) {
      const prof = professors[i];
      try {
        const step = Math.max(1, Math.floor(pool.length / professors.length));
        const startIdx = (i * step + Math.floor(step / 2)) % pool.length;
        const startTile = pool[startIdx];
        const [startX, startZ] = this.ax(startTile.q, startTile.r);

        const config = prof.avatar
          ? sanitizeModularConfig(prof.avatar)
          : sanitizeModularConfig(null);
        const build = await this.avatarModular.buildAvatar(config);
        if (gen !== this.professorGen || !this.scene) {
          build.detach();
          return;
        }
        const model = build.group;
        model.updateMatrixWorld(true);

        if (build.groundPet) {
          this.scene.add(build.groundPet);
        }

        const h =
          build.baseHeight > 0
            ? build.baseHeight
            : new THREE.Box3().setFromObject(model).getSize(new THREE.Vector3()).y || 1;
        model.scale.setScalar((this.sx / h) * 0.5625 * 1.1);
        model.position.set(startX, this.groundY(startX, startZ), startZ);

        let lastTileQ = startTile.q;
        let lastTileR = startTile.r;

        const pickNextTarget = (currentPos: THREE.Vector3): THREE.Vector3 => {
          let closestTile = startTile;
          let minD = Infinity;
          for (const t of poolOfTiles) {
            const [tx, tz] = this.ax(t.q, t.r);
            const d = Math.hypot(tx - currentPos.x, tz - currentPos.z);
            if (d < minD) {
              minD = d;
              closestTile = t;
            }
          }

          const validNeighbors: { q: number; r: number }[] = [];
          for (const [dq, dr] of hexDirs) {
            const nq = closestTile.q + dq;
            const nr = closestTile.r + dr;
            if (this.walk.has(`${nq},${nr}`) && isHexUnlocked(nq, nr)) {
              const [nx, nz] = this.ax(nq, nr);
              if (isPointFree(nx, nz)) {
                validNeighbors.push({ q: nq, r: nr });
              }
            }
          }

          // Avoid immediately backtracking to the previous hex if forward options exist
          const forwardNeighbors = validNeighbors.filter(
            n => n.q !== lastTileQ || n.r !== lastTileR,
          );
          const candidates = forwardNeighbors.length > 0 ? forwardNeighbors : validNeighbors;

          const picked =
            candidates.length > 0
              ? candidates[Math.floor(Math.random() * candidates.length)]
              : pool.length > 0
                ? pool[Math.floor(Math.random() * pool.length)]
                : startTile;

          lastTileQ = closestTile.q;
          lastTileR = closestTile.r;

          const [nx, nz] = this.ax(picked.q, picked.r);
          return new THREE.Vector3(nx, this.groundY(nx, nz), nz);
        };

        const ctl = new ProfessorNpcController(
          model,
          clips,
          new THREE.Vector3(startX, this.groundY(startX, startZ), startZ),
          pickNextTarget,
          obstacles,
        );

        model.updateMatrixWorld(true);
        const top = new THREE.Box3().setFromObject(model, true).max.y;

        const spot: NpcSpot = {
          q: startTile.q,
          r: startTile.r,
          patrolTo: { q: startTile.q, r: startTile.r },
          model: '',
          role: 'professor',
          moduleId: prof.professorId,
          character: {
            name: 'npc.name.professor',
            displayName: prof.professorName,
            kind: 'adventurer',
            file: '',
            emoji: '🎓',
            greeting: '',
          },
          professor: prof,
          dialogues: prof.dialogues,
        };

        const tileGroup = roadMap.get(`${startTile.q},${startTile.r}`)?.group ?? '__start';
        this.groupAdd(this.groupKey(tileGroup), model);
        if (build.groundPet) {
          this.groupAdd(this.groupKey(tileGroup), build.groundPet);
        }

        const npcEntry = { ctl, spot, top, root: model, build };
        this.npcs.push(npcEntry);
        this.professorNpcs.push(npcEntry);
        this.scene.add(model);
      } catch (err) {
        this.logger.warn(`Could not spawn professor NPC: ${prof.professorName}`, err);
      }
    }
  }
  /**
   * Archibaldo, the guide, assembled like the student's avatar (same modular service and rig
   * clips): the mage's robe, an open book in the left hand and the biome's accessory. Sized like
   * the student, a bit taller.
   */
  private async buildLibrarian(): Promise<[THREE.Group, THREE.AnimationClip[]]> {
    const [build, book, ...clipSets] = await Promise.all([
      this.avatarModular.buildAvatar(mentorAvatarConfig(this.biome)),
      this.assets.load(LIBRARIAN_BOOK).catch(error => {
        if (isAssetLoadCancelled(error)) throw error;
        return null;
      }),
      ...ADVENTURER_CLIPS.map(url => this.assets.loadClips(url)),
    ]);
    const g = build.group;
    this.liftGuideLight(g);
    g.updateMatrixWorld(true);
    const h =
      build.baseHeight > 0
        ? build.baseHeight
        : new THREE.Box3().setFromObject(g).getSize(new THREE.Vector3()).y || 1;
    const leftHand = this.findPart(g, n => n.includes('handslot') && n.endsWith('l'));
    if (book && leftHand) {
      book.scale.setScalar(LIBRARIAN_BOOK_SCALE);
      book.position.set(...LIBRARIAN_BOOK_POS);
      book.rotation.set(...LIBRARIAN_BOOK_ROT);
      leftHand.add(book);
    }
    await this.attachMentorProps(g, h, biomeAccessory(this.biome).props);
    g.scale.setScalar((this.sx / h) * 0.5625 * 1.1);
    const preparedClips = this.prepareLibrarianClips(clipSets.flat());
    return [g, preparedClips];
  }

  /** Lifts the light on the guide's textured parts, on copies of their materials (the cache is shared). */
  private liftGuideLight(root: THREE.Object3D): void {
    const lift = (material: THREE.Material): THREE.Material => {
      const standard = material as THREE.MeshStandardMaterial;
      if (!standard.isMeshStandardMaterial || !standard.map) return material;
      const copy = standard.clone();
      copy.emissive = new THREE.Color(0xffffff);
      copy.emissiveMap = standard.map;
      copy.emissiveIntensity = GUIDE_LIGHT_LIFT;
      return copy;
    };
    root.traverse(object => {
      const mesh = object as THREE.Mesh;
      // Hair, beard and mask are tinted through their own emissive color: leave them as they are.
      if (!mesh.isMesh || TINTED_GUIDE_PARTS.has(mesh.name)) return;
      mesh.material = Array.isArray(mesh.material) ? mesh.material.map(lift) : lift(mesh.material);
    });
  }

  /**
   * Adapts the general adventurer rig clips for the librarian: pins the left arm bones
   * into a forward reading pose holding the spellbook while preserving locomotion, idle body
   * breathing and head/torso movement.
   */
  private prepareLibrarianClips(clips: THREE.AnimationClip[]): THREE.AnimationClip[] {
    return clips.map(clip => {
      const cloned = clip.clone();
      cloned.tracks = cloned.tracks.map(track => {
        const trackNameLower = track.name.toLowerCase();
        const boneMatch = Object.entries(LIBRARIAN_ARM_LEFT_POSE).find(([bone]) => {
          const dotless = bone.replace('.', '');
          return (
            (trackNameLower.startsWith(bone) || trackNameLower.startsWith(dotless)) &&
            trackNameLower.endsWith('quaternion')
          );
        });
        if (!boneMatch) return track;
        const [, quat] = boneMatch;
        const newTrack = track.clone();
        for (let i = 0; i < newTrack.values.length; i += 4) {
          newTrack.values[i] = quat[0];
          newTrack.values[i + 1] = quat[1];
          newTrack.values[i + 2] = quat[2];
          newTrack.values[i + 3] = quat[3];
        }
        return newTrack;
      });
      return cloned;
    });
  }

  /** First part of a model whose lower-cased name matches (bones, hand slots...). */
  private findPart(root: THREE.Object3D, match: (name: string) => boolean): THREE.Object3D | null {
    let hit: THREE.Object3D | null = null;
    root.traverse(o => {
      if (!hit && match(o.name.toLowerCase())) hit = o;
    });
    return hit;
  }

  /**
   * Props of the biome that are not avatar pieces (pirate: a cutlass in the right hand). The
   * pirate kit has another scale than the avatar's, so each prop is sized as a share of the
   * guide's height, measured before the guide is scaled.
   * @param g the guide, still unscaled
   * @param height the guide's height in its own units
   * @param props props of the biome
   */
  private async attachMentorProps(
    g: THREE.Group,
    height: number,
    props: MentorProp[],
  ): Promise<void> {
    for (const prop of props) {
      const spec = MENTOR_PROP_MODELS[prop];
      const model = await this.assets.load(spec.file).catch(error => {
        if (isAssetLoadCancelled(error)) throw error;
        return null;
      });
      if (!model) continue;
      const anchor = spec.hand
        ? this.findPart(g, n => n.includes('handslot') && n.endsWith('r'))
        : null;
      (anchor ?? g).add(model);
      g.updateMatrixWorld(true);
      // Fit the prop to its share of the guide's height, whatever the scale of its parent
      const worldSize = new THREE.Box3().setFromObject(model).getSize(new THREE.Vector3());
      const guideSize = new THREE.Box3().setFromObject(g).getSize(new THREE.Vector3()).y || height;
      const longest = Math.max(worldSize.x, worldSize.y, worldSize.z) || 1;
      model.scale.multiplyScalar((guideSize * spec.share) / longest);
      if (!anchor)
        model.position.set(height * spec.at[0], height * spec.at[1], height * spec.at[2]);
      model.rotation.set(spec.turn[0], spec.turn[1], spec.turn[2]);
    }
  }

  /** Multiplies a color over a character's texture (materials cloned: SkeletonUtils shares them). */
  private tintNpc(model: THREE.Object3D, tint: number): void {
    const color = new THREE.Color(tint);
    model.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      const tinted = (m: THREE.Material): THREE.Material => {
        const c = m.clone();
        (c as THREE.MeshStandardMaterial).color?.multiply(color);
        return c;
      };
      mesh.material = Array.isArray(mesh.material)
        ? mesh.material.map(tinted)
        : tinted(mesh.material);
    });
  }
  finishReading(): void {
    this.camController?.finishReading();
    this.refreshVisibility();
  }

  refreshVisibility(): void {
    if (!this.callbacks || !this.layout) return;

    // Every stretch and road stays walkable; only node architecture receives a cosmetic seal.
    for (const [, objs] of this.groups) {
      for (const o of objs) {
        if (o.visible || this.nodeBarriers?.isConcealed(o)) continue;
        if (this.booted && !this.grow.some(g => g.o === o)) {
          o.visible = true;
          const base = o.scale.clone();
          o.scale.setScalar(0.01);
          this.grow.push({ o, base, t0: performance.now() / 1000 });
        } else {
          o.visible = true;
        }
      }
    }
    this.booted = true;
    this.layoutNodeBarriers();
  }

  /** Cosmetic node seals follow the same independent access rules as the former fog. */
  private layoutNodeBarriers(): void {
    if (!this.layout || !this.callbacks) return;
    this.nodeBarriers.sync(
      this.biome,
      [...this.barrierTargets.values()],
      id => this.callbacks!.isOpenNode(id),
      this.effectsOn && !this.reducedMotion,
    );
    // These accents live outside the source GLB, so visibility must follow the same node snapshot.
    if (this.biome === 'cyberpunk') this.syncCyberpunkArchitectureFx();
  }

  startCelebration(): void {
    if (this.partying) return;
    this.partying = true;
    this.partyT = 0;
    const texs = ['#ef4444', '#f59e0b', '#22c55e', '#3b82f6', '#ec4899'].map(c =>
      this.textures.confettiTexture(c),
    );
    for (let i = 0; i < 80; i++) {
      const s = new THREE.Sprite(
        new THREE.SpriteMaterial({
          map: texs[i % texs.length],
          transparent: true,
          depthWrite: false,
        }),
      );
      s.position.set(
        this.castleXZ.x + (Math.random() - 0.5) * 4,
        6 + Math.random() * 3,
        this.castleXZ.z + (Math.random() - 0.5) * 4,
      );
      s.scale.set(0.35, 0.35, 1);
      this.scene.add(s);
      this.party.push({
        s,
        vx: (Math.random() - 0.5) * 2,
        vy: -0.5,
        vz: (Math.random() - 0.5) * 2,
      });
    }
  }

  private startLoop(): void {
    const loop = (): void => {
      if (this.isDestroyed) return;
      this.raf = requestAnimationFrame(loop);

      const dt = Math.min(this.clock.getDelta(), 0.05);
      const t = this.clock.elapsedTime;
      this.clickMarker?.update(t, this.effectsOn && !this.reducedMotion);
      this.updateRewardChest(dt);

      const char = this.charController?.char;
      const cam = this.camController?.camera;
      const layout = this.layout;
      if (!char || !cam || !layout || !this.camController || !this.charController) return;

      this.startPendingWalk();
      const isLocked = this.camController.mode !== 'follow';
      this.charController.update(
        dt,
        t,
        yawMovement(this.camController.view, this.camController.yaw, char.rotation.y),
        isLocked,
        this.colliders,
        this.walk,
        layout.boundR * this.sx,
        null,
        undefined,
        this.camController.view,
      );

      this.camController.update(dt, char);
      this.charController.tickFx(t, dt);
      this.updateZombies(dt, char.position.x, char.position.z);
      this.updateCampfires(t, dt);
      if (this.biome === 'desert') {
        this.updateDesertDuel(t, dt);
        this.updateDesertScenery(dt);
      }
      if (this.biome === 'lava' && this.effectsOn) this.lavaScenery?.update(dt, this.reducedMotion);
      if (this.biome === 'snow' && this.effectsOn) this.snowScenery?.update(dt, this.reducedMotion);
      if (this.biome === 'cemetery' && this.effectsOn)
        this.cemeteryScenery?.update(dt, this.reducedMotion);
      if (this.biome === 'japan' && this.effectsOn)
        this.japanScenery?.update(dt, this.reducedMotion);
      // Storm sky: the clouds drift (still with the effects off or reduced motion)
      if (this.stormSkyTime && this.effectsOn && !this.reducedMotion) this.stormSkyTime.value = t;

      // Environmental elements
      const maxR = layout.boundR * this.sx;
      for (const c of this.clouds) {
        c.position.x += dt * 0.4;
        if (c.position.x > maxR + 10) c.position.x = -maxR - 10;
      }
      for (const tw of this.tumbleweeds) {
        if (!this.effectsOn) break;
        const ph = (tw.userData['ph'] as number) ?? 0;
        const sp = (tw.userData['speed'] as number) ?? 1;
        // Wind gusts: hopping advance (bounce) with sway, without turns that sink the ball
        tw.position.x += dt * (1.5 + Math.sin(t * 0.7 + ph) * 0.6) * sp;
        tw.position.z += Math.sin(t * 1.1 + ph) * dt * 0.8;
        tw.position.y = Math.abs(Math.sin(t * 2.2 + ph)) * 0.45;
        tw.rotation.y += dt * 2.5;
        tw.rotation.z = Math.sin(t * 2.2 + ph) * 0.2;
        tw.rotation.x = Math.cos(t * 1.7 + ph) * 0.15;
        if (tw.position.x > maxR + 10) this.placeTumbleweed(tw, true);
      }
      // Snowfall: falls with wind drift and follows the character (wrap in the box)
      if (this.effectsOn && this.snow && this.snowVel) {
        const attr = this.snow.geometry.getAttribute('position') as THREE.BufferAttribute;
        const arr = attr.array as Float32Array;
        const cx = char.position.x;
        const cz = char.position.z;
        for (let i = 0; i < SNOW_COUNT; i++) {
          const j = i * 3;
          arr[j] += Math.sin(t * 0.9 + i * 1.7) * dt * 0.7;
          arr[j + 1] -= this.snowVel[i] * dt;
          arr[j + 2] += Math.cos(t * 0.7 + i * 2.3) * dt * 0.5;
          // wrap relative to the character
          if (arr[j] < cx - maxR) arr[j] += maxR * 2;
          else if (arr[j] > cx + maxR) arr[j] -= maxR * 2;
          if (arr[j + 2] < cz - maxR) arr[j + 2] += maxR * 2;
          else if (arr[j + 2] > cz + maxR) arr[j + 2] -= maxR * 2;
          if (arr[j + 1] < 0) arr[j + 1] += SNOW_HEIGHT;
        }
        attr.needsUpdate = true;
      }
      // Cherry blossoms: flutter down around their tree and respawn at the top
      if (this.effectsOn && this.petals && this.petalVel && this.petalBase) {
        const attr = this.petals.geometry.getAttribute('position') as THREE.BufferAttribute;
        const arr = attr.array as Float32Array;
        for (let i = 0; i < PETAL_COUNT; i++) {
          const j = i * 3;
          arr[j] = this.petalBase[i * 2] + Math.sin(t * 1.2 + i * 1.3) * 0.9;
          arr[j + 1] -= this.petalVel[i] * dt;
          arr[j + 2] = this.petalBase[i * 2 + 1] + Math.cos(t * 1.0 + i * 1.9) * 0.9;
          if (arr[j + 1] < 0.05) arr[j + 1] += PETAL_HEIGHT;
        }
        attr.needsUpdate = true;
      }
      // Cemetery: drifting mist, hovering wisps and flickering lamps (still with reduced motion)
      if (this.effectsOn && !this.reducedMotion) this.updateCemeteryAmbience(t);
      // Magma: incandescent pulse + volcano smoke + rising embers
      for (const m of this.magmaMats) m.emissiveIntensity = 1 + Math.sin(t * 2.2) * 0.3;
      // Cyberpunk: slow neon pulse (~0.4 Hz, under the 3 flashes/s limit) and cloud drift
      if (this.effectsOn && !this.reducedMotion) {
        for (const m of this.neonGlow) m.opacity = 0.14 + Math.sin(t * 2.4) * 0.05;
        driftClouds(this.skylineClouds, t);
      }
      this.advanceCyberpunkTraffic(dt);
      this.cyberpunkRoadLighting?.update(char.position.x, char.position.z);
      if (this.effectsOn) {
        for (const p of this.volcanoSmoke) {
          const nearV = this.volcanoes.find(v => Math.hypot(v.x - p.bx, v.z - p.bz) < 1.2);
          const eruptBoost = nearV?.isErupting ? 1.4 : 1.0;
          const k = (((t * (0.25 * eruptBoost) + p.seed) % 1) + 1) % 1; // 0→1 rise cycle
          p.s.position.set(
            p.bx + Math.sin(t * 0.8 + p.seed * 5) * (0.5 + k * 1.5),
            p.by + k * (6 * eruptBoost),
            p.bz + Math.cos(t * 0.6 + p.seed * 5) * (0.5 + k * 1.5),
          );
          const sc = (1.5 + k * 3) * (nearV?.isErupting ? 1.25 : 1.0);
          p.s.scale.set(sc, sc * 0.8, 1);
          p.s.material.opacity = (nearV?.isErupting ? 0.7 : 0.55) * (1 - k);
        }
        if (this.volcanoes.length) {
          this.updateVolcanoEruptions(t, dt);
        }
        if (this.meadowFish.length || this.meadowBirds.length) {
          this.updateMeadowWildlife(t, dt);
        }
        if (this.biome === 'pirate') {
          this.updatePirateSeas(t, dt, char.position);
        }
        this.updateOcean(t);
        // Space: the starfield turns very slowly and twinkles; planets spin and bob; the void,
        // the sky and the Earth animate; dust rises at the student's feet. With reduced motion
        // the whole scenery is shown but stays still, and there is no dust.
        if (this.biome === 'space' && this.effectsOn && !this.reducedMotion) {
          if (this.stars) {
            this.stars.rotation.y += dt * 0.01;
            (this.stars.material as THREE.PointsMaterial).opacity = 0.75 + Math.sin(t * 1.7) * 0.15;
          }
          for (const p of this.planets) {
            p.g.rotation.y += dt * p.spin;
            p.g.position.y = p.baseY + Math.sin(t * 0.4 + p.phase) * 0.3;
          }
          this.voidUniforms.uVoidTime.value = t;
          this.skyUniforms.uSkyTime.value = t;
          this.updateMoonDust(char.position, dt);
        }
        if (this.embers && this.emberVel) {
          const attr = this.embers.geometry.getAttribute('position') as THREE.BufferAttribute;
          const arr = attr.array as Float32Array;
          const cx = char.position.x;
          const cz = char.position.z;
          for (let i = 0; i < EMBER_COUNT; i++) {
            const j = i * 3;
            arr[j] += Math.sin(t * 1.1 + i * 1.9) * dt * 0.6;
            arr[j + 1] += this.emberVel[i] * dt;
            arr[j + 2] += Math.cos(t * 0.9 + i * 2.1) * dt * 0.4;
            if (arr[j] < cx - maxR) arr[j] += maxR * 2;
            else if (arr[j] > cx + maxR) arr[j] -= maxR * 2;
            if (arr[j + 2] < cz - maxR) arr[j + 2] += maxR * 2;
            else if (arr[j + 2] > cz + maxR) arr[j + 2] -= maxR * 2;
            if (arr[j + 1] > EMBER_HEIGHT) arr[j + 1] -= EMBER_HEIGHT;
          }
          attr.needsUpdate = true;
        }
      }
      for (const fl of this.floaters) {
        fl.s.position.y = fl.y + Math.sin(t * 2 + fl.p) * 0.15;
      }
      for (const f of this.spinners) {
        f.rotation.z += dt * 0.8;
      }
      for (const fl of this.iconFloaters) {
        fl.obj.position.y = fl.baseY + Math.sin(t * 2 + fl.phase) * 0.15;
        fl.obj.rotation.y += dt * 0.7;
      }

      for (const mark of this.nodeMarks.values()) mark.update(t);

      for (const r of this.recoveryRings) {
        const wave = Math.sin(t * 2.4 + r.phase);
        r.ring.scale.setScalar(1 + wave * 0.07);
        (r.ring.material as THREE.MeshBasicMaterial).opacity = this.reducedMotion
          ? 0.55
          : 0.34 + (wave + 1) * 0.18;
      }

      // Confetti
      if (this.partying) {
        this.partyT += dt;
        for (const c of this.party) {
          c.vy = Math.max(c.vy - dt * 2, -2.5);
          c.s.position.x += (c.vx + Math.sin(t * 4 + c.vz * 7) * 0.8) * dt;
          c.s.position.y += c.vy * dt;
          c.s.position.z += c.vz * dt;
          c.s.material.rotation += dt * 4;
          if (c.s.position.y < 0.15 && this.partyT < 6) {
            c.s.position.set(
              this.castleXZ.x + (Math.random() - 0.5) * 4,
              6 + Math.random() * 3,
              this.castleXZ.z + (Math.random() - 0.5) * 4,
            );
            c.vy = -0.5;
          }
        }
        if (this.partyT >= 8) {
          for (const c of this.party) {
            this.scene.remove(c.s);
            (c.s.material as THREE.Material).dispose();
          }
          this.party = [];
          this.partying = false;
        }
      }

      this.nodeBarriers.update(
        dt,
        this.camController.camera,
        this.effectsOn && !this.reducedMotion,
      );

      // Smooth appearance of stretches
      if (this.grow.length) {
        const now = performance.now() / 1000;
        this.grow = this.grow.filter(g => {
          const k = Math.min(1, (now - g.t0) / 0.9);
          const e = 1 - Math.pow(1 - k, 3);
          g.o.scale.copy(g.base).multiplyScalar(Math.max(e, 0.01));
          if (k >= 1) {
            g.o.scale.copy(g.base);
            return false;
          }
          return true;
        });
      }

      // Proximity to appendices
      let bestAttachment: AttachmentMarker | null = null;
      let bd = 1.7 * this.sx * 0.6;
      for (const x of layout.attachments) {
        if (layout.annexesByNpc || !this.callbacks?.isOpenNode(fogNodeOf(x, x.moduleId))) continue;
        const [px, pz] = this.ax(x.q, x.r, x.ox, x.oz);
        const d = this.interactionDistance(char.position, px, pz);
        if (d < bd) {
          bd = d;
          bestAttachment = x;
        }
      }
      const attachmentId = bestAttachment?.attachmentId ?? null;
      if (attachmentId !== this.lastNearAttachmentId) {
        this.lastNearAttachmentId = attachmentId;
        this.ngZone.run(() => this.callbacks?.onNearAttachment(bestAttachment));
      }

      // Proximity to towers
      let bestTower: ModulePlaced | null = null;
      let td = 2.2;
      for (const m of layout.modules) {
        if (m.moduleId.startsWith('__') || !this.callbacks?.isOpenNode(m.moduleId)) continue;
        if (this.isNpcChallenge(m)) continue;
        const [px, pz] = this.ax(m.q, m.r, m.ox, m.oz);
        const d = this.interactionDistance(char.position, px, pz);
        if (d < td) {
          td = d;
          bestTower = m;
        }
      }
      const towerId = bestTower?.moduleId ?? null;
      if (towerId !== this.lastNearTowerId) {
        this.lastNearTowerId = towerId;
        this.ngZone.run(() => this.callbacks?.onNearTower(bestTower));
      }

      // Proximity to the market
      let bestMarket: ModulePlaced | null = null;
      let md = 3.5;
      for (const m of layout.modules) {
        if (!m.moduleId.startsWith('__market')) continue;
        const [px, pz] = this.ax(m.q, m.r, m.ox, m.oz);
        const d = this.interactionDistance(char.position, px, pz);
        if (d < md) {
          md = d;
          bestMarket = m;
        }
      }
      // The chest sits inside the market's 3.5 radius (~2.5 away), so it claims proximity only when
      // the character stands within 1.8 of the chest AND closer to the chest than to the market.
      const chestDist = this.rewardChest
        ? Math.hypot(
            char.position.x - this.rewardChest.model.position.x,
            char.position.z - this.rewardChest.model.position.z,
          )
        : Infinity;
      const nearRewardChest = chestDist < 1.8 && (bestMarket === null || chestDist < md);
      if (nearRewardChest !== this.lastNearRewardChest) {
        this.lastNearRewardChest = nearRewardChest;
        this.ngZone.run(() => this.callbacks?.onNearRewardChest?.(nearRewardChest));
      }
      this.updateMarketProximity(bestMarket);

      // Proximity to a zone's portal (HU-58); it beats and draws sparks in meanwhile, unless the
      // student asked for reduced motion
      let bestPortal: PortalPlaced | null = null;
      let pd = 2.6;
      for (const portal of this.portals.values()) {
        if (!this.reducedMotion) portal.update(t, dt);
        this.updatePortalLabelPosition(portal);
        const [px, pz] = this.ax(portal.spot.q, portal.spot.r);
        const d = Math.hypot(char.position.x - px, char.position.z - pz);
        if (d < pd) {
          pd = d;
          bestPortal = portal.spot;
        }
      }
      const portalId = bestPortal?.zoneId ?? null;
      if (portalId !== this.lastNearPortalId) {
        this.lastNearPortalId = portalId;
        this.ngZone.run(() => this.callbacks?.onNearPortal?.(bestPortal));
      }

      // Talking characters: walk/greet on their own; "near" is the closest visible one in range,
      // and only counts outside a conversation (fogged ones are hidden and cannot be talked to)
      if (this.npcs.length) {
        let closest: { ctl: NpcController | ProfessorNpcController; spot: NpcSpot } | null = null;
        let cd = NPC_TALK_RADIUS;
        for (const npc of this.npcs) {
          npc.ctl.update(dt, char.position);
          if (this.layout?.city)
            npc.ctl.root.position.y = this.groundY(
              npc.ctl.root.position.x,
              npc.ctl.root.position.z,
            );
          if (!npc.ctl.root.visible || this.camController.mode !== 'follow') continue;
          const n = npc.ctl.root.position;
          const d = Math.hypot(char.position.x - n.x, char.position.z - n.z);
          if (d < cd) {
            cd = d;
            closest = npc;
          }
        }
        if (closest !== this.nearNpc && !this.talkingNpc) {
          this.nearNpc = closest;
          this.ngZone.run(() => this.callbacks?.onNearNpc?.(closest?.spot ?? null));
        }

        for (const prof of this.professorNpcs) {
          prof.build?.tick(t, dt);
          if (this.layout?.city)
            prof.ctl.root.position.y = this.groundY(
              prof.ctl.root.position.x,
              prof.ctl.root.position.z,
            );
        }
      }
      // Arrow over the character the student was told to talk to: follows it and bobs
      if (this.npcArrow) {
        const { mesh, npc, top, until } = this.npcArrow;
        mesh.visible = t < until && npc.root.visible;
        const p = npc.root.position;
        // Reduced motion: the arrow still points at the character, without bobbing or spinning
        const bob = this.reducedMotion ? 0 : Math.sin(t * 4) * 0.12;
        mesh.position.set(p.x, top + 0.45 + bob, p.z);
        mesh.rotation.y = this.reducedMotion ? 0 : t * 2;
      }

      // Character navigation compass / guide indicator
      if (this.guideIndicator) {
        if (!this.guideTarget || !char || this.unlockCelebration) {
          this.guideIndicator.group.visible = false;
        } else {
          const spot = this.nodeSpot(this.guideTarget.nodeId);
          if (!spot) {
            this.guideIndicator.group.visible = false;
          } else {
            this.guideIndicator.group.visible = true;
            const py = (char.position.y || 0) + 0.06;
            this.guideIndicator.group.position.set(char.position.x, py, char.position.z);

            const dx = spot.x - char.position.x;
            const dz = spot.z - char.position.z;
            const dist = Math.hypot(dx, dz);

            if (dist > 0.05) {
              this.guideIndicator.group.rotation.y = Math.atan2(dx, dz);
            }

            const isBlocked = this.guideTarget.status === 'blocked';

            // Distinct pulse cadence per status (colorblind-accessible non-color temporal cue)
            const isNear = dist < 2.5;
            if (this.reducedMotion) {
              this.guideIndicator.group.scale.set(1, 1, 1);
              this.guideIndicator.material.opacity = 0.85;
            } else if (isBlocked) {
              // Double-beat alert pulse for blocked prerequisite annexes
              const beat = Math.max(0, Math.sin(t * 7)) * Math.max(0, Math.sin(t * 3.5));
              const pulse = 1.0 + (isNear ? 0.14 : 0.06) * beat;
              this.guideIndicator.group.scale.set(pulse, 1, pulse);
              this.guideIndicator.material.opacity = (isNear ? 0.55 : 0.72) + 0.25 * beat;
            } else if (isNear) {
              const pulse = 1.0 + 0.12 * Math.sin(t * 6);
              this.guideIndicator.group.scale.set(pulse, 1, pulse);
              this.guideIndicator.material.opacity = 0.5 + 0.35 * Math.abs(Math.sin(t * 6));
            } else {
              this.guideIndicator.group.scale.set(1, 1, 1);
              this.guideIndicator.material.opacity = 0.8;
            }
          }
        }
      }

      // Final castle
      const dc2 = this.interactionDistance(char.position, this.castleXZ.x, this.castleXZ.z);
      const isAtCastle = dc2 < 4.4;
      if (isAtCastle !== this.lastAtCastle) {
        this.lastAtCastle = isAtCastle;
        this.ngZone.run(() => this.callbacks?.onAtCastle(isAtCastle));
      }

      // Signs of the unit's start and end
      const nearBoundary = this.nearestBoundarySign(char.position);
      if (nearBoundary !== this.lastNearBoundary) {
        this.lastNearBoundary = nearBoundary;
        this.ngZone.run(() => this.callbacks?.onNearBoundary?.(nearBoundary));
      }

      // Unlock celebration ring (magenta pulse over a just-unlocked node)
      this.updateUnlockCelebration(dt);

      this.updateInteractionMarker(t);

      this.renderer?.render(this.scene, cam);
    };

    loop();
  }

  /** Snowfall: cloud of flakes in a box centered at the origin (the loop follows the character with it). */
  private startSnowfall(half: number): void {
    this.stopSnowfall();
    const pos = new Float32Array(SNOW_COUNT * 3);
    this.snowVel = new Float32Array(SNOW_COUNT);
    for (let i = 0; i < SNOW_COUNT; i++) {
      pos[i * 3] = (Math.random() - 0.5) * half * 2;
      pos[i * 3 + 1] = Math.random() * SNOW_HEIGHT;
      pos[i * 3 + 2] = (Math.random() - 0.5) * half * 2;
      this.snowVel[i] = 1 + Math.random() * 1.5;
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
    const mat = new THREE.PointsMaterial({
      map: this.textures.snowTexture(),
      size: 0.28,
      transparent: true,
      opacity: 0.9,
      depthWrite: false,
      sizeAttenuation: true,
    });
    this.snow = new THREE.Points(geo, mat);
    this.snow.frustumCulled = false;
    this.scene.add(this.snow);
  }

  private stopSnowfall(): void {
    if (!this.snow) return;
    this.scene.remove(this.snow);
    this.snow.geometry.dispose();
    const mat = this.snow.material as THREE.Material;
    (mat as THREE.PointsMaterial).map?.dispose();
    mat.dispose();
    this.snow = null;
    this.snowVel = null;
  }

  /** Japan sky: a handful of soft cloud sprites over the island (drifted by the render loop). */
  private buildJapanClouds(islandRadius: number): void {
    this.stopJapanClouds();
    const group = new THREE.Group();
    const texture = this.textures.fogTexture();
    for (let i = 0; i < 9; i++) {
      const sprite = new THREE.Sprite(
        new THREE.SpriteMaterial({
          map: texture,
          transparent: true,
          opacity: 0.9,
          depthWrite: false,
          fog: false,
        }),
      );
      const a = (i / 9) * Math.PI * 2 + 0.4;
      const dist = islandRadius * (0.5 + Math.random() * 0.9);
      sprite.position.set(Math.cos(a) * dist, 10 + Math.random() * 7, Math.sin(a) * dist);
      const s = 7 + Math.random() * 7;
      sprite.scale.set(s, s * 0.55, 1);
      group.add(sprite);
      this.clouds.push(sprite);
    }
    group.visible = this.effectsOn;
    this.japanCloudGroup = group;
    this.scene.add(group);
  }

  private stopJapanClouds(): void {
    if (!this.japanCloudGroup) return;
    this.scene.remove(this.japanCloudGroup);
    this.japanCloudGroup.traverse(o => {
      const sprite = o as THREE.Sprite;
      if (!sprite.isSprite) return;
      sprite.material.map?.dispose();
      sprite.material.dispose();
      const idx = this.clouds.indexOf(sprite);
      if (idx !== -1) this.clouds.splice(idx, 1);
    });
    this.japanCloudGroup = null;
  }

  /** Pink cherry-blossom petal sprite (a soft teardrop). */

  /** Japan: pink petals fluttering down around each plum tree (one draw call). */
  private startPetals(trees: { x: number; z: number }[]): void {
    this.stopPetals();
    const pos = new Float32Array(PETAL_COUNT * 3);
    this.petalVel = new Float32Array(PETAL_COUNT);
    this.petalBase = new Float32Array(PETAL_COUNT * 2);
    for (let i = 0; i < PETAL_COUNT; i++) {
      const tree = trees[i % trees.length];
      this.petalBase[i * 2] = tree.x + (Math.random() - 0.5) * 2.6;
      this.petalBase[i * 2 + 1] = tree.z + (Math.random() - 0.5) * 2.6;
      pos[i * 3] = this.petalBase[i * 2];
      pos[i * 3 + 1] = Math.random() * PETAL_HEIGHT;
      pos[i * 3 + 2] = this.petalBase[i * 2 + 1];
      this.petalVel[i] = 0.22 + Math.random() * 0.35;
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
    const mat = new THREE.PointsMaterial({
      map: this.textures.petalTexture(),
      size: 0.16,
      transparent: true,
      opacity: 0.75,
      depthWrite: false,
      sizeAttenuation: true,
    });
    this.petals = new THREE.Points(geo, mat);
    this.petals.frustumCulled = false;
    this.scene.add(this.petals);
  }

  private stopPetals(): void {
    if (!this.petals) return;
    this.scene.remove(this.petals);
    this.petals.geometry.dispose();
    const mat = this.petals.material as THREE.PointsMaterial;
    mat.map?.dispose();
    mat.dispose();
    this.petals = null;
    this.petalVel = null;
    this.petalBase = null;
  }

  /** Embers (lava only): like snowfall but rising. */
  private startEmbers(half: number): void {
    this.stopEmbers();
    const pos = new Float32Array(EMBER_COUNT * 3);
    this.emberVel = new Float32Array(EMBER_COUNT);
    for (let i = 0; i < EMBER_COUNT; i++) {
      pos[i * 3] = (Math.random() - 0.5) * half * 2;
      pos[i * 3 + 1] = Math.random() * EMBER_HEIGHT;
      pos[i * 3 + 2] = (Math.random() - 0.5) * half * 2;
      this.emberVel[i] = 0.8 + Math.random() * 1.2;
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
    const mat = new THREE.PointsMaterial({
      map: this.textures.snowTexture(),
      color: 0xffa040,
      size: 0.22,
      transparent: true,
      opacity: 0.95,
      depthWrite: false,
      sizeAttenuation: true,
    });
    this.embers = new THREE.Points(geo, mat);
    this.embers.frustumCulled = false;
    this.scene.add(this.embers);
  }

  private stopEmbers(): void {
    if (!this.embers) return;
    this.scene.remove(this.embers);
    this.embers.geometry.dispose();
    const mat = this.embers.material as THREE.Material;
    (mat as THREE.PointsMaterial).map?.dispose();
    mat.dispose();
    this.embers = null;
    this.emberVel = null;
  }

  /**
   * Moon dust: while the student walks, small gray puffs rise from their feet, drift, grow and
   * fade (low gravity: they float up slowly). Sprites are pooled and reused.
   */
  private updateMoonDust(pos: THREE.Vector3, dt: number): void {
    const last = this.lastCharXZ;
    const speed = last && dt > 0 ? Math.hypot(pos.x - last.x, pos.z - last.z) / dt : 0;
    this.lastCharXZ = { x: pos.x, z: pos.z };
    this.dustTimer -= dt;
    if (speed > 0.6 && this.dustTimer <= 0) {
      this.dustTimer = 0.07;
      let puff = this.dust.find(d => !d.s.visible);
      if (!puff && this.dust.length < MOON_DUST_MAX) {
        const s = new THREE.Sprite(
          new THREE.SpriteMaterial({
            map: this.textures.dustTexture(),
            color: 0xf4f4f8,
            transparent: true,
            depthWrite: false,
          }),
        );
        this.scene.add(s);
        puff = { s, age: 0, vx: 0, vz: 0 };
        this.dust.push(puff);
      }
      if (puff) {
        const a = Math.random() * Math.PI * 2;
        puff.s.position.set(pos.x + Math.cos(a) * 0.12, 0.05, pos.z + Math.sin(a) * 0.12);
        puff.vx = Math.cos(a) * 0.25;
        puff.vz = Math.sin(a) * 0.25;
        puff.age = 0;
        puff.s.visible = true;
      }
    }
    for (const d of this.dust) {
      if (!d.s.visible) continue;
      d.age += dt;
      const k = d.age / MOON_DUST_LIFE;
      if (k >= 1) {
        d.s.visible = false;
        continue;
      }
      d.s.position.x += d.vx * dt;
      d.s.position.z += d.vz * dt;
      d.s.position.y += 0.22 * dt;
      d.s.scale.setScalar(0.18 + k * 0.4);
      d.s.material.opacity = 0.85 * (1 - k);
    }
  }

  /** Soft round puff for the moon dust (canvas radial gradient, made once). */

  /** Mist (cemetery only): soft banks low over random tiles; the loop drifts them around. */
  private startMist(spots: [number, number][]): void {
    this.stopMist();
    if (!spots.length) return;
    const map = this.textures.fogTexture();
    for (let i = 0; i < MIST_COUNT; i++) {
      const [bx, bz] = spots[Math.floor(Math.random() * spots.length)];
      const s = new THREE.Sprite(
        new THREE.SpriteMaterial({
          map,
          color: 0xb9c6cf,
          transparent: true,
          opacity: MIST_OPACITY,
          depthWrite: false,
        }),
      );
      const size = 3.2 + Math.random() * 2.2;
      s.scale.set(size, size * 0.45, 1);
      s.position.set(bx, 0.35, bz);
      s.visible = this.effectsOn;
      this.scene.add(s);
      this.mist.push({ s, bx, bz, seed: Math.random() * 10 });
    }
  }

  private stopMist(): void {
    // One texture shared by every bank: disposed once
    this.mist[0]?.s.material.map?.dispose();
    for (const m of this.mist) {
      this.scene.remove(m.s);
      m.s.material.dispose();
    }
    this.mist = [];
  }

  /** Will-o'-the-wisps (cemetery only): pale green lights hovering over random tiles. */
  private startWisps(spots: [number, number][]): void {
    this.stopWisps();
    if (!spots.length) return;
    this.wispBase = new Float32Array(WISP_COUNT * 3);
    for (let i = 0; i < WISP_COUNT; i++) {
      const [bx, bz] = spots[Math.floor(Math.random() * spots.length)];
      this.wispBase[i * 3] = bx + (Math.random() - 0.5) * this.sx;
      this.wispBase[i * 3 + 1] = 0.5 + Math.random() * 1.3;
      this.wispBase[i * 3 + 2] = bz + (Math.random() - 0.5) * this.sz;
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.BufferAttribute(this.wispBase.slice(), 3));
    const mat = new THREE.PointsMaterial({
      map: this.textures.snowTexture(),
      color: 0x8dffc0,
      size: 0.26,
      transparent: true,
      opacity: 0.85,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      sizeAttenuation: true,
    });
    this.wisps = new THREE.Points(geo, mat);
    this.wisps.frustumCulled = false;
    this.wisps.visible = this.effectsOn;
    this.scene.add(this.wisps);
  }

  private stopWisps(): void {
    if (!this.wisps) return;
    this.scene.remove(this.wisps);
    this.wisps.geometry.dispose();
    const mat = this.wisps.material as THREE.PointsMaterial;
    mat.map?.dispose();
    mat.dispose();
    this.wisps = null;
    this.wispBase = null;
  }

  /** Lamp lights (cemetery only): a warm point light and a glow on the first few flames. */
  private startGraveLights(flames: THREE.Vector3[]): void {
    this.stopGraveLights();
    for (const at of flames.slice(0, CEMETERY_LIGHTS_MAX)) {
      const light = new THREE.PointLight(
        0xffb060,
        this.effectsOn ? CEMETERY_LIGHT_INTENSITY : 0,
        6,
      );
      light.position.copy(at);
      const glow = new THREE.Sprite(
        new THREE.SpriteMaterial({
          map: this.textures.dustTexture(),
          color: 0xffc070,
          transparent: true,
          opacity: 0.8,
          depthWrite: false,
          blending: THREE.AdditiveBlending,
        }),
      );
      glow.scale.setScalar(0.6);
      glow.position.copy(at);
      glow.visible = this.effectsOn;
      this.scene.add(light, glow);
      this.graveLights.push({ light, glow, seed: Math.random() * 10 });
    }
  }

  private stopGraveLights(): void {
    for (const l of this.graveLights) {
      this.scene.remove(l.light, l.glow);
      l.light.dispose();
      // The glow's texture is the shared dust texture, released in destroy()
      l.glow.material.dispose();
    }
    this.graveLights = [];
  }

  /** Cemetery ambience per frame: the mist drifts, the wisps hover and pulse, the lamps flicker. */
  private updateCemeteryAmbience(t: number): void {
    for (const m of this.mist) {
      m.s.position.x = m.bx + Math.sin(t * 0.12 + m.seed) * 1.6;
      m.s.position.z = m.bz + Math.cos(t * 0.09 + m.seed * 1.7) * 1.1;
      m.s.material.opacity = MIST_OPACITY * (0.7 + 0.3 * Math.sin(t * 0.4 + m.seed));
    }
    if (this.wisps && this.wispBase) {
      const attr = this.wisps.geometry.getAttribute('position') as THREE.BufferAttribute;
      const arr = attr.array as Float32Array;
      for (let i = 0; i < WISP_COUNT; i++) {
        const j = i * 3;
        arr[j] = this.wispBase[j] + Math.sin(t * 0.5 + i * 1.3) * 0.5;
        arr[j + 1] = this.wispBase[j + 1] + Math.sin(t * 0.9 + i * 2.1) * 0.25;
        arr[j + 2] = this.wispBase[j + 2] + Math.cos(t * 0.4 + i * 1.9) * 0.5;
      }
      attr.needsUpdate = true;
      (this.wisps.material as THREE.PointsMaterial).opacity = 0.65 + 0.2 * Math.sin(t * 1.3);
    }
    for (const l of this.graveLights) {
      // Two out-of-phase sines read as a candle flicker without per-frame randomness
      const k = 0.85 + 0.1 * Math.sin(t * 9 + l.seed) + 0.05 * Math.sin(t * 23 + l.seed * 3);
      l.light.intensity = CEMETERY_LIGHT_INTENSITY * k;
      l.glow.scale.setScalar(0.6 * k);
    }
  }

  /** Brings a space kit model to the hexagon pack's scale (on top of the layout's own `s`). */
  private normalizeSpaceProp(g: THREE.Group, model: string): void {
    g.scale.multiplyScalar(SPACE_SCALE[model] ?? 0.2);
    g.position.y += (SPACE_LIFT[model] ?? 0) * g.scale.x;
    // The kit's rocks are Mars-brown: moon rock is gray (big ring rocks a shade darker)
    if (model.includes('/rock_large_')) this.sand(g, 0x7c7f8a, true);
    else if (model.includes('/rock_')) this.sand(g, 0x9a9ca6, true);
  }

  /**
   * Takes a group of cloned kit models out of the scene. Clones share their geometry (and the
   * materials they did not tint) with the asset cache, which frees those itself, so only the
   * materials this service cloned (`userData.ownedByWorld`) are disposed here.
   */
  private disposeGroup(group: THREE.Group | null): void {
    if (!group) return;
    this.scene.remove(group);
    const owned = new Set<THREE.Material>();
    group.traverse(obj => {
      const mesh = obj as THREE.Mesh;
      if (!mesh.isMesh) return;
      const mats = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
      for (const m of mats) {
        if (m?.userData['ownedByWorld']) owned.add(m);
      }
    });
    owned.forEach(m => m.dispose());
  }

  /**
   * Outside the store the skyline frames the horizon; inside, the apartment does. Both are
   * ambience, so the X key (effects off) hides them.
   */
  private applyJapanVisibility(): void {
    this.applyJapanEffectsState(this.effectsOn);
  }

  /**
   * Opens, locks or marks complete the portals of the island's zones (HU-58) with the student's
   * progress. A portal whose state changes is rebuilt in place; a zone missing stays as it is.
   * @param states state of each zone's portal, by zone id
   */
  setPortalStates(states: ReadonlyMap<string, PortalState>): void {
    for (const [zoneId, portal] of this.portals) {
      const state = states.get(zoneId);
      if (!state || state === portal.state) continue;
      portal.dispose();
      this.portals.set(zoneId, this.buildPortalAt(portal.spot, state));
    }
  }

  /**
   * Tells the world what each content node holds (a video, a file, a link or an HTML page), so the
   * icon above its building says it. Icons already drawn change in place; the ones drawn later read
   * the map from here. A node that is not in the map keeps the icon its own type gives it.
   * @param kinds what each content node holds, by node id
   */
  setContentKinds(kinds: ReadonlyMap<string, ContentKind>): void {
    this.contentKinds = kinds;
    for (const [nodeId, icon] of this.contentIcons) {
      const kind = kinds.get(nodeId);
      if (!kind || kind === icon.kind) continue;
      // Its pieces are shared with the other icons of that kind: only the holder's child changes.
      icon.holder.clear();
      icon.holder.add(buildContentIconObject(kind));
      icon.kind = kind;
    }
  }

  /**
   * Marks the nodes with their result: a challenge tower with its attempt (passed or failed) and
   * a content node (chest) once read (passed). A node that is not in the map has no mark. Marks
   * are built once the layout is up and follow the map.
   * @param states result of each node, by node id
   */
  setNodeStates(states: ReadonlyMap<string, TowerMarkState>): void {
    // A mark is new when its result changed once the island had settled, which is decided here and
    // not when its model arrives: a slow load must not make the old results play the entrance.
    if (performance.now() > this.nodeMarksSettleAt) {
      for (const id of changedStates(this.nodeMarkStates, states)) this.nodeMarksToAnimate.add(id);
    }
    this.nodeMarkStates = new Map(states);
    void this.syncNodeMarks();
  }

  private async syncNodeMarks(): Promise<void> {
    const generation = this.nodeMarkGeneration;
    for (const [id, mark] of [...this.nodeMarks]) {
      if (this.nodeMarkStates.get(id) === mark.state && this.nodeSpots.has(id)) continue;
      this.removeNodeMark(id, mark);
    }
    // The models of every state in use are read together, not node by node
    const pending = new Set<TowerMarkState>();
    for (const [id, state] of this.nodeMarkStates) {
      if (this.nodeSpots.has(id) && !this.nodeMarks.has(id)) pending.add(state);
    }
    const loaded = new Map<TowerMarkState, Promise<TowerMarkModels | null>>();
    for (const state of pending) loaded.set(state, this.loadNodeMarkModels(state));
    for (const [id, state] of this.nodeMarkStates) {
      const spot = this.nodeSpots.get(id);
      if (!spot || this.nodeMarks.has(id)) continue;
      const models = await loaded.get(state);
      const stale =
        this.isDestroyed ||
        generation !== this.nodeMarkGeneration ||
        this.nodeMarkStates.get(id) !== state ||
        this.nodeMarks.has(id);
      if (!models || stale) continue;
      const unit = spot.unit;
      // The halo follows the silhouette of the node, always outside of it. Sizes come from the tile
      // width, so every node gets the same line.
      const perUnit = this.sx / unit;
      const outline = footprintOutline(
        spot.model,
        { x: spot.x, z: spot.z },
        spot.rotY,
        unit,
        HALO_SHARE.margin * perUnit,
        spot.content ? 0.5 : 1,
      );
      const mark = createTowerMark(state, models, {
        unit,
        signHeight: (spot.signY - this.groundY(spot.x, spot.z)) / unit,
        animate: this.nodeMarksToAnimate.delete(id),
        reducedMotion: this.reducedMotion,
        halo: outline && {
          points: outline.points,
          width: HALO_SHARE.width * perUnit,
          dash: HALO_SHARE.dash * perUnit,
          gap: HALO_SHARE.gap * perUnit,
        },
        // The props stand clear of the building, whatever its size
        clearance: (outline?.radius ?? spot.half / unit) + 0.5,
      });
      mark.group.position.set(spot.x, this.groundY(spot.x, spot.z) + 0.05, spot.z);
      mark.group.rotation.y = spot.rotY;
      this.scene.add(mark.group);
      this.nodeMarks.set(id, mark);
      // The cyberpunk skyline animates the materials of its towers: those keep their own look
      if (state === 'failed' && this.biome !== 'cyberpunk') tintTower(spot.model, true);
    }
  }

  private async loadNodeMarkModels(state: TowerMarkState): Promise<TowerMarkModels | null> {
    const models: TowerMarkModels = {};
    try {
      await Promise.all(
        TOWER_MARK_MODELS_BY_STATE[state].map(async key => {
          models[key] = await this.assets.load(TOWER_MARK_MODELS[key]);
        }),
      );
    } catch (error: unknown) {
      if (!isAssetLoadCancelled(error)) this.logger.warn('Could not load the tower marks', error);
      return null;
    }
    return models;
  }

  private removeNodeMark(id: string, mark: TowerMark): void {
    this.scene.remove(mark.group);
    mark.dispose();
    this.nodeMarks.delete(id);
    const spot = this.nodeSpots.get(id);
    if (spot && mark.state === 'failed') tintTower(spot.model, false);
  }

  private clearNodeMarks(): void {
    this.nodeMarkGeneration++;
    this.nodeMarksToAnimate.clear();
    for (const [id, mark] of [...this.nodeMarks]) this.removeNodeMark(id, mark);
  }

  /** The portals of the layout, after dropping the ones of a previous island. */
  private placePortals(layout: WorldLayout): void {
    this.disposePortals();
    for (const spot of layout.portals ?? []) {
      this.portals.set(spot.zoneId, this.buildPortalAt(spot, 'open'));
    }
  }

  /** Takes every zone portal out of the scene and releases its GPU resources. */
  private disposePortals(): void {
    // Absent on a world torn down before it was built (specs build it without the constructor)
    if (!this.portals) return;
    for (const portal of this.portals.values()) portal.dispose();
    this.portals.clear();
    this.lastNearPortalId = null;
  }

  private buildPortalAt(spot: PortalPlaced, state: PortalState): PlacedPortal {
    const { group, core, update, dispose } = buildPortal(state, this.biome);
    const portalTop = new THREE.Box3().setFromObject(group).max.y;
    group.name = `zone-portal:${spot.zoneId}`;
    const [x, z] = this.ax(spot.q, spot.r);
    group.position.set(x, this.groundY(x, z), z);
    group.rotation.y = spot.rotY;
    // The portal's size is made for the archipelago; on the island it stands about a tile tall
    group.scale.setScalar(this.sx * 0.6);
    // The way back to the unit reads as a return, not as one more zone
    const label = portalLabel(spot.back ? `↩ ${spot.title}` : spot.title, state);
    label.position.set(0, portalTop + 1, 0);
    group.add(label);
    this.scene.add(group);
    return { spot, group, core, update, dispose, state, label, portalTop };
  }

  /** Keep the underline a fixed number of screen pixels above the portal in every camera view. */
  private updatePortalLabelPosition(portal: PlacedPortal): void {
    const camera = this.camController?.camera;
    const canvas = this.renderer?.domElement;
    if (!camera || !canvas || canvas.clientHeight === 0) return;

    portal.group.updateWorldMatrix(true, false);
    camera.updateWorldMatrix(true, false);
    const portalTopWorld = portal.group.localToWorld(new THREE.Vector3(0, portal.portalTop, 0));
    const portalTopNdc = portalTopWorld.clone().project(camera);
    if (portalTopNdc.z < -1 || portalTopNdc.z > 1) {
      portal.label.visible = false;
      return;
    }
    portal.label.visible = true;

    // The label's visible decoration ends around 176 of 192 texture pixels. Move its center up
    // by that projected inset plus an 18px gap, then convert the target screen point back to world.
    const onePixelWorld = new THREE.Vector3(
      portalTopNdc.x,
      portalTopNdc.y + 2 / canvas.clientHeight,
      portalTopNdc.z,
    )
      .unproject(camera)
      .distanceTo(portalTopWorld);
    if (onePixelWorld === 0) return;

    const worldScale = portal.group.getWorldScale(new THREE.Vector3()).y;
    const labelInsetRatio: unknown = portal.label.userData['labelVisibleBottomInsetRatio'];
    const visibleBottomInsetRatio =
      typeof labelInsetRatio === 'number' ? labelInsetRatio : (176 - 96) / 192;
    const visibleBottomInset = visibleBottomInsetRatio * portal.label.scale.y * worldScale;
    const centerOffsetPixels = visibleBottomInset / onePixelWorld + 18;
    const targetWorld = new THREE.Vector3(
      portalTopNdc.x,
      portalTopNdc.y + (2 * centerOffsetPixels) / canvas.clientHeight,
      portalTopNdc.z,
    ).unproject(camera);
    portal.label.position.copy(portal.group.worldToLocal(targetWorld));
  }

  /** Scale a character's model is fitted to (`undefined`: the rig is already at its own size). */
  private npcBaseScale(kind: NpcKind, model: string): number | undefined {
    if (isJapanProp(model)) return japanFitOf(model).s;
    return kind === 'adventurer' ? undefined : NPC_SCALE[kind];
  }

  /**
   * Toggles the immersive meadow surroundings (distant hexagonal archipelago,
   * open lake, atmospheric fog, and sky lighting) on when effects are enabled,
   * or reverts to the tabletop role-playing board aesthetic when effects are off.
   */
  private applyMeadowEffectsState(on: boolean): void {
    if (this.biome !== 'meadow' || this.currentTheme !== 'tabletop') return;
    if (this.environmentGroup) this.environmentGroup.visible = !on;
    if (this.meadowSceneryGroup) this.meadowSceneryGroup.visible = on;
    if (this.meadowCloudsGroup) this.meadowCloudsGroup.visible = on;
    if (this.ocean) this.ocean.mesh.visible = on;
    for (const c of this.clouds) c.visible = on;

    if (on) {
      const { radius: islandR } = this.islandBounds();
      this.scene.background = new THREE.Color(BIOME_STYLE.meadow.sky);
      this.scene.fog = new THREE.Fog(
        BIOME_STYLE.meadow.sky,
        Math.max(60, islandR * 1.5),
        Math.max(160, islandR * 4),
      );
      if (this.hemiLight) {
        this.hemiLight.color.setHex(0xbfe6ff);
        this.hemiLight.groundColor.setHex(BIOME_STYLE.meadow.hemiGround);
        this.hemiLight.intensity = 1.15;
      }
      if (this.dirLight) {
        this.dirLight.color.setHex(0xfffaed);
        this.dirLight.intensity = 1.7;
      }
      if (this.accentLight1) this.accentLight1.visible = false;
      if (this.accentLight2) this.accentLight2.visible = false;
    } else {
      this.applyTabletopLighting();
    }
  }

  /** Reverts the scene background, fog, and lighting to the warm tabletop store aesthetic. */
  private applyTabletopLighting(): void {
    this.applyRoomLighting('tabletop');
  }

  /** Build cosmetic geometry/FX once, only when the loaded world first requests FX ON. */
  private ensureCemeteryScenery(): void {
    if (this.cemeteryScenery || !this.cemeterySceneReady || !this.layout) return;
    const layout = this.layout;
    const land = [...layout.tiles, ...layout.roads, ...layout.islets].map(t => {
      const [x, z] = this.ax(t.q, t.r);
      return { x, z };
    });
    this.cemeteryScenery = buildCemeteryScenery(land, this.sx);
    this.scene.add(this.cemeteryScenery.group);
    this.startMist(
      this.cemeteryScenery.placements.filter(p => p.kind === 'graveyard').map(p => [p.x, p.z]),
    );
    this.startWisps(layout.tiles.map(t => this.ax(t.q, t.r)));
    this.startGraveLights(this.cemeteryFlames);
  }

  /** FX off keeps the original board and cemetery tint. FX on replaces room surfaces and silhouettes. */
  private applyCemeteryEffectsState(on: boolean): void {
    if (this.biome !== 'cemetery') return;
    if (on) this.ensureCemeteryScenery();
    const immersive = on && this.cemeteryScenery !== null;
    if (this.environmentGroup) this.environmentGroup.visible = !immersive;
    if (this.cemeteryScenery) this.cemeteryScenery.group.visible = immersive;
    for (const ridge of this.cemeteryTabletopRidge) ridge.visible = !immersive;
    if (!immersive) {
      this.applyRoomLighting(this.currentTheme);
      this.scene.fog?.color.setHex(BIOME_STYLE.cemetery.sky);
      this.hemiLight?.groundColor.setHex(BIOME_STYLE.cemetery.hemiGround);
      return;
    }
    const atmosphere = CEMETERY_ATMOSPHERE;
    // Room textures remain owned by their caches until destroy(), so FX OFF can reuse them.
    this.scene.background = this.cemeterySkyColor;
    if (this.scene.fog instanceof THREE.Fog) {
      this.scene.fog.color.setHex(atmosphere.sky);
      this.scene.fog.near = atmosphere.fogNear;
      this.scene.fog.far = atmosphere.fogFar;
    } else {
      this.scene.fog = new THREE.Fog(atmosphere.sky, atmosphere.fogNear, atmosphere.fogFar);
    }
    if (this.renderer) {
      this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
      this.renderer.toneMappingExposure = 1.15;
    }
    if (this.hemiLight) {
      this.hemiLight.color.setHex(0xbdd9ef);
      this.hemiLight.groundColor.setHex(atmosphere.ground);
      this.hemiLight.intensity = 1.65;
    }
    if (this.dirLight) {
      this.dirLight.color.setHex(0xc2d9f0);
      this.dirLight.intensity = 2.1;
    }
    if (this.accentLight1) this.accentLight1.visible = false;
    if (this.accentLight2) this.accentLight2.visible = false;
  }

  /** True when the active biome draws an animated or custom sky that should not be covered by room textures. */
  private hasActiveImmersiveSky(): boolean {
    if (!this.effectsOn) return false;
    if (this.biome === 'lava') return this.lavaScenery !== null;
    if (this.biome === 'snow') return this.snowScenery !== null;
    if (this.biome === 'cemetery') return this.cemeteryScenery !== null;
    if (this.biome === 'meadow') return this.currentTheme === 'tabletop';
    return IMMERSIVE_SKY_BIOMES.has(this.biome);
  }

  private applyRoomLighting(theme: EnvironmentTheme): void {
    const arcade = theme === 'arcade';
    if (this.renderer) {
      this.renderer.toneMapping = THREE.NoToneMapping;
      this.renderer.toneMappingExposure = 1;
    }
    this.scene.background =
      (arcade ? this.arcadeBg : this.tabletopBg) ?? new THREE.Color(arcade ? 0x0f0b1a : 0x231610);
    this.scene.fog = new THREE.Fog(
      arcade ? 0x0f0b1a : 0x231610,
      arcade ? 40 : 50,
      arcade ? 120 : 130,
    );
    if (this.hemiLight) {
      this.hemiLight.color.setHex(arcade ? 0xd8b4fe : 0xfff1e0);
      this.hemiLight.groundColor.setHex(arcade ? 0x1e1b4b : 0x3d271d);
      this.hemiLight.intensity = arcade ? 0.9 : 1.1;
    }
    if (this.dirLight) {
      this.dirLight.color.setHex(arcade ? 0xf8fafc : 0xffedd5);
      this.dirLight.intensity = arcade ? 1.4 : 1.8;
    }
    if (this.accentLight1) {
      this.accentLight1.position.set(arcade ? -15 : 0, arcade ? 12 : 15, arcade ? 10 : 0);
      this.accentLight1.color.setHex(arcade ? 0x06b6d4 : 0xf59e0b);
      this.accentLight1.intensity = arcade ? 2.2 : 0.6;
      this.accentLight1.distance = 70;
      this.accentLight1.visible = true;
    }
    if (this.accentLight2) {
      if (arcade) {
        this.accentLight2.position.set(15, 12, 10);
        this.accentLight2.color.setHex(0xec4899);
        this.accentLight2.intensity = 2.2;
        this.accentLight2.distance = 70;
      }
      this.accentLight2.visible = arcade;
    }
  }

  /**
   * Tears down the meadow peripheral satellite islands, disposing groups and meshes,
   * and increments the generation counter to invalidate any pending asynchronous builds.
   */
  private resetMeadowScenery(): void {
    this.meadowGeneration++;
    if (this.meadowSceneryGroup) {
      this.scene.remove(this.meadowSceneryGroup);
      this.disposeGroup(this.meadowSceneryGroup);
      this.meadowSceneryGroup = null;
    }
  }

  /** Tears down meadow sky clouds and frees their group and mesh resources. */
  private stopMeadowClouds(): void {
    if (this.meadowCloudsGroup) {
      for (const child of this.meadowCloudsGroup.children) {
        const idx = this.clouds.indexOf(child);
        if (idx !== -1) {
          this.clouds.splice(idx, 1);
        }
      }
      this.disposeGroup(this.meadowCloudsGroup);
      this.meadowCloudsGroup = null;
    }
  }

  /**
   * Asynchronously constructs the peripheral hexagonal satellite islands surrounding the main meadow board.
   */
  private async buildMeadowSurroundings(
    cx: number,
    cz: number,
    islandRadius: number,
  ): Promise<THREE.Group> {
    const group = new THREE.Group();
    if (this.layout?.city) return group;
    group.position.set(cx, 0, cz);

    const sx = this.sx || 1.732;
    const sz = this.sz || 1.5;

    const enableShadows = (obj: THREE.Object3D): void => {
      obj.traverse(c => {
        if ((c as THREE.Mesh).isMesh) {
          c.castShadow = true;
          c.receiveShadow = true;
        }
      });
    };

    const localCoord = (dq: number, dr: number): [number, number] => [sx * (dq + dr / 2), sz * dr];

    interface IslandTileDef {
      dq: number;
      dr: number;
      decor?: {
        model: string;
        scale?: number;
        rotY?: number;
      };
    }

    interface SatelliteIslandDef {
      name: string;
      angle: number;
      dist: number;
      tiles: IslandTileDef[];
    }

    const P = `${G}/decoration/nature`;
    const B = `${G}/buildings/blue`;

    const SATELLITE_ISLANDS: SatelliteIslandDef[] = [
      // 1. Watchtower and Forest Island (East / Southeast - 14 contiguous hexagons)
      {
        name: 'TowerIsland',
        angle: 0.45,
        dist: Math.max(26, islandRadius + 18),
        tiles: [
          // Central core and ring 1 (7)
          {
            dq: 0,
            dr: 0,
            decor: { model: `${B}/building_tower_A_blue.gltf`, scale: 0.85, rotY: 0.2 },
          },
          { dq: 1, dr: 0 },
          { dq: 1, dr: -1, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.1, rotY: 1.4 } },
          { dq: 0, dr: -1 },
          { dq: -1, dr: 0, decor: { model: `${P}/tree_single_B.gltf`, scale: 1.15, rotY: 0.9 } },
          { dq: -1, dr: 1 },
          { dq: 0, dr: 1, decor: { model: `${P}/rock_single_B.gltf`, scale: 1.2, rotY: 2.5 } },
          // Eastern lobe (7)
          { dq: 2, dr: 0 },
          { dq: 2, dr: -1, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.05, rotY: 0.7 } },
          { dq: 2, dr: -2, decor: { model: `${P}/tree_single_A.gltf`, scale: 1.2, rotY: 2.1 } },
          { dq: 1, dr: -2 },
          { dq: 0, dr: -2, decor: { model: `${P}/rock_single_A.gltf`, scale: 1.1, rotY: 1.6 } },
          { dq: 2, dr: 1, decor: { model: `${P}/rock_single_B.gltf`, scale: 1.15, rotY: 0.4 } },
          { dq: 1, dr: 1 },
        ],
      },
      // 2. Medieval Windmill and Meadow Island (Northwest - 12 contiguous hexagons)
      {
        name: 'WindmillIsland',
        angle: -2.35,
        dist: Math.max(28, islandRadius + 20),
        tiles: [
          // Central core (7)
          {
            dq: 0,
            dr: 0,
            decor: { model: `${B}/building_windmill_blue.gltf`, scale: 0.85, rotY: 1.2 },
          },
          { dq: 1, dr: 0, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.1, rotY: 0.5 } },
          { dq: 1, dr: -1 },
          { dq: 0, dr: -1, decor: { model: `${P}/tree_single_A.gltf`, scale: 1.2, rotY: 2.1 } },
          { dq: -1, dr: 0 },
          { dq: -1, dr: 1 },
          { dq: 0, dr: 1 },
          // Western lobe (5)
          { dq: -2, dr: 0 },
          { dq: -2, dr: 1, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.05, rotY: 2.8 } },
          { dq: -1, dr: 2 },
          { dq: 0, dr: 2, decor: { model: `${P}/rock_single_B.gltf`, scale: 1.15, rotY: 1.9 } },
          { dq: -2, dr: 2, decor: { model: `${P}/rock_single_A.gltf`, scale: 1.1, rotY: 0.8 } },
        ],
      },
      // 3. Northern Mountain Range Island (Distant north - 19 contiguous hexagons)
      {
        name: 'DistantMountainIsland',
        angle: -1.55,
        dist: Math.max(38, islandRadius + 28),
        tiles: [
          // Center (1)
          {
            dq: 0,
            dr: 0,
            decor: { model: `${P}/mountain_B_grass_trees.gltf`, scale: 1.45, rotY: 0.3 },
          },
          // Ring 1 (6)
          { dq: 1, dr: 0 },
          { dq: 1, dr: -1, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.15, rotY: 1.1 } },
          { dq: 0, dr: -1 },
          { dq: -1, dr: 0 },
          { dq: -1, dr: 1 },
          { dq: 0, dr: 1 },
          // Ring 2 (12)
          { dq: 2, dr: 0 },
          { dq: 2, dr: -1, decor: { model: `${P}/rock_single_A.gltf`, scale: 1.2, rotY: 1.3 } },
          { dq: 2, dr: -2 },
          { dq: 1, dr: -2 },
          { dq: 0, dr: -2 },
          {
            dq: -1,
            dr: -1,
            decor: { model: `${P}/mountain_A_grass.gltf`, scale: 1.25, rotY: 1.7 },
          },
          { dq: -2, dr: 0 },
          { dq: -2, dr: 1, decor: { model: `${P}/tree_single_A.gltf`, scale: 1.2, rotY: 2.7 } },
          { dq: -2, dr: 2, decor: { model: `${P}/rock_single_B.gltf`, scale: 1.2, rotY: 0.5 } },
          { dq: -1, dr: 2 },
          { dq: 0, dr: 2, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.1, rotY: 2.4 } },
          { dq: 1, dr: 1, decor: { model: `${P}/tree_single_B.gltf`, scale: 1.2, rotY: 1.8 } },
        ],
      },
      // 4. Forest and Coastal Sanctuary Island (West - 10 contiguous hexagons)
      {
        name: 'SanctuaryIsland',
        angle: 2.85,
        dist: Math.max(25, islandRadius + 17),
        tiles: [
          {
            dq: 0,
            dr: 0,
            decor: { model: `${P}/mountain_C_grass_trees.gltf`, scale: 1.25, rotY: 1.0 },
          },
          { dq: 1, dr: 0, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.15, rotY: 0.8 } },
          { dq: 0, dr: 1, decor: { model: `${P}/tree_single_B.gltf`, scale: 1.15, rotY: 2.2 } },
          { dq: -1, dr: 0 },
          { dq: -1, dr: 1 },
          { dq: 0, dr: -1, decor: { model: `${P}/rock_single_A.gltf`, scale: 1.2, rotY: 1.5 } },
          { dq: 1, dr: -1 },
          { dq: -2, dr: 1 },
          { dq: -2, dr: 2, decor: { model: `${P}/tree_single_A.gltf`, scale: 1.2, rotY: 1.9 } },
          { dq: -1, dr: 2, decor: { model: `${P}/rock_single_B.gltf`, scale: 1.1, rotY: 0.4 } },
        ],
      },
      // 5. Meadow Bay Lake Island (Southwest - 8 contiguous hexagons)
      {
        name: 'MeadowBayIsland',
        angle: 1.75,
        dist: Math.max(27, islandRadius + 19),
        tiles: [
          { dq: 0, dr: 0, decor: { model: `${P}/trees_A_medium.gltf`, scale: 1.25, rotY: 0.8 } },
          { dq: 1, dr: 0, decor: { model: `${P}/tree_single_A.gltf`, scale: 1.2, rotY: 2.4 } },
          { dq: 0, dr: 1, decor: { model: `${P}/rock_single_A.gltf`, scale: 1.2, rotY: 1.1 } },
          { dq: -1, dr: 0, decor: { model: `${P}/tree_single_B.gltf`, scale: 1.2, rotY: 1.5 } },
          { dq: -1, dr: 1 },
          { dq: 0, dr: -1 },
          { dq: 1, dr: -1 },
          { dq: 0, dr: 2, decor: { model: `${P}/rock_single_B.gltf`, scale: 1.1, rotY: 2.9 } },
        ],
      },
    ];

    const footprint = this.environmentFootprint();
    const anchors = footprint.land.length ? footprint.anchors(8, 28, 8) : null;
    const islands = anchors
      ? anchors.map((anchor, i) => ({
          ...SATELLITE_ISLANDS[i % SATELLITE_ISLANDS.length],
          anchor,
          index: i,
        }))
      : SATELLITE_ISLANDS.map((isl, i) => ({ ...isl, anchor: null, index: i }));
    await Promise.all(
      islands.map(async isl => {
        const islandGroup = new THREE.Group();
        islandGroup.name =
          isl.index < SATELLITE_ISLANDS.length ? isl.name : `${isl.name}-${isl.index}`;
        islandGroup.position.set(
          isl.anchor ? isl.anchor.x - cx : Math.cos(isl.angle) * isl.dist,
          0,
          isl.anchor ? isl.anchor.z - cz : Math.sin(isl.angle) * isl.dist,
        );

        await Promise.all(
          isl.tiles.map(async t => {
            const [lx, lz] = localCoord(t.dq, t.dr);

            // 1. Base hex grass tile naturally sitting in water at y = 0
            const hex = await this.assets.load(TILE_GRASS);
            hex.position.set(lx, 0, lz);
            enableShadows(hex);
            islandGroup.add(hex);

            // 2. Prop / structure securely mounted on top of the hex at y = 0
            if (t.decor) {
              const prop = await this.assets.load(t.decor.model);
              prop.position.set(lx, 0, lz);
              if (t.decor.rotY) prop.rotation.y = t.decor.rotY;
              if (t.decor.scale) prop.scale.setScalar(t.decor.scale);
              enableShadows(prop);
              islandGroup.add(prop);
            }
          }),
        );

        group.add(islandGroup);
      }),
    );

    return group;
  }

  /**
   * Back to "outside the store, no Japan scenery": the skyline and the apartment of a previous
   * world must not leak into the next one, and a build still in flight finds `inStore` off.
   */
  private resetJapanState(): void {
    this.japanSceneryFailed = false;
    this.japanScenery?.dispose();
    this.japanScenery = null;
    this.japanCityGroup = null;
    this.japanTabletopRidge = [];
    this.disposeGroup(this.japanApartmentGroup);
    this.japanApartmentGroup = null;
    this.apartmentBuildPromise = null;
    this.inStore = false;
    this.lastNearMarketId = null;
  }

  /** Brings a Japan kit model to the hexagon pack's scale (on top of the layout's own `s`). */
  private normalizeJapanProp(g: THREE.Group, model: string): void {
    const fit = japanFitOf(model);
    if (fit.childOffset) {
      for (const c of g.children) {
        c.position.x += fit.childOffset.x;
        c.position.z += fit.childOffset.z;
      }
    }
    g.scale.multiplyScalar(fit.s);
    g.position.y += fit.lift * g.scale.x;
  }

  /** Builds the asset-independent Japanese coast, gardens and Fuji outside the board. */
  private addDistantCities(
    cx: number,
    cz: number,
    islandR: number,
    tiles: readonly { x: number; z: number; q?: number; r?: number }[] = [],
    land: readonly { x: number; z: number; radius: number }[] = [],
  ): Promise<void> {
    this.japanScenery?.dispose();
    this.japanScenery = null;
    this.japanCityGroup = null;
    if (this.isDestroyed || this.biome !== 'japan' || (this.layout?.city && !this.layout.terrain))
      return Promise.resolve();
    try {
      const scenery = buildJapanScenery(
        cx,
        cz,
        islandR,
        tiles,
        this.sx,
        land,
        Boolean(this.layout?.terrain),
      );
      this.japanScenery = scenery;
      this.japanCityGroup = scenery.group;
      this.scene.add(scenery.group);
      this.japanSceneryFailed = false;
    } catch (error) {
      this.japanSceneryFailed = true;
      this.logger.error('Failed to build Japan scenery; keeping the tabletop environment', error);
    }
    this.applyJapanVisibility();
    return Promise.resolve();
  }

  /** Proximity only offers entry; walking by the market never enters an interior. */
  private updateMarketProximity(market: ModulePlaced | null): void {
    const marketId = market?.moduleId ?? null;
    if (marketId === this.lastNearMarketId) return;
    this.lastNearMarketId = marketId;
    this.ngZone.run(() => this.callbacks?.onNearMarket(market));
  }

  /**
   * Japan apartment store interior: activated only when explicitly entering the store / market.
   * Places apartment.glb as a subtle surrounding architectural backdrop.
   */
  public async setInStore(inStore: boolean): Promise<void> {
    if (this.inStore === inStore) return;
    const previous = this.inStore;
    this.inStore = inStore;
    if (this.biome !== 'japan') return;

    if (inStore) {
      if (!this.japanApartmentGroup) {
        this.apartmentBuildPromise ??= this.buildJapanApartmentEnvironment(this.islandRadius);
        try {
          await this.apartmentBuildPromise;
        } catch (err) {
          if (isAssetLoadCancelled(err)) return;
          this.logger.error('Failed to build the Japan apartment', err);
          // Back to outside; the next entry into a market tries again (the in-flight promise is
          // cleared), so a failing asset is not re-requested on every frame while the player stays
          if (this.inStore === inStore) this.inStore = previous;
          return;
        }
      }
    }
    this.applyJapanVisibility();
  }

  private async buildJapanApartmentEnvironment(islandRadius: number): Promise<void> {
    if (this.japanApartmentGroup) {
      this.disposeGroup(this.japanApartmentGroup);
      this.japanApartmentGroup = null;
    }
    try {
      // `load` already hands back a clone of the cached model
      const apt = await this.assets.load(JAPAN_KIT.apartment);
      if (this.isDestroyed || !this.inStore || this.biome !== 'japan') return;

      const group = new THREE.Group();
      const scale = Math.max(0.18, (islandRadius / 15) * 0.18);
      apt.scale.setScalar(scale);
      apt.position.set(this.islandCenterX, -1.02, this.islandCenterZ);
      group.add(apt);

      this.japanApartmentGroup = group;
      this.scene.add(group);
      this.applyJapanVisibility();
    } finally {
      this.apartmentBuildPromise = null;
    }
  }

  /** Starfield (space only): points over the island; the loop twinkles and turns it on its center. */
  private startStarfield(cx: number, cz: number, islandR: number): void {
    this.stopStarfield();
    const pos = new Float32Array(STAR_COUNT * 3);
    const col = new Float32Array(STAR_COUNT * 3);
    const radius = islandR * 1.3;
    for (let i = 0; i < STAR_COUNT; i++) {
      const a = Math.random() * Math.PI * 2;
      const r = radius * Math.sqrt(Math.random());
      pos[i * 3] = Math.cos(a) * r;
      pos[i * 3 + 1] = 1.5 + Math.random() * 8;
      pos[i * 3 + 2] = Math.sin(a) * r;
      // White with a few blue/yellow stars
      const tint = Math.random();
      col[i * 3] = tint < 0.15 ? 0.7 : 1;
      col[i * 3 + 1] = tint > 0.9 ? 0.9 : 1;
      col[i * 3 + 2] = tint > 0.9 ? 0.6 : 1;
    }
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.BufferAttribute(pos, 3));
    geo.setAttribute('color', new THREE.BufferAttribute(col, 3));
    const mat = new THREE.PointsMaterial({
      map: this.textures.snowTexture(),
      size: 0.22,
      vertexColors: true,
      transparent: true,
      opacity: 0.9,
      depthWrite: false,
      sizeAttenuation: true,
      fog: false,
    });
    this.stars = new THREE.Points(geo, mat);
    this.stars.position.set(cx, 0, cz);
    this.stars.frustumCulled = false;
    this.scene.add(this.stars);
  }

  private stopStarfield(): void {
    if (!this.stars) return;
    this.scene.remove(this.stars);
    this.stars.geometry.dispose();
    const mat = this.stars.material as THREE.PointsMaterial;
    mat.map?.dispose();
    mat.dispose();
    this.stars = null;
  }

  /**
   * Moon sky (space only): a dome with stars, a faint nebula and a Milky Way band, plus the Earth
   * low over the horizon. Both are drawn by shader (no assets) and centered on the camera in the
   * vertex shader, so they never get closer and nothing has to follow the camera. With effects
   * off the dome is the plain background color and the Earth hides.
   */
  private startSpaceSky(): void {
    this.stopSpaceSky();
    this.skyUniforms.uSkyTime.value = 0;
    const sky = new THREE.Mesh(
      new THREE.SphereGeometry(SPACE_SKY_RADIUS, 48, 24),
      new THREE.ShaderMaterial({
        uniforms: this.skyUniforms,
        vertexShader: `
          varying vec3 vDir;
          void main() {
            vDir = normalize(position);
            gl_Position = projectionMatrix * viewMatrix * vec4(cameraPosition + position, 1.0);
          }`,
        fragmentShader: `${SKY_NOISE_GLSL}
          varying vec3 vDir;
          uniform float uSkyTime;
          uniform float uSkyOn;
          float starLayer(vec3 d, float density, float threshold, float size) {
            vec3 p = d * density;
            vec3 cell = floor(p);
            float h = skyHash(cell);
            if (h < threshold) return 0.0;
            vec3 star = cell + 0.5 + (vec3(skyHash(cell + 1.3), skyHash(cell + 2.9), skyHash(cell + 5.1)) - 0.5) * 0.6;
            float twinkle = 0.7 + 0.3 * sin(uSkyTime * (1.0 + h * 2.5) + h * 60.0);
            return (1.0 - smoothstep(0.0, size, length(p - star))) * twinkle;
          }
          void main() {
            vec3 base = vec3(${hexToGlsl(SPACE_SKY_COLOR)});
            vec3 d = normalize(vDir);
            // Milky Way: a soft band around a tilted great circle, with more stars inside it
            float tilt = dot(d, normalize(vec3(0.35, 1.0, 0.25)));
            float band = exp(-tilt * tilt * 22.0);
            float cloud = skyFbm(d * 3.0);
            vec3 nebula = mix(vec3(0.05, 0.02, 0.09), vec3(0.02, 0.05, 0.12), skyFbm(d * 1.7 + 4.0));
            vec3 col = base + nebula * cloud * 0.9 + vec3(0.16, 0.12, 0.22) * band * (0.35 + 0.65 * cloud);
            float stars = starLayer(d, 90.0, 0.93, 0.26) + starLayer(d, 45.0, 0.965, 0.18) * 1.3;
            stars += starLayer(d, 160.0, 0.9, 0.35) * band * 0.8;
            vec3 tint = mix(vec3(0.75, 0.85, 1.0), vec3(1.0, 0.92, 0.8), skyHash(floor(d * 90.0)));
            col += tint * stars;
            gl_FragColor = vec4(mix(base, col, uSkyOn), 1.0);
          }`,
        side: THREE.BackSide,
        depthWrite: false,
        depthTest: false,
        fog: false,
      }),
    );
    sky.renderOrder = -2;
    sky.frustumCulled = false;

    const earth = new THREE.Mesh(
      new THREE.SphereGeometry(EARTH_RADIUS, 64, 32),
      new THREE.ShaderMaterial({
        uniforms: {
          ...this.skyUniforms,
          uCenter: { value: EARTH_DIRECTION.clone().multiplyScalar(EARTH_DISTANCE) },
        },
        vertexShader: `
          uniform vec3 uCenter;
          uniform float uSkyTime;
          varying vec3 vNormal;
          varying vec3 vSurface;
          varying vec3 vView;
          void main() {
            float a = uSkyTime * 0.015;
            mat3 spin = mat3(cos(a), 0.0, -sin(a), 0.0, 1.0, 0.0, sin(a), 0.0, cos(a));
            vSurface = spin * normalize(position);
            vNormal = normalize(position);
            vec3 world = cameraPosition + uCenter + position;
            vView = normalize(cameraPosition - world);
            gl_Position = projectionMatrix * viewMatrix * vec4(world, 1.0);
          }`,
        fragmentShader: `${SKY_NOISE_GLSL}
          varying vec3 vNormal;
          varying vec3 vSurface;
          varying vec3 vView;
          void main() {
            vec3 n = normalize(vNormal);
            vec3 s = normalize(vSurface);
            float land = smoothstep(0.5, 0.56, skyFbm(s * 2.2 + 7.0));
            float ice = smoothstep(0.78, 0.86, abs(s.y));
            vec3 ocean = mix(vec3(0.02, 0.1, 0.32), vec3(0.04, 0.22, 0.5), skyFbm(s * 6.0));
            vec3 ground = mix(vec3(0.16, 0.34, 0.12), vec3(0.45, 0.38, 0.22), skyFbm(s * 5.0 + 3.0));
            vec3 col = mix(mix(ocean, ground, land), vec3(0.92), ice);
            float clouds = smoothstep(0.55, 0.7, skyFbm(s * 4.0 + 11.0));
            col = mix(col, vec3(1.0), clouds * 0.8);
            // Lit from the side: a crescent-like terminator, as seen from the Moon
            float light = smoothstep(-0.15, 0.35, dot(n, normalize(vec3(0.9, 0.35, 0.6))));
            col *= 0.04 + 0.96 * light;
            float rim = pow(1.0 - max(dot(n, vView), 0.0), 3.0);
            col += vec3(0.25, 0.5, 1.0) * rim * (0.25 + 0.75 * light);
            gl_FragColor = vec4(col, 1.0);
          }`,
        depthWrite: false,
        depthTest: false,
        fog: false,
      }),
    );
    earth.renderOrder = -1;
    earth.frustumCulled = false;
    earth.visible = this.effectsOn;

    this.spaceSky = new THREE.Group();
    this.spaceSky.add(sky, earth);
    this.spaceSky.visible = this.effectsOn;
    this.earth = earth;
    this.scene.add(this.spaceSky);
  }

  private stopSpaceSky(): void {
    if (!this.spaceSky) return;
    this.scene.remove(this.spaceSky);
    this.spaceSky.traverse(o => {
      const mesh = o as THREE.Mesh;
      if (!mesh.isMesh) return;
      mesh.geometry.dispose();
      (mesh.material as THREE.Material).dispose();
    });
    this.spaceSky = null;
    this.earth = null;
  }

  /** Planets of the space kit floating around the board (fixed spots, slow spin and bob). */
  private async addPlanets(cx: number, cz: number, islandR: number): Promise<void> {
    this.planets = [];
    for (const [i, p] of SPACE_PLANETS.entries()) {
      const g = await this.assets.load(p.model);
      // Just past the island's edge, so they frame the board without covering the road
      const r = islandR + 5;
      g.position.set(cx + Math.cos(p.angle) * r, p.y, cz + Math.sin(p.angle) * r);
      g.scale.setScalar(p.scale);
      g.visible = this.effectsOn;
      this.scene.add(g);
      this.planets.push({ g, baseY: p.y, spin: p.spin, phase: i * 2.1 });
    }
  }

  /**
   * Toggles between open-water Japanese archipelago (fx: on) and tabletop role-playing board (fx: off).
   */
  private applyJapanEffectsState(on: boolean): void {
    if (this.biome !== 'japan') return;
    // Preserve the playable tabletop even when FX is toggled after a scenery failure.
    on = on && !this.japanSceneryFailed;
    const style = BIOME_STYLE.japan;
    if (this.environmentGroup) this.environmentGroup.visible = !on;
    if (this.ocean) this.ocean.mesh.visible = on;
    if (this.japanCloudGroup) this.japanCloudGroup.visible = on;
    if (this.japanCityGroup) this.japanCityGroup.visible = on && !this.inStore;
    if (this.japanApartmentGroup) this.japanApartmentGroup.visible = on && this.inStore;
    if (this.petals) this.petals.visible = on && !this.inStore;
    for (const ridge of this.japanTabletopRidge) ridge.visible = !on;

    if (on) {
      if (this.renderer) {
        this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
        this.renderer.toneMappingExposure = 1.15;
      }
      if (this.hemiLight) {
        this.hemiLight.color.setHex(0xe6f3ff);
        this.hemiLight.intensity = 1.65;
      }
      if (this.dirLight) {
        this.dirLight.color.setHex(0xffe4bc);
        this.dirLight.intensity = 2.5;
      }
      if (this.accentLight1) this.accentLight1.visible = false;
      if (this.accentLight2) this.accentLight2.visible = false;
      this.scene.background = new THREE.Color(JAPAN_ATMOSPHERE.sky);
      this.scene.fog = new THREE.Fog(
        JAPAN_ATMOSPHERE.sky,
        JAPAN_ATMOSPHERE.fogNear,
        JAPAN_ATMOSPHERE.fogFar,
      );
      this.hemiLight?.groundColor.setHex(style.hemiGround);
    } else {
      if (this.accentLight2) {
        this.accentLight2.distance = 70;
        this.accentLight2.visible = false;
      }
      this.applyRoomLighting(this.currentTheme);
    }
  }

  /**
   * Toggles between deep-space cosmos (fx: on) and tabletop role-playing board (fx: off).
   * In tabletop mode, restores the store/arcade room background and lighting while hiding space sky & planets.
   */
  private applySpaceEffectsState(on: boolean): void {
    if (this.biome !== 'space') return;
    const style = BIOME_STYLE.space;
    if (this.environmentGroup) this.environmentGroup.visible = !on;
    if (this.spaceSky) this.spaceSky.visible = on;
    if (this.stars) this.stars.visible = on;
    for (const p of this.planets) p.g.visible = on;
    this.voidUniforms.uVoidOn.value = on ? 1 : 0;
    this.skyUniforms.uSkyOn.value = on ? 1 : 0;
    if (this.earth) this.earth.visible = on;
    if (!on) for (const d of this.dust) d.s.visible = false;

    if (on) {
      this.scene.background = new THREE.Color(SPACE_SKY_COLOR);
      this.scene.fog = new THREE.Fog(SPACE_SKY_COLOR, 50, 130);
      this.hemiLight?.groundColor.setHex(style.hemiGround);
    } else {
      if (this.accentLight2) {
        this.accentLight2.distance = 70;
        this.accentLight2.visible = false;
      }
      this.applyRoomLighting(this.currentTheme);
    }
  }

  /**
   * Toggles between ruined post-apocalyptic skyline (fx: on) and tabletop role-playing board (fx: off).
   * In tabletop mode, restores the store/arcade room background and warm lighting while hiding the ruined city.
   */
  private applyZombieEffectsState(on: boolean): void {
    if (this.biome !== 'zombie') return;
    const style = BIOME_STYLE.zombie;
    if (this.environmentGroup) this.environmentGroup.visible = !on;

    if (on) {
      this.ensureZombieSkyline();
      if (this.zombieSkyline) this.zombieSkyline.visible = true;
      this.scene.background = new THREE.Color(ZOMBIE_SKY_COLOR);
      const { radius: islandR } = this.islandBounds();
      const radius = islandR + 60;
      this.scene.fog = new THREE.Fog(ZOMBIE_HAZE_COLOR, radius * 0.5, radius * 2.2);
      this.hemiLight?.groundColor.setHex(style.hemiGround);
    } else {
      if (this.zombieSkyline) this.zombieSkyline.visible = false;
      this.applyRoomLighting(this.currentTheme);
    }
  }

  /**
   * Toggles between neon night-city metropolis (fx: on) and tabletop role-playing board (fx: off).
   * In tabletop mode, restores the store/arcade room background and room lighting while hiding skyscraper silhouettes and fog.
   */
  private applyCyberpunkEffectsState(on: boolean): void {
    if (this.biome !== 'cyberpunk') return;
    this.cyberpunkRoadLighting?.setEnabled(on);
    const style = BIOME_STYLE.cyberpunk;
    if (this.environmentGroup) this.environmentGroup.visible = !on;
    if (this.cyberpunkSkylineShell) this.cyberpunkSkylineShell.visible = on;

    if (on) {
      const { cx, cz, radius: islandR } = this.islandBounds();
      const fogNear = Math.max(65, islandR * 2);
      const fogFar = Math.max(180, islandR * 4.5);
      const fog = this.scene.fog as THREE.Fog | null;
      if (fog) {
        fog.color.setHex(style.sky);
        fog.near = fogNear;
        fog.far = fogFar;
      } else this.scene.fog = new THREE.Fog(style.sky, fogNear, fogFar);
      this.hemiLight?.groundColor.setHex(style.hemiGround);

      if (this.renderer) {
        this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
        this.renderer.toneMappingExposure = 1.15;
      }
      if (this.hemiLight) {
        this.hemiLight.color.setHex(0xb6c9ee);
        this.hemiLight.intensity = 1.65;
      }
      if (this.dirLight) {
        this.dirLight.color.setHex(0xd5dcff);
        this.dirLight.intensity = 1.8;
      }
      this.scene.background = new THREE.Color(style.sky);

      // Magenta / cyan rim lights from opposite sides, like neon signage
      if (this.accentLight1) {
        this.accentLight1.position.set(cx - 20, 14, cz + 10);
        this.accentLight1.color.setHex(0x00e5ff);
        this.accentLight1.intensity = 4.5;
        this.accentLight1.distance = 90;
        this.accentLight1.visible = true;
      }
      if (this.accentLight2) {
        this.accentLight2.position.set(cx + 20, 14, cz + 10);
        this.accentLight2.color.setHex(0xff2bd6);
        this.accentLight2.intensity = 4.5;
        this.accentLight2.distance = 90;
        this.accentLight2.visible = true;
      }
    } else {
      if (this.accentLight2) {
        this.accentLight2.distance = 70;
        this.accentLight2.visible = false;
      }
      this.applyRoomLighting(this.currentTheme);
    }
  }

  /**
   * Toggles between open-ocean pirate archipelago (fx: on) and tabletop role-playing board (fx: off).
   * In tabletop mode, restores the store/arcade room background while hiding the ocean, ships and kraken tentacles.
   */
  private applyPirateEffectsState(on: boolean): void {
    if (this.biome !== 'pirate') return;
    const style = BIOME_STYLE.pirate;
    if (this.environmentGroup) this.environmentGroup.visible = !on;
    if (this.ocean) this.ocean.mesh.visible = on;
    for (const ship of this.pirateShips) ship.mesh.visible = on;
    for (const arm of this.pirateTentacles) arm.mesh.visible = on;
    for (const f of this.pirateFoam) {
      if (!on) f.mesh.visible = false;
      else if (f.active) f.mesh.visible = true;
    }
    for (const p of this.piratePrints) {
      if (!on) p.mesh.visible = false;
      else if (p.active) p.mesh.visible = true;
    }

    if (on) {
      this.scene.background = new THREE.Color(style.sky);
      this.scene.fog = new THREE.Fog(style.sky, 50, 130);
      this.hemiLight?.groundColor.setHex(style.hemiGround);
    } else {
      if (this.accentLight2) {
        this.accentLight2.distance = 70;
        this.accentLight2.visible = false;
      }
      this.applyRoomLighting(this.currentTheme);
    }
  }

  /** Initializes the volcano system: lights, smoke, pyroclastic projectiles and sparks. */
  private initVolcanoSystem(
    volcanoTops: {
      x: number;
      y: number;
      z: number;
      r: number;
      uniforms: { uTime: { value: number }; uEruptionIntensity: { value: number } };
    }[],
    smokeTex: THREE.Texture,
  ): void {
    // 1. Smoke columns and point lights at each crater
    for (const v of volcanoTops) {
      for (let i = 0; i < 12; i++) {
        const s = new THREE.Sprite(
          new THREE.SpriteMaterial({
            map: smokeTex,
            color: i < 4 ? 0x3a3a3a : 0x5a5a5a,
            transparent: true,
            opacity: 0.65 - i * 0.02,
            depthWrite: false,
          }),
        );
        const sc = 1.8 + (i % 4) * 0.9;
        s.scale.set(sc, sc * 0.9, 1);
        s.position.set(v.x + (Math.random() - 0.5) * 0.3, v.y, v.z + (Math.random() - 0.5) * 0.3);
        this.scene.add(s);
        this.volcanoSmoke.push({ s, seed: i * 1.3 + v.x, bx: v.x, by: v.y, bz: v.z });
      }

      const light = new THREE.PointLight(0xff4400, 0.6, 9.0, 1.8);
      light.position.set(v.x, v.y + 0.25, v.z);
      this.scene.add(light);

      this.volcanoes.push({
        x: v.x,
        y: v.y,
        z: v.z,
        r: v.r,
        nextEruption: 2.0 + Math.random() * 2.5,
        isErupting: false,
        burstTimer: 0,
        burstDuration: 1.8,
        light,
        uniforms: v.uniforms,
      });
    }

    // 2. Pool of lava bombs (ballistic low-poly rock fragments)
    const BOMB_COUNT = 24;
    this.bombGeo = new THREE.DodecahedronGeometry(0.13, 0);
    this.bombMat = new THREE.MeshStandardMaterial({
      color: 0x1f0e08,
      emissive: 0xff3b00,
      emissiveIntensity: 2.4,
      roughness: 0.7,
      metalness: 0.1,
      flatShading: true,
    });

    for (let i = 0; i < BOMB_COUNT; i++) {
      const mesh = new THREE.Mesh(this.bombGeo, this.bombMat);
      mesh.visible = false;
      this.scene.add(mesh);
      this.lavaBombs.push({
        mesh,
        active: false,
        vx: 0,
        vy: 0,
        vz: 0,
        rotVx: 0,
        rotVy: 0,
        rotVz: 0,
        life: 0,
        maxLife: 2,
        baseScale: 1,
      });
    }

    // 3. Incandescent eruption spark system
    const SPARK_COUNT = 50;
    const sparkPos = new Float32Array(SPARK_COUNT * 3);
    this.sparkVel = new Float32Array(SPARK_COUNT * 3);
    this.sparkLife = new Float32Array(SPARK_COUNT * 2);

    for (let i = 0; i < SPARK_COUNT; i++) {
      sparkPos[i * 3 + 1] = -999;
      this.sparkLife[i * 2] = 1;
      this.sparkLife[i * 2 + 1] = 1;
    }

    const sparkGeo = new THREE.BufferGeometry();
    sparkGeo.setAttribute('position', new THREE.BufferAttribute(sparkPos, 3));
    const sparkMat = new THREE.PointsMaterial({
      map: this.textures.sparkTexture(),
      size: 0.42,
      transparent: true,
      opacity: 0.95,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      sizeAttenuation: true,
    });

    this.eruptionSparks = new THREE.Points(sparkGeo, sparkMat);
    this.eruptionSparks.frustumCulled = false;
    this.eruptionSparks.visible = false;
    this.scene.add(this.eruptionSparks);
  }

  /** Updates the volcanic eruption cycle, ballistic projectiles and sparks. */
  private updateVolcanoEruptions(t: number, dt: number): void {
    const now = performance.now() / 1000;

    for (const v of this.volcanoes) {
      v.uniforms.uTime.value = t;

      if (!this.effectsOn) {
        v.light.visible = false;
        v.uniforms.uEruptionIntensity.value = 1.0;
        continue;
      }
      v.light.visible = true;

      // Trigger a periodic eruption
      if (!v.isErupting && now >= v.nextEruption) {
        v.isErupting = true;
        v.burstTimer = 0;
        v.burstDuration = 1.6 + Math.random() * 0.5;
        this.triggerEruptionBurst(v);
      }

      // Process the ongoing eruption
      if (v.isErupting) {
        v.burstTimer += dt;
        const progress = Math.min(1, v.burstTimer / v.burstDuration);
        const flare = Math.sin(progress * Math.PI);

        // Lighting flash at the crater
        v.light.intensity = 0.6 + flare * 3.4;
        v.light.color.setHex(flare > 0.4 ? 0xff7711 : 0xff4400);

        // Brightness pulse in the shader's magma river
        v.uniforms.uEruptionIntensity.value = 1.0 + flare * 1.5;

        // Secondary salvo at a third of the duration
        if (progress > 0.28 && progress < 0.35 && v.burstTimer - dt <= 0.28 * v.burstDuration) {
          this.launchLavaBombs(v, 2 + Math.floor(Math.random() * 3));
        }

        if (progress >= 1) {
          v.isErupting = false;
          v.light.intensity = 0.6;
          v.light.color.setHex(0xff4400);
          v.uniforms.uEruptionIntensity.value = 1.0;
          v.nextEruption = now + 4.0 + Math.random() * 2.5; // Agreed pause of 4 to 6.5s
        }
      } else {
        v.light.intensity = 0.5 + Math.sin(t * 2.2 + v.x) * 0.15;
        v.uniforms.uEruptionIntensity.value = 1.0;
      }
    }

    // Update the movement of the lava bombs
    for (const b of this.lavaBombs) {
      if (!b.active) continue;
      b.life += dt;
      if (b.life >= b.maxLife || !this.effectsOn) {
        b.active = false;
        b.mesh.visible = false;
        continue;
      }

      // Ballistic parabola with gravity
      b.vy -= 9.8 * dt;
      b.mesh.position.x += b.vx * dt;
      b.mesh.position.y += b.vy * dt;
      b.mesh.position.z += b.vz * dt;

      // 3D flip
      b.mesh.rotation.x += b.rotVx * dt;
      b.mesh.rotation.y += b.rotVy * dt;
      b.mesh.rotation.z += b.rotVz * dt;

      // Smooth fade on touching the lava lake
      if (b.mesh.position.y < 0.1) {
        const depth = (0.1 - b.mesh.position.y) / 0.3;
        const shrink = Math.max(0, 1 - depth);
        b.mesh.scale.setScalar(b.baseScale * shrink);
        if (b.mesh.position.y <= -0.2 || shrink <= 0.05) {
          b.active = false;
          b.mesh.visible = false;
        }
      }
    }

    // Update volcanic sparks
    if (this.eruptionSparks && this.sparkVel && this.sparkLife) {
      const posAttr = this.eruptionSparks.geometry.getAttribute(
        'position',
      ) as THREE.BufferAttribute;
      const posArr = posAttr.array as Float32Array;
      let hasAlive = false;

      for (let i = 0; i < this.sparkLife.length / 2; i++) {
        const lifeIdx = i * 2;
        let life = this.sparkLife[lifeIdx];
        const maxLife = this.sparkLife[lifeIdx + 1];
        if (life >= maxLife) continue;

        life += dt;
        this.sparkLife[lifeIdx] = life;
        if (life >= maxLife) {
          posArr[i * 3 + 1] = -999;
          continue;
        }
        hasAlive = true;

        const pIdx = i * 3;
        this.sparkVel[pIdx + 1] -= 7.5 * dt;
        posArr[pIdx] += this.sparkVel[pIdx] * dt;
        posArr[pIdx + 1] += this.sparkVel[pIdx + 1] * dt;
        posArr[pIdx + 2] += this.sparkVel[pIdx + 2] * dt;
      }

      this.eruptionSparks.visible = this.effectsOn && hasAlive;
      posAttr.needsUpdate = true;
    }
  }

  private triggerEruptionBurst(v: VolcanoState): void {
    if (!this.effectsOn) return;
    this.launchLavaBombs(v, 4 + Math.floor(Math.random() * 3));
    this.launchSparks(v, 18 + Math.floor(Math.random() * 10));
  }

  private launchLavaBombs(v: VolcanoState, count: number): void {
    let launched = 0;
    for (const b of this.lavaBombs) {
      if (b.active) continue;
      b.active = true;
      b.mesh.visible = this.effectsOn;
      b.life = 0;
      b.maxLife = 1.8 + Math.random() * 0.7;

      const spawnR = v.r * 0.45 * Math.random();
      const spawnA = Math.random() * Math.PI * 2;
      b.mesh.position.set(
        v.x + Math.cos(spawnA) * spawnR,
        v.y + 0.12,
        v.z + Math.sin(spawnA) * spawnR,
      );

      const angle = Math.random() * Math.PI * 2;
      const hSpeed = 0.9 + Math.random() * 1.5;
      b.vx = Math.cos(angle) * hSpeed;
      b.vy = 4.8 + Math.random() * 2.6;
      b.vz = Math.sin(angle) * hSpeed;

      b.rotVx = (Math.random() - 0.5) * 12;
      b.rotVy = (Math.random() - 0.5) * 12;
      b.rotVz = (Math.random() - 0.5) * 12;
      b.baseScale = 0.7 + Math.random() * 0.7;
      b.mesh.scale.setScalar(b.baseScale);

      launched++;
      if (launched >= count) break;
    }
  }

  private launchSparks(v: VolcanoState, count: number): void {
    if (!this.eruptionSparks || !this.sparkVel || !this.sparkLife) return;
    const posAttr = this.eruptionSparks.geometry.getAttribute('position') as THREE.BufferAttribute;
    const posArr = posAttr.array as Float32Array;

    let launched = 0;
    const totalSparks = this.sparkLife.length / 2;
    for (let i = 0; i < totalSparks; i++) {
      const lifeIdx = i * 2;
      if (this.sparkLife[lifeIdx] < this.sparkLife[lifeIdx + 1]) continue;

      const pIdx = i * 3;
      posArr[pIdx] = v.x + (Math.random() - 0.5) * 0.3;
      posArr[pIdx + 1] = v.y + 0.15;
      posArr[pIdx + 2] = v.z + (Math.random() - 0.5) * 0.3;

      const angle = Math.random() * Math.PI * 2;
      const spd = 1.2 + Math.random() * 2.2;
      this.sparkVel[pIdx] = Math.cos(angle) * spd;
      this.sparkVel[pIdx + 1] = 5.5 + Math.random() * 3.8;
      this.sparkVel[pIdx + 2] = Math.sin(angle) * spd;

      this.sparkLife[lifeIdx] = 0;
      this.sparkLife[lifeIdx + 1] = 1.2 + Math.random() * 0.8;

      launched++;
      if (launched >= count) break;
    }
    posAttr.needsUpdate = true;
    this.eruptionSparks.visible = true;
  }

  /** Builds a stylized little fish with a tapered body, side eyes, light belly and a V-forked tail. */

  /** Builds a compact low-poly wild bird with articulated wings for flapping and gliding. */

  /** Translucent circular texture for the concentric splash rings on the water. */

  /**
   * Open-water spots with room around them, from the layout's own water tiles
   * (no generator change): shared by the meadow fish and the pirate seas.
   */
  private computeWaterCoast(layout: WorldLayout): WaterCoastSpot[] {
    const landKeys = new Set<string>();
    const landPts: [number, number][] = [];

    for (const t of layout.tiles) {
      landKeys.add(`${t.q},${t.r}`);
      landPts.push(this.ax(t.q, t.r));
    }
    for (const r of layout.roads) {
      landKeys.add(`${r.q},${r.r}`);
      landPts.push(this.ax(r.q, r.r));
    }
    for (const i of layout.islets) {
      landKeys.add(`${i.q},${i.r}`);
      landPts.push(this.ax(i.q, i.r));
    }
    if (layout.castle) {
      landKeys.add(`${layout.castle.q},${layout.castle.r}`);
      landPts.push(this.ax(layout.castle.q, layout.castle.r));
    }
    for (const m of layout.modules) {
      landKeys.add(`${m.q},${m.r}`);
      landPts.push(this.ax(m.q, m.r));
    }
    for (const a of layout.attachments) {
      landKeys.add(`${a.q},${a.r}`);
      landPts.push(this.ax(a.q, a.r));
    }
    for (const h of layout.hqs) {
      landKeys.add(`${h.q},${h.r}`);
      landPts.push(this.ax(h.q, h.r));
    }

    const roadPts: [number, number][] = [];
    for (const r of layout.roads) {
      roadPts.push(this.ax(r.q, r.r));
    }

    const NB_DIRS: readonly (readonly [number, number])[] = [
      [1, 0],
      [1, -1],
      [0, -1],
      [-1, 0],
      [-1, 1],
      [0, 1],
    ];

    const coast: WaterCoastSpot[] = [];
    for (const w of layout.waters) {
      // 1. Exclude if the coordinate coincides with any land, road or building tile
      if (landKeys.has(`${w.q},${w.r}`)) continue;

      const [wx, wz] = this.ax(w.q, w.r);

      // 2. Distance to the nearest road: must be more than 3.2u away (far from the playable road)
      let minDistToRoadSq = Infinity;
      for (const [rx, rz] of roadPts) {
        const dSq = (wx - rx) * (wx - rx) + (wz - rz) * (wz - rz);
        if (dSq < minDistToRoadSq) minDistToRoadSq = dSq;
      }
      if (minDistToRoadSq < 3.2 * 3.2) continue;

      // 3. Open coastal water only: discard interior gaps with more than 2 land neighbors
      let landNeighbors = 0;
      for (const [dq, dr] of NB_DIRS) {
        if (landKeys.has(`${w.q + dq},${w.r + dr}`)) landNeighbors++;
      }
      if (landNeighbors > 2) continue;

      let minDistSq = Infinity;
      let closestLx = wx;
      let closestLz = wz;
      for (const [lx, lz] of landPts) {
        const dSq = (wx - lx) * (wx - lx) + (wz - lz) * (wz - lz);
        if (dSq < minDistSq) {
          minDistSq = dSq;
          closestLx = lx;
          closestLz = lz;
        }
      }
      const distToLand = Math.sqrt(minDistSq);
      // Must be separated from the center of the adjacent land (minimum 1.7u)
      if (distToLand < 1.7) continue;

      const dx = wx - closestLx;
      const dz = wz - closestLz;
      const len = Math.hypot(dx, dz);
      const nx = len > 0.001 ? dx / len : 1;
      const nz = len > 0.001 ? dz / len : 0;
      const tx = -nz;
      const tz = nx;
      coast.push({ wx, wz, nx, nz, tx, tz });
    }
    return coast;
  }

  /**
   * Pirate seas: two ships wandering the open ocean bow-first (random
   * waypoints on the outer ring, away from playable water and hexagons;
   * the generator is untouched).
   */
  private async initPirateSeas(layout: WorldLayout): Promise<void> {
    this.stopPirateSeas();
    const coast = this.computeWaterCoast(layout);
    if (!coast.length) return; // landlocked sections get no seas
    // Wander ring around the coast centroid, clear of the playable map.
    const cx = coast.reduce((n, s) => n + s.wx, 0) / coast.length;
    const cz = coast.reduce((n, s) => n + s.wz, 0) / coast.length;
    const coastMax = Math.max(...coast.map(s => Math.hypot(s.wx - cx, s.wz - cz)));
    const maxR = Math.min(coastMax + 22, PIRATE_WANDER_MAX_R);
    const minR = Math.min(coastMax + 10, maxR);
    const defs = [
      { model: PIRATE_SHIP, speed: PIRATE_SHIP_SPEED },
      { model: PIRATE_SHIP_BIG, speed: PIRATE_SHIP_BIG_SPEED },
    ];
    for (const def of defs) {
      const [tx, tz] = pickWanderTarget(cx, cz, minR, maxR, Math.random);
      const mesh = await this.assets.load(def.model);
      mesh.scale.multiplyScalar(PIRATE_SCALE[def.model] ?? PIRATE_DEFAULT_SCALE);
      mesh.visible = this.effectsOn;
      this.scene.add(mesh);
      mesh.position.set(tx, OCEAN_Y + PIRATE_SHIP_FLOAT, tz);
      this.pirateShips.push({
        mesh,
        heading: Math.random() * Math.PI * 2,
        speed: def.speed,
        targetX: tx,
        targetZ: tz,
        cx,
        cz,
        minR,
        maxR,
      });
    }

    // Kraken arms emerging from the open water, spread along the coast.
    // Their tall silhouettes sway well beyond the base tile: keep the entire reward approach clear.
    const rewardPoints = [
      ...(layout.rewardChestArea?.tiles ?? []),
      ...(layout.rewardChestArea?.connection ?? []),
    ].map(t => this.ax(t.q, t.r));
    const armCoast = coast.filter(spot =>
      rewardPoints.every(([x, z]) => Math.hypot(spot.wx - x, spot.wz - z) > this.sx * 4),
    );
    const arms = Math.min(3, armCoast.length);
    const clips = arms ? await this.assets.loadClips(PIRATE_TENTACLE) : [];
    // The exporter prefixes and suffixes the action name with repeated armature names.
    const idleClip = clips.find(clip => clip.name.includes('Tentacle_Idle'));
    for (let i = 0; i < arms; i++) {
      const spot = armCoast[Math.floor((i * armCoast.length) / arms)];
      const arm = await this.assets.load(PIRATE_TENTACLE);
      arm.scale.multiplyScalar(PIRATE_SCALE[PIRATE_TENTACLE] ?? PIRATE_DEFAULT_SCALE);
      arm.rotation.y = Math.random() * Math.PI * 2;
      arm.position.set(spot.wx, PIRATE_TENTACLE_Y, spot.wz);
      arm.visible = this.effectsOn;
      this.scene.add(arm);
      const seed = Math.random();
      const mixer = idleClip ? new THREE.AnimationMixer(arm) : null;
      if (mixer && idleClip) {
        const idle = mixer.clipAction(idleClip);
        idle.setLoop(THREE.LoopRepeat, Infinity).play();
        idle.time = seed * idleClip.duration;
        mixer.update(0);
      }
      this.pirateTentacles.push({ mesh: arm, seed, mixer });
    }

    // Foam rings pool (expanding, fading white rings on the water).
    const geo = new THREE.PlaneGeometry(1, 1);
    const mat = new THREE.MeshBasicMaterial({
      map: this.textures.pirateFoamTexture(),
      transparent: true,
      opacity: 0.8,
      depthWrite: false,
      side: THREE.DoubleSide,
    });
    this.pirateFoamGeo = geo;
    this.pirateFoamMat = mat;
    for (let i = 0; i < 8; i++) {
      const ring = new THREE.Mesh(geo, mat.clone());
      ring.rotation.x = -Math.PI / 2;
      ring.visible = false;
      this.scene.add(ring);
      this.pirateFoam.push({ mesh: ring, active: false, t: 0, maxT: 2.0, maxScale: 2.2 });
    }

    // Footprint decals pool (one shared ellipse texture, polygon offset so the
    // decals win the depth test against the sand at any camera distance).
    const pgeo = new THREE.PlaneGeometry(0.4, 0.28);
    const pmat = new THREE.MeshBasicMaterial({
      map: this.textures.pirateFootprintTexture(),
      transparent: true,
      opacity: 0.55,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -2,
      polygonOffsetUnits: -2,
    });
    this.piratePrintGeo = pgeo;
    this.piratePrintMat = pmat;
    for (let i = 0; i < 24; i++) {
      const print = new THREE.Mesh(pgeo, pmat.clone());
      print.rotation.x = -Math.PI / 2;
      print.visible = false;
      this.scene.add(print);
      this.piratePrints.push({ mesh: print, active: false, t: 0, maxT: 5 });
    }
  }

  /** Wanders the pirate ships bow-first on the open ocean (frozen under reduced motion). */
  private updatePirateSeas(t: number, dt: number, pos: THREE.Vector3): void {
    if (!this.effectsOn || this.reducedMotion) return;
    for (const ship of this.pirateShips) {
      const step = stepShipToward(
        ship.mesh.position.x,
        ship.mesh.position.z,
        ship.heading,
        ship.targetX,
        ship.targetZ,
        ship.speed,
        dt,
      );
      if (step.arrived) {
        const cur = Math.atan2(ship.mesh.position.x - ship.cx, ship.mesh.position.z - ship.cz);
        const [tx, tz] = pickWanderTargetArc(
          ship.cx,
          ship.cz,
          ship.minR,
          ship.maxR,
          cur,
          WANDER_ARC_SWING,
          Math.random,
        );
        ship.targetX = tx;
        ship.targetZ = tz;
      } else {
        ship.heading = step.heading;
        ship.mesh.position.set(
          step.x,
          OCEAN_Y + PIRATE_SHIP_FLOAT + Math.sin(t * 1.1) * 0.12,
          step.z,
        );
      }
      ship.mesh.rotation.set(0, ship.heading + PIRATE_SHIP_YAW, Math.sin(t * 0.9) * 0.04);
    }

    // Animate the actual joints while keeping the root anchored on the coast.
    for (const arm of this.pirateTentacles) {
      if (arm.mixer) {
        arm.mixer.update(dt);
      } else {
        // Older or incomplete assets still get the original gentle sway.
        arm.mesh.rotation.x = Math.sin(t * 0.5 + arm.seed * 6.28) * 0.08;
        arm.mesh.rotation.z = Math.cos(t * 0.4 + arm.seed * 6.28) * 0.08;
        arm.mesh.position.y = PIRATE_TENTACLE_Y + Math.sin(t * 0.7 + arm.seed * 6.28) * 0.1;
      }
    }

    // Foam rings on the open water every few seconds, trailing the lead stern.
    if (!this.reducedMotion) {
      this.nextFoam -= dt;
      const lead = this.pirateShips[0];
      if (this.nextFoam <= 0 && lead) {
        const bx = lead.mesh.position.x - Math.sin(lead.heading) * 1.2;
        const bz = lead.mesh.position.z - Math.cos(lead.heading) * 1.2;
        this.spawnPirateFoam(bx, bz);
        this.nextFoam = 2 + Math.random() * 2;
      }
    }

    for (const f of this.pirateFoam) {
      if (!f.active) continue;
      f.t += dt;
      const progress = f.t / f.maxT;
      if (progress >= 1 || !this.effectsOn) {
        f.active = false;
        f.mesh.visible = false;
      } else {
        const sc = 0.3 + progress * f.maxScale;
        f.mesh.scale.set(sc, sc, 1);
        (f.mesh.material as THREE.MeshBasicMaterial).opacity = 0.7 * (1 - progress);
      }
    }

    // Footprints where the avatar walks (frozen, like everything else, under reduced motion).
    // The avatar never leaves walkable ground, so every step lands on sand: no tile query needed.
    if (!this.reducedMotion) {
      const last = this.lastPrint;
      const dx = pos.x - (last?.x ?? pos.x);
      const dz = pos.z - (last?.z ?? pos.z);
      const step = Math.hypot(dx, dz);
      if (step > 0.35 && step < 2 && this.effectsOn) {
        this.printSide = -this.printSide;
        this.spawnPiratePrint(
          pos.x + (-dz / step) * 0.09 * this.printSide,
          pos.z + (dx / step) * 0.09 * this.printSide,
          Math.atan2(dx, dz),
        );
        this.lastPrint = { x: pos.x, z: pos.z };
      } else if (step >= 2) {
        // Teleport (tower travel): move the reference without streaking prints.
        this.lastPrint = { x: pos.x, z: pos.z };
      }
    }

    for (const p of this.piratePrints) {
      if (!p.active) continue;
      p.t += dt;
      const progress = p.t / p.maxT;
      if (progress >= 1 || !this.effectsOn) {
        p.active = false;
        p.mesh.visible = false;
      } else {
        (p.mesh.material as THREE.MeshBasicMaterial).opacity = 0.55 * (1 - progress);
      }
    }
  }

  /** Every maritime biome shares the same clock, including the meadow lake. */
  private updateOcean(time: number): void {
    if (this.effectsOn && !this.reducedMotion) this.ocean?.update(time);
  }

  private syncOceanWaterTiles(): void {
    for (const child of this.originalHexTerrain?.group.children ?? []) {
      if (child.userData['oceanWaterTile']) child.visible = !(this.ocean && this.effectsOn);
    }
  }

  /** Releases all ocean resources, including its shoreline distance texture. */
  private stopOcean(): void {
    if (!this.ocean) return;
    this.ocean.dispose();
    this.ocean = null;
  }

  /** Removes the pirate seas (ships, arms, foam); cached models stay owned by the asset cache. */
  private stopPirateSeas(): void {
    for (const ship of this.pirateShips) this.scene.remove(ship.mesh);
    this.pirateShips = [];
    for (const arm of this.pirateTentacles) {
      arm.mixer?.stopAllAction();
      arm.mixer?.uncacheRoot(arm.mesh);
      this.scene.remove(arm.mesh);
    }
    this.pirateTentacles = [];
    for (const f of this.pirateFoam) {
      this.scene.remove(f.mesh);
      (f.mesh.material as THREE.Material).dispose();
    }
    this.pirateFoam = [];
    this.pirateFoamGeo?.dispose();
    this.pirateFoamGeo = null;
    if (this.pirateFoamMat) {
      this.pirateFoamMat.map?.dispose();
      this.pirateFoamMat.dispose();
      this.pirateFoamMat = null;
    }
    this.nextFoam = 0;
    for (const p of this.piratePrints) {
      this.scene.remove(p.mesh);
      (p.mesh.material as THREE.Material).dispose();
    }
    this.piratePrints = [];
    this.piratePrintGeo?.dispose();
    this.piratePrintGeo = null;
    if (this.piratePrintMat) {
      this.piratePrintMat.map?.dispose();
      this.piratePrintMat.dispose();
      this.piratePrintMat = null;
    }
    this.lastPrint = null;
  }

  /** Translucent white texture for the foam rings on the pirate water. */

  /** Foam ring on the pirate water (pool of 8, expanding and fading). */
  private spawnPirateFoam(x: number, z: number): void {
    const ring = this.pirateFoam.find(f => !f.active);
    if (!ring) return;
    ring.active = true;
    ring.t = 0;
    ring.mesh.position.set(x, OCEAN_Y + 0.02, z);
    ring.mesh.visible = this.effectsOn;
  }

  /** Dark soft ellipse for footprints on the pirate sand. */

  /** Footprint decal on the pirate sand (pool of 24, fading). */
  private spawnPiratePrint(x: number, z: number, heading: number): void {
    const print = this.piratePrints.find(p => !p.active);
    if (!print) return;
    print.active = true;
    print.t = 0;
    print.mesh.position.set(x, PIRATE_PRINT_Y, z);
    print.mesh.rotation.z = heading;
    print.mesh.visible = this.effectsOn;
  }

  /** Initializes the fauna of the Meadow biome: coastal little fish in blue water and a V-formation flock. */
  private initMeadowWildlife(layout: WorldLayout): void {
    // 1. Multicolor variety of little fish (pool of 10 fish)
    const FISH_COLORS = [
      { body: 0xf59e0b, fin: 0xfef08a }, // Golden / Goldfish
      { body: 0xea580c, fin: 0xffedd5 }, // Orange Koi carp
      { body: 0x06b6d4, fin: 0xa5f3fc }, // Turquoise fish
      { body: 0xef4444, fin: 0xfecaca }, // Reddish coral fish
      { body: 0x3b82f6, fin: 0xbfdbfe }, // Lake blue
      { body: 0x8b5cf6, fin: 0xede9fe }, // Amethyst violet
      { body: 0x10b981, fin: 0xa7f3d0 }, // Emerald green
      { body: 0xf97316, fin: 0xfef08a }, // Bright tangerine
      { body: 0x0284c7, fin: 0xbae6fd }, // Sky blue
      { body: 0xec4899, fin: 0xfbcfe8 }, // Coral pink
    ];

    for (const col of FISH_COLORS) {
      const mesh = buildProceduralFish(col.body, col.fin);
      mesh.visible = false;
      this.scene.add(mesh);
      this.meadowFish.push({
        mesh,
        active: false,
        startX: 0,
        startZ: 0,
        targetX: 0,
        targetZ: 0,
        t: 0,
        duration: 1.1,
        peakHeight: 0.55,
        waterY: -0.15,
      });
    }

    // 2. Enlarged pool of concentric wave rings on the water
    this.rippleGeo = new THREE.PlaneGeometry(1, 1);
    this.rippleMat = new THREE.MeshBasicMaterial({
      map: this.textures.rippleTexture(),
      transparent: true,
      opacity: 0.8,
      depthWrite: false,
      side: THREE.DoubleSide,
    });

    for (let i = 0; i < 24; i++) {
      const mesh = new THREE.Mesh(this.rippleGeo, this.rippleMat.clone());
      mesh.rotation.x = -Math.PI / 2;
      mesh.visible = false;
      this.scene.add(mesh);
      this.meadowRipples.push({
        mesh,
        active: false,
        t: 0,
        maxT: 1.2,
        maxScale: 1.6,
      });
    }

    this.waterCoastData = this.computeWaterCoast(layout);

    // 4. Flock of birds in V formation ("the typical V formation")
    const BIRD_PALETTES = [
      { body: 0x1e3a8a, wing: 0x2563eb }, // Leader: Royal navy blue
      { body: 0x0284c7, wing: 0x38bdf8 }, // Left wing 1: Sky blue
      { body: 0x991b1b, wing: 0xef4444 }, // Left wing 2: Vermilion
      { body: 0x0f766e, wing: 0x14b8a6 }, // Right wing 1: Emerald
      { body: 0x78350f, wing: 0xb45309 }, // Right wing 2: Wild amber
    ];

    const FLOCK_SLOTS = [
      { x: 0, y: 0, z: 0, flap: 0 }, // Tip of the V (leader)
      { x: -0.65, y: 0.02, z: -0.75, flap: 0.2 }, // Left wing 1
      { x: -1.3, y: -0.01, z: -1.5, flap: 0.4 }, // Left wing 2
      { x: 0.65, y: -0.02, z: -0.75, flap: 0.2 }, // Right wing 1
      { x: 1.3, y: 0.01, z: -1.5, flap: 0.4 }, // Right wing 2
    ];

    let avgX = 0;
    let avgZ = 0;
    const pts = layout.roads.length ? layout.roads : layout.tiles;
    for (const p of pts) {
      const [x, z] = this.ax(p.q, p.r);
      avgX += x;
      avgZ += z;
    }
    this.flockCenter = {
      x: pts.length ? avgX / pts.length : 0,
      z: pts.length ? avgZ / pts.length : 0,
    };
    this.flockAngle = 0;

    this.birdFlockRoot = new THREE.Group();
    this.birdFlockRoot.position.set(this.flockCenter.x + 22, 7.2, this.flockCenter.z);
    this.scene.add(this.birdFlockRoot);

    for (let i = 0; i < BIRD_PALETTES.length; i++) {
      const pal = BIRD_PALETTES[i];
      const slot = FLOCK_SLOTS[i];
      const bird = buildProceduralBird(pal.body, pal.wing);
      bird.group.position.set(slot.x, slot.y, slot.z);
      this.birdFlockRoot.add(bird.group);

      this.meadowBirds.push({
        group: bird.group,
        wingLeft: bird.wingL,
        wingRight: bird.wingR,
        flapOffset: slot.flap,
      });
    }

    this.nextFishJump = 0.8;
  }

  /** Launches a concentric water ring expanding and fading out. */
  private spawnWaterRipple(x: number, z: number): void {
    if (!this.effectsOn) return;
    const r = this.meadowRipples.find(item => !item.active);
    if (!r) return;
    r.active = true;
    r.t = 0;
    r.mesh.position.set(x, -0.14, z);
    r.mesh.scale.setScalar(0.25);
    (r.mesh.material as THREE.MeshBasicMaterial).opacity = 0.85;
    r.mesh.visible = true;
  }

  /** Triggers a parabolic fish jump strictly in deep-blue water, far from roads and land. */
  private triggerFishJump(fish: JumpingFish): void {
    if (!this.waterCoastData.length || !this.effectsOn) return;

    // Prioritize water cells in the character's field of view (between 6u and 26u away)
    let spot = this.waterCoastData[Math.floor(Math.random() * this.waterCoastData.length)];
    const charPos = this.charController?.char?.position;
    if (charPos && Math.random() < 0.78) {
      const nearSpots = this.waterCoastData.filter(s => {
        const dSq =
          (s.wx - charPos.x) * (s.wx - charPos.x) + (s.wz - charPos.z) * (s.wz - charPos.z);
        return dSq >= 6 * 6 && dSq <= 26 * 26;
      });
      if (nearSpots.length) {
        spot = nearSpots[Math.floor(Math.random() * nearSpots.length)];
      }
    }

    const dir = Math.random() < 0.5 ? 1 : -1;
    const halfSpan = 0.25 + Math.random() * 0.1;
    const outBias = 0.35 + Math.random() * 0.15; // Clearly displaced toward the outer sea

    // Shifts the jump center toward open sea, away from all land and roads
    const cx = spot.wx + spot.nx * outBias;
    const cz = spot.wz + spot.nz * outBias;

    fish.startX = cx - spot.tx * halfSpan * dir;
    fish.startZ = cz - spot.tz * halfSpan * dir;
    fish.targetX = cx + spot.tx * halfSpan * dir;
    fish.targetZ = cz + spot.tz * halfSpan * dir;
    fish.t = 0;
    fish.duration = 1.05 + Math.random() * 0.25;
    fish.peakHeight = 0.52 + Math.random() * 0.16; // Visible and elegant arc above the water level
    fish.active = true;
    fish.mesh.position.set(fish.startX, fish.waterY, fish.startZ);
    fish.mesh.visible = true;

    // Ripple in the water when emerging
    this.spawnWaterRipple(fish.startX, fish.startZ);
  }

  /** Updates the animation of the jumping little fish and the V flock in Meadow. */
  private updateMeadowWildlife(t: number, dt: number): void {
    // 1. Jumping fish (continuous and active rhythm: a jump every 0.35s to 0.80s)
    if (this.effectsOn && this.waterCoastData.length) {
      this.nextFishJump -= dt;
      if (this.nextFishJump <= 0) {
        const inactiveFish = this.meadowFish.find(f => !f.active);
        if (inactiveFish) {
          this.triggerFishJump(inactiveFish);
        }
        this.nextFishJump = 0.35 + Math.random() * 0.45;
      }
    }

    for (const f of this.meadowFish) {
      if (!f.active) continue;
      f.t += dt;
      const p = Math.min(1, f.t / f.duration);

      const curX = f.startX + (f.targetX - f.startX) * p;
      const curZ = f.startZ + (f.targetZ - f.startZ) * p;
      const arc = Math.sin(p * Math.PI);
      const curY = f.waterY + arc * f.peakHeight;

      f.mesh.position.set(curX, curY, curZ);

      // Orientation following the tangent of the ballistic jump (the head leads the jump)
      const dx = f.targetX - f.startX;
      const dz = f.targetZ - f.startZ;
      const dy = Math.cos(p * Math.PI) * Math.PI * f.peakHeight;
      f.mesh.lookAt(curX + dx, curY + dy, curZ + dz);

      // Lateral tail flick and dynamic arching in the air
      f.mesh.rotateY(Math.sin(p * 20) * 0.18);

      if (p >= 1) {
        f.active = false;
        f.mesh.visible = false;
        // Ripple in the water when diving in
        this.spawnWaterRipple(f.targetX, f.targetZ);
      }
    }

    // 2. Water ripples
    for (const r of this.meadowRipples) {
      if (!r.active) continue;
      r.t += dt;
      const progress = r.t / r.maxT;
      if (progress >= 1 || !this.effectsOn) {
        r.active = false;
        r.mesh.visible = false;
      } else {
        const sc = 0.25 + progress * r.maxScale;
        r.mesh.scale.setScalar(sc);
        (r.mesh.material as THREE.MeshBasicMaterial).opacity = 0.85 * (1 - progress);
      }
    }

    // 3. Flock of birds in V formation flying over the map
    if (this.birdFlockRoot) {
      this.flockAngle += 0.16 * dt; // Slow and majestic flight

      const rx = 22.0;
      const rz = 14.0;
      const bx = this.flockCenter.x + Math.cos(this.flockAngle) * rx;
      const bz = this.flockCenter.z + Math.sin(this.flockAngle) * rz;
      const by = 7.2 + Math.sin(this.flockAngle * 2.0) * 0.35;
      this.birdFlockRoot.position.set(bx, by, bz);

      // Orientation in the flight's direction of travel
      const fwdX = -Math.sin(this.flockAngle) * rx;
      const fwdZ = Math.cos(this.flockAngle) * rz;
      this.birdFlockRoot.rotation.y = Math.atan2(fwdX, fwdZ);
      // Gentle banking in the turns
      this.birdFlockRoot.rotation.z = -Math.sin(this.flockAngle) * 0.12;

      // Coordinated flapping cycle (1.6s) and majestic gliding (2.4s)
      const flapCycle = t % 4.0;
      const isFlapping = flapCycle < 1.6;

      for (const b of this.meadowBirds) {
        if (isFlapping) {
          const wingAng = Math.sin(t * 14 + b.flapOffset) * 0.42;
          b.wingLeft.rotation.z = wingAng;
          b.wingRight.rotation.z = -wingAng;
        } else {
          b.wingLeft.rotation.z = 0.05;
          b.wingRight.rotation.z = -0.05;
        }
      }
    }
  }

  destroy(): void {
    this.setSelectedNode(null);
    this.isDestroyed = true;
    this.disposeRewardChest();
    this.disposeBoundarySigns();
    this.motionPreference = null;
    this.rewardChestAvailable = false;
    this.lastNearRewardChest = false;
    cancelAnimationFrame(this.raf);

    // The ring is released with the rest of the scene; its callbacks never run after a teardown.
    this.unlockCelebration = null;

    this.charController?.dispose();
    this.charController = null;

    this.camController?.dispose();
    this.camController = null;

    this.disposeCityTerrain();
    // Remove independently owned backdrop resources before traversing shared scene assets.
    this.disposePortals();
    this.nodeBarriers?.dispose();
    this.barrierTargets?.clear();
    this.disposeSnowScenery();
    this.cemeteryScenery?.dispose();
    this.cemeteryScenery = null;
    this.cemeteryTabletopRidge = [];
    this.cemeterySceneReady = false;
    this.cemeteryFlames = [];
    this.disposeLavaScenery();
    this.lavaSurfaces = [];
    this.disposeDesertScenery();
    this.disposeDesertDuel();
    this.disposeCyberpunkTraffic();
    this.disposeCyberpunkArchitectureFx();

    // Dispose of all the Three.js scene resources
    this.cyberpunkRoadLighting?.dispose();
    this.cyberpunkRoadLighting = null;
    this.scene.traverse(obj => {
      if ((obj as THREE.Mesh).isMesh) {
        const mesh = obj as THREE.Mesh;
        mesh.geometry?.dispose();
        if (Array.isArray(mesh.material)) {
          mesh.material.forEach(m => m.dispose());
        } else {
          mesh.material?.dispose();
        }
      } else if ((obj as THREE.Sprite).isSprite) {
        const sprite = obj as THREE.Sprite;
        sprite.material.map?.dispose();
        sprite.material.dispose();
      }
    });

    // Dispose of the volcano system
    for (const v of this.volcanoes) {
      this.scene.remove(v.light);
      v.light.dispose();
    }
    this.volcanoes = [];
    for (const b of this.lavaBombs) {
      this.scene.remove(b.mesh);
    }
    this.lavaBombs = [];
    this.disposeZombieActors();
    for (const c of this.campfires) this.disposeCampfire(c);
    this.campfires = [];
    this.disposeZombieBackdrop();
    disposeSmokeTexture();
    this.bombGeo?.dispose();
    this.bombGeo = null;
    if (this.bombMat) {
      this.bombMat.dispose();
      this.bombMat = null;
    }
    if (this.eruptionSparks) {
      this.scene.remove(this.eruptionSparks);
      this.eruptionSparks.geometry.dispose();
      const sMat = this.eruptionSparks.material as THREE.PointsMaterial;
      sMat.map?.dispose();
      sMat.dispose();
      this.eruptionSparks = null;
      this.sparkVel = null;
      this.sparkLife = null;
    }

    // Dispose of the meadow fauna
    for (const f of this.meadowFish) {
      this.scene.remove(f.mesh);
    }
    this.meadowFish = [];
    if (this.birdFlockRoot) {
      this.scene.remove(this.birdFlockRoot);
      this.birdFlockRoot = null;
    }
    this.stopPirateSeas();
    this.meadowBirds = [];
    for (const r of this.meadowRipples) {
      this.scene.remove(r.mesh);
    }
    this.meadowRipples = [];
    this.rippleGeo?.dispose();
    this.rippleGeo = null;
    if (this.rippleMat) {
      this.rippleMat.dispose();
      this.rippleMat = null;
    }
    this.waterCoastData = [];
    this.despawnProfessors();
    for (const npc of this.npcs) npc.ctl.dispose();
    this.npcs = [];
    if (this.npcArrow) {
      this.npcArrow.mesh.geometry.dispose();
      (this.npcArrow.mesh.material as THREE.Material).dispose();
      this.npcArrow = null;
    }
    this.nearNpc = null;
    this.talkingNpc = null;
    this.clickMarker?.dispose();
    this.clickMarker = null;
    this.interactionMarker?.dispose();
    this.interactionMarker = null;
    this.interactionTarget = null;
    this.interactionBuildings.clear();
    this.interactionSymbols.clear();

    this.scene.clear();
    this.tabletopBg?.dispose();
    this.tabletopBg = null;
    this.arcadeBg?.dispose();
    this.arcadeBg = null;
    this.requestedBackgrounds?.clear();
    this.environmentGroup = null;
    this.resetMeadowScenery();
    this.stopMeadowClouds();
    this.resetJapanState();
    this.stopOcean();
    this.assets.dispose();
    releaseRenderer(this.renderer);
    this.renderer = null;
    this.party = [];
    this.grow = [];
    this.clouds = [];
    this.tumbleweeds = [];
    this.stopSnowfall();
    this.stopPetals();
    this.stopEmbers();
    this.stopStarfield();
    this.stopSpaceSky();
    this.stopMist();
    this.stopWisps();
    this.stopGraveLights();
    this.stopPirateSeas();
    this.planets = [];
    this.volcanoSmoke = [];
    this.magmaMats = [];
    for (const d of this.dust) d.s.material.dispose();
    this.dust = [];
    this.textures?.dispose();
    this.lastCharXZ = null;
    for (const o of this.neonObjs) {
      o.traverse(n => {
        const m = n as THREE.Mesh;
        if (m.geometry && !(n as THREE.Sprite).isSprite) m.geometry.dispose();
        const mat = m.material as THREE.MeshStandardMaterial | undefined;
        mat?.emissiveMap?.dispose();
        mat?.map?.dispose(); // the cloud sprites' texture
        mat?.dispose();
      });
    }
    this.neonObjs = [];
    this.cyberpunkSkylineShell = null;
    this.skylineClouds = [];
    this.neonGlow = [];
    this.clickCleanups.forEach(d => d());
    this.clickCleanups = [];
    this.spinners = [];
    this.floaters = [];
    this.iconFloaters = [];
    this.contentIcons.clear();
    for (const r of this.recoveryRings) {
      r.ring.geometry.dispose();
      (r.ring.material as THREE.Material).dispose();
    }
    this.recoveryRings = [];
    this.pendingWalk = null;
    this.clearSelectionRing();
    this.clearNodeMarks();
    this.nodeSpots.clear();
    this.groups.clear();
    this.colliders = [];
    this.walk.clear();
    this.roadKeys.clear();
    // The avatar clones share geometry/materials with the module caches, which the traverse above
    // just disposed: drop them so the next build reloads instead of reusing disposed resources.
    this.avatarModular.resetCaches();

    if (this.guideIndicator) {
      this.scene.remove(this.guideIndicator.group);
      this.guideIndicator.ringMesh.geometry.dispose();
      this.guideIndicator.arrowMesh.geometry.dispose();
      this.guideIndicator.ringBlockedMesh.geometry.dispose();
      this.guideIndicator.arrowBlockedMesh.geometry.dispose();
      this.guideIndicator.material.dispose();
      this.guideIndicator = null;
    }
    this.guideTarget = null;
  }

  /** Winter decorations reserve the bounds of explicitly placed static models, never actors. */
  private initSnowScenery(structures: readonly THREE.Object3D[] = []): void {
    this.disposeSnowScenery();
    if (this.biome !== 'snow') return;
    const { cx, cz, radius } = this.islandBounds();
    const obstacles = structures
      .map(object => new THREE.Box3().setFromObject(object))
      .filter(box => !box.isEmpty());
    // Background ponds, wildlife and snow props also respect the reserved approach.
    const area = this.layout?.rewardChestArea;
    for (const tile of [...(area?.tiles ?? []), ...(area?.connection ?? [])]) {
      const [x, z] = this.ax(tile.q, tile.r);
      obstacles.push(
        new THREE.Box3(
          new THREE.Vector3(x - this.sx * 0.6, -1, z - this.sz * 0.6),
          new THREE.Vector3(x + this.sx * 0.6, 3, z + this.sz * 0.6),
        ),
      );
    }
    try {
      this.snowScenery = buildSnowScenery(cx, cz, radius, obstacles, this.environmentFootprint());
      this.scene.add(this.snowScenery.group);
    } catch (error) {
      this.disposeSnowScenery();
      this.logger.error('Failed to build snow surroundings', error);
    }
    this.applySnowEffectsState(this.effectsOn);
  }

  private applySnowEffectsState(on: boolean): void {
    if (this.biome !== 'snow') return;
    // Keep the room as a fallback before initialization and after a cosmetic construction failure.
    const active = on && this.snowScenery !== null;
    this.setSnowCameraRange(active);
    if (this.environmentGroup) this.environmentGroup.visible = !active;
    if (this.snowScenery) this.snowScenery.group.visible = active;
    if (!active) {
      this.applyRoomLighting(this.currentTheme);
      return;
    }
    const { radius } = this.islandBounds();
    this.scene.background = new THREE.Color(SNOW_NIGHT.sky);
    this.scene.fog = new THREE.Fog(
      SNOW_NIGHT.haze,
      Math.max(45, radius + 15),
      Math.max(190, radius + 155),
    );
    if (this.hemiLight) {
      this.hemiLight.color.setHex(0xb6d6ff);
      this.hemiLight.groundColor.setHex(0x536b8d);
      this.hemiLight.intensity = 1.3;
    }
    if (this.dirLight) {
      this.dirLight.color.setHex(0xc5d9ff);
      this.dirLight.intensity = 1.5;
    }
    if (this.accentLight1) {
      this.accentLight1.color.setHex(0xffc878);
      this.accentLight1.intensity = 1.4;
      this.accentLight1.visible = true;
    }
    if (this.accentLight2) this.accentLight2.visible = false;
  }

  private disposeSnowScenery(): void {
    this.setSnowCameraRange(false);
    this.snowScenery?.dispose();
    this.snowScenery = null;
  }

  private setSnowCameraRange(on: boolean): void {
    const camera = this.camController?.camera;
    if (on && camera && this.snowScenery) {
      this.snowCameraFar ??= camera.far;
      const far = Math.max(this.snowCameraFar, this.snowScenery.cameraFar);
      if (camera.far !== far) {
        camera.far = far;
        camera.updateProjectionMatrix();
      }
    } else if (this.snowCameraFar !== null) {
      if (camera) {
        camera.far = this.snowCameraFar;
        camera.updateProjectionMatrix();
      }
      this.snowCameraFar = null;
    }
  }

  /** Volcanic surroundings leave the playable graph, structures and movement colliders unchanged. */
  private initLavaScenery(): void {
    this.disposeLavaScenery();
    const layout = this.layout;
    if (!layout || this.biome !== 'lava') return;
    const unique = (tiles: readonly TileRef[]): { x: number; z: number }[] => {
      const seen = new Set<string>();
      return tiles
        .filter(tile => {
          const key = `${tile.q},${tile.r}`;
          if (seen.has(key)) return false;
          seen.add(key);
          return true;
        })
        .map(tile => {
          const [x, z] = this.ax(tile.q, tile.r);
          return { x, z };
        });
    };
    const land = unique([
      ...layout.tiles,
      ...layout.roads,
      ...layout.islets,
      ...layout.ridge,
      ...layout.waters,
    ]);
    const occupied = new Set(
      [...layout.tiles, ...layout.roads, ...layout.islets, ...layout.ridge, ...layout.waters].map(
        t => `${t.q},${t.r}`,
      ),
    );
    const spills: { x: number; z: number; angle: number; top: number; width: number }[] = [];
    for (const tile of layout.waters) {
      if (spills.length >= 18) break;
      if ((tile.q * 7 + tile.r * 11) % 5 !== 0) continue;
      for (const [dq, dr] of [
        [1, 0],
        [0, 1],
        [-1, 1],
        [-1, 0],
        [0, -1],
        [1, -1],
      ]) {
        if (occupied.has(`${tile.q + dq},${tile.r + dr}`)) continue;
        const [x, z] = this.ax(tile.q, tile.r);
        const [nx, nz] = this.ax(tile.q + dq, tile.r + dr);
        const angle = Math.atan2(nx - x, nz - z);
        spills.push({
          x: (x + nx) / 2,
          z: (z + nz) / 2,
          angle,
          top: this.tileTop - 0.15,
          width: this.sx * 0.48,
        });
        break;
      }
    }
    try {
      this.lavaScenery = buildLavaScenery({
        ...this.islandBounds(),
        tileSize: this.sx,
        land,
        spills,
        footprint: land,
      });
      this.scene.add(this.lavaScenery.group, this.lavaScenery.glow);
    } catch (error) {
      // Scenery is cosmetic: an allocation failure must not prevent the playable world loading.
      this.disposeLavaScenery();
      this.logger.warn('Could not build the volcanic landscape; keeping the tabletop', error);
    }
    this.applyLavaEffectsState(this.effectsOn);
  }

  private applyLavaEffectsState(on: boolean): void {
    if (this.biome !== 'lava') return;
    // The table remains available before scenery is ready, or after a failed cosmetic build.
    const active = on && this.lavaScenery !== null;
    if (this.environmentGroup) this.environmentGroup.visible = !active;
    if (this.lavaScenery) {
      this.lavaScenery.group.visible = active;
      // Keep the light outside the hidden scenery subtree to avoid shader variants on every toggle.
      this.lavaScenery.glow.intensity = active ? 35 : 0;
    }
    this.setLavaCameraRange(active);
    for (const entry of this.lavaSurfaces) {
      entry.mesh.material = active && this.lavaScenery ? this.lavaScenery.surface : entry.material;
    }
    if (active) {
      const { radius } = this.islandBounds();
      this.scene.background = this.lavaScenery?.sky ?? new THREE.Color(LAVA_ATMOSPHERE.sky);
      this.scene.fog = new THREE.Fog(
        LAVA_ATMOSPHERE.haze,
        Math.max(55, radius * 1.4),
        Math.max(210, radius * 4 + 120),
      );
      if (this.hemiLight) {
        this.hemiLight.color.setHex(0xd0bfd1);
        this.hemiLight.groundColor.setHex(0xb74b28);
        this.hemiLight.intensity = 1.65;
      }
      if (this.dirLight) {
        this.dirLight.color.setHex(0xffc5a1);
        this.dirLight.intensity = 1.9;
      }
      if (this.accentLight1) this.accentLight1.intensity = 0;
      if (this.accentLight2) this.accentLight2.intensity = 0;
    } else {
      this.applyRoomLighting(this.currentTheme);
      // Preserve the original volcanic tabletop tint.
      this.scene.fog?.color.setHex(BIOME_STYLE.lava.sky);
      this.hemiLight?.groundColor.setHex(BIOME_STYLE.lava.hemiGround);
    }
  }

  private disposeLavaScenery(): void {
    this.setLavaCameraRange(false);
    // Restore borrowed materials before releasing the landscape's shared shader.
    for (const entry of this.lavaSurfaces) entry.mesh.material = entry.material;
    if (this.scene.background === this.lavaScenery?.sky) this.applyRoomLighting(this.currentTheme);
    this.lavaScenery?.dispose();
    this.lavaScenery = null;
  }

  /** Preserve custom camera projections across repeated FX toggles, theme changes and teardown. */
  private setLavaCameraRange(on: boolean): void {
    const camera = this.camController?.camera;
    if (on && camera && this.lavaScenery) {
      this.lavaCameraFar ??= camera.far;
      const far = Math.max(this.lavaCameraFar, this.lavaScenery.cameraFar);
      if (camera.far !== far) {
        camera.far = far;
        camera.updateProjectionMatrix();
      }
    } else if (this.lavaCameraFar !== null) {
      if (camera) {
        camera.far = this.lavaCameraFar;
        camera.updateProjectionMatrix();
      }
      this.lavaCameraFar = null;
    }
  }

  /**
   * Toggles between open-world desert canyon (fx: on) and tabletop role-playing board (fx: off).
   */
  private applyDesertEffectsState(on: boolean): void {
    if (this.biome !== 'desert') return;
    if (this.environmentGroup) this.environmentGroup.visible = !on;
    if (this.desertSceneryGroup) this.desertSceneryGroup.visible = on;
    if (this.desertDuelGroup) this.desertDuelGroup.visible = on;
    if (!on || this.reducedMotion) this.desertDuelState?.update(0, false);

    if (on) {
      const { radius: islandR } = this.islandBounds();
      this.scene.background = this.desertScenery?.sky ?? new THREE.Color(DESERT_DAY.sky);
      this.scene.fog = new THREE.Fog(
        DESERT_DAY.haze,
        Math.max(65, islandR * 1.5),
        Math.max(230, islandR * 4.5),
      );
      if (this.hemiLight) {
        this.hemiLight.color.setHex(0xddebf1);
        this.hemiLight.groundColor.setHex(0x9c8b76);
        this.hemiLight.intensity = 1.6;
      }
      if (this.dirLight) {
        this.dirLight.color.setHex(0xffefd3);
        this.dirLight.intensity = 1.65;
        this.dirLight.position.set(35, 40, 20);
      }
      if (this.accentLight1) this.accentLight1.intensity = 0;
      if (this.accentLight2) this.accentLight2.intensity = 0;
      this.updateDesertScenery(0);
    } else {
      // Only the immersive desert moves the room sun; other biomes retain their own transforms.
      this.dirLight?.position.set(15, 35, 12);
      this.applyRoomLighting(this.currentTheme);
    }
  }

  private initDesertAmbience(cx: number, cz: number, radius: number): void {
    this.initDesertScenery(cx, cz, radius);
    // initDesertDuel owns cancellation and reports real failures; never gate world readiness on it.
    void this.initDesertDuel(cx, cz, radius);
  }

  /** Procedural resources are owned by the backdrop, independently of the shared asset cache. */
  private initDesertScenery(cx: number, cz: number, islandR: number): void {
    this.disposeDesertScenery();
    const generation = this.desertSceneryGeneration;
    this.desertScenery = buildDesertScenery(
      this.textures,
      cx,
      cz,
      islandR,
      null,
      this.environmentFootprint(),
    );
    this.desertSceneryGroup = this.desertScenery.group;
    this.scene.add(this.desertSceneryGroup);
    this.desertSceneryGroup.visible = this.effectsOn;
    this.desertScenery.update(0, this.reducedMotion);
    this.applyDesertEffectsState(this.effectsOn);
    // The optional car must not hold up the canyon, duel or playable world.
    void this.assets
      .load(RAIL_TIME_CAR_ASSET)
      .then(timeCar => {
        if (
          this.isDestroyed ||
          generation !== this.desertSceneryGeneration ||
          this.biome !== 'desert'
        ) {
          disposeModelSkeletons([timeCar]);
          return;
        }
        try {
          this.desertScenery?.setTimeCar(timeCar);
        } catch (error) {
          disposeModelSkeletons([timeCar]);
          throw error;
        }
      })
      .catch((error: unknown) => {
        if (
          this.isDestroyed ||
          generation !== this.desertSceneryGeneration ||
          isAssetLoadCancelled(error)
        )
          return;
        this.logger.warn('Could not load the railway DeLorean', error);
      });
  }

  private updateDesertScenery(dt: number): void {
    if (!this.effectsOn || this.biome !== 'desert') return;
    this.desertScenery?.update(dt, this.reducedMotion);
  }

  /**
   * Initializes the animated Wild West shootout duel between two gunslingers.
   * Characters are randomly chosen from available classes every time the world is entered.
   */
  private async initDesertDuel(cx: number, cz: number, islandR: number): Promise<void> {
    this.disposeDesertDuel();
    const generation = this.desertDuelGeneration;
    const owned = new Set<THREE.Group>();
    let closed = false;
    const obsolete = (): boolean =>
      this.isDestroyed || this.biome !== 'desert' || generation !== this.desertDuelGeneration;
    const closeLoad = (): void => {
      closed = true;
      disposeModelSkeletons([...owned]);
      owned.clear();
    };
    this.cancelDesertDuelLoad = closeLoad;
    const loadOwned = async (path: string): Promise<THREE.Group> => {
      const model = await this.assets.load(path);
      if (closed || obsolete()) {
        disposeModelSkeletons([model]);
        throw new AssetLoadCancelledError();
      }
      owned.add(model);
      return model;
    };
    try {
      const layout = this.layout;
      const occupied = layout
        ? [
            ...layout.tiles,
            ...layout.roads,
            ...layout.decor,
            ...layout.hqs,
            ...layout.modules,
            ...layout.attachments,
            ...layout.islets,
            ...layout.ridge,
            ...layout.waters,
            ...layout.npcs,
            ...(layout.portals ?? []),
            layout.castle,
          ].map(tile => {
            const placed = tile as typeof tile & { ox?: number; oz?: number };
            const [x, z] = this.ax(tile.q, tile.r, placed.ox, placed.oz);
            return { x, z, r: this.sx * 1.2 };
          })
        : [];
      const site = findDesertDuelSite([...occupied, ...this.colliders], cx, cz, islandR, this.sx);
      if (!site) return;
      const classes = DESERT_DUEL_CLASSES;
      const first = Math.floor(Math.random() * classes.length);
      const second =
        (first + 1 + Math.floor(Math.random() * (classes.length - 1))) % classes.length;
      const path = (index: number): string => desertCharacterAsset(classes[index]);
      const weapons = DESERT_DUEL_WEAPONS;
      const a = weapons[Math.floor(Math.random() * weapons.length)];
      const b = weapons[Math.floor(Math.random() * weapons.length)];
      const [modelA, modelB, gunA, gunB, walking, general] = await Promise.all([
        loadOwned(path(first)),
        loadOwned(path(second)),
        loadOwned(a.path),
        loadOwned(b.path),
        this.assets.loadClips(DESERT_DUEL_CLIPS.walking),
        this.assets.loadClips(DESERT_DUEL_CLIPS.general),
      ]);
      if (obsolete()) return;
      // The constructor consumes all four clones and cleans them on success or any failure.
      owned.clear();
      this.desertDuelState = buildDesertDuel(
        modelA,
        modelB,
        gunA,
        gunB,
        [a.scale, b.scale],
        [...walking, ...general],
        this.textures,
        this.sx,
        cx,
        cz,
        islandR,
        site,
      );
      this.desertDuelGroup = this.desertDuelState.group;
      this.scene.add(this.desertDuelGroup);
      this.desertDuelGroup.visible = this.effectsOn;
      this.desertDuelState.update(0, this.effectsOn && !this.reducedMotion);
    } catch (error) {
      if (isAssetLoadCancelled(error) || obsolete()) return;
      this.logger.warn('Could not load complete desert gunslingers', error);
    } finally {
      closeLoad();
      if (this.cancelDesertDuelLoad === closeLoad) this.cancelDesertDuelLoad = null;
    }
  }

  private updateDesertDuel(_t: number, dt: number): void {
    if (!this.effectsOn) return;
    this.desertDuelState?.update(dt, !this.reducedMotion);
  }

  private disposeDesertScenery(): void {
    this.desertSceneryGeneration++;
    if (this.scene.background === this.desertScenery?.sky) {
      this.scene.background =
        (this.currentTheme === 'arcade' ? this.arcadeBg : this.tabletopBg) ??
        new THREE.Color(this.currentTheme === 'arcade' ? 0x0f0b1a : 0x231610);
    }
    this.desertScenery?.dispose();
    this.desertScenery = null;
    this.desertSceneryGroup = null;
  }

  private disposeDesertDuel(): void {
    this.cancelDesertDuelLoad?.();
    this.cancelDesertDuelLoad = null;
    this.desertDuelGeneration++;
    this.desertDuelState?.dispose();
    this.desertDuelGroup = null;
    this.desertDuelState = null;
  }
}
