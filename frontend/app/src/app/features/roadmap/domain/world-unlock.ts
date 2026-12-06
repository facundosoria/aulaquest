import type {
  Connection,
  PrerequisiteMode,
  NodeProgress,
  RuleGroup,
} from '../data-access/roadmap/roadmap.models';
import { missingRuleOf } from './missing-rule';
import { flatRule } from './rule-tree';
import { blocksOnlyTheAttempt, prerequisitesOf } from './unlock-rules';

/**
 * What the student's progress tells the 3D world about the fog. The world used to reveal a stretch
 * only when the tower before it in the array was complete, which ignored every unlock rule the
 * teacher configured (HU-13). This helper derives the open stretches from the real prerequisite
 * graph (`Roadmap.connections`) and the student's completed nodes instead.
 */
export interface WorldUnlockInput {
  /** Tower/stretch ids in the order the world draws them (the four clocks of the island). */
  readonly towerIds: readonly string[];
  /** Prerequisite edges between nodes (`Roadmap.connections`). */
  readonly connections: readonly Connection[];
  /** Nodes the student already completed (backend progress merged with the local visits). */
  readonly completed: ReadonlySet<string>;
  /** Unlock mode the teacher set for a node; absent means 'AND' (`prerequisiteModeOf`). */
  readonly modeOf: (nodeId: string) => PrerequisiteMode;
  /** Full rule when the teacher configured groups or minimum XP. */
  readonly ruleOf?: (nodeId: string) => RuleGroup | undefined;
  readonly xpTotal?: number;
}

/** The stretches the fog reveals and where it stops. */
export interface WorldUnlock {
  /** Tower ids whose prerequisites are met. Chests are evaluated independently. */
  readonly open: ReadonlySet<string>;
  /** First tower in draw order still under the fog; the wall anchors at its stretch. Null = none. */
  readonly frontier: string | null;
}

/**
 * Open stretches of a 3D world from the prerequisite graph and the student's progress.
 *
 * Each tower follows its own rule, including chests drawn in the same stretch. Chests have their
 * own fog, so they remain reachable without revealing the tower they unlock. No prerequisites
 * means open: neither draw order nor mandatory nodes add an implicit gate.
 */
export function worldUnlockOf(input: WorldUnlockInput): WorldUnlock {
  const { towerIds } = input;
  const open = new Set(towerIds.filter(id => prerequisiteRuleMetOf(id, input)));
  return { open, frontier: towerIds.find(id => !open.has(id)) ?? null };
}

/**
 * Whether the node's own prerequisites are met (no fallback): all of them with 'AND' (the
 * backend's default), any one with 'OR'. A node without rules is open. Used for each node the
 * world fogs on its own (a chest with its own prerequisite), where the linear reveal of a tower
 * would hide the wrong node.
 */
export function prerequisiteRuleMetOf(
  nodeId: string,
  input: Pick<WorldUnlockInput, 'connections' | 'completed' | 'modeOf' | 'ruleOf' | 'xpTotal'>,
): boolean {
  const rule =
    input.ruleOf?.(nodeId) ??
    flatRule(input.modeOf(nodeId), prerequisitesOf(input.connections, nodeId));
  return missingRuleOf(rule, id => input.completed.has(id), input.xpTotal ?? 0) === null;
}

/**
 * The fog once the backend reported the unit's nodes. A lock that only prevents an attempt does
 * not hide a tower whose prerequisites are met: the student can still inspect it and read nearby
 * content. A prior counted attempt also keeps an enabled tower open after a rule change. Other
 * backend locks remain authoritative. A tower with no progress row reads as locked.
 */
export function worldUnlockWithProgress(
  towerIds: readonly string[],
  rows: ReadonlyMap<string, NodeProgress>,
  derived: WorldUnlock,
  previouslyAttempted: ReadonlySet<string> = new Set(),
): WorldUnlock {
  const open = new Set(
    towerIds.filter(id => {
      const row = rows.get(id);
      const status = row?.status ?? 'locked';
      // A node the student already completed or attempted (failed) stays open: they are inside.
      if (status === 'completed' || status === 'failed') return true;
      // An enabled tower follows its saved rule, unless a counted attempt confirms the student
      // was already inside before that rule changed.
      if (status === 'enabled') return derived.open.has(id) || previouslyAttempted.has(id);
      return blocksOnlyTheAttempt(row?.blockReason) && derived.open.has(id);
    }),
  );
  return { open, frontier: towerIds.find(id => !open.has(id)) ?? null };
}
