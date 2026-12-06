/** Horizontal scene coordinates in world units, relative to the island center. */
export interface WaterPoint {
  x: number;
  z: number;
}

/** A conservative footprint: the circle must contain the entire land surface. */
export interface JapanLandObstacle extends WaterPoint {
  radius: number;
}

/** 1.5-unit circumscribed hull (including roll), plus 0.4 units of shore clearance. */
export const JAPAN_BOAT_CLEARANCE = 1.9;

/** Removes stationary segments and computes a finite arc-length table for constant-speed sailing. */
export function japanSailingCircuit(points: readonly WaterPoint[]): {
  route: WaterPoint[];
  lengths: number[];
  length: number;
} {
  const empty = { route: [], lengths: [0], length: 0 };
  if (points.some(point => !Number.isFinite(point.x) || !Number.isFinite(point.z))) return empty;
  const route = points.filter((point, index) => {
    const next = points[(index + 1) % points.length];
    return point.x !== next.x || point.z !== next.z;
  });
  const lengths = [0];
  for (let i = 0; i < route.length; i++) {
    const next = route[(i + 1) % route.length];
    lengths.push(lengths[i] + Math.hypot(next.x - route[i].x, next.z - route[i].z));
  }
  const length = lengths[lengths.length - 1];
  return Number.isFinite(length) && length > 0 ? { route, lengths, length } : empty;
}

/** Checks the entire swept segment, not just its endpoints. */
export function isWaterSegmentClear(
  from: WaterPoint,
  to: WaterPoint,
  obstacles: readonly JapanLandObstacle[],
): boolean {
  const dx = to.x - from.x;
  const dz = to.z - from.z;
  const lengthSq = dx * dx + dz * dz;
  return obstacles.every(obstacle => {
    // Project the obstacle onto the segment; clamping also protects both endpoints.
    const t =
      lengthSq === 0
        ? 0
        : Math.max(
            0,
            Math.min(1, ((obstacle.x - from.x) * dx + (obstacle.z - from.z) * dz) / lengthSq),
          );
    const clearance = obstacle.radius + JAPAN_BOAT_CLEARANCE;
    return (
      (from.x + t * dx - obstacle.x) ** 2 + (from.z + t * dz - obstacle.z) ** 2 > clearance ** 2
    );
  });
}

/**
 * Computes a closed route once at scene creation, never during the render loop.
 * Obstacles and results use island-local coordinates. Empty means no safe circuit:
 * the caller must omit the boats rather than fall back to a route through land.
 */
export function buildJapanWaterRoute(
  preferredRadius: number,
  outerRadius: number,
  obstacles: readonly JapanLandObstacle[],
): WaterPoint[] {
  const cell = 2;
  const extent = Math.ceil(outerRadius / cell);
  const width = extent * 2 + 1;
  const idOf = (x: number, z: number): number => (x + extent) * width + z + extent;
  const water = new Map<number, WaterPoint>();
  for (let x = -extent; x <= extent; x++) {
    for (let z = -extent; z <= extent; z++) {
      const point = { x: x * cell, z: z * cell };
      if (
        Math.hypot(point.x, point.z) <= outerRadius &&
        isWaterSegmentClear(point, point, obstacles)
      ) {
        water.set(idOf(x, z), point);
      }
    }
  }
  if (water.size < 3) return [];

  const closest = (target: WaterPoint): number => {
    let best = 0;
    let distance = Infinity;
    for (const [id, point] of water) {
      const d = (point.x - target.x) ** 2 + (point.z - target.z) ** 2;
      if (d < distance) {
        distance = d;
        best = id;
      }
    }
    return best;
  };
  const connect = (start: number, end: number): WaterPoint[] => {
    const open = new Set([start]);
    const previous = new Map<number, number>();
    const cost = new Map([[start, 0]]);
    const goal = water.get(end)!;
    const heuristic = (id: number): number => {
      const point = water.get(id)!;
      return Math.hypot(point.x - goal.x, point.z - goal.z);
    };
    const score = new Map([[start, heuristic(start)]]);
    while (open.size) {
      let current = start;
      let best = Infinity;
      for (const id of open) {
        const candidate = score.get(id)!;
        if (candidate < best) {
          current = id;
          best = candidate;
        }
      }
      if (current === end) {
        const path = [water.get(current)!];
        while (previous.has(current)) {
          current = previous.get(current)!;
          path.push(water.get(current)!);
        }
        return path.reverse();
      }
      open.delete(current);
      const point = water.get(current)!;
      const x = Math.round(point.x / cell);
      const z = Math.round(point.z / cell);
      for (let dx = -1; dx <= 1; dx++) {
        for (let dz = -1; dz <= 1; dz++) {
          if (!dx && !dz) continue;
          if (Math.abs(x + dx) > extent || Math.abs(z + dz) > extent) continue;
          const next = idOf(x + dx, z + dz);
          const neighbor = water.get(next);
          if (!neighbor || !isWaterSegmentClear(point, neighbor, obstacles)) continue;
          const candidate = cost.get(current)! + Math.hypot(dx, dz) * cell;
          if (candidate >= (cost.get(next) ?? Infinity)) continue;
          previous.set(next, current);
          cost.set(next, candidate);
          score.set(next, candidate + heuristic(next));
          open.add(next);
        }
      }
    }
    return [];
  };

  const anchors = Array.from({ length: 8 }, (_, i) => {
    // Preserve the circuit's coverage while allowing each leg to detour around islets.
    const angle = Math.PI + (i * Math.PI) / 4;
    return closest({ x: Math.cos(angle) * preferredRadius, z: Math.sin(angle) * preferredRadius });
  });
  let current = anchors[0];
  const path = [water.get(current)!];
  for (const target of [...anchors.slice(1), anchors[0]]) {
    const leg = connect(current, target);
    if (!leg.length) continue;
    // Straighten each leg separately so the closing leg cannot collapse the whole circuit.
    for (let i = 0; i < leg.length - 1;) {
      let next = leg.length - 1;
      while (next > i + 1 && !isWaterSegmentClear(leg[i], leg[next], obstacles)) next--;
      path.push(leg[next]);
      i = next;
    }
    current = target;
  }
  // Do not invent a closing segment through land if the loop cannot be completed.
  if (current !== anchors[0] || path.length < 4) return [];
  path.pop();
  return path.length >= 3 ? path : [];
}
