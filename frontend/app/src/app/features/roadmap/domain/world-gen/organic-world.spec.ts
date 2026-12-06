import { describe, expect, it } from 'vitest';
import { genOrganicSectionWorld } from './organic-world';
import { NB, dd, key } from './hex-math';
import { hexTerrainCanStep } from './hex-terrain-data';
import type { Section } from './world-types';
import { JAPAN_KIT } from './japan-kit';
import { WORLD_BIOMES } from './world-gen';

function section(count: number, biome: Section['biome'] = 'japan'): Section {
  return {
    id: 'organic',
    title: 'World',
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

describe('organic hex worlds', () => {
  it.each(WORLD_BIOMES)(
    'preserves content and connects the terrain in %s',
    biome => {
      for (const count of [1, 5, 10, 50, 100, 200]) {
        const input = section(count, biome),
          before = structuredClone(input),
          world = genOrganicSectionWorld(input, 'course');
        expect(input).toEqual(before);
        expect(world.terrain?.style).toBe(biome);
        expect(world.modules.filter(m => !m.moduleId.startsWith('__'))).toHaveLength(count);
        expect(world.attachments).toHaveLength(count);
        const walk = new Set([...world.tiles, ...world.roads].map(p => key(p.q, p.r)));
        const reached = new Set([key(world.spawn.q, world.spawn.r)]),
          queue = [world.spawn];
        for (const p of queue)
          for (const [dq, dr] of NB) {
            const n = { q: p.q + dq, r: p.r + dr },
              k = key(n.q, n.r);
            if (walk.has(k) && !reached.has(k) && hexTerrainCanStep(world.terrain!, p, n)) {
              queue.push(n);
              reached.add(k);
            }
          }
        expect(reached.size).toBe(walk.size);
        const destinations = [
          ...world.modules.filter(m => !m.moduleId.startsWith('__flag')),
          ...world.attachments,
          world.castle,
          ...(world.portals ?? []),
        ];
        for (const p of destinations) {
          expect(walk.has(key(p.q, p.r))).toBe(true);
          expect(world.roads.some(r => dd(r, p) === 1)).toBe(true);
        }
        expect(new Set(destinations.map(p => key(p.q, p.r))).size).toBe(destinations.length);
        expect(world.waters.some(p => walk.has(key(p.q, p.r)))).toBe(false);
        expect(world.terrain!.stairs.length).toBeGreaterThan(0);
      }
    },
    60_000,
  );
  it('has variable spacing, distinct terrain features and the original Japanese landmarks', () => {
    const worlds = (['japan', 'snow', 'lava'] as const).map(b =>
      genOrganicSectionWorld(section(50, b), 'course'),
    );
    for (const w of worlds) {
      const nodes = w.modules.filter(m => !m.moduleId.startsWith('__'));
      const gaps = new Set(nodes.map((m, i) => (i ? dd(m, nodes[i - 1]) : 0)).filter(Boolean));
      expect(gaps.size).toBeGreaterThan(4);
      expect(new Set(w.terrain!.scenes.map(s => s.kind)).size).toBeGreaterThan(2);
      expect(w.terrain!.cells.some(t => t.surface !== 'land')).toBe(true);
    }
    expect(
      worlds[0].modules
        .filter(m => !m.moduleId.startsWith('__'))
        .every(m => m.model === JAPAN_KIT.pagoda),
    ).toBe(true);
    expect(worlds[0].decor.some(d => d.model === JAPAN_KIT.tree)).toBe(true);
    expect(worlds[2].volcanoes.length).toBeGreaterThan(0);
    expect(worlds[0].tiles).not.toEqual(worlds[1].tiles);
    expect(worlds[1].tiles).not.toEqual(worlds[2].tiles);
  });
  it.each(WORLD_BIOMES)('preserves stable node assignments while editing %s', biome => {
    const a = genOrganicSectionWorld(section(10, biome), 'course'),
      b = genOrganicSectionWorld(section(100, biome), 'course');
    for (const p of a.modules.filter(m => !m.moduleId.startsWith('__'))) {
      const n = b.modules.find(n => n.moduleId === p.moduleId)!;
      expect([n.q, n.r]).toEqual([p.q, p.r]);
    }
    const reduced = section(100, biome);
    reduced.modules.splice(3, 4);
    const c = genOrganicSectionWorld(reduced, 'course', { previous: b });
    for (const p of c.modules.filter(m => !m.moduleId.startsWith('__'))) {
      const n = b.modules.find(n => n.moduleId === p.moduleId)!;
      expect([n.q, n.r]).toEqual([p.q, p.r]);
    }
    expect(genOrganicSectionWorld(section(10, biome), 'course')).toEqual(a);
    expect(
      genOrganicSectionWorld(section(10, biome), 'course', { seed: 'another' }).tiles,
    ).not.toEqual(a.tiles);
  });
});
