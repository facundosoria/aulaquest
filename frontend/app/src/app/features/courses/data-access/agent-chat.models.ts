import { withoutOrganizationPrefix } from '../../../core/organization/organization-route.util';
import { AgentCitation } from '../../../shared/agent/agent.models';
import { SummaryPlan } from './notebook.models';

/**
 * Longest question the agent answers, in characters. The llm-service guardrail refuses anything
 * longer (`LLM_AGENT_GUARDRAIL_BLOCKED`), well under the 2000 its request validation allows, so the
 * composer stops at the guardrail's limit.
 */
export const AGENT_CHAT_MAX_LENGTH = 600;

/** The most `documentIds` a question takes: the backend answers 400 over it (`CHAT_MAX_SOURCES`). */
export const AGENT_CHAT_MAX_SOURCES = 1000;

/** What the agent answered with: the course material, a course topic, small talk or off topic. */
export type AgentChatKind = 'material' | 'course_topic' | 'small_talk' | 'off_topic' | 'summary';

/** One message of a student's private chat with the course agent. */
export interface AgentChatMessage {
  readonly id: string;
  readonly role: 'student' | 'agent';
  readonly text: string;
  /** `null` on the student's own messages. */
  readonly kind: AgentChatKind | null;
  /** Only filled when `kind` is `material`. */
  readonly citations: readonly AgentCitation[];
  readonly createdAt: string;
  /** Structured plan generated with a summary reply (SDD 22). */
  readonly plan?: SummaryPlan | null;
}

/** `GET /llm/courses/{cohortId}/agent/chat`. */
export interface AgentChat {
  /** `false` when the teacher turned it off, the course has no AI or the chat is off. */
  readonly available: boolean;
  /** Questions the student has left today. */
  readonly remainingQuestions: number;
  /** Last 50 messages, oldest first. */
  readonly messages: readonly AgentChatMessage[];
}

/** One source the student can pick for the agent to answer from. */
export interface AgentChatSource {
  /** The document id `documentIds` takes. */
  readonly id: string;
  readonly name: string;
  /** Title of its unit; `null` when the source has none. */
  readonly unit: string | null;
}

/** `GET /llm/courses/{cohortId}/agent/chat/materials`: by unit in course order, then by name. */
export interface AgentChatSources {
  readonly items: readonly AgentChatSource[];
}

/** `POST /llm/courses/{cohortId}/agent/chat/messages` answer. */
export interface AgentChatTurn {
  readonly question: AgentChatMessage;
  readonly reply: AgentChatMessage;
}

/**
 * Course pages that show the agent chat, relative to `/courses/:cohortId/`. It is an inclusion
 * list: a new tab does not show the widget until it is added here.
 */
const MATERIAL_PAGES: readonly RegExp[] = [
  /^general$/,
  /^general\/pages\/[^/]+$/,
  /^files\/[^/]+$/,
  /^repositories\/[^/]+(?:\/file)?$/,
  /^sections\/[^/]+$/,
];

/** Whether the agent chat shows at a router URL: only on the course material pages. */
export function agentChatVisibleAt(url: string): boolean {
  const path = withoutOrganizationPrefix(url.split(/[?#]/, 1)[0]).replace(/\/+$/, '');
  const match = /^\/courses\/[^/]+\/(.+)$/.exec(path);
  return match !== null && MATERIAL_PAGES.some(page => page.test(match[1]));
}
