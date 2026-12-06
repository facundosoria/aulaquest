import { NB, dd, key, type TileRef } from './hex-math';
import type { RewardChestArea } from './world-gen';

/** Adds a spur outside existing terrain; never removes or repurposes a playable coordinate. */
export function placeRewardChestArea(input: {
  walkable: readonly TileRef[];
  occupied: readonly TileRef[];
  spawn: TileRef;
  marketDoor: TileRef;
}): RewardChestArea {
  const walk = new Set(input.walkable.map(t => key(t.q, t.r)));
  const occupied = new Set(input.occupied.map(t => key(t.q, t.r)));
  const blocked = new Set([...walk, ...occupied]);
  const reached = new Set([key(input.spawn.q, input.spawn.r)]);
  const queue = [input.spawn];
  for (const tile of queue) {
    for (const [dq, dr] of NB) {
      const next = { q: tile.q + dq, r: tile.r + dr };
      const k = key(next.q, next.r);
      if (walk.has(k) && !reached.has(k)) {
        reached.add(k);
        queue.push(next);
      }
    }
  }
  const entries = input.walkable
    .filter(t => reached.has(key(t.q, t.r)) && !occupied.has(key(t.q, t.r)))
    .sort((a, b) => dd(a, input.marketDoor) - dd(b, input.marketDoor) || a.q - b.q || a.r - b.r);
  const directions = [NB[3], NB[2], NB[4], NB[0], NB[1], NB[5]];
  for (const entry of entries) {
    for (const [dq, dr] of directions) {
      const connection = [1, 2, 3].map(step => ({
        q: entry.q + dq * step,
        r: entry.r + dr * step,
      }));
      const chest = { q: entry.q + dq * 5, r: entry.r + dr * 5 };
      const tiles = [chest, ...NB.map(([q, r]) => ({ q: chest.q + q, r: chest.r + r }))];
      if ([...tiles, ...connection].some(t => blocked.has(key(t.q, t.r)))) continue;
      return { entry, chest, tiles, connection };
    }
  }
  throw new Error('No accessible boundary for the reward chest area');
}
