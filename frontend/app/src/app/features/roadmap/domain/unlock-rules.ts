import type {
  Activity,
  Connection,
  NodeBlockReason,
  PrerequisiteMode,
  Progress,
  Roadmap,
  RuleNode,
  Section,
} from '../data-access/roadmap/roadmap.models';
import {
  freeLivesOf,
  isEditableActivity,
  prerequisiteModeOf,
  sectionPath,
  unitWithZoneNodes,
  withSubsections,
} from '../data-access/roadmap/roadmap.models';
import { flatRule, isRuleGroup, ruleLeavesTyped } from './rule-tree';
import { missingRuleOf } from './missing-rule';
import { prerequisitePolicy, type PrerequisiteRejection } from './prerequisite-policy';

/**
 * Nodes above `nodeId` in its own unit, for display and insertion defaults only.
 * Position does not determine prerequisite eligibility. Boundary nodes are skipped; empty for the
 * first editable node of its unit or an id no unit has.
 */
export function nodesBefore(sections: Section[], nodeId: string): Activity[] {
  for (const section of withSubsections(sections)) {
    const editable = section.activities.filter(isEditableActivity);
    const index = editable.findIndex(activity => activity.id === nodeId);
    if (index >= 0) return editable.slice(0, index);
  }
  return [];
}

/** Names of everything a rule can require: nodes, units and zones, by id. */
export function ruleElementNames(sections: readonly Section[]): Map<string, string> {
  const names = new Map<string, string>();
  for (const section of withSubsections(sections)) {
    names.set(section.id, section.name);
    section.activities.forEach(activity => names.set(activity.id, activity.name));
  }
  return names;
}

/** Unit that owns the node, or undefined when no unit has it. */
function unitOfNode(sections: Section[], nodeId: string): Section | undefined {
  return withSubsections(sections).find(section =>
    section.activities.some(activity => activity.id === nodeId),
  );
}

/** Something a rule can require: a node or a unit, with what to show under its name. */
export interface RuleCandidate {
  /** Id of the node or unit, as a rule leaf names it. */
  readonly id: string;
  /** Node name, the unit's path joined with `›`, or the raw id of a saved reference now gone. */
  readonly name: string;
  /** Name of the node's unit; unset for unit candidates and for unknown saved references. */
  readonly detail?: string;
  /** A new requirement is invalid; a saved one remains enabled for removal. */
  readonly blocked: boolean;
  /**
   * Primary reason the policy refuses it, set even when a saved one stays enabled; `missing` for a
   * saved id the roadmap no longer has, unset when it is allowed.
   */
  readonly reason?: PrerequisiteRejection;
  /** Legacy field retained for callers; display order no longer invalidates a prerequisite. */
  readonly misplaced?: boolean;
  /**
   * Unit the candidate lives in, so a list can fold the candidates by unit: a node rule keeps the
   * prerequisites saved before, which may sit in another unit. Absent in a unit rule, where every
   * candidate is a unit of its own.
   */
  readonly unitId?: string;
  readonly unitName?: string;
}

/**
 * All nodes in the roadmap except the owner. Invalid saved references remain removable.
 * Display order and coordinates never determine eligibility. Boundary and optional nodes are
 * listed too, blocked with their reason unless already saved. Saved ids no unit has are appended
 * at the end, named by their id. Empty when no unit has the owner.
 *
 * @param connections Roadmap edges: the saved prerequisites of a node without a rule tree, and
 *   input to the policy's cycle check.
 */
export function nodeRuleCandidates(
  sections: Section[],
  connections: Connection[],
  nodeId: string,
): RuleCandidate[] {
  const owner = unitOfNode(sections, nodeId)?.activities.find(node => node.id === nodeId);
  if (!owner) return [];
  // A saved tree is authoritative; the incoming edges only stand in for a node saved without one.
  const saved = new Set(
    owner.rule
      ? ruleLeavesTyped(owner.rule, 'node')
          .filter(ref => ref.kind === 'node')
          .map(ref => ref.id)
      : prerequisitesOf(connections, nodeId),
  );
  const validate = prerequisitePolicy(sections, connections);
  const all = [
    ...new Map(withSubsections(sections).map(section => [section.id, section])).values(),
  ];
  const candidates = all.flatMap(section =>
    section.activities
      .filter(node => node.id !== nodeId)
      .map(node => {
        const verdict = validate({ kind: 'node', id: nodeId }, { kind: 'node', id: node.id });
        return {
          id: node.id,
          name: node.name,
          detail: section.name,
          blocked: !verdict.allowed && !saved.has(node.id),
          reason: verdict.reasons[0],
          misplaced: false,
          unitId: section.id,
          unitName: section.name,
        };
      }),
  );
  const known = new Set(candidates.map(candidate => candidate.id));
  // A saved reference to a node that is gone stays listed, enabled, so the teacher can remove it.
  return [
    ...candidates,
    ...[...saved]
      .filter(id => id !== nodeId && !known.has(id))
      .map(id => ({
        id,
        name: id,
        blocked: false,
        reason: 'missing' as const,
        misplaced: false,
      })),
  ];
}

/**
 * Connections without the ones touching a boundary node. The system wires START and END to the
 * unit, so they are never a prerequisite the teacher can pick or the student has to satisfy.
 */
export function connectionsWithoutBoundary(
  sections: readonly Section[],
  connections: readonly Connection[],
): Connection[] {
  const boundary = new Set(
    withSubsections(sections).flatMap(section =>
      section.activities.filter(activity => !isEditableActivity(activity)).map(node => node.id),
    ),
  );
  return connections.filter(
    connection =>
      !boundary.has(connection.nodeOriginId) && !boundary.has(connection.nodeDestinationId),
  );
}

/** Uses the roadmap connections without the boundary wiring, so a system edge never blocks a node. */
function nodeConnectionsOf(roadmap: Pick<Roadmap, 'sections' | 'connections'>): Connection[] {
  return connectionsWithoutBoundary(roadmap.sections, roadmap.connections);
}

/**
 * Units and zones at any position. Containment and dependency cycles remain invalid;
 * existing invalid references remain visible and removable. Each one is named by its path
 * («Unidad › Zona»); saved ids the roadmap no longer has are appended, named by their id. Empty
 * when the section is not in the roadmap.
 */
export function unitRuleCandidates(sections: Section[], sectionId: string): RuleCandidate[] {
  const all = [
    ...new Map(withSubsections(sections).map(section => [section.id, section])).values(),
  ];
  const own = all.find(section => section.id === sectionId);
  if (!own) return [];
  const saved = new Set(
    own.rule
      ? ruleLeavesTyped(own.rule, 'section')
          .filter(ref => ref.kind === 'section')
          .map(ref => ref.id)
      : (own.prerequisiteSectionIds ?? []),
  );
  // No connections: the cycle check here follows saved rules and containment, not legacy edges.
  const validate = prerequisitePolicy(sections, []);
  const candidates = all
    .filter(section => section.id !== sectionId)
    .map(section => {
      const verdict = validate(
        { kind: 'section', id: sectionId },
        { kind: 'section', id: section.id },
      );
      return {
        id: section.id,
        name: sectionPath(sections, section.id)
          .map(step => step.name)
          .join(' › '),
        blocked: !verdict.allowed && !saved.has(section.id),
        reason: verdict.reasons[0],
        misplaced: false,
      };
    });
  const known = new Set(candidates.map(candidate => candidate.id));
  // The legacy unit wizard is read-only for typed node rules, but still needs names for its summary.
  const nodeNames = new Map(
    all.flatMap(section => section.activities.map(node => [node.id, node.name] as const)),
  );
  const savedNodes = own.rule
    ? ruleLeavesTyped(own.rule, 'section').filter(ref => ref.kind === 'node')
    : [];
  return [
    ...candidates,
    ...savedNodes
      .filter(ref => !known.has(ref.id))
      .map(ref => ({
        id: ref.id,
        name: nodeNames.get(ref.id) ?? ref.id,
        blocked: true,
        misplaced: false,
      })),
    ...[...saved]
      .filter(id => id !== sectionId && !known.has(id))
      .map(id => ({
        id,
        name: id,
        blocked: false,
        reason: 'missing' as const,
        misplaced: false,
      })),
  ];
}

/**
 * Node right above `nodeId` in its unit: the one it requires by default. Undefined for the first
 * and for an id the unit does not have. Boundary nodes are not skipped.
 */
export function previousInUnit(section: Section, nodeId: string): Activity | undefined {
  const index = section.activities.findIndex(activity => activity.id === nodeId);
  return index > 0 ? section.activities[index - 1] : undefined;
}

/** Current prerequisites of a node: the origins of the edges that point to it. */
export function prerequisitesOf(connections: readonly Connection[], nodeId: string): string[] {
  return connections.filter(c => c.nodeDestinationId === nodeId).map(c => c.nodeOriginId);
}

/**
 * Nodes that cannot be prerequisites of `nodeId` because the edge would close a cycle: the node
 * itself and every node it already leads to. Same rule the backend enforces with 409
 * `node.prerequisite-cycle` (HU-13, CA2) — here it is only preventive feedback in the form.
 */
export function nodesThatWouldCloseCycle(connections: Connection[], nodeId: string): Set<string> {
  const reached = new Set<string>([nodeId]);
  const stack = [nodeId];
  while (stack.length > 0) {
    const current = stack.pop()!;
    for (const c of connections) {
      if (c.nodeOriginId === current && !reached.has(c.nodeDestinationId)) {
        reached.add(c.nodeDestinationId);
        stack.push(c.nodeDestinationId);
      }
    }
  }
  return reached;
}

/**
 * Warnings of the HU-13 rule "first unit without prerequisites" (the student's way in). The
 * backend does not enforce it, so the form only warns and never blocks:
 * - `first-node`: the very first node of the roadmap gets any prerequisite;
 * - `first-unit-depends-on-other-unit`: a node of the first unit requires a node of another unit.
 */
export type FirstUnitWarning = 'first-node' | 'first-unit-depends-on-other-unit';

/**
 * The {@link FirstUnitWarning}s that apply when `nodeId` gets `prerequisiteIds`, at most one.
 * None for an empty list, a roadmap without units or a node outside the first unit; `first-node`
 * wins over the other one. Only the nodes listed directly in `sections[0]` count as the first
 * unit: a node of one of its zones is outside it here.
 */
export function firstUnitWarnings(
  sections: Section[],
  nodeId: string,
  prerequisiteIds: string[],
): FirstUnitWarning[] {
  const firstUnit = sections[0];
  if (!firstUnit || prerequisiteIds.length === 0) return [];
  const editable = firstUnit.activities.filter(isEditableActivity);
  const firstUnitIds = new Set(editable.map(a => a.id));
  if (!firstUnitIds.has(nodeId)) return [];
  if (editable[0]?.id === nodeId) return ['first-node'];
  return prerequisiteIds.some(id => !firstUnitIds.has(id))
    ? ['first-unit-depends-on-other-unit']
    : [];
}

/** Nodes the student already completed, the only way a prerequisite is satisfied. */
function completedNodeIds(progress: Progress): Set<string> {
  return new Set(
    progress.nodes.filter(node => node.status === 'completed').map(node => node.nodeId),
  );
}

/**
 * The first gate that keeps the student from entering a node, or null when it can be entered.
 * Mirrors the order of the backend's gate: archived course, node switched off by the teacher, the
 * lives the node's policy asks for, or a prerequisite still pending.
 *
 * An exam always starts: it is not limited by the student's lives. A recovery challenge is the
 * other way round — it only opens when there is no free life left.
 *
 * @param completed Completed node ids of `progress`, built once by a caller that checks many nodes.
 */
function nodeGateReason(
  roadmap: Roadmap,
  activity: Activity,
  progress: Progress,
  completed: ReadonlySet<string>,
): NodeBlockReason | null {
  const isChallenge =
    activity.type === 'theoretical-challenge' || activity.type === 'practical-challenge';
  const policy = activity.livesPolicy ?? 'STANDARD';
  if (roadmap.archived) return 'course_archived';
  if (activity.available === false) return 'node_unavailable';
  // A recovery node without a challenge has nothing to open: it is not offered until it has one.
  if (policy === 'RECOVERY' && !activity.challengeId) return 'node_unavailable';
  // The node is on but its challenge is still a draft: it opens once the challenge is published.
  if (activity.challengePublished === false) return 'challenge_not_published';
  // Starting an attempt is decided with the lives the student can put in play: one held by an open
  // attempt is still theirs, but it is already in play.
  const freeLives = freeLivesOf(progress);
  if (isChallenge && policy === 'RECOVERY' && freeLives > 0) {
    return 'lives_available';
  }
  if (isChallenge && policy !== 'RECOVERY' && policy !== 'LLM' && freeLives <= 0) {
    return 'no_lives';
  }
  // Without a saved tree, the edges (minus the boundary wiring) under the node's mode are its rule.
  const rule =
    activity.rule ??
    flatRule(
      prerequisiteModeOf(activity),
      prerequisitesOf(nodeConnectionsOf(roadmap), activity.id),
    );
  // A leaf may name a whole unit, which is met once the unit is complete.
  const met = (id: string): boolean => {
    const unit = unitsAndZones(roadmap.sections).find(section => section.id === id);
    return completed.has(id) || (!!unit && unitComplete(unit, completed));
  };
  if (missingRuleOf(rule, met, progress.xpTotal) !== null) {
    return 'prerequisite_pending';
  }
  return null;
}

/**
 * The first gate that keeps the student from entering a node right now, or null when it can be
 * entered. Unlike {@link blockReasonOf} it does not invent a prerequisite reason, so a completed
 * node that only fails the lives rule is reported as `no_lives` / `lives_available`.
 */
export function entryBlockReasonOf(
  roadmap: Roadmap,
  activity: Activity,
  progress: Progress,
): NodeBlockReason | null {
  return nodeGateReason(roadmap, activity, progress, completedNodeIds(progress));
}

/**
 * Why a locked node cannot be entered, for the in-memory adapter (HU-14). A locked node that none
 * of the gates explains (the seed locks later units by order) falls back to a pending prerequisite.
 */
export function blockReasonOf(
  roadmap: Roadmap,
  activity: Activity,
  progress: Progress,
): NodeBlockReason {
  return (
    nodeGateReason(roadmap, activity, progress, completedNodeIds(progress)) ??
    'prerequisite_pending'
  );
}

/**
 * What the student still needs before entering a unit: the units to complete (all or any) and the
 * XP missing to reach the unit's minimum (HU-58, T-58.4); 0 when it has no minimum or it is reached.
 */
export interface UnitLock {
  /** How the required units combine: 'AND' every one of them, 'OR' any one. */
  readonly mode: PrerequisiteMode;
  /**
   * Names of the required units still to complete; empty when only XP is missing or there is no
   * unit to name (the backend-only lock of {@link unitLockOf}, or required ids that are all gone).
   */
  readonly pendingNames: string[];
  /** XP still missing for the unit's minimum; 0 when it has none or it is reached. */
  readonly missingXp: number;
}

/**
 * XP the student still lacks for the unit's minimum (`min_xp` of its rule). The backend compares the
 * minimum with the same XP the progress reports (`xp_total`, by the roadmap's XP scope), so this is
 * the gap it locks the unit for.
 */
function missingXpOf(section: Section, progress: Progress): number {
  const minXp = section.rule?.minXp;
  return minXp === undefined ? 0 : Math.max(0, minXp - progress.xpTotal);
}

/**
 * A unit is complete once every mandatory node is passed, the ones of its zones included (HU-58:
 * a unit holds its zones). A zone is complete with its own nodes. A unit without mandatory
 * editable nodes is complete from the start.
 */
export function unitComplete(unit: Section, completed: ReadonlySet<string>): boolean {
  return unitWithZoneNodes(unit)
    .activities.filter(activity => isEditableActivity(activity) && activity.isMandatory)
    .every(activity => completed.has(activity.id));
}

/** Units and zones of the roadmap once each (HU-58), whether `sections` already lists the zones or not. */
function unitsAndZones(sections: readonly Section[]): Section[] {
  const seen = new Set<string>();
  // `Set.add` returns the set (truthy), so only the first occurrence of each id passes.
  return withSubsections(sections).filter(section => !seen.has(section.id) && seen.add(section.id));
}

/** Evaluate typed section rules without conflating node and section ids. */
function pendingTypedUnitRule(
  rule: RuleNode,
  sections: readonly Section[],
  completed: ReadonlySet<string>,
  xp: number,
): { met: boolean; names: string[]; missingXp: number } {
  if (!isRuleGroup(rule)) {
    const kind = rule.elementType === 'NODE' ? 'node' : 'section';
    const unit =
      kind === 'section' ? sections.find(section => section.id === rule.elementId) : undefined;
    const node =
      kind === 'node'
        ? sections
            .flatMap(section => section.activities)
            .find(activity => activity.id === rule.elementId)
        : undefined;
    const met =
      kind === 'node'
        ? !!node && completed.has(rule.elementId)
        : !!unit && unitComplete(unit, completed);
    const name = node?.name ?? unit?.name;
    return { met, names: !met && name ? [name] : [], missingXp: 0 };
  }
  const operands = rule.operands.map(operand =>
    pendingTypedUnitRule(operand, sections, completed, xp),
  );
  const operandsMet =
    operands.length === 0 ||
    (rule.op === 'OR'
      ? operands.some(operand => operand.met)
      : operands.every(operand => operand.met));
  const pending = operandsMet ? [] : operands.filter(operand => !operand.met);
  const missingXp = Math.max(
    0,
    (rule.minXp ?? 0) - xp,
    ...pending.map(operand => operand.missingXp),
  );
  return {
    met: operandsMet && missingXp === 0,
    names: pending.flatMap(operand => operand.names),
    missingXp,
  };
}

/**
 * What a unit still waits for, derived from its own rules (`prerequisiteSectionIds` and the
 * `min_xp` of its rule) and the progress, or null when the rule is met or the unit has none. `mode`
 * 'AND' needs every required unit complete, 'OR' just one; the minimum XP is needed on top, as the
 * backend evaluates it (units met and no XP missing).
 */
function pendingUnitPrerequisites(
  section: Section,
  sections: readonly Section[],
  progress: Progress,
): UnitLock | null {
  if (section.rule && ruleLeavesTyped(section.rule, 'section').length > 0) {
    const result = pendingTypedUnitRule(
      section.rule,
      unitsAndZones(sections),
      completedNodeIds(progress),
      progress.xpTotal,
    );
    return result.met
      ? null
      : {
          mode: section.rule.op,
          pendingNames: [...new Set(result.names)],
          missingXp: result.missingXp,
        };
  }
  const requiredIds = section.prerequisiteSectionIds ?? [];
  const missingXp = missingXpOf(section, progress);
  const mode = section.prerequisiteMode ?? 'AND';
  if (requiredIds.length === 0) {
    // A unit that only asks for XP (the first one can): locked while the minimum is not reached.
    return missingXp > 0 ? { mode, pendingNames: [], missingXp } : null;
  }
  const completed = completedNodeIds(progress);
  // A unit can require a zone, and a zone a unit or another zone (T-58.3)
  const required = unitsAndZones(sections).filter(candidate => requiredIds.includes(candidate.id));
  // A required id the roadmap no longer has can never be completed, so the rule stays unmet.
  const met =
    required.length === requiredIds.length &&
    (mode === 'OR'
      ? required.some(unit => unitComplete(unit, completed))
      : required.every(unit => unitComplete(unit, completed)));
  if (met && missingXp === 0) return null;
  const pending = required.filter(unit => !unitComplete(unit, completed));
  return {
    mode,
    // Units already met leave only the XP to ask for. When every known unit is complete (an
    // unknown id keeps the rule unmet), all of them are named so the lock still says something.
    pendingNames: met ? [] : (pending.length > 0 ? pending : required).map(unit => unit.name),
    missingXp,
  };
}

/**
 * Why the student cannot enter a unit yet, or null when they can. The backend also locks the unit
 * by its rules (`unit_prerequisite_pending`), but the front derives it from the unit's own rules
 * and the progress so the lock works even when the backend does not report it. Without progress
 * (a teacher, or not loaded yet) nothing is locked. The names are the required units not complete
 * yet (every mandatory node completed); all of them if none is found.
 */
export function unitLockOf(
  sections: readonly Section[],
  progress: Progress | undefined,
  sectionId: string,
): UnitLock | null {
  // The lock of a zone is asked like the one of a unit (HU-58)
  const section = unitsAndZones(sections).find(candidate => candidate.id === sectionId);
  if (!section || !progress) return null;
  const derived = pendingUnitPrerequisites(section, sections, progress);
  if (derived) return derived;
  const byNode = new Map(progress.nodes.map(node => [node.nodeId, node]));
  const lockedByRules = section.activities
    .filter(isEditableActivity)
    .some(activity => byNode.get(activity.id)?.blockReason === 'unit_prerequisite_pending');
  if (!lockedByRules) return null;
  // The backend still says the unit waits, but its own rules are met: naming the units that are
  // not complete would ask for something the student no longer needs (an OR rule with one unit
  // already complete). The lock stays; only the units to complete are left empty.
  return {
    mode: section.prerequisiteMode ?? 'AND',
    pendingNames: [],
    missingXp: missingXpOf(section, progress),
  };
}

/**
 * Reasons that stop the student from attempting a node but not from entering its unit: without lives
 * they can still read and look around, and a legacy reading lock still lets them walk in. A unit
 * whose nodes are only locked for these is open.
 */
const IN_UNIT_REASONS: ReadonlySet<NodeBlockReason> = new Set([
  'no_lives',
  'lives_available',
  'content_not_read',
]);

/** Whether a node locked for this reason can still be reached (only attempting it is blocked). */
export function blocksOnlyTheAttempt(reason: NodeBlockReason | undefined): boolean {
  return reason !== undefined && IN_UNIT_REASONS.has(reason);
}

/**
 * Dictionary key of the message of a locked unit, by the reason `sectionLockState` gives. A pending
 * prerequisite from another unit keeps the generic text; any other reason says itself.
 */
export function unitLockReasonKey(reason: NodeBlockReason): string {
  return reason === 'prerequisite_pending' || reason === 'unknown'
    ? 'worldsPage.unitLocked.generic'
    : `roadmapLabels.blockReason.${reason}`;
}

/** Whether the student can enter a unit and, when they cannot, the reason that explains it. */
export interface SectionLockState {
  /** True when the student has no way into the unit. */
  readonly locked: boolean;
  /** Why it is locked; 'unknown' when it is open. */
  readonly reason: NodeBlockReason;
}

/**
 * Whether a unit is locked for the student, derived on the front from the node prerequisite graph,
 * the unit's own rules and the progress (the backend reports no unit-level lock, only a node one).
 * A unit is locked when it has no way in, i.e. its entry prerequisites are not met: its own rules
 * are pending (`prerequisiteSectionIds`), or no node can be entered first because every one is cut
 * off by a prerequisite from another unit or by the same gates the node detail applies. A unit with
 * a node the student can enter first, or an empty one, is not locked. The reason explains the lock.
 *
 * Only editable, visible nodes count as a way in: the start/end boundaries are system bookkeeping
 * (HU-64) and a hidden node is not something the student can enter (T-49.10), so neither may open
 * the unit on its own.
 */
export function sectionLockState(
  section: Section,
  roadmap: Roadmap,
  progress: Progress,
): SectionLockState {
  if (roadmap.archived) return { locked: true, reason: 'course_archived' };
  const rowById = new Map(progress.nodes.map(node => [node.nodeId, node]));
  const nodes = section.activities
    .filter(isEditableActivity)
    .filter(activity => !rowById.get(activity.id)?.hidden);
  if (nodes.length === 0) return { locked: false, reason: 'unknown' };
  if (pendingUnitPrerequisites(section, roadmap.sections, progress)) {
    return { locked: true, reason: 'unit_prerequisite_pending' };
  }
  // The backend resolves the gate of every node — prerequisites, mandatory content read and lives —
  // so when it reports this unit's nodes, trust its status: a unit with any node the student can
  // enter is open, and one whose nodes are all locked (a node without a row reads as locked) is
  // closed, with the backend's own `blockReason` as the reason. The derivation below is the
  // fallback for when there is no such progress data.
  const rows = nodes.map(activity => rowById.get(activity.id));
  if (rows.some(row => row !== undefined)) {
    if (rows.some(row => (row?.status ?? 'locked') !== 'locked')) {
      return { locked: false, reason: 'unknown' };
    }
    // Every node is locked, but some only for lives or reading: the student can still go in.
    if (rows.some(row => blocksOnlyTheAttempt(row?.blockReason))) {
      return { locked: false, reason: 'unknown' };
    }
    const reason = rows.find(row => row?.status === 'locked' && row.blockReason)?.blockReason;
    return { locked: true, reason: reason ?? 'prerequisite_pending' };
  }
  const completed = completedNodeIds(progress);
  const own = new Set(nodes.map(activity => activity.id));
  const reasons: NodeBlockReason[] = [];
  for (const activity of nodes) {
    // A prerequisite inside the same unit is not an entry barrier: it is satisfied as the student
    // advances through the unit. Only one from another unit keeps the whole unit closed.
    const fromOtherUnit = prerequisitesOf(nodeConnectionsOf(roadmap), activity.id).filter(
      id => !own.has(id),
    );
    if (fromOtherUnit.some(id => !completed.has(id))) {
      reasons.push('prerequisite_pending');
      continue;
    }
    const gate = nodeGateReason(roadmap, activity, progress, completed);
    if (gate === null || IN_UNIT_REASONS.has(gate)) return { locked: false, reason: 'unknown' };
    reasons.push(gate);
  }
  return { locked: true, reason: reasons[0] ?? 'prerequisite_pending' };
}

/**
 * The lock of a unit in words (HU-58, T-58.4): which units to complete before entering, all or any
 * of them, and how much XP is missing for its minimum. Only XP missing, only units, or both.
 * Keys live under `worldsPage.unitLocked`: `one` names a single unit, `all` / `any` follow the
 * mode for two or more, an `Xp` suffix adds the missing XP, and nothing pending falls back to
 * `generic`.
 */
export function unitLockMessage(lock: UnitLock): { key: string; params: Record<string, string> } {
  const names = lock.pendingNames;
  const xp = lock.missingXp > 0 ? { xp: String(lock.missingXp) } : null;
  if (names.length === 0) {
    return xp
      ? { key: 'worldsPage.unitLocked.xp', params: xp }
      : { key: 'worldsPage.unitLocked.generic', params: {} };
  }
  const suffix = xp ? 'Xp' : '';
  if (names.length === 1) {
    return { key: `worldsPage.unitLocked.one${suffix}`, params: { name: names[0], ...xp } };
  }
  return {
    key: `worldsPage.unitLocked.${lock.mode === 'OR' ? 'any' : 'all'}${suffix}`,
    params: { names: names.join(', '), ...xp },
  };
}

/**
 * What the student has to do next to open a unit, as a dictionary key and its params. When the unit
 * has rules of its own the step is the same list of units and XP the message names; otherwise the
 * reason the unit is closed says what to do (recover lives, wait for the date, ask the teacher...).
 *
 * @param lock The unit's own lock from {@link unitLockOf}; null, or one with nothing pending,
 *   defers to `reason`.
 * @param reason The reason from {@link sectionLockState}; one without a specific step (a pending
 *   prerequisite, for instance) gets the generic step.
 */
export function unitLockNextStep(
  lock: UnitLock | null,
  reason: NodeBlockReason,
): { key: string; params: Record<string, string> } {
  if (lock) {
    const names = lock.pendingNames;
    const xp = lock.missingXp > 0 ? { xp: String(lock.missingXp) } : null;
    if (names.length === 0 && xp) {
      return { key: 'worldsPage.unitLocked.nextStep.xp', params: xp };
    }
    if (names.length > 0) {
      const suffix = xp ? 'Xp' : '';
      if (names.length === 1) {
        return {
          key: `worldsPage.unitLocked.nextStep.one${suffix}`,
          params: { name: names[0], ...xp },
        };
      }
      return {
        key: `worldsPage.unitLocked.nextStep.${lock.mode === 'OR' ? 'any' : 'all'}${suffix}`,
        params: { names: names.join(', '), ...xp },
      };
    }
  }
  const byReason: Partial<Record<NodeBlockReason, string>> = {
    course_archived: 'archived',
    node_unavailable: 'nodeUnavailable',
    no_lives: 'noLives',
    lives_available: 'livesAvailable',
    date_restricted: 'dateRestricted',
    exam_date_restricted: 'dateRestricted',
    group_restricted: 'groupRestricted',
    not_enrolled: 'notEnrolled',
  };
  const suffix = byReason[reason];
  return {
    key: suffix
      ? `worldsPage.unitLocked.nextStep.${suffix}`
      : 'worldsPage.unitLocked.nextStep.generic',
    params: {},
  };
}
