import type { NodeType, RoadmapRelation } from '../roadmap/roadmap.models';
import {
  CATALOG_RELATION_LABEL_KEY,
  type CatalogRelationType,
  catalogRelationTypeOf,
  type GenericGraphEdge,
  type GenericGraphGroup,
  type GenericGraphNode,
  type GraphVisualVariant,
  RELATION_LINE_STYLE,
  type RoadmapGraphView,
} from '../roadmap/generic-graph.models';
import type {
  BackendGraphView,
  BackendGraphViewEdge,
  BackendGraphViewNode,
  BackendGraphNodeType,
  BackendRelationType,
  BackendTypedRelationResponse,
} from './backend-graph-view.dto';
import { backendIconKeyToFront } from './roadmap-mapper';

/** Editable node types, mapped to the domain catalog. START/END are boundaries, not activities. */
const GRAPH_NODE_TYPE_TO_FRONT: Partial<Record<BackendGraphNodeType, NodeType>> = {
  UNIT: 'milestone',
  CONTENT: 'theory',
  THEORETICAL_CHALLENGE: 'theoretical-challenge',
  PRACTICAL_CHALLENGE: 'practical-challenge',
  EXAM: 'boss',
};

/** Boundary node type to the marker the map paints; the editable catalog has no entry for them. */
const BOUNDARY_NODE_TYPE: Partial<Record<BackendGraphNodeType, 'start' | 'end'>> = {
  START: 'start',
  END: 'end',
};

/**
 * Reads `GET /roadmaps/{id}/graph` into the contract `GenericNodeGraph` consumes (T-18.5).
 *
 * The backend already resolved the role: it filtered the nodes and the relation types the caller
 * cannot see, and it sent the saved position of every node (`x`/`y`, null when never moved). This
 * mapper only translates names, wire values and the shared visual defaults; it never decides
 * visibility on its own.
 *
 * @param dto graph view as the API answered it.
 * @param translate translator for the relation labels; without it the edge keeps the label the
 *   API sent, or its catalog key.
 */
export function backendGraphViewToRoadmapGraphView(
  dto: BackendGraphView,
  translate?: (key: string) => string,
): RoadmapGraphView {
  const t = translate ?? ((key: string): string => key);
  const hiddenTypes = mapHiddenTypes(dto.layout?.hiddenTypes);
  const hiddenSet = new Set(hiddenTypes);

  return {
    roadmapId: dto.roadmapId,
    courseId: dto.courseId,
    nodes: (dto.nodes ?? []).map(node => toGraphNode(node)),
    groups: (dto.layout?.sections ?? []).map((section): GenericGraphGroup => ({
      id: section.id,
      label: section.name,
      parentId: null,
      collapsed: false,
      visible: section.visible,
      sortOrder: section.sortOrder,
    })),
    edges: (dto.edges ?? []).map(edge => toGraphEdge(edge, hiddenSet, t)),
    hiddenTypes,
  };
}

function toGraphNode(node: BackendGraphViewNode): GenericGraphNode {
  const type = GRAPH_NODE_TYPE_TO_FRONT[node.type];
  const boundary = BOUNDARY_NODE_TYPE[node.type];
  const graphNode: GenericGraphNode = {
    id: node.id,
    label: node.name,
    groupId: node.sectionId,
    // A saved position is the only source of layout: null tells the map to place the node itself.
    x: node.x ?? null,
    y: node.y ?? null,
    variant: node.available ? 'default' : 'muted',
    disabled: !node.available,
    mandatory: node.mandatory,
    available: node.available,
    sortOrder: node.sortOrder,
    iconKey: backendIconKeyToFront(node.iconKey ?? undefined),
  };
  if (type) graphNode.type = type;
  if (node.livesPolicy) graphNode.livesPolicy = node.livesPolicy;
  if (boundary) graphNode.boundary = boundary;
  return graphNode;
}

function toGraphEdge(
  edge: BackendGraphViewEdge,
  hiddenTypes: ReadonlySet<CatalogRelationType>,
  translate: (key: string) => string,
): GenericGraphEdge {
  const relationType = catalogRelationTypeOf(edge.relationType);
  const isHidden = !edge.visible || (relationType !== undefined && hiddenTypes.has(relationType));
  const baseLabel =
    edge.label ??
    (relationType ? translate(CATALOG_RELATION_LABEL_KEY[relationType]) : edge.relationType);
  const variant: GraphVisualVariant = isHidden ? 'muted' : 'default';

  const graphEdge: GenericGraphEdge = {
    id: edge.id,
    source: edge.sourceId,
    target: edge.targetId,
    label: isHidden ? `${baseLabel} (${translate('courseMap.hiddenEdge')})` : baseLabel,
    lineStyle: relationType ? RELATION_LINE_STYLE[relationType] : 'solid',
    directed: relationType !== 'RELATED_TO',
    variant,
    visible: edge.visible,
    affectsUnlock: edge.affectsUnlock,
  };
  if (edge.label) graphEdge.ownLabel = edge.label;
  if (relationType) graphEdge.relationType = relationType;
  return graphEdge;
}

function mapHiddenTypes(types: readonly BackendRelationType[] | undefined): CatalogRelationType[] {
  const result: CatalogRelationType[] = [];
  for (const type of types ?? []) {
    const catalogType = catalogRelationTypeOf(type);
    if (catalogType && !result.includes(catalogType)) result.push(catalogType);
  }
  return result;
}

/**
 * Reads one relation of `POST /roadmaps/{roadmapId}/relations` into the domain contract.
 *
 * @param dto relation as the API answered it.
 * @returns the relation, or null for a type the front does not know: the caller turns that into
 *   `relation.type-unknown` instead of guessing a catalog entry.
 */
export function backendRelationToRoadmapRelation(
  dto: BackendTypedRelationResponse,
): RoadmapRelation | null {
  const relationType = catalogRelationTypeOf(dto.relationType);
  if (!relationType) return null;
  return {
    id: dto.id,
    sourceId: dto.sourceId,
    targetId: dto.targetId,
    relationType,
    label: dto.label ?? null,
    visible: dto.visible,
    affectsUnlock: dto.affectsUnlock,
    ...(dto.element ? { element: dto.element } : {}),
  };
}
