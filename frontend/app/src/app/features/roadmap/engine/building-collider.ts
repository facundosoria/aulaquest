import * as THREE from 'three';
import type { Collider } from './character-controller';

/** Decorative buildings are solid; gates, arches and characters keep their open passage. */
export function isBuildingModel(model: string): boolean {
  return (
    /house|building|pagoda|castle|chapel|mausoleum|crypt|container|hangar|bunker|hut|warehouse|windmill|watermill/i.test(
      model,
    ) && !/gate|arch|ruin|bridge|character/i.test(model)
  );
}

/** Measures the fitted asset in its own horizontal axes so rotated corners stay walkable. */
export function buildingCollider(root: THREE.Object3D, fallback: number): Collider {
  const yaw = root.rotation.y;
  let box: THREE.Box3;
  try {
    root.rotation.y = 0;
    root.updateMatrixWorld(true);
    box = new THREE.Box3().setFromObject(root);
  } finally {
    root.rotation.y = yaw;
    root.updateMatrixWorld(true);
  }
  const origin = root.getWorldPosition(new THREE.Vector3());
  if (box.isEmpty() || !Number.isFinite(box.min.x + box.max.z))
    return { x: origin.x, z: origin.z, r: fallback };
  const bounds = {
    minX: box.min.x - origin.x,
    maxX: box.max.x - origin.x,
    minZ: box.min.z - origin.z,
    maxZ: box.max.z - origin.z,
    yaw,
  };
  return {
    x: origin.x,
    z: origin.z,
    r: Math.max(
      Math.abs(bounds.minX),
      Math.abs(bounds.maxX),
      Math.abs(bounds.minZ),
      Math.abs(bounds.maxZ),
    ),
    bounds,
  };
}
