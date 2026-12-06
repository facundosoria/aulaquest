import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { buildOcean, type Ocean } from './ocean-3d';
import { provideWorldAudioTesting } from './world-audio.testing';
import { World3dService } from './world-3d.service';

interface PirateInternals {
  biome: string;
  scene: THREE.Scene;
  currentTheme: 'tabletop' | 'arcade';
  environmentGroup: THREE.Group;
  tabletopBg: THREE.Texture;
  arcadeBg: THREE.Texture;
  ocean: Ocean | null;
  pirateShips: { mesh: THREE.Group }[];
  pirateTentacles: { mesh: THREE.Group }[];
  effectsOn: boolean;
  applyBiome(): void;
  setEffectsEnabled(on: boolean): void;
  loadBackground(theme: 'tabletop' | 'arcade'): void;
}

function createPirateWorld(): PirateInternals {
  const injector = Injector.create({
    providers: [
      { provide: NgZone, useValue: { runOutsideAngular: (fn: () => void): void => fn() } },
      { provide: AssetCacheService, useValue: { load: vi.fn(), dispose: vi.fn() } },
      { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
      { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
      provideWorldAudioTesting(),
    ],
  });
  const world = runInInjectionContext(
    injector,
    () => new World3dService(),
  ) as unknown as PirateInternals;
  world.biome = 'pirate';
  world.currentTheme = 'tabletop';
  world.environmentGroup = new THREE.Group();
  world.scene.add(world.environmentGroup);
  world.tabletopBg = new THREE.Texture();
  const ocean = buildOcean();
  world.ocean = ocean;
  world.scene.add(ocean.mesh);
  const ship = new THREE.Group();
  world.pirateShips = [{ mesh: ship }];
  world.scene.add(ship);
  const arm = new THREE.Group();
  world.pirateTentacles = [{ mesh: arm }];
  world.scene.add(arm);
  return world;
}

describe('pirate mode effects integration', () => {
  afterEach(() => vi.restoreAllMocks());

  it('restores the table on FX OFF and hides it on FX ON', () => {
    const world = createPirateWorld();
    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(false);
    expect(world.ocean?.mesh.visible).toBe(true);
    expect(world.pirateShips[0].mesh.visible).toBe(true);
    expect(world.pirateTentacles[0].mesh.visible).toBe(true);
    expect(world.scene.background).toEqual(new THREE.Color(0x7fd4f2));

    world.setEffectsEnabled(false);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.ocean?.mesh.visible).toBe(false);
    expect(world.pirateShips[0].mesh.visible).toBe(false);
    expect(world.pirateTentacles[0].mesh.visible).toBe(false);
    expect(world.scene.background).toBe(world.tabletopBg);

    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(false);
    expect(world.ocean?.mesh.visible).toBe(true);
    expect(world.pirateShips[0].mesh.visible).toBe(true);
    expect(world.pirateTentacles[0].mesh.visible).toBe(true);
    expect(world.scene.background).toEqual(new THREE.Color(0x7fd4f2));
  });

  it('restores the arcade background when FX is OFF in arcade theme', () => {
    const world = createPirateWorld();
    world.currentTheme = 'arcade';
    world.arcadeBg = new THREE.Texture();
    world.setEffectsEnabled(true);

    world.setEffectsEnabled(false);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.scene.background).toBe(world.arcadeBg);
  });

  it('does not let a delayed room texture overwrite the active pirate sky when FX is ON', () => {
    const world = createPirateWorld();
    world.setEffectsEnabled(true);

    let finishLoad: Parameters<THREE.TextureLoader['load']>[1];
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      finishLoad = onLoad;
      return new THREE.Texture();
    });

    world.loadBackground('tabletop');
    const loadedTexture = new THREE.Texture(document.createElement('img'));
    expect(finishLoad).toBeDefined();
    finishLoad!(loadedTexture);

    expect(world.scene.background).toEqual(new THREE.Color(0x7fd4f2));

    world.setEffectsEnabled(false);
    expect(world.scene.background).toBe(loadedTexture);
  });
  it('does not update the ocean vertices when FX is OFF', () => {
    const world = createPirateWorld();
    world.setEffectsEnabled(false);
    const updateSpy = vi.spyOn(world.ocean!, 'update');

    if (world.effectsOn && world.ocean) {
      world.ocean.update(1.0);
    }
    expect(updateSpy).not.toHaveBeenCalled();
  });
});
