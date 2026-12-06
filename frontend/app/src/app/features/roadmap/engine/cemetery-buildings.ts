import * as THREE from 'three';
import { CEMETERY_KIT } from '../domain/world-gen/cemetery-kit';

export const isCemeteryBuilding = (model: string): boolean => model === CEMETERY_KIT.castle;

/** Normalize the necropolis independently of the smaller Kenney crypts and gravestones. */
export function fitCemeteryBuilding(
  group: THREE.Group,
  model: string,
  surfaceHeight?: number,
): void {
  if (!isCemeteryBuilding(model)) return;
  let fitted = group.children.find(child => child.name === 'cemetery-building-fit');
  if (!fitted) {
    fitted = new THREE.Group();
    fitted.name = 'cemetery-building-fit';
    fitted.add(...group.children.slice());
    const size = new THREE.Box3().setFromObject(fitted).getSize(new THREE.Vector3());
    const width = Math.max(size.x, size.z);
    if (width > 0 && Number.isFinite(width)) fitted.scale.setScalar(4.48 / width);
    // The exported portal faces -Z, while map entrances use +Z as their forward direction.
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
