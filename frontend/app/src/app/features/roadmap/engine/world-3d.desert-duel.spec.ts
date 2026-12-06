import '@angular/compiler';
import { Injector, NgZone, runInInjectionContext } from '@angular/core';
import * as THREE from 'three';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { provideWorldAudioTesting } from './world-audio.testing';
import { AvatarModularService } from './avatar-modular.service';
import { World3dService } from './world-3d.service';
import type { WorldLayout } from '../domain/world-gen/world-gen';
import { WorldTextures } from './world-3d.textures';
import { poseNativeGunslinger } from './gunslinger-pose';
import { buildDesertDuel } from './desert-duel';

/** Character V2 rest transforms, with a complete body and both hand slots. */
function character(): THREE.Group {
  const group = new THREE.Group();
  for (const [name, y, height] of [
    ['Body', 0.9, 0.6],
    ['LegLeft', 0.4, 0.6],
    ['LegRight', 0.4, 0.6],
    ['Head', 1.6, 0.4],
    ['Jaw', 1.4, 0.1],
    ['Hood', 1.7, 0.3],
  ] as const) {
    const mesh = new THREE.Mesh(
      new THREE.BoxGeometry(0.2, height, 0.2),
      new THREE.MeshStandardMaterial(),
    );
    mesh.name = `Skeleton_Rogue_${name}`;
    mesh.position.y = y;
    group.add(mesh);
  }
  const chest = new THREE.Bone();
  chest.name = 'chest';
  chest.position.y = 1;
  group.add(chest);
  for (const side of ['l', 'r']) {
    const sign = side === 'l' ? 1 : -1;
    const arm = new THREE.Bone();
    arm.name = `upperarm.${side}`;
    arm.position.set(sign * 0.212, 0.134, 0);
    arm.quaternion.set(-0.5141214, -sign * 0.4854677, -sign * 0.4854677, 0.5141219).normalize();
    chest.add(arm);
    let parent: THREE.Object3D = arm;
    for (const [name, y] of [
      ['lowerarm', 0.242],
      ['wrist', 0.26],
      ['hand', 0.074],
      ['handslot', 0.096],
    ] as const) {
      const bone = new THREE.Bone();
      bone.name = `${name}.${side}`;
      bone.position.y = y;
      if (name === 'handslot') bone.rotation.z = (-sign * Math.PI) / 2;
      parent.add(bone);
      parent = bone;
    }
  }
  return group;
}

interface DuelInternals {
  layout: WorldLayout | null;
  sx: number;
  sz: number;
  biome: string;
  effectsOn: boolean;
  reducedMotion: boolean;
  desertDuelGroup: THREE.Group;
  desertDuelState: {
    duelistA: THREE.Group;
    duelistB: THREE.Group;
    gunA: THREE.Object3D;
    gunB: THREE.Object3D;
    hits: readonly number[];
    misses: number;
  };
  initDesertDuel(cx: number, cz: number, radius: number): Promise<void>;
  updateDesertDuel(t: number, dt: number): void;
  disposeDesertDuel(): void;
}

/** Advance using normal frames rather than a single background-tab catch-up. */
function advance(state: DuelInternals, seconds: number): void {
  for (let remaining = seconds; remaining > 1e-6;) {
    const dt = Math.min(remaining, 1 / 30);
    state.updateDesertDuel(0, dt);
    remaining -= dt;
  }
}

describe('complete desert gunslingers', () => {
  let state: DuelInternals;
  const modular = vi.fn();
  const load = vi.fn();
  const clips = vi.fn();

  beforeEach(() => {
    clips.mockResolvedValue([]);
    vi.spyOn(WorldTextures.prototype, 'canvasTexture').mockImplementation(
      () => new THREE.CanvasTexture(document.createElement('canvas')),
    );
    load.mockImplementation((path: string) => {
      if (path.includes('/characters/')) return Promise.resolve(character());
      const group = new THREE.Group();
      group.add(
        new THREE.Mesh(new THREE.BoxGeometry(1, 0.3, 0.15), new THREE.MeshStandardMaterial()),
      );
      return Promise.resolve(group);
    });
    modular.mockImplementation(() => Promise.resolve({ group: character(), baseHeight: 1.8 }));
    const injector = Injector.create({
      providers: [
        { provide: NgZone, useValue: {} },
        {
          provide: AssetCacheService,
          useValue: { load, loadClips: clips },
        },
        { provide: AvatarModularService, useValue: { buildAvatar: modular } },
        provideWorldAudioTesting(),
        { provide: LoggerService, useValue: { warn: vi.fn(), error: vi.fn() } },
      ],
    });
    state = runInInjectionContext(injector, () => new World3dService()) as unknown as DuelInternals;
    state.biome = 'desert';
    state.effectsOn = true;
  });

  afterEach(() => {
    state.disposeDesertDuel();
    vi.clearAllMocks();
    vi.restoreAllMocks();
  });

  it('does not intercept board clicks with decorative duel meshes or effects', async () => {
    await state.initDesertDuel(0, 0, 20);
    const hits: THREE.Intersection[] = [];
    const ray = new THREE.Raycaster(new THREE.Vector3(0, 0, -100), new THREE.Vector3(0, 0, 1));
    state.desertDuelGroup.traverse(object => object.raycast(ray, hits));
    expect(hits).toHaveLength(0);
    const body = state.desertDuelState.duelistA;
    const bounds = new THREE.Box3().setFromObject(body);
    ray.ray.origin.copy(bounds.getCenter(new THREE.Vector3())).add(new THREE.Vector3(0, 0, -100));
    state.desertDuelGroup.traverse(object => object.raycast(ray, hits));
    expect(hits).toHaveLength(0);
  });

  it('reserves offset decor positions in world units when finding a duel site', async () => {
    state.layout = {
      tiles: [],
      roads: [],
      decor: [{ q: 0, r: 0, ox: -11 / state.sx, oz: -7 / state.sz }],
      hqs: [],
      modules: [],
      attachments: [],
      islets: [],
      ridge: [],
      waters: [],
      npcs: [],
      castle: { q: 100, r: 100 },
    } as unknown as WorldLayout;
    await state.initDesertDuel(0, 0, 20);
    const actor = state.desertDuelState.duelistA;
    expect(Math.abs(actor.position.x + 11) > state.sx || Math.abs(actor.position.z + 9.4) > 3).toBe(
      true,
    );
  });

  it('bounds cosmetic catch-up after a long background-tab frame', async () => {
    await state.initDesertDuel(0, 0, 20);
    const model = state.desertDuelState.duelistA;
    const matrices = vi.spyOn(model, 'updateMatrixWorld');
    state.updateDesertDuel(120, 120);
    expect(matrices.mock.calls.length).toBeLessThan(100);
    expect(state.desertDuelState.hits).toEqual([0, 0]);
  });

  it('releases already delivered skeleton clones immediately when their pending duel is cancelled', async () => {
    const models = [character(), character()];
    const disposed = models.map(model => {
      const mesh = new THREE.SkinnedMesh(new THREE.BoxGeometry(), new THREE.MeshStandardMaterial());
      const skeleton = new THREE.Skeleton([new THREE.Bone()]);
      mesh.bind(skeleton);
      skeleton.computeBoneTexture();
      model.add(mesh);
      return vi.spyOn(skeleton, 'dispose');
    });
    let index = 0;
    load.mockImplementation((path: string) =>
      Promise.resolve(path.includes('/characters/') ? models[index++] : new THREE.Group()),
    );
    let finish!: (value: THREE.AnimationClip[]) => void;
    const delayed = new Promise<THREE.AnimationClip[]>(resolve => {
      finish = resolve;
    });
    clips.mockReturnValue(delayed);
    const pending = state.initDesertDuel(0, 0, 20);
    await Promise.resolve();
    await Promise.resolve();
    state.disposeDesertDuel();
    disposed.forEach(spy => expect(spy).toHaveBeenCalledOnce());
    finish([]);
    await pending;
    disposed.forEach(spy => expect(spy).toHaveBeenCalledOnce());
  });

  it('does no precise full-body bounds scans during frames when foot mesh names are unknown', async () => {
    load.mockImplementation(() => {
      const model = character();
      model.traverse(o => {
        if (/leg/i.test(o.name)) o.name = 'Boots';
      });
      return Promise.resolve(model);
    });
    await state.initDesertDuel(0, 0, 20);
    const bounds = vi.spyOn(THREE.Box3.prototype, 'setFromObject');
    advance(state, 0.2);
    expect(bounds).not.toHaveBeenCalled();
  });

  it('cleans all ambient allocations when construction fails after preflight', () => {
    const geometry = vi.spyOn(THREE.BufferGeometry.prototype, 'dispose');
    const material = vi.spyOn(THREE.Material.prototype, 'dispose');
    const texture = vi.spyOn(THREE.Texture.prototype, 'dispose');
    vi.spyOn(THREE.AnimationMixer.prototype, 'clipAction').mockImplementationOnce(() => {
      throw new Error('mixer failed');
    });
    expect(() =>
      buildDesertDuel(
        character(),
        character(),
        new THREE.Group(),
        new THREE.Group(),
        [1, 1],
        [new THREE.AnimationClip('Walking_A', 1, [])],
        new WorldTextures(),
        1.8,
        0,
        0,
        20,
      ),
    ).toThrow('mixer failed');
    expect(geometry).toHaveBeenCalled();
    expect(material).toHaveBeenCalled();
    expect(texture).toHaveBeenCalled();
  });

  it('does no repeated matrix or contact work while reduced motion keeps the duel static', async () => {
    await state.initDesertDuel(0, 0, 20);
    state.reducedMotion = true;
    state.updateDesertDuel(0, 1 / 60);
    const matrices = vi.spyOn(state.desertDuelState.duelistA, 'updateMatrixWorld');
    for (let i = 0; i < 30; i++) state.updateDesertDuel(0, 1 / 60);
    expect(matrices).not.toHaveBeenCalled();
  });

  it('poses arms once instead of traversing the body for each arm every frame', () => {
    const model = character();
    const gun = new THREE.Group();
    gun.add(new THREE.Mesh(new THREE.BoxGeometry()));
    const pose = poseNativeGunslinger(model, gun, 0.65);
    const matrices = vi.spyOn(model, 'updateMatrixWorld');
    pose.updateAim();
    expect(matrices.mock.calls.length).toBeLessThanOrEqual(1);
  });

  it('rejects an invalid second rig before allocating duel textures or mixers', () => {
    const canvas = vi.mocked(WorldTextures.prototype.canvasTexture);
    canvas.mockClear();
    const mixer = vi.spyOn(THREE.AnimationMixer.prototype, 'clipAction');
    expect(() =>
      buildDesertDuel(
        character(),
        new THREE.Group(),
        new THREE.Group(),
        new THREE.Group(),
        [1, 1],
        [],
        new WorldTextures(),
        1.8,
        0,
        0,
        20,
      ),
    ).toThrow('Incomplete gunslinger rig');
    expect(canvas).not.toHaveBeenCalled();
    expect(mixer).not.toHaveBeenCalled();
  });

  it('does not attach a duel whose model loading finished after disposal', async () => {
    let finish!: (value: THREE.AnimationClip[]) => void;
    const delayed = new Promise<THREE.AnimationClip[]>(resolve => {
      finish = resolve;
    });
    clips.mockReturnValue(delayed);
    const pending = state.initDesertDuel(0, 0, 20);
    state.disposeDesertDuel();
    finish([]);
    await pending;
    expect(state.desertDuelGroup).toBeNull();
  });

  it('does not accumulate walking yaw when an animation track remains constant', async () => {
    load.mockImplementation(() => {
      const model = character();
      const leg = new THREE.Bone();
      leg.name = 'upperlegl';
      model.add(leg);
      return Promise.resolve(model);
    });
    clips.mockResolvedValue([
      new THREE.AnimationClip('Walking_A', 1, [
        new THREE.QuaternionKeyframeTrack('upperlegl.quaternion', [0, 1], [0, 0, 0, 1, 0, 0, 0, 1]),
      ]),
    ]);
    await state.initDesertDuel(0, 0, 20);
    const leg = state.desertDuelState.duelistA.getObjectByName('upperlegl')!;
    const initial = leg.quaternion.clone();
    state.updateDesertDuel(0, 0);
    state.updateDesertDuel(0, 0);
    expect(leg.quaternion.angleTo(initial)).toBeLessThan(0.001);
  });

  it.each([0, Math.PI])(
    'lowers the left arm and aims the right hand and barrel forward at yaw %s',
    yaw => {
      const model = character();
      model.rotation.y = yaw;
      const gun = new THREE.Group();
      gun.add(
        new THREE.Mesh(new THREE.BoxGeometry(1, 0.3, 0.15), new THREE.MeshStandardMaterial()),
      );
      poseNativeGunslinger(model, gun, 0.65);
      model.updateMatrixWorld(true);
      const shoulderL = model.getObjectByName('upperarm.l')!.getWorldPosition(new THREE.Vector3());
      const handL = model.getObjectByName('hand.l')!.getWorldPosition(new THREE.Vector3());
      expect(handL.y).toBeLessThan(shoulderL.y - 0.45);
      const forward = new THREE.Vector3(0, 0, 1).applyQuaternion(model.quaternion);
      const shoulderR = model.getObjectByName('upperarm.r')!.getWorldPosition(new THREE.Vector3());
      const handR = model.getObjectByName('hand.r')!.getWorldPosition(new THREE.Vector3());
      expect(handR.sub(shoulderR).normalize().dot(forward)).toBeGreaterThan(0.97);
      const barrel = new THREE.Vector3(1, 0, 0).applyQuaternion(
        gun.getWorldQuaternion(new THREE.Quaternion()),
      );
      expect(barrel.dot(forward)).toBeGreaterThan(0.99);
      expect(gun.parent?.name).toBe('handslot.r');
      expect(model.getObjectByName('Skeleton_Rogue_Jaw')!.visible).toBe(true);
      expect(model.getObjectByName('Skeleton_Rogue_LegLeft')!.visible).toBe(true);
    },
  );

  it('accepts the bone names sanitized by GLTFLoader', () => {
    const model = character();
    model.traverse(object => {
      object.name = object.name.replaceAll('.', '');
    });
    const gun = new THREE.Group();
    gun.add(new THREE.Mesh(new THREE.BoxGeometry(1, 0.3, 0.15), new THREE.MeshStandardMaterial()));
    expect(() => poseNativeGunslinger(model, gun, 0.65)).not.toThrow();
    expect(gun.parent?.name).toBe('handslotr');
  });

  it('leaves visible space between the free arm and the torso', () => {
    const model = character();
    const gun = new THREE.Group();
    gun.add(new THREE.Mesh(new THREE.BoxGeometry(1, 0.3, 0.15), new THREE.MeshStandardMaterial()));
    poseNativeGunslinger(model, gun, 0.65);
    const hand = model.getObjectByName('hand.l')!.getWorldPosition(new THREE.Vector3());
    const shoulder = model.getObjectByName('upperarm.l')!.getWorldPosition(new THREE.Vector3());
    expect(hand.x - shoulder.x).toBeGreaterThan(0.13);
  });

  it('walks back and forth directly on the sand instead of floating on pedestals', async () => {
    await state.initDesertDuel(0, 0, 20);
    const model = state.desertDuelState.duelistA;
    const start = model.position.x;
    advance(state, 0.6);
    expect(Math.abs(model.position.x - start)).toBeGreaterThan(0.1);
    expect(new THREE.Box3().setFromObject(model, true).min.y).toBeCloseTo(-0.24, 3);
  });

  it('loads complete native characters rather than rebuilding them with avatar editor parts', async () => {
    await state.initDesertDuel(0, 0, 20);
    expect(modular).not.toHaveBeenCalled();
    expect(
      load.mock.calls.filter(([path]) => String(path).includes('/characters/gltf/')),
    ).toHaveLength(2);
    const { duelistA, duelistB } = state.desertDuelState;
    for (const model of [duelistA, duelistB]) {
      expect(model.getObjectByName('Skeleton_Rogue_Jaw')!.visible).toBe(true);
      expect(model.getObjectByName('Skeleton_Rogue_LegRight')!.visible).toBe(true);
      expect(model.getObjectByName('lowerarm.r')!.parent?.name).toBe('upperarm.r');
    }
  });

  it('keeps both feet grounded and restores barrel aim after alternating shots', async () => {
    await state.initDesertDuel(0, 0, 20);
    const { duelistA, duelistB, gunA, gunB } = state.desertDuelState;
    const feet = [duelistA.position.y, duelistB.position.y];
    const aimA = gunA.quaternion.clone();
    const aimB = gunB.quaternion.clone();
    advance(state, 1.1);
    expect(gunA.quaternion.angleTo(aimA)).toBeGreaterThan(0.05);
    advance(state, 0.6);
    expect(gunA.quaternion.angleTo(aimA)).toBeLessThan(0.001);
    advance(state, 1);
    expect(gunB.quaternion.angleTo(aimB)).toBeGreaterThan(0.05);
    advance(state, 0.6);
    expect(gunB.quaternion.angleTo(aimB)).toBeLessThan(0.001);
    expect([duelistA.position.y, duelistB.position.y]).toEqual(feet);
    for (const model of [duelistA, duelistB]) {
      expect(new THREE.Box3().setFromObject(model, true).min.y).toBeCloseTo(-0.24, 4);
    }
  });

  it('misses without damage, then reacts only after a centered shot reaches its target', async () => {
    await state.initDesertDuel(0, 0, 20);
    advance(state, 3.3);
    expect(state.desertDuelState.hits).toEqual([0, 0]);
    expect(state.desertDuelState.misses).toBe(2);
    advance(state, 5.75);
    expect(state.desertDuelState.hits).toEqual([0, 0]);
    advance(state, 1.25);
    expect(state.desertDuelState.hits[1]).toBe(1);
  });

  it('pauses movement and shooting when FX or reduced motion disables animation', async () => {
    await state.initDesertDuel(0, 0, 20);
    const position = state.desertDuelState.duelistA.position.clone();
    state.reducedMotion = true;
    advance(state, 20);
    expect(state.desertDuelState.duelistA.position.equals(position)).toBe(true);
    expect(state.desertDuelState.hits).toEqual([0, 0]);
    state.reducedMotion = false;
    state.effectsOn = false;
    advance(state, 20);
    expect(state.desertDuelState.duelistA.position.equals(position)).toBe(true);
  });

  it('plays the native damage clip only after a confirmed impact', async () => {
    const bend = new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(1, 0, 0), 0.35);
    const hit = new THREE.AnimationClip('Hit_A', 0.4, [
      new THREE.QuaternionKeyframeTrack(
        'chest.quaternion',
        [0, 0.2, 0.4],
        [0, 0, 0, 1, ...bend.toArray(), 0, 0, 0, 1],
      ),
    ]);
    clips.mockImplementation((path: string) =>
      Promise.resolve(path.includes('General') ? [hit] : []),
    );
    await state.initDesertDuel(0, 0, 20);
    const chest = state.desertDuelState.duelistB.getObjectByName('chest')!;
    const rest = chest.quaternion.clone();
    advance(state, 3.3);
    expect(chest.quaternion.angleTo(rest)).toBeLessThan(0.001);
    advance(state, 7);
    expect(chest.quaternion.angleTo(rest)).toBeGreaterThan(0.05);
    advance(state, 0.5);
    expect(chest.quaternion.angleTo(rest)).toBeLessThan(0.001);
  });
});
