import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { JAPAN_KIT, JAPAN_FIT } from '../domain/world-gen/japan-kit';
import { ADVENTURER_NPC_MODEL } from '../domain/world-gen/world-gen';
import type { NpcKind } from '../domain/npc/npc-dialogue';
import { AvatarModularService } from './avatar-modular.service';
import { World3dService } from './world-3d.service';
import { JAPAN_ATMOSPHERE } from './japan-scenery';

interface JapanInternals {
  biome: string;
  scene: THREE.Scene;
  inStore: boolean;
  lastNearMarketId: string | null;
  japanCityGroup: THREE.Group | null;
  japanApartmentGroup: THREE.Group | null;
  japanCloudGroup: THREE.Group | null;
  environmentGroup: THREE.Group | null;
  tabletopBg: THREE.Texture | null;
  arcadeBg: THREE.Texture | null;
  currentTheme: 'tabletop' | 'arcade';
  ocean: { mesh: THREE.Mesh } | null;
  japanTabletopRidge: THREE.Object3D[];
  dirLight: THREE.DirectionalLight | null;
  accentLight1: THREE.PointLight | null;
  islandCenterX: number;
  islandCenterZ: number;
  setupMaritimeEnvironment(radius: number): void;
  buildJapanClouds(radius: number): void;
  addDistantCities(cx: number, cz: number, islandR: number): Promise<void>;
  resetJapanState(): void;
  npcBaseScale(kind: NpcKind, model: string): number | undefined;
  updateMarketProximity(market: { moduleId: string } | null): void;
}

function setup(load: () => Promise<THREE.Group>): {
  world: World3dService;
  internals: JapanInternals;
  logger: { error: ReturnType<typeof vi.fn> };
} {
  const logger = { error: vi.fn(), warn: vi.fn(), info: vi.fn(), debug: vi.fn() };
  TestBed.configureTestingModule({
    providers: [
      World3dService,
      { provide: AssetCacheService, useValue: { load } },
      { provide: AvatarModularService, useValue: {} },
      { provide: LoggerService, useValue: logger },
    ],
  });
  const world = TestBed.inject(World3dService);
  const internals = world as unknown as JapanInternals;
  internals.biome = 'japan';
  return { world, internals, logger };
}

describe('World3dService Japan scenery', () => {
  it('centers the ocean color gradient on a translated island', () => {
    const { internals } = setup(() => Promise.resolve(new THREE.Group()));
    internals.islandCenterX = 70;
    internals.islandCenterZ = -35;
    vi.spyOn(internals, 'buildJapanClouds').mockImplementation(() => undefined);
    internals.setupMaritimeEnvironment(20);
    const geometry = internals.ocean!.mesh.geometry;
    const positions = geometry.getAttribute('position');
    const colors = geometry.getAttribute('color');
    let index = 0;
    let nearest = Infinity;
    for (let i = 0; i < positions.count; i++) {
      const distance = Math.hypot(
        positions.getX(i) + internals.ocean!.mesh.position.x - 70,
        positions.getZ(i) + internals.ocean!.mesh.position.z + 35,
      );
      if (distance < nearest) {
        nearest = distance;
        index = i;
      }
    }
    const shore = new THREE.Color(JAPAN_ATMOSPHERE.sea.shore);
    expect(colors.getX(index)).toBeCloseTo(shore.r, 5);
    expect(colors.getY(index)).toBeCloseTo(shore.g, 5);
    expect(colors.getZ(index)).toBeCloseTo(shore.b, 5);
    geometry.dispose();
  });
  it('keeps the tabletop usable after construction failure, including FX toggles', async () => {
    const { world, internals, logger } = setup(() => Promise.resolve(new THREE.Group()));
    internals.environmentGroup = new THREE.Group();
    const ridge = new THREE.Group();
    internals.japanTabletopRidge = [ridge];
    const build = vi.spyOn(THREE.BufferGeometry.prototype, 'clone').mockImplementation(() => {
      throw new Error('geometry failure');
    });
    try {
      await expect(internals.addDistantCities(0, 0, 10)).resolves.toBeUndefined();
      world.setEffectsEnabled(false);
      world.setEffectsEnabled(true);
      expect(internals.environmentGroup.visible).toBe(true);
      expect(ridge.visible).toBe(true);
      expect(internals.japanCityGroup).toBeNull();
      expect(logger.error).toHaveBeenCalled();
      build.mockRestore();
      await internals.addDistantCities(0, 0, 10);
      expect(internals.japanCityGroup).not.toBeNull();
      expect(internals.environmentGroup.visible).toBe(false);
      internals.resetJapanState();
    } finally {
      build.mockRestore();
    }
  });
  it('keeps the outdoor landscape visible when walking into and out of market proximity', async () => {
    const { world, internals } = setup(() => Promise.resolve(new THREE.Group()));
    await internals.addDistantCities(0, 0, 10);
    const enterStore = vi.spyOn(world, 'setInStore');
    internals.updateMarketProximity({ moduleId: '__market' });
    expect(internals.lastNearMarketId).toBe('__market');
    expect(internals.japanCityGroup!.visible).toBe(true);
    internals.updateMarketProximity(null);
    expect(internals.lastNearMarketId).toBeNull();
    expect(internals.japanCityGroup!.visible).toBe(true);
    expect(enterStore).not.toHaveBeenCalled();
  });
  it('replaces the old rock ring and room accent lights only while immersive scenery is active', () => {
    const { world, internals } = setup(() => Promise.resolve(new THREE.Group()));
    const ridge = new THREE.Group();
    internals.japanTabletopRidge = [ridge];
    internals.dirLight = new THREE.DirectionalLight();
    internals.accentLight1 = new THREE.PointLight();
    world.setEffectsEnabled(true);
    expect(ridge.visible).toBe(false);
    expect(internals.accentLight1.visible).toBe(false);
    world.setEffectsEnabled(false);
    expect(ridge.visible).toBe(true);
    expect(internals.accentLight1.visible).toBe(true);
  });
  it('builds Fuji and a grounded coast even when external scenery assets are unavailable', async () => {
    const load = vi.fn(() => Promise.reject(new Error('offline')));
    const { internals } = setup(load);
    await internals.addDistantCities(12, -8, 20);
    const scenery = internals.japanCityGroup;
    expect(scenery).not.toBeNull();
    expect(scenery!.getObjectByName('mount-fuji')).toBeDefined();
    expect(scenery!.getObjectByName('coastal-villages')).toBeDefined();
    expect(load).not.toHaveBeenCalled();
  });

  it('releases generated geometry and materials exactly once when leaving the world', async () => {
    const { internals } = setup(() => Promise.resolve(new THREE.Group()));
    await internals.addDistantCities(0, 0, 10);
    const group = internals.japanCityGroup!;
    const disposed: ReturnType<typeof vi.spyOn>[] = [];
    group.traverse(object => {
      if (!(object instanceof THREE.Mesh)) return;
      disposed.push(vi.spyOn(object.geometry, 'dispose'));
      const materials = Array.isArray(object.material) ? object.material : [object.material];
      materials.forEach(material => disposed.push(vi.spyOn(material, 'dispose')));
    });
    internals.resetJapanState();
    internals.resetJapanState();
    expect(disposed.length).toBeGreaterThan(0);
    disposed.forEach(spy => expect(spy).toHaveBeenCalledTimes(1));
    expect(group.parent).toBeNull();
    expect(internals.japanCityGroup).toBeNull();
  });

  it('goes back outside when the apartment fails and tries again on the next entry', async () => {
    let calls = 0;
    const load = (): Promise<THREE.Group> => {
      calls += 1;
      return calls === 1 ? Promise.reject(new Error('boom')) : Promise.resolve(new THREE.Group());
    };
    const { world, internals, logger } = setup(load);

    await expect(world.setInStore(true)).resolves.toBeUndefined();
    expect(internals.inStore).toBe(false);
    expect(logger.error).toHaveBeenCalledTimes(1);
    expect(internals.japanApartmentGroup).toBeNull();

    await world.setInStore(true);
    expect(internals.inStore).toBe(true);
    expect(internals.japanApartmentGroup).not.toBeNull();
    expect(calls).toBe(2);
  });

  it('forgets the store, the market and the scenery of the previous world', async () => {
    const { world, internals } = setup(() => Promise.resolve(new THREE.Group()));
    await world.setInStore(true);
    internals.lastNearMarketId = 'm1';
    expect(internals.japanApartmentGroup).not.toBeNull();

    internals.resetJapanState();

    expect(internals.inStore).toBe(false);
    expect(internals.lastNearMarketId).toBeNull();
    expect(internals.japanApartmentGroup).toBeNull();
    expect(internals.japanCityGroup).toBeNull();
  });

  it('takes the panda scale from the Japan kit and leaves the librarian rig alone', () => {
    const { internals } = setup(() => Promise.resolve(new THREE.Group()));

    expect(internals.npcBaseScale('adventurer', JAPAN_KIT.panda)).toBe(
      JAPAN_FIT[JAPAN_KIT.panda].s,
    );
    expect(internals.npcBaseScale('adventurer', ADVENTURER_NPC_MODEL)).toBeUndefined();
    expect(internals.npcBaseScale('alien', 'assets/space/alien.glb')).toBe(0.38);
  });

  it('shows the skyline outside and the apartment inside, and hides both with the X key', async () => {
    const model = (): Promise<THREE.Group> => {
      const g = new THREE.Group();
      g.add(new THREE.Mesh(new THREE.BoxGeometry(), new THREE.MeshStandardMaterial()));
      return Promise.resolve(g);
    };
    const { world, internals } = setup(model);
    await internals.addDistantCities(0, 0, 10);
    await world.setInStore(true);
    const city = internals.japanCityGroup!;
    const apartment = internals.japanApartmentGroup!;

    expect([city.visible, apartment.visible]).toEqual([false, true]);

    world.setEffectsEnabled(false);
    expect([city.visible, apartment.visible]).toEqual([false, false]);

    await world.setInStore(false);
    expect([city.visible, apartment.visible]).toEqual([false, false]);

    world.setEffectsEnabled(true);
    expect([city.visible, apartment.visible]).toEqual([true, false]);
  });

  it('restores the tabletop environment on FX OFF and open-water sky on FX ON', () => {
    const { world, internals } = setup(() => Promise.resolve(new THREE.Group()));
    internals.environmentGroup = new THREE.Group();
    internals.scene.add(internals.environmentGroup);
    internals.tabletopBg = new THREE.Texture();
    internals.ocean = { mesh: new THREE.Mesh() };
    internals.scene.add(internals.ocean.mesh);
    internals.japanCloudGroup = new THREE.Group();
    internals.scene.add(internals.japanCloudGroup);

    world.setEffectsEnabled(true);
    expect(internals.environmentGroup.visible).toBe(false);
    expect(internals.ocean.mesh.visible).toBe(true);
    expect(internals.japanCloudGroup.visible).toBe(true);

    world.setEffectsEnabled(false);
    expect(internals.environmentGroup.visible).toBe(true);
    expect(internals.ocean.mesh.visible).toBe(false);
    expect(internals.japanCloudGroup.visible).toBe(false);
    expect(internals.scene.background).toBe(internals.tabletopBg);

    world.setEffectsEnabled(true);
    expect(internals.environmentGroup.visible).toBe(false);
    expect(internals.ocean.mesh.visible).toBe(true);
    expect(internals.japanCloudGroup.visible).toBe(true);
    expect((internals.scene.background as THREE.Color).getHex()).toBe(JAPAN_ATMOSPHERE.sky);
  });
  it('does not let a delayed room texture overwrite the active Japan sky when FX is ON', () => {
    const { world, internals } = setup(() => Promise.resolve(new THREE.Group()));
    world.setEffectsEnabled(true);

    let finishLoad: Parameters<THREE.TextureLoader['load']>[1];
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      finishLoad = onLoad;
      return new THREE.Texture();
    });

    (world as unknown as { loadBackground(theme: string): void }).loadBackground('tabletop');
    const loadedTexture = new THREE.Texture(document.createElement('img'));
    expect(finishLoad).toBeDefined();
    finishLoad!(loadedTexture);

    expect((internals.scene.background as THREE.Color).getHex()).toBe(JAPAN_ATMOSPHERE.sky);

    world.setEffectsEnabled(false);
    expect(internals.scene.background).toBe(loadedTexture);
  });
});
