import { describe, expect, it } from 'vitest';

import type { MissingRule, RuleGroup } from '../data-access/roadmap/roadmap.models';
import {
  explainRule,
  missesElements,
  missingRuleOf,
  missingToRule,
  ruleSegments,
  totalMissingXp,
  type RuleSegment,
} from './missing-rule';
import { flatRule, ruleGroup, ruleLeaf } from './rule-tree';

/** A y (B o C) */
const COMBINED: RuleGroup = ruleGroup('AND', [
  ruleLeaf('a'),
  ruleGroup('OR', [ruleLeaf('b'), ruleLeaf('c')]),
]);

const gap = (partial: Partial<MissingRule> & Pick<MissingRule, 'op'>): MissingRule => ({
  missingXp: 0,
  missingElements: [],
  missingGroups: [],
  ...partial,
});

const passing =
  (...ids: string[]) =>
  (id: string): boolean =>
    ids.includes(id);

const NAMES: Record<string, string> = { a: 'A', b: 'B', c: 'C', d: 'D' };
const WORDS = { AND: 'y', OR: 'o' };

/** The rule in words with the done nodes marked, e.g. `✓A y (B o C)`. */
function written(rule: RuleGroup, missing: MissingRule): string {
  const explained = explainRule(rule, missing);
  if (explained === null) return 'none';
  const pieces = ruleSegments(
    explained,
    id => NAMES[id],
    WORDS,
    xp => `min ${xp} XP`,
  );
  return pieces.map(mark).join('');
}

function mark(piece: RuleSegment): string {
  if (piece.kind === 'text') return piece.text;
  if (piece.kind === 'done') return '✓';
  return piece.met ? `✓${piece.name}` : piece.name;
}

describe('missingRuleOf (what the backend evaluator would report)', () => {
  it('is null when the rule is met', () => {
    expect(missingRuleOf(COMBINED, passing('a', 'c'), 0)).toBeNull();
  });

  it('lists the unmet leaves of an AND and the whole unmet OR group', () => {
    expect(missingRuleOf(COMBINED, passing(), 0)).toEqual(
      gap({
        op: 'AND',
        missingElements: ['a'],
        missingGroups: [gap({ op: 'OR', missingElements: ['b', 'c'] })],
      }),
    );
  });

  it('keeps only what is unmet inside an AND', () => {
    expect(missingRuleOf(COMBINED, passing('a'), 0)).toEqual(
      gap({ op: 'AND', missingGroups: [gap({ op: 'OR', missingElements: ['b', 'c'] })] }),
    );
  });

  it('asks for the minimum XP as one more condition, dropping the nodes once they are met', () => {
    const rule = ruleGroup('AND', [ruleLeaf('a')], 500);

    expect(missingRuleOf(rule, passing(), 320)).toEqual(
      gap({ op: 'AND', missingXp: 180, missingElements: ['a'] }),
    );
    expect(missingRuleOf(rule, passing('a'), 320)).toEqual(gap({ op: 'AND', missingXp: 180 }));
    expect(missingRuleOf(rule, passing('a'), 500)).toBeNull();
  });

  it('only asks for XP from a group without operands, and for nothing without a minimum', () => {
    expect(missingRuleOf(ruleGroup('AND', [], 100), passing(), 40)).toEqual(
      gap({ op: 'AND', missingXp: 60 }),
    );
    expect(missingRuleOf(ruleGroup('AND', []), passing(), 0)).toBeNull();
  });
});

describe('explainRule (HU-59 CA4)', () => {
  it('marks A as done when only B or C is missing', () => {
    const missing = gap({
      op: 'AND',
      missingGroups: [gap({ op: 'OR', missingElements: ['b', 'c'] })],
    });

    expect(written(COMBINED, missing)).toBe('✓A y (B o C)');
  });

  it('marks nothing when everything is missing', () => {
    const missing = missingRuleOf(COMBINED, passing(), 0)!;

    expect(written(COMBINED, missing)).toBe('A y (B o C)');
  });

  it('marks the leaves already passed of an AND, and shows an unmet OR with all its alternatives', () => {
    const rule = flatRule('AND', ['a', 'b', 'c']);

    expect(written(rule, gap({ op: 'AND', missingElements: ['c'] }))).toBe('✓A y ✓B y C');
    expect(
      written(flatRule('OR', ['a', 'b']), gap({ op: 'OR', missingElements: ['a', 'b'] })),
    ).toBe('A o B');
  });

  it('writes a minimum XP after the operands of its group', () => {
    const rule = ruleGroup('AND', [ruleLeaf('a'), ruleLeaf('b')], 500);

    expect(written(rule, gap({ op: 'AND', missingXp: 200, missingElements: ['b'] }))).toBe(
      '✓A y B, min 500 XP',
    );
  });

  it('writes a rule that only asks for XP', () => {
    expect(written(ruleGroup('AND', [], 500), gap({ op: 'AND', missingXp: 180 }))).toBe(
      'min 500 XP',
    );
  });

  it('does not claim which alternative was passed when an OR only lacks XP', () => {
    const rule = ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')], 100);

    expect(written(rule, gap({ op: 'OR', missingXp: 50 }))).toBe('A o B, min 100 XP');
  });

  it('marks every node of a group the backend does not list as met', () => {
    const rule = ruleGroup('AND', [
      ruleLeaf('a'),
      ruleGroup('AND', [ruleLeaf('b'), ruleLeaf('c')]),
      ruleGroup('OR', [ruleLeaf('d'), ruleLeaf('a')]),
    ]);
    const missing = gap({
      op: 'AND',
      missingGroups: [gap({ op: 'OR', missingElements: ['d', 'a'] })],
    });

    expect(written(rule, missing)).toBe('✓A y (✓B y ✓C) y (D o A)');
  });

  it('puts the mark on a met OR group, not on a leaf, and matches the unmet group to its place', () => {
    const rule = ruleGroup('AND', [
      ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')]),
      ruleGroup('OR', [ruleLeaf('c'), ruleLeaf('d')]),
    ]);
    const missing = gap({
      op: 'AND',
      missingGroups: [gap({ op: 'OR', missingElements: ['c', 'd'] })],
    });

    expect(written(rule, missing)).toBe('✓(A o B) y (C o D)');
  });

  it('gives up when the missing part does not belong to the rule, so the caller shows the generic text', () => {
    expect(explainRule(COMBINED, gap({ op: 'OR', missingElements: ['a'] }))).toBeNull();
    expect(explainRule(COMBINED, gap({ op: 'AND', missingElements: ['z'] }))).toBeNull();
    expect(
      explainRule(
        COMBINED,
        gap({ op: 'AND', missingGroups: [gap({ op: 'AND', missingElements: ['b'] })] }),
      ),
    ).toBeNull();
    expect(explainRule(COMBINED, gap({ op: 'AND', missingXp: 10 }))).toBeNull();
  });
});

describe('the missing part in words', () => {
  const missing = gap({
    op: 'AND',
    missingXp: 120,
    missingElements: ['a'],
    missingGroups: [gap({ op: 'OR', missingXp: 300, missingElements: ['b', 'c'] })],
  });

  it('becomes a rule of its own', () => {
    expect(missingToRule(missing)).toEqual(
      ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [ruleLeaf('b'), ruleLeaf('c')])]),
    );
  });

  it('reads a group that only holds another one as that one', () => {
    const nested = gap({
      op: 'AND',
      missingGroups: [gap({ op: 'OR', missingElements: ['b', 'c'] })],
    });

    expect(missingToRule(nested)).toEqual(ruleGroup('OR', [ruleLeaf('b'), ruleLeaf('c')]));
  });

  it('adds up to the largest XP any group still asks for', () => {
    expect(totalMissingXp(missing)).toBe(300);
    expect(totalMissingXp(gap({ op: 'AND' }))).toBe(0);
  });

  it('tells apart missing nodes from missing only XP', () => {
    expect(missesElements(missing)).toBe(true);
    expect(missesElements(gap({ op: 'AND', missingXp: 5 }))).toBe(false);
    expect(missesElements(gap({ op: 'AND', missingGroups: [gap({ op: 'OR' })] }))).toBe(true);
  });
});
