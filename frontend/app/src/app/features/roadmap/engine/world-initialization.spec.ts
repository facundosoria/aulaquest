import { describe, expect, it, vi } from 'vitest';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import * as THREE from 'three';
import { AssetCacheService } from './asset-cache.service';
import { completeWorldInitialization } from './world-initialization';
import { CharacterController } from './character-controller';
import { AssetLoadCancelledError } from './asset-load-cancelled';

describe('world initialization boundary', () => {
  it('does not let the avatar animation fallback swallow lifecycle cancellation', async () => {
    const assets = new AssetCacheService();
    const cancellation = new AssetLoadCancelledError();
    const clips = vi.spyOn(assets, 'loadClips').mockRejectedValue(cancellation);
    await expect(new CharacterController(assets, 1.8, 1.8).loadAnimations()).rejects.toBe(
      cancellation,
    );
    clips.mockRestore();
  });
  it.each([
    new DOMException('network aborted', 'AbortError'),
    Object.assign(new Error('same name'), { name: 'AbortError' }),
  ])(
    'reports an abort of the active initialization instead of leaving the spinner pending',
    async error => {
      let loading = true;
      const failed = vi.fn(() => {
        loading = false;
      });
      const ready = vi.fn();
      await completeWorldInitialization(Promise.reject(error), ready, failed, () => true);
      expect(loading).toBe(false);
      expect(failed).toHaveBeenCalledWith(error);
      expect(ready).not.toHaveBeenCalled();
    },
  );

  it('ignores stale failures and stale successful results after replacement', async () => {
    const ready = vi.fn();
    const failed = vi.fn();
    await completeWorldInitialization(
      Promise.reject(new Error('old failure')),
      ready,
      failed,
      () => false,
    );
    await completeWorldInitialization(Promise.resolve(), ready, failed, () => false);
    expect(ready).not.toHaveBeenCalled();
    expect(failed).not.toHaveBeenCalled();
  });

  it.each([false, true])(
    'routes real asset cancellation according to whether its page attempt is still current: %s',
    async active => {
      let finish!: (gltf: GLTF) => void;
      const spy = vi.spyOn(GLTFLoader.prototype, 'loadAsync').mockReturnValueOnce(
        new Promise<GLTF>(resolve => {
          finish = resolve;
        }),
      );
      const assets = new AssetCacheService();
      const ready = vi.fn();
      const failed = vi.fn();
      const initialization = assets.load('/cancelled.glb').then(() => undefined);
      const settled = completeWorldInitialization(initialization, ready, failed, () => active);
      assets.dispose();
      finish({ scene: new THREE.Group() } as GLTF);
      await settled;
      expect(ready).not.toHaveBeenCalled();
      expect(failed).toHaveBeenCalledTimes(active ? 1 : 0);
      spy.mockRestore();
    },
  );
  it('reports genuine failures and only marks successful initialization ready', async () => {
    const ready = vi.fn();
    const failed = vi.fn();
    const error = new Error('broken asset');
    await completeWorldInitialization(Promise.reject(error), ready, failed, () => true);
    expect(failed).toHaveBeenCalledWith(error);
    expect(ready).not.toHaveBeenCalled();
    await completeWorldInitialization(Promise.resolve(), ready, failed, () => true);
    expect(ready).toHaveBeenCalledOnce();
  });
});
