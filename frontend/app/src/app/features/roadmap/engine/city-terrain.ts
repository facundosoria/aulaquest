import * as THREE from 'three';
import { cityHeight } from '../domain/world-gen/city-world';
import type { WorldLayout, Biome } from '../domain/world-gen/world-gen';

const GROUND: Record<Biome, number> = {
  meadow: 0x80a767,
  japan: 0x829b65,
  pirate: 0xcbbd86,
  desert: 0xcdb27b,
  snow: 0xdce8eb,
  lava: 0x514b47,
  space: 0x87909d,
  zombie: 0x697564,
  cemetery: 0x577163,
  cyberpunk: 0x41465e,
};
const PATH: Record<Biome, number> = {
  meadow: 0xd1bc94,
  japan: 0xded8c5,
  pirate: 0xe1d2a6,
  desert: 0xe0c79c,
  snow: 0xb9d8df,
  lava: 0xa3907f,
  space: 0xb5c3d4,
  zombie: 0x929386,
  cemetery: 0xa1a699,
  cyberpunk: 0x78a2b8,
};

export function cityGroundHeight(
  layout: WorldLayout | null,
  x: number,
  z: number,
  sx: number,
  sz: number,
): number {
  if (!layout?.city) return 0;
  const rf = z / sz,
    qf = x / sx - rf / 2,
    yf = -qf - rf;
  let q = Math.round(qf),
    r = Math.round(rf);
  const cy = Math.round(yf);
  if (Math.abs(q - qf) > Math.abs(cy - yf) && Math.abs(q - qf) > Math.abs(r - rf)) q = -cy - r;
  else if (Math.abs(cy - yf) <= Math.abs(r - rf)) r = -q - cy;
  const cx = sx * (q + r / 2),
    cz = sz * r,
    dx = x - cx,
    dz = z - cz;
  const side = ((Math.floor((Math.atan2(dz, dx) - Math.PI / 6) / (Math.PI / 3)) % 6) + 6) % 6;
  const a = (side * Math.PI) / 3 + Math.PI / 6,
    b = ((side + 1) * Math.PI) / 3 + Math.PI / 6;
  const ax = (Math.cos(a) * sx) / Math.sqrt(3),
    az = (Math.sin(a) * sx) / Math.sqrt(3);
  const bx = (Math.cos(b) * sx) / Math.sqrt(3),
    bz = (Math.sin(b) * sx) / Math.sqrt(3);
  const det = ax * bz - az * bx,
    wa = (dx * bz - dz * bx) / det,
    wb = (ax * dz - az * dx) / det;
  const raw = (px: number, pz: number): number =>
    (cityHeight(px / sx - pz / sz / 2, pz / sz) * sx) / 2;
  // Match the rendered triangle, including its sloped edge, rather than the ideal terrace profile.
  return (
    ((1 - wa - wb) * cityHeight(q, r) * sx) / 2 +
    wa * raw(cx + ax, cz + az) +
    wb * raw(cx + bx, cz + bz)
  );
}

/** Batched continuous land: grass around the streets, exposed rock sides and traversable ramps. */
export function buildCityTerrain(layout: WorldLayout, sx: number, sz: number): THREE.Group {
  const group = new THREE.Group();
  group.name = 'continuous-city-terrain';
  const tiles = [...layout.tiles, ...layout.roads],
    roads = new Set(layout.roads.map(p => `${p.q},${p.r}`));
  const points: number[] = [],
    colors: number[] = [],
    walls: number[] = [],
    tint = new THREE.Color();
  const height = (x: number, z: number): number => cityGroundHeight(layout, x, z, sx, sz);
  for (const t of tiles) {
    const x = sx * (t.q + t.r / 2),
      z = sz * t.r;
    tint.setHex(roads.has(`${t.q},${t.r}`) ? PATH[layout.biome] : GROUND[layout.biome]);
    if (!roads.has(`${t.q},${t.r}`))
      tint.multiplyScalar(0.96 + (Math.abs(t.q * 7 + t.r * 13) % 9) / 100);
    for (let side = 0; side < 6; side++) {
      const a = (side * Math.PI) / 3 + Math.PI / 6,
        b = ((side + 1) * Math.PI) / 3 + Math.PI / 6;
      for (const [px, pz] of [
        [x, z],
        [x + (Math.cos(a) * sx) / Math.sqrt(3), z + (Math.sin(a) * sx) / Math.sqrt(3)],
        [x + (Math.cos(b) * sx) / Math.sqrt(3), z + (Math.sin(b) * sx) / Math.sqrt(3)],
      ]) {
        points.push(px, cityGroundHeight(layout, px, pz, sx, sz) + 0.015, pz);
        colors.push(tint.r, tint.g, tint.b);
      }
      // Rock walls end at the actual surface; a flat cylinder cap protrudes through sloped streets.
      const ax = x + (Math.cos(a) * sx) / Math.sqrt(3),
        az = z + (Math.sin(a) * sx) / Math.sqrt(3);
      const bx = x + (Math.cos(b) * sx) / Math.sqrt(3),
        bz = z + (Math.sin(b) * sx) / Math.sqrt(3),
        bottom = -sx * 0.7;
      walls.push(
        ax,
        height(ax, az),
        az,
        ax,
        bottom,
        az,
        bx,
        height(bx, bz),
        bz,
        bx,
        height(bx, bz),
        bz,
        ax,
        bottom,
        az,
        bx,
        bottom,
        bz,
      );
    }
  }
  const geometry = new THREE.BufferGeometry();
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(points, 3));
  geometry.setAttribute('color', new THREE.Float32BufferAttribute(colors, 3));
  geometry.computeVertexNormals();
  const top = new THREE.Mesh(
    geometry,
    new THREE.MeshStandardMaterial({
      vertexColors: true,
      roughness: 1,
      flatShading: true,
      side: THREE.DoubleSide,
    }),
  );
  const rockGeometry = new THREE.BufferGeometry();
  rockGeometry.setAttribute('position', new THREE.Float32BufferAttribute(walls, 3));
  rockGeometry.computeVertexNormals();
  const bases = new THREE.Mesh(
    rockGeometry,
    new THREE.MeshStandardMaterial({
      color: new THREE.Color(GROUND[layout.biome]).multiplyScalar(0.65),
      flatShading: true,
      roughness: 1,
      side: THREE.DoubleSide,
    }),
  );
  top.name = 'city-walkable-surface';
  top.receiveShadow = true;
  bases.receiveShadow = true;
  bases.name = 'city-rock-foundations';
  group.add(bases, top);
  const steps: THREE.Matrix4[] = [];
  const rotation = new THREE.Quaternion().setFromAxisAngle(
    new THREE.Vector3(0, 1, 0),
    Math.atan2(sx / 2, sz),
  );
  for (const tile of layout.roads) {
    const x = sx * (tile.q + tile.r / 2),
      z = sz * tile.r;
    if (Math.abs(height(x + sx / 8, z + sz / 4) - height(x - sx / 8, z - sz / 4)) < sx * 0.05)
      continue;
    for (let i = 0; i < 4; i++) {
      const r = tile.r + (i - 1.5) / 4,
        px = sx * (tile.q + r / 2),
        pz = sz * r;
      steps.push(
        new THREE.Matrix4().compose(
          new THREE.Vector3(px, height(px, pz) + 0.025, pz),
          rotation,
          new THREE.Vector3(sx * 0.75, sx * 0.065, sx * 0.25),
        ),
      );
    }
  }
  if (steps.length) {
    const stairs = new THREE.InstancedMesh(
      new THREE.BoxGeometry(1, 1, 1),
      new THREE.MeshStandardMaterial({ color: PATH[layout.biome], roughness: 1 }),
      steps.length,
    );
    steps.forEach((matrix, i) => stairs.setMatrixAt(i, matrix));
    stairs.name = 'city-stairs';
    stairs.receiveShadow = true;
    group.add(stairs);
  }
  return group;
}
