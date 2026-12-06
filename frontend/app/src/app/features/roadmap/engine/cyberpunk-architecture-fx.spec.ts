import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';

import { CYBER } from '../domain/world-gen/cyberpunk-kit';
import {
  buildCyberpunkArchitectureFx,
  type CyberpunkArchitecturePlacement,
} from './cyberpunk-architecture-fx';

function building(model: string, x = 0): CyberpunkArchitecturePlacement {
  const object = new THREE.Group();
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(1.8, 12, 1.8));
  mesh.position.y = 6;
  object.position.x = x;
  object.add(mesh);
  return { model, object };
}

describe('buildCyberpunkArchitectureFx', () => {
  it('batches mesh-mounted face accents and roof antennae into two static draws', () => {
    const scene = new THREE.Scene();
    const towers = Array.from({ length: 24 }, (_, i) =>
      building(i % 2 ? CYBER.towers.blue : CYBER.towers.green, i * 3),
    );
    const fx = buildCyberpunkArchitectureFx(scene, [
      ...towers,
      building(CYBER.castle, 80),
      building(CYBER.market, 83),
      building(CYBER.homes[0], 86),
    ]);

    expect(fx.drawCalls).toBe(2);
    expect(fx.accentCount).toBe(25 * 10);
    expect(scene.children).toContain(fx.group);
    const [neon, masts] = fx.group.children as THREE.InstancedMesh[];
    expect(neon.count).toBe(25 * 9);
    expect(masts.count).toBe(25);
    expect(neon.geometry).toBe(masts.geometry);
    expect(neon.castShadow).toBe(false);
    expect(masts.castShadow).toBe(false);
    expect((neon.material as THREE.MeshBasicMaterial).toneMapped).toBe(false);

    const matrix = new THREE.Matrix4();
    const position = new THREE.Vector3();
    const rotation = new THREE.Quaternion();
    const scale = new THREE.Vector3();
    const fittedBox = new THREE.Box3().setFromObject(towers[0].object);
    neon.getMatrixAt(0, matrix);
    matrix.decompose(position, rotation, scale);
    expect(position.z).toBeCloseTo(fittedBox.max.z + 0.012);
    for (let i = 0; i < 8; i++) {
      neon.getMatrixAt(i, matrix);
      matrix.decompose(position, rotation, scale);
      expect(position.y).toBeGreaterThan(8);
      expect(scale.y).toBeLessThan(0.1);
    }
  });

  it('places accents on a stepped upper facade instead of the wider lower bounding box', () => {
    const object = new THREE.Group();
    const base = new THREE.Mesh(new THREE.BoxGeometry(4, 5, 4));
    base.position.y = 2.5;
    const upper = new THREE.Mesh(new THREE.BoxGeometry(1, 7, 1));
    upper.position.y = 8.5;
    object.add(base, upper);

    const fx = buildCyberpunkArchitectureFx(new THREE.Scene(), [
      { model: CYBER.towers.blue, object },
    ]);
    const neon = fx.group.children[0] as THREE.InstancedMesh;
    const matrix = new THREE.Matrix4();
    const position = new THREE.Vector3();
    const rotation = new THREE.Quaternion();
    const scale = new THREE.Vector3();

    // The offset mast probe lands on the lower roof, so no unsupported upper mast is added.
    expect(neon.count).toBe(8);
    expect(fx.drawCalls).toBe(1);
    for (let i = 0; i < 8; i++) {
      neon.getMatrixAt(i, matrix);
      matrix.decompose(position, rotation, scale);
      expect(Math.max(Math.abs(position.x), Math.abs(position.z))).toBeLessThan(0.55);
      expect(scale.y).toBeLessThan(0.1);
    }
    fx.dispose();
  });

  it('hides all architecture FX and disposes owned resources exactly once', () => {
    const scene = new THREE.Scene();
    const fx = buildCyberpunkArchitectureFx(scene, [building(CYBER.towers.blue)], false);
    expect(fx.group.visible).toBe(false);
    expect(scene.children).not.toContain(fx.group);
    fx.setEnabled(true);
    expect(fx.group.visible).toBe(true);
    expect(scene.children).toContain(fx.group);

    const [neon, masts] = fx.group.children as THREE.InstancedMesh[];
    const geometryDispose = vi.spyOn(neon.geometry, 'dispose');
    const neonDispose = vi.spyOn(neon.material as THREE.Material, 'dispose');
    const mastDispose = vi.spyOn(masts.material as THREE.Material, 'dispose');
    fx.dispose();
    fx.dispose();
    fx.setEnabled(true);

    expect(scene.children).not.toContain(fx.group);
    expect(fx.group.children).toHaveLength(0);
    expect(geometryDispose).toHaveBeenCalledTimes(1);
    expect(neonDispose).toHaveBeenCalledTimes(1);
    expect(mastDispose).toHaveBeenCalledTimes(1);
  });

  it('adds nothing when no challenge skyscrapers are present', () => {
    const scene = new THREE.Scene();
    const fx = buildCyberpunkArchitectureFx(scene, [building(CYBER.market)]);
    expect(fx.drawCalls).toBe(0);
    expect(fx.accentCount).toBe(0);
    expect(scene.children).toHaveLength(0);
    fx.dispose();
  });
});
