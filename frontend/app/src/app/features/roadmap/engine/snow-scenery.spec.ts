import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { buildSnowScenery } from './snow-scenery';
import { findSnowPonds, SNOW_POND_CLEARANCE } from './snow-wildlife-placement';
import { SnowResources } from './snow-resources';

describe('restored snow valley', () => {
  afterEach(() => vi.restoreAllMocks());
  it.each([20, 90, 250])('keeps the entire ice surface above the terrain at radius %s', radius => {
    const scenery = buildSnowScenery(35, -17, radius);
    const ground = scenery.group.getObjectByName('snow-valley-ground') as THREE.Mesh;
    const ice = scenery.group.getObjectByName('skating-ponds') as THREE.InstancedMesh;
    ground.raycast = THREE.Mesh.prototype.raycast;
    scenery.group.updateMatrixWorld(true);
    const matrix = new THREE.Matrix4();
    const ray = new THREE.Raycaster();
    for (let i = 0; i < ice.count; i++) {
      ice.getMatrixAt(i, matrix);
      const center = new THREE.Vector3().setFromMatrixPosition(matrix);
      const surface = center.y + 0.1;
      let highest = -Infinity;
      for (const ring of [0, 0.5, 1]) {
        for (let step = 0; step < 40; step++) {
          const angle = (step * Math.PI * 2) / 40;
          ray.set(
            new THREE.Vector3(
              center.x + Math.cos(angle) * 6 * ring,
              10,
              center.z + Math.sin(angle) * 5 * ring,
            ),
            new THREE.Vector3(0, -1, 0),
          );
          const terrain = ray.intersectObject(ground)[0].point.y;
          highest = Math.max(highest, terrain);
          expect(surface, `rink ${i}, ring ${ring}, step ${step}`).toBeGreaterThan(terrain + 0.025);
        }
      }
      expect(surface - highest).toBeLessThan(0.16);
    }
    scenery.dispose();
  });
  it('keeps the actual terrain corners inside the expanded camera depth from an outer map tile', () => {
    const radius = 250;
    const scenery = buildSnowScenery(0, 0, radius);
    const ground = scenery.group.getObjectByName('snow-valley-ground') as THREE.Mesh;
    const bounds = new THREE.Box3().setFromObject(ground);
    const camera = new THREE.PerspectiveCamera(55, 1.5, 0.1, scenery.cameraFar);
    camera.position.set(radius, 20, 0);
    for (const x of [bounds.min.x, bounds.max.x]) {
      for (const z of [bounds.min.z, bounds.max.z]) {
        const target = new THREE.Vector3(x, bounds.min.y, z);
        camera.lookAt(target);
        camera.updateMatrixWorld(true);
        const frustum = new THREE.Frustum().setFromProjectionMatrix(
          new THREE.Matrix4().multiplyMatrices(camera.projectionMatrix, camera.matrixWorldInverse),
        );
        expect(frustum.containsPoint(target)).toBe(true);
      }
    }
    scenery.dispose();
  });
  it.each([20, 90, 250])(
    'seats rink ice and its banks in the rendered terrain at radius %s',
    radius => {
      const scenery = buildSnowScenery(35, -17, radius);
      const ground = scenery.group.getObjectByName('snow-valley-ground') as THREE.Mesh;
      const ice = scenery.group.getObjectByName('skating-ponds') as THREE.InstancedMesh;
      const banks = scenery.group.getObjectByName('skating-pond-banks') as THREE.InstancedMesh;
      ground.raycast = THREE.Mesh.prototype.raycast;
      scenery.group.updateMatrixWorld(true);
      const matrix = new THREE.Matrix4();
      const ray = new THREE.Raycaster();
      for (let i = 0; i < ice.count; i++) {
        ice.getMatrixAt(i, matrix);
        const center = new THREE.Vector3().setFromMatrixPosition(matrix);
        ray.set(new THREE.Vector3(center.x, 10, center.z), new THREE.Vector3(0, -1, 0));
        const terrain = ray.intersectObject(ground)[0].point.y;
        expect(center.y + 0.1).toBeGreaterThan(terrain + 0.025);
        expect(center.y + 0.1 - terrain).toBeLessThan(0.5);
        expect(banks).toBeDefined();
        banks.getMatrixAt(i, matrix);
        const bank = new THREE.Box3()
          .setFromBufferAttribute(banks.geometry.getAttribute('position') as THREE.BufferAttribute)
          .applyMatrix4(matrix);
        expect(bank.min.y).toBeLessThan(terrain - 0.5);
        expect(bank.max.y).toBeGreaterThanOrEqual(center.y - 0.1);
      }
      scenery.dispose();
    },
  );

  it('keeps all procedural vegetation, crystals and lanterns outside built structure footprints', () => {
    const obstacle = new THREE.Box3(
      new THREE.Vector3(-300, -10, -300),
      new THREE.Vector3(300, 100, 300),
    );
    const scenery = buildSnowScenery(0, 0, 20, [obstacle]);
    const matrix = new THREE.Matrix4();
    for (const name of [
      'snow-forest',
      'snow-forest-caps',
      'snow-tree-trunks',
      'snow-ice-crystals',
      'snow-lantern-posts',
      'snow-lantern-glow',
    ]) {
      const mesh = scenery.group.getObjectByName(name) as THREE.InstancedMesh;
      for (let i = 0; i < mesh.count; i++) {
        mesh.getMatrixAt(i, matrix);
        expect(matrix.getMaxScaleOnAxis(), name).toBe(0);
      }
    }
    scenery.dispose();
  });
  it('reserves complete rinks outside real structure footprints', () => {
    const original = findSnowPonds(0, 0, 20, []);
    const p = original[0];
    const mountain = new THREE.Box3(
      new THREE.Vector3(p.x - 4, -1, p.y - 4),
      new THREE.Vector3(p.x + 4, 15, p.y + 4),
    );
    const ponds = findSnowPonds(0, 0, 20, [mountain]);
    expect(ponds).toHaveLength(3);
    for (const pond of ponds)
      expect(mountain.distanceToPoint(new THREE.Vector3(pond.x, 0, pond.y))).toBeGreaterThanOrEqual(
        SNOW_POND_CLEARANCE,
      );
    expect(ponds).toEqual(findSnowPonds(0, 0, 20, [mountain]));
    expect(
      findSnowPonds(0, 0, 20, [
        new THREE.Box3(new THREE.Vector3(-200, -10, -200), new THREE.Vector3(200, 100, 200)),
      ]),
    ).toEqual([]);
  });
  it.each([14, 90, 250])('keeps complete rinks separate at island radius %s', radius => {
    const ponds = findSnowPonds(120, -75, radius, []);
    expect(ponds).toHaveLength(3);
    for (let i = 0; i < ponds.length; i++) {
      expect(Math.hypot(ponds[i].x - 120, ponds[i].y + 75)).toBeGreaterThan(
        radius + SNOW_POND_CLEARANCE,
      );
      for (let j = i + 1; j < ponds.length; j++)
        expect(ponds[i].distanceTo(ponds[j])).toBeGreaterThanOrEqual(SNOW_POND_CLEARANCE * 2);
    }
  });

  it('does not draw uninitialized animals at the origin when every rink is blocked', () => {
    const blocked = new THREE.Box3(
      new THREE.Vector3(-300, -10, -300),
      new THREE.Vector3(300, 100, 300),
    );
    const scenery = buildSnowScenery(0, 0, 20, [blocked]);
    const wildlife = scenery.group.getObjectByName('snow-wildlife')!;
    wildlife.traverse(object => {
      if (object instanceof THREE.InstancedMesh) expect(object.count).toBe(0);
    });
    scenery.dispose();
  });

  it('releases partially allocated scenery when construction fails', () => {
    const geometry = vi.spyOn(THREE.BufferGeometry.prototype, 'dispose');
    const material = vi.spyOn(THREE.Material.prototype, 'dispose');
    vi.spyOn(SnowResources.prototype, 'batch').mockImplementation(() => {
      throw new Error('allocation failed');
    });
    expect(() => buildSnowScenery(0, 0, 20)).toThrow('allocation failed');
    expect(geometry.mock.calls.length).toBeGreaterThanOrEqual(3);
    expect(material.mock.calls.length).toBeGreaterThanOrEqual(3);
  });

  it('keeps flipper motion independent of body travel and stops updating after disposal', () => {
    const scenery = buildSnowScenery(0, 0, 20);
    const body = scenery.group.getObjectByName('penguins') as THREE.InstancedMesh;
    const wings = scenery.group.getObjectByName('penguin-flippers') as THREE.InstancedMesh;
    const relative = (): number[] => {
      const a = new THREE.Matrix4();
      const b = new THREE.Matrix4();
      body.getMatrixAt(0, a);
      wings.getMatrixAt(0, b);
      return a.invert().multiply(b).toArray();
    };
    const before = relative();
    for (let i = 0; i < 30; i++) scenery.update(0.1, false);
    expect(relative()).not.toEqual(before);
    const frozen = Array.from(wings.instanceMatrix.array);
    scenery.dispose();
    scenery.update(1, false);
    expect(Array.from(wings.instanceMatrix.array)).toEqual(frozen);
  });

  it('animates wildlife and aurora, pauses for reduced motion, and batches the scene', () => {
    const scenery = buildSnowScenery(0, 0, 20);
    const penguins = scenery.group.getObjectByName('penguins') as THREE.InstancedMesh;
    expect(penguins.count).toBe(9);
    expect(scenery.group.getObjectByName('polar-bear-heads')).toBeDefined();
    expect(scenery.group.getObjectByName('snow-aurora')).toBeDefined();
    const before = Array.from(penguins.instanceMatrix.array);
    scenery.update(0.1, false);
    const after = Array.from(penguins.instanceMatrix.array);
    expect(after).not.toEqual(before);
    scenery.update(0.1, true);
    expect(Array.from(penguins.instanceMatrix.array)).toEqual(after);
    let meshes = 0;
    scenery.group.traverse(o => {
      if (o instanceof THREE.Mesh) meshes++;
    });
    expect(meshes).toBeLessThan(30);
    scenery.dispose();
  });

  it('leaves rinks free of procedural trees and disposes resources once', () => {
    const scenery = buildSnowScenery(12, -7, 20);
    const trees = scenery.group.getObjectByName('snow-forest') as THREE.InstancedMesh;
    const ponds = findSnowPonds(12, -7, 20, []);
    const matrix = new THREE.Matrix4();
    const position = new THREE.Vector3();
    for (let i = 0; i < trees.count; i++) {
      trees.getMatrixAt(i, matrix);
      if (matrix.getMaxScaleOnAxis() === 0) continue;
      position.setFromMatrixPosition(matrix);
      for (const pond of ponds)
        expect(Math.hypot(position.x - pond.x, position.z - pond.y)).toBeGreaterThan(
          SNOW_POND_CLEARANCE,
        );
    }
    const geometry = vi.spyOn(trees.geometry, 'dispose');
    const material = vi.spyOn(trees.material as THREE.Material, 'dispose');
    scenery.dispose();
    scenery.dispose();
    expect(geometry).toHaveBeenCalledOnce();
    expect(material).toHaveBeenCalledOnce();
  });
  it('gives each visible pine a trunk attached below its foliage', () => {
    const scenery = buildSnowScenery(0, 0, 20);
    const trunks = scenery.group.getObjectByName('snow-tree-trunks') as THREE.InstancedMesh;
    expect(trunks).toBeDefined();
    expect(trunks.count).toBe(240);
    const trees = scenery.group.getObjectByName('snow-forest') as THREE.InstancedMesh;
    const trunkMatrix = new THREE.Matrix4();
    const foliageMatrix = new THREE.Matrix4();
    for (let i = 0; i < trunks.count; i++) {
      trunks.getMatrixAt(i, trunkMatrix);
      trees.getMatrixAt(i * 3, foliageMatrix);
      if (foliageMatrix.getMaxScaleOnAxis() === 0) {
        expect(trunkMatrix.getMaxScaleOnAxis()).toBe(0);
        continue;
      }
      const trunk = new THREE.Vector3().setFromMatrixPosition(trunkMatrix);
      const foliage = new THREE.Vector3().setFromMatrixPosition(foliageMatrix);
      expect(trunk.x).toBeCloseTo(foliage.x);
      expect(trunk.z).toBeCloseTo(foliage.z);
      expect(trunk.y).toBeLessThan(foliage.y);
      expect(trunkMatrix.getMaxScaleOnAxis()).toBeGreaterThan(0);
    }
    scenery.dispose();
  });
});
