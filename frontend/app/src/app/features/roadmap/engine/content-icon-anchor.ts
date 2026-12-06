import * as THREE from 'three';

/** The part of a building's height, counted from its top, that decides where the icon is centred. */
const TOP_BAND = 0.25;
/** Most vertices read per mesh: enough to find the middle of a roof, cheap for a big model. */
const MAX_VERTICES_PER_MESH = 2000;

/**
 * Where the icon of a content node floats: over the highest part of its building, not over the
 * model's origin. A model may carry things at its side (the targets of a tower, a fence) that pull
 * its origin and its bounding box away from the roof, so the icon would hang beside the building.
 *
 * The horizontal position is the mean of the vertices in the top quarter of the model's height, so
 * a lone chimney does not pull it off the roof, and the height is the top of the model.
 * @param object the building, already placed in the world
 * @returns the point over its roof: x and z of the middle of the top, y of the highest point
 */
export function iconAnchorOf(object: THREE.Object3D): THREE.Vector3 {
  object.updateWorldMatrix(true, true);
  const box = new THREE.Box3().setFromObject(object);
  const threshold = box.max.y - (box.max.y - box.min.y) * TOP_BAND;

  const point = new THREE.Vector3();
  const sum = new THREE.Vector3();
  let count = 0;
  object.traverse(child => {
    if (!(child instanceof THREE.Mesh)) return;
    const mesh = child as THREE.Mesh<THREE.BufferGeometry>;
    const position = mesh.geometry.getAttribute('position');
    const step = Math.max(1, Math.floor(position.count / MAX_VERTICES_PER_MESH));
    for (let index = 0; index < position.count; index += step) {
      point.fromBufferAttribute(position, index).applyMatrix4(mesh.matrixWorld);
      if (point.y < threshold) continue;
      sum.add(point);
      count += 1;
    }
  });

  if (count === 0) {
    const centre = box.getCenter(new THREE.Vector3());
    return new THREE.Vector3(centre.x, box.max.y, centre.z);
  }
  return new THREE.Vector3(sum.x / count, box.max.y, sum.z / count);
}
