import * as THREE from 'three';
import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js';

/** The podium feet sit on this timber surface. */
export const CLEARING_TOP = 0.6;

/** Quiet longitudinal grain, generated once on CPU; the map stays small and uses no mipmaps. */
function woodGrain(): THREE.CanvasTexture | null {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 512;
  const context = canvas.getContext('2d', { willReadFrequently: true });
  if (!context) return null;
  context.fillStyle = '#e4d0ac';
  context.fillRect(0, 0, 128, 512);
  let seed = 421;
  const random = (): number => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    return seed / 4294967296;
  };
  for (let line = 0; line < 90; line++) {
    const x = random() * 128;
    const phase = random() * 6;
    context.strokeStyle = line % 3 ? 'rgba(100, 61, 29, 0.08)' : 'rgba(255, 247, 218, 0.18)';
    context.lineWidth = 0.5 + random();
    context.beginPath();
    for (let y = 0; y <= 512; y += 8) {
      const at = x + Math.sin(y * 0.015 + phase) * 1.8;
      if (y === 0) context.moveTo(at, y);
      else context.lineTo(at, y);
    }
    context.stroke();
  }
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.generateMipmaps = false;
  texture.minFilter = THREE.LinearFilter;
  texture.anisotropy = 1;
  return texture;
}

/** An open-air tournament stage: clipped corners, carpentry, broad stairs and a banner frame. */
export function buildClearing(): THREE.Group {
  const group = new THREE.Group();
  const grain = woodGrain();
  const wood = new THREE.MeshStandardMaterial({
    map: grain,
    color: 0x65472f,
    roughness: 0.9,
    flatShading: true,
  });
  const boards = new THREE.MeshStandardMaterial({
    map: grain,
    color: 0xa17b53,
    roughness: 0.95,
    flatShading: true,
  });
  const edge = new THREE.MeshStandardMaterial({
    map: grain,
    color: 0x825c39,
    roughness: 0.85,
    flatShading: true,
  });
  const bannerCloth = new THREE.MeshStandardMaterial({ color: 0x1f3a5f, roughness: 1 });
  const metal = new THREE.MeshStandardMaterial({
    color: 0xb79a59,
    roughness: 0.6,
    metalness: 0.35,
  });
  const box = (
    w: number,
    h: number,
    d: number,
    x: number,
    y: number,
    z: number,
    material: THREE.Material,
  ): THREE.Mesh => {
    const mesh = new THREE.Mesh(
      new RoundedBoxGeometry(w, h, d, 1, Math.min(0.025, w / 5, h / 5, d / 5)),
      material,
    );
    mesh.position.set(x, y, z);
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    group.add(mesh);
    return mesh;
  };

  // Shorter outer boards cut back the corners, avoiding the look of a rectangular slab.
  const dummy = new THREE.Object3D();
  const deck = new THREE.InstancedMesh(
    new RoundedBoxGeometry(0.64, 0.12, 5.45, 1, 0.018),
    boards,
    17,
  );
  deck.name = 'ceremony-deck';
  for (let i = 0; i < 17; i++) {
    const depth = Math.abs(i - 8) === 8 ? 4.65 : Math.abs(i - 8) === 7 ? 5.05 : 5.45;
    dummy.position.set((i - 8) * 0.665, CLEARING_TOP - 0.06, 0);
    dummy.scale.set(1, 1, depth / 5.45);
    dummy.updateMatrix();
    deck.setMatrixAt(i, dummy.matrix);
    deck.setColorAt(i, new THREE.Color([0xffffff, 0xeadcca, 0xf4e9d9, 0xe4d4bf][i % 4]));
  }
  deck.castShadow = true;
  deck.receiveShadow = true;
  group.add(deck);

  // A recessed apron and rail frame make the deck read as a built timber stage.
  box(9.1, 0.46, 5.1, 0, 0.27, 0, wood);
  box(10.75, 0.14, 0.16, 0, 0.48, 2.58, edge);
  box(10.75, 0.12, 0.16, 0, 0.11, 2.58, edge);
  for (const x of [-4.35, -2.9, 2.9, 4.35]) {
    box(0.11, 0.33, 0.12, x, 0.29, 2.61, edge);
  }
  // Picture-frame edging closes the board ends and follows the clipped corners.
  for (const side of [-1, 1]) {
    box(0.13, 0.12, 4.6, side * 5.67, 0.54, 0, edge);
    box(9.4, 0.12, 0.13, 0, 0.54, side * 2.75, edge);
    for (const end of [-1, 1]) {
      const corner = box(0.13, 0.12, 0.67, side * 5.43, 0.54, end * 2.52, edge);
      corner.rotation.y = (-side * end * Math.PI) / 4;
    }
  }
  // Blue cloth panels tie the front of the stage to the podium standards.
  for (const x of [-3.65, 3.65]) {
    box(1.15, 0.29, 0.035, x, 0.3, 2.65, bannerCloth);
    for (const side of [-1, 1]) box(0.035, 0.29, 0.045, x + side * 0.55, 0.3, 2.68, metal);
  }
  // Two full, grounded stair treads join the grass directly to the center of the deck.
  box(3.45, 0.4, 0.62, 0, 0.2, 2.99, wood);
  box(3.55, 0.075, 0.66, 0, 0.4, 2.99, boards);
  box(3.95, 0.2, 0.62, 0, 0.1, 3.59, wood);
  box(4.05, 0.075, 0.66, 0, 0.2, 3.59, boards);

  // A broad portal embraces the scene with open sky behind the characters.
  for (const x of [-5.2, 5.2]) {
    box(0.22, 6.45, 0.24, x, 3.225, -2.75, wood);
    box(0.38, 0.22, 0.38, x, 0.68, -2.75, edge);
    box(0.31, 0.11, 0.33, x, 5.4, -2.75, metal);
    box(0.34, 0.14, 0.36, x, 6.48, -2.75, edge);
    const brace = box(0.14, 1.25, 0.18, x - Math.sign(x) * 0.4, 5.85, -2.75, edge);
    brace.rotation.z = (-Math.sign(x) * Math.PI) / 4;
  }
  box(10.95, 0.22, 0.28, 0, 6.4, -2.75, wood);
  const rope = new THREE.MeshStandardMaterial({ color: 0xb6a17a, roughness: 1 });
  for (const x of [-1.85, 1.85]) {
    const tie = new THREE.Mesh(new THREE.CylinderGeometry(0.022, 0.022, 0.23, 5), rope);
    tie.position.set(x, 6.23, -2.7);
    group.add(tie);
  }
  // Only the cloth moves; the top seam stays attached to each timber post.
  for (const x of [-5.2, 5.2]) {
    box(1.02, 0.06, 0.08, x, 5.35, -2.48, wood);
    const cloth = new THREE.Mesh(new THREE.PlaneGeometry(0.85, 1.45, 8, 8), bannerCloth);
    cloth.name = 'ceremony-flag';
    cloth.position.set(x, 4.6, -2.45);
    cloth.geometry.setAttribute('restPosition', cloth.geometry.getAttribute('position').clone());
    group.add(cloth);
  }

  // Recessed brass fasteners at the fascia joins, batched into one draw call.
  const bolts = new THREE.InstancedMesh(new THREE.SphereGeometry(0.035, 6, 4), metal, 12);
  let bolt = 0;
  for (const x of [-4.35, -2.9, -1.9, 1.9, 2.9, 4.35]) {
    for (const y of [0.16, 0.44]) {
      dummy.position.set(x, y, 2.69);
      dummy.scale.set(1, 1, 0.45);
      dummy.updateMatrix();
      bolts.setMatrixAt(bolt++, dummy.matrix);
    }
  }
  group.add(bolts);
  return group;
}

/** Bounded deformation of two small cloth meshes. Zero gives a completely still pose. */
export function updateClearing(group: THREE.Group, seconds: number): void {
  for (const child of group.children) {
    if (!(child instanceof THREE.Mesh) || child.name !== 'ceremony-flag') continue;
    const geometry = (child as THREE.Mesh<THREE.BufferGeometry>).geometry;
    const positions = geometry.getAttribute('position');
    const rest = geometry.getAttribute('restPosition');
    for (let i = 0; i < positions.count; i++) {
      const free = (0.725 - rest.getY(i)) / 1.45;
      positions.setZ(
        i,
        seconds === 0 ? 0 : Math.sin(seconds * 1.4 + rest.getX(i) * 4 + free * 2) * 0.065 * free,
      );
    }
    positions.needsUpdate = true;
    geometry.computeVertexNormals();
  }
}
