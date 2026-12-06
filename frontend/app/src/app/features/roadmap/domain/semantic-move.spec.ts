import { describe, expect, it } from 'vitest';

import type { Activity, Connection, Section } from '../data-access/roadmap/roadmap.models';
import { nodeMoveViolations, sectionsWithNodeMoved, type MoveViolation } from './semantic-move';

function node(id: string, extra: Partial<Activity> = {}): Activity {
  return {
    id,
    name: id,
    type: 'theory',
    isMandatory: true,
    positionX: 0,
    positionY: 0,
    ...extra,
  };
}

function unit(id: string, activities: Activity[], extra: Partial<Section> = {}): Section {
  return { id, name: id, order: 0, xpThreshold: 0, activities, ...extra };
}

// The hierarchy after an explicit unit change (sectionsWithNodeMoved). The move preflight runs
// the policy on it, so it must move exactly one node, at any depth, without editing the roadmap
// the store still holds.
describe('sectionsWithNodeMoved', () => {
  it('moves a node into a nested subsection and keeps its rule and coordinates', () => {
    const rule = { op: 'AND' as const, operands: [{ elementId: 'a' }] };
    const sections = [
      unit('u1', [node('a'), node('b', { rule, positionX: 40 })]),
      unit('u2', [], { subsections: [unit('z', [], { parentSectionId: 'u2' })] }),
    ];

    const moved = sectionsWithNodeMoved(sections, 'b', 'z');

    expect(moved?.[0].activities.map(activity => activity.id)).toEqual(['a']);
    expect(moved?.[1].subsections?.[0].activities).toEqual([node('b', { rule, positionX: 40 })]);
    expect(sections[0].activities).toHaveLength(2);
  });

  it('refuses a boundary node, an unknown node and an unknown target', () => {
    const sections = [unit('u1', [node('s', { boundary: 'start' }), node('a')])];

    expect(sectionsWithNodeMoved(sections, 's', 'u1')).toBeNull();
    expect(sectionsWithNodeMoved(sections, 'ghost', 'u1')).toBeNull();
    expect(sectionsWithNodeMoved(sections, 'a', 'ghost')).toBeNull();
  });

  // Rule: a node can leave a subsection at any depth, and it joins the target after the nodes the
  // target already has (sectionsWithNodeMoved JSDoc: «at any depth»).
  // Given unit u1 with c and d, and node b inside zone z of unit u2
  // When b is moved to u1
  // Then u1 reads c, d, b and the zone is left empty
  it('moves a node out of a nested zone to the end of a top-level unit', () => {
    const sections = [
      unit('u1', [node('c'), node('d')]),
      unit('u2', [], { subsections: [unit('z', [node('b')], { parentSectionId: 'u2' })] }),
    ];

    const moved = sectionsWithNodeMoved(sections, 'b', 'u1');

    expect(moved?.[0].activities.map(activity => activity.id)).toEqual(['c', 'd', 'b']);
    expect(moved?.[1].subsections?.[0].activities).toEqual([]);
  });

  // Rule: only an editable activity can change unit; an END boundary or an untyped node is owned
  // by the system (sectionsWithNodeMoved JSDoc; isEditableActivity, HU-64).
  // Given a unit with an END boundary and a node saved without a type, and a second unit
  // When either is moved to the second unit
  // Then there is no resulting hierarchy
  it('refuses an END boundary and an untyped node', () => {
    const untyped: Activity = { id: 't', name: 't', isMandatory: true, positionX: 0, positionY: 0 };
    const sections = [unit('u1', [node('e', { boundary: 'end' }), untyped]), unit('u2', [])];

    expect(sectionsWithNodeMoved(sections, 'e', 'u2')).toBeNull();
    expect(sectionsWithNodeMoved(sections, 't', 'u2')).toBeNull();
  });

  // Rule: the preview is built from copies: the input hierarchy is never edited, and a section
  // without zones does not gain an empty `subsections` key (only sections that had zones get them
  // rebuilt).
  // Given two plain units and a deep copy of them
  // When a node is moved from the first to the second
  // Then the input still equals its copy and neither moved unit has a `subsections` key
  it('leaves the input untouched and adds no subsections key', () => {
    const sections = [unit('u1', [node('a'), node('b')]), unit('u2', [node('c')])];
    const before = JSON.parse(JSON.stringify(sections)) as Section[];

    const moved = sectionsWithNodeMoved(sections, 'a', 'u2');

    expect(sections).toEqual(before);
    expect(moved?.map(section => 'subsections' in section)).toEqual([false, false]);
    expect(moved?.[1].activities.map(activity => activity.id)).toEqual(['c', 'a']);
  });
});

// The move preflight (nodeMoveViolations): a node dropped in another unit must be refused as a
// whole when it would break a saved rule, without unlinking anything (course map, «Dropping it in
// another unit runs the move preflight first»). Under the unit gate of the prerequisite policy a
// node waits for the unit that lists it, so changing its unit can close a deadlock.
describe('nodeMoveViolations', () => {
  const connections: Connection[] = [{ id: 'ab', nodeOriginId: 'a', nodeDestinationId: 'b' }];

  it('allows a move across units and keeps every dependency (REPO-04)', () => {
    const sections = [unit('u1', [node('a'), node('b')]), unit('u2', [node('c')])];

    expect(nodeMoveViolations(sections, connections, 'a', 'u2')).toEqual([]);
  });

  it('does not blame the move for a dependency that was already invalid', () => {
    const optional = [
      unit('u1', [node('a', { isMandatory: false }), node('b')]),
      unit('u2', [node('c')]),
    ];

    expect(nodeMoveViolations(optional, connections, 'b', 'u2')).toEqual([]);
  });

  it('is null when the move itself is impossible', () => {
    expect(nodeMoveViolations([unit('u1', [node('a')])], [], 'a', 'ghost')).toBeNull();
  });

  /**
   * u1 holds n; u2 holds the mandatory m, which requires n; u3 is empty and opens after u2 is
   * complete. With n in u1 nothing loops. With n in u3, n opens only after u2, u2 needs m and m
   * needs n: a deadlock.
   */
  const deadlockOnMove = (n: Partial<Activity> = {}, m: Partial<Activity> = {}): Section[] => [
    unit('u1', [node('n', n)]),
    unit('u2', [node('m', { rule: { op: 'AND', operands: [{ elementId: 'n' }] }, ...m })]),
    unit('u3', [], { prerequisiteSectionIds: ['u2'] }),
  ];

  /** Both saved dependencies the deadlock breaks, each refused as a cycle. */
  const deadlock: MoveViolation[] = [
    {
      owner: { kind: 'node', id: 'm' },
      prerequisite: { kind: 'node', id: 'n' },
      reasons: ['cycle'],
    },
    {
      owner: { kind: 'section', id: 'u3' },
      prerequisite: { kind: 'section', id: 'u2' },
      reasons: ['cycle'],
    },
  ];

  // Rule: the preflight reports every saved dependency the move itself breaks, typed, in the
  // order node rules, legacy edges, unit rules (nodeMoveViolations JSDoc; prerequisite-policy.ts:
  // a node waits for the gate of the section that lists it).
  // Given the deadlock course with n still in u1
  // When n is moved into u3
  // Then both m -> n and u3 -> u2 are reported as cycles
  it('reports the cycle a move closes through the unit gate', () => {
    expect(nodeMoveViolations(deadlockOnMove(), [], 'n', 'u3')).toEqual(deadlock);
  });

  // Rule: only the reasons the move adds are blamed on it; a reason the dependency already had
  // is left out (nodeMoveViolations JSDoc).
  // Given the deadlock course where n is optional, so m -> n is already refused as `optional`
  // When n is moved into u3
  // Then m -> n is reported for `cycle` alone, next to u3 -> u2
  it('names only the reasons the move adds, not those the dependency already had', () => {
    expect(nodeMoveViolations(deadlockOnMove({ isMandatory: false }), [], 'n', 'u3')).toEqual(
      deadlock,
    );
  });

  // Rule: a node saved without a rule depends on its legacy edges, read the same way the policy
  // reads them (dependenciesOf: edges stand in for a missing tree).
  // Given the deadlock course where m has no rule and a legacy edge n -> m instead
  // When n is moved into u3
  // Then the same two cycles are reported
  it('reads legacy edges of a node without a rule as dependencies', () => {
    const edge: Connection[] = [{ id: 'nm', nodeOriginId: 'n', nodeDestinationId: 'm' }];

    expect(nodeMoveViolations(deadlockOnMove({}, { rule: undefined }), edge, 'n', 'u3')).toEqual(
      deadlock,
    );
  });

  // Rule: a saved tree is authoritative over projected edges and over the flat list of required
  // units, in the preflight as in the policy (dependenciesOf; prerequisite-policy.ts).
  // Given m requiring a by its tree plus a stale edge n -> m; and, apart, u3 with an XP-only tree
  // plus a stale `prerequisiteSectionIds` naming u2
  // When n is moved into u3 in each course
  // Then neither move is refused: the stale edge and the stale list are not dependencies
  it('ignores stale edges and unit lists when a saved tree exists', () => {
    const staleEdge: Section[] = [
      unit('u1', [node('n'), node('a')]),
      unit('u2', [node('m', { rule: { op: 'AND', operands: [{ elementId: 'a' }] } })]),
      unit('u3', [], { prerequisiteSectionIds: ['u2'] }),
    ];
    const staleList: Section[] = [
      unit('u1', [node('n')]),
      unit('u2', [node('m', { rule: { op: 'AND', operands: [{ elementId: 'n' }] } })]),
      unit('u3', [], {
        prerequisiteSectionIds: ['u2'],
        rule: { op: 'AND', operands: [], minXp: 100 },
      }),
    ];
    const edge: Connection[] = [{ id: 'nm', nodeOriginId: 'n', nodeDestinationId: 'm' }];

    expect(nodeMoveViolations(staleEdge, edge, 'n', 'u3')).toEqual([]);
    expect(nodeMoveViolations(staleList, [], 'n', 'u3')).toEqual([]);
  });

  // Rule: a dependency that was invalid before the move is never blamed on it, so a move that
  // undoes a deadlock passes (nodeMoveViolations JSDoc).
  // Given the deadlock course with n already inside u3
  // When n is moved back into u1
  // Then nothing is reported
  it('lets a move that resolves a deadlock through', () => {
    const stuck = sectionsWithNodeMoved(deadlockOnMove(), 'n', 'u3')!;

    expect(nodeMoveViolations(stuck, [], 'n', 'u1')).toEqual([]);
  });

  // Rule: without a resulting hierarchy there is nothing to check, so the preflight answers null
  // and the course map announces the move as rejected (nodeMoveViolations, course map caller).
  // Given a unit with a START boundary and a node
  // When the boundary or an unknown node is moved to another unit
  // Then the preflight is null
  it('is null for a boundary or an unknown node', () => {
    const sections = [unit('u1', [node('s', { boundary: 'start' }), node('a')]), unit('u2', [])];

    expect(nodeMoveViolations(sections, [], 's', 'u2')).toBeNull();
    expect(nodeMoveViolations(sections, [], 'ghost', 'u2')).toBeNull();
  });
});

describe('moving with typed prerequisites', () => {
  it('rejects moving a required node inside its owning section', () => {
    const sections = [
      unit('u1', [node('a')]),
      unit('u2', [], {
        rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
      }),
    ];
    const violations = nodeMoveViolations(sections, [], 'a', 'u2') ?? [];
    expect(
      violations.some(
        item =>
          item.owner.kind === 'section' &&
          item.owner.id === 'u2' &&
          item.prerequisite.kind === 'node' &&
          item.prerequisite.id === 'a' &&
          item.reasons.includes('containment'),
      ),
    ).toBe(true);
  });

  it('rejects moving a node inside the section that it requires', () => {
    const sections = [
      unit('u1', [
        node('a', { rule: { op: 'AND', operands: [{ elementId: 'u2', elementType: 'SECTION' }] } }),
      ]),
      unit('u2', []),
    ];
    const violations = nodeMoveViolations(sections, [], 'a', 'u2') ?? [];
    expect(
      violations.some(
        item =>
          item.owner.kind === 'node' &&
          item.owner.id === 'a' &&
          item.prerequisite.kind === 'section' &&
          item.prerequisite.id === 'u2' &&
          item.reasons.includes('containment'),
      ),
    ).toBe(true);
  });
});
