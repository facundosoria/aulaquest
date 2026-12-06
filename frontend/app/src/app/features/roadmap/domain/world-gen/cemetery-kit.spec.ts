import { describe, expect, it } from 'vitest';
import { G } from './auto-tiler';
import { BIOME_BUILDINGS } from './world-gen';
import { genOrganicSectionWorld } from './organic-world';
import type { Section } from './world-types';

const necropolis = `${G}/decoration/cemetery/necropolis_cementerio.glb`;

describe('cemetery final building', () => {
  it('uses the supplied necropolis as its castle without changing the crypts and annexes', () => {
    expect(BIOME_BUILDINGS.cemetery).toMatchObject({ castle: necropolis, castleScale: 1 });
    expect(BIOME_BUILDINGS.cemetery?.tower?.model).toContain('/crypt_small.glb');
    expect(BIOME_BUILDINGS.cemetery?.annexes).toHaveLength(3);
  });

  it.each([1, 10, 100])('retains the final entrance in a cemetery with %i nodes', count => {
    const section: Section = {
      id: 'necropolis',
      title: 'Cemetery',
      description: '',
      order: 1,
      biome: 'cemetery',
      modules: Array.from({ length: count }, (_, i) => ({
        id: `node-${i}`,
        title: 'Challenge',
        description: '',
        order: i,
        iconKey: 'generic_sword',
        attachments: [],
      })),
    };
    const world = genOrganicSectionWorld(section, 'course');
    expect(world.castle.model).toBe(necropolis);
    expect(world.castle.s).toBe(1);
    expect(
      world.terrain?.entrances?.some(
        entrance => entrance.to.q === world.castle.q && entrance.to.r === world.castle.r,
      ),
    ).toBe(true);
  });
});
