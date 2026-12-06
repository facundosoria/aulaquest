import * as THREE from 'three';

/** Conservative shared eligibility: keep animated, mirrored or hierarchical meshes intact. */
export function canBatchStaticMesh(
  object: THREE.Object3D,
  inverse: THREE.Matrix4,
): object is THREE.Mesh<THREE.BufferGeometry, THREE.Material> {
  const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
  if (
    !mesh.isMesh ||
    object instanceof THREE.SkinnedMesh ||
    object instanceof THREE.InstancedMesh ||
    Array.isArray(mesh.material) ||
    mesh.children.length ||
    Object.keys(mesh.geometry.morphAttributes).length ||
    inverse.clone().multiply(mesh.matrixWorld).determinant() < 0
  )
    return false;
  for (let ancestor: THREE.Object3D | null = mesh; ancestor; ancestor = ancestor.parent) {
    if (!ancestor.visible) return false;
  }
  return geometryBatchSignature(mesh.geometry) !== null;
}

/** Differing attributes/indexing are valid but need separate batches. */
export function geometryBatchSignature(geometry: THREE.BufferGeometry): string | null {
  if (
    !geometry.getAttribute('position') ||
    geometry.drawRange.start !== 0 ||
    geometry.drawRange.count !== Infinity
  )
    return null;
  const attributes = [];
  for (const name of Object.keys(geometry.attributes).sort()) {
    const attribute = geometry.getAttribute(name);
    if (attribute instanceof THREE.InterleavedBufferAttribute) return null;
    attributes.push([
      name,
      attribute.itemSize,
      attribute.normalized,
      attribute.array.constructor.name,
      attribute.constructor.name,
      attribute.gpuType,
    ]);
  }
  return JSON.stringify([!!geometry.index, attributes]);
}
