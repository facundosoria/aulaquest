import * as THREE from 'three';
import { PIRATE_KIT } from '../domain/world-gen/pirate-kit';

const FOOTPRINTS = new Map<string, number>([
  [PIRATE_KIT.annex, 1.92],
  [PIRATE_KIT.tower, 2.28],
  [PIRATE_KIT.castle, 5.76],
]);

export const isPirateBuilding = (model: string): boolean => FOOTPRINTS.has(model);

/** Fit land structures to the reserved hex lots without changing the caller's transform. */
export function fitPirateBuilding(group: THREE.Group, model: string, surfaceHeight?: number): void {
  const footprint = FOOTPRINTS.get(model);
  if (!footprint) return;
  let fitted = group.children.find(child => child.name === 'pirate-building-fit');
  if (!fitted) {
    fitted = new THREE.Group();
    fitted.name = 'pirate-building-fit';
    fitted.add(...group.children.slice());
    const size = new THREE.Box3().setFromObject(fitted).getSize(new THREE.Vector3());
    const width = Math.max(size.x, size.z);
    if (width > 0 && Number.isFinite(width)) fitted.scale.setScalar(footprint / width);
    // Exported entrances face -Z; faceDoor and the approach paths expect +Z.
    fitted.rotation.y = Math.PI;
    group.add(fitted);
  }
  group.updateWorldMatrix(true, true);
  const box = new THREE.Box3().setFromObject(group);
  if (box.isEmpty()) return;
  const spot = group.getWorldPosition(new THREE.Vector3());
  const center = box.getCenter(new THREE.Vector3());
  const correction = new THREE.Vector3(
    spot.x - center.x,
    (surfaceHeight ?? spot.y) + 0.02 - box.min.y,
    spot.z - center.z,
  );
  correction.applyMatrix3(new THREE.Matrix3().setFromMatrix4(group.matrixWorld).invert());
  if (correction.lengthSq() > 1e-20) fitted.position.add(correction);
}
