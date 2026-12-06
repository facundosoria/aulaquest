export interface DesertDuelSite {
  x: number;
  z: number;
}

/** A swept rectangle includes both actors, arms and their complete walking excursion. */
export function findDesertDuelSite(
  obstacles: readonly { x: number; z: number; r: number }[],
  cx: number,
  cz: number,
  radius: number,
  sx: number,
): DesertDuelSite | null {
  const flatRadius = Math.max(12, radius) + 4;
  const halfX = sx;
  const halfZ = 2.4 + sx;
  const safe = (x: number, z: number): boolean =>
    Math.hypot(Math.abs(x - cx) + halfX, Math.abs(z - cz) + halfZ) <= flatRadius &&
    obstacles.every(
      o =>
        Math.hypot(Math.max(0, Math.abs(x - o.x) - halfX), Math.max(0, Math.abs(z - o.z) - halfZ)) >
        o.r,
    );
  const preferred = { x: cx - radius * 0.55, z: cz - 7 };
  if (safe(preferred.x, preferred.z)) return preferred;
  const stride = Math.max(sx, 1);
  // Stable search from the near side, bounded to the unrelieved area of the sand mesh.
  for (let z = cz + flatRadius - halfZ; z >= cz - flatRadius + halfZ; z -= stride)
    for (let x = cx - flatRadius + halfX; x <= cx + flatRadius - halfX; x += stride)
      if (safe(x, z)) return { x, z };
  return null;
}
