import type { AiTutorPort, TutorRequest } from '../ports/ai-tutor';
import {
  isTutorPolicyEnabled,
  TUTOR_MAX_DOCUMENT_IDS,
  type TutorConversation,
  type TutorConversationState,
} from './conversation-state';
import { describeTutorFailure, TutorError } from './tutor-errors';

/** Pure local conversation use case. The main-process adapter owns auth, timers and HTTP mapping. */
export function createTutorConversation(deps: {
  readonly api: AiTutorPort;
  readonly newRequestId: () => string;
  /** Receives a short, non-sensitive description of a swallowed failure. */
  readonly warn?: (message: string) => void;
}): TutorConversation {
  let state: TutorConversationState = {
    sessionId: undefined,
    online: true,
    status: 'idle',
    messages: [],
    conversationId: undefined,
    failure: undefined,
    materials: [],
    selectedMaterialIds: [],
  };
  let pending: TutorRequest | undefined;
  let retryRequest: TutorRequest | undefined;
  let recoveryRequired = false;
  /** Session whose conversation was already opened (or is being opened) on the platform. */
  let openedFor: string | undefined;
  let opening: Promise<void> | undefined;
  let openInFlight = false;
  /** Session whose material list was already requested; it never delays a question. */
  let materialsFor: string | undefined;
  const listeners = new Set<(next: TutorConversationState) => void>();
  const update = (patch: Partial<TutorConversationState>): void => {
    state = { ...state, failure: undefined, ...patch };
    for (const listener of [...listeners]) listener(state);
  };
  const fail = (error: unknown): void => {
    const failure = describeTutorFailure(error);
    update({
      status: failure.code === 'disabled' ? 'disabled' : 'error',
      failure,
    });
  };
  const ready = (): boolean => {
    if (state.status === 'disabled') {
      fail(new TutorError('disabled'));
      return false;
    }
    if (pending !== undefined) return false;
    if (state.sessionId === undefined || !state.online) {
      fail(new TutorError(state.sessionId === undefined ? 'session-ended' : 'offline'));
      return false;
    }
    return true;
  };

  /** Welcome failures never reach the student: the chat works exactly as it does without one. */
  async function openOnce(sessionId: string): Promise<void> {
    try {
      const opened = await deps.api.openConversation(sessionId);
      if (state.sessionId !== sessionId || state.status === 'disabled') return;
      const welcome = opened.welcomeMessage;
      const showWelcome =
        welcome !== undefined && welcome.trim().length > 0 && state.messages.length === 0;
      if (!showWelcome && opened.conversationId === undefined) return;
      update({
        failure: state.failure,
        conversationId: opened.conversationId ?? state.conversationId,
        messages: showWelcome ? [{ role: 'assistant', content: welcome }] : state.messages,
      });
    } catch {
      deps.warn?.('Tutor conversation could not be opened; continuing without a welcome message.');
    }
  }

  /** Material failures never reach the student: the chat just has no selector. */
  async function loadMaterials(sessionId: string): Promise<void> {
    try {
      const materials = await deps.api.listMaterials(sessionId);
      if (state.sessionId !== sessionId || state.status === 'disabled') return;
      update({ failure: state.failure, materials });
    } catch {
      deps.warn?.('Tutor material could not be listed; continuing without a selector.');
    }
  }

  async function run(request: TutorRequest, append: boolean): Promise<boolean> {
    const before = state.messages;
    pending = request;
    retryRequest = undefined;
    update({
      status: 'waiting',
      messages: append
        ? [...state.messages, { role: 'user', content: request.message }]
        : state.messages,
    });
    try {
      const response = await deps.api.ask(request);
      if (pending !== request) return false;
      pending = undefined;
      update({
        status: response.state,
        conversationId: response.conversationId,
        messages: [...state.messages, { role: 'assistant', content: response.message }],
      });
      return true;
    } catch (error) {
      if (pending !== request) return false;
      pending = undefined;
      const failure = describeTutorFailure(error);
      if (failure.retryable) retryRequest = request;
      recoveryRequired = ['timeout', 'unavailable', 'result-uncertain'].includes(failure.code);
      // A rejected selection never reached the tutor: take the question back out of the chat so
      // the student keeps it in the box and can fix the selection instead of retyping it.
      if (failure.code === 'invalid-selection') update({ messages: before });
      fail(error);
      return false;
    }
  }

  const resetOpening = (): void => {
    materialsFor = undefined;
    openedFor = undefined;
    opening = undefined;
    openInFlight = false;
  };

  return {
    get: () => state,
    open() {
      const sessionId = state.sessionId;
      if (sessionId === undefined || state.status === 'disabled') return Promise.resolve();
      if (openedFor === sessionId && opening !== undefined) return opening;
      if (materialsFor !== sessionId) {
        materialsFor = sessionId;
        void loadMaterials(sessionId);
      }
      openedFor = sessionId;
      openInFlight = true;
      const attempt = openOnce(sessionId).finally(() => {
        if (openedFor === sessionId) openInFlight = false;
      });
      opening = attempt;
      return attempt;
    },
    setSession(sessionId, policyOrEnabled) {
      if (sessionId === undefined) {
        if (state.sessionId === undefined) return;
        pending = undefined;
        retryRequest = undefined;
        resetOpening();
        update({
          sessionId: undefined,
          status: 'idle',
          messages: [],
          conversationId: undefined,
          materials: [],
          selectedMaterialIds: [],
        });
        return;
      }
      const enabled =
        policyOrEnabled === undefined
          ? true
          : typeof policyOrEnabled === 'boolean'
            ? policyOrEnabled
            : isTutorPolicyEnabled(policyOrEnabled);
      if (
        sessionId === state.sessionId &&
        (enabled ? state.status !== 'disabled' : state.status === 'disabled')
      ) {
        return;
      }
      pending = undefined;
      retryRequest = undefined;
      resetOpening();
      if (!enabled) {
        update({
          sessionId,
          status: 'disabled',
          messages: [],
          conversationId: undefined,
          materials: [],
          selectedMaterialIds: [],
          failure: describeTutorFailure(new TutorError('disabled')),
        });
      } else {
        update({
          sessionId,
          status: 'idle',
          messages: [],
          conversationId: undefined,
          materials: [],
          selectedMaterialIds: [],
        });
      }
    },
    selectMaterials(ids) {
      const listed = new Set(state.materials.map((material) => material.id));
      const selected = [...new Set(ids)]
        .filter((id) => listed.has(id))
        .slice(0, TUTOR_MAX_DOCUMENT_IDS);
      update({ failure: state.failure, selectedMaterialIds: selected });
    },
    setOnline(online) {
      update({ online, failure: state.failure });
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    async send(message) {
      if (retryRequest !== undefined && recoveryRequired) return false;
      if (openInFlight) await opening;
      if (!ready() || state.sessionId === undefined) return false;
      const content = message.trim();
      if (content.length === 0 || content.length > 2000) {
        fail(new TutorError('invalid-message'));
        return false;
      }
      return run(
        {
          sessionId: state.sessionId,
          clientRequestId: deps.newRequestId(),
          message: content,
          ...(state.selectedMaterialIds.length > 0
            ? { documentIds: state.selectedMaterialIds }
            : {}),
        },
        true,
      );
    },
    async retry() {
      if (retryRequest === undefined || !ready()) return false;
      return run(retryRequest, false);
    },
  };
}
