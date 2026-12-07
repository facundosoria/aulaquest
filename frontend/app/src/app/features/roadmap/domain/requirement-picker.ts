import type {
  Activity,
  Connection,
  PrerequisiteMode,
  RuleGroup,
  RuleNode,
  Section,
} from '../data-access/roadmap/roadmap.models';
import { isEditableActivity, withSubsections } from '../data-access/roadmap/roadmap.models';
import {
  canHavePrerequisites,
  prerequisitePolicy,
  type PrerequisiteRejection,
  type PrerequisiteVerdict,
} from './prerequisite-policy';
import { isRuleGroup, isValidMinXp, parseMinXp, ruleLeavesTyped } from './rule-tree';
import { prerequisitesOf } from './unlock-rules';

/**
 * What the requirements picker edits: the prerequisites of a node or of a unit. Eligibility comes
 * from {@link prerequisitePolicy} only — display order, canvas position and unit never decide it —
 * and every refused element says why through {@link RequirementItem.reasons}.
 */
export type RequirementOwner = 'node' | 'section';

/** A node of the canvas: one prerequisite the rule can name. */
export interface RequirementItem {
  /** Node id, as a rule leaf names it. */
  readonly id: string;
  /** Display name of the node. */
  readonly name: string;
  /** The shared policy allows it as a new prerequisite of the owner. */
  readonly eligible: boolean;
  /** The owner itself: shown to place it, never selectable. */
  readonly self: boolean;
  /** 0-based position in course order across every unit, used to keep the rule stable. */
  readonly index: number;
  /** Why the policy refuses it; empty when eligible. The first one is the primary reason. */
  readonly reasons: readonly PrerequisiteRejection[];
}

/** A unit of the canvas: a big shape with its nodes inside. */
export interface RequirementUnit {
  /** Section id, as a unit rule leaf names it. */
  readonly id: string;
  /** Display name of the unit or zone. */
  readonly name: string;
  /** 0-based position in course order, zones included right after their unit. */
  readonly order: number;
  /** Whether the owner may require this whole unit. */
  readonly eligible: boolean;
  /** Why the policy refuses this unit; empty when eligible. */
  readonly reasons: readonly PrerequisiteRejection[];
  /** Names of the unit's nodes, only to draw them inside the shape. */
  readonly nodeNames: readonly string[];
  /** Editable nodes inside this unit, with their verdict for the current owner. */
  readonly items: readonly RequirementItem[];
}

/** What the canvas draws for one owner, or `null` when the owner is not in the roadmap. */
export interface RequirementCanvas {
  /** Name of the node or unit whose rule is being edited. */
  readonly ownerName: string;
  /** Every unit and zone of the course, once each, in course order. */
  readonly units: readonly RequirementUnit[];
  /** Owner unit, when the owner is a node. */
  readonly ownerUnitId?: string;
  /**
   * Whether the owner may require anything. `false` for a life-recovery node: its rule can only be
   * emptied, so a picker offers no minimum XP and no groups. Left out, it may.
   */
  readonly ownerMayRequire?: boolean;
}

/**
 * Verdict of the owner itself. The policy is not asked, so the owner's entry carries `self` alone,
 * without the other reasons the policy could add (`optional`, for instance).
 */
const SELF: PrerequisiteVerdict = { allowed: false, reasons: ['self'] };

/** A node the canvas offers as a target: editable and not a life-recovery node. */
function isTarget(node: Activity): boolean {
  return isEditableActivity(node) && node.livesPolicy !== 'RECOVERY';
}

/** Ids of the nodes the owner's saved rule names (its rule tree, or its edges without one). */
function savedNodeLeavesOf(
  owner: { rule?: RuleGroup } | undefined,
  fallback: 'node' | 'section',
  flat: () => readonly string[],
): Set<string> {
  if (!owner) return new Set();
  if (!owner.rule) return new Set(fallback === 'node' ? flat() : []);
  return new Set(
    ruleLeavesTyped(owner.rule, fallback)
      .filter(ref => ref.kind === 'node')
      .map(ref => ref.id),
  );
}

/**
 * Builds the canvas of a node or a unit. Both owners see every unit of the course (subsections
 * included, once each); both owners see editable nodes and units as targets.
 * The owner is shown but never selectable. `connections` feed the cycle check of the policy.
 * Life-recovery nodes are left out as targets: they never block anything, so they are not offered,
 * unless the owner's saved rule already names one, which stays so it can be taken out. A
 * life-recovery owner requires nothing: its canvas lists only the nodes it still requires, every
 * one refused, so they can be taken out but nothing new is picked.
 * Returns null when the owner is not in the roadmap, or when a node owner is a boundary or untyped
 * node.
 */
export function requirementCanvasOf(
  sections: readonly Section[],
  owner: RequirementOwner,
  ownerId: string,
  connections: readonly Connection[] = [],
): RequirementCanvas | null {
  const all = [
    ...new Map(withSubsections(sections).map(section => [section.id, section])).values(),
  ];
  const validate = prerequisitePolicy(all, connections);
  if (owner === 'section') {
    const own = all.find(section => section.id === ownerId);
    if (!own) return null;
    const saved = savedNodeLeavesOf(own, 'section', () => []);
    const shown = (node: Activity): boolean =>
      isEditableActivity(node) && (isTarget(node) || saved.has(node.id));
    let position = 0;
    return {
      ownerName: own.name,
      units: all.map((section, order) => {
        const verdict =
          section.id === ownerId
            ? SELF
            : validate({ kind: 'section', id: ownerId }, { kind: 'section', id: section.id });
        return {
          id: section.id,
          name: section.name,
          order,
          eligible: verdict.allowed,
          reasons: verdict.reasons,
          nodeNames: section.activities.filter(shown).map(node => node.name),
          items: section.activities.filter(shown).map(node => {
            const nodeVerdict = validate(
              { kind: 'section', id: ownerId },
              { kind: 'node', id: node.id },
            );
            return {
              id: node.id,
              name: node.name,
              eligible: nodeVerdict.allowed,
              self: false,
              index: position++,
              reasons: nodeVerdict.reasons,
            };
          }),
        };
      }),
    };
  }
  const ownerUnit = all.find(section => section.activities.some(node => node.id === ownerId));
  const ownerNode = ownerUnit?.activities.find(node => node.id === ownerId);
  if (!ownerUnit || !ownerNode || !isEditableActivity(ownerNode)) return null;
  const saved = savedNodeLeavesOf(ownerNode, 'node', () => prerequisitesOf(connections, ownerId));
  // A recovery owner keeps only what it still requires; any other owner sees every target.
  const mayRequire = canHavePrerequisites(ownerNode);
  const shown = (node: Activity): boolean =>
    node.id === ownerId || saved.has(node.id) || (mayRequire && isTarget(node));
  // Counts across units so every item has one course-wide index, the order draftToRule sorts by.
  let position = 0;
  return {
    ownerName: ownerNode.name,
    ownerUnitId: ownerUnit.id,
    ownerMayRequire: mayRequire,
    units: all.map((section, order) => {
      const nodes = section.activities.filter(isEditableActivity).filter(shown);
      const verdict = validate({ kind: 'node', id: ownerId }, { kind: 'section', id: section.id });
      return {
        id: section.id,
        name: section.name,
        order,
        eligible: verdict.allowed,
        reasons: verdict.reasons,
        nodeNames: nodes.map(node => node.name),
        items: nodes.map(node => {
          const self = node.id === ownerId;
          const verdict = self
            ? SELF
            : validate({ kind: 'node', id: ownerId }, { kind: 'node', id: node.id });
          return {
            id: node.id,
            name: node.name,
            eligible: verdict.allowed,
            self,
            index: position++,
            reasons: verdict.reasons,
          };
        }),
      };
    }),
  };
}

/**
 * The verdict of the policy for each candidate of a canvas, which the batch apply and the save
 * boundary revalidate. An id the canvas does not know is `missing`, never silently allowed.
 */
export function canvasVerdictOf(
  canvas: RequirementCanvas,
  owner: RequirementOwner,
): (id: string) => PrerequisiteVerdict {
  const verdicts = new Map<string, PrerequisiteVerdict>();
  if (owner === 'section') {
    canvas.units.forEach(unit =>
      verdicts.set(unit.id, { allowed: unit.eligible, reasons: unit.reasons }),
    );
    requirementItemsOf(canvas).forEach(item =>
      verdicts.set(item.id, { allowed: item.eligible, reasons: item.reasons }),
    );
  } else {
    requirementItemsOf(canvas).forEach(item =>
      verdicts.set(item.id, { allowed: item.eligible, reasons: item.reasons }),
    );
    // A node may also require a whole unit: its leaf is judged by the unit's own verdict.
    canvas.units.forEach(unit => {
      if (!verdicts.has(unit.id))
        verdicts.set(unit.id, { allowed: unit.eligible, reasons: unit.reasons });
    });
  }
  return id => verdicts.get(id) ?? { allowed: false, reasons: ['missing'] };
}

/**
 * The items of a canvas in course order, the owner included: used to look names and positions up.
 */
export function requirementItemsOf(canvas: RequirementCanvas): RequirementItem[] {
  return canvas.units.flatMap(unit => unit.items);
}

/** Words the summary needs, already translated by the caller. */
export interface RequirementWords {
  /** Joins the operands of an AND group, e.g. «y». */
  readonly and: string;
  /** Joins the operands of an OR group, e.g. «o». */
  readonly or: string;
  /** Text of a group minimum, e.g. `200 XP`. */
  readonly xp: (minXp: number) => string;
}

// ---------------------------------------------------------------------------------------------
// Draft: what the teacher is building before saving. It mirrors the rule tree the backend takes,
// with the minimum XP still as typed so an invalid one never reaches the rule.
// ---------------------------------------------------------------------------------------------

/** A node or unit required: a leaf of the draft. */
export interface RequirementLeafDraft {
  /** Tells a leaf from a group in a {@link RequirementDraftNode}. */
  readonly kind: 'leaf';
  /**
   * Id of the required node or unit. It may be one the policy now refuses or the canvas no longer
   * knows: {@link draftFromRule} keeps such saved leaves so the screen can show and remove them.
   */
  readonly itemId: string;
  /**
   * Kind of element, kept when it is not the owner's own: a unit required by a node must travel
   * typed, or the backend reads it as a node.
   */
  readonly elementType?: 'NODE' | 'SECTION';
}

/** A group of the draft: its own AND / OR, its own minimum XP and its operands. */
export interface RequirementGroupDraft {
  /** Tells a group from a leaf in a {@link RequirementDraftNode}. */
  readonly kind: 'group';
  /** Unique in the draft and never 0, the root's id; the next one is {@link lastGroupId} + 1. */
  readonly id: number;
  /** How the operands combine; with fewer than two operands {@link draftToRule} saves `AND`. */
  readonly op: PrerequisiteMode;
  /** Minimum XP still as typed; empty means none. */
  readonly minXpText: string;
  /** Leaves and nested groups, in the order the teacher arranged them. */
  readonly operands: readonly RequirementDraftNode[];
}

/** One operand of the draft: a required element or a nested group. */
export type RequirementDraftNode = RequirementLeafDraft | RequirementGroupDraft;

/** Root of the draft: the group the backend receives, `id` 0 and never removable. */
export interface RequirementDraft {
  /** How the root's operands combine. */
  readonly op: PrerequisiteMode;
  /** Minimum XP of the whole rule, still as typed: empty means none, `0` is an explicit minimum. */
  readonly minXpText: string;
  /** What the rule requires besides its minimum XP; empty when it requires no element. */
  readonly operands: readonly RequirementDraftNode[];
}

/**
 * Points to something of the draft that is marked, so a new group can wrap it: a leaf by its
 * element id, a group by its group id.
 */
export type RequirementRef =
  | { readonly kind: 'leaf'; readonly itemId: string }
  | { readonly kind: 'group'; readonly groupId: number };

/** A draft that requires nothing: an AND root without operands or minimum XP. */
export function emptyRequirementDraft(): RequirementDraft {
  return { op: 'AND', minXpText: '', operands: [] };
}

/** A draft leaf requiring the node or unit with this id. */
export function requirementLeaf(
  itemId: string,
  elementType?: 'NODE' | 'SECTION',
): RequirementLeafDraft {
  return elementType ? { kind: 'leaf', itemId, elementType } : { kind: 'leaf', itemId };
}

/** Every leaf of the draft, once each, in the order it appears. */
export function draftLeafIds(draft: RequirementDraft): string[] {
  const found: string[] = [];
  const visit = (node: RequirementDraftNode): void => {
    if (node.kind === 'leaf') {
      if (!found.includes(node.itemId)) found.push(node.itemId);
    } else {
      node.operands.forEach(visit);
    }
  };
  draft.operands.forEach(visit);
  return found;
}

/** Whether the draft already requires the element, in the root or inside a group. */
export function draftHasLeaf(draft: RequirementDraft, itemId: string): boolean {
  return draftLeafIds(draft).includes(itemId);
}

/**
 * Adds an element to the root when it is not required yet; returns the same draft when it already
 * is, in the root or inside a group.
 */
export function addDraftLeaf(draft: RequirementDraft, itemId: string): RequirementDraft {
  if (draftHasLeaf(draft, itemId)) return draft;
  return { ...draft, operands: [...draft.operands, requirementLeaf(itemId)] };
}

/**
 * Removes an element wherever it is. A group left with nothing goes too, so an empty group never
 * reaches the backend. Groups that were already empty stay, and an id the draft does not require
 * leaves an equal copy.
 */
export function removeDraftLeaf(draft: RequirementDraft, itemId: string): RequirementDraft {
  const prune = (node: RequirementDraftNode): RequirementDraftNode | null => {
    if (node.kind === 'leaf') return node.itemId === itemId ? null : node;
    const operands = node.operands
      .map(prune)
      .filter((operand): operand is RequirementDraftNode => operand !== null);
    // Only a group this removal emptied goes; one the teacher just created empty stays.
    return operands.length === 0 && node.operands.length > 0 ? null : { ...node, operands };
  };
  return {
    ...draft,
    operands: draft.operands
      .map(prune)
      .filter((operand): operand is RequirementDraftNode => operand !== null),
  };
}

/** Marks or unmarks an element: what the canvas does on a click. */
export function toggleDraftLeaf(draft: RequirementDraft, itemId: string): RequirementDraft {
  return draftHasLeaf(draft, itemId) ? removeDraftLeaf(draft, itemId) : addDraftLeaf(draft, itemId);
}

/** The highest group id in use, so the next group can be numbered after it; 0 with no groups. */
export function lastGroupId(draft: RequirementDraft): number {
  let max = 0;
  const visit = (node: RequirementDraftNode): void => {
    if (node.kind !== 'group') return;
    max = Math.max(max, node.id);
    node.operands.forEach(visit);
  };
  draft.operands.forEach(visit);
  return max;
}

/** A group of the draft with its place in the tree, for the group list. */
export interface RequirementGroupView {
  /** 0 for the root; every other group carries its own id. */
  readonly id: number;
  /** How the group's operands combine, as stored in the draft. */
  readonly op: PrerequisiteMode;
  /** The group's minimum XP as typed, valid or not. */
  readonly minXpText: string;
  /** 0 for the root, one more per level of nesting: the template's indentation. */
  readonly depth: number;
  /** Leaves directly in this group, in draft order, with the name `nameOf` gave. */
  readonly leaves: readonly { readonly id: string; readonly name: string }[];
  /** Groups directly in this group, by id and the label `labelOf` gave. */
  readonly groups: readonly { readonly id: number; readonly label: string }[];
}

/**
 * The root and every group below it, depth first, flattened so the template can list them with an
 * indentation. Groups are shown by reference inside their parent (`el equipo del módulo`), never repeated.
 * The root always comes first, so the list is never empty.
 */
export function requirementGroupViews(
  draft: RequirementDraft,
  nameOf: (itemId: string) => string,
  labelOf: (groupId: number) => string,
): RequirementGroupView[] {
  const views: RequirementGroupView[] = [];
  const visit = (
    op: PrerequisiteMode,
    minXpText: string,
    operands: readonly RequirementDraftNode[],
    id: number,
    depth: number,
  ): void => {
    views.push({
      id,
      op,
      minXpText,
      depth,
      leaves: operands
        .filter((operand): operand is RequirementLeafDraft => operand.kind === 'leaf')
        .map(operand => ({ id: operand.itemId, name: nameOf(operand.itemId) })),
      groups: operands
        .filter((operand): operand is RequirementGroupDraft => operand.kind === 'group')
        .map(operand => ({ id: operand.id, label: labelOf(operand.id) })),
    });
    operands.forEach(operand => {
      if (operand.kind === 'group')
        visit(operand.op, operand.minXpText, operand.operands, operand.id, depth + 1);
    });
  };
  visit(draft.op, draft.minXpText, draft.operands, 0, 0);
  return views;
}

/**
 * Wraps what is marked in a new group with the given operator. What a marked group contains is
 * not taken apart again: the whole group moves, so a group inside another one nests the way the
 * teacher sees it. Returns the draft unchanged when nothing is marked, or when no ref matches an
 * operand. The new group goes at the end of the root, holding the moved operands in draft order.
 *
 * @param refs Leaves and groups to wrap; a leaf marked inside a marked group moves with its group.
 * @param groupId Id for the new group, normally {@link lastGroupId} + 1.
 */
export function groupMarkedOperands(
  draft: RequirementDraft,
  refs: readonly RequirementRef[],
  op: PrerequisiteMode,
  groupId: number,
): RequirementDraft {
  const leafIds = new Set(refs.filter(ref => ref.kind === 'leaf').map(ref => ref.itemId));
  const groupIds = new Set(refs.filter(ref => ref.kind === 'group').map(ref => ref.groupId));
  if (leafIds.size === 0 && groupIds.size === 0) return draft;
  const moved: RequirementDraftNode[] = [];

  // Pushes the marked operands to `moved` and returns what stays. An unmarked group with nothing
  // left is dropped, one that was already empty included.
  const partition = (operands: readonly RequirementDraftNode[]): RequirementDraftNode[] =>
    operands.flatMap<RequirementDraftNode>(operand => {
      if (operand.kind === 'leaf') {
        if (!leafIds.has(operand.itemId)) return [operand];
        moved.push(operand);
        return [];
      }
      if (groupIds.has(operand.id)) {
        moved.push(operand);
        return [];
      }
      const kept = partition(operand.operands);
      return kept.length === 0 ? [] : [{ ...operand, operands: kept }];
    });

  const operands = partition(draft.operands);
  if (moved.length === 0) return draft;
  return {
    ...draft,
    operands: [...operands, { kind: 'group', id: groupId, op, minXpText: '', operands: moved }],
  };
}

/**
 * Removes a group, leaving its operands where it was, so nothing the teacher chose is lost. The
 * root (0) cannot be dissolved: it and an unknown id leave an equal copy.
 */
export function dissolveDraftGroup(draft: RequirementDraft, groupId: number): RequirementDraft {
  const visit = (node: RequirementDraftNode): RequirementDraftNode[] => {
    if (node.kind === 'leaf') return [node];
    if (node.id === groupId) return [...node.operands];
    return [{ ...node, operands: node.operands.flatMap(visit) }];
  };
  return { ...draft, operands: draft.operands.flatMap(visit) };
}

/** Groups available to wrap: every group but the root, depth first (a parent before its groups). */
export function draftGroupIds(draft: RequirementDraft): number[] {
  const ids: number[] = [];
  const visit = (node: RequirementDraftNode): void => {
    if (node.kind !== 'group') return;
    ids.push(node.id);
    node.operands.forEach(visit);
  };
  draft.operands.forEach(visit);
  return ids;
}

/** Sets the operator of the root (0) or of one of its groups; an unknown id changes nothing. */
export function setDraftOp(
  draft: RequirementDraft,
  groupId: number,
  op: PrerequisiteMode,
): RequirementDraft {
  if (groupId === 0) return { ...draft, op };
  const visit = (node: RequirementDraftNode): RequirementDraftNode => {
    if (node.kind === 'leaf') return node;
    return {
      ...node,
      op: node.id === groupId ? op : node.op,
      operands: node.operands.map(visit),
    };
  };
  return { ...draft, operands: draft.operands.map(visit) };
}

/**
 * Types the minimum XP of the root (0) or of a group; parsing happens when the rule is built, so
 * any text is stored as is. An unknown id changes nothing.
 */
export function setDraftMinXp(
  draft: RequirementDraft,
  groupId: number,
  minXpText: string,
): RequirementDraft {
  if (groupId === 0) return { ...draft, minXpText };
  const visit = (node: RequirementDraftNode): RequirementDraftNode => {
    if (node.kind === 'leaf') return node;
    return {
      ...node,
      minXpText: node.id === groupId ? minXpText : node.minXpText,
      operands: node.operands.map(visit),
    };
  };
  return { ...draft, operands: draft.operands.map(visit) };
}

/**
 * Groups whose minimum XP is typed but is not a whole number of zero or more; empty means none
 * and is fine, and `0` is valid. Saving waits until they are fixed or cleared. Ids come root (0)
 * first, then depth first.
 */
export function invalidMinXpGroupIds(draft: RequirementDraft): number[] {
  const invalid: number[] = [];
  const check = (id: number, text: string): void => {
    const typed = parseMinXp(text);
    if (typed !== undefined && !isValidMinXp(typed)) invalid.push(id);
  };
  check(0, draft.minXpText);
  draft.operands.forEach(function visit(node: RequirementDraftNode): void {
    if (node.kind !== 'group') return;
    check(node.id, node.minXpText);
    node.operands.forEach(visit);
  });
  return invalid;
}

/**
 * The minimum XP of a group as typed, or undefined when it is empty or invalid. `0` stays 0: an
 * explicit minimum is kept in the rule even though it asks for nothing.
 */
function draftMinXp(text: string): number | undefined {
  const typed = parseMinXp(text);
  return typed !== undefined && isValidMinXp(typed) ? typed : undefined;
}

/**
 * The rule the backend receives: leaves sorted by `orderOf` (course order), a group with a single
 * operand as `AND` (there is nothing to combine) and every typed minimum XP. Groups the teacher
 * left empty directly in the root never exist here: they are dropped instead of being sent, even
 * when they carry a minimum XP. An empty group nested deeper is kept, and `validateRule` would
 * report it. An invalid typed minimum is left out, so callers check {@link invalidMinXpGroupIds}
 * before saving. Leaves the policy refuses are converted like any other;
 * {@link invalidDraftLeafIds} is the save-boundary check for them.
 *
 * @param orderOf Course position of an element; the default keeps the leaves in draft order.
 *   Either way, the groups of a parent follow its leaves, in draft order.
 */
export function draftToRule(
  draft: RequirementDraft,
  orderOf: (itemId: string) => number = () => 0,
): RuleGroup {
  /** The operands of one group, converted and sorted. */
  const build = (operands: readonly RequirementDraftNode[]): RuleNode[] => {
    const nodes = operands.flatMap<RuleNode>(operand =>
      operand.kind === 'leaf'
        ? [
            operand.elementType
              ? { elementId: operand.itemId, elementType: operand.elementType }
              : { elementId: operand.itemId },
          ]
        : [
            groupOf(
              operand.op,
              build(operand.operands),
              draftMinXp(operand.minXpText),
              operand.operands.length,
            ),
          ],
    );
    // Course order makes the saved rule independent of click order; the sort is stable, so groups
    // (all ranked last) keep the order the teacher gave them.
    return nodes.sort((a, b) => {
      const left = isRuleGroup(a) ? Number.MAX_SAFE_INTEGER : orderOf(a.elementId);
      const right = isRuleGroup(b) ? Number.MAX_SAFE_INTEGER : orderOf(b.elementId);
      return left - right;
    });
  };
  // Only the root's direct groups are filtered; an empty root is valid and clears the rule.
  const operands = build(draft.operands).filter(
    operand => !isRuleGroup(operand) || operand.operands.length > 0,
  );
  return groupOf(draft.op, operands, draftMinXp(draft.minXpText), operands.length);
}

/**
 * A group with its minimum; a single operand keeps `AND`, since there is nothing to combine.
 *
 * @param count Operands that decide whether `op` matters: the draft's for a nested group, those
 *   left after dropping empty groups for the root.
 */
function groupOf(
  op: PrerequisiteMode,
  operands: RuleNode[],
  minXp: number | undefined,
  count: number,
): RuleGroup {
  const chosen = count >= 2 ? op : 'AND';
  return minXp === undefined ? { op: chosen, operands } : { op: chosen, operands, minXp };
}

/**
 * Reads a saved rule into the draft without losing anything: a leaf the policy no longer allows,
 * or one the canvas does not know at all, stays in the draft where it was and is reported in
 * `invalid`, so the screen shows it as removable and the save boundary refuses to resend it.
 * Saved groups without leaves are the one thing dropped, since they require nothing. Group ids are
 * numbered from 1 in the order groups finish (inner ones first): unique, not positional.
 *
 * @param allowed Ids the policy accepts for this owner; every other leaf is reported in `invalid`,
 *   once each, in the order it appears.
 */
export function draftFromRule(
  rule: RuleGroup,
  allowed: ReadonlySet<string>,
): { draft: RequirementDraft; invalid: string[] } {
  const invalid: string[] = [];
  let nextId = 0;
  /** The draft operands of one saved group; a group is numbered once its children are built. */
  const build = (operands: readonly RuleNode[]): RequirementDraftNode[] =>
    operands.flatMap<RequirementDraftNode>(operand => {
      if (!isRuleGroup(operand)) {
        if (!allowed.has(operand.elementId) && !invalid.includes(operand.elementId)) {
          invalid.push(operand.elementId);
        }
        return [requirementLeaf(operand.elementId, operand.elementType)];
      }
      const children = build(operand.operands);
      if (children.length === 0) return [];
      nextId += 1;
      return [
        {
          kind: 'group',
          id: nextId,
          op: operand.op,
          minXpText: operand.minXp === undefined ? '' : String(operand.minXp),
          operands: children,
        },
      ];
    });
  const operands = build(rule.operands);
  return {
    draft: {
      op: rule.op,
      minXpText: rule.minXp === undefined ? '' : String(rule.minXp),
      operands,
    },
    invalid,
  };
}

/** Leaves of the draft the policy refuses: a saved one may stay visible, but it cannot be sent. */
export function invalidDraftLeafIds(
  draft: RequirementDraft,
  verdictOf: (id: string) => PrerequisiteVerdict,
): string[] {
  return draftLeafIds(draft).filter(id => !verdictOf(id).allowed);
}

// ---------------------------------------------------------------------------------------------
// Candidate batch: elements marked on the canvas, kept apart from the draft until applied. The
// owner is fixed when the picker opens; marking never edits the rule, applying does it at once.
// ---------------------------------------------------------------------------------------------

/** Where a batch goes: into the active group, or wrapped in a new AND / OR group inside it. */
export type BatchApplyMode = 'active' | 'and' | 'or';

/** One refused element of a batch with every reason the policy gave. */
export interface BatchRejection {
  /** The refused node or unit. */
  readonly id: string;
  /** Never empty; the first one is the primary reason. */
  readonly reasons: readonly PrerequisiteRejection[];
}

/** Outcome of {@link applyCandidateBatch}: the new draft, or why nothing was applied. */
export type BatchApplyResult =
  | {
      /** The batch was applied, possibly as a no-op. */
      readonly ok: true;
      /** The draft with the batch applied, or the same draft when nothing new was left to add. */
      readonly draft: RequirementDraft;
      /** Elements the draft did not have yet, in batch order. */
      readonly added: readonly string[];
      /** Id of the group created by an AND / OR apply, when one was created. */
      readonly groupId?: number;
    }
  | {
      /** Nothing was applied: the caller keeps its current draft. */
      readonly ok: false;
      /**
       * `rejected`: the policy refused at least one element; `group-missing`: the target group is
       * gone; `empty`: nothing was marked.
       */
      readonly cause: 'rejected' | 'group-missing' | 'empty';
      /** Every refused element with its reasons; empty unless `cause` is `rejected`. */
      readonly rejected: readonly BatchRejection[];
    };

/** Marks or unmarks one candidate, keeping the batch in the order the teacher marked it. */
export function toggleBatchCandidate(batch: readonly string[], id: string): string[] {
  return batch.includes(id) ? batch.filter(item => item !== id) : [...batch, id];
}

/** Whether the group exists: the root (0) always does. */
export function draftHasGroup(draft: RequirementDraft, groupId: number): boolean {
  return groupId === 0 || draftGroupIds(draft).includes(groupId);
}

/**
 * Appends operands to the root (0) or to one group, leaving every other group untouched. An
 * unknown group id appends nothing; callers check {@link draftHasGroup} first.
 */
function appendToGroup(
  draft: RequirementDraft,
  groupId: number,
  extra: readonly RequirementDraftNode[],
): RequirementDraft {
  if (groupId === 0) return { ...draft, operands: [...draft.operands, ...extra] };
  const visit = (node: RequirementDraftNode): RequirementDraftNode => {
    if (node.kind === 'leaf') return node;
    return {
      ...node,
      operands: node.id === groupId ? [...node.operands, ...extra] : node.operands.map(visit),
    };
  };
  return { ...draft, operands: draft.operands.map(visit) };
}

/**
 * Creates an empty group inside the root (0) or another group, so the teacher can fill it next.
 * The caller makes it the active group. An empty group directly in the root is dropped by
 * {@link draftToRule}, even with a minimum XP, so leaving it empty never sends an empty group to
 * the backend; one created inside a subgroup is not dropped. Nesting depth is not checked here.
 * Returns null when `parentId` is not a group of the draft.
 *
 * @param op Operator of the new group; `OR` by default, the «Cualquiera» subgroup of the screens.
 */
export function addEmptyDraftGroup(
  draft: RequirementDraft,
  parentId: number,
  op: PrerequisiteMode = 'OR',
): { draft: RequirementDraft; groupId: number } | null {
  if (!draftHasGroup(draft, parentId)) return null;
  const groupId = lastGroupId(draft) + 1;
  const group: RequirementGroupDraft = {
    kind: 'group',
    id: groupId,
    op,
    minXpText: '',
    operands: [],
  };
  return { draft: appendToGroup(draft, parentId, [group]), groupId };
}

/**
 * Applies a batch to the draft all or nothing. Every element is revalidated with `verdictOf`
 * against the latest state; one refusal rejects the whole batch with every reason, and a target
 * group that no longer exists rejects it too. Elements already required anywhere in the draft are
 * skipped, so applying twice never duplicates a leaf; when nothing new is left the draft is
 * returned unchanged. `and` / `or` wrap the new elements in a new group inside the active one.
 * Checks run in order: an empty batch, then policy refusals, then the target group.
 *
 * @param batch Marked ids in marking order; repeats count once.
 * @param groupId The active group, 0 for the root.
 * @param verdictOf The policy for the current owner, e.g. {@link canvasVerdictOf}.
 */
export function applyCandidateBatch(
  draft: RequirementDraft,
  batch: readonly string[],
  groupId: number,
  mode: BatchApplyMode,
  verdictOf: (id: string) => PrerequisiteVerdict,
  elementTypeOf?: (id: string) => 'NODE' | 'SECTION' | undefined,
): BatchApplyResult {
  const ids = [...new Set(batch)];
  if (ids.length === 0) return { ok: false, cause: 'empty', rejected: [] };
  const rejected = ids.flatMap(id => {
    const verdict = verdictOf(id);
    return verdict.allowed ? [] : [{ id, reasons: verdict.reasons }];
  });
  if (rejected.length > 0) return { ok: false, cause: 'rejected', rejected };
  if (!draftHasGroup(draft, groupId)) return { ok: false, cause: 'group-missing', rejected: [] };
  const present = new Set(draftLeafIds(draft));
  const added = ids.filter(id => !present.has(id));
  if (added.length === 0) return { ok: true, draft, added };
  const leaves = added.map(id => requirementLeaf(id, elementTypeOf?.(id)));
  if (mode === 'active') return { ok: true, draft: appendToGroup(draft, groupId, leaves), added };
  const created = lastGroupId(draft) + 1;
  const group: RequirementGroupDraft = {
    kind: 'group',
    id: created,
    op: mode === 'or' ? 'OR' : 'AND',
    minXpText: '',
    operands: leaves,
  };
  return { ok: true, draft: appendToGroup(draft, groupId, [group]), added, groupId: created };
}

/**
 * A typed minimum the summary mentions: only a positive one, since 0 asks for nothing (the rule
 * still keeps an explicit 0, see {@link draftMinXp}). Undefined for empty or invalid text.
 */
function summaryXp(text: string): number | undefined {
  const xp = draftMinXp(text);
  return xp !== undefined && xp > 0 ? xp : undefined;
}

/**
 * The rule in words, as the screen shows it: `A y (B o C) · 200 XP`. A group inside another one
 * goes in parentheses together with its minimum, since that minimum is one more condition of that
 * group: `A y (B o C · 100 XP)`. A group that is still empty reads as nothing: the saved rule
 * drops it from the root, and `validateRule` blocks the save of a nested one. Returns an empty
 * string when nothing is required, and the root minimum
 * alone when it is the only condition. Groups read in the draft's order, not sorted like the
 * saved rule.
 */
export function requirementSummary(
  draft: RequirementDraft,
  nameOf: (itemId: string) => string,
  words: RequirementWords,
): string {
  /**
   * One operand in words. The root's operands start at `depth` 1, so every group with two or more
   * operands gets parentheses; the root itself is joined below without them.
   */
  const render = (node: RequirementDraftNode, depth: number): string => {
    if (node.kind === 'leaf') return nameOf(node.itemId);
    const parts = readable(node.operands, depth + 1);
    // An empty group asks for nothing yet, its minimum included: it reads as nothing, so the
    // operands around it do not leave a dangling «y» / «o».
    if (parts.length === 0) return '';
    const joined = parts.join(` ${node.op === 'OR' ? words.or : words.and} `);
    const xp = summaryXp(node.minXpText);
    // The group minimum goes inside the parentheses, as `formatRule` does, so it never reads
    // like the root minimum: `A y (B o C · 100 XP)` against `A y (B o C) · 100 XP`.
    const text = xp === undefined ? joined : `${joined} · ${words.xp(xp)}`;
    return depth > 0 && (parts.length > 1 || xp !== undefined) ? `(${text})` : text;
  };
  /** The operands in words, without the empty groups that read as nothing. */
  const readable = (operands: readonly RequirementDraftNode[], depth: number): string[] =>
    operands.map(operand => render(operand, depth)).filter(part => part !== '');
  const parts = readable(draft.operands, 1);
  if (parts.length === 0) {
    const xp = summaryXp(draft.minXpText);
    return xp === undefined ? '' : words.xp(xp);
  }
  const joined = parts.join(` ${draft.op === 'OR' ? words.or : words.and} `);
  const xp = summaryXp(draft.minXpText);
  return xp === undefined ? joined : `${joined} · ${words.xp(xp)}`;
}

/**
 * A `returnUrl` the screen may send the teacher back to: an app path, never another site. A
 * protocol-relative address (`//evil.test`) is rejected too, and so are null, undefined and ''.
 */
export function isInternalUrl(value: string | null | undefined): value is string {
  return !!value && value.startsWith('/') && !value.startsWith('//');
}
