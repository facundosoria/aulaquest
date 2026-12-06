import { inject, Injectable, NgZone } from '@angular/core';
import * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { I18nPort } from '../../../core/i18n';
import { LoggerService } from '../../../core/logger/logger.service';
import { releaseRenderer } from '../../../core/three/release-renderer';
import {
  ATMOSPHERE_PALETTES,
  type ArchipelagoAtmosphere,
  type ArchipelagoCallbacks,
  type ArchipelagoSection,
  type CemeteryGhost,
  type CyberpunkShip,
  type Dolphin,
  type Island3dNode,
  type IslandCollider,
  type LavaBomb,
  type VolcanoEruption,
  type Whale,
  type ZombieNpc,
} from './archipelago-3d.models';
import type { Biome } from '../domain/world-gen/world-gen';
import {
  atmosphereBlendAt,
  type AtmosphereBlend,
} from '../../../core/time-of-day/atmosphere-cycle';
import { TabletopBuilder } from './tabletop-props';
import {
  UNLOCK_PULSE_SECONDS,
  UNLOCK_TRAVEL_SECONDS,
  advanceUnlockRing,
  createUnlockRing,
  disposeUnlockRing,
  projectToCanvas,
  type UnlockRing,
} from './unlock-ring';
import { ZONE_ISLAND_RADIUS, buildZoneIsland, zoneApproach, zoneIslandSpots } from './zone-island';
import type { ZonePortal } from './zone-portal';
import {
  nearbyIsland,
  nearbyPassage,
  PASSAGE_Z,
  type PassageDirection,
} from '../domain/archipelago-navigation';
import { addSelectionAura, animateSelectionAura, SELECTION_GOLD } from './selection-aura';
import { seaRoute } from './sea-route';
import { gerstnerWave, waveHeight } from './archipelago-3d.waves';
import { ArchipelagoWildlife } from './archipelago-3d.wildlife';

const AUTOPILOT_STALL_SECONDS = 1.2;
/**
 * Maximum automatic trip duration before returning control to the sailor.
 */
const AUTOPILOT_MAX_SECONDS = 18;
/** Water the autopilot keeps from the land: the boat's collider (1.25) plus a margin. */
const AUTOPILOT_CLEARANCE = 1.9;
const UNLOCK_UNIT_RING_RADIUS = 5.4;

export type {
  ArchipelagoAtmosphere,
  ArchipelagoCallbacks,
  ArchipelagoSection,
  Island3dNode,
} from './archipelago-3d.models';

@Injectable({ providedIn: 'root' })
export class Archipelago3dService {
  private canvas!: HTMLCanvasElement;
  private scene!: THREE.Scene;
  private camera!: THREE.PerspectiveCamera;
  /** Where the label of each island hangs, in the world: measured the first time it is needed. */
  private readonly islandAnchors = new Map<string, THREE.Vector3>();
  private renderer!: THREE.WebGLRenderer;
  private animId = 0;
  private initFrameId = 0;
  private initResolve?: () => void;
  private running = false;
  private callbacks?: ArchipelagoCallbacks;

  // Environment: Table and Board of the Nautical Map
  private tableMesh!: THREE.Mesh;
  private mapBoardGroup!: THREE.Group;
  private oceanMesh!: THREE.Mesh;
  private oceanGeom!: THREE.PlaneGeometry;
  private oceanOrigPositions: Float32Array | null = null;
  private oceanBaseColors: Float32Array | null = null;
  private windmills: { blades: THREE.Group }[] = [];
  private volcanoLights: { light: THREE.PointLight; baseIntensity: number }[] = [];

  // Fog of war / haze on the board's edges (hexagon map style)
  private fogPuffs: {
    sprite: THREE.Sprite;
    baseX: number;
    baseY: number;
    baseZ: number;
    phase: number;
    rotSpeed: number;
    baseScale: number;
  }[] = [];

  // Route of the units: the number of each island over the path. The island of a locked unit is
  // greyed out and a golden padlock floats over it; both go as soon as the unit unlocks (the
  // islands are rebuilt on every update).
  private orderBadges: THREE.Sprite[] = [];
  private islandPadlocks: { group: THREE.Group; baseY: number; phase: number }[] = [];
  /** Copies of the materials of the greyed islands: the shared ones are never changed. */
  private dimmedMaterials: THREE.Material[] = [];

  // Cached textures and shapes
  private static parchmentTex: THREE.CanvasTexture | null = null;
  private static cachedFogTex: THREE.Texture | null = null;
  private static cachedColormapTex: THREE.Texture | null = null;
  private static cachedShipScene: THREE.Group | null = null;
  private static orderBadgeTex = new Map<number, THREE.Texture>();

  // Islands (Hexagon mini-archipelagos)
  private islands: Island3dNode[] = [];
  private islandGroups: THREE.Group[] = [];
  private routesGroup!: THREE.Group;
  private currentHoveredId: string | null = null;
  /** Where the label of the hovered island was last put, in client coordinates. */
  private hoverLabel = { x: 0, y: 0 };

  // Physical island colliders (prevent the boat from crossing land)
  private islandColliders: IslandCollider[] = [];
  private selectedSectionId: string | null = null;
  /** The zones' portals (HU-58), moved every frame. */
  private zonePortals: ZonePortal[] = [];

  /** Seagulls, dolphins and the whale: their meshes and animation state live in their own class. */
  private wildlife: ArchipelagoWildlife | null = null;
  private gltfLoader = new GLTFLoader();

  // Navigable 3D boat and coastal proximity
  private boatGroup!: THREE.Group;
  private boatPlaceholder: THREE.Group | null = null;
  private boatHeading = 0; // radians
  private boatSpeed = 0;
  private boatPos = new THREE.Vector3(0, 0, 0);
  private autoPilotPath: THREE.Vector3[] = [];
  private autoPilotIndex = 0;
  private nearbyId: string | null = null;
  private passageGroup: THREE.Group | null = null;
  private passages = { previous: false, next: false };
  private activePassage: PassageDirection | null = null;
  private autoPilotDestination: THREE.Vector3 | null = null;
  private isSailing = false;
  // Autopilot watchdog (see updateBoatNavigation): seconds sailing, closest the boat got to the
  // current waypoint, and seconds without getting closer.
  private autoPilotElapsed = 0;
  private autoPilotBestDist = Infinity;
  private autoPilotStall = 0;
  private lastFrameTime: number | null = null;

  // Nautical destination marker (golden beacon pin with crystal, no circles)
  private mouseTarget: THREE.Vector3 | null = null;
  private targetMarker!: THREE.Group;
  private isPointerDown = false;

  // Stylized V-shaped water wake (linear foam)
  private wakeParticles: { mesh: THREE.Mesh; life: number; maxLife: number }[] = [];
  private wakeGroup!: THREE.Group;
  private lastWakeTime = 0;

  // Optional keyboard controls
  private keys = { forward: false, backward: false, left: false, right: false };

  // Raycasting
  private raycaster = new THREE.Raycaster();
  private mouse = new THREE.Vector2();

  private readonly ngZone = inject(NgZone);
  private readonly logger = inject(LoggerService);
  private readonly i18n = inject(I18nPort);

  // Generation counters to discard stale async asset loads after updateSections() or destroy()
  private sceneGen = 0;
  private buildGen = 0;
  private reducedMotion = false;
  private readonly atmosphereClock = new Date();
  private readonly atmosphereBlend: AtmosphereBlend = {
    from: 'day',
    to: 'day',
    progress: 0,
  };

  // Atmosphere and Lighting
  public currentAtmosphere: ArchipelagoAtmosphere = 'day';
  private dirKeyLight!: THREE.DirectionalLight;
  private dirFillLight!: THREE.DirectionalLight;
  private hemiLight!: THREE.HemisphereLight;
  private ambientLight!: THREE.AmbientLight;

  private compassGroup?: THREE.Group;

  // Sea Navigation & Hazards
  private lanternBuoys: {
    group: THREE.Group;
    light: THREE.PointLight;
    baseX: number;
    baseZ: number;
    phase: number;
  }[] = [];
  private krakenTentacles: { group: THREE.Group; baseY: number; phase: number }[] = [];
  private coastalFoamRings: { mesh: THREE.Mesh; baseScale: number; phase: number }[] = [];

  // Quest Beacon
  private questBeaconLight?: THREE.PointLight;

  /**
   * Unlock animation playing now: camera trip to the island, green ring around its base and the sign
   * the page draws when the camera arrives. Null when nothing is celebrating.
   */
  private unlockCelebration: {
    island: Island3dNode;
    ring: UnlockRing | null;
    arrived: boolean;
    readonly onArrive: () => void;
    readonly onDone: () => void;
  } | null = null;
  /** Trip of that celebration: from where it started to the framing of the island. */
  private unlockCamera: {
    readonly from: THREE.Vector3;
    readonly fromLook: THREE.Vector3;
    readonly to: THREE.Vector3;
    readonly toLook: THREE.Vector3;
    t: number;
    stage: 'travel' | 'hold';
    hold: number;
  } | null = null;

  // Biome Micro-VFX & Dynamic Creatures
  private spaceOrbiters: {
    group: THREE.Group;
    radius: number;
    speed: number;
    angle: number;
    y: number;
  }[] = [];
  private cemeteryGhosts: CemeteryGhost[] = [];
  private cemeteryPoints?: { points: THREE.Points; origY: Float32Array; topY: number };
  private zombies: ZombieNpc[] = [];
  private cyberpunkShips: CyberpunkShip[] = [];
  private volcanoEruptions: VolcanoEruption[] = [];
  private sakuraPoints?: { points: THREE.Points; origY: Float32Array };
  private snowPoints?: { points: THREE.Points; origY: Float32Array };
  private lavaPoints?: { points: THREE.Points; origY: Float32Array };
  private survivorCampfires: { light: THREE.PointLight; flame: THREE.Mesh; phase: number }[] = [];

  init(
    canvas: HTMLCanvasElement,
    sections: ArchipelagoSection[],
    callbacks: ArchipelagoCallbacks,
    initialUnitId?: string,
  ): Promise<void> {
    this.initResolve?.();
    this.initResolve = undefined;
    cancelAnimationFrame(this.initFrameId);
    this.sceneGen++;
    this.buildGen++;
    this.running = false;
    cancelAnimationFrame(this.animId);
    try {
      this.reducedMotion =
        typeof window !== 'undefined' &&
        !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    } catch {
      this.reducedMotion = false;
    }

    this.canvas = canvas;
    this.callbacks = callbacks;
    this.islands = [];
    this.islandGroups = [];
    this.islandAnchors.clear();
    this.islandColliders = [];
    this.windmills = [];
    this.volcanoLights = [];
    this.fogPuffs = [];
    this.orderBadges = [];
    this.islandPadlocks = [];
    this.dimmedMaterials = [];
    this.wakeParticles = [];
    this.wildlife?.dispose();
    this.wildlife = null;
    this.lanternBuoys = [];
    this.krakenTentacles = [];
    this.coastalFoamRings = [];
    this.questBeaconLight = undefined;
    this.spaceOrbiters = [];
    this.cemeteryGhosts = [];
    this.cemeteryPoints = undefined;
    this.zombies = [];
    this.cyberpunkShips = [];
    this.volcanoEruptions = [];
    this.survivorCampfires = [];
    this.sakuraPoints = undefined;
    this.snowPoints = undefined;
    this.lavaPoints = undefined;
    this.compassGroup = undefined;
    this.autoPilotPath = [];
    this.mouseTarget = null;
    this.boatPlaceholder = null;
    this.boatSpeed = 0;
    this.isSailing = false;
    this.lastFrameTime = null;
    this.unlockCelebration = null;
    this.unlockCamera = null;

    // Scene with a warm tavern tone
    this.scene = new THREE.Scene();
    this.scene.background = new THREE.Color(0x1a120b);
    this.scene.fog = new THREE.FogExp2(0x1a120b, 0.005);

    // Camera framing the entire nautical board with its frame and brass corners.
    // On narrow screens (aspect < 1.3), expand FOV adaptively so islands remain well-framed and never too small.
    const aspect = canvas.clientWidth / (canvas.clientHeight || 1);
    const fov = aspect < 1.3 ? 34 + (1.3 - aspect) * 16 : 34;
    this.camera = new THREE.PerspectiveCamera(fov, aspect, 0.5, 600);
    this.camera.position.set(0, 68, 62);
    this.camera.lookAt(0, 0, 0);

    // Renderer with AAA render pipeline: sRGB + ACESFilmicToneMapping + soft shadows
    this.renderer = this.createRenderer(canvas);
    this.renderer.setSize(canvas.clientWidth, canvas.clientHeight, false);
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.25;
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = THREE.PCFSoftShadowMap;

    // 1. Warm explorer lighting
    this.setupLighting();

    // 2. Dark oak table (noble wood Tabletop)
    this.setupTable();

    // 3. Board of the Great Nautical Map on the table (continuous and without a central division)
    this.setupMapBoard();

    // 4. Continuous ocean basin covering the whole interior of the map
    this.setupPapercraftOcean();

    // 5. Volumetric fluffy haze on the board's edges (as in the hexagon map)
    this.setupPerimeterFog();

    // 6. Nautical destination visual marker (golden beacon pin with crystal)
    this.setupTargetMarker();

    // 7. Construction of mini-islands formed by clusters of HEXAGONS
    this.buildHexClusterIslands(sections);

    // Show the board and islands first. Route markers, shadows, the boat, wildlife and
    // their shaders are added on a later frame so the first usable map is not held back
    // by details that can arrive progressively.
    const renderer = this.renderer;
    const scene = this.scene;
    const camera = this.camera;
    const sceneGen = this.sceneGen;
    return new Promise<void>((resolve, reject) => {
      this.initResolve = resolve;
      this.initFrameId = requestAnimationFrame(() => {
        if (sceneGen !== this.sceneGen || renderer !== this.renderer) {
          resolve();
          return;
        }
        try {
          renderer.render(scene, camera);
          this.initFrameId = requestAnimationFrame(() => {
            if (sceneGen !== this.sceneGen || renderer !== this.renderer) {
              resolve();
              return;
            }
            // The first frame is visible already, but callers may apply progress only once
            // animation and updateSections are ready, including slow shader compilation.
            void this.finishInitialization(
              sections,
              initialUnitId,
              renderer,
              scene,
              camera,
              sceneGen,
            ).then(
              () => {
                if (this.initResolve === resolve) this.initResolve = undefined;
                resolve();
              },
              (error: unknown) => {
                if (this.initResolve === resolve) this.initResolve = undefined;
                reject(error instanceof Error ? error : new Error(String(error)));
              },
            );
          });
        } catch (error: unknown) {
          if (this.initResolve === resolve) this.initResolve = undefined;
          reject(error instanceof Error ? error : new Error(String(error)));
        }
      });
    });
  }

  /** Creates the GPU renderer for the current canvas. */
  private createRenderer(canvas: HTMLCanvasElement): THREE.WebGLRenderer {
    return new THREE.WebGLRenderer({
      canvas,
      antialias: true,
      powerPreference: 'high-performance',
      alpha: false,
    });
  }

  /** Adds navigation and decoration after the first board frame is already on screen. */
  private async finishInitialization(
    sections: ArchipelagoSection[],
    initialUnitId: string | undefined,
    renderer: THREE.WebGLRenderer,
    scene: THREE.Scene,
    camera: THREE.PerspectiveCamera,
    sceneGen: number,
  ): Promise<void> {
    this.routesGroup = new THREE.Group();
    this.scene.add(this.routesGroup);
    this.updateOceanBaseCoastalColors();
    this.setupTreasureRoutes();
    this.setupRouteEnds();
    this.buildIslandOrderBadges(sections);
    this.buildIslandLocks(sections);
    await this.setupBoat();
    if (sceneGen !== this.sceneGen || renderer !== this.renderer) return;
    this.setupWildlife();
    this.setupEvents();

    // Position the boat off the starting island coast
    const targetIsland = this.islands.find(isl => isl.id === initialUnitId) ?? this.islands[0];
    if (targetIsland) {
      this.nearbyId = targetIsland.id;
      this.boatPos.set(targetIsland.approachX, 0.44, targetIsland.approachZ);
      this.boatGroup.position.copy(this.boatPos);
      this.boatHeading = targetIsland.approachHeading;
      this.boatGroup.rotation.y = this.boatHeading;
      this.isSailing = false;
    }

    // Precompile the remaining programs asynchronously, then start animation. If the
    // browser lacks KHR_parallel_shader_compile, Three.js still waits without blocking
    // the already-visible first frame.
    await renderer.compileAsync(scene, camera).catch(error => {
      this.logger.warn('Archipelago shader precompilation failed; rendering anyway', error);
    });
    if (sceneGen !== this.sceneGen || renderer !== this.renderer) return;
    this.running = true;
    this.ngZone.runOutsideAngular(() => this.loop(0));
  }

  // -------------------------------------------------------------
  // State Queries for the UI
  // -------------------------------------------------------------
  getIsNavigating(): boolean {
    return this.isSailing;
  }

  /**
   * Unlock animation of a unit of the archipelago: the camera moves to its island, a green ring
   * pulses around its base for a couple of seconds and the page shows the sign. The page decides
   * when, from the progress diff and the active roadmap/commission; a unit that is not drawn (the
   * roadmap changed under it) returns false and is simply skipped.
   *
   * `prefers-reduced-motion` keeps the ring and the sign and skips the camera trip.
   */
  celebrateUnlockUnit(
    sectionId: string,
    callbacks: { onArrive: () => void; onDone: () => void },
  ): boolean {
    const island = this.islands.find(candidate => candidate.id === sectionId);
    if (!island) return false;
    this.cancelUnlockCelebration();
    this.unlockCelebration = {
      island,
      ring: null,
      arrived: false,
      onArrive: callbacks.onArrive,
      onDone: callbacks.onDone,
    };
    if (this.reducedMotion || this.isSailing) {
      this.arriveUnlockCelebration();
      return true;
    }
    const toLook = new THREE.Vector3(island.x, 0.6, island.z);
    const to = new THREE.Vector3(island.x, 24, island.z + 19);
    // Where the gaze was: the point of the board the camera was looking at (not 40 units into the
    // air), so the tilt during the trip follows the map instead of jumping on the first frame.
    const direction = new THREE.Vector3();
    this.camera.getWorldDirection(direction);
    const reach = direction.y < -0.001 ? this.camera.position.y / -direction.y : 40;
    const fromLook = this.camera.position.clone().addScaledVector(direction, Math.min(reach, 120));
    this.unlockCamera = {
      from: this.camera.position.clone(),
      fromLook,
      to,
      toLook,
      t: 0,
      stage: 'travel',
      hold: UNLOCK_PULSE_SECONDS,
    };
    return true;
  }

  /**
   * Screen point (canvas pixels) to anchor the unlock sign over its island; null when no
   * celebration is on screen or the island is outside the camera.
   */
  unlockBannerAnchor(): { x: number; y: number } | null {
    const celebration = this.unlockCelebration;
    if (!celebration || !this.camera || !this.canvas) return null;
    const above = new THREE.Vector3(celebration.island.x, 5, celebration.island.z);
    return projectToCanvas(this.camera, above, this.canvas.clientWidth, this.canvas.clientHeight);
  }

  /** Stops the unlock animation (Escape, another roadmap or commission) and takes the sign down. */
  cancelUnlockCelebration(): void {
    if (!this.unlockCelebration) return;
    this.finishUnlockCelebration();
  }

  /** The camera got there (or there was no trip): the ring starts and the page shows the sign. */
  private arriveUnlockCelebration(): void {
    const celebration = this.unlockCelebration;
    if (!celebration || celebration.arrived) return;
    celebration.arrived = true;
    celebration.ring = createUnlockRing(
      new THREE.Vector3(celebration.island.x, 0.4, celebration.island.z),
      UNLOCK_UNIT_RING_RADIUS,
    );
    this.scene.add(celebration.ring.mesh);
    celebration.onArrive();
  }

  /** Ends the celebration once: camera back to the boat, ring out and the page told to close. */
  private finishUnlockCelebration(): void {
    const celebration = this.unlockCelebration;
    if (!celebration) return;
    this.unlockCelebration = null;
    this.unlockCamera = null;
    if (celebration.ring) disposeUnlockRing(celebration.ring);
    celebration.onDone();
  }

  /** One frame of the trip: travel to the island, report arrival, hold, then go back to the boat. */
  private applyUnlockCamera(dt: number): void {
    const trip = this.unlockCamera;
    if (!trip) return;
    if (trip.stage === 'travel') {
      trip.t = Math.min(1, trip.t + dt / UNLOCK_TRAVEL_SECONDS);
      const k = trip.t * trip.t * (3 - 2 * trip.t); // smoothstep
      this.camera.position.lerpVectors(trip.from, trip.to, k);
      const look = trip.fromLook.clone().lerp(trip.toLook, k);
      this.camera.lookAt(look);
      if (trip.t >= 1) {
        trip.stage = 'hold';
        this.arriveUnlockCelebration();
      }
      return;
    }
    this.camera.position.copy(trip.to);
    this.camera.lookAt(trip.toLook);
    trip.hold -= dt;
    if (trip.hold <= 0) this.finishUnlockCelebration();
  }

  /** Pulse of the ring; when its time is over, the celebration ends. */
  private updateUnlockCelebration(dt: number): void {
    const celebration = this.unlockCelebration;
    if (!celebration?.ring) return;
    if (advanceUnlockRing(celebration.ring, dt)) this.finishUnlockCelebration();
  }

  /**
   * Releases all geometries, materials, textures (including CanvasTextures on banners),
   * and PointLights inside `root`.
   */
  private disposeObjectTree(root: THREE.Object3D): void {
    root.traverse(obj => {
      if (
        (obj as THREE.Mesh).isMesh ||
        (obj as THREE.Line).isLine ||
        (obj as THREE.Points).isPoints ||
        (obj as THREE.Sprite).isSprite
      ) {
        const renderable = obj as THREE.Mesh | THREE.Line | THREE.Points;
        renderable.geometry?.dispose();
        const mats = Array.isArray(renderable.material)
          ? renderable.material
          : renderable.material
            ? [renderable.material]
            : [];
        for (const m of mats) {
          const withMap = m as THREE.Material & { map?: THREE.Texture | null };
          if (
            withMap.map &&
            withMap.map !== Archipelago3dService.parchmentTex &&
            withMap.map !== Archipelago3dService.cachedFogTex &&
            withMap.map !== Archipelago3dService.cachedColormapTex
          ) {
            withMap.map.dispose();
          }
          m.dispose();
        }
      }
      if ((obj as THREE.PointLight).isPointLight) {
        (obj as THREE.PointLight).dispose();
      }
    });
  }

  /**
   * Cleans up all island groups, routes, buoys, tentacles, cemetery wisps, particles,
   * and dynamic arrays before rebuilding sections or tearing down the scene.
   */
  private clearSectionObjectsAndVfx(): void {
    this.buildGen++;

    for (const group of this.islandGroups) {
      this.disposeObjectTree(group);
      this.scene?.remove(group);
    }
    this.islandGroups = [];
    this.islandAnchors.clear();
    this.islands = [];
    this.islandColliders = [];
    this.zonePortals = [];
    this.windmills = [];
    this.volcanoLights = [];
    this.coastalFoamRings = [];
    this.spaceOrbiters = [];
    this.survivorCampfires = [];
    this.zombies = [];
    this.cyberpunkShips = [];

    for (const e of this.volcanoEruptions) {
      this.disposeObjectTree(e.light);
      this.scene?.remove(e.light);
      for (const b of e.bombs) {
        this.disposeObjectTree(b.mesh);
        this.scene?.remove(b.mesh);
      }
    }
    this.volcanoEruptions = [];

    for (const k of this.krakenTentacles) {
      this.disposeObjectTree(k.group);
      this.scene?.remove(k.group);
    }
    this.krakenTentacles = [];

    for (const g of this.cemeteryGhosts) {
      this.disposeObjectTree(g.group);
      this.scene?.remove(g.group);
    }
    this.cemeteryGhosts = [];

    if (this.cemeteryPoints) {
      this.disposeObjectTree(this.cemeteryPoints.points);
      this.scene?.remove(this.cemeteryPoints.points);
      this.cemeteryPoints = undefined;
    }

    for (const sys of [this.sakuraPoints, this.snowPoints, this.lavaPoints]) {
      if (sys) {
        this.disposeObjectTree(sys.points);
        this.scene?.remove(sys.points);
      }
    }
    this.sakuraPoints = undefined;
    this.snowPoints = undefined;
    this.lavaPoints = undefined;

    if (this.routesGroup) {
      while (this.routesGroup.children.length > 0) {
        const child = this.routesGroup.children[0];
        this.disposeObjectTree(child);
        this.routesGroup.remove(child);
      }
    }

    // The number badges share cached textures (one per number): dispose only their materials, so
    // the cache stays valid for the next rebuild.
    for (const badge of this.orderBadges) {
      badge.material.dispose();
      this.scene?.remove(badge);
    }
    this.orderBadges = [];
    for (const lock of this.islandPadlocks) {
      this.scene?.remove(lock.group);
      lock.group.traverse(object => {
        const mesh = object as THREE.Mesh;
        if (!mesh.isMesh) return;
        mesh.geometry.dispose();
        (mesh.material as THREE.Material).dispose();
      });
    }
    this.islandPadlocks = [];
    for (const material of this.dimmedMaterials) material.dispose();
    this.dimmedMaterials = [];

    this.lanternBuoys = [];
    if (this.questBeaconLight) {
      this.scene?.remove(this.questBeaconLight);
      this.questBeaconLight = undefined;
    }
  }

  /**
   * Dynamically updates, live, the archipelago's islands and routes
   * without destroying the boat, the water, the table, the fauna or the camera.
   */
  updateSections(newSections: ArchipelagoSection[]): void {
    if (!this.running || !this.scene) return;

    // 1 & 2. Clear existing island groups, routes, buoys, tentacles, wisps, and biome particles
    this.autoPilotPath = [];
    this.autoPilotDestination = null;
    this.mouseTarget = null;
    this.boatSpeed = 0;
    this.isSailing = false;
    this.isPointerDown = false;
    this.currentHoveredId = null;
    this.clearSectionObjectsAndVfx();

    // 3. Rebuild the mini-islands with the new list of sections
    this.buildHexClusterIslands(newSections);
    this.updateQuestBeaconPosition();

    // A running unlock celebration follows its island; if the unit is gone, the celebration ends
    // (the page takes its sign down and moves on to the next one).
    if (this.unlockCelebration) {
      const island = this.islands.find(
        candidate => candidate.id === this.unlockCelebration?.island.id,
      );
      if (island) this.unlockCelebration.island = island;
      else this.finishUnlockCelebration();
    }

    // 4. Update the crystalline coastal gradient of the sea basin
    this.updateOceanBaseCoastalColors();

    // 5. Rebuild nautical routes between islands
    this.setupTreasureRoutes();

    // 5.1 Rebuild the route of the units: ends, island numbers and the padlock of the locked ones,
    // so the padlock leaves the island the moment its unit unlocks.
    this.setupRouteEnds();
    this.buildIslandOrderBadges(newSections);
    this.buildIslandLocks(newSections);

    this.nearbyId = null;
    this.resolveBoatCollisions();
  }

  // -------------------------------------------------------------
  // Realistic and Crystalline Sea Wave Dynamics
  // -------------------------------------------------------------
  private getWaveHeight(x: number, z: number, t: number): number {
    return waveHeight(x, z, t, this.islands);
  }

  private getGerstnerWave(
    origX: number,
    origZ: number,
    t: number,
  ): { x: number; y: number; z: number; normHeight: number } {
    return gerstnerWave(origX, origZ, t, this.islands);
  }

  // -------------------------------------------------------------
  // Lighting
  // -------------------------------------------------------------
  private setupLighting(): void {
    this.ambientLight = new THREE.AmbientLight(0xfff1e6, 0.82);
    this.scene.add(this.ambientLight);

    this.hemiLight = new THREE.HemisphereLight(0xffedd5, 0x0c4a6e, 0.55);
    this.scene.add(this.hemiLight);

    this.dirKeyLight = new THREE.DirectionalLight(0xfffaed, 1.8);
    this.dirKeyLight.position.set(45, 80, 50);
    this.dirKeyLight.castShadow = true;
    this.dirKeyLight.shadow.mapSize.width = 2048;
    this.dirKeyLight.shadow.mapSize.height = 2048;
    this.dirKeyLight.shadow.camera.near = 10;
    this.dirKeyLight.shadow.camera.far = 250;
    this.dirKeyLight.shadow.camera.left = -75;
    this.dirKeyLight.shadow.camera.right = 75;
    this.dirKeyLight.shadow.camera.top = 75;
    this.dirKeyLight.shadow.camera.bottom = -75;
    this.dirKeyLight.shadow.bias = 0.00015;
    this.dirKeyLight.shadow.radius = 2.5;
    this.scene.add(this.dirKeyLight);

    this.dirFillLight = new THREE.DirectionalLight(0xbae6fd, 0.5);
    this.dirFillLight.position.set(-50, 55, -40);
    this.scene.add(this.dirFillLight);
  }

  private updateAtmosphereForLocalTime(): void {
    if (!this.scene || !this.ambientLight || !this.renderer) return;

    this.atmosphereClock.setTime(Date.now());
    const blend = atmosphereBlendAt(this.atmosphereClock, this.reducedMotion, this.atmosphereBlend);
    const from = ATMOSPHERE_PALETTES[blend.from];
    const to = ATMOSPHERE_PALETTES[blend.to];
    const progress = blend.progress;
    this.currentAtmosphere = blend.to;

    if (this.scene.background instanceof THREE.Color) {
      this.scene.background.lerpColors(from.background, to.background, progress);
    }
    if (this.scene.fog instanceof THREE.FogExp2) {
      this.scene.fog.color.lerpColors(from.fog, to.fog, progress);
    }
    this.ambientLight.color.lerpColors(from.ambient, to.ambient, progress);
    this.ambientLight.intensity = THREE.MathUtils.lerp(
      from.ambientIntensity,
      to.ambientIntensity,
      progress,
    );
    this.hemiLight.color.lerpColors(from.hemisphere, to.hemisphere, progress);
    this.hemiLight.groundColor.lerpColors(from.ground, to.ground, progress);
    this.hemiLight.intensity = THREE.MathUtils.lerp(
      from.hemisphereIntensity,
      to.hemisphereIntensity,
      progress,
    );
    this.dirKeyLight.color.lerpColors(from.key, to.key, progress);
    this.dirKeyLight.intensity = THREE.MathUtils.lerp(from.keyIntensity, to.keyIntensity, progress);
    this.dirFillLight.color.lerpColors(from.fill, to.fill, progress);
    this.dirFillLight.intensity = THREE.MathUtils.lerp(
      from.fillIntensity,
      to.fillIntensity,
      progress,
    );
    this.renderer.toneMappingExposure = THREE.MathUtils.lerp(from.exposure, to.exposure, progress);
  }

  // -------------------------------------------------------------
  // Clean Wooden Table Base
  // -------------------------------------------------------------
  private setupTable(): void {
    const tableGeom = new THREE.PlaneGeometry(400, 400);
    tableGeom.rotateX(-Math.PI / 2);

    const woodTexture = TabletopBuilder.getWoodTexture();
    const tableMat = new THREE.MeshStandardMaterial({
      map: woodTexture,
      roughness: 0.65,
      metalness: 0.05,
    });

    this.tableMesh = new THREE.Mesh(tableGeom, tableMat);
    this.tableMesh.position.y = -1.6;
    this.tableMesh.receiveShadow = true;
    this.scene.add(this.tableMesh);
    // Perimeter clutter (candles, dice, spyglass, coins) removed per user design request
  }

  // -------------------------------------------------------------
  // Procedural Cartographic Parchment Texture
  // -------------------------------------------------------------
  private static getParchmentTexture(): THREE.CanvasTexture {
    if (this.parchmentTex) return this.parchmentTex;

    const canvas = document.createElement('canvas');
    canvas.width = 1024;
    canvas.height = 1024;
    const ctx = canvas.getContext('2d')!;

    const grad = ctx.createRadialGradient(512, 512, 100, 512, 512, 600);
    grad.addColorStop(0, '#fef6e4');
    grad.addColorStop(0.7, '#f7e6c4');
    grad.addColorStop(1, '#e9cca0');
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 1024, 1024);

    ctx.strokeStyle = 'rgba(146, 64, 14, 0.12)';
    ctx.lineWidth = 1.5;
    for (let x = 64; x < 1024; x += 128) {
      ctx.beginPath();
      ctx.moveTo(x, 0);
      ctx.lineTo(x, 1024);
      ctx.stroke();
    }
    for (let y = 64; y < 1024; y += 128) {
      ctx.beginPath();
      ctx.moveTo(0, y);
      ctx.lineTo(1024, y);
      ctx.stroke();
    }

    ctx.strokeStyle = 'rgba(120, 53, 15, 0.4)';
    ctx.lineWidth = 4;
    ctx.strokeRect(32, 32, 960, 960);
    ctx.lineWidth = 1.5;
    ctx.strokeRect(44, 44, 936, 936);

    const tex = new THREE.CanvasTexture(canvas);
    this.parchmentTex = tex;
    return tex;
  }

  // -------------------------------------------------------------
  // Procedural Fluffy Organic Haze Texture
  // -------------------------------------------------------------
  private static getFogTexture(): THREE.Texture {
    if (this.cachedFogTex) return this.cachedFogTex;

    const c = document.createElement('canvas');
    c.width = 256;
    c.height = 256;
    const ctx = c.getContext('2d')!;

    const lobes = [
      { x: 128, y: 128, r: 85, a: 0.52 },
      { x: 95, y: 110, r: 65, a: 0.38 },
      { x: 160, y: 115, r: 68, a: 0.4 },
      { x: 115, y: 150, r: 64, a: 0.36 },
      { x: 148, y: 144, r: 62, a: 0.35 },
      { x: 88, y: 140, r: 52, a: 0.3 },
      { x: 168, y: 135, r: 54, a: 0.3 },
      { x: 130, y: 92, r: 58, a: 0.32 },
    ];

    for (const l of lobes) {
      const g = ctx.createRadialGradient(l.x, l.y, 0, l.x, l.y, l.r);
      g.addColorStop(0, `rgba(242, 247, 255, ${l.a})`);
      g.addColorStop(0.4, `rgba(232, 242, 252, ${l.a * 0.7})`);
      g.addColorStop(0.75, `rgba(215, 230, 248, ${l.a * 0.22})`);
      g.addColorStop(1, 'rgba(215, 230, 248, 0)');
      ctx.fillStyle = g;
      ctx.beginPath();
      ctx.arc(l.x, l.y, l.r, 0, Math.PI * 2);
      ctx.fill();
    }

    const tex = new THREE.CanvasTexture(c);
    this.cachedFogTex = tex;
    return tex;
  }

  // -------------------------------------------------------------
  // Extended Great Nautical Map Board over the Table
  // -------------------------------------------------------------
  private setupMapBoard(): void {
    this.mapBoardGroup = new THREE.Group();

    const mapW = 114;
    const mapD = 82;

    // Noble wood frame / base of the map on the table
    const frameGeom = new THREE.BoxGeometry(mapW + 3, 0.8, mapD + 3);
    const frameMat = new THREE.MeshStandardMaterial({
      color: 0x2e180d,
      roughness: 0.8,
      metalness: 0.08,
    });
    const frame = new THREE.Mesh(frameGeom, frameMat);
    frame.position.y = -0.4;
    frame.castShadow = true;
    frame.receiveShadow = true;
    this.mapBoardGroup.add(frame);

    // Golden brass corner protectors on the 4 corners of the map
    const cornerMat = new THREE.MeshStandardMaterial({
      color: 0xd4af37,
      roughness: 0.3,
      metalness: 0.8,
    });
    for (const sx of [-1, 1]) {
      for (const sz of [-1, 1]) {
        const cornerGeom = new THREE.BoxGeometry(6.5, 0.6, 6.5);
        const corner = new THREE.Mesh(cornerGeom, cornerMat);
        corner.position.set(sx * (mapW / 2 + 0.8), -0.05, sz * (mapD / 2 + 0.8));
        corner.castShadow = true;
        this.mapBoardGroup.add(corner);
      }
    }

    // Continuous perimeter molding of antique cartographic parchment (no central seam)
    const marginMat = new THREE.MeshStandardMaterial({
      map: Archipelago3dService.getParchmentTexture(),
      roughness: 0.85,
      flatShading: true,
    });
    for (const sz of [-1, 1]) {
      const mbGeom = new THREE.BoxGeometry(mapW - 1, 0.3, 5);
      const mb = new THREE.Mesh(mbGeom, marginMat);
      mb.position.set(0, 0.05, sz * (mapD / 2 - 2.5));
      mb.receiveShadow = true;
      this.mapBoardGroup.add(mb);
    }
    for (const sx of [-1, 1]) {
      const msGeom = new THREE.BoxGeometry(5, 0.3, mapD - 1);
      const ms = new THREE.Mesh(msGeom, marginMat);
      ms.position.set(sx * (mapW / 2 - 2.5), 0.05, 0);
      ms.receiveShadow = true;
      this.mapBoardGroup.add(ms);
    }

    // 3D Brass Compass Rose on the bottom right corner of the map frame
    const compass = TabletopBuilder.createCompassRose(3.4);
    compass.position.set(mapW / 2 - 5.5, 0.42, mapD / 2 - 5.5);
    this.mapBoardGroup.add(compass);
    this.compassGroup = compass;

    this.scene.add(this.mapBoardGroup);
  }

  // -------------------------------------------------------------
  // Water Basin covering the whole interior sector of the book
  // -------------------------------------------------------------
  private setupPapercraftOcean(): void {
    const basinW = 104;
    const basinD = 72;

    // Seabed base at Y = 0.02 (well below the water and without intermediate planes that clip)
    const seabedGeom = new THREE.PlaneGeometry(basinW, basinD);
    seabedGeom.rotateX(-Math.PI / 2);
    const seabedMat = new THREE.MeshStandardMaterial({
      color: 0x01243a,
      roughness: 0.8,
      metalness: 0.05,
    });
    const seabedMesh = new THREE.Mesh(seabedGeom, seabedMat);
    seabedMesh.position.y = 0.02;
    seabedMesh.receiveShadow = false;
    this.scene.add(seabedMesh);

    this.oceanGeom = new THREE.PlaneGeometry(basinW, basinD, 90, 68);
    this.oceanGeom.rotateX(-Math.PI / 2);
    this.oceanOrigPositions = new Float32Array(this.oceanGeom.attributes['position'].array);

    // Initialize clean, radiant base colors (tropical cerulean blue)
    const posCount = this.oceanGeom.attributes['position'].count;
    this.oceanBaseColors = new Float32Array(posCount * 3);
    const initialColors = new Float32Array(posCount * 3);
    for (let i = 0; i < posCount; i++) {
      initialColors[i * 3] = 0.02; // R
      initialColors[i * 3 + 1] = 0.52; // G
      initialColors[i * 3 + 2] = 0.8; // B
    }
    this.oceanBaseColors.set(initialColors);
    this.oceanGeom.setAttribute('color', new THREE.BufferAttribute(initialColors, 3));

    const oceanMat = new THREE.MeshStandardMaterial({
      vertexColors: true,
      roughness: 0.2,
      metalness: 0.04,
      flatShading: false, // Soft, liquid shading
      transparent: false, // Sharp, crystalline and clean surface without murky transparencies
    });

    this.oceanMesh = new THREE.Mesh(this.oceanGeom, oceanMat);
    this.oceanMesh.position.y = 0.26;
    this.oceanMesh.receiveShadow = true;
    this.oceanMesh.name = 'ocean';
    this.scene.add(this.oceanMesh);

    const halfW = basinW / 2;
    const halfD = basinD / 2;
    const foamLineGeom = new THREE.BufferGeometry().setFromPoints([
      new THREE.Vector3(-halfW, 0.29, -halfD),
      new THREE.Vector3(halfW, 0.29, -halfD),
      new THREE.Vector3(halfW, 0.29, halfD),
      new THREE.Vector3(-halfW, 0.29, halfD),
      new THREE.Vector3(-halfW, 0.29, -halfD),
    ]);
    const foamLineMat = new THREE.LineBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.75,
    });
    const foamBorder = new THREE.Line(foamLineGeom, foamLineMat);
    this.scene.add(foamBorder);

    this.wakeGroup = new THREE.Group();
    this.scene.add(this.wakeGroup);
  }

  // -------------------------------------------------------------
  // Crystalline Coastal Gradient (Turquoise Lagoons and Clean Surf)
  // -------------------------------------------------------------
  private updateOceanBaseCoastalColors(): void {
    if (!this.oceanOrigPositions || !this.oceanBaseColors || !this.oceanGeom) return;
    const posCount = this.oceanOrigPositions.length / 3;

    for (let i = 0; i < posCount; i++) {
      const ox = this.oceanOrigPositions[i * 3];
      const oz = this.oceanOrigPositions[i * 3 + 2];

      let minDist = 999;
      if (this.islands && this.islands.length > 0) {
        for (const isl of this.islands) {
          const d = Math.hypot(ox - isl.x, oz - isl.z) - (isl.radius || 4.2);
          if (d < minDist) minDist = d;
        }
      } else {
        minDist = 999;
      }

      let r: number, g: number, b: number;
      if (minDist < 0.7) {
        // Bright, clean coastal breaker around the islands (#cffafe)
        const k = Math.max(0, Math.min(1, minDist / 0.7));
        r = 0.65 - k * 0.45;
        g = 0.92 - k * 0.16;
        b = 0.98 - k * 0.03;
      } else if (minDist < 5.2) {
        // Crystalline tropical lagoon (radiant Caribbean turquoise #22d3ee to #38bdf8)
        const k = (minDist - 0.7) / 4.5;
        r = 0.2 - k * 0.18;
        g = 0.76 - k * 0.24;
        b = 0.95 - k * 0.15;
      } else {
        // Open sea: pure Mediterranean cerulean blue, crystalline and vibrant (#0284c7)
        r = 0.02;
        g = 0.52;
        b = 0.8;
      }

      const idx = i * 3;
      this.oceanBaseColors[idx] = r;
      this.oceanBaseColors[idx + 1] = g;
      this.oceanBaseColors[idx + 2] = b;
    }

    const colAttr = this.oceanGeom.attributes['color'] as THREE.BufferAttribute;
    if (colAttr) {
      (colAttr.array as Float32Array).set(this.oceanBaseColors);
      colAttr.needsUpdate = true;
    }
  }

  // -------------------------------------------------------------
  // Fluffy and Volumetric Haze on the Board's Edges
  // -------------------------------------------------------------
  private setupPerimeterFog(): void {
    const tex = Archipelago3dService.getFogTexture();
    const perimeterPoints: { x: number; z: number }[] = [];

    // Outer perimeter edge points far outside the water basin
    for (let i = 0; i < 9; i++) {
      const x = -56 + (i / 8) * 112;
      perimeterPoints.push({ x, z: -43 });
      perimeterPoints.push({ x, z: 43 });
    }
    for (let i = 0; i < 6; i++) {
      const z = -36 + (i / 5) * 72;
      perimeterPoints.push({ x: -59, z });
      perimeterPoints.push({ x: 59, z });
    }

    // 1. Subtle, gentle edge mist on the distant outer frame (transparent and unobtrusive)
    perimeterPoints.forEach((pt, idx) => {
      const sMat = new THREE.SpriteMaterial({
        map: tex,
        transparent: true,
        opacity: 0.18, // Clean and subtle, never clouds the sea
        depthWrite: false,
        rotation: (idx * 1.618 * Math.PI) % (Math.PI * 2),
      });
      const sprite = new THREE.Sprite(sMat);

      const baseScale = 4.5 + (idx % 3) * 1.0;
      sprite.scale.set(baseScale * 1.3, baseScale * 0.7, 1);

      const ox = pt.x;
      const oz = pt.z;
      const oy = 0.8 + (idx % 3) * 0.2;

      sprite.position.set(ox, oy, oz);
      this.scene.add(sprite);

      this.fogPuffs.push({
        sprite,
        baseX: ox,
        baseY: oy,
        baseZ: oz,
        phase: idx * 0.7,
        rotSpeed: (0.008 + (idx % 3) * 0.004) * (idx % 2 === 0 ? 1 : -1),
        baseScale,
      });
    });

    // Perimeter clouds disabled per user design request for clean archipelago framing
  }

  // -------------------------------------------------------------
  // Nautical destination marker (golden beacon pin with crystal)
  // -------------------------------------------------------------
  private setupTargetMarker(): void {
    const markerGroup = new THREE.Group();

    const needle = new THREE.Mesh(
      new THREE.CylinderGeometry(0.05, 0.05, 1.4, 6),
      new THREE.MeshStandardMaterial({ color: 0xd4af37, metalness: 0.8, roughness: 0.2 }),
    );
    needle.position.y = 0.7;
    markerGroup.add(needle);

    const diamond = new THREE.Mesh(
      new THREE.OctahedronGeometry(0.45, 0),
      new THREE.MeshBasicMaterial({ color: 0xfbbf24 }),
    );
    diamond.position.y = 1.6;
    markerGroup.add(diamond);

    markerGroup.position.set(0, 0.28, 0);
    markerGroup.visible = false;
    this.targetMarker = markerGroup;
    this.scene.add(markerGroup);
  }

  // -------------------------------------------------------------
  // Construction of Mini-Islands formed by clusters of HEXAGONS
  // -------------------------------------------------------------
  private buildHexClusterIslands(allSections: ArchipelagoSection[]): void {
    // The units take the archipelago's places; their zones float next to them (HU-58)
    const sections = allSections.filter(section => !section.parentId);
    const n = Math.max(1, sections.length);
    const defaultPositions: THREE.Vector3[] = [];

    if (n === 1) {
      defaultPositions.push(new THREE.Vector3(0, 0, 0));
    } else if (n === 2) {
      defaultPositions.push(new THREE.Vector3(-24, 0, 0), new THREE.Vector3(24, 0, 0));
    } else if (n === 3) {
      defaultPositions.push(
        new THREE.Vector3(-26, 0, 12),
        new THREE.Vector3(-20, 0, -14),
        new THREE.Vector3(24, 0, 0),
      );
    } else if (n === 4) {
      defaultPositions.push(
        new THREE.Vector3(-28, 0, 14),
        new THREE.Vector3(-22, 0, -14),
        new THREE.Vector3(22, 0, -14),
        new THREE.Vector3(28, 0, 14),
      );
    } else if (n === 5) {
      defaultPositions.push(
        new THREE.Vector3(-28, 0, 16),
        new THREE.Vector3(-32, 0, -4),
        new THREE.Vector3(-18, 0, -16),
        new THREE.Vector3(20, 0, -14),
        new THREE.Vector3(28, 0, 14),
      );
    } else {
      const half = Math.ceil(n / 2);
      for (let i = 0; i < half; i++) {
        const frac = i / (half - 1 || 1);
        const z = 18 - frac * 36;
        const x = -24 + Math.sin(frac * Math.PI) * -8;
        defaultPositions.push(new THREE.Vector3(x, 0, z));
      }
      const remaining = n - half;
      for (let j = 0; j < remaining; j++) {
        const frac = j / (remaining - 1 || 1);
        const z = -18 + frac * 36;
        const x = 24 + Math.sin(frac * Math.PI) * 8;
        defaultPositions.push(new THREE.Vector3(x, 0, z));
      }
    }

    // Separation by physical relaxation between islands
    const islandRadius = 4.8;
    for (let iter = 0; iter < 16; iter++) {
      for (let a = 0; a < n; a++) {
        for (let b = a + 1; b < n; b++) {
          const dx = defaultPositions[b].x - defaultPositions[a].x;
          const dz = defaultPositions[b].z - defaultPositions[a].z;
          const dist = Math.hypot(dx, dz);
          const minRequired = islandRadius * 2 + 5.5; // Wide sea channel
          if (dist < minRequired && dist > 0.001) {
            const push = (minRequired - dist) * 0.5;
            const nx = dx / dist;
            const nz = dz / dist;
            defaultPositions[a].x -= nx * push;
            defaultPositions[a].z -= nz * push;
            defaultPositions[b].x += nx * push;
            defaultPositions[b].z += nz * push;
          }
        }
      }
      for (let k = 0; k < n; k++) {
        const p = defaultPositions[k];
        if (p.x < 0) {
          p.x = Math.max(-42, Math.min(-10, p.x));
        } else {
          p.x = Math.max(10, Math.min(42, p.x));
        }
        p.z = Math.max(-26, Math.min(26, p.z));
      }
    }

    // Build each mini-island made of hexagons
    sections.forEach((u, i) => {
      const pos = defaultPositions[i];
      // The section's own biome (stored by the backend); none chosen = meadow, like its map
      const biome: Biome = u.biome ?? 'meadow';

      const group = new THREE.Group();
      group.position.set(pos.x, 0, pos.z);
      group.userData = { sectionId: u.id, index: i };

      // Construction of the hexagon cluster and coast
      const firstCollider = this.islandColliders.length;
      const coastInfo = this.buildHexCluster(group, u, i, pos);

      this.scene.add(group);
      this.islandGroups.push(group);

      this.islands.push({
        id: u.id,
        title: u.title,
        biome,
        x: pos.x,
        z: pos.z,
        radius: islandRadius,
        shoreline: this.islandColliders.slice(firstCollider),
        approachX: coastInfo.approachWorldX,
        approachZ: coastInfo.approachWorldZ,
        approachHeading: coastInfo.approachHeading,
        group,
        complete: u.complete,
        locked: u.locked,
        selectionGroup: coastInfo.selectionGroup,
      });
    });

    this.buildZoneIslands(allSections.filter(section => section.parentId));

    // Setup active selection beacon
    this.setupQuestBeacon();
  }

  /**
   * The zones of each unit (HU-58): a small island per zone next to its unit's, with a portal that
   * opens, locks or shines complete with the student's progress. They are selected by proximity
   * like any island.
   */
  private buildZoneIslands(zones: ArchipelagoSection[]): void {
    const units = [...this.islands];
    for (const unit of units) {
      const own = zones.filter(zone => zone.parentId === unit.id);
      const spots = zoneIslandSpots(unit.x, unit.z, unit.radius, own.length);
      own.forEach((zone, index) => {
        const spot = spots[index];
        const state = zone.complete ? 'complete' : zone.locked ? 'locked' : 'open';
        const built = buildZoneIsland(spot, unit, zone.biome ?? unit.biome, state);
        built.group.userData = { sectionId: zone.id, index: this.islands.length };
        this.scene.add(built.group);
        this.islandGroups.push(built.group);
        this.zonePortals.push(built.portal);
        this.islandColliders.push({ x: spot.x, z: spot.z, r: ZONE_ISLAND_RADIUS * 0.9 });
        const approach = zoneApproach(spot);
        this.islands.push({
          id: zone.id,
          title: zone.title,
          biome: zone.biome ?? unit.biome,
          x: spot.x,
          z: spot.z,
          radius: ZONE_ISLAND_RADIUS,
          approachX: approach.x,
          approachZ: approach.z,
          approachHeading: approach.heading,
          group: built.group,
          complete: zone.complete,
          locked: zone.locked,
          selectionGroup: built.selection,
          parentId: unit.id,
        });
      });
    }
  }

  // -------------------------------------------------------------
  // Organic Stylized Low-Poly Island Shape Generator (Game Diorama Style)
  // -------------------------------------------------------------
  private static getOrganicRadius(biome: Biome, r: number, a: number, seed = 0): number {
    let radius = r;
    if (biome === 'pirate') {
      // Horseshoe / tropical bay
      radius += Math.sin(a) * (r * 0.28) + Math.cos(a * 2) * (r * 0.16);
    } else if (biome === 'lava') {
      // Jagged volcanic caldera
      radius += Math.sin(a * 3 + seed) * (r * 0.22) + Math.cos(a * 6) * (r * 0.12);
    } else if (biome === 'desert') {
      // Rolling dune atoll
      radius += Math.cos(a * 2) * (r * 0.26) + Math.sin(a * 3) * (r * 0.14);
    } else if (biome === 'snow') {
      // Crystalline ice shelf
      radius += Math.sin(a * 5) * (r * 0.24) + Math.cos(a * 3) * (r * 0.15);
    } else if (biome === 'japan') {
      // Zen garden curved terrace
      radius += Math.sin(a * 2) * (r * 0.18) + Math.cos(a * 4) * (r * 0.12);
    } else if (biome === 'cyberpunk') {
      // Angular sci-fi tech platform
      radius += Math.sin(a * 4) * (r * 0.2) + Math.cos(a * 2) * (r * 0.1);
    } else if (biome === 'cemetery') {
      // Gothic craggy rock
      radius += Math.sin(a * 3 + 1.2) * (r * 0.22) + Math.cos(a * 5) * (r * 0.14);
    } else if (biome === 'space') {
      // Cratered celestial plateau
      radius += Math.cos(a * 3) * (r * 0.18) + Math.sin(a * 4) * (r * 0.14);
    } else {
      // Organic rolling hills (meadow / zombie)
      radius += Math.sin(a * 3 + seed) * (r * 0.18) + Math.cos(a * 2) * (r * 0.14);
    }
    return radius;
  }

  private static getOrganicIslandShape(biome: Biome, r: number, seed = 0): THREE.Shape {
    const shape = new THREE.Shape();
    const segments = 24;
    for (let i = 0; i < segments; i++) {
      const a = (i / segments) * Math.PI * 2;
      const radius = Archipelago3dService.getOrganicRadius(biome, r, a, seed);
      const px = Math.cos(a) * radius;
      const py = Math.sin(a) * radius;
      if (i === 0) shape.moveTo(px, py);
      else shape.lineTo(px, py);
    }
    shape.closePath();
    return shape;
  }

  private static createOrganicRibbonGeometry(
    biome: Biome,
    baseR: number,
    offsetIn: number,
    offsetOut: number,
    seed: number,
    segments = 48,
  ): THREE.BufferGeometry {
    const geom = new THREE.BufferGeometry();
    const positions: number[] = [];
    const indices: number[] = [];

    for (let i = 0; i <= segments; i++) {
      const a = ((i % segments) / segments) * Math.PI * 2;
      const rIn = Archipelago3dService.getOrganicRadius(biome, baseR + offsetIn, a, seed);
      const rOut = Archipelago3dService.getOrganicRadius(biome, baseR + offsetOut, a, seed);
      const cosA = Math.cos(a);
      const sinA = Math.sin(a);

      positions.push(cosA * rIn, 0, -sinA * rIn);
      positions.push(cosA * rOut, 0, -sinA * rOut);
    }

    for (let i = 0; i < segments; i++) {
      const v0 = i * 2;
      const v1 = i * 2 + 1;
      const v2 = (i + 1) * 2;
      const v3 = (i + 1) * 2 + 1;

      indices.push(v0, v2, v1);
      indices.push(v1, v2, v3);
    }

    geom.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
    geom.setIndex(indices);
    geom.computeVertexNormals();
    return geom;
  }

  // -------------------------------------------------------------
  // Construction of Stylized 3D Low-Poly Organic Video Game Islands
  // -------------------------------------------------------------
  private buildHexCluster(
    group: THREE.Group,
    section: ArchipelagoSection,
    index: number,
    islandPos: THREE.Vector3,
  ): {
    approachWorldX: number;
    approachWorldZ: number;
    approachHeading: number;
    selectionGroup: THREE.Group;
  } {
    const biome: Biome = section.biome ?? 'meadow';
    const islandBaseR = 4.8;

    // Colors according to the video game biome
    const beachColor =
      biome === 'zombie'
        ? 0x656e52
        : biome === 'space'
          ? 0x94a3b8
          : biome === 'cyberpunk'
            ? 0x00e5ff
            : biome === 'cemetery'
              ? 0x64748b
              : biome === 'lava'
                ? 0x52525b
                : biome === 'snow'
                  ? 0xbae6fd
                  : biome === 'desert'
                    ? 0xfef08a
                    : biome === 'japan'
                      ? 0xfecdd3
                      : biome === 'pirate'
                        ? 0xfef08a
                        : 0xfae8b0;

    const cliffColor =
      biome === 'zombie'
        ? 0x3f3f46
        : biome === 'meadow'
          ? 0xca6f3b
          : biome === 'desert'
            ? 0xd97706
            : biome === 'snow'
              ? 0x64748b
              : biome === 'space'
                ? 0x334155
                : biome === 'cyberpunk'
                  ? 0x180033
                  : biome === 'cemetery'
                    ? 0x1e293b
                    : biome === 'japan'
                      ? 0x78350f
                      : biome === 'pirate'
                        ? 0xa16207
                        : biome === 'lava'
                          ? 0x78350f
                          : 0x18181b;

    const plateColor =
      biome === 'zombie'
        ? 0x4d533c
        : biome === 'meadow'
          ? 0x10b981
          : biome === 'desert'
            ? 0xf59e0b
            : biome === 'snow'
              ? 0xf8fafc
              : biome === 'space'
                ? 0xcfd4dc
                : biome === 'cyberpunk'
                  ? 0x240046
                  : biome === 'cemetery'
                    ? 0x334155
                    : biome === 'japan'
                      ? 0xf5eedc
                      : biome === 'pirate'
                        ? 0x22c55e
                        : biome === 'lava'
                          ? 0x292524
                          : 0x09090b;

    const beachMat = new THREE.MeshStandardMaterial({
      color: beachColor,
      roughness: 0.88,
      flatShading: true,
    });
    const cliffMat = new THREE.MeshStandardMaterial({
      color: cliffColor,
      roughness: 0.82,
      flatShading: true,
    });
    const plateMat = new THREE.MeshStandardMaterial({
      color: plateColor,
      roughness: 0.72,
      flatShading: true,
    });

    // 1. Organic Sand Beach / Reef Skirt
    const baseShape = Archipelago3dService.getOrganicIslandShape(biome, islandBaseR, index);
    const baseGeom = new THREE.ExtrudeGeometry(baseShape, {
      depth: 0.36,
      bevelEnabled: true,
      bevelThickness: 0.12,
      bevelSize: 0.16,
      bevelSegments: 1,
    });
    baseGeom.rotateX(-Math.PI / 2);
    const baseMesh = new THREE.Mesh(baseGeom, beachMat);
    baseMesh.position.set(0, 0.26, 0);
    baseMesh.receiveShadow = true;
    group.add(baseMesh);

    // 2. Sculpted Rocky Cliff Body
    const cliffShape = Archipelago3dService.getOrganicIslandShape(
      biome,
      islandBaseR * 0.86,
      index + 1,
    );
    const colH = biome === 'lava' ? 1.35 : biome === 'snow' ? 1.15 : 0.85;
    const colGeom = new THREE.ExtrudeGeometry(cliffShape, {
      depth: colH,
      bevelEnabled: true,
      bevelThickness: 0.14,
      bevelSize: 0.12,
      bevelSegments: 1,
    });
    colGeom.rotateX(-Math.PI / 2);
    const colMesh = new THREE.Mesh(colGeom, cliffMat);
    colMesh.position.set(0, 0.48, 0);
    colMesh.castShadow = true;
    colMesh.receiveShadow = true;
    group.add(colMesh);

    // 3. Top Terrain Plateau / Biome Surface
    const plateShape = Archipelago3dService.getOrganicIslandShape(
      biome,
      islandBaseR * 0.82,
      index + 2,
    );
    const plateGeom = new THREE.ExtrudeGeometry(plateShape, {
      depth: 0.26,
      bevelEnabled: true,
      bevelThickness: 0.08,
      bevelSize: 0.08,
      bevelSegments: 1,
    });
    plateGeom.rotateX(-Math.PI / 2);
    const plateMesh = new THREE.Mesh(plateGeom, plateMat);
    plateMesh.position.set(0, 0.48 + colH, 0);
    plateMesh.castShadow = true;
    plateMesh.receiveShadow = true;
    group.add(plateMesh);

    const topY = 0.48 + colH + 0.26;

    // Glowing Cyberpunk neon outline rims
    if (biome === 'cyberpunk') {
      const rimShape = Archipelago3dService.getOrganicIslandShape(
        biome,
        islandBaseR * 0.82,
        index + 2,
      );
      const rimPts = [...rimShape.getPoints(), rimShape.getPoints()[0]];
      const rimGeo = new THREE.BufferGeometry().setFromPoints(rimPts);
      rimGeo.rotateX(-Math.PI / 2);
      const rimMat = new THREE.LineBasicMaterial({
        color: 0x00e5ff,
        transparent: true,
        opacity: 0.95,
      });
      const rimLine = new THREE.Line(rimGeo, rimMat);
      rimLine.position.set(0, topY + 0.02, 0);
      group.add(rimLine);
    }

    // Biome-specific sculpted micro-terrain
    if (biome === 'lava') {
      // Rugged, imposing volcanic mountain with cascading magma rivers and contrasting stone facets
      const volBaseMat = new THREE.MeshStandardMaterial({
        color: 0x44403c,
        roughness: 0.85,
        flatShading: true,
      });
      const volSkirtMat = new THREE.MeshStandardMaterial({
        color: 0x292524,
        roughness: 0.9,
        flatShading: true,
      });
      const volSkirt = new THREE.Mesh(new THREE.CylinderGeometry(2.7, 3.6, 0.7, 9), volSkirtMat);
      volSkirt.position.set(0, topY + 0.35, 0);
      volSkirt.castShadow = true;
      volSkirt.receiveShadow = true;
      group.add(volSkirt);

      const volCone = new THREE.Mesh(new THREE.CylinderGeometry(1.5, 2.7, 2.2, 9), volBaseMat);
      volCone.position.set(0, topY + 0.7 + 1.1, 0);
      volCone.castShadow = true;
      volCone.receiveShadow = true;
      group.add(volCone);

      // Glowing incandescent magma rivers cascading down the mountain sides
      const riverMat = new THREE.MeshStandardMaterial({
        color: 0xff3b00,
        emissive: 0xff4500,
        emissiveIntensity: 2.8,
        roughness: 0.3,
        flatShading: true,
      });
      for (const angle of [0.55, 2.15, 3.75, 5.25]) {
        const river = new THREE.Mesh(new THREE.CylinderGeometry(0.12, 0.28, 2.3, 5), riverMat);
        const rx = Math.cos(angle) * 1.95;
        const rz = Math.sin(angle) * 1.95;
        river.position.set(rx, topY + 1.8, rz);
        river.rotation.z = Math.cos(angle) * 0.28;
        river.rotation.x = -Math.sin(angle) * 0.28;
        river.castShadow = true;
        group.add(river);
      }

      // Jagged crater rim horns/peaks in dark obsidian
      const rimPeakMat = new THREE.MeshStandardMaterial({
        color: 0x1c1917,
        roughness: 0.9,
        flatShading: true,
      });
      const rimRadius = 1.48;
      const numRimPeaks = 8;
      for (let i = 0; i < numRimPeaks; i++) {
        const angle = (i / numRimPeaks) * Math.PI * 2 + (i % 2) * 0.15;
        const rx = Math.cos(angle) * rimRadius;
        const rz = Math.sin(angle) * rimRadius;
        const ph = 0.55 + ((i * 3) % 4) * 0.12;
        const horn = new THREE.Mesh(new THREE.ConeGeometry(0.32, ph, 5), rimPeakMat);
        horn.position.set(rx, topY + 2.9 + ph / 2, rz);
        horn.rotation.z = Math.cos(angle) * 0.18;
        horn.rotation.x = -Math.sin(angle) * 0.18;
        horn.castShadow = true;
        group.add(horn);
      }

      // Boiling molten magma lake in the crater floor
      const magmaMat = new THREE.MeshStandardMaterial({
        color: 0xff3300,
        emissive: 0xff5500,
        emissiveIntensity: 3.0,
        roughness: 0.25,
      });
      const magmaMesh = new THREE.Mesh(new THREE.CircleGeometry(1.35, 12), magmaMat);
      magmaMesh.rotateX(-Math.PI / 2);
      magmaMesh.position.set(0, topY + 2.8, 0);
      group.add(magmaMesh);

      // Glowing incandescent yellow core
      const coreMat = new THREE.MeshStandardMaterial({
        color: 0xffaa00,
        emissive: 0xffea00,
        emissiveIntensity: 3.8,
        roughness: 0.15,
      });
      const coreMesh = new THREE.Mesh(new THREE.CircleGeometry(0.65, 8), coreMat);
      coreMesh.rotateX(-Math.PI / 2);
      coreMesh.position.set(0, topY + 2.82, 0);
      group.add(coreMesh);

      // Explosive point light inside the crater
      const vl = new THREE.PointLight(0xff4500, 2.5, 24, 1.8);
      vl.position.set(0, topY + 3.2, 0);
      group.add(vl);
      this.volcanoLights.push({ light: vl, baseIntensity: 2.5 });

      // Active Lava Bomb Eruption System
      this.setupVolcanoEruption(islandPos, topY + 2.9, vl);
    } else if (biome === 'desert') {
      // Oasis turquoise pool nestled in the sand
      const poolGeom = new THREE.CircleGeometry(1.25, 16);
      poolGeom.rotateX(-Math.PI / 2);
      const poolMat = new THREE.MeshStandardMaterial({
        color: 0x06b6d4,
        roughness: 0.1,
        metalness: 0.1,
        transparent: true,
        opacity: 0.88,
      });
      const poolMesh = new THREE.Mesh(poolGeom, poolMat);
      poolMesh.position.set(0.4, topY + 0.02, -0.4);
      group.add(poolMesh);
    } else if (biome === 'snow') {
      // Glacial ice crystals / spires jutting from the snow
      const iceMat = new THREE.MeshStandardMaterial({
        color: 0x7dd3fc,
        roughness: 0.12,
        metalness: 0.25,
        transparent: true,
        opacity: 0.82,
        flatShading: true,
      });
      for (const [ix, iz, ih] of [
        [-1.3, -0.9, 2.3],
        [1.2, 0.8, 1.7],
        [0.8, -1.2, 1.4],
      ]) {
        const ice = new THREE.Mesh(new THREE.ConeGeometry(0.65, ih, 5), iceMat);
        ice.position.set(ix, topY + ih / 2, iz);
        ice.castShadow = true;
        group.add(ice);
      }
    }

    // Mount Hero Landmark
    const peakHolder = new THREE.Group();
    peakHolder.position.set(0, topY, 0);
    group.add(peakHolder);
    this.buildProceduralHeroLandmark(
      biome,
      peakHolder,
      peakHolder.getWorldPosition(new THREE.Vector3()),
    );

    // Populate thematic nature & props
    this.populateOrganicIslandProps(group, biome, topY);

    // Coastal foam ring pulsing around the organic perimeter
    const foamGeo = new THREE.RingGeometry(islandBaseR * 1.05, islandBaseR * 1.35, 36);
    foamGeo.rotateX(-Math.PI / 2);
    const foamMat = new THREE.MeshBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0.42,
      side: THREE.DoubleSide,
      depthWrite: false,
    });
    const foamMesh = new THREE.Mesh(foamGeo, foamMat);
    foamMesh.position.set(0, 0.28, 0);
    group.add(foamMesh);
    this.coastalFoamRings.push({ mesh: foamMesh, baseScale: 1.0, phase: index * 0.9 });

    // Direction toward central navigation channel
    const channelTargetX = islandPos.x < 0 ? 1 : -1;
    const channelTargetZ = -islandPos.z * 0.4;
    const channelDist = Math.hypot(channelTargetX, channelTargetZ) || 1;
    const ncdX = channelTargetX / channelDist;
    const ncdZ = channelTargetZ / channelDist;
    const coastAngle = Math.atan2(ncdX, ncdZ);

    // Calculate exact organic coast radius at the pier's exit angle
    // In shape space (before rotateX(-PI/2)), shape angle is atan2(-Z, X)
    const coastShapeAngle = Math.atan2(-ncdZ, ncdX);
    const coastRadius = Archipelago3dService.getOrganicRadius(
      biome,
      islandBaseR,
      coastShapeAngle,
      index,
    );

    // Multi-point physical colliders conforming precisely to the organic shoreline
    this.islandColliders.push({ x: islandPos.x, z: islandPos.z, r: 2.6 });
    const numColliders = 16;
    for (let i = 0; i < numColliders; i++) {
      const a = (i / numColliders) * Math.PI * 2;
      const coastR = Archipelago3dService.getOrganicRadius(biome, islandBaseR, a, index);
      const ux = Math.cos(a);
      const uz = -Math.sin(a);
      const colDist = coastR * 0.76;
      const colR = Math.max(1.3, coastR * 0.3);
      this.islandColliders.push({
        x: islandPos.x + ux * colDist,
        z: islandPos.z + uz * colDist,
        r: colR,
      });
    }

    // Custom organic selection aura halo encircling the island contour
    const selectionGroup = new THREE.Group();
    selectionGroup.name = 'island-selection-halo';
    selectionGroup.visible = false;

    const ribbonGeo = Archipelago3dService.createOrganicRibbonGeometry(
      biome,
      islandBaseR,
      0.35,
      0.75,
      index,
    );
    const ribbonMat = new THREE.MeshBasicMaterial({
      color: SELECTION_GOLD,
      transparent: true,
      opacity: 0.95,
      side: THREE.DoubleSide,
      depthWrite: false,
    });
    const ribbon = new THREE.Mesh(ribbonGeo, ribbonMat);
    ribbon.position.y = 0.31;
    selectionGroup.add(ribbon);

    const glowGeo = Archipelago3dService.createOrganicRibbonGeometry(
      biome,
      islandBaseR,
      0.2,
      1.15,
      index,
    );
    const glowMat = new THREE.MeshBasicMaterial({
      color: SELECTION_GOLD,
      transparent: true,
      opacity: 0.42,
      side: THREE.DoubleSide,
      blending: THREE.AdditiveBlending,
      depthWrite: false,
    });
    const glow = new THREE.Mesh(glowGeo, glowMat);
    glow.position.y = 0.305;
    selectionGroup.add(glow);

    addSelectionAura(selectionGroup, islandBaseR, angle =>
      Archipelago3dService.getOrganicRadius(biome, islandBaseR, -angle, index),
    );
    group.add(selectionGroup);

    // Initial safe coastal approach, facing the island
    const approachWorldX = islandPos.x + ncdX * (coastRadius * 1.06 + 2.2);
    const approachWorldZ = islandPos.z + ncdZ * (coastRadius * 1.06 + 2.2);

    return {
      approachWorldX,
      approachWorldZ,
      approachHeading: coastAngle + Math.PI,
      selectionGroup,
    };
  }

  // -------------------------------------------------------------
  // Thematic Organic Island Props Distribution
  // -------------------------------------------------------------
  private populateOrganicIslandProps(group: THREE.Group, biome: Biome, topY: number): void {
    if (biome === 'meadow') {
      this.addKenneyPine(group, -1.8, topY, -1.2, 1.2);
      this.addKenneyPine(group, 1.8, topY, 1.1, 1.0);
      this.addKenneyRoundTree(group, -1.4, topY, 1.4, 1.1);
    } else if (biome === 'desert') {
      this.addKenneyPalm(group, -1.5, topY, -1.2, 1.1);
      this.addKenneyPalm(group, 1.6, topY, 1.1, 0.95);
    } else if (biome === 'pirate') {
      this.addKenneyPalm(group, -1.6, topY, -1.0, 1.2);
      this.addKenneyPalm(group, 1.7, topY, 0.8, 1.05);
      this.addKenneyPalm(group, -0.6, topY, 1.8, 0.9);
    } else if (biome === 'snow') {
      this.addKenneyPine(group, -1.8, topY, 1.0, 1.15, true);
      this.addKenneyPine(group, 1.6, topY, -1.2, 0.95, true);
    } else if (biome === 'japan') {
      // 1. Serene Zen Garden Reflection Pond (Koi pond)
      const pondGeo = new THREE.CircleGeometry(0.85, 20);
      pondGeo.rotateX(-Math.PI / 2);
      const pondMat = new THREE.MeshStandardMaterial({
        color: 0x06b6d4,
        roughness: 0.15,
        metalness: 0.2,
        transparent: true,
        opacity: 0.88,
      });
      const pond = new THREE.Mesh(pondGeo, pondMat);
      pond.position.set(1.1, topY + 0.02, -0.6);
      group.add(pond);

      // Pond stone rim
      const pondRimGeo = new THREE.RingGeometry(0.82, 0.96, 20);
      pondRimGeo.rotateX(-Math.PI / 2);
      const pondRimMat = new THREE.MeshStandardMaterial({
        color: 0x64748b,
        roughness: 0.9,
        flatShading: true,
      });
      const pondRim = new THREE.Mesh(pondRimGeo, pondRimMat);
      pondRim.position.set(1.1, topY + 0.03, -0.6);
      group.add(pondRim);

      // 2. Traditional Curved Vermilion Wooden Bridge (Taiko-bashi) across the pond edge
      const bridgeGroup = new THREE.Group();
      bridgeGroup.position.set(1.1, topY + 0.08, -0.6);
      const bridgeArch = new THREE.Mesh(
        new THREE.TorusGeometry(0.7, 0.07, 6, 12, Math.PI * 0.7),
        new THREE.MeshStandardMaterial({ color: 0xdc2626, roughness: 0.5, flatShading: true }),
      );
      bridgeArch.rotation.z = Math.PI * 0.15;
      bridgeArch.rotation.y = 0.4;
      bridgeArch.castShadow = true;
      bridgeGroup.add(bridgeArch);
      group.add(bridgeGroup);

      // 3. Cherry / Plum Blossom Trees (Sakura)
      const trunkMat = new THREE.MeshStandardMaterial({ color: 0x4a3728, roughness: 0.9 });
      const sakuraMat1 = new THREE.MeshStandardMaterial({
        color: 0xf43f5e,
        roughness: 0.6,
        flatShading: true,
      });
      const sakuraMat2 = new THREE.MeshStandardMaterial({
        color: 0xfb7185,
        roughness: 0.6,
        flatShading: true,
      });

      // Main sakura tree near the panda
      const trunk1 = new THREE.Mesh(new THREE.CylinderGeometry(0.09, 0.14, 1.2, 6), trunkMat);
      trunk1.position.set(-1.6, topY + 0.6, -1.0);
      trunk1.castShadow = true;
      group.add(trunk1);
      const foliage1 = new THREE.Mesh(new THREE.DodecahedronGeometry(0.78, 0), sakuraMat1);
      foliage1.position.set(-1.6, topY + 1.45, -1.0);
      foliage1.castShadow = true;
      group.add(foliage1);

      // Second smaller sakura tree on the eastern cliff
      const trunk2 = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.11, 0.9, 6), trunkMat);
      trunk2.position.set(1.7, topY + 0.45, 0.8);
      trunk2.castShadow = true;
      group.add(trunk2);
      const foliage2 = new THREE.Mesh(new THREE.DodecahedronGeometry(0.55, 0), sakuraMat2);
      foliage2.position.set(1.7, topY + 1.05, 0.8);
      foliage2.castShadow = true;
      group.add(foliage2);

      // 4. Authentic Stone Tōrō Lanterns with Warm Paper Light
      const lanternMat = new THREE.MeshStandardMaterial({
        color: 0x9ca3af,
        roughness: 0.85,
        flatShading: true,
      });
      const glowWindowMat = new THREE.MeshBasicMaterial({ color: 0xffedd5 });

      for (const [lx, lz] of [
        [-0.8, 1.3],
        [0.8, 1.3],
        [1.8, -0.2],
      ]) {
        const lGroup = new THREE.Group();
        lGroup.position.set(lx, topY, lz);

        // Pedestal
        const base = new THREE.Mesh(new THREE.BoxGeometry(0.3, 0.15, 0.3), lanternMat);
        base.position.y = 0.075;
        base.castShadow = true;
        lGroup.add(base);

        // Shaft
        const shaft = new THREE.Mesh(new THREE.CylinderGeometry(0.08, 0.09, 0.3, 6), lanternMat);
        shaft.position.y = 0.28;
        lGroup.add(shaft);

        // Light box with glowing window
        const lightBox = new THREE.Mesh(new THREE.BoxGeometry(0.24, 0.2, 0.24), glowWindowMat);
        lightBox.position.y = 0.48;
        lGroup.add(lightBox);

        // Pagoda style stone roof
        const roof = new THREE.Mesh(new THREE.ConeGeometry(0.32, 0.18, 4), lanternMat);
        roof.position.y = 0.65;
        roof.rotation.y = Math.PI / 4;
        roof.castShadow = true;
        lGroup.add(roof);

        group.add(lGroup);
      }

      // 5. Zen Garden Stepping Stones (Tobi-ishi) connecting Torii to Pagoda
      const stoneMat = new THREE.MeshStandardMaterial({
        color: 0x64748b,
        roughness: 0.9,
        flatShading: true,
      });
      for (const [sx, sz, sr] of [
        [0.0, 1.1, 0.22],
        [-0.1, 0.65, 0.2],
        [0.05, 0.2, 0.24],
        [-0.05, -0.2, 0.22],
      ]) {
        const stone = new THREE.Mesh(new THREE.CylinderGeometry(sr, sr * 1.1, 0.06, 7), stoneMat);
        stone.position.set(sx, topY + 0.03, sz);
        stone.receiveShadow = true;
        group.add(stone);
      }
    } else if (biome === 'cemetery') {
      const graveMat = new THREE.MeshStandardMaterial({
        color: 0x9aa0ab,
        roughness: 0.9,
        flatShading: true,
      });
      for (const [dx, dz, h, tilt] of [
        [-1.6, -1.0, 0.6, 0.1],
        [1.5, 1.1, 0.5, -0.15],
        [1.3, -1.2, 0.45, 0.2],
      ]) {
        const grave = new THREE.Mesh(new THREE.BoxGeometry(0.36, h, 0.12), graveMat);
        grave.position.set(dx, topY + h / 2, dz);
        grave.rotation.z = tilt;
        grave.castShadow = true;
        group.add(grave);
      }
    } else if (biome === 'cyberpunk') {
      for (const [cx, cz] of [
        [-1.5, 1.2],
        [1.6, -1.1],
      ]) {
        const cube = new THREE.Mesh(
          new THREE.BoxGeometry(0.65, 0.65, 0.65),
          new THREE.MeshStandardMaterial({
            color: 0x180033,
            emissive: 0xff007f,
            emissiveIntensity: 0.8,
            flatShading: true,
          }),
        );
        cube.position.set(cx, topY + 0.35, cz);
        cube.rotation.y = 0.5;
        cube.castShadow = true;
        group.add(cube);
      }

      // Futuristic Flying Speeder Ships
      const chassisMat = new THREE.MeshStandardMaterial({
        color: 0x0f172a,
        metalness: 0.85,
        roughness: 0.25,
        flatShading: true,
      });
      const wingMat = new THREE.MeshStandardMaterial({
        color: 0x1e1b4b,
        emissive: 0x6366f1,
        emissiveIntensity: 0.6,
        flatShading: true,
      });
      const cockpitMat = new THREE.MeshStandardMaterial({
        color: 0x00f0ff,
        emissive: 0x00e5ff,
        emissiveIntensity: 1.2,
        roughness: 0.1,
      });
      const thrusterMatMagenta = new THREE.MeshBasicMaterial({ color: 0xff007f });
      const thrusterMatCyan = new THREE.MeshBasicMaterial({ color: 0x00f0ff });

      const shipConfigs = [
        { rX: 2.3, rZ: 1.9, altitude: 2.4, speed: 0.85, phase: 0.0 },
        { rX: 1.9, rZ: 2.5, altitude: 3.5, speed: -0.7, phase: 2.8 },
      ];

      for (const cfg of shipConfigs) {
        const ship = new THREE.Group();

        // Sleek aerodynamic nose / chassis
        const nose = new THREE.Mesh(new THREE.ConeGeometry(0.24, 0.95, 4), chassisMat);
        nose.rotation.x = Math.PI / 2;
        nose.castShadow = true;
        ship.add(nose);

        // Cockpit canopy
        const canopy = new THREE.Mesh(new THREE.BoxGeometry(0.15, 0.12, 0.3), cockpitMat);
        canopy.position.set(0, 0.09, -0.05);
        ship.add(canopy);

        // Swept delta wings
        const wings = new THREE.Mesh(new THREE.BoxGeometry(0.68, 0.03, 0.32), wingMat);
        wings.position.set(0, 0, -0.2);
        wings.castShadow = true;
        ship.add(wings);

        // Dual rear neon thruster jets
        const t1 = new THREE.Mesh(
          new THREE.CylinderGeometry(0.04, 0.05, 0.14, 6),
          thrusterMatMagenta,
        );
        t1.rotation.x = Math.PI / 2;
        t1.position.set(-0.11, 0, -0.48);
        ship.add(t1);

        const t2 = new THREE.Mesh(new THREE.CylinderGeometry(0.04, 0.05, 0.14, 6), thrusterMatCyan);
        t2.rotation.x = Math.PI / 2;
        t2.position.set(0.11, 0, -0.48);
        ship.add(t2);

        group.add(ship);
        this.cyberpunkShips.push({
          group: ship,
          baseX: 0,
          baseZ: 0,
          topY,
          rX: cfg.rX,
          rZ: cfg.rZ,
          altitude: cfg.altitude,
          speed: cfg.speed,
          angle: cfg.phase,
        });
      }
    } else if (biome === 'zombie') {
      const drumMat = new THREE.MeshStandardMaterial({ color: 0x2f5d8a, flatShading: true });
      for (const [dx, dz] of [
        [-1.5, 1.0],
        [1.4, -1.2],
      ]) {
        const drum = new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.28, 0.65, 8), drumMat);
        drum.position.set(dx, topY + 0.32, dz);
        drum.castShadow = true;
        group.add(drum);
      }

      // Shambling Walking Zombies patrolling the island
      const skinMat = new THREE.MeshStandardMaterial({
        color: 0x4d7c0f,
        roughness: 0.9,
        flatShading: true,
      });
      const shirtMat = new THREE.MeshStandardMaterial({
        color: 0x1e3a5f,
        roughness: 0.85,
        flatShading: true,
      });
      const pantsMat = new THREE.MeshStandardMaterial({
        color: 0x27272a,
        roughness: 0.9,
        flatShading: true,
      });
      const eyeMat = new THREE.MeshBasicMaterial({ color: 0xfef08a });

      const zombieConfigs = [
        { rX: 1.8, rZ: 1.2, speed: 0.45, phase: 0.0 },
        { rX: 1.3, rZ: 1.7, speed: -0.4, phase: 2.1 },
        { rX: 2.1, rZ: 1.0, speed: 0.35, phase: 4.2 },
      ];

      for (const cfg of zombieConfigs) {
        const zRoot = new THREE.Group();
        zRoot.scale.setScalar(0.85);

        // Torso
        const torso = new THREE.Mesh(new THREE.BoxGeometry(0.36, 0.44, 0.22), shirtMat);
        torso.position.y = 0.58;
        torso.castShadow = true;
        zRoot.add(torso);

        // Head
        const head = new THREE.Mesh(new THREE.BoxGeometry(0.28, 0.28, 0.28), skinMat);
        head.position.y = 0.94;
        head.castShadow = true;
        zRoot.add(head);

        // Sunken eyes
        for (const ex of [-0.07, 0.07]) {
          const eye = new THREE.Mesh(new THREE.BoxGeometry(0.04, 0.04, 0.04), eyeMat);
          eye.position.set(ex, 0.96, 0.15);
          zRoot.add(eye);
        }

        // Outstretched undead arms (classic zombie reach)
        const armsGroup = new THREE.Group();
        armsGroup.position.set(0, 0.68, 0);
        for (const ax of [-0.22, 0.22]) {
          const arm = new THREE.Mesh(new THREE.BoxGeometry(0.1, 0.1, 0.38), skinMat);
          arm.position.set(ax, 0, 0.18);
          arm.castShadow = true;
          armsGroup.add(arm);
        }
        zRoot.add(armsGroup);

        // Shambling legs
        const leftLeg = new THREE.Mesh(new THREE.BoxGeometry(0.12, 0.36, 0.12), pantsMat);
        leftLeg.position.set(-0.1, 0.18, 0);
        leftLeg.castShadow = true;
        zRoot.add(leftLeg);

        const rightLeg = new THREE.Mesh(new THREE.BoxGeometry(0.12, 0.36, 0.12), pantsMat);
        rightLeg.position.set(0.1, 0.18, 0);
        rightLeg.castShadow = true;
        zRoot.add(rightLeg);

        group.add(zRoot);
        this.zombies.push({
          group: zRoot,
          baseX: 0,
          baseZ: 0,
          topY,
          rX: cfg.rX,
          rZ: cfg.rZ,
          speed: cfg.speed,
          angle: cfg.phase,
          phase: cfg.phase,
          leftLeg,
          rightLeg,
          arms: armsGroup,
        });
      }
    } else if (biome === 'space') {
      const moonRockMat = new THREE.MeshStandardMaterial({ color: 0x9ca3af, flatShading: true });
      for (const [dx, dz, r] of [
        [-1.6, -1.0, 0.45],
        [1.5, 1.2, 0.35],
      ]) {
        const rock = new THREE.Mesh(new THREE.DodecahedronGeometry(r, 0), moonRockMat);
        rock.position.set(dx, topY + r * 0.6, dz);
        rock.castShadow = true;
        group.add(rock);
      }
    }
  }

  // -------------------------------------------------------------
  // Active Volcano Eruption System (Shooting Ballistic Lava Bombs)
  // -------------------------------------------------------------
  private setupVolcanoEruption(
    islandPos: THREE.Vector3,
    topY: number,
    light: THREE.PointLight,
  ): void {
    const bombMat = new THREE.MeshStandardMaterial({
      color: 0x1f0e08,
      emissive: 0xff3b00,
      emissiveIntensity: 3.0,
      roughness: 0.5,
      flatShading: true,
    });
    const bombGeo = new THREE.DodecahedronGeometry(0.16, 0);
    const bombs: LavaBomb[] = [];
    for (let i = 0; i < 12; i++) {
      const mesh = new THREE.Mesh(bombGeo, bombMat);
      mesh.visible = false;
      mesh.castShadow = true;
      this.scene.add(mesh);
      bombs.push({
        mesh,
        active: false,
        vx: 0,
        vy: 0,
        vz: 0,
        rotX: 0,
        rotY: 0,
      });
    }

    this.volcanoEruptions.push({
      center: islandPos.clone(),
      topY,
      timer: 0.5,
      nextBurst: 2.0,
      light,
      bombs,
    });
  }

  // -------------------------------------------------------------
  // -------------------------------------------------------------
  // Sky-blue Selection Aura Halo Encircling Active Island
  // -------------------------------------------------------------
  private setupQuestBeacon(): void {
    if (this.questBeaconLight) {
      this.scene?.remove(this.questBeaconLight);
      this.questBeaconLight = undefined;
    }

    // Subtle sky-blue beacon light at water level
    const auraLight = new THREE.PointLight(SELECTION_GOLD, 1.2, 12, 1.8);
    auraLight.position.set(0, 0.6, 0);
    this.scene.add(auraLight);
    this.questBeaconLight = auraLight;

    this.updateQuestBeaconPosition();
  }

  /** Selection follows coastal proximity independently of unlock celebrations. */
  setSelectedSection(sectionId: string | null): void {
    this.selectedSectionId = sectionId;
    this.updateQuestBeaconPosition();
  }

  private updateQuestBeaconPosition(): void {
    const active = this.islands.find(isl => isl.id === this.selectedSectionId);
    for (const isl of this.islands) {
      if (isl.selectionGroup) {
        isl.selectionGroup.visible = isl.id === active?.id;
      }
    }
    if (active && this.questBeaconLight) {
      this.questBeaconLight.position.set(active.x, 0.6, active.z);
      this.questBeaconLight.visible = true;
    } else if (this.questBeaconLight) {
      this.questBeaconLight.visible = false;
    }
  }

  // -------------------------------------------------------------
  // Particle Systems for Biomes (Sakura, Snow, Lava)
  // -------------------------------------------------------------
  private createSakuraParticles(center: THREE.Vector3): void {
    if (this.sakuraPoints) return;
    const count = 35;
    const geo = new THREE.BufferGeometry();
    const positions = new Float32Array(count * 3);
    const origY = new Float32Array(count);

    for (let i = 0; i < count; i++) {
      positions[i * 3] = center.x + (Math.random() - 0.5) * 4.5;
      origY[i] = 1.5 + Math.random() * 4.5;
      positions[i * 3 + 1] = origY[i];
      positions[i * 3 + 2] = center.z + (Math.random() - 0.5) * 4.5;
    }
    geo.setAttribute('position', new THREE.BufferAttribute(positions, 3));

    const mat = new THREE.PointsMaterial({
      color: 0xf472b6,
      size: 0.3,
      transparent: true,
      opacity: 0.85,
    });
    const points = new THREE.Points(geo, mat);
    this.scene.add(points);
    this.sakuraPoints = { points, origY };
  }

  private createSnowParticles(center: THREE.Vector3): void {
    if (this.snowPoints) return;
    const count = 40;
    const geo = new THREE.BufferGeometry();
    const positions = new Float32Array(count * 3);
    const origY = new Float32Array(count);

    for (let i = 0; i < count; i++) {
      positions[i * 3] = center.x + (Math.random() - 0.5) * 5.0;
      origY[i] = 2.0 + Math.random() * 5.0;
      positions[i * 3 + 1] = origY[i];
      positions[i * 3 + 2] = center.z + (Math.random() - 0.5) * 5.0;
    }
    geo.setAttribute('position', new THREE.BufferAttribute(positions, 3));

    const mat = new THREE.PointsMaterial({
      color: 0xe0f2fe,
      size: 0.25,
      transparent: true,
      opacity: 0.9,
    });
    const points = new THREE.Points(geo, mat);
    this.scene.add(points);
    this.snowPoints = { points, origY };
  }

  private createLavaParticles(center: THREE.Vector3): void {
    if (this.lavaPoints) return;
    const count = 30;
    const geo = new THREE.BufferGeometry();
    const positions = new Float32Array(count * 3);
    const origY = new Float32Array(count);

    for (let i = 0; i < count; i++) {
      positions[i * 3] = center.x + (Math.random() - 0.5) * 1.5;
      origY[i] = 2.0 + Math.random() * 3.5;
      positions[i * 3 + 1] = origY[i];
      positions[i * 3 + 2] = center.z + (Math.random() - 0.5) * 1.5;
    }
    geo.setAttribute('position', new THREE.BufferAttribute(positions, 3));

    const mat = new THREE.PointsMaterial({
      color: 0xf97316,
      size: 0.28,
      transparent: true,
      opacity: 0.95,
      blending: THREE.AdditiveBlending,
    });
    const points = new THREE.Points(geo, mat);
    this.scene.add(points);
    this.lavaPoints = { points, origY };
  }

  private spawnCemeteryGhosts(center: THREE.Vector3, topY: number): void {
    const ghostMat = new THREE.MeshStandardMaterial({
      color: 0x99f6e4,
      emissive: 0x14b8a6,
      emissiveIntensity: 1.4,
      transparent: true,
      opacity: 0.76,
      roughness: 0.2,
      flatShading: true,
    });
    const eyeMat = new THREE.MeshBasicMaterial({ color: 0x042f2e });

    const ghostConfigs = [
      { rX: 1.6, rZ: 1.3, baseY: topY + 1.4, speed: 0.65, phase: 0.0 },
      { rX: 1.2, rZ: 1.8, baseY: topY + 1.8, speed: -0.55, phase: 1.8 },
      { rX: 2.1, rZ: 1.1, baseY: topY + 2.1, speed: 0.5, phase: 3.4 },
      { rX: 1.4, rZ: 1.5, baseY: topY + 1.3, speed: -0.7, phase: 4.8 },
    ];

    for (let i = 0; i < ghostConfigs.length; i++) {
      const cfg = ghostConfigs[i];
      const ghostGroup = new THREE.Group();

      // Rounded ghost head
      const head = new THREE.Mesh(new THREE.SphereGeometry(0.24, 8, 8), ghostMat);
      head.position.y = 0.32;
      ghostGroup.add(head);

      // Flowing wavy ghost skirt/tail
      const skirt = new THREE.Mesh(new THREE.ConeGeometry(0.24, 0.46, 8), ghostMat);
      skirt.rotation.x = Math.PI;
      skirt.position.y = 0.12;
      ghostGroup.add(skirt);

      // Hollow spooky eyes
      for (const ex of [-0.07, 0.07]) {
        const eye = new THREE.Mesh(new THREE.BoxGeometry(0.04, 0.07, 0.04), eyeMat);
        eye.position.set(ex, 0.34, 0.22);
        ghostGroup.add(eye);
      }

      let ghostLight: THREE.PointLight | undefined;
      if (i === 0) {
        ghostLight = new THREE.PointLight(0x2dd4bf, 1.4, 7, 2);
        ghostGroup.add(ghostLight);
      }

      ghostGroup.position.set(
        center.x + Math.cos(cfg.phase) * cfg.rX,
        cfg.baseY,
        center.z + Math.sin(cfg.phase) * cfg.rZ,
      );
      this.scene.add(ghostGroup);

      this.cemeteryGhosts.push({
        group: ghostGroup,
        light: ghostLight,
        baseX: center.x,
        baseZ: center.z,
        baseY: cfg.baseY,
        radiusX: cfg.rX,
        radiusZ: cfg.rZ,
        speed: cfg.speed,
        angle: cfg.phase,
        phase: cfg.phase,
      });
    }

    // Ghostly floating spirit wisps (floating ectoplasm particles)
    const count = 28;
    const geo = new THREE.BufferGeometry();
    const positions = new Float32Array(count * 3);
    const origY = new Float32Array(count);
    for (let i = 0; i < count; i++) {
      positions[i * 3] = center.x + (Math.random() - 0.5) * 3.4;
      origY[i] = topY + 0.3 + Math.random() * 2.4;
      positions[i * 3 + 1] = origY[i];
      positions[i * 3 + 2] = center.z + (Math.random() - 0.5) * 3.4;
    }
    geo.setAttribute('position', new THREE.BufferAttribute(positions, 3));
    const mat = new THREE.PointsMaterial({
      color: 0x5eead4,
      size: 0.32,
      transparent: true,
      opacity: 0.85,
      blending: THREE.AdditiveBlending,
    });
    const points = new THREE.Points(geo, mat);
    this.scene.add(points);
    this.cemeteryPoints = { points, origY, topY };
  }

  private createCampfire(): THREE.Group {
    const group = new THREE.Group();
    // Fire stones ring
    const ring = new THREE.Mesh(
      new THREE.TorusGeometry(0.3, 0.08, 6, 8),
      new THREE.MeshStandardMaterial({ color: 0x475569, roughness: 0.9 }),
    );
    ring.rotation.x = Math.PI / 2;
    ring.position.y = 0.05;
    group.add(ring);

    // Glowing flame mesh
    const flameGeo = new THREE.ConeGeometry(0.2, 0.45, 6);
    const flameMat = new THREE.MeshBasicMaterial({ color: 0xf97316 });
    const flame = new THREE.Mesh(flameGeo, flameMat);
    flame.position.y = 0.28;
    group.add(flame);

    // Warm flickering point light
    const fireLight = new THREE.PointLight(0xf97316, 2.0, 10, 2);
    fireLight.position.set(0, 0.4, 0);
    group.add(fireLight);

    this.survivorCampfires.push({ light: fireLight, flame, phase: Math.random() * Math.PI });
    return group;
  }

  private buildProceduralHeroLandmark(
    biome: Biome,
    holder: THREE.Group,
    worldPos: THREE.Vector3,
  ): void {
    const stone = new THREE.MeshStandardMaterial({
      color: 0x64748b,
      roughness: 0.8,
      flatShading: true,
    });
    const accent = new THREE.MeshStandardMaterial({
      color:
        biome === 'japan'
          ? 0xdc2626
          : biome === 'space'
            ? 0x38bdf8
            : biome === 'cemetery'
              ? 0x334155
              : biome === 'cyberpunk'
                ? 0xc026d3
                : biome === 'zombie'
                  ? 0x65a30d
                  : biome === 'snow'
                    ? 0xe0f2fe
                    : biome === 'desert'
                      ? 0x16a34a
                      : biome === 'pirate'
                        ? 0x854d0e
                        : 0xf59e0b,
      roughness: 0.65,
      flatShading: true,
    });

    if (biome === 'japan') this.createSakuraParticles(worldPos);
    if (biome === 'cemetery') this.spawnCemeteryGhosts(worldPos, 1.4);
    if (biome === 'snow') this.createSnowParticles(worldPos);
    if (biome === 'lava') this.createLavaParticles(worldPos);
    if (biome === 'zombie') holder.add(this.createCampfire());

    const platform = new THREE.Mesh(new THREE.CylinderGeometry(0.82, 1.05, 0.22, 8), stone);
    platform.position.y = 0.11;
    platform.castShadow = true;
    platform.receiveShadow = true;
    holder.add(platform);

    if (biome === 'space') {
      const dome = new THREE.Mesh(new THREE.SphereGeometry(0.62, 8, 6), accent);
      dome.scale.y = 0.72;
      dome.position.y = 0.62;
      holder.add(dome);
      const planetMaterial = new THREE.MeshStandardMaterial({ color: 0xfbbf24, roughness: 0.7 });
      for (const [radius, speed, angle, y] of [
        [1.75, 0.8, 0, 1.25],
        [2.15, -0.6, Math.PI, 1.6],
      ]) {
        const planet = new THREE.Group();
        const sphere = new THREE.Mesh(new THREE.SphereGeometry(0.16, 8, 6), planetMaterial);
        planet.add(sphere);
        holder.add(planet);
        this.spaceOrbiters.push({ group: planet, radius, speed, angle, y });
      }
      return;
    }

    if (biome === 'japan') {
      for (let level = 0; level < 3; level++) {
        const roof = new THREE.Mesh(
          new THREE.ConeGeometry(0.72 - level * 0.16, 0.24, 4),
          level === 1 ? stone : accent,
        );
        roof.position.y = 0.42 + level * 0.48;
        roof.rotation.y = Math.PI / 4;
        holder.add(roof);
      }
      return;
    }

    if (biome === 'cemetery' || biome === 'zombie' || biome === 'meadow') {
      const tower = new THREE.Mesh(new THREE.BoxGeometry(0.82, 1.15, 0.72), accent);
      tower.position.y = 0.78;
      tower.castShadow = true;
      holder.add(tower);
      const roof = new THREE.Mesh(new THREE.ConeGeometry(0.72, 0.58, 4), stone);
      roof.position.y = 1.62;
      roof.rotation.y = Math.PI / 4;
      holder.add(roof);
      return;
    }

    if (biome === 'cyberpunk') {
      const tower = new THREE.Mesh(new THREE.BoxGeometry(0.7, 1.55, 0.7), accent);
      tower.position.y = 0.88;
      tower.castShadow = true;
      holder.add(tower);
      return;
    }

    if (biome === 'desert') {
      const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.15, 0.2, 1.05, 6), accent);
      trunk.position.y = 0.65;
      holder.add(trunk);
      for (const side of [-1, 1]) {
        const arm = new THREE.Mesh(new THREE.CylinderGeometry(0.08, 0.1, 0.48, 5), accent);
        arm.position.set(side * 0.25, 0.58, 0);
        arm.rotation.z = side * -0.9;
        holder.add(arm);
      }
      return;
    }

    if (biome === 'snow') {
      const pine = new THREE.Mesh(new THREE.ConeGeometry(0.7, 1.35, 6), accent);
      pine.position.y = 0.86;
      holder.add(pine);
      return;
    }

    if (biome === 'pirate') {
      const chest = new THREE.Mesh(new THREE.BoxGeometry(0.72, 0.48, 0.52), accent);
      chest.position.y = 0.44;
      holder.add(chest);
    }
  }

  // -------------------------------------------------------------
  // Rustic Wooden Pier attached to the edge of a Hexagon (No X)
  // -------------------------------------------------------------

  private addKenneyPine(
    group: THREE.Group,
    x: number,
    y: number,
    z: number,
    scale = 1.0,
    snow = false,
  ): void {
    const pGroup = new THREE.Group();
    pGroup.position.set(x, y, z);
    pGroup.scale.set(scale, scale, scale);

    const trunk = new THREE.Mesh(
      new THREE.CylinderGeometry(0.08, 0.12, 0.65, 5),
      new THREE.MeshStandardMaterial({ color: 0x78350f, flatShading: true }),
    );
    trunk.position.y = 0.32;
    trunk.castShadow = true;
    pGroup.add(trunk);

    const leafMat = new THREE.MeshStandardMaterial({
      color: snow ? 0xe2e8f0 : 0x059669,
      flatShading: true,
    });
    for (let c = 0; c < 3; c++) {
      const cone = new THREE.Mesh(new THREE.ConeGeometry(0.65 - c * 0.15, 0.65, 6), leafMat);
      cone.position.y = 0.6 + c * 0.42;
      cone.castShadow = true;
      pGroup.add(cone);
    }
    group.add(pGroup);
  }

  private addKenneyRoundTree(
    group: THREE.Group,
    x: number,
    y: number,
    z: number,
    scale = 1.0,
  ): void {
    const tGroup = new THREE.Group();
    tGroup.position.set(x, y, z);
    tGroup.scale.set(scale, scale, scale);

    const trunk = new THREE.Mesh(
      new THREE.CylinderGeometry(0.08, 0.12, 0.75, 5),
      new THREE.MeshStandardMaterial({ color: 0x78350f, flatShading: true }),
    );
    trunk.position.y = 0.38;
    tGroup.add(trunk);

    const foliage = new THREE.Mesh(
      new THREE.DodecahedronGeometry(0.6, 0),
      new THREE.MeshStandardMaterial({ color: 0x10b981, flatShading: true }),
    );
    foliage.position.y = 0.95;
    foliage.castShadow = true;
    tGroup.add(foliage);

    group.add(tGroup);
  }

  private addKenneyPalm(group: THREE.Group, x: number, y: number, z: number, scale = 1.0): void {
    const pGroup = new THREE.Group();
    pGroup.position.set(x, y, z);
    pGroup.scale.set(scale, scale, scale);

    const trunkMat = new THREE.MeshStandardMaterial({ color: 0xa16207, flatShading: true });
    for (let s = 0; s < 4; s++) {
      const seg = new THREE.Mesh(
        new THREE.CylinderGeometry(0.11 - s * 0.015, 0.13 - s * 0.015, 0.42, 5),
        trunkMat,
      );
      seg.position.set(Math.sin(s * 0.3) * 0.07, 0.21 + s * 0.38, 0);
      seg.rotation.z = -0.07;
      pGroup.add(seg);
    }

    const frondMat = new THREE.MeshStandardMaterial({
      color: 0x65a30d,
      flatShading: true,
      side: THREE.DoubleSide,
    });
    for (let f = 0; f < 5; f++) {
      const angle = (f / 5) * Math.PI * 2;
      const frond = new THREE.Mesh(new THREE.ConeGeometry(0.32, 1.1, 3), frondMat);
      frond.position.set(Math.cos(angle) * 0.38, 1.7, Math.sin(angle) * 0.38);
      frond.rotation.z = Math.cos(angle) * 0.8;
      frond.rotation.x = Math.sin(angle) * 0.8;
      pGroup.add(frond);
    }
    group.add(pGroup);
  }

  // -------------------------------------------------------------
  // 3D Glowing Nautical Treasure Routes with Lantern Buoys & Kraken
  // -------------------------------------------------------------
  private setupTreasureRoutes(): void {
    // The route joins the units in order; a zone is reached from its unit, not from the route
    const units = this.islands.filter(island => !island.parentId);
    if (units.length < 2) return;

    const dashMat = new THREE.MeshStandardMaterial({
      color: 0xf59e0b,
      emissive: 0xd97706,
      emissiveIntensity: 0.85,
      roughness: 0.3,
      metalness: 0.5,
    });

    for (let i = 0; i < units.length - 1; i++) {
      const a = units[i];
      const b = units[i + 1];

      const start = new THREE.Vector3(a.approachX, 0.35, a.approachZ);
      const end = new THREE.Vector3(b.approachX, 0.35, b.approachZ);
      const mid = new THREE.Vector3((start.x + end.x) / 2, 0.55, (start.z + end.z) / 2);

      const curve = new THREE.CatmullRomCurve3([start, mid, end]);
      const points = curve.getSpacedPoints(16);

      // 1. 3D Pill dashes along the route
      for (let p = 1; p < points.length - 1; p += 2) {
        const pt = points[p];
        const nextPt = points[p + 1] ?? points[p];
        const dashGeo = new THREE.CylinderGeometry(0.12, 0.12, 0.75, 8);
        dashGeo.rotateX(Math.PI / 2);
        const dash = new THREE.Mesh(dashGeo, dashMat);
        dash.position.copy(pt);
        dash.lookAt(nextPt);
        dash.castShadow = false;
        dash.receiveShadow = false;
        this.routesGroup.add(dash);
      }

      // 2. Floating Lantern Buoy at the route midpoint
      const buoyGroup = new THREE.Group();
      buoyGroup.position.set(mid.x, 0.28, mid.z);

      // Buoy red and white striped sphere
      const buoyBase = new THREE.Mesh(
        new THREE.SphereGeometry(0.38, 12, 8),
        new THREE.MeshStandardMaterial({ color: 0xef4444, roughness: 0.4 }),
      );
      buoyBase.position.y = 0.1;
      buoyBase.scale.set(1, 0.7, 1);
      buoyGroup.add(buoyBase);

      const buoyStripe = new THREE.Mesh(
        new THREE.CylinderGeometry(0.39, 0.39, 0.12, 12),
        new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.4 }),
      );
      buoyStripe.position.y = 0.1;
      buoyGroup.add(buoyStripe);

      // Amber glass lantern on top of the buoy
      const buoyLantern = new THREE.Mesh(
        new THREE.CylinderGeometry(0.15, 0.15, 0.3, 8),
        new THREE.MeshBasicMaterial({ color: 0xfbbf24 }),
      );
      buoyLantern.position.y = 0.4;
      buoyGroup.add(buoyLantern);

      // Warm beacon point light on the buoy
      const buoyLight = new THREE.PointLight(0xf59e0b, 1.2, 9, 2);
      buoyLight.position.set(0, 0.45, 0);
      buoyGroup.add(buoyLight);

      this.routesGroup.add(buoyGroup);
      this.lanternBuoys.push({
        group: buoyGroup,
        light: buoyLight,
        baseX: mid.x,
        baseZ: mid.z,
        phase: i * 1.3,
      });
    }

    // 3. Procedural Kraken tentacles emerging from the water near Pirate Island
    const pirateIsland =
      this.islands.find(isl => isl.biome === 'pirate') ?? this.islands[this.islands.length - 1];
    if (pirateIsland) {
      this.spawnKrakenTentacles(pirateIsland.x, pirateIsland.z);
    }
  }

  // -------------------------------------------------------------
  // Route of the units: start and goal, the order over the path and the fog of the locked ones
  // -------------------------------------------------------------

  /**
   * Marks where the route begins and ends: a pole with a flag and a lit lantern, green at the
   * start and gold at the goal, plus a label so the ends never depend on the colour alone.
   */
  private setupRouteEnds(): void {
    const units = this.islands.filter(island => !island.parentId);
    const first = units[0];
    const last = units[units.length - 1];
    if (!first || !last) return;
    if (!this.passages.previous) this.routesGroup.add(this.buildRouteEndMarker(first, 'start', 0));
    // A course with one unit starts and ends on the same island: the goal moves aside so both
    // markers stay visible.
    if (!this.passages.next)
      this.routesGroup.add(this.buildRouteEndMarker(last, 'goal', first === last ? 2.6 : 0));
  }

  private buildRouteEndMarker(
    island: Island3dNode,
    kind: 'start' | 'goal',
    offsetX: number,
  ): THREE.Group {
    const group = new THREE.Group();
    group.name = 'route-end';
    const color = kind === 'start' ? 0x22c55e : 0xfbbf24;
    group.position.set(island.approachX + offsetX, 0, island.approachZ);

    const pole = new THREE.Mesh(
      new THREE.CylinderGeometry(0.07, 0.07, 3.4, 8),
      new THREE.MeshStandardMaterial({ color: 0x3f2a16, roughness: 0.8 }),
    );
    pole.position.y = 1.7;
    group.add(pole);

    const flag = new THREE.Mesh(
      new THREE.PlaneGeometry(1.5, 0.9, 1, 1),
      new THREE.MeshStandardMaterial({
        color,
        emissive: color,
        emissiveIntensity: 0.45,
        side: THREE.DoubleSide,
        roughness: 0.5,
      }),
    );
    flag.position.set(0.78, 2.9, 0);
    group.add(flag);

    const lantern = new THREE.Mesh(
      new THREE.SphereGeometry(0.28, 12, 10),
      new THREE.MeshBasicMaterial({ color }),
    );
    lantern.position.y = 3.6;
    group.add(lantern);

    const label = new THREE.Sprite(
      new THREE.SpriteMaterial({
        map: Archipelago3dService.getRouteLabelTexture(
          this.i18n.t(kind === 'start' ? 'worldsPage.routeStart' : 'worldsPage.routeGoal'),
          kind === 'start' ? '#bbf7d0' : '#fde68a',
        ),
        transparent: true,
        depthTest: false,
        depthWrite: false,
      }),
    );
    // Above the fog and the island props: the ends of the route are always readable.
    label.renderOrder = 1001;
    label.scale.set(4.2, 1.4, 1);
    label.position.set(0, 4.6, 0);
    group.add(label);

    return group;
  }

  /**
   * Number of each island over the route: its place among the units, which the page numbers from 1
   * in the order the course list edits, so a deleted or added unit never leaves a gap.
   */
  private buildIslandOrderBadges(sections: ArchipelagoSection[]): void {
    sections.forEach((section, index) => {
      // Zones are small islands reached through a portal: the route numbers the units only.
      if (section.parentId) return;
      const island = this.islands[index];
      if (!island) return;
      const order = section.order ?? index + 1;
      const badge = new THREE.Sprite(
        new THREE.SpriteMaterial({
          map: Archipelago3dService.getOrderBadgeTexture(order),
          transparent: true,
          depthTest: false,
          depthWrite: false,
        }),
      );
      // Always drawn after the fog: the number and the state of a locked unit stay readable.
      badge.renderOrder = 1000;
      badge.scale.set(3.4, 3.4, 1);
      badge.position.set(island.x, 8.6, island.z);
      this.scene.add(badge);
      this.orderBadges.push(badge);
    });
  }

  /**
   * What a locked unit looks like on the map: its island greyed out and a golden padlock floating
   * over it. `updateSections` rebuilds it, so both leave the moment the unit unlocks.
   */
  private buildIslandLocks(sections: ArchipelagoSection[]): void {
    sections.forEach((section, index) => {
      if (!section.locked) return;
      const island = this.islands[index];
      if (!island) return;
      this.dimIsland(island);
      const group = Archipelago3dService.buildPadlock();
      group.position.set(island.x, 5.8, island.z);
      this.scene.add(group);
      this.islandPadlocks.push({ group, baseY: 5.8, phase: index * 1.7 });
    });
  }

  /**
   * Greys out an island: its meshes get their own copy of the material, which loses most of its
   * colour and darkness, so the models other islands share are not touched. The ring of the
   * selection keeps its colour.
   */
  private dimIsland(island: Island3dNode): void {
    const dim = (material: THREE.Material): THREE.Material => {
      const copy = Archipelago3dService.dimmedMaterial(material);
      this.dimmedMaterials.push(copy);
      return copy;
    };
    island.group.traverse((object): void => {
      const mesh = object as THREE.Mesh;
      if (!mesh.isMesh) return;
      for (let up: THREE.Object3D | null = object; up; up = up.parent) {
        if (up === island.selectionGroup) return;
      }
      mesh.material = Array.isArray(mesh.material) ? mesh.material.map(dim) : dim(mesh.material);
    });
  }

  /** A copy of a material that is mostly grey and darker, whatever its colour or texture. */
  private static dimmedMaterial(material: THREE.Material): THREE.Material {
    const copy = material.clone();
    if ((copy as THREE.MeshStandardMaterial).emissive) {
      (copy as THREE.MeshStandardMaterial).emissive.setScalar(0);
    }
    copy.onBeforeCompile = (shader): void => {
      shader.fragmentShader = shader.fragmentShader.replace(
        '#include <color_fragment>',
        `#include <color_fragment>
        float lockedGrey = dot(diffuseColor.rgb, vec3(0.299, 0.587, 0.114));
        diffuseColor.rgb = mix(vec3(lockedGrey), diffuseColor.rgb, 0.1) * 0.6;`,
      );
    };
    copy.customProgramCacheKey = (): string => 'island-dimmed';
    copy.needsUpdate = true;
    return copy;
  }

  /** The golden padlock that floats over a locked island: a body, a steel shackle and a keyhole. */
  private static buildPadlock(): THREE.Group {
    const group = new THREE.Group();
    const gold = new THREE.MeshStandardMaterial({
      color: 0xf2b01e,
      metalness: 0.6,
      roughness: 0.3,
      emissive: 0x6a4200,
      emissiveIntensity: 0.3,
    });
    const steel = new THREE.MeshStandardMaterial({
      color: 0xdfe5ee,
      metalness: 0.85,
      roughness: 0.25,
    });
    const dark = new THREE.MeshStandardMaterial({ color: 0x2a1a05 });
    const part = (geometry: THREE.BufferGeometry, material: THREE.Material): THREE.Mesh => {
      const mesh = new THREE.Mesh(geometry, material);
      group.add(mesh);
      return mesh;
    };
    part(new THREE.BoxGeometry(1.1, 0.9, 0.5), gold);
    part(new THREE.BoxGeometry(1.2, 0.18, 0.56), gold).position.y = 0.4;
    part(new THREE.TorusGeometry(0.36, 0.1, 12, 24, Math.PI), steel).position.y = 0.45;
    for (const x of [-0.36, 0.36]) {
      part(new THREE.CylinderGeometry(0.1, 0.1, 0.25, 12), steel).position.set(x, 0.4, 0);
    }
    const hole = part(new THREE.CylinderGeometry(0.1, 0.1, 0.52, 12), dark);
    hole.rotation.x = Math.PI / 2;
    hole.position.y = 0.05;
    part(new THREE.BoxGeometry(0.1, 0.3, 0.52), dark).position.y = -0.15;
    group.scale.setScalar(1.25);
    return group;
  }

  /** Round badge with the unit number, cached per number (one texture per island, not per frame). */
  private static getOrderBadgeTexture(order: number): THREE.Texture {
    const cached = Archipelago3dService.orderBadgeTex.get(order);
    if (cached) return cached;

    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d')!;
    ctx.beginPath();
    ctx.arc(64, 64, 54, 0, Math.PI * 2);
    ctx.fillStyle = 'rgba(26, 18, 11, 0.92)';
    ctx.fill();
    ctx.lineWidth = 8;
    ctx.strokeStyle = '#fbbf24';
    ctx.stroke();
    ctx.fillStyle = '#fde68a';
    ctx.font = 'bold 62px system-ui, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(String(order), 64, 68);

    const texture = new THREE.CanvasTexture(c);
    Archipelago3dService.orderBadgeTex.set(order, texture);
    return texture;
  }

  /** Label of the route's ends, on a wide canvas so the word never shrinks to unreadable. */
  private static getRouteLabelTexture(text: string, color: string): THREE.Texture {
    const c = document.createElement('canvas');
    c.width = 512;
    c.height = 160;
    const ctx = c.getContext('2d')!;
    ctx.fillStyle = 'rgba(26, 18, 11, 0.86)';
    ctx.beginPath();
    // Older canvases have no roundRect: a plain rectangle keeps the label readable instead of
    // breaking the whole scene.
    if (typeof ctx.roundRect === 'function') ctx.roundRect(8, 24, 496, 112, 40);
    else ctx.rect(8, 24, 496, 112);
    ctx.fill();
    ctx.lineWidth = 6;
    ctx.strokeStyle = color;
    ctx.stroke();
    ctx.fillStyle = color;
    ctx.font = 'bold 58px system-ui, sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(text, 256, 82);
    return new THREE.CanvasTexture(c);
  }

  private spawnKrakenTentacles(islandX: number, islandZ: number): void {
    const tentacleConfigs = [
      { dx: 5.6, dz: 1.8, scale: 0.25, phase: 0.0, rotY: 0.6 },
      { dx: -4.8, dz: 3.6, scale: 0.23, phase: 1.8, rotY: 2.4 },
      { dx: -2.2, dz: -5.4, scale: 0.24, phase: 3.5, rotY: 4.2 },
    ];
    const tentacleMat = new THREE.MeshStandardMaterial({
      color: 0x7c3aed,
      roughness: 0.4,
      metalness: 0.1,
    });
    for (const cfg of tentacleConfigs) {
      const group = new THREE.Group();
      group.position.set(islandX + cfg.dx, 0.1, islandZ + cfg.dz);
      group.scale.setScalar(cfg.scale);
      group.rotation.y = cfg.rotY;
      for (let segment = 0; segment < 5; segment++) {
        const mesh = new THREE.Mesh(
          new THREE.CylinderGeometry(0.22 - segment * 0.03, 0.25 - segment * 0.03, 0.2, 8),
          tentacleMat,
        );
        mesh.position.set(Math.sin(segment * 0.4) * 0.08, 0.1 + segment * 0.18, 0);
        mesh.rotation.z = -0.15 * segment;
        mesh.castShadow = true;
        group.add(mesh);
      }
      this.scene.add(group);
      this.krakenTentacles.push({ group, baseY: 0.1, phase: cfg.phase });
    }
  }

  private async setupBoat(): Promise<void> {
    this.boatGroup = new THREE.Group();
    this.scene.add(this.boatGroup);

    // Procedural placeholder while the 3D GLB model finishes loading
    this.boatPlaceholder = this.createBoatPlaceholder();
    this.boatGroup.add(this.boatPlaceholder);

    // Load 3D model ship-large.glb (src/assets/roadmap/world-3d/Assets/Vehicles/ship-large.glb)
    await this.loadShipModel();
  }

  private createBoatPlaceholder(): THREE.Group {
    const holder = new THREE.Group();

    // Faceted noble wood hull
    const hullGeom = new THREE.BufferGeometry();
    const hullVertices = new Float32Array([
      0, -0.3, 1.9, 0.75, 0.45, 0.4, -0.75, 0.45, 0.4, 0, -0.3, 1.9, -0.75, 0.45, 0.4, 0, 0.5, 2.0,
      0, -0.3, 1.9, 0, 0.5, 2.0, 0.75, 0.45, 0.4, 0.65, 0.45, -1.5, -0.65, 0.45, -1.5, 0, -0.25,
      -1.4, 0, -0.25, -1.4, 0.65, 0.45, -1.5, 0.75, 0.45, 0.4, 0, -0.25, -1.4, -0.75, 0.45, 0.4,
      -0.65, 0.45, -1.5,
    ]);
    hullGeom.setAttribute('position', new THREE.BufferAttribute(hullVertices, 3));
    hullGeom.computeVertexNormals();

    const hullMat = new THREE.MeshStandardMaterial({
      color: 0x854d0e,
      roughness: 0.75,
      metalness: 0.1,
      flatShading: true,
      side: THREE.DoubleSide,
    });
    const hull = new THREE.Mesh(hullGeom, hullMat);
    hull.castShadow = true;
    holder.add(hull);

    // Noble wood inner deck
    const deckGeom = new THREE.BufferGeometry();
    const deckVertices = new Float32Array([
      0, 0.44, 2.0, -0.75, 0.44, 0.4, 0.75, 0.44, 0.4, -0.75, 0.44, 0.4, -0.65, 0.44, -1.5, 0.75,
      0.44, 0.4, 0.75, 0.44, 0.4, -0.65, 0.44, -1.5, 0.65, 0.44, -1.5,
    ]);
    deckGeom.setAttribute('position', new THREE.BufferAttribute(deckVertices, 3));
    deckGeom.computeVertexNormals();
    const deckMat = new THREE.MeshStandardMaterial({
      color: 0x6b3b14,
      roughness: 0.8,
      flatShading: true,
      side: THREE.DoubleSide,
    });
    const boatDeck = new THREE.Mesh(deckGeom, deckMat);
    boatDeck.receiveShadow = true;
    holder.add(boatDeck);

    // Mast
    const mastGeom = new THREE.CylinderGeometry(0.08, 0.11, 4.4, 6);
    const mastMat = new THREE.MeshStandardMaterial({ color: 0x451a03, roughness: 0.9 });
    const mast = new THREE.Mesh(mastGeom, mastMat);
    mast.position.set(0, 2.1, 0.15);
    mast.castShadow = true;
    holder.add(mast);

    // Main sail
    const sailMainGeom = new THREE.BufferGeometry();
    const sailVertices = new Float32Array([
      0, 4.2, 0.15, 0, 1.2, 0.15, 1.8, 1.4, 0.1, 0, 4.2, 0.15, 1.8, 1.4, 0.1, 0, 1.2, 0.15,
    ]);
    sailMainGeom.setAttribute('position', new THREE.BufferAttribute(sailVertices, 3));
    sailMainGeom.computeVertexNormals();

    const sailMat = new THREE.MeshStandardMaterial({
      color: 0xffffff,
      roughness: 0.9,
      side: THREE.DoubleSide,
      flatShading: true,
    });
    const sailMain = new THREE.Mesh(sailMainGeom, sailMat);
    sailMain.castShadow = true;
    holder.add(sailMain);

    // Jib / Bow sail
    const jibGeom = new THREE.BufferGeometry();
    const jibVertices = new Float32Array([
      0, 3.6, 0.2, 0, 1.1, 1.5, 0, 1.2, 0.2, 0, 3.6, 0.2, 0, 1.2, 0.2, 0, 1.1, 1.5,
    ]);
    jibGeom.setAttribute('position', new THREE.BufferAttribute(jibVertices, 3));
    jibGeom.computeVertexNormals();
    const jib = new THREE.Mesh(jibGeom, sailMat);
    jib.castShadow = true;
    holder.add(jib);

    // Pennant
    const pennant = new THREE.Mesh(
      new THREE.ConeGeometry(0.18, 0.75, 3),
      new THREE.MeshStandardMaterial({ color: 0xdc2626, flatShading: true }),
    );
    pennant.rotateZ(-Math.PI / 2);
    pennant.position.set(0.38, 4.3, 0.15);
    holder.add(pennant);

    return holder;
  }

  private async loadShipModel(): Promise<void> {
    // A current scene accepts the model even while its shaders are compiling. Generation
    // and boat identity, rather than animation readiness, discard loads after teardown/reinit.
    const sceneGen = this.sceneGen;
    const boatGroup = this.boatGroup;
    try {
      // Load or reuse the pirate fleet's specific colormap texture and 3D ship scene in parallel
      const [colormapTex, rawScene] = await Promise.all([
        (async (): Promise<THREE.Texture | null> => {
          if (Archipelago3dService.cachedColormapTex) {
            return Archipelago3dService.cachedColormapTex;
          }
          const textureLoader = new THREE.TextureLoader();
          const tex = await new Promise<THREE.Texture | null>(resolve => {
            textureLoader.load(
              '/assets/roadmap/world-3d/Assets/Vehicles/Textures/colormap.png',
              t => {
                t.colorSpace = THREE.SRGBColorSpace;
                t.flipY = false;
                resolve(t);
              },
              undefined,
              () => resolve(null),
            );
          });
          if (tex) {
            Archipelago3dService.cachedColormapTex = tex;
          }
          return tex;
        })(),
        (async (): Promise<THREE.Group | null> => {
          if (Archipelago3dService.cachedShipScene) {
            return Archipelago3dService.cachedShipScene;
          }
          const gltf = await this.loadGltfSafe(
            '/assets/roadmap/world-3d/Assets/Vehicles/ship-large.glb',
            '/assets/roadmap/world-3d/Assets/Vehicles/ship-large.glb',
          );
          if (gltf.scene) {
            Archipelago3dService.cachedShipScene = gltf.scene;
            return gltf.scene;
          }
          return null;
        })(),
      ]);
      if (sceneGen !== this.sceneGen || boatGroup !== this.boatGroup || !rawScene) return;

      const shipScene = this.cloneShipScene(rawScene);

      // Scale and position to align the waterline with the ocean
      shipScene.scale.setScalar(0.28);
      shipScene.position.set(0, -0.32, 0);

      shipScene.traverse((child: THREE.Object3D) => {
        if ((child as THREE.Mesh).isMesh) {
          const mesh = child as THREE.Mesh;
          mesh.castShadow = true;
          mesh.receiveShadow = true;
          mesh.frustumCulled = false;

          if (mesh.material) {
            const mats = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
            mats.forEach(m => {
              if (m instanceof THREE.MeshStandardMaterial) {
                if (colormapTex) {
                  m.map = colormapTex;
                } else if (m.map) {
                  m.map.colorSpace = THREE.SRGBColorSpace;
                  m.map.flipY = false;
                }
                m.side = THREE.DoubleSide;
                m.roughness = 0.85;
                m.metalness = 0.05;
                m.needsUpdate = true;
              }
            });
          }
        }
      });

      // Remove and free the procedural placeholder
      if (this.boatPlaceholder) {
        boatGroup.remove(this.boatPlaceholder);
        this.boatPlaceholder.traverse(c => {
          if ((c as THREE.Mesh).isMesh) {
            (c as THREE.Mesh).geometry?.dispose();
            const mat = (c as THREE.Mesh).material;
            if (Array.isArray(mat)) {
              mat.forEach(m => m.dispose());
            } else {
              mat?.dispose();
            }
          }
        });
        this.boatPlaceholder = null;
      }

      boatGroup.add(shipScene);
    } catch (err) {
      this.logger.warn(
        '[Archipelago3D] Could not load ship-large.glb, keeping the procedural boat:',
        err,
      );
    }
  }

  // -------------------------------------------------------------
  // Render and Animation Loop
  // -------------------------------------------------------------
  private loop = (time: number): void => {
    if (!this.running) return;

    const t = time * 0.001;
    const rawDt =
      this.lastFrameTime === null ? 0.016 : Math.min(0.05, (time - this.lastFrameTime) / 1000);
    this.lastFrameTime = time;
    const dt = Math.max(0, rawDt);
    const animDt = this.reducedMotion ? 0 : dt;

    // The zones' portals beat and draw sparks in (HU-58); still with reduced motion
    if (!this.reducedMotion) for (const portal of this.zonePortals) portal.update(t, dt);

    // 1. Crystalline Sea Wave Dynamics (Fluid physical movement and sun glints on crests)
    const pos = this.oceanGeom.attributes['position'] as THREE.BufferAttribute;
    const colAttr = this.oceanGeom.attributes['color'] as THREE.BufferAttribute;
    const colors = colAttr.array as Float32Array;

    if (this.oceanOrigPositions && this.oceanBaseColors && !this.reducedMotion) {
      for (let i = 0; i < pos.count; i++) {
        const ox = this.oceanOrigPositions[i * 3];
        const oz = this.oceanOrigPositions[i * 3 + 2];
        const { x, y, z, normHeight } = this.getGerstnerWave(ox, oz, t);
        pos.setXYZ(i, x, y, z);

        const idx = i * 3;
        const baseR = this.oceanBaseColors[idx];
        const baseG = this.oceanBaseColors[idx + 1];
        const baseB = this.oceanBaseColors[idx + 2];

        // Clean sun glint on the crests (never darkening the water troughs)
        if (normHeight > 0.8) {
          const glint = ((normHeight - 0.8) / 0.2) * 0.18;
          colors[idx] = Math.min(1.0, baseR + glint * 1.1);
          colors[idx + 1] = Math.min(1.0, baseG + glint * 0.9);
          colors[idx + 2] = Math.min(1.0, baseB + glint * 0.6);
        } else {
          colors[idx] = baseR;
          colors[idx + 1] = baseG;
          colors[idx + 2] = baseB;
        }
      }
      pos.needsUpdate = true;
      colAttr.needsUpdate = true;
      this.oceanGeom.computeVertexNormals();
    }

    if (!this.reducedMotion) {
      // 2. Fluffy Haze on the Edges (Floating, oscillating mist)
      for (const f of this.fogPuffs) {
        f.sprite.position.x = f.baseX + Math.sin(t * 0.3 + f.phase) * 0.8;
        f.sprite.position.y = f.baseY + Math.cos(t * 0.45 + f.phase) * 0.2;
        f.sprite.position.z = f.baseZ + Math.sin(t * 0.25 + f.phase) * 0.5;
        const s = f.baseScale * (1 + Math.sin(t * 0.5 + f.phase) * 0.05);
        f.sprite.scale.set(s * 1.35, s * 0.85, 1);
        f.sprite.material.rotation += f.rotSpeed * animDt;
      }

      // 2.1 The padlocks of the locked islands: a slow bob and a little sway. Reduced motion keeps
      // them still, never hides them.
      for (const lock of this.islandPadlocks) {
        lock.group.position.y = lock.baseY + Math.sin(t * 2 + lock.phase) * 0.18;
        lock.group.rotation.y = Math.sin(t * 0.9 + lock.phase) * 0.35;
      }

      // 3. Windmill blades
      for (const wm of this.windmills) {
        wm.blades.rotation.z += 0.42 * animDt;
      }

      // 4. Magma pulse on volcanoes
      for (const vl of this.volcanoLights) {
        vl.light.intensity = vl.baseIntensity + Math.sin(t * 1.5) * 0.5;
      }

      // 4.2 Brass Compass Rose oscillation
      if (this.compassGroup) {
        this.compassGroup.rotation.y = Math.sin(t * 0.5) * 0.08;
      }

      // 4.3 Lantern Buoys bobbing on waves
      for (const b of this.lanternBuoys) {
        const waveH = this.getWaveHeight(b.baseX, b.baseZ, t);
        b.group.position.y = 0.28 + waveH;
        b.group.rotation.z = Math.sin(t * 2.0 + b.phase) * 0.12;
        b.group.rotation.x = Math.cos(t * 1.8 + b.phase) * 0.12;
        b.light.intensity = 1.0 + Math.sin(t * 6.0 + b.phase) * 0.3;
      }

      // 4.4 Kraken Tentacles undulating in pirate waters
      for (const k of this.krakenTentacles) {
        k.group.rotation.z = Math.sin(t * 1.4 + k.phase) * 0.22;
        k.group.rotation.x = Math.cos(t * 1.1 + k.phase) * 0.15;
        k.group.position.y = k.baseY + Math.sin(t * 0.8 + k.phase) * 0.12;
      }

      // 4.5 Coastal Shoreline Foam breathing
      for (const foam of this.coastalFoamRings) {
        const s = foam.baseScale * (1.0 + Math.sin(t * 1.8 + foam.phase) * 0.08);
        foam.mesh.scale.set(s, 1, s);
        (foam.mesh.material as THREE.MeshBasicMaterial).opacity =
          0.4 + Math.sin(t * 1.8 + foam.phase) * 0.15;
      }

      // 4.8 Space Orbiting mini planets
      for (const orb of this.spaceOrbiters) {
        orb.angle += orb.speed * animDt;
        orb.group.position.x = Math.cos(orb.angle) * orb.radius;
        orb.group.position.z = Math.sin(orb.angle) * orb.radius;
        orb.group.position.y = orb.y + Math.sin(orb.angle * 2) * 0.2;
      }

      // 4.9 Cemetery floating ghosts and spectral spirit particles
      for (const g of this.cemeteryGhosts) {
        g.angle += g.speed * animDt;
        g.group.position.x = g.baseX + Math.cos(g.angle) * g.radiusX;
        g.group.position.z = g.baseZ + Math.sin(g.angle) * g.radiusZ;
        g.group.position.y = g.baseY + Math.sin(t * 2.8 + g.phase) * 0.28;
        g.group.rotation.y =
          Math.atan2(-Math.sin(g.angle) * g.radiusX, Math.cos(g.angle) * g.radiusZ) - Math.PI / 2;
        g.group.rotation.z = Math.sin(t * 3.2 + g.phase) * 0.18;
        g.group.rotation.x = Math.cos(t * 2.2 + g.phase) * 0.12;
      }
      if (this.cemeteryPoints) {
        const p = this.cemeteryPoints.points.geometry.attributes[
          'position'
        ] as THREE.BufferAttribute;
        for (let i = 0; i < p.count; i++) {
          let py = p.getY(i) + 0.9 * animDt;
          if (py > this.cemeteryPoints.topY + 3.2) py = this.cemeteryPoints.origY[i];
          p.setY(i, py);
          p.setX(i, p.getX(i) + Math.sin(t * 2.5 + i) * 0.006);
        }
        p.needsUpdate = true;
      }

      // 4.10 Shambling Zombies walking around Zombie Island
      for (const z of this.zombies) {
        z.angle += z.speed * animDt;
        z.group.position.x = Math.cos(z.angle) * z.rX;
        z.group.position.z = Math.sin(z.angle) * z.rZ;
        z.group.position.y = z.topY + 0.38 + Math.abs(Math.sin(t * 4.5 + z.phase)) * 0.08;
        z.group.rotation.y =
          Math.atan2(-Math.sin(z.angle) * z.rX, Math.cos(z.angle) * z.rZ) - Math.PI / 2;
        z.group.rotation.z = Math.sin(t * 4.5 + z.phase) * 0.14;
        z.group.rotation.x = 0.18 + Math.sin(t * 2.2 + z.phase) * 0.05;
        z.leftLeg.rotation.x = Math.sin(t * 4.5 + z.phase) * 0.35;
        z.rightLeg.rotation.x = -Math.sin(t * 4.5 + z.phase) * 0.35;
        z.arms.rotation.x = Math.sin(t * 2.2 + z.phase) * 0.1;
      }

      // 4.11 Cyberpunk Flying Speeder Ships soaring over Cyberpunk Island
      for (const s of this.cyberpunkShips) {
        s.angle += s.speed * animDt;
        s.group.position.x = Math.cos(s.angle) * s.rX;
        s.group.position.z = Math.sin(s.angle) * s.rZ;
        s.group.position.y = s.topY + s.altitude + Math.sin(s.angle * 2.5) * 0.32;
        s.group.rotation.y =
          Math.atan2(-Math.sin(s.angle) * s.rX, Math.cos(s.angle) * s.rZ) - Math.PI / 2;
        s.group.rotation.z = -Math.sin(s.angle) * 0.38;
        s.group.rotation.x = Math.cos(s.angle * 2.5) * 0.12;
      }

      // 4.12 Active Volcano Eruptions (shooting ballistic lava bombs into the sky)
      for (const erup of this.volcanoEruptions) {
        erup.timer += animDt;
        if (erup.timer >= erup.nextBurst) {
          erup.timer = 0;
          erup.nextBurst = 2.0 + Math.random() * 1.5;
          erup.light.intensity = 4.2;

          let launched = 0;
          for (const b of erup.bombs) {
            if (!b.active && launched < 5) {
              b.active = true;
              b.mesh.visible = true;
              b.mesh.position.set(
                erup.center.x + (Math.random() - 0.5) * 0.5,
                erup.topY + 0.1,
                erup.center.z + (Math.random() - 0.5) * 0.5,
              );
              b.vx = (Math.random() - 0.5) * 3.4;
              b.vy = 5.2 + Math.random() * 3.6;
              b.vz = (Math.random() - 0.5) * 3.4;
              b.rotX = (Math.random() - 0.5) * 12;
              b.rotY = (Math.random() - 0.5) * 12;
              launched++;
            }
          }
        } else {
          erup.light.intensity = Math.max(2.2, erup.light.intensity - animDt * 2.5);
        }

        for (const b of erup.bombs) {
          if (!b.active) continue;
          b.mesh.position.x += b.vx * animDt;
          b.mesh.position.y += b.vy * animDt;
          b.mesh.position.z += b.vz * animDt;
          b.vy -= 9.8 * animDt;
          b.mesh.rotation.x += b.rotX * animDt;
          b.mesh.rotation.y += b.rotY * animDt;

          if (b.mesh.position.y < 0.2) {
            b.active = false;
            b.mesh.visible = false;
          }
        }
      }

      // 4.13 Survivor campfire flicker
      for (const fire of this.survivorCampfires) {
        fire.light.intensity = 1.8 + Math.sin(t * 10 + fire.phase) * 0.6 + Math.cos(t * 17) * 0.3;
        const s = 1.0 + Math.sin(t * 14 + fire.phase) * 0.18;
        fire.flame.scale.set(s, 1.0 + Math.cos(t * 18) * 0.25, s);
      }

      // 4.12 Biome Particle Systems (Sakura, Snow, Lava)
      if (this.sakuraPoints) {
        const p = this.sakuraPoints.points.geometry.attributes['position'] as THREE.BufferAttribute;
        for (let i = 0; i < p.count; i++) {
          let py = p.getY(i) - 1.5 * animDt;
          if (py < 0.3) py = this.sakuraPoints.origY[i];
          p.setY(i, py);
        }
        p.needsUpdate = true;
      }
      if (this.snowPoints) {
        const p = this.snowPoints.points.geometry.attributes['position'] as THREE.BufferAttribute;
        for (let i = 0; i < p.count; i++) {
          let py = p.getY(i) - 2.1 * animDt;
          if (py < 0.3) py = this.snowPoints.origY[i];
          p.setY(i, py);
        }
        p.needsUpdate = true;
      }
      if (this.lavaPoints) {
        const p = this.lavaPoints.points.geometry.attributes['position'] as THREE.BufferAttribute;
        for (let i = 0; i < p.count; i++) {
          let py = p.getY(i) + 2.7 * animDt;
          if (py > 4.5) py = 1.6;
          p.setY(i, py);
        }
        p.needsUpdate = true;
      }
    }

    // 5. Smooth elevation and scale on hover over an island
    for (const group of this.islandGroups) {
      const isHovered = group.userData['sectionId'] === this.currentHoveredId;
      const targetScale = isHovered ? 1.06 : 1.0;
      const targetY = isHovered ? 0.45 : 0.0;
      group.scale.lerp(new THREE.Vector3(targetScale, targetScale, targetScale), 0.14);
      group.position.y += (targetY - group.position.y) * 0.14;
    }

    // 6. Marine and aerial fauna (Seagulls, Dolphins and a Whale with a water spout)
    if (!this.reducedMotion) {
      this.updateWildlife(t, animDt);
    }

    // 7. Nautical destination marker
    if (this.targetMarker.visible) {
      this.targetMarker.rotation.y += 1.5 * animDt;
      this.targetMarker.position.y =
        0.35 + this.getWaveHeight(this.targetMarker.position.x, this.targetMarker.position.z, t);
    }

    // 8. Physical navigation of the little boat over the swell. It moves by the real time since
    // the last frame (capped, so a background tab does not teleport it): on a slow machine the
    // trip to an island takes the same seconds instead of stretching with the frame rate.
    this.updateBoatNavigation(t, dt);

    // 9. V-shaped water wake
    for (const island of this.islands) {
      if (island.selectionGroup?.visible)
        animateSelectionAura(island.selectionGroup, t, this.reducedMotion);
    }
    this.updateWake(t);

    // 10. Unlock celebration ring (gold pulse around a just-unlocked island)
    this.updateUnlockCelebration(dt);

    // Keep the scene aligned with the local clock without allocating new Three.js colors per frame.
    this.updateAtmosphereForLocalTime();
    this.syncHoverLabel();
    this.renderer.render(this.scene, this.camera);
    this.animId = requestAnimationFrame(this.loop);
  };

  // -------------------------------------------------------------
  // Little Boat Movement with Physical Tilt from Waves
  // -------------------------------------------------------------
  private updateBoatNavigation(t: number, dt: number): void {
    if (this.mouseTarget) {
      this.isSailing = true;
      const dx = this.mouseTarget.x - this.boatPos.x;
      const dz = this.mouseTarget.z - this.boatPos.z;
      const dist = Math.hypot(dx, dz);

      if (dist > 1.2) {
        const targetHeading = Math.atan2(dx, dz);
        let diff = targetHeading - this.boatHeading;
        while (diff < -Math.PI) diff += Math.PI * 2;
        while (diff > Math.PI) diff -= Math.PI * 2;
        this.boatHeading += diff * this.frameEase(0.12, dt);

        const targetSpeed = Math.min(10.5, Math.max(2.0, dist * 0.85));
        this.boatSpeed += (targetSpeed - this.boatSpeed) * this.frameEase(0.08, dt);

        this.boatPos.x += Math.sin(this.boatHeading) * this.boatSpeed * dt;
        this.boatPos.z += Math.cos(this.boatHeading) * this.boatSpeed * dt;
      } else {
        this.boatSpeed *= 1 - this.frameEase(0.15, dt);
        if (this.boatSpeed < 0.1) {
          this.boatSpeed = 0;
          this.mouseTarget = null;
          this.targetMarker.visible = false;
          this.isSailing = false;
        }
      }
    } else if (this.autoPilotDestination && this.autoPilotPath.length > 0) {
      this.isSailing = true;
      const targetWp = this.autoPilotPath[this.autoPilotIndex];

      if (targetWp) {
        const dx = targetWp.x - this.boatPos.x;
        const dz = targetWp.z - this.boatPos.z;
        const distReal = Math.hypot(dx, dz);

        const targetHeading = Math.atan2(dx, dz);
        let diff = targetHeading - this.boatHeading;
        while (diff < -Math.PI) diff += Math.PI * 2;
        while (diff > Math.PI) diff -= Math.PI * 2;
        this.boatHeading += diff * this.frameEase(0.12, dt);

        const remainingToFinal = Math.hypot(
          this.autoPilotDestination.x - this.boatPos.x,
          this.autoPilotDestination.z - this.boatPos.z,
        );
        const desiredSpeed = Math.min(10.0, Math.max(2.0, remainingToFinal * 0.85));
        this.boatSpeed += (desiredSpeed - this.boatSpeed) * this.frameEase(0.08, dt);

        this.boatPos.x += Math.sin(this.boatHeading) * this.boatSpeed * dt;
        this.boatPos.z += Math.cos(this.boatHeading) * this.boatSpeed * dt;

        // Stop a stalled trip in the water; opening an island always needs explicit confirmation.
        this.autoPilotElapsed += dt;
        if (distReal < this.autoPilotBestDist - 0.5) {
          this.autoPilotBestDist = distReal;
          this.autoPilotStall = 0;
        } else {
          this.autoPilotStall += dt;
        }

        if (remainingToFinal < 0.65 || this.autoPilotElapsed > AUTOPILOT_MAX_SECONDS) {
          this.finishAutoPilot();
        } else if (
          distReal < (this.autoPilotIndex === this.autoPilotPath.length - 1 ? 0.65 : 1.1) ||
          this.autoPilotStall > AUTOPILOT_STALL_SECONDS
        ) {
          this.autoPilotStall = 0;
          this.autoPilotBestDist = Infinity; // new waypoint, new best distance
          this.autoPilotIndex++;
          if (this.autoPilotIndex >= this.autoPilotPath.length) this.finishAutoPilot();
        }
      } else {
        this.finishAutoPilot();
      }
    } else if (this.keys.forward || this.keys.backward || this.keys.left || this.keys.right) {
      this.isSailing = true;
      if (this.keys.left) this.boatHeading += 2.0 * dt;
      if (this.keys.right) this.boatHeading -= 2.0 * dt;

      if (this.keys.forward) {
        this.boatSpeed = Math.min(10.5, this.boatSpeed + 14 * dt);
      } else if (this.keys.backward) {
        this.boatSpeed = Math.max(-4, this.boatSpeed - 10 * dt);
      } else {
        this.boatSpeed *= 1 - this.frameEase(0.06, dt);
      }

      this.boatPos.x += Math.sin(this.boatHeading) * this.boatSpeed * dt;
      this.boatPos.z += Math.cos(this.boatHeading) * this.boatSpeed * dt;
    } else {
      this.boatSpeed = 0;
      this.isSailing = false;
    }

    this.boatPos.x = Math.max(-48, Math.min(48, this.boatPos.x));
    this.boatPos.z = Math.max(-33, Math.min(33, this.boatPos.z));

    // Physical collision resolution against islands (prevents the boat from penetrating or crossing land)
    this.resolveBoatCollisions();

    const passage = nearbyPassage(this.boatPos, this.passages.previous, this.passages.next);
    if (passage !== this.activePassage) {
      this.activePassage = passage;
      this.ngZone.run(() => this.callbacks?.onPassage?.(passage));
    }
    const islandId = passage ? null : nearbyIsland(this.boatPos, this.islands, this.nearbyId);
    if (islandId !== this.nearbyId) {
      this.nearbyId = islandId;
      this.setSelectedSection(islandId);
      this.ngZone.run(() => this.callbacks?.onNearby(islandId));
    }

    const waveH = this.getWaveHeight(this.boatPos.x, this.boatPos.z, t);
    const delta = 1.0;
    const waveHX = this.getWaveHeight(this.boatPos.x + delta, this.boatPos.z, t);
    const waveHZ = this.getWaveHeight(this.boatPos.x, this.boatPos.z + delta, t);
    const slopeX = (waveHX - waveH) / delta;
    const slopeZ = (waveHZ - waveH) / delta;

    const pitch = Math.max(
      -0.16,
      Math.min(0.16, -slopeZ * 0.35 + (this.boatSpeed > 0 ? -0.03 : 0)),
    );
    const roll = Math.max(-0.14, Math.min(0.14, -slopeX * 0.35));

    this.boatGroup.position.set(this.boatPos.x, 0.44 + waveH, this.boatPos.z);
    this.boatGroup.rotation.y = this.boatHeading;
    this.boatGroup.rotation.x = pitch;
    this.boatGroup.rotation.z = roll;

    const camTargetX = this.boatPos.x * 0.2;
    const camTargetZ = this.boatPos.z * 0.2;
    const baseCamY = 68;
    const baseCamZ = 62;
    this.camera.position.x += (camTargetX - this.camera.position.x) * 0.05;
    this.camera.position.y += (baseCamY - this.camera.position.y) * 0.08;
    this.camera.position.z += (baseCamZ + camTargetZ - this.camera.position.z) * 0.05;
    this.camera.lookAt(camTargetX, 0, camTargetZ);

    // An unlock celebration owns the framing while it lasts; the follow above takes over again
    // (smoothly, it is the same easing) the moment it ends.
    this.applyUnlockCamera(dt);
  }

  // -------------------------------------------------------------
  // V-shaped Water Wake
  // -------------------------------------------------------------
  private updateWake(t: number): void {
    if (Math.abs(this.boatSpeed) > 1.2 && t - this.lastWakeTime > 0.08) {
      this.lastWakeTime = t;

      for (const side of [-1, 1]) {
        const streakGeom = new THREE.PlaneGeometry(0.25, 1.1);
        streakGeom.rotateX(-Math.PI / 2);
        const streakMat = new THREE.MeshBasicMaterial({
          color: 0xffffff,
          transparent: true,
          opacity: 0.55,
          side: THREE.DoubleSide,
        });
        const streak = new THREE.Mesh(streakGeom, streakMat);
        const heading = this.boatHeading;
        const angle = heading + (side * Math.PI) / 6;
        streak.rotation.y = angle;

        const waveH = this.getWaveHeight(this.boatPos.x, this.boatPos.z, t);
        streak.position.set(
          this.boatPos.x - Math.sin(heading) * 1.5 + side * Math.cos(heading) * 0.55,
          0.29 + waveH,
          this.boatPos.z - Math.cos(heading) * 1.5 - side * Math.sin(heading) * 0.55,
        );

        this.wakeGroup.add(streak);
        this.wakeParticles.push({ mesh: streak, life: 0, maxLife: 0.85 });
      }
    }

    for (let i = this.wakeParticles.length - 1; i >= 0; i--) {
      const wp = this.wakeParticles[i];
      wp.life += 0.016;
      const progress = wp.life / wp.maxLife;

      if (progress >= 1.0) {
        this.wakeGroup.remove(wp.mesh);
        wp.mesh.geometry.dispose();
        (wp.mesh.material as THREE.Material).dispose();
        this.wakeParticles.splice(i, 1);
      } else {
        const scale = 1.0 + progress * 1.5;
        wp.mesh.scale.set(scale, 1, scale);
        (wp.mesh.material as THREE.MeshBasicMaterial).opacity = (1.0 - progress) * 0.55;
      }
    }
  }

  // -------------------------------------------------------------
  // Physical Collision Resolution of the Little Boat with the Islands
  // -------------------------------------------------------------
  private resolveBoatCollisions(): void {
    const boatRadius = 1.25;
    for (const col of this.islandColliders) {
      const dx = this.boatPos.x - col.x;
      const dz = this.boatPos.z - col.z;
      const minDist = col.r + boatRadius;
      const distSq = dx * dx + dz * dz;

      if (distSq < minDist * minDist && distSq > 0.0001) {
        const dist = Math.sqrt(distSq);
        const overlap = minDist - dist;
        const nx = dx / dist;
        const nz = dz / dist;

        // Gently push the boat out of the land
        this.boatPos.x += nx * overlap;
        this.boatPos.z += nz * overlap;

        // Tangential sliding: if it advanced head-on into the rock, dampen speed
        const hx = Math.sin(this.boatHeading);
        const hz = Math.cos(this.boatHeading);
        const forwardDotObstacle = hx * -nx + hz * -nz;
        if (forwardDotObstacle > 0) {
          this.boatSpeed *= Math.max(0, 1 - forwardDotObstacle * 0.75);
        }
      }
    }
  }

  /** Frees the geometries and materials of every mesh under `root`. */
  private disposeMeshes(root: THREE.Object3D): void {
    root.traverse(obj => {
      if (!(obj instanceof THREE.Mesh)) return;
      const mesh = obj as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
      mesh.geometry?.dispose();
      if (Array.isArray(mesh.material)) {
        mesh.material.forEach(m => m.dispose());
      } else {
        mesh.material?.dispose();
      }
    });
  }

  /** Clones GPU-owned ship resources so disposing one scene cannot invalidate the static GLTF cache. */
  private cloneShipScene(source: THREE.Group): THREE.Group {
    const clone = source.clone(true);
    clone.traverse(obj => {
      if (!(obj as THREE.Mesh).isMesh) return;
      const mesh = obj as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
      mesh.geometry = mesh.geometry.clone();
      mesh.material = Array.isArray(mesh.material)
        ? mesh.material.map(material => material.clone())
        : mesh.material.clone();
    });
    return clone;
  }

  private async loadGltfSafe(primaryUrl: string, fallbackUrl?: string): Promise<GLTF> {
    try {
      return await this.gltfLoader.loadAsync(primaryUrl);
    } catch (err) {
      if (fallbackUrl) {
        return await this.gltfLoader.loadAsync(fallbackUrl);
      }
      throw err;
    }
  }

  // -------------------------------------------------------------
  // Wildlife (seagulls, dolphins and whale)
  // -------------------------------------------------------------
  private setupWildlife(): void {
    this.wildlife?.dispose();
    this.wildlife = new ArchipelagoWildlife(this.scene, (x, z, t) => this.getWaveHeight(x, z, t));
    this.wildlife.setup();
  }

  private updateWildlife(t: number, dt: number): void {
    this.wildlife?.update(t, dt);
  }

  /** Read-only view for the specs that inspect the procedural fauna. */
  private get dolphins(): readonly Dolphin[] {
    return this.wildlife?.dolphins ?? [];
  }

  private get whale(): Whale | null {
    return this.wildlife?.whale ?? null;
  }

  // -------------------------------------------------------------
  // Sail toward an island coast or a section passage
  // -------------------------------------------------------------
  sailToward(sectionId: string): void {
    const target = this.islands.find(island => island.id === sectionId);
    if (!target) return;
    // Sample the collider shoreline and choose the nearest navigable coastal approach.
    const candidates = Array.from({ length: 32 }, (_, i) => {
      const angle = (i / 32) * Math.PI * 2;
      let radius = target.shoreline?.length ? 0 : target.radius + 2;
      // Intersect this radial ray with the expanded coast colliders. A bounding circle
      // leaves concave coasts too far away to trigger proximity on arrival.
      for (const col of target.shoreline ?? []) {
        const dx = col.x - target.x;
        const dz = col.z - target.z;
        const along = dx * Math.cos(angle) + dz * Math.sin(angle);
        const acrossSquared = Math.max(0, dx * dx + dz * dz - along * along);
        const expanded = col.r + 2;
        if (acrossSquared <= expanded * expanded) {
          radius = Math.max(radius, along + Math.sqrt(expanded * expanded - acrossSquared));
        }
      }
      return new THREE.Vector3(
        target.x + Math.cos(angle) * radius,
        0.44,
        target.z + Math.sin(angle) * radius,
      );
    }).filter(
      point =>
        Math.abs(point.x) <= 47 &&
        Math.abs(point.z) <= 32 &&
        this.islandColliders.every(
          col => Math.hypot(point.x - col.x, point.z - col.z) >= col.r + AUTOPILOT_CLEARANCE,
        ) &&
        nearbyIsland(point, [target], null) === target.id,
    );
    candidates.sort(
      (a, b) => a.distanceToSquared(this.boatPos) - b.distanceToSquared(this.boatPos),
    );
    const destination = candidates[0];
    if (!destination) return;
    this.navigateTo(destination);
  }

  private navigateTo(destination: THREE.Vector3): void {
    this.mouseTarget = null;
    this.targetMarker.visible = false;
    this.autoPilotElapsed = 0;
    this.autoPilotBestDist = Infinity;
    this.autoPilotStall = 0;
    const route = seaRoute(this.boatPos, destination, this.islandColliders, {
      clearance: AUTOPILOT_CLEARANCE,
      halfX: 47,
      halfZ: 32,
    });
    this.autoPilotDestination = destination;
    this.autoPilotPath = route.map(p => new THREE.Vector3(p.x, 0.44, p.z));
    this.autoPilotIndex = 0;
    this.isSailing = true;
  }

  private finishAutoPilot(): void {
    this.autoPilotDestination = null;
    this.autoPilotPath = [];
    this.boatSpeed = 0;
    this.isSailing = false;
  }

  setPassages(previous: boolean, next: boolean): void {
    if (this.passageGroup) {
      this.scene.remove(this.passageGroup);
      this.disposeObjectTree(this.passageGroup);
    }
    this.passages = { previous, next };
    // Global start/goal flags belong only to the first/last section.
    if (this.routesGroup) {
      for (const child of [...this.routesGroup.children]) {
        if (child.name !== 'route-end') continue;
        this.routesGroup.remove(child);
        this.disposeObjectTree(child);
      }
      this.setupRouteEnds();
    }
    this.activePassage = null;
    const group = new THREE.Group();
    group.name = 'archipelago-passages';
    for (const direction of ['previous', 'next'] as const) {
      if (!this.passages[direction]) continue;
      const shape = new THREE.Shape();
      shape.moveTo(-1, 2);
      shape.lineTo(1, 2);
      shape.lineTo(1, 0);
      shape.lineTo(2.5, 0);
      shape.lineTo(0, -3);
      shape.lineTo(-2.5, 0);
      shape.lineTo(-1, 0);
      shape.closePath();
      const arrow = new THREE.Mesh(
        new THREE.ExtrudeGeometry(shape, {
          depth: 0.45,
          bevelEnabled: true,
          bevelThickness: 0.12,
          bevelSize: 0.12,
          bevelSegments: 1,
          steps: 1,
        }),
        new THREE.MeshStandardMaterial({
          color: SELECTION_GOLD,
          emissive: SELECTION_GOLD,
          emissiveIntensity: 0.4,
          metalness: 0.55,
          roughness: 0.3,
        }),
      );
      arrow.rotation.x = Math.PI / 2;
      arrow.rotation.z = direction === 'next' ? 0 : Math.PI;
      arrow.position.set(0, 1.1, direction === 'next' ? -PASSAGE_Z : PASSAGE_Z);
      arrow.userData['passage'] = direction;
      group.add(arrow);
    }
    this.passageGroup = group;
    this.scene.add(group);
  }

  sailToPassage(direction: PassageDirection): void {
    if (!this.passages[direction]) return;
    this.navigateTo(new THREE.Vector3(0, 0.44, direction === 'next' ? -PASSAGE_Z : PASSAGE_Z));
  }

  placeAtPassage(direction: PassageDirection): void {
    this.autoPilotDestination = null;
    this.autoPilotPath = [];
    this.mouseTarget = null;
    this.boatSpeed = 0;
    this.keys = { forward: false, backward: false, left: false, right: false };
    // Outside the activation radius: arriving cannot immediately offer to go back.
    this.boatPos.set(0, 0.44, direction === 'next' ? -PASSAGE_Z + 7 : PASSAGE_Z - 7);
    this.boatHeading = direction === 'next' ? 0 : Math.PI;
    this.resolveBoatCollisions();
    this.boatGroup.position.copy(this.boatPos);
    this.nearbyId = null;
    this.activePassage = null;
    this.setSelectedSection(null);
  }

  /**
   * Per-frame smoothing factor `perFrame` (tuned at 60 fps) scaled to a frame of `dt` seconds,
   * so turning and speeding up feel the same at any frame rate.
   */
  private frameEase(perFrame: number, dt: number): number {
    return 1 - Math.pow(1 - perFrame, dt / 0.016);
  }

  // -------------------------------------------------------------
  // Mouse and Keyboard Event Handling
  // -------------------------------------------------------------
  private setupEvents(): void {
    window.addEventListener('keydown', this.onKeyDown);
    window.addEventListener('keyup', this.onKeyUp);

    this.canvas.addEventListener('pointerdown', this.onPointerDown);
    this.canvas.addEventListener('pointermove', this.onPointerMove);
    this.canvas.addEventListener('pointerleave', this.onPointerLeave);
    window.addEventListener('pointerup', this.onPointerUp);
  }

  private onKeyDown = (e: KeyboardEvent): void => {
    const tag = (e.target as HTMLElement | null)?.tagName;
    if (
      tag === 'INPUT' ||
      tag === 'TEXTAREA' ||
      tag === 'SELECT' ||
      (e.target instanceof Element && e.target.closest('[role="dialog"]'))
    )
      return;
    if (
      [
        'w',
        'W',
        's',
        'S',
        'a',
        'A',
        'd',
        'D',
        'ArrowUp',
        'ArrowDown',
        'ArrowLeft',
        'ArrowRight',
      ].includes(e.key)
    ) {
      e.preventDefault();
      if (!e.repeat && (this.autoPilotDestination || this.mouseTarget)) {
        this.finishAutoPilot();
        this.mouseTarget = null;
        this.targetMarker.visible = false;
      }
    }

    if (e.key === 'w' || e.key === 'W' || e.key === 'ArrowUp') this.keys.forward = true;
    if (e.key === 's' || e.key === 'S' || e.key === 'ArrowDown') this.keys.backward = true;
    if (e.key === 'a' || e.key === 'A' || e.key === 'ArrowLeft') this.keys.left = true;
    if (e.key === 'd' || e.key === 'D' || e.key === 'ArrowRight') this.keys.right = true;
  };

  private onKeyUp = (e: KeyboardEvent): void => {
    if (e.key === 'w' || e.key === 'W' || e.key === 'ArrowUp') this.keys.forward = false;
    if (e.key === 's' || e.key === 'S' || e.key === 'ArrowDown') this.keys.backward = false;
    if (e.key === 'a' || e.key === 'A' || e.key === 'ArrowLeft') this.keys.left = false;
    if (e.key === 'd' || e.key === 'D' || e.key === 'ArrowRight') this.keys.right = false;
  };

  private updateMouseCoords(e: PointerEvent): void {
    const rect = this.canvas.getBoundingClientRect();
    this.mouse.x = ((e.clientX - rect.left) / rect.width) * 2 - 1;
    this.mouse.y = -((e.clientY - rect.top) / rect.height) * 2 + 1;
    this.raycaster.setFromCamera(this.mouse, this.camera);
  }

  /**
   * Where the top of an island, in the middle of it, falls on the screen.
   * @param island the group of the island
   * @returns the point in client coordinates, or null when the island is behind the camera
   */
  private islandTopOnScreen(island: THREE.Object3D): { x: number; y: number } | null {
    // The anchor is measured once: the box of an island moves a little with everything that bobs
    // or sways on it, and the label would shake with it.
    let anchor = this.islandAnchors.get(island.uuid);
    if (!anchor) {
      const box = new THREE.Box3().setFromObject(island);
      if (box.isEmpty()) return null;
      anchor = new THREE.Vector3(
        (box.min.x + box.max.x) / 2,
        box.max.y,
        (box.min.z + box.max.z) / 2,
      );
      this.islandAnchors.set(island.uuid, anchor);
    }
    const point = anchor.clone().project(this.camera);
    if (point.z > 1) return null;
    const rect = this.canvas.getBoundingClientRect();
    return {
      x: rect.left + ((point.x + 1) / 2) * rect.width,
      y: rect.top + ((1 - point.y) / 2) * rect.height,
    };
  }

  /** Whether the boat is sailing (or being steered), so the camera is on the move. */
  private boatIsMoving(): boolean {
    return Math.abs(this.boatSpeed) > 0.3 || this.mouseTarget !== null;
  }

  /**
   * Keeps the label of the island under the cursor on its island while the camera moves: the
   * pointer events alone only tell it where the island was when the cursor last moved.
   */
  private syncHoverLabel(): void {
    const id = this.currentHoveredId;
    if (!id) return;
    // While the boat sails the label goes away: the camera is moving, and it would only shake.
    if (this.boatIsMoving()) {
      this.currentHoveredId = null;
      this.ngZone.run(() => {
        this.callbacks?.onHover?.(null, 0, 0);
      });
      return;
    }
    const group = this.islandGroups.find(candidate => candidate.userData['sectionId'] === id);
    const at = group ? this.islandTopOnScreen(group) : null;
    if (!at) return;
    if (Math.abs(at.x - this.hoverLabel.x) < 1 && Math.abs(at.y - this.hoverLabel.y) < 1) return;
    this.hoverLabel = at;
    this.ngZone.run(() => {
      this.callbacks?.onHover?.(id, at.x, at.y);
    });
  }

  private onPointerDown = (e: PointerEvent): void => {
    this.isPointerDown = true;
    this.updateMouseCoords(e);
    if (this.passageGroup) {
      const hits = this.raycaster.intersectObject(this.passageGroup, true);
      const direction = hits[0]?.object.userData['passage'] as PassageDirection | undefined;
      if (direction) {
        this.isPointerDown = false;
        this.sailToPassage(direction);
        return;
      }
    }

    const islandHits = this.raycaster.intersectObjects(this.islandGroups, true);
    if (islandHits.length > 0) {
      let obj: THREE.Object3D | null = islandHits[0].object;
      while (obj && !obj.userData['sectionId'] && obj.parent) {
        obj = obj.parent;
      }
      if (obj?.userData['sectionId']) {
        const id = obj.userData['sectionId'] as string;
        this.isPointerDown = false;
        this.ngZone.run(() => {
          this.callbacks?.onSelect(id);
        });
        return;
      }
    }

    // Anywhere but an island closes the unit's card (the boat still sails where the sea was hit)
    this.ngZone.run(() => this.callbacks?.onDeselect?.());

    const oceanHits = this.raycaster.intersectObject(this.oceanMesh, false);
    if (oceanHits.length > 0) {
      const hit = oceanHits[0].point;
      this.mouseTarget = new THREE.Vector3(hit.x, 0.44, hit.z);
      this.autoPilotDestination = null;
      this.autoPilotPath = [];

      this.targetMarker.position.set(hit.x, 0.35, hit.z);
      this.targetMarker.visible = true;
    }
  };

  private onPointerMove = (e: PointerEvent): void => {
    this.updateMouseCoords(e);

    if (this.isPointerDown) {
      const oceanHits = this.raycaster.intersectObject(this.oceanMesh, false);
      if (oceanHits.length > 0) {
        const hit = oceanHits[0].point;
        this.autoPilotDestination = null;
        this.autoPilotPath = [];
        this.mouseTarget = new THREE.Vector3(hit.x, 0.44, hit.z);
        this.targetMarker.position.set(hit.x, 0.35, hit.z);
        this.targetMarker.visible = true;
      }
    } else {
      const hits = this.raycaster.intersectObjects(this.islandGroups, true);
      let hoveredId: string | null = null;
      // The label sits over the middle of the island, not over the cursor.
      let labelX = e.clientX;
      let labelY = e.clientY;
      if (hits.length > 0) {
        let obj: THREE.Object3D | null = hits[0].object;
        while (obj && !obj.userData['sectionId'] && obj.parent) {
          obj = obj.parent;
        }
        if (obj?.userData['sectionId']) {
          hoveredId = obj.userData['sectionId'] as string;
          const top = this.islandTopOnScreen(obj);
          if (top) {
            labelX = top.x;
            labelY = top.y;
          }
        }
      }

      // No label while the boat sails: it comes back when the boat has stopped and the cursor moves.
      if (this.boatIsMoving()) hoveredId = null;

      this.canvas.style.cursor = hoveredId ? 'pointer' : 'crosshair';

      if (hoveredId !== this.currentHoveredId) {
        this.currentHoveredId = hoveredId;
        this.ngZone.run(() => {
          this.callbacks?.onHover?.(hoveredId, labelX, labelY);
        });
      } else if (hoveredId) {
        this.ngZone.run(() => {
          this.callbacks?.onHover?.(hoveredId, labelX, labelY);
        });
      }
    }
  };

  private onPointerLeave = (): void => {
    if (this.currentHoveredId !== null) {
      this.currentHoveredId = null;
      this.ngZone.run(() => {
        this.callbacks?.onHover?.(null, 0, 0);
      });
    }
  };

  private onPointerUp = (): void => {
    this.isPointerDown = false;
  };

  resize(w: number, h: number): void {
    if (!this.renderer || !this.camera) return;
    const aspect = w / (h || 1);
    this.camera.aspect = aspect;
    this.camera.fov = aspect < 1.3 ? 34 + (1.3 - aspect) * 16 : 34;
    this.camera.updateProjectionMatrix();
    this.renderer.setSize(w, h, false);
  }

  destroy(): void {
    this.running = false;
    this.selectedSectionId = null;
    this.sceneGen++;
    cancelAnimationFrame(this.initFrameId);
    cancelAnimationFrame(this.animId);
    this.initResolve?.();
    this.initResolve = undefined;

    // The ring goes with the scene; its callbacks never run after a teardown.
    this.unlockCelebration = null;
    this.unlockCamera = null;

    window.removeEventListener('keydown', this.onKeyDown);
    window.removeEventListener('keyup', this.onKeyUp);
    window.removeEventListener('pointerup', this.onPointerUp);
    if (this.canvas) {
      this.canvas.removeEventListener('pointerdown', this.onPointerDown);
      this.canvas.removeEventListener('pointermove', this.onPointerMove);
      this.canvas.removeEventListener('pointerleave', this.onPointerLeave);
    }

    this.clearSectionObjectsAndVfx();
    if (this.passageGroup) {
      this.disposeObjectTree(this.passageGroup);
      this.scene?.remove(this.passageGroup);
      this.passageGroup = null;
    }

    if (this.questBeaconLight) {
      this.scene?.remove(this.questBeaconLight);
      this.questBeaconLight = undefined;
    }
    this.compassGroup = undefined;

    this.wildlife?.dispose();
    this.wildlife = null;
    this.volcanoLights = [];
    this.islandColliders = [];
    this.oceanOrigPositions = null;
    this.oceanBaseColors = null;
    if (this.boatGroup) {
      this.disposeMeshes(this.boatGroup);
      this.boatGroup.clear();
      this.scene?.remove(this.boatGroup);
    }
    this.boatPlaceholder = null;

    releaseRenderer(this.renderer);
    if (this.scene) {
      this.scene.clear();
    }
  }
}
