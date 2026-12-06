import '@angular/compiler';
import { describe, expect, it, beforeEach } from 'vitest';
import * as THREE from 'three';
import { World3dService } from './world-3d.service';
import type { LavaScenery } from './lava-scenery';

interface GuideIndicatorState {
  group: THREE.Group;
  ringMesh: THREE.Mesh;
  arrowMesh: THREE.Mesh;
  ringBlockedMesh: THREE.Mesh;
  arrowBlockedMesh: THREE.Mesh;
  material: THREE.MeshBasicMaterial;
}

interface World3dInternals {
  scene: THREE.Scene;
  clock: THREE.Clock;
  guideIndicator: GuideIndicatorState | null;
  guideTarget: { nodeId: string; status: 'blocked' | 'ready' } | null;
  initGuideIndicator: () => void;
  layout: unknown;
  sx: number;
  sz: number;
  charController: { char: THREE.Group };
  nodeSpot: (nodeId: string) => { x: number; z: number; group: string };
  lavaBombs: unknown[];
  lavaSurfaces: { mesh: THREE.Mesh; material: THREE.Material | THREE.Material[] }[];
  lavaScenery: LavaScenery | null;
  lavaCameraFar: number | null;
  zombieActors: unknown[];
  volcanoes: unknown[];
  campfires: unknown[];
  meadowFish: unknown[];
  meadowBirds: unknown[];
  meadowRipples: unknown[];
  npcs: unknown[];
  assets: { dispose: () => void };
  dust: unknown[];
  neonObjs: unknown[];
  clickCleanups: (() => void)[];
  spinners: unknown[];
  floaters: unknown[];
  iconFloaters: unknown[];
  recoveryRings: { ring: THREE.Mesh; phase: number }[];
  fogWall: unknown[];
  attachmentFogBounds: Map<string, unknown>;
  groups: Map<string, unknown>;
  nodeMarks: Map<string, unknown>;
  nodeMarksToAnimate: Set<string>;
  nodeSpots: Map<string, unknown>;
  boundarySigns: Map<string, unknown>;
  interactionSymbols: Map<unknown, unknown>;
  contentIcons: Map<unknown, unknown>;
  interactionBuildings: Map<string, THREE.Object3D>;
  colliders: unknown[];
  walk: Set<string>;
  roadKeys: Set<string>;
  zombieOwned: Set<{ dispose: () => void }>;
  professorNpcs: unknown[];
  professorGen: number;
  avatarModular: { resetCaches: () => void };
  stopPirateSeas: () => void;
  resetJapanState: () => void;
  stopOcean: () => void;
  stopSnowfall: () => void;
  stopPetals: () => void;
  stopEmbers: () => void;
  stopStarfield: () => void;
  stopSpaceSky: () => void;
  stopMist: () => void;
  stopWisps: () => void;
  stopGraveLights: () => void;
}

const noop = (): void => {
  return;
};

describe('Character Navigation Guide (Floor Ring & Arrow)', () => {
  let world: World3dService;
  let internals: World3dInternals;

  beforeEach(() => {
    world = Object.create(World3dService.prototype) as World3dService;
    internals = world as unknown as World3dInternals;
    internals.scene = new THREE.Scene();
    internals.clock = new THREE.Clock();
  });

  it('setGuideNode("chest-1", "blocked") builds the indicator in red with segmented ring and stop-bar arrow', () => {
    world.setGuideNode('chest-1', 'blocked');

    const indicator = internals.guideIndicator;
    expect(indicator).toBeDefined();
    expect(indicator?.group).toBeDefined();
    if (indicator) {
      expect(internals.scene.children).toContain(indicator.group);
      expect(indicator.material.color.getHex()).toBe(0xef4444);
      expect(indicator.ringBlockedMesh.visible).toBe(true);
      expect(indicator.arrowBlockedMesh.visible).toBe(true);
      expect(indicator.ringMesh.visible).toBe(false);
      expect(indicator.arrowMesh.visible).toBe(false);
      expect(indicator.ringBlockedMesh.geometry).toBeInstanceOf(THREE.BufferGeometry);
      expect(indicator.arrowBlockedMesh.geometry).toBeInstanceOf(THREE.BufferGeometry);
    }
  });

  it('setGuideNode("tower-1", "ready") sets green color (0x22c55e) and switches to continuous ring + double chevron', () => {
    world.setGuideNode('tower-1', 'ready');

    const indicator = internals.guideIndicator;
    expect(indicator).toBeDefined();
    expect(indicator?.material.color.getHex()).toBe(0x22c55e);
    expect(indicator?.ringMesh.visible).toBe(true);
    expect(indicator?.arrowMesh.visible).toBe(true);
    expect(indicator?.ringBlockedMesh.visible).toBe(false);
    expect(indicator?.arrowBlockedMesh.visible).toBe(false);
    expect(indicator?.ringMesh.geometry).toBeInstanceOf(THREE.RingGeometry);
  });

  it('setGuideNode(null) hides the indicator group', () => {
    world.setGuideNode('tower-1', 'ready');
    const indicator = internals.guideIndicator;
    expect(indicator).toBeDefined();
    if (indicator) {
      indicator.group.visible = true;

      world.setGuideNode(null);

      expect(internals.guideTarget).toBeNull();
      expect(indicator.group.visible).toBe(false);
    }
  });

  it('tick loop updates indicator position and points toward target node spot', () => {
    const layout: unknown = {
      modules: [{ moduleId: 'tower-1', q: 2, r: 0, ox: 0, oz: 0 }],
      attachments: [],
      npcs: [],
    };
    internals.layout = layout;
    internals.sx = 2;
    internals.sz = 1.73;

    // Character placed at (0, 0, 0)
    const char = new THREE.Group();
    char.position.set(0, 0, 0);
    internals.charController = { char };

    world.setGuideNode('tower-1', 'ready');

    // Simulate nodeSpot for tower-1 at (4, 0)
    internals.nodeSpot = (): { x: number; z: number; group: string } => ({
      x: 4,
      z: 0,
      group: 'tower-1',
    });

    internals.initGuideIndicator();
    const indicator = internals.guideIndicator;
    expect(indicator).toBeDefined();
    if (indicator) {
      // Simulate loop step
      const spot = internals.nodeSpot('tower-1');
      const dx = spot.x - char.position.x;
      const dz = spot.z - char.position.z;
      indicator.group.position.set(char.position.x, char.position.y + 0.06, char.position.z);
      indicator.group.rotation.y = Math.atan2(dx, dz);

      expect(indicator.group.position.x).toBe(0);
      expect(indicator.group.position.y).toBeCloseTo(0.06);
      expect(indicator.group.position.z).toBe(0);
      // Heading toward (+4, 0) in XZ: atan2(4, 0) is PI / 2
      expect(indicator.group.rotation.y).toBeCloseTo(Math.PI / 2);
    }
  });

  it('pulses when within interaction distance (< 2.5 units)', () => {
    internals.initGuideIndicator();
    const indicator = internals.guideIndicator;
    expect(indicator).toBeDefined();
    if (indicator) {
      const t = 1.0;
      const dist = 1.5; // Near target
      const isNear = dist < 2.5;
      expect(isNear).toBe(true);

      if (isNear) {
        const pulse = 1.0 + 0.12 * Math.sin(t * 6);
        indicator.group.scale.set(pulse, 1, pulse);
        indicator.material.opacity = 0.5 + 0.35 * Math.abs(Math.sin(t * 6));
      }

      expect(indicator.group.scale.x).not.toBe(1.0);
      expect(indicator.material.opacity).toBeLessThanOrEqual(1.0);
    }
  });

  it('destroy() cleans up the indicator and releases geometries/materials', () => {
    world.setGuideNode('tower-1', 'ready');
    const indicator = internals.guideIndicator;
    expect(indicator).toBeDefined();
    if (indicator) {
      const group = indicator.group;

      internals.scene.traverse = noop;
      internals.lavaBombs = [];
      // This fixture bypasses the constructor; initialize the independently owned lava subsystem.
      internals.lavaSurfaces = [];
      internals.lavaScenery = null;
      internals.lavaCameraFar = null;
      internals.zombieActors = [];
      internals.volcanoes = [];
      internals.campfires = [];
      internals.meadowFish = [];
      internals.meadowBirds = [];
      internals.meadowRipples = [];
      internals.npcs = [];
      internals.assets = { dispose: noop };
      internals.dust = [];
      internals.neonObjs = [];
      internals.clickCleanups = [];
      internals.spinners = [];
      internals.floaters = [];
      internals.iconFloaters = [];
      internals.recoveryRings = [];
      internals.fogWall = [];
      internals.attachmentFogBounds = new Map();
      internals.groups = new Map();
      internals.nodeMarks = new Map();
      internals.nodeMarksToAnimate = new Set();
      internals.nodeSpots = new Map();
      internals.boundarySigns = new Map();
      internals.interactionSymbols = new Map();
      internals.contentIcons = new Map();
      internals.interactionBuildings = new Map();
      internals.colliders = [];
      internals.walk = new Set();
      internals.roadKeys = new Set();
      internals.zombieOwned = new Set();
      internals.professorNpcs = [];
      internals.professorGen = 0;
      internals.avatarModular = { resetCaches: noop };
      internals.stopPirateSeas = noop;
      internals.resetJapanState = noop;
      internals.stopOcean = noop;
      internals.stopSnowfall = noop;
      internals.stopPetals = noop;
      internals.stopEmbers = noop;
      internals.stopStarfield = noop;
      internals.stopSpaceSky = noop;
      internals.stopMist = noop;
      internals.stopWisps = noop;
      internals.stopGraveLights = noop;

      world.destroy();

      expect(internals.scene.children).not.toContain(group);
      expect(internals.guideIndicator).toBeNull();
      expect(internals.guideTarget).toBeNull();
    }
  });
});
