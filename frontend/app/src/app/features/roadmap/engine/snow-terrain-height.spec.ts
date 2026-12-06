import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { maximumSnowTerrainHeight } from './snow-terrain-height';

describe('snow rink terrain envelope', () => {
  it.each([true, false])(
    'clips a coarse slope without using distant high vertices (indexed: %s)',
    indexed => {
      const plane = new THREE.PlaneGeometry(20, 20, 1, 1);
      plane.rotateX(-Math.PI / 2);
      const points = plane.getAttribute('position');
      for (let i = 0; i < points.count; i++)
        points.setY(i, points.getX(i) * 0.2 + points.getZ(i) * 0.1);
      const geometry = indexed ? plane : plane.toNonIndexed();
      const before = Array.from(geometry.getAttribute('position').array);
      const footprint = new THREE.Box2(new THREE.Vector2(-6, -5), new THREE.Vector2(6, 5));
      expect(maximumSnowTerrainHeight(geometry, footprint)).toBeCloseTo(1.7);
      expect(Array.from(geometry.getAttribute('position').array)).toEqual(before);
      if (geometry !== plane) geometry.dispose();
      plane.dispose();
    },
  );

  it('includes peaks inside the rink instead of only sampling its perimeter', () => {
    const plane = new THREE.PlaneGeometry(20, 20, 2, 2);
    plane.rotateX(-Math.PI / 2);
    const points = plane.getAttribute('position');
    for (let i = 0; i < points.count; i++)
      points.setY(i, Math.hypot(points.getX(i), points.getZ(i)) < 0.01 ? 2 : 0);
    expect(
      maximumSnowTerrainHeight(
        plane,
        new THREE.Box2(new THREE.Vector2(-6, -5), new THREE.Vector2(6, 5)),
      ),
    ).toBe(2);
    expect(() =>
      maximumSnowTerrainHeight(
        plane,
        new THREE.Box2(new THREE.Vector2(30, 30), new THREE.Vector2(40, 40)),
      ),
    ).toThrow('Snow rink lies outside terrain');
    plane.dispose();
  });
});
