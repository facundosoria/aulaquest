import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';

import { buildCyberpunkTraffic, type CyberpunkTrafficBounds } from './cyberpunk-traffic';

const bounds: CyberpunkTrafficBounds = {
  centerX: 7,
  centerZ: -12,
  playableRadius: 30,
  skylineInnerRadius: 40,
  altitude: 11,
  seed: 1234,
};

function bodyPositions(group: THREE.Group): number[][] {
  const body = group.children[0] as THREE.InstancedMesh;
  const matrix = new THREE.Matrix4();
  const position = new THREE.Vector3();
  return Array.from({ length: body.count }, (_, index) => {
    body.getMatrixAt(index, matrix);
    position.setFromMatrixPosition(matrix);
    return position.toArray();
  });
}

describe('procedural cyberpunk hover traffic', () => {
  it('places four deterministic cars outside the island and inside the skyline', () => {
    const first = buildCyberpunkTraffic(bounds);
    const same = buildCyberpunkTraffic(bounds);
    const different = buildCyberpunkTraffic({ ...bounds, seed: 22 });

    expect(bodyPositions(first.group)).toEqual(bodyPositions(same.group));
    expect(bodyPositions(first.group)).not.toEqual(bodyPositions(different.group));
    for (const [x, y, z] of bodyPositions(first.group)) {
      const radius = Math.hypot(x - bounds.centerX, z - bounds.centerZ);
      expect(radius).toBeGreaterThan(bounds.playableRadius + 2);
      expect(radius).toBeLessThan(bounds.skylineInnerRadius - 2);
      expect(y).toBeGreaterThanOrEqual(bounds.altitude);
    }
    first.dispose();
    same.dispose();
    different.dispose();
  });

  it('uses four instanced draw calls without lights or shadows', () => {
    const traffic = buildCyberpunkTraffic(bounds);
    const meshes = traffic.group.children as THREE.InstancedMesh[];
    expect(meshes).toHaveLength(4);
    expect(meshes.every(mesh => mesh.isInstancedMesh)).toBe(true);
    expect(meshes.map(mesh => mesh.count)).toEqual([4, 4, 8, 4]);
    expect(meshes.every(mesh => !mesh.castShadow && !mesh.receiveShadow)).toBe(true);
    expect(traffic.group.getObjectByProperty('isLight', true)).toBeUndefined();
    traffic.dispose();
  });

  it('advances from incremental clamped time and preserves phase while paused', () => {
    const traffic = buildCyberpunkTraffic(bounds);
    const expected = buildCyberpunkTraffic(bounds);
    const initial = bodyPositions(traffic.group);
    traffic.advance(0);
    traffic.advance(-1);
    traffic.advance(Number.NaN);
    expect(bodyPositions(traffic.group)).toEqual(initial);

    traffic.advance(10);
    expected.advance(0.05);
    expect(bodyPositions(traffic.group)).toEqual(bodyPositions(expected.group));
    traffic.advance(0.02);
    expect(bodyPositions(traffic.group)).not.toEqual(bodyPositions(expected.group));
    traffic.dispose();
    expected.dispose();
  });

  it('updates existing instance buffers instead of replacing meshes or matrices', () => {
    const traffic = buildCyberpunkTraffic(bounds);
    const meshes = [...traffic.group.children] as THREE.InstancedMesh[];
    const arrays = meshes.map(mesh => mesh.instanceMatrix.array);
    traffic.advance(0.016);
    traffic.advance(0.016);
    expect(traffic.group.children).toEqual(meshes);
    expect(meshes.map(mesh => mesh.instanceMatrix.array)).toEqual(arrays);
    for (let index = 0; index < meshes.length; index++) {
      expect(meshes[index].instanceMatrix.array).toBe(arrays[index]);
    }
    traffic.dispose();
  });

  it('disposes each owned resource once, even after repeated dispose or advance', () => {
    const traffic = buildCyberpunkTraffic(bounds);
    const parent = new THREE.Group();
    parent.add(traffic.group);
    const meshes = traffic.group.children as THREE.InstancedMesh[];
    const geometryDisposals = meshes.map(mesh => vi.spyOn(mesh.geometry, 'dispose'));
    const materialDisposals = meshes.map(mesh =>
      vi.spyOn(mesh.material as THREE.Material, 'dispose'),
    );
    const meshDisposals = meshes.map(mesh => vi.spyOn(mesh, 'dispose'));

    traffic.dispose();
    traffic.dispose();
    traffic.advance(0.016);
    expect(traffic.group.parent).toBeNull();
    expect(traffic.group.children).toHaveLength(0);
    for (const dispose of [...geometryDisposals, ...materialDisposals, ...meshDisposals]) {
      expect(dispose).toHaveBeenCalledOnce();
    }
    vi.restoreAllMocks();
  });

  it('rejects unusable traffic corridors', () => {
    expect(() => buildCyberpunkTraffic({ ...bounds, skylineInnerRadius: 35 })).toThrow(RangeError);
    expect(() => buildCyberpunkTraffic({ ...bounds, altitude: Number.NaN })).toThrow(RangeError);
  });
});
