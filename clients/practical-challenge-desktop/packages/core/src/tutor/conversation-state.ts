import {
  aiPolicyRank,
  parseAiPolicy,
  type AiBudget,
  type AiPolicy,
  type AttemptMode,
} from '@tpi/contracts';
import type { TutorMaterial, TutorMessage, TutorResponse } from '../ports/ai-tutor';
import type { TutorFailure } from './tutor-errors';

/** The tutor accepts between 1 and 100 material ids per message. */
export const TUTOR_MAX_DOCUMENT_IDS = 100;

/** Local presentation state; not persisted history or assessment evidence. No credentials. */
export interface TutorConversationState {
  readonly sessionId: string | undefined;
  readonly online: boolean;
  readonly status: 'idle' | 'waiting' | 'error' | 'disabled' | TutorResponse['state'];
  readonly messages: readonly TutorMessage[];
  readonly conversationId: string | undefined;
  readonly failure: TutorFailure | undefined;
  /** Material the student can pick; empty while loading, when there is none or when it failed. */
  readonly materials: readonly TutorMaterial[];
  /** Ids the student chose from {@link materials}; sent with every message, empty means all. */
  readonly selectedMaterialIds: readonly string[];
  /**
   * The effective AI policy and attempt mode of the session, for the panel indicator only. Added by
   * the trusted controller on every reply (never by the IDE); the policy is always one of the four
   * known values (unknown reads as `NONE`) and the mode is `PRACTICE` unless told otherwise.
   */
  readonly aiPolicy?: AiPolicy;
  readonly attemptMode?: AttemptMode;
  /** The course asks the student for an AI key of their own (`assistant_requires_student_key`). */
  readonly assistantRequiresStudentKey?: boolean;
  /** What the attempt had used of the teacher's turn budget (and the steps used) when it paired; absent without budget. */
  readonly aiBudget?: AiBudget;
}

/**
 * Checks whether the AI policy allows the tutor.
 * Fails closed: only 'SOCRATIC_TUTOR' is considered enabled; unknown, missing, 'NONE' and the
 * assistant policies ('ASSISTED', 'AGENT') treat the own tutor as disabled: those levels use the own
 * assistant extension instead. Which surface each policy shows is decided by the extensions themselves:
 * `tpi.tutor` asks this function through the `state` frame, and `tpi.assistant` reads the policy in
 * `agent/assistant-extension/policy.mjs` (`profilesForPolicy`, `viewForState`).
 */
export function isTutorPolicyEnabled(aiPolicy: string | undefined): boolean {
  return parseAiPolicy(aiPolicy) === 'SOCRATIC_TUTOR';
}

/** Whether the policy lets the IDE talk to the AI assistant endpoint (`ASSISTED` or `AGENT`). */
export function isAssistantPolicyEnabled(aiPolicy: string | undefined): boolean {
  return aiPolicyRank(aiPolicy) >= aiPolicyRank('ASSISTED');
}

export interface TutorConversation {
  get(): TutorConversationState;
  /** Called by the trusted session owner; a changed/lost session clears the local conversation. */
  setSession(sessionId: string | undefined, policyOrEnabled?: string | boolean): void;
  setOnline(online: boolean): void;
  /**
   * Opens the platform conversation once per session and seeds the welcome message when one is
   * returned. Never rejects: failures are swallowed and the chat works without a welcome.
   */
  open(): Promise<void>;
  subscribe(listener: (state: TutorConversationState) => void): () => void;
  /**
   * Restricts the tutor to the chosen material. Ids that are not in the listed material are dropped,
   * duplicates are collapsed and the selection is capped at {@link TUTOR_MAX_DOCUMENT_IDS}. An empty
   * selection goes back to the whole allowed scope. The tutor does not store it: it travels with
   * every message.
   */
  selectMaterials(ids: readonly string[]): void;
  /** Returns false for a rejected send, adapter failure or stale result. Never auto-retries. */
  send(message: string): Promise<boolean>;
  /** Retries an uncertain adapter failure with the original clientRequestId and question. */
  retry(): Promise<boolean>;
}
