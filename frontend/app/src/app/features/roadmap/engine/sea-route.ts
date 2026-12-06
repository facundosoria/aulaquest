/**
 * A sea route between two points of the archipelago that goes around the islands instead of
 * through them (HU-58: a zone's small island sits behind its unit's, so the straight line to it
 * crosses land). Pure, so it is tested without a scene: the islands are the circles the engine
 * already uses as colliders.
 */

/** A point on the sea plane. */
export interface SeaPoint {
  readonly x: number;
  readonly z: number;
}

/** Land the boat must not enter: an island's collider. */
export interface SeaObstacle extends SeaPoint {
  readonly r: number;
}

export interface SeaRouteOptions {
  /** Water kept between the boat's center and the land: the boat's size plus a margin. */
  readonly clearance: number;
  /** Half width and half depth of the sea the boat can reach, centered on the origin. */
  readonly halfX: number;
  readonly halfZ: number;
  /** Side of a cell of the search grid; smaller is finer and slower. */
  readonly step?: number;
}

/**
 * Points the boat sails through from `from` to `to`, both included, keeping `clearance` from
 * every island. A clear straight line comes back as is; with no way around, the straight line
 * too (the collisions then hold the boat, as before).
 * @param from where the boat starts (off its pier)
 * @param to where it heads (off the target pier)
 * @param obstacles the islands' colliders
 * @param options clearance and the sea's bounds
 * @returns the route, ends included; just `[from, to]` when the line is clear, when a pier has
 *   no free water near it or when no free cell links them (no way around the islands)
 */
export function seaRoute(
  from: SeaPoint,
  to: SeaPoint,
  obstacles: readonly SeaObstacle[],
  options: SeaRouteOptions,
): SeaPoint[] {
  const blocked = (p: SeaPoint): boolean =>
    obstacles.some(o => Math.hypot(p.x - o.x, p.z - o.z) < o.r + options.clearance);
  if (segmentClear(from, to, blocked)) return [from, to];

  const grid = new SeaGrid(options, blocked);
  const start = grid.nearestFree(grid.cellOf(from));
  const goal = grid.nearestFree(grid.cellOf(to));
  // No free water near a pier, or no way between them (an island fills the sea): the straight
  // line, so the boat still heads there and the island colliders stop it, as before the route
  if (start === null || goal === null) return [from, to];
  const cells = grid.shortestPath(start, goal);
  if (!cells) return [from, to];

  const points = [from, ...cells.map(cell => grid.pointOf(cell)), to];
  return pullString(points, blocked);
}

/** Whether a straight stretch keeps off the land, checked every half unit along it. */
function segmentClear(a: SeaPoint, b: SeaPoint, blocked: (p: SeaPoint) => boolean): boolean {
  const length = Math.hypot(b.x - a.x, b.z - a.z);
  const samples = Math.max(1, Math.ceil(length / 0.5));
  for (let i = 1; i < samples; i++) {
    const t = i / samples;
    if (blocked({ x: a.x + (b.x - a.x) * t, z: a.z + (b.z - a.z) * t })) return false;
  }
  return true;
}

/**
 * Drops the points the boat does not need: from each kept point, the next one is the farthest
 * it reaches in a straight line without touching land. The ends always stay.
 */
function pullString(points: SeaPoint[], blocked: (p: SeaPoint) => boolean): SeaPoint[] {
  const kept = [points[0]];
  let at = 0;
  while (at < points.length - 1) {
    let next = points.length - 1;
    while (next > at + 1 && !segmentClear(points[at], points[next], blocked)) next--;
    kept.push(points[next]);
    at = next;
  }
  return kept;
}

/** The sea as a grid of cells, free or land, where the shortest way is searched. */
class SeaGrid {
  private readonly step: number;
  private readonly cols: number;
  private readonly rows: number;
  private readonly free: boolean[];

  constructor(
    private readonly options: SeaRouteOptions,
    blocked: (p: SeaPoint) => boolean,
  ) {
    this.step = options.step ?? 1;
    this.cols = Math.floor((options.halfX * 2) / this.step) + 1;
    this.rows = Math.floor((options.halfZ * 2) / this.step) + 1;
    this.free = Array.from(
      { length: this.cols * this.rows },
      (_, cell) => !blocked(this.pointOf(cell)),
    );
  }

  pointOf(cell: number): SeaPoint {
    return {
      x: -this.options.halfX + (cell % this.cols) * this.step,
      z: -this.options.halfZ + Math.floor(cell / this.cols) * this.step,
    };
  }

  cellOf(p: SeaPoint): number {
    const col = Math.round((p.x + this.options.halfX) / this.step);
    const row = Math.round((p.z + this.options.halfZ) / this.step);
    return clamp(row, this.rows) * this.cols + clamp(col, this.cols);
  }

  /** The cell itself when it is sea, else the closest sea cell around it; null with no sea. */
  nearestFree(cell: number): number | null {
    if (this.free[cell]) return cell;
    const col = cell % this.cols;
    const row = Math.floor(cell / this.cols);
    for (let ring = 1; ring < Math.max(this.cols, this.rows); ring++) {
      let best: number | null = null;
      let bestDist = Infinity;
      for (let dr = -ring; dr <= ring; dr++) {
        for (let dc = -ring; dc <= ring; dc++) {
          if (Math.max(Math.abs(dr), Math.abs(dc)) !== ring) continue;
          const r = row + dr;
          const c = col + dc;
          if (r < 0 || c < 0 || r >= this.rows || c >= this.cols) continue;
          const candidate = r * this.cols + c;
          const dist = Math.hypot(dr, dc);
          if (this.free[candidate] && dist < bestDist) {
            best = candidate;
            bestDist = dist;
          }
        }
      }
      if (best !== null) return best;
    }
    return null;
  }

  /** A* over the free cells, in eight directions without cutting a corner of land. */
  shortestPath(start: number, goal: number): number[] | null {
    const cols = this.cols;
    const heuristic = (cell: number): number =>
      Math.hypot((cell % cols) - (goal % cols), Math.floor(cell / cols) - Math.floor(goal / cols));
    const cost = new Map<number, number>([[start, 0]]);
    const cameFrom = new Map<number, number>();
    const open = new MinQueue();
    open.push(start, heuristic(start));
    const closed = new Set<number>();

    while (open.size > 0) {
      const cell = open.pop();
      if (cell === goal) return this.unwind(cameFrom, goal);
      if (closed.has(cell)) continue;
      closed.add(cell);
      const col = cell % cols;
      const row = Math.floor(cell / cols);
      for (let dr = -1; dr <= 1; dr++) {
        for (let dc = -1; dc <= 1; dc++) {
          if (dr === 0 && dc === 0) continue;
          const r = row + dr;
          const c = col + dc;
          if (r < 0 || c < 0 || r >= this.rows || c >= cols) continue;
          const next = r * cols + c;
          if (!this.free[next] || closed.has(next)) continue;
          // A diagonal step needs both sides free, or it would graze the coast
          if (dr !== 0 && dc !== 0 && (!this.free[row * cols + c] || !this.free[r * cols + col])) {
            continue;
          }
          const tentative = (cost.get(cell) ?? Infinity) + Math.hypot(dr, dc);
          if (tentative < (cost.get(next) ?? Infinity)) {
            cost.set(next, tentative);
            cameFrom.set(next, cell);
            open.push(next, tentative + heuristic(next));
          }
        }
      }
    }
    return null;
  }

  private unwind(cameFrom: Map<number, number>, goal: number): number[] {
    const path = [goal];
    let cell = goal;
    while (cameFrom.has(cell)) {
      cell = cameFrom.get(cell)!;
      path.push(cell);
    }
    return path.reverse();
  }
}

/** Binary heap of cells by priority, the lowest first. */
class MinQueue {
  private readonly items: { cell: number; priority: number }[] = [];

  get size(): number {
    return this.items.length;
  }

  push(cell: number, priority: number): void {
    const items = this.items;
    items.push({ cell, priority });
    let i = items.length - 1;
    while (i > 0) {
      const parent = (i - 1) >> 1;
      if (items[parent].priority <= items[i].priority) break;
      [items[parent], items[i]] = [items[i], items[parent]];
      i = parent;
    }
  }

  pop(): number {
    const items = this.items;
    const top = items[0];
    const last = items.pop()!;
    if (items.length > 0) {
      items[0] = last;
      let i = 0;
      for (;;) {
        const left = i * 2 + 1;
        const right = left + 1;
        let smallest = i;
        if (left < items.length && items[left].priority < items[smallest].priority) smallest = left;
        if (right < items.length && items[right].priority < items[smallest].priority) {
          smallest = right;
        }
        if (smallest === i) break;
        [items[smallest], items[i]] = [items[i], items[smallest]];
        i = smallest;
      }
    }
    return top.cell;
  }
}

function clamp(index: number, size: number): number {
  return Math.max(0, Math.min(size - 1, index));
}
