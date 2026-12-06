import { describe, expect, it } from 'vitest';
import type {
  Activity,
  Connection,
  NodeType,
  Section,
} from '../../data-access/roadmap/roadmap.models';
import { prerequisiteRuleMetOf } from '../world-unlock';
import {
  drawableConnections,
  isContentStretch,
  routeEndsOf,
  worldBiomeOf,
  worldSectionOf,
} from './from-nodes';
import type { Module } from './world-types';
import { fogNodeOf } from './fog-spots';
import { genSectionWorld } from './world-gen';

function node(id: string, type: NodeType, extra: Partial<Activity> = {}): Activity {
  return {
    id,
    name: `Nodo ${id}`,
    type,
    isMandatory: true,
    allowedRetries: 1,
    positionX: 0,
    positionY: 0,
    ...extra,
  };
}

/** A start/end boundary as the backend sends it (HU-64): no type, no content of its own. */
function boundary(id: string, kind: 'start' | 'end'): Activity {
  return {
    id,
    name: `Frontera ${id}`,
    boundary: kind,
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
  };
}

function section(activities: Activity[]): Section {
  return { id: 'u1', name: 'Funciones', xpThreshold: 0, order: 2, activities, biome: 'Snow' };
}

function edge(origin: string, destination: string): Connection {
  return { id: `${origin}->${destination}`, nodeOriginId: origin, nodeDestinationId: destination };
}

describe('worldSectionOf (nodes → towers and chests)', () => {
  it('makes every challenge a tower with the contents before it as chests', () => {
    const world = worldSectionOf(
      section([
        node('a', 'theory'),
        node('b', 'theory'),
        node('d1', 'theoretical-challenge'),
        node('c', 'theory', { isMandatory: false }),
        node('ex', 'boss'),
      ]),
    );

    expect(world.modules.map(m => m.id)).toEqual(['d1', 'ex']);
    expect(world.modules[0].attachments.map(x => x.id)).toEqual(['a', 'b']);
    expect(world.modules[1].attachments.map(x => x.id)).toEqual(['c']);
  });

  it('draws an optional node too, as a tower or as a chest (never dropped by mandatory)', () => {
    const world = worldSectionOf(
      section([
        node('a', 'theory', { isMandatory: false }),
        node('c', 'practical-challenge', { isMandatory: false }),
      ]),
    );

    expect(world.modules.map(m => m.id)).toEqual(['c']);
    expect(world.modules[0].attachments.map(x => x.id)).toEqual(['a']);
  });

  it('tags each tower with its kind of challenge (a boss is practical)', () => {
    const world = worldSectionOf(
      section([
        node('t', 'theoretical-challenge'),
        node('p', 'practical-challenge'),
        node('b', 'boss'),
      ]),
    );

    expect(world.modules.map(m => m.challenge)).toEqual(['theoretical', 'practical', 'practical']);
    // The synthetic tower of a section without challenges is not a challenge
    expect(worldSectionOf(section([node('a', 'theory')])).modules[0].challenge).toBeUndefined();
  });

  it('keeps the section data the world uses', () => {
    const world = worldSectionOf(section([node('d1', 'practical-challenge')]));

    expect(world).toMatchObject({ id: 'u1', title: 'Funciones', order: 2, biome: 'snow' });
    expect(world.modules[0].title).toBe('Nodo d1');
  });

  it('gives optional content after the last challenge to the last tower', () => {
    const world = worldSectionOf(
      section([
        node('d1', 'practical-challenge'),
        node('d2', 'practical-challenge'),
        node('a', 'theory', { isMandatory: false }),
      ]),
    );

    expect(world.modules[1].attachments.map(x => x.id)).toEqual(['a']);
  });

  it('places mandatory and optional content using the same node order', () => {
    const world = worldSectionOf(
      section([
        node('d1', 'practical-challenge'),
        node('d2', 'practical-challenge'),
        node('a', 'theory'),
      ]),
    );

    expect(world.modules[1].attachments.map(x => x.id)).toEqual(['a']);
    expect(world.modules[0].attachments).toEqual([]);
  });

  it('puts the chests of a section without challenges in one tower-less content stretch', () => {
    const world = worldSectionOf(section([node('a', 'theory'), node('b', 'milestone')]));

    expect(world.modules).toHaveLength(1);
    expect(world.modules[0].id).toBe('__content_u1');
    expect(isContentStretch(world.modules[0].id)).toBe(true);
    // 'b' (milestone) gets no chest: see worldSectionOf.
    expect(world.modules[0].attachments.map(x => x.id)).toEqual(['a']);
  });

  it('does not take a real challenge or a chest of a unit with challenges for a content stretch', () => {
    const world = worldSectionOf(
      section([node('a', 'theory'), node('d1', 'theoretical-challenge')]),
    );

    expect(world.modules.map(m => m.id)).toEqual(['d1']);
    expect(world.modules.some(m => isContentStretch(m.id))).toBe(false);
    expect(isContentStretch('d1')).toBe(false);
    expect(isContentStretch('__flag_u1')).toBe(false);
  });

  it('gives a milestone node (e.g. "Fundamentos") no chest at all', () => {
    const world = worldSectionOf(
      section([
        node('intro', 'milestone'),
        node('a', 'theory'),
        node('d1', 'theoretical-challenge'),
      ]),
    );

    expect(world.modules.map(m => m.id)).toEqual(['d1']);
    expect(world.modules[0].attachments.map(x => x.id)).toEqual(['a']);
  });

  it('leaves an empty section without towers', () => {
    expect(worldSectionOf(section([])).modules).toEqual([]);
  });

  it('never draws a unit boundary as a chest or as a tower (HU-64)', () => {
    const world = worldSectionOf(
      section([
        boundary('start-1', 'start'),
        node('a', 'theory'),
        node('d1', 'practical-challenge'),
        boundary('end-1', 'end'),
      ]),
    );

    expect(world.modules.map(m => m.id)).toEqual(['d1']);
    expect(world.modules[0].attachments.map(x => x.id)).toEqual(['a']);
    // Neither one reaches the layout: no chest, no tower, no id of a boundary anywhere.
    expect(JSON.stringify(world)).not.toContain('start-1');
    expect(JSON.stringify(world)).not.toContain('end-1');
  });

  it('draws nothing at all for a unit that only carries its boundaries', () => {
    const world = worldSectionOf(section([boundary('start-1', 'start'), boundary('end-1', 'end')]));

    expect(world.modules).toEqual([]);
  });

  it('does not gate a node on an edge of a boundary (the backend wires START to the first node)', () => {
    const unit = section([
      boundary('start-1', 'start'),
      node('a', 'theory'),
      node('d1', 'practical-challenge'),
    ]);
    const connections = [edge('start-1', 'a'), edge('a', 'd1')];

    const world = worldSectionOf(unit, { connections });

    // Only the real prerequisite stays: a boundary is never something the student completes.
    expect(drawableConnections([unit], connections)).toEqual([edge('a', 'd1')]);
    expect(world.modules[0].prerequisites).toEqual(['a']);
    // The chest does not inherit the boundary edge either.
    expect(world.modules[0].attachments[0].prerequisites).toBeUndefined();
  });

  it('derives the chest type from the resource type and never carries the local link (T-42.3)', () => {
    const world = worldSectionOf(
      section([
        node('v', 'theory', { resourceUrl: 'https://youtu.be/x', resourceType: 'video' }),
        node('p', 'theory', { resourceUrl: 'https://drive/x', resourceType: 'pdf' }),
        node('l', 'theory', { resourceUrl: 'https://x' }),
        node('d', 'theory'),
        node('t', 'theoretical-challenge'),
      ]),
    );

    expect(world.modules[0].attachments.map(x => [x.id, x.type])).toEqual([
      ['v', 'video'],
      ['p', 'document'],
      ['l', 'document'],
      ['d', 'document'],
    ]);
    expect(JSON.stringify(world)).not.toContain('https://');
  });

  it('is accepted by the world generator as is', () => {
    const world = worldSectionOf(
      section([node('a', 'theory'), node('d1', 'theoretical-challenge')]),
    );

    const layout = genSectionWorld(world, 'curso-1');

    expect(layout.modules.map(m => m.moduleId)).toContain('d1');
    expect(layout.attachments.map(x => x.attachmentId)).toContain('a');
  });
});

describe('worldSectionOf (prerequisite graph)', () => {
  it('orders the towers by their internal prerequisites, not by section order', () => {
    const world = worldSectionOf(
      section([
        node('t2', 'practical-challenge'),
        node('a', 'theory'),
        node('t1', 'theoretical-challenge'),
      ]),
      { connections: [edge('a', 't1')] },
    );

    expect(world.modules.map(m => m.id)).toEqual(['t2', 't1']);
    // The chest feeds t1, so it travels with t1 and not with the tower drawn before it.
    expect(world.modules[1].attachments.map(x => x.id)).toEqual(['a']);
  });

  it('does not let an external-unit prerequisite reorder the unit', () => {
    const world = worldSectionOf(
      section([node('t2', 'practical-challenge'), node('t1', 'theoretical-challenge')]),
      { connections: [edge('other-unit-node', 't2')] },
    );

    expect(world.modules.map(m => m.id)).toEqual(['t2', 't1']);
  });

  it('falls back to section order when the internal edges close a cycle', () => {
    const world = worldSectionOf(
      section([node('t2', 'practical-challenge'), node('t1', 'theoretical-challenge')]),
      { connections: [edge('t1', 't2'), edge('t2', 't1')] },
    );

    expect(world.modules.map(m => m.id)).toEqual(['t2', 't1']);
  });

  it('keeps section order when the graph has no internal edges', () => {
    const world = worldSectionOf(
      section([node('a', 'theory'), node('t2', 'practical-challenge'), node('t1', 'theory')]),
    );

    expect(world.modules.map(m => m.id)).toEqual(['t2']);
    // No connections: the contents before each tower stay with it, as the world has always drawn.
    expect(world.modules[0].attachments.map(x => x.id)).toEqual(['a', 't1']);
  });

  it('groups a chest with the tower its own rule leads to', () => {
    const activities = [
      node('t1', 'theoretical-challenge'),
      node('a', 'theory'),
      node('t2', 'practical-challenge'),
    ];

    const grouped = worldSectionOf(section(activities), { connections: [edge('a', 't2')] });
    const legacy = worldSectionOf(section(activities));

    expect(grouped.modules.map(m => m.id)).toEqual(['t1', 't2']);
    expect(grouped.modules[0].attachments).toEqual([]);
    expect(grouped.modules[1].attachments.map(x => x.id)).toEqual(['a']);
    // Without connections the chest stays with the tower drawn after it, as before.
    expect(legacy.modules[1].attachments.map(x => x.id)).toEqual(['a']);
  });

  it('carries a chest own prerequisite into the world and fogs it by that node', () => {
    const connections = [edge('a', 'b')];
    const world = worldSectionOf(
      section([node('a', 'theory'), node('b', 'theory'), node('t', 'practical-challenge')]),
      { connections },
    );
    const chests = world.modules[0].attachments;
    const a = chests.find(x => x.id === 'a')!;
    const b = chests.find(x => x.id === 'b')!;

    expect(a.prerequisites).toBeUndefined();
    expect(fogNodeOf(a, 't')).toBe('a');
    expect(b.prerequisites).toEqual(['a']);
    expect(fogNodeOf(b, 't')).toBe('b');
    // The fog of the chest follows its own rule, not its tower: open once 'a' is completed.
    const ruleInput = {
      connections,
      modeOf: () => 'AND' as const,
      completed: new Set(['a']),
    };
    expect(prerequisiteRuleMetOf('b', ruleInput)).toBe(true);
    expect(prerequisiteRuleMetOf('b', { ...ruleInput, completed: new Set<string>() })).toBe(false);
  });

  it('reports the whole rule of a tower and leaves a chest without its own rule on the tower', () => {
    const world = worldSectionOf(section([node('a', 'theory'), node('t', 'practical-challenge')]), {
      connections: [edge('a', 't'), edge('outside', 't')],
    });
    const tower = world.modules[0];

    expect(tower.prerequisites).toEqual(['a', 'outside']);
    expect(world.modules[0].attachments[0].prerequisites).toBeUndefined();
  });
});

describe('worldBiomeOf', () => {
  it('maps the roadmap biomes to the world palette', () => {
    expect(worldBiomeOf('Desert')).toBe('desert');
    expect(worldBiomeOf('Snow')).toBe('snow');
    expect(worldBiomeOf('Nether')).toBe('lava');
    expect(worldBiomeOf('Space')).toBe('space');
    expect(worldBiomeOf('Zombie')).toBe('zombie');
    expect(worldBiomeOf('pirate')).toBe('pirate');
    expect(worldBiomeOf('Forest')).toBe('meadow');
    expect(worldBiomeOf('Japan')).toBe('japan');
    expect(worldBiomeOf('Cyberpunk')).toBe('cyberpunk');
    expect(worldBiomeOf('Cemetery')).toBe('cemetery');
    expect(worldBiomeOf(undefined)).toBe('meadow');
  });
});

describe('recovery node (livesPolicy RECOVERY)', () => {
  it('marks the module of the node that gives a life back', () => {
    const world = worldSectionOf(
      section([
        node('recover', 'practical-challenge', { livesPolicy: 'RECOVERY' }),
        node('normal', 'practical-challenge'),
      ]),
    );

    expect(world.modules.map(m => [m.id, m.recovery])).toEqual([
      ['recover', true],
      ['normal', undefined],
    ]);
  });

  it('carries the flag into the placed world that the engine draws', () => {
    const world = worldSectionOf(
      section([node('recover', 'practical-challenge', { livesPolicy: 'RECOVERY' })]),
    );
    const placed = genSectionWorld(world, 'u1');
    const tower = placed.modules.find(module => module.moduleId === 'recover');

    expect(tower?.recovery).toBe(true);
  });
});

describe('what the student does not see (hideUnavailable)', () => {
  const off = node('off', 'practical-challenge', { available: false });
  const archived = node('arch', 'theoretical-challenge', { challengeUnavailable: true });
  const next = node('next', 'practical-challenge');
  const unit = section([off, archived, next]);
  const edges = [edge('off', 'next'), edge('arch', 'next')];

  it('draws every node for the teacher', () => {
    const world = worldSectionOf(unit, { connections: edges });
    expect(world.modules.map(module => module.id)).toEqual(['off', 'arch', 'next']);
  });

  it('leaves out a node switched off and one with an archived challenge for the student', () => {
    const world = worldSectionOf(unit, { connections: edges, hideUnavailable: true });
    expect(world.modules.map(module => module.id)).toEqual(['next']);
  });

  it('does not let a node the student cannot see fog the next one', () => {
    const world = worldSectionOf(unit, { connections: edges, hideUnavailable: true });
    const tower = world.modules.find(module => module.id === 'next');
    expect(tower?.prerequisites).toBeUndefined();
  });

  it('drops the edges that touch a hidden node, and only for the student', () => {
    expect(drawableConnections([unit], edges)).toHaveLength(2);
    expect(drawableConnections([unit], edges, true)).toHaveLength(0);
  });
});

describe('routeEndsOf (HU-64)', () => {
  function module(id: string, chests: string[], extra: Partial<Module> = {}): Module {
    return {
      id,
      title: id,
      description: '',
      order: 0,
      iconKey: 'generic_book',
      attachments: chests.map(chest => ({ id: chest, title: chest, type: 'document' as const })),
      ...extra,
    };
  }

  it('ties the start to the first chest and the end to the last tower of the route', () => {
    const modules = [module('tower-1', ['chest-a', 'chest-b']), module('tower-2', ['chest-c'])];

    expect(routeEndsOf({ modules })).toEqual({ first: 'chest-a', last: 'tower-2' });
  });

  it('skips the recovery tower, a utility and not a step of the route', () => {
    const modules = [module('tower-1', []), module('recovery', [], { recovery: true })];

    expect(routeEndsOf({ modules })).toEqual({ first: 'tower-1', last: 'tower-1' });
  });

  it('only counts the chests of a unit without challenges, and nothing for an empty unit', () => {
    const stretch = module('__content_unit-1', ['chest-a', 'chest-b']);

    expect(routeEndsOf({ modules: [stretch] })).toEqual({ first: 'chest-a', last: 'chest-b' });
    expect(routeEndsOf({ modules: [] })).toEqual({});
  });
});
