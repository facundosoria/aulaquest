import { describe, expect, it } from 'vitest';

import type {
  Activity,
  PrerequisiteMode,
  RuleGroup,
  RuleLeaf,
  Section,
} from '../data-access/roadmap/roadmap.models';
import type { PrerequisiteRejection, PrerequisiteVerdict } from './prerequisite-policy';
import { needsRuleTree, validateRule } from './rule-tree';
import {
  addDraftLeaf,
  addEmptyDraftGroup,
  applyCandidateBatch,
  canvasVerdictOf,
  dissolveDraftGroup,
  draftFromRule,
  draftGroupIds,
  draftHasGroup,
  draftHasLeaf,
  draftLeafIds,
  draftToRule,
  emptyRequirementDraft,
  groupMarkedOperands,
  invalidDraftLeafIds,
  invalidMinXpGroupIds,
  isInternalUrl,
  lastGroupId,
  removeDraftLeaf,
  requirementCanvasOf,
  requirementGroupViews,
  requirementItemsOf,
  requirementSummary,
  setDraftMinXp,
  setDraftOp,
  toggleBatchCandidate,
  toggleDraftLeaf,
  type RequirementDraft,
  type RequirementDraftNode,
  type RequirementGroupDraft,
  type RequirementLeafDraft,
  type RequirementRef,
  type RequirementWords,
} from './requirement-picker';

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

function boundary(id: string): Activity {
  return {
    id,
    name: id,
    isMandatory: false,
    positionX: 0,
    positionY: 0,
    boundary: 'start',
  };
}

function unit(id: string, activities: Activity[] = []): Section {
  return { id, name: `Unidad ${id}`, xpThreshold: 0, order: 0, activities };
}

const WORDS: RequirementWords = {
  and: 'y',
  or: 'o',
  xp: minXp => `${minXp} XP`,
};

const names = (id: string): string => id.toUpperCase();

function groupOf(draft: RequirementDraft, groupId: number): RequirementGroupDraft | undefined {
  return draft.operands.find(
    (operand): operand is RequirementGroupDraft =>
      operand.kind === 'group' && operand.id === groupId,
  );
}

describe('requirementCanvasOf', () => {
  const sections = [
    unit('u1', [boundary('s1'), node('a'), node('b'), boundary('end1')]),
    unit('u2', [node('c'), node('d')]),
    unit('u3', []),
  ];

  it('offers a node every other node of the course, whatever its position or unit', () => {
    const canvas = requirementCanvasOf(sections, 'node', 'b');

    expect(canvas).not.toBeNull();
    expect(canvas?.ownerName).toBe('Nodo b');
    expect(canvas?.ownerUnitId).toBe('u1');
    expect(canvas?.units.map(item => item.id)).toEqual(['u1', 'u2', 'u3']);
    expect(requirementItemsOf(canvas!).map(item => [item.id, item.eligible])).toEqual([
      ['a', true],
      ['b', false],
      ['c', true],
      ['d', true],
    ]);
    expect(requirementItemsOf(canvas!).map(item => item.index)).toEqual([0, 1, 2, 3]);
    expect(canvas?.units[0].items[1].self).toBe(true);
    expect(canvas?.units[0].items[1].reasons).toEqual(['self']);
  });

  it('lets a node require one placed after it (order is not a rule)', () => {
    const canvas = requirementCanvasOf(sections, 'node', 'a');

    expect(requirementItemsOf(canvas!).find(item => item.id === 'b')?.eligible).toBe(true);
  });

  it('refuses an optional node and a cycle, saying why', () => {
    const withOptional = [
      unit('u1', [node('a'), node('b', { isMandatory: false })]),
      unit('u2', [node('c', { rule: { op: 'AND', operands: [{ elementId: 'a' }] } })]),
    ];
    const canvas = requirementCanvasOf(withOptional, 'node', 'a');
    const items = requirementItemsOf(canvas!);

    expect(items.find(item => item.id === 'b')?.reasons).toEqual(['optional']);
    expect(items.find(item => item.id === 'c')?.reasons).toEqual(['cycle']);
    expect(canvasVerdictOf(canvas!, 'node')('ghost')).toEqual({
      allowed: false,
      reasons: ['missing'],
    });
  });

  it('skips the boundary nodes the system wires to the unit', () => {
    const canvas = requirementCanvasOf(sections, 'node', 'a');

    expect(canvas?.units[0].items.map(item => item.id)).toEqual(['a', 'b']);
    expect(requirementItemsOf(canvas!)[0].self).toBe(true);
  });

  it('offers a unit every other unit of the course, before or after it', () => {
    const canvas = requirementCanvasOf(sections, 'section', 'u2');

    expect(canvas?.ownerName).toBe('Unidad u2');
    expect(canvas?.units.map(item => [item.id, item.eligible])).toEqual([
      ['u1', true],
      ['u2', false],
      ['u3', true],
    ]);
    expect(canvas?.units[1].reasons).toEqual(['self']);
    expect(canvas?.units[0].nodeNames).toEqual(['Nodo a', 'Nodo b']);
  });

  it('is null when the owner is not in the roadmap', () => {
    expect(requirementCanvasOf(sections, 'node', 'missing')).toBeNull();
    expect(requirementCanvasOf(sections, 'section', 'missing')).toBeNull();
  });

  it('never offers a life-recovery node, to a node or to a unit', () => {
    const withRecovery = [
      unit('u1', [node('a'), node('r', { type: 'practical-challenge', livesPolicy: 'RECOVERY' })]),
      unit('u2', [node('c')]),
    ];

    const forNode = requirementCanvasOf(withRecovery, 'node', 'c');
    const forUnit = requirementCanvasOf(withRecovery, 'section', 'u2');

    expect(requirementItemsOf(forNode!).map(item => item.id)).toEqual(['a', 'c']);
    expect(requirementItemsOf(forUnit!).map(item => item.id)).toEqual(['a', 'c']);
  });

  it('lists for a life-recovery node only what it still requires, all of it refused', () => {
    const recovery = node('r', {
      type: 'practical-challenge',
      livesPolicy: 'RECOVERY',
      rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
    });
    const canvas = requirementCanvasOf(
      [unit('u1', [node('a'), node('b'), recovery]), unit('u2', [node('c')])],
      'node',
      'r',
    );

    // Not «not found»: the owner is there and can take out what it still has.
    expect(canvas).not.toBeNull();
    expect(requirementItemsOf(canvas!).map(item => [item.id, item.eligible])).toEqual([
      ['a', false],
      ['r', false],
    ]);
    expect(requirementItemsOf(canvas!)[0].reasons).toContain('recoveryOwner');
    expect(canvas!.units.every(item => !item.eligible)).toBe(true);
    expect(canvas!.units[0].nodeNames).toEqual(['Nodo a', 'Nodo r']);
    // A picker offers it no minimum XP and no groups: its rule is only emptied.
    expect(canvas!.ownerMayRequire).toBe(false);
    expect(
      requirementCanvasOf([unit('u1', [node('a'), node('b')])], 'node', 'a')!.ownerMayRequire,
    ).toBe(true);
  });

  it('keeps a saved prerequisite that is a recovery node, so it can be taken out', () => {
    const owner = node('c', {
      rule: { op: 'AND', operands: [{ elementId: 'r', elementType: 'NODE' }] },
    });
    const canvas = requirementCanvasOf(
      [
        unit('u1', [
          node('a'),
          node('r', { type: 'practical-challenge', livesPolicy: 'RECOVERY' }),
        ]),
        unit('u2', [owner]),
      ],
      'node',
      'c',
    );

    const saved = requirementItemsOf(canvas!).find(item => item.id === 'r');
    expect(saved?.eligible).toBe(false);
    expect(saved?.reasons).toContain('recovery');
  });

  it('draws in a unit only the nodes it offers', () => {
    const canvas = requirementCanvasOf(
      [
        unit('u1', [
          node('a'),
          node('r', { type: 'practical-challenge', livesPolicy: 'RECOVERY' }),
        ]),
        unit('u2', [node('c')]),
      ],
      'section',
      'u2',
    );

    expect(canvas!.units[0].nodeNames).toEqual(['Nodo a']);
  });
});

describe('the draft of the rule', () => {
  it('adds an element once and takes it out again', () => {
    const once = addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'a');

    expect(draftLeafIds(once)).toEqual(['a']);
    expect(draftLeafIds(toggleDraftLeaf(once, 'a'))).toEqual([]);
  });

  it('takes an element out of a group and drops the group it leaves empty', () => {
    const root = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'), 'c'),
      [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'leaf', itemId: 'b' },
      ],
      'OR',
      1,
    );
    const withoutA = removeDraftLeaf(root, 'a');

    expect(draftLeafIds(withoutA)).toEqual(['c', 'b']);
    expect(draftGroupIds(withoutA)).toEqual([1]);
    expect(draftLeafIds(removeDraftLeaf(withoutA, 'b'))).toEqual(['c']);
    expect(draftGroupIds(removeDraftLeaf(withoutA, 'b'))).toEqual([]);
  });

  it('dissolves a group and keeps its members where it was', () => {
    const root = addDraftLeaf(
      groupMarkedOperands(
        addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'),
        [
          { kind: 'leaf', itemId: 'a' },
          { kind: 'leaf', itemId: 'b' },
        ],
        'AND',
        1,
      ),
      'c',
    );
    const flat = dissolveDraftGroup(root, 1);

    expect(draftGroupIds(flat)).toEqual([]);
    expect(draftLeafIds(flat)).toEqual(['a', 'b', 'c']);
  });

  it('nests a marked group inside a new one, keeping the leaves it already had', () => {
    const grouped = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'), 'c'),
      [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'leaf', itemId: 'b' },
      ],
      'OR',
      1,
    );
    const refs: RequirementRef[] = [
      { kind: 'group', groupId: 1 },
      { kind: 'leaf', itemId: 'c' },
    ];
    const nested = groupMarkedOperands(grouped, refs, 'AND', 2);

    expect(draftGroupIds(nested)).toEqual([2, 1]);
    expect(draftLeafIds(nested)).toEqual(['c', 'a', 'b']);
    expect(lastGroupId(nested)).toBe(2);
    expect(groupOf(nested, 2)?.operands[1]).toMatchObject({ kind: 'group', id: 1 });
  });

  it('wraps a marked leaf of a group on its own, leaving the rest where it was', () => {
    const grouped = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'), 'c'),
      [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'leaf', itemId: 'b' },
      ],
      'AND',
      1,
    );
    const again = groupMarkedOperands(grouped, [{ kind: 'leaf', itemId: 'a' }], 'OR', 2);

    expect(draftGroupIds(again)).toEqual([1, 2]);
    expect(requirementSummary(again, names, WORDS)).toBe('C y B y A');
  });

  it('does nothing when nothing is marked', () => {
    const root = addDraftLeaf(emptyRequirementDraft(), 'a');

    expect(groupMarkedOperands(root, [], 'AND', 1)).toBe(root);
  });

  it('sets the operator of the root and of a group', () => {
    const root = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'),
      [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'leaf', itemId: 'b' },
      ],
      'OR',
      1,
    );

    expect(setDraftOp(root, 0, 'OR').op).toBe('OR');
    expect(setDraftOp(root, 1, 'AND').operands[0]).toMatchObject({ kind: 'group', op: 'AND' });
  });

  it('reports only the minimum XP that is not a whole number of zero or more', () => {
    const root = setDraftMinXp(addDraftLeaf(emptyRequirementDraft(), 'a'), 0, '-1');
    const grouped = groupMarkedOperands(root, [{ kind: 'leaf', itemId: 'a' }], 'AND', 1);
    const withGroupXp = setDraftMinXp(grouped, 1, '12,5');

    expect(invalidMinXpGroupIds(withGroupXp)).toEqual([0, 1]);
    expect(invalidMinXpGroupIds(setDraftMinXp(withGroupXp, 0, ''))).toEqual([1]);
    expect(invalidMinXpGroupIds(setDraftMinXp(withGroupXp, 1, '200'))).toEqual([0]);
  });
});

describe('draftToRule', () => {
  const order = (id: string): number => ['a', 'b', 'c'].indexOf(id);

  it('keeps a single element as a flat AND rule', () => {
    const rule = draftToRule(addDraftLeaf(emptyRequirementDraft(), 'a'), order);

    expect(rule).toEqual({ op: 'AND', operands: [{ elementId: 'a' }] });
    expect(needsRuleTree(rule)).toBe(false);
  });

  it('sends the operator of a group and the minimum XP of each group', () => {
    const grouped = setDraftMinXp(
      groupMarkedOperands(
        addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'), 'c'),
        [
          { kind: 'leaf', itemId: 'b' },
          { kind: 'leaf', itemId: 'c' },
        ],
        'OR',
        1,
      ),
      1,
      '200',
    );
    const rule = draftToRule(grouped, order);

    expect(rule).toEqual({
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }], minXp: 200 },
      ],
    });
    expect(needsRuleTree(rule)).toBe(true);
  });

  it('orders the leaves of every group by course order', () => {
    const grouped = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'c'), 'a'), 'b'),
      [
        { kind: 'leaf', itemId: 'c' },
        { kind: 'leaf', itemId: 'b' },
        { kind: 'leaf', itemId: 'a' },
      ],
      'AND',
      1,
    );
    const rule = draftToRule(grouped, order);

    expect(rule.operands[0]).toEqual({
      op: 'AND',
      operands: [{ elementId: 'a' }, { elementId: 'b' }, { elementId: 'c' }],
    });
  });

  it('ignores an invalid minimum XP instead of sending it (the page blocks the save first)', () => {
    const root = setDraftMinXp(addDraftLeaf(emptyRequirementDraft(), 'a'), 0, 'mucho');

    expect(draftToRule(root, order)).toEqual({ op: 'AND', operands: [{ elementId: 'a' }] });
  });
});

describe('draftFromRule', () => {
  it('reads a nested rule into groups and keeps a flat one flat', () => {
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    };
    const { draft, invalid } = draftFromRule(rule, new Set(['a', 'b', 'c']));

    expect(invalid).toEqual([]);
    expect(draft.op).toBe('AND');
    expect(draftGroupIds(draft)).toEqual([1]);
    expect(draftLeafIds(draft)).toEqual(['a', 'b', 'c']);
    expect(draftToRule(draft)).toEqual(rule);
  });

  it('keeps the leaves the policy refuses where they were and reports them', () => {
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'ghost' }, { elementId: 'b' }] },
      ],
    };
    const { draft, invalid } = draftFromRule(rule, new Set(['a', 'b']));

    expect(invalid).toEqual(['ghost']);
    expect(draftLeafIds(draft)).toEqual(['a', 'ghost', 'b']);
    expect(draftToRule(draft)).toEqual(rule);
    const verdict = (id: string): PrerequisiteVerdict =>
      id === 'ghost' ? { allowed: false, reasons: ['missing'] } : { allowed: true, reasons: [] };
    expect(invalidDraftLeafIds(draft, verdict)).toEqual(['ghost']);
    expect(invalidDraftLeafIds(removeDraftLeaf(draft, 'ghost'), verdict)).toEqual([]);
  });
});

describe('requirementSummary', () => {
  it('reads a group inside the rule as A y (B o C) · 200 XP', () => {
    const root = setDraftMinXp(
      groupMarkedOperands(
        addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'), 'c'),
        [
          { kind: 'leaf', itemId: 'b' },
          { kind: 'leaf', itemId: 'c' },
        ],
        'OR',
        1,
      ),
      0,
      '200',
    );

    expect(requirementSummary(root, names, WORDS)).toBe('A y (B o C) · 200 XP');
  });

  it('is empty when nothing is required', () => {
    expect(requirementSummary(emptyRequirementDraft(), names, WORDS)).toBe('');
  });

  it('shows a unit minimum XP even when no other unit is required', () => {
    const draft = setDraftMinXp(emptyRequirementDraft(), 0, '200');
    expect(requirementSummary(draft, names, WORDS)).toBe('200 XP');
  });
});

describe('requirementGroupViews', () => {
  it('lists the root and the nested groups with their depth', () => {
    const grouped = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'), 'c'),
      [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'leaf', itemId: 'b' },
      ],
      'AND',
      1,
    );
    const nested = groupMarkedOperands(grouped, [{ kind: 'group', groupId: 1 }], 'OR', 2);
    const views = requirementGroupViews(nested, names, id => `Grupo ${id}`);

    expect(views.map(view => [view.id, view.depth])).toEqual([
      [0, 0],
      [2, 1],
      [1, 2],
    ]);
    expect(views[0].groups).toEqual([{ id: 2, label: 'el equipo del módulo' }]);
    expect(views[2].leaves.map(leaf => leaf.name)).toEqual(['A', 'B']);
  });
});

describe('draftHasLeaf', () => {
  it('finds a leaf inside a group', () => {
    const grouped = groupMarkedOperands(
      addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b'),
      [{ kind: 'leaf', itemId: 'b' }],
      'AND',
      1,
    );

    expect(draftHasLeaf(grouped, 'b')).toBe(true);
    expect(draftHasLeaf(grouped, 'c')).toBe(false);
  });
});

describe('isInternalUrl', () => {
  it('accepts app paths and rejects another site', () => {
    expect(isInternalUrl('/roadmap/teacher/course/1/map')).toBe(true);
    expect(isInternalUrl('//evil.test/path')).toBe(false);
    expect(isInternalUrl('https://evil.test')).toBe(false);
    expect(isInternalUrl(null)).toBe(false);
  });
});

describe('subsection requirement candidates', () => {
  it('finds a node in a subsection and offers its siblings in any position', () => {
    const parent = unit('parent');
    parent.subsections = [unit('sub', [node('a'), node('b'), node('c')])];
    const canvas = requirementCanvasOf([parent], 'node', 'b');
    expect(canvas?.ownerUnitId).toBe('sub');
    expect(
      canvas &&
        requirementItemsOf(canvas)
          .filter(item => item.eligible)
          .map(item => item.id),
    ).toEqual(['a', 'c']);
  });
});

describe('applyCandidateBatch', () => {
  const leaf = (id: string): RequirementLeafDraft => ({ kind: 'leaf', itemId: id });
  const allow =
    (refused: Record<string, PrerequisiteRejection> = {}) =>
    (id: string): PrerequisiteVerdict =>
      refused[id] ? { allowed: false, reasons: [refused[id]] } : { allowed: true, reasons: [] };
  const base: RequirementDraft = {
    op: 'AND',
    minXpText: '200',
    operands: [leaf('a'), { kind: 'group', id: 1, op: 'OR', minXpText: '', operands: [leaf('b')] }],
  };

  it('adds the whole batch to the active group and nothing else', () => {
    const result = applyCandidateBatch(base, ['c', 'd'], 1, 'active', allow());

    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.added).toEqual(['c', 'd']);
    expect(result.draft.minXpText).toBe('200');
    expect(groupOf(result.draft, 1)?.operands).toEqual([leaf('b'), leaf('c'), leaf('d')]);
    expect(result.draft.operands[0]).toEqual(leaf('a'));
  });

  it('wraps the batch in a new AND or OR group inside the active one', () => {
    const result = applyCandidateBatch(base, ['c', 'd'], 0, 'or', allow());

    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.groupId).toBe(2);
    expect(groupOf(result.draft, 2)).toEqual({
      kind: 'group',
      id: 2,
      op: 'OR',
      minXpText: '',
      operands: [leaf('c'), leaf('d')],
    });
    expect(groupOf(result.draft, 1)).toEqual(groupOf(base, 1));
  });

  it('rejects the whole batch when one element is refused, with every reason', () => {
    const result = applyCandidateBatch(base, ['c', 'x'], 0, 'active', allow({ x: 'cycle' }));

    expect(result).toEqual({
      ok: false,
      cause: 'rejected',
      rejected: [{ id: 'x', reasons: ['cycle'] }],
    });
  });

  it('skips elements already in the draft and refuses a group that is gone', () => {
    const again = applyCandidateBatch(base, ['a', 'b'], 0, 'and', allow());
    expect(again.ok && again.draft).toBe(base);

    expect(applyCandidateBatch(base, ['c'], 9, 'active', allow())).toEqual({
      ok: false,
      cause: 'group-missing',
      rejected: [],
    });
    expect(applyCandidateBatch(base, [], 0, 'active', allow())).toEqual({
      ok: false,
      cause: 'empty',
      rejected: [],
    });
  });

  it('toggles a candidate in the batch keeping the marking order', () => {
    expect(toggleBatchCandidate(['a'], 'b')).toEqual(['a', 'b']);
    expect(toggleBatchCandidate(['a', 'b'], 'a')).toEqual(['b']);
  });
});

describe('addEmptyDraftGroup', () => {
  it('creates an empty group inside the active one that survives removing another leaf', () => {
    const draft = addDraftLeaf(addDraftLeaf(emptyRequirementDraft(), 'a'), 'b');
    const created = addEmptyDraftGroup(draft, 0, 'OR');

    expect(created?.groupId).toBe(1);
    const after = removeDraftLeaf(created!.draft, 'b');
    expect(draftGroupIds(after)).toEqual([1]);
    expect(draftToRule(after)).toEqual({ op: 'AND', operands: [{ elementId: 'a' }] });
    expect(addEmptyDraftGroup(draft, 7)).toBeNull();
  });

  it('keeps an explicit zero minimum in the rule but leaves it out of the summary', () => {
    const draft = setDraftMinXp(addDraftLeaf(emptyRequirementDraft(), 'a'), 0, '0');

    expect(draftToRule(draft).minXp).toBe(0);
    expect(requirementSummary(draft, names, WORDS)).toBe('A');
  });
});

// The draft model (requirement-picker.ts, «Draft» section) is shared by the inspector of the
// learning map, the prerequisites screen, the creation wizard and the entity editor. Each of them
// edits a rule only through these functions, so a wrong prune, renumbering or conversion here
// would change what students need on every screen at once. Drafts are written literally below,
// so each test states the exact tree it starts from.
describe('draft model', () => {
  /** A leaf of the draft. */
  const leaf = (itemId: string): RequirementLeafDraft => ({ kind: 'leaf', itemId });
  /** A group of the draft; no minimum unless one is typed. */
  const group = (
    id: number,
    op: PrerequisiteMode,
    operands: RequirementDraftNode[],
    minXpText = '',
  ): RequirementGroupDraft => ({ kind: 'group', id, op, minXpText, operands });
  /** The root of the draft. */
  const root = (
    op: PrerequisiteMode,
    operands: RequirementDraftNode[],
    minXpText = '',
  ): RequirementDraft => ({ op, minXpText, operands });
  /** A leaf of a saved rule. */
  const el = (elementId: string): RuleLeaf => ({ elementId });
  /** Course order: a, b, c, d, e, f. */
  const order = (id: string): number => ['a', 'b', 'c', 'd', 'e', 'f'].indexOf(id);
  /** Every element of the course order, all allowed by the policy. */
  const ALL: ReadonlySet<string> = new Set(['a', 'b', 'c', 'd', 'e', 'f']);
  /** A policy that allows everything except the given ids, each refused with its reasons. */
  const policy =
    (
      refused: Record<string, PrerequisiteRejection[]> = {},
    ): ((id: string) => PrerequisiteVerdict) =>
    (id: string): PrerequisiteVerdict =>
      refused[id] ? { allowed: false, reasons: refused[id] } : { allowed: true, reasons: [] };
  const label = (groupId: number): string => `Grupo ${groupId}`;

  // Opening a rule reads it into a draft and saving writes it back (draftFromRule / draftToRule).
  // A lossy round trip would silently change what students need, so shape, operators and every
  // minimum must survive it, and the saved form must be stable after one save.
  describe('draftFromRule and draftToRule round trips', () => {
    // Rule: a rule already in course order, groups after leaves, reads and saves unchanged, root
    // and group minimums included (draftFromRule JSDoc: «without losing anything»).
    // Given an OR root asking 300 XP over a, b, (c and d, 100 XP) and (e or f)
    // When it is read into a draft and written back in course order
    // Then the rule equals the saved one and nothing is reported invalid
    it('reads and writes a canonical nested rule unchanged, minimums included', () => {
      const rule: RuleGroup = {
        op: 'OR',
        minXp: 300,
        operands: [
          el('a'),
          el('b'),
          { op: 'AND', operands: [el('c'), el('d')], minXp: 100 },
          { op: 'OR', operands: [el('e'), el('f')] },
        ],
      };
      const { draft, invalid } = draftFromRule(rule, ALL);

      expect(invalid).toEqual([]);
      expect(requirementGroupViews(draft, names, label).map(view => view.minXpText)).toEqual([
        '300',
        '100',
        '',
      ]);
      expect(draftToRule(draft, order)).toEqual(rule);
    });

    // Rule: an explicit 0 is a minimum, not its absence: it reads as '0' and is saved again
    // (rule-tree.ts ruleGroup JSDoc; draftMinXp: «`0` stays 0»).
    // Given a rule whose OR group asks for 0 XP
    // When it is read and written back
    // Then the group text is '0' and the saved group still carries minXp 0
    it('keeps an explicit zero minimum of a group through the round trip', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [el('a'), { op: 'OR', operands: [el('b'), el('c')], minXp: 0 }],
      };
      const { draft } = draftFromRule(rule, ALL);

      expect(groupOf(draft, 1)?.minXpText).toBe('0');
      expect(draftToRule(draft, order)).toEqual(rule);
    });

    // Rule: group ids are numbered from 1 in the order groups finish, inner ones first: unique,
    // not positional (draftFromRule JSDoc), and a new group takes the next free id.
    // Given a root with (a and b) nested in an OR group, then another AND group
    // When it is read into a draft
    // Then the outer OR is 2, the inner AND 1, the last group 3, and a new group gets 4
    it('numbers groups from 1 in the order they finish, inner ones first', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          { op: 'OR', operands: [{ op: 'AND', operands: [el('a'), el('b')] }, el('c')] },
          { op: 'AND', operands: [el('d'), el('e')] },
        ],
      };
      const { draft } = draftFromRule(rule, ALL);

      expect(draftGroupIds(draft)).toEqual([2, 1, 3]);
      expect(lastGroupId(draft)).toBe(3);
      expect(addEmptyDraftGroup(draft, 0)?.groupId).toBe(4);
    });

    // Rule: saved groups without leaves are the one thing dropped, since they require nothing; a
    // group holding only empty groups has no leaves either (draftFromRule JSDoc).
    // Given a root with a, an empty OR group, an AND group holding only an empty group, and an OR
    // group with b and 50 XP
    // When it is read into a draft
    // Then the draft holds a and the OR group with b, numbered 1, its minimum kept as text
    it('drops saved groups without leaves, also one holding only empty groups', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          el('a'),
          { op: 'OR', operands: [] },
          { op: 'AND', operands: [{ op: 'OR', operands: [] }] },
          { op: 'OR', operands: [el('b')], minXp: 50 },
        ],
      };

      expect(draftFromRule(rule, ALL).draft.operands).toEqual([
        leaf('a'),
        group(1, 'OR', [leaf('b')], '50'),
      ]);
    });

    // Rule: a group with fewer than two operands is saved as AND, there is nothing to combine; for
    // the root the count is taken after its empty groups are dropped (draftToRule, groupOf @param).
    // Given a saved OR group with one leaf and 50 XP, and an OR root whose other operand is empty
    // When each draft is written
    // Then both are saved as AND with the minimum kept, while the draft itself still says OR
    it('saves a group with fewer than two operands as AND', () => {
      const { draft } = draftFromRule(
        { op: 'AND', operands: [el('a'), { op: 'OR', operands: [el('b')], minXp: 50 }] },
        ALL,
      );

      expect(groupOf(draft, 1)?.op).toBe('OR');
      expect(draftToRule(draft, order)).toEqual({
        op: 'AND',
        operands: [el('a'), { op: 'AND', operands: [el('b')], minXp: 50 }],
      });
      expect(draftToRule(root('OR', [leaf('a'), group(1, 'OR', [])]), order)).toEqual({
        op: 'AND',
        operands: [el('a')],
      });
    });

    // Rule: a refused or unknown saved leaf stays where it was and is reported in `invalid` once
    // each, in the order it appears (draftFromRule @param allowed).
    // Given a rule naming x and y twice each, only a being allowed
    // When it is read into a draft
    // Then invalid is [x, y] and every leaf is still in its place, the group included
    it('reports each refused saved leaf once, in order, and keeps it in place', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [el('x'), { op: 'OR', operands: [el('y'), el('a'), el('x')] }, el('y')],
      };
      const { draft, invalid } = draftFromRule(rule, new Set(['a']));

      expect(invalid).toEqual(['x', 'y']);
      expect(draft.operands).toEqual([
        leaf('x'),
        group(1, 'OR', [leaf('y'), leaf('a'), leaf('x')]),
        leaf('y'),
      ]);
    });

    // Rule: the saved rule is independent of click order: leaves in course order, the groups of a
    // parent after its leaves, so a second save sends the same rule (draftToRule @param orderOf;
    // prerequisites-screen.md: `dirty` compares draftToRule of both).
    // Given a rule listing (c or b) before a
    // When it is read and saved, then read and saved again
    // Then the first save gives a, (b or c) and the second save gives exactly the same
    it('normalizes to course order with groups last, and is stable after one save', () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [{ op: 'OR', operands: [el('c'), el('b')] }, el('a')],
      };
      const once = draftToRule(draftFromRule(rule, ALL).draft, order);

      expect(once).toEqual({
        op: 'AND',
        operands: [el('a'), { op: 'OR', operands: [el('b'), el('c')] }],
      });
      expect(draftToRule(draftFromRule(once, ALL).draft, order)).toEqual(once);
    });

    // Rule: without `orderOf` the leaves keep draft order, and groups still follow the leaves of
    // their parent (draftToRule @param orderOf: «Either way»).
    // Given a draft with an OR group of e and d before the leaves c and a
    // When it is written without a course order
    // Then the leaves come first as c, a and the group keeps e, d
    it('keeps draft order without a course order, groups still after leaves', () => {
      const draft = root('AND', [group(1, 'OR', [leaf('e'), leaf('d')]), leaf('c'), leaf('a')]);

      expect(draftToRule(draft)).toEqual({
        op: 'AND',
        operands: [el('c'), el('a'), { op: 'OR', operands: [el('e'), el('d')] }],
      });
    });

    // Rule: empty groups directly in the root are dropped even with a minimum XP; an empty group
    // nested deeper is kept and validateRule reports it (draftToRule JSDoc).
    // Given a root with a, an empty OR group asking 100 XP, and an AND group of b plus an empty
    // group
    // When it is written
    // Then the root keeps a and the AND group, the deeper empty group stays and is flagged
    it('drops empty groups of the root, even with XP, and keeps deeper ones for validateRule', () => {
      const rule = draftToRule(
        root('AND', [
          leaf('a'),
          group(1, 'OR', [], '100'),
          group(2, 'AND', [leaf('b'), group(3, 'OR', [])]),
        ]),
        order,
      );

      expect(rule).toEqual({
        op: 'AND',
        operands: [el('a'), { op: 'AND', operands: [el('b'), { op: 'AND', operands: [] }] }],
      });
      expect(validateRule(rule)).toContainEqual({ code: 'empty-group', path: [1, 1] });
    });

    // Rule: the minimum is parsed when the rule is built, blanks around digits are trimmed
    // (parseMinXp), so what the field shows as valid is what gets saved.
    // Given a root minimum typed as « 120 »
    // When the draft is checked and written
    // Then it is not reported invalid and the rule asks for 120 XP
    it('saves a minimum typed with blanks around it as its number', () => {
      const draft = setDraftMinXp(root('AND', [leaf('a')]), 0, ' 120 ');

      expect(invalidMinXpGroupIds(draft)).toEqual([]);
      expect(draftToRule(draft).minXp).toBe(120);
    });
  });

  // The batch apply (applyCandidateBatch) is all or nothing: the prerequisites screen moves an
  // element between groups through it (prerequisites-screen.md, «Combine conditions»), so the
  // policy must be checked again on every apply and a refusal must leave the draft untouched.
  describe('applyCandidateBatch modes and refusals', () => {
    const base = root('AND', [leaf('a'), group(1, 'OR', [leaf('b')])]);

    // Rule: `and` wraps the new elements in a new AND group inside the active one, numbered after
    // the highest id in use (applyCandidateBatch JSDoc; lastGroupId + 1).
    // Given a root with a and an OR group numbered 5
    // When c and d are applied to the root in `and` mode
    // Then a new AND group 6 with c and d is appended to the root, and its id is returned
    it('wraps an AND batch in a new group numbered after the highest id', () => {
      const gapped = root('AND', [leaf('a'), group(5, 'OR', [leaf('b')])]);

      expect(applyCandidateBatch(gapped, ['c', 'd'], 0, 'and', policy())).toEqual({
        ok: true,
        added: ['c', 'd'],
        groupId: 6,
        draft: root('AND', [
          leaf('a'),
          group(5, 'OR', [leaf('b')]),
          group(6, 'AND', [leaf('c'), leaf('d')]),
        ]),
      });
    });

    // Rule: the new group goes inside the active group, not into the root (applyCandidateBatch
    // @param groupId).
    // Given the base draft with OR group 1 active
    // When c and d are applied in `or` mode
    // Then group 1 holds b and a new OR group 2 with c and d; the root is otherwise unchanged
    it('creates the OR group inside the active nested group', () => {
      const result = applyCandidateBatch(base, ['c', 'd'], 1, 'or', policy());

      expect(result).toEqual({
        ok: true,
        added: ['c', 'd'],
        groupId: 2,
        draft: root('AND', [
          leaf('a'),
          group(1, 'OR', [leaf('b'), group(2, 'OR', [leaf('c'), leaf('d')])]),
        ]),
      });
    });

    // Rule: repeats count once and elements already required anywhere are skipped, so applying
    // twice never duplicates a leaf; with nothing new the same draft comes back and no group is
    // created (applyCandidateBatch JSDoc, @param batch).
    // Given the base draft (a in the root, b in group 1)
    // When c, b, c go to the root; a, c are wrapped in OR; and a, b are wrapped in OR
    // Then only c is added each time, the OR group holds c alone, and the last apply is a no-op
    it('counts repeated marks once and skips elements the draft already requires', () => {
      const active = applyCandidateBatch(base, ['c', 'b', 'c'], 0, 'active', policy());
      const wrapped = applyCandidateBatch(base, ['a', 'c'], 0, 'or', policy());
      const nothing = applyCandidateBatch(base, ['a', 'b'], 1, 'or', policy());

      expect(active).toEqual({
        ok: true,
        added: ['c'],
        draft: root('AND', [leaf('a'), group(1, 'OR', [leaf('b')]), leaf('c')]),
      });
      expect(wrapped.ok && wrapped.draft.operands.at(-1)).toEqual(group(2, 'OR', [leaf('c')]));
      expect(nothing).toEqual({ ok: true, draft: base, added: [] });
      expect(nothing.ok && nothing.draft).toBe(base);
    });

    // Rule: checks run in order: an empty batch, then policy refusals, then the target group; a
    // refusal lists every refused element with every reason, in batch order (applyCandidateBatch
    // JSDoc; BatchRejection: reasons never empty).
    // Given a policy refusing x (optional and cycle) and y (missing), and a group 9 that is gone
    // When an empty batch, a batch x, c, y and a batch c are applied to group 9
    // Then the causes are `empty`, `rejected` with x and y, and `group-missing`, in that order
    it('checks an empty batch first, then the policy, then the target group', () => {
      const refuse = policy({ x: ['optional', 'cycle'], y: ['missing'] });

      expect(applyCandidateBatch(base, [], 9, 'active', refuse)).toEqual({
        ok: false,
        cause: 'empty',
        rejected: [],
      });
      expect(applyCandidateBatch(base, ['x', 'c', 'y'], 9, 'and', refuse)).toEqual({
        ok: false,
        cause: 'rejected',
        rejected: [
          { id: 'x', reasons: ['optional', 'cycle'] },
          { id: 'y', reasons: ['missing'] },
        ],
      });
      expect(applyCandidateBatch(base, ['c'], 9, 'and', refuse)).toEqual({
        ok: false,
        cause: 'group-missing',
        rejected: [],
      });
    });

    // Rule: every element is revalidated against the latest state, the ones the draft already
    // has included (applyCandidateBatch JSDoc: «Every element is revalidated»).
    // Given b already in the draft and a policy that now refuses it as a cycle
    // When b and c are applied
    // Then the whole batch is rejected for b and c is not added
    it('refuses a batch naming an element the draft has but the policy now refuses', () => {
      expect(applyCandidateBatch(base, ['b', 'c'], 0, 'active', policy({ b: ['cycle'] }))).toEqual({
        ok: false,
        cause: 'rejected',
        rejected: [{ id: 'b', reasons: ['cycle'] }],
      });
    });

    // Rule: the batch takes its verdicts from the canvas policy: optional nodes, ids the canvas
    // does not know and the owner itself are refused (canvasVerdictOf JSDoc; DEC-023).
    // Given a unit with a, an optional b and the owner node
    // When a, b, an unknown id and the owner are applied for that owner; then a alone
    // Then the first batch is rejected for b, ghost and the owner; the second adds a
    it('applies the verdicts of a real canvas', () => {
      const canvas = requirementCanvasOf(
        [unit('u1', [node('a'), node('b', { isMandatory: false }), node('owner')])],
        'node',
        'owner',
      )!;
      const verdictOf = canvasVerdictOf(canvas, 'node');
      const draft = emptyRequirementDraft();

      expect(
        applyCandidateBatch(draft, ['a', 'b', 'ghost', 'owner'], 0, 'active', verdictOf),
      ).toEqual({
        ok: false,
        cause: 'rejected',
        rejected: [
          { id: 'b', reasons: ['optional'] },
          { id: 'ghost', reasons: ['missing'] },
          { id: 'owner', reasons: ['self'] },
        ],
      });
      expect(applyCandidateBatch(draft, ['a'], 0, 'active', verdictOf)).toMatchObject({
        ok: true,
        added: ['a'],
      });
    });
  });

  // «+ Crear grupo» / «+ Subgrupo» (addEmptyDraftGroup): the empty group must be addressable right
  // away (the caller makes it active), yet an empty group of the root must never reach the backend.
  describe('addEmptyDraftGroup', () => {
    // Rule: the new group is OR by default (the «Cualquiera» subgroup), goes inside the given
    // parent at any depth and takes lastGroupId + 1; the input draft is not edited
    // (addEmptyDraftGroup JSDoc, @param op).
    // Given a root with a and an AND group 3 holding b
    // When an empty group is added inside group 3
    // Then group 4 (OR, empty) is appended to group 3, and a nested empty group is still written
    it('creates an empty OR group inside a nested parent, numbered after the highest id', () => {
      const draft = root('AND', [leaf('a'), group(3, 'AND', [leaf('b')])]);
      const created = addEmptyDraftGroup(draft, 3);

      expect(created).toEqual({
        groupId: 4,
        draft: root('AND', [leaf('a'), group(3, 'AND', [leaf('b'), group(4, 'OR', [])])]),
      });
      expect(draft.operands[1]).toEqual(group(3, 'AND', [leaf('b')]));
      expect(draftToRule(created!.draft, order)).toEqual({
        op: 'AND',
        operands: [el('a'), { op: 'AND', operands: [el('b'), { op: 'AND', operands: [] }] }],
      });
    });

    // Rule: an empty group directly in the root is dropped by draftToRule even with a minimum, so
    // leaving it empty never sends an empty group (addEmptyDraftGroup JSDoc).
    // Given a draft with a and a new empty root group whose minimum is typed as 100
    // When the draft is written
    // Then the rule requires a alone, without the group or its minimum
    it('never sends an empty root group, not even with a minimum XP', () => {
      const created = addEmptyDraftGroup(root('AND', [leaf('a')]), 0)!;
      const withXp = setDraftMinXp(created.draft, created.groupId, '100');

      expect(draftToRule(withXp, order)).toEqual({ op: 'AND', operands: [el('a')] });
    });
  });

  // Dissolving a group (dissolveDraftGroup) must never lose a choice of the teacher: its operands
  // take its place, nested groups included.
  describe('dissolveDraftGroup', () => {
    const nested = root('AND', [
      leaf('a'),
      group(1, 'AND', [leaf('b'), group(2, 'OR', [leaf('c'), leaf('d')]), leaf('e')]),
      leaf('f'),
    ]);

    // Rule: the operands stay where the group was, inside its parent (dissolveDraftGroup JSDoc).
    // Given group 2 (c or d) between b and e inside group 1
    // When group 2 is dissolved
    // Then group 1 reads b, c, d, e and the rest of the draft is unchanged
    it('leaves the operands of a nested group in its place inside the parent', () => {
      expect(dissolveDraftGroup(nested, 2)).toEqual(
        root('AND', [
          leaf('a'),
          group(1, 'AND', [leaf('b'), leaf('c'), leaf('d'), leaf('e')]),
          leaf('f'),
        ]),
      );
    });

    // Rule: dissolving an outer group keeps the groups it held whole (dissolveDraftGroup JSDoc:
    // «nothing the teacher chose is lost»).
    // Given group 1 holding b, group 2 and e
    // When group 1 is dissolved
    // Then the root reads a, b, group 2 (c or d), e, f
    it('keeps the inner groups whole when an outer group is dissolved', () => {
      expect(dissolveDraftGroup(nested, 1)).toEqual(
        root('AND', [
          leaf('a'),
          leaf('b'),
          group(2, 'OR', [leaf('c'), leaf('d')]),
          leaf('e'),
          leaf('f'),
        ]),
      );
    });

    // Rule: the root (0) cannot be dissolved, and an unknown id leaves an equal copy
    // (dissolveDraftGroup JSDoc).
    // Given the nested draft
    // When the root and an unknown group are dissolved
    // Then both results equal the draft
    it('cannot dissolve the root and ignores an unknown id', () => {
      expect(dissolveDraftGroup(nested, 0)).toEqual(nested);
      expect(dissolveDraftGroup(nested, 9)).toEqual(nested);
    });
  });

  // Removing a leaf (removeDraftLeaf) prunes only the groups that removal emptied: an empty group
  // must never reach the backend, but one the teacher just created must survive until filled.
  describe('removeDraftLeaf pruning', () => {
    // Rule: a group left with nothing by the removal goes, and so does each parent it empties in
    // turn (removeDraftLeaf JSDoc: «A group left with nothing goes too»).
    // Given a root with a and group 2 holding only group 1, which holds only b
    // When b is removed
    // Then both groups go and the root keeps a
    it('prunes every group the removal empties, up the tree', () => {
      const draft = root('AND', [leaf('a'), group(2, 'OR', [group(1, 'AND', [leaf('b')])])]);

      expect(removeDraftLeaf(draft, 'b')).toEqual(root('AND', [leaf('a')]));
    });

    // Rule: groups that were already empty stay (removeDraftLeaf JSDoc), so «+ Crear grupo» is not
    // undone by removing another requirement.
    // Given a root with a, an empty group 1, and group 2 with b and an empty group 3
    // When a is removed, then b
    // Then groups 1, 2 and 3 all remain; group 2 keeps the empty group 3
    it('keeps groups that were already empty', () => {
      const draft = root('AND', [
        leaf('a'),
        group(1, 'OR', []),
        group(2, 'AND', [leaf('b'), group(3, 'OR', [])]),
      ]);
      const withoutA = removeDraftLeaf(draft, 'a');

      expect(withoutA).toEqual(
        root('AND', [group(1, 'OR', []), group(2, 'AND', [leaf('b'), group(3, 'OR', [])])]),
      );
      expect(removeDraftLeaf(withoutA, 'b')).toEqual(
        root('AND', [group(1, 'OR', []), group(2, 'AND', [group(3, 'OR', [])])]),
      );
    });

    // Rule: an element is removed wherever it is (removeDraftLeaf JSDoc); a saved rule may name it
    // in two groups, and the draft keeps both (draftFromRule).
    // Given x in the root and again in group 1 next to y
    // When x is removed
    // Then x is gone from both places and group 1 keeps y
    it('removes an element from every place it appears', () => {
      const draft = root('AND', [leaf('x'), group(1, 'OR', [leaf('x'), leaf('y')])]);
      const result = removeDraftLeaf(draft, 'x');

      expect(result).toEqual(root('AND', [group(1, 'OR', [leaf('y')])]));
      expect(draftHasLeaf(result, 'x')).toBe(false);
    });

    // Rule: an id the draft does not require leaves an equal copy (removeDraftLeaf JSDoc).
    // Given a draft with a and a group of b
    // When an unknown id is removed
    // Then the result equals the draft
    it('leaves an equal copy for an id the draft does not require', () => {
      const draft = root('AND', [leaf('a'), group(1, 'OR', [leaf('b')])]);

      expect(removeDraftLeaf(draft, 'ghost')).toEqual(draft);
    });
  });

  // Operator and minimum of one group (setDraftOp / setDraftMinXp): an edit on one group must not
  // leak into its parent or its children, at any depth.
  describe('setDraftOp and setDraftMinXp', () => {
    const draft = root('AND', [
      leaf('a'),
      group(1, 'AND', [leaf('b'), group(2, 'AND', [leaf('c'), leaf('d')])]),
    ]);

    // Rule: the operator of the root (0) or of one group changes alone; an unknown id changes
    // nothing (setDraftOp JSDoc).
    // Given group 2 nested inside group 1
    // When group 2, then the root, then an unknown group are set to OR
    // Then only that group's operator changes each time, and the unknown id gives an equal copy
    it('sets the operator of one group at any depth and of the root', () => {
      expect(setDraftOp(draft, 2, 'OR')).toEqual(
        root('AND', [
          leaf('a'),
          group(1, 'AND', [leaf('b'), group(2, 'OR', [leaf('c'), leaf('d')])]),
        ]),
      );
      expect(setDraftOp(draft, 0, 'OR')).toEqual({ ...draft, op: 'OR' });
      expect(setDraftOp(draft, 7, 'OR')).toEqual(draft);
    });

    // Rule: the minimum is stored exactly as typed, parsing happens when the rule is built; an
    // unknown id changes nothing (setDraftMinXp JSDoc).
    // Given the same draft
    // When group 2 gets « 12,5 » and an unknown group gets 100
    // Then group 2 stores « 12,5 » untouched, it is the only invalid one, and the unknown id
    // leaves an equal copy
    it('stores the minimum of one group as typed', () => {
      const typed = setDraftMinXp(draft, 2, ' 12,5 ');

      expect(requirementGroupViews(typed, names, label).map(view => view.minXpText)).toEqual([
        '',
        '',
        ' 12,5 ',
      ]);
      expect(invalidMinXpGroupIds(typed)).toEqual([2]);
      expect(setDraftMinXp(draft, 7, '100')).toEqual(draft);
    });
  });

  // The save gate on minimum XP (invalidMinXpGroupIds): saving waits until every typed minimum is
  // a whole number of zero or more (prerequisites-screen.md, «Minimum XP that is not a whole
  // number»), so the accepted texts must match what draftToRule will send.
  describe('invalidMinXpGroupIds', () => {
    // Rule: empty means none and is fine, 0 is valid, blanks around digits are trimmed; signs,
    // decimals, exponents and words are invalid (invalidMinXpGroupIds JSDoc; parseMinXp).
    // Given a root whose minimum is typed as each text
    // When the draft is checked
    // Then only the texts that are not a whole number of zero or more report the root
    it.each<[string, boolean]>([
      ['', true],
      ['0', true],
      [' 15 ', true],
      ['-1', false],
      ['1.5', false],
      ['1e3', false],
      ['+5', false],
      ['doscientos', false],
    ])('a root minimum typed as %j is valid: %s', (text, valid) => {
      const draft = setDraftMinXp(root('AND', [leaf('a')]), 0, text);

      expect(invalidMinXpGroupIds(draft)).toEqual(valid ? [] : [0]);
    });

    // Rule: ids come root (0) first, then depth first (invalidMinXpGroupIds JSDoc), so the screen
    // marks the first field the teacher has to fix.
    // Given an invalid root, group 2 holding group 1, then group 3, every minimum invalid
    // When the draft is checked
    // Then the ids read 0, 2, 1, 3
    it('lists the root first, then the groups depth first', () => {
      const draft = root(
        'AND',
        [
          group(2, 'OR', [group(1, 'AND', [leaf('a')], 'y')], 'x'),
          group(3, 'OR', [leaf('b')], 'z'),
        ],
        '-1',
      );

      expect(invalidMinXpGroupIds(draft)).toEqual([0, 2, 1, 3]);
    });
  });

  // The group list (requirementGroupViews) is what the inspector and the combine modal draw: one
  // row per group, never repeated, with the values the teacher typed.
  describe('requirementGroupViews', () => {
    // Rule: the root always comes first, so the list is never empty (requirementGroupViews JSDoc).
    // Given a draft that requires nothing
    // When its groups are listed
    // Then there is exactly the root, with no leaves and no groups
    it('lists the root alone for an empty draft', () => {
      expect(requirementGroupViews(emptyRequirementDraft(), names, label)).toEqual([
        { id: 0, op: 'AND', minXpText: '', depth: 0, leaves: [], groups: [] },
      ]);
    });

    // Rule: each view carries the group's operator and minimum as stored (valid or not), its own
    // leaves with the names nameOf gives, and its groups by reference (RequirementGroupView JSDoc).
    // Given an OR root asking « -5 » with a, an OR group 1 of b asking « abc », and c
    // When its groups are listed
    // Then the root lists a and c plus «el equipo del módulo», and group 1 lists b with its text, at depth 1
    it('shows each group as stored, with its direct leaves and its groups by reference', () => {
      const draft = root('OR', [leaf('a'), group(1, 'OR', [leaf('b')], 'abc'), leaf('c')], '-5');

      expect(requirementGroupViews(draft, names, label)).toEqual([
        {
          id: 0,
          op: 'OR',
          minXpText: '-5',
          depth: 0,
          leaves: [
            { id: 'a', name: 'A' },
            { id: 'c', name: 'C' },
          ],
          groups: [{ id: 1, label: 'el equipo del módulo' }],
        },
        {
          id: 1,
          op: 'OR',
          minXpText: 'abc',
          depth: 1,
          leaves: [{ id: 'b', name: 'B' }],
          groups: [],
        },
      ]);
    });
  });

  // The rule in words (requirementSummary): the status line, card tooltips and announcements of
  // the learning map read it, so it must say exactly what the student will need.
  describe('requirementSummary', () => {
    // Rule: operands join with the word of their group; a group with a single operand needs no
    // parentheses (requirementSummary JSDoc: parentheses for «two or more operands»).
    // Given an OR root with a and an AND group holding only b
    // When it is summarised
    // Then it reads «A o B»
    it('joins an OR root with «o» and reads a one-operand group without parentheses', () => {
      const draft = root('OR', [leaf('a'), group(1, 'AND', [leaf('b')])]);

      expect(requirementSummary(draft, names, WORDS)).toBe('A o B');
    });

    // Rule: a group inside another one goes in parentheses at every level, a group that is the
    // root's only operand included, since the root's operands start at depth 1 (render JSDoc).
    // Given a and (b or (c and d)); and a root whose only operand is (b or c)
    // When both are summarised
    // Then they read «A y (B o (C y D))» and «(B o C)»
    it('puts every nested group of two or more operands in parentheses', () => {
      const deep = root('AND', [
        leaf('a'),
        group(2, 'OR', [leaf('b'), group(1, 'AND', [leaf('c'), leaf('d')])]),
      ]);
      const single = root('AND', [group(1, 'OR', [leaf('b'), leaf('c')])]);

      expect(requirementSummary(deep, names, WORDS)).toBe('A y (B o (C y D))');
      expect(requirementSummary(single, names, WORDS)).toBe('(B o C)');
    });

    // Rule: a group minimum goes inside its group's parentheses and the root minimum comes last;
    // only a positive valid minimum is mentioned, 0 and invalid text ask for nothing (summaryXp
    // JSDoc).
    // Given a y (b o c) with 100 XP on the group and 200 XP on the root, then the group minimum
    // replaced by invalid text, then by 0
    // When each is summarised
    // Then the first reads the group minimum inside its parentheses and the root's after them;
    // the others only the root's
    it('reads group and root minimums in order, leaving out zero and invalid ones', () => {
      const draft = root('AND', [leaf('a'), group(1, 'OR', [leaf('b'), leaf('c')], '100')], '200');

      expect(requirementSummary(draft, names, WORDS)).toBe('A y (B o C · 100 XP) · 200 XP');
      expect(requirementSummary(setDraftMinXp(draft, 1, 'abc'), names, WORDS)).toBe(
        'A y (B o C) · 200 XP',
      );
      expect(requirementSummary(setDraftMinXp(draft, 1, '0'), names, WORDS)).toBe(
        'A y (B o C) · 200 XP',
      );
    });

    // Rule: the summary says what will be saved, and draftToRule never sends an empty group of the
    // root; «+ Crear grupo» (addEmptyDraftGroup) leaves one in the draft until it is filled.
    // Given the draft «A» plus an empty OR group just created in the root
    // When it is summarised
    // Then it reads «A», with no dangling «y», also when the empty group has a minimum or holds
    // another empty group; once filled, the group reads as usual
    it('reads a draft with an empty group without a dangling connector', () => {
      const created = root('AND', [leaf('a'), group(1, 'OR', [])]);
      const withMinimum = root('AND', [leaf('a'), group(1, 'OR', [], '100')]);
      const nested = root('OR', [group(1, 'AND', [group(2, 'OR', [])]), leaf('a')]);
      const filled = root('AND', [leaf('a'), group(1, 'OR', [leaf('b'), leaf('c')])]);

      expect(requirementSummary(created, names, WORDS)).toBe('A');
      expect(requirementSummary(withMinimum, names, WORDS)).toBe('A');
      expect(requirementSummary(nested, names, WORDS)).toBe('A');
      expect(requirementSummary(filled, names, WORDS)).toBe('A y (B o C)');
    });

    // Rule: the summary must tell whose minimum it states (requirementSummary JSDoc: a group
    // minimum «is one more condition of that group»; formatRule puts it inside the parentheses).
    // Given a y (b o c) once with 100 XP on the OR group only, once with 100 XP on the root only
    // When both are summarised
    // Then they read «A y (B o C · 100 XP)» and «A y (B o C) · 100 XP»; a one-operand group
    // with a minimum gets parentheses too, so «A y (B · 100 XP)» never reads as the root's
    it('tells a group minimum apart from the root minimum', () => {
      const onGroup = root('AND', [leaf('a'), group(1, 'OR', [leaf('b'), leaf('c')], '100')]);
      const onRoot = root('AND', [leaf('a'), group(1, 'OR', [leaf('b'), leaf('c')])], '100');
      const single = root('AND', [leaf('a'), group(1, 'OR', [leaf('b')], '100')]);

      expect(requirementSummary(onGroup, names, WORDS)).toBe('A y (B o C · 100 XP)');
      expect(requirementSummary(onRoot, names, WORDS)).toBe('A y (B o C) · 100 XP');
      expect(requirementSummary(single, names, WORDS)).toBe('A y (B · 100 XP)');
    });
  });

  // Small lookups the screens call before every edit: whether the active group still exists and
  // which id the next group takes. A wrong answer sends edits to a group that is gone.
  describe('draftHasGroup and lastGroupId', () => {
    const draft = root('AND', [
      group(2, 'OR', [group(7, 'AND', [leaf('a')])]),
      group(3, 'OR', [leaf('b')]),
    ]);

    // Rule: the root (0) always exists, groups are found at any depth, anything else does not
    // exist (draftHasGroup JSDoc).
    // Given an empty draft, and a draft with group 7 nested in group 2 plus group 3
    // When groups are looked up
    // Then 0 exists in both, 2, 3 and 7 exist, 1 and -1 do not
    it('always finds the root and finds groups at any depth', () => {
      expect(draftHasGroup(emptyRequirementDraft(), 0)).toBe(true);
      expect([0, 2, 3, 7].map(id => draftHasGroup(draft, id))).toEqual([true, true, true, true]);
      expect([1, -1].map(id => draftHasGroup(draft, id))).toEqual([false, false]);
    });

    // Rule: the highest id in use, at any depth and with gaps; 0 with no groups (lastGroupId
    // JSDoc), so the next group never reuses an id.
    // Given a draft with no groups, and the draft with groups 2, 7 (nested) and 3
    // When the last id is read
    // Then it is 0 and 7
    it('returns the highest group id at any depth, 0 without groups', () => {
      expect(lastGroupId(root('AND', [leaf('a')]))).toBe(0);
      expect(lastGroupId(draft)).toBe(7);
    });
  });

  // Wrapping marked operands in a new group (groupMarkedOperands): what the teacher marks moves
  // as a whole and nothing is duplicated or lost.
  describe('groupMarkedOperands', () => {
    // Rule: the new group holds the moved operands in draft order, not marking order, and goes at
    // the end of the root (groupMarkedOperands JSDoc).
    // Given a root a, b, c
    // When c then a are marked and grouped with AND as group 1
    // Then the root reads b and group 1 with a, c
    it('moves marked operands in draft order into a new group at the end of the root', () => {
      const draft = root('AND', [leaf('a'), leaf('b'), leaf('c')]);
      const refs: RequirementRef[] = [
        { kind: 'leaf', itemId: 'c' },
        { kind: 'leaf', itemId: 'a' },
      ];

      expect(groupMarkedOperands(draft, refs, 'AND', 1)).toEqual(
        root('AND', [leaf('b'), group(1, 'AND', [leaf('a'), leaf('c')])]),
      );
    });

    // Rule: a leaf marked inside a marked group moves with its group, never twice
    // (groupMarkedOperands @param refs).
    // Given group 1 (a or b) and c, with a and group 1 both marked
    // When they are grouped as group 2
    // Then group 2 holds group 1 whole and a appears once in the draft
    it('moves a marked leaf with its marked group instead of twice', () => {
      const draft = root('AND', [group(1, 'OR', [leaf('a'), leaf('b')]), leaf('c')]);
      const refs: RequirementRef[] = [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'group', groupId: 1 },
      ];
      const result = groupMarkedOperands(draft, refs, 'AND', 2);

      expect(result).toEqual(
        root('AND', [leaf('c'), group(2, 'AND', [group(1, 'OR', [leaf('a'), leaf('b')])])]),
      );
      expect(draftLeafIds(result)).toEqual(['c', 'a', 'b']);
    });

    // Rule: a marked leaf inside an unmarked group is pulled out of it; an unmarked group left
    // with nothing is dropped, one that was already empty included (inline comment of
    // groupMarkedOperands, «partition»).
    // Given group 1 holding only a, an empty group 3 and b
    // When a and b are marked and grouped with OR as group 5
    // Then the root holds only group 5 with a and b
    it('drops unmarked groups the grouping leaves empty, already empty ones included', () => {
      const draft = root('AND', [group(1, 'OR', [leaf('a')]), group(3, 'AND', []), leaf('b')]);
      const refs: RequirementRef[] = [
        { kind: 'leaf', itemId: 'a' },
        { kind: 'leaf', itemId: 'b' },
      ];

      expect(groupMarkedOperands(draft, refs, 'OR', 5)).toEqual(
        root('AND', [group(5, 'OR', [leaf('a'), leaf('b')])]),
      );
    });

    // Rule: when no ref matches an operand the draft comes back unchanged, the same object
    // (groupMarkedOperands JSDoc).
    // Given a draft with a
    // When an unknown leaf and an unknown group are marked and grouped
    // Then the very same draft is returned
    it('returns the same draft when no ref matches an operand', () => {
      const draft = root('AND', [leaf('a')]);
      const refs: RequirementRef[] = [
        { kind: 'leaf', itemId: 'ghost' },
        { kind: 'group', groupId: 9 },
      ];

      expect(groupMarkedOperands(draft, refs, 'AND', 1)).toBe(draft);
    });
  });

  // Rule: a unit required by a node keeps its type through the draft; otherwise the backend reads
  // it as a node and the editor flags a valid requirement as invalid.
  describe('mixed rules', () => {
    it('keeps the type of a unit leaf from the saved rule to the rule that is sent', () => {
      const saved: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: 'n1' }, { elementId: 'u1', elementType: 'SECTION' }],
      };
      const { draft } = draftFromRule(saved, new Set());
      expect(draftToRule(draft)).toEqual(saved);
    });

    it('judges a unit required by a node with the policy, not as an unknown leaf', () => {
      // u1 comes before u3 and nothing requires E back: a valid requirement of E.
      const sections = [unit('u1', [node('a')]), unit('u2'), unit('u3', [node('e')])];
      const canvas = requirementCanvasOf(sections, 'node', 'e');
      expect(canvas).not.toBeNull();
      const verdictOf = canvasVerdictOf(canvas!, 'node');
      expect(verdictOf('u1').allowed).toBe(true);
      // Other units are available; the owner's own unit is refused.
      expect(canvas!.units.map(u => [u.id, u.eligible])).toEqual([
        ['u1', true],
        ['u2', true],
        ['u3', false],
      ]);
      expect(verdictOf('missing').allowed).toBe(false);
    });
  });
});
