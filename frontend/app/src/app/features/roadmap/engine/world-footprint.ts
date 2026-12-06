/** Conservative world-space land discs, including the full footprint of each hex. */
export interface LandFootprint {
  x: number;
  z: number;
  radius: number;
}

export interface CoastAnchor {
  x: number;
  z: number;
  /** Outward direction, for scenery that faces the shore. */
  angle: number;
}

/**
 * Shared environment measurements. Nearby scenery follows exposed land, not the circle
 * enclosing the entire road. Built once per layout; no spatial work runs in the frame loop.
 */
export function worldFootprint(points: readonly LandFootprint[]) {
  const unique = new Map<string, LandFootprint>();
  for (const p of points) {
    const key = `${p.x},${p.z}`;
    if (!unique.has(key) || unique.get(key)!.radius < p.radius) unique.set(key, p);
  }
  const land = [...unique.values()].sort((a, b) => a.x - b.x || a.z - b.z);
  let minX = Infinity,
    maxX = -Infinity,
    minZ = Infinity,
    maxZ = -Infinity;
  let maxRadius = 0;
  for (const p of land) {
    minX = Math.min(minX, p.x - p.radius);
    maxX = Math.max(maxX, p.x + p.radius);
    minZ = Math.min(minZ, p.z - p.radius);
    maxZ = Math.max(maxZ, p.z + p.radius);
    maxRadius = Math.max(maxRadius, p.radius);
  }
  if (!land.length) minX = maxX = minZ = maxZ = 0;
  const cx = (minX + maxX) / 2,
    cz = (minZ + maxZ) / 2;
  const cell = Math.max(8, maxRadius * 2);
  const grid = new Map<string, LandFootprint[]>();
  for (const p of land) {
    const key = `${Math.floor(p.x / cell)},${Math.floor(p.z / cell)}`;
    const bucket = grid.get(key) ?? [];
    bucket.push(p);
    grid.set(key, bucket);
  }
  const distance = (x: number, z: number): number => {
    let nearest = Infinity;
    for (const p of land) nearest = Math.min(nearest, Math.hypot(x - p.x, z - p.z) - p.radius);
    return nearest;
  };
  const clear = (x: number, z: number, clearance: number): boolean => {
    const reach = maxRadius + clearance;
    for (let gx = Math.floor((x - reach) / cell); gx <= Math.floor((x + reach) / cell); gx++) {
      for (let gz = Math.floor((z - reach) / cell); gz <= Math.floor((z + reach) / cell); gz++) {
        for (const p of grid.get(`${gx},${gz}`) ?? []) {
          if (Math.hypot(x - p.x, z - p.z) < p.radius + clearance - 0.001) return false;
        }
      }
    }
    return true;
  };
  return {
    land,
    cx,
    cz,
    minX,
    maxX,
    minZ,
    maxZ,
    distance,
    /** Camera far distance + maximum camera offset keeps every rim beyond the visible scene. */
    surface(margin: number, minimum = 0): { cx: number; cz: number; span: number } {
      return {
        cx,
        cz,
        span: Math.max(minimum, maxX - minX + margin * 2, maxZ - minZ + margin * 2),
      };
    },
    /** Deterministic, spaced anchors on the actual exposed coast, including concave stretches. */
    anchors(gap: number, spacing: number, bodyRadius = 0): CoastAnchor[] {
      const result: CoastAnchor[] = [];
      const selected = new Map<string, CoastAnchor[]>();
      for (const p of land) {
        for (let side = 0; side < 24; side++) {
          const angle = (side * Math.PI) / 12;
          const reach = p.radius + gap + bodyRadius;
          const x = p.x + Math.cos(angle) * reach,
            z = p.z + Math.sin(angle) * reach;
          if (!clear(x, z, gap + bodyRadius)) continue;
          const gx = Math.floor(x / spacing),
            gz = Math.floor(z / spacing);
          let occupied = false;
          for (let dx = -1; dx <= 1; dx++) {
            for (let dz = -1; dz <= 1; dz++) {
              if (
                (selected.get(`${gx + dx},${gz + dz}`) ?? []).some(
                  q => Math.hypot(x - q.x, z - q.z) < spacing,
                )
              )
                occupied = true;
            }
          }
          if (occupied) continue;
          const anchor = { x, z, angle };
          result.push(anchor);
          const key = `${gx},${gz}`;
          const bucket = selected.get(key) ?? [];
          bucket.push(anchor);
          selected.set(key, bucket);
        }
      }
      return result;
    },
  };
}

export type WorldFootprint = ReturnType<typeof worldFootprint>;
