import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import { BoundarySign } from './boundary-sign';

describe('BoundarySign', () => {
  it('builds a named post and board for the start or the end of a unit', () => {
    const sign = new BoundarySign('start', 'Bienvenidos');

    expect(sign.boundary).toBe('start');
    expect(sign.group.name).toBe('world-boundary-sign-start');
    const meshes: THREE.Mesh[] = [];
    sign.group.traverse(object => {
      if ((object as THREE.Mesh).isMesh) meshes.push(object as THREE.Mesh);
    });
    // Post and board at least; the painted face needs a 2D canvas, which the test DOM lacks.
    expect(meshes.length).toBeGreaterThanOrEqual(2);
    expect(meshes.every(mesh => mesh.castShadow)).toBe(true);
  });

  it('leaves the scene and frees its resources on dispose', () => {
    const scene = new THREE.Scene();
    const sign = new BoundarySign('end', 'Felicitaciones');
    scene.add(sign.group);
    const geometry = (sign.group.children[0] as THREE.Mesh).geometry;
    let freed = false;
    geometry.addEventListener('dispose', () => (freed = true));

    sign.dispose();

    expect(sign.group.parent).toBeNull();
    expect(freed).toBe(true);
  });
});
