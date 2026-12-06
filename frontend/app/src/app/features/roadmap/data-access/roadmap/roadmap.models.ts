// Graph and progress types — mirror of the contract (docs/openapi/ms-roadmap.yaml)
// but only with what the mock needs in Phases 0-2. The Phase 3 `HttpRoadmapAdapter`
// will generate its own from the OpenAPI.

import { Biome } from './biomes';

export type NodeStatus = 'locked' | 'enabled' | 'completed' | 'failed';
// 'theory' is reading material (PDF/video/PPT via external link, see `resourceUrl` in
// `Activity`), without evaluation or XP — meant to be the first node of the section,
// before the challenge that evaluates that content. The rest are evaluated challenges, either
// theoretical or practical (the modality is in the type itself, as in the real contract — see
// docs/openapi/ms-roadmap.yaml, Nodo.tipo). `boss` and `milestone` remain separate types
// (not selectable from the editor for now).
export type NodeType =
  'theory' | 'theoretical-challenge' | 'practical-challenge' | 'boss' | 'milestone';

/** Runtime values of {@link NodeType}, for validating untrusted data. */
export const NODE_TYPES = [
  'theory',
  'theoretical-challenge',
  'practical-challenge',
  'boss',
  'milestone',
] as const satisfies readonly NodeType[];

// Boundary the system creates at each end of a unit (HU-64, backend `NodeType.START`/`END`). It is
// deliberately NOT a `NodeType`: that catalog is the editable one the wizard, the editor and the XP
// rules work with, and a boundary is none of those things.
export type NodeBoundary = 'start' | 'end';

// Effects of an item a challenge lets the student use (Motor's AllowedItemEffect). Life items are
// absent on purpose: they are consumables used outside the attempt.
export type ItemEffect = 'ABSORB_FAILURE' | 'XP_MULTIPLIER' | 'COIN_MULTIPLIER';

/**
 * Assistant an AI-enabled node may ask for (backend `ai_roles`): the tutor that guides the
 * student during the attempt, the corrector that grades the submission, or both. A node that
 * sets none inherits the challenge's own.
 */
export type AiRole = 'TUTOR' | 'CORRECTOR';

/** Every assistant a node can ask for, in display order. */
export const AI_ROLES: readonly AiRole[] = ['TUTOR', 'CORRECTOR'];

/**
 * How the AI helps on a node that uses it (backend `ai_mode`): the Socratic tutor, or the agent
 * (AI assistant in the IDE) that works at one of the {@link AgentLevel}s.
 */
export type AiMode = 'TUTOR' | 'AGENT';

/** Every AI mode a docent can choose, in display order. */
export const AI_MODES: readonly AiMode[] = ['TUTOR', 'AGENT'];

/**
 * How far an agent goes (backend `agent_level`): `ASSISTED` answers questions with code (the IDE assistant
 * chat), `AGENTIC` edits files.
 */
export type AgentLevel = 'ASSISTED' | 'AGENTIC';

/** Every agent level a docent can choose, in display order. */
export const AGENT_LEVELS: readonly AgentLevel[] = ['ASSISTED', 'AGENTIC'];

/** Narrows an untrusted value to an {@link AiMode}. */
export function isAiMode(value: unknown): value is AiMode {
  return value === 'TUTOR' || value === 'AGENT';
}

/** Narrows an untrusted value to an {@link AgentLevel}. */
export function isAgentLevel(value: unknown): value is AgentLevel {
  return value === 'ASSISTED' || value === 'AGENTIC';
}

/** The mode half of the node AI setting, as `PATCH /nodes/{id}/ai` carries it. */
export interface NodeAiMode {
  /** `null` when the node does not use the AI or inherits the decision. */
  readonly aiMode: AiMode | null;
  /** Only with the `AGENT` mode; `null` otherwise. */
  readonly agentLevel: AgentLevel | null;
}

/** Runtime values of {@link ItemEffect}, for validating untrusted data. */
export const ITEM_EFFECTS = [
  'ABSORB_FAILURE',
  'XP_MULTIPLIER',
  'COIN_MULTIPLIER',
] as const satisfies readonly ItemEffect[];

/** Lives policy of a challenge node (mirror of the backend's LivesPolicy, T-15.4). */
export type LivesPolicy = 'STANDARD' | 'RECOVERY' | 'LLM';

/** Runtime values of {@link LivesPolicy}, for validating untrusted data. */
export const LIVES_POLICIES = [
  'STANDARD',
  'RECOVERY',
  'LLM',
] as const satisfies readonly LivesPolicy[];

// Closed catalog of icons a challenge can show (HU-43, P-15): same keys as GENERIC_ICONS
// (ui/badge-icons/generic-icons.ts) — kept as plain strings here so this data-access layer
// does not depend on that UI registry; roadmap-mapper.ts maps to/from the backend's IconKey.
export type IconKey =
  | 'generic_star'
  | 'generic_gem'
  | 'generic_sword'
  | 'generic_book'
  | 'generic_lightning'
  | 'generic_medal'
  | 'generic_key'
  | 'generic_skull';

/** Runtime values of {@link IconKey}, for validating untrusted data. */
export const ICON_KEYS = [
  'generic_star',
  'generic_gem',
  'generic_sword',
  'generic_book',
  'generic_lightning',
  'generic_medal',
  'generic_key',
  'generic_skull',
] as const satisfies readonly IconKey[];

// Type of external resource the teacher uploads for a 'theory' node — the project has no
// file-upload backend, so the "content" is always a link (YouTube,
// Google Drive, OneDrive, etc.), never a file of its own.
export type ResourceTheoryType = 'pdf' | 'video' | 'ppt';

// PAR-01: the difficulty key configured for the cohort (easy, medium, hard or a custom key).
// The effective XP comes from the course parameters endpoint; this fallback keeps the editor
// usable while it loads or when the endpoint is unavailable.
export type Difficulty = string;
/** Base PAR-01 keys accepted by the Motor. */
export const BASE_DIFFICULTIES = ['easy', 'medium', 'hard'] as const;
export const FALLBACK_XP_BY_DIFFICULTY: Record<string, number> = {
  easy: 100,
  medium: 250,
  hard: 500,
};

// Description the student sees on the map when the teacher leaves the field empty — the
// editor shows it as a placeholder so they know what will come out if they do not write their own.
export function defaultDescription(type: NodeType): string {
  switch (type) {
    case 'theory':
      return 'Revisá el material antes de encarar el desafío de la unidad.';
    case 'theoretical-challenge':
      return 'Respondé las preguntas para demostrar que entendiste los conceptos de la unidad.';
    case 'practical-challenge':
      return 'Resolvé el ejercicio aplicando lo aprendido en la unidad.';
    case 'boss':
      return 'Superá el desafío final de la unidad.';
    default:
      return 'Contenido de la unidad.';
  }
}

// Icon the student's journey views show when the teacher did not pick one for the node
// (HU-43, T-43.4, CA4) — one per NodeType, picked for thematic fit with the icon shapes in
// icon-3d-geometries.ts.
export function defaultIconKeyOf(type: NodeType): IconKey {
  switch (type) {
    case 'theory':
      return 'generic_book';
    case 'theoretical-challenge':
      return 'generic_gem';
    case 'practical-challenge':
      return 'generic_sword';
    case 'boss':
      return 'generic_skull';
    case 'milestone':
      return 'generic_medal';
    default:
      return 'generic_star';
  }
}

/** Authoritative create identity and its owner/order; older adapters can omit the order. */
export interface CreatedActivity {
  id: string;
  sectionId: string;
  sortOrder: number | undefined;
  activity: Activity;
}

export interface Activity {
  id: string;
  /** Owner returned by newer node responses; older servers omit it. */
  sectionId?: string;
  name: string;
  // Editable type of the node. Absent on a boundary node (`boundary`): a start/end is not an
  // activity of the catalog, so it carries no type to edit, evaluate or award XP for.
  type?: NodeType;
  isMandatory: boolean;
  // Attempts the Motor allows for this node's challenge (backend `allowed_retries`). Absent means
  // the node sets no override and the Motor applies its own default (P-23): it is not "zero".
  allowedRetries?: number;
  challengeId?: string;
  description?: string;
  // Evaluated and awards XP (every type except 'milestone' and 'theory').
  difficulty?: Difficulty;
  // Only for type 'theory': external link to the material (PDF/video/PPT) and its type, to
  // know how to show it to the student.
  resourceUrl?: string;
  resourceType?: ResourceTheoryType;
  // Position of the node in the teacher's graphic editor (05-design-system.md §5/§6). The
  // adapter assigns it a non-overlapping default on creation; the teacher relocates it by dragging.
  positionX: number;
  positionY: number;
  // Order of the node inside its unit as the backend keeps it (1-based, may have gaps after a
  // delete). Absent on sections saved before this field: read it through `sortOrderOf()`.
  sortOrder?: number;
  // How the node combines its prerequisites (HU-13): 'AND' needs all of them, 'OR' any one.
  // Optional so nodes saved before this field keep working: read it through
  // `prerequisiteModeOf()`, which treats absent as 'AND' (backend default).
  prerequisiteMode?: PrerequisiteMode;
  // The same rule as a tree (HU-59), as the backend reads it: a flat rule comes as a one-level
  // group. Absent when the node has no rules.
  rule?: RuleGroup;
  // Lives policy (mirror of the backend's `livesPolicy`, T-15.4). Absent means STANDARD.
  livesPolicy?: LivesPolicy;
  // Visible but not startable when false (backend T-01.4). Absent means available.
  available?: boolean;
  // Effects of the items the challenge lets the student use. Absent means no override (the Motor
  // decides with the challenge's own settings); an empty list means none.
  allowedItemEffects?: ItemEffect[] | null;
  // The Motor archived its challenge (T-32.1, HU-01 CA8): the backend turned the node off and the
  // teacher has to pick another challenge and turn it on again (T-32.2). Absent means false.
  challengeUnavailable?: boolean;
  // False while the node's challenge is still a draft: the teacher's switch can be on, the node waits
  // for the publication. Absent means published.
  challengePublished?: boolean;
  // Icon chosen by the teacher (HU-43); absent means the map's default icon by node type.
  iconKey?: IconKey;
  // Visual biome key for the 3D world (T-41.2, owned by the backend, stored verbatim).
  biome?: Biome;
  // Availability window of the node, as the backend keeps it: ISO-8601 instants normalized to UTC
  // (the editor works with them verbatim, it never re-parses the date). Absent means no bound.
  availableFrom?: string;
  availableUntil?: string;
  // Time limit of the node's challenge in minutes (backend `time_limit_minutes`); absent means none.
  timeLimitMinutes?: number | null;
  // Whether the node uses the platform AI (backend `uses_ai`). Absent means the node sets no
  // override: the challenge's own setting decides, and the course can still forbid it.
  usesAi?: boolean;
  // How the AI helps when the node uses it (backend `ai_mode` / `agent_level`). A node that uses
  // the AI and has no mode yet (saved before the levels existed) reads as the tutor.
  aiMode?: AiMode;
  agentLevel?: AgentLevel;
  // Assistants of the node (backend `ai_roles`). Absent means no override (the challenge's own);
  // an empty list means none.
  aiRoles?: AiRole[];
  // Read only: a student already started an attempt, so the node's AI options can no longer
  // change (backend `ai_locked`). Absent means unlocked.
  aiLocked?: boolean;
  // Only for type 'theory': Courses material linked to the node (HU-04). Absent means none.
  contentId?: string;
  // Start or end node the system creates per unit (HU-64), with no `type`. It is never created,
  // moved, deleted or connected here; only its name and its text (`description`) are the teacher's.
  // Absent on every editable node.
  boundary?: NodeBoundary;
}

/** Whether a node is a start/end boundary the system owns (HU-64), never an editable activity. */
export function isBoundaryNode(node: Pick<Activity, 'boundary'>): boolean {
  return node.boundary === 'start' || node.boundary === 'end';
}

/** What the teacher may change of a start or end node (HU-64): its name and its text. */
export interface BoundaryText {
  readonly name: string;
  /** Empty clears it: the screens then show their own guide text. */
  readonly description: string;
}

/** Start and end nodes of a unit (HU-64), by boundary; a zone has none of its own. */
export function unitBoundariesOf(
  section: Pick<Section, 'activities'>,
): Partial<Record<NodeBoundary, Activity>> {
  const found: Partial<Record<NodeBoundary, Activity>> = {};
  for (const activity of section.activities) {
    if (activity.boundary && !found[activity.boundary]) found[activity.boundary] = activity;
  }
  return found;
}

/**
 * An activity the front can draw, edit and evaluate: it is not a boundary and it always carries
 * its catalog type. Every screen that lists, types or indexes nodes works on this shape, so a
 * boundary cannot reach it.
 */
export type EditableActivity = Activity & { type: NodeType };

/** Narrows an activity to one the front may draw or edit; a boundary (or an untyped node) is not. */
export function isEditableActivity(node: Activity): node is EditableActivity {
  return !isBoundaryNode(node) && node.type !== undefined;
}

/** Nodes teachers and students count as learning objectives; life-recovery nodes are a utility. */
export function isCountableActivity(node: Activity): boolean {
  return isEditableActivity(node) && node.livesPolicy !== 'RECOVERY';
}

/**
 * Student completion metric, same rule as the backend's `completion_countable` (roadmap #478):
 * boundaries never count and a recovery utility counts only while the enrollment has a recovery
 * pending, whatever its status, so progress and health totals agree.
 */
export function isCountableStudentActivity(
  node: Pick<Activity, 'boundary' | 'livesPolicy'>,
  recoveryPending: boolean | null | undefined,
): boolean {
  if (isBoundaryNode(node)) return false;
  if (node.livesPolicy !== 'RECOVERY') return true;
  return recoveryPending === true;
}

/** A Courses file a content node can be linked to (HU-04). */
export interface LinkableMaterial {
  contentId: string;
  title: string;
}

/**
 * Linkable materials of one unit. `matched` is false when the unit could not be paired with a
 * Courses section (it is not synced with Courses), so there is nothing to offer for it.
 */
export interface SectionMaterials {
  matched: boolean;
  materials: LinkableMaterial[];
}

/**
 * A unit or subsection whose materials are read (HU-58): its Courses id when the backend links
 * it, and its parent, since only a unit may be paired by name.
 */
export type MaterialSection = Pick<Section, 'id' | 'name' | 'courseSectionId' | 'parentSectionId'>;

/**
 * What the editor can offer to link to the content nodes of one unit (HU-04, T-04.3):
 * `loading` and `error` while Courses is being read or did not answer, `unmatched` when the unit
 * has no Courses section, and `ready` with the files of the unit (possibly none).
 */
export interface MaterialChoices {
  status: 'loading' | 'error' | 'unmatched' | 'ready';
  materials: LinkableMaterial[];
}

/**
 * Sync of the units with Courses, as the editor shows it (HU-37, T-37.2). `error` carries what
 * to tell the teacher and whether asking again can help: Courses being down can, an archived
 * course cannot.
 */
export type SectionSyncState =
  { status: 'idle' | 'syncing' } | { status: 'error'; message: string; retryable: boolean };

/** How a caller asks for a sync of the units with Courses (`RoadmapStore.syncSections`). */
export interface SectionSyncOptions {
  /** No success toast, and a 404 (nothing to sync) is not an error. */
  quiet?: boolean;
  /** Sync even while a non-primary roadmap is open; that roadmap is re-read afterwards. */
  includeSecondary?: boolean;
  onOk?: () => void;
  onError?: () => void;
}

/**
 * Unit a sync with Courses took out of the roadmap while it still had nodes (HU-37, T-37.3): its
 * section was retired in Courses (HU-17). A unit without nodes leaves without a notice.
 */
export interface RetiredUnit {
  id: string;
  name: string;
  nodeCount: number;
}

/**
 * `code` of the error a port raises when a content node was saved but its material could not be
 * linked or unlinked (HU-04): the two travel on separate endpoints, so the node is already
 * stored when this fails.
 */
export const CONTENT_LINK_FAILED = 'node.content-link-failed';

/** Mirror of the backend's PrerequisiteMode: all prerequisites (AND) or any one of them (OR). */
export type PrerequisiteMode = 'AND' | 'OR';

/** Mode a node applies to its prerequisites; nodes saved without one use 'AND' (backend default). */
export function prerequisiteModeOf(node: Pick<Activity, 'prerequisiteMode'>): PrerequisiteMode {
  return node.prerequisiteMode ?? 'AND';
}

/** Order of a node: its `sortOrder` when known, else its 1-based position in the list. */
export function sortOrderOf(node: Pick<Activity, 'sortOrder'>, index: number): number {
  return node.sortOrder ?? index + 1;
}

/** A node a rule requires: a leaf of the rule tree (HU-59). */
export interface RuleLeaf {
  elementId: string;
  /**
   * Kind of element the leaf names, when it is not the one of the rule's owner. A section as a
   * prerequisite of a node has to travel typed: the backend inherits the owner's type otherwise.
   */
  elementType?: 'NODE' | 'SECTION';
}

/** Operands combined with AND (all of them) or OR (any one); operands may be groups. */
export interface RuleGroup {
  op: PrerequisiteMode;
  operands: RuleNode[];
  /** Experience the student also needs (HU-58), only in the root group of a unit rule. */
  minXp?: number;
}

/** A rule tree as the backend sends and receives it: leaves are nodes, groups combine them. */
export type RuleNode = RuleLeaf | RuleGroup;

/**
 * Payload that saves the unlock rules of a node: the flat body (mode plus prerequisites) or the
 * tree when it needs one. An empty list with no tree clears the rules.
 */
export interface RuleSaveRequest {
  mode: PrerequisiteMode;
  prerequisiteIds: string[];
  /** Only when the rule has groups or a minimum XP a flat list would lose. */
  rule?: RuleGroup;
}

/** Effective unlock rules of a node after saving — mirror of the backend's RulesResponse. */
export interface NodeRules {
  nodeId: string;
  mode: PrerequisiteMode;
  prerequisiteNodeIds: string[];
  /** The rule as a tree; absent when the backend did not send it. */
  rule?: RuleGroup;
}

/** A course-cohort that has a roadmap, as listed for the teacher and the student. */
export interface CourseSummary {
  courseCohortId: string;
  name: string;
}

/** A course with the size of its roadmap, for the teacher home and the student's "my courses". */
export interface CourseOverview extends CourseSummary {
  sections: number;
  nodes: number;
  /** Biome of the first section, for the course cover; absent when it has no sections. */
  firstBiome?: Biome;
  /** The roadmap could not be read (not a 404): `sections` and `nodes` are unknown, not zero. */
  loadFailed?: boolean;
}

/** Creation/edition of an activity from the teacher's editor (Phase 2). */
export interface NewActivity {
  /** Item effects are persisted after creation through their dedicated endpoint. */
  allowedItemEffects?: ItemEffect[] | null;
  /** Assistants of the node; null gives the challenge's own back, [] allows none. */
  aiRoles?: AiRole[] | null;
  name: string;
  type: NodeType;
  isMandatory: boolean;
  // Attempts the challenge allows (backend `allowed_retries`). Absent sends no override, so the
  // Motor keeps deciding (P-23); it is not the same as zero attempts.
  allowedRetries?: number | null;
  description?: string;
  difficulty?: Difficulty;
  resourceUrl?: string;
  resourceType?: ResourceTheoryType;
  // Required by the backend for challenge types (theoretical/practical); it validates it
  // against the Motor catalog, degrading gracefully if Motor is unreachable.
  challengeId?: string;
  // Lives policy for challenge nodes (T-15.4, T-41.1). Absent means keep/standard.
  livesPolicy?: LivesPolicy;
  // Visible but not startable when false (T-41.3, backend T-01.4). Absent means keep/available.
  available?: boolean;
  // Icon chosen by the teacher (HU-43, T-43.3). Absent means keep/default.
  iconKey?: IconKey;
  // Editor position and visual biome (T-41.2, owned by the backend). Absent means keep/default.
  positionX?: number;
  positionY?: number;
  biome?: Biome;
  // Availability window of the node, ISO-8601 instants (the backend normalizes them to UTC).
  // Absent on a create leaves the node without a bound; the editor has no field for them yet.
  availableFrom?: string;
  availableUntil?: string;
  // Time limit of the node's challenge in minutes (backend `time_limit_minutes`). Absent means none.
  timeLimitMinutes?: number | null;
  /**
   * Edit only, never sent on the wire: this save edits the availability window and the challenge
   * limits as a whole, so the port has to replace the node (PUT) instead of patching it (PATCH).
   * A partial update cannot empty a bound or a limit, and omitting one under the full contract is
   * exactly what clearing it means. The dialog sets it when the teacher changed or emptied them.
   */
  replaceBoundaries?: boolean;
  /**
   * Whether the node uses the platform AI (backend `uses_ai`). It travels on its own endpoint, not
   * in the node body: `null` gives the decision back to the challenge, absent leaves it as it is.
   */
  usesAi?: boolean | null;
  /**
   * How the AI helps (`ai_mode` / `agent_level`), saved together with `usesAi` on the same
   * endpoint. Required with `usesAi: true`; `null` or absent otherwise.
   */
  aiMode?: AiMode | null;
  agentLevel?: AgentLevel | null;
  // Courses material to link to a 'theory' node (HU-04, T-04.3): null unlinks, absent keeps it.
  contentId?: string | null;
}

export interface Section {
  id: string;
  name: string;
  xpThreshold: number;
  order: number;
  activities: Activity[];
  // Hidden for the student (mirror of Courses). Absent means visible; false keeps the
  // unit and its nodes in the editor, marked as hidden, instead of reading as given up.
  visible?: boolean;
  // Visual setting (2D map and 3D world). Optional: sections created before this
  // field fall back to the theme by a name/order heuristic (see section-map.ts).
  biome?: Biome;
  // Unit rules: the units the student has to complete (every mandatory node passed)
  // before entering this one. Absent or empty means open; absent mode is 'AND'.
  prerequisiteMode?: PrerequisiteMode;
  prerequisiteSectionIds?: string[];
  // The same rule as a tree, only when it says more than mode + units: a minimum XP (HU-58).
  // Absent for no rule or a flat one, which is read from the two fields above.
  rule?: RuleGroup;
  // Availability window of the unit, ISO-8601 instants as the backend normalizes them to UTC.
  // Absent means the unit has no bound.
  availableFrom?: string;
  availableUntil?: string;
  // Subsections of the section (HU-58), nested as the backend sends them: a subsection may
  // have its own, like in Courses. Absent when it has none.
  subsections?: Section[];
  // Section that holds this subsection (HU-58); absent on a unit.
  parentSectionId?: string;
  // Courses section it mirrors (HU-36, HU-58): Courses manages its name and its removal. Absent
  // when the section is the roadmap's own.
  courseSectionId?: string;
}

/**
 * The units and, after each one, its subsections at any depth (HU-58): every section that can hold
 * nodes, each zone before its own zones.
 */
export function withSubsections(sections: readonly Section[]): Section[] {
  return sections.flatMap(section => [section, ...withSubsections(section.subsections ?? [])]);
}

/** Activities of units and zones, in section order and then activity order. */
export function activitiesOf(sections: readonly Section[]): Activity[] {
  return withSubsections(sections).flatMap(section => section.activities);
}

/** Learning objectives in a roadmap, excluding system boundaries and recovery utilities. */
export function countableActivityCountOf(sections: readonly Section[]): number {
  return activitiesOf(sections).filter(isCountableActivity).length;
}

/**
 * Nodes and units, zones included, whose rule asks for a minimum XP above zero (HU-58). A rule
 * with only XP draws no arrow, so the prerequisites count adds these to the connections.
 */
export function minXpRuleCountOf(sections: readonly Section[]): number {
  const asksXp = (owner: { rule?: RuleGroup }): boolean => (owner.rule?.minXp ?? 0) > 0;
  return (
    withSubsections(sections).filter(asksXp).length + activitiesOf(sections).filter(asksXp).length
  );
}

/** Zones (direct subsections) of a section in their order among siblings (HU-58). */
export function zonesOf(section: Section): Section[] {
  return [...(section.subsections ?? [])].sort((a, b) => a.order - b.order);
}

/**
 * A section with the nodes of all its zones at any depth (HU-58): its own nodes first, then each
 * zone's in order. A section is complete only with every zone inside it, so its counts and its
 * completion use these. A section without zones comes back as is.
 */
export function unitWithZoneNodes(section: Section): Section {
  const zones = zonesOf(section);
  if (zones.length === 0) return section;
  return {
    ...section,
    activities: [
      ...section.activities,
      ...zones.flatMap(zone => unitWithZoneNodes(zone).activities),
    ],
  };
}

/** Direct zone of a section that holds a node at any depth; undefined for the section's own. */
export function zoneOfNode(section: Section, nodeId: string): Section | undefined {
  return zonesOf(section).find(zone =>
    unitWithZoneNodes(zone).activities.some(activity => activity.id === nodeId),
  );
}

/**
 * Whether the zones of a section are done (HU-58), like the backend's completion: every mandatory
 * node inside them, at any depth, is completed. True for a section without zones. A section is
 * complete only with its zones, even though their challenges are not drawn on its island.
 */
export function zonesComplete(section: Section, completedIds: ReadonlySet<string>): boolean {
  return zonesOf(section).every(zone =>
    unitWithZoneNodes(zone).activities.every(
      activity => !activity.isMandatory || completedIds.has(activity.id),
    ),
  );
}

/**
 * Sections from a unit down to the one asked (HU-58): `[unit, zone, …, section]`, empty when it is
 * not in the roadmap. A unit's path is just itself.
 */
export function sectionPath(sections: readonly Section[], sectionId: string): Section[] {
  for (const section of sections) {
    if (section.id === sectionId) return [section];
    const below = sectionPath(section.subsections ?? [], sectionId);
    if (below.length > 0) return [section, ...below];
  }
  return [];
}

export interface Roadmap {
  courseCohortId: string;
  name: string;
  sections: Section[];
  // Prerequisites between nodes (connection graph, RF-CUR graphic editor). Kept
  // as a DAG: the adapter rejects self-loops, cycles and duplicates — mirrors POST /conexiones.
  connections: Connection[];
  /**
   * Typed relations stored for this roadmap (HU-65). Absent in roadmaps saved before they existed:
   * the mock migrates them to an empty list when it loads one.
   */
  relations?: RoadmapRelation[];
  /** Flag indicating whether the cohort is archived (read-only for roadmap and ranking). */
  archived?: boolean;
  /**
   * Groups of the student and the one this roadmap was read with (HU-44, T-33.1). Only present
   * when the backend filters the roadmap by group; absent for staff and with the filter off.
   */
  groupSelection?: GroupSelection;
}

/** A group (commission) of the student in the course. */
export interface GroupOption {
  id: string;
  name: string;
}

/** Groups the student can see the roadmap with, and the one the response used. */
export interface GroupSelection {
  availableGroups: GroupOption[];
  /** null when the student has no group. */
  selectedGroupId: string | null;
}

export interface NewSection {
  name: string;
  xpThreshold: number;
  biome?: Biome;
  /** Visible description of the unit; the backend does not store it yet (kept in the form). */
  description?: string;
  /** Unit the new section goes into as a zone (HU-58); only on create, absent for a unit. */
  parentSectionId?: string;
}

/** Prerequisite: `nodeDestinationId` cannot be entered without completing `nodeOriginId`. */
export interface Connection {
  id: string;
  nodeOriginId: string;
  nodeDestinationId: string;
}

/**
 * Closed catalog of relation types defined by the module team (HU-65). `REQUIRES` is the only one that
 * blocks the target; the other four are informative.
 */
/** One edit of a node (HU-41 CA6): who changed it, when, which fields and who had progress. */
export interface NodeEditLogEntry {
  nodeId: string;
  /** User id of the professor; null when the edit has no author. */
  editedBy: string | null;
  editedAt: string;
  changedFields: string[];
  affectedStudents: number;
}

export type CatalogRelationType =
  'REQUIRES' | 'RECOMMENDS' | 'BELONGS_TO' | 'PART_OF' | 'RELATED_TO';

/**
 * A persisted typed relation of the roadmap (HU-65): any of the five catalog types, between two
 * nodes or two units. `requires` is read from the node or unit rules, so it is never created here.
 */
export interface RoadmapRelation {
  id: string;
  sourceId: string;
  targetId: string;
  relationType: CatalogRelationType;
  /** Own name of the edge; absent means the translated name of its type. */
  label?: string | null;
  /** Whether the student sees the edge; the teacher always does. */
  visible: boolean;
  /** True only for `requires`, the type that unlocks the target (HU-65 CA4). */
  affectsUnlock: boolean;
  /** Level the relation was stored at; the node map only draws the node ones. */
  element?: 'node' | 'section';
}

/**
 * Why a node is not enabled for the student (HU-14). Mirror of the backend's `NodeBlockReason`;
 * `unknown` stands for any value the front does not know yet (e.g. the future "other group" one).
 */
export type NodeBlockReason =
  | 'not_enrolled'
  | 'course_archived'
  | 'content_not_read'
  | 'prerequisite_pending'
  | 'unit_prerequisite_pending'
  | 'no_lives'
  // Free lives are left: the recovery challenge opens once there are none.
  | 'lives_available'
  | 'node_unavailable'
  // Accounting or Courses did not answer and there is no fresh data (HT-31, T-31.1).
  | 'origin_unavailable'
  // The Motor archived the node's challenge (HT-32, T-32.1).
  | 'challenge_unavailable'
  // The node's challenge is not published yet (the node itself is on).
  | 'challenge_not_published'
  // Courses date restriction window is not met (T-49.12).
  | 'date_restricted'
  | 'exam_date_restricted'
  // The unit is not open for any group of the student (HU-44 CA3, T-33.2).
  | 'group_restricted'
  | 'unknown';

/**
 * What the student still lacks of a combined rule (HU-59 CA4), as the backend evaluates it: only the
 * parts that are not met. A met leaf or group is simply absent, so it is read against the full rule.
 */
export interface MissingRule {
  /** How the missing elements combine: all of them (AND) or any one (OR). */
  op: PrerequisiteMode;
  /** XP still needed to reach the group's minimum; 0 when it has none or it is reached. */
  missingXp: number;
  /** Nodes (or units) of the group not passed yet. */
  missingElements: string[];
  /** Child groups that are not met. */
  missingGroups: MissingRule[];
}

export interface NodeProgress {
  nodeId: string;
  status: NodeStatus;
  /** Whether this node belongs in the student's completion counters (backend HU-14). */
  completionCountable?: boolean;
  /** Only meaningful when `status` is 'locked'; absent otherwise or when the backend omits it. */
  blockReason?: NodeBlockReason;
  /** When status is locked due to date_restricted: formatted unlock timestamp / ISO date (T-49.12). */
  availableAt?: string;
  /** When the node is hidden by Courses (on_unmet === 'HIDDEN') (T-49.10). */
  hidden?: boolean;
  /** What is left of the node's own rule; only with `prerequisite_pending`, absent on an older backend (T-59.5). */
  missing?: MissingRule;
  /** What is left of the rule of the node's unit; only with `unit_prerequisite_pending` (T-59.5). */
  unitMissing?: MissingRule;
}

export interface Progress {
  studentId: string;
  courseCohortId: string;
  xpTotal: number;
  currentLives: number; // Current balance; effective course maximum is owned by Accounting/Courses.
  /**
   * Lives held by open attempts: they are still the student's, but they cannot be put in play.
   * Absent when the backend does not report it.
   */
  reservedLives?: number;
  /**
   * Lives the student can put in play now (`currentLives - reservedLives`), which is what the gate
   * decides with. Absent when the backend does not report it: read it through
   * {@link freeLivesOf}, which falls back to the balance.
   */
  freeLives?: number;
  /**
   * Whether the enrollment needs a recovery node now (backend `recovery_pending`). Decides whether
   * recovery nodes count in completion totals. Absent when the backend does not report it.
   */
  recoveryPending?: boolean;
  /** Current streak of consecutive days with activity (HU-73, T-73.2). */
  currentStreak: number;
  /** Longest streak reached by the student in the cohort (HU-73, T-73.2). */
  maxStreak: number;
  nodes: NodeProgress[];
  /** Append-only movements of the mock to mark theory content as read. */
  readingsContent?: ReadingContent[];
}

/**
 * Lives the student can put in play now: the free ones the backend reports, or the balance when it
 * does not distinguish them. Starting an attempt is decided with this number, never with the balance
 * on its own: a life held by an open attempt is the student's but is already in play.
 * @param progress progress of the student in the course
 * @returns lives available to start a challenge
 */
export function freeLivesOf(progress: Pick<Progress, 'currentLives' | 'freeLives'>): number {
  return progress.freeLives ?? progress.currentLives;
}

/**
 * Student's level in a course and the distance to the next one (HU-38). The backend resolves it
 * from `student_course.total_xp` against the PAR-09 curve; the front never computes it.
 */
export interface StudentLevel {
  level: number;
  totalXp: number;
  /** XP at which the current level starts. */
  currentLevelXp: number;
  /** XP at which the next level starts; `null` at the max level. */
  nextLevelXp: number | null;
  /** XP still missing for the next level; `null` at the max level. */
  xpToNextLevel: number | null;
  maxLevel: boolean;
}

export interface ReadingContent {
  nodeId: string;
  registeredIn: string;
}

export interface SectionReadingProgress {
  sectionId: string;
  mandatoryTotal: number;
  readCount: number;
  complete: boolean;
}

/** Detail of a content node the student can see: its unit is unlocked (HU-05 CA1). */
export interface UnlockedNodeDetail {
  id: string;
  status: 'unlocked';
  title: string;
  type: NodeType;
  isMandatory: boolean;
  /** Whether the student already marked it as read; absent readings are 'pending' (CA3). */
  readByMe: boolean;
  /** Material Courses holds for this node (T-42.3); absent when the node has none linked. */
  material?: NodeMaterial;
}

/** A locked unit only reveals that the node exists — never its title or material (HU-05 CA2). */
export interface LockedNodeDetail {
  id: string;
  status: 'locked';
}

/** Mirror of `GET /courses/{courseId}/nodes/{nodeId}` (HU-05), discriminated by `status`. */
export type NodeDetail = UnlockedNodeDetail | LockedNodeDetail;

/**
 * What the student can do with a theory material (T-46.2). `locked`: the unit is not unlocked yet;
 * `not-available`: Courses does not return it (unpublished, missing or Courses did not answer).
 */
export type MaterialStatus = 'published' | 'draft' | 'not-available' | 'locked';

/**
 * One theory material of a unit. Only `published` and `draft` carry `title`/`type`, and only
 * `published` carries `accessUrl`: a `locked` or `not-available` material reveals nothing else.
 */
export interface UnitMaterial {
  nodeId: string;
  contentId: string;
  status: MaterialStatus;
  title?: string;
  /** Opaque type from Courses (today FILE, LINK, GITHUB_REPO, QUIZ): never interpreted as a closed set. */
  type?: string;
  /** Temporary URL to open the material (kept for T-46.3). */
  accessUrl?: string;
  /** ISO instant when `accessUrl` stops working (kept for T-46.3). */
  accessUrlExpiresAt?: string;
}

/**
 * Material of a content node as `GET /courses/{courseId}/nodes/{nodeId}` returns it (T-42.3):
 * a {@link UnitMaterial} without the node id. A `locked` status never shows up here, because a
 * locked node carries no material at all.
 */
export type NodeMaterial = Omit<UnitMaterial, 'nodeId'>;

/** Materials of one unit (section), in the order the backend returns them. */
export interface UnitMaterials {
  sectionId: string;
  name: string;
  materials: UnitMaterial[];
}

/** Mirror of `GET /courses/{courseId}/materials` (T-46.1): the theory material grouped by unit. */
export interface CourseMaterials {
  courseCohortId: string;
  units: UnitMaterials[];
}

// In production the BFF consolidates this from Identity — here it comes from the seed (stub).
export interface Student {
  id: string;
  name: string;
  lastName: string;
  fileNumber: string;
}
