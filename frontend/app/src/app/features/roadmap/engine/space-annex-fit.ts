import * as THREE from 'three';

/**
 * Seats a Space kit building on the spot of its node. The kit is several times the size of the
 * hexagon pack and some models (the round rover) have their origin far from their middle, so the
 * model is scaled and then moved until its footprint is centred on the spot, resting on the ground.
 * `group` must already stand at the spot (and be rotated) when this runs.
 */
export function fitSpaceAnnex(group: THREE.Group, scale: number): void {
  const spot = group.position.clone();
  group.scale.multiplyScalar(scale);
  group.updateMatrixWorld(true);
  const box = new THREE.Box3().setFromObject(group);
  const center = box.getCenter(new THREE.Vector3());
  group.position.x += spot.x - center.x;
  group.position.z += spot.z - center.z;
  group.position.y += spot.y - box.min.y;
  group.updateMatrixWorld(true);
}
