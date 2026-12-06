import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { fitFinalCastle } from './final-castle-fit';
import { buildingCollider } from './building-collider';

describe('shared final castle proportions', () => {
  it.each([0, Math.PI / 3, Math.PI / 2])(
    'fits a tall landmark to seven units without depending on its heading %f',
    yaw => {
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(4, 12, 5));
      mesh.position.set(2, 8, -3);
      const group = new THREE.Group().add(mesh);
      group.position.set(12, 2, -6);
      group.rotation.y = yaw;
      group.scale.setScalar(1.7);
      const position = group.position.clone();
      const rotation = group.rotation.clone();
      fitFinalCastle(group, 2.5);
      const bounds = new THREE.Box3().setFromObject(group);
      expect(bounds.getSize(new THREE.Vector3()).y).toBeCloseTo(7);
      expect(bounds.min.y).toBeCloseTo(2.52);
      expect(bounds.getCenter(new THREE.Vector3()).x).toBeCloseTo(12);
      expect(bounds.getCenter(new THREE.Vector3()).z).toBeCloseTo(-6);
      expect(group.position).toEqual(position);
      expect(group.rotation.toArray()).toEqual(rotation.toArray());
      expect(group.scale.x).toBeCloseTo(group.scale.y);
      expect(group.scale.y).toBeCloseTo(group.scale.z);
      fitFinalCastle(group, 2.5);
      expect(new THREE.Box3().setFromObject(group)).toEqual(bounds);
      mesh.geometry.dispose();
      (mesh.material as THREE.Material).dispose();
    },
  );

  it('limits a broad ship to six units across and retains its aspect ratio', () => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(8.26, 8.96, 6.4));
    const group = new THREE.Group().add(mesh);
    group.rotation.y = Math.PI / 3;
    fitFinalCastle(group, 0.5);
    const box = new THREE.Box3().setFromObject(group);
    const bounds = buildingCollider(group, 1).bounds!;
    const width = Math.max(bounds.maxX - bounds.minX, bounds.maxZ - bounds.minZ);
    expect(width).toBeCloseTo(6);
    expect(box.getSize(new THREE.Vector3()).y).toBeCloseTo((8.96 / 8.26) * 6);
    expect(group.scale.x).toBeCloseTo(group.scale.y);
    expect(group.scale.y).toBeCloseTo(group.scale.z);
    expect(box.min.y).toBeCloseTo(0.52);
    mesh.geometry.dispose();
    (mesh.material as THREE.Material).dispose();
  });

  it('enlarges a small castle without modifying cached geometry or sibling clones', () => {
    const geometry = new THREE.BoxGeometry(1, 2, 1);
    const source = new THREE.Group().add(new THREE.Mesh(geometry));
    const copy = source.clone(true);
    const sourceBounds = new THREE.Box3().setFromObject(source);
    fitFinalCastle(copy, 0.5);
    expect(new THREE.Box3().setFromObject(copy).getSize(new THREE.Vector3()).y).toBeCloseTo(7);
    expect(new THREE.Box3().setFromObject(source)).toEqual(sourceBounds);
    expect((copy.getObjectByProperty('isMesh', true) as THREE.Mesh).geometry).toBe(geometry);
    geometry.dispose();
    ((source.children[0] as THREE.Mesh).material as THREE.Material).dispose();
  });

  it('leaves an empty model unchanged', () => {
    const group = new THREE.Group();
    group.position.set(5, 2, 7);
    fitFinalCastle(group, 0.5);
    expect(group.position.toArray()).toEqual([5, 2, 7]);
    expect(group.scale.toArray()).toEqual([1, 1, 1]);
    expect(group.children).toEqual([]);
  });
});
