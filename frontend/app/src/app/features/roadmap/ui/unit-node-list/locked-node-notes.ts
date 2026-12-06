import type { I18nPort } from '../../../../core/i18n';
import type { MissingRule } from '../../data-access/roadmap/roadmap.models';
import type { UnitNodeEntry } from '../../data-access/roadmap/unit-content';
import { explainRule, type ExplainedGroup } from '../../domain/missing-rule';

/** The rule of a locked node marked with what is done, next to what the backend says is left. */
export interface LockedNodeRule {
  explained: ExplainedGroup;
  missing: MissingRule;
}

/** Whether the student already did the node: a challenge passed, or a content read. */
export function isDone(node: UnitNodeEntry): boolean {
  if (node.type === 'theory') return node.readByMe === true || node.status === 'completed';
  return node.status === 'completed';
}

/** Every node a rule still waits for, in its elements and in its nested groups. */
function missingIdsOf(missing: MissingRule): string[] {
  return [...missing.missingElements, ...missing.missingGroups.flatMap(missingIdsOf)];
}

/**
 * The names a rule may show. A locked or fogged node never reveals its title (HU-05 CA2), not even
 * through the rule of another node when the payload is inconsistent.
 */
export function visibleNodeNamesOf(
  nodes: readonly UnitNodeEntry[],
  names: ReadonlyMap<string, string>,
  fogged: { has(id: string): boolean },
): Map<string, string> {
  const restricted = new Set(
    nodes.filter(node => node.status === 'locked' || fogged.has(node.id)).map(node => node.id),
  );
  return new Map([
    ...[...names].filter(([id]) => !restricted.has(id)),
    ...nodes.flatMap(node =>
      !restricted.has(node.id) && node.title ? [[node.id, node.title] as const] : [],
    ),
  ]);
}

/**
 * Nodes a locked one still waits for: what the backend says is left, or, on an older backend that
 * says nothing, the prerequisites of its rule that are not done yet in this unit.
 */
export function pendingIdsOf(
  node: UnitNodeEntry,
  byId: ReadonlyMap<string, UnitNodeEntry>,
  prerequisiteIds: ReadonlyMap<string, readonly string[]>,
): string[] {
  if (node.blockReason !== 'prerequisite_pending') return [];
  if (node.missing) return missingIdsOf(node.missing);
  return (prerequisiteIds.get(node.id) ?? []).filter(id => {
    const entry = byId.get(id);
    return !!entry && !isDone(entry);
  });
}

/** The rule of a node waiting for its prerequisites marked with what is done, if it can be told. */
export function lockedRuleOf(node: UnitNodeEntry): LockedNodeRule | undefined {
  if (node.blockReason !== 'prerequisite_pending' || !node.rule || !node.missing) return undefined;
  const explained = explainRule(node.rule, node.missing);
  return explained ? { explained, missing: node.missing } : undefined;
}

/**
 * What a node locked by prerequisites waits for, in words: the nodes it can name, how many it
 * cannot (they are not shown to the student, so they stay unnamed, HU-05 CA2) and the XP it lacks.
 */
export function lockNotesOf(
  i18n: I18nPort,
  node: UnitNodeEntry,
  named: readonly string[],
  unnamed: number,
): string[] {
  if (node.blockReason !== 'prerequisite_pending') return [];
  const notes: string[] = [];
  if (named.length > 0) {
    notes.push(i18n.t('unitNodeList.completeFirst', { names: named.join(', ') }));
  }
  if (unnamed > 0) {
    const key =
      named.length > 0
        ? unnamed === 1
          ? 'unitNodeList.hiddenAlsoOne'
          : 'unitNodeList.hiddenAlsoMany'
        : unnamed === 1
          ? 'unitNodeList.hiddenOne'
          : 'unitNodeList.hiddenMany';
    notes.push(i18n.t(key, { count: unnamed }));
  }
  const xp = node.missing?.missingXp ?? 0;
  if (xp > 0) notes.push(i18n.t('unitNodeList.missingXp', { xp }));
  return notes;
}
