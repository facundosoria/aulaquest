import { describe, expect, it } from 'vitest';
import { genCitySectionWorld, cityHeight, cityCanStep } from './city-world';
import { WORLD_BIOMES } from './world-gen';
import { NB, key } from './hex-math';
import type { Section } from './world-types';

function section(count: number, biome: Section['biome'] = 'japan'): Section {
  return {
    id: 'city',
    title: 'City',
    description: '',
    order: 1,
    biome,
    modules: Array.from({ length: count }, (_, i) => ({
      id: `node-${i}`,
      title: `Node ${i}`,
      description: '',
      order: i,
      iconKey: 'generic_sword',
      challenge: 'theoretical',
      prerequisites: i ? [`node-${i - 1}`] : [],
      attachments: [{ id: `annex-${i}`, title: 'Read', type: 'document', description: '' }],
    })),
  };
}

describe('continuous city worlds', () => {
  it.each(WORLD_BIOMES)(
    'keeps content and all roads connected in %s',
    biome => {
      for (const count of [1, 5, 10, 50, 100, 200]) {
        const input = section(count, biome),
          original = structuredClone(input);
        const layout = genCitySectionWorld(input, 'course');
        expect(input).toEqual(original);
        expect(layout.city).toBe(true);
        expect(layout.modules.filter(m => !m.moduleId.startsWith('__'))).toHaveLength(count);
        expect(layout.attachments).toHaveLength(count);
        const walk = new Set([...layout.tiles, ...layout.roads].map(t => key(t.q, t.r)));
        const reached = new Set([key(layout.spawn.q, layout.spawn.r)]),
          queue = [layout.spawn];
        for (const t of queue)
          for (const [dq, dr] of NB) {
            const next = { q: t.q + dq, r: t.r + dr },
              k = key(next.q, next.r);
            if (walk.has(k) && !reached.has(k) && cityCanStep(t, next)) {
              reached.add(k);
              queue.push(next);
            }
          }
        expect(reached.size).toBe(walk.size);
        const roads = new Set(layout.roads.map(t => key(t.q, t.r)));
        for (const m of [
          ...layout.modules.filter(m => !m.moduleId.startsWith('__flag')),
          ...layout.attachments,
          layout.castle,
        ]) {
          expect(walk.has(key(m.q, m.r))).toBe(true);
          expect(roads.has(key(m.q, m.r))).toBe(false);
          expect(NB.some(([q, r]) => roads.has(key(m.q + q, m.r + r)))).toBe(true);
        }
        const xs = layout.tiles.map(t => t.q + t.r / 2),
          zs = layout.tiles.map(t => t.r * 0.866);
        const width = Math.max(...xs) - Math.min(...xs),
          depth = Math.max(...zs) - Math.min(...zs);
        expect(Math.max(width, depth) / Math.min(width, depth)).toBeLessThan(3);
        expect(layout.boundR).toBeLessThan(count <= 100 ? 150 : 250);
        expect(layout.rewardChestArea).toBeDefined();
      }
    },
    60_000,
  );
  it('keeps existing destinations fixed as more nodes are added', () => {
    const a = genCitySectionWorld(section(10), 'course'),
      b = genCitySectionWorld(section(100), 'course');
    for (const m of a.modules.filter(m => !m.moduleId.startsWith('__'))) {
      const later = b.modules.find(n => n.moduleId === m.moduleId)!;
      expect([later.q, later.r, later.prerequisites]).toEqual([m.q, m.r, m.prerequisites]);
    }
    expect(genCitySectionWorld(section(10), 'course')).toEqual(a);
    expect(b.rewardChestArea).toEqual(a.rewardChestArea);
  });
  it('provides smooth street ramps and distinct heights away from them', () => {
    expect(cityHeight(3, 3)).toBe(0);
    expect(cityHeight(3, 10)).toBeGreaterThan(0);
    let previous = cityHeight(0, 4);
    for (let r = 4; r <= 10; r += 0.1) {
      const h = cityHeight(0, r);
      expect(Math.abs(h - previous)).toBeLessThan(0.1);
      previous = h;
    }
  });
});
