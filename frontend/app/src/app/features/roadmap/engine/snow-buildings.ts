import * as THREE from 'three';
import { SNOW_KIT } from '../domain/world-gen/snow-kit';

const FOOTPRINTS = new Map<string, number>([
  [SNOW_KIT.annex, 1.92],
  [SNOW_KIT.tower, 2.28],
  [SNOW_KIT.castle, 3.84],
]);

export const isSnowBuilding = (model: string): boolean => FOOTPRINTS.has(model);

/** Detach scenery from a clone before batching erases semantic names. The source GLTF
 * remains owned by AssetCacheService, including the resources of removed meshes.
 */
export function stripSnowBuildingScenery(group: THREE.Group, model: string): void {
  if (!isSnowBuilding(model)) return;
  const scenery: THREE.Object3D[] = [];
  const detachedProps =
    /^(Isla|Puente|Grua|Caja|Barril|Valla|Totem|Antorcha|Chemin|Pierre|Estandarte)_/i;
  const architecture =
    /^(Santuario|Capilla|Altar|Balcon|Bastion|Torre|Muralla|Faro|Aguja|Portal|Pilar|Entrada)_/i;
  group.traverse(object => {
    if (!detachedProps.test(object.name) && !object.name.startsWith('Escalera_larguero')) return;
    // Exterior ground props in the shipped exports are flat siblings. Attached ornaments belong
    // to their architectural parent; a matching name alone must never detach them.
    for (let parent = object.parent; parent && parent !== group; parent = parent.parent)
      if (architecture.test(parent.name)) return;
    scenery.push(object);
  });
  scenery.forEach(object => object.removeFromParent());
}

/** Architectural ground datum, retained after the source island is detached. */
const ISLAND_SURFACE_Y = 0.075;
const SURFACE_SINK = 0.02;

/** Seat the architectural ground below the hex face, preserving the building's map transform. */
export function fitSnowBuilding(group: THREE.Group, model: string, surfaceHeight?: number): void {
  const footprint = FOOTPRINTS.get(model);
  if (!footprint) return;
  let fitted = group.children.find(child => child.name === 'snow-building-fit');
  if (!fitted) {
    fitted = new THREE.Group();
    fitted.name = 'snow-building-fit';
    fitted.add(...group.children.slice());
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
  // Scenery stripping removes the island, so retain its measured ground datum after batching.
  const islandSurface = fitted.localToWorld(new THREE.Vector3(0, ISLAND_SURFACE_Y, 0));
  const correction = new THREE.Vector3(
    spot.x - center.x,
    (surfaceHeight ?? spot.y) - SURFACE_SINK - islandSurface.y,
    spot.z - center.z,
  );
  correction.applyMatrix3(new THREE.Matrix3().setFromMatrix4(group.matrixWorld).invert());
  if (correction.lengthSq() > 1e-20) fitted.position.add(correction);
}
