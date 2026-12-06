import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import type { WorldLayout } from '../domain/world-gen/world-gen';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { World3dService } from './world-3d.service';

interface PirateAnimationInternals {
  scene: THREE.Scene;
  effectsOn: boolean;
  reducedMotion: boolean;
  pirateShips: unknown[];
  pirateTentacles: { mesh: THREE.Group; mixer: THREE.AnimationMixer | null }[];
  textures: {
    pirateFoamTexture(): THREE.Texture;
    pirateFootprintTexture(): THREE.Texture;
  };
  computeWaterCoast(): { wx: number; wz: number; nx: number; nz: number }[];
  initPirateSeas(layout: WorldLayout): Promise<void>;
  updatePirateSeas(t: number, dt: number, pos: THREE.Vector3): void;
  stopPirateSeas(): void;
}

const layout: WorldLayout = {
  tiles: [],
  waters: [],
  roads: [],
  castle: { q: 0, r: 0, model: '', ox: 0, oz: 0, rotY: 0 },
  hqs: [],
  modules: [],
  attachments: [],
  decor: [],
  clouds: [],
  islets: [],
  ridge: [],
  streets: [],
  volcanoes: [],
  npcs: [],
  annexesByNpc: false,
  spawn: { q: 0, r: 0 },
  boundR: 5,
  biome: 'pirate',
};
const idle = new THREE.AnimationClip('TentacleArmature|Tentacle_Idle|TentacleArmature', 2, [
  new THREE.NumberKeyframeTrack('arm-tip.rotation[z]', [0, 1, 2], [0, 0.6, 0]),
]);
const attack = new THREE.AnimationClip('TentacleArmature|Tentacle_Attack|TentacleArmature', 2, [
  new THREE.NumberKeyframeTrack('arm-tip.rotation[x]', [0, 1, 2], [0, 1, 0]),
]);
const worlds: PirateAnimationInternals[] = [];

async function createAnimatedSea(clips = [attack, idle]): Promise<PirateAnimationInternals> {
  let random = 0;
  vi.spyOn(Math, 'random').mockImplementation(() => (++random * 0.137) % 1);
  const injector = Injector.create({
    providers: [
      { provide: NgZone, useValue: { runOutsideAngular: (fn: () => void): void => fn() } },
      {
        provide: AssetCacheService,
        useValue: {
          load: vi.fn(() => {
            const root = new THREE.Group();
            const bone = new THREE.Bone();
            bone.name = 'arm-tip';
            root.add(bone);
            return Promise.resolve(root);
          }),
          loadClips: vi.fn(() => Promise.resolve(clips)),
        },
      },
      { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
      { provide: LoggerService, useValue: { error: vi.fn(), warn: vi.fn() } },
      provideWorldAudioTesting(),
    ],
  });
  const world = runInInjectionContext(
    injector,
    () => new World3dService(),
  ) as unknown as PirateAnimationInternals;
  worlds.push(world);
  world.effectsOn = true;
  vi.spyOn(world, 'computeWaterCoast').mockReturnValue([
    { wx: 10, wz: 0, nx: 1, nz: 0 },
    { wx: 0, wz: 10, nx: 0, nz: 1 },
    { wx: -10, wz: 0, nx: -1, nz: 0 },
  ]);
  vi.spyOn(world.textures, 'pirateFoamTexture').mockReturnValue(new THREE.Texture());
  vi.spyOn(world.textures, 'pirateFootprintTexture').mockReturnValue(new THREE.Texture());
  await world.initPirateSeas(layout);
  return world;
}

function tip(arm: { mesh: THREE.Group }): THREE.Object3D {
  return arm.mesh.getObjectByName('arm-tip')!;
}

describe('pirate tentacle animation', () => {
  afterEach(() => {
    for (const world of worlds.splice(0)) world.stopPirateSeas();
    vi.restoreAllMocks();
  });

  it('loops the embedded idle clip on the bones instead of playing the attack', async () => {
    const world = await createAnimatedSea();
    const arm = world.pirateTentacles[0];
    const before = tip(arm).rotation.z;
    world.updatePirateSeas(0.2, 0.2, new THREE.Vector3());
    expect(tip(arm).rotation.z).not.toBeCloseTo(before);
    expect(tip(arm).rotation.x).toBe(0);
    const pose = tip(arm).rotation.z;
    world.updatePirateSeas(2.2, 2, new THREE.Vector3());
    expect(tip(arm).rotation.z).toBeCloseTo(pose);
  });

  it('gives each tentacle an independent phase and keeps its coastal placement', async () => {
    const world = await createAnimatedSea();
    const positions = world.pirateTentacles.map(arm => arm.mesh.position.clone());
    world.updatePirateSeas(0.3, 0.3, new THREE.Vector3());
    const poses = world.pirateTentacles.map(arm => tip(arm).rotation.z);
    expect(new Set(poses.map(p => p.toFixed(4))).size).toBe(3);
    world.pirateTentacles.forEach((arm, i) => expect(arm.mesh.position).toEqual(positions[i]));
  });

  it.each(['reducedMotion', 'effectsOn'] as const)(
    'freezes the bones when %s disables animation',
    async flag => {
      const world = await createAnimatedSea();
      world.updatePirateSeas(0.2, 0.2, new THREE.Vector3());
      const poses = world.pirateTentacles.map(arm => tip(arm).quaternion.toArray());
      world[flag] = flag === 'reducedMotion';
      world.updatePirateSeas(1.2, 1, new THREE.Vector3());
      world.pirateTentacles.forEach((arm, i) =>
        expect(tip(arm).quaternion.toArray()).toEqual(poses[i]),
      );
      world[flag] = flag !== 'reducedMotion';
      world.updatePirateSeas(1.4, 0.2, new THREE.Vector3());
      expect(tip(world.pirateTentacles[0]).quaternion.toArray()).not.toEqual(poses[0]);
    },
  );

  it('animates the tentacles even without ships', async () => {
    const world = await createAnimatedSea();
    world.pirateShips = [];
    const arm = world.pirateTentacles[0];
    const before = tip(arm).rotation.z;
    world.updatePirateSeas(0.2, 0.2, new THREE.Vector3());
    expect(tip(arm).rotation.z).not.toBeCloseTo(before);
  });

  it('keeps the fallback sway when an asset has no idle clip', async () => {
    const world = await createAnimatedSea([attack]);
    world.updatePirateSeas(0.2, 0.2, new THREE.Vector3());
    const arm = world.pirateTentacles[0];
    expect(tip(arm).rotation.x).toBe(0);
    expect(arm.mesh.rotation.x).not.toBe(0);
  });

  it('stops and uncaches each mixer when the sea is removed', async () => {
    const world = await createAnimatedSea();
    const arm = world.pirateTentacles[0];
    expect(arm.mixer).toBeInstanceOf(THREE.AnimationMixer);
    const stop = vi.spyOn(arm.mixer!, 'stopAllAction');
    const uncache = vi.spyOn(arm.mixer!, 'uncacheRoot');
    world.stopPirateSeas();
    expect(stop).toHaveBeenCalledOnce();
    expect(uncache).toHaveBeenCalledWith(arm.mesh);
    expect(arm.mesh.parent).toBeNull();
    expect(world.pirateTentacles).toEqual([]);
  });
});
