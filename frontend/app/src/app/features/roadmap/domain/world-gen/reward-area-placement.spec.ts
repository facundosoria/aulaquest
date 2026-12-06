import { describe, expect, it } from 'vitest';
import { NB, key } from './hex-math';
import { placeRewardChestArea } from './reward-area-placement';

describe('reward area placement', () => {
  for (const [dq, dr] of NB) {
    it(`finds free terrain when the preferred side is blocked (${dq},${dr})`, () => {
      const spawn = { q: 4, r: -3 };
      const walkable = [spawn, ...NB.map(([q, r]) => ({ q: spawn.q + q, r: spawn.r + r }))];
      const occupied = Array.from({ length: 9 }, (_, i) => ({
        q: spawn.q + dq * (i + 2),
        r: spawn.r + dr * (i + 2),
      }));
      const input = { walkable, occupied, spawn, marketDoor: spawn };
      const area = placeRewardChestArea(input);
      expect(placeRewardChestArea(input)).toEqual(area);
      const existing = new Set([...walkable, ...occupied].map(t => key(t.q, t.r)));
      const added = [...area.tiles, ...area.connection];
      expect(new Set(added.map(t => key(t.q, t.r))).size).toBe(added.length);
      for (const tile of added) expect(existing.has(key(tile.q, tile.r))).toBe(false);
      expect(walkable).toContainEqual(area.entry);
      expect(
        NB.some(
          ([q, r]) =>
            area.entry.q + q === area.connection[0].q && area.entry.r + r === area.connection[0].r,
        ),
      ).toBe(true);
    });
  }
});
