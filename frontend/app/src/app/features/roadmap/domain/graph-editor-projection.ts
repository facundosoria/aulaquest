import type {
  Activity,
  CatalogRelationType,
  Connection,
  NodeType,
  RoadmapRelation,
  RuleGroup,
  Section,
} from '../data-access/roadmap/roadmap.models';
import type { Biome } from '../data-access/roadmap/biomes';
import {
  isCountableActivity,
  isEditableActivity,
  prerequisiteModeOf,
  withSubsections,
} from '../data-access/roadmap/roadmap.models';
import { combinedRuleOf, flatRule, ruleLeavesTyped } from './rule-tree';
import { prerequisitesOf } from './unlock-rules';

/**
 * Projection of the roadmap for the unified graph editor. The rule tree stays authoritative: the
 * `requires` relations below are derived from each node's saved rule, never the other way round,
 * and informational relations keep their own identity and never satisfy a prerequisite.
 */

/** Horizontal distance between node centres of one row, in graph units. */
export const EDITOR_COLUMN_GAP = 200;
/** Vertical distance between two rows of the same unit, in graph units. */
export const EDITOR_ROW_GAP = 90;
/** Extra space between two units, so each unit reads as its own band. */
export const EDITOR_UNIT_GAP = 70;
/**
 * Nodes per row. The graph scales its whole content to the available width, so a long unit in a
 * single row shrinks every node until it is unreadable; wrapping keeps the drawing near 1:1.
 */
export const EDITOR_COLUMNS = 5;
/** Centre x of the first node of every row, in graph units. */
const ORIGIN_X = 110;
/** Centre y of the first row of the first unit, in graph units. */
const ORIGIN_Y = 60;

/** A learning node as the editor draws and lists it. */
export interface EditorNode {
  /** Activity id of the node. */
  readonly id: string;
  /** Display name, shown on the node's card. */
  readonly name: string;
  /** Unit or subsection that owns the node: the region it belongs to on the map. */
  readonly unitId: string;
  /** Name of that unit or subsection. */
  readonly unitName: string;
  /** Stored node type, which decides the card glyph and whether the node is a landmark. */
  readonly type?: NodeType;
  /** False for optional nodes, which the card marks as «opcional». */
  readonly mandatory: boolean;
  /** Centre of the node in graph units: a deterministic band per unit, wrapped every few nodes. */
  readonly x: number;
  /** Centre y in graph units: the unit's band top plus the node's wrapped row. */
  readonly y: number;
}

/**
 * Every editable node, unit by unit (subsections included once each), laid out as one band per
 * unit in display order, wrapped every {@link EDITOR_COLUMNS} nodes. The layout depends only on
 * ids and order, so unrelated data never moves a node.
 * Saved canvas coordinates are not used: the wire cannot tell a saved zero from a missing one.
 * The learning map canvas does not read `x` and `y` either: it places cards with its own
 * map-layout pipeline.
 */
export function editorNodesOf(sections: readonly Section[]): EditorNode[] {
  // Keyed by id, so a unit or subsection reached twice is laid out once.
  const units = [
    ...new Map(withSubsections(sections).map(section => [section.id, section])).values(),
  ];
  let top = ORIGIN_Y;
  return units.flatMap(unit => {
    const nodes = unit.activities.filter(isEditableActivity);
    const bandTop = top;
    // An empty unit still takes one row, so the next unit's band starts below it.
    const rows = Math.max(1, Math.ceil(nodes.length / EDITOR_COLUMNS));
    top += rows * EDITOR_ROW_GAP + EDITOR_UNIT_GAP;
    return nodes.map((activity, index) => ({
      id: activity.id,
      name: activity.name,
      unitId: unit.id,
      unitName: unit.name,
      type: activity.type,
      mandatory: activity.isMandatory,
      x: ORIGIN_X + (index % EDITOR_COLUMNS) * EDITOR_COLUMN_GAP,
      y: bandTop + Math.floor(index / EDITOR_COLUMNS) * EDITOR_ROW_GAP,
    }));
  });
}

/** A unit or subsection as the learning map draws it: a band, even when it has no nodes yet. */
export interface EditorUnit {
  /** Unit or subsection id; also the id of its region on the map. */
  readonly id: string;
  /** Display name, shown in the region header. */
  readonly name: string;
  /** Stored biome, which gives the region its icon and accent. */
  readonly biome?: Biome;
  /** Editable nodes of the unit, in display order. */
  readonly nodeIds: readonly string[];
  /** Learning objectives of the unit, excluding system boundaries and recovery utilities. */
  readonly countableNodeCount: number;
}

/**
 * Every unit and subsection once, in display order, empty ones included. Deduplicated by id like
 * {@link editorNodesOf}, so both list the same units in the same order.
 */
export function editorUnitsOf(sections: readonly Section[]): EditorUnit[] {
  return [...new Map(withSubsections(sections).map(section => [section.id, section])).values()].map(
    unit => ({
      id: unit.id,
      name: unit.name,
      biome: unit.biome,
      nodeIds: unit.activities.filter(isEditableActivity).map(activity => activity.id),
      countableNodeCount: unit.activities.filter(isCountableActivity).length,
    }),
  );
}

/** A directed prerequisite edge between two unit regions. */
export interface EditorRegionLink {
  readonly source: string;
  readonly target: string;
}

/** Unit-rule edges for the canvas, preserving the saved tree/legacy fallback and display order. */
export function editorRegionLinksOf(sections: readonly Section[]): EditorRegionLink[] {
  return withSubsections(sections).flatMap(section => {
    const refs = section.rule
      ? ruleLeavesTyped(section.rule, 'section')
      : (section.prerequisiteSectionIds ?? []).map(id => ({ kind: 'section' as const, id }));
    return refs
      .filter(ref => ref.kind === 'section')
      .map(ref => ({ source: ref.id, target: section.id }));
  });
}

/** The selected region's inspector projection, or `null` when its id no longer exists. */
export function editorSelectedUnitOf<TIcon>(
  sections: readonly Section[],
  selectedId: string | null,
  themeOf: (biome: Biome | undefined) => { readonly icon: TIcon },
  biomeLabelOf: (biome: Biome) => string,
): {
  readonly id: string;
  readonly name: string;
  readonly icon: TIcon;
  readonly biome: string;
  readonly order: number;
  readonly nodeCount: number;
} | null {
  const units = editorUnitsOf(sections);
  const index = units.findIndex(unit => unit.id === selectedId);
  if (index < 0) return null;
  const unit = units[index];
  const theme = themeOf(unit.biome);
  return {
    id: unit.id,
    name: unit.name,
    icon: theme.icon,
    biome: unit.biome ? biomeLabelOf(unit.biome) : '',
    order: index + 1,
    nodeCount: unit.countableNodeCount,
  };
}

/**
 * The saved rule of a node: its tree when it has one, else its flat mode plus legacy edges.
 *
 * @param connections Legacy prerequisite edges of the roadmap; read only when the node has no rule
 *   tree.
 */
export function savedNodeRuleOf(node: Activity, connections: readonly Connection[]): RuleGroup {
  return (
    (node.rule && ruleLeavesTyped(node.rule, 'node').some(ref => ref.kind === 'section')
      ? node.rule
      : combinedRuleOf(node)) ??
    flatRule(prerequisiteModeOf(node), prerequisitesOf(connections, node.id))
  );
}

/**
 * `requires`: a prerequisite derived from a saved rule. `info`: an informational relation
 * (recommends, related…) that never satisfies a prerequisite.
 */
export type EditorRelationKind = 'requires' | 'info';

/** One drawn relation. `requires` ones point from the prerequisite to the node that needs it. */
export interface EditorRelation {
  /** Stable identity: parallel relations of different types between the same pair stay apart. */
  readonly key: string;
  /** Whether it is a prerequisite or an informational relation; it decides the line style. */
  readonly kind: EditorRelationKind;
  /** Catalog relation type; always `REQUIRES` for the `requires` kind. */
  readonly type: CatalogRelationType;
  /** Prerequisite node for `requires`; the origin node for informational relations. */
  readonly sourceId: string;
  readonly sourceKind?: 'node' | 'section';
  readonly targetKind?: 'node' | 'section';
  /** Node that needs the prerequisite, or the destination of an informational relation. */
  readonly targetId: string;
  /** Own label of an informational relation; absent means the translated name of its type. */
  readonly label?: string | null;
  /** Whether the student sees it; the teacher view can still draw a hidden one. */
  readonly visible: boolean;
  /** Persisted id of an informational relation, for editing or removing exactly that one. */
  readonly relationId?: string;
}

/**
 * Prerequisite relations from node and section rules, followed by informational node relations.
 * Missing or non-editable node endpoints are left out of the drawing.
 *
 * @param connections Legacy prerequisite edges, used for nodes without a rule tree.
 * @param relations Roadmap relations; stored `REQUIRES` ones are skipped, because prerequisites
 *   come only from the saved rules.
 * @returns Prerequisites first, then informational relations.
 */
export function editorRelationsOf(
  sections: readonly Section[],
  connections: readonly Connection[],
  relations: readonly RoadmapRelation[] = [],
): EditorRelation[] {
  const all = withSubsections(sections).flatMap(section => section.activities);
  const editable = new Map(all.filter(isEditableActivity).map(node => [node.id, node]));
  const units = new Map(withSubsections(sections).map(section => [section.id, section]));
  const valid = (ref: { kind: 'node' | 'section'; id: string }): boolean =>
    ref.kind === 'node' ? editable.has(ref.id) : units.has(ref.id);
  const relationOf = (
    source: string,
    target: string,
    sourceKind: 'node' | 'section',
    targetKind: 'node' | 'section',
  ): EditorRelation => ({
    key: `REQUIRES:${source}->${target}${sourceKind === 'node' && targetKind === 'node' ? '' : `:${sourceKind}->${targetKind}`}`,
    kind: 'requires',
    type: 'REQUIRES',
    sourceId: source,
    targetId: target,
    sourceKind,
    targetKind,
    visible: true,
  });
  const nodeRequirements = [...editable.values()].flatMap(owner =>
    ruleLeavesTyped(savedNodeRuleOf(owner, connections), 'node')
      .filter(valid)
      .map(ref => relationOf(ref.id, owner.id, ref.kind, 'node')),
  );
  const sectionRequirements = [...units.values()].flatMap(owner => {
    const refs = owner.rule
      ? ruleLeavesTyped(owner.rule, 'section')
      : (owner.prerequisiteSectionIds ?? []).map(id => ({ kind: 'section' as const, id }));
    return refs.filter(valid).map(ref => relationOf(ref.id, owner.id, ref.kind, 'section'));
  });
  const requires = [...nodeRequirements, ...sectionRequirements];
  // Node-to-node informational relations only; each keeps its own id in the key.
  const informational = relations
    .filter(
      relation =>
        relation.relationType !== 'REQUIRES' &&
        relation.element !== 'section' &&
        editable.has(relation.sourceId) &&
        editable.has(relation.targetId),
    )
    .map<EditorRelation>(relation => ({
      key: `${relation.relationType}:${relation.id}`,
      kind: 'info',
      type: relation.relationType,
      sourceId: relation.sourceId,
      targetId: relation.targetId,
      sourceKind: 'node',
      targetKind: 'node',
      label: relation.label,
      visible: relation.visible,
      relationId: relation.id,
    }));
  return [...requires, ...informational];
}

/** Presentation filter of the toolbar: it never edits a rule, a relation or its visibility. */
export type EditorRelationFilter = 'all' | 'requires' | 'info';

/**
 * Relations the toolbar lets through: those of the chosen kind (`all` keeps both) and, unless
 * `showHidden` is on, only those the student sees. It returns a new array and edits nothing.
 *
 * @param showHidden Whether relations hidden from the student are drawn too.
 */
export function visibleEditorRelations(
  relations: readonly EditorRelation[],
  filter: EditorRelationFilter,
  showHidden: boolean,
): EditorRelation[] {
  return relations.filter(
    relation => (filter === 'all' || relation.kind === filter) && (showHidden || relation.visible),
  );
}

/**
 * Directed pairs for a graph component without typed or parallel edges, such as the kit's
 * `GenericCurriculumGraph` that the learning map replaced: two relations between the same pair
 * collapse into one line here; the relation list keeps both.
 */
export function editorGraphEdgesOf(
  relations: readonly EditorRelation[],
): { from: string; to: string }[] {
  const seen = new Set<string>();
  return relations.flatMap(relation => {
    const pair = `${relation.sourceId}->${relation.targetId}`;
    if (seen.has(pair)) return [];
    seen.add(pair);
    return [{ from: relation.sourceId, to: relation.targetId }];
  });
}

/** Editable nodes indexed by id in display order. */
export function editorNodesByIdOf(nodes: readonly EditorNode[]): Map<string, EditorNode> {
  return new Map(nodes.map(node => [node.id, node]));
}

/** All saved activities indexed by id, including non-editable activities and subsections. */
export function editorActivitiesByIdOf(sections: readonly Section[]): Map<string, Activity> {
  return new Map(
    withSubsections(sections)
      .flatMap(section => section.activities)
      .map(activity => [activity.id, activity]),
  );
}

/** Canvas bands and their nodes, in unit and node display order. */
export function editorCanvasUnitsOf<TTheme extends object, TNode>(
  sections: readonly Section[],
  nodes: ReadonlyMap<string, EditorNode>,
  themeOf: (biome: Biome | undefined) => TTheme,
  nodeOf: (node: EditorNode) => TNode,
): ({
  id: string;
  name: string;
  parentId: string | null;
  depth: number;
  nodes: TNode[];
  countableNodeCount: number;
} & TTheme)[] {
  const hierarchy = new Map<string, { parentId: string | null; depth: number }>();
  const visit = (items: readonly Section[], parentId: string | null, depth: number): void => {
    for (const section of items) {
      if (hierarchy.has(section.id)) continue;
      hierarchy.set(section.id, { parentId, depth });
      visit(section.subsections ?? [], section.id, depth + 1);
    }
  };
  visit(sections, null, 0);
  return editorUnitsOf(sections).map(unit => ({
    id: unit.id,
    name: unit.name,
    ...hierarchy.get(unit.id)!,
    ...themeOf(unit.biome),
    countableNodeCount: unit.countableNodeCount,
    nodes: unit.nodeIds.flatMap(id => {
      const node = nodes.get(id);
      return node ? [nodeOf(node)] : [];
    }),
  }));
}

/** Canvas relations preserve parallel edges, labels and visibility. */
export function editorCanvasRelationsOf<TStyle>(
  relations: readonly EditorRelation[],
  styleOf: (relation: EditorRelation) => TStyle,
  labelOf: (relation: EditorRelation) => string,
  sentenceOf: (relation: EditorRelation) => string,
  hiddenLabelOf: (label: string) => string,
): {
  key: string;
  sourceId: string;
  targetId: string;
  sourceKind: 'node' | 'section';
  targetKind: 'node' | 'section';
  kind: EditorRelationKind;
  lineStyle: TStyle;
  directed: boolean;
  label: string;
  sentence: string;
  hidden: boolean;
}[] {
  return relations.map(relation => {
    const label = relation.label?.trim() ? relation.label : labelOf(relation);
    return {
      key: relation.key,
      sourceId: relation.sourceId,
      targetId: relation.targetId,
      sourceKind: relation.sourceKind ?? 'node',
      targetKind: relation.targetKind ?? 'node',
      kind: relation.kind,
      lineStyle: styleOf(relation),
      directed: relation.type !== 'RELATED_TO',
      label: relation.visible ? label : hiddenLabelOf(label),
      sentence: sentenceOf(relation),
      hidden: !relation.visible,
    };
  });
}

/** Relation rows involving the selected node, retaining the original order. */
export function editorOwnerRelationRowsOf<T extends { relation: EditorRelation }>(
  rows: readonly T[],
  id: string | null,
): T[] {
  return id ? rows.filter(row => row.relation.sourceId === id || row.relation.targetId === id) : [];
}
