import * as THREE from 'three';

/** Static scenery shares the cache's geometry/materials; only instance buffers belong to this batch. */
export function batchCityDecor(roots: readonly THREE.Group[]): THREE.Group {
  const group = new THREE.Group();
  group.name = 'city-decoration-batches';
  const batches = new Map<string, { mesh: THREE.Mesh; matrices: THREE.Matrix4[] }>();
  for (const root of roots) {
    root.updateMatrixWorld(true);
    root.traverse(object => {
      if (!(object instanceof THREE.Mesh) || object instanceof THREE.SkinnedMesh) return;
      const mesh = object as THREE.Mesh;
      const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
      const key = `${mesh.geometry.uuid}:${materials.map(m => m.uuid).join(':')}`;
      const batch = batches.get(key) ?? { mesh, matrices: [] as THREE.Matrix4[] };
      batch.matrices.push(object.matrixWorld.clone());
      batches.set(key, batch);
    });
    root.removeFromParent();
  }
  for (const { mesh, matrices } of batches.values()) {
    const instances = new THREE.InstancedMesh(mesh.geometry, mesh.material, matrices.length);
    matrices.forEach((matrix, i) => instances.setMatrixAt(i, matrix));
    instances.castShadow = mesh.castShadow;
    instances.receiveShadow = mesh.receiveShadow;
    group.add(instances);
  }
  return group;
}
