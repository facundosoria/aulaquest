import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { I18nPort } from '../../../core/i18n';
import { FakeI18nPort } from '../../../core/i18n/i18n-testing';
import { LoggerService } from '../../../core/logger/logger.service';
import type { Biome } from '../domain/world-gen/world-gen';
import { Archipelago3dService, type ArchipelagoSection } from './archipelago-3d.service';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // The Angular test builder initializes this environment for the full suite.
}

interface ArchipelagoInternals {
  scene: THREE.Scene;
  cloneShipScene(source: THREE.Group): THREE.Group;
  disposeMeshes(root: THREE.Object3D): void;
  dolphins: {
    group: THREE.Group;
    progress: number;
    timer: number;
    submergedDuration: number;
  }[];
  whale: {
    group: THREE.Group;
    spoutGroup: THREE.Group;
    cycleTimer: number;
  } | null;
  buildHexCluster(
    group: THREE.Group,
    section: ArchipelagoSection,
    index: number,
    islandPos: THREE.Vector3,
  ): unknown;
  spawnKrakenTentacles(islandX: number, islandZ: number): void;
  setupWildlife(): void;
  updateWildlife(time: number, delta: number): void;
}

describe('Archipelago3dService asset loading', () => {
  let archipelago: ArchipelagoInternals;

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      providers: [
        Archipelago3dService,
        {
          provide: LoggerService,
          useValue: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() },
        },
        { provide: I18nPort, useValue: new FakeI18nPort() },
      ],
    });
    archipelago = TestBed.inject(Archipelago3dService) as unknown as ArchipelagoInternals;
    archipelago.scene = new THREE.Scene();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('clones cached ship geometry and materials before disposing an instance', () => {
    const sourceGeometry = new THREE.BoxGeometry();
    const sourceMaterial = new THREE.MeshStandardMaterial({ color: 0xffffff });
    const source = new THREE.Group();
    source.add(new THREE.Mesh(sourceGeometry, sourceMaterial));
    const geometryDispose = vi.spyOn(sourceGeometry, 'dispose');
    const materialDispose = vi.spyOn(sourceMaterial, 'dispose');

    const instance = archipelago.cloneShipScene(source);
    const instanceMesh = instance.children[0] as THREE.Mesh;
    expect(instanceMesh.geometry).not.toBe(sourceGeometry);
    expect(instanceMesh.material).not.toBe(sourceMaterial);

    archipelago.disposeMeshes(instance);

    expect(geometryDispose).not.toHaveBeenCalled();
    expect(materialDispose).not.toHaveBeenCalled();
  });

  it('builds biome island previews without requesting biome models', () => {
    const loadAsync = vi.spyOn(GLTFLoader.prototype, 'loadAsync');
    const biomes: Biome[] = [
      'meadow',
      'desert',
      'pirate',
      'snow',
      'japan',
      'space',
      'cemetery',
      'cyberpunk',
      'zombie',
      'lava',
    ];
    biomes.forEach((biome, index) => {
      archipelago.buildHexCluster(
        new THREE.Group(),
        {
          id: `${biome}-${index}`,
          title: biome,
          biome,
          attachments: 0,
          visited: 0,
          complete: false,
        },
        index,
        new THREE.Vector3(index * 10, 0, 0),
      );
    });

    expect(loadAsync).not.toHaveBeenCalled();
  });

  it('keeps archipelago wildlife procedural without downloading animal models', () => {
    const loadAsync = vi.spyOn(GLTFLoader.prototype, 'loadAsync');

    archipelago.setupWildlife();

    expect(loadAsync).not.toHaveBeenCalled();
    expect(archipelago.dolphins).toHaveLength(2);
    expect(archipelago.whale).not.toBeNull();
  });

  it('keeps procedural dolphins jumping and the whale spout animated', () => {
    archipelago.setupWildlife();
    const dolphin = archipelago.dolphins[0];
    const whale = archipelago.whale;
    expect(whale).not.toBeNull();
    if (!whale) throw new Error('Expected a procedural whale');

    dolphin.timer = dolphin.submergedDuration - 0.01;
    whale.cycleTimer = 11.95;
    archipelago.updateWildlife(1, 0.1);

    expect(dolphin.group.position.y).toBeGreaterThan(0.2);
    expect(whale.spoutGroup.visible).toBe(true);
  });

  it('builds pirate island tentacles procedurally without downloading the pirate model', () => {
    const loadAsync = vi.spyOn(GLTFLoader.prototype, 'loadAsync');

    archipelago.spawnKrakenTentacles(0, 0);

    expect(loadAsync).not.toHaveBeenCalled();
    expect(archipelago.scene.children).toHaveLength(3);
  });
  it.each<Biome>([
    'meadow',
    'snow',
    'lava',
    'japan',
    'space',
    'pirate',
    'cemetery',
    'cyberpunk',
    'zombie',
    'desert',
  ])('sails to a %s coast and selects it without opening a unit', biome => {
    const service = TestBed.inject(Archipelago3dService);
    const engine = service as unknown as {
      scene: THREE.Scene;
      camera: THREE.PerspectiveCamera;
      boatGroup: THREE.Group;
      boatPos: THREE.Vector3;
      targetMarker: THREE.Group;
      autoPilotDestination: THREE.Vector3;
      autoPilotElapsed: number;
      islandColliders: { x: number; z: number; r: number }[];
      callbacks: { onSelect: ReturnType<typeof vi.fn>; onNearby: ReturnType<typeof vi.fn> };
      islands: { id: string; x: number; z: number; selectionGroup: THREE.Group }[];
      buildHexClusterIslands(sections: ArchipelagoSection[]): void;
      updateBoatNavigation(time: number, delta: number): void;
    };
    engine.camera = new THREE.PerspectiveCamera();
    engine.boatGroup = new THREE.Group();
    engine.targetMarker = new THREE.Group();
    engine.boatPos.set(-20, 0.44, 0);
    engine.callbacks = { onSelect: vi.fn(), onNearby: vi.fn() };
    engine.buildHexClusterIslands([
      { id: 'u', title: 'Unit', biome, attachments: 0, visited: 0, complete: false },
    ]);
    service.sailToward('u');
    const destination = engine.autoPilotDestination?.clone();
    for (let frame = 0; frame < 1500; frame++) engine.updateBoatNavigation(frame / 60, 1 / 60);
    expect(
      engine.callbacks.onNearby,
      JSON.stringify({
        boat: engine.boatPos,
        destination,
        elapsed: engine.autoPilotElapsed,
        gap: Math.min(
          ...engine.islandColliders.map(
            c => Math.hypot(c.x - engine.boatPos.x, c.z - engine.boatPos.z) - c.r,
          ),
        ),
        islands: engine.islands.map(i => ({ x: i.x, z: i.z })),
      }),
    ).toHaveBeenCalledWith('u');
    expect(engine.callbacks.onSelect).not.toHaveBeenCalled();
    expect(engine.islands[0].selectionGroup.visible).toBe(true);
    expect(
      Math.hypot(engine.boatPos.x - engine.islands[0].x, engine.boatPos.z - engine.islands[0].z),
    ).toBeGreaterThan(5);
  });

  it('offers a passage at proximity and places arrivals outside its activation range', () => {
    const service = TestBed.inject(Archipelago3dService);
    const engine = service as unknown as {
      camera: THREE.PerspectiveCamera;
      boatGroup: THREE.Group;
      boatPos: THREE.Vector3;
      callbacks: { onNearby: ReturnType<typeof vi.fn>; onPassage: ReturnType<typeof vi.fn> };
      passageGroup: THREE.Group;
      updateBoatNavigation(time: number, delta: number): void;
    };
    engine.camera = new THREE.PerspectiveCamera();
    engine.boatGroup = new THREE.Group();
    engine.callbacks = { onNearby: vi.fn(), onPassage: vi.fn() };
    service.setPassages(false, true);
    expect(engine.passageGroup.children).toHaveLength(1);
    engine.boatPos.set(0, 0.44, -27);
    engine.updateBoatNavigation(0, 1 / 60);
    expect(engine.callbacks.onPassage).toHaveBeenCalledWith('next');
    service.placeAtPassage('previous');
    expect(engine.boatPos.z).toBe(20);
    engine.callbacks.onPassage.mockClear();
    engine.updateBoatNavigation(1, 1 / 60);
    expect(engine.callbacks.onPassage).not.toHaveBeenCalled();
    service.setPassages(true, false);
    expect(engine.passageGroup.children).toHaveLength(1);
  });
});

interface ArchipelagoPrivate {
  scene: THREE.Scene;
  renderer: THREE.WebGLRenderer | null;
  sceneGen: number;
  updateOceanBaseCoastalColors(): void;
  setupTreasureRoutes(): void;
  setupRouteEnds(): void;
  buildIslandOrderBadges(sections: unknown[]): void;
  buildIslandLocks(sections: unknown[]): void;
  setupBoat(): Promise<void>;
  setupWildlife(): void;
  setupEvents(): void;
  loop(): void;
  finishInitialization(
    sections: unknown[],
    initialUnitId: string | undefined,
    renderer: THREE.WebGLRenderer,
    scene: THREE.Scene,
    camera: THREE.PerspectiveCamera,
    sceneGen: number,
  ): Promise<void>;
}

describe('Archipelago3dService teardown and reentrance during boat load', () => {
  let service: Archipelago3dService;
  let engine: ArchipelagoPrivate;
  let setupWildlifeSpy: ReturnType<typeof vi.spyOn>;
  let setupEventsSpy: ReturnType<typeof vi.spyOn>;
  let addEventListenerSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        Archipelago3dService,
        {
          provide: LoggerService,
          useValue: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() },
        },
        { provide: I18nPort, useValue: new FakeI18nPort() },
      ],
    });
    service = TestBed.inject(Archipelago3dService);
    engine = service as unknown as ArchipelagoPrivate;
    engine.scene = new THREE.Scene();

    const stubs = [
      'updateOceanBaseCoastalColors',
      'setupTreasureRoutes',
      'setupRouteEnds',
      'buildIslandOrderBadges',
      'buildIslandLocks',
      'setupWildlife',
      'setupEvents',
      'loop',
    ] as const;
    for (const m of stubs) vi.spyOn(engine, m).mockImplementation((): undefined => undefined);

    setupWildlifeSpy = vi.spyOn(engine, 'setupWildlife');
    setupEventsSpy = vi.spyOn(engine, 'setupEvents');
    addEventListenerSpy = vi.spyOn(window, 'addEventListener');
  });

  it('does not attach events or wildlife when destroyed while waiting for the boat', async () => {
    let resolveBoat!: () => void;
    const boatPromise = new Promise<void>(res => {
      resolveBoat = res;
    });
    vi.spyOn(engine, 'setupBoat').mockReturnValue(boatPromise);

    const renderer = {
      compileAsync: vi.fn().mockResolvedValue(undefined),
      render: vi.fn(),
      dispose: vi.fn(),
      forceContextLoss: vi.fn(),
    } as unknown as THREE.WebGLRenderer;
    engine.renderer = renderer;
    const camera = new THREE.PerspectiveCamera();

    const initPromise = engine.finishInitialization(
      [],
      undefined,
      renderer,
      engine.scene,
      camera,
      engine.sceneGen,
    );

    // destroy while boat is still loading
    service.destroy();

    // Now boat finishes loading late
    resolveBoat();
    await initPromise;

    // Events and wildlife must not be set up on destroyed service
    expect(setupWildlifeSpy).not.toHaveBeenCalled();
    expect(setupEventsSpy).not.toHaveBeenCalled();
    expect(addEventListenerSpy).not.toHaveBeenCalledWith('keydown', expect.any(Function));
    expect(addEventListenerSpy).not.toHaveBeenCalledWith('keyup', expect.any(Function));
    expect(addEventListenerSpy).not.toHaveBeenCalledWith('pointerup', expect.any(Function));
    expect(renderer.forceContextLoss).toHaveBeenCalledOnce();
    expect(renderer.dispose).toHaveBeenCalledOnce();
  });

  it('ignores late boat resolution from a previous initialization after reentrance', async () => {
    let resolveBoat1!: () => void;
    const boatPromise1 = new Promise<void>(res => {
      resolveBoat1 = res;
    });
    let resolveBoat2!: () => void;
    const boatPromise2 = new Promise<void>(res => {
      resolveBoat2 = res;
    });

    const setupBoatSpy = vi.spyOn(engine, 'setupBoat');
    setupBoatSpy.mockReturnValueOnce(boatPromise1).mockReturnValueOnce(boatPromise2);

    const renderer1 = {
      compileAsync: vi.fn().mockResolvedValue(undefined),
    } as unknown as THREE.WebGLRenderer;
    engine.renderer = renderer1;
    const camera1 = new THREE.PerspectiveCamera();
    const gen1 = engine.sceneGen;

    const init1 = engine.finishInitialization(
      [],
      undefined,
      renderer1,
      engine.scene,
      camera1,
      gen1,
    );

    // Reentrant initialization starts before boat1 finishes
    engine.sceneGen++;
    const renderer2 = {
      compileAsync: vi.fn().mockResolvedValue(undefined),
    } as unknown as THREE.WebGLRenderer;
    engine.renderer = renderer2;
    const camera2 = new THREE.PerspectiveCamera();
    const gen2 = engine.sceneGen;

    const init2 = engine.finishInitialization(
      [],
      undefined,
      renderer2,
      engine.scene,
      camera2,
      gen2,
    );

    // Boat 1 resolves: must be discarded
    resolveBoat1();
    await init1;
    expect(setupWildlifeSpy).not.toHaveBeenCalled();
    expect(setupEventsSpy).not.toHaveBeenCalled();

    // Boat 2 resolves: must proceed
    resolveBoat2();
    await init2;
    expect(setupWildlifeSpy).toHaveBeenCalledTimes(1);
    expect(setupEventsSpy).toHaveBeenCalledTimes(1);
  });
});
