import * as THREE from 'three';
import { LAVA_KIT } from '../domain/world-gen/lava-kit';

const FOOTPRINTS = new Map<string, number>([
  [LAVA_KIT.annex, 1.92],
  [LAVA_KIT.tower, 2.28],
  [LAVA_KIT.castle, 4.48],
]);

const DETACHED_SCENERY_NAME = /^(Isla|Puente|Plinto|Anclaje)_/;
const ARCHITECTURAL_ANCESTOR_NAME = /^(Edificio|Casa|Torre|Santuario|Muralla|Portal)_/;

export const isLavaBuilding = (model: string): boolean => FOOTPRINTS.has(model);

function hasArchitecturalAncestor(object: THREE.Object3D, root: THREE.Object3D): boolean {
  for (let parent = object.parent; parent && parent !== root; parent = parent.parent) {
    if (ARCHITECTURAL_ANCESTOR_NAME.test(parent.name)) {
      return true;
    }
  }
  return false;
}

/** Remove the source diorama's detached supports before batching erases mesh names.
 * Shared GLTF resources remain owned by the asset cache, as with the snow buildings.
 */
export function stripLavaBuildingScenery(group: THREE.Group, model: string): void {
  if (!isLavaBuilding(model)) return;
  const scenery: THREE.Object3D[] = [];
  group.traverse(object => {
    if (!DETACHED_SCENERY_NAME.test(object.name) || hasArchitecturalAncestor(object, group)) {
      return;
    }
    scenery.push(object);
  });
  scenery.forEach(object => object.removeFromParent());
}

/** Seat the GLB's architectural ground datum just inside the hex face, without moving its map transform. */
export function fitLavaBuilding(group: THREE.Group, model: string, surfaceHeight?: number): void {
  const footprint = FOOTPRINTS.get(model);
  if (!footprint) return;
  let fitted = group.children.find(child => child.name === 'lava-building-fit');
  if (!fitted) {
    fitted = new THREE.Group();
    fitted.name = 'lava-building-fit';
    fitted.add(...group.children.slice());
    // Measure before attaching to the caller: world rotation/scale must not affect normalization.
    const size = new THREE.Box3().setFromObject(fitted).getSize(new THREE.Vector3());
    const width = Math.max(size.x, size.z);
    if (width > 0 && Number.isFinite(width)) fitted.scale.setScalar(footprint / width);
    fitted.rotation.y = Math.PI;
    group.add(fitted);
  }
  group.updateWorldMatrix(true, true);
  const box = new THREE.Box3().setFromObject(group);
  if (box.isEmpty()) return;
  const spot = group.getWorldPosition(new THREE.Vector3());
  const center = box.getCenter(new THREE.Vector3());
  // All three source models place their architecture on Y=0. The island and bridge
  // extend below that datum, so their bounding-box bottom must never set the building height.
  const ground = fitted.getWorldPosition(new THREE.Vector3());
  const correction = new THREE.Vector3(
    spot.x - center.x,
    (surfaceHeight ?? spot.y) - 0.02 - ground.y,
    spot.z - center.z,
  );
  correction.applyMatrix3(new THREE.Matrix3().setFromMatrix4(group.matrixWorld).invert());
  if (correction.lengthSq() > 1e-20) fitted.position.add(correction);
}
