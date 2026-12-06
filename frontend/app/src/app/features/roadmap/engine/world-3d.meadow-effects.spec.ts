import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { TabletopBuilder } from './tabletop-props';
import { World3dService } from './world-3d.service';
import { WorldTextures } from './world-3d.textures';
import { buildOcean } from './ocean-3d';
import type { EnvironmentTheme } from '../data-access/theme/theme.service';

const MEADOW_SKY = 0x87ceeb;
const TABLETOP_BG = 0x231610;

interface MeadowInternals {
  scene: THREE.Scene;
  biome: string;
  currentTheme: EnvironmentTheme;
  effectsOn: boolean;
  reducedMotion: boolean;
  isDestroyed: boolean;
  meadowGeneration: number;
  meadowSceneryGroup: THREE.Group | null;
  meadowCloudsGroup: THREE.Group | null;
  environmentGroup: THREE.Group | null;
  ocean: { mesh: THREE.Mesh } | null;
  originalHexTerrain: { group: THREE.Group } | null;
  clouds: THREE.Object3D[];
  hemiLight: THREE.HemisphereLight | null;
  dirLight: THREE.DirectionalLight | null;
  accentLight1: THREE.PointLight | null;
  accentLight2: THREE.PointLight | null;
  tabletopBg: THREE.Texture | null;
  applyMeadowEffectsState(on: boolean): void;
  resetMeadowScenery(): void;
  stopMeadowClouds(): void;
  buildMeadowSurroundings(cx: number, cz: number, islandRadius: number): Promise<THREE.Group>;
  disposeGroup(group: THREE.Group | null): void;
  applyBiome(): void;
  updateOcean(time: number): void;
  syncOceanWaterTiles(): void;
}

describe('World3dService meadow immersive surroundings', () => {
  let world: World3dService;
  let internals: MeadowInternals;
  const logger = { error: vi.fn(), warn: vi.fn(), info: vi.fn(), debug: vi.fn() };
  let mockLoad: ReturnType<typeof vi.fn>;

  const createDummyMeshGroup = (): THREE.Group => {
    const mesh = new THREE.Mesh(new THREE.BufferGeometry(), new THREE.MeshStandardMaterial());
    const group = new THREE.Group();
    group.add(mesh);
    return group;
  };

  beforeEach(() => {
    vi.clearAllMocks();
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      const tex = new THREE.Texture<HTMLImageElement>();
      if (onLoad) onLoad(tex);
      return tex;
    });

    vi.spyOn(TabletopBuilder, 'buildTabletopEnvironment').mockImplementation(
      () => new THREE.Group(),
    );

    mockLoad = vi.fn().mockImplementation(() => Promise.resolve(createDummyMeshGroup()));

    const fakeNgZone = {
      runOutsideAngular: <T>(fn: () => T): T => fn(),
      run: <T>(fn: () => T): T => fn(),
    } as unknown as NgZone;

    const injector = Injector.create({
      providers: [
        { provide: NgZone, useValue: fakeNgZone },
        {
          provide: AssetCacheService,
          useValue: {
            load: mockLoad,
            loadClips: vi.fn().mockResolvedValue([]),
            dispose: vi.fn(),
          },
        },
        { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
        provideWorldAudioTesting(),
        { provide: LoggerService, useValue: logger },
      ],
    });

    world = runInInjectionContext(injector, () => new World3dService());
    internals = world as unknown as MeadowInternals;
    internals.biome = 'meadow';
    internals.currentTheme = 'tabletop';
  });

  it.each(['meadow', 'japan', 'pirate'])(
    'animates the water in %s while respecting FX and reduced motion',
    biome => {
      internals.biome = biome;
      const ocean = buildOcean();
      internals.ocean = ocean;
      internals.effectsOn = true;
      internals.reducedMotion = false;
      const positions = ocean.mesh.geometry.getAttribute('position') as THREE.BufferAttribute;
      const before = positions.getY(0);
      expect(typeof internals.updateOcean).toBe('function');
      internals.updateOcean(2);
      expect(positions.getY(0)).not.toBe(before);
      const version = positions.version;
      internals.effectsOn = false;
      internals.updateOcean(3);
      expect(positions.version).toBe(version);
      internals.effectsOn = true;
      internals.reducedMotion = true;
      internals.updateOcean(4);
      expect(positions.version).toBe(version);
      ocean.mesh.geometry.dispose();
      (ocean.mesh.material as THREE.Material).dispose();
    },
  );

  it('shows a single water surface and restores the hex water when the ocean is hidden', () => {
    const group = new THREE.Group();
    const water = new THREE.Mesh();
    const land = new THREE.Mesh();
    water.userData['oceanWaterTile'] = true;
    group.add(water, land);
    internals.originalHexTerrain = { group };
    const ocean = buildOcean();
    internals.ocean = ocean;
    internals.effectsOn = true;
    internals.syncOceanWaterTiles();
    expect(water.visible).toBe(false);
    expect(land.visible).toBe(true);
    internals.effectsOn = false;
    internals.syncOceanWaterTiles();
    expect(water.visible).toBe(true);
    ocean.dispose();
  });

  describe('applyMeadowEffectsState & arcade theme isolation', () => {
    it('switches between immersive lake scenery and tabletop board aesthetic in tabletop theme', () => {
      const environmentGroup = new THREE.Group();
      const meadowSceneryGroup = new THREE.Group();
      const meadowCloudsGroup = new THREE.Group();
      const oceanMesh = new THREE.Mesh();
      const cloudMesh = new THREE.Mesh();

      internals.environmentGroup = environmentGroup;
      internals.meadowSceneryGroup = meadowSceneryGroup;
      internals.meadowCloudsGroup = meadowCloudsGroup;
      internals.ocean = { mesh: oceanMesh };
      internals.clouds = [cloudMesh];

      internals.hemiLight = new THREE.HemisphereLight();
      internals.dirLight = new THREE.DirectionalLight();
      internals.accentLight1 = new THREE.PointLight();
      internals.accentLight2 = new THREE.PointLight();

      // FX ON: Immersive lake
      internals.applyMeadowEffectsState(true);

      expect(environmentGroup.visible).toBe(false);
      expect(meadowSceneryGroup.visible).toBe(true);
      expect(meadowCloudsGroup.visible).toBe(true);
      expect(oceanMesh.visible).toBe(true);
      expect(cloudMesh.visible).toBe(true);
      expect(internals.scene.background).toBeInstanceOf(THREE.Color);
      expect((internals.scene.background as THREE.Color).getHex()).toBe(MEADOW_SKY);
      expect(internals.scene.fog).toBeInstanceOf(THREE.Fog);
      expect((internals.scene.fog as THREE.Fog).color.getHex()).toBe(MEADOW_SKY);
      expect(internals.accentLight1.visible).toBe(false);

      // FX OFF: Tabletop board
      internals.applyMeadowEffectsState(false);

      expect(environmentGroup.visible).toBe(true);
      expect(meadowSceneryGroup.visible).toBe(false);
      expect(meadowCloudsGroup.visible).toBe(false);
      expect(oceanMesh.visible).toBe(false);
      expect(cloudMesh.visible).toBe(false);
      expect((internals.scene.background as THREE.Color).getHex()).toBe(TABLETOP_BG);
      expect((internals.scene.fog as THREE.Fog).color.getHex()).toBe(TABLETOP_BG);
      expect(internals.accentLight1.visible).toBe(true);
    });

    it('ignores calls if the current biome is not meadow', () => {
      internals.biome = 'japan';
      const meadowSceneryGroup = new THREE.Group();
      internals.meadowSceneryGroup = meadowSceneryGroup;

      internals.applyMeadowEffectsState(false);
      expect(meadowSceneryGroup.visible).toBe(true);
    });

    it('exits early and leaves arcade environment and lighting intact when in arcade theme', () => {
      world.applyTheme('arcade');
      expect(internals.currentTheme).toBe('arcade');
      expect(internals.environmentGroup?.visible).toBe(true);
      expect(internals.ocean).toBeNull();
      expect(internals.meadowSceneryGroup).toBeNull();

      // Toggling FX in arcade theme must not override arcade background, fog, or environment
      world.setEffectsEnabled(false);
      expect(internals.environmentGroup?.visible).toBe(true);

      world.setEffectsEnabled(true);
      expect(internals.environmentGroup?.visible).toBe(true);
    });
  });

  describe('loadBackground asynchronous behavior', () => {
    it('does not clobber meadow sky with game_store_bg when FX is ON', () => {
      let resolveTexture!: (tex: THREE.Texture<HTMLImageElement>) => void;
      vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
        resolveTexture = onLoad as (tex: THREE.Texture<HTMLImageElement>) => void;
        return new THREE.Texture<HTMLImageElement>();
      });

      world.setEffectsEnabled(true);
      world.applyTheme('tabletop');

      // The sky must be set to meadow sky
      expect(internals.scene.background).toBeInstanceOf(THREE.Color);
      expect((internals.scene.background as THREE.Color).getHex()).toBe(MEADOW_SKY);

      // Now texture completes asynchronously
      const loadedTex = new THREE.Texture<HTMLImageElement>();
      resolveTexture(loadedTex);

      // Sky must NOT be clobbered
      expect(internals.scene.background).not.toBe(loadedTex);
      expect(internals.scene.background).toBeInstanceOf(THREE.Color);
      expect((internals.scene.background as THREE.Color).getHex()).toBe(MEADOW_SKY);

      // When switching effects off, it should use the loaded texture
      world.setEffectsEnabled(false);
      expect(internals.scene.background).toBe(loadedTex);
    });
  });

  describe('resetMeadowScenery & cloud lifecycle across theme and biome changes', () => {
    it('cleans up satellite islands and increments generation without destroying clouds', () => {
      const sceneryGroup = new THREE.Group();
      const cloudsGroup = new THREE.Group();
      const cloud = new THREE.Mesh();

      internals.meadowSceneryGroup = sceneryGroup;
      internals.meadowCloudsGroup = cloudsGroup;
      internals.clouds = [cloud];
      internals.scene.add(sceneryGroup);
      internals.scene.add(cloudsGroup);

      const genBefore = internals.meadowGeneration;
      internals.resetMeadowScenery();

      expect(internals.meadowGeneration).toBe(genBefore + 1);
      expect(internals.meadowSceneryGroup).toBeNull();
      expect(internals.scene.children).not.toContain(sceneryGroup);

      // Clouds must remain untouched across resetMeadowScenery
      expect(internals.meadowCloudsGroup).toBe(cloudsGroup);
      expect(internals.clouds).toContain(cloud);
      expect(internals.scene.children).toContain(cloudsGroup);
    });

    it('hides clouds in arcade and restores them upon returning to tabletop without layout rebuild', () => {
      const cloudsGroup = new THREE.Group();
      internals.meadowCloudsGroup = cloudsGroup;
      internals.scene.add(cloudsGroup);
      world.setEffectsEnabled(true);

      // Switch to arcade: clouds must hide
      world.applyTheme('arcade');
      expect(cloudsGroup.visible).toBe(false);
      expect(internals.meadowCloudsGroup).toBe(cloudsGroup);

      // Switch back to tabletop: clouds must restore visibility
      world.applyTheme('tabletop');
      expect(cloudsGroup.visible).toBe(true);
      expect(internals.meadowCloudsGroup).toBe(cloudsGroup);
    });

    it('cleans up meadow clouds and preserves Japan cloud animation sprites when switching to japan biome in applyTheme', () => {
      vi.spyOn(WorldTextures.prototype, 'fogTexture').mockImplementation(
        () => new THREE.Texture<HTMLImageElement>(),
      );

      const meadowClouds = new THREE.Group();
      const meadowCloudMesh = new THREE.Mesh();
      meadowClouds.add(meadowCloudMesh);
      internals.meadowCloudsGroup = meadowClouds;
      internals.clouds = [meadowCloudMesh];
      internals.scene.add(meadowClouds);

      // User switches to Japan biome and applies theme
      internals.biome = 'japan';
      world.applyTheme('tabletop');

      // Meadow clouds group must be disposed and removed
      expect(internals.meadowCloudsGroup).toBeNull();
      expect(internals.scene.children).not.toContain(meadowClouds);

      // Japan clouds must be created (9 sprites) and NOT wiped from this.clouds
      expect(internals.clouds.length).toBe(9);
      for (const c of internals.clouds) {
        expect(c).toBeInstanceOf(THREE.Sprite);
      }
    });

    it('cleans up meadow clouds when switching to space biome in applyTheme', () => {
      const meadowClouds = new THREE.Group();
      const meadowCloudMesh = new THREE.Mesh();
      meadowClouds.add(meadowCloudMesh);
      internals.meadowCloudsGroup = meadowClouds;
      internals.clouds = [meadowCloudMesh];
      internals.scene.add(meadowClouds);

      internals.biome = 'space';
      world.applyTheme('tabletop');

      expect(internals.meadowCloudsGroup).toBeNull();
      expect(internals.scene.children).not.toContain(meadowClouds);
      expect(internals.clouds).toEqual([]);
    });

    it('disposes cloned cloud materials owned by world on stopMeadowClouds', () => {
      const cloudsGroup = new THREE.Group();
      const geom = new THREE.BufferGeometry();
      const mat = new THREE.MeshStandardMaterial();
      mat.userData['ownedByWorld'] = true;
      const disposeSpy = vi.spyOn(mat, 'dispose');
      const mesh = new THREE.Mesh(geom, mat);
      cloudsGroup.add(mesh);

      internals.meadowCloudsGroup = cloudsGroup;
      internals.scene.add(cloudsGroup);

      internals.stopMeadowClouds();

      expect(disposeSpy).toHaveBeenCalled();
      expect(internals.meadowCloudsGroup).toBeNull();
      expect(internals.scene.children).not.toContain(cloudsGroup);
    });
  });

  describe('applyTheme stale load cancellation & WebGL leak prevention', () => {
    it('disposes the returned group via the real applyTheme guard when generation increments during load', async () => {
      const disposeSpy = vi.spyOn(internals, 'disposeGroup');

      let resolveDeferredLoad!: (group: THREE.Group) => void;
      const deferredLoadPromise = new Promise<THREE.Group>(resolve => {
        resolveDeferredLoad = resolve;
      });
      mockLoad.mockReturnValue(deferredLoadPromise);

      // 1. Start initial build in tabletop theme
      world.applyTheme('tabletop');

      // 2. Invalidate while loading by resetting scenery (or re-applying theme)
      internals.resetMeadowScenery();

      // 3. Resolve the deferred asset loading
      resolveDeferredLoad(createDummyMeshGroup());
      await new Promise(r => setTimeout(r, 10));

      // 4. The real guard in applyTheme must discard and dispose the obsolete group
      expect(disposeSpy).toHaveBeenCalled();
      expect(internals.meadowSceneryGroup).toBeNull();
    });

    it('disposes the returned group via the real applyTheme guard if biome changes during load', async () => {
      const disposeSpy = vi.spyOn(internals, 'disposeGroup');

      let resolveDeferredLoad!: (group: THREE.Group) => void;
      const deferredLoadPromise = new Promise<THREE.Group>(resolve => {
        resolveDeferredLoad = resolve;
      });
      mockLoad.mockReturnValue(deferredLoadPromise);

      // 1. Start build in meadow
      world.applyTheme('tabletop');

      // 2. User navigates to space biome while loading
      internals.biome = 'space';

      // 3. Resolve loading
      resolveDeferredLoad(createDummyMeshGroup());
      await new Promise(r => setTimeout(r, 10));

      // 4. The real guard in applyTheme must discard and dispose the group
      expect(disposeSpy).toHaveBeenCalled();
      expect(internals.meadowSceneryGroup).toBeNull();
    });

    it('disposes the returned group via the real applyTheme guard if theme changes to arcade during load', async () => {
      const disposeSpy = vi.spyOn(internals, 'disposeGroup');

      let resolveDeferredLoad!: (group: THREE.Group) => void;
      const deferredLoadPromise = new Promise<THREE.Group>(resolve => {
        resolveDeferredLoad = resolve;
      });
      mockLoad.mockReturnValue(deferredLoadPromise);

      // 1. Start build in tabletop
      world.applyTheme('tabletop');

      // 2. Theme switches to arcade while loading
      internals.currentTheme = 'arcade';
      internals.resetMeadowScenery();

      // 3. Resolve loading
      resolveDeferredLoad(createDummyMeshGroup());
      await new Promise(r => setTimeout(r, 10));

      // 4. Group discarded and disposed
      expect(disposeSpy).toHaveBeenCalled();
      expect(internals.meadowSceneryGroup).toBeNull();
    });
  });

  describe('buildMeadowSurroundings assembly & structure', () => {
    it('constructs 5 satellite islands with properly placed and grounded tiles and props', async () => {
      const islandRadius = 20;
      const group = await internals.buildMeadowSurroundings(0, 0, islandRadius);

      expect(group).toBeInstanceOf(THREE.Group);
      expect(group.children.length).toBe(5);

      const expectedNames = [
        'TowerIsland',
        'WindmillIsland',
        'DistantMountainIsland',
        'SanctuaryIsland',
        'MeadowBayIsland',
      ];

      for (const child of group.children) {
        const island = child as THREE.Group;
        expect(island).toBeInstanceOf(THREE.Group);
        expect(expectedNames).toContain(island.name);

        // Island distance must be outside the main board
        const dist = Math.hypot(island.position.x, island.position.z);
        expect(dist).toBeGreaterThanOrEqual(islandRadius + 15);
        expect(island.position.y).toBe(0);

        // Island must have between 5 and 25 hexagons (each hex adds at least 1 mesh)
        // With props, children count is >= tile count
        expect(island.children.length).toBeGreaterThanOrEqual(8);
        expect(island.children.length).toBeLessThanOrEqual(30);

        // Every child mesh / group must be grounded at y = 0
        for (const child of island.children) {
          expect(child.position.y).toBe(0);
        }
      }
    });
  });
});
