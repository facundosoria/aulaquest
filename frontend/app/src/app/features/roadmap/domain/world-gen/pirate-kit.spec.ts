import { describe, expect, it } from 'vitest';
import { G } from './auto-tiler';
import { BIOME_BUILDINGS } from './world-gen';
import { genOrganicSectionWorld } from './organic-world';
import type { Section } from './world-types';

const directory = `${G}/decoration/pirate`;
const buildings = {
  tower: { model: `${directory}/torre_pirata_tierra.glb` },
  annexes: [`${directory}/oficina_costera_tierra.glb`],
  castle: `${directory}/edificio_barco_jefe.glb`,
  castleScale: 1,
};

describe('pirate building roles', () => {
  it('assigns the gauntlet to challenges, port registry to reading and boss ship to the finale', () => {
    expect(BIOME_BUILDINGS.pirate).toEqual(buildings);
  });

  it.each([1, 10, 100])('uses the supplied structures in a world with %i nodes', count => {
    const section: Section = {
      id: 'pirate-buildings',
      title: 'Pirates',
      description: '',
      order: 1,
      biome: 'pirate',
      modules: Array.from({ length: count }, (_, i) => ({
        id: `node-${i}`,
        title: 'Challenge',
        description: '',
        order: i,
        iconKey: 'generic_sword',
        attachments: [{ id: `reading-${i}`, title: 'Reading', type: 'document' }],
      })),
    };
    const world = genOrganicSectionWorld(section, 'course');
    expect(world.castle.model).toBe(buildings.castle);
    expect(world.castle.s).toBe(1);
    const challenges = world.modules.filter(module => !module.moduleId.startsWith('__'));
    expect(challenges).toHaveLength(count);
    expect(challenges.every(module => module.model === buildings.tower.model)).toBe(true);
    expect(world.attachments).toHaveLength(count);
    expect(world.attachments.every(annex => annex.model === buildings.annexes[0])).toBe(true);
    for (const building of [...challenges, ...world.attachments, world.castle]) {
      expect(
        world.terrain?.entrances?.some(
          entrance => entrance.to.q === building.q && entrance.to.r === building.r,
        ),
      ).toBe(true);
    }
  });
});
