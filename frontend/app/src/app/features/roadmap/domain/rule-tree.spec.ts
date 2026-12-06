import { describe, expect, it } from 'vitest';

import type { RuleGroup } from '../data-access/roadmap/roadmap.models';
import {
  asFlatRule,
  describeRuleTree,
  combinedRuleOf,
  flatRule,
  formatRule,
  hasMinXp,
  isNestedRule,
  isValidMinXp,
  needsRuleTree,
  parseMinXp,
  replaceElement,
  ruleDepth,
  ruleGroup,
  ruleLeaf,
  ruleLeaves,
  ruleLeavesTyped,
  validateRule,
  withoutElement,
} from './rule-tree';

/** A y (B o C) */
const COMBINED: RuleGroup = ruleGroup('AND', [
  ruleLeaf('a'),
  ruleGroup('OR', [ruleLeaf('b'), ruleLeaf('c')]),
]);

const WORDS = { AND: 'y', OR: 'o' };
const labelOf = (id: string): string => id.toUpperCase();

describe('rule tree helpers (HU-59)', () => {
  it('writes a flat rule as a one-level group, the way the backend reads it', () => {
    expect(flatRule('OR', ['a', 'b'])).toEqual({
      op: 'OR',
      operands: [{ elementId: 'a' }, { elementId: 'b' }],
    });
    expect(flatRule('AND', [])).toEqual({ op: 'AND', operands: [] });
  });

  it('tells a rule with groups from a flat one', () => {
    expect(isNestedRule(COMBINED)).toBe(true);
    expect(isNestedRule(flatRule('AND', ['a', 'b']))).toBe(false);
    expect(combinedRuleOf({ rule: COMBINED })).toBe(COMBINED);
    expect(combinedRuleOf({ rule: flatRule('AND', ['a']) })).toBeUndefined();
    expect(combinedRuleOf({})).toBeUndefined();
  });

  it('turns a flat rule back into mode + ids and refuses to flatten groups', () => {
    expect(asFlatRule(flatRule('OR', ['a', 'b']))).toEqual({
      mode: 'OR',
      prerequisiteIds: ['a', 'b'],
    });
    expect(asFlatRule(COMBINED)).toBeNull();
  });

  it('lists every node of the rule once, in order of appearance', () => {
    expect(ruleLeaves(COMBINED)).toEqual(['a', 'b', 'c']);
    expect(ruleLeaves(ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [ruleLeaf('a')])]))).toEqual(
      ['a'],
    );
    expect(ruleLeaves(ruleGroup('AND', []))).toEqual([]);
  });

  it('counts the levels of groups', () => {
    expect(ruleDepth(ruleLeaf('a'))).toBe(0);
    expect(ruleDepth(flatRule('AND', ['a']))).toBe(1);
    expect(ruleDepth(COMBINED)).toBe(2);
    expect(ruleDepth(ruleGroup('AND', [COMBINED]))).toBe(3);
  });

  describe('validateRule', () => {
    it('accepts a rule with a group, and an empty root (it clears the rules)', () => {
      expect(validateRule(COMBINED)).toEqual([]);
      expect(validateRule(ruleGroup('AND', []))).toEqual([]);
    });

    it('rejects an empty group inside the root', () => {
      const rule = ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [])]);

      expect(validateRule(rule)).toEqual([{ code: 'empty-group', path: [1] }]);
    });

    it('rejects the same node twice in one group, but not in different groups', () => {
      const twice = ruleGroup('AND', [ruleLeaf('a'), ruleLeaf('a')]);
      const inGroup = ruleGroup('AND', [
        ruleLeaf('a'),
        ruleGroup('OR', [ruleLeaf('b'), ruleLeaf('b')]),
      ]);
      const acrossGroups = ruleGroup('AND', [
        ruleLeaf('a'),
        ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')]),
      ]);

      expect(validateRule(twice)).toEqual([
        { code: 'duplicate-element', path: [], elementId: 'a' },
      ]);
      expect(validateRule(inGroup)).toEqual([
        { code: 'duplicate-element', path: [1], elementId: 'b' },
      ]);
      expect(validateRule(acrossGroups)).toEqual([]);
    });

    it('rejects more than one level of groups inside the root', () => {
      const deep = ruleGroup('AND', [
        ruleGroup('OR', [ruleLeaf('a'), ruleGroup('AND', [ruleLeaf('b')])]),
      ]);

      expect(validateRule(deep)).toEqual([{ code: 'too-deep', path: [0, 1] }]);
    });
  });

  describe('changing a rule when a node changes', () => {
    it('drops the leaf of a deleted node and the groups it leaves empty', () => {
      expect(withoutElement(COMBINED, 'b')).toEqual(
        ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [ruleLeaf('c')])]),
      );
      const alone = ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [ruleLeaf('b')])]);
      expect(withoutElement(alone, 'b')).toEqual(flatRule('AND', ['a']));
      expect(withoutElement(flatRule('AND', ['a']), 'a')).toEqual(ruleGroup('AND', []));
    });

    it('slots a new node in the place of another one, inside groups too', () => {
      expect(replaceElement(COMBINED, 'b', 'x')).toEqual(
        ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [ruleLeaf('x'), ruleLeaf('c')])]),
      );
      expect(COMBINED.operands[0]).toEqual(ruleLeaf('a'));
    });
  });

  describe('formatRule', () => {
    it('reads A y (B o C): the root bare, a group in parentheses', () => {
      expect(formatRule(COMBINED, labelOf, WORDS)).toBe('A y (B o C)');
    });

    it('reads a flat rule and several groups', () => {
      expect(formatRule(flatRule('OR', ['a', 'b', 'c']), labelOf, WORDS)).toBe('A o B o C');
      const two = ruleGroup('AND', [
        ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')]),
        ruleGroup('OR', [ruleLeaf('c'), ruleLeaf('d')]),
      ]);
      expect(formatRule(two, labelOf, WORDS)).toBe('(A o B) y (C o D)');
    });

    it('does not wrap a group of a single node, and reads an empty rule as nothing', () => {
      const one = ruleGroup('AND', [ruleLeaf('a'), ruleGroup('OR', [ruleLeaf('b')])]);

      expect(formatRule(one, labelOf, WORDS)).toBe('A y B');
      expect(formatRule(ruleGroup('AND', []), labelOf, WORDS)).toBe('');
    });
  });
});

describe('rule tree helpers: edge cases (HU-59)', () => {
  it('counts 0 for a leaf, 1 for an empty or flat root, and one more per nested level', () => {
    expect(ruleDepth(ruleLeaf('a'))).toBe(0);
    expect(ruleDepth(ruleGroup('AND', []))).toBe(1);
    expect(ruleDepth(COMBINED)).toBe(2);
    expect(
      ruleDepth(ruleGroup('AND', [ruleGroup('OR', [ruleGroup('AND', [ruleLeaf('a')])])])),
    ).toBe(3);
  });

  it('has no combined rule for a node without rule or with a flat one', () => {
    expect(combinedRuleOf({})).toBeUndefined();
    expect(combinedRuleOf({ rule: flatRule('AND', ['a', 'b']) })).toBeUndefined();
    expect(combinedRuleOf({ rule: ruleGroup('AND', []) })).toBeUndefined();
  });

  it('lists a node once even when it appears in the root and in a group', () => {
    const repeated = ruleGroup('AND', [
      ruleLeaf('a'),
      ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')]),
    ]);

    expect(ruleLeaves(repeated)).toEqual(['a', 'b']);
    expect(ruleLeaves(ruleGroup('AND', []))).toEqual([]);
  });

  it('accepts the same node in the root and in a group, but not twice inside the group', () => {
    const inBoth = ruleGroup('AND', [
      ruleLeaf('a'),
      ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')]),
    ]);
    const twice = ruleGroup('AND', [
      ruleLeaf('a'),
      ruleGroup('OR', [ruleLeaf('b'), ruleLeaf('b')]),
    ]);

    expect(validateRule(inBoth)).toEqual([]);
    expect(validateRule(twice)).toEqual([{ code: 'duplicate-element', path: [1], elementId: 'b' }]);
  });

  it('reports every problem at once, with the position of each group', () => {
    const broken = ruleGroup('AND', [
      ruleGroup('OR', []),
      ruleLeaf('a'),
      ruleGroup('OR', [ruleLeaf('b')]),
      ruleGroup('OR', []),
    ]);

    expect(validateRule(broken).map(issue => [issue.code, issue.path])).toEqual([
      ['empty-group', [0]],
      ['empty-group', [3]],
    ]);
  });

  it('leaves the rule as it was when the removed node is not in it, and never mutates it', () => {
    const before = JSON.stringify(COMBINED);

    expect(withoutElement(COMBINED, 'zzz')).toEqual(COMBINED);
    withoutElement(COMBINED, 'b');
    replaceElement(COMBINED, 'a', 'x');
    expect(JSON.stringify(COMBINED)).toBe(before);
  });

  it('keeps an empty root when its last node goes away (the rules are cleared)', () => {
    expect(withoutElement(flatRule('AND', ['a']), 'a')).toEqual(ruleGroup('AND', []));
    expect(withoutElement(ruleGroup('OR', [ruleGroup('AND', [ruleLeaf('a')])]), 'a')).toEqual(
      ruleGroup('OR', []),
    );
  });

  it('leaves the rule alone when the replaced node is not in it', () => {
    expect(replaceElement(COMBINED, 'zzz', 'x')).toEqual(COMBINED);
  });

  it('reads a group of an OR rule in parentheses and a single leaf bare', () => {
    const rule = ruleGroup('OR', [ruleLeaf('a'), ruleGroup('AND', [ruleLeaf('b'), ruleLeaf('c')])]);

    expect(formatRule(rule, labelOf, WORDS)).toBe('A o (B y C)');
    expect(formatRule(ruleLeaf('a'), labelOf, WORDS)).toBe('A');
  });
});

describe('describeRuleTree', () => {
  it('reads a rule with groups with the translated joiners', () => {
    const translate = (key: string, params?: Record<string, string | number>): string =>
      key === 'rulesWizard.node.requiresTree'
        ? `Requires: ${params?.['rule']}`
        : key.endsWith('and')
          ? 'and'
          : 'or';
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'a' },
        { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
      ],
    };

    expect(describeRuleTree(rule, id => id.toUpperCase(), translate)).toBe(
      'Requires: A and (B or C)',
    );
  });
});

describe('minimum XP of a unit rule (HU-58)', () => {
  /** B, plus 500 XP */
  const WITH_XP = ruleGroup('AND', [ruleLeaf('b')], 500);

  it('only adds minXp to the group when there is one', () => {
    expect(ruleGroup('AND', [ruleLeaf('a')])).toEqual({
      op: 'AND',
      operands: [{ elementId: 'a' }],
    });
    expect('minXp' in ruleGroup('AND', [])).toBe(false);
    expect(ruleGroup('AND', [], 0)).toEqual({ op: 'AND', operands: [], minXp: 0 });
  });

  it('needs the tree for groups or for a minimum XP, even a zero one, and for nothing else', () => {
    expect(needsRuleTree(WITH_XP)).toBe(true);
    expect(needsRuleTree(ruleGroup('AND', [], 0))).toBe(true);
    expect(needsRuleTree(COMBINED)).toBe(true);
    expect(needsRuleTree(flatRule('OR', ['a', 'b']))).toBe(false);
    expect(needsRuleTree(flatRule('AND', []))).toBe(false);
  });

  it('refuses to flatten a rule that asks for XP', () => {
    expect(asFlatRule(WITH_XP)).toBeNull();
    expect(asFlatRule(flatRule('AND', ['b']))).not.toBeNull();
  });

  it('accepts whole numbers of zero or more and nothing else', () => {
    expect([0, 1, 500].every(isValidMinXp)).toBe(true);
    expect([-1, 1.5, Number.NaN, Infinity].some(isValidMinXp)).toBe(false);
  });

  it('reads what was typed: blank is none, digits are the number, the rest is invalid', () => {
    expect(parseMinXp('')).toBeUndefined();
    expect(parseMinXp('   ')).toBeUndefined();
    expect(parseMinXp('0')).toBe(0);
    expect(parseMinXp(' 500 ')).toBe(500);
    for (const typed of ['-5', '2.5', '2,5', '1e3', 'mucho']) {
      expect(isValidMinXp(parseMinXp(typed)!)).toBe(false);
    }
  });

  it('flags a negative or fractional minimum XP like the backend would, and accepts zero', () => {
    expect(validateRule(ruleGroup('AND', [ruleLeaf('a')], -1))).toEqual([
      { code: 'invalid-min-xp', path: [] },
    ]);
    expect(validateRule(ruleGroup('AND', [], 2.5)).map(issue => issue.code)).toEqual([
      'invalid-min-xp',
    ]);
    expect(validateRule(ruleGroup('AND', [], 0))).toEqual([]);
    expect(validateRule(WITH_XP)).toEqual([]);
  });

  it('keeps the minimum XP when a unit is removed or replaced in the rule', () => {
    const rule = ruleGroup('OR', [ruleLeaf('a'), ruleLeaf('b')], 300);

    expect(withoutElement(rule, 'a')).toEqual(ruleGroup('OR', [ruleLeaf('b')], 300));
    expect(replaceElement(rule, 'a', 'x')).toEqual(
      ruleGroup('OR', [ruleLeaf('x'), ruleLeaf('b')], 300),
    );
  });
});

describe('rules with XP in words and in the node helpers (HU-58 review)', () => {
  const atLeast = (xp: number): string => `al menos ${xp} XP`;
  /** U1 y (U2 o U3, con al menos 100 XP), al menos 500 XP */
  const WITH_XP: RuleGroup = ruleGroup(
    'AND',
    [ruleLeaf('u1'), ruleGroup('OR', [ruleLeaf('u2'), ruleLeaf('u3')], 100)],
    500,
  );

  it('reads the XP of the root and of a nested group after their operands', () => {
    expect(formatRule(WITH_XP, labelOf, WORDS, atLeast)).toBe(
      'U1 y (U2 o U3, al menos 100 XP), al menos 500 XP',
    );
  });

  it('reads a group that only asks for XP, and ignores the XP when no reader is given', () => {
    expect(formatRule(ruleGroup('AND', [], 300), labelOf, WORDS, atLeast)).toBe('al menos 300 XP');
    expect(formatRule(WITH_XP, labelOf, WORDS)).toBe('U1 y (U2 o U3)');
  });

  it('wraps a nested group that asks for XP even with a single operand', () => {
    const rule = ruleGroup('AND', [ruleLeaf('u1'), ruleGroup('OR', [ruleLeaf('u2')], 50)]);

    expect(formatRule(rule, labelOf, WORDS, atLeast)).toBe('U1 y (U2, al menos 50 XP)');
  });

  it('describes a unit rule with its own words and the XP, and a node rule as before', () => {
    const translate = (key: string, params: Record<string, string | number> = {}): string =>
      Object.entries(params).reduce((text, [name, value]) => `${text}|${name}=${value}`, key);

    expect(describeRuleTree(WITH_XP, labelOf, translate, 'unit')).toContain(
      'rulesWizard.unit.requiresTree|rule=',
    );
    expect(describeRuleTree(COMBINED, labelOf, translate)).toContain(
      'rulesWizard.node.requiresTree|rule=',
    );
  });

  it('finds an XP in the root or in any nested group', () => {
    expect(hasMinXp(WITH_XP)).toBe(true);
    expect(hasMinXp(ruleGroup('AND', [ruleGroup('OR', [ruleLeaf('a')], 0)]))).toBe(true);
    expect(hasMinXp(COMBINED)).toBe(false);
    expect(hasMinXp(ruleLeaf('a'))).toBe(false);
  });

  it('keeps a node rule that asks for XP as a combined rule, flat or not', () => {
    expect(combinedRuleOf({ rule: ruleGroup('AND', [ruleLeaf('a')], 50) })).toBeDefined();
    expect(combinedRuleOf({ rule: flatRule('AND', ['a']) })).toBeUndefined();
  });
});

describe('typed rule leaves', () => {
  it('inherits the owner kind and preserves distinct typed identities in nested groups', () => {
    const rule: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'same' },
        {
          op: 'OR',
          operands: [
            { elementId: 'same', elementType: 'SECTION' },
            { elementId: 'same', elementType: 'NODE' },
          ],
        },
      ],
    };
    expect(ruleLeavesTyped(rule, 'node')).toEqual([
      { kind: 'node', id: 'same' },
      { kind: 'section', id: 'same' },
    ]);
    expect(ruleLeaves(rule)).toEqual(['same']);
  });
});

describe('typed duplicate validation', () => {
  it('distinguishes explicitly typed node and section ids while rejecting repeated pairs', () => {
    const node = { elementId: 'same', elementType: 'NODE' as const };
    const section = { elementId: 'same', elementType: 'SECTION' as const };
    expect(validateRule(ruleGroup('AND', [node, section]))).toEqual([]);
    expect(validateRule(ruleGroup('AND', [node, section, node]))).toContainEqual({
      code: 'duplicate-element',
      path: [],
      elementId: 'same',
    });
  });
});
