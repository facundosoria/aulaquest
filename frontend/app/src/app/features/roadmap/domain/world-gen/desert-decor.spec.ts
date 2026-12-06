import { describe, expect, it } from 'vitest';
import { dist, type TileRef } from './hex-math';
import { desertExtraDecor } from './desert-decor';
import { ZOMBIE_CAMPFIRE } from './zombie-assets';

describe('extra desert decoration', () => {
  const roads: TileRef[] = Array.from({ length: 20 }, (_, q) => ({ q, r: 0 }));
  const free: TileRef[] = roads.flatMap(({ q }) => [2, 3, 4, -2, -3].map(r => ({ q, r })));

  it('uses a deterministic independent seed and separates landmarks on free tiles', () => {
    const result = desertExtraDecor(free, roads, [], 'section:subject');
    expect(result).toEqual(desertExtraDecor(free, roads, [], 'section:subject'));
    const fire = result.find(d => d.model === ZOMBIE_CAMPFIRE)!;
    const windmill = result.find(d => d.model === 'proc:desert_windmill')!;
    expect(fire).toBeDefined();
    expect(windmill).toBeDefined();
    expect(dist(fire.q - windmill.q, fire.r - windmill.r)).toBeGreaterThanOrEqual(3);
    expect(new Set(result.map(d => `${d.q},${d.r}`)).size).toBe(result.length);
    expect(result.every(d => free.some(t => t.q === d.q && t.r === d.r))).toBe(true);
    expect(result).not.toEqual(desertExtraDecor(free, roads, [], 'other-seed'));
  });

  it('falls back to safe available tiles when preferred road distances do not exist', () => {
    const result = desertExtraDecor(
      [
        { q: 0, r: 4 },
        { q: 8, r: 4 },
      ],
      [{ q: 0, r: 0 }],
      [],
      'small',
    );
    expect(result.map(p => p.model)).toEqual([ZOMBIE_CAMPFIRE, 'proc:desert_windmill']);
  });

  it('keeps landmarks and fences clear of existing bones', () => {
    const result = desertExtraDecor([{ q: 1, r: 2 }], roads, [{ q: 0, r: 2 }], 'bones');
    expect(result).toEqual([]);
  });

  it('never uses occupied tiles and handles a tiny map without available landmarks', () => {
    expect(desertExtraDecor([{ q: 0, r: 0 }], roads, [{ q: 0, r: 0 }], 'tiny')).toEqual([]);
  });
});
