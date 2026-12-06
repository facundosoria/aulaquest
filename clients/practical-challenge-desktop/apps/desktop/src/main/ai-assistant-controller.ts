import {
  AssistantError,
  isAssistantPolicyEnabled,
  parseAssistantFrame,
  type AiAssistantPort,
  type AssistantCompletion,
  type AssistantStreamEvent,
} from '@tpi/core';

/** Trusted Electron owner of the AI assistant. The IDE cannot choose a session or supply credentials. */
export interface AssistantBridgeHandler {
  /**
   * Phase 2: one complete answer (`stream=false`). Aborting `signal` (the IDE cancelled or went away)
   * aborts the HTTP call and cancels the step on the platform.
   */
  handle(sessionId: string, request: unknown, signal?: AbortSignal): Promise<AssistantCompletion>;
  /** Phase 3: relays the real SSE events of one step, in order. */
  stream(
    sessionId: string,
    request: unknown,
    onEvent: (event: AssistantStreamEvent) => void,
    signal: AbortSignal,
  ): Promise<void>;
}

export interface AiAssistantController extends AssistantBridgeHandler {
  /** Binds the assistant to a session and its policy, or unbinds it with `undefined`. */
  setSession(sessionId: string | undefined, aiPolicy?: string): void;
}

/**
 * Main-process side of the Copilot path (contract 3.6): `shim -> runner.sock -> here -> gateway ->
 * practical`. It is the analogue of the tutor controller:
 *  - the session comes from the trusted host, never from the frame;
 *  - only `ASSISTED` and `AGENT` reach the network: `NONE`, `SOCRATIC_TUTOR` and any unknown policy
 *    are refused locally, before the frame is even parsed;
 *  - the frame is validated strictly (unknown keys are refused), and the session token is added by
 *    the HTTP adapter, never by the IDE.
 * The server enforces the policy too; this is the first barrier.
 */
export function createAiAssistantController(deps: {
  readonly api: AiAssistantPort;
  readonly warn?: (message: string) => void;
}): AiAssistantController {
  let boundSession: string | undefined;
  let boundPolicy: string | undefined;

  /** Checks the session and the policy; returns the validated frame. */
  function admit(sessionId: string, request: unknown, expectStream: boolean) {
    if (boundSession === undefined || boundSession !== sessionId) {
      throw new AssistantError('session-ended');
    }
    if (!isAssistantPolicyEnabled(boundPolicy)) {
      deps.warn?.('Refused an AI assistant request: the policy of this attempt does not allow it.');
      throw new AssistantError('policy-denied');
    }
    const frame = parseAssistantFrame(request);
    if (frame.body.stream !== expectStream) {
      throw new AssistantError(expectStream ? 'invalid-request' : 'stream-not-available');
    }
    // The per-turn limits of the server are keyed by `X-AI-Turn-Id`: a streamed step without its
    // turn is refused here too (the frame parser already refuses it), never sent without the header.
    if (expectStream && frame.turnId === undefined) throw new AssistantError('invalid-request');
    return {
      sessionId,
      stepId: frame.stepId,
      ...(frame.turnId === undefined ? {} : { turnId: frame.turnId }),
      body: frame.body,
    };
  }

  return {
    setSession(sessionId, aiPolicy) {
      boundSession = sessionId;
      boundPolicy = sessionId === undefined ? undefined : aiPolicy;
    },
    async handle(sessionId, request, signal) {
      const admitted = admit(sessionId, request, false);
      // A cancelled step is also cancelled on the platform, so it stops spending tokens.
      const onAbort = (): void => {
        void deps.api.cancel(sessionId, admitted.stepId);
      };
      signal?.addEventListener('abort', onAbort, { once: true });
      let completion: AssistantCompletion;
      try {
        completion = await deps.api.complete(admitted, signal);
      } finally {
        signal?.removeEventListener('abort', onAbort);
      }
      // The session may have ended while the step was in flight: its answer is not delivered.
      if (boundSession !== sessionId) throw new AssistantError('session-ended');
      return completion;
    },
    async stream(sessionId, request, onEvent, signal) {
      const admitted = admit(sessionId, request, true);
      // A cancelled step is also cancelled on the platform, so it stops spending tokens.
      const onAbort = (): void => {
        void deps.api.cancel(sessionId, admitted.stepId);
      };
      signal.addEventListener('abort', onAbort, { once: true });
      try {
        await deps.api.stream(
          admitted,
          (event) => {
            if (boundSession === sessionId) onEvent(event);
          },
          signal,
        );
      } finally {
        signal.removeEventListener('abort', onAbort);
      }
      if (boundSession !== sessionId) throw new AssistantError('session-ended');
    },
  };
}
