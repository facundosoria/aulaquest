import type { Connection, Section } from '../data-access/roadmap/roadmap.models';
import { isEditableActivity, withSubsections } from '../data-access/roadmap/roadmap.models';
import {
  prerequisitePolicy,
  type PrerequisiteRef,
  type PrerequisiteRejection,
} from './prerequisite-policy';
import { ruleLeavesTyped } from './rule-tree';

/** One saved dependency a proposed membership change would make invalid. */
export interface MoveViolation {
  readonly owner: PrerequisiteRef;
  readonly prerequisite: PrerequisiteRef;
  readonly reasons: readonly PrerequisiteRejection[];
}

/** Every saved dependency, typed: node rules (tree or legacy edges) and section rules. */
function dependenciesOf(
  sections: readonly Section[],
  connections: readonly Connection[],
): { owner: PrerequisiteRef; prerequisite: PrerequisiteRef }[] {
  const all = [
    ...new Map(withSubsections(sections).map(section => [section.id, section])).values(),
  ];
  const nodes = new Map(all.flatMap(section => section.activities.map(node => [node.id, node])));
  const found: { owner: PrerequisiteRef; prerequisite: PrerequisiteRef }[] = [];
  for (const node of nodes.values()) {
    if (!node.rule) continue;
    for (const ref of ruleLeavesTyped(node.rule, 'node')) {
      found.push({ owner: { kind: 'node', id: node.id }, prerequisite: ref });
    }
  }
  for (const connection of connections) {
    const source = nodes.get(connection.nodeOriginId);
    const target = nodes.get(connection.nodeDestinationId);
    // Same reading as the policy: a saved tree is authoritative over projected edges.
    if (!source || !target || target.rule) continue;
    if (!isEditableActivity(source) || !isEditableActivity(target)) continue;
    found.push({
      owner: { kind: 'node', id: target.id },
      prerequisite: { kind: 'node', id: source.id },
    });
  }
  for (const section of all) {
    const refs = section.rule
      ? ruleLeavesTyped(section.rule, 'section')
      : (section.prerequisiteSectionIds ?? []).map(id => ({ kind: 'section' as const, id }));
    for (const ref of refs) {
      found.push({
        owner: { kind: 'section', id: section.id },
        prerequisite: ref,
      });
    }
  }
  return found;
}

/**
 * The hierarchy as it would be after moving a node to another unit or subsection, at any depth.
 * Null when the node or the target does not exist, or the node is a system boundary.
 */
export function sectionsWithNodeMoved(
  sections: readonly Section[],
  nodeId: string,
  targetSectionId: string,
): Section[] | null {
  const all = withSubsections(sections);
  const node = all.flatMap(section => section.activities).find(activity => activity.id === nodeId);
  if (!node || !isEditableActivity(node)) return null;
  if (!all.some(section => section.id === targetSectionId)) return null;
  const visit = (list: readonly Section[]): Section[] =>
    list.map(section => {
      const kept = section.activities.filter(activity => activity.id !== nodeId);
      return {
        ...section,
        activities: section.id === targetSectionId ? [...kept, node] : kept,
        ...(section.subsections ? { subsections: visit(section.subsections) } : {}),
      };
    });
  return visit(sections);
}

/**
 * Preflight of an explicit unit change. Compares every saved dependency before and after the
 * move and returns only those the move itself would break (containment or a cycle through section
 * completion). An empty list means the move keeps every rule valid; a non-empty one means the
 * command must be rejected as a whole, without unlinking anything. Dependencies that were already
 * invalid before the move are not blamed on it.
 */
export function nodeMoveViolations(
  sections: readonly Section[],
  connections: readonly Connection[],
  nodeId: string,
  targetSectionId: string,
): MoveViolation[] | null {
  const moved = sectionsWithNodeMoved(sections, nodeId, targetSectionId);
  if (!moved) return null;
  const before = prerequisitePolicy(sections, connections);
  const after = prerequisitePolicy(moved, connections);
  return dependenciesOf(moved, connections).flatMap(({ owner, prerequisite }) => {
    const verdict = after(owner, prerequisite);
    if (verdict.allowed) return [];
    const previous = new Set(before(owner, prerequisite).reasons);
    const reasons = verdict.reasons.filter(reason => !previous.has(reason));
    return reasons.length === 0 ? [] : [{ owner, prerequisite, reasons }];
  });
}
