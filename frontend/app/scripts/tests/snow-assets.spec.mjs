// @vitest-environment node
import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { describe, expect, it } from 'vitest';
import { SNOW_KIT } from '../../src/app/features/roadmap/domain/world-gen/snow-kit.ts';
import {
  fitSnowBuilding,
  stripSnowBuildingScenery,
} from '../../src/app/features/roadmap/engine/snow-buildings.ts';
import { batchDesertBuilding } from '../../src/app/features/roadmap/engine/desert-buildings.ts';

function meshStats(group) {
  let meshes = 0;
  let triangles = 0;
  group.traverse(object => {
    if (!object.isMesh) return;
    meshes++;
    triangles += (object.geometry.index?.count ?? object.geometry.attributes.position.count) / 3;
  });
  return { meshes, triangles };
}

/** Validate the shipped files, not synthetic boxes: packaging and semantic mesh names are contracts. */
describe('shipped snow buildings', () => {
  it.each([
    [SNOW_KIT.annex, 1.92, '729c7ff76b1409a28f4082f92dbb6a14a72b20d80366a57e58a69943d249a8fe'],
    [SNOW_KIT.tower, 2.28, 'c125495a81e0db9526e6c69d7de45d1585008ba55c3ecef2cd1fdc59704a496c'],
    [SNOW_KIT.castle, 3.84, '752e2a64106bee1f23d17cad68017e9a65bc056d05ac6fbf16646adfd2fabfa6'],
  ])(
    'loads, cleans, batches and seats %s without damaging its source',
    async (url, width, sourceHash) => {
      const bytes = readFileSync(`src${url}`);
      // Renaming/re-exporting parts is an asset contract change, requiring review of removal rules.
      expect(createHash('sha256').update(bytes).digest('hex')).toBe(sourceHash);
      expect(bytes.readUInt32LE(0)).toBe(0x46546c67); // glTF binary header
      expect(bytes.readUInt32LE(4)).toBe(2);
      const data = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
      const gltf = await new GLTFLoader().parseAsync(data, '');
      expect(gltf.animations).toHaveLength(0);
      const source = gltf.scene;
      const original = meshStats(source);
      const model = source.clone(true);
      const geometries = new Set();
      const materials = new Set();
      const own = group =>
        group.traverse(object => {
          if (!object.isMesh) return;
          geometries.add(object.geometry);
          for (const material of Array.isArray(object.material)
            ? object.material
            : [object.material])
            materials.add(material);
        });
      own(source);
      try {
        const attached = [];
        source.traverse(object => {
          if (/^(Cadena|Bandera|Balcon)_/.test(object.name)) attached.push(object.name);
          if (
            /^(Antorcha_(poste|mastil|pont_mastil)|Estandarte_mastil|Valla_poste)/.test(object.name)
          ) {
            // These are freestanding posts planted at the original island datum, not wall fixtures.
            expect(new THREE.Box3().setFromObject(object).min.y).toBeLessThan(0.15);
          }
        });
        stripSnowBuildingScenery(model, url);
        const architecture = meshStats(model);
        expect(architecture.meshes).toBeGreaterThan(100);
        expect(architecture.meshes).toBeLessThan(original.meshes);
        model.traverse(object =>
          expect(
            /^(Isla|Puente|Grua|Caja|Barril|Valla|Totem|Antorcha|Chemin|Pierre|Estandarte)_/.test(
              object.name,
            ),
          ).toBe(false),
        );
        for (const name of attached) expect(model.getObjectByName(name), name).toBeDefined();
        expect(meshStats(source)).toEqual(original);
        batchDesertBuilding(model);
        own(model);
        const batched = meshStats(model);
        expect(batched.triangles).toBe(architecture.triangles);
        expect(batched.meshes).toBeLessThan(20);
        fitSnowBuilding(model, url, 0.5);
        const bounds = new THREE.Box3().setFromObject(model);
        const size = bounds.getSize(new THREE.Vector3());
        expect(Math.max(size.x, size.z)).toBeCloseTo(width, 4);
        const support = model
          .getObjectByName('snow-building-fit')
          .localToWorld(new THREE.Vector3(0, 0.075, 0));
        expect(support.y).toBeCloseTo(0.48);
        expect(bounds.getCenter(new THREE.Vector3()).x).toBeCloseTo(0);
        expect(bounds.getCenter(new THREE.Vector3()).z).toBeCloseTo(0);
        fitSnowBuilding(model, url, 0.5);
        expect(new THREE.Box3().setFromObject(model)).toEqual(bounds);
      } finally {
        geometries.forEach(geometry => geometry.dispose());
        materials.forEach(material => material.dispose());
      }
    },
  );
});
