import * as THREE from 'three';

/** A shared final-landmark size after biome fitting: 7 high, at most 6 across.
 * The width cap wins for broad buildings; uniform scaling retains their silhouette.
 * Called before attaching the model to the scene and adding terrain elevation.
 */
export function fitFinalCastle(group: THREE.Group, surfaceHeight: number): void {
  const yaw = group.rotation.y;
  try {
    // Measure in the building's axes so turning a castle cannot shrink it.
    group.rotation.y = 0;
    group.updateWorldMatrix(true, true);
    const box = new THREE.Box3().setFromObject(group);
    const size = box.getSize(new THREE.Vector3());
    const width = Math.max(size.x, size.z);
    if (box.isEmpty() || !Number.isFinite(width + size.y) || width <= 0 || size.y <= 0) return;
    let fitted = group.children.find(child => child.name === 'final-castle-fit');
    if (!fitted) {
      // Own only this instance's transforms; the asset cache still owns shared GLTF buffers
      // and materials, which must remain unchanged for other placed clones.
      fitted = new THREE.Group();
      fitted.name = 'final-castle-fit';
      fitted.add(...group.children.slice());
      group.add(fitted);
    }
    const scale = Math.min(7 / size.y, 6 / width);
    if (Math.abs(scale - 1) > 1e-8) fitted.scale.multiplyScalar(scale);
    group.updateWorldMatrix(true, true);
    box.setFromObject(group);
    const spot = group.getWorldPosition(new THREE.Vector3());
    const center = box.getCenter(new THREE.Vector3());
    const correction = new THREE.Vector3(
      spot.x - center.x,
      surfaceHeight + 0.02 - box.min.y,
      spot.z - center.z,
    );
    correction.applyMatrix3(new THREE.Matrix3().setFromMatrix4(group.matrixWorld).invert());
    if (correction.lengthSq() > 1e-20) fitted.position.add(correction);
  } finally {
    group.rotation.y = yaw;
    group.updateWorldMatrix(true, true);
  }
}
