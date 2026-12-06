import * as THREE from 'three';

import type { WorldLayout } from '../domain/world-gen/world-gen';
import { worldFootprint } from './world-footprint';

export interface SkylineContext {
  scene: THREE.Scene;
  layout: WorldLayout;
  /** Tile (q, r) to world (x, z). */
  ax: (q: number, r: number) => [number, number];
  /** Soft round puff used for the cloud sprites. */
  cloudTexture: THREE.Texture;
}

export interface Skyline {
  clouds: THREE.Sprite[];
  /** Everything added to the scene, to dispose on destroy. */
  objs: THREE.Object3D[];
  /** The silhouette skyscrapers instanced mesh. */
  shell?: THREE.InstancedMesh;
}

const CLOUD_TINTS = [0x6d28d9, 0x3b82f6, 0x8b5cf6, 0x1d4ed8, 0xc026d3];
const RIM_CLOUD_TINTS = [
  0x6d28d9, 0x3b82f6, 0x8b5cf6, 0xc026d3, 0xa855f7, 0x60a5fa, 0x00e5ff, 0xff2bd6, 0x38bdf8,
  0x818cf8,
];
const FACADE_TINTS = [0x00e5ff, 0xa855f7, 0x4389ff, 0xff2bd6];
const SHELL_TINTS = [0x171b37, 0x1a1737, 0x101b34, 0x19152d];

interface BoxInstance {
  x: number;
  y: number;
  z: number;
  w: number;
  h: number;
  d: number;
  color: number;
}

function addInstances(
  instances: BoxInstance[],
  material: THREE.Material,
  parent: THREE.Object3D,
): THREE.InstancedMesh {
  const mesh = new THREE.InstancedMesh(new THREE.BoxGeometry(1, 1, 1), material, instances.length);
  const matrix = new THREE.Matrix4();
  const color = new THREE.Color();
  for (let index = 0; index < instances.length; index++) {
    const box = instances[index];
    matrix.makeScale(box.w, box.h, box.d);
    matrix.setPosition(box.x, box.y, box.z);
    mesh.setMatrixAt(index, matrix);
    mesh.setColorAt(index, color.setHex(box.color));
  }
  mesh.instanceMatrix.needsUpdate = true;
  if (mesh.instanceColor) mesh.instanceColor.needsUpdate = true;
  mesh.castShadow = false;
  mesh.receiveShadow = false;
  mesh.frustumCulled = false;
  parent.add(mesh);
  return mesh;
}

// ponytail: tiny seeded generator so the skyline is the same on every visit to a section.
function seeded(seed: number): () => number {
  let s = seed >>> 0 || 1;
  return () => {
    s = (Math.imul(s, 1664525) + 1013904223) >>> 0;
    return s / 4294967296;
  };
}

/**
 * The world seen from the top of a super tall tower:
 * - A sea of violet/blue clouds far below the island (y -3.5..-7.5)
 * - A dense ring of soft, lighter cloud banks hugging the island borders (y -3..+0.3)
 * - Subtle low-opacity wisps near the rim rising to y +2..+4
 * - Far-off skyscrapers (lit windows, neon crowns) rising out of the cloud sea
 */
export function buildSkyline(c: SkylineContext): Skyline {
  const out: Skyline = { clouds: [], objs: [] };
  const rand = seeded(c.layout.tiles.length * 7919 + c.layout.roads.length);

  const pts = [...c.layout.tiles, ...c.layout.islets, ...c.layout.ridge].map(t => c.ax(t.q, t.r));
  const cx = pts.reduce((n, p) => n + p[0], 0) / pts.length;
  const cz = pts.reduce((n, p) => n + p[1], 0) / pts.length;
  const reach = Math.max(...pts.map(p => Math.hypot(p[0] - cx, p[1] - cz)));
  const footprint = worldFootprint(pts.map(([x, z]) => ({ x, z, radius: 1.6 })));
  const long =
    Math.max(footprint.maxX - footprint.minX, footprint.maxZ - footprint.minZ) >
    2.5 * Math.max(1, Math.min(footprint.maxX - footprint.minX, footprint.maxZ - footprint.minZ));
  const rim = long ? footprint.anchors(4, 12) : null;
  const silhouettesAt = long ? footprint.anchors(14, 18, 8) : null;

  // 1. Cloud sea below the island
  const seaClouds = 70;
  for (let i = 0; i < seaClouds; i++) {
    const a = rand() * Math.PI * 2;
    const r = reach * 0.25 + rand() * (reach + 70);
    const mat = new THREE.SpriteMaterial({
      map: c.cloudTexture,
      color: CLOUD_TINTS[Math.floor(rand() * CLOUD_TINTS.length)],
      transparent: true,
      opacity: 0.3 + rand() * 0.25,
      depthWrite: false,
      rotation: rand() * Math.PI * 2,
    });
    const s = new THREE.Sprite(mat);
    const w = 16 + rand() * 20;
    s.scale.set(w, w * (0.3 + rand() * 0.25), 1);
    s.position.set(cx + Math.cos(a) * r, -3.5 - rand() * 4, cz + Math.sin(a) * r);
    s.userData = { bx: s.position.x, bz: s.position.z, ph: rand() * 6.28 };
    c.scene.add(s);
    out.clouds.push(s);
    out.objs.push(s);
  }

  // 2. Dense ring of larger, softer, lighter cloud banks hugging the island borders
  const borderBanks = rim?.length ?? 50;
  for (let i = 0; i < borderBanks; i++) {
    const a = (i / borderBanks) * Math.PI * 2 + (rand() - 0.5) * 0.35;
    const r = reach + 2 + rand() * 12;
    const mat = new THREE.SpriteMaterial({
      map: c.cloudTexture,
      color: RIM_CLOUD_TINTS[Math.floor(rand() * RIM_CLOUD_TINTS.length)],
      transparent: true,
      opacity: 0.25 + rand() * 0.25,
      depthWrite: false,
      rotation: rand() * Math.PI * 2,
    });
    const s = new THREE.Sprite(mat);
    const w = 24 + rand() * 18;
    s.scale.set(w, w * (0.28 + rand() * 0.2), 1);
    s.position.set(
      rim?.[i].x ?? cx + Math.cos(a) * r,
      -3 + rand() * 3.3,
      rim?.[i].z ?? cz + Math.sin(a) * r,
    );
    s.userData = {
      bx: s.position.x,
      bz: s.position.z,
      ph: rand() * 6.28,
      amp: 3.2 + rand() * 1.5,
    };
    c.scene.add(s);
    out.clouds.push(s);
    out.objs.push(s);
  }

  // 3. Subtle wisps rising near the rim, kept low-opacity so the playable map stays clear
  const wisps = 15;
  for (let i = 0; i < wisps; i++) {
    const a = rand() * Math.PI * 2;
    const r = reach + 1 + rand() * 4;
    const mat = new THREE.SpriteMaterial({
      map: c.cloudTexture,
      color: RIM_CLOUD_TINTS[Math.floor(rand() * RIM_CLOUD_TINTS.length)],
      transparent: true,
      opacity: 0.15 + rand() * 0.15,
      depthWrite: false,
      rotation: rand() * Math.PI * 2,
    });
    const s = new THREE.Sprite(mat);
    const w = 12 + rand() * 10;
    s.scale.set(w, w * (0.3 + rand() * 0.2), 1);
    s.position.set(cx + Math.cos(a) * r, 2 + rand() * 2, cz + Math.sin(a) * r);
    s.userData = {
      bx: s.position.x,
      bz: s.position.z,
      ph: rand() * 6.28,
      amp: 3.5 + rand() * 1.5,
    };
    c.scene.add(s);
    out.clouds.push(s);
    out.objs.push(s);
  }

  // 4. Stepped silhouettes remain scenery; all luminous details follow the cloud FX toggle.
  const shells: BoxInstance[] = [];
  const facade: BoxInstance[] = [];
  const towers = silhouettesAt?.length ?? 30;
  for (let i = 0; i < towers; i++) {
    const a = (i / towers) * Math.PI * 2 + (rand() - 0.5) * 0.2;
    const distant = i % 3 === 0;
    const r = reach + (distant ? 42 : 15) + rand() * (distant ? 28 : 26);
    const w = (distant ? 4.1 : 5.2) + rand() * 3.1;
    const d = w * (0.78 + rand() * 0.3);
    const h = (distant ? 30 : 37) + rand() * (distant ? 17 : 22);
    const base = -12 - rand() * 5;
    const x = silhouettesAt?.[i].x ?? cx + Math.cos(a) * r;
    const z = silhouettesAt?.[i].z ?? cz + Math.sin(a) * r;
    const tint = FACADE_TINTS[i % FACADE_TINTS.length];
    const shell = SHELL_TINTS[(i + (distant ? 2 : 0)) % SHELL_TINTS.length];
    let level = base;
    for (let tier = 0; tier < 3; tier++) {
      const tierHeight = h * [0.48, 0.32, 0.2][tier];
      const width = w * [1, 0.76, 0.53][tier];
      const depth = d * [1, 0.79, 0.56][tier];
      const offsetX = tier === 1 ? w * (i % 2 ? 0.08 : -0.08) : 0;
      const y = level + tierHeight / 2;
      shells.push({ x: x + offsetX, y, z, w: width, h: tierHeight, d: depth, color: shell });

      // Paired vertical window bays repeat through the setbacks, rather than floating in space.
      const floors = Math.max(3, Math.floor(tierHeight / 2.5));
      for (let floor = 0; floor < floors; floor++) {
        if ((floor + i + tier) % 7 === 0) continue;
        const windowY = level + ((floor + 0.5) * tierHeight) / floors;
        const windowColor = (floor + i) % 5 === 0 ? 0xb7d8ff : tint;
        for (const side of [-1, 1]) {
          for (const bay of [-1, 1]) {
            facade.push({
              x: x + offsetX + bay * width * 0.2,
              y: windowY,
              z: z + side * (depth / 2 + 0.045),
              w: width * 0.15,
              h: Math.min(0.66, (tierHeight / floors) * 0.35),
              d: 0.055,
              color: windowColor,
            });
            facade.push({
              x: x + offsetX + side * (width / 2 + 0.045),
              y: windowY,
              z: z + bay * depth * 0.2,
              w: 0.055,
              h: Math.min(0.66, (tierHeight / floors) * 0.35),
              d: depth * 0.15,
              color: windowColor,
            });
          }
        }
      }
      // Each setback has a luminous cornice flush with the facade.
      const ledgeY = level + tierHeight + 0.08;
      for (const side of [-1, 1]) {
        facade.push({
          x: x + offsetX,
          y: ledgeY,
          z: z + (side * depth) / 2,
          w: width + 0.2,
          h: 0.16,
          d: 0.11,
          color: tint,
        });
        facade.push({
          x: x + offsetX + (side * width) / 2,
          y: ledgeY,
          z,
          w: 0.11,
          h: 0.16,
          d: depth + 0.2,
          color: tint,
        });
      }
      level += tierHeight;
    }
    // A recessed roof and twin architectural fins make the crown legible in silhouette.
    const crownWidth = w * 0.53;
    const crownDepth = d * 0.56;
    shells.push({
      x,
      y: level + 0.45,
      z,
      w: crownWidth * 0.72,
      h: 0.9,
      d: crownDepth * 0.72,
      color: shell,
    });
    const finHeight = 2.4 + (i % 4) * 0.45;
    for (const side of [-1, 1]) {
      const finX = x + side * crownWidth * 0.3;
      shells.push({
        x: finX,
        y: level + finHeight / 2,
        z,
        w: 0.38,
        h: finHeight,
        d: crownDepth * 0.75,
        color: shell,
      });
      facade.push({
        x: finX,
        y: level + finHeight,
        z,
        w: 0.5,
        h: 0.16,
        d: crownDepth * 0.8,
        color: tint,
      });
    }
  }
  const silhouettes = addInstances(
    shells,
    new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: 0.9 }),
    c.scene,
  );
  out.objs.push(silhouettes);
  out.shell = silhouettes;

  // The service already toggles skylineClouds. A non-rendered sprite is the static FX root;
  // amp=0 keeps its children fixed when driftClouds updates ordinary cloud sprites.
  const fxRoot = new THREE.Sprite(new THREE.SpriteMaterial({ visible: false }));
  fxRoot.userData = { bx: 0, bz: 0, ph: 0, amp: 0, skylineFxRoot: true };
  addInstances(facade, new THREE.MeshBasicMaterial({ color: 0xffffff, toneMapped: false }), fxRoot);
  c.scene.add(fxRoot);
  out.clouds.push(fxRoot);
  out.objs.push(fxRoot);
  return out;
}

/** Slow sideways drift of the cloud sea and border clouds. */
export function driftClouds(clouds: THREE.Sprite[], t: number): void {
  for (const s of clouds) {
    const u = s.userData as { bx: number; bz: number; ph: number; amp?: number };
    const amp = u.amp ?? 3;
    s.position.x = u.bx + Math.sin(t * 0.07 + u.ph) * amp;
    s.position.z = u.bz + Math.cos(t * 0.05 + u.ph) * amp;
  }
}
