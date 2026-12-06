import { describe, expect, it } from 'vitest';
import { genOrganicSectionWorld } from './organic-world';
import { dd } from './hex-math';
import type { Section } from './world-types';
import {
  ZOMBIE_MODELS,
  ZOMBIE_DEAD_TREE,
  ZOMBIE_CAMPFIRE,
  isZombieCharacter,
} from './zombie-assets';

function section(count: number): Section {
  return {
    id: 'zombie-decor',
    title: 'Abandoned town',
    description: '',
    order: 1,
    biome: 'zombie',
    modules: Array.from({ length: count }, (_, i) => ({
      id: `n-${i}`,
      title: 'Node',
      description: '',
      order: i,
      iconKey: 'generic_sword',
      attachments: [],
    })),
  };
}

describe('organic zombie scenery', () => {
  it.each([1, 10, 50, 100, 200])(
    'uses occasional human-scale roadside lamps for %s nodes',
    count => {
      const layout = genOrganicSectionWorld(section(count), 'course');
      const lamps = layout.decor.filter(d => d.model === ZOMBIE_MODELS.streetLight);
      expect(lamps.length).toBeLessThanOrEqual(Math.max(1, Math.ceil(count / 10)));
      if (count >= 50) expect(lamps.length).toBeGreaterThan(0);
      for (const lamp of lamps) {
        expect(lamp.s).toBeLessThanOrEqual(0.8);
        expect(layout.roads.some(road => dd(road, lamp) === 1)).toBe(true);
        expect(
          layout.modules.every(
            building => building.moduleId.startsWith('__flag') || dd(building, lamp) >= 2,
          ),
        ).toBe(true);
        expect(lamps.every(other => other === lamp || dd(lamp, other) >= 9)).toBe(true);
      }
    },
  );

  it('leaves open ground and varies the abandoned-town scenery without forests of tall props', () => {
    const layout = genOrganicSectionWorld(section(100), 'course');
    expect(layout.decor.length / layout.tiles.length).toBeLessThan(0.18);
    expect(new Set(layout.decor.map(d => d.model)).size).toBeGreaterThanOrEqual(6);
    expect(layout.decor.filter(d => d.model === ZOMBIE_DEAD_TREE).length).toBeLessThanOrEqual(25);
    expect(layout.decor.filter(d => isZombieCharacter(d.model)).length).toBeLessThanOrEqual(3);
    expect(layout.decor.filter(d => d.model === ZOMBIE_CAMPFIRE).length).toBeLessThanOrEqual(2);
    expect(genOrganicSectionWorld(section(10), 'course')).toEqual(
      genOrganicSectionWorld(section(10), 'course'),
    );
  });
});
