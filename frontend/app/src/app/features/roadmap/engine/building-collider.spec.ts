import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { buildingCollider, isBuildingModel } from './building-collider';
import { insideAny, pushOutside } from '../domain/world-gen/stand-spot';

describe('building footprints', () => {
  it('measures the fitted model while preserving its transform and open corners', () => {
    const root = new THREE.Group();
    root.add(new THREE.Mesh(new THREE.BoxGeometry(4, 3, 1)));
    root.position.set(10, 2, 12);
    root.rotation.y = Math.PI / 2;
    root.scale.setScalar(0.5);
    const collider = buildingCollider(root, 0.84);
    expect(root.rotation.y).toBe(Math.PI / 2);
    expect(collider.bounds?.maxX).toBeCloseTo(1);
    expect(insideAny({ x: 10, z: 12.8 }, [collider], 0.2)).toBe(true);
    expect(insideAny({ x: 10.6, z: 12 }, [collider], 0.2)).toBe(false);
    const point = { x: 10, z: 12.8 };
    pushOutside(point, collider, 0.2);
    expect(insideAny(point, [collider], 0.199)).toBe(false);
  });

  it('falls back safely for an empty model', () => {
    const group = new THREE.Group();
    group.position.set(5, 0, 7);
    expect(buildingCollider(group, 0.84)).toEqual({ x: 5, z: 7, r: 0.84 });
  });

  it('blocks decorative houses and structures while leaving torii and arches open', () => {
    for (const model of [
      'House_4x5.gltf',
      'building_tower_A.glb',
      'pagoda.glb',
      'container-red.glb',
    ])
      expect(isBuildingModel(model)).toBe(true);
    for (const model of ['torii_gate.glb', 'stone_arch.gltf', 'panda.glb', 'tree_snow.glb'])
      expect(isBuildingModel(model)).toBe(false);
  });
});
