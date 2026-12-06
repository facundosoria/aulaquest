import { describe, expect, it } from 'vitest';

import type { Activity, Connection, Section } from '../data-access/roadmap/roadmap.models';
import {
  onlySelectedPrerequisites,
  optionIdsOf,
  optionNameOf,
  prerequisiteOptionsForNewNode,
  prerequisiteOptionsOf,
  ruleNamesSection,
} from './prerequisite-options';

function node(id: string, extra: Partial<Activity> = {}): Activity {
  return {
    id,
    name: `Nodo ${id}`,
    type: 'theory',
    isMandatory: true,
    positionX: 0,
    positionY: 0,
    ...extra,
  };
}

function section(id: string, activities: Activity[] = [], extra: Partial<Section> = {}): Section {
  return { id, name: `Unidad ${id}`, xpThreshold: 0, order: 1, activities, ...extra };
}

function edge(from: string, to: string): Connection {
  return { id: `${from}->${to}`, nodeOriginId: from, nodeDestinationId: to };
}

/**
 * Unidad u1 (a, b, the optional o and the start boundary) with the subsection z1 (c), and Unidad
 * u2 (d, e). The node being edited is normally one of them.
 */
const SECTIONS: Section[] = [
  section(
    'u1',
    [
      node('a'),
      node('b'),
      node('o', { isMandatory: false }),
      {
        id: 'start',
        name: 'Inicio',
        isMandatory: true,
        boundary: 'start',
        positionX: 0,
        positionY: 0,
      },
    ],
    {
      subsections: [section('z1', [node('c')], { parentSectionId: 'u1' })],
    },
  ),
  section('u2', [node('d'), node('e')], { order: 2 }),
];

describe('onlySelectedPrerequisites', () => {
  it('keeps only the selected elements, blocking a section kept just to hold one of them', () => {
    const tree = onlySelectedPrerequisites(
      prerequisiteOptionsOf(SECTIONS, [], '').sections,
      new Set(['c', 'u2']),
    );

    expect(tree.map(section => [section.element.id, section.element.blocked])).toEqual([
      ['u1', true],
      ['u2', false],
    ]);
    expect(tree[0].nodes).toEqual([]);
    expect(tree[0].sections.map(section => section.nodes.map(node => node.id))).toEqual([['c']]);
    expect(tree[1].nodes).toEqual([]);
    expect(
      onlySelectedPrerequisites(prerequisiteOptionsOf(SECTIONS, [], 'd').sections, new Set()),
    ).toEqual([]);
  });
});

describe('prerequisiteOptionsForNewNode', () => {
  it('offers the same nodes as for a saved node, since the new one has nothing to exclude', () => {
    const options = prerequisiteOptionsForNewNode(SECTIONS, [], 'u2');

    expect(options.elements.filter(element => element.kind === 'node').map(e => e.id)).toEqual([
      'a',
      'b',
      'c',
      'd',
      'e',
    ]);
  });

  it('blocks the unit the node will live in, so it cannot require its own container', () => {
    const options = prerequisiteOptionsForNewNode(SECTIONS, [], 'u2');
    const blocked = (id: string): boolean | undefined =>
      options.elements.find(element => element.id === id)?.blocked;

    expect(blocked('u2')).toBe(true);
    expect(blocked('u1')).toBe(false);
  });

  it('keeps the nodes of that unit pickable and its row open: a node may require one of its unit', () => {
    const options = prerequisiteOptionsForNewNode(SECTIONS, [], 'u2');
    const own = options.sections.find(entry => entry.element.id === 'u2');

    expect(own?.element.self).toBeFalsy();
    expect(own?.nodes.map(node => node.id)).toEqual(['d', 'e']);
    expect(own?.nodes.every(node => !node.blocked)).toBe(true);
  });

  it('blocks a subsection and every unit above it', () => {
    const options = prerequisiteOptionsForNewNode(SECTIONS, [], 'z1');
    const blocked = (id: string): boolean | undefined =>
      options.elements.find(element => element.id === id)?.blocked;

    expect(blocked('z1')).toBe(true);
    expect(blocked('u1')).toBe(true);
    expect(blocked('u2')).toBe(false);
  });
});

describe('prerequisiteOptionsOf', () => {
  it('offers every mandatory node of the course, whatever its unit and its order', () => {
    const options = prerequisiteOptionsOf(SECTIONS, [], 'd');

    expect(options.elements.filter(element => element.kind === 'node').map(e => e.id)).toEqual([
      'a',
      'b',
      'c',
      'e',
    ]);
  });

  it('leaves out the node of the rule, the optional nodes and the boundaries', () => {
    const ids = new Set(
      optionIdsOf(prerequisiteOptionsOf(SECTIONS, [], 'd'), true).map(ref => ref.id),
    );

    expect(ids.has('d')).toBe(false);
    expect(ids.has('o')).toBe(false);
    expect(ids.has('start')).toBe(false);
  });

  it('never offers a life-recovery node, not even to a node that does not exist yet', () => {
    const withRecovery: Section[] = [
      section('u1', [
        node('a'),
        node('r', { type: 'practical-challenge', livesPolicy: 'RECOVERY' }),
      ]),
      section('u2', [node('d')], { order: 2 }),
    ];
    const nodeIds = (options: ReturnType<typeof prerequisiteOptionsOf>): string[] =>
      options.elements.filter(element => element.kind === 'node').map(element => element.id);

    expect(nodeIds(prerequisiteOptionsOf(withRecovery, [], 'd'))).toEqual(['a']);
    expect(nodeIds(prerequisiteOptionsForNewNode(withRecovery, [], 'u2'))).toEqual(['a', 'd']);
  });

  it('offers a life-recovery node nothing new, only what it has saved to take it out', () => {
    const recovery = node('r', {
      type: 'practical-challenge',
      livesPolicy: 'RECOVERY',
      rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
    });
    const options = prerequisiteOptionsOf(
      [section('u1', [node('a'), node('b'), recovery]), section('u2', [node('d')])],
      [],
      'r',
    );

    expect(options.elements.map(element => [element.kind, element.id])).toEqual([
      ['section', 'u1'],
      ['node', 'a'],
    ]);
    expect(
      prerequisiteOptionsOf(
        [section('u1', [node('a'), node('r', { livesPolicy: 'RECOVERY' })])],
        [],
        'r',
      ).elements,
    ).toEqual([]);
  });

  it('lets the caller say whether the owner may require, whatever its saved policy', () => {
    const recovery = node('r', {
      type: 'practical-challenge',
      livesPolicy: 'RECOVERY',
      rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
    });
    const sections = [section('u1', [node('a'), node('b'), recovery]), section('u2', [node('d')])];
    const nodeIds = (options: ReturnType<typeof prerequisiteOptionsOf>): [string, boolean][] =>
      options.elements
        .filter(element => element.kind === 'node')
        .map(element => [element.id, element.blocked]);

    // Switched back to a standard node: everything is offered again, nothing blocked.
    expect(nodeIds(prerequisiteOptionsOf(sections, [], 'r', true))).toEqual([
      ['a', false],
      ['b', false],
      ['d', false],
    ]);
    // A standard node being turned into a recovery one: only what it has saved (here, nothing).
    expect(
      nodeIds(prerequisiteOptionsOf([section('u1', [node('a'), node('s')])], [], 's', false)),
    ).toEqual([]);
  });

  it('lists the saved-only offer in course order: a section, its nodes, then its subsections', () => {
    const recovery = node('r', {
      type: 'practical-challenge',
      livesPolicy: 'RECOVERY',
      rule: {
        op: 'AND',
        operands: [
          { elementId: 'a', elementType: 'NODE' },
          { elementId: 'c', elementType: 'NODE' },
        ],
      },
    });
    const sections = [
      section('u1', [node('a'), recovery], {
        subsections: [section('z1', [node('c')], { parentSectionId: 'u1' })],
      }),
    ];

    expect(prerequisiteOptionsOf(sections, [], 'r').elements.map(element => element.id)).toEqual([
      'u1',
      'a',
      'z1',
      'c',
    ]);
  });

  it('offers units and subsections as elements of their own, with the path of a subsection', () => {
    const options = prerequisiteOptionsOf(SECTIONS, [], 'd');
    const sections = options.elements.filter(element => element.kind === 'section');

    expect(sections.map(element => element.id)).toEqual(['u1', 'z1', 'u2']);
    expect(sections.find(element => element.id === 'u1')?.path).toBe('');
    expect(sections.find(element => element.id === 'z1')?.path).toBe('Unidad u1');
    expect(optionNameOf(options, 'z1')).toBe('Unidad z1');
  });

  it('keeps the order of the course: a section, its nodes and then its subsections', () => {
    const options = prerequisiteOptionsOf(SECTIONS, [], 'd');

    expect(options.elements.map(element => element.id)).toEqual([
      'u1',
      'a',
      'b',
      'z1',
      'c',
      'u2',
      'e',
    ]);
  });

  it('blocks a node whose prerequisite would close a requires cycle', () => {
    const options = prerequisiteOptionsOf(SECTIONS, [edge('d', 'e')], 'd');
    const byId = new Map(options.elements.map(element => [element.id, element]));

    expect(byId.get('e')?.blocked).toBe(true);
    expect(byId.get('a')?.blocked).toBe(false);
  });

  it('blocks a section that holds the node: requiring it would ask the node to come before itself', () => {
    const inOwnUnit = prerequisiteOptionsOf(SECTIONS, [], 'a');
    const ids = (options: ReturnType<typeof prerequisiteOptionsOf>): Map<string, boolean> =>
      new Map(options.elements.map(element => [element.id, element.blocked]));

    // The node sits in u1, so u1 is blocked; its subsection z1 and the other unit are not.
    expect(ids(inOwnUnit).get('u1')).toBe(true);
    expect(ids(inOwnUnit).get('z1')).toBe(false);
    expect(ids(inOwnUnit).get('u2')).toBe(false);

    // A node inside the subsection blocks both the subsection and its unit.
    const inSubsection = ids(prerequisiteOptionsOf(SECTIONS, [], 'c'));
    expect(inSubsection.get('z1')).toBe(true);
    expect(inSubsection.get('u1')).toBe(true);
  });

  it('keeps a saved prerequisite pickable even when it would be blocked', () => {
    // `e` is already required by `d` (edge e -> d) and the other direction closes a cycle.
    const options = prerequisiteOptionsOf(SECTIONS, [edge('e', 'd'), edge('d', 'e')], 'd');
    const byId = new Map(options.elements.map(element => [element.id, element]));

    expect(byId.get('e')?.blocked).toBe(false);
  });

  it('reads the saved rule of a node with groups as its prerequisites', () => {
    const grouped: Section[] = [
      section('u1', [
        node('a', {
          rule: { op: 'AND', operands: [{ op: 'OR', operands: [{ elementId: 'b' }] }] },
        }),
        node('b', { isMandatory: false }),
      ]),
      section('u2', [node('c')], { order: 2 }),
    ];
    const options = prerequisiteOptionsOf(grouped, [], 'a');
    const byId = new Map(options.elements.map(element => [element.id, element]));

    // The optional node is kept because the saved rule names it, so it can be taken out.
    expect(byId.has('b')).toBe(true);
    expect(byId.get('b')?.blocked).toBe(false);
  });

  it('tells whether a rule names a section, which only the tree form can say', () => {
    const options = prerequisiteOptionsOf(SECTIONS, [], 'd');

    expect(
      ruleNamesSection(options, [
        { id: 'a', kind: 'node' },
        { id: 'e', kind: 'node' },
      ]),
    ).toBe(false);
    expect(
      ruleNamesSection(options, [
        { id: 'a', kind: 'node' },
        { id: 'u2', kind: 'section' },
      ]),
    ).toBe(true);
  });
});

describe('mixed prerequisite options', () => {
  it('blocks a node whose dependency through a typed section rule creates a cycle', () => {
    const sections = [
      section('u1', [node('a')]),
      section('u2', [node('b')], {
        rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
      }),
    ];
    const options = prerequisiteOptionsOf(sections, [], 'a');
    expect(options.elements.find(item => item.kind === 'node' && item.id === 'b')?.blocked).toBe(
      true,
    );
  });
});

describe('typed prerequisite identities', () => {
  it('keeps node and section identities distinct when their ids coincide', () => {
    const options = {
      sections: [],
      elements: [
        { id: 'same', kind: 'node' as const, name: 'Node', path: '', blocked: false },
        { id: 'same', kind: 'section' as const, name: 'Section', path: '', blocked: false },
      ],
    };
    expect(optionIdsOf(options, true)).toEqual([
      { id: 'same', kind: 'node' },
      { id: 'same', kind: 'section' },
    ]);
    expect(ruleNamesSection(options, [{ id: 'same', kind: 'node' }])).toBe(false);
    expect(ruleNamesSection(options, [{ id: 'same', kind: 'section' }])).toBe(true);
  });
});
