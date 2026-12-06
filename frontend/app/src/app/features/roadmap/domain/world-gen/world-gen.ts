import { placeRewardChestArea } from './reward-area-placement';
import { hexPath } from './hex-path';
import type { Biome, AttachmentType, ChallengeKind, Section } from './world-types';
import type { IconKey } from '../../data-access/roadmap/roadmap.models';
import { LIBRARIAN, type NpcCharacter } from '../npc/npc-dialogue';
import type { ProfessorCharacter } from '../npc/professor-character.model';
export type { Biome } from './world-types';

export const WORLD_BIOMES: readonly Biome[] = [
  'meadow',
  'desert',
  'snow',
  'lava',
  'space',
  'japan',
  'zombie',
  'cemetery',
  'cyberpunk',
  'pirate',
];

/** Narrows free text (e.g. a query param) to a world biome. */
export function isWorldBiome(value: string | null | undefined): value is Biome {
  return WORLD_BIOMES.includes(value as Biome);
}

// ponytail: absent = meadow (old worlds not yet migrated)
export function biomeOf(u: Pick<Section, 'biome'>): Biome {
  return isWorldBiome(u.biome) ? u.biome : 'meadow';
}

// One world per section: castle (section) at the end of a straight spine of
// dirt → towers (modules) on side grass → houses (attachments) on grass
// next to their stretch. No building steps on a road: the connection is by adjacency
// (each building at dist 1 from a road of its group) + fog group.
// Only straight A and finishing M pieces (orientation verified); no curves.
// ponytail: deterministic by seed = id, stable world between visits.

export type BuildingColor = 'blue' | 'green' | 'red' | 'yellow';

export const AVATARS = ['Knight', 'Barbarian', 'Mage', 'Ranger', 'Rogue', 'Rogue_Hooded'] as const;
export type Avatar = (typeof AVATARS)[number];

export const ATTACHMENT_EMOJI: Record<AttachmentType, string> = {
  document: '📄',
  video: '🎬',
  link: '🔗',
  image: '🖼️',
  exercise: '✏️',
};

import { type TileRef, NB, faceDoor, key, dist, hash, rng } from './hex-math';
import { G, getRoadModelAndRot } from './auto-tiler';
import {
  ZOMBIE_CAMPFIRE,
  ZOMBIE_CHARACTER_POOL,
  ZOMBIE_CITY_LOW,
  ZOMBIE_CITY_TALL,
  ZOMBIE_CONTAINER_STACK,
  ZOMBIE_JUNK,
  ZOMBIE_BACKDROP_MAX,
  ZOMBIE_MODELS,
  ZOMBIE_WASTELAND,
  zombieThin,
} from './zombie-assets';
import { CYBER } from './cyberpunk-kit';
import { JAPAN_KIT } from './japan-kit';
import { DESERT_KIT } from './desert-kit';
import { LAVA_KIT } from './lava-kit';
import { PIRATE_KIT } from './pirate-kit';
import { CEMETERY_KIT } from './cemetery-kit';
import { SNOW_KIT } from './snow-kit';
import { desertExtraDecor } from './desert-decor';

// Space (moon) biome: Quaternius' Ultimate Space Kit (CC0), lowercased into gltf/decoration/space/.
// The kit is 4-8x bigger than the hexagon pack: world-3d.service.ts normalizes it (SPACE_SCALE).
const SPACE_DIR = `${G}/decoration/space`;
const SPACE_MOUNTS = [1, 2, 3].map(n => `${SPACE_DIR}/rock_large_${n}.glb`);
const SPACE_ROCKS = [1, 2, 3, 4].map(n => `${SPACE_DIR}/rock_${n}.glb`);
const SPACE_PLANTS = [`${SPACE_DIR}/tree_light_1.glb`];
/** Moon base props: at least one always shows up, so the biome reads as "space" at a glance. */
export const SPACE_LANDMARKS = [
  `${SPACE_DIR}/geodesic_dome_1.glb`,
  `${SPACE_DIR}/house_cylinder_1.glb`,
  `${SPACE_DIR}/rover_1.glb`,
  `${SPACE_DIR}/round_rover_1.glb`,
  `${SPACE_DIR}/solar_panel_structure_1.glb`,
];
const SPACE_SOLAR_PANEL = `${SPACE_DIR}/solar_panel_ground_1.glb`;
const SPACE_CRATE = `${SPACE_DIR}/pickup_crate_1.glb`;
/** Procedural craters (`proc:crater`) on the moon's free tiles. */
const SPACE_CRATERS = 3;

// Cemetery biome: Kenney's Graveyard Kit (CC0), lowercased into gltf/decoration/cemetery/.
// The kit is close to the hexagon pack's size: world-3d.service.ts fine-tunes it (CEMETERY_SCALE).
const CEMETERY_DIR = `${G}/decoration/cemetery`;
const cemeteryModels = (...names: string[]): string[] => names.map(n => `${CEMETERY_DIR}/${n}.glb`);
const CEMETERY_GRAVES = cemeteryModels(
  'gravestone_bevel',
  'gravestone_round',
  'gravestone_roof',
  'gravestone_decorative',
  'gravestone_wide',
  'gravestone_broken',
  'gravestone_cross',
  'cross',
  'cross_wood',
);
const CEMETERY_TREES = cemeteryModels('pine_fall_crooked', 'pine_fall');
const CEMETERY_ROCKS = cemeteryModels('rocks', 'rocks_tall');
const CEMETERY_PROPS = cemeteryModels(
  'iron_fence_damaged',
  'pumpkin_carved',
  'trunk',
  'shovel_dirt',
  'debris',
);
/** Crypt and monuments: at least one always shows up, so the biome reads as a graveyard. */
export const CEMETERY_LANDMARKS = cemeteryModels('crypt', 'cross_column', 'pillar_obelisk');
/** Lit props: the engine hangs a flickering light on a few of them (at least one always exists). */
export const CEMETERY_LIGHTS = cemeteryModels('lightpost_single', 'lantern_candle');
const CEMETERY_MARKET_PROPS = cemeteryModels('coffin_old', 'urn_round', 'pumpkin_carved');

// Pirate biome: Quaternius' Pirate Kit (CC0), lowercased into gltf/decoration/pirate/.
// Measured with @gltf-transform/cli: palms ~2.6-3.6u raw, props near waist size;
// world-3d.service.ts normalizes them (PIRATE_SCALE).
const PIRATE_DIR = `${G}/decoration/pirate`;
const pirateModels = (...names: string[]): string[] => names.map(n => `${PIRATE_DIR}/${n}.glb`);
const PIRATE_TREES = pirateModels('palm_tree', 'palm_tree_a6ckjyfsib', 'palm_tree_p0tgwyxbgr');
const PIRATE_ROCKS = pirateModels('rock', 'rocks');
const PIRATE_PROPS = pirateModels(
  'chest_closed',
  'barrel',
  'cannon',
  'skull',
  'red_x',
  'gold_bag',
  'coins',
  // No 'bird': the kit model is a flying pose, grounded it reads as crashed;
  // the sky flock already covers birds.
  'wood',
  'gem_blue',
);

/**
 * Buildings of the nodes per biome: the tower of each challenge and the building at each annex
 * spot. A biome without an entry, or without one of the two, keeps the medieval pack in the
 * section's color.
 */
export interface BiomeBuildings {
  /** Challenge tower, plus kit pieces that snap onto it (drawn with the same transform). */
  tower?: { model: string; parts?: string[]; byColor?: Partial<Record<string, string>> };
  /** Building at each annex spot, in turn. */
  annexes?: string[];
  /** Section's end building, when the biome overrides the medieval castle (e.g. Japan). */
  castle?: string;
  /** Scale applied to {@link castle} instead of the default castle scale. */
  castleScale?: number;
}

export const BIOME_BUILDINGS: Partial<Record<Biome, BiomeBuildings>> = {
  pirate: {
    tower: { model: PIRATE_KIT.tower },
    annexes: [PIRATE_KIT.annex],
    castle: PIRATE_KIT.castle,
    castleScale: 1,
  },
  snow: {
    tower: { model: SNOW_KIT.tower },
    annexes: [SNOW_KIT.annex],
    castle: SNOW_KIT.castle,
    castleScale: 1,
  },
  lava: {
    tower: { model: LAVA_KIT.tower },
    annexes: [LAVA_KIT.annex],
    castle: LAVA_KIT.castle,
    castleScale: 1,
  },
  desert: {
    tower: { model: DESERT_KIT.tower },
    annexes: [DESERT_KIT.annex],
    castle: DESERT_KIT.castle,
    castleScale: 1,
  },
  // Radar tower: stilts + module + roof radar, which the kit makes to stack
  space: {
    tower: {
      model: `${SPACE_DIR}/house_single_1.glb`,
      parts: [`${SPACE_DIR}/house_single_support_1.glb`, `${SPACE_DIR}/roof_radar_1.glb`],
    },
    annexes: [
      SPACE_SOLAR_PANEL,
      `${SPACE_DIR}/round_rover_1.glb`,
      `${SPACE_DIR}/solar_panel_structure_1.glb`,
    ],
    // Retro rocket as the end landmark: the tallest silhouette in the biome, visible from afar
    castle: `${SPACE_DIR}/rocket_ship.glb`,
    castleScale: 1.5,
  },
  // Commercial skyscrapers for challenges and smaller city buildings for annexes.
  cyberpunk: {
    tower: { model: CYBER.towers.blue, byColor: CYBER.towers },
    annexes: [...CYBER.homes],
    castleScale: 1.5,
  },
  japan: {
    tower: {
      model: JAPAN_KIT.pagoda,
    },
    castle: JAPAN_KIT.pagoda,
    castleScale: 1.7,
    annexes: [...JAPAN_KIT.annexes],
  },
  // Walled crypt with its roof (the engine lifts it onto the walls) and tombs for the annexes
  cemetery: {
    tower: {
      model: `${CEMETERY_DIR}/crypt_small.glb`,
      parts: [`${CEMETERY_DIR}/crypt_small_roof.glb`],
    },
    annexes: cemeteryModels('crypt_a', 'crypt_b', 'altar_stone'),
    castle: CEMETERY_KIT.castle,
    castleScale: 1,
  },
};
/** Model of a cast member (aliens, astronauts and mechs of the kit, all animated). */
export const spaceNpcModel = (c: NpcCharacter): string =>
  c.kind === 'adventurer' ? ADVENTURER_NPC_MODEL : `${SPACE_DIR}/${c.file}`;
/** Marker model of a character the engine builds like the student's avatar (the librarian). */
export const ADVENTURER_NPC_MODEL = 'avatar:adventurer';

export type { TileRef };
export { NB, rotFor, curveRot, faceDoor } from './hex-math';
export { getRoadModelAndRot } from './auto-tiler';

export interface Placed extends TileRef {
  model: string;
  ox: number; // offset as a fraction of a tile
  oz: number;
  rotY: number;
  group?: string; // fog stretch: moduleId, '__start' or '__end'
  s?: number; // scale (mountain ring)
  /** Extra kit pieces drawn with the same transform (e.g. stilts and roof of a moon tower). */
  parts?: string[];
  /** Zombie only: length in world units of the stretch the engine paces it along (its heading). */
  wander?: number;
  y?: number; // extra height (cyberpunk robots on a deck)
}
export interface SectionHq extends Placed {
  sectionId: string;
  title: string;
  color: BuildingColor;
}
export interface ModulePlaced extends Placed {
  sectionId: string;
  moduleId: string;
  title: string;
  /** Icon of the challenge node (HU-43, T-43.4); absent for the market/flag synthetic modules. */
  iconKey?: IconKey;
  /** Kind of challenge (absent for the synthetic content tower and market/flag modules). */
  challenge?: ChallengeKind;
  /** Nodes the tower waits for (`Roadmap.connections`); absent when it has no rule of its own. */
  prerequisites?: readonly string[];
  /** Recovery node: the tower wears the red ring and the heart, whatever icon the node stores. */
  recovery?: boolean;
}
export interface AttachmentMarker extends Placed {
  sectionId: string;
  moduleId: string;
  attachmentId: string;
  title: string;
  description: string;
  type: AttachmentType;
  /** Nodes the chest waits for; absent when it has no rule of its own. */
  prerequisites?: readonly string[];
}

/** Where a talking character stands: it patrols between its tile and `patrolTo`. */
export interface NpcSpot extends TileRef {
  patrolTo: TileRef;
  model: string;
  character: NpcCharacter;
  /** A challenge's keeper (hands its annexes, opens it), the librarian (keeps what was read), or a course professor. */
  role: 'keeper' | 'librarian' | 'professor';
  /** Challenge (tower) it guards, also its fog stretch; `LIBRARY_ID` for the librarian. */
  moduleId: string;
  /** Optional professor character data and dialogue state when role is 'professor'. */
  professor?: ProfessorCharacter;
  dialogues?: string[];
  currentLine?: string;
}

/** Id of the librarian's stretch: starts with `__`, so it lives in the always-open start stretch. */
export const LIBRARY_ID = '__library';
/** Tiles between two portals of the same island (HU-58), so they never touch. */
const PORTAL_GAP = 3;
/**
 * Portal of the island (HU-58): it stands at the end of a short road from the spawn, facing it. On
 * a unit it takes the student to a zone's small island; on a zone (`back`), back to its unit.
 */
export interface PortalPlaced extends TileRef {
  /** Island the portal leads to: a zone, or the unit for the way back. */
  zoneId: string;
  title: string;
  rotY: number;
  back?: boolean;
}
export interface Cloud {
  x: number;
  z: number;
  y: number;
  model: string;
}
export interface WorldLayout {
  /** Opt-in pilot: original hex assets with biome-specific terrain and connected level changes. */
  terrain?: import('./hex-terrain-data').HexTerrainData;
  /** Continuous compact city with traversable elevation corridors. */
  city?: boolean;
  /** Dedicated reward clearing and its approach, always in the open starting stretch. */
  rewardChestArea?: RewardChestArea;
  tiles: TileRef[];
  waters: TileRef[];
  roads: Placed[];
  castle: Placed;
  hqs: SectionHq[];
  modules: ModulePlaced[];
  attachments: AttachmentMarker[];
  decor: Placed[];
  clouds: Cloud[];
  islets: TileRef[]; // grass bases of the islets (outside walk and clamp)
  ridge: Placed[]; // background mountain ring
  streets: Placed[]; // road pieces laid over the field (zombie only)
  volcanoes: TileRef[]; // ring mountains with an active crater (lava only)
  npcs: NpcSpot[]; // the librarian, the only character in every biome
  /** Portals to the unit's zones (HU-58); absent or empty for a unit without zones. */
  portals?: PortalPlaced[];
  /**
   * Space used to hand the annexes through keeper characters, with the chests as scenery and no
   * theoretical towers. Every biome now uses the chests, so this is always false; the flag stays
   * for the engine branches that still read it.
   */
  annexesByNpc: boolean;
  spawn: TileRef;
  boundR: number; // island radius in tiles for clamp
  biome: Biome;
}

export interface RewardChestArea {
  entry: TileRef;
  chest: TileRef;
  tiles: TileRef[];
  connection: TileRef[];
}

export function colorFor(color: string | undefined): BuildingColor {
  const c = (color ?? '').toLowerCase();
  if (/green|22c55e|16a34a|4ade80|10b981|emerald|teal/.test(c)) return 'green';
  if (/red|ef4444|dc2626|f43f5e|rose|pink/.test(c)) return 'red';
  if (/yellow|amber|orange|eab308|f59e0b|f97316|lime/.test(c)) return 'yellow';
  return 'blue';
}

/**
 * Rows of the ground field with the longest straight run of free tiles, far enough apart
 * (>= 3 rows) to take up to two streets across it.
 */
function pickStreetRows(field: TileRef[]): { r: number; from: number; len: number }[] {
  const byRow = new Map<number, number[]>();
  for (const t of field) byRow.set(t.r, [...(byRow.get(t.r) ?? []), t.q]);
  const runs = [...byRow].map(([r, qs]) => {
    qs.sort((a, b) => a - b);
    let best = { r, from: qs[0], len: 1 };
    let cur = { r, from: qs[0], len: 1 };
    for (let i = 1; i < qs.length; i++) {
      cur = qs[i] === qs[i - 1] + 1 ? { ...cur, len: cur.len + 1 } : { r, from: qs[i], len: 1 };
      if (cur.len > best.len) best = cur;
    }
    return best;
  });
  runs.sort((a, b) => b.len - a.len || a.r - b.r);
  const picked: typeof runs = [];
  for (const run of runs) {
    if (run.len < 4 || picked.length === 2) break;
    if (picked.every(p => Math.abs(p.r - run.r) >= 3)) picked.push(run);
  }
  return picked;
}

/**
 * @param u the section the world is generated for
 * @param subjectId the subject of the section; with the section id, it seeds the generation
 * @param placeChest picks the reward chest area; specs pass a variant to steer where it lands,
 * since the test runner cannot mock a relative module
 * @returns the world layout of the section
 */
export function genSectionWorld(
  u: Section,
  subjectId: string,
  placeChest: typeof placeRewardChestArea = placeRewardChestArea,
): WorldLayout {
  const rand = rng(hash(`${subjectId}:${u.id}`));
  const color = colorFor(u.color);
  const biome = biomeOf(u);
  /** The biome's own node buildings; undefined pieces fall back to the medieval pack. */
  const buildings = BIOME_BUILDINGS[biome];
  const desert = biome === 'desert';
  const snow = biome === 'snow';
  const lava = biome === 'lava';
  const space = biome === 'space';
  const zombie = biome === 'zombie';
  const cemetery = biome === 'cemetery';
  const cyber = biome === 'cyberpunk';
  const japan = biome === 'japan';
  const toriiGates: { q: number; r: number; targetQ: number; targetR: number }[] = [];
  const pirate = biome === 'pirate';
  const VOLCANO = `${G}/decoration/nature/volcano.glb`;
  const tiles = new Map<string, TileRef>();
  const put = (q: number, r: number): void => {
    const k = key(q, r);
    if (!tiles.has(k)) tiles.set(k, { q, r });
  };

  const roadEdges = new Map<string, Set<string>>();
  const roadGroups = new Map<string, string>();
  const connect = (
    q1: number,
    r1: number,
    q2: number,
    r2: number,
    group: string,
    preserveGroups = false,
  ): void => {
    const k1 = key(q1, r1);
    const k2 = key(q2, r2);
    if (!roadEdges.has(k1)) roadEdges.set(k1, new Set());
    if (!roadEdges.has(k2)) roadEdges.set(k2, new Set());
    roadEdges.get(k1)!.add(k2);
    roadEdges.get(k2)!.add(k1);
    if (!roadGroups.has(k1) || (!preserveGroups && group === '__start')) roadGroups.set(k1, group);
    if (!roadGroups.has(k2) || (!preserveGroups && group === '__start')) roadGroups.set(k2, group);
  };

  const roads: Placed[] = [];
  const modules: ModulePlaced[] = [];
  const attachments: AttachmentMarker[] = [];
  const taken = new Set<string>();

  // 1. Character spawn (the road starts directly at its position)
  const spawn: TileRef = { q: -2, r: 0 };
  connect(-2, 0, -1, 0, '__start');
  connect(-1, 0, 0, 0, '__start');

  // Section flag at the spawn
  modules.push({
    q: spawn.q,
    r: spawn.r,
    model: cyber ? CYBER.flag : `${G}/decoration/props/flag_${color}.gltf`,
    ox: 0.3,
    oz: 0,
    rotY: 0,
    sectionId: u.id,
    moduleId: `__flag_${u.id}`,
    title: `Bandera ${u.title}`,
  });

  // 2. Initial market: on an hex_road_M finishing tile (Photo 2), with a complete preceding connector (Photo 1)
  const mkSpot = { q: -2, r: -2 };
  const mkDoor = { q: -2, r: -1 };
  connect(-2, 0, mkDoor.q, mkDoor.r, '__start');
  connect(mkDoor.q, mkDoor.r, mkSpot.q, mkSpot.r, '__start');
  taken.add(key(mkSpot.q, mkSpot.r));
  if (japan) {
    toriiGates.push({ q: mkDoor.q, r: mkDoor.r, targetQ: mkSpot.q, targetR: mkSpot.r });
  }
  modules.push({
    q: mkSpot.q,
    r: mkSpot.r,
    model: zombie
      ? ZOMBIE_MODELS.containerRed
      : cyber
        ? CYBER.market
        : japan
          ? JAPAN_KIT.house
          : space
            ? // The lunar lander that used to end the course, now parked as the trade post
              `${SPACE_DIR}/lander_a.glb`
            : `${G}/buildings/${color}/building_market_${color}.gltf`,
    ox: 0,
    oz: 0,
    rotY: faceDoor(mkSpot.q, mkSpot.r, mkDoor.q, mkDoor.r) + (cyber ? Math.PI : 0),
    sectionId: u.id,
    moduleId: `__market_${u.id}`,
    title: 'Mercado',
  });

  // 2b. The way back of a zone's island (HU-58): next to the spawn, so leaving the zone never means
  // walking all of it. A road south of the spawn turns west and leaves a spur to the portal. The
  // portals to a unit's zones go forward on the main road instead (step 3b).
  const portals: PortalPlaced[] = [];
  const backPortals = (u.portals ?? []).filter(portal => portal.back);
  if (backPortals.length) connect(spawn.q, spawn.r, spawn.q, spawn.r + 1, '__start');
  backPortals.forEach((zone, i) => {
    const door = { q: spawn.q - PORTAL_GAP * (i + 1), r: spawn.r + 1 };
    for (let step = 0; step < PORTAL_GAP; step++) {
      connect(
        door.q + PORTAL_GAP - step,
        door.r,
        door.q + PORTAL_GAP - step - 1,
        door.r,
        '__start',
      );
    }
    const spot = { q: door.q, r: door.r + 1 };
    connect(door.q, door.r, spot.q, spot.r, '__start');
    taken.add(key(spot.q, spot.r));
    portals.push({
      ...spot,
      zoneId: zone.id,
      title: zone.title,
      rotY: faceDoor(spot.q, spot.r, door.q, door.r),
      ...(zone.back ? { back: true } : {}),
    });
  });

  // Shuffled building deck
  const homes = [
    'building_tavern',
    'building_barracks',
    'building_archeryrange',
    'building_lumbermill',
    'building_windmill',
    'building_home_B',
  ];
  const deck: string[] = [];
  const deal = (): string => {
    if (!deck.length) {
      deck.push(...homes);
      for (let i = deck.length - 1; i > 0; i--) {
        const j = Math.floor(rand() * (i + 1));
        [deck[i], deck[j]] = [deck[j], deck[i]];
      }
    }
    return deck.pop()!;
  };

  // 3. Winding trunk with an organic octopus network (several paths and branches to each building)
  let curQ = 0;
  let curR = 0;

  u.modules.forEach((m, mi) => {
    const side = mi % 2 === 0 ? -1 : 1;
    const numAttachments = m.attachments.length;
    // Generous length so the district and the branches have room
    const segLen = Math.max(6, (numAttachments + 1) * 2 + 2);

    // Winding trunk (organic S-curves that break the straight line)
    const trunkTiles: TileRef[] = [{ q: curQ, r: curR }];
    for (let s = 1; s <= segLen; s++) {
      let nq = curQ + 1;
      let nr = curR;
      if (s === 2) {
        if (side === -1) {
          nq = curQ + 1;
          nr = curR - 1;
        } else {
          nq = curQ;
          nr = curR + 1;
        }
      } else if (s === segLen - 1) {
        if (side === -1) {
          nq = curQ;
          nr = curR + 1;
        } else {
          nq = curQ + 1;
          nr = curR - 1;
        }
      }
      connect(curQ, curR, nq, nr, m.id);
      curQ = nq;
      curR = nr;
      trunkTiles.push({ q: curQ, r: curR });
    }

    // A unit without challenges has a stretch of chests and no tower: the road goes on to the castle.
    const withTower = !m.id.startsWith('__');
    // Module tower: on an hex_road_M finishing tile (Photo 2), with a complete preceding connector (Photo 1)
    if (withTower) {
      const towerDoor = { q: curQ, r: curR + side };
      const towerSpot = { q: curQ, r: curR + side * 2 };
      connect(curQ, curR, towerDoor.q, towerDoor.r, m.id);
      connect(towerDoor.q, towerDoor.r, towerSpot.q, towerSpot.r, m.id);
      taken.add(key(towerSpot.q, towerSpot.r));
      if (japan) {
        toriiGates.push({
          q: towerDoor.q,
          r: towerDoor.r,
          targetQ: towerSpot.q,
          targetR: towerSpot.r,
        });
      }
      modules.push({
        q: towerSpot.q,
        r: towerSpot.r,
        model: zombie
          ? ZOMBIE_CONTAINER_STACK
          : (buildings?.tower?.byColor?.[color] ??
            buildings?.tower?.model ??
            `${G}/buildings/${color}/building_tower_A_${color}.gltf`),
        ...(!zombie && buildings?.tower?.parts ? { parts: buildings.tower.parts } : {}),
        ox: 0,
        oz: 0,
        rotY: faceDoor(towerSpot.q, towerSpot.r, towerDoor.q, towerDoor.r),
        sectionId: u.id,
        moduleId: m.id,
        title: m.title,
        iconKey: m.iconKey,
        ...(m.challenge ? { challenge: m.challenge } : {}),
        ...(m.prerequisites?.length ? { prerequisites: m.prerequisites } : {}),
        ...(m.recovery ? { recovery: true } : {}),
        ...(cyber ? { s: 1.7 } : {}),
      });
    }

    // Attachments: organic tentacles toward clearings in the landscape
    const attachmentDoors: { door: TileRef; spot: TileRef }[] = [];
    m.attachments.forEach((x, xi) => {
      const attachmentSide = xi % 2 === 0 ? -side : side;
      const trunkIdx = 1 + xi * 2;
      const anchor = trunkTiles[Math.min(trunkIdx, trunkTiles.length - 3)];

      let step1 = { q: anchor.q, r: anchor.r + attachmentSide };
      if (taken.has(key(step1.q, step1.r)) || (step1.q === curQ && step1.r === curR)) {
        step1 = { q: anchor.q + 1, r: anchor.r + attachmentSide };
      }

      const attachmentDoor = { q: step1.q, r: step1.r + attachmentSide };
      const attachmentSpot = { q: step1.q, r: attachmentDoor.r + attachmentSide };

      connect(anchor.q, anchor.r, step1.q, step1.r, m.id);
      connect(step1.q, step1.r, attachmentDoor.q, attachmentDoor.r, m.id);
      connect(attachmentDoor.q, attachmentDoor.r, attachmentSpot.q, attachmentSpot.r, m.id);

      taken.add(key(attachmentSpot.q, attachmentSpot.r));

      attachmentDoors.push({ door: attachmentDoor, spot: attachmentSpot });
      // The deck is dealt in every biome, so the seeded sequence (and the layout) stays the same
      const medieval = `${G}/buildings/${color}/${deal()}_${color}.gltf`;
      const annexes = buildings?.annexes;
      attachments.push({
        q: attachmentSpot.q,
        r: attachmentSpot.r,
        model: zombie
          ? x.type === 'exercise'
            ? ZOMBIE_MODELS.containerRed
            : ZOMBIE_MODELS.containerGreen
          : annexes
            ? annexes[attachments.length % annexes.length]
            : medieval,
        ox: 0,
        oz: 0,
        rotY: faceDoor(attachmentSpot.q, attachmentSpot.r, attachmentDoor.q, attachmentDoor.r),
        sectionId: u.id,
        moduleId: m.id,
        attachmentId: x.id,
        title: x.title,
        description: x.description ?? '',
        type: x.type,
        ...(x.prerequisites?.length ? { prerequisites: x.prerequisites } : {}),
      });
    });

    // Secondary route / Loop between nearby appendices (creates alternative routes)
    if (attachmentDoors.length >= 2) {
      const d1 = attachmentDoors[0].door;
      const d2 = attachmentDoors[1].door;
      const distD = dist(d1.q - d2.q, d1.r - d2.r);
      if (distD >= 2 && distD <= 3) {
        for (const [dq, dr] of NB) {
          const mid = { q: d1.q + dq, r: d1.r + dr };
          if (dist(mid.q - d2.q, mid.r - d2.r) === 1 && !taken.has(key(mid.q, mid.r))) {
            const d1Deg = roadEdges.get(key(d1.q, d1.r))?.size ?? 0;
            const d2Deg = roadEdges.get(key(d2.q, d2.r))?.size ?? 0;
            if (d1Deg < 3 && d2Deg < 3) {
              connect(d1.q, d1.r, mid.q, mid.r, m.id);
              connect(mid.q, mid.r, d2.q, d2.r, m.id);
              break;
            }
          }
        }
      }
    }
  });

  // 3b. Portals to the unit's zones (HU-58): forward on the main road, after the unit's own
  // challenges and before the castle. The road goes on PORTAL_GAP tiles per zone and leaves a spur
  // to one side, alternating, so the student meets them while advancing and none touches a tower
  // or another portal. Always open road: the fog of a locked zone is its own portal's.
  (u.portals ?? [])
    .filter(portal => !portal.back)
    .forEach((zone, i) => {
      for (let step = 0; step < PORTAL_GAP; step++) {
        connect(curQ, curR, curQ + 1, curR, '__portals');
        curQ += 1;
      }
      const preferred = i % 2 === 0 ? 1 : -1;
      const side = taken.has(key(curQ, curR + preferred * 2)) ? -preferred : preferred;
      const door = { q: curQ, r: curR + side };
      const spot = { q: curQ, r: curR + side * 2 };
      connect(curQ, curR, door.q, door.r, '__portals');
      connect(door.q, door.r, spot.q, spot.r, '__portals');
      taken.add(key(spot.q, spot.r));
      portals.push({
        ...spot,
        zoneId: zone.id,
        title: zone.title,
        rotY: faceDoor(spot.q, spot.r, door.q, door.r),
      });
    });

  // 4. Final castle: on an hex_road_M finishing tile (Photo 2), with a complete preceding connector (Photo 1)
  connect(curQ, curR, curQ + 1, curR, '__end');
  connect(curQ + 1, curR, curQ + 2, curR, '__end');
  connect(curQ + 2, curR, curQ + 3, curR, '__end');
  const castleDoor = { q: curQ + 3, r: curR };
  const endQ = curQ + 4;
  const endR = curR;
  connect(curQ + 3, curR, endQ, endR, '__end');
  taken.add(key(endQ, endR));

  // 5. Resolve road pieces and rotations through Auto-Tiling
  for (const [k, nbs] of roadEdges) {
    const [q, r] = k.split(',').map(Number);
    const connIndices: number[] = [];
    nbs.forEach(nk => {
      const [nq, nr] = nk.split(',').map(Number);
      const dq = nq - q;
      const dr = nr - r;
      const idx = NB.findIndex(([bx, bz]) => bx === dq && bz === dr);
      if (idx !== -1) connIndices.push(idx);
    });
    const info = getRoadModelAndRot(connIndices);
    roads.push({
      q,
      r,
      model: info.model,
      ox: 0,
      oz: 0,
      rotY: info.rotY,
      group: roadGroups.get(k) ?? '__start',
    });
  }

  // 6. Surround every road and building, including districts added after the first generation.
  // ponytail: no fixed 260-tile cap; the ceiling is one 6-neighbor ring around the deduplicated
  // corePlots snapshot (bounded by the unit's road and building footprint), plus <= 3 peninsulas (<= 27 tiles).
  const roadKeySet = new Set(roadEdges.keys());
  const corePlots = [
    ...tiles.values(),
    ...[...roadKeySet].map(k => {
      const [q, r] = k.split(',').map(Number);
      return { q, r };
    }),
  ];
  for (const t of corePlots) {
    for (const [dq, dr] of NB) {
      const nq = t.q + dq;
      const nr = t.r + dr;
      if (!roadKeySet.has(key(nq, nr))) put(nq, nr);
    }
  }

  // Decorative grass peninsulas
  const blobTiles: TileRef[] = [];
  const nB = 2 + Math.floor(rand() * 2);
  for (let b = 0; b < nB; b++) {
    const edge = [...tiles.values()];
    let tip = edge[Math.floor(rand() * edge.length)];
    const size = 5 + Math.floor(rand() * 5);
    for (let i = 0; i < size; i++) {
      const [dq, dr] = NB[Math.floor(rand() * NB.length)];
      const nq = tip.q + dq;
      const nr = tip.r + dr;
      if (roadKeySet.has(key(nq, nr))) continue;
      const k = key(nq, nr);
      if (!tiles.has(k)) {
        put(nq, nr);
        blobTiles.push({ q: nq, r: nr });
      }
      if (rand() < 0.6) tip = { q: nq, r: nr };
    }
  }

  // Select an accessible boundary only after the original island and portals are complete.
  // The approach converts existing land to road without changing walkable connectivity.
  const rewardOccupied = [...modules, ...attachments, ...portals, { q: endQ, r: endR }];
  const rewardChestArea = placeChest({
    walkable: [...tiles.values(), ...roads],
    occupied: rewardOccupied,
    spawn,
    marketDoor: mkDoor,
  });
  const approachBlocked = new Set(rewardOccupied.map(t => key(t.q, t.r)));
  const shorePath = hexPath(mkDoor, rewardChestArea.entry, {
    walkable: new Set([...tiles.keys(), ...roadKeySet]),
    road: roadKeySet,
    blocked: t => approachBlocked.has(key(t.q, t.r)),
  });
  if (!shorePath) throw new Error('Reward chest approach is unreachable from the market');
  const first = rewardChestArea.connection[0];
  const approachDq = first.q - rewardChestArea.entry.q;
  const approachDr = first.r - rewardChestArea.entry.r;
  const rewardApproach = [
    mkDoor,
    ...shorePath,
    ...rewardChestArea.connection,
    {
      q: rewardChestArea.chest.q - approachDq,
      r: rewardChestArea.chest.r - approachDr,
    },
    rewardChestArea.chest,
  ];
  const rewardReserved = new Set(
    [...rewardChestArea.tiles, ...rewardApproach].map(t => key(t.q, t.r)),
  );
  const rewardClearance = new Set(rewardReserved);
  for (const t of [...rewardChestArea.tiles, ...rewardApproach]) {
    for (const [dq, dr] of NB) rewardClearance.add(key(t.q + dq, t.r + dr));
  }
  for (const k of rewardReserved) taken.add(k);
  for (const t of rewardChestArea.tiles) put(t.q, t.r);
  for (let i = 1; i < rewardApproach.length; i++) {
    const a = rewardApproach[i - 1];
    const b = rewardApproach[i];
    connect(a.q, a.r, b.q, b.r, '__start', true);
  }
  const roadIndices = new Map(roads.map((road, index) => [key(road.q, road.r), index]));
  for (const t of rewardApproach) {
    const k = key(t.q, t.r);
    const connections = [...(roadEdges.get(k) ?? [])].map(nk => {
      const [q, r] = nk.split(',').map(Number);
      return NB.findIndex(([dq, dr]) => q - t.q === dq && r - t.r === dr);
    });
    const info = getRoadModelAndRot(connections);
    roadKeySet.add(k);
    // Keep the terrain footprint for subsequent scenery generation; omit road underlays
    // from the returned terrain instead so extending the path does not move other landmarks.
    const road = {
      ...t,
      model: info.model,
      ox: 0,
      oz: 0,
      rotY: info.rotY,
      group: roadGroups.get(k) ?? '__start',
    };
    const index = roadIndices.get(k);
    if (index === undefined) {
      roadIndices.set(k, roads.length);
      roads.push(road);
    } else roads[index] = road;
  }

  // Reserve of outer islets
  const islets: TileRef[] = [];
  const isletSeen = new Set<string>();
  const iput = (q: number, r: number): void => {
    const k = key(q, r);
    if (tiles.has(k) || isletSeen.has(k) || rewardReserved.has(k)) return;
    isletSeen.add(k);
    islets.push({ q, r });
  };

  // Water: ring + connections (strictly excludes any land, road or building)
  const isLand = (q: number, r: number): boolean => {
    const k = key(q, r);
    return tiles.has(k) || roadKeySet.has(k) || taken.has(k) || isletSeen.has(k);
  };

  const waters: TileRef[] = [];
  const wseen = new Set<string>();
  // ponytail: no fixed 260-water cap; wseen deduplicates coordinates so waters are bounded by the
  // 1-ring shoreline around tiles/roads/islets, <= 8 islet bridges (<= 32 steps each), and 4 row endcaps.
  const wput = (q: number, r: number): void => {
    const k = key(q, r);
    if (!isLand(q, r) && !wseen.has(k)) {
      wseen.add(k);
      waters.push({ q, r });
    }
  };

  for (const t of blobTiles) {
    for (const [dq, dr] of NB) wput(t.q + dq, t.r + dr);
  }

  // Islets with mountains
  const NB6V: readonly (readonly [number, number])[] = [
    [1, 0],
    [0.5, -0.866],
    [-0.5, -0.866],
    [-1, 0],
    [-0.5, 0.866],
    [0.5, 0.866],
  ];
  const allGrass = [...tiles.values()];
  const gcx = allGrass.reduce((n, t) => n + t.q, 0) / allGrass.length;
  const gcy = allGrass.reduce((n, t) => n + t.r, 0) / allGrass.length;
  const edgeTiles = allGrass.filter(t =>
    NB.some(([dq, dr]) => !tiles.has(key(t.q + dq, t.r + dr))),
  );
  const pool = edgeTiles.length ? edgeTiles : allGrass;
  const ridge: Placed[] = [];
  const isletDecor: Placed[] = [];
  const mounts = space
    ? SPACE_MOUNTS
    : pirate
      ? [...PIRATE_TREES, ...PIRATE_ROCKS]
      : (japan || desert || snow || lava || zombie || cemetery || cyber
          ? ['mountain_A', 'mountain_B', 'mountain_C']
          : [
              'mountain_A',
              'mountain_B',
              'mountain_C',
              'mountain_A_grass',
              'mountain_B_grass',
              'mountain_C_grass',
              'mountain_A_grass_trees',
              'mountain_B_grass_trees',
              'mountain_C_grass_trees',
            ]
        ).map(m => `${G}/decoration/nature/${m}.gltf`);
  const centers: TileRef[] = [];
  const nR = 6 + Math.floor(rand() * 3);
  const SZ = [3, 5, 7];
  const clearOf = (q: number, r: number): boolean =>
    !rewardReserved.has(key(q, r)) &&
    !NB.some(
      ([dq, dr]) => tiles.has(key(q + dq, r + dr)) || rewardReserved.has(key(q + dq, r + dr)),
    );
  const isletTreeModels = zombie
    ? [ZOMBIE_MODELS.wheelsStack, ZOMBIE_MODELS.barrel, ZOMBIE_MODELS.trashBags]
    : cyber
      ? [...CYBER.isletProps]
      : space
        ? [...SPACE_ROCKS, ...SPACE_PLANTS]
        : japan
          ? [JAPAN_KIT.tree, JAPAN_KIT.lantern]
          : cemetery
            ? [...CEMETERY_ROCKS, ...CEMETERY_TREES]
            : pirate
              ? [...PIRATE_TREES, ...PIRATE_ROCKS]
              : desert || snow || lava
                ? [
                    `${G}/decoration/nature/rock_single_A.gltf`,
                    `${G}/decoration/nature/rock_single_B.gltf`,
                  ]
                : [
                    `${G}/decoration/nature/tree_single_A.gltf`,
                    `${G}/decoration/nature/tree_single_B.gltf`,
                    `${G}/decoration/nature/trees_A_medium.gltf`,
                  ];

  for (let i = 0; i < nR; i++) {
    let center: TileRef | null = null;
    for (let tr = 0; tr < 80 && !center; tr++) {
      const e = pool[Math.floor(rand() * pool.length)];
      const vx = e.q + e.r / 2 - gcx;
      const vz = (e.r - gcy) * 0.866;
      let bi = 0;
      let bd = -Infinity;
      NB6V.forEach((v, di) => {
        const d = v[0] * vx + v[1] * vz;
        if (d > bd) {
          bd = d;
          bi = di;
        }
      });
      const steps = 6 + Math.floor(rand() * 2);
      const c = { q: e.q + NB[bi][0] * steps, r: e.r + NB[bi][1] * steps };
      if (tiles.has(key(c.q, c.r)) || !clearOf(c.q, c.r)) continue;
      if (centers.some(o => dist(c.q - o.q, c.r - o.r) < 5)) continue;
      center = c;
    }
    if (!center) continue;
    centers.push(center);

    {
      let p = { ...center };
      const own = new Set<string>();
      const shore = (t: TileRef): number => Math.min(...pool.map(e => dist(t.q - e.q, t.r - e.r)));
      const isGrass = (t: TileRef): boolean => isLand(t.q, t.r);
      for (let s = 0; s < 32; s++) {
        if (isGrass(p)) break;
        const nbs = NB.map(([dq, dr]) => ({ q: p.q + dq, r: p.r + dr }));
        if (nbs.some(t => isGrass(t))) break;
        const nxt = nbs.filter(t => !isGrass(t) && !own.has(key(t.q, t.r)));
        if (nxt.some(t => wseen.has(key(t.q, t.r)))) break;
        nxt.sort((a, b) => shore(a) - shore(b));
        const step = nxt[0];
        if (!step) break;
        wput(step.q, step.r);
        own.add(key(step.q, step.r));
        p = step;
      }
    }

    const size = SZ[Math.floor(rand() * SZ.length)];
    iput(center.q, center.r);
    const grown: TileRef[] = [{ q: center.q, r: center.r }];
    for (let g = 0; g < NB.length && grown.length < size; g++) {
      const [dq, dr] = NB[(i + g) % NB.length];
      const nq = center.q + dq;
      const nr = center.r + dr;
      if (roadKeySet.has(key(nq, nr)) || !clearOf(nq, nr)) continue;
      iput(nq, nr);
      grown.push({ q: nq, r: nr });
    }
    for (const t of grown) for (const [dq, dr] of NB) wput(t.q + dq, t.r + dr);
    grown.forEach((t, gi) => {
      // gi 0 is the islet centre, where the mountain/rock sits: skip it so no tree lands inside it
      if (gi === 0 || grown.length < 5 || gi % 2 !== 0) return;
      isletDecor.push({
        ...t,
        model: isletTreeModels[Math.floor(rand() * isletTreeModels.length)],
        ox: (rand() - 0.5) * 0.4,
        oz: (rand() - 0.5) * 0.4,
        rotY: rand() * Math.PI * 2,
        s: 0.8 + rand() * 0.5,
      });
    });
    // Zombie: most of the backdrop is a ruined skyline; every third block stays a sooty mountain
    const skyline = zombie && i % 3 !== 2;
    const skylinePool = size >= 5 ? ZOMBIE_CITY_TALL : [...ZOMBIE_CITY_LOW, ...ZOMBIE_CITY_TALL];
    ridge.push({
      ...center,
      model: skyline
        ? skylinePool[Math.floor(rand() * skylinePool.length)]
        : cyber
          ? CYBER.platforms[Math.floor(rand() * CYBER.platforms.length)]
          : mounts[Math.floor(rand() * mounts.length)],
      ox: 0,
      oz: 0,
      rotY: rand() * Math.PI * 2,
      s: size <= 3 ? 1.6 + rand() * 0.6 : size <= 5 ? 2.2 + rand() * 0.8 : 2.8 + rand() * 0.8,
    });
  }

  // Water ring around grass and roads
  for (const t of [...tiles.values(), ...roads]) {
    for (const [dq, dr] of NB) {
      wput(t.q + dq, t.r + dr);
    }
  }
  const rows = [...tiles.values()].map(t => t.r);
  const minR = Math.min(...rows);
  const maxR = Math.max(...rows);
  for (let r = minR - 1; r <= maxR + 1; r++) {
    const qs = [...tiles.values()].filter(t => t.r === r).map(t => t.q);
    if (!qs.length) continue;
    const lo = Math.min(...qs);
    const hi = Math.max(...qs);
    wput(lo - 1, r);
    wput(lo - 2, r);
    wput(hi + 1, r);
    wput(hi + 2, r);
  }

  // Decoration on free grass (trees and rocks)
  const busy = new Set<string>([
    ...rewardClearance,
    ...roadKeySet,
    ...modules.map(m => key(m.q, m.r)),
    ...attachments.map(x => key(x.q, x.r)),
    key(endQ, endR),
    key(spawn.q, spawn.r),
  ]);
  const free = [...tiles.values()].filter(t => !busy.has(key(t.q, t.r)));
  for (let i = free.length - 1; i > 0; i--) {
    const j = Math.floor(rand() * (i + 1));
    [free[i], free[j]] = [free[j], free[i]];
  }
  const CACTUS = [
    `${G}/decoration/nature/cactus_1.glb`,
    `${G}/decoration/nature/cactus_2.glb`,
    `${G}/decoration/nature/cactus_3.glb`,
    `${G}/decoration/nature/cactus_4.glb`,
  ];
  const SNOW = [
    `${G}/decoration/nature/snowman.glb`,
    `${G}/decoration/nature/pine_snow.glb`,
    `${G}/decoration/nature/tree_snow.glb`,
  ];
  const decorModels = zombie
    ? [...ZOMBIE_JUNK]
    : cyber
      ? [...CYBER.decor]
      : space
        ? [...SPACE_ROCKS, ...SPACE_PLANTS, SPACE_SOLAR_PANEL]
        : japan
          ? [
              JAPAN_KIT.tree,
              JAPAN_KIT.lantern,
              `${G}/decoration/nature/rock_single_A.gltf`,
              `${G}/decoration/nature/rock_single_B.gltf`,
            ]
          : cemetery
            ? [...CEMETERY_GRAVES, ...CEMETERY_TREES, ...CEMETERY_ROCKS]
            : pirate
              ? [...PIRATE_TREES, ...PIRATE_ROCKS, ...PIRATE_PROPS]
              : desert
                ? [
                    `${G}/decoration/nature/rock_single_A.gltf`,
                    `${G}/decoration/nature/rock_single_B.gltf`,
                    ...CACTUS,
                  ]
                : snow
                  ? [
                      `${G}/decoration/nature/rock_single_A.gltf`,
                      `${G}/decoration/nature/rock_single_B.gltf`,
                      ...SNOW,
                    ]
                  : lava
                    ? [
                        `${G}/decoration/nature/rock_single_A.gltf`,
                        `${G}/decoration/nature/rock_single_B.gltf`,
                      ]
                    : [
                        `${G}/decoration/nature/trees_A_medium.gltf`,
                        `${G}/decoration/nature/tree_single_A.gltf`,
                        `${G}/decoration/nature/tree_single_B.gltf`,
                        `${G}/decoration/nature/rock_single_A.gltf`,
                        `${G}/decoration/nature/rock_single_B.gltf`,
                      ];
  // ponytail: no fixed 40-prop cap; decorCap is bounded at 1/3 of free grass tiles (further thinned in zombie)
  // so decoration density stays constant as districts grow. Existing worlds with > 120 free tiles
  // intentionally consume additional rand() draws here, which shifts only downstream clouds and
  // peninsula blobDecor (all roads, districts, buildings, and islets are already placed above).
  const decorCap = Math.floor(free.length / 3);
  const decor: Placed[] = free.slice(0, zombie ? zombieThin(decorCap) : decorCap).map((t, i) => {
    const model = decorModels[i % decorModels.length];
    // Draw jitter before centering pirate red_x so every prop consumes 3 rand() calls.
    const ox = (rand() - 0.5) * 0.5;
    const oz = (rand() - 0.5) * 0.5;
    const centered = model.endsWith('/red_x.glb');
    return {
      ...t,
      model,
      ox: centered ? 0 : ox,
      oz: centered ? 0 : oz,
      rotY: rand() * Math.PI * 2,
    };
  });

  const boundTiles = Math.max(...[...tiles.values(), ...roads].map(t => dist(t.q, t.r)), 3);
  const clouds: Cloud[] = Array.from({ length: 5 }, (_, i) => ({
    x: (rand() - 0.5) * boundTiles * 4,
    z: (rand() - 0.5) * boundTiles * 4,
    y: 5.5 + rand() * 2.5,
    model: `${G}/decoration/nature/cloud_${i % 2 === 0 ? 'big' : 'small'}.gltf`,
  }));

  const TUMBLEWEED = `${G}/decoration/nature/tumbleweed_lowpoly.glb`;
  const blobDecor = zombie
    ? [...ZOMBIE_JUNK]
    : cyber
      ? [...CYBER.decor]
      : space
        ? [SPACE_ROCKS[0], SPACE_ROCKS[2], SPACE_SOLAR_PANEL, ...SPACE_LANDMARKS, ...SPACE_PLANTS]
        : japan
          ? [...JAPAN_KIT.decor]
          : cemetery
            ? [
                ...CEMETERY_LANDMARKS,
                ...CEMETERY_LIGHTS,
                ...CEMETERY_PROPS,
                ...CEMETERY_GRAVES.slice(0, 3),
                ...CEMETERY_TREES,
              ]
            : pirate
              ? [...PIRATE_PROPS, ...PIRATE_ROCKS]
              : desert
                ? [
                    `${G}/decoration/nature/rock_single_A.gltf`,
                    `${G}/decoration/nature/rock_single_B.gltf`,
                    ...CACTUS,
                    TUMBLEWEED,
                    'proc:huesos',
                  ]
                : snow
                  ? [
                      `${G}/decoration/nature/rock_single_A.gltf`,
                      `${G}/decoration/nature/rock_single_B.gltf`,
                      ...SNOW,
                    ]
                  : lava
                    ? [
                        `${G}/decoration/nature/rock_single_A.gltf`,
                        `${G}/decoration/nature/rock_single_B.gltf`,
                      ]
                    : [
                        `${G}/decoration/nature/tree_single_A.gltf`,
                        `${G}/decoration/nature/tree_single_B.gltf`,
                        `${G}/decoration/nature/trees_A_medium.gltf`,
                        `${G}/decoration/nature/rock_single_A.gltf`,
                        `${G}/decoration/nature/rock_single_B.gltf`,
                        `${G}/decoration/props/tent.gltf`,
                        `${G}/decoration/props/barrel.gltf`,
                        `${G}/decoration/props/crate_A_small.gltf`,
                      ];
  blobTiles.forEach((t, i) => {
    if (i % 2 !== 0) return;
    // Zombie: one blob prop in seven is dropped (the biome keeps 15% fewer props)
    if (zombie && i % 14 === 6) return;
    // A blob tile may already carry the main decoration (trees/rocks): never stack two props
    if (decor.some(d => d.q === t.q && d.r === t.r)) return;
    const model = blobDecor[Math.floor(rand() * blobDecor.length)];
    const ox = (rand() - 0.5) * 0.4;
    const oz = (rand() - 0.5) * 0.4;
    const centered = model.endsWith('/red_x.glb');
    decor.push({
      ...t,
      model,
      ox: centered ? 0 : ox,
      oz: centered ? 0 : oz,
      rotY: rand() * Math.PI * 2,
      s: 0.8 + rand() * 0.6,
    });
  });
  // Vegetation guarantee (the pool's randomness might omit it)
  if (desert) {
    const has = new Set(decor.map(d => d.model));
    const needs: string[] = [];
    if (!CACTUS.some(c => has.has(c))) needs.push(CACTUS[Math.floor(rand() * CACTUS.length)]);
    if (!has.has(TUMBLEWEED)) needs.push(TUMBLEWEED);
    for (const need of needs) {
      if (has.has(need)) continue;
      const spot =
        blobTiles.find(t => !decor.some(d => d.q === t.q && d.r === t.r)) ??
        free.find(t => !decor.some(d => d.q === t.q && d.r === t.r));
      if (!spot) break;
      decor.push({ ...spot, model: need, ox: 0, oz: 0, rotY: rand() * Math.PI * 2, s: 1 });
      has.add(need);
    }
  }
  if (snow && !SNOW.some(s => decor.some(d => d.model === s))) {
    const spot =
      blobTiles.find(t => !decor.some(d => d.q === t.q && d.r === t.r)) ??
      free.find(t => !decor.some(d => d.q === t.q && d.r === t.r));
    if (spot) {
      const pick = SNOW[Math.floor(rand() * SNOW.length)];
      decor.push({ ...spot, model: pick, ox: 0, oz: 0, rotY: rand() * Math.PI * 2, s: 1 });
    }
  }
  if (space && !SPACE_LANDMARKS.some(l => decor.some(d => d.model === l))) {
    const spot =
      blobTiles.find(t => !decor.some(d => d.q === t.q && d.r === t.r)) ??
      free.find(t => !decor.some(d => d.q === t.q && d.r === t.r));
    if (spot) {
      const pick = SPACE_LANDMARKS[Math.floor(rand() * SPACE_LANDMARKS.length)];
      decor.push({ ...spot, model: pick, ox: 0, oz: 0, rotY: rand() * Math.PI * 2, s: 1 });
    }
  }
  // Cemetery: a monument and a lit prop are guaranteed (the pool's randomness might omit them)
  if (cemetery) {
    for (const pool of [CEMETERY_LANDMARKS, CEMETERY_LIGHTS]) {
      if (pool.some(m => decor.some(d => d.model === m))) continue;
      const spot =
        blobTiles.find(t => !decor.some(d => d.q === t.q && d.r === t.r)) ??
        free.find(t => !decor.some(d => d.q === t.q && d.r === t.r));
      if (!spot) break;
      const pick = pool[Math.floor(rand() * pool.length)];
      decor.push({ ...spot, model: pick, ox: 0, oz: 0, rotY: rand() * Math.PI * 2, s: 1 });
    }
  }
  if (japan) {
    for (const tg of toriiGates) {
      decor.push({
        q: tg.q,
        r: tg.r,
        model: JAPAN_KIT.torii,
        ox: 0,
        oz: 0,
        rotY: faceDoor(tg.q, tg.r, tg.targetQ, tg.targetR),
        s: 1.0,
      });
    }
    if (!decor.some(d => d.model === JAPAN_KIT.tree)) {
      const spot =
        blobTiles.find(t => !decor.some(d => d.q === t.q && d.r === t.r)) ??
        free.find(t => !decor.some(d => d.q === t.q && d.r === t.r));
      if (spot) {
        decor.push({
          ...spot,
          model: JAPAN_KIT.tree,
          ox: 0,
          oz: 0,
          rotY: rand() * Math.PI * 2,
          s: 1,
        });
      }
    }
  }
  decor.push(...isletDecor);

  // Zombies: a handful rooted on the grass a couple of tiles from the road, in the background
  // (the engine animates them in place), plus a few campfires a little further out.
  if (zombie) {
    const nearRoad = (t: TileRef, d: number): boolean =>
      roads.some(rd => dist(t.q - rd.q, t.r - rd.r) === d);
    const taken = (t: TileRef): boolean => decor.some(d => d.q === t.q && d.r === t.r);
    const picked: TileRef[] = [];
    const pick = (cands: TileRef[], max: number, gap: number): void => {
      for (const t of cands) {
        if (picked.length >= max) break;
        if (taken(t) || picked.some(o => dist(t.q - o.q, t.r - o.r) < gap)) continue;
        picked.push(t);
      }
    };
    const roadGap = (t: TileRef): number =>
      Math.min(...roads.map(rd => dist(t.q - rd.q, t.r - rd.r)));
    const zombieMax = zombieThin(6);
    pick(
      free.filter(t => roadGap(t) === 2),
      zombieMax,
      3,
    );
    if (picked.length < 4)
      pick(
        free.filter(t => roadGap(t) === 3),
        zombieMax,
        2,
      );
    picked.forEach((spot, i) => {
      decor.push({
        ...spot,
        model: ZOMBIE_CHARACTER_POOL[i % ZOMBIE_CHARACTER_POOL.length],
        ox: (rand() - 0.5) * 0.3,
        oz: (rand() - 0.5) * 0.3,
        rotY: rand() * Math.PI * 2,
      });
    });
    const fires: TileRef[] = [];
    for (const t of free.filter(f => nearRoad(f, 2) || nearRoad(f, 3))) {
      if (fires.length >= 3) break;
      if (taken(t) || picked.some(o => dist(t.q - o.q, t.r - o.r) < 2)) continue;
      if (fires.some(o => dist(t.q - o.q, t.r - o.r) < 4)) continue;
      fires.push(t);
    }
    for (const spot of fires) {
      decor.push({ ...spot, model: ZOMBIE_CAMPFIRE, ox: 0, oz: 0, rotY: rand() * Math.PI * 2 });
    }
  }

  // Desert bones, campfire, windmill and ranch fences (Wild West immersion)
  if (desert) {
    for (let i = 0; i < 2; i++) {
      const boneSpot = free.find(t => !decor.some(d => d.q === t.q && d.r === t.r));
      if (!boneSpot) break;
      decor.push({
        ...boneSpot,
        model: 'proc:huesos',
        ox: 0,
        oz: 0,
        rotY: rand() * Math.PI * 2,
        s: 0.9 + rand() * 0.3,
      });
    }
    decor.push(...desertExtraDecor(free, roads, decor, `${subjectId}:${u.id}`));
  }

  // Moon craters: 3 on free tiles spread along the seeded order (not the first ones in a row);
  // procedural and flat, so the student walks over them
  if (space) {
    const open = free.filter(t => !decor.some(d => d.q === t.q && d.r === t.r));
    for (let i = 0; i < SPACE_CRATERS && open.length > 0; i++) {
      const spot = open[Math.floor(((i + 0.5) * open.length) / SPACE_CRATERS)];
      decor.push({
        ...spot,
        model: 'proc:crater',
        ox: (rand() - 0.5) * 0.2,
        oz: (rand() - 0.5) * 0.2,
        rotY: rand() * Math.PI * 2,
        s: 0.8 + rand() * 0.5,
      });
    }
  }
  // Props only next to the market: barrels and crates (desert, snow, lava and zombie), supply
  // crates (space), a coffin and urns (cemetery), supplies and street security (cyberpunk)
  if (desert || snow || lava || space || zombie || cemetery || cyber) {
    const marketProps = zombie
      ? [ZOMBIE_MODELS.barrel, ZOMBIE_MODELS.trafficCone, ZOMBIE_MODELS.trashBags]
      : cyber
        ? [...CYBER.marketProps]
        : space
          ? [SPACE_CRATE, SPACE_SOLAR_PANEL, SPACE_CRATE]
          : cemetery
            ? CEMETERY_MARKET_PROPS
            : [
                `${G}/decoration/props/barrel.gltf`,
                `${G}/decoration/props/crate_A_small.gltf`,
                `${G}/decoration/props/crate_open.gltf`,
              ];
    const nearMarket = free
      .filter(
        t =>
          dist(t.q - mkSpot.q, t.r - mkSpot.r) === 1 &&
          !decor.some(d => d.q === t.q && d.r === t.r),
      )
      .slice(0, 3);
    nearMarket.forEach((spot, i) => {
      decor.push({
        ...spot,
        model: marketProps[i % marketProps.length],
        ox: 0,
        oz: 0,
        rotY: rand() * Math.PI * 2,
        s: 0.9 + rand() * 0.3,
      });
    });
  }
  // Pirate only: a pier on the sand/water boundary next to the market, long
  // axis toward the water. Width matches one hex face (see PIRATE_SCALE).
  if (pirate) {
    const waterKeys = new Set(waters.map(w => key(w.q, w.r)));
    const dockCandidates = free.filter(
      t =>
        dist(t.q - mkSpot.q, t.r - mkSpot.r) === 1 &&
        NB.some(([dq, dr]) => waterKeys.has(key(t.q + dq, t.r + dr))),
    );
    const dockSpot =
      dockCandidates.find(t => !decor.some(d => d.q === t.q && d.r === t.r)) ?? dockCandidates[0];
    if (dockSpot) {
      // The landmark takes priority over a generic coastal prop without reshuffling scenery.
      const propIndex = decor.findIndex(d => d.q === dockSpot.q && d.r === dockSpot.r);
      if (propIndex !== -1) decor.splice(propIndex, 1);
      const [dq, dr] = NB.find(([aq, ar]) => waterKeys.has(key(dockSpot.q + aq, dockSpot.r + ar)))!;
      const wq = dockSpot.q + dq;
      const wr = dockSpot.r + dr;
      decor.push({
        ...dockSpot,
        model: `${PIRATE_DIR}/dock.glb`,
        ox: dq * 0.8,
        oz: dr * 0.8,
        rotY: faceDoor(dockSpot.q, dockSpot.r, wq, wr) - Math.PI / 2,
      });
    }
  }

  // Talking characters. Every biome: the librarian waits on a free tile next to the start road and
  // keeps the annexes already read. The annexes themselves stay in their chests, as in any other
  // biome. Deterministic: `free` is seeded. Placed after everything else (no `rand()`), so no
  // layout moves.
  const npcs: NpcSpot[] = [];
  {
    /** A start-stretch road tile next to `t` (the character's door), if any. */
    const nextToStart = (t: TileRef): TileRef | undefined =>
      NB.map(([dq, dr]) => ({ q: t.q + dq, r: t.r + dr })).find(
        n => roadGroups.get(key(n.q, n.r)) === '__start',
      );
    const librarySpot = [...free]
      .filter(t => !(t.q === spawn.q && t.r === spawn.r) && !taken.has(key(t.q, t.r)))
      .filter(t => dist(t.q - mkSpot.q, t.r - mkSpot.r) >= 2 && nextToStart(t))
      .sort((a, b) => dist(a.q - spawn.q, a.r - spawn.r) - dist(b.q - spawn.q, b.r - spawn.r))[0];
    const decorKeys = new Set(decor.map(d => key(d.q, d.r)));
    const buildings: TileRef[] = [...modules, ...attachments, { q: endQ, r: endR }];
    const npcTaken = new Set<string>();
    // Ideally two tiles away from any building, so its talk prompt never competes with a tower's
    // or a chest's panel (those win in the HUD); one tile if the stretch is too crowded
    const isOpen = (t: TileRef, gap: number): boolean => {
      const k = key(t.q, t.r);
      return (
        tiles.has(k) &&
        !busy.has(k) &&
        !decorKeys.has(k) &&
        !npcTaken.has(k) &&
        buildings.every(b => dist(t.q - b.q, t.r - b.r) >= gap) &&
        // Never next to a zone's portal (HU-58): the guide and the portal would hide each other
        portals.every(p => dist(t.q - p.q, t.r - p.r) >= 2)
      );
    };
    /**
     * Two open tiles next to a road of `group`, the closest to `near` first; null if none. `gaps`:
     * how far from every building, best first (the librarian stands right next to the start road).
     */
    const patrolNextTo = (
      group: string,
      near: TileRef,
      gaps: readonly number[] = [2, 1],
    ): [TileRef, TileRef] | null => {
      const nextToStretch = (t: TileRef): boolean =>
        NB.some(([dq, dr]) => roadGroups.get(key(t.q + dq, t.r + dr)) === group);
      const byDistance = [...free].sort(
        (a, b) => dist(a.q - near.q, a.r - near.r) - dist(b.q - near.q, b.r - near.r),
      );
      for (const gap of gaps) {
        for (const t of byDistance) {
          if (!isOpen(t, gap) || !nextToStretch(t)) continue;
          const to = NB.map(([dq, dr]) => ({ q: t.q + dq, r: t.r + dr })).find(n => isOpen(n, gap));
          if (to) return [t, to];
        }
      }
      return null;
    };
    const place = (
      at: TileRef,
      patrolTo: TileRef,
      character: NpcCharacter,
      role: NpcSpot['role'],
      moduleId: string,
      modelOverride?: string,
    ): void => {
      npcs.push({
        q: at.q,
        r: at.r,
        patrolTo,
        model: modelOverride ?? spaceNpcModel(character),
        character,
        role,
        moduleId,
      });
      npcTaken.add(key(at.q, at.r));
      npcTaken.add(key(patrolTo.q, patrolTo.r));
    };
    // Archibaldo, the guide of every course, is the same in every biome, Japan included. A crowded
    // start used to leave it out: it may now stand right next to a building, and if there is no
    // room to pace at all it stands still on one tile next to the start road.
    const nextToStartRoad = (t: TileRef): boolean =>
      NB.some(([dq, dr]) => roadGroups.get(key(t.q + dq, t.r + dr)) === '__start');
    const near = librarySpot ?? spawn;
    const standStill = [...free]
      .sort((a, b) => dist(a.q - near.q, a.r - near.r) - dist(b.q - near.q, b.r - near.r))
      .find(t => isOpen(t, 0) && nextToStartRoad(t));
    const library =
      patrolNextTo('__start', near, [1, 0]) ??
      (standStill ? ([standStill, standStill] as [TileRef, TileRef]) : null);
    if (library) place(library[0], library[1], LIBRARIAN, 'librarian', LIBRARY_ID);
  }

  // Volcanoes: new volcano-type islets only in the lava biome (they do not replace existing ones)
  const volcanoes: TileRef[] = [];
  if (lava && ridge.length) {
    // Candidates: ridge entries close to the main road (spawn -> castle)
    // The road goes roughly from q=-2 to endQ, with variable r
    const roadQs = roads.map(r => r.q);
    const minRoadQ = Math.min(...roadQs, -2);
    const maxRoadQ = Math.max(...roadQs, endQ);
    const roadQCenter = (minRoadQ + maxRoadQ) / 2;

    const volcanoCandidates = ridge
      .map((p, i) => ({ ...p, idx: i, distToPath: Math.abs(p.q - roadQCenter) }))
      .filter(p => p.distToPath <= 6) // Near the road's horizontal axis (more permissive)
      .sort((a, b) => a.distToPath - b.distToPath);

    // Fallback: if there are no candidates near the road, use those closest to the center
    const finalCandidates = volcanoCandidates.length
      ? volcanoCandidates
      : ridge
          .map((p, i) => ({ ...p, idx: i, distToPath: Math.abs(p.q - roadQCenter) }))
          .sort((a, b) => a.distToPath - b.distToPath);

    if (finalCandidates.length) {
      // Randomize candidates (but keeping priority by proximity to the road)
      for (let i = finalCandidates.length - 1; i > 0; i--) {
        const j = Math.floor(rand() * (i + 1));
        [finalCandidates[i], finalCandidates[j]] = [finalCandidates[j], finalCandidates[i]];
      }
      // 1-2 new volcanoes near the road (max 2 in total)
      const nV = Math.min(1 + Math.floor(rand() * 2), finalCandidates.length);
      for (const c of finalCandidates.slice(0, nV)) {
        ridge.push({
          q: c.q,
          r: c.r,
          model: VOLCANO,
          ox: 0,
          oz: 0,
          rotY: rand() * Math.PI * 2,
          s: (c.s ?? 2) * 3,
        });
        volcanoes.push({ q: c.q, r: c.r });
      }
    }
  }

  // Cleanup of decor on top of buildings
  const reserved = new Set<string>([
    key(spawn.q, spawn.r),
    key(endQ, endR),
    ...modules.map(m => key(m.q, m.r)),
    ...attachments.map(x => key(x.q, x.r)),
  ]);
  for (let i = decor.length - 1; i >= 0; i--) {
    if (reserved.has(key(decor[i].q, decor[i].r))) decor.splice(i, 1);
  }

  // Cyberpunk: guard each skyscraper from nearby tiles; do not place a robot on its roof/spire.
  if (cyber) {
    const pick = <T>(a: readonly T[]): T => a[Math.floor(rand() * a.length)];
    const used = new Set(decor.map(d => key(d.q, d.r)));
    for (const m of modules.filter(x => !x.moduleId.startsWith('__'))) {
      const near = free
        .filter(t => dist(t.q - m.q, t.r - m.r) <= 2 && !used.has(key(t.q, t.r)))
        .sort((a, b) => dist(a.q - m.q, a.r - m.r) - dist(b.q - m.q, b.r - m.r));
      const guards = [
        pick(CYBER.robots.ground),
        pick(CYBER.robots.ground),
        pick(CYBER.robots.flying),
      ];
      near.slice(0, guards.length).forEach((t, i) => {
        used.add(key(t.q, t.r));
        decor.push({ ...t, model: guards[i], ox: 0, oz: 0, rotY: faceDoor(t.q, t.r, m.q, m.r) });
      });
    }
  }

  // Final water cleanup to ensure no water cell coincides with land, roads, islets or buildings
  const finalLand = new Set<string>([...tiles.keys(), ...roadKeySet, ...isletSeen, ...taken]);
  const finalWaters = waters.filter(w => !finalLand.has(key(w.q, w.r)));
  // The spur extends beyond the old island's water budget; give its complete shore a backing.
  const finalWaterKeys = new Set(finalWaters.map(t => key(t.q, t.r)));
  for (const t of [...rewardChestArea.tiles, ...rewardChestArea.connection]) {
    for (const [dq, dr] of NB) {
      const q = t.q + dq,
        r = t.r + dr,
        k = key(q, r);
      if (!finalLand.has(k) && !finalWaterKeys.has(k)) {
        finalWaters.push({ q, r });
        finalWaterKeys.add(k);
      }
    }
  }

  // Zombie: the "water" is a grass field; run a street across it (pack street pieces) with
  // barricades and wrecks standing on it, and scatter junk on the rest of the field.
  const streets: Placed[] = [];
  if (zombie) {
    // Widen the field by two rings so a street fits across it
    const taken2 = new Set<string>([...finalLand, ...finalWaters.map(w => key(w.q, w.r))]);
    for (let ring = 0; ring < 2; ring++) {
      for (const t of [...finalWaters]) {
        for (const [dq, dr] of NB) {
          const k = key(t.q + dq, t.r + dr);
          if (taken2.has(k)) continue;
          taken2.add(k);
          finalWaters.push({ q: t.q + dq, r: t.r + dr });
        }
      }
    }
    const streetRows = pickStreetRows(finalWaters);
    const onStreet = new Set(streetRows.map(s => s.r));
    for (const row of streetRows) {
      const pieces = Math.floor(row.len / 1.8);
      for (let i = 0; i < pieces; i++) {
        const center = row.from - 0.5 + 0.9 + i * 1.8;
        const q = Math.floor(center);
        const piece = { q, r: row.r, ox: center - q, oz: 0, rotY: Math.PI / 2 };
        const mid = Math.floor(pieces / 2);
        streets.push({
          ...piece,
          model:
            i === mid
              ? ZOMBIE_MODELS.crosswalk
              : i % 3 === 1
                ? ZOMBIE_MODELS.streetCracked
                : ZOMBIE_MODELS.streetStraight,
        });
        if (i % 4 === 2) {
          decor.push({ ...piece, model: ZOMBIE_MODELS.trafficBarrier, oz: 0.15, rotY: 0.2 });
        } else if (i % 4 === 0 && i > 0) {
          decor.push({ ...piece, model: ZOMBIE_MODELS.containerRed, oz: -0.35, rotY: 0.1 });
        }
      }
    }
    const wasteTiles = finalWaters
      .filter((t, i) => !onStreet.has(t.r) && i % 5 === 0)
      .slice(0, zombieThin(24));
    wasteTiles.forEach((t, i) => {
      decor.push({
        ...t,
        model: ZOMBIE_WASTELAND[i % ZOMBIE_WASTELAND.length],
        ox: (rand() - 0.5) * 0.4,
        oz: (rand() - 0.5) * 0.4,
        rotY: rand() * Math.PI * 2,
      });
    });

    // Background zombies: a few stand still in the wasteland, away from the path and off the
    // street, so none of them blocks the way. No rand() here: the rest of the layout is unchanged.
    const standing: TileRef[] = [];
    for (const t of finalWaters) {
      if (standing.length >= ZOMBIE_BACKDROP_MAX) break;
      if (onStreet.has(t.r) || wasteTiles.some(w => w.q === t.q && w.r === t.r)) continue;
      if (roads.some(rd => dist(t.q - rd.q, t.r - rd.r) < 3)) continue;
      if (standing.some(o => dist(t.q - o.q, t.r - o.r) < 3)) continue;
      standing.push(t);
    }
    standing.forEach((t, i) => {
      decor.push({
        q: t.q,
        r: t.r,
        ox: 0,
        oz: 0,
        model: ZOMBIE_CHARACTER_POOL[i % 2],
        rotY: (i * 2 * Math.PI) / 3,
      });
    });
  }

  return {
    tiles: [...tiles.values()].filter(t => !roadKeySet.has(key(t.q, t.r))),
    rewardChestArea,
    waters: finalWaters,
    roads,
    castle: {
      q: endQ,
      r: endR,
      model: zombie
        ? ZOMBIE_MODELS.waterTower
        : cyber
          ? CYBER.castle
          : (buildings?.castle ?? `${G}/buildings/${color}/building_castle_${color}.gltf`),
      ox: 0,
      oz: 0,
      rotY: faceDoor(endQ, endR, castleDoor.q, castleDoor.r),
      s: buildings?.castleScale ?? 1.3,
    },
    hqs: [],
    modules,
    attachments,
    decor: decor.filter(t => !rewardClearance.has(key(t.q, t.r))),
    clouds,
    islets,
    ridge,
    streets,
    volcanoes,
    npcs,
    portals,
    annexesByNpc: false,
    spawn,
    boundR: boundTiles + 2,
    biome,
  };
}

// — Map of the course's islands (hub /play/:id): one island per section —

export interface IslandEntry {
  id: string;
  attachments: number;
}

export interface PlacedIsland extends IslandEntry {
  cx: number;
  cy: number;
  r: number;
}

export interface Archipelago {
  islands: PlacedIsland[];
  /** Width of the SVG viewBox. */
  w: number;
  /** Height of the SVG viewBox (grows with the rows). */
  h: number;
  /** Dotted route that joins the islands in course order. */
  route: string;
}

const ISLANDS_BY_ROW = 3;
const ISLANDS_WIDTH = 1200;
const ISLANDS_X0 = 200;
const ISLANDS_DX = 400;
const ISLANDS_Y0 = 150;
const ISLANDS_DY = 270;
const ISLAND_R_BASE = 54;
const ISLAND_R_MAX = 82;

// ponytail: deterministic serpentine by order, no physics or RNG.
export function genIslandsLayout(sections: IslandEntry[]): Archipelago {
  const islands: PlacedIsland[] = sections.map((u, i) => {
    const row = Math.floor(i / ISLANDS_BY_ROW);
    const pos = i % ISLANDS_BY_ROW;
    const col = row % 2 === 0 ? pos : ISLANDS_BY_ROW - 1 - pos;
    return {
      ...u,
      cx: ISLANDS_X0 + col * ISLANDS_DX,
      cy: ISLANDS_Y0 + row * ISLANDS_DY,
      r: Math.min(ISLAND_R_MAX, ISLAND_R_BASE + u.attachments * 3),
    };
  });
  const rows = Math.ceil(sections.length / ISLANDS_BY_ROW);
  const h = rows === 0 ? 0 : ISLANDS_Y0 + (rows - 1) * ISLANDS_DY + ISLAND_R_MAX + 120;
  const route = islands.map((s, i) => `${i === 0 ? 'M' : 'L'}${s.cx},${s.cy}`).join(' ');
  return { islands, w: ISLANDS_WIDTH, h, route };
}
