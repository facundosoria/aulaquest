import { Injectable } from '@angular/core';

import {
  ITEM_EFFECTS,
  type AiRole,
  type AiMode,
  type AgentLevel,
  isAiMode,
  isAgentLevel,
  type ItemEffect,
  ICON_KEYS,
  LIVES_POLICIES,
  NODE_TYPES,
  type Difficulty,
  type IconKey,
  type LivesPolicy,
  type NodeType,
  type RuleGroup,
} from '../roadmap/roadmap.models';

/** Why the node dialog was left: uploading a resource, or authoring the selected challenge. */
export type NodeDraftIntent = 'resource' | 'challenge';

/** Fields of a new node the dialog had when the teacher left it. */
export interface NodeDraftForm {
  /** Roadmap node name; challenge nodes use the Motor challenge title. */
  readonly title: string;
  readonly description: string;
  readonly url: string;
  readonly isMandatory: boolean;
  readonly heading: string;
  readonly nodeType: NodeType;
  readonly challengeId?: string;
  readonly challengeTitle?: string;
  readonly difficulty?: Difficulty;
  readonly livesPolicy?: LivesPolicy;
  readonly available?: boolean;
  readonly iconKey?: IconKey;
  /**
   * Whether the node uses the platform AI; `null` means it inherits the challenge's own and absent
   * is a draft saved before this field.
   */
  readonly usesAi?: boolean | null;
  /** How the AI helps and how far the agent goes; absent is a draft saved before the modes. */
  readonly aiMode?: AiMode | null;
  readonly agentLevel?: AgentLevel | null;
  /** Assistants of the node; `null` means it inherits the challenge's own. */
  readonly aiRoles?: AiRole[] | null;
  readonly availableFrom?: string;
  readonly availableUntil?: string;
  /** «Siempre disponible» was on; absent is a draft saved before the switch existed. */
  readonly alwaysAvailable?: boolean;
  readonly allowedRetries?: number | null;
  readonly timeLimitMinutes?: number | null;
  readonly allowedItemEffects?: ItemEffect[] | null;
  readonly ruleIds?: string[];
  readonly ruleMode?: 'AND' | 'OR';
}

/** Local assistant state, not an HTTP/Kafka contract. Raw fields survive authoring unchanged. */
export interface NodeWizardDraft {
  readonly sectionId: string;
  readonly nodeType: NodeType;
  readonly position: string;
  /** Roadmap node name; challenge nodes use the Motor challenge title. */
  readonly name: string;
  readonly description: string;
  readonly contentId: string;
  readonly challengeId: string;
  readonly challengeTitle?: string;
  readonly difficulty: Difficulty;
  readonly isMandatory: boolean;
  readonly livesPolicy: LivesPolicy;
  /**
   * Whether the node uses the platform AI; `null` means the node sets no override and the
   * challenge's own setting decides (the teacher never touched the switch).
   */
  readonly usesAi: boolean | null;
  /** Assistants of the node; absent means the challenge's own. */
  readonly aiRoles?: AiRole[] | null;
  readonly available: boolean;
  readonly availableFromField: string;
  readonly availableUntilField: string;
  /** «Siempre disponible» was on in the editor; absent is a draft saved before the switch. */
  readonly alwaysAvailable?: boolean;
  readonly allowedRetriesField: string;
  readonly timeLimitField: string;
  readonly prerequisiteId?: string;
  readonly prerequisiteKind?: 'node' | 'section';
  readonly iconKey?: IconKey;
  readonly allowedItemEffects?: ItemEffect[] | null;
  readonly rule?: RuleGroup;
  readonly ruleIds: string[];
  readonly ruleMode: 'AND' | 'OR';
  readonly challengeCreatedNotice?: boolean;
}

/**
 * A new node waiting while the teacher uploads its resource or authors its challenge. `knownIds`
 * are the files of the unit when the teacher left, so the one uploaded meanwhile can be told apart
 * and linked on the way back.
 */
export interface NodeDraft {
  /** Roadmap unit the node belongs to. */
  readonly unitId: string;
  /** Courses section of that unit: its card opens on the way back so the dialog can show. */
  readonly courseSectionId: string;
  /** What the dialog was doing when the teacher left it. */
  readonly intent: NodeDraftIntent;
  readonly nodeId?: string;
  readonly form: NodeDraftForm;
  readonly wizard?: NodeWizardDraft;
  readonly knownIds: readonly string[];
  /** Epoch millis of the moment the teacher left, to drop drafts nobody came back to. */
  readonly savedAt: number;
}

/** Session key of the waiting draft: one at a time, the teacher edits one node at a time. */
export const NODE_DRAFT_KEY = 'roadmap.node-draft';

/** A draft older than this is dropped: the teacher did not come back to that node. */
export const NODE_DRAFT_TTL_MS = 2 * 60 * 60 * 1000;

/**
 * Keeps the new node the teacher was creating while they upload its resource or author its
 * challenge on another screen, so the dialog opens again with what was typed. It lives in the
 * session storage of the tab: nothing sensitive, and it ends with the tab. Without storage
 * (private window, blocked site data) the draft is simply not kept.
 */
@Injectable({ providedIn: 'root' })
export class NodeDraftStorage {
  /** Keeps the draft, replacing any previous one. */
  save(draft: NodeDraft): boolean {
    try {
      sessionStorage.setItem(NODE_DRAFT_KEY, JSON.stringify(draft));
      return true;
    } catch {
      // The caller keeps the editor open rather than navigating with an unsaved draft.
      return false;
    }
  }

  /**
   * Hands over the draft of a unit and forgets it, so the dialog opens again only once. A draft
   * of another unit stays for that unit; an expired or unreadable one is dropped.
   * @param unitId the roadmap unit being shown
   * @param now    epoch millis, for the expiry
   * @returns the draft of that unit, or null
   */
  take(unitId: string, now = Date.now()): NodeDraft | null {
    const draft = this.peek(unitId, now);
    if (draft) this.clear();
    return draft;
  }

  /** Reads without consuming: challenge drafts survive section remounts until save/cancel. */
  peek(unitId: string, now = Date.now()): NodeDraft | null {
    const draft = this.read();
    if (!draft) return null;
    if (now - draft.savedAt > NODE_DRAFT_TTL_MS) {
      this.clear();
      return null;
    }
    return draft.unitId === unitId ? draft : null;
  }

  /**
   * Sections a still valid draft waits in, without taking it: the course page opens the one it
   * shows so its node editor mounts and takes the draft. A unit of its own roadmap has no Courses
   * section (or a linked one with another id): its card carries the roadmap unit id.
   * @param now epoch millis, for the expiry
   */
  waitingSectionIds(now = Date.now()): string[] {
    const draft = this.read();
    if (!draft || now - draft.savedAt > NODE_DRAFT_TTL_MS) return [];
    return [draft.courseSectionId, draft.unitId].filter(Boolean);
  }

  /** Forgets the waiting draft. */
  clear(): void {
    try {
      sessionStorage.removeItem(NODE_DRAFT_KEY);
    } catch {
      // Nothing was kept.
    }
  }

  private read(): NodeDraft | null {
    try {
      const raw = sessionStorage.getItem(NODE_DRAFT_KEY);
      if (!raw) return null;
      const parsed: unknown = JSON.parse(raw);
      return isNodeDraft(parsed) ? parsed : null;
    } catch {
      return null;
    }
  }
}

function isNodeDraft(value: unknown): value is NodeDraft {
  if (typeof value !== 'object' || value === null) return false;
  const draft = value as Record<string, unknown>;
  const form = draft['form'] as Record<string, unknown> | null | undefined;
  return (
    typeof draft['unitId'] === 'string' &&
    optionalString(draft['nodeId']) &&
    typeof draft['courseSectionId'] === 'string' &&
    (draft['intent'] === 'resource' || draft['intent'] === 'challenge') &&
    optionalString(draft['nodeId']) &&
    typeof draft['savedAt'] === 'number' &&
    (draft['wizard'] === undefined || isWizardDraft(draft['wizard'])) &&
    Array.isArray(draft['knownIds']) &&
    (draft['knownIds'] as unknown[]).every(id => typeof id === 'string') &&
    typeof form === 'object' &&
    form !== null &&
    typeof form['title'] === 'string' &&
    typeof form['description'] === 'string' &&
    typeof form['url'] === 'string' &&
    typeof form['isMandatory'] === 'boolean' &&
    typeof form['heading'] === 'string' &&
    isNodeType(form['nodeType']) &&
    optionalString(form['challengeId']) &&
    optionalString(form['challengeTitle']) &&
    (form['difficulty'] === undefined || isDifficulty(form['difficulty'])) &&
    (form['livesPolicy'] === undefined || isLivesPolicy(form['livesPolicy'])) &&
    (form['iconKey'] === undefined || isIconKey(form['iconKey'])) &&
    (form['available'] === undefined || typeof form['available'] === 'boolean') &&
    (form['usesAi'] === undefined ||
      form['usesAi'] === null ||
      typeof form['usesAi'] === 'boolean') &&
    (form['aiMode'] === undefined || form['aiMode'] === null || isAiMode(form['aiMode'])) &&
    (form['agentLevel'] === undefined ||
      form['agentLevel'] === null ||
      isAgentLevel(form['agentLevel'])) &&
    (form['aiRoles'] === undefined ||
      form['aiRoles'] === null ||
      (Array.isArray(form['aiRoles']) &&
        form['aiRoles'].every(role => typeof role === 'string'))) &&
    optionalString(form['availableFrom']) &&
    optionalString(form['availableUntil']) &&
    (form['alwaysAvailable'] === undefined || typeof form['alwaysAvailable'] === 'boolean') &&
    (form['ruleIds'] === undefined ||
      (Array.isArray(form['ruleIds']) && form['ruleIds'].every(id => typeof id === 'string'))) &&
    (form['ruleMode'] === undefined || form['ruleMode'] === 'AND' || form['ruleMode'] === 'OR') &&
    optionalCount(form['allowedRetries']) &&
    optionalCount(form['timeLimitMinutes']) &&
    (form['allowedItemEffects'] === undefined ||
      (Array.isArray(form['allowedItemEffects']) &&
        form['allowedItemEffects'].every(effect => isOneOf(ITEM_EFFECTS, effect))))
  );
}

function optionalString(value: unknown): boolean {
  return value === undefined || typeof value === 'string';
}

function isNodeType(value: unknown): value is NodeType {
  return isOneOf(NODE_TYPES, value);
}

function isDifficulty(value: unknown): value is Difficulty {
  return typeof value === 'string' && /^[\p{L}][\p{L}0-9_]{0,31}$/u.test(value);
}

function isLivesPolicy(value: unknown): value is LivesPolicy {
  return isOneOf(LIVES_POLICIES, value);
}

function isIconKey(value: unknown): value is IconKey {
  return isOneOf(ICON_KEYS, value);
}

function isOneOf<T extends string>(values: readonly T[], value: unknown): value is T {
  return typeof value === 'string' && (values as readonly string[]).includes(value);
}

function optionalCount(value: unknown): boolean {
  return (
    value === undefined ||
    value === null ||
    (typeof value === 'number' && Number.isInteger(value) && value >= 0)
  );
}

function isWizardDraft(value: unknown): value is NodeWizardDraft {
  if (typeof value !== 'object' || value === null) return false;
  const draft = value as Record<string, unknown>;
  return (
    [
      'sectionId',
      'position',
      'name',
      'description',
      'contentId',
      'challengeId',
      'availableFromField',
      'availableUntilField',
      'allowedRetriesField',
      'timeLimitField',
    ].every(key => typeof draft[key] === 'string') &&
    optionalString(draft['prerequisiteId']) &&
    (draft['prerequisiteKind'] === undefined ||
      draft['prerequisiteKind'] === 'node' ||
      draft['prerequisiteKind'] === 'section') &&
    isNodeType(draft['nodeType']) &&
    isDifficulty(draft['difficulty']) &&
    (draft['livesPolicy'] === 'STANDARD' || draft['livesPolicy'] === 'RECOVERY') &&
    ['isMandatory', 'available'].every(key => typeof draft[key] === 'boolean') &&
    (draft['alwaysAvailable'] === undefined || typeof draft['alwaysAvailable'] === 'boolean') &&
    // `null` is a real value here: the node inherits the challenge's AI setting.
    (draft['usesAi'] === null || typeof draft['usesAi'] === 'boolean') &&
    Array.isArray(draft['ruleIds']) &&
    draft['ruleIds'].every(id => typeof id === 'string') &&
    (draft['ruleMode'] === 'AND' || draft['ruleMode'] === 'OR')
  );
}
