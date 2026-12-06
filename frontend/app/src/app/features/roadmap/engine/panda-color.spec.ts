import * as THREE from 'three';
import { colorizePanda } from './panda-color';

function pandaMesh(): THREE.Mesh {
  // Two islands: a 6-vertex body (one vertex below the leg line) and a 3-vertex patch.
  const positions = new Float32Array([
    0, 0, 1, 1, 0, 1, 0, 1, 1, 1, 1, 1, 0.5, 0.5, 0.2, 0.2, 0.2, 0.2, 5, 0, 1.8, 6, 0, 1.8, 5, 1,
    1.8,
  ]);
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3));
  geometry.setIndex([0, 1, 2, 2, 1, 3, 2, 3, 4, 3, 5, 4, 6, 7, 8]);
  return new THREE.Mesh(geometry, new THREE.MeshStandardMaterial({ color: 0x9a9a9a }));
}

function vertexColor(mesh: THREE.Mesh, index: number): THREE.Color {
  const color = mesh.geometry.getAttribute('color');
  return new THREE.Color(color.getX(index), color.getY(index), color.getZ(index));
}

describe('colorizePanda', () => {
  it('paints the body white, its legs and every other island black', () => {
    const mesh = pandaMesh();
    colorizePanda(mesh);

    const material = mesh.material as THREE.MeshStandardMaterial;
    expect(material.vertexColors).toBe(true);
    expect(material.color.getHex()).toBe(0xffffff);
    expect(vertexColor(mesh, 0).getHex()).toBe(new THREE.Color(0xf4f4f6).getHex());
    expect(vertexColor(mesh, 4).getHex()).toBe(new THREE.Color(0x1c1c22).getHex());
    expect(vertexColor(mesh, 6).getHex()).toBe(new THREE.Color(0x1c1c22).getHex());
  });

  it('gives the headband its own solid material', () => {
    const headband = new THREE.Mesh(
      new THREE.BoxGeometry(1, 1, 1),
      new THREE.MeshStandardMaterial({ color: 0x9a9a9a }),
    );
    headband.name = 'Headband';

    colorizePanda(headband);

    const material = headband.material;
    expect(material.vertexColors).toBe(false);
    expect(material.color.getHex()).toBe(new THREE.Color(0xc0392b).getHex());
  });
});
