import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import { CONTENT_KINDS } from '../../domain/world-gen/content-kind';
import { buildContentIconObject, contentIconModelOf } from './content-icons-3d';

function meshesOf(object: THREE.Object3D): THREE.Mesh[] {
  const meshes: THREE.Mesh[] = [];
  object.traverse(child => {
    if (child instanceof THREE.Mesh) meshes.push(child as THREE.Mesh);
  });
  return meshes;
}

describe('buildContentIconObject', () => {
  it.each(CONTENT_KINDS)('draws a %s icon about one unit tall, with something to look at', kind => {
    const icon = buildContentIconObject(kind);
    const size = new THREE.Box3().setFromObject(icon).getSize(new THREE.Vector3());

    expect(meshesOf(icon).length).toBeGreaterThan(3);
    expect(size.y).toBeGreaterThan(0.6);
    expect(size.y).toBeLessThan(1.8);
  });

  it('draws a different icon for each kind, not the same shape recoloured', () => {
    const signatures = CONTENT_KINDS.map(kind => {
      const icon = buildContentIconObject(kind);
      const size = new THREE.Box3().setFromObject(icon).getSize(new THREE.Vector3());
      return `${meshesOf(icon).length}:${size.x.toFixed(2)}x${size.y.toFixed(2)}`;
    });

    expect(new Set(signatures).size).toBe(CONTENT_KINDS.length);
  });

  it('builds each kind once: every copy shares its geometries and materials, and moves on its own', () => {
    const first = buildContentIconObject('video');
    const second = buildContentIconObject('video');

    expect(second).not.toBe(first);
    expect(meshesOf(second)[0]).not.toBe(meshesOf(first)[0]);
    expect(meshesOf(second)[0].geometry).toBe(meshesOf(first)[0].geometry);
    expect(meshesOf(second)[0].material).toBe(meshesOf(first)[0].material);

    first.position.set(3, 4, 5);
    expect(second.position.toArray()).toEqual([0, 0, 0]);
  });

  it('builds each panel its own icon, not the pieces the world shares, because a panel frees what it draws', () => {
    for (const kind of CONTENT_KINDS) {
      const shared = meshesOf(buildContentIconObject(kind))[0];
      const own = meshesOf(contentIconModelOf(kind).build())[0];

      expect(own.geometry).not.toBe(shared.geometry);
    }
  });

  it.each(CONTENT_KINDS)(
    'keeps the %s icon light: a house of the world is about a thousand triangles',
    kind => {
      const triangles = meshesOf(buildContentIconObject(kind)).reduce((sum, mesh) => {
        const { geometry } = mesh;
        return (
          sum +
          (geometry.index ? geometry.index.count : geometry.getAttribute('position').count) / 3
        );
      }, 0);

      expect(triangles).toBeLessThanOrEqual(1200);
    },
  );

  it('gives the panels one stable model per kind, from a camera far enough not to cut them', () => {
    for (const kind of CONTENT_KINDS) {
      const model = contentIconModelOf(kind);

      expect(contentIconModelOf(kind)).toBe(model);
      expect(model.key).toBe(`content-${kind}`);
      expect(model.camera?.position.length()).toBeGreaterThan(2);
    }
  });

  it('draws in a panel the same icon the world floats, except the link, which has a still version', () => {
    for (const kind of CONTENT_KINDS.filter(kind => kind !== 'link')) {
      expect(meshesOf(contentIconModelOf(kind).build()).length).toBe(
        meshesOf(buildContentIconObject(kind)).length,
      );
    }
    const geometryOf = (object: THREE.Object3D): string => meshesOf(object)[0].geometry.type;

    // The world's link is two twisted eyelets (tori); the panel's is two flat rings with a hole.
    expect(geometryOf(buildContentIconObject('link'))).toBe('TorusGeometry');
    expect(geometryOf(contentIconModelOf('link').build())).toBe('ExtrudeGeometry');
  });
});
