import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { buildCemeteryHaunting } from './cemetery-haunting';

describe('Cemetery haunting', () => {
  it('keeps the distant moon visible independently of the ground fog', () => {
    const haunting = buildCemeteryHaunting([], 0, 0, 60);
    const moon = haunting.group.getObjectByName('cemetery-moon') as THREE.Mesh<
      THREE.BufferGeometry,
      THREE.MeshBasicMaterial
    >;
    expect(moon.material.fog).toBe(false);
    haunting.dispose();
  });
  it.each(['cemetery-spirits', 'cemetery-bats'])(
    'keeps %s inside its culling bounds through a full animation cycle',
    name => {
      const haunting = buildCemeteryHaunting([{ x: 3, z: 4, yaw: 0 }], 0, 0, 40);
      const mesh = haunting.group.getObjectByName(name) as THREE.InstancedMesh;
      const position = mesh.geometry.getAttribute('position');
      const matrix = new THREE.Matrix4();
      const point = new THREE.Vector3();
      let maximumOverflow = 0;
      for (let frame = 0; frame < 300; frame++) {
        haunting.update(0.1);
        for (let instance = 0; instance < mesh.count; instance++) {
          mesh.getMatrixAt(instance, matrix);
          for (let vertex = 0; vertex < position.count; vertex++) {
            point.fromBufferAttribute(position, vertex).applyMatrix4(matrix);
            maximumOverflow = Math.max(
              maximumOverflow,
              mesh.boundingSphere!.distanceToPoint(point),
            );
          }
        }
      }
      haunting.dispose();
      expect(maximumOverflow).toBeLessThanOrEqual(0.0001);
    },
  );

  it('accepts an empty set of decoration anchors without invalid instance data', () => {
    const haunting = buildCemeteryHaunting([], 0, 0, 40);
    for (const name of ['cemetery-spirits', 'cemetery-bats', 'cemetery-ground-fog']) {
      const mesh = haunting.group.getObjectByName(name) as THREE.InstancedMesh;
      expect(mesh.count).toBe(0);
      expect(Array.from(mesh.instanceMatrix.array)).toEqual([]);
    }
    expect(() => haunting.update(0.1)).not.toThrow();
    haunting.dispose();
    expect(() => haunting.update(1)).not.toThrow();
  });

  it('detaches from its parent and disposes every owned geometry, material and instance buffer once', () => {
    const haunting = buildCemeteryHaunting([{ x: 3, z: 4, yaw: 0 }], 0, 0, 40);
    const parent = new THREE.Group();
    parent.add(haunting.group);
    const released: ReturnType<typeof vi.fn>[] = [];
    haunting.group.traverse(object => {
      if (!(object instanceof THREE.Mesh)) return;
      const mesh = object as THREE.Mesh<THREE.BufferGeometry, THREE.Material>;
      for (const resource of [mesh.geometry, mesh.material]) {
        const listener = vi.fn();
        resource.addEventListener('dispose', listener);
        released.push(listener);
      }
      if (mesh instanceof THREE.InstancedMesh) {
        const listener = vi.fn();
        mesh.addEventListener('dispose', listener);
        released.push(listener);
      }
    });
    haunting.dispose();
    haunting.dispose();
    expect(parent.children).toHaveLength(0);
    expect(released).toHaveLength(11);
    for (const listener of released) expect(listener).toHaveBeenCalledTimes(1);
  });

  it('animates localized spirits and fog, freezes hidden/reduced scenes, and releases instance buffers', () => {
    const haunting = buildCemeteryHaunting(
      [
        { x: 3, z: 4, yaw: 0 },
        { x: 8, z: 7, yaw: 1 },
      ],
      0,
      0,
      40,
    );
    const spirits = haunting.group.getObjectByName('cemetery-spirits') as THREE.InstancedMesh;
    expect(spirits).toBeInstanceOf(THREE.InstancedMesh);
    const fog = haunting.group.getObjectByName('cemetery-ground-fog') as THREE.InstancedMesh<
      THREE.BufferGeometry,
      THREE.ShaderMaterial
    >;
    expect(spirits.count).toBe(2);
    const start = Array.from(spirits.instanceMatrix.array);
    haunting.update(0.1);
    expect(Array.from(spirits.instanceMatrix.array)).not.toEqual(start);
    const moved = Array.from(spirits.instanceMatrix.array);
    const time = fog.material.uniforms['uTime'].value as number;
    haunting.update(1, true);
    expect(Array.from(spirits.instanceMatrix.array)).toEqual(moved);
    expect(fog.material.uniforms['uTime'].value).toBe(time);
    haunting.group.visible = false;
    haunting.update(1);
    expect(Array.from(spirits.instanceMatrix.array)).toEqual(moved);
    const release = vi.fn();
    spirits.addEventListener('dispose', release);
    haunting.dispose();
    haunting.dispose();
    expect(release).toHaveBeenCalledTimes(1);
    expect(haunting.group.children).toHaveLength(0);
  });
});
