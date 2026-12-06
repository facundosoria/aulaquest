import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { BIOME_BUILDINGS } from '../domain/world-gen/world-gen';
import { DESERT_KIT } from '../domain/world-gen/desert-kit';
import { fitDesertBuilding, batchDesertBuilding, isDesertBuilding } from './desert-buildings';

describe('desert buildings', () => {
  it('does not accept inherited object properties as building paths', () => {
    expect(isDesertBuilding('toString')).toBe(false);
    expect(isDesertBuilding('constructor')).toBe(false);
  });

  it('batches without serializing textures or materials to JSON', () => {
    const material = new THREE.MeshStandardMaterial({ normalMap: new THREE.Texture() });
    const serialize = vi.spyOn(material, 'toJSON').mockImplementation(() => {
      throw new Error('image serialization');
    });
    const group = new THREE.Group();
    group.add(new THREE.Mesh(new THREE.BoxGeometry(), material));
    expect(() => batchDesertBuilding(group)).not.toThrow();
    expect(serialize).not.toHaveBeenCalled();
  });
  it('fits repeatedly without shrinking or rotating again, preserving the caller scale', () => {
    const group = new THREE.Group();
    group.add(new THREE.Mesh(new THREE.BoxGeometry(4, 5, 6)));
    group.scale.setScalar(2);
    group.position.set(12, 0, -6);
    fitDesertBuilding(group, DESERT_KIT.castle);
    const first = new THREE.Box3().setFromObject(group);
    fitDesertBuilding(group, DESERT_KIT.castle);
    expect(new THREE.Box3().setFromObject(group)).toEqual(first);
    expect(first.getSize(new THREE.Vector3()).y).toBeCloseTo(5 * 2 * 0.45);
    group.position.set(20, 1, 8);
    fitDesertBuilding(group, DESERT_KIT.castle);
    const moved = new THREE.Box3().setFromObject(group);
    expect(moved.min.y).toBeCloseTo(1.02);
    expect(moved.getCenter(new THREE.Vector3()).x).toBeCloseTo(20);
  });

  it('ignores unused vertex colours and leaves mirrored meshes unbaked', () => {
    const group = new THREE.Group();
    const geometry = new THREE.BoxGeometry();
    const colours = new Float32Array(geometry.getAttribute('position').count * 3).fill(0.1);
    geometry.setAttribute('color', new THREE.BufferAttribute(colours, 3));
    const material = new THREE.MeshStandardMaterial({ color: 'red', vertexColors: false });
    group.add(new THREE.Mesh(geometry, material));
    const mirror = new THREE.Mesh(geometry, material);
    mirror.scale.x = -1;
    group.add(mirror);
    batchDesertBuilding(group);
    expect(mirror.parent).toBe(group);
    const baked = group.children.find(o => o.name === 'western-building-batch') as THREE.Mesh;
    expect(baked.geometry.getAttribute('color').getX(0)).toBe(1);
    expect(baked.geometry.getAttribute('color').getY(0)).toBe(0);
  });

  it('uses the western assets for annexes, challenges and the final building', () => {
    expect(BIOME_BUILDINGS.desert).toMatchObject({
      tower: { model: DESERT_KIT.tower },
      annexes: [DESERT_KIT.annex],
      castle: DESERT_KIT.castle,
      castleScale: 1,
    });
  });

  it('centres rotated off-origin buildings and seats their lowest point on the tile', () => {
    const group = new THREE.Group();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(4, 5, 6));
    mesh.position.set(3, 2, -4);
    group.add(mesh);
    group.position.set(12, 0, -6);
    group.rotation.y = Math.PI / 3;
    fitDesertBuilding(group, DESERT_KIT.annex);
    const box = new THREE.Box3().setFromObject(group);
    const center = box.getCenter(new THREE.Vector3());
    expect(center.x).toBeCloseTo(12);
    expect(center.z).toBeCloseTo(-6);
    expect(box.min.y).toBeCloseTo(0.02);
    const facing = new THREE.Quaternion().setFromEuler(
      new THREE.Euler(0, Math.PI / 3 + Math.PI, 0),
    );
    expect(mesh.getWorldQuaternion(new THREE.Quaternion()).angleTo(facing)).toBeLessThan(0.00001);
  });

  it('batches static colours without changing shape, shading or cached source resources', () => {
    const group = new THREE.Group();
    const geometry = new THREE.BoxGeometry(1, 2, 3);
    const red = new THREE.MeshStandardMaterial({ color: 'red', roughness: 0.85 });
    const blue = new THREE.MeshStandardMaterial({ color: 'blue', roughness: 0.85 });
    const a = new THREE.Mesh(geometry, red);
    const b = new THREE.Mesh(geometry, blue);
    b.position.x = 4;
    group.add(a, b);
    const bounds = new THREE.Box3().setFromObject(group);
    batchDesertBuilding(group);
    const meshes: THREE.Mesh[] = [];
    group.traverse(o => {
      if (o instanceof THREE.Mesh) meshes.push(o as THREE.Mesh);
    });
    expect(meshes).toHaveLength(1);
    expect(new THREE.Box3().setFromObject(group)).toEqual(bounds);
    const material = meshes[0].material as THREE.MeshStandardMaterial;
    expect(material.color.getHex()).toBe(0xffffff);
    expect(material.vertexColors).toBe(true);
    expect(material.roughness).toBe(0.85);
    const colours = meshes[0].geometry.getAttribute('color');
    expect(colours.getX(0)).toBe(1);
    expect(colours.getZ(colours.count - 1)).toBe(1);
    expect(geometry.getAttribute('color')).toBeUndefined();
    expect(red.vertexColors).toBe(false);
  });
});
