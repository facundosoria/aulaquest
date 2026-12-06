import { describe, expect, it } from 'vitest';
import { genSectionWorld, NB, WORLD_BIOMES } from './world-gen';
import type { Section } from './world-types';

const section = (count: number): Section => ({
  id: 'growing-unit',
  title: 'Growing unit',
  description: '',
  order: 0,
  modules: Array.from({ length: count }, (_, i) => ({
    id: `node-${i}`,
    title: `Node ${i}`,
    description: '',
    order: i,
    iconKey: 'generic_sword',
    attachments: [],
  })),
});

const key = (t: { q: number; r: number }): string => `${t.q},${t.r}`;

describe('world generation as a unit grows', () => {
  it.each(WORLD_BIOMES)(
    '%s surrounds every district with terrain in a large initial world',
    biome => {
      const world = genSectionWorld({ ...section(24), biome }, 'course');
      const land = new Set([...world.tiles, ...world.roads].map(key));
      const bare = world.roads
        .filter(road => road.group?.startsWith('node-'))
        .filter(road => NB.some(([dq, dr]) => !land.has(key({ q: road.q + dq, r: road.r + dr }))));

      expect(bare.map(key)).toEqual([]);
    },
  );

  it('keeps scenery beside later nodes after repeated additions', () => {
    for (const count of [4, 12, 24]) {
      const world = genSectionWorld(section(count), 'course');
      const last = world.modules.find(m => m.moduleId === `node-${count - 1}`)!;
      const nearbyDecor = world.decor.filter(d => Math.abs(d.q - last.q) <= 12);
      expect(nearbyDecor.length, `scenery near the last of ${count} nodes`).toBeGreaterThan(0);
      expect(world.modules.filter(m => !m.moduleId.startsWith('__'))).toHaveLength(count);
      expect(genSectionWorld(section(count), 'course')).toEqual(world);
    }
  });

  it('backs the entire shore with water after growing past the old tile budget', () => {
    const world = genSectionWorld(section(24), 'course');
    const land = new Set([...world.tiles, ...world.roads, ...world.islets].map(key));
    const water = new Set(world.waters.map(key));
    const gaps = world.tiles.flatMap(t =>
      NB.map(([dq, dr]) => key({ q: t.q + dq, r: t.r + dr })).filter(
        k => !land.has(k) && !water.has(k),
      ),
    );
    expect(gaps).toEqual([]);
  });

  it('keeps terrain and scenery when more reading nodes are added to an existing district', () => {
    for (const count of [2, 20, 60]) {
      const unit = section(1);
      unit.modules[0].attachments = Array.from({ length: count }, (_, i) => ({
        id: `reading-${i}`,
        title: `Reading ${i}`,
        type: 'document',
      }));
      const world = genSectionWorld(unit, 'course');
      const land = new Set([...world.tiles, ...world.roads].map(key));
      expect(world.attachments).toHaveLength(count);
      for (const attachment of world.attachments) {
        expect(
          NB.every(([dq, dr]) => land.has(key({ q: attachment.q + dq, r: attachment.r + dr }))),
        ).toBe(true);
      }
      const last = world.attachments.at(-1)!;
      expect(world.decor.some(d => Math.abs(d.q - last.q) <= 12)).toBe(true);
      expect(world.waters.every(t => !land.has(key(t)))).toBe(true);
      const sceneryGround = new Set([...world.tiles, ...world.islets].map(key));
      expect(world.decor.every(t => sceneryGround.has(key(t)))).toBe(true);
    }
  });
});
