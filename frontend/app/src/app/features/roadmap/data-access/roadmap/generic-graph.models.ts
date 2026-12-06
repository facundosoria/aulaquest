import type {
  Activity,
  CatalogRelationType,
  Connection,
  IconKey,
  LivesPolicy,
  NodeType,
  Section,
} from './roadmap.models';

export type { CatalogRelationType };

/** Line styles supported by GenericNodeGraph. */
export type GraphEdgeLineStyle = 'solid' | 'dashed' | 'dotted';

/** Visual variants supported by GenericNodeGraph for nodes and edges. */
export type GraphVisualVariant = 'default' | 'accent' | 'success' | 'danger' | 'muted';

/**
 * Node contract for GenericNodeGraph (UI Kit specification).
 */
export interface GenericGraphNode {
  id: string;
  label: string;
  x?: number | null;
  y?: number | null;
  groupId?: string | null;
  variant?: GraphVisualVariant;
  icon?: string;
  disabled?: boolean;
  /** Domain type of the node, when it comes from the roadmap contract. */
  type?: NodeType;
  /** Whether the roadmap marks the node as mandatory (shown as a badge, not a variant). */
  mandatory?: boolean;
  /** Whether the node can be started; false keeps it visible but muted. */
  available?: boolean;
  /** Position of the node inside its unit, as the backend keeps it. */
  sortOrder?: number;
  livesPolicy?: LivesPolicy;
  iconKey?: IconKey;
  /**
   * Start or end node the system creates per unit (HU-64). Absent `type` on purpose: the map
   * paints it as a boundary, not as an activity of the editable catalog.
   */
  boundary?: 'start' | 'end';
}

/**
 * Group contract for GenericNodeGraph (UI Kit specification).
 * Groups represent sections and subsections that contain nodes and can be collapsed.
 */
export interface GenericGraphGroup {
  id: string;
  label: string;
  parentId?: string | null;
  collapsed?: boolean;
  /** Whether the student sees the group; the teacher view carries hidden units too. */
  visible?: boolean;
  /** Position of the unit in the roadmap, for ordering the columns. */
  sortOrder?: number;
}

/**
 * Edge contract for GenericNodeGraph (UI Kit specification).
 * Represents catalog connections with label, lineStyle, direction, and variant.
 */
export interface GenericGraphEdge {
  id: string;
  source: string;
  target: string;
  label?: string;
  /** Own name the backend stored for the relation, without the type or the hidden suffix. */
  ownLabel?: string;
  lineStyle?: GraphEdgeLineStyle;
  directed?: boolean;
  variant?: GraphVisualVariant;
  relationType?: CatalogRelationType;
  /** Whether the edge is painted; the teacher view can carry hidden relations. */
  visible?: boolean;
  /** Whether the edge blocks the target until the source is done (only `requires`). */
  affectsUnlock?: boolean;
}

/**
 * A roadmap drawn as a graph: exactly what `GET /roadmaps/{id}/graph` answers, already resolved
 * for the role that asked (T-18.5). The map page never composes this from the section DTOs,
 * because that path loses the typed relations and the saved positions.
 */
export interface RoadmapGraphView {
  roadmapId: string;
  courseId: string;
  nodes: GenericGraphNode[];
  groups: GenericGraphGroup[];
  edges: GenericGraphEdge[];
  /** Relation types the student does not see; always empty in the teacher view. */
  hiddenTypes: CatalogRelationType[];
}

/** Wire value of each catalog relation, in snake_case like the rest of the API (DEC-018). */
export type CatalogRelationWireValue =
  'requires' | 'recommends' | 'belongs_to' | 'part_of' | 'related_to';

/** Catalog type to the value the backend serializes. */
export const CATALOG_TO_WIRE_RELATION: Record<CatalogRelationType, CatalogRelationWireValue> = {
  REQUIRES: 'requires',
  RECOMMENDS: 'recommends',
  BELONGS_TO: 'belongs_to',
  PART_OF: 'part_of',
  RELATED_TO: 'related_to',
};

/** Wire value of each catalog relation, as the backend serializes the enum (DEC-018). */
export const WIRE_TO_CATALOG_RELATION: Record<string, CatalogRelationType> = {
  requires: 'REQUIRES',
  recommends: 'RECOMMENDS',
  belongs_to: 'BELONGS_TO',
  part_of: 'PART_OF',
  related_to: 'RELATED_TO',
};

/**
 * Closed catalog the teacher chooses from when connecting two nodes or two units, `requires`
 * first. Anything outside it is refused by the front and by the backend.
 */
export const CREATEABLE_RELATION_TYPES: readonly CatalogRelationType[] = [
  'REQUIRES',
  'RECOMMENDS',
  'BELONGS_TO',
  'PART_OF',
  'RELATED_TO',
];

/** Type a new connection gets when the teacher does not pick another one. */
export const DEFAULT_RELATION_TYPE: CatalogRelationType = 'REQUIRES';

/** How each catalog relation is drawn: only `requires` blocks, so only it is a solid line. */
export const RELATION_LINE_STYLE: Record<CatalogRelationType, GraphEdgeLineStyle> = {
  REQUIRES: 'solid',
  RECOMMENDS: 'dashed',
  BELONGS_TO: 'dotted',
  PART_OF: 'dotted',
  RELATED_TO: 'dotted',
};

/**
 * Reads the catalog relation type the API sent. Returns undefined for a value the front does not
 * know yet, so the caller can decide whether to draw the edge without filtering it out.
 */
export function catalogRelationTypeOf(wireValue: string): CatalogRelationType | undefined {
  return WIRE_TO_CATALOG_RELATION[wireValue.toLowerCase()];
}

/** Whether a value read from the wire or a form belongs to the closed catalog (DEC-018). */
export function isCatalogRelationType(value: string): value is CatalogRelationType {
  return catalogRelationTypeOf(value) !== undefined;
}

/** Event payload emitted when a node has finished being dragged/moved. */
export interface GraphNodeMovedEvent {
  id: string;
  x: number;
  y: number;
}

/** Event payload emitted when an edge connection is requested between two nodes. */
export interface GraphEdgeCreateEvent {
  source: string;
  target: string;
  relationType?: CatalogRelationType;
}

/** Event payload emitted when a group is toggled (collapsed or expanded). */
export interface GraphGroupToggleEvent {
  id: string;
  collapsed: boolean;
}

/** Default translation keys for each catalog relation type. */
export const CATALOG_RELATION_LABEL_KEY: Record<CatalogRelationType, string> = {
  REQUIRES: 'courseMap.edgeTypes.REQUIRES',
  RECOMMENDS: 'courseMap.edgeTypes.RECOMMENDS',
  BELONGS_TO: 'courseMap.edgeTypes.BELONGS_TO',
  PART_OF: 'courseMap.edgeTypes.PART_OF',
  RELATED_TO: 'courseMap.edgeTypes.RELATED_TO',
};

/**
 * Maps course sections into GenericGraphGroup items.
 */
export function mapSectionsToGraphGroups(
  sections: readonly Section[],
  collapsedIds: readonly string[],
): GenericGraphGroup[] {
  const collapsedSet = new Set(collapsedIds);
  return sections.map(section => ({
    id: section.id,
    label: section.name,
    parentId: null,
    collapsed: collapsedSet.has(section.id),
  }));
}

/**
 * Resolves node visual variant based on activity status and type.
 */
export function resolveNodeVariant(
  activity: Activity,
  passedIds: readonly string[],
  visitedIds: readonly string[],
): GraphVisualVariant {
  if (passedIds.includes(activity.id)) return 'success';
  if (
    activity.available === false ||
    activity.challengePublished === false ||
    activity.challengeUnavailable
  )
    return 'muted';
  if (visitedIds.includes(activity.id)) return 'accent';
  if (activity.type === 'boss') return 'danger';
  return 'default';
}

/**
 * Maps course activities into GenericGraphNode items for GenericNodeGraph.
 */
export function mapActivitiesToGraphNodes(
  sections: readonly Section[],
  visitedIds: readonly string[],
  passedIds: readonly string[],
): GenericGraphNode[] {
  const nodes: GenericGraphNode[] = [];
  for (const section of sections) {
    for (const activity of section.activities) {
      nodes.push({
        id: activity.id,
        label: activity.name,
        groupId: section.id,
        x: null,
        y: null,
        variant: resolveNodeVariant(activity, passedIds, visitedIds),
        disabled: activity.available === false,
      });
    }
  }
  return nodes;
}

/**
 * Metadata for custom or backend-provided catalog edges.
 */
export interface CatalogEdgeMetadata {
  id: string;
  source: string;
  target: string;
  relationType: CatalogRelationType;
  label?: string | null;
  visible?: boolean;
}

/**
 * Maps roadmap connections and catalog edges into GenericGraphEdge items.
 */
export function mapConnectionsToGraphEdges(
  connections: readonly Connection[],
  customEdges?: readonly CatalogEdgeMetadata[],
  hiddenRelationTypes?: readonly CatalogRelationType[],
  translate?: (key: string) => string,
): GenericGraphEdge[] {
  const t = translate ?? ((k: string): string => k);
  const hiddenTypes = new Set(hiddenRelationTypes ?? []);
  const edges: GenericGraphEdge[] = [];

  // 1. Mandatory roadmap prerequisite connections (REQUIRES)
  for (const conn of connections) {
    const isHidden = hiddenTypes.has('REQUIRES');
    const defaultLabel = t(CATALOG_RELATION_LABEL_KEY.REQUIRES);
    const label = isHidden ? `${defaultLabel} (${t('courseMap.hiddenEdge')})` : defaultLabel;
    edges.push({
      id: conn.id,
      source: conn.nodeOriginId,
      target: conn.nodeDestinationId,
      label,
      lineStyle: 'solid',
      directed: true,
      variant: isHidden ? 'muted' : 'default',
      relationType: 'REQUIRES',
    });
  }

  // 2. Custom or catalog edges (RECOMMENDS, BELONGS_TO, PART_OF, RELATED_TO)
  if (customEdges) {
    for (const edge of customEdges) {
      const isHidden = edge.visible === false || hiddenTypes.has(edge.relationType);
      const defaultLabel = t(CATALOG_RELATION_LABEL_KEY[edge.relationType]);
      const baseLabel = edge.label ?? defaultLabel;
      const displayLabel = isHidden ? `${baseLabel} (${t('courseMap.hiddenEdge')})` : baseLabel;

      let lineStyle: GraphEdgeLineStyle = 'dotted';
      if (edge.relationType === 'REQUIRES') lineStyle = 'solid';
      else if (edge.relationType === 'RECOMMENDS') lineStyle = 'dashed';

      const directed = edge.relationType !== 'RELATED_TO';

      edges.push({
        id: edge.id,
        source: edge.source,
        target: edge.target,
        label: displayLabel,
        lineStyle,
        directed,
        variant: isHidden ? 'muted' : 'default',
        relationType: edge.relationType,
      });
    }
  }

  return edges;
}

/**
 * One existing link between two pieces of the roadmap: a prerequisite (`requires`, the default
 * when no type is given) or a typed relation of the catalog.
 */
export interface GraphConnectionLink {
  nodeOriginId: string;
  nodeDestinationId: string;
  relationType?: CatalogRelationType;
}

/** Type of a link, where a plain roadmap prerequisite is a `requires` (HU-65). */
function relationTypeOf(link: GraphConnectionLink): CatalogRelationType {
  return link.relationType ?? DEFAULT_RELATION_TYPE;
}

/**
 * Whether adding `sourceId -> targetId` as a `requires` would close a cycle: it does exactly when
 * the destination already reaches the source through other `requires` links.
 */
export function closesRequiresCycle(
  sourceId: string,
  targetId: string,
  connections: readonly GraphConnectionLink[],
): boolean {
  const visited = new Set<string>();
  const queue = [targetId];

  while (queue.length > 0) {
    const current = queue.shift()!;
    if (current === sourceId) return true;
    if (visited.has(current)) continue;
    visited.add(current);
    for (const connection of connections) {
      if (relationTypeOf(connection) !== 'REQUIRES') continue;
      if (connection.nodeOriginId === current) queue.push(connection.nodeDestinationId);
    }
  }

  return false;
}

/**
 * Validates whether a connection of the given catalog type can be established between source and
 * target: both must exist, be of the same level, not be the same node, not repeat the same typed
 * relation, and — only for `requires`, the one that blocks — not close a cycle. A different type
 * between an already related pair is allowed, as the backend stores one row per type.
 */
export function validateGraphConnection(
  sourceId: string,
  targetId: string,
  nodes: readonly { id: string; groupId?: string | null; kind?: string }[],
  connections: readonly GraphConnectionLink[],
  relationType: CatalogRelationType = DEFAULT_RELATION_TYPE,
): boolean {
  if (!sourceId || !targetId || sourceId === targetId) return false;

  const src = nodes.find(n => n.id === sourceId);
  const dst = nodes.find(n => n.id === targetId);
  if (!src || !dst) return false;

  // Same level check: if kind is provided, both must match
  if (src.kind && dst.kind && src.kind !== dst.kind) return false;

  // Duplicate check: the same typed relation twice is refused; another type is a new edge.
  if (
    connections.some(
      c =>
        c.nodeOriginId === sourceId &&
        c.nodeDestinationId === targetId &&
        relationTypeOf(c) === relationType,
    )
  ) {
    return false;
  }

  // Only `requires` blocks the target, so only it can close a cycle (HU-65 CA4).
  if (relationType !== 'REQUIRES') return true;
  return !closesRequiresCycle(sourceId, targetId, connections);
}
