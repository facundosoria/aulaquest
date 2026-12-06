import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { World3dService } from './world-3d.service';

interface SpaceInternals {
  biome: string;
  scene: THREE.Scene;
  currentTheme: 'tabletop' | 'arcade';
  environmentGroup: THREE.Group;
  tabletopBg: THREE.Texture;
  arcadeBg: THREE.Texture;
  spaceSky: THREE.Group | null;
  stars: THREE.Points | null;
  planets: { g: THREE.Group }[];
  earth: THREE.Mesh | null;
  effectsOn: boolean;
  applyBiome(): void;
  setEffectsEnabled(on: boolean): void;
  loadBackground(theme: 'tabletop' | 'arcade'): void;
  startSpaceSky(): void;
  disposeGroup(g: THREE.Group): void;
}

function createSpaceWorld(): SpaceInternals {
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
  ) as unknown as SpaceInternals;
  world.biome = 'space';
  world.currentTheme = 'tabletop';
  world.environmentGroup = new THREE.Group();
  world.scene.add(world.environmentGroup);
  world.tabletopBg = new THREE.Texture();
  world.stars = new THREE.Points(new THREE.BufferGeometry(), new THREE.PointsMaterial());
  world.scene.add(world.stars);
  world.startSpaceSky();
  const dummyPlanet = new THREE.Group();
  world.scene.add(dummyPlanet);
  world.planets = [{ g: dummyPlanet }];
  return world;
}

describe('space mode effects integration', () => {
  afterEach(() => vi.restoreAllMocks());

  it('restores the table on FX OFF and hides it on FX ON', () => {
    const world = createSpaceWorld();
    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(false);
    expect(world.spaceSky?.visible).toBe(true);
    expect(world.stars?.visible).toBe(true);
    expect(world.planets[0].g.visible).toBe(true);
    expect(world.earth?.visible).toBe(true);

    world.setEffectsEnabled(false);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.spaceSky?.visible).toBe(false);
    expect(world.stars?.visible).toBe(false);
    expect(world.planets[0].g.visible).toBe(false);
    expect(world.earth?.visible).toBe(false);
    expect(world.scene.background).toBe(world.tabletopBg);

    world.setEffectsEnabled(true);
    expect(world.environmentGroup.visible).toBe(false);
    expect(world.spaceSky?.visible).toBe(true);
    expect(world.stars?.visible).toBe(true);
    expect(world.planets[0].g.visible).toBe(true);
    expect(world.earth?.visible).toBe(true);
  });

  it('restores the arcade background when FX is OFF in arcade theme', () => {
    const world = createSpaceWorld();
    world.currentTheme = 'arcade';
    world.arcadeBg = new THREE.Texture();
    world.setEffectsEnabled(true);

    world.setEffectsEnabled(false);
    expect(world.environmentGroup.visible).toBe(true);
    expect(world.scene.background).toBe(world.arcadeBg);
  });

  it('does not let a delayed room texture overwrite the active space sky when FX is ON', () => {
    const world = createSpaceWorld();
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

    // FX is ON, so background must remain the deep space color, not the loaded room texture
    expect(world.scene.background).not.toBe(loadedTexture);
    expect((world.scene.background as THREE.Color).getHex()).toBe(0x020108);

    // Turning FX OFF now restores the room texture
    world.setEffectsEnabled(false);
    expect(world.scene.background).toBe(loadedTexture);
  });

  it('applies the tabletop room background directly if texture loads while FX is OFF', () => {
    const world = createSpaceWorld();
    world.setEffectsEnabled(false);

    let finishLoad: Parameters<THREE.TextureLoader['load']>[1];
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      finishLoad = onLoad;
      return new THREE.Texture();
    });

    world.loadBackground('tabletop');
    const loadedTexture = new THREE.Texture(document.createElement('img'));
    expect(finishLoad).toBeDefined();
    finishLoad!(loadedTexture);

    expect(world.scene.background).toBe(loadedTexture);
  });
  it('switches between tabletop and arcade room backgrounds seamlessly while FX is OFF', () => {
    const world = createSpaceWorld();
    world.setEffectsEnabled(false);
    world.arcadeBg = new THREE.Texture();
    expect(world.scene.background).toBe(world.tabletopBg);

    world.currentTheme = 'arcade';
    world.setEffectsEnabled(false);
    expect(world.scene.background).toBe(world.arcadeBg);
    expect(world.environmentGroup.visible).toBe(true);

    world.currentTheme = 'tabletop';
    world.setEffectsEnabled(false);
    expect(world.scene.background).toBe(world.tabletopBg);
  });
});
