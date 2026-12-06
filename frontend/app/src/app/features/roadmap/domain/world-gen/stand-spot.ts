/** A point on the ground plane (world units). */
export interface GroundPoint {
  x: number;
  z: number;
}

/** A circular obstacle the character cannot step into (a tower, a chest). */
export interface GroundCircle extends GroundPoint {
  r: number;
  /** Building footprint relative to its origin, rotated around the vertical axis. */
  bounds?: { minX: number; maxX: number; minZ: number; maxZ: number; yaw?: number };
}

/** Candidate points tried around the target, one every 30°. */
const TRIES = 12;

/**
 * Where the character can stand at `ring` from `center`: the first candidate that `isFree`
 * accepts, starting on the side that faces `from` and turning both ways from there, so the walk
 * does not go round the target. Null when none of them is free.
 */
export function standSpot(
  center: GroundPoint,
  ring: number,
  from: GroundPoint,
  isFree: (p: GroundPoint) => boolean,
): GroundPoint | null {
  const facing = Math.atan2(from.z - center.z, from.x - center.x);
  for (let i = 0; i < TRIES; i++) {
    // 0, +1, -1, +2, -2, ... steps away from the facing side
    const step = Math.ceil(i / 2) * (i % 2 ? 1 : -1);
    const angle = facing + (step * 2 * Math.PI) / TRIES;
    const p = { x: center.x + Math.cos(angle) * ring, z: center.z + Math.sin(angle) * ring };
    if (isFree(p)) return p;
  }
  return null;
}

/**
 * Whether a point falls inside any obstacle, each one grown by `pad` (the character's own radius:
 * the collision pushes the character out to `r + pad`, so a point closer than that is never reached).
 */
export function insideAny(p: GroundPoint, circles: readonly GroundCircle[], pad: number): boolean {
  return circles.some(c => obstacleDistance(p, c) < pad);
}

/** Signed clearance to the actual wall, shared by navigation and interaction ranges. */
export function obstacleDistance(p: GroundPoint, c: GroundCircle): number {
  if (!c.bounds) return Math.hypot(p.x - c.x, p.z - c.z) - c.r;
  const b = c.bounds,
    cos = Math.cos(b.yaw ?? 0),
    sin = Math.sin(b.yaw ?? 0);
  const x = (p.x - c.x) * cos - (p.z - c.z) * sin;
  const z = (p.x - c.x) * sin + (p.z - c.z) * cos;
  const dx = Math.max(b.minX - x, 0, x - b.maxX),
    dz = Math.max(b.minZ - z, 0, z - b.maxZ);
  return Math.hypot(dx, dz) || -Math.min(x - b.minX, b.maxX - x, z - b.minZ, b.maxZ - z);
}

/** Resolves the character's disc against the same footprint used by route planning. */
export function pushOutside(p: GroundPoint, c: GroundCircle, pad: number): void {
  if (!c.bounds) {
    const dx = p.x - c.x,
      dz = p.z - c.z,
      d = Math.hypot(dx, dz),
      min = c.r + pad;
    if (d >= min) return;
    p.x = c.x + (d > 1e-8 ? dx / d : 1) * min;
    p.z = c.z + (d > 1e-8 ? dz / d : 0) * min;
    return;
  }
  const b = c.bounds,
    cos = Math.cos(b.yaw ?? 0),
    sin = Math.sin(b.yaw ?? 0);
  let x = (p.x - c.x) * cos - (p.z - c.z) * sin;
  let z = (p.x - c.x) * sin + (p.z - c.z) * cos;
  const nx = Math.max(b.minX, Math.min(b.maxX, x)),
    nz = Math.max(b.minZ, Math.min(b.maxZ, z));
  const dx = x - nx,
    dz = z - nz,
    distance = Math.hypot(dx, dz);
  if (distance >= pad) return;
  if (distance > 1e-8) {
    x = nx + (dx / distance) * pad;
    z = nz + (dz / distance) * pad;
  } else {
    const distances = [x - b.minX, b.maxX - x, z - b.minZ, b.maxZ - z];
    const face = distances.indexOf(Math.min(...distances));
    if (face === 0) x = b.minX - pad;
    else if (face === 1) x = b.maxX + pad;
    else if (face === 2) z = b.minZ - pad;
    else z = b.maxZ + pad;
  }
  p.x = c.x + x * cos + z * sin;
  p.z = c.z - x * sin + z * cos;
}
