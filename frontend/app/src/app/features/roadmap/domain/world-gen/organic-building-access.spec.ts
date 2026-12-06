import { describe, expect, it } from 'vitest';
import { genOrganicSectionWorld } from './organic-world';
import { WORLD_BIOMES } from './world-gen';
import { getRoadModelAndRot } from './auto-tiler';
import { NB, dd, faceDoor, key } from './hex-math';
import { JAPAN_KIT } from './japan-kit';

describe('organic building access', () => {
  it.each(WORLD_BIOMES)(
    'connects every entrance without routing streets through buildings in %s',
    biome => {
      const world = genOrganicSectionWorld(
        {
          id: 'entrances',
          title: 'Access',
          description: '',
          order: 1,
          biome,
          modules: Array.from({ length: 10 }, (_, i) => ({
            id: `node-${i}`,
            title: 'Node',
            description: '',
            order: i,
            iconKey: 'generic_sword',
            attachments: [
              { id: `a-${i}`, title: 'Read', description: '', type: 'document' as const },
            ],
          })),
        },
        'course',
      );
      const destinations = [
        ...world.modules.filter(m => !m.moduleId.startsWith('__flag')),
        ...world.attachments,
        world.castle,
        ...world.hqs,
        ...(world.portals ?? []),
        ...world.decor.filter(d => biome === 'japan' && d.model === JAPAN_KIT.house),
      ];
      expect(world.terrain?.entrances).toHaveLength(destinations.length);
      for (const target of destinations) {
        const entrance = world.terrain!.entrances!.find(
          e => key(e.to.q, e.to.r) === key(target.q, target.r),
        )!;
        expect(entrance).toBeDefined();
        const approach = [entrance.from, ...(entrance.via ?? []), entrance.to];
        for (let i = 1; i < approach.length; i++) expect(dd(approach[i - 1], approach[i])).toBe(1);
        const doorstep = approach[approach.length - 2];
        expect(
          Math.abs(target.rotY - faceDoor(target.q, target.r, doorstep.q, doorstep.r)),
        ).toBeLessThan(1e-6);
        const road = world.roads.find(r => r.q === entrance.from.q && r.r === entrance.from.r)!;
        expect(road).toBeDefined();
        expect(world.roads.some(r => r.q === target.q && r.r === target.r)).toBe(false);
        const firstStep = approach[1];
        const direction = NB.findIndex(
          ([q, r]) => entrance.from.q + q === firstStep.q && entrance.from.r + r === firstStep.r,
        );
        const masks = Array.from({ length: 64 }, (_, mask) => mask).filter(mask => {
          const tile = getRoadModelAndRot(NB.flatMap((_, i) => (mask & (1 << i) ? [i] : [])));
          return tile.model === road.model && Math.abs(tile.rotY - road.rotY) < 1e-6;
        });
        expect(masks.some(mask => (mask & (1 << direction)) !== 0)).toBe(true);
      }
    },
  );
});
