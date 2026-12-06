import * as THREE from 'three';

import { NB } from '../domain/world-gen/hex-math';
import { CYBER_NEON } from '../domain/world-gen/cyberpunk-kit';
import type { WorldLayout } from '../domain/world-gen/world-gen';
import { buildCyberpunkRoadLighting, type CyberpunkRoadLighting } from './cyberpunk-road-lighting';

/** What the neon trim needs from the world service (kept as a plain bag to avoid a circular import). */
export interface NeonContext {
  scene: THREE.Scene;
  layout: WorldLayout;
  /** Tile (q, r) to world (x, z). */
  ax: (q: number, r: number) => [number, number];
  /** Hex radius in world units. */
  radius: number;
  /** Height of the tile top. */
  tileTop: number;
  groundHeight?: (x: number, z: number) => number;
}

export interface NeonResult {
  roadLighting?: CyberpunkRoadLighting;
  /** Halo materials: the engine pulses their opacity every frame. */
  glow: THREE.MeshBasicMaterial[];
  /** Everything added to the scene, to dispose on destroy. */
  objs: (THREE.InstancedMesh | THREE.LineSegments)[];
}

interface Seg {
  height: number;
  ax: number;
  az: number;
  bx: number;
  bz: number;
}

/**
 * Cyberpunk neon trim on the hex borders only: a fine tube on the rim of the walkable land
 * (grass, islets and road hexes) and a dim line on the edges shared by two land hexes.
 */
export function buildNeonOutlines(c: NeonContext): NeonResult {
  const out: NeonResult = { glow: [], objs: [] };
  const y = c.tileTop + 0.04;
  const R = c.radius * 0.97;
  const corners = Array.from({ length: 6 }, (_, k) => {
    const a = ((30 + 60 * k) * Math.PI) / 180;
    return [R * Math.cos(a), R * Math.sin(a)] as const;
  });

  // Edge of a hex facing a neighbour: the corner pair whose midpoint is closest to it.
  const edgeToward = (dx: number, dz: number): readonly [number, number] => {
    let best = 0;
    let bestD = Infinity;
    for (let k = 0; k < 6; k++) {
      const [ax, az] = corners[k];
      const [bx, bz] = corners[(k + 1) % 6];
      const d = Math.hypot((ax + bx) / 2 - dx / 2, (az + bz) / 2 - dz / 2);
      if (d < bestD) {
        bestD = d;
        best = k;
      }
    }
    return [best, (best + 1) % 6];
  };

  const land = [...c.layout.tiles, ...c.layout.islets, ...c.layout.roads];
  const landKeys = new Set(land.map(t => `${t.q},${t.r}`));
  const rim: Seg[] = [];
  const gridPts: number[] = [];
  const seen = new Set<string>();
  for (const t of land) {
    const [cx, cz] = c.ax(t.q, t.r);
    for (const [dq, dr] of NB) {
      const [nx, nz] = c.ax(t.q + dq, t.r + dr);
      const [i, j] = edgeToward(nx - cx, nz - cz);
      const seg: Seg = {
        height: c.groundHeight?.(cx, cz) ?? 0,
        ax: cx + corners[i][0],
        az: cz + corners[i][1],
        bx: cx + corners[j][0],
        bz: cz + corners[j][1],
      };
      if (!landKeys.has(`${t.q + dq},${t.r + dr}`)) {
        rim.push(seg);
        continue;
      }
      const k = `${Math.round((seg.ax + seg.bx) * 20)},${Math.round((seg.az + seg.bz) * 20)}`;
      if (seen.has(k)) continue;
      seen.add(k);
      gridPts.push(seg.ax, y + seg.height, seg.az, seg.bx, y + seg.height, seg.bz);
    }
  }
  if (rim.length) tubes(c, out, rim, y + 0.02, 0.016);
  if (gridPts.length) {
    const geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.Float32BufferAttribute(gridPts, 3));
    const grid = new THREE.LineSegments(
      geo,
      new THREE.LineBasicMaterial({ color: CYBER_NEON.grid, transparent: true, opacity: 0.28 }),
    );
    c.scene.add(grid);
    out.objs.push(grid);
  }
  if (c.layout.roads.length) {
    out.roadLighting = buildCyberpunkRoadLighting(c);
    c.scene.add(out.roadLighting.group);
  }
  return out;
}

/** One instanced tube per segment (core + additive halo), colours cycling the neon palette. */
function tubes(c: NeonContext, out: NeonResult, segs: Seg[], y: number, radius: number): void {
  const up = new THREE.Vector3(0, 1, 0);
  const make = (r: number, mat: THREE.MeshBasicMaterial): void => {
    const mesh = new THREE.InstancedMesh(
      new THREE.CylinderGeometry(1, 1, 1, 6, 1, true),
      mat,
      segs.length,
    );
    const m = new THREE.Matrix4();
    const q = new THREE.Quaternion();
    segs.forEach((s, i) => {
      const dir = new THREE.Vector3(s.bx - s.ax, 0, s.bz - s.az);
      const len = dir.length();
      q.setFromUnitVectors(up, dir.normalize());
      m.compose(
        new THREE.Vector3((s.ax + s.bx) / 2, y + s.height, (s.az + s.bz) / 2),
        q,
        new THREE.Vector3(r, len + r, r),
      );
      mesh.setMatrixAt(i, m);
      mesh.setColorAt(i, new THREE.Color(CYBER_NEON.tubes[i % CYBER_NEON.tubes.length]));
    });
    mesh.frustumCulled = false;
    c.scene.add(mesh);
    out.objs.push(mesh);
  };
  make(radius, new THREE.MeshBasicMaterial({ color: 0xffffff }));
  const glow = new THREE.MeshBasicMaterial({
    color: 0xffffff,
    transparent: true,
    opacity: 0.14,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
  });
  make(radius * 2.2, glow);
  out.glow.push(glow);
}
