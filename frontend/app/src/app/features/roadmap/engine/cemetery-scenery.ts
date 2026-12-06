import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { seededRand, type Rand } from './zombie-props';
import { buildCemeteryHaunting } from './cemetery-haunting';

export const CEMETERY_ATMOSPHERE = {
  sky: 0x192d3c,
  ground: 0x273c36,
  fogNear: 48,
  fogFar: 155,
} as const;
interface Placement {
  x: number;
  z: number;
  radius: number;
  kind: 'district' | 'graveyard' | 'cypress' | 'lantern' | 'haunted-tree' | 'ruin';
}
export interface CemeteryScenery {
  group: THREE.Group;
  placements: readonly Placement[];
  update(dt: number, reducedMotion?: boolean): void;
  dispose(): void;
}
const P = {
  stone: 0x6b7779,
  trim: 0x8a9593,
  earth: 0x303b34,
  moss: 0x48513b,
  roof: 0x293e50,
  plaster: 0x626968,
  iron: 0x202e31,
  pine: 0x233d38,
  trunk: 0x433c39,
  amber: 0xffbf66,
  ghost: 0x78edc9,
};

/** Hundreds of modular pieces share a few vertex-colored draw calls. */
class MasonryBatch {
  private readonly parts: THREE.BufferGeometry[] = [];
  add(g: THREE.BufferGeometry, color: number, x: number, y: number, z: number): void {
    const part = g.index ? g.toNonIndexed() : g.clone();
    g.dispose();
    part.translate(x, y, z);
    if (!part.hasAttribute('color')) {
      const colors = new Float32Array(part.attributes['position'].count * 3);
      const tint = new THREE.Color(color);
      for (let i = 0; i < colors.length; i += 3) tint.toArray(colors, i);
      part.setAttribute('color', new THREE.BufferAttribute(colors, 3));
    }
    this.parts.push(part);
  }
  box(x: number, y: number, z: number, w: number, h: number, d: number, color: number): void {
    this.add(new THREE.BoxGeometry(w, h, d), color, x, y, z);
  }
  finish(name: string, emissive = false): THREE.Mesh | null {
    // Random gates and footprint reservations can legitimately leave a category empty.
    if (!this.parts.length) return null;
    let geometry: THREE.BufferGeometry | null;
    try {
      geometry = mergeGeometries(this.parts);
    } finally {
      this.parts.splice(0).forEach(g => g.dispose());
    }
    if (!geometry) throw new Error('Could not merge cemetery scenery');
    const mesh = new THREE.Mesh(
      geometry,
      emissive
        ? new THREE.MeshBasicMaterial({ vertexColors: true })
        : new THREE.MeshStandardMaterial({
            vertexColors: true,
            roughness: 0.95,
            flatShading: true,
          }),
    );
    mesh.name = name;
    mesh.receiveShadow = !emissive;
    mesh.castShadow = !emissive;
    return mesh;
  }
}

/** Cosmetic landscape only: reserves every playable tile, including bends and branches. */
export function buildCemeteryScenery(
  land: readonly { x: number; z: number }[],
  scale: number,
  rand: Rand = seededRand(52026),
): CemeteryScenery {
  const group = new THREE.Group();
  group.name = 'cemetery-landscape';
  group.scale.setScalar(scale);
  // All builders below use tile units. Public placements are converted back to world units for clearance checks.
  const tiles = land.length
    ? land.map(p => ({ x: p.x / scale, z: p.z / scale }))
    : [{ x: 0, z: 0 }];
  const pools = new MasonryBatch();
  const masonry = new MasonryBatch(),
    foliage = new MasonryBatch(),
    lights = new MasonryBatch(),
    terrainProps = new MasonryBatch();
  const placements: Placement[] = [],
    occupied: { x: number; z: number; r: number }[] = [];
  const wisps: number[] = [];
  const minX = Math.min(...tiles.map(t => t.x)),
    maxX = Math.max(...tiles.map(t => t.x));
  const minZ = Math.min(...tiles.map(t => t.z)),
    maxZ = Math.max(...tiles.map(t => t.z));
  const cx = (minX + maxX) / 2,
    cz = (minZ + maxZ) / 2;
  const nearest = (x: number, z: number): number => {
    // This runs for placement candidates and every terrain vertex: do not allocate a distance array.
    let nearestDistance = Infinity;
    for (const tile of tiles) {
      const distance = Math.hypot(tile.x - x, tile.z - z);
      if (distance < nearestDistance) nearestDistance = distance;
    }
    return nearestDistance;
  };
  const reserve = (x: number, z: number, r: number, kind: Placement['kind']): boolean => {
    // Check the complete footprint against every land tile, including detached islets and branching roads.
    if (nearest(x, z) <= r + 1.3) return false;
    if (occupied.some(p => Math.hypot(p.x - x, p.z - z) < p.r + r + 0.15)) return false;
    occupied.push({ x, z, r });
    placements.push({ x: x * scale, z: z * scale, radius: r * scale, kind });
    return true;
  };
  const roof = (x: number, y: number, z: number, w: number, h: number, d: number): void => {
    const g = new THREE.CylinderGeometry(0, 1, h, 4, 1);
    g.rotateY(Math.PI / 4);
    g.scale(w / Math.SQRT2, 1, d / Math.SQRT2);
    masonry.add(g, P.roof, x, y, z);
  };
  const lantern = (x: number, z: number): void => {
    masonry.box(x, 0.45, z, 0.06, 1.3, 0.06, P.iron);
    masonry.box(x, 1.15, z, 0.28, 0.08, 0.28, P.iron);
    lights.box(x, 1, z, 0.18, 0.25, 0.18, P.amber);
    roof(x, 1.25, z, 0.34, 0.18, 0.34);
    pools.add(new THREE.CircleGeometry(1.25, 20).rotateX(-Math.PI / 2), P.amber, x, -0.275, z);
  };
  const fence = (x: number, z: number, length: number, alongX: boolean): void => {
    masonry.box(x, 0.18, z, alongX ? length : 0.05, 0.05, alongX ? 0.05 : length, P.iron);
    for (let i = -length / 2; i <= length / 2; i += 0.28) {
      if (rand() > 0.85) continue;
      const px = x + (alongX ? i : 0),
        pz = z + (alongX ? 0 : i);
      const bar = new THREE.BoxGeometry(0.045, 0.65, 0.045);
      bar.rotateZ((rand() - 0.5) * 0.32);
      masonry.add(bar, P.iron, px, 0.1, pz);
      masonry.add(new THREE.ConeGeometry(0.065, 0.15, 4), P.iron, px, 0.48, pz);
    }
  };
  const limb = (points: [number, number, number][], radius: number): void => {
    for (let i = 1; i < points.length; i++) {
      const from = new THREE.Vector3(...points[i - 1]),
        to = new THREE.Vector3(...points[i]);
      const delta = to.clone().sub(from);
      const thickness = radius * (1 - (i - 1) / points.length);
      const g = new THREE.CylinderGeometry(thickness * 0.65, thickness, delta.length(), 5);
      g.applyQuaternion(
        new THREE.Quaternion().setFromUnitVectors(new THREE.Vector3(0, 1, 0), delta.normalize()),
      );
      const middle = from.add(to).multiplyScalar(0.5);
      foliage.add(g, P.trunk, middle.x, middle.y, middle.z);
    }
  };
  const hauntedTree = (x: number, z: number): void => {
    terrainProps.add(new THREE.IcosahedronGeometry(1, 0).scale(1.8, 0.3, 1.5), P.moss, x, -0.43, z);
    limb(
      [
        [x, -0.4, z],
        [x + 0.25, 0.8, z + 0.1],
        [x - 0.15, 1.9, z],
        [x + 0.3, 3.05, z - 0.2],
        [x + 0.12, 4.15, z],
      ],
      0.38,
    );
    for (let j = 0; j < 5; j++) {
      const angle = j * 2.4 + rand() * 0.5;
      const dx = Math.cos(angle),
        dz = Math.sin(angle);
      const y = 1.2 + j * 0.38;
      limb(
        [
          [x, y, z],
          [x + dx * 0.85, y + 0.3, z + dz * 0.85],
          [x + dx * 1.6, y + 0.85, z + dz * 1.6],
          [x + dx * 1.85, y + 1.55, z + dz * 1.85],
        ],
        0.18,
      );
      limb(
        [
          [x + dx * 1.3, y + 0.65, z + dz * 1.3],
          [x + dx * 1.5 - dz * 0.4, y + 1.25, z + dz * 1.5 + dx * 0.4],
        ],
        0.08,
      );
      limb(
        [
          [x, 0, z],
          [x + dx * 0.8, -0.35, z + dz * 0.8],
          [x + dx * 1.45, -0.5, z + dz * 1.45],
        ],
        0.2,
      );
    }
    // A hollow face is part of the trunk, visible without a bright effect covering the route.
    masonry.box(x + 0.05, 1.4, z + 0.28, 0.16, 0.28, 0.035, 0x162421);
    lights.box(x - 0.16, 1.85, z + 0.24, 0.09, 0.065, 0.03, P.ghost);
    lights.box(x + 0.16, 1.85, z + 0.24, 0.09, 0.065, 0.03, P.ghost);
  };
  const candle = (x: number, z: number, y = -0.2): void => {
    const h = 0.13 + rand() * 0.15;
    masonry.add(new THREE.CylinderGeometry(0.055, 0.065, h, 6), 0xcbc29e, x, y + h / 2, z);
    lights.add(new THREE.ConeGeometry(0.045, 0.13, 5), P.amber, x, y + h + 0.06, z);
  };
  const ruin = (x: number, z: number): void => {
    terrainProps.add(new THREE.CylinderGeometry(2, 2.2, 0.3, 7), P.moss, x, -0.43, z);
    for (const side of [-1, 1]) {
      masonry.box(x + side * 1.15, 0.6, z - 0.5, 0.46, 1.9, 0.55, P.stone);
      masonry.box(x + side * 1.15, -0.12, z - 0.5, 0.7, 0.35, 0.75, P.trim);
    }
    masonry.add(new THREE.TorusGeometry(1.15, 0.18, 4, 9, Math.PI), P.trim, x, 1.45, z - 0.5);
    lights.add(
      new THREE.TorusGeometry(1.05, 0.025, 4, 24).rotateX(-Math.PI / 2),
      P.ghost,
      x,
      -0.24,
      z + 0.25,
    );
    for (let j = 0; j < 8; j++) {
      const a = (j / 8) * Math.PI * 2;
      const dx = Math.cos(a) * 1.5,
        dz = Math.sin(a) * 1.5;
      terrainProps.add(
        new THREE.IcosahedronGeometry(0.23, 0).scale(1, 0.65, 0.7),
        P.stone,
        x + dx,
        -0.25,
        z + dz,
      );
      candle(x + dx * 0.75, z + dz * 0.75);
    }
    masonry.box(x, 0.1, z + 0.2, 0.85, 0.55, 0.65, P.stone);
    lights.add(new THREE.IcosahedronGeometry(0.16, 0), P.ghost, x, 0.6, z + 0.2);
  };
  const house = (x: number, z: number, tower = false): void => {
    const w = tower ? 1 : 1.15 + rand() * 0.6,
      h = tower ? 3.8 : 1.3 + rand() * 0.9;
    masonry.box(x, h / 2 - 0.32, z, w, h, 1.3, tower ? P.stone : P.plaster);
    roof(x, h + 0.25, z, w + 0.24, 1.15, 1.55);
    masonry.box(x + w * 0.26, h + 0.65, z - 0.25, 0.19, 0.95, 0.22, P.stone);
    for (const side of [-1, 1]) {
      if (rand() > 0.35)
        lights.box(x - w * 0.24, h * 0.55, z + side * 0.66, 0.18, 0.3, 0.025, P.amber);
      else masonry.box(x - w * 0.24, h * 0.55, z + side * 0.68, 0.24, 0.035, 0.03, P.trunk);
      if (rand() > 0.6)
        lights.box(x + w * 0.24, h * 0.55, z + side * 0.66, 0.18, 0.3, 0.025, P.amber);
    }
    if (tower) {
      lights.add(
        new THREE.CylinderGeometry(0.25, 0.25, 0.03, 12).rotateX(Math.PI / 2),
        P.amber,
        x,
        2.8,
        z + 0.67,
      );
      masonry.box(x, 2.85, z + 0.7, 0.03, 0.19, 0.03, P.iron);
    }
  };
  const district = (x: number, z: number): void => {
    masonry.box(x, -0.45, z, 7.6, 0.32, 6.6, P.moss);
    const chapel = rand() > 0.65;
    if (chapel) {
      masonry.box(x, 1, z - 0.7, 3.1, 2.6, 3.2, P.stone);
      roof(x, 3.1, z - 0.7, 3.5, 1.6, 3.6);
      for (const dx of [-1.9, 1.9]) {
        masonry.box(x + dx, 1.7, z + 0.6, 0.7, 4, 0.8, P.trim);
        roof(x + dx, 4.2, z + 0.6, 1, 1.3, 1);
      }
      lights.box(x, 1.05, z + 0.93, 0.7, 1.8, 0.05, P.amber);
      masonry.box(x, 4.35, z - 0.7, 0.12, 0.95, 0.12, P.iron);
      masonry.box(x, 4.55, z - 0.7, 0.55, 0.12, 0.12, P.iron);
      for (let i = 0; i < 3; i++)
        masonry.box(x, -0.16 + i * 0.09, z + 2.1 - i * 0.28, 1.8, 0.12, 0.9, P.trim);
    } else {
      for (const dx of [-2.4, 0, 2.4])
        for (const dz of [-1.8, 1.7])
          house(x + dx + rand() * 0.3, z + dz, dx === 0 && dz < 0 && rand() > 0.6);
    }
    // Gate openings and flanking piers break up the perimeter into distinct courtyards.
    for (const side of [-1, 1]) {
      masonry.box(x + side * 2.5, 0.25, z + 3.2, 2.5, 1.1, 0.3, P.stone);
      masonry.box(x + side * 1.2, 0.8, z + 3.2, 0.5, 2.2, 0.6, P.trim);
      roof(x + side * 1.2, 2.05, z + 3.2, 0.75, 0.5, 0.85);
    }
    fence(x, z + 3.2, 2, true);
    for (let dx = -3.6; dx <= 3.6; dx += 0.6)
      if (Math.abs(dx) > 1.3) masonry.box(x + dx, 0.92, z + 3.2, 0.34, 0.3, 0.36, P.trim);
    lantern(x - 3.3, z + 2.5);
    lantern(x + 3.3, z + 2.5);
  };
  const graveyard = (x: number, z: number, crypt: boolean): void => {
    masonry.box(x, -0.37, z, 3.5, 0.14, 3.4, P.moss);
    fence(x, z + 1.7, 3.4, true);
    fence(x - 1.7, z, 3.4, false);
    for (const dx of [-0.9, 0, 0.9])
      for (const dz of [-0.85, 0.6]) {
        const damaged = rand() > 0.55;
        masonry.box(x + dx, -0.22, z + dz, 0.5, 0.08, 0.82, damaged ? 0x171f23 : P.stone);
        const headstone = new THREE.BoxGeometry(0.38, 0.45 + rand() * 0.3, 0.14);
        headstone.rotateZ((rand() - 0.5) * 0.5);
        masonry.add(headstone, P.trim, x + dx, 0.08, z + dz - 0.34);
        if (damaged) {
          const lid = new THREE.BoxGeometry(0.32, 0.1, 0.66).rotateZ(0.3).rotateY(0.15);
          masonry.add(lid, P.trunk, x + dx + 0.16, -0.13, z + dz);
          terrainProps.add(
            new THREE.IcosahedronGeometry(0.16, 0),
            P.moss,
            x + dx - 0.3,
            -0.25,
            z + dz + 0.2,
          );
          candle(x + dx - 0.26, z + dz + 0.3);
        }
        if (rand() > 0.55) masonry.box(x + dx, 0.28, z + dz - 0.34, 0.56, 0.1, 0.16, P.trim);
      }
    if (crypt) {
      masonry.box(x, 0.48, z - 0.5, 1.3, 1.5, 1.3, P.stone);
      roof(x, 1.6, z - 0.5, 1.6, 0.95, 1.6);
      for (const side of [-1, 1])
        masonry.box(x + side * 0.53, 0.45, z + 0.2, 0.14, 1.5, 0.2, P.trim);
      masonry.add(new THREE.TorusGeometry(0.29, 0.09, 4, 8, Math.PI), P.trim, x, 0.9, z + 0.2);
      masonry.box(x, 0.42, z + 0.16, 0.57, 1.1, 0.05, P.iron);
      lights.box(x, 0.8, z + 0.2, 0.12, 0.4, 0.025, P.ghost);
      for (const dx of [-0.4, 0.4]) candle(x + dx, z + 0.4);
    }
    lantern(x + 1.4, z + 1.2);
    wisps.push(x, 0.8 + rand(), z);
  };
  // A few hand-shaped silhouettes carry the horror theme before the repeated small props.
  for (let x = minX - 8; x <= maxX + 8; x += 5.7)
    for (let z = minZ - 8; z <= maxZ + 8; z += 5.7) {
      const px = x + rand() * 1.5,
        pz = z + rand() * 1.5,
        d = nearest(px, pz);
      if (d < 4 || d > 8 || rand() > 0.5) continue;
      const kind = rand() > 0.35 ? 'haunted-tree' : 'ruin';
      if (reserve(px, pz, 2.2, kind)) {
        if (kind === 'haunted-tree') hauntedTree(px, pz);
        else ruin(px, pz);
      }
    }
  for (let x = minX - 27; x <= maxX + 27; x += 9.5)
    for (let z = minZ - 27; z <= maxZ + 27; z += 9.5) {
      const px = x + rand() * 3,
        pz = z + rand() * 3,
        d = nearest(px, pz);
      if (d > 9 && d < 26 && reserve(px, pz, 5.2, 'district')) district(px, pz);
    }
  for (let x = minX - 13; x <= maxX + 13; x += 4.5)
    for (let z = minZ - 13; z <= maxZ + 13; z += 4.5) {
      const px = x + rand() * 2,
        pz = z + rand() * 2;
      if (nearest(px, pz) < 11 && reserve(px, pz, 2.5, 'graveyard'))
        graveyard(px, pz, rand() > 0.55);
    }
  for (let x = minX - 25; x <= maxX + 25; x += 2.4)
    for (let z = minZ - 25; z <= maxZ + 25; z += 2.4) {
      const px = x + rand(),
        pz = z + rand();
      if (rand() > 0.22 || !reserve(px, pz, 0.6, 'cypress')) continue;
      const h = 1.2 + rand() * 1.6;
      foliage.box(px, 0.2, pz, 0.17, 1, 0.17, P.trunk);
      if (rand() > 0.35)
        foliage.add(new THREE.ConeGeometry(0.6, h, 5), P.pine, px, h / 2 + 0.2, pz);
      else {
        foliage.box(px, h / 2 - 0.2, pz, 0.17, h, 0.17, P.trunk);
        for (const side of [-1, 1]) {
          const branch = new THREE.CylinderGeometry(0.035, 0.08, h * 0.25, 5);
          branch.rotateZ(side * 0.9);
          foliage.add(branch, P.trunk, px + side * h * 0.08, h * 0.58, pz);
        }
      }
    }
  for (const tile of tiles.filter((_, i) => i % 3 === 0))
    for (const side of [-1, 1]) {
      const x = tile.x + side * 2;
      if (reserve(x, tile.z, 0.3, 'lantern')) lantern(x, tile.z);
    }
  const groundGeometry = new THREE.PlaneGeometry(
    Math.max(1800, maxX - minX + 660 / scale),
    Math.max(1800, maxZ - minZ + 660 / scale),
    100,
    100,
  );
  // A large base closes the horizon; a finer irregular surface below adds local earthen banks.
  const groundPosition = groundGeometry.getAttribute('position');
  for (let i = 0; i < groundPosition.count; i++) {
    const x = groundPosition.getX(i),
      z = -groundPosition.getY(i);
    groundPosition.setZ(i, Math.sin(x * 0.17) * Math.cos(z * 0.13) * 0.15);
  }
  groundGeometry.computeVertexNormals();
  const ground = new THREE.Mesh(
    groundGeometry,
    new THREE.MeshStandardMaterial({ color: P.earth, roughness: 1, flatShading: true }),
  );
  ground.rotation.x = -Math.PI / 2;
  ground.position.set(cx, -1.05, cz);
  ground.name = 'cemetery-ground';
  ground.receiveShadow = true;
  const bankGeometry = new THREE.PlaneGeometry(maxX - minX + 80, maxZ - minZ + 80, 64, 64);
  const bankPosition = bankGeometry.getAttribute('position');
  const bankColors = new Float32Array(bankPosition.count * 3);
  const soil = new THREE.Color(0x333b32),
    moss = new THREE.Color(0x4b5039),
    tint = new THREE.Color();
  for (let i = 0; i < bankPosition.count; i++) {
    const x = bankPosition.getX(i),
      z = -bankPosition.getY(i);
    const variation = Math.sin(x * 0.35 + Math.cos(z * 0.23)) * Math.cos(z * 0.31);
    const distance = nearest(x + cx, z + cz);
    bankPosition.setZ(i, distance < 1.6 ? 0 : 0.08 + variation * 0.15);
    tint.lerpColors(soil, moss, (variation + 1) / 2).toArray(bankColors, i * 3);
  }
  bankGeometry.setAttribute('color', new THREE.BufferAttribute(bankColors, 3));
  bankGeometry.computeVertexNormals();
  bankGeometry.rotateX(-Math.PI / 2);
  terrainProps.add(bankGeometry, P.moss, cx, -0.65, cz);
  // Moss banks and broken stones follow the tile shoreline instead of a square decoration grid.
  for (const tile of tiles.filter((_, i) => i % 2 === 0))
    for (let j = 0; j < 5; j++) {
      const a = (j / 5) * Math.PI * 2 + rand();
      const x = tile.x + Math.cos(a) * 1.7,
        z = tile.z + Math.sin(a) * 1.7;
      if (nearest(x, z) < 1.35) continue;
      const g = new THREE.IcosahedronGeometry(0.4 + rand() * 0.45, 0).scale(1, 0.45, 0.8);
      terrainProps.add(g, j % 2 ? P.moss : 0x46504a, x, -0.4, z);
    }
  group.add(ground);
  for (const mesh of [
    masonry.finish('cemetery-architecture'),
    foliage.finish('cemetery-trees'),
    lights.finish('cemetery-windows', true),
    terrainProps.finish('cemetery-banks'),
  ]) {
    if (mesh) group.add(mesh);
  }
  const glow = pools.finish('cemetery-lantern-pools', true);
  if (glow) {
    (glow.material as THREE.Material).dispose();
    glow.material = new THREE.ShaderMaterial({
      transparent: true,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      vertexShader: `varying vec2 vUv; void main(){vUv=uv;gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.0);}`,
      fragmentShader: `varying vec2 vUv;void main(){float r=length(vUv*2.0-1.0);float a=pow(max(0.0,1.0-r),2.0)*0.28;gl_FragColor=vec4(1.0,0.57,0.18,a);}`,
    });
    group.add(glow);
  }
  const hills = new MasonryBatch(),
    reach = Math.max(maxX - minX, maxZ - minZ) / 2 + 48;
  for (let i = 0; i < 28; i++) {
    const a = (i / 28) * Math.PI * 2;
    hills.add(
      new THREE.ConeGeometry(14 + rand() * 9, 8 + rand() * 9, 5),
      0x263e48,
      cx + Math.cos(a) * reach,
      1,
      cz + Math.sin(a) * reach,
    );
  }
  const hillMesh = hills.finish('cemetery-hills');
  if (hillMesh) group.add(hillMesh);
  const anchors = placements
    .filter(p => p.kind === 'graveyard' || p.kind === 'ruin')
    .filter((_, i) => i % 2 === 0)
    .map(p => {
      const x = p.x / scale,
        z = p.z / scale;
      const target = tiles.reduce((a, b) =>
        Math.hypot(a.x - x, a.z - z) < Math.hypot(b.x - x, b.z - z) ? a : b,
      );
      return { x: x + 0.7, z: z + 0.45, yaw: Math.atan2(target.x - x, target.z - z) };
    });
  const haunting = buildCemeteryHaunting(anchors, cx, cz, reach);
  group.add(haunting.group);
  const positions = new Float32Array(wisps),
    baseline = positions.slice();
  const particles = new THREE.Points(
    new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(positions, 3)),
    new THREE.PointsMaterial({
      color: P.ghost,
      size: 0.1,
      transparent: true,
      opacity: 0.7,
      depthWrite: false,
    }),
  );
  particles.name = 'cemetery-fireflies';
  group.add(particles);
  let time = 0,
    disposed = false;
  return {
    group,
    placements,
    update(dt, reducedMotion = false): void {
      if (disposed || !group.visible || reducedMotion) return;
      time += Math.min(dt, 0.1);
      haunting.update(dt, reducedMotion);
      for (let i = 1; i < positions.length; i += 3)
        positions[i] = baseline[i] + Math.sin(time + i) * 0.22;
      particles.geometry.attributes['position'].needsUpdate = true;
    },
    dispose(): void {
      if (disposed) return;
      disposed = true;
      // The haunting owns its instance buffers; detach it before traversing the remaining static meshes.
      haunting.dispose();
      group.removeFromParent();
      group.traverse(object => {
        if (object instanceof THREE.Mesh || object instanceof THREE.Points) {
          const owned = object as THREE.Mesh<
            THREE.BufferGeometry,
            THREE.Material | THREE.Material[]
          >;
          owned.geometry.dispose();
          const materials = Array.isArray(owned.material) ? owned.material : [owned.material];
          materials.forEach(material => material.dispose());
        }
      });
      group.clear();
    },
  };
}
