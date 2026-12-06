import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { AvatarModularService } from './avatar-modular.service';
import { World3dService } from './world-3d.service';
import { genSectionWorld, type WorldLayout } from '../domain/world-gen/world-gen';
import type { LavaScenery } from './lava-scenery';

interface LavaInternals {
  biome: string;
  currentTheme: 'tabletop' | 'arcade';
  scene: THREE.Scene;
  environmentGroup: THREE.Group;
  tabletopBg: THREE.Texture;
  arcadeBg: THREE.Texture;
  hemiLight: THREE.HemisphereLight;
  dirLight: THREE.DirectionalLight;
  walk: Set<string>;
  colliders: unknown[];
  layout: WorldLayout;
  lavaScenery: LavaScenery | null;
  camController: { camera: THREE.PerspectiveCamera } | null;
  lavaSurfaces: { mesh: THREE.Mesh; material: THREE.Material }[];
  initLavaScenery(): void;
  disposeLavaScenery(): void;
  loadBackground(theme: 'tabletop'): void;
  setEffectsEnabled(on: boolean): void;
  islandBounds(): { cx: number; cz: number; radius: number };
  ax(q: number, r: number): [number, number];
}

function createWorld(): LavaInternals {
  const injector = Injector.create({
    providers: [
      { provide: NgZone, useValue: { runOutsideAngular: (fn: () => void): void => fn() } },
      { provide: AssetCacheService, useValue: { load: vi.fn(), dispose: vi.fn() } },
      provideWorldAudioTesting(),
      { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
      { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
    ],
  });
  const world = runInInjectionContext(
    injector,
    () => new World3dService(),
  ) as unknown as LavaInternals;
  world.biome = 'lava';
  world.currentTheme = 'tabletop';
  world.environmentGroup = new THREE.Group();
  world.tabletopBg = new THREE.Texture();
  world.scene.background = world.tabletopBg;
  world.layout = genSectionWorld(
    {
      id: 'lava',
      title: 'Lava',
      description: '',
      order: 0,
      color: '#ff6500',
      biome: 'lava',
      modules: [],
    },
    'lava',
  );
  return world;
}

describe('lava immersive FX', () => {
  afterEach(() => vi.restoreAllMocks());

  it('never spills through a neighboring ridge', () => {
    const world = createWorld();
    const water = { ...world.layout.waters[0], q: 0, r: 0 };
    world.layout.tiles = [];
    world.layout.roads = [];
    world.layout.islets = [];
    world.layout.waters = [water];
    world.layout.ridge = [
      [1, 0],
      [0, 1],
      [-1, 1],
      [-1, 0],
      [0, -1],
      [1, -1],
    ].map(([q, r]) => ({ q, r, model: 'rock', ox: 0, oz: 0, rotY: 0 }));
    world.initLavaScenery();
    const falls = world.lavaScenery!.group.getObjectByName('lava-falls')!;
    falls.updateWorldMatrix(true, true);
    const [x, z] = world.ax(0, 0);
    for (const ridge of world.layout.ridge) {
      const [nx, nz] = world.ax(ridge.q, ridge.r);
      for (const fall of falls.children) {
        const point = fall.getWorldPosition(new THREE.Vector3());
        expect(Math.hypot(point.x - (x + nx) / 2, point.z - (z + nz) / 2)).toBeGreaterThan(0.01);
      }
    }
    world.disposeLavaScenery();
    world.tabletopBg.dispose();
  });

  it('keeps the same visible point lights in the scene when FX is toggled', () => {
    const world = createWorld();
    world.initLavaScenery();
    const visibleLights = (): THREE.PointLight[] => {
      const lights: THREE.PointLight[] = [];
      world.scene.traverseVisible(object => {
        if (object instanceof THREE.PointLight) lights.push(object);
      });
      return lights;
    };
    world.setEffectsEnabled(true);
    const lights = visibleLights();
    expect(lights.length).toBeGreaterThan(0);
    world.setEffectsEnabled(false);
    expect(visibleLights()).toEqual(lights);
    expect(lights.every(light => light.intensity === 0)).toBe(true);
    world.setEffectsEnabled(true);
    expect(visibleLights()).toEqual(lights);
    expect(lights.some(light => light.intensity > 0)).toBe(true);
    world.disposeLavaScenery();
    expect(visibleLights()).toEqual([]);
    world.tabletopBg.dispose();
  });

  it.each(['tabletop', 'arcade'] as const)(
    'restores %s lighting and background after repeated toggles',
    theme => {
      const world = createWorld();
      world.currentTheme = theme;
      world.arcadeBg = new THREE.Texture();
      world.hemiLight = new THREE.HemisphereLight();
      world.dirLight = new THREE.DirectionalLight();
      world.initLavaScenery();
      for (let i = 0; i < 3; i++) {
        world.setEffectsEnabled(true);
        expect(world.hemiLight.intensity).toBe(1.65);
        expect(world.dirLight.intensity).toBe(1.9);
        world.setEffectsEnabled(false);
        expect(world.scene.background).toBe(theme === 'arcade' ? world.arcadeBg : world.tabletopBg);
        expect(world.hemiLight.intensity).toBe(theme === 'arcade' ? 0.9 : 1.1);
        expect(world.dirLight.intensity).toBe(theme === 'arcade' ? 1.4 : 1.8);
        expect(world.lavaScenery?.group.visible).toBe(false);
      }
      world.disposeLavaScenery();
      world.tabletopBg.dispose();
      world.arcadeBg.dispose();
    },
  );

  it('leaves authoritative layout, walkability and collider collections untouched', () => {
    const world = createWorld();
    const layout = structuredClone(world.layout);
    const walk = new Set(['protected']);
    const colliders = [{ x: 3, z: 2, r: 1 }];
    world.walk = walk;
    world.colliders = colliders;
    world.initLavaScenery();
    world.setEffectsEnabled(false);
    world.setEffectsEnabled(true);
    expect(world.layout).toEqual(layout);
    expect(world.walk).toBe(walk);
    expect([...world.walk]).toEqual(['protected']);
    expect(world.colliders).toBe(colliders);
    expect(world.colliders).toEqual([{ x: 3, z: 2, r: 1 }]);
    world.disposeLavaScenery();
    world.tabletopBg.dispose();
  });

  it('restores borrowed materials before disposing the shader when switching biome', () => {
    const world = createWorld();
    const original = new THREE.MeshStandardMaterial();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(), original);
    world.lavaSurfaces.push({ mesh, material: original });
    world.initLavaScenery();
    const scenery = world.lavaScenery!;
    vi.spyOn(scenery.surface, 'dispose').mockImplementation(() => {
      expect(mesh.material).toBe(original);
    });
    expect(mesh.material).toBe(scenery.surface);
    world.biome = 'snow';
    world.initLavaScenery();
    expect(world.lavaScenery).toBeNull();
    expect(scenery.group.parent).toBeNull();
    expect(mesh.material).toBe(original);
    mesh.geometry.dispose();
    original.dispose();
    world.tabletopBg.dispose();
  });

  it('keeps the playable tabletop available if cosmetic terrain construction fails', () => {
    const world = createWorld();
    const normals = THREE.BufferGeometry.prototype.computeVertexNormals;
    vi.spyOn(THREE.BufferGeometry.prototype, 'computeVertexNormals').mockImplementation(function (
      this: THREE.BufferGeometry,
    ): void {
      if (this.getAttribute('color')) throw new Error('terrain allocation failed');
      normals.call(this);
    });
    expect(() => world.initLavaScenery()).not.toThrow();
    expect(world.lavaScenery).toBeNull();
    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.scene.background).toBe(world.tabletopBg);
    world.tabletopBg.dispose();
  });

  it('extends camera depth for large scenery and restores the original projection on FX off or teardown', () => {
    const world = createWorld();
    const camera = new THREE.PerspectiveCamera(55, 1.5, 0.1, 410);
    const projection = camera.projectionMatrix.clone();
    world.camController = { camera };
    vi.spyOn(world, 'islandBounds').mockReturnValue({ cx: 0, cz: 0, radius: 90 });
    world.setEffectsEnabled(false);
    world.initLavaScenery();
    expect(camera.far).toBe(410);
    for (let i = 0; i < 3; i++) {
      world.setEffectsEnabled(true);
      expect(camera.far).toBeGreaterThan(465);
      world.setEffectsEnabled(false);
      expect(camera.far).toBe(410);
      expect(camera.projectionMatrix.equals(projection)).toBe(true);
    }
    world.setEffectsEnabled(true);
    world.disposeLavaScenery();
    expect(camera.far).toBe(410);
    world.tabletopBg.dispose();
  });

  it('replaces the table and room with volcanic atmosphere only while FX is on', () => {
    const world = createWorld();
    world.initLavaScenery();
    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(false);
    expect(world.scene.background).not.toBe(world.tabletopBg);
    world.setEffectsEnabled(false);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.scene.background).toBe(world.tabletopBg);
    world.disposeLavaScenery();
    world.tabletopBg.dispose();
  });

  it('restores original lava materials across repeated toggles and disposes rebuilt scenery', () => {
    const world = createWorld();
    world.layout = genSectionWorld(
      {
        id: 'lava',
        title: 'Lava',
        description: '',
        order: 0,
        color: '#ff6500',
        biome: 'lava',
        modules: [],
      },
      'lava',
    );
    const material = new THREE.MeshStandardMaterial();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(), material);
    world.lavaSurfaces.push({ mesh, material });
    world.setEffectsEnabled(false);
    world.initLavaScenery();
    expect(world.lavaScenery?.group.visible).toBe(false);
    const first = world.lavaScenery!;
    const foundations = first.group.getObjectByName('lava-foundations') as THREE.InstancedMesh;
    const tiles = [
      ...world.layout.tiles,
      ...world.layout.roads,
      ...world.layout.islets,
      ...world.layout.ridge,
      ...world.layout.waters,
    ];
    expect(foundations.count).toBe(new Set(tiles.map(tile => `${tile.q},${tile.r}`)).size);
    const release = vi.spyOn(first.surface, 'dispose');
    for (let i = 0; i < 3; i++) {
      world.setEffectsEnabled(true);
      expect(mesh.material).toBe(first.surface);
      expect(first.group.visible).toBe(true);
      world.setEffectsEnabled(false);
      expect(mesh.material).toBe(material);
    }
    world.initLavaScenery();
    expect(release).toHaveBeenCalledOnce();
    expect(first.group.parent).toBeNull();
    world.setEffectsEnabled(true);
    world.disposeLavaScenery();
    expect(mesh.material).toBe(material);
    expect(world.scene.background).toBe(world.tabletopBg);
    expect(world.lavaScenery).toBeNull();
    mesh.geometry.dispose();
    material.dispose();
    world.tabletopBg.dispose();
  });

  it('keeps the volcanic sky when a room texture finishes loading late', () => {
    const world = createWorld();
    const originalRoom = world.tabletopBg;
    world.initLavaScenery();
    let finish: ((texture: THREE.Texture<HTMLImageElement>) => void) | undefined;
    const loader = vi
      .spyOn(THREE.TextureLoader.prototype, 'load')
      .mockImplementation((_url, onLoad) => {
        finish = onLoad;
        return new THREE.Texture<HTMLImageElement>();
      });
    world.setEffectsEnabled(true);
    const sky = world.scene.background;
    world.loadBackground('tabletop');
    const room = new THREE.Texture<HTMLImageElement>();
    finish?.(room);
    expect(world.scene.background).toBe(sky);
    world.setEffectsEnabled(false);
    expect(world.scene.background).toBe(room);
    world.disposeLavaScenery();
    originalRoom.dispose();
    room.dispose();
    loader.mockRestore();
  });

  it('accepts a late room texture while volcanic scenery is unavailable', () => {
    const world = createWorld();
    const originalRoom = world.tabletopBg;
    world.setEffectsEnabled(true);
    let finish: ((texture: THREE.Texture<HTMLImageElement>) => void) | undefined;
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      finish = onLoad;
      return new THREE.Texture<HTMLImageElement>();
    });
    world.loadBackground('tabletop');
    const room = new THREE.Texture<HTMLImageElement>();
    finish?.(room);
    expect(world.scene.background).toBe(room);
    expect(world.environmentGroup.visible).toBe(true);
    originalRoom.dispose();
    room.dispose();
  });

  it('does not change other biome environments', () => {
    const world = createWorld();
    world.biome = 'snow';
    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.scene.background).toBe(world.tabletopBg);
    world.tabletopBg.dispose();
  });
});
