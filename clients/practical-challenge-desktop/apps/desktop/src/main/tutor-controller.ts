import { parseAiPolicy, parseAttemptMode, type AiBudget } from '@tpi/contracts';
import {
  createTutorConversation,
  isTutorPolicyEnabled,
  TUTOR_MAX_DOCUMENT_IDS,
  TutorError,
  type AiTutorPort,
  type TutorConversationState,
} from '@tpi/core';
import type { TutorView } from '../shared/ipc';

/** Pure projection of TutorConversationState to TutorView for the renderer. */
export function toTutorView(state: TutorConversationState): TutorView {
  if (state.sessionId === undefined) {
    return {
      status: 'closed',
      messages: [],
      retryOnly: false,
    };
  }

  const retryOnly =
    state.failure !== undefined &&
    ['timeout', 'unavailable', 'result-uncertain'].includes(state.failure.code);

  const view: TutorView = {
    status: state.status,
    messages: state.messages,
    retryOnly,
  };

  if (state.failure !== undefined) {
    return {
      ...view,
      failure: {
        code: state.failure.code,
        retryable: state.failure.retryable,
        ...(state.failure.retryAfterSec !== undefined
          ? { retryAfterSec: state.failure.retryAfterSec }
          : {}),
      },
    };
  }

  return view;
}

/** Trusted Electron owner. IDE requests cannot choose a session or supply credentials. */
export interface TutorBridgeHandler {
  handle(sessionId: string, request: unknown): Promise<TutorConversationState>;
}

const MAX_DOCUMENT_ID_LENGTH = 128;

/** The selection comes from the IDE, so it is checked as untrusted input before it is applied. */
function parseDocumentIds(value: unknown): readonly string[] {
  if (!Array.isArray(value) || value.length > TUTOR_MAX_DOCUMENT_IDS) {
    throw new TutorError('denied');
  }
  const ids: string[] = [];
  for (const id of value) {
    if (typeof id !== 'string' || id.length === 0 || id.length > MAX_DOCUMENT_ID_LENGTH) {
      throw new TutorError('denied');
    }
    ids.push(id);
  }
  return ids;
}

export function createTutorController(deps: {
  readonly api: AiTutorPort;
  readonly newRequestId: () => string;
  readonly warn?: (message: string) => void;
}): TutorBridgeHandler & {
  setSession(
    sessionId: string | undefined,
    aiPolicy?: string,
    attemptMode?: string,
    assistantRequiresStudentKey?: boolean,
    aiBudget?: AiBudget,
  ): void;
  subscribe(listener: (state: TutorConversationState) => void): () => void;
} {
  const conversation = createTutorConversation(deps);
  let generation = 0;
  let policy: string | undefined;
  let mode: string | undefined;
  let requiresStudentKey: boolean | undefined;
  let budget: AiBudget | undefined;
  /** The conversation plus the policy and mode the panel shows next to it. */
  const view = (): TutorConversationState => ({
    ...conversation.get(),
    aiPolicy: parseAiPolicy(policy),
    attemptMode: parseAttemptMode(mode),
    // Only the flag the platform sent: an absent one stays absent (the assistant shows no notice).
    ...(requiresStudentKey === undefined
      ? {}
      : { assistantRequiresStudentKey: requiresStudentKey }),
    // The budget as the pairing reported it: absent when the attempt has none (the panel shows nothing).
    ...(budget === undefined ? {} : { aiBudget: budget }),
  });
  return {
    setSession(sessionId, aiPolicy, attemptMode, assistantRequiresStudentKey, aiBudget) {
      if (conversation.get().sessionId !== sessionId) generation += 1;
      policy = sessionId === undefined ? undefined : aiPolicy;
      mode = sessionId === undefined ? undefined : attemptMode;
      requiresStudentKey = sessionId === undefined ? undefined : assistantRequiresStudentKey;
      budget = sessionId === undefined ? undefined : aiBudget;
      // Fails closed: only 'SOCRATIC_TUTOR' is treated as enabled.
      // 'NONE', unknown policies, or undefined treat the tutor as disabled.
      const enabled = sessionId !== undefined && isTutorPolicyEnabled(aiPolicy);
      conversation.setSession(sessionId, enabled);
    },
    subscribe(listener) {
      return conversation.subscribe(listener);
    },
    async handle(sessionId, request) {
      const currentGeneration = generation;
      if (conversation.get().sessionId !== sessionId) throw new TutorError('session-ended');
      if (request === null || typeof request !== 'object' || Array.isArray(request))
        throw new TutorError('denied');
      const command = request as Record<string, unknown>;
      const action = command['action'];
      const allowed =
        action === 'send'
          ? ['action', 'message']
          : action === 'select'
            ? ['action', 'document_ids']
            : ['action'];
      if (Object.keys(command).some((key) => !allowed.includes(key)))
        throw new TutorError('denied');
      if (conversation.get().status === 'disabled') {
        if (action === 'state') {
          return view();
        }
        // Main process cut-off: never send or retry questions when the tutor is disabled.
        throw new TutorError('disabled');
      }
      switch (action) {
        case 'state':
          // The first request after the chat opens creates the conversation (welcome message).
          await conversation.open();
          break;
        case 'send':
          if (typeof command['message'] !== 'string') throw new TutorError('invalid-message');
          await conversation.send(command['message']);
          break;
        case 'retry':
          await conversation.retry();
          break;
        case 'select':
          conversation.selectMaterials(parseDocumentIds(command['document_ids']));
          break;
        default:
          throw new TutorError('denied');
      }
      if (generation !== currentGeneration) throw new TutorError('session-ended');
      return view();
    },
  };
}
