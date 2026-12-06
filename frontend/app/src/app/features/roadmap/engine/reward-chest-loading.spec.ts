import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import {
  genSectionWorld,
  type WorldLayout,
  type ModulePlaced,
} from '../domain/world-gen/world-gen';
import { AssetCacheService } from './asset-cache.service';
import { AudioService } from './audio.service';
import { AvatarModularService } from './avatar-modular.service';
import { RewardChestAura } from './reward-chest-aura';
import { World3dService } from './world-3d.service';

interface ChestState {
  scene: THREE.Scene;
  layout: WorldLayout;
  rewardChestAura: RewardChestAura | null;
  reducedMotion: boolean;
  motionPreference: { matches: boolean } | null;
  updateRewardChest(dt: number): void;
  disposeRewardChest(): void;
  addRewardChest(market: ModulePlaced): Promise<void>;
}

describe('reward chest asynchronous loading', () => {
  const setup = (): {
    world: World3dService;
    state: ChestState;
    resolve: (model: THREE.Group) => void;
    fail: (reason: Error) => void;
  } => {
    let resolve!: (model: THREE.Group) => void;
    let fail!: (reason: Error) => void;
    const loaded = new Promise<THREE.Group>((done, reject) => {
      resolve = done;
      fail = reject;
    });
    const injector = Injector.create({
      providers: [
        {
          provide: AssetCacheService,
          useValue: {
            load: (): Promise<THREE.Group> => loaded,
            loadClips: (): Promise<THREE.AnimationClip[]> => Promise.resolve([]),
          },
        },
        { provide: AvatarModularService, useValue: {} },
        { provide: AudioService, useValue: {} },
        { provide: LoggerService, useValue: { warn: vi.fn() } },
        { provide: NgZone, useValue: { run: (fn: () => void): void => fn() } },
      ],
    });
    const world = runInInjectionContext(injector, () => new World3dService());
    const state = world as unknown as ChestState;
    state.scene = new THREE.Scene();
    state.layout = genSectionWorld(
      { id: 'unit', title: '', description: '', order: 0, modules: [] },
      'course',
    );
    return { world, state, resolve, fail };
  };

  it('uses the latest availability even when it changes while the model loads', async () => {
    const { world, state, resolve } = setup();
    world.setRewardChestAvailable(true);
    const pending = state.addRewardChest(
      state.layout.modules.find(m => m.moduleId.startsWith('__market'))!,
    );
    world.setRewardChestAvailable(false);
    resolve(new THREE.Group());
    await pending;
    expect(state.rewardChestAura?.root.visible).toBe(false);
    world.setRewardChestAvailable(true);
    expect(state.rewardChestAura?.root.visible).toBe(true);
    state.rewardChestAura?.dispose();
  });

  it('shows readiness received before the model arrives at the reserved position', async () => {
    const { world, state, resolve } = setup();
    world.setRewardChestAvailable(true);
    const pending = state.addRewardChest(
      state.layout.modules.find(m => m.moduleId.startsWith('__market'))!,
    );
    resolve(new THREE.Group());
    await pending;
    expect(state.rewardChestAura?.root.visible).toBe(true);
    const spot = state.layout.rewardChestArea!.chest;
    const [x, z] = world.ax(spot.q, spot.r);
    expect(state.rewardChestAura?.root.position.x).toBe(x);
    expect(state.rewardChestAura?.root.position.z).toBe(z);
    state.rewardChestAura?.dispose();
  });

  it('rejects an obsolete model load after a layout change', async () => {
    const { state, resolve } = setup();
    const pending = state.addRewardChest(
      state.layout.modules.find(m => m.moduleId.startsWith('__market'))!,
    );
    state.layout = { ...state.layout };
    resolve(new THREE.Group());
    await pending;
    expect(state.rewardChestAura).toBeNull();
    expect(state.scene.children).toHaveLength(0);
  });
  for (const [dq, dr] of [
    [1, 0],
    [1, -1],
    [0, -1],
    [-1, 0],
    [-1, 1],
    [0, 1],
  ]) {
    it(`faces the chest opening toward the approach at ${dq},${dr}`, async () => {
      const { world, state, resolve } = setup();
      const area = state.layout.rewardChestArea!;
      area.entry = { q: area.chest.q + dq * 5, r: area.chest.r + dr * 5 };
      const model = new THREE.Group();
      const pending = state.addRewardChest(
        state.layout.modules.find(m => m.moduleId.startsWith('__market'))!,
      );
      resolve(model);
      await pending;
      const [x, z] = world.ax(area.entry.q, area.entry.r);
      const towardPath = new THREE.Vector3(
        x - model.position.x,
        0,
        z - model.position.z,
      ).normalize();
      // The GLB hinge is at -Z; its opening/front faces local +Z.
      const front = new THREE.Vector3(0, 0, 1).applyQuaternion(model.quaternion);
      expect(front.dot(towardPath)).toBeCloseTo(1, 8);
      state.disposeRewardChest();
    });
  }
  it('applies live motion preference changes on the next frame', async () => {
    const { world, state, resolve } = setup();
    world.setRewardChestAvailable(true);
    const pending = state.addRewardChest(
      state.layout.modules.find(m => m.moduleId.startsWith('__market'))!,
    );
    resolve(new THREE.Group());
    await pending;
    state.motionPreference = { matches: true };
    state.updateRewardChest(0.1);
    expect(state.rewardChestAura?.particles.visible).toBe(false);
    expect(state.rewardChestAura?.glow.visible).toBe(false);
    state.motionPreference.matches = false;
    state.updateRewardChest(0.1);
    expect(state.rewardChestAura?.particles.visible).toBe(true);
    state.disposeRewardChest();
  });
  it('clears previous references as soon as a replacement starts, even when it fails', async () => {
    const { state, fail } = setup();
    const old = new RewardChestAura();
    state.rewardChestAura = old;
    state.scene.add(old.root);
    const pending = state.addRewardChest(
      state.layout.modules.find(m => m.moduleId.startsWith('__market'))!,
    );
    expect(state.rewardChestAura).toBeNull();
    expect(old.root.parent).toBeNull();
    fail(new Error('GLB unavailable'));
    await pending;
    state.disposeRewardChest();
    expect(state.rewardChestAura).toBeNull();
  });
});
