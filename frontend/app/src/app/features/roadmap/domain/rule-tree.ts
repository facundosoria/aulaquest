import type { I18nParams } from '../../../core/i18n';
import type {
  PrerequisiteMode,
  RuleGroup,
  RuleLeaf,
  RuleNode,
} from '../data-access/roadmap/roadmap.models';

/**
 * Groups allowed below the root group (decision P7 of HU-59: start with a single level of
 * nesting). The backend accepts deeper trees, the editor does not offer them yet.
 */
export const MAX_RULE_NESTING = 1;

/** Levels of groups the editor handles: the root plus the nested ones (see {@link ruleDepth}). */
export const MAX_RULE_DEPTH = 1 + MAX_RULE_NESTING;

/** What is wrong with a rule tree; `path` points to the group (indexes of `operands` from the root). */
export interface RuleIssue {
  /**
   * `empty-group`: a group below the root has no operands; `duplicate-element`: one group names
   * the same element twice; `too-deep`: the group is nested beyond {@link MAX_RULE_NESTING};
   * `invalid-min-xp`: the group's minimum XP is not a whole number of zero or more.
   */
  code: 'empty-group' | 'duplicate-element' | 'too-deep' | 'invalid-min-xp';
  /** Indexes into `operands` from the root down to the group; empty for the root itself. */
  path: number[];
  /** The repeated node, only for `duplicate-element`. */
  elementId?: string;
}

/** Whether the operand is a group (it has `operands`) rather than a leaf; narrows the type. */
export function isRuleGroup(node: RuleNode): node is RuleGroup {
  return 'operands' in node;
}

/** A leaf that requires the node or unit with this id. */
export function ruleLeaf(elementId: string): RuleLeaf {
  return { elementId };
}

/**
 * A group as the backend reads it. `minXp` is only set when given, so a group without a minimum
 * has no `minXp` key at all (an explicit `0` is kept: it is a minimum, not its absence).
 */
export function ruleGroup(op: PrerequisiteMode, operands: RuleNode[], minXp?: number): RuleGroup {
  return minXp === undefined ? { op, operands } : { op, operands, minXp };
}

/** A flat rule (mode + prerequisites) as a one-level group, the way the backend reads it. */
export function flatRule(mode: PrerequisiteMode, prerequisiteIds: readonly string[]): RuleGroup {
  return ruleGroup(mode, prerequisiteIds.map(ruleLeaf));
}

/** Whether the rule has a group inside its root, i.e. it cannot be written as mode + ids. */
export function isNestedRule(rule: RuleGroup): boolean {
  return rule.operands.some(isRuleGroup);
}

/** Whether the rule needs a tree to preserve groups, XP or typed leaf identities. */
export function needsRuleTree(rule: RuleGroup): boolean {
  return (
    isNestedRule(rule) ||
    rule.minXp !== undefined ||
    rule.operands.some(operand => !isRuleGroup(operand) && operand.elementType !== undefined)
  );
}

/** Whether `minXp` can be asked of a student: a whole number, zero or more. */
export function isValidMinXp(minXp: number): boolean {
  return Number.isInteger(minXp) && minXp >= 0;
}

/**
 * The minimum XP as typed: blank means none (undefined), digits are the number and anything else
 * (negative, decimal, text) is NaN, which {@link isValidMinXp} rejects.
 */
export function parseMinXp(text: string): number | undefined {
  const typed = text.trim();
  if (typed === '') return undefined;
  return /^\d+$/.test(typed) ? Number(typed) : Number.NaN;
}

/**
 * The rule of a node when it says more than its edges: it has groups or asks for XP. Undefined for
 * no rule or a flat one without XP (read from the edges), so a rule with XP is never rewritten flat.
 */
export function combinedRuleOf(node: { rule?: RuleGroup }): RuleGroup | undefined {
  return node.rule && needsRuleTree(node.rule) ? node.rule : undefined;
}

/** Whether any group of the rule, the root or a nested one, asks for a minimum XP. */
export function hasMinXp(rule: RuleNode): boolean {
  return isRuleGroup(rule) && (rule.minXp !== undefined || rule.operands.some(hasMinXp));
}

/** The rule as mode + prerequisites, or null when it has groups or a minimum XP a flat list would lose. */
export function asFlatRule(
  rule: RuleGroup,
): { mode: PrerequisiteMode; prerequisiteIds: string[] } | null {
  if (needsRuleTree(rule)) return null;
  return { mode: rule.op, prerequisiteIds: ruleLeaves(rule) };
}

/**
 * Every element (node, or unit for a unit rule) the rule requires, once each, in the order they
 * appear depth first. Empty for a group without leaves.
 */
export function ruleLeaves(rule: RuleNode): string[] {
  const found = new Set<string>();
  const visit = (node: RuleNode): void => {
    if (isRuleGroup(node)) node.operands.forEach(visit);
    else found.add(node.elementId);
  };
  visit(rule);
  return [...found];
}

/** Typed leaf identities; untyped wire leaves inherit their owner's kind. */
export function ruleLeavesTyped(
  rule: RuleNode,
  defaultKind: 'node' | 'section',
): { kind: 'node' | 'section'; id: string }[] {
  const found = new Map<string, { kind: 'node' | 'section'; id: string }>();
  const visit = (node: RuleNode): void => {
    if (isRuleGroup(node)) {
      node.operands.forEach(visit);
      return;
    }
    const kind = node.elementType
      ? node.elementType === 'NODE'
        ? 'node'
        : 'section'
      : defaultKind;
    const ref = { kind, id: node.elementId } as const;
    found.set(`${kind}:${node.elementId}`, ref);
  };
  visit(rule);
  return [...found.values()];
}

/** Levels of groups: 0 for a leaf, 1 for a flat rule, 2 with a group inside the root. */
export function ruleDepth(rule: RuleNode): number {
  if (!isRuleGroup(rule)) return 0;
  return 1 + Math.max(0, ...rule.operands.map(ruleDepth));
}

/**
 * Problems the backend would reject (400): an empty group inside the root, the same node twice in
 * one group, more nesting than the editor allows or a minimum XP that is not a whole number of
 * zero or more. An empty root is fine: it clears the rules. Duplicates are checked per group, so
 * the same node in two different groups is not an issue. Returns an empty list for a valid rule.
 */
export function validateRule(rule: RuleGroup): RuleIssue[] {
  const issues: RuleIssue[] = [];
  const visit = (group: RuleGroup, path: number[]): void => {
    // `path.length` is how many groups sit above this one: 0 for the root.
    if (path.length > MAX_RULE_NESTING) issues.push({ code: 'too-deep', path });
    if (group.minXp !== undefined && !isValidMinXp(group.minXp)) {
      issues.push({ code: 'invalid-min-xp', path });
    }
    if (path.length > 0 && group.operands.length === 0) issues.push({ code: 'empty-group', path });
    const seen = new Map<string, Set<string>>();
    group.operands.forEach((operand, index) => {
      if (isRuleGroup(operand)) {
        visit(operand, [...path, index]);
        return;
      }
      const kinds = seen.get(operand.elementId) ?? new Set<string>();
      const kind = operand.elementType ?? '';
      // Without an owner kind an untyped leaf can match either explicit kind.
      if (kinds.has(kind) || kinds.has('') || (!kind && kinds.size > 0)) {
        issues.push({ code: 'duplicate-element', path, elementId: operand.elementId });
      }
      kinds.add(kind);
      seen.set(operand.elementId, kinds);
    });
  };
  visit(rule, []);
  return issues;
}

/**
 * The rule once a node is gone: its leaf goes away and so does any group left empty. The root is
 * kept even when it ends up empty (that clears the rules), and every group keeps its `minXp`.
 * Nested groups that were already empty are dropped too, even when the rule never named the id.
 */
export function withoutElement(rule: RuleGroup, elementId: string): RuleGroup {
  const operands: RuleNode[] = [];
  for (const operand of rule.operands) {
    if (!isRuleGroup(operand)) {
      if (operand.elementId !== elementId) operands.push(operand);
      continue;
    }
    const pruned = withoutElement(operand, elementId);
    if (pruned.operands.length > 0) operands.push(pruned);
  }
  return ruleGroup(rule.op, operands, rule.minXp);
}

/**
 * The rule with every `fromId` leaf pointing to `toId` instead (a node slotted in between). A group
 * that already names `toId` ends up with it twice, which {@link validateRule} reports.
 */
export function replaceElement(rule: RuleGroup, fromId: string, toId: string): RuleGroup {
  return ruleGroup(
    rule.op,
    rule.operands.map(operand =>
      isRuleGroup(operand)
        ? replaceElement(operand, fromId, toId)
        : ruleLeaf(operand.elementId === fromId ? toId : operand.elementId),
    ),
    rule.minXp,
  );
}

/** Words that join the operands of a group: «y» / «o» (translated by the caller). */
export type RuleWords = Record<PrerequisiteMode, string>;

/**
 * The rule in words, e.g. `A y (B o C)`: operands joined by the word of their group, a group
 * inside another one in parentheses. `labelOf` gives the name of a node. A group that asks for XP
 * adds it after its operands (`B o C, al menos 100 XP`) through `xpOf`: the minimum is one more
 * condition of the group, besides the operands. A nested group with a single operand and no
 * minimum needs no parentheses; a group without operands reads as its minimum alone, or as ''.
 */
export function formatRule(
  rule: RuleNode,
  labelOf: (elementId: string) => string,
  words: RuleWords,
  xpOf?: (minXp: number) => string,
): string {
  const render = (node: RuleNode, isRoot: boolean): string => {
    if (!isRuleGroup(node)) return labelOf(node.elementId);
    const parts = node.operands.map(operand => render(operand, false));
    const text = parts.join(` ${words[node.op]} `);
    if (xpOf === undefined || node.minXp === undefined) {
      return isRoot || parts.length < 2 ? text : `(${text})`;
    }
    const withXp = parts.length > 0 ? `${text}, ${xpOf(node.minXp)}` : xpOf(node.minXp);
    return isRoot || parts.length === 0 ? withXp : `(${withXp})`;
  };
  return render(rule, true);
}

/**
 * A rule with groups or XP in words, as the editor and the rows show it: `Requiere: A y (B o C)`
 * for a node, `Se abre al completar: A y (B o C), al menos 500 XP` for a unit. `translate` is the
 * caller's `I18nPort.t`; `nameOf` gives the name of a node or unit.
 */
export function describeRuleTree(
  rule: RuleGroup,
  nameOf: (id: string) => string,
  translate: (key: string, params?: I18nParams) => string,
  kind: 'node' | 'unit' = 'node',
): string {
  const text = formatRule(
    rule,
    nameOf,
    { AND: translate('rulesWizard.group.and'), OR: translate('rulesWizard.group.or') },
    minXp => translate('rulesWizard.group.atLeastXp', { xp: minXp }),
  );
  return translate(`rulesWizard.${kind}.requiresTree`, { rule: text });
}
