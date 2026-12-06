import { describe, expect, it } from 'vitest';
import type { Activity, NodeType, Section } from '../../data-access/roadmap/roadmap.models';
import { archipelagoSectionsOf, worldZoneOf, zonePortalsOf } from './from-nodes';
import { genSectionWorld } from './world-gen';

function node(id: string, type: NodeType): Activity {
  return {
    id,
    name: `Nodo ${id}`,
    type,
    isMandatory: true,
    allowedRetries: 1,
    positionX: 0,
    positionY: 0,
  };
}

function zone(id: string, name: string, order: number, activities: Activity[]): Section {
  return { id, name, xpThreshold: 0, order, activities, parentSectionId: 'u2' };
}

function roadmap(): Section[] {
  return [
    {
      id: 'u1',
      name: 'Variables',
      xpThreshold: 0,
      order: 1,
      activities: [node('vars', 'theoretical-challenge')],
    },
    {
      id: 'u2',
      name: 'Condicionales',
      xpThreshold: 0,
      order: 2,
      biome: 'Zombie',
      activities: [node('if', 'theoretical-challenge')],
      subsections: [
        zone('cave', 'Cueva de integración', 2, [node('cave-challenge', 'practical-challenge')]),
        zone('forest', 'Bosque de práctica', 1, [
          node('read', 'theory'),
          node('forest-challenge', 'theoretical-challenge'),
        ]),
      ],
    },
  ];
}

describe('zones as small islands of their own (HU-58)', () => {
  it('lists every unit and then one island per zone, zones in their order', () => {
    const islands = archipelagoSectionsOf(roadmap());

    expect(islands.map(island => island.id)).toEqual(['u1', 'u2', 'forest', 'cave']);
  });

  it('tells a zone island which unit it belongs to, and a unit how many zones it has', () => {
    const [vars, conditionals, forest] = archipelagoSectionsOf(roadmap());

    expect(forest.parentId).toBe('u2');
    expect(forest.parentTitle).toBe('Condicionales');
    expect(conditionals.zoneCount).toBe(2);
    expect(vars.zoneCount).toBeUndefined();
    expect(conditionals.parentId).toBeUndefined();
  });

  it('keeps the challenges of a zone off its unit island', () => {
    const [, conditionals, forest] = archipelagoSectionsOf(roadmap());

    expect(conditionals.modules.map(m => m.id)).toEqual(['if']);
    expect(forest.modules.map(m => m.id)).toEqual(['forest-challenge']);
    expect(forest.modules[0].attachments.map(a => a.id)).toEqual(['read']);
  });

  it('gives a zone the biome of its unit', () => {
    const units = roadmap();

    expect(worldZoneOf(units[1].subsections![0], [units[1]]).biome).toBe('zombie');
  });

  it('puts the portals forward on the road, after the unit towers and before the castle', () => {
    const world = {
      ...archipelagoSectionsOf(roadmap())[1],
      portals: [
        { id: 'forest', title: 'Bosque de práctica' },
        { id: 'cave', title: 'Cueva de integración' },
      ],
    };

    const layout = genSectionWorld(world, 'course');
    const towers = layout.modules.filter(m => !m.moduleId.startsWith('__'));
    const portals = layout.portals ?? [];

    expect(towers.length).toBeGreaterThan(0);
    for (const portal of portals) {
      expect(towers.every(tower => portal.q > tower.q)).toBe(true);
      expect(portal.q).toBeLessThan(layout.castle.q);
    }
    // One to each side of the road, alternating
    expect(Math.sign(portals[0].r - portals[1].r)).not.toBe(0);
  });

  it('puts a portal per zone on the unit island, each at the end of its own spur', () => {
    const units = roadmap();
    const world = {
      ...archipelagoSectionsOf(units)[1],
      portals: [
        { id: 'forest', title: 'Bosque de práctica' },
        { id: 'cave', title: 'Cueva de integración' },
      ],
    };

    const layout = genSectionWorld(world, 'course');
    const roads = new Set(layout.roads.map(r => `${r.q},${r.r}`));

    expect(layout.portals?.map(p => [p.zoneId, p.title])).toEqual([
      ['forest', 'Bosque de práctica'],
      ['cave', 'Cueva de integración'],
    ]);
    for (const portal of layout.portals ?? []) {
      expect(roads.has(`${portal.q},${portal.r}`)).toBe(true);
    }
    // Their road is always open (a `__` stretch), never hidden by a challenge's fog
    const portalRoads = layout.roads.filter(r =>
      (layout.portals ?? []).some(p => p.q === r.q && p.r === r.r),
    );
    expect(portalRoads.every(r => r.group?.startsWith('__'))).toBe(true);
  });

  it('keeps the portals apart, and the guide away from all of them', () => {
    const world = {
      ...archipelagoSectionsOf(roadmap())[1],
      portals: ['a', 'b', 'c', 'd'].map(id => ({ id, title: `Zona ${id}` })),
    };

    const layout = genSectionWorld(world, 'course');
    const portals = layout.portals ?? [];
    const hexDist = (a: { q: number; r: number }, b: { q: number; r: number }): number =>
      (Math.abs(a.q - b.q) + Math.abs(a.r - b.r) + Math.abs(a.q + a.r - b.q - b.r)) / 2;

    for (let i = 1; i < portals.length; i++) {
      expect(hexDist(portals[i], portals[i - 1])).toBeGreaterThanOrEqual(3);
    }
    const guide = layout.npcs.find(npc => npc.role === 'librarian')!;
    for (const portal of portals) {
      expect(hexDist(guide, portal)).toBeGreaterThanOrEqual(2);
      expect(hexDist(guide.patrolTo, portal)).toBeGreaterThanOrEqual(2);
    }
  });

  it('has no portals on an island without zones', () => {
    const [vars] = archipelagoSectionsOf(roadmap());

    expect(genSectionWorld(vars, 'course').portals).toEqual([]);
  });

  it('gives a zone island one portal, back to its unit', () => {
    const [, , forest] = archipelagoSectionsOf(roadmap());

    const layout = genSectionWorld(forest, 'course');
    const portals = layout.portals ?? [];

    expect(portals.map(p => [p.zoneId, p.title, p.back])).toEqual([['u2', 'Condicionales', true]]);
    // Next to the spawn: leaving a zone never means walking all of it
    expect(Math.abs(portals[0].q - layout.spawn.q)).toBeLessThanOrEqual(4);
    expect(portals[0].q).toBeLessThan(layout.castle.q);
  });

  it('builds a smaller world for a zone than for a bigger unit', () => {
    const units = roadmap();
    const big: Section = {
      ...units[1],
      activities: ['a', 'b', 'c', 'd'].map(id => node(id, 'theoretical-challenge')),
    };
    const zoneWorld = genSectionWorld(worldZoneOf(units[1].subsections![0], [units[1]]), 'course');
    const unitWorld = genSectionWorld(archipelagoSectionsOf([big])[0], 'course');

    expect(zoneWorld.tiles.length).toBeLessThan(unitWorld.tiles.length);
  });

  describe('zones inside zones', () => {
    /** Condicionales › Bosque de práctica › Claro del bosque. */
    function nested(): { unit: Section; forest: Section; clearing: Section } {
      const unit = roadmap()[1];
      const clearing: Section = {
        ...zone('clearing', 'Claro del bosque', 1, [node('clear', 'theoretical-challenge')]),
        parentSectionId: 'forest',
      };
      const forest = {
        ...unit.subsections!.find(z => z.id === 'forest')!,
        subsections: [clearing],
      };
      return { unit: { ...unit, subsections: [forest] }, forest, clearing };
    }

    it('leaves the deep zones off the archipelago: they are reached from their zone', () => {
      const { unit } = nested();

      expect(archipelagoSectionsOf([unit]).map(island => island.id)).toEqual(['u2', 'forest']);
    });

    it('gives a zone with zones a portal back to its unit and one to each of its zones', () => {
      const { unit, forest } = nested();

      expect(worldZoneOf(forest, [unit]).portals).toEqual([
        { id: 'u2', title: 'Condicionales', back: true },
        { id: 'clearing', title: 'Claro del bosque' },
      ]);
    });

    it('takes a deep zone back to its own zone, with the whole path and the unit biome', () => {
      const { unit, forest, clearing } = nested();

      const world = worldZoneOf(clearing, [unit, forest]);
      expect(world.parentId).toBe('forest');
      expect(world.parentTitle).toBe('Condicionales › Bosque de práctica');
      expect(world.portals).toEqual([{ id: 'forest', title: 'Bosque de práctica', back: true }]);
      expect(world.biome).toBe('zombie');
      expect(world.modules.map(m => m.id)).toEqual(['clear']);
    });
  });

  describe('a zone hidden in Courses (the student does not see it)', () => {
    function withHiddenCave(): Section[] {
      const units = roadmap();
      const conditionals = units[1];
      return [
        units[0],
        {
          ...conditionals,
          subsections: conditionals.subsections!.map(z =>
            z.id === 'cave' ? { ...z, visible: false } : z,
          ),
        },
      ];
    }

    it('gives the student no island for it, and does not count it on its unit', () => {
      const islands = archipelagoSectionsOf(withHiddenCave(), { hideUnavailable: true });

      expect(islands.map(island => island.id)).toEqual(['u1', 'u2', 'forest']);
      expect(islands[1].zoneCount).toBe(1);
    });

    it('gives the student no island for a hidden unit nor for its zones', () => {
      const [vars, conditionals] = roadmap();
      const islands = archipelagoSectionsOf([vars, { ...conditionals, visible: false }], {
        hideUnavailable: true,
      });

      expect(islands.map(island => island.id)).toEqual(['u1']);
    });

    it('gives the student no portal to it on its unit island', () => {
      const conditionals = withHiddenCave()[1];

      expect(zonePortalsOf(conditionals, true).map(portal => portal.id)).toEqual(['forest']);
    });

    it('drops the portal to a hidden zone inside another zone, keeping the way back', () => {
      const conditionals = roadmap()[1];
      const forest = {
        ...conditionals.subsections!.find(z => z.id === 'forest')!,
        subsections: [
          { ...zone('clearing', 'Claro', 1, []), parentSectionId: 'forest', visible: false },
        ],
      };
      const unit = { ...conditionals, subsections: [forest] };

      const zoneIsland = worldZoneOf(forest, [unit], { hideUnavailable: true });
      const archipelagoIsland = archipelagoSectionsOf([unit], { hideUnavailable: true })[1];

      expect(zoneIsland.portals).toEqual([{ id: 'u2', title: 'Condicionales', back: true }]);
      expect(archipelagoIsland.portals).toEqual(zoneIsland.portals);
    });

    it('keeps drawing it for the teaching staff, who has to be able to show it again', () => {
      const islands = archipelagoSectionsOf(withHiddenCave());

      expect(islands.map(island => island.id)).toEqual(['u1', 'u2', 'forest', 'cave']);
      expect(zonePortalsOf(withHiddenCave()[1]).map(portal => portal.id)).toEqual([
        'forest',
        'cave',
      ]);
    });
  });
});
