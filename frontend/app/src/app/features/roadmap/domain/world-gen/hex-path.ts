import { key, NB, type TileRef } from './hex-math';

/** How a hex-to-hex walk weighs each tile it steps on. */
export interface HexPathCosts {
  /** Tiles the character may stand on (land and road), as `q,r` keys. */
  walkable: ReadonlySet<string>;
  /** Road tiles: preferred, they never hold a decoration that blocks the way. */
  road: ReadonlySet<string>;
  /** Tiles the walk must not cross even if walkable (e.g. beyond the fog barrier). */
  blocked?: (tile: TileRef) => boolean;
  /** Reject impassable elevation changes between neighboring tiles. */
  canStep?: (from: TileRef, to: TileRef) => boolean;
}

/** Cost of stepping on a road tile and on any other walkable tile (roads are preferred). */
const ROAD_COST = 1;
const LAND_COST = 3;

/**
 * Cheapest walk between two hexes over walkable tiles (Dijkstra on the axial grid), preferring
 * roads. Returns the tiles to step on after `from`, ending at `to`; an empty list when both are
 * the same tile, and null when `to` cannot be reached.
 */
export function hexPath(from: TileRef, to: TileRef, costs: HexPathCosts): TileRef[] | null {
  const start = key(from.q, from.r);
  const goal = key(to.q, to.r);
  if (start === goal) return [];
  if (!costs.walkable.has(goal) || costs.blocked?.(to)) return null;

  const best = new Map<string, number>([[start, 0]]);
  const cameFrom = new Map<string, string>();
  const tileOf = new Map<string, TileRef>([[start, from]]);
  const open: { k: string; cost: number }[] = [{ k: start, cost: 0 }];

  while (open.length) {
    // Small grids (a few hundred tiles): a sorted array is enough as a priority queue
    open.sort((a, b) => a.cost - b.cost);
    const current = open.shift()!;
    if (current.k === goal) break;
    if (current.cost > (best.get(current.k) ?? Infinity)) continue;
    const here = tileOf.get(current.k)!;
    for (const [dq, dr] of NB) {
      const next = { q: here.q + dq, r: here.r + dr };
      const nk = key(next.q, next.r);
      if (!costs.walkable.has(nk) || costs.blocked?.(next) || costs.canStep?.(here, next) === false)
        continue;
      const cost = current.cost + (costs.road.has(nk) ? ROAD_COST : LAND_COST);
      if (cost < (best.get(nk) ?? Infinity)) {
        best.set(nk, cost);
        cameFrom.set(nk, current.k);
        tileOf.set(nk, next);
        open.push({ k: nk, cost });
      }
    }
  }

  if (!cameFrom.has(goal)) return null;
  const path: TileRef[] = [];
  for (let k = goal; k !== start; k = cameFrom.get(k)!) path.push(tileOf.get(k)!);
  return path.reverse();
}
