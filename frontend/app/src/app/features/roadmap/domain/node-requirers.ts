import {
  activitiesOf,
  prerequisiteModeOf,
  withSubsections,
  type Activity,
  type Connection,
  type RuleGroup,
  type Section,
} from '../data-access/roadmap/roadmap.models';
import { combinedRuleOf, ruleLeaves, ruleLeavesTyped, withoutElement } from './rule-tree';
import { connectionsWithoutBoundary, prerequisitesOf } from './unlock-rules';

/**
 * The rule of `activity` once `removedId` is no longer one of its requirements, as a tree body (the
 * backend takes it for a flat rule too). Null when the node did not require it, so there is nothing
 * to rewrite.
 *
 * A rule with groups or XP keeps them: only the leaf goes, and a group left without leaves goes
 * with it. A flat rule keeps its mode.
 *
 * @param activity the node whose rule is read
 * @param connections the connections of the roadmap without the boundary wiring: the simple
 *   prerequisites of a node live there
 * @param removedId the node that stops being required
 */
export function ruleWithoutRequirement(
  activity: Activity,
  connections: readonly Connection[],
  removedId: string,
): RuleGroup | null {
  const tree = combinedRuleOf(activity);
  if (tree) {
    return ruleLeaves(tree).includes(removedId) ? withoutElement(tree, removedId) : null;
  }
  const flat = prerequisitesOf(connections, activity.id);
  if (!flat.includes(removedId)) return null;
  return {
    op: prerequisiteModeOf(activity),
    operands: flat.filter(id => id !== removedId).map(elementId => ({ elementId })),
  };
}

/**
 * The nodes that require `nodeId`, in course order: the ones that list it among their simple
 * prerequisites and the ones that use it inside a group of their rule.
 *
 * @param sections the units of the roadmap, zones included
 * @param connections the connections of the roadmap
 * @param nodeId the node that may be required
 */
export function requirersOf(
  sections: readonly Section[],
  connections: readonly Connection[],
  nodeId: string,
): Activity[] {
  const own = connectionsWithoutBoundary(sections, connections);
  return activitiesOf(sections).filter(
    activity => activity.id !== nodeId && ruleWithoutRequirement(activity, own, nodeId) !== null,
  );
}

/** Something whose rule needs a node: another node or a unit. */
export interface NodeDependent {
  readonly owner: 'node' | 'section';
  readonly id: string;
  readonly name: string;
}

/**
 * Everything that needs `nodeId` to open: the nodes that require it (simple prerequisites or
 * inside a group of their rule), then the units whose rule names it as a node leaf. This is the
 * order the removal dialog lists them in.
 *
 * @param sections the units of the roadmap, zones included
 * @param connections the connections of the roadmap
 * @param nodeId the node that may be a prerequisite
 */
export function dependentsOf(
  sections: readonly Section[],
  connections: readonly Connection[],
  nodeId: string,
): NodeDependent[] {
  const nodes = requirersOf(sections, connections, nodeId).map(activity => ({
    owner: 'node' as const,
    id: activity.id,
    name: activity.name,
  }));
  const units = withSubsections(sections)
    .filter(
      section =>
        section.rule !== undefined &&
        ruleLeavesTyped(section.rule, 'section').some(
          ref => ref.kind === 'node' && ref.id === nodeId,
        ),
    )
    .map(section => ({ owner: 'section' as const, id: section.id, name: section.name }));
  return [...nodes, ...units];
}
