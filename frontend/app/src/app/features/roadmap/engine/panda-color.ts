import * as THREE from 'three';

const FUR = new THREE.Color(0xf4f4f6);
const PATCH = new THREE.Color(0x1c1c22);
const HEADBAND = new THREE.Color(0xc0392b);
/** Local Z is the model's height axis; the body below this line is painted black (legs/feet). */
const LEG_TOP = 0.45;

/**
 * `panda.glb` ships with a single grey material, no UVs and no texture, so it renders flat grey
 * (the `ColorAtlas.png` palette next to it cannot be mapped without UVs). Rebuild the classic
 * black-and-white look from the mesh islands: the largest island is the white body (its legs
 * painted black) and every other island (eye patches, arms, nose, tail, ears) is black.
 */
export function colorizePanda(model: THREE.Object3D): void {
  model.traverse(o => {
    const mesh = o as THREE.Mesh;
    if (!mesh.isMesh) return;

    if (/headband/i.test(mesh.name)) {
      mesh.material = new THREE.MeshStandardMaterial({ color: HEADBAND, roughness: 0.7 });
      return;
    }

    // The glTF ships a COLOR_0 (all white), so GLTFLoader already created a `color` attribute:
    // always repaint it, otherwise the body keeps that flat white and reads as grey.
    paintIslands(mesh.geometry);

    const source = Array.isArray(mesh.material) ? mesh.material[0] : mesh.material;
    const material = (source as THREE.MeshStandardMaterial).clone();
    // The atlas material's grey base colour multiplies the vertex colours, which would keep the
    // "white" fur grey: reset it to white so the painted colours show as-is.
    material.color.set(0xffffff);
    material.vertexColors = true;
    mesh.material = material;
  });
}

function paintIslands(geometry: THREE.BufferGeometry): void {
  const position = geometry.getAttribute('position');
  const index = geometry.getIndex();
  if (!position || !index) return;

  const count = position.count;
  const root = new Int32Array(count);
  for (let i = 0; i < count; i++) root[i] = i;

  const find = (x: number): number => {
    let r = x;
    while (root[r] !== r) r = root[r];
    while (root[x] !== r) {
      const next = root[x];
      root[x] = r;
      x = next;
    }
    return r;
  };
  const join = (a: number, b: number): void => {
    const ra = find(a);
    const rb = find(b);
    if (ra !== rb) root[ra] = rb;
  };

  const indices = index.array;
  for (let i = 0; i < indices.length; i += 3) {
    join(indices[i], indices[i + 1]);
    join(indices[i + 1], indices[i + 2]);
  }

  const sizes = new Map<number, number>();
  for (let i = 0; i < count; i++) {
    const r = find(i);
    sizes.set(r, (sizes.get(r) ?? 0) + 1);
  }
  let body = -1;
  let largest = -1;
  for (const [r, size] of sizes) {
    if (size > largest) {
      largest = size;
      body = r;
    }
  }

  const colors = new Float32Array(count * 3);
  for (let i = 0; i < count; i++) {
    const black = find(i) !== body || position.getZ(i) < LEG_TOP;
    const c = black ? PATCH : FUR;
    colors[i * 3] = c.r;
    colors[i * 3 + 1] = c.g;
    colors[i * 3 + 2] = c.b;
  }
  geometry.setAttribute('color', new THREE.BufferAttribute(colors, 3));
}
