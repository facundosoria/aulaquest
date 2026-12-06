import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import { fitSpaceAnnex } from './space-annex-fit';

/** A model whose geometry sits away from its origin, like the Space kit's round rover. */
function offCenterModel(): THREE.Group {
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(6, 4, 6), new THREE.MeshBasicMaterial());
  mesh.position.set(40, 7, -25);
  const group = new THREE.Group();
  group.add(mesh);
  return group;
}

describe('fitSpaceAnnex', () => {
  it('scales the model down to the size of a tile', () => {
    const group = offCenterModel();
    group.position.set(2, 0, -7);

    fitSpaceAnnex(group, 0.2);

    const size = new THREE.Box3().setFromObject(group).getSize(new THREE.Vector3());
    expect(size.x).toBeCloseTo(1.2);
    expect(size.y).toBeCloseTo(0.8);
  });

  it('centres the footprint on the spot of the node, whatever the origin of the model', () => {
    const group = offCenterModel();
    group.position.set(2, 0, -7);

    fitSpaceAnnex(group, 0.2);

    const center = new THREE.Box3().setFromObject(group).getCenter(new THREE.Vector3());
    expect(center.x).toBeCloseTo(2);
    expect(center.z).toBeCloseTo(-7);
  });

  it('rests the model on the ground', () => {
    const group = offCenterModel();
    group.position.set(2, 0, -7);

    fitSpaceAnnex(group, 0.2);

    expect(new THREE.Box3().setFromObject(group).min.y).toBeCloseTo(0);
  });

  it('keeps it on the spot when the model is rotated', () => {
    const group = offCenterModel();
    group.position.set(5, 0, 5);
    group.rotation.y = Math.PI / 3;

    fitSpaceAnnex(group, 0.2);

    const center = new THREE.Box3().setFromObject(group).getCenter(new THREE.Vector3());
    expect(center.x).toBeCloseTo(5);
    expect(center.z).toBeCloseTo(5);
  });
});
