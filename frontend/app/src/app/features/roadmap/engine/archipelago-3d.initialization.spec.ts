import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import type { GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../core/i18n';
import { FakeI18nPort } from '../../../core/i18n/i18n-testing';
import { LoggerService } from '../../../core/logger/logger.service';
import { Archipelago3dService, type ArchipelagoSection } from './archipelago-3d.service';

const rendering = { render: vi.fn(), compileAsync: vi.fn(), dispose: vi.fn() };

/** Only decoration is stubbed: init, shader readiness, updates, ship loading and teardown are real. */
interface LoadingEngine {
  running: boolean;
  boatGroup: THREE.Group;
  boatPlaceholder: THREE.Group | null;
  createRenderer(canvas: HTMLCanvasElement): THREE.WebGLRenderer;
  setupLighting(): void;
  setupTable(): void;
  setupMapBoard(): void;
  setupPapercraftOcean(): void;
  setupPerimeterFog(): void;
  setupTargetMarker(): void;
  buildHexClusterIslands(sections: ArchipelagoSection[]): void;
  updateOceanBaseCoastalColors(): void;
  updateQuestBeaconPosition(): void;
  setupTreasureRoutes(): void;
  setupRouteEnds(): void;
  buildIslandOrderBadges(): void;
  buildIslandLocks(): void;
  setupWildlife(): void;
  setupEvents(): void;
  clearSectionObjectsAndVfx(): void;
  resolveBoatCollisions(): void;
  loadGltfSafe(): Promise<GLTF>;
  loop(time: number): void;
}

function deferred<T>(): {
  promise: Promise<T>;
  resolve: (value: T) => void;
  reject: (error: Error) => void;
} {
  let resolve!: (value: T) => void;
  let reject!: (error: Error) => void;
  const promise = new Promise<T>((accept, refuse) => {
    resolve = accept;
    reject = refuse;
  });
  return { promise, resolve, reject };
}

describe('Archipelago3dService progressive initialization', () => {
  let service: Archipelago3dService;
  let engine: LoadingEngine;
  let shaders: ReturnType<typeof deferred<void>>;
  let ship: ReturnType<typeof deferred<GLTF>>;
  let frames: Map<number, FrameRequestCallback>;
  let frameId: number;
  let restoreAssets: () => void;
  const callbacks = { onSelect: vi.fn(), onNearby: vi.fn() };
  const sections: ArchipelagoSection[] = [
    { id: 'unit-1', title: 'Unit', biome: 'meadow', attachments: 1, visited: 0, complete: false },
  ];

  beforeEach(() => {
    shaders = deferred<void>();
    ship = deferred<GLTF>();
    frames = new Map();
    frameId = 0;
    rendering.render.mockReset();
    rendering.compileAsync.mockReset().mockReturnValue(shaders.promise);
    rendering.dispose.mockReset();
    vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback): number => {
      frames.set(++frameId, callback);
      return frameId;
    });
    vi.stubGlobal('cancelAnimationFrame', (id: number): void => {
      frames.delete(id);
    });
    TestBed.configureTestingModule({
      providers: [
        Archipelago3dService,
        { provide: I18nPort, useValue: new FakeI18nPort() },
        { provide: LoggerService, useValue: { debug: vi.fn(), info: vi.fn(), warn: vi.fn() } },
      ],
    });
    service = TestBed.inject(Archipelago3dService);
    engine = service as unknown as LoadingEngine;
    vi.spyOn(engine, 'createRenderer').mockReturnValue({
      shadowMap: {},
      render: rendering.render,
      compileAsync: rendering.compileAsync,
      dispose: rendering.dispose,
      setSize: vi.fn(),
      setPixelRatio: vi.fn(),
    } as unknown as THREE.WebGLRenderer);
    const decorations = [
      'setupLighting',
      'setupTable',
      'setupMapBoard',
      'setupPapercraftOcean',
      'setupPerimeterFog',
      'setupTargetMarker',
      'buildHexClusterIslands',
      'updateOceanBaseCoastalColors',
      'updateQuestBeaconPosition',
      'setupTreasureRoutes',
      'setupRouteEnds',
      'buildIslandOrderBadges',
      'buildIslandLocks',
      'setupWildlife',
      'setupEvents',
      'clearSectionObjectsAndVfx',
      'resolveBoatCollisions',
      'loop',
    ] as const;
    for (const method of decorations) vi.spyOn(engine, method).mockImplementation(() => undefined);
    vi.spyOn(engine, 'loadGltfSafe').mockReturnValue(ship.promise);
    // Skip texture I/O while retaining the real GLB attachment path. Restore shared caches after each test.
    const assets = Archipelago3dService as unknown as {
      cachedColormapTex: THREE.Texture | null;
      cachedShipScene: THREE.Group | null;
    };
    const previousTexture = assets.cachedColormapTex;
    const previousShip = assets.cachedShipScene;
    const texture = new THREE.Texture();
    assets.cachedColormapTex = texture;
    assets.cachedShipScene = null;
    restoreAssets = (): void => {
      texture.dispose();
      assets.cachedColormapTex = previousTexture;
      assets.cachedShipScene = previousShip;
    };
  });

  afterEach(() => {
    service.destroy();
    restoreAssets();
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  function paintFrame(): void {
    const entry = frames.entries().next().value;
    if (!entry) throw new Error('Expected an initialization frame');
    frames.delete(entry[0]);
    entry[1](0);
  }

  async function flushPromises(): Promise<void> {
    for (let turn = 0; turn < 8; turn++) await Promise.resolve();
  }

  function begin(resolveShip = true): Promise<void> {
    const ready = service.init(document.createElement('canvas'), sections, callbacks);
    paintFrame();
    expect(rendering.render).toHaveBeenCalledTimes(1);
    if (resolveShip) {
      ship.resolve({ scene: new THREE.Group() } as GLTF);
    }
    paintFrame();
    return ready;
  }

  it('paints early but resolves init only when progress updates can be applied', async () => {
    let ready = false;
    const initialized = begin().then(() => {
      ready = true;
    });
    await flushPromises();
    expect(rendering.compileAsync).toHaveBeenCalledTimes(1);
    expect(ready).toBe(false);
    expect(engine.running).toBe(false);
    shaders.resolve();
    await initialized;
    expect(engine.running).toBe(true);
    const latest = [{ ...sections[0], visited: 1, complete: true }];
    service.updateSections(latest);
    expect(engine.buildHexClusterIslands).toHaveBeenLastCalledWith(latest);
  });

  it('mounts the real ship model when the boat load resolves', async () => {
    const ready = service.init(document.createElement('canvas'), sections, callbacks);
    paintFrame();
    expect(rendering.render).toHaveBeenCalledTimes(1);

    const model = new THREE.Group();
    paintFrame();
    expect(engine.boatGroup.children).toHaveLength(1);
    expect(engine.boatPlaceholder).not.toBeNull();

    ship.resolve({ scene: model } as GLTF);
    await flushPromises();
    expect(engine.boatPlaceholder).toBeNull();
    expect(engine.boatGroup.children).toHaveLength(1);
    expect(rendering.compileAsync).toHaveBeenCalledTimes(1);

    shaders.resolve();
    await ready;
    expect(engine.running).toBe(true);
  });

  it('releases init on teardown and ignores late shaders and ship loads', async () => {
    const ready = service.init(document.createElement('canvas'), sections, callbacks);
    paintFrame();
    paintFrame();
    const boat = engine.boatGroup;
    service.destroy();
    await ready;
    shaders.resolve();
    ship.resolve({ scene: new THREE.Group() } as GLTF);
    await flushPromises();
    expect(engine.running).toBe(false);
    expect(engine.loop).not.toHaveBeenCalled();
    expect(boat.children).toHaveLength(0);
    expect(engine.setupWildlife).not.toHaveBeenCalled();
    expect(engine.setupEvents).not.toHaveBeenCalled();
  });

  it('starts the rendering fallback when shader precompilation fails', async () => {
    const initialized = begin();
    await flushPromises();
    expect(rendering.compileAsync).toHaveBeenCalledTimes(1);
    shaders.reject(new Error('Shader compilation failed'));
    await initialized;
    expect(engine.running).toBe(true);
    expect(engine.loop).toHaveBeenCalledOnce();
    expect(TestBed.inject(LoggerService).warn).toHaveBeenCalled();
  });

  it('does not attach a previous scene ship or start its loop after reinitialization', async () => {
    void service.init(document.createElement('canvas'), sections, callbacks);
    paintFrame();
    paintFrame();
    await flushPromises();

    const nextShaders = deferred<void>();
    const nextShip = deferred<GLTF>();
    rendering.compileAsync.mockReturnValue(nextShaders.promise);
    vi.mocked(engine.loadGltfSafe).mockReturnValue(nextShip.promise);

    const second = service.init(document.createElement('canvas'), sections, callbacks);
    paintFrame();
    nextShip.resolve({ scene: new THREE.Group() } as GLTF);
    paintFrame();
    await flushPromises();

    // Stale ship resolves late
    ship.resolve({ scene: new THREE.Group() } as GLTF);
    await flushPromises();
    expect(engine.loop).not.toHaveBeenCalled();

    nextShaders.resolve();
    await second;
    await flushPromises();
    expect(engine.running).toBe(true);
    expect(engine.loop).toHaveBeenCalledOnce();
    expect(engine.boatPlaceholder).toBeNull();
  });

  it('rejects init when the first frame render throws an error', async () => {
    rendering.render.mockImplementationOnce(() => {
      throw new Error('WebGL context lost during initial frame');
    });
    const initPromise = service.init(document.createElement('canvas'), sections, callbacks);
    paintFrame();
    await expect(initPromise).rejects.toThrow('WebGL context lost during initial frame');
  });
});
