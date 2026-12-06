import '@angular/compiler';
import { Injector } from '@angular/core';
import * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AssetCacheService } from './asset-cache.service';
import { SNOW_KIT } from '../domain/world-gen/snow-kit';
import { LAVA_KIT } from '../domain/world-gen/lava-kit';

describe('AssetCacheService', () => {
  it.each([SNOW_KIT.tower, LAVA_KIT.tower, LAVA_KIT.castle])(
    'strips scenery from %s before batching without changing or leaking the shared source model',
    async model => {
      const scene = new THREE.Group();
      const geometry = new THREE.BoxGeometry();
      const material = new THREE.MeshStandardMaterial();
      for (const [name, x, y] of [
        ['Santuario_pared', 0, 0],
        ['Isla_roca_inferior', 0, -10],
        ['Puente_arco_0', 10, 0],
      ] as const) {
        const mesh = new THREE.Mesh(geometry, material);
        mesh.name = name;
        mesh.position.set(x, y, 0);
        scene.add(mesh);
      }
      vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue({ scene } as GLTF);
      const disposed = vi.spyOn(geometry, 'dispose');
      const assets = new AssetCacheService();
      const first = await assets.loadStaticBuilding(model);
      const second = await assets.loadStaticBuilding(model);
      expect(new THREE.Box3().setFromObject(first).getSize(new THREE.Vector3()).toArray()).toEqual([
        1, 1, 1,
      ]);
      expect(new THREE.Box3().setFromObject(second)).toEqual(new THREE.Box3().setFromObject(first));
      expect(scene.children).toHaveLength(3);
      assets.dispose();
      expect(disposed).toHaveBeenCalledOnce();
    },
  );

  it('preloads models side by side and lets later loads join the same request', async () => {
    const pending = new Map<string, (gltf: GLTF) => void>();
    const loadAsync = vi
      .spyOn(GLTFLoader.prototype, 'loadAsync')
      .mockImplementation(url => new Promise(resolve => pending.set(url, resolve)));
    const assets = new AssetCacheService();

    assets.preload(['a.glb', '/b.glb']);
    expect([...pending.keys()]).toEqual(['/a.glb', '/b.glb']);

    const second = assets.load('/b.glb');
    pending.get('/b.glb')!(createGltf('b'));
    expect((await second).name).toBe('b');
    expect(loadAsync).toHaveBeenCalledTimes(2);
    assets.dispose();
  });

  it('keeps a failed preload silent and asks for the model again on load', async () => {
    const loadAsync = vi
      .spyOn(GLTFLoader.prototype, 'loadAsync')
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(createGltf('retry'));
    const assets = new AssetCacheService();

    assets.preload(['/broken.glb']);
    await Promise.resolve();
    await Promise.resolve();

    expect((await assets.load('/broken.glb')).name).toBe('retry');
    expect(loadAsync).toHaveBeenCalledTimes(2);
    assets.dispose();
  });

  it('requires an explicit world-scoped provider instead of a root cache', () => {
    const definition = AssetCacheService as unknown as { ɵprov: { providedIn: unknown } };
    expect(definition.ɵprov.providedIn).toBeNull();
  });

  it('keeps live clones in another world valid when the first page releases its cache', async () => {
    const worlds = [0, 1].map(() => Injector.create({ providers: [AssetCacheService] }));
    const scenes = [createGltf('first'), createGltf('second')];
    scenes.forEach(gltf =>
      gltf.scene.add(new THREE.Mesh(new THREE.BoxGeometry(), new THREE.MeshStandardMaterial())),
    );
    vi.spyOn(GLTFLoader.prototype, 'loadAsync')
      .mockResolvedValueOnce(scenes[0])
      .mockResolvedValueOnce(scenes[1]);
    const caches = worlds.map(world => world.get(AssetCacheService));
    expect(caches[0]).not.toBe(caches[1]);
    const clones = await Promise.all(caches.map(cache => cache.load('/same-url.glb')));
    const live = clones[1].children[0] as THREE.Mesh;
    const geometry = vi.spyOn(live.geometry, 'dispose');
    const material = vi.spyOn(live.material as THREE.Material, 'dispose');
    clones[0].removeFromParent();
    caches[0].dispose();
    expect(geometry).not.toHaveBeenCalled();
    expect(material).not.toHaveBeenCalled();
    clones[1].removeFromParent();
    caches[1].dispose();
    expect(geometry).toHaveBeenCalledOnce();
    expect(material).toHaveBeenCalledOnce();
  });

  it('does not turn a late network failure from an obsolete clip request into empty clips', async () => {
    let fail!: (error: Error) => void;
    vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockReturnValueOnce(
      new Promise<GLTF>((_resolve, reject) => {
        fail = reject;
      }),
    );
    const assets = new AssetCacheService();
    const pending = assets.loadClips('/obsolete-clips.glb');
    const failure = new Error('late network failure');
    const cancelled = expect(pending).rejects.toBe(failure);
    assets.dispose();
    fail(failure);
    await cancelled;
  });
  it('propagates lifecycle cancellation of clips instead of silently returning empty animation', async () => {
    let finish!: (value: GLTF) => void;
    vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockReturnValueOnce(
      new Promise<GLTF>(resolve => {
        finish = resolve;
      }),
    );
    const assets = new AssetCacheService();
    const pending = assets.loadClips('/clips.glb');
    const rejected = expect(pending).rejects.toMatchObject({ name: 'AbortError' });
    assets.dispose();
    finish(createGltf('old-clips'));
    await rejected;
  });

  it.each([true, false])(
    'keeps current geometry and clips valid regardless of which generation finishes first: %s',
    async oldFirst => {
      let finishOld!: (value: GLTF) => void;
      let finishNew!: (value: GLTF) => void;
      vi.spyOn(GLTFLoader.prototype, 'loadAsync')
        .mockReturnValueOnce(
          new Promise<GLTF>(resolve => {
            finishOld = resolve;
          }),
        )
        .mockReturnValueOnce(
          new Promise<GLTF>(resolve => {
            finishNew = resolve;
          }),
        );
      const assets = new AssetCacheService();
      const old = assets.load('/shared.glb');
      const oldRejected = expect(old).rejects.toMatchObject({ name: 'AbortError' });
      assets.dispose();
      const current = Promise.all([assets.load('/shared.glb'), assets.loadClips('/shared.glb')]);
      const fresh = createGltf('current');
      fresh.animations.push(new THREE.AnimationClip('current-walk', 1, []));
      if (oldFirst) {
        finishOld(createGltf('old'));
        await oldRejected;
        finishNew(fresh);
      } else {
        finishNew(fresh);
        await current;
        finishOld(createGltf('old'));
      }
      const [model, clips] = await current;
      await oldRejected;
      expect(model.name).toBe('current');
      expect(clips[0].name).toBe('current-walk');
      expect((await assets.load('/shared.glb')).name).toBe('current');
      assets.dispose();
    },
  );
  it.each(['loadDesertBuilding', 'loadStaticBuilding'] as const)(
    'rejects an obsolete %s load after disposal',
    async method => {
      let finish!: (value: GLTF) => void;
      vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockReturnValueOnce(
        new Promise<GLTF>(resolve => {
          finish = resolve;
        }),
      );
      const assets = new AssetCacheService();
      const pending = assets[method]('/building.glb');
      const cancelled = expect(pending).rejects.toMatchObject({ name: 'AbortError' });
      assets.dispose();
      const obsolete = createGltf('obsolete');
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(), new THREE.MeshStandardMaterial());
      obsolete.scene.add(mesh);
      const geometryDisposed = vi.spyOn(mesh.geometry, 'dispose');
      const materialDisposed = vi.spyOn(mesh.material, 'dispose');
      finish(obsolete);
      await cancelled;
      expect(geometryDisposed).toHaveBeenCalledTimes(1);
      expect(materialDisposed).toHaveBeenCalledTimes(1);
    },
  );
  it.each(['loadDesertBuilding', 'loadStaticBuilding'] as const)(
    'shares %s geometry between concurrent loads and releases it once',
    async method => {
      const scene = new THREE.Group();
      const geometry = new THREE.BoxGeometry();
      const material = new THREE.MeshStandardMaterial();
      scene.add(new THREE.Mesh(geometry, material), new THREE.Mesh(geometry, material));
      vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue({ scene } as GLTF);
      const assets = new AssetCacheService();
      const [a, b] = await Promise.all([
        assets[method]('/building.glb'),
        assets[method]('/building.glb'),
      ]);
      const first = a.children.find(o => o instanceof THREE.Mesh) as THREE.Mesh;
      const second = b.children.find(o => o instanceof THREE.Mesh) as THREE.Mesh;
      expect(first.geometry).toBe(second.geometry);
      expect(first.geometry).not.toBe(geometry);
      const dispose = vi.spyOn(first.geometry, 'dispose');
      assets.dispose();
      expect(dispose).toHaveBeenCalledTimes(1);
    },
  );
  let previousThreeCacheEnabled: boolean;

  beforeEach(() => {
    previousThreeCacheEnabled = THREE.Cache.enabled;
    THREE.Cache.enabled = false;
    THREE.Cache.clear();
  });

  afterEach(() => {
    THREE.Cache.enabled = previousThreeCacheEnabled;
    THREE.Cache.clear();
    vi.restoreAllMocks();
  });

  it('shares one GLTF request between model and animation loads', async () => {
    const gltf: GLTF = {
      scene: new THREE.Group(),
      scenes: [],
      animations: [new THREE.AnimationClip('idle', 1, [])],
      cameras: [],
      asset: { version: '2.0' },
      parser: {} as GLTF['parser'],
      userData: {},
    };
    const loadAsync = vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(gltf);
    const assets = new AssetCacheService();

    const [model, clips] = await Promise.all([
      assets.load('/assets/roadmap/world/characters/keeper.glb'),
      assets.loadClips('/assets/roadmap/world/characters/keeper.glb'),
    ]);

    expect(model).not.toBe(gltf.scene);
    expect(clips).toBe(gltf.animations);
    expect(loadAsync).toHaveBeenCalledTimes(1);
  });

  it('enables the shared Three.js cache before loading glTF dependencies', async () => {
    const gltf: GLTF = {
      scene: new THREE.Group(),
      scenes: [],
      animations: [],
      cameras: [],
      asset: { version: '2.0' },
      parser: {} as GLTF['parser'],
      userData: {},
    };
    vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(gltf);
    const assets = new AssetCacheService();

    await assets.load(
      '/assets/roadmap/world/Hexagon/Assets/gltf/decoration/japan/WoodenBox_Stack.gltf',
    );

    expect(THREE.Cache.enabled).toBe(true);
  });

  it('reuses model requests after a world disposes and reopens the cache', async () => {
    const gltf: GLTF = {
      scene: new THREE.Group(),
      scenes: [],
      animations: [],
      cameras: [],
      asset: { version: '2.0' },
      parser: {} as GLTF['parser'],
      userData: {},
    };
    const loadAsync = vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockResolvedValue(gltf);
    const assets = new AssetCacheService();
    const url = '/assets/roadmap/world/characters/keeper.glb';

    await assets.load(url);
    assets.dispose();
    await assets.load(url);
    await assets.load(url);

    expect(loadAsync).toHaveBeenCalledTimes(2);
  });

  it('keeps a reopened session isolated from a glTF request that resolves after dispose', async () => {
    let resolveOld!: (gltf: GLTF) => void;
    let resolveCurrent!: (gltf: GLTF) => void;
    const oldLoad = new Promise<GLTF>(resolve => {
      resolveOld = resolve;
    });
    const currentLoad = new Promise<GLTF>(resolve => {
      resolveCurrent = resolve;
    });
    const loadAsync = vi
      .spyOn(GLTFLoader.prototype, 'loadAsync')
      .mockReturnValueOnce(oldLoad)
      .mockReturnValueOnce(currentLoad);
    const assets = new AssetCacheService();
    const url = '/assets/roadmap/world/characters/keeper.glb';

    const oldModel = assets.load(url);
    const obsolete = expect(oldModel).rejects.toMatchObject({ name: 'AbortError' });
    assets.dispose();
    const currentModel = assets.load(url);

    const staleGltf = createGltf('stale');
    resolveOld(staleGltf);
    await obsolete;

    const secondCurrentModel = assets.load(url);
    resolveCurrent(createGltf('current'));

    const models = await Promise.all([currentModel, secondCurrentModel]);

    expect(loadAsync).toHaveBeenCalledTimes(2);
    expect(models.map(model => model.name)).toEqual(['current', 'current']);
  });
});

function createGltf(sceneName: string): GLTF {
  const scene = new THREE.Group();
  scene.name = sceneName;
  return {
    scene,
    scenes: [scene],
    animations: [],
    cameras: [],
    asset: { version: '2.0' },
    parser: {} as GLTF['parser'],
    userData: {},
  };
}
