import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { World3dService } from './world-3d.service';
import type { WorldLayout } from '../domain/world-gen/world-gen';
import { buildSnowScenery } from './snow-scenery';
import { worldFootprint } from './world-footprint';
import { TabletopBuilder, ArcadeBuilder } from './tabletop-props';
import { buildSkyline } from './cyberpunk-skyline';
import { buildDesertScenery } from './desert-scenery';
import type { WorldTextures } from './world-3d.textures';

interface EnvironmentInternals {
  biome: string;
  layout: WorldLayout;
  sx: number;
  sz: number;
  ocean: { mesh: THREE.Mesh };
  applyBiome(): void;
  buildJapanClouds(radius: number): void;
  buildMeadowSurroundings(): Promise<THREE.Group>;
}

describe('environment coverage regressions', () => {
  it('keeps the cyberpunk skyline beside a long road instead of an enclosing ring', () => {
    const tiles = Array.from({ length: 101 }, (_, i) => ({ q: i * 2, r: 0 }));
    const scene = new THREE.Scene();
    const cloudTexture = new THREE.Texture();
    const skyline = buildSkyline({
      scene,
      layout: { tiles, roads: [], ridge: [], islets: [] } as unknown as WorldLayout,
      ax: (q, r) => [q, r],
      cloudTexture,
    });
    const shape = worldFootprint(tiles.map(t => ({ x: t.q, z: t.r, radius: 1.6 })));
    const shell = skyline.shell!;
    const matrix = new THREE.Matrix4();
    for (let i = 0; i < shell.count; i += 6) {
      shell.getMatrixAt(i, matrix);
      const p = new THREE.Vector3().setFromMatrixPosition(matrix);
      expect(shape.distance(p.x, p.z)).toBeGreaterThan(10);
      expect(shape.distance(p.x, p.z)).toBeLessThan(45);
    }
    for (const obj of skyline.objs) obj.removeFromParent();
    cloudTexture.dispose();
  });

  it('distributes desert foreground formations beside the complete road', () => {
    const shape = worldFootprint(
      Array.from({ length: 101 }, (_, i) => ({ x: i * 2, z: 0, radius: 1.6 })),
    );
    const textures = {
      desertSky: () => new THREE.Texture(),
      desertSand: () => new THREE.Texture(),
    } as unknown as WorldTextures;
    const scenery = buildDesertScenery(textures, 100, 0, 100, null, shape);
    const cliffs = scenery.group.getObjectByName('desert-cliffs')!;
    const matrix = new THREE.Matrix4();
    const p = new THREE.Vector3(),
      scale = new THREE.Vector3(),
      rotation = new THREE.Quaternion();
    let near = 0;
    cliffs.traverse(obj => {
      if (!(obj instanceof THREE.InstancedMesh)) return;
      for (let i = 0; i < obj.count; i++) {
        obj.getMatrixAt(i, matrix);
        matrix.decompose(p, rotation, scale);
        if (scale.y > 10) continue;
        near++;
        expect(shape.distance(p.x, p.z)).toBeLessThan(65);
      }
    });
    expect(near).toBeGreaterThan(0);
    scenery.dispose();
  });
  it.each(['japan', 'pirate', 'meadow'])(
    'covers a translated long %s world with no visible water rim',
    biome => {
      vi.spyOn(TabletopBuilder, 'buildTabletopEnvironment').mockImplementation(
        () => new THREE.Group(),
      );
      vi.spyOn(ArcadeBuilder, 'buildArcadeEnvironment').mockImplementation(() => new THREE.Group());
      const injector = Injector.create({
        providers: [
          { provide: NgZone, useValue: { runOutsideAngular: (fn: () => void): void => fn() } },
          { provide: AssetCacheService, useValue: { load: vi.fn() } },
          { provide: AvatarModularService, useValue: {} },
          { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
          provideWorldAudioTesting(),
        ],
      });
      const world = runInInjectionContext(injector, () => new World3dService());
      const state = world as unknown as EnvironmentInternals;
      state.biome = biome;
      state.sx = 2;
      state.sz = Math.sqrt(3);
      state.layout = {
        tiles: [
          { q: 100, r: 0 },
          { q: 400, r: 0 },
        ],
        roads: [],
        waters: [],
        islets: [{ q: 450, r: 0 }],
        ridge: [],
        boundR: 450,
      } as unknown as WorldLayout;
      vi.spyOn(state, 'applyBiome').mockImplementation(() => undefined);
      vi.spyOn(state, 'buildJapanClouds').mockImplementation(() => undefined);
      vi.spyOn(state, 'buildMeadowSurroundings').mockResolvedValue(new THREE.Group());
      world.applyTheme('tabletop');
      const bounds = new THREE.Box3().setFromObject(state.ocean.mesh);
      expect(bounds.min.x).toBeLessThanOrEqual(200 - 330);
      expect(bounds.max.x).toBeGreaterThanOrEqual(900 + 330);
      expect(bounds.min.z).toBeLessThanOrEqual(-330);
      expect(bounds.max.z).toBeGreaterThanOrEqual(330);
      world.applyTheme('arcade');
      if (biome !== 'meadow') {
        const arcade = new THREE.Box3().setFromObject(state.ocean.mesh);
        expect(arcade.min.x).toBeLessThanOrEqual(200 - 330);
        expect(arcade.max.x).toBeGreaterThanOrEqual(900 + 330);
      }
    },
  );

  it('places snow trees beside all stretches of a long road', () => {
    const land = Array.from({ length: 101 }, (_, i) => ({ x: 200 + i * 2, z: -50, radius: 1.6 }));
    const shape = worldFootprint(land);
    const scenery = buildSnowScenery(300, -50, 100, [], shape);
    const trees = scenery.group.getObjectByName('snow-tree-trunks') as THREE.InstancedMesh;
    const matrix = new THREE.Matrix4();
    const points = Array.from({ length: trees.count }, (_, i) => {
      trees.getMatrixAt(i, matrix);
      return new THREE.Vector3().setFromMatrixPosition(matrix);
    });
    for (const p of points) expect(shape.distance(p.x, p.z)).toBeLessThan(35);
    for (const x of [220, 300, 380])
      expect(Math.min(...points.map(p => Math.hypot(p.x - x, p.z + 50)))).toBeLessThan(30);
    scenery.dispose();
  });
});
