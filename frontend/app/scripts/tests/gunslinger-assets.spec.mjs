// @vitest-environment node
import { existsSync, readFileSync } from 'node:fs';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { describe, expect, it } from 'vitest';
import { poseNativeGunslinger } from '../../src/app/features/roadmap/engine/gunslinger-pose.ts';
import {
  DESERT_DUEL_CLASSES,
  DESERT_DUEL_CLIPS,
  DESERT_DUEL_WEAPONS,
  RAIL_TIME_CAR_ASSET,
  desertCharacterAsset,
} from '../../src/app/features/roadmap/engine/desert-assets.ts';

describe('shipped gunslinger rigs', () => {
  it('ships every catalogued weapon, animation and time car', () => {
    const paths = [
      ...DESERT_DUEL_WEAPONS.map(w => w.path),
      ...Object.values(DESERT_DUEL_CLIPS),
      RAIL_TIME_CAR_ASSET,
    ];
    expect(paths.every(path => existsSync(`src${path}`))).toBe(true);
  });
  it.each(DESERT_DUEL_CLASSES)(
    'poses the actual %s GLB, including both arms and the weapon slot',
    async name => {
      const bytes = readFileSync(`src${desertCharacterAsset(name)}`);
      const data = new ArrayBuffer(bytes.byteLength);
      new Uint8Array(data).set(bytes);
      // Only substitute image/material decoding; hierarchy, skinning and bone transforms are real.
      const loader = new GLTFLoader().register(() => ({
        name: 'rig-test-material',
        loadMaterial: () => Promise.resolve(new THREE.MeshStandardMaterial()),
      }));
      const gltf = await loader.parseAsync(data, '');
      const gun = new THREE.Group();
      gun.add(new THREE.Mesh(new THREE.BoxGeometry(1, 0.3, 0.15)));
      const pose = poseNativeGunslinger(gltf.scene, gun, 0.65);
      pose.updateAim();
      expect(gun.parent?.name).toBe('handslotr');
      const point = pose.tip.getWorldPosition(new THREE.Vector3());
      expect(point.toArray().every(Number.isFinite)).toBe(true);
      const skeletons = new Set();
      gltf.scene.traverse(o => {
        if (o instanceof THREE.SkinnedMesh) skeletons.add(o.skeleton);
      });
      skeletons.forEach(skeleton => skeleton.dispose());
    },
  );
});
