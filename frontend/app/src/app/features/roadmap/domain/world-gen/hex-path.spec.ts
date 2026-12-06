import { describe, expect, it } from 'vitest';

import { key, type TileRef } from './hex-math';
import { hexPath } from './hex-path';

const keys = (tiles: TileRef[]): Set<string> => new Set(tiles.map(t => key(t.q, t.r)));
/** A straight row of tiles from q=0 to q=n-1 on r=0. */
const row = (n: number): TileRef[] => Array.from({ length: n }, (_, q) => ({ q, r: 0 }));

describe('hexPath', () => {
  it('does not cross a cliff edge even when both tiles are walkable', () => {
    const road = keys(row(3));
    expect(
      hexPath(
        { q: 0, r: 0 },
        { q: 2, r: 0 },
        { walkable: road, road, canStep: (a, b) => !(a.q === 0 && b.q === 1) },
      ),
    ).toBeNull();
  });
  it('walks a straight road tile by tile, ending at the goal', () => {
    const road = keys(row(4));
    expect(hexPath({ q: 0, r: 0 }, { q: 3, r: 0 }, { walkable: road, road })).toEqual([
      { q: 1, r: 0 },
      { q: 2, r: 0 },
      { q: 3, r: 0 },
    ]);
  });

  it('returns an empty walk when it is already there', () => {
    const road = keys(row(1));
    expect(hexPath({ q: 0, r: 0 }, { q: 0, r: 0 }, { walkable: road, road })).toEqual([]);
  });

  it('goes around a gap (void or water) instead of a straight line', () => {
    // r=0 row with a hole at q=1; a detour through r=-1 joins both ends
    const walkable = keys([
      { q: 0, r: 0 },
      { q: 2, r: 0 },
      { q: 1, r: -1 },
      { q: 2, r: -1 },
    ]);
    const path = hexPath({ q: 0, r: 0 }, { q: 2, r: 0 }, { walkable, road: new Set() });
    expect(path).toEqual([
      { q: 1, r: -1 },
      { q: 2, r: -1 },
      { q: 2, r: 0 },
    ]);
  });

  it('prefers a longer road over a shorter walk across land', () => {
    // Land shortcut 0,0 -> 1,0 -> 2,0 (cost 3+3) vs road detour through r=-1 (cost 1+1+1)
    const road = keys([
      { q: 1, r: -1 },
      { q: 2, r: -1 },
      { q: 2, r: 0 },
    ]);
    const walkable = new Set([...road, key(0, 0), key(1, 0)]);
    const path = hexPath({ q: 0, r: 0 }, { q: 2, r: 0 }, { walkable, road });
    expect(path?.[0]).toEqual({ q: 1, r: -1 });
    expect(path?.at(-1)).toEqual({ q: 2, r: 0 });
  });

  it('never crosses blocked tiles, like the fog, and gives up when that is the only way', () => {
    const road = keys(row(4));
    const blocked = (t: TileRef): boolean => t.q === 2;
    expect(hexPath({ q: 0, r: 0 }, { q: 3, r: 0 }, { walkable: road, road, blocked })).toBeNull();
  });

  it('gives up when the goal is not walkable', () => {
    const road = keys(row(2));
    expect(hexPath({ q: 0, r: 0 }, { q: 5, r: 0 }, { walkable: road, road })).toBeNull();
  });
});
