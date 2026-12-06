import * as THREE from 'three';

/** Clip a terrain triangle to one side of an axis-aligned footprint. */
function clip(
  polygon: readonly THREE.Vector3[],
  axis: 'x' | 'z',
  edge: number,
  keepAbove: boolean,
): THREE.Vector3[] {
  if (!polygon.length) return [];
  const result: THREE.Vector3[] = [];
  let previous = polygon[polygon.length - 1];
  let previousInside = keepAbove ? previous[axis] >= edge : previous[axis] <= edge;
  for (const current of polygon) {
    const inside = keepAbove ? current[axis] >= edge : current[axis] <= edge;
    if (inside !== previousInside) {
      const t = (edge - previous[axis]) / (current[axis] - previous[axis]);
      result.push(previous.clone().lerp(current, t));
    }
    if (inside) result.push(current);
    previous = current;
    previousInside = inside;
  }
  return result;
}

/** A triangle is planar, so its clipped vertices bound the height everywhere in the footprint.
 * Clipping avoids lifting a rink to unrelated high corners of a coarse terrain cell.
 * Coordinates belong to the terrain geometry, before its world translation.
 */
export function maximumSnowTerrainHeight(
  geometry: THREE.BufferGeometry,
  footprint: THREE.Box2,
): number {
  const positions = geometry.getAttribute('position');
  const indices = geometry.index;
  const count = indices?.count ?? positions.count;
  const a = new THREE.Vector3();
  const b = new THREE.Vector3();
  const c = new THREE.Vector3();
  let highest = -Infinity;
  for (let i = 0; i < count; i += 3) {
    a.fromBufferAttribute(positions, indices?.getX(i) ?? i);
    b.fromBufferAttribute(positions, indices?.getX(i + 1) ?? i + 1);
    c.fromBufferAttribute(positions, indices?.getX(i + 2) ?? i + 2);
    if (
      Math.max(a.x, b.x, c.x) < footprint.min.x ||
      Math.min(a.x, b.x, c.x) > footprint.max.x ||
      Math.max(a.z, b.z, c.z) < footprint.min.y ||
      Math.min(a.z, b.z, c.z) > footprint.max.y
    )
      continue;
    let polygon = [a.clone(), b.clone(), c.clone()];
    polygon = clip(polygon, 'x', footprint.min.x, true);
    polygon = clip(polygon, 'x', footprint.max.x, false);
    polygon = clip(polygon, 'z', footprint.min.y, true);
    polygon = clip(polygon, 'z', footprint.max.y, false);
    for (const point of polygon) highest = Math.max(highest, point.y);
  }
  if (!Number.isFinite(highest)) throw new Error('Snow rink lies outside terrain');
  return highest;
}
