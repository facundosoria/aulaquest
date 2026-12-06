import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { batchCityDecor } from './city-decor';

describe('city decoration batches', () => {
  it('shares meshes while preserving world transforms and cached asset ownership', () => {
    const geometry = new THREE.BoxGeometry(),
      material = new THREE.MeshStandardMaterial();
    const roots = [1, 3, 5].map(x => {
      const root = new THREE.Group(),
        mesh = new THREE.Mesh(geometry, material);
      root.position.set(x, 2, 4);
      mesh.position.y = 0.5;
      root.add(mesh);
      return root;
    });
    const result = batchCityDecor(roots);
    expect(result.children).toHaveLength(1);
    const instances = result.children[0] as THREE.InstancedMesh;
    expect(instances.count).toBe(3);
    expect(instances.geometry).toBe(geometry);
    const matrix = new THREE.Matrix4();
    instances.getMatrixAt(1, matrix);
    expect(new THREE.Vector3().setFromMatrixPosition(matrix).toArray()).toEqual([3, 2.5, 4]);
  });
});
