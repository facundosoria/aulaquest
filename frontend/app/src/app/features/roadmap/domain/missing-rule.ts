import type {
  MissingRule,
  PrerequisiteMode,
  RuleGroup,
} from '../data-access/roadmap/roadmap.models';
import { isRuleGroup, ruleGroup, ruleLeaf, type RuleWords } from './rule-tree';

/** A leaf of a rule seen from the student: `met` is null when it cannot be told (see `operandsMet`). */
export interface ExplainedLeaf {
  elementId: string;
  met: boolean | null;
}

/** A group of the rule with what the student already did. */
export interface ExplainedGroup {
  op: PrerequisiteMode;
  operands: (ExplainedLeaf | ExplainedGroup)[];
  /**
   * The operands are satisfied (the group may still lack XP). An OR does not say which alternative
   * was passed, so its leaves read null and the group carries the mark.
   */
  operandsMet: boolean;
  /** Minimum XP the group asks for, if any. */
  minXp?: number;
}

/** A piece of the rule in words: plain text, a node (met, pending or unknown) or the mark of a met group. */
export type RuleSegment =
  | { kind: 'text'; text: string }
  | { kind: 'done' }
  | { kind: 'element'; name: string; met: boolean | null };

function isExplainedGroup(node: ExplainedLeaf | ExplainedGroup): node is ExplainedGroup {
  return 'operands' in node;
}

/**
 * What is left of `rule` for a student with `xp` who passed the nodes `isPassed` says, the same way
 * the backend evaluates it (T-20.1): AND needs every operand, OR any one, and the minimum XP is one
 * more condition of the group. Null when the rule is met. Mirrors `MissingRule` of the backend, so
 * the in-memory adapter can answer like it does.
 */
export function missingRuleOf(
  rule: RuleGroup,
  isPassed: (elementId: string) => boolean,
  xp: number,
): MissingRule | null {
  const missingElements: string[] = [];
  const missingGroups: MissingRule[] = [];
  let met = 0;
  for (const operand of rule.operands) {
    if (!isRuleGroup(operand)) {
      if (isPassed(operand.elementId)) met++;
      else missingElements.push(operand.elementId);
      continue;
    }
    const gap = missingRuleOf(operand, isPassed, xp);
    if (gap === null) met++;
    else missingGroups.push(gap);
  }
  const operandsMet =
    rule.operands.length === 0 || (rule.op === 'OR' ? met > 0 : met === rule.operands.length);
  const missingXp = Math.max(0, (rule.minXp ?? 0) - xp);
  if (operandsMet && missingXp === 0) return null;
  return operandsMet
    ? { op: rule.op, missingXp, missingElements: [], missingGroups: [] }
    : { op: rule.op, missingXp, missingElements, missingGroups };
}

/** Whether the missing part still asks for nodes (or groups), not only for XP. */
export function missesElements(missing: MissingRule): boolean {
  return missing.missingElements.length > 0 || missing.missingGroups.length > 0;
}

/** XP the student still needs: the most any group asks for, since they all count the same total. */
export function totalMissingXp(missing: MissingRule): number {
  return Math.max(missing.missingXp, ...missing.missingGroups.map(totalMissingXp));
}

/**
 * The missing part as a rule of its own, so it can be written like any other (`B o C`). A group
 * that only holds another one is that one, so it does not read as `(B o C)`.
 */
export function missingToRule(missing: MissingRule): RuleGroup {
  const operands = [
    ...missing.missingElements.map(ruleLeaf),
    ...missing.missingGroups.map(missingToRule),
  ];
  const [only] = operands;
  return operands.length === 1 && isRuleGroup(only) ? only : ruleGroup(missing.op, operands);
}

/** Whether `gap` can be the unmet part of `group`: same operator, XP only if it asks for it, and only nodes it requires. */
function fitsGroup(gap: MissingRule, group: RuleGroup): boolean {
  if (gap.op !== group.op) return false;
  if (gap.missingXp > 0 && group.minXp === undefined) return false;
  const leaves = new Set(group.operands.flatMap(o => (isRuleGroup(o) ? [] : [o.elementId])));
  return gap.missingElements.every(id => leaves.has(id));
}

function explainGroup(group: RuleGroup, gap: MissingRule | undefined): ExplainedGroup | null {
  if (gap !== undefined && !fitsGroup(gap, group)) return null;
  // A group the backend does not list, or lists only for XP, has its operands satisfied.
  const operandsMet = gap === undefined || !missesElements(gap);
  const pending = new Set(gap?.missingElements);
  const gaps = [...(gap?.missingGroups ?? [])];
  const operands: ExplainedGroup['operands'] = [];
  for (const operand of group.operands) {
    if (!isRuleGroup(operand)) {
      const met = operandsMet && group.op === 'OR' ? null : !pending.has(operand.elementId);
      operands.push({ elementId: operand.elementId, met });
      continue;
    }
    // The backend lists the unmet child groups in the order they appear in the rule.
    const index = gaps.findIndex(candidate => fitsGroup(candidate, operand));
    const child = explainGroup(operand, index >= 0 ? gaps[index] : undefined);
    if (child === null) return null;
    if (index >= 0) gaps.splice(index, 1);
    operands.push(child);
  }
  if (gaps.length > 0) return null;
  return group.minXp === undefined
    ? { op: group.op, operands, operandsMet }
    : { op: group.op, operands, operandsMet, minXp: group.minXp };
}

/**
 * The rule marked with what the student already did, from the full rule and the part the backend
 * says is missing (HU-59 CA4): a leaf not listed there is met. Null when both do not match (the
 * rule changed after the progress was read), so the caller falls back to a generic text.
 */
export function explainRule(rule: RuleGroup, missing: MissingRule): ExplainedGroup | null {
  return explainGroup(rule, missing);
}

/**
 * The explained rule as text pieces, e.g. `A`, ` y (`, `B`, ` o `, `C`, `)`: the nodes stay apart
 * so the view can mark the ones already done without relying on color. `nameOf` gives the name of
 * a node; `atLeastXp` writes a group's minimum XP.
 */
export function ruleSegments(
  rule: ExplainedGroup,
  nameOf: (elementId: string) => string,
  words: RuleWords,
  atLeastXp: (minXp: number) => string,
): RuleSegment[] {
  const text = (value: string): RuleSegment => ({ kind: 'text', text: value });
  const write = (node: ExplainedLeaf | ExplainedGroup, isRoot: boolean): RuleSegment[] => {
    if (!isExplainedGroup(node)) {
      return [{ kind: 'element', name: nameOf(node.elementId), met: node.met }];
    }
    const parts = node.operands.map(operand => write(operand, false));
    const body = parts.flatMap((part, index) =>
      index === 0 ? part : [text(` ${words[node.op]} `), ...part],
    );
    if (node.minXp !== undefined) {
      body.push(text(parts.length > 0 ? `, ${atLeastXp(node.minXp)}` : atLeastXp(node.minXp)));
    }
    const wrapped = !isRoot && (parts.length > 1 || node.minXp !== undefined);
    const done: RuleSegment[] =
      !isRoot && node.op === 'OR' && node.operandsMet ? [{ kind: 'done' }] : [];
    return wrapped ? [...done, text('('), ...body, text(')')] : [...done, ...body];
  };
  return write(rule, true);
}
