import { describe, expect, it } from 'vitest';
import { archipelagoPages, nearbyIsland, nearbyPassage } from './archipelago-navigation';

describe('archipelago navigation', () => {
  it.each([0, 1, 5, 6, 13])('groups %i units without losing order or zones', count => {
    const units = Array.from({ length: count }, (_, i) => ({ id: `u${i}`, order: i + 1 }));
    const zone = { id: 'zone', parentId: 'u0', order: 1 };
    const pages = archipelagoPages([...units].reverse().concat(count ? [zone] : []));
    expect(pages).toHaveLength(Math.ceil(count / 5));
    expect(
      pages
        .flat()
        .filter(u => !('parentId' in u))
        .map(u => u.id),
    ).toEqual(units.map(u => u.id));
    for (const page of pages)
      expect(page.filter(u => !('parentId' in u)).length).toBeLessThanOrEqual(5);
    if (count) expect(pages[0].map(u => u.id)).toContain('zone');
  });

  const islands = [
    { id: 'a', x: 0, z: 0, radius: 5 },
    { id: 'b', x: 20, z: 0, radius: 3 },
  ];
  it('selects from every side of the coast and clears in open water', () => {
    for (const [x, z] of [
      [7, 0],
      [-7, 0],
      [0, 7],
      [0, -7],
    ]) {
      expect(nearbyIsland({ x, z }, islands, null)).toBe('a');
    }
    expect(nearbyIsland({ x: 10, z: 10 }, islands, 'a')).toBeNull();
  });
  it('retains a selection across the entry boundary until the larger exit boundary', () => {
    expect(nearbyIsland({ x: 8.5, z: 0 }, islands, null)).toBeNull();
    expect(nearbyIsland({ x: 8.5, z: 0 }, islands, 'a')).toBe('a');
    expect(nearbyIsland({ x: 10, z: 0 }, islands, 'a')).toBeNull();
    expect(nearbyIsland({ x: 22, z: 0 }, islands, 'a')).toBe('b');
  });
  it('offers only existing passages within reach', () => {
    expect(nearbyPassage({ x: 0, z: -27 }, false, true)).toBe('next');
    expect(nearbyPassage({ x: 0, z: -27 }, false, false)).toBeNull();
    expect(nearbyPassage({ x: 0, z: 27 }, true, false)).toBe('previous');
    expect(nearbyPassage({ x: 0, z: 0 }, true, true)).toBeNull();
  });
});
