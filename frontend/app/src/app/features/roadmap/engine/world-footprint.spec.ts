import { describe, expect, it } from 'vitest';
import { worldFootprint } from './world-footprint';
import { genSectionWorld } from '../domain/world-gen/world-gen';
import type { Biome } from '../domain/world-gen/world-types';

describe('world environment footprint', () => {
  const biomes: Biome[] = [
    'japan',
    'pirate',
    'meadow',
    'snow',
    'desert',
    'lava',
    'cemetery',
    'zombie',
    'cyberpunk',
    'space',
  ];
  it.each(biomes)(
    'measures actual compact and growing %s layouts including secondary islands',
    biome => {
      for (const count of [1, 27, 100]) {
        const layout = genSectionWorld(
          {
            id: `coverage-${biome}`,
            title: biome,
            description: '',
            order: 1,
            biome,
            modules: Array.from({ length: count }, (_, i) => ({
              id: `node-${i}`,
              title: 'Node',
              description: '',
              order: i + 1,
              attachments: [],
              iconKey: 'generic_sword' as const,
              challenge: 'theoretical' as const,
            })),
          },
          'coverage-regression',
        );
        const land = [...layout.tiles, ...layout.roads, ...layout.islets, ...layout.waters].map(
          t => ({ x: 280 + 2 * (t.q + t.r / 2), z: -170 + Math.sqrt(3) * t.r, radius: 1.6 }),
        );
        const shape = worldFootprint(land);
        const surface = shape.surface(330);
        for (const p of land) {
          expect(Math.abs(p.x - surface.cx) + p.radius + 330).toBeLessThanOrEqual(
            surface.span / 2 + 0.001,
          );
          expect(Math.abs(p.z - surface.cz) + p.radius + 330).toBeLessThanOrEqual(
            surface.span / 2 + 0.001,
          );
        }
        expect(shape.anchors(8, 24, 3).length).toBeGreaterThan(0);
      }
    },
    60_000,
  );
  it('covers offset land and its viewing margin, including detached islands', () => {
    const shape = worldFootprint([
      { x: 300, z: -50, radius: 2 },
      { x: 900, z: 70, radius: 4 },
    ]);
    const surface = shape.surface(330);
    for (const p of shape.land) {
      expect(Math.abs(p.x - surface.cx) + p.radius + 330).toBeLessThanOrEqual(surface.span / 2);
      expect(Math.abs(p.z - surface.cz) + p.radius + 330).toBeLessThanOrEqual(surface.span / 2);
    }
  });

  it('follows a long bent coastline without using its enclosing circle', () => {
    const land = Array.from({ length: 101 }, (_, i) => ({
      x: i * 2,
      z: i > 50 ? (i - 50) * 2 : 0,
      radius: 1.6,
    }));
    const shape = worldFootprint(land);
    const anchors = shape.anchors(10, 20, 3);
    expect(anchors).toEqual(worldFootprint([...land].reverse()).anchors(10, 20, 3));
    for (const p of anchors) {
      expect(shape.distance(p.x, p.z)).toBeGreaterThanOrEqual(12.99);
      expect(shape.distance(p.x, p.z)).toBeLessThanOrEqual(13.01);
    }
    for (const tile of land.filter((_, i) => i % 10 === 0)) {
      expect(Math.min(...anchors.map(p => Math.hypot(p.x - tile.x, p.z - tile.z)))).toBeLessThan(
        35,
      );
    }
  });

  it('deduplicates land and returns finite defaults for an empty world', () => {
    const p = { x: 1, z: 2, radius: 1.6 };
    expect(worldFootprint([p, p]).land).toHaveLength(1);
    expect(worldFootprint([]).surface(330)).toEqual({ cx: 0, cz: 0, span: 660 });
    expect(worldFootprint([]).anchors(10, 20, 3)).toEqual([]);
  });
});
