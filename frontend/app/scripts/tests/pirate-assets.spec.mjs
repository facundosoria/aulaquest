// @vitest-environment node
import { readFileSync } from 'node:fs';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { describe, expect, it } from 'vitest';
import { PIRATE_KIT } from '../../src/app/features/roadmap/domain/world-gen/pirate-kit.ts';
import {
  fitPirateBuilding,
  isPirateBuilding,
} from '../../src/app/features/roadmap/engine/pirate-buildings.ts';
import { batchDesertBuilding } from '../../src/app/features/roadmap/engine/desert-buildings.ts';
import { buildingCollider } from '../../src/app/features/roadmap/engine/building-collider.ts';
import { fitFinalCastle } from '../../src/app/features/roadmap/engine/final-castle-fit.ts';

const stats = group => {
  let meshes = 0;
  let triangles = 0;
  group.traverse(object => {
    if (!object.isMesh) return;
    meshes++;
    triangles += (object.geometry.index?.count ?? object.geometry.attributes.position.count) / 3;
  });
  return { meshes, triangles };
};

describe('shipped pirate land buildings', () => {
  it.each([
    [PIRATE_KIT.annex, 1.92],
    [PIRATE_KIT.tower, 2.28],
    [PIRATE_KIT.castle, 5.76],
  ])('loads, batches and fits %s while retaining the cached source', async (url, width) => {
    const bytes = readFileSync(`src${url}`);
    const gltf = await new GLTFLoader().parseAsync(
      bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength),
      '',
    );
    expect(gltf.animations).toHaveLength(0);
    const source = gltf.scene;
    const original = stats(source);
    expect(original.meshes).toBeGreaterThan(600);
    const model = source.clone(true);
    const geometries = new Set();
    const materials = new Set();
    const own = group =>
      group.traverse(object => {
        if (!object.isMesh) return;
        geometries.add(object.geometry);
        for (const material of Array.isArray(object.material) ? object.material : [object.material])
          materials.add(material);
      });
    own(source);
    try {
      batchDesertBuilding(model);
      own(model);
      const batched = stats(model);
      expect(batched.triangles).toBe(original.triangles);
      expect(batched.meshes).toBeLessThan(20);
      expect(stats(source)).toEqual(original);
      fitPirateBuilding(model, url, 0.5);
      const box = new THREE.Box3().setFromObject(model);
      const size = box.getSize(new THREE.Vector3());
      expect(Math.max(size.x, size.z)).toBeCloseTo(width, 4);
      expect(box.min.y).toBeCloseTo(0.52);
      expect(box.getCenter(new THREE.Vector3()).x).toBeCloseTo(0);
      expect(box.getCenter(new THREE.Vector3()).z).toBeCloseTo(0);
      fitPirateBuilding(model, url, 0.5);
      expect(new THREE.Box3().setFromObject(model)).toEqual(box);
      model.position.set(12, 2, -6);
      model.rotation.y = Math.PI / 3;
      fitPirateBuilding(model, url, 2.5);
      const moved = new THREE.Box3().setFromObject(model);
      expect(moved.min.y).toBeCloseTo(2.52);
      expect(moved.getCenter(new THREE.Vector3()).x).toBeCloseTo(12);
      expect(moved.getCenter(new THREE.Vector3()).z).toBeCloseTo(-6);
      const fit = model.getObjectByName('pirate-building-fit');
      const front = new THREE.Vector3(0, 0, -1).transformDirection(fit.matrixWorld);
      const approach = new THREE.Vector3(0, 0, 1).applyAxisAngle(
        new THREE.Vector3(0, 1, 0),
        model.rotation.y,
      );
      expect(front.dot(approach)).toBeCloseTo(1);
      const collider = buildingCollider(model, 1);
      expect(collider.bounds).toBeDefined();
      expect(collider.bounds.yaw).toBeCloseTo(model.rotation.y);
      expect(
        Math.max(
          collider.bounds.maxX - collider.bounds.minX,
          collider.bounds.maxZ - collider.bounds.minZ,
        ),
      ).toBeCloseTo(width, 4);
      if (url === PIRATE_KIT.castle) {
        fitFinalCastle(model, 2.5);
        const finalBox = new THREE.Box3().setFromObject(model);
        expect(finalBox.getSize(new THREE.Vector3()).y).toBeGreaterThan(6.4);
        expect(finalBox.getSize(new THREE.Vector3()).y).toBeLessThan(6.6);
        expect(finalBox.min.y).toBeCloseTo(2.52);
        const finalCollider = buildingCollider(model, 1).bounds;
        expect(
          Math.max(
            finalCollider.maxX - finalCollider.minX,
            finalCollider.maxZ - finalCollider.minZ,
          ),
        ).toBeCloseTo(6, 4);
        expect(stats(source)).toEqual(original);
      }
    } finally {
      geometries.forEach(geometry => geometry.dispose());
      materials.forEach(material => material.dispose());
    }
  });

  it('leaves sea creatures and unrelated buildings untouched', () => {
    const model = new THREE.Group();
    const child = new THREE.Group();
    model.add(child);
    for (const path of ['toString', 'constructor', '/tentacle.glb', '/ship.glb']) {
      expect(isPirateBuilding(path)).toBe(false);
      fitPirateBuilding(model, path);
      expect(model.children).toEqual([child]);
    }
  });
});
