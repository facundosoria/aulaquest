import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { AvatarModularService } from './avatar-modular.service';
import { World3dService } from './world-3d.service';
import { WorldTextures } from './world-3d.textures';
import { RAIL_TIME_CAR_ASSET } from './rail-time-car';
import { AssetLoadCancelledError } from './asset-load-cancelled';

interface DesertInternals {
  scene: THREE.Scene;
  biome: string;
  effectsOn: boolean;
  reducedMotion: boolean;
  environmentGroup: THREE.Group;
  desertSceneryGroup: THREE.Group | null;
  tabletopBg: THREE.Texture;
  arcadeBg: THREE.Texture;
  currentTheme: 'arcade' | 'tabletop';
  dirLight: THREE.DirectionalLight;
  hemiLight: THREE.HemisphereLight;
  accentLight1: THREE.PointLight;
  accentLight2: THREE.PointLight;
  initDesertScenery(cx: number, cz: number, radius: number): void;
  applyDesertEffectsState(on: boolean): void;
  updateDesertScenery(dt: number): void;
  disposeDesertScenery(): void;
  destroy(): void;
  desertScenery: { setTimeCar(model: THREE.Group): void };
  loadBackground(theme: 'tabletop'): void;
  applyRoomLighting(theme: 'tabletop' | 'arcade'): void;
  initDesertAmbience(cx: number, cz: number, radius: number): void;
  initDesertDuel(cx: number, cz: number, radius: number): Promise<void>;
}

/** Scene construction is synchronous; only the optional vehicle settles in a microtask. */
async function createScenery(
  state: DesertInternals,
  cx: number,
  cz: number,
  radius: number,
): Promise<void> {
  state.initDesertScenery(cx, cz, radius);
  await Promise.resolve();
  await Promise.resolve();
}

describe('desert immersive scenery', () => {
  let state: DesertInternals;
  const load = vi.fn();
  const warn = vi.fn();

  beforeEach(() => {
    warn.mockClear();
    load.mockImplementation(() => {
      const car = new THREE.Group();
      car.add(new THREE.Mesh(new THREE.BoxGeometry(9, 3, 4), new THREE.MeshStandardMaterial()));
      return Promise.resolve(car);
    });
    vi.spyOn(WorldTextures.prototype, 'canvasTexture').mockImplementation(
      () => new THREE.CanvasTexture(document.createElement('canvas')),
    );
    const injector = Injector.create({
      providers: [
        { provide: NgZone, useValue: { runOutsideAngular: (fn: () => void): void => fn() } },
        {
          provide: AssetCacheService,
          useValue: { load, dispose: vi.fn() },
        },
        { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
        provideWorldAudioTesting(),
        { provide: LoggerService, useValue: { error: vi.fn(), warn } },
      ],
    });
    state = runInInjectionContext(
      injector,
      () => new World3dService(),
    ) as unknown as DesertInternals;
    state.biome = 'desert';
    state.effectsOn = true;
    state.environmentGroup = new THREE.Group();
    state.tabletopBg = new THREE.Texture();
  });

  afterEach(() => {
    state.disposeDesertScenery();
    vi.restoreAllMocks();
  });

  it('does not wait for a hung cosmetic duel during ambient startup', () => {
    vi.spyOn(state, 'initDesertScenery').mockImplementation(() => undefined);
    const duel = vi.spyOn(state, 'initDesertDuel').mockReturnValue(new Promise(() => undefined));
    expect(state.initDesertAmbience(0, 0, 20)).toBeUndefined();
    expect(duel).toHaveBeenCalledOnce();
  });

  it('preserves other biome light transforms and hidden accent properties in tabletop', () => {
    state.biome = 'space';
    state.dirLight = new THREE.DirectionalLight();
    state.dirLight.position.set(30, 28, -10);
    state.accentLight2 = new THREE.PointLight(0x123456, 3);
    state.accentLight2.position.set(2, 3, 4);
    state.applyRoomLighting('tabletop');
    expect(state.dirLight.position.toArray()).toEqual([30, 28, -10]);
    expect(state.accentLight2.position.toArray()).toEqual([2, 3, 4]);
    expect(state.accentLight2.color.getHex()).toBe(0x123456);
    expect(state.accentLight2.intensity).toBe(3);
    expect(state.accentLight2.visible).toBe(false);
  });

  it('restores the room backdrop when disposing the active canyon sky', async () => {
    await createScenery(state, 0, 0, 20);
    state.disposeDesertScenery();
    expect(state.scene.background).toBe(state.tabletopBg);
  });

  it('cleans a partially constructed canyon if sand creation fails after the sky', () => {
    const sky = new THREE.Texture();
    const disposed = vi.spyOn(sky, 'dispose');
    vi.spyOn(WorldTextures.prototype, 'desertSky').mockReturnValue(sky);
    vi.spyOn(WorldTextures.prototype, 'desertSand').mockImplementation(() => {
      throw new Error('sand failed');
    });
    const geometry = vi.spyOn(THREE.BufferGeometry.prototype, 'dispose');
    expect(() => state.initDesertScenery(0, 0, 20)).toThrow('sand failed');
    expect(disposed).toHaveBeenCalledOnce();
    expect(geometry).toHaveBeenCalled();
    expect(state.desertSceneryGroup).toBeNull();
  });

  it('rolls back fade clones when preparing a replacement fails', async () => {
    await createScenery(state, 0, 0, 20);
    const old = state.desertSceneryGroup!.getObjectByName('desert-delorean');
    const first = new THREE.MeshStandardMaterial();
    const owned = first.clone();
    vi.spyOn(first, 'clone').mockReturnValue(owned);
    const disposed = vi.spyOn(owned, 'dispose');
    const broken = new THREE.MeshStandardMaterial();
    vi.spyOn(broken, 'clone').mockImplementation(() => {
      throw new Error('fade failed');
    });
    const replacement = new THREE.Group();
    replacement.add(new THREE.Mesh(new THREE.BoxGeometry(), [first, broken]));
    expect(() => state.desertScenery.setTimeCar(replacement)).toThrow('fade failed');
    expect(disposed).toHaveBeenCalledOnce();
    expect(state.desertSceneryGroup!.getObjectByName('desert-delorean')).toBe(old);
    state.disposeDesertScenery();
    expect(disposed).toHaveBeenCalledOnce();
  });

  it('accepts multi-material vehicle meshes and disposes each owned fade material', async () => {
    const car = new THREE.Group();
    const originals = [new THREE.MeshStandardMaterial(), new THREE.MeshStandardMaterial()];
    car.add(new THREE.Mesh(new THREE.BoxGeometry(9, 3, 4), originals));
    load.mockResolvedValueOnce(car);
    expect(() => state.initDesertScenery(0, 0, 20)).not.toThrow();
    await Promise.resolve();
    const body = state.desertSceneryGroup!.getObjectByName('desert-delorean')!;
    const mesh = body.getObjectByProperty('isMesh', true) as THREE.Mesh;
    expect(Array.isArray(mesh.material)).toBe(true);
    const owned = mesh.material as THREE.Material[];
    expect(owned[0]).not.toBe(originals[0]);
    const disposed = owned.map(m => vi.spyOn(m, 'dispose'));
    state.disposeDesertScenery();
    disposed.forEach(spy => expect(spy).toHaveBeenCalledTimes(1));
  });

  it('constructs the canyon immediately while the optional vehicle is still loading', async () => {
    let finish!: (value: THREE.Group) => void;
    load.mockReturnValueOnce(
      new Promise<THREE.Group>(resolve => {
        finish = resolve;
      }),
    );
    state.initDesertScenery(0, 0, 20);
    expect(state.desertSceneryGroup).not.toBeNull();
    finish(new THREE.Group());
    await Promise.resolve();
  });

  it.each(['arcade', 'tabletop'] as const)(
    'restores %s lights and backdrop after repeated FX toggles',
    async theme => {
      state.currentTheme = theme;
      state.arcadeBg = new THREE.Texture();
      state.dirLight = new THREE.DirectionalLight();
      state.hemiLight = new THREE.HemisphereLight();
      state.accentLight1 = new THREE.PointLight();
      state.accentLight2 = new THREE.PointLight();
      await createScenery(state, 0, 0, 20);
      for (let i = 0; i < 3; i++) {
        state.applyDesertEffectsState(true);
        state.applyDesertEffectsState(false);
        expect(state.dirLight.position.toArray()).toEqual([15, 35, 12]);
        expect(state.scene.background).toBe(theme === 'arcade' ? state.arcadeBg : state.tabletopBg);
        expect(state.dirLight.intensity).toBe(theme === 'arcade' ? 1.4 : 1.8);
        expect(state.accentLight2.visible).toBe(theme === 'arcade');
      }
    },
  );

  it('uses a procedural sky with FX on and restores the room with FX off', async () => {
    await createScenery(state, 0, 0, 20);
    state.applyDesertEffectsState(true);
    expect(state.scene.background).toBeInstanceOf(THREE.Texture);
    expect(state.scene.background).not.toBe(state.tabletopBg);
    expect(state.environmentGroup.visible).toBe(false);
    state.applyDesertEffectsState(false);
    expect(state.scene.background).toBe(state.tabletopBg);
    expect(state.desertSceneryGroup?.visible).toBe(false);
    expect(state.environmentGroup.visible).toBe(true);
  });

  it('ignores expected vehicle cancellation but still warns for real failures', async () => {
    load.mockRejectedValueOnce(new AssetLoadCancelledError());
    await createScenery(state, 0, 0, 20);
    await Promise.resolve();
    expect(warn).not.toHaveBeenCalled();
    load.mockRejectedValueOnce(new Error('missing model'));
    await createScenery(state, 0, 0, 20);
    await Promise.resolve();
    expect(warn).toHaveBeenCalledOnce();
  });

  it('disposes replaced car materials immediately and stops updating their opacity', async () => {
    await createScenery(state, 0, 0, 20);
    const old = state.desertSceneryGroup!.getObjectByName('desert-delorean')!;
    const mesh = old.getObjectByProperty('isMesh', true) as THREE.Mesh<
      THREE.BufferGeometry,
      THREE.Material
    >;
    const material = mesh.material;
    const disposed = vi.spyOn(material, 'dispose');
    const replacement = new THREE.Group();
    replacement.add(
      new THREE.Mesh(new THREE.BoxGeometry(9, 3, 4), new THREE.MeshStandardMaterial()),
    );
    state.desertScenery.setTimeCar(replacement);
    expect(disposed).toHaveBeenCalledOnce();
    material.opacity = 0.123;
    state.updateDesertScenery(16);
    expect(material.opacity).toBe(0.123);
    state.disposeDesertScenery();
    expect(disposed).toHaveBeenCalledOnce();
  });

  it('starts the train after 15 active seconds, repeats at 60, and pauses with FX off', async () => {
    await createScenery(state, 0, 0, 20);
    const train = state.desertSceneryGroup!.getObjectByName('desert-train')!;
    expect(train).toBeDefined();
    state.updateDesertScenery(14);
    expect(train.visible).toBe(false);
    state.updateDesertScenery(2);
    expect(train.visible).toBe(true);
    const position = train.position.clone();
    state.effectsOn = false;
    state.updateDesertScenery(30);
    expect(train.position.equals(position)).toBe(true);
    state.effectsOn = true;
    state.updateDesertScenery(24);
    expect(train.visible).toBe(false);
    state.updateDesertScenery(21);
    expect(train.visible).toBe(true);
  });

  it('shows the time car only on passes 3, 6, 9 and pauses the counter with FX off', async () => {
    await createScenery(state, 0, 0, 20);
    expect(load).toHaveBeenCalledWith(RAIL_TIME_CAR_ASSET);
    const train = state.desertSceneryGroup!.getObjectByName('desert-train')!;
    const car = train.getObjectByName('desert-delorean');
    expect(car).toBeDefined();
    state.updateDesertScenery(16);
    for (let pass = 1; pass <= 9; pass++) {
      expect(car!.visible).toBe(pass % 3 === 0);
      expect(car!.position.x).toBeGreaterThan(2);
      if (pass < 9) state.updateDesertScenery(45);
    }
    state.effectsOn = false;
    state.updateDesertScenery(200);
    expect(car!.visible).toBe(true);
    state.effectsOn = true;
    state.updateDesertScenery(45);
    expect(car!.visible).toBe(false);
  });

  it('starts time-travel effects halfway through the third pass and suppresses them with reduced motion', async () => {
    await createScenery(state, 0, 0, 20);
    const car = state.desertSceneryGroup!.getObjectByName('desert-delorean')!;
    const effects = car.getObjectByName('delorean-time-travel-effects');
    expect(effects).toBeDefined();
    state.updateDesertScenery(116.9);
    expect(car.visible).toBe(true);
    expect(effects!.visible).toBe(false);
    state.updateDesertScenery(1.1);
    expect(effects!.visible).toBe(true);
    state.reducedMotion = true;
    state.updateDesertScenery(0);
    expect(effects!.visible).toBe(false);
    state.reducedMotion = false;
    state.updateDesertScenery(8);
    expect(effects!.visible).toBe(false);
    state.updateDesertScenery(37);
    expect(car.visible).toBe(false);
    expect(effects!.visible).toBe(false);
  });

  it('keeps wheel effects through partial entry and cuts them when the rear clears the tunnel portal', async () => {
    await createScenery(state, 0, 0, 20);
    const train = state.desertSceneryGroup!.getObjectByName('desert-train')!;
    const car = train.getObjectByName('desert-delorean')!;
    const effects = car.getObjectByName('delorean-time-travel-effects')!;
    const tunnel = state.desertSceneryGroup!.getObjectByName('desert-tunnel-east')!;
    const rock = tunnel.getObjectByName('desert-tunnel-rock')!;
    const entrance = new THREE.Box3().setFromObject(rock).min.x + 0.35;
    state.updateDesertScenery(118);
    const x = train.position.x;
    state.updateDesertScenery(0.1);
    const speed = (train.position.x - x) / 0.1;
    const rearX = train.position.x + car.position.x - 1.9;
    const untilInside = (entrance - rearX) / speed;
    state.updateDesertScenery(untilInside - 0.01);
    expect(effects.visible).toBe(true);
    state.updateDesertScenery(0.02);
    expect(effects.visible).toBe(false);
  });

  it('keeps the sky when the room image finishes loading and reuses resources across toggles', async () => {
    await createScenery(state, 0, 0, 20);
    const sky = state.scene.background;
    const scenery = state.desertSceneryGroup;
    const room = new THREE.Texture<HTMLImageElement>();
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      onLoad?.(room);
      return room;
    });
    state.loadBackground('tabletop');
    expect(state.scene.background).toBe(sky);
    for (let i = 0; i < 3; i++) {
      state.applyDesertEffectsState(false);
      expect(state.scene.background).toBe(room);
      state.applyDesertEffectsState(true);
      expect(state.scene.background).toBe(sky);
      expect(state.desertSceneryGroup).toBe(scenery);
    }
  });

  it('leaves other biome atmospheres untouched', async () => {
    await createScenery(state, 0, 0, 20);
    const background = new THREE.Color(0x334455);
    state.scene.background = background;
    state.biome = 'snow';
    state.applyDesertEffectsState(false);
    expect(state.scene.background).toBe(background);
    expect(state.desertSceneryGroup!.visible).toBe(true);
  });

  it('keeps the scenery and normal train available if the car file cannot load', async () => {
    load.mockRejectedValueOnce(new Error('Unavailable model'));
    await createScenery(state, 0, 0, 20);
    expect(state.desertSceneryGroup!.getObjectByName('desert-ground')).toBeDefined();
    state.updateDesertScenery(151);
    expect(state.desertSceneryGroup!.getObjectByName('desert-train')!.visible).toBe(true);
    expect(state.desertSceneryGroup!.getObjectByName('desert-delorean')).toBeUndefined();
  });

  it('does not attach an outdated scene if the world leaves while the car is loading', async () => {
    let resolve!: (model: THREE.Group) => void;
    load.mockReturnValueOnce(
      new Promise<THREE.Group>(done => {
        resolve = done;
      }),
    );
    state.initDesertScenery(0, 0, 20);
    state.disposeDesertScenery();
    resolve(new THREE.Group());
    await Promise.resolve();
    expect(state.desertSceneryGroup).toBeNull();
    expect(state.scene.getObjectByName('desert-scenery')).toBeUndefined();
  });

  it('parks the train and hides steam with reduced motion', async () => {
    state.reducedMotion = true;
    await createScenery(state, 0, 0, 20);
    state.updateDesertScenery(16);
    const train = state.desertSceneryGroup!.getObjectByName('desert-train')!;
    expect(train.getObjectByName('desert-delorean')!.visible).toBe(false);
    expect(train.visible).toBe(true);
    const position = train.position.clone();
    state.updateDesertScenery(60);
    expect(train.position.equals(position)).toBe(true);
    expect(state.desertSceneryGroup!.getObjectByName('desert-steam')!.visible).toBe(false);
  });

  it('clears the special car and steam when reduced motion is enabled midway through a special pass', async () => {
    await createScenery(state, 0, 0, 20);
    const car = state.desertSceneryGroup!.getObjectByName('desert-delorean')!;
    state.updateDesertScenery(118);
    expect(car.visible).toBe(true);
    state.reducedMotion = true;
    state.updateDesertScenery(0);
    expect(car.visible).toBe(false);
    expect(car.getObjectByName('delorean-time-travel-effects')!.visible).toBe(false);
    const steam = state.desertSceneryGroup!.getObjectByName('desert-steam')!;
    expect(steam.visible).toBe(false);
    const puff = steam.children[0] as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
    expect(puff.material.opacity).toBe(0);
  });

  it('builds actual tunnel openings with rails continuing inside both mountains', async () => {
    await createScenery(state, 0, 0, 20);
    const tunnels = state.desertSceneryGroup!.getObjectByName('desert-tunnels');
    expect(tunnels).toBeDefined();
    expect(tunnels!.children).toHaveLength(2);
    const railway = state.desertSceneryGroup!.getObjectByName('desert-railway')!;
    const rails = new THREE.Box3().setFromObject(railway);
    state.desertSceneryGroup!.updateMatrixWorld(true);
    for (const tunnel of tunnels!.children) {
      const body = tunnel.getObjectByName('desert-tunnel-rock') as THREE.Mesh;
      const bounds = new THREE.Box3().setFromObject(body);
      const z = bounds.getCenter(new THREE.Vector3()).z;
      const through = new THREE.Raycaster(
        new THREE.Vector3(bounds.min.x - 1, 7.2, z),
        new THREE.Vector3(1, 0, 0),
      );
      const opening: THREE.Intersection[] = [];
      THREE.Mesh.prototype.raycast.call(body, through, opening);
      expect(opening).toHaveLength(0);
      const solid: THREE.Intersection[] = [];
      through.ray.origin.y = 12;
      THREE.Mesh.prototype.raycast.call(body, through, solid);
      expect(solid.length).toBeGreaterThan(0);
      expect(rails.min.x).toBeLessThanOrEqual(bounds.min.x);
      expect(rails.max.x).toBeGreaterThanOrEqual(bounds.max.x);
    }
  });

  it('starts and ends the entire train inside its tunnels rather than on the exposed bridge', async () => {
    await createScenery(state, 0, 0, 20);
    const train = state.desertSceneryGroup!.getObjectByName('desert-train')!;
    const tunnels = state.desertSceneryGroup!.getObjectByName('desert-tunnels');
    expect(tunnels).toBeDefined();
    const visibleBounds = (): THREE.Box3 => {
      train.updateMatrixWorld(true);
      const bounds = new THREE.Box3();
      train.traverseVisible(object => {
        if ((object as THREE.Mesh).isMesh) bounds.union(new THREE.Box3().setFromObject(object));
      });
      return bounds;
    };
    state.updateDesertScenery(15);
    const west = new THREE.Box3().setFromObject(tunnels!.children[0]);
    const start = visibleBounds();
    expect(start.min.x).toBeGreaterThan(west.min.x);
    expect(start.max.x).toBeLessThan(west.max.x);
    state.updateDesertScenery(23.99);
    const east = new THREE.Box3().setFromObject(tunnels!.children[1]);
    const end = visibleBounds();
    expect(end.min.x).toBeGreaterThan(east.min.x);
    expect(end.max.x).toBeLessThan(east.max.x);
    // The longer third-pass consist must fit too, including the coupe ahead of the engine.
    state.updateDesertScenery(66.01);
    expect(train.getObjectByName('desert-delorean')!.visible).toBe(true);
    const specialStart = visibleBounds();
    expect(specialStart.min.x).toBeGreaterThan(west.min.x);
    expect(specialStart.max.x).toBeLessThan(west.max.x);
    state.updateDesertScenery(23.99);
    const specialEnd = visibleBounds();
    expect(specialEnd.min.x).toBeGreaterThan(east.min.x);
    expect(specialEnd.max.x).toBeLessThan(east.max.x);
  });

  it('hides transitions and steam deep inside the tunnels while keeping the bridge opaque', async () => {
    await createScenery(state, 0, 0, 20);
    const train = state.desertSceneryGroup!.getObjectByName('desert-train')!;
    const steam = train.getObjectByName('desert-steam')!;
    const opacity = (): number[] => {
      const values: number[] = [];
      train.traverse(object => {
        const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
        if (mesh.isMesh && mesh.parent !== steam) values.push(mesh.material.opacity);
      });
      return values;
    };
    state.updateDesertScenery(15);
    expect(opacity().every(value => value === 0)).toBe(true);
    expect(steam.visible).toBe(false);
    state.updateDesertScenery(12);
    expect(opacity().every(value => value === 1)).toBe(true);
    expect(steam.visible).toBe(true);
    state.desertSceneryGroup!.getObjectByName('desert-railway')!.traverse(object => {
      const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
      if (mesh.isMesh) expect(mesh.material.opacity).toBe(1);
    });
    state.updateDesertScenery(11.99);
    expect(opacity().every(value => value < 0.001)).toBe(true);
    expect(steam.visible).toBe(false);
  });

  it.each([8, 90])(
    'keeps cliffs beyond the playable radius %s and is deterministic',
    async radius => {
      await createScenery(state, 12, -7, radius);
      const cliffs = state.desertSceneryGroup!.getObjectByName('desert-cliffs')!;
      const positions = cliffs.children.map(child =>
        Array.from((child as THREE.InstancedMesh).instanceMatrix.array),
      );
      for (const child of cliffs.children) {
        const instances = child as THREE.InstancedMesh;
        instances.geometry.computeBoundingBox();
        for (let i = 0; i < instances.count; i++) {
          const transform = new THREE.Matrix4();
          instances.getMatrixAt(i, transform);
          const bounds = instances.geometry.boundingBox!.clone().applyMatrix4(transform);
          expect(bounds.distanceToPoint(new THREE.Vector3(12, 0, -7))).toBeGreaterThan(radius + 5);
        }
      }
      await createScenery(state, 12, -7, radius);
      expect(
        state
          .desertSceneryGroup!.getObjectByName('desert-cliffs')!
          .children.map(c => Array.from((c as THREE.InstancedMesh).instanceMatrix.array)),
      ).toEqual(positions);
    },
  );

  it('disposes owned geometry, materials and textures once when rebuilt or removed', async () => {
    await createScenery(state, 0, 0, 20);
    const oldGroup = state.desertSceneryGroup!;
    const ground = oldGroup.getObjectByName('desert-ground') as THREE.Mesh<
      THREE.BufferGeometry,
      THREE.MeshLambertMaterial
    >;
    expect(ground).toBeDefined();
    const geometry = vi.spyOn(ground.geometry, 'dispose');
    const material = vi.spyOn(ground.material, 'dispose');
    const texture = vi.spyOn(ground.material.map!, 'dispose');
    await createScenery(state, 0, 0, 20);
    expect(state.scene.children).not.toContain(oldGroup);
    expect(geometry).toHaveBeenCalledTimes(1);
    expect(material).toHaveBeenCalledTimes(1);
    expect(texture).toHaveBeenCalledTimes(1);
    state.disposeDesertScenery();
    expect(state.desertSceneryGroup).toBeNull();
  });

  it('releases the backdrop and its textures when the world is destroyed', async () => {
    await createScenery(state, 0, 0, 20);
    const sky = vi.spyOn(state.scene.background as THREE.Texture, 'dispose');
    state.destroy();
    expect(sky).toHaveBeenCalledTimes(1);
    expect(state.desertSceneryGroup).toBeNull();
  });

  it('batches stationary decorations to keep their draw calls bounded on large maps', async () => {
    await createScenery(state, 0, 0, 90);
    let meshes = 0;
    state.desertSceneryGroup!.traverse(object => {
      if ((object as THREE.Mesh).isMesh) meshes++;
    });
    expect(meshes).toBeLessThan(85);
  });
});
