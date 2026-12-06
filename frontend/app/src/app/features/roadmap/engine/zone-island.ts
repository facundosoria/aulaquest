import * as THREE from 'three';
import { addSelectionAura, SELECTION_GOLD } from './selection-aura';
import type { Biome } from '../domain/world-gen/world-gen';
import { buildPortal, type PortalState, type ZonePortal } from './zone-portal';

export type { PortalState } from './zone-portal';

/**
 * A zone (subsection) in the archipelago (HU-58): a small island of its own next to its unit's,
 * crowned by a portal the student goes through to play the zone. Procedural, so a zone needs no
 * extra 3D asset, and dressed with the colors of its unit's biome.
 */

/** Radius of a zone's island: about half a unit's, so it reads as part of it. */
export const ZONE_ISLAND_RADIUS = 2.4;

/** Sea between the unit's coast and its zones' islands. */
const ZONE_ISLAND_GAP = 2.6;

/** Angle between two zones of the same unit, around it (wider on a small ring if they would touch). */
const ZONE_SPREAD = 0.8;

/** Least distance between the centers of two zone islands: their size plus a channel of sea. */
const ZONE_ISLAND_APART = 2 * ZONE_ISLAND_RADIUS + 0.8;

/** Bounds of the map board the islands stay inside. */
const BOARD_X = 48;
const BOARD_Z = 32;

/** Where a zone island floats and which way its dock faces. */
export interface ZoneIslandSpot {
  readonly x: number;
  readonly z: number;
  /** Direction from the unit to the zone, in radians on the sea plane. */
  readonly angle: number;
}

/** Colors of the island by biome: sand around, ground on top. */
const GROUND: Partial<Record<Biome, { sand: number; top: number }>> = {
  meadow: { sand: 0xfae8b0, top: 0x6ab04c },
  desert: { sand: 0xfef08a, top: 0xe2b867 },
  snow: { sand: 0xbae6fd, top: 0xf1f5f9 },
  lava: { sand: 0x52525b, top: 0x3f3f46 },
  space: { sand: 0x94a3b8, top: 0x64748b },
  japan: { sand: 0xfecdd3, top: 0x86efac },
  zombie: { sand: 0x656e52, top: 0x4d5a3a },
  cemetery: { sand: 0x64748b, top: 0x475569 },
  cyberpunk: { sand: 0x1e293b, top: 0x312e81 },
  pirate: { sand: 0xfef08a, top: 0x65a30d },
};

/**
 * Islands of a unit's zones around it, centered on the side that faces the open sea (away from the
 * center of the archipelago), spread so they do not touch each other. When a ring around the unit
 * is full, the rest go to a farther ring, one island apart, instead of wrapping onto the first ones.
 * @param unitX unit island x
 * @param unitZ unit island z
 * @param unitRadius unit island radius
 * @param count zones of the unit
 */
export function zoneIslandSpots(
  unitX: number,
  unitZ: number,
  unitRadius: number,
  count: number,
): ZoneIslandSpot[] {
  const outward = unitX === 0 && unitZ === 0 ? Math.PI / 2 : Math.atan2(unitZ, unitX);
  const spots: ZoneIslandSpot[] = [];
  for (let ring = 0; spots.length < count; ring++) {
    const distance = unitRadius + ZONE_ISLAND_GAP + ZONE_ISLAND_RADIUS + ring * ZONE_ISLAND_APART;
    // Angle whose chord on this ring keeps two islands apart
    const least = 2 * Math.asin(Math.min(1, ZONE_ISLAND_APART / (2 * distance)));
    const step = Math.max(ZONE_SPREAD, least);
    const inRing = Math.min(Math.max(1, Math.floor((2 * Math.PI) / step)), count - spots.length);
    for (let index = 0; index < inRing; index++) {
      const angle = outward + (index - (inRing - 1) / 2) * step;
      spots.push({
        x: clamp(unitX + Math.cos(angle) * distance, BOARD_X),
        z: clamp(unitZ + Math.sin(angle) * distance, BOARD_Z),
        angle,
      });
    }
  }
  return spots;
}

/** The zone island built: what the engine adds to the scene, selects and animates. */
export interface ZoneIsland {
  readonly group: THREE.Group;
  /** The surface of the portal. */
  readonly core: THREE.Mesh;
  /** The portal, moved every frame. */
  readonly portal: ZonePortal;
  /** Halo shown while the island is selected. */
  readonly selection: THREE.Group;
}

/**
 * Builds a zone's island at `spot`, with its portal facing its unit.
 * @param spot where it floats
 * @param unit where its unit's island is, so the portal faces it
 * @param biome biome of its unit
 * @param state open, locked or complete
 */
export function buildZoneIsland(
  spot: ZoneIslandSpot,
  unit: { x: number; z: number },
  biome: Biome,
  state: PortalState,
): ZoneIsland {
  const ground = GROUND[biome] ?? GROUND.meadow!;
  const group = new THREE.Group();
  group.position.set(spot.x, 0, spot.z);

  const r = ZONE_ISLAND_RADIUS;
  const sand = new THREE.Mesh(
    new THREE.CylinderGeometry(r, r * 1.15, 0.7, 9),
    new THREE.MeshStandardMaterial({ color: ground.sand, roughness: 0.95, flatShading: true }),
  );
  group.add(sand);
  const top = new THREE.Mesh(
    new THREE.CylinderGeometry(r * 0.82, r * 0.9, 0.14, 9),
    new THREE.MeshStandardMaterial({ color: ground.top, roughness: 0.9, flatShading: true }),
  );
  top.position.y = 0.42;
  group.add(top);

  // The portal looks at the unit: the student sees it from the unit's side of the channel
  const portal = buildPortal(state, biome);
  portal.group.position.y = 0.49;
  portal.group.rotation.y = Math.atan2(unit.x - spot.x, unit.z - spot.z);
  group.add(portal.group);
  const core = portal.core;

  const selection = new THREE.Group();
  selection.name = 'island-selection-halo';
  selection.visible = false;
  const halo = new THREE.Mesh(
    new THREE.RingGeometry(r * 1.2, r * 1.45, 36),
    new THREE.MeshBasicMaterial({
      color: SELECTION_GOLD,
      transparent: true,
      opacity: 0.9,
      side: THREE.DoubleSide,
      depthWrite: false,
    }),
  );
  halo.rotation.x = -Math.PI / 2;
  halo.position.y = 0.31;
  selection.add(halo);
  addSelectionAura(selection, r);
  group.add(selection);

  group.traverse(object => {
    object.castShadow = object !== halo && object !== core;
    object.receiveShadow = true;
  });
  return { group, core, portal, selection };
}

/**
 * Initial boat approach to a zone island: off its coast on the far side from its unit, facing it.
 * @param spot the zone island
 */
export function zoneApproach(spot: ZoneIslandSpot): { x: number; z: number; heading: number } {
  const distance = ZONE_ISLAND_RADIUS + 1.6;
  const outX = Math.cos(spot.angle);
  const outZ = Math.sin(spot.angle);
  return {
    x: spot.x + outX * distance,
    z: spot.z + outZ * distance,
    // Same convention as the units' coastal approaches: the heading points back at the island
    heading: Math.atan2(outX, outZ) + Math.PI,
  };
}

function clamp(value: number, bound: number): number {
  return Math.max(-bound, Math.min(bound, value));
}
