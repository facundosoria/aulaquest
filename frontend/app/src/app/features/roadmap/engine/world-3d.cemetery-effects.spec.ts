import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { World3dService } from './world-3d.service';
import { CEMETERY_ATMOSPHERE } from './cemetery-scenery';
import { genSectionWorld, type WorldLayout } from '../domain/world-gen/world-gen';

interface CemeteryState {
  biome: string;
  scene: THREE.Scene;
  layout: WorldLayout | null;
  cemeterySceneReady: boolean;
  cemeteryScenery: { group: THREE.Group; dispose(): void } | null;
  hemiLight: THREE.HemisphereLight;
  tabletopBg: THREE.Texture;
  ensureCemeteryScenery(): void;
  startMist(): void;
  startWisps(): void;
  startGraveLights(): void;
}

interface CemeteryFx {
  mist: { s: THREE.Sprite; bx: number; bz: number; seed: number }[];
  wisps: THREE.Points | null;
  graveLights: { light: THREE.PointLight; glow: THREE.Sprite; seed: number }[];
}

// HU-52 scenario 2: the X key turns the cemetery ambience off (mist, wisps and lamp lights).
describe('World3dService cemetery effects', () => {
  let world: World3dService;
  let mist: THREE.Sprite;
  let wisps: THREE.Points;
  let light: THREE.PointLight;
  let glow: THREE.Sprite;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        World3dService,
        { provide: AssetCacheService, useValue: {} },
        { provide: AvatarModularService, useValue: {} },
      ],
    });
    world = TestBed.inject(World3dService);
    mist = new THREE.Sprite();
    wisps = new THREE.Points();
    light = new THREE.PointLight(0xffb060, 2.2);
    glow = new THREE.Sprite();
    const fx = world as unknown as CemeteryFx;
    fx.mist = [{ s: mist, bx: 0, bz: 0, seed: 1 }];
    fx.wisps = wisps;
    fx.graveLights = [{ light, glow, seed: 2 }];
  });

  it('hides the mist, the wisps and the lamp glow with X and shows them again', () => {
    world.setEffectsEnabled(false);
    expect(mist.visible).toBe(false);
    expect(wisps.visible).toBe(false);
    expect(glow.visible).toBe(false);

    world.setEffectsEnabled(true);
    expect(mist.visible).toBe(true);
    expect(wisps.visible).toBe(true);
    expect(glow.visible).toBe(true);
  });

  it('turns a lamp light off with its intensity, not its visibility', () => {
    world.setEffectsEnabled(false);
    expect(light.intensity).toBe(0);
    expect(light.visible).toBe(true);

    world.setEffectsEnabled(true);
    expect(light.intensity).toBeGreaterThan(0);
    expect(light.visible).toBe(true);
  });

  it('does nothing to a world without cemetery ambience', () => {
    const fx = world as unknown as CemeteryFx;
    fx.mist = [];
    fx.wisps = null;
    fx.graveLights = [];

    expect(() => {
      world.setEffectsEnabled(false);
      world.setEffectsEnabled(true);
    }).not.toThrow();
  });

  it('preserves the original cemetery fog and ground tint with FX off', () => {
    const state = world as unknown as CemeteryState;
    state.biome = 'cemetery';
    state.scene = new THREE.Scene();
    state.hemiLight = new THREE.HemisphereLight();
    world.setEffectsEnabled(false);
    expect((state.scene.fog as THREE.Fog).color.getHex()).toBe(0x232838);
    expect(state.hemiLight.groundColor.getHex()).toBe(0x3d4450);
  });

  it('reuses the immersive color and fog without disposing the cached tabletop texture', () => {
    const state = world as unknown as CemeteryState;
    state.biome = 'cemetery';
    state.scene = new THREE.Scene();
    state.tabletopBg = new THREE.Texture();
    const disposed = vi.fn();
    state.tabletopBg.addEventListener('dispose', disposed);
    state.cemeteryScenery = { group: new THREE.Group(), dispose: vi.fn<() => void>() };
    world.setEffectsEnabled(true);
    const sky = state.scene.background,
      fog = state.scene.fog;
    world.setEffectsEnabled(true);
    expect(state.scene.background).toBe(sky);
    expect(state.scene.fog).toBe(fog);
    world.setEffectsEnabled(false);
    expect(state.scene.background).toBe(state.tabletopBg);
    expect(disposed).not.toHaveBeenCalled();
    state.tabletopBg.dispose();
  });

  it('creates the scenery only on first FX activation after the world is ready', () => {
    const state = world as unknown as CemeteryState;
    state.biome = 'cemetery';
    state.scene = new THREE.Scene();
    state.layout = genSectionWorld(
      { id: 'lazy', title: '', description: '', order: 1, biome: 'cemetery', modules: [] },
      'lazy',
    );
    vi.spyOn(state, 'startMist').mockImplementation(() => undefined);
    vi.spyOn(state, 'startWisps').mockImplementation(() => undefined);
    vi.spyOn(state, 'startGraveLights').mockImplementation(() => undefined);
    state.cemeterySceneReady = true;
    world.setEffectsEnabled(false);
    expect(state.cemeteryScenery).toBeNull();
    world.setEffectsEnabled(true);
    expect(state.cemeteryScenery).not.toBeNull();
    const scenery = state.cemeteryScenery;
    world.setEffectsEnabled(false);
    world.setEffectsEnabled(true);
    expect(state.cemeteryScenery).toBe(scenery);
    state.cemeteryScenery?.dispose();
  });

  it('replaces the room and block skyline only while cemetery FX is on', () => {
    const state = world as unknown as {
      biome: string;
      scene: THREE.Scene;
      environmentGroup: THREE.Group;
      cemeteryScenery: { group: THREE.Group };
      cemeteryTabletopRidge: THREE.Object3D[];
      hasActiveImmersiveSky(): boolean;
    };
    state.biome = 'cemetery';
    state.scene = new THREE.Scene();
    state.environmentGroup = new THREE.Group();
    state.cemeteryScenery = { group: new THREE.Group() };
    state.cemeteryTabletopRidge = [new THREE.Group()];
    world.setEffectsEnabled(true);
    expect(state.environmentGroup.visible).toBe(false);
    expect(state.cemeteryScenery.group.visible).toBe(true);
    expect(state.cemeteryTabletopRidge[0].visible).toBe(false);
    expect((state.scene.background as THREE.Color).getHex()).toBe(CEMETERY_ATMOSPHERE.sky);
    expect(state.hasActiveImmersiveSky()).toBe(true);
    world.setEffectsEnabled(false);
    expect(state.environmentGroup.visible).toBe(true);
    expect(state.cemeteryScenery.group.visible).toBe(false);
    expect(state.cemeteryTabletopRidge[0].visible).toBe(true);
    expect(state.hasActiveImmersiveSky()).toBe(false);
  });
});
