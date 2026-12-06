import type { BackendBiome, BackendIconKey, BackendLivesPolicy } from './backend-roadmap.dto';

/** Values of the closed relation catalog as they travel on the wire (DEC-018). */
export type BackendRelationType =
  'requires' | 'recommends' | 'belongs_to' | 'part_of' | 'related_to';

/** Element a relation is stored for; the graph view only draws node-to-node edges. */
export type BackendRelationElement = 'node' | 'section';

/**
 * Node types the graph view can carry: the closed catalog of the roadmap, including the
 * boundary nodes the system creates per unit (HU-64). Unlike the roadmap DTO, which only
 * lists the five editable types.
 */
export type BackendGraphNodeType =
  'UNIT' | 'CONTENT' | 'THEORETICAL_CHALLENGE' | 'PRACTICAL_CHALLENGE' | 'EXAM' | 'START' | 'END';

/** One node to draw. `x`/`y` are null until the teacher moves it for the first time. */
export interface BackendGraphViewNode {
  id: string;
  sectionId: string;
  type: BackendGraphNodeType;
  name: string;
  sortOrder: number;
  mandatory: boolean;
  available: boolean;
  livesPolicy?: BackendLivesPolicy | null;
  iconKey?: BackendIconKey | null;
  x?: number | null;
  y?: number | null;
}

/** Unit that groups nodes in the graph, plus the biome the map paints. */
export interface BackendGraphViewSection {
  id: string;
  name: string;
  sortOrder: number;
  visible: boolean;
  biome?: BackendBiome | null;
}

/** One edge of the graph: any of the five catalog relations, `requires` first. */
export interface BackendGraphViewEdge {
  id: string;
  element?: BackendRelationElement;
  sourceId: string;
  targetId: string;
  relationType: BackendRelationType;
  label?: string | null;
  visible: boolean;
  affectsUnlock: boolean;
}

/** Everything that orders the drawing besides nodes and edges. */
export interface BackendGraphViewLayout {
  sections: BackendGraphViewSection[];
  hiddenTypes: BackendRelationType[];
}

/**
 * Body of `POST /roadmaps/{roadmapId}/relations` (`RelationDtos.RelationRequest`, T-65.5).
 *
 * The gateway's case converter turns it into `source_id` / `target_id` / `relation_type` on the
 * wire. Only the four informative types are accepted: `requires` comes from the node or unit rules
 * and the backend answers 400 `relation.requires-uses-rules`.
 */
export interface BackendTypedRelationRequest {
  sourceId: string;
  targetId: string;
  relationType: BackendRelationType;
  /** Own name of the edge; the backend caps it at 80 characters. */
  label?: string;
  /** Whether the student sees it; omitted means visible. */
  visible?: boolean;
}

/**
 * Body of `PATCH /roadmaps/{roadmapId}/relations/{relationId}`: only the fields the map can edit,
 * so a field left out keeps its value. `requires` is refused by the backend: it is a rule.
 */
export type BackendTypedRelationPatch = Partial<
  Pick<BackendTypedRelationRequest, 'relationType' | 'label' | 'visible'>
>;

/** `RelationDtos.RelationResponse`: one relation of the roadmap, of any of the five types. */
export interface BackendTypedRelationResponse {
  id: string;
  element?: BackendRelationElement;
  sourceId: string;
  targetId: string;
  relationType: BackendRelationType;
  label?: string | null;
  visible: boolean;
  /** True only for `requires` (HU-65 CA4). */
  affectsUnlock: boolean;
}

/**
 * `GET /roadmaps/{id}/graph` and `GET /courses/{courseId}/graph` (HT-18, T-18.5).
 *
 * The endpoint answers inside the standard `ApiResponse` envelope (`$.data`), and already filters
 * by commission and by role: the student view drops hidden relation types and units it cannot
 * see, while the teacher view carries them with their flags.
 */
export interface BackendGraphView {
  roadmapId: string;
  courseId: string;
  nodes: BackendGraphViewNode[];
  edges: BackendGraphViewEdge[];
  layout: BackendGraphViewLayout;
}
