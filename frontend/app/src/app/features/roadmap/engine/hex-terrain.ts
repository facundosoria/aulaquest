import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';
import { G } from '../domain/world-gen/auto-tiler';
import { key } from '../domain/world-gen/hex-math';
import { hexTerrainHeight, hexTerrainIndex } from '../domain/world-gen/hex-terrain-data';
import type { WorldLayout } from '../domain/world-gen/world-gen';
import { geometryBatchSignature } from './static-mesh-batching';
import type { Biome } from '../domain/world-gen/world-types';

export const HEX_TERRAIN_PALETTES: Record<
  Biome,
  { land: number; rock: number; path: number; garden: number }
> = {
  meadow: { land: 0x83a760, rock: 0x78836b, path: 0xcdbd98, garden: 0x709354 },
  desert: { land: 0xd7b879, rock: 0x94734d, path: 0xefe0b2, garden: 0xc89f65 },
  japan: { land: 0x8ba471, rock: 0x7e8974, path: 0xded5bf, garden: 0x779865 },
  snow: { land: 0xe4eef1, rock: 0x94afbd, path: 0xb7ced9, garden: 0xc6dce4 },
  lava: { land: 0x494449, rock: 0x302c32, path: 0x81716c, garden: 0x655451 },
  space: { land: 0x868b99, rock: 0x414958, path: 0xb5becb, garden: 0x606878 },
  zombie: { land: 0x5d634f, rock: 0x42483e, path: 0x959380, garden: 0x72805a },
  cemetery: { land: 0x5b6152, rock: 0x383d3c, path: 0x867e70, garden: 0x454d44 },
  cyberpunk: { land: 0x3a4a60, rock: 0x273647, path: 0x8ba4bd, garden: 0x46556d },
  pirate: { land: 0xcabf83, rock: 0x7a8064, path: 0x9c7950, garden: 0x8caa6a },
};

export interface BuiltHexTerrain {
  group: THREE.Group;
  dispose(): void;
}
export function organicGroundHeight(
  layout: WorldLayout | null,
  x: number,
  z: number,
  sx: number,
  sz: number,
): number {
  if (!layout?.terrain) return 0;
  const r = z / sz;
  return (hexTerrainHeight(layout.terrain, x / sx - r / 2, r) * sx) / 2;
}

/** Original beveled tile assets, instanced on terraces; roads retain their modular shapes on inclines. */
export async function buildHexTerrain(
  layout: WorldLayout,
  sx: number,
  sz: number,
  load: (model: string) => Promise<THREE.Group>,
  prepare: (
    group: THREE.Group,
    kind: 'land' | 'road' | 'water' | 'ice' | 'garden',
    model: string,
  ) => void,
): Promise<BuiltHexTerrain> {
  const terrain = layout.terrain;
  if (!terrain) throw new Error('Hex terrain data is required');
  const group = new THREE.Group();
  group.name = 'organic-hex-terrain';
  const surface = new THREE.Group();
  surface.name = 'city-walkable-surface';
  group.add(surface);
  const ownedGeometries = new Set<THREE.BufferGeometry>(),
    ownedMaterials = new Set<THREE.Material>();
  const instanceMeshes: THREE.InstancedMesh[] = [];
  let disposed = false;
  const dispose = (): void => {
    if (disposed) return;
    disposed = true;
    group.removeFromParent();
    instanceMeshes.forEach(m => m.dispose());
    ownedGeometries.forEach(g => g.dispose());
    ownedMaterials.forEach(m => m.dispose());
    group.clear();
  };
  try {
    const templates = new Map<string, THREE.Group>();
    const template = async (
      model: string,
      kind: 'land' | 'road' | 'water' | 'ice' | 'garden',
    ): Promise<THREE.Group> => {
      const k = `${model}:${kind}`,
        hit = templates.get(k);
      if (hit) return hit;
      const root = await load(model),
        original = new Set<THREE.Material>();
      root.traverse(o => {
        if ((o as THREE.Mesh).isMesh) {
          const m = (o as THREE.Mesh).material;
          for (const item of Array.isArray(m) ? m : [m]) original.add(item);
        }
      });
      prepare(root, kind, model);
      root.traverse(o => {
        if ((o as THREE.Mesh).isMesh) {
          const m = (o as THREE.Mesh).material;
          for (const item of Array.isArray(m) ? m : [m])
            if (!original.has(item)) ownedMaterials.add(item);
        }
      });
      templates.set(k, root);
      return root;
    };
    const grass = `${G}/tiles/base/hex_grass.gltf`,
      water = `${G}/tiles/base/hex_water.gltf`;
    const index = hexTerrainIndex(terrain),
      landBatches = new Map<
        string,
        { mesh: THREE.Mesh; matrices: THREE.Matrix4[]; colors: THREE.Color[]; water: boolean }
      >();
    const grassRoot = await template(grass, 'land');
    const baseBounds = new THREE.Box3().setFromObject(grassRoot);
    const pillarGeometry = new THREE.CylinderGeometry(
      (sx / Math.sqrt(3)) * 0.985,
      (sx / Math.sqrt(3)) * 0.985,
      1,
      6,
    );
    const pillarMaterial = new THREE.MeshStandardMaterial({
      color: HEX_TERRAIN_PALETTES[terrain.style].rock,
      roughness: 1,
      flatShading: true,
    });
    ownedGeometries.add(pillarGeometry);
    ownedMaterials.add(pillarMaterial);
    const walk = [...layout.tiles, ...layout.roads],
      pillars = new THREE.InstancedMesh(pillarGeometry, pillarMaterial, walk.length);
    pillars.name = 'hex-terrace-foundations';
    pillars.receiveShadow = true;
    instanceMeshes.push(pillars);
    const matrix = new THREE.Matrix4();
    for (const [p, i] of walk.map((p, i) => [p, i] as const)) {
      const cell = index.get(key(p.q, p.r))!,
        e = (cell.elevation * sx) / 2,
        bottom = Math.min(-0.75, baseBounds.min.y - 0.15);
      const top = e + baseBounds.min.y - 0.025,
        h = Math.max(0.01, top - bottom);
      matrix.makeScale(1, h, 1).setPosition(sx * (p.q + p.r / 2), bottom + h / 2, sz * p.r);
      pillars.setMatrixAt(i, matrix);
    }
    group.add(pillars);
    for (const cell of terrain.cells) {
      if (layout.roads.some(r => r.q === cell.q && r.r === cell.r)) continue;
      const kind = cell.surface === 'land' ? 'land' : cell.surface;
      const model = kind === 'water' ? water : grass,
        root = (await template(model, kind)).clone(true);
      root.position.set(
        sx * (cell.q + cell.r / 2),
        (cell.elevation * sx) / 2 - (kind === 'water' ? 0.15 : 0),
        sz * cell.r,
      );
      root.updateMatrixWorld(true);
      root.traverse(o => {
        if (!(o instanceof THREE.Mesh)) return;
        const mesh = o as THREE.Mesh;
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
        const batchKey = `${mesh.geometry.uuid}:${materials.map(m => m.uuid).join(':')}:${kind}`;
        const batch = landBatches.get(batchKey) ?? {
          mesh,
          matrices: [],
          colors: [],
          water: kind === 'water',
        };
        batch.matrices.push(mesh.matrixWorld.clone());
        batch.colors.push(
          new THREE.Color().setScalar(0.96 + (Math.abs(cell.q * 7 + cell.r * 11) % 7) * 0.012),
        );
        landBatches.set(batchKey, batch);
      });
    }
    for (const batch of landBatches.values()) {
      const mesh = new THREE.InstancedMesh(
        batch.mesh.geometry,
        batch.mesh.material,
        batch.matrices.length,
      );
      batch.matrices.forEach((m, i) => {
        mesh.setMatrixAt(i, m);
        mesh.setColorAt(i, batch.colors[i]);
      });
      mesh.name = 'original-hex-tiles';
      mesh.userData['oceanWaterTile'] = batch.water;
      mesh.receiveShadow = true;
      instanceMeshes.push(mesh);
      (batch.water ? group : surface).add(mesh);
    }
    const roadBatches = new Map<
      string,
      { material: THREE.Material | THREE.Material[]; geometries: THREE.BufferGeometry[] }
    >();
    for (const p of layout.roads) {
      const root = (await template(p.model, 'road')).clone(true);
      root.position.set(sx * (p.q + p.r / 2), 0, sz * p.r);
      root.rotation.y = p.rotY;
      root.updateMatrixWorld(true);
      root.traverse(o => {
        if (!(o instanceof THREE.Mesh)) return;
        const mesh = o as THREE.Mesh;
        const geometry = mesh.geometry.clone().applyMatrix4(mesh.matrixWorld),
          position = geometry.getAttribute('position');
        for (let i = 0; i < position.count; i++) {
          const x = position.getX(i),
            z = position.getZ(i);
          position.setY(i, position.getY(i) + organicGroundHeight(layout, x, z, sx, sz));
        }
        geometry.computeVertexNormals();
        const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material],
          k = materials.map(m => m.uuid).join(':') + geometryBatchSignature(geometry);
        const batch = roadBatches.get(k) ?? { material: mesh.material, geometries: [] };
        batch.geometries.push(geometry);
        roadBatches.set(k, batch);
      });
    }
    for (const batch of roadBatches.values()) {
      const merged = mergeGeometries(batch.geometries, false);
      if (!merged) throw new Error('Incompatible road geometry');
      batch.geometries.forEach(g => g.dispose());
      ownedGeometries.add(merged);
      const mesh = new THREE.Mesh(merged, batch.material);
      mesh.name = 'original-hex-roads';
      mesh.receiveShadow = true;
      surface.add(mesh);
    }
    if (terrain.entrances?.length) {
      // Street pieces end at the hex border. Continue their stripe beneath the doorway,
      // without replacing the building's grass tile or adding its lot to navigation roads.
      const vertices: number[] = [],
        indices: number[] = [];
      const segments = 8,
        halfWidth = sx * 0.1;
      for (const { from, to, via = [] } of terrain.entrances) {
        const points = [from, ...via, to].map(
          p => new THREE.Vector2(sx * (p.q + p.r / 2), sz * p.r),
        );
        points[0].lerp(points[1], 0.45);
        const sides = points.map((p, i) => {
          const before = p
            .clone()
            .sub(points[Math.max(0, i - 1)])
            .normalize();
          const after = points[Math.min(points.length - 1, i + 1)].clone().sub(p).normalize();
          if (!i) before.copy(after);
          if (i === points.length - 1) after.copy(before);
          const n0 = new THREE.Vector2(-before.y, before.x),
            n1 = new THREE.Vector2(-after.y, after.x);
          const side = n0.clone().add(n1).normalize();
          return side.multiplyScalar(halfWidth / Math.max(0.5, side.dot(n0)));
        });
        for (let segment = 0; segment < points.length - 1; segment++) {
          const start = vertices.length / 3;
          for (let step = 0; step <= segments; step++) {
            const t = step / segments;
            const p = points[segment].clone().lerp(points[segment + 1], t);
            const offset = sides[segment].clone().lerp(sides[segment + 1], t);
            for (const side of [1, -1]) {
              const wx = p.x + offset.x * side,
                wz = p.y + offset.y * side;
              vertices.push(wx, organicGroundHeight(layout, wx, wz, sx, sz) + 0.015, wz);
            }
            if (step < segments) {
              const i = start + step * 2;
              indices.push(i, i + 2, i + 1, i + 1, i + 2, i + 3);
            }
          }
        }
      }
      const geometry = new THREE.BufferGeometry();
      geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
      geometry.setIndex(indices);
      geometry.computeVertexNormals();
      const material = new THREE.MeshStandardMaterial({
        color: HEX_TERRAIN_PALETTES[terrain.style].path,
        roughness: 1,
        polygonOffset: true,
        polygonOffsetFactor: -1,
        polygonOffsetUnits: -1,
      });
      const mesh = new THREE.Mesh(geometry, material);
      mesh.name = 'organic-building-approaches';
      mesh.receiveShadow = true;
      surface.add(mesh);
      ownedGeometries.add(geometry);
      ownedMaterials.add(material);
    }
    const stepGeometry = new THREE.BoxGeometry(1, 1, 1),
      stepMaterial = new THREE.MeshStandardMaterial({
        color: HEX_TERRAIN_PALETTES[terrain.style].path,
        roughness: 1,
      });
    ownedGeometries.add(stepGeometry);
    ownedMaterials.add(stepMaterial);
    const stairs = new THREE.InstancedMesh(stepGeometry, stepMaterial, terrain.stairs.length * 4);
    stairs.name = 'organic-hex-stairs';
    stairs.receiveShadow = true;
    instanceMeshes.push(stairs);
    for (const [edge, i] of terrain.stairs.map((p, i) => [p, i] as const)) {
      let a = index.get(key(edge.from.q, edge.from.r))!,
        b = index.get(key(edge.to.q, edge.to.r))!;
      if (a.elevation > b.elevation) [a, b] = [b, a];
      const ax = sx * (a.q + a.r / 2),
        az = sz * a.r,
        bx = sx * (b.q + b.r / 2),
        bz = sz * b.r,
        length = Math.hypot(bx - ax, bz - az),
        ux = (bx - ax) / length,
        uz = (bz - az) / length;
      const rotation = new THREE.Quaternion().setFromAxisAngle(
        new THREE.Vector3(0, 1, 0),
        Math.atan2(ux, uz),
      );
      for (let j = 0; j < 4; j++) {
        const along = ((-0.54 + j * 0.36) * sx) / 2,
          x = (ax + bx) / 2 + ux * along,
          z = (az + bz) / 2 + uz * along,
          h = (Math.abs(b.elevation - a.elevation) * sx) / 8 + 0.035;
        const y = ((a.elevation + ((b.elevation - a.elevation) * (j + 1)) / 4) * sx) / 2;
        matrix.compose(
          new THREE.Vector3(x, y - h / 2 + 0.025, z),
          rotation,
          new THREE.Vector3(sx * 0.72, h, sx * 0.18),
        );
        stairs.setMatrixAt(i * 4 + j, matrix);
      }
    }
    surface.add(stairs);
    return { group, dispose };
  } catch (error) {
    dispose();
    throw error;
  }
}
