import * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AvatarAnimationsService } from './avatar-animations.service';

function asset(animations: THREE.AnimationClip[] = []): GLTF {
  const scene = new THREE.Group();
  return { scene, scenes: [scene], animations } as GLTF;
}

describe('AvatarAnimationsService', () => {
  afterEach(() => vi.restoreAllMocks());

  it('loads lazily and reuses the clips across sequential consumers', async () => {
    const clips = [new THREE.AnimationClip('Idle_A', 1, [])];
    const load = vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(asset(clips));
    const service = new AvatarAnimationsService();
    expect(load).not.toHaveBeenCalled();
    expect(await service.loadClips()).toBe(clips);
    expect(await service.loadClips()).toBe(clips);
    expect(load).toHaveBeenCalledExactlyOnceWith(
      'assets/harbor/world/characters/Rig_Medium_General.glb',
    );
  });

  it('shares the in-flight promise when harbor and ranking request clips together', async () => {
    let finish!: (value: GLTF) => void;
    const load = vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockImplementation(
      () =>
        new Promise(resolve => {
          finish = resolve;
        }),
    );
    const service = new AvatarAnimationsService();
    const harbor = service.loadClips();
    const ranking = service.loadClips();
    expect(harbor).toBe(ranking);
    finish(asset());
    await Promise.all([harbor, ranking]);
    expect(load).toHaveBeenCalledOnce();
  });

  it('lets concurrent consumers fail together and retries on the next request', async () => {
    let fail!: (error: Error) => void;
    const load = vi
      .spyOn(GLTFLoader.prototype, 'loadAsync')
      .mockImplementationOnce(
        () =>
          new Promise((_resolve, reject) => {
            fail = reject;
          }),
      )
      .mockResolvedValue(asset());
    const service = new AvatarAnimationsService();
    const error = new Error('offline');
    const results = Promise.allSettled([service.loadClips(), service.loadClips()]);
    fail(error);
    expect(await results).toEqual([
      { status: 'rejected', reason: error },
      { status: 'rejected', reason: error },
    ]);
    expect(await service.loadClips()).toEqual([]);
    expect(load).toHaveBeenCalledTimes(2);
  });

  it('releases shared auxiliary geometry, materials and textures once across all GLTF scenes', async () => {
    const gltf = asset();
    const geometry = new THREE.BoxGeometry();
    const texture = new THREE.Texture();
    const material = new THREE.MeshBasicMaterial({ map: texture });
    const geometryDispose = vi.spyOn(geometry, 'dispose');
    const materialDispose = vi.spyOn(material, 'dispose');
    const textureDispose = vi.spyOn(texture, 'dispose');
    gltf.scene.add(new THREE.Mesh(geometry, [material, material]));
    const alternative = new THREE.Group();
    alternative.add(new THREE.Mesh(geometry, material));
    gltf.scenes.push(alternative);
    vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(gltf);
    const service = new AvatarAnimationsService();
    await service.loadClips();
    await service.loadClips();
    expect(geometryDispose).toHaveBeenCalledOnce();
    expect(materialDispose).toHaveBeenCalledOnce();
    expect(textureDispose).toHaveBeenCalledOnce();
  });

  it('releases auxiliary skeleton resources', async () => {
    const gltf = asset();
    const skeleton = new THREE.Skeleton([new THREE.Bone()]);
    const mesh = new THREE.SkinnedMesh(new THREE.BufferGeometry(), new THREE.MeshBasicMaterial());
    mesh.skeleton = skeleton;
    gltf.scene.add(mesh);
    const dispose = vi.spyOn(skeleton, 'dispose');
    vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(gltf);
    await new AvatarAnimationsService().loadClips();
    expect(dispose).toHaveBeenCalledOnce();
  });

  it('keeps shared clips playable by independent mixers after releasing the auxiliary scene', async () => {
    const clip = new THREE.AnimationClip('Idle_A', 1, [
      new THREE.NumberKeyframeTrack('Arm.position[x]', [0, 1], [0, 1]),
    ]);
    vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(asset([clip]));
    const [sharedClip] = await new AvatarAnimationsService().loadClips();
    const first = new THREE.Group();
    const second = new THREE.Group();
    const firstArm = new THREE.Object3D();
    const secondArm = new THREE.Object3D();
    firstArm.name = secondArm.name = 'Arm';
    first.add(firstArm);
    second.add(secondArm);
    const firstMixer = new THREE.AnimationMixer(first);
    const secondMixer = new THREE.AnimationMixer(second);
    firstMixer.clipAction(sharedClip).play();
    secondMixer.clipAction(sharedClip).play();
    firstMixer.update(0.25);
    secondMixer.update(0.75);
    expect(firstArm.position.x).toBeCloseTo(0.25);
    expect(secondArm.position.x).toBeCloseTo(0.75);
  });

  it('caches an empty clip list without retrying a successful load', async () => {
    const load = vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(asset());
    const service = new AvatarAnimationsService();
    expect(await service.loadClips()).toEqual([]);
    expect(await service.loadClips()).toEqual([]);
    expect(load).toHaveBeenCalledOnce();
  });
});
