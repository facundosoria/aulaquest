import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { World3dService } from './world-3d.service';
import type { SnowScenery } from './snow-scenery';
import { SNOW_NIGHT } from './snow-scenery';
import { findSnowPonds, SNOW_POND_CLEARANCE } from './snow-wildlife-placement';

interface SnowInternals {
  biome: string;
  scene: THREE.Scene;
  currentTheme: string;
  environmentGroup: THREE.Group;
  tabletopBg: THREE.Texture;
  arcadeBg: THREE.Texture;
  snowScenery: SnowScenery | null;
  camController: { camera: THREE.PerspectiveCamera } | null;
  initSnowScenery(structures?: readonly THREE.Object3D[]): void;
  disposeSnowScenery(): void;
  setEffectsEnabled(on: boolean): void;
  loadBackground(theme: 'tabletop'): void;
  islandBounds(): { cx: number; cz: number; radius: number };
}

/** Exercise the service without creating a renderer or loading the backend-dependent map. */
function createSnowWorld(): SnowInternals {
  const injector = Injector.create({
    providers: [
      { provide: NgZone, useValue: {} },
      { provide: AssetCacheService, useValue: {} },
      { provide: AvatarModularService, useValue: {} },
      { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
      provideWorldAudioTesting(),
    ],
  });
  const state = runInInjectionContext(
    injector,
    () => new World3dService(),
  ) as unknown as SnowInternals;
  state.biome = 'snow';
  state.currentTheme = 'tabletop';
  state.environmentGroup = new THREE.Group();
  state.tabletopBg = new THREE.Texture();
  return state;
}

describe('snow mode integration', () => {
  afterEach(() => vi.restoreAllMocks());
  it('restores the table on FX OFF and reuses the valley on FX ON', () => {
    const injector = Injector.create({
      providers: [
        { provide: NgZone, useValue: {} },
        { provide: AssetCacheService, useValue: {} },
        { provide: AvatarModularService, useValue: {} },
        { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
        provideWorldAudioTesting(),
      ],
    });
    const state = runInInjectionContext(
      injector,
      () => new World3dService(),
    ) as unknown as SnowInternals;
    state.biome = 'snow';
    state.currentTheme = 'tabletop';
    state.environmentGroup = new THREE.Group();
    state.tabletopBg = new THREE.Texture();
    state.initSnowScenery();
    state.setEffectsEnabled(true);
    const valley = state.snowScenery!;
    expect(valley).not.toBeNull();
    expect(state.environmentGroup.visible).toBe(false);
    state.setEffectsEnabled(false);
    expect(valley.group.visible).toBe(false);
    expect(state.environmentGroup.visible).toBe(true);
    expect(state.scene.background).toBe(state.tabletopBg);
    state.setEffectsEnabled(true);
    expect(state.snowScenery).toBe(valley);
    state.disposeSnowScenery();
    expect(state.snowScenery).toBeNull();
    expect(valley.group.parent).toBeNull();
  });
  it('keeps the selected room visible until cosmetic scenery is ready', () => {
    const state = createSnowWorld();
    state.setEffectsEnabled(true);
    expect(state.environmentGroup.visible).toBe(true);
    expect(state.scene.background).toBe(state.tabletopBg);
    state.initSnowScenery();
    expect(state.environmentGroup.visible).toBe(false);
    state.disposeSnowScenery();
    state.tabletopBg.dispose();
  });

  it('restores the arcade room and reuses resources across repeated FX toggles', () => {
    const state = createSnowWorld();
    state.arcadeBg = new THREE.Texture();
    state.currentTheme = 'arcade';
    state.initSnowScenery();
    const valley = state.snowScenery!;
    const childCount = state.scene.children.length;
    for (let i = 0; i < 20; i++) {
      state.setEffectsEnabled(false);
      expect(state.scene.background).toBe(state.arcadeBg);
      state.setEffectsEnabled(true);
      expect(state.snowScenery).toBe(valley);
      expect(state.scene.children).toHaveLength(childCount);
    }
    state.disposeSnowScenery();
    state.tabletopBg.dispose();
    state.arcadeBg.dispose();
  });

  it('does not let a delayed room texture overwrite the active winter sky', () => {
    const state = createSnowWorld();
    let finish: Parameters<THREE.TextureLoader['load']>[1];
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      finish = onLoad;
      return new THREE.Texture();
    });
    state.loadBackground('tabletop');
    state.initSnowScenery();
    const texture = new THREE.Texture(document.createElement('img'));
    expect(finish).toBeDefined();
    finish!(texture);
    expect((state.scene.background as THREE.Color).getHex()).toBe(SNOW_NIGHT.sky);
    state.setEffectsEnabled(false);
    expect(state.scene.background).toBe(texture);
    state.disposeSnowScenery();
    texture.dispose();
  });

  it('uses the loaded model bounds to avoid the original mountain and rink overlap', () => {
    const state = createSnowWorld();
    vi.spyOn(state, 'islandBounds').mockReturnValue({ cx: 0, cz: 0, radius: 20 });
    const original = findSnowPonds(0, 0, 20, [])[0];
    const mountain = new THREE.Group();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(8, 8, 8), new THREE.MeshBasicMaterial());
    mountain.add(mesh);
    mountain.position.set(original.x, 4, original.y);
    state.scene.add(mountain);
    const bounds = new THREE.Box3().setFromObject(mountain);
    state.initSnowScenery([mountain]);
    const ponds = state.snowScenery!.group.getObjectByName('skating-ponds') as THREE.InstancedMesh;
    expect(ponds.count).toBe(3);
    const matrix = new THREE.Matrix4();
    for (let i = 0; i < ponds.count; i++) {
      ponds.getMatrixAt(i, matrix);
      const p = new THREE.Vector3().setFromMatrixPosition(matrix);
      p.y = 0;
      expect(bounds.distanceToPoint(p)).toBeGreaterThanOrEqual(SNOW_POND_CLEARANCE);
    }
    state.disposeSnowScenery();
    mesh.geometry.dispose();
    mesh.material.dispose();
    state.tabletopBg.dispose();
  });

  it('ignores unregistered scene groups such as actors and prop containers', () => {
    const state = createSnowWorld();
    const actors = new THREE.Group();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(1000, 5, 1000));
    actors.add(mesh);
    state.scene.add(actors);
    state.initSnowScenery([]);
    expect(
      (state.snowScenery!.group.getObjectByName('skating-ponds') as THREE.InstancedMesh).count,
    ).toBe(3);
    state.disposeSnowScenery();
    mesh.geometry.dispose();
    (mesh.material as THREE.Material).dispose();
    state.tabletopBg.dispose();
  });

  it('extends the camera for large snow terrain and restores its custom projection on FX off and teardown', () => {
    const state = createSnowWorld();
    const camera = new THREE.PerspectiveCamera(55, 1.5, 0.1, 410);
    const projection = camera.projectionMatrix.clone();
    state.camController = { camera };
    vi.spyOn(state, 'islandBounds').mockReturnValue({ cx: 0, cz: 0, radius: 250 });
    state.setEffectsEnabled(false);
    state.initSnowScenery();
    expect(camera.far).toBe(410);
    for (let i = 0; i < 3; i++) {
      state.setEffectsEnabled(true);
      expect(camera.far).toBeGreaterThan(1500);
      state.setEffectsEnabled(false);
      expect(camera.far).toBe(410);
      expect(camera.projectionMatrix.equals(projection)).toBe(true);
    }
    state.setEffectsEnabled(true);
    state.disposeSnowScenery();
    expect(camera.far).toBe(410);
    state.tabletopBg.dispose();
  });
});
