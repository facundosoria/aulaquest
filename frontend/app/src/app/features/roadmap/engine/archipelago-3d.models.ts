import * as THREE from 'three';

import type { AtmosphereMode } from '../../../core/time-of-day/atmosphere-cycle';
import type { Biome } from '../domain/world-gen/world-gen';

export type ArchipelagoAtmosphere = AtmosphereMode;

export interface AtmospherePalette {
  readonly background: THREE.Color;
  readonly fog: THREE.Color;
  readonly ambient: THREE.Color;
  readonly ambientIntensity: number;
  readonly hemisphere: THREE.Color;
  readonly ground: THREE.Color;
  readonly hemisphereIntensity: number;
  readonly key: THREE.Color;
  readonly keyIntensity: number;
  readonly fill: THREE.Color;
  readonly fillIntensity: number;
  readonly exposure: number;
}

export const ATMOSPHERE_PALETTES: Record<ArchipelagoAtmosphere, AtmospherePalette> = {
  day: {
    background: new THREE.Color(0x1a120b),
    fog: new THREE.Color(0x1a120b),
    ambient: new THREE.Color(0xfff1e6),
    ambientIntensity: 0.82,
    hemisphere: new THREE.Color(0xffedd5),
    ground: new THREE.Color(0x0c4a6e),
    hemisphereIntensity: 0.55,
    key: new THREE.Color(0xfffaed),
    keyIntensity: 1.8,
    fill: new THREE.Color(0xbae6fd),
    fillIntensity: 0.5,
    exposure: 1.25,
  },
  sunset: {
    background: new THREE.Color(0x2a1215),
    fog: new THREE.Color(0x2a1215),
    ambient: new THREE.Color(0xfde68a),
    ambientIntensity: 0.65,
    hemisphere: new THREE.Color(0xfb923c),
    ground: new THREE.Color(0x31102f),
    hemisphereIntensity: 0.6,
    key: new THREE.Color(0xf97316),
    keyIntensity: 2.4,
    fill: new THREE.Color(0xdb2777),
    fillIntensity: 0.7,
    exposure: 1.35,
  },
  night: {
    background: new THREE.Color(0x090d16),
    fog: new THREE.Color(0x090d16),
    ambient: new THREE.Color(0x1e293b),
    ambientIntensity: 0.35,
    hemisphere: new THREE.Color(0x38bdf8),
    ground: new THREE.Color(0x020617),
    hemisphereIntensity: 0.3,
    key: new THREE.Color(0x93c5fd),
    keyIntensity: 0.75,
    fill: new THREE.Color(0x3b82f6),
    fillIntensity: 0.35,
    exposure: 1.45,
  },
};

export interface ArchipelagoSection {
  id: string;
  title: string;
  biome?: Biome;
  attachments: number;
  visited: number;
  complete: boolean;
  locked?: boolean;
  /** `Section.order`: the number the island shows over the route. Falls back to its place. */
  order?: number;
  /** Unit of a zone (HU-58): drawn as a small island with a portal next to its unit's. */
  parentId?: string;
}

export interface Island3dNode {
  id: string;
  title: string;
  biome: Biome;
  x: number;
  z: number;
  radius: number;
  approachX: number;
  approachZ: number;
  approachHeading: number;
  group: THREE.Group;
  complete: boolean;
  locked?: boolean;
  selectionGroup?: THREE.Group;
  shoreline?: IslandCollider[];
  /** Unit of a zone island (HU-58); absent on a unit's island. */
  parentId?: string;
}

export interface ArchipelagoCallbacks {
  onSelect: (sectionId: string) => void;
  onNearby: (sectionId: string | null) => void;
  onPassage?: (direction: 'previous' | 'next' | null) => void;
  onHover?: (sectionId: string | null, screenX: number, screenY: number) => void;
  /** A click that hits no island (the sea, the sky): the page closes the unit's card. */
  onDeselect?: () => void;
}

export interface IslandCollider {
  x: number;
  z: number;
  r: number;
}

export interface Seagull {
  group: THREE.Group;
  wingL: THREE.Group;
  wingR: THREE.Group;
  orbitCenter: THREE.Vector2;
  orbitRadius: number;
  speed: number;
  altitude: number;
  angle: number;
  phase: number;
}

export interface Dolphin {
  group: THREE.Group;
  curve: THREE.CatmullRomCurve3;
  progress: number;
  speed: number;
  timer: number;
  cycleDuration: number;
  jumpDuration: number;
  submergedDuration: number;
  isLead: boolean;
  mixer?: THREE.AnimationMixer;
}

export interface SplashRing {
  mesh: THREE.Mesh;
  life: number;
  maxLife: number;
  maxScale: number;
}

export interface Whale {
  group: THREE.Group;
  spoutGroup: THREE.Group;
  spoutParticles: THREE.Mesh[];
  baseX: number;
  baseZ: number;
  heading: number;
  cycleTimer: number;
  mixer?: THREE.AnimationMixer;
}

export interface LavaBomb {
  mesh: THREE.Mesh;
  active: boolean;
  vx: number;
  vy: number;
  vz: number;
  rotX: number;
  rotY: number;
}

export interface VolcanoEruption {
  center: THREE.Vector3;
  topY: number;
  timer: number;
  nextBurst: number;
  light: THREE.PointLight;
  bombs: LavaBomb[];
}

export interface CemeteryGhost {
  group: THREE.Group;
  light?: THREE.PointLight;
  baseX: number;
  baseZ: number;
  baseY: number;
  radiusX: number;
  radiusZ: number;
  speed: number;
  angle: number;
  phase: number;
}

export interface ZombieNpc {
  group: THREE.Group;
  baseX: number;
  baseZ: number;
  topY: number;
  rX: number;
  rZ: number;
  speed: number;
  angle: number;
  phase: number;
  leftLeg: THREE.Mesh;
  rightLeg: THREE.Mesh;
  arms: THREE.Group;
}

export interface CyberpunkShip {
  group: THREE.Group;
  baseX: number;
  baseZ: number;
  topY: number;
  rX: number;
  rZ: number;
  altitude: number;
  speed: number;
  angle: number;
}
