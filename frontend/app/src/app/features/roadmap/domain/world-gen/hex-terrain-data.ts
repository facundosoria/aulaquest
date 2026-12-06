import { NB, dd, key, type TileRef } from './hex-math';
import type { Biome } from './world-types';

export type OrganicBiome = Biome;
export interface HexTerrainCell extends TileRef {
  elevation: number;
  surface: 'land' | 'garden' | 'ice' | 'water';
}
export interface HexTerrainData {
  seed: string;
  style: OrganicBiome;
  cells: HexTerrainCell[];
  stairs: { from: TileRef; to: TileRef }[];
  /** Visual access from a street socket to a building lot; lots stay outside the street graph. */
  entrances?: { from: TileRef; to: TileRef; via?: TileRef[] }[];
  scenes: { id: string; kind: string; center: TileRef; radius: number }[];
}

const indexes = new WeakMap<HexTerrainData, Map<string, HexTerrainCell>>();
const edges = new WeakMap<HexTerrainData, Map<string, HexTerrainData['stairs']>>();
export function hexTerrainIndex(terrain: HexTerrainData): ReadonlyMap<string, HexTerrainCell> {
  let index = indexes.get(terrain);
  if (!index) {
    index = new Map(terrain.cells.map(t => [key(t.q, t.r), t]));
    indexes.set(terrain, index);
  }
  return index;
}
export function roundHex(qf: number, rf: number): TileRef {
  let q = Math.round(qf),
    r = Math.round(rf);
  const yf = -qf - rf,
    y = Math.round(yf);
  if (Math.abs(q - qf) > Math.abs(y - yf) && Math.abs(q - qf) > Math.abs(r - rf)) q = -y - r;
  else if (Math.abs(y - yf) <= Math.abs(r - rf)) r = -q - y;
  return { q, r };
}
export function hexTerrainCanStep(terrain: HexTerrainData, a: TileRef, b: TileRef): boolean {
  const cells = hexTerrainIndex(terrain),
    from = cells.get(key(a.q, a.r)),
    to = cells.get(key(b.q, b.r));
  return (
    !!from &&
    !!to &&
    from.surface !== 'water' &&
    to.surface !== 'water' &&
    dd(a, b) === 1 &&
    Math.abs(from.elevation - to.elevation) <= 0.55
  );
}

/** The same short transition profile drives the original road meshes, steps and actors. */
export function hexTerrainHeight(terrain: HexTerrainData, q: number, r: number): number {
  const index = hexTerrainIndex(terrain),
    tile = roundHex(q, r),
    cell = index.get(key(tile.q, tile.r));
  if (!cell) return 0;
  const x = 2 * (q + r / 2),
    z = Math.sqrt(3) * r;
  let nearby = edges.get(terrain);
  if (!nearby) {
    nearby = new Map();
    for (const edge of terrain.stairs) {
      const reserved = new Set<string>();
      for (const p of [edge.from, edge.to])
        for (const [dq, dr] of [[0, 0], ...NB]) reserved.add(key(p.q + dq, p.r + dr));
      for (const k of reserved) {
        const list = nearby.get(k) ?? [];
        list.push(edge);
        nearby.set(k, list);
      }
    }
    edges.set(terrain, nearby);
  }
  for (const edge of nearby.get(key(tile.q, tile.r)) ?? []) {
    const a = index.get(key(edge.from.q, edge.from.r)),
      b = index.get(key(edge.to.q, edge.to.r));
    if (!a || !b) continue;
    const ax = 2 * (a.q + a.r / 2),
      az = Math.sqrt(3) * a.r,
      bx = 2 * (b.q + b.r / 2),
      bz = Math.sqrt(3) * b.r;
    const ux = (bx - ax) / 2,
      uz = (bz - az) / 2,
      px = x - (ax + bx) / 2,
      pz = z - (az + bz) / 2;
    const along = px * ux + pz * uz,
      across = -px * uz + pz * ux;
    if (Math.abs(along) < 0.72 && Math.abs(across) < 1.05)
      return a.elevation + ((b.elevation - a.elevation) * (along + 0.72)) / 1.44;
  }
  return cell.elevation;
}
