/**
 * Port of the AI assistant that Copilot Chat reaches through the local shim (contract 3.6): one
 * endpoint, `POST .../assessment/sessions/{sessionId}/ai/completions`, JSON in phase 2 and SSE in
 * phase 3. The session token is added by the adapter in the main process; nothing here carries it.
 */

import type { AiBudget } from '@tpi/contracts';

export type AssistantRole = 'system' | 'user' | 'assistant' | 'tool';

/** A tool call the model made, in the OpenAI request/response shape. */
export interface AssistantToolCall {
  readonly id: string;
  readonly type: 'function';
  readonly function: { readonly name: string; readonly arguments: string };
}

export interface AssistantChatMessage {
  readonly role: AssistantRole;
  /** Text, or `null` for an assistant message that only carries tool calls. */
  readonly content: string | null;
  readonly name?: string;
  readonly tool_call_id?: string;
  readonly tool_calls?: readonly AssistantToolCall[];
}

export interface AssistantToolDefinition {
  readonly type: 'function';
  readonly function: {
    readonly name: string;
    readonly description?: string;
    readonly parameters?: Readonly<Record<string, unknown>>;
  };
}

/** How the model may use the tools: a mode, or one function the request declares in `tools`. */
export type AssistantToolChoice =
  | 'none'
  | 'auto'
  | 'required'
  | { readonly type: 'function'; readonly function: { readonly name: string } };

/** The subset of the OpenAI chat-completions request that Copilot emits (OpenAI spelling kept). */
export interface AssistantChatRequest {
  readonly model: string;
  readonly stream: boolean;
  readonly messages: readonly AssistantChatMessage[];
  readonly tools?: readonly AssistantToolDefinition[];
  readonly tool_choice?: AssistantToolChoice;
  readonly max_tokens?: number;
  readonly temperature?: number;
  readonly top_p?: number;
  readonly stop?: string | readonly string[];
}

/** What the controller hands the port after validating the frame from the IDE. */
export interface AssistantCompletionRequest {
  readonly sessionId: string;
  /** `Idempotency-Key`: the step id the shim generated. Same key and same body replay the answer. */
  readonly stepId: string;
  /** Per user turn (phase 3): `X-AI-Turn-Id`. */
  readonly turnId?: string;
  readonly body: AssistantChatRequest;
}

/** `chat.completion` as practical answers it (phase 2). */
export interface AssistantCompletion {
  readonly id: string;
  readonly object: 'chat.completion';
  readonly created: number;
  readonly model: string;
  readonly choices: readonly {
    readonly index: number;
    readonly message: {
      readonly role: 'assistant';
      readonly content: string | null;
      readonly tool_calls?: readonly AssistantToolCall[];
    };
    readonly finish_reason: string | null;
  }[];
  readonly usage?: {
    readonly prompt_tokens: number;
    readonly completion_tokens: number;
    readonly total_tokens: number;
  };
  /** The attempt's turn budget (and steps used) after this step, from the `X-AI-Budget-*` headers; absent without budget. */
  readonly budget?: AiBudget;
}

/** The SSE events of contract 3.6 (phase 3), camelCased. */
export type AssistantStreamEvent =
  | { readonly type: 'text_delta'; readonly stepId: string; readonly text: string }
  | {
      readonly type: 'tool_call';
      readonly stepId: string;
      readonly toolCall: { readonly id: string; readonly name: string; readonly arguments: string };
      readonly allowed: boolean;
    }
  | {
      readonly type: 'usage';
      readonly stepId: string;
      readonly promptTokens: number;
      readonly completionTokens: number;
    }
  | { readonly type: 'end'; readonly stepId: string; readonly finishReason: string }
  /** Not an SSE event: the budget of the attempt after this step, read from the response headers. */
  | { readonly type: 'budget'; readonly budget: AiBudget };

export interface AiAssistantPort {
  /** Phase 2: the complete answer of one step (`stream=false`). */
  complete(request: AssistantCompletionRequest, signal?: AbortSignal): Promise<AssistantCompletion>;
  /**
   * Phase 3: the real SSE of one step. Resolves when the stream ends; `onEvent` is called in order.
   * Aborting `signal` closes the connection (the caller also posts the cancel).
   */
  stream(
    request: AssistantCompletionRequest,
    onEvent: (event: AssistantStreamEvent) => void,
    signal: AbortSignal,
  ): Promise<void>;
  /** `POST .../ai/completions/{step_id}/cancel` -> 202. Best effort: never throws for a gone step. */
  cancel(sessionId: string, stepId: string): Promise<void>;
}
