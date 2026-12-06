/**
 * Backend DTOs for the roadmap microservice (`tpi-roadmap`, base `/api/roadmap`).
 * Editor fields (description, difficulty, resourceUrl/Type, positionX/Y, biome) are owned by the
 * backend since T-41.2. The availability window of units and nodes, and the challenge attempts and
 * time limit of a node, are owned by the backend too (backend `NodeRequest`/`SectionRequest`):
 * they travel on create/update only — the PATCH bodies of the backend do not accept them.
 */

import type { PrerequisiteMode } from '../roadmap/roadmap.models';
import type { Biome } from '../roadmap/biomes';

/** Node types as the backend names them (plan §3). */
export type BackendNodeType =
  | 'UNIT'
  | 'CONTENT'
  | 'THEORETICAL_CHALLENGE'
  | 'PRACTICAL_CHALLENGE'
  | 'EXAM'
  // Start and end of a unit, created by the system (HU-64). They are boundaries, not activities.
  | 'START'
  | 'END';

/** Lives policy as the backend names it (T-15.4, T-41.1). */
export type BackendLivesPolicy = 'STANDARD' | 'RECOVERY' | 'LLM';

/** Icon catalog as the backend names it (HU-43, IconKey enum, SCREAMING_SNAKE_CASE). */
/** Visual biome of a section (RF-CUR-04): closed catalog of the backend's `Biome` enum. */
export type BackendBiome =
  | 'MEADOW'
  | 'DESERT'
  | 'SNOW'
  | 'LAVA'
  | 'SPACE'
  | 'JAPAN'
  | 'ZOMBIE'
  | 'CYBERPUNK'
  | 'CEMETERY'
  | 'PIRATE_ISLAND';

export type BackendIconKey =
  | 'GENERIC_STAR'
  | 'GENERIC_GEM'
  | 'GENERIC_SWORD'
  | 'GENERIC_BOOK'
  | 'GENERIC_LIGHTNING'
  | 'GENERIC_MEDAL'
  | 'GENERIC_KEY'
  | 'GENERIC_SKULL';

/** Difficulty as the backend stores it (T-41.2; XP is computed by the Motor). */
export type BackendDifficulty = string;

/** External material type as the backend stores it (T-41.2, lowercase wire). */
export type BackendResourceType = 'pdf' | 'video' | 'ppt';

/** Single node as returned by the backend (flat `NodeResponse` with unwrapped `NodeRequest`). */
export interface BackendNodeResponse {
  id: string;
  sectionId?: string;
  type: BackendNodeType;
  name: string;
  sortOrder: number;
  mandatory: boolean;
  challengeId?: string;
  livesPolicy?: BackendLivesPolicy;
  prerequisiteMode?: PrerequisiteMode;
  prerequisiteNodeIds?: string[];
  /** The rule as a tree (HU-59); absent when the node has no rules, a flat rule is a one-level group. */
  rule?: BackendRuleNode | null;
  /** Visible but not startable when false (T-01.4). Absent means available. */
  available?: boolean;
  /** Effects of the items the challenge allows; absent = no override, [] = none. */
  allowedItemEffects?: string[] | null;
  /** Icon chosen by the teacher (HU-43); absent means the front's default by node type. */
  iconKey?: BackendIconKey;
  /** Courses material linked to a content node (HU-04); null or absent means none. */
  contentId?: string | null;
  /** The Motor archived the node's challenge (T-32.1); cleared when the teacher picks another. */
  challengeUnavailable?: boolean;
  /** False while the node's challenge is a draft; absent = published. Separate from `available`. */
  challengePublished?: boolean;
  description?: string;
  difficulty?: BackendDifficulty;
  resourceUrl?: string;
  resourceType?: BackendResourceType;
  positionX?: number;
  positionY?: number;
  /** Visual biome key for the 3D world; absent means the front default. */
  biome?: Biome;
  /**
   * Availability window start (`available_from` on the wire), as an ISO-8601 instant the backend
   * normalizes to UTC. Null or absent means the node has no lower bound.
   */
  availableFrom?: string | null;
  /** Availability window end (`available_until` on the wire); null or absent means no upper bound. */
  availableUntil?: string | null;
  /**
   * Attempts the node's challenge allows (`allowed_retries`). Null or absent means the node sets
   * no override and the Motor applies its own default (P-23), which is not "zero attempts".
   */
  allowedRetries?: number | null;
  /** Time limit of the node's challenge in minutes (`time_limit_minutes`); null or absent means none. */
  timeLimitMinutes?: number | null;
  /**
   * Whether the node uses the platform AI (`uses_ai`). `null` (or absent) means the node sets no
   * override: the decision goes back to the challenge and the cohort.
   */
  usesAi?: boolean | null;
  /** How the AI helps when the node uses it (`ai_mode`): `TUTOR` or `AGENT`. */
  aiMode?: string | null;
  /** How far the agent goes (`agent_level`): `ASSISTED` or `AGENTIC`; only with `AGENT`. */
  agentLevel?: string | null;
  /**
   * Assistants the node asks for (`ai_roles`): `TUTOR`, `CORRECTOR` or both. `null` means no
   * override (the challenge's own); an empty list means none.
   */
  aiRoles?: string[] | null;
  /**
   * Read only: a student already started an attempt, so the node's AI options are locked
   * (`ai_locked`). Absent means unlocked. Provisional name until the backend publishes its own.
   */
  aiLocked?: boolean | null;
}

/** Single section as returned by the backend (only what the backend owns). */
export interface BackendSectionResponse {
  id: string;
  name: string;
  sortOrder: number;
  /** Biome chosen by the teacher; null or absent means meadow. */
  biome?: BackendBiome | null;
  /** Unit rules (`prerequisite_mode` / `prerequisite_section_ids`); absent until the backend sends them. */
  prerequisiteMode?: PrerequisiteMode | null;
  prerequisiteSectionIds?: string[] | null;
  /** The unit rule as a tree, with its `min_xp`; absent when the unit has no rules. */
  rule?: BackendRuleNode | null;
  /** Hidden for the student (mirror of Courses `is_visible`); absent means visible. */
  visible?: boolean;
  /** Visibility of an OWN section; recent backend versions use `is_visible`. */
  isVisible?: boolean;
  /**
   * Availability window start (`available_from` on the wire), as an ISO-8601 instant the backend
   * normalizes to UTC. Null or absent means the unit has no lower bound.
   */
  availableFrom?: string | null;
  /** Availability window end (`available_until` on the wire); null or absent means no upper bound. */
  availableUntil?: string | null;
  nodes: BackendNodeResponse[];
  /** Subsections of the unit (HU-58), nested; empty or absent for a subsection and older backends. */
  subsections?: BackendSectionResponse[] | null;
  /** Unit that holds this subsection (HU-58); null or absent on a unit. */
  parentSectionId?: string | null;
  /** Courses section it mirrors (HU-36, HU-58); null or absent when it is the roadmap's own. */
  courseSectionId?: string | null;
}

/**
 * Full roadmap as returned by `GET /courses/{courseId}` (`RoadmapResponse`).
 * Carries no display name: the course name comes from Courses (Tema 02).
 * `archived` courses are out of the MVP (tech-debt D11).
 */
export interface BackendRoadmapResponse {
  id: string;
  courseId: string;
  archived: boolean;
  /** `group_selection` (HU-44): only for a student with the group filter on. */
  groupSelection?: {
    availableGroups: { id: string; name: string }[];
    selectedGroupId: string | null;
  } | null;
  sections: BackendSectionResponse[];
}

/** State of the asynchronous unit sync (`roadmap_sync_job`). */
export type BackendSyncJobStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';

/**
 * Job of the asynchronous sync with Courses (T-37.2). The POST answers 202 with it and the client
 * polls its state; when `DONE`, the roadmap is read again.
 */
export interface BackendSyncJobResponse {
  id: string;
  courseCohortId: string;
  status: BackendSyncJobStatus;
  requestedAt: string;
  startedAt?: string | null;
  finishedAt?: string | null;
  attempts: number;
  lastErrorCode?: string | null;
  lastErrorStatus?: number | null;
  summary: {
    created: number;
    renamed: number;
    reordered: number;
    removed: number;
    remote: number;
  };
}

/** Body for `POST /courses/{courseId}/sections` and `PUT /sections/{sectionId}`. */
export interface BackendSectionRequest {
  name: string;
  sortOrder: number;
  /**
   * Biome to keep. The PUT is a full replacement: a body without it turns the section back to
   * meadow, so every section write (rename, reorder) sends it.
   */
  biome: BackendBiome | null;
  /** Unit the new section goes into as a subsection (HU-58); only on create, the PUT ignores it. */
  parentSectionId?: string;
  /**
   * Availability window to keep, as ISO-8601 instants. The PUT replaces it too: a body without
   * them clears the window, so every section write sends what the front knows.
   */
  availableFrom?: string;
  availableUntil?: string;
}

/** Body for `POST /sections/{sectionId}/nodes` and `PUT /nodes/{nodeId}` (full). */
export interface BackendNodeRequest {
  rule?: BackendRuleNode;
  type: BackendNodeType;
  name: string;
  sortOrder: number;
  challengeId?: string;
  mandatory: boolean;
  livesPolicy?: BackendLivesPolicy;
  iconKey?: BackendIconKey;
  description?: string;
  difficulty?: BackendDifficulty;
  resourceUrl?: string;
  resourceType?: BackendResourceType;
  positionX?: number;
  positionY?: number;
  biome?: Biome;
  /** Availability window start, ISO-8601 instant; absent means no lower bound. */
  availableFrom?: string;
  /** Availability window end, ISO-8601 instant; absent means no upper bound. */
  availableUntil?: string;
  /** Attempts the node's challenge allows; absent means no override (the Motor decides). */
  allowedRetries?: number | null;
  /** Time limit of the node's challenge in minutes; null clears the saved limit. */
  timeLimitMinutes?: number | null;
  /** Assistants of the node; null gives the challenge's own back, [] allows none. */
  aiRoles?: string[] | null;
  /**
   * Only read by the create: false makes the node visible but not startable from the start;
   * absent means available. The full `PUT` ignores it (availability has its own endpoint).
   */
  available?: boolean;
}

/**
 * Body for `PATCH /nodes/{nodeId}`: partial update of the fields accepted by `NodePatch`.
 * Availability bounds and time limits are only accepted by the full `PUT /nodes/{nodeId}` body.
 */
export interface BackendNodePatch {
  type?: BackendNodeType;
  name?: string;
  sortOrder?: number;
  challengeId?: string;
  mandatory?: boolean;
  livesPolicy?: BackendLivesPolicy;
  iconKey?: BackendIconKey;
  description?: string;
  difficulty?: BackendDifficulty;
  resourceUrl?: string;
  resourceType?: BackendResourceType;
  positionX?: number;
  positionY?: number;
  biome?: Biome;
  allowedRetries?: number | null;
  /** Assistants of the node; `null` gives the challenge's own back, `[]` allows none. */
  aiRoles?: string[] | null;
}

/** `GET /courses/{courseId}/students/me/level` (HU-38). Both next-level fields are null at the max level. */
export interface BackendStudentLevel {
  level: number;
  totalXp: number;
  currentLevelXp: number;
  nextLevelXp?: number | null;
  xpToNextLevel?: number | null;
  maxLevel: boolean;
}

/** Body for `PATCH /nodes/{nodeId}/availability` (T-41.3). */
export interface BackendAvailabilityRequest {
  available: boolean;
}

/**
 * Body for `PATCH /nodes/{nodeId}/ai`: whether the node uses the platform AI (`uses_ai`).
 * `null` is «no override»: the node stops deciding and the challenge and the cohort decide.
 */
export interface BackendAiUsageRequest {
  usesAi: boolean | null;
  /** `TUTOR` or `AGENT`; required with `uses_ai: true`, `null` otherwise. */
  aiMode: string | null;
  /** `ASSISTED` or `AGENTIC`; required with `AGENT`, `null` otherwise. */
  agentLevel: string | null;
}

/** Body for `PATCH /nodes/{nodeId}/content` (HU-04): null unlinks the material. */
export interface BackendContentLinkRequest {
  contentId: string | null;
}

/** A node required by a rule tree (`element_id` on the wire). */
export interface BackendRuleLeaf {
  elementId: string;
  /** element_type on the wire; absent means the owner's type. */
  elementType?: 'NODE' | 'SECTION';
}

/** Operands combined with `AND` / `OR`; operands may be groups. */
export interface BackendRuleGroup {
  op: PrerequisiteMode;
  operands: BackendRuleNode[];
  /** Minimum XP of a unit rule (`min_xp` on the wire); absent means none. */
  minXp?: number;
}

export type BackendRuleNode = BackendRuleLeaf | BackendRuleGroup;

/** Body for `PATCH /nodes/{nodeId}/rules` (HU-13), flat form. */
export interface BackendRulesRequest {
  mode: PrerequisiteMode;
  prerequisiteNodeIds: string[];
}

/**
 * Body for `PATCH /nodes/{nodeId}/rules` with a rule tree (HU-59). An empty root clears the rules.
 * Only sent for nested rules: a flat rule keeps the flat body.
 */
export interface BackendRuleTreeRequest {
  rule: BackendRuleGroup;
}

/** Body of `PATCH /sections/{sectionId}/rules` (unit rules), as `prerequisite_section_ids` on the wire. */
export interface BackendSectionRulesRequest {
  mode: PrerequisiteMode;
  prerequisiteSectionIds: string[];
}

/** Response of `PATCH /nodes/{nodeId}/rules`. */
export interface BackendRulesResponse {
  mode: PrerequisiteMode;
  prerequisiteNodeIds: string[];
  rule?: BackendRuleNode | null;
}

/** Node status as the backend names it (only these three; no `failed` — see `NodeStatus`, FE model). */
export type BackendNodeStatus = 'locked' | 'enabled' | 'completed';

/** What is left of a combined rule (`MissingRule` of the backend, T-59.5); element ids are nodes or units. */
export interface BackendMissingRule {
  op: PrerequisiteMode;
  missingXp: number;
  missingElements: string[];
  missingGroups: BackendMissingRule[];
}

/** One node's status within `BackendStudentProgress.nodes`. */
export interface BackendNodeProgressView {
  nodeId: string;
  status: BackendNodeStatus;
  /** Whether the node belongs in completion counters for this student's current lives/status. */
  completionCountable?: boolean;
  /**
   * Why a `locked` node is not enabled (T-14.1): `not_enrolled`, `course_archived`,
   * `content_not_read`, `prerequisite_pending`, `no_lives`, `challenge_not_published`, `challenge_unavailable` (the Motor
   * archived the challenge, T-32.1) or `node_unavailable`. Null or omitted for
   * enabled/completed nodes. Typed as `string` on purpose: the backend may add reasons (HU-44/45)
   * before the front knows them.
   */
  blockReason?: string | null;
  /** When status is locked due to date_restricted: formatted unlock timestamp / ISO date (T-49.12). */
  availableAt?: string | null;
  /** When the node is hidden by Courses (on_unmet === 'HIDDEN') (T-49.10). */
  hidden?: boolean | null;
  /** Effects of the items the challenge allows; absent = no override, [] = none. */
  allowedItemEffects?: string[] | null;
  /** Left of the node's rule; only with `prerequisite_pending`, omitted by an older backend (T-59.5). */
  missing?: BackendMissingRule | null;
  /** Left of the unit's rule; only with `unit_prerequisite_pending` (T-59.5). */
  unitMissing?: BackendMissingRule | null;
}

/** Response of `GET /courses/{courseId}/students/{studentId}/progress`. */
export interface BackendStudentProgress {
  studentId: string;
  courseId: string;
  xpTotal: number;
  currentLives: number;
  /**
   * Lives held by open attempts (Accounting). Optional: an older backend omits it, and then the
   * front reads the balance as the free amount instead of inventing a reservation.
   */
  reservedLives?: number;
  /** Lives the student can still put in play (`currentLives - reservedLives`). */
  freeLives?: number;
  /** Whether the enrollment needs a recovery node now. Optional: an older backend may omit it. */
  recoveryPending?: boolean;
  /**
   * Current streak of consecutive days with activity (HU-73, T-73.2). Optional: an older backend
   * (or the streak flag off) may omit it, so the mapper defaults it to 0 instead of leaking
   * `undefined` to the screen.
   */
  currentStreak?: number;
  /** Longest streak reached by the student in the cohort (HU-73, T-73.2). Optional, see above. */
  maxStreak?: number;
  nodes: BackendNodeProgressView[];
}

/**
 * Response of `GET /courses/{courseId}/nodes/{nodeId}` (`NodeDetailDto`, HU-05). A `LOCKED` node
 * only carries `id` and `status`: the backend drops the rest (`@JsonInclude(NON_NULL)`).
 */
export interface BackendNodeDetail {
  id: string;
  status: 'UNLOCKED' | 'LOCKED';
  title?: string;
  type?: BackendNodeType;
  mandatory?: boolean;
  readByMe?: boolean;
  /** Courses material of an unlocked content node (T-42.2); null/absent when none is linked. */
  material?: BackendNodeMaterial | null;
}

/**
 * `material` block of the node detail. Same rules as {@link BackendUnitMaterial}: `status` is a
 * plain `string` so an unknown value degrades to "not available".
 */
export interface BackendNodeMaterial {
  contentId: string;
  status: string;
  title?: string;
  type?: string;
  accessUrl?: string;
  accessUrlExpiresAt?: string;
}

/**
 * One material of `GET /courses/{courseId}/materials` (`UnitMaterialDtos`, T-46.1). `status` is a
 * plain `string` on purpose: an unknown value must degrade to "not available", not break the page.
 * `LOCKED` and `NOT_AVAILABLE` only carry the ids; `DRAFT` adds title and type; `PUBLISHED` adds the URL.
 */
export interface BackendUnitMaterial {
  nodeId: string;
  contentId: string;
  status: string;
  title?: string;
  type?: string;
  accessUrl?: string;
  accessUrlExpiresAt?: string;
}

/** One unit of the materials response. */
export interface BackendUnitMaterials {
  sectionId: string;
  name: string;
  materials?: BackendUnitMaterial[];
}

/** Response of `GET /courses/{courseId}/materials` (already camelCase: the interceptor converts it). */
export interface BackendCourseMaterials {
  courseId: string;
  units?: BackendUnitMaterials[];
}

/**
 * Response of `POST /nodes/{nodeId}/read`. `studentId` is the authenticated principal
 * (Gateway header), not whatever the caller passed — the endpoint ignores request identity.
 */
export interface BackendContentRead {
  studentId: string;
  nodeId: string;
  readAt: string;
  /** Badges this first reading granted; empty when the node was already read. */
  awardedBadgeIds?: string[];
}
