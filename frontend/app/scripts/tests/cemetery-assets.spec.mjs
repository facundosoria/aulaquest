// @vitest-environment node
import { readFileSync } from 'node:fs';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { describe, expect, it } from 'vitest';
import { CEMETERY_KIT } from '../../src/app/features/roadmap/domain/world-gen/cemetery-kit.ts';
import {
  fitCemeteryBuilding,
  isCemeteryBuilding,
} from '../../src/app/features/roadmap/engine/cemetery-buildings.ts';
import { batchDesertBuilding } from '../../src/app/features/roadmap/engine/desert-buildings.ts';
import { buildingCollider } from '../../src/app/features/roadmap/engine/building-collider.ts';
import { fitFinalCastle } from '../../src/app/features/roadmap/engine/final-castle-fit.ts';

const stats = group => {
  let meshes = 0;
  let triangles = 0;
  const emissive = new Set();
  group.traverse(object => {
    if (!object.isMesh) return;
    meshes++;
    triangles += (object.geometry.index?.count ?? object.geometry.attributes.position.count) / 3;
    for (const material of Array.isArray(object.material) ? object.material : [object.material])
      emissive.add(JSON.stringify([material.emissive.toArray(), material.emissiveIntensity]));
  });
  return { meshes, triangles, emissive: [...emissive].sort() };
};

describe('shipped cemetery necropolis', () => {
  it('batches the real asset, retains its spectral materials and fits a solid final landmark', async () => {
    const bytes = readFileSync(`src${CEMETERY_KIT.castle}`);
    const gltf = await new GLTFLoader().parseAsync(
      bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength),
      '',
    );
    expect(gltf.animations).toHaveLength(0);
    const source = gltf.scene;
    const original = stats(source);
    expect(original.meshes).toBe(697);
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
      expect(batched.emissive).toEqual(original.emissive);
      expect(batched.emissive.length).toBeGreaterThan(1);
      expect(batched.meshes).toBeLessThan(20);
      expect(stats(source)).toEqual(original);
      model.position.set(12, 2, -6);
      model.rotation.y = Math.PI / 3;
      fitCemeteryBuilding(model, CEMETERY_KIT.castle, 2.5);
      const box = new THREE.Box3().setFromObject(model);
      expect(box.min.y).toBeCloseTo(2.52);
      expect(box.getCenter(new THREE.Vector3()).x).toBeCloseTo(12);
      expect(box.getCenter(new THREE.Vector3()).z).toBeCloseTo(-6);
      expect(box.getSize(new THREE.Vector3()).y).toBeGreaterThan(8);
      const collider = buildingCollider(model, 1);
      expect(collider.bounds.yaw).toBeCloseTo(model.rotation.y);
      expect(
        Math.max(
          collider.bounds.maxX - collider.bounds.minX,
          collider.bounds.maxZ - collider.bounds.minZ,
        ),
      ).toBeCloseTo(4.48, 4);
      const fitted = model.getObjectByName('cemetery-building-fit');
      const front = new THREE.Vector3(0, 0, -1).transformDirection(fitted.matrixWorld);
      const approach = new THREE.Vector3(0, 0, 1).applyAxisAngle(
        new THREE.Vector3(0, 1, 0),
        model.rotation.y,
      );
      expect(front.dot(approach)).toBeCloseTo(1);
      fitCemeteryBuilding(model, CEMETERY_KIT.castle, 2.5);
      expect(new THREE.Box3().setFromObject(model)).toEqual(box);
      // Exercise the production order: per-kit fitting, shared castle sizing, then collision.
      fitFinalCastle(model, 2.5);
      const finalBounds = new THREE.Box3().setFromObject(model);
      expect(finalBounds.getSize(new THREE.Vector3()).y).toBeCloseTo(7);
      expect(finalBounds.min.y).toBeCloseTo(2.52);
      const finalCollider = buildingCollider(model, 1).bounds;
      expect(
        Math.max(finalCollider.maxX - finalCollider.minX, finalCollider.maxZ - finalCollider.minZ),
      ).toBeLessThanOrEqual(6);
      expect(stats(model).emissive).toEqual(original.emissive);
      expect(stats(source)).toEqual(original);
    } finally {
      geometries.forEach(geometry => geometry.dispose());
      materials.forEach(material => material.dispose());
    }
  });

  it('does not normalize the original crypts or other biome buildings', () => {
    const group = new THREE.Group();
    const child = new THREE.Group();
    group.add(child);
    for (const path of ['toString', '/crypt_small.glb', '/castle.glb']) {
      expect(isCemeteryBuilding(path)).toBe(false);
      fitCemeteryBuilding(group, path);
      expect(group.children).toEqual([child]);
    }
  });
});
