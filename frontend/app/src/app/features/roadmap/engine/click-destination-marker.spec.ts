import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { ClickDestinationMarker } from './click-destination-marker';

describe('volumetric movement click marker', () => {
  it('leaves room between the arrows and fades the circle with the same duration', () => {
    const marker = new ClickDestinationMarker(new THREE.Scene(), () => 0);
    marker.show(0, 0, 0);
    const position = marker.mesh.geometry.getAttribute('position');
    const count = marker.mesh.geometry.groups[0].count / 4;
    const innerRadius = (): number =>
      Math.min(...Array.from({ length: count }, (_, i) => position.getZ(i)));
    expect(innerRadius()).toBeGreaterThan(0.35);
    marker.update(0.35, true);
    expect(marker.mesh.visible).toBe(true);
    const destination = marker.mesh.getObjectByName('world-click-destination') as THREE.Mesh<
      THREE.BufferGeometry,
      THREE.MeshBasicMaterial[]
    >;
    expect(destination).toBeDefined();
    expect(destination.visible).toBe(true);
    marker.update(0.6, true);
    expect(destination.material[1].opacity).toBeCloseTo(marker.mesh.material[0].opacity);
    marker.update(0.7, true);
    expect(marker.mesh.visible).toBe(false);
    expect(destination.visible).toBe(false);
    marker.dispose();
  });

  it('finishes the fast outside-in bend and removes both indicators together', () => {
    const marker = new ClickDestinationMarker(new THREE.Scene(), () => 0);
    marker.show(0, 0, 0);
    marker.update(0.35, true);
    const position = marker.mesh.geometry.getAttribute('position');
    const count = marker.mesh.geometry.groups[0].count / 4;
    const tip = Math.min(...Array.from({ length: count }, (_, i) => position.getZ(i)));
    expect(tip).toBeLessThan(0.12);
    marker.update(0.71, true);
    expect(marker.mesh.visible).toBe(false);
    const finalPose = position.array.slice();
    marker.update(1.2, true);
    expect(position.array).toEqual(finalPose);
    marker.dispose();
  });

  it('has a continuous curved face and bends further as it is pulled into the click', () => {
    const marker = new ClickDestinationMarker(new THREE.Scene(), () => 0);
    marker.show(0, 0, 0);
    const geometry = marker.mesh.geometry;
    const normal = geometry.getAttribute('normal');
    const count = geometry.groups[0].count / 4;
    const slopes = new Set(Array.from({ length: count }, (_, i) => normal.getY(i).toFixed(2)));
    expect(slopes.size).toBeGreaterThan(6);
    const before = normal.array.slice();
    marker.update(0.3, true);
    expect(Array.from(normal.array).some((n, i) => Math.abs(n - before[i]) > 0.03)).toBe(true);
    marker.dispose();
  });

  it('uses thin tilted arrows whose raised tails point down into the clicked ground', () => {
    const marker = new ClickDestinationMarker(new THREE.Scene(), () => 0);
    marker.show(0, 0, 0);
    const position = marker.mesh.geometry.getAttribute('position');
    const count = marker.mesh.geometry.groups[0].count / 4;
    const zs = Array.from({ length: count }, (_, i) => position.getZ(i));
    const front: number[] = [],
      back: number[] = [];
    const columns = new Map<string, number[]>();
    for (let i = 0; i < count; i++) {
      const x = position.getX(i),
        y = position.getY(i),
        z = position.getZ(i);
      if (z < Math.min(...zs) + 0.08) front.push(y);
      if (z > Math.max(...zs) - 0.08) back.push(y);
      const key = `${x.toFixed(4)},${z.toFixed(4)}`;
      const heights = columns.get(key) ?? [];
      heights.push(y);
      columns.set(key, heights);
    }
    const mean = (values: number[]): number => values.reduce((a, b) => a + b, 0) / values.length;
    expect(mean(back) - mean(front)).toBeGreaterThan(0.2);
    const thickness = Math.max(
      ...[...columns.values()].map(ys => Math.max(...ys) - Math.min(...ys)),
    );
    expect(thickness).toBeLessThan(0.05);
    expect(thickness).toBeGreaterThan(0.01);
    marker.dispose();
  });

  it('has raised faces and red shading while its arrows move inward without shrinking', () => {
    const marker = new ClickDestinationMarker(new THREE.Scene(), () => 0);
    marker.show(3, 5, 0);
    const geometry = marker.mesh.geometry;
    const position = geometry.getAttribute('position');
    const heights = Array.from({ length: position.count }, (_, i) => position.getY(i));
    expect(Math.max(...heights) - Math.min(...heights)).toBeGreaterThan(0.1);
    expect(geometry.getAttribute('normal')).toBeDefined();
    const material = marker.mesh.material[0];
    expect(material).toBeInstanceOf(THREE.MeshStandardMaterial);
    expect(material.color.r).toBeGreaterThan(material.color.g * 3);
    expect(material.color.r).toBeGreaterThan(material.color.b * 3);

    const count = geometry.groups[0].count / 4;
    const extent = (): { width: number; distance: number } => {
      const xs = Array.from({ length: count }, (_, i) => position.getX(i));
      const zs = Array.from({ length: count }, (_, i) => position.getZ(i));
      return {
        width: Math.max(...xs) - Math.min(...xs),
        distance: zs.reduce((a, b) => a + b, 0) / count,
      };
    };
    const before = extent();
    marker.update(0.35, true);
    const after = extent();
    expect(after.distance).toBeLessThan(before.distance - 0.1);
    expect(after.width).toBeCloseTo(before.width);
    marker.dispose();
  });

  it('rests above sloped ground and remains fixed with reduced motion before expiring', () => {
    const ground = (x: number, z: number): number => 2 + x * 0.2 + z * 0.1;
    const scene = new THREE.Scene();
    const marker = new ClickDestinationMarker(scene, ground);
    marker.show(3, 5, 10);
    const position = marker.mesh.geometry.getAttribute('position');
    for (let i = 0; i < position.count; i++)
      expect(position.getY(i)).toBeGreaterThan(ground(3 + position.getX(i), 5 + position.getZ(i)));
    const initial = position.array.slice();
    marker.update(10.3, false);
    expect(position.array).toEqual(initial);
    marker.update(11.6, false);
    expect(marker.mesh.visible).toBe(false);
    marker.show(4, 6, 12);
    expect(scene.children).toEqual([marker.mesh]);
    const dispose = marker.mesh.geometry.dispose.bind(marker.mesh.geometry);
    let disposals = 0;
    marker.mesh.geometry.dispose = (): void => {
      disposals++;
      dispose();
    };
    marker.dispose();
    marker.dispose();
    expect(disposals).toBe(1);
    expect(scene.children).toHaveLength(0);
  });
});
