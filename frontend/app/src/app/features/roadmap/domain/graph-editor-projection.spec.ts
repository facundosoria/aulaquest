import { describe, expect, it } from 'vitest';

import type {
  Activity,
  Connection,
  RoadmapRelation,
  RuleGroup,
  Section,
} from '../data-access/roadmap/roadmap.models';
import {
  EDITOR_COLUMNS,
  EDITOR_COLUMN_GAP,
  EDITOR_ROW_GAP,
  EDITOR_UNIT_GAP,
  editorActivitiesByIdOf,
  editorCanvasRelationsOf,
  editorCanvasUnitsOf,
  editorNodesByIdOf,
  editorOwnerRelationRowsOf,
  editorRegionLinksOf,
  editorSelectedUnitOf,
  editorGraphEdgesOf,
  editorNodesOf,
  editorRelationsOf,
  editorUnitsOf,
  savedNodeRuleOf,
  visibleEditorRelations,
  type EditorRelation,
  type EditorRelationFilter,
} from './graph-editor-projection';

function unit(id: string, count: number): Section {
  const activities: Activity[] = Array.from({ length: count }, (_, index) => ({
    id: `${id}-${index}`,
    name: `${id} ${index}`,
    type: 'theory',
    isMandatory: true,
    positionX: 0,
    positionY: 0,
  }));
  return { id, name: id, order: 0, xpThreshold: 0, activities };
}

/** An editable, mandatory theory node; `extra` overrides any field. */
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

/** A START/END node the system wires to its unit: never drawn and never a relation end. */
function boundary(id: string, side: 'start' | 'end' = 'start'): Activity {
  return { id, name: id, isMandatory: false, positionX: 0, positionY: 0, boundary: side };
}

/** A node saved without a type: not editable, so the editor leaves it out like a boundary. */
function untyped(id: string): Activity {
  return { id, name: id, isMandatory: true, positionX: 0, positionY: 0 };
}

/** A unit or zone holding the given nodes. */
function section(id: string, activities: Activity[] = [], extra: Partial<Section> = {}): Section {
  return { id, name: `Unidad ${id}`, order: 0, xpThreshold: 0, activities, ...extra };
}

/** A legacy prerequisite edge: `to` cannot be entered before `from`. */
function edge(from: string, to: string, id = `${from}->${to}`): Connection {
  return { id, nodeOriginId: from, nodeDestinationId: to };
}

/** A persisted informational node relation; `RECOMMENDS` and visible unless said otherwise. */
function relation(
  id: string,
  sourceId: string,
  targetId: string,
  extra: Partial<RoadmapRelation> = {},
): RoadmapRelation {
  return {
    id,
    sourceId,
    targetId,
    relationType: 'RECOMMENDS',
    visible: true,
    affectsUnlock: false,
    element: 'node',
    ...extra,
  };
}

// The editor's node layout (graph-editor-projection.ts, editorNodesOf): one band per unit in
// display order, wrapped every EDITOR_COLUMNS nodes. It must depend only on ids and order, so the
// list and the first version of the graph never move a node because unrelated data changed.
describe('editorNodesOf layout', () => {
  it('wraps a long unit into rows so no row is wider than the column limit', () => {
    const nodes = editorNodesOf([unit('u1', 12), unit('u2', 2)]);
    const xs = new Set(nodes.map(node => node.x));

    expect(xs.size).toBe(EDITOR_COLUMNS);
    const u1 = nodes.filter(node => node.unitId === 'u1');
    expect(new Set(u1.map(node => node.y)).size).toBe(Math.ceil(12 / EDITOR_COLUMNS));
    expect(u1[EDITOR_COLUMNS].x).toBe(u1[0].x);
    expect(u1[EDITOR_COLUMNS].y).toBe(u1[0].y + EDITOR_ROW_GAP);
    expect(u1[1].x).toBe(u1[0].x + EDITOR_COLUMN_GAP);
  });

  it('starts each unit in its own band below the previous one', () => {
    const nodes = editorNodesOf([unit('u1', 7), unit('u2', 1)]);
    const lastOfU1 = Math.max(...nodes.filter(n => n.unitId === 'u1').map(n => n.y));
    const u2 = nodes.find(node => node.unitId === 'u2')!;

    expect(u2.y).toBe(lastOfU1 + EDITOR_ROW_GAP + EDITOR_UNIT_GAP);
    expect(u2.x).toBe(nodes[0].x);
  });

  // Rule: a unit takes ceil(n / EDITOR_COLUMNS) rows, so a full last row adds no empty one
  // (editorNodesOf: rows = ceil(nodes / EDITOR_COLUMNS)).
  // Given a first unit with exactly EDITOR_COLUMNS nodes and a second unit with one
  // When the editor lays them out
  // Then the first unit fits one row and the second band starts one row plus the unit gap below
  it('fits a unit of exactly one full row in a single row', () => {
    const nodes = editorNodesOf([unit('u1', EDITOR_COLUMNS), unit('u2', 1)]);
    const u1 = nodes.filter(node => node.unitId === 'u1');
    const u2 = nodes.find(node => node.unitId === 'u2')!;

    expect(new Set(u1.map(node => node.y))).toEqual(new Set([u1[0].y]));
    expect(u2.y).toBe(u1[0].y + EDITOR_ROW_GAP + EDITOR_UNIT_GAP);
  });

  // Rule: an empty unit still takes one row, so the next unit's band starts below it (inline
  // comment of editorNodesOf); the learning map draws that band as «+ Agregar primer nodo».
  // Given a unit with one node, an empty unit and a third unit with one node
  // When the editor lays them out
  // Then no node belongs to the empty unit and the third band sits two bands below the first
  it('keeps one row for a unit without nodes', () => {
    const nodes = editorNodesOf([unit('u1', 1), unit('empty', 0), unit('u3', 1)]);

    expect(nodes.map(node => node.unitId)).toEqual(['u1', 'u3']);
    expect(nodes[1].y).toBe(nodes[0].y + 2 * (EDITOR_ROW_GAP + EDITOR_UNIT_GAP));
  });

  // Rule: only editable activities are drawn; boundaries and untyped nodes belong to the system
  // (isEditableActivity, HU-64), and the wrap counts editable nodes only.
  // Given a unit with START, a node, an untyped node, another node and END, in that order
  // When the editor lays it out
  // Then only the two editable nodes appear, side by side in adjacent columns of one row
  it('skips boundary and untyped nodes without leaving a gap in the row', () => {
    const nodes = editorNodesOf([
      section('u1', [boundary('s'), node('a'), untyped('t'), node('b'), boundary('e', 'end')]),
    ]);

    expect(nodes.map(item => item.id)).toEqual(['a', 'b']);
    expect(nodes[1].x).toBe(nodes[0].x + EDITOR_COLUMN_GAP);
    expect(nodes[1].y).toBe(nodes[0].y);
  });

  // Rule: subsections are units of their own on the map: each zone gets a band right after its
  // unit and its nodes carry the zone as their region (EditorNode.unitId, withSubsections order).
  // Given unit u1 with a node and a zone z with a node, then unit u2 with a node
  // When the editor lays them out
  // Then the order is u1, z, u2, one band each, and the zone node is named after the zone
  it('gives each zone its own band right after its unit', () => {
    const zone = section('z', [node('b')], { name: 'Zona z', parentSectionId: 'u1' });
    const nodes = editorNodesOf([
      section('u1', [node('a')], { subsections: [zone] }),
      section('u2', [node('c')]),
    ]);
    const band = EDITOR_ROW_GAP + EDITOR_UNIT_GAP;

    expect(nodes.map(item => [item.id, item.unitId, item.unitName])).toEqual([
      ['a', 'u1', 'Unidad u1'],
      ['b', 'z', 'Zona z'],
      ['c', 'u2', 'Unidad u2'],
    ]);
    expect(nodes.map(item => item.y - nodes[0].y)).toEqual([0, band, 2 * band]);
  });

  // Rule: a unit or subsection reached twice is laid out once (editorNodesOf keys units by id).
  // Given a zone listed inside its unit and again flattened at the top level
  // When the editor lays the course out
  // Then each node appears once
  it('lays out a zone listed twice only once', () => {
    const zone = section('z', [node('b')], { parentSectionId: 'u1' });
    const nodes = editorNodesOf([section('u1', [node('a')], { subsections: [zone] }), zone]);

    expect(nodes.map(item => item.id)).toEqual(['a', 'b']);
  });

  // Rule: saved canvas coordinates are not used, because the wire cannot tell a saved zero from a
  // missing one; the layout depends only on ids and order (editorNodesOf JSDoc).
  // Given the same unit twice, once with saved positions and another name on its nodes
  // When the editor lays out both
  // Then every node sits at the same place in both
  it('ignores saved canvas coordinates and unrelated fields', () => {
    const plain = editorNodesOf([section('u1', [node('a'), node('b')])]);
    const edited = editorNodesOf([
      section('u1', [
        node('a', { positionX: 900, positionY: -40, name: 'Otro nombre' }),
        node('b', { positionX: 5, isMandatory: false }),
      ]),
    ]);

    expect(edited.map(item => [item.x, item.y])).toEqual(plain.map(item => [item.x, item.y]));
  });

  // Rule: the card shows the node name, its type glyph and «opcional» for non-mandatory nodes
  // (EditorNode JSDoc; learning-map-editor.md, «What the map shows»).
  // Given a mandatory boss node and an optional theory node
  // When the editor projects them
  // Then the cards carry name, type and the mandatory flag as stored
  it('carries the card data: name, type and the optional mark', () => {
    const [boss, extra] = editorNodesOf([
      section('u1', [
        node('a', { type: 'boss', name: 'Jefe final' }),
        node('b', { isMandatory: false }),
      ]),
    ]);

    expect(boss).toMatchObject({ id: 'a', name: 'Jefe final', type: 'boss', mandatory: true });
    expect(extra).toMatchObject({ id: 'b', type: 'theory', mandatory: false });
  });

  // Rule: an empty course projects to an empty drawing without failing.
  // Given no sections at all
  // When the editor lays them out
  // Then there are no nodes
  it('projects an empty course to no nodes', () => {
    expect(editorNodesOf([])).toEqual([]);
  });
});

// The regions of the learning map (editorUnitsOf): every unit and subsection is a band, even
// without nodes, so a new unit shows «+ Agregar primer nodo» instead of vanishing.
describe('editorUnitsOf', () => {
  // Rule: every unit and subsection once, in display order, empty ones included, with its biome
  // and only its editable nodes (editorUnitsOf JSDoc; learning-map-editor.md, «Region»).
  // Given a unit with a boundary, a node and a zone (listed twice), and an empty unit
  // When the regions are projected
  // Then u1, z and the empty unit appear once each, with biome and editable node ids only
  it('lists every unit and zone once, in display order, empty ones included', () => {
    const zone = section('z', [node('b'), boundary('zs')], {
      parentSectionId: 'u1',
      biome: 'Forest',
    });
    const units = editorUnitsOf([
      section('u1', [boundary('s'), node('a')], { subsections: [zone] }),
      section('empty'),
      zone,
    ]);

    expect(units).toEqual([
      {
        id: 'u1',
        name: 'Unidad u1',
        biome: undefined,
        nodeIds: ['a'],
        countableNodeCount: 1,
      },
      { id: 'z', name: 'Unidad z', biome: 'Forest', nodeIds: ['b'], countableNodeCount: 1 },
      { id: 'empty', name: 'Unidad empty', biome: undefined, nodeIds: [], countableNodeCount: 0 },
    ]);
  });

  it('keeps recovery nodes on the map but leaves them out of learning-objective totals', () => {
    const units = editorUnitsOf([
      section('u', [
        node('objective'),
        node('recovery', { livesPolicy: 'RECOVERY' }),
        boundary('end'),
      ]),
    ]);

    expect(units[0]).toMatchObject({
      nodeIds: ['objective', 'recovery'],
      countableNodeCount: 1,
    });
  });

  // Rule: regions and cards come from the same deduplicated list, so both name the same units in
  // the same order (editorUnitsOf JSDoc: «both list the same units in the same order»).
  // Given a course with zones, boundaries and an empty unit
  // When regions and nodes are projected
  // Then reading the regions' node ids in order gives exactly the cards in order
  it('matches the cards of editorNodesOf unit by unit', () => {
    const sections = [
      section('u1', [boundary('s'), node('a'), node('b')], {
        subsections: [section('z', [node('c')], { parentSectionId: 'u1' })],
      }),
      section('empty'),
      section('u2', [node('d'), untyped('t')]),
    ];

    expect(editorUnitsOf(sections).flatMap(item => item.nodeIds)).toEqual(
      editorNodesOf(sections).map(item => item.id),
    );
  });
});

// The rule a node has saved (savedNodeRuleOf): the source the `requires` arrows and the inspector
// draft start from. A tree is authoritative; a flat rule is read from mode plus legacy edges, the
// way the rest of the app reads it (combinedRuleOf).
describe('savedNodeRuleOf', () => {
  // Rule: a rule with groups or a minimum XP is returned as saved (savedNodeRuleOf JSDoc,
  // combinedRuleOf: a rule with XP is never rewritten flat).
  // Given a node with a nested rule and another with a flat rule plus a minimum XP
  // When their saved rule is read, with legacy edges that name something else
  // Then each rule comes back as saved and the edges are not read
  it('returns a tree or a rule with minimum XP as saved', () => {
    const nested: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    };
    const withXp: RuleGroup = { op: 'AND', operands: [{ elementId: 'a' }], minXp: 100 };
    const connections = [edge('x', 'd'), edge('x', 'e')];

    expect(savedNodeRuleOf(node('d', { rule: nested }), connections)).toBe(nested);
    expect(savedNodeRuleOf(node('e', { rule: withXp }), connections)).toBe(withXp);
  });

  // Rule: without a tree the rule is the node's flat mode (absent reads AND) over its legacy
  // incoming edges (savedNodeRuleOf JSDoc; prerequisiteModeOf).
  // Given an OR node and a node without mode, each with incoming edges, plus an unrelated edge
  // When their saved rule is read
  // Then each is a one-level group of its own edges' sources in edge order, with its mode
  it('reads a flat rule from the mode and the incoming legacy edges', () => {
    const connections = [edge('a', 'd'), edge('b', 'd'), edge('a', 'x'), edge('c', 'e')];

    expect(savedNodeRuleOf(node('d', { prerequisiteMode: 'OR' }), connections)).toEqual({
      op: 'OR',
      operands: [{ elementId: 'a' }, { elementId: 'b' }],
    });
    expect(savedNodeRuleOf(node('e'), connections)).toEqual({
      op: 'AND',
      operands: [{ elementId: 'c' }],
    });
  });

  // Rule: a node without rule and without edges requires nothing: an empty AND root, which is
  // also what clears a rule on the backend (rule-tree.ts, validateRule: an empty root is fine).
  // Given a node with no rule and no incoming edge
  // When its saved rule is read
  // Then it is an empty AND group
  it('reads a node without prerequisites as an empty AND rule', () => {
    expect(savedNodeRuleOf(node('a'), [edge('a', 'b')])).toEqual({ op: 'AND', operands: [] });
  });
});

// The relations the map draws (editorRelationsOf). `requires` arrows are a projection of saved
// rules, never stored relations, and informational relations keep their own identity, so the
// teacher edits or removes exactly the one selected (learning-map-editor.md, «What the map shows»).
describe('editorRelationsOf', () => {
  // Rule: one `requires` relation per rule leaf that is an editable node, pointing from the
  // prerequisite to the owner, visible, keyed `REQUIRES:<source>-><target>` (EditorRelation JSDoc).
  // Given node d whose saved tree requires a and (b or c)
  // When the relations are projected
  // Then there are three `requires` relations into d, in leaf order, with the documented shape
  it('derives one requires relation per leaf, from the prerequisite to the owner', () => {
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    };
    const relations = editorRelationsOf(
      [section('u1', [node('a'), node('b'), node('c'), node('d', { rule })])],
      [],
    );

    expect(relations.map(item => item.key)).toEqual([
      'REQUIRES:a->d',
      'REQUIRES:b->d',
      'REQUIRES:c->d',
    ]);
    expect(relations[0]).toEqual({
      key: 'REQUIRES:a->d',
      kind: 'requires',
      type: 'REQUIRES',
      sourceId: 'a',
      targetId: 'd',
      sourceKind: 'node',
      targetKind: 'node',
      visible: true,
    });
  });

  // Rule: a prerequisite named in two groups of one rule is still one arrow (ruleLeaves lists
  // each element once), so keys stay unique.
  // Given node d whose rule is a or (a and b)
  // When the relations are projected
  // Then a -> d appears once and b -> d once
  it('draws a leaf repeated in two groups as a single arrow', () => {
    const rule: RuleGroup = {
      op: 'OR',
      operands: [
        { elementId: 'a' },
        { op: 'AND', operands: [{ elementId: 'a' }, { elementId: 'b' }] },
      ],
    };
    const relations = editorRelationsOf(
      [section('u1', [node('a'), node('b'), node('d', { rule })])],
      [],
    );

    expect(relations.map(item => item.key)).toEqual(['REQUIRES:a->d', 'REQUIRES:b->d']);
  });

  // Rule: a relation whose endpoints are not editable nodes is left out of the drawing
  // (editorRelationsOf JSDoc); boundaries are wired by the system and unknown ids have no card.
  // Given a tree on d naming a boundary, an unknown id, a unit id and a node, and an edge from a
  // boundary into e
  // When the relations are projected
  // Then only the arrow from the editable node remains
  it('leaves out leaves and edges whose ends are not editable nodes', () => {
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 's' },
        { elementId: 'ghost' },
        { elementId: 'u2' },
        { elementId: 'a' },
      ],
      minXp: 0,
    };
    const relations = editorRelationsOf(
      [section('u1', [boundary('s'), node('a'), node('d', { rule }), node('e')]), section('u2')],
      [edge('s', 'e')],
    );

    expect(relations.map(item => item.key)).toEqual(['REQUIRES:a->d']);
  });

  // Rule: a node without a tree is drawn from its legacy edges, repeated edges collapse, and a
  // saved tree wins over edges (savedNodeRuleOf; rule tree authoritative, file header).
  // Given b without a rule and two edges a -> b (different ids) plus c -> b, and node t with a
  // tree requiring a plus a stale edge c -> t
  // When the relations are projected
  // Then b gets a -> b and c -> b once each, and t only its tree's a -> t
  it('reads legacy edges only for nodes without a tree, once per pair', () => {
    const tree: RuleGroup = { op: 'AND', operands: [{ elementId: 'a' }], minXp: 50 };
    const relations = editorRelationsOf(
      [section('u1', [node('a'), node('b'), node('c'), node('t', { rule: tree })])],
      [edge('a', 'b', 'e1'), edge('a', 'b', 'e2'), edge('c', 'b'), edge('c', 't')],
    );

    expect(relations.map(item => item.key)).toEqual([
      'REQUIRES:a->b',
      'REQUIRES:c->b',
      'REQUIRES:a->t',
    ]);
  });

  // Rule: informational relations keep their own id, label and visibility; stored REQUIRES
  // relations are skipped (prerequisites come only from rules) and so are section-level ones,
  // which belong to the unit editor (editorRelationsOf JSDoc, @param relations).
  // Given two node relations a -> b of different types, a stored REQUIRES, a section relation
  // whose ids match the nodes, and relations to a boundary and to an unknown id
  // When the relations are projected
  // Then exactly the two node relations remain, apart, each with its own key and relation id
  it('keeps informational node relations apart, with their own identity', () => {
    const relations = editorRelationsOf(
      [section('u1', [boundary('s'), node('a'), node('b')])],
      [],
      [
        relation('r1', 'a', 'b', { label: 'Repaso', visible: false }),
        relation('r2', 'a', 'b', { relationType: 'RELATED_TO' }),
        relation('r3', 'a', 'b', { relationType: 'REQUIRES', affectsUnlock: true }),
        relation('r4', 'a', 'b', { element: 'section' }),
        relation('r5', 'a', 's'),
        relation('r6', 'a', 'ghost'),
      ],
    );

    expect(relations).toEqual([
      {
        key: 'RECOMMENDS:r1',
        kind: 'info',
        type: 'RECOMMENDS',
        sourceId: 'a',
        targetId: 'b',
        sourceKind: 'node',
        targetKind: 'node',
        label: 'Repaso',
        visible: false,
        relationId: 'r1',
      },
      {
        key: 'RELATED_TO:r2',
        kind: 'info',
        type: 'RELATED_TO',
        sourceId: 'a',
        targetId: 'b',
        sourceKind: 'node',
        targetKind: 'node',
        label: undefined,
        visible: true,
        relationId: 'r2',
      },
    ]);
  });

  // Rule: prerequisites come first, then informational relations (editorRelationsOf @returns);
  // without relations only the prerequisites are drawn (`relations` defaults to none).
  // Given b requiring a through an edge and a RECOMMENDS relation listed before it is projected
  // When the relations are projected with and without the relation list
  // Then the `requires` arrow leads, and without the list it is the only one
  it('lists prerequisites before informational relations', () => {
    const sections = [section('u1', [node('a'), node('b')])];
    const connections = [edge('a', 'b')];

    expect(
      editorRelationsOf(sections, connections, [relation('r1', 'b', 'a')]).map(item => item.kind),
    ).toEqual(['requires', 'info']);
    expect(editorRelationsOf(sections, connections).map(item => item.key)).toEqual([
      'REQUIRES:a->b',
    ]);
  });
});

// The toolbar filter (visibleEditorRelations): presentation state only. It must never edit a
// rule, a relation or its visibility (learning-map-editor.md: «none of it is saved»).
describe('visibleEditorRelations', () => {
  const requires: EditorRelation = {
    key: 'REQUIRES:a->b',
    kind: 'requires',
    type: 'REQUIRES',
    sourceId: 'a',
    targetId: 'b',
    visible: true,
  };
  const shown: EditorRelation = {
    key: 'RECOMMENDS:r1',
    kind: 'info',
    type: 'RECOMMENDS',
    sourceId: 'a',
    targetId: 'b',
    visible: true,
    relationId: 'r1',
  };
  const hidden: EditorRelation = {
    key: 'RELATED_TO:r2',
    kind: 'info',
    type: 'RELATED_TO',
    sourceId: 'b',
    targetId: 'a',
    visible: false,
    relationId: 'r2',
  };
  const all = [requires, shown, hidden];

  // Rule: the filter lets through the chosen kind (`all` keeps both) and, unless showHidden is
  // on, only what the student sees (visibleEditorRelations JSDoc; toolbar «Ver» and «Mostrar
  // relaciones ocultas»).
  // Given a prerequisite, a visible informational relation and a hidden one
  // When each filter is applied with and without hidden relations
  // Then only the relations of that kind and visibility remain, in their original order
  it.each<[EditorRelationFilter, boolean, string[]]>([
    ['all', false, ['REQUIRES:a->b', 'RECOMMENDS:r1']],
    ['all', true, ['REQUIRES:a->b', 'RECOMMENDS:r1', 'RELATED_TO:r2']],
    ['requires', false, ['REQUIRES:a->b']],
    ['requires', true, ['REQUIRES:a->b']],
    ['info', false, ['RECOMMENDS:r1']],
    ['info', true, ['RECOMMENDS:r1', 'RELATED_TO:r2']],
  ])('filter %s with hidden %s keeps %j', (filter, showHidden, keys) => {
    expect(visibleEditorRelations(all, filter, showHidden).map(item => item.key)).toEqual(keys);
  });

  // Rule: the filter returns a new array and edits nothing (visibleEditorRelations JSDoc).
  // Given a frozen list of frozen relations
  // When it is filtered
  // Then the result is another array holding the very same relation objects, and the input is
  // unchanged
  it('returns a new list and edits nothing', () => {
    const frozen = Object.freeze(all.map(item => Object.freeze({ ...item })));
    const result = visibleEditorRelations(frozen, 'all', true);

    expect(result).not.toBe(frozen);
    expect(result).toHaveLength(3);
    result.forEach((item, index) => expect(item).toBe(frozen[index]));
    expect(frozen.map(item => item.visible)).toEqual([true, true, false]);
  });
});

// Pairs for a graph without typed or parallel edges (editorGraphEdgesOf), the kit graph the
// learning map replaced: the drawing collapses parallel relations, the relation list keeps them.
describe('editorGraphEdgesOf', () => {
  /** A relation between two nodes; only its ends matter to the pairs. */
  const rel = (key: string, sourceId: string, targetId: string): EditorRelation => ({
    key,
    kind: 'info',
    type: 'RECOMMENDS',
    sourceId,
    targetId,
    visible: true,
  });

  // Rule: two relations between the same directed pair collapse into one line; the opposite
  // direction is another pair (editorGraphEdgesOf JSDoc).
  // Given a -> b twice (a prerequisite and a recommendation), b -> a and c -> b
  // When the pairs are taken
  // Then a -> b appears once, b -> a stays, and the first-seen order is kept
  it('draws one line per directed pair, in first-seen order', () => {
    const pairs = editorGraphEdgesOf([
      rel('REQUIRES:a->b', 'a', 'b'),
      rel('RECOMMENDS:r1', 'a', 'b'),
      rel('RELATED_TO:r2', 'b', 'a'),
      rel('RECOMMENDS:r3', 'c', 'b'),
    ]);

    expect(pairs).toEqual([
      { from: 'a', to: 'b' },
      { from: 'b', to: 'a' },
      { from: 'c', to: 'b' },
    ]);
  });

  // Rule: no relations draw no lines.
  // Given an empty relation list
  // When the pairs are taken
  // Then there are none
  it('draws nothing for no relations', () => {
    expect(editorGraphEdgesOf([])).toEqual([]);
  });
});

describe('editor canvas projections', () => {
  it('indexes activities and editable nodes, including subsection activities', () => {
    const zone = section('z', [node('b'), boundary('end')]);
    const sections = [section('u', [node('a')], { subsections: [zone] })];
    expect([...editorActivitiesByIdOf(sections).keys()]).toEqual(['a', 'b', 'end']);
    expect([...editorNodesByIdOf(editorNodesOf(sections)).keys()]).toEqual(['a', 'b']);
  });

  it('projects bands in order, including empty units and missing indexed nodes', () => {
    const sections = [section('u', [node('a'), node('b')]), section('empty')];
    const nodes = editorNodesByIdOf(editorNodesOf(sections).slice(0, 1));
    expect(
      editorCanvasUnitsOf(
        sections,
        nodes,
        () => ({ icon: 'icon' }),
        n => n.id,
      ),
    ).toEqual([
      {
        id: 'u',
        name: 'Unidad u',
        parentId: null,
        depth: 0,
        icon: 'icon',
        nodes: ['a'],
        countableNodeCount: 2,
      },
      {
        id: 'empty',
        name: 'Unidad empty',
        parentId: null,
        depth: 0,
        icon: 'icon',
        nodes: [],
        countableNodeCount: 0,
      },
    ]);
  });

  it('projects relation labels, hidden state and symmetric direction without collapsing edges', () => {
    const relations = editorRelationsOf(
      [section('u', [node('a'), node('b')])],
      [],
      [
        relation('1', 'a', 'b', { label: 'Custom' }),
        relation('2', 'a', 'b', { relationType: 'RELATED_TO', visible: false, label: '  ' }),
      ],
    );
    const result = editorCanvasRelationsOf(
      relations,
      () => 'solid',
      () => 'fallback',
      r => r.key,
      label => `hidden ${label}`,
    );
    expect(result.map(r => [r.label, r.directed, r.hidden, r.sentence])).toEqual([
      ['Custom', true, false, 'RECOMMENDS:1'],
      ['hidden fallback', false, true, 'RELATED_TO:2'],
    ]);
    expect(
      editorOwnerRelationRowsOf(
        relations.map(relation => ({ relation })),
        'a',
      ),
    ).toHaveLength(2);
    expect(
      editorOwnerRelationRowsOf(
        relations.map(relation => ({ relation })),
        null,
      ),
    ).toEqual([]);
  });

  it('projects unit rule links and selected units with legacy and missing values', () => {
    const sections = [
      section('a', [node('n')], { biome: 'Forest' }),
      section('b', [], { prerequisiteSectionIds: ['a'] }),
    ];
    expect(editorRegionLinksOf(sections)).toEqual([{ source: 'a', target: 'b' }]);
    const theme = (): { icon: string } => ({ icon: 'tree' });
    expect(editorSelectedUnitOf(sections, 'a', theme, biome => biome)).toEqual({
      id: 'a',
      name: 'Unidad a',
      icon: 'tree',
      biome: 'Forest',
      order: 1,
      nodeCount: 1,
    });
    expect(editorSelectedUnitOf(sections, 'b', theme, biome => biome)?.biome).toBe('');
    expect(editorSelectedUnitOf(sections, 'missing', theme, biome => biome)).toBeNull();
  });
});

describe('mixed prerequisite projection', () => {
  it('keeps same-id node and section endpoints as distinct prerequisite identities', () => {
    const sections = [
      section('same'),
      section('other', [
        node('same'),
        node('target', {
          rule: {
            op: 'OR',
            operands: [
              { elementId: 'same', elementType: 'NODE' },
              { elementId: 'same', elementType: 'SECTION' },
            ],
          },
        }),
      ]),
    ];
    const projected = editorRelationsOf(sections, []);
    expect(projected.map(item => item.sourceKind)).toEqual(['node', 'section']);
    expect(new Set(projected.map(item => item.key)).size).toBe(2);
  });

  it('projects NODE to section and SECTION to node through to the canvas', () => {
    const sections = [
      section('one', [node('a')]),
      section(
        'two',
        [
          node('b', {
            rule: { op: 'AND', operands: [{ elementId: 'one', elementType: 'SECTION' }] },
          }),
        ],
        {
          rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
        },
      ),
    ];
    const projected = editorRelationsOf(sections, []);
    expect(projected.map(item => [item.sourceKind, item.targetKind])).toEqual([
      ['section', 'node'],
      ['node', 'section'],
    ]);
    expect(projected.map(item => [item.sourceId, item.targetId])).toEqual([
      ['one', 'b'],
      ['a', 'two'],
    ]);
    expect(editorRegionLinksOf(sections)).toEqual([]);
    const canvas = editorCanvasRelationsOf(
      projected,
      () => 'solid',
      () => 'Requires',
      () => 'Requires',
      value => value,
    );
    expect(canvas.map(item => [item.sourceKind, item.targetKind])).toEqual([
      ['section', 'node'],
      ['node', 'section'],
    ]);
    expect(canvas.map(item => [item.sourceId, item.targetId])).toEqual([
      ['one', 'b'],
      ['a', 'two'],
    ]);
  });
});
