/**
 * Front <-> backend translation for the roadmap. The ONLY place where front
 * names (`theory`, `isMandatory`, `order`) become backend names (`CONTENT`,
 * `mandatory`, `sortOrder`). Screens, the store and the 3D world keep the
 * front names untouched (plan Fase 6).
 */

import {
  Activity,
  Connection,
  Difficulty,
  IconKey,
  LivesPolicy,
  MaterialStatus,
  NodeMaterial,
  NewActivity,
  NodeBlockReason,
  NodeBoundary,
  NodeDetail,
  MissingRule,
  NodeProgress,
  NodeRules,
  RuleGroup,
  RuleLeaf,
  RuleNode,
  NodeType,
  PrerequisiteMode,
  Progress,
  ResourceTheoryType,
  Roadmap,
  Section,
  StudentLevel,
  UnitMaterial,
  UnlockedNodeDetail,
  CourseMaterials,
  ITEM_EFFECTS,
  type AiRole,
  type AiMode,
  type AgentLevel,
  isAiMode,
  isAgentLevel,
  type ItemEffect,
  prerequisiteModeOf,
} from '../roadmap/roadmap.models';
import type { Biome } from '../roadmap/biomes';
import { isRuleGroup, isValidMinXp, needsRuleTree, ruleLeaves } from '../../domain/rule-tree';
import {
  BackendBiome,
  BackendCourseMaterials,
  BackendNodeMaterial,
  BackendUnitMaterial,
  BackendIconKey,
  BackendMissingRule,
  BackendNodeDetail,
  BackendNodePatch,
  BackendNodeRequest,
  BackendNodeResponse,
  BackendNodeType,
  BackendRoadmapResponse,
  BackendRuleNode,
  BackendRulesRequest,
  BackendRuleTreeRequest,
  BackendSectionRulesRequest,
  BackendRulesResponse,
  BackendSectionRequest,
  BackendSectionResponse,
  BackendStudentLevel,
  BackendStudentProgress,
} from './backend-roadmap.dto';

const FRONT_TO_BACKEND_TYPE: Record<NodeType, BackendNodeType> = {
  theory: 'CONTENT',
  'theoretical-challenge': 'THEORETICAL_CHALLENGE',
  'practical-challenge': 'PRACTICAL_CHALLENGE',
  boss: 'EXAM',
  // Tech-debt D5: group decision per plan §6 table — `milestone` maps to UNIT.
  milestone: 'UNIT',
};

/** Backend types the front can draw and edit: every one but the unit boundaries (HU-64). */
type EditableBackendNodeType = Exclude<BackendNodeType, 'START' | 'END'>;

/** Whether the backend type belongs to the editable catalog (i.e. it is not a boundary). */
function isEditableBackendNodeType(type: BackendNodeType): type is EditableBackendNodeType {
  return type !== 'START' && type !== 'END';
}

const BACKEND_TO_FRONT_TYPE: Record<EditableBackendNodeType, NodeType> = {
  CONTENT: 'theory',
  THEORETICAL_CHALLENGE: 'theoretical-challenge',
  PRACTICAL_CHALLENGE: 'practical-challenge',
  EXAM: 'boss',
  UNIT: 'milestone',
};

/** Backend boundary type -> the marker the front keeps. The editable catalog has no entry. */
const BACKEND_TO_BOUNDARY: Record<'START' | 'END', NodeBoundary> = {
  START: 'start',
  END: 'end',
};

/**
 * Front node type -> backend node type. A `NodeType` is the editable catalog, so this never
 * produces `START`/`END`: a boundary is created by the system, never by the front (HU-64).
 */
export function frontNodeTypeToBackend(type: NodeType): BackendNodeType {
  return FRONT_TO_BACKEND_TYPE[type];
}

/** Backend node type -> front node type; a boundary (`START`/`END`) has none. */
export function backendNodeTypeToFront(type: BackendNodeType): NodeType | undefined {
  return isEditableBackendNodeType(type) ? BACKEND_TO_FRONT_TYPE[type] : undefined;
}

/** Backend boundary type -> front marker; an editable node has none. */
export function backendNodeTypeToBoundary(type: BackendNodeType): NodeBoundary | undefined {
  return isEditableBackendNodeType(type) ? undefined : BACKEND_TO_BOUNDARY[type];
}

const FRONT_TO_BACKEND_ICON_KEY: Record<IconKey, BackendIconKey> = {
  generic_star: 'GENERIC_STAR',
  generic_gem: 'GENERIC_GEM',
  generic_sword: 'GENERIC_SWORD',
  generic_book: 'GENERIC_BOOK',
  generic_lightning: 'GENERIC_LIGHTNING',
  generic_medal: 'GENERIC_MEDAL',
  generic_key: 'GENERIC_KEY',
  generic_skull: 'GENERIC_SKULL',
};

const BACKEND_TO_FRONT_ICON_KEY: Record<BackendIconKey, IconKey> = {
  GENERIC_STAR: 'generic_star',
  GENERIC_GEM: 'generic_gem',
  GENERIC_SWORD: 'generic_sword',
  GENERIC_BOOK: 'generic_book',
  GENERIC_LIGHTNING: 'generic_lightning',
  GENERIC_MEDAL: 'generic_medal',
  GENERIC_KEY: 'generic_key',
  GENERIC_SKULL: 'generic_skull',
};

/** Front icon key -> backend icon key (HU-43). */
export function frontIconKeyToBackend(iconKey: IconKey): BackendIconKey {
  return FRONT_TO_BACKEND_ICON_KEY[iconKey];
}

/** Backend icon key -> front icon key (HU-43); absent stays absent (CA4, default by type). */
export function backendIconKeyToFront(iconKey: BackendIconKey | undefined): IconKey | undefined {
  return iconKey ? BACKEND_TO_FRONT_ICON_KEY[iconKey] : undefined;
}

/**
 * Backend node -> front activity. Editor fields (T-41.2) and the challenge parameters
 * (`allowed_retries`, `time_limit_minutes`) come from the backend.
 *
 * A `START`/`END` node (HU-64) becomes a boundary: it keeps its id, name, text and place, and carries
 * no `type`, no rules and no challenge, because it is not an activity of the catalog.
 */
export function backendNodeToActivity(node: BackendNodeResponse): Activity {
  if (!isEditableBackendNodeType(node.type)) {
    return {
      id: node.id,
      name: node.name,
      boundary: BACKEND_TO_BOUNDARY[node.type],
      // Its only content: the text the student reads at the start or the end of the unit.
      ...(node.description ? { description: node.description } : {}),
      isMandatory: node.mandatory,
      positionX: node.positionX ?? 0,
      positionY: node.positionY ?? 0,
      sortOrder: node.sortOrder,
      available: node.available ?? true,
    };
  }
  return {
    id: node.id,
    name: node.name,
    type: BACKEND_TO_FRONT_TYPE[node.type],
    isMandatory: node.mandatory,
    challengeId: node.challengeId,
    description: node.description,
    difficulty: node.difficulty,
    resourceUrl: node.resourceUrl,
    resourceType: node.resourceType,
    positionX: node.positionX ?? 0,
    positionY: node.positionY ?? 0,
    sortOrder: node.sortOrder,
    prerequisiteMode: node.prerequisiteMode ?? 'AND',
    ...ruleOf(node.rule),
    livesPolicy: node.livesPolicy,
    available: node.available ?? true,
    challengeUnavailable: node.challengeUnavailable,
    challengePublished: node.challengePublished ?? true,
    iconKey: backendIconKeyToFront(node.iconKey),
    contentId: node.contentId ?? undefined,
    biome: node.biome,
    ...availabilityOf(node),
    ...challengeParametersOf(node),
    ...itemEffectsOf(node),
    ...aiUsageOf(node),
    ...aiRolesOf(node),
    // The only line that reads the lock from the wire: renaming the backend field changes it here.
    ...(node.aiLocked === true ? { aiLocked: true } : {}),
  };
}

/**
 * `uses_ai` of a node. An absent or `null` value means the node sets no override, so no `usesAi`
 * key is added and the challenge and the cohort decide.
 */
function aiUsageOf(dto: {
  usesAi?: boolean | null;
  aiMode?: string | null;
  agentLevel?: string | null;
}): { usesAi?: boolean; aiMode?: AiMode; agentLevel?: AgentLevel } {
  if (typeof dto.usesAi !== 'boolean') return {};
  if (!dto.usesAi) return { usesAi: false };
  // A node saved with the AI on before the modes existed has none: it was the tutor all along.
  const aiMode: AiMode = isAiMode(dto.aiMode) ? dto.aiMode : 'TUTOR';
  return {
    usesAi: true,
    aiMode,
    ...(aiMode === 'AGENT' && isAgentLevel(dto.agentLevel) ? { agentLevel: dto.agentLevel } : {}),
  };
}

/** `ai_roles` of a node; absent or `null` means the node inherits the challenge's own. */
function aiRolesOf(dto: { aiRoles?: readonly string[] | null }): { aiRoles?: AiRole[] } {
  if (!Array.isArray(dto.aiRoles)) return {};
  return { aiRoles: dto.aiRoles.filter(isAiRole) };
}

/** Narrows a wire code to a known assistant; anything else is dropped. */
function isAiRole(value: string): value is AiRole {
  return value === 'TUTOR' || value === 'CORRECTOR';
}

/**
 * Effects the node allows, filtered to the closed catalog: the Motor's names are the only ones
 * that mean something, and an unknown value is dropped instead of reaching the screen.
 */
function itemEffectsOf(dto: { allowedItemEffects?: string[] | null }): {
  allowedItemEffects?: ItemEffect[];
} {
  if (!Array.isArray(dto.allowedItemEffects)) return {};
  const known = dto.allowedItemEffects.filter((effect): effect is ItemEffect =>
    (ITEM_EFFECTS as readonly string[]).includes(effect),
  );
  return { allowedItemEffects: known };
}

/** Availability window of a unit or a node, as the front keeps it: the ISO-8601 instants verbatim. */
export interface AvailabilityWindow {
  availableFrom?: string;
  availableUntil?: string;
}

/**
 * Backend availability window -> front one. Null and absent both mean "no bound", so neither
 * reaches the screen: the editor must not show an empty field as a configured date.
 */
export function availabilityOf(dto: {
  availableFrom?: string | null;
  availableUntil?: string | null;
}): AvailabilityWindow {
  const window: AvailabilityWindow = {};
  if (dto.availableFrom) window.availableFrom = dto.availableFrom;
  if (dto.availableUntil) window.availableUntil = dto.availableUntil;
  return window;
}

/**
 * Challenge parameters of a node -> front ones. Absent means the node sets no override (the Motor
 * decides), which is why zero is kept and null is dropped: they are different answers.
 */
function challengeParametersOf(dto: {
  allowedRetries?: number | null;
  timeLimitMinutes?: number | null;
}): { allowedRetries?: number; timeLimitMinutes?: number } {
  const parameters: { allowedRetries?: number; timeLimitMinutes?: number } = {};
  if (typeof dto.allowedRetries === 'number') parameters.allowedRetries = dto.allowedRetries;
  if (typeof dto.timeLimitMinutes === 'number') parameters.timeLimitMinutes = dto.timeLimitMinutes;
  return parameters;
}

/**
 * Front biome (3D asset folder names, what the editor and the worlds read) <-> backend biome.
 * The editor produces Forest (meadow), Desert, Snow, Nether (lava), Space, Cyberpunk, Zombie,
 * Cemetery and pirate, so those round-trip (backend `ZOMBIE`, `CYBERPUNK`, `CEMETERY` and
 * `PIRATE_ISLAND`). Sandstone (mock data
 * only) has no map of its own and is saved as meadow.
 */
const TO_BACKEND_BIOME: Record<Biome, BackendBiome> = {
  Forest: 'MEADOW',
  Sandstone: 'MEADOW',
  Zombie: 'ZOMBIE',
  Desert: 'DESERT',
  Snow: 'SNOW',
  Nether: 'LAVA',
  Space: 'SPACE',
  Japan: 'JAPAN',
  Cyberpunk: 'CYBERPUNK',
  Cemetery: 'CEMETERY',
  pirate: 'PIRATE_ISLAND',
};
const FROM_BACKEND_BIOME: Record<BackendBiome, Biome> = {
  MEADOW: 'Forest',
  DESERT: 'Desert',
  SNOW: 'Snow',
  LAVA: 'Nether',
  SPACE: 'Space',
  JAPAN: 'Japan',
  ZOMBIE: 'Zombie',
  CYBERPUNK: 'Cyberpunk',
  CEMETERY: 'Cemetery',
  PIRATE_ISLAND: 'pirate',
};

/** Front biome -> backend biome; none chosen goes as null (meadow). */
export function toBackendBiome(biome: Biome | undefined): BackendBiome | null {
  return biome ? TO_BACKEND_BIOME[biome] : null;
}

/** Backend biome -> front biome; null, absent or unknown means none chosen (meadow). */
export function fromBackendBiome(biome: BackendBiome | null | undefined): Biome | undefined {
  return biome ? FROM_BACKEND_BIOME[biome] : undefined;
}

/** Backend section -> front section (xpThreshold is front-only, D4). */
export function backendSectionToSection(section: BackendSectionResponse): Section {
  const rule = fromBackendRule(section.rule);
  const hasNodeLeaf = (node: RuleNode): boolean =>
    isRuleGroup(node) ? node.operands.some(hasNodeLeaf) : node.elementType === 'NODE';
  const sectionLeaves = (node: RuleNode): string[] =>
    isRuleGroup(node)
      ? node.operands.flatMap(sectionLeaves)
      : node.elementType === 'NODE'
        ? []
        : [node.elementId];
  const tree = rule && (needsRuleTree(rule) || hasNodeLeaf(rule)) ? rule : undefined;
  // The flat fields when the backend sends them, the leaves of the rule otherwise.
  const mode = section.prerequisiteMode ?? rule?.op;
  const unitIds = section.prerequisiteSectionIds?.length
    ? section.prerequisiteSectionIds
    : rule
      ? sectionLeaves(rule)
      : [];
  return {
    id: section.id,
    name: section.name,
    xpThreshold: 0,
    order: section.sortOrder,
    biome: fromBackendBiome(section.biome),
    visible: section.isVisible ?? section.visible ?? true,
    ...(section.parentSectionId ? { parentSectionId: section.parentSectionId } : {}),
    ...(section.courseSectionId ? { courseSectionId: section.courseSectionId } : {}),
    ...(mode ? { prerequisiteMode: mode } : {}),
    ...(unitIds.length ? { prerequisiteSectionIds: [...unitIds] } : {}),
    ...(tree ? { rule: tree } : {}),
    ...availabilityOf(section),
    activities: section.nodes.map(backendNodeToActivity),
    ...(section.subsections?.length
      ? { subsections: section.subsections.map(backendSectionToSection) }
      : {}),
  };
}

/**
 * Backend roadmap -> front roadmap. Connections are rebuilt from each node's
 * `prerequisiteNodeIds`; while the backend omits them (D1) the graph arrives
 * without edges. The backend carries no display name (tech-debt D11: the
 * course name comes from Courses, Tema 02), so the course id stands in.
 */
export function backendRoadmapToRoadmap(
  courseCohortId: string,
  dto: BackendRoadmapResponse,
): Roadmap {
  const sections = dto.sections.map(backendSectionToSection);
  const connections: Connection[] = [];
  // The nodes of sections and zones at any depth (HU-58): prerequisites are edges like any other
  for (const section of flattenBackendSections(dto.sections)) {
    for (const node of section.nodes) {
      const rule = fromBackendRule(node.rule);
      // A nested rule may list in its flat field only the top-level nodes: the graph draws every leaf.
      const origins = new Set([
        ...(node.prerequisiteNodeIds ?? []),
        ...(rule ? ruleLeaves(rule) : []),
      ]);
      for (const originId of origins) {
        connections.push({
          id: `${originId}->${node.id}`,
          nodeOriginId: originId,
          nodeDestinationId: node.id,
        });
      }
    }
  }
  return {
    courseCohortId,
    name: dto.courseId,
    sections,
    connections,
    archived: dto.archived,
    ...(dto.groupSelection
      ? {
          groupSelection: {
            availableGroups: dto.groupSelection.availableGroups.map(group => ({
              id: group.id,
              name: group.name,
            })),
            selectedGroupId: dto.groupSelection.selectedGroupId ?? null,
          },
        }
      : {}),
  };
}

/** Backend sections in depth-first order, including zones nested at any depth. */
function flattenBackendSections(
  sections: readonly BackendSectionResponse[],
): BackendSectionResponse[] {
  return sections.flatMap(section => [
    section,
    ...flattenBackendSections(section.subsections ?? []),
  ]);
}

/**
 * Front section draft -> backend create/update body. Always carries the biome: the PUT is a full
 * replacement, so leaving it out would turn the section back to meadow. The availability window
 * goes the same way, so a caller that knows it must always pass it.
 */
export function toBackendSectionBody(
  name: string,
  sortOrder: number,
  biome: Biome | undefined,
  window: AvailabilityWindow = {},
  parentSectionId?: string,
): BackendSectionRequest {
  return {
    name,
    sortOrder,
    biome: toBackendBiome(biome),
    ...(window.availableFrom !== undefined ? { availableFrom: window.availableFrom } : {}),
    ...(window.availableUntil !== undefined ? { availableUntil: window.availableUntil } : {}),
    // A zone of a unit (HU-58): the backend only reads it on create
    ...(parentSectionId ? { parentSectionId } : {}),
  };
}

/** Front activity draft -> backend create body (T-41.2 sends the editor fields). */
export function toBackendNodeBody(dto: NewActivity, sortOrder: number): BackendNodeRequest {
  const body: BackendNodeRequest = {
    type: frontNodeTypeToBackend(dto.type),
    name: dto.name,
    sortOrder,
    mandatory: dto.isMandatory,
    challengeId: dto.challengeId,
  };
  if (dto.livesPolicy !== undefined) body.livesPolicy = dto.livesPolicy;
  if (dto.iconKey !== undefined) body.iconKey = frontIconKeyToBackend(dto.iconKey);
  if (dto.description !== undefined) body.description = dto.description;
  if (dto.difficulty !== undefined) body.difficulty = dto.difficulty;
  if (dto.resourceUrl !== undefined) body.resourceUrl = dto.resourceUrl;
  if (dto.resourceType !== undefined) body.resourceType = dto.resourceType;
  if (dto.positionX !== undefined) body.positionX = dto.positionX;
  if (dto.positionY !== undefined) body.positionY = dto.positionY;
  if (dto.biome !== undefined) body.biome = dto.biome;
  if (dto.availableFrom !== undefined) body.availableFrom = dto.availableFrom;
  if (dto.availableUntil !== undefined) body.availableUntil = dto.availableUntil;
  if (dto.allowedRetries !== undefined) body.allowedRetries = dto.allowedRetries;
  if (dto.timeLimitMinutes !== undefined) body.timeLimitMinutes = dto.timeLimitMinutes;
  // `null` is a real value here: it gives the challenge's own assistants back.
  if (dto.aiRoles !== undefined) body.aiRoles = dto.aiRoles;
  return body;
}

/** Partial changes -> backend `PATCH /nodes/{id}` body (T-41.1): omits undefined. */
export function toBackendNodePatchBody(changes: {
  type?: NodeType;
  name?: string;
  sortOrder?: number;
  challengeId?: string;
  mandatory?: boolean;
  livesPolicy?: LivesPolicy;
  iconKey?: IconKey;
  description?: string;
  difficulty?: Difficulty;
  resourceUrl?: string;
  resourceType?: ResourceTheoryType;
  positionX?: number;
  positionY?: number;
  biome?: Biome;
  allowedRetries?: number | null;
  /** `null` is a real value here: it gives the challenge's own assistants back. */
  aiRoles?: AiRole[] | null;
}): BackendNodePatch {
  const body: BackendNodePatch = {};
  if (changes.type !== undefined) body.type = frontNodeTypeToBackend(changes.type);
  if (changes.name !== undefined) body.name = changes.name;
  if (changes.sortOrder !== undefined) body.sortOrder = changes.sortOrder;
  if (changes.challengeId !== undefined) body.challengeId = changes.challengeId;
  if (changes.mandatory !== undefined) body.mandatory = changes.mandatory;
  if (changes.livesPolicy !== undefined) body.livesPolicy = changes.livesPolicy;
  if (changes.iconKey !== undefined) body.iconKey = frontIconKeyToBackend(changes.iconKey);
  if (changes.description !== undefined) body.description = changes.description;
  if (changes.difficulty !== undefined) body.difficulty = changes.difficulty;
  if (changes.resourceUrl !== undefined) body.resourceUrl = changes.resourceUrl;
  if (changes.resourceType !== undefined) body.resourceType = changes.resourceType;
  if (changes.positionX !== undefined) body.positionX = changes.positionX;
  if (changes.positionY !== undefined) body.positionY = changes.positionY;
  if (changes.biome !== undefined) body.biome = changes.biome;
  if (changes.allowedRetries !== undefined) body.allowedRetries = changes.allowedRetries;
  // `null` is a real value here: it gives the challenge's own assistants back.
  if (changes.aiRoles !== undefined) body.aiRoles = changes.aiRoles;
  return body;
}

/** Fields a partial node update can carry, with only the ones that differ from the saved node. */
export type NodePatchChanges = Parameters<typeof toBackendNodePatchBody>[0];

/** Lives policy of a challenge saved without one: absent means STANDARD (`Activity.livesPolicy`). */
const DEFAULT_LIVES_POLICY: LivesPolicy = 'STANDARD';

/**
 * Node types that have a lives policy: the challenges (T-41.3). The backend rejects it on any other
 * type, which is why `newNodeFromEditor` never sets one there.
 */
const TYPES_WITH_LIVES_POLICY: ReadonlySet<NodeType> = new Set<NodeType>([
  'theoretical-challenge',
  'practical-challenge',
]);

/** A free-text field as the node keeps it: a blank text and an absent one both mean «none». */
function textOrNone(value: string | undefined): string | undefined {
  return value?.trim() ? value : undefined;
}

/**
 * What a PATCH /nodes/{id} has to change, computed against the saved node: an edit that only
 * renames it or changes its difficulty travels alone, and an empty result means there is nothing
 * to write. The window and the limits are absent on purpose — a partial update cannot empty them,
 * so a change there goes through the full PUT (`replaceBoundaries`).
 *
 * Values are compared the way the backend reads them, so the defaults the editor seeds are not
 * changes: a blank description or link is the same as none (clearing a saved one still goes, as
 * `''`), STANDARD is the same as no lives policy, and a type without lives never sends one.
 */
export function nodePatchFor(dto: NewActivity, current: Activity): NodePatchChanges {
  const patch: NodePatchChanges = {};
  if (dto.name !== current.name) patch.name = dto.name;
  if (dto.type !== current.type) patch.type = dto.type;
  if (dto.isMandatory !== current.isMandatory) patch.mandatory = dto.isMandatory;
  if (
    dto.description !== undefined &&
    textOrNone(dto.description) !== textOrNone(current.description)
  ) {
    patch.description = textOrNone(dto.description) ?? '';
  }
  if (dto.challengeId !== undefined && dto.challengeId !== current.challengeId) {
    patch.challengeId = dto.challengeId;
  }
  if (
    TYPES_WITH_LIVES_POLICY.has(dto.type) &&
    dto.livesPolicy !== undefined &&
    dto.livesPolicy !== (current.livesPolicy ?? DEFAULT_LIVES_POLICY)
  ) {
    patch.livesPolicy = dto.livesPolicy;
  }
  if (dto.iconKey !== undefined && dto.iconKey !== current.iconKey) patch.iconKey = dto.iconKey;
  if (dto.difficulty !== undefined && dto.difficulty !== current.difficulty) {
    patch.difficulty = dto.difficulty;
  }
  if (
    dto.resourceUrl !== undefined &&
    textOrNone(dto.resourceUrl) !== textOrNone(current.resourceUrl)
  ) {
    patch.resourceUrl = textOrNone(dto.resourceUrl) ?? '';
  }
  if (dto.resourceType !== undefined && dto.resourceType !== current.resourceType) {
    patch.resourceType = dto.resourceType;
  }
  if (dto.biome !== undefined && dto.biome !== current.biome) patch.biome = dto.biome;
  // Assistants: `null` is "inherit the challenge's own" and a list is the node's choice, so an
  // empty list is a change and not the same as having no override.
  if (dto.aiRoles !== undefined && !sameAiRoles(dto.aiRoles, current.aiRoles)) {
    patch.aiRoles = dto.aiRoles;
  }
  return patch;
}

/**
 * Whether two assistant choices mean the same thing: both inherit the challenge's own, or the
 * same set of assistants.
 * @param next assistants the edit asks for
 * @param current assistants the saved node has; undefined means it inherits
 * @returns true when saving would change nothing
 */
function sameAiRoles(
  next: readonly AiRole[] | null,
  current: readonly AiRole[] | undefined,
): boolean {
  if (next === null) return current === undefined;
  if (current === undefined) return false;
  return next.length === current.length && next.every(role => current.includes(role));
}

/** Rules editor state -> backend `PATCH /rules` body. */
export function toBackendRulesBody(
  mode: PrerequisiteMode,
  prerequisiteNodeIds: string[],
): BackendRulesRequest {
  return { mode, prerequisiteNodeIds };
}

/** Rule tree -> backend `PATCH /rules` body (nested rules only; a flat rule uses the flat body). */
export function toBackendRuleTreeBody(rule: RuleGroup): BackendRuleTreeRequest {
  return { rule: toBackendRule(rule) as BackendRuleTreeRequest['rule'] };
}

/** Front rule tree -> backend rule tree (a copy: the camel-case interceptor makes it `element_id`). */
export function toBackendRule(rule: RuleNode): BackendRuleNode {
  return isRuleGroup(rule)
    ? {
        op: rule.op,
        operands: rule.operands.map(toBackendRule),
        ...(rule.minXp !== undefined ? { minXp: rule.minXp } : {}),
      }
    : {
        elementId: rule.elementId,
        ...(rule.elementType ? { elementType: rule.elementType } : {}),
      };
}

/**
 * Backend rule tree -> front rule tree, only for the shapes this editor knows (groups of nodes or
 * units, with an optional `min_xp` on a group, and leaves optionally typed `NODE` / `SECTION`).
 * Anything else — a leaf asking for XP or with another `element_type`, a negative or fractional
 * `min_xp` — gives `undefined` so the caller falls back to the flat fields instead of showing half
 * a rule.
 */
export function fromBackendRule(dto: BackendRuleNode | null | undefined): RuleGroup | undefined {
  const rule = dto ? readRule(dto) : undefined;
  return rule && isRuleGroup(rule) ? rule : undefined;
}

function readRule(dto: unknown): RuleNode | undefined {
  if (typeof dto !== 'object' || dto === null) return undefined;
  const candidate = dto as Record<string, unknown>;
  if (
    typeof candidate['elementId'] === 'string' &&
    !('operands' in candidate) &&
    !('minXp' in candidate)
  ) {
    return readLeaf(candidate['elementId'], candidate['elementType']);
  }
  const op = candidate['op'];
  const operands = candidate['operands'];
  if ((op !== 'AND' && op !== 'OR') || !Array.isArray(operands)) return undefined;
  const read = operands.map(readRule);
  if (read.some(operand => operand === undefined)) return undefined;
  const minXp = candidate['minXp'];
  if (minXp === undefined || minXp === null) return { op, operands: read as RuleNode[] };
  if (typeof minXp !== 'number' || !isValidMinXp(minXp)) return undefined;
  return { op, operands: read as RuleNode[], minXp };
}

/**
 * A leaf as `toBackendRule` writes it: untyped, or typed when it names another kind of element
 * than the rule's owner (a unit required by a node). The type is kept, so the next save re-sends
 * it; an unknown one makes the leaf unreadable rather than silently untyped.
 */
function readLeaf(elementId: string, elementType: unknown): RuleLeaf | undefined {
  if (elementType === undefined || elementType === null) return { elementId };
  return elementType === 'NODE' || elementType === 'SECTION'
    ? { elementId, elementType }
    : undefined;
}

/** `{ rule }` for an activity when the backend sent a readable tree, nothing otherwise. */
function ruleOf(dto: BackendRuleNode | null | undefined): { rule?: RuleGroup } {
  const rule = fromBackendRule(dto);
  return rule ? { rule } : {};
}

/** Unit rules -> backend `PATCH /sections/{sectionId}/rules` body. */
export function toBackendSectionRulesBody(
  mode: PrerequisiteMode,
  prerequisiteSectionIds: string[],
): BackendSectionRulesRequest {
  return { mode, prerequisiteSectionIds };
}

/** Backend rules response -> front rules (keeps requested ids as fallback). */
export function backendRulesToNodeRules(
  nodeId: string,
  dto: BackendRulesResponse,
  fallbackIds: string[],
): NodeRules {
  return {
    nodeId,
    mode: dto.mode,
    prerequisiteNodeIds: dto.prerequisiteNodeIds ?? fallbackIds,
    ...ruleOf(dto.rule),
  };
}

/** Reads the effective mode of a front activity (missing means AND). */
export function effectiveModeOf(activity: Pick<Activity, 'prerequisiteMode'>): PrerequisiteMode {
  return prerequisiteModeOf(activity);
}

/** Backend remaining part of a rule -> front one; lists the backend omits read as empty. */
export function backendMissingToMissingRule(dto: BackendMissingRule): MissingRule {
  return {
    op: dto.op,
    missingXp: dto.missingXp ?? 0,
    missingElements: [...(dto.missingElements ?? [])],
    missingGroups: (dto.missingGroups ?? []).map(backendMissingToMissingRule),
  };
}

/**
 * Backend progress -> front progress. `readingsContent` has no backend counterpart
 * (it was the mock's own bookkeeping of `markContentRead` calls) and stays undefined.
 */
export function backendProgressToProgress(dto: BackendStudentProgress): Progress {
  return {
    studentId: dto.studentId,
    courseCohortId: dto.courseId,
    xpTotal: dto.xpTotal,
    currentLives: dto.currentLives,
    ...(dto.reservedLives === undefined ? {} : { reservedLives: dto.reservedLives }),
    ...(dto.freeLives === undefined ? {} : { freeLives: dto.freeLives }),
    ...(dto.recoveryPending === undefined ? {} : { recoveryPending: dto.recoveryPending }),
    currentStreak: dto.currentStreak ?? 0,
    maxStreak: dto.maxStreak ?? 0,
    nodes: dto.nodes.map((node): NodeProgress => {
      const blockReason =
        node.status === 'locked' ? toNodeBlockReason(node.blockReason) : undefined;
      const res: NodeProgress = {
        nodeId: node.nodeId,
        status: node.status,
        ...(node.completionCountable === undefined
          ? {}
          : { completionCountable: node.completionCountable }),
      };
      if (blockReason !== undefined) {
        res.blockReason = blockReason;
      }
      if (node.availableAt !== null && node.availableAt !== undefined) {
        res.availableAt = node.availableAt;
      }
      if (node.hidden !== null && node.hidden !== undefined) {
        res.hidden = node.hidden;
      }
      if (node.missing) {
        res.missing = backendMissingToMissingRule(node.missing);
      }
      if (node.unitMissing) {
        res.unitMissing = backendMissingToMissingRule(node.unitMissing);
      }
      return res;
    }),
  };
}

/** Backend level -> front level; an omitted next-level field means "no next level" (`null`). */
export function backendLevelToStudentLevel(dto: BackendStudentLevel): StudentLevel {
  return {
    level: dto.level,
    totalXp: dto.totalXp,
    currentLevelXp: dto.currentLevelXp,
    nextLevelXp: dto.nextLevelXp ?? null,
    xpToNextLevel: dto.xpToNextLevel ?? null,
    maxLevel: dto.maxLevel,
  };
}

const KNOWN_BLOCK_REASONS: ReadonlySet<string> = new Set<NodeBlockReason>([
  'not_enrolled',
  'course_archived',
  'content_not_read',
  'prerequisite_pending',
  'unit_prerequisite_pending',
  'no_lives',
  'lives_available',
  'node_unavailable',
  'origin_unavailable',
  'challenge_unavailable',
  'challenge_not_published',
  'date_restricted',
  'exam_date_restricted',
  'group_restricted',
]);

/** Backend block reason -> front one: absent stays absent, an unrecognized value becomes `unknown`. */
export function toNodeBlockReason(raw: string | null | undefined): NodeBlockReason | undefined {
  if (raw === null || raw === undefined) return undefined;
  return KNOWN_BLOCK_REASONS.has(raw) ? (raw as NodeBlockReason) : 'unknown';
}

/**
 * Backend node detail -> front node detail (HU-05). A `LOCKED` node keeps only its id, so the
 * title never reaches the view (CA2). The endpoint only serves `CONTENT` nodes, hence the
 * fallback type; a missing `readByMe` reads as not read, i.e. 'pending' (CA3).
 */
export function backendNodeDetailToNodeDetail(dto: BackendNodeDetail): NodeDetail {
  if (dto.status === 'LOCKED') {
    return { id: dto.id, status: 'locked' };
  }
  const detail: UnlockedNodeDetail = {
    id: dto.id,
    status: 'unlocked',
    title: dto.title ?? '',
    // The endpoint only serves content nodes, so a boundary (or an absent type) reads as content.
    type: (dto.type ? backendNodeTypeToFront(dto.type) : undefined) ?? 'theory',
    isMandatory: dto.mandatory ?? false,
    readByMe: dto.readByMe ?? false,
  };
  if (dto.material) detail.material = backendMaterialToNodeMaterial(dto.material);
  return detail;
}

const BACKEND_TO_FRONT_MATERIAL_STATUS: Record<string, MaterialStatus> = {
  PUBLISHED: 'published',
  DRAFT: 'draft',
  NOT_AVAILABLE: 'not-available',
  LOCKED: 'locked',
};

/** Backend material status -> front one: an unrecognized value reads as `not-available`. */
export function toMaterialStatus(raw: string | null | undefined): MaterialStatus {
  return (raw ? BACKEND_TO_FRONT_MATERIAL_STATUS[raw] : undefined) ?? 'not-available';
}

/**
 * Backend material -> front material (T-46.2). Only what the status allows reaches the view:
 * title and type for `published`/`draft`, the access URL for `published` alone, so a `locked` or
 * `not-available` material never shows data even if the payload carried some.
 */
export function backendMaterialToUnitMaterial(dto: BackendUnitMaterial): UnitMaterial {
  return { nodeId: dto.nodeId, ...backendMaterialToNodeMaterial(dto) };
}

/**
 * Backend `material` block of a node detail -> front material (T-42.3), with the same rule as
 * {@link backendMaterialToUnitMaterial}: an unknown status reads as `not-available`, and only
 * what the status allows is kept.
 */
export function backendMaterialToNodeMaterial(dto: BackendNodeMaterial): NodeMaterial {
  const status = toMaterialStatus(dto.status);
  const material: NodeMaterial = { contentId: dto.contentId, status };
  if (status === 'published' || status === 'draft') {
    if (dto.title) material.title = dto.title;
    if (dto.type) material.type = dto.type;
  }
  if (status === 'published' && dto.accessUrl) {
    material.accessUrl = dto.accessUrl;
    if (dto.accessUrlExpiresAt) material.accessUrlExpiresAt = dto.accessUrlExpiresAt;
  }
  return material;
}

/** Backend course materials -> front model; units and materials keep the backend order. */
export function backendCourseMaterialsToCourseMaterials(
  courseCohortId: string,
  dto: BackendCourseMaterials,
): CourseMaterials {
  return {
    courseCohortId,
    units: (dto.units ?? []).map(unit => ({
      sectionId: unit.sectionId,
      name: unit.name,
      materials: (unit.materials ?? []).map(backendMaterialToUnitMaterial),
    })),
  };
}
