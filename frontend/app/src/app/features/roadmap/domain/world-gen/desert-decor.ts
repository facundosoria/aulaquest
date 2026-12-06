import type { Placed } from './world-gen';
import { dist, hash, key, rng, type TileRef } from './hex-math';
import { ZOMBIE_CAMPFIRE } from './zombie-assets';

/** Independent random stream: ambient props must not shift later world-generation decisions. */
export function desertExtraDecor(
  free: TileRef[],
  roads: TileRef[],
  occupied: TileRef[],
  seed: string,
): Placed[] {
  const random = rng(hash(`${seed}:desert-props`));
  const used = new Set(occupied.map(tile => key(tile.q, tile.r)));
  const nearRoad = new Map<string, number>();
  // Constant-size hex neighbourhood per road, instead of scanning all roads for every free tile.
  for (const road of roads) {
    for (let q = -3; q <= 3; q++)
      for (let r = -3; r <= 3; r++) {
        const distance = dist(q, r);
        if (distance > 3) continue;
        const tile = key(road.q + q, road.r + r);
        nearRoad.set(tile, Math.min(distance, nearRoad.get(tile) ?? Infinity));
      }
  }
  const result: Placed[] = [];
  const pick = (distance?: number): TileRef | undefined => {
    const safe = free.filter(
      tile =>
        !used.has(key(tile.q, tile.r)) &&
        (nearRoad.get(key(tile.q, tile.r)) ?? Infinity) >= 2 &&
        occupied.every(previous => dist(tile.q - previous.q, tile.r - previous.r) >= 3) &&
        result.every(previous => dist(tile.q - previous.q, tile.r - previous.r) >= 3),
    );
    const preferred =
      distance === undefined
        ? safe
        : safe.filter(tile => nearRoad.get(key(tile.q, tile.r)) === distance);
    const candidates = preferred.length ? preferred : safe;
    const chosen = candidates[Math.floor(random() * candidates.length)];
    if (chosen) used.add(key(chosen.q, chosen.r));
    return chosen;
  };
  const add = (model: string, spot: TileRef | undefined, scale = 1): void => {
    if (spot) result.push({ ...spot, model, ox: 0, oz: 0, rotY: random() * Math.PI * 2, s: scale });
  };
  add(ZOMBIE_CAMPFIRE, pick(2), 1.1);
  add('proc:desert_windmill', pick(3));
  add('proc:ranch_fence', pick());
  add('proc:ranch_fence', pick());
  return result;
}
