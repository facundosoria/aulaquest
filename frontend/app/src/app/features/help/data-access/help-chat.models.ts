import { HelpGuide } from '../../../core/ui/help-steps/help-steps.models';

import { errorStatus } from '../../../core/http/user-error-message';

/**
 * Longest message the help chat takes, in characters. A help question is a sentence or two, so
 * the composer stops at 1000, well under the 2000 llm-service refuses with a 400
 * (`HelpChatRequest.MAX_MESSAGE_LENGTH`).
 */
export const HELP_CHAT_MAX_LENGTH = 1000;

/** `POST /llm/v1/help/chat` body. `session_id` is absent on the first message. */
export interface HelpChatRequest {
  readonly session_id?: string;
  readonly message: string;
}

/**
 * `POST /llm/v1/help/chat` answer. `reply` is plain text written from fixed phrases and the
 * manual: the numbered options it offers and the "seguir" invitation are part of the text, not
 * separate fields. The server sends `session_id`; the case interceptor turns it into `sessionId`.
 */
export interface HelpChatResponse {
  readonly sessionId: string;
  readonly reply: string;
  readonly guide?: HelpGuide;
}

/** One line of the conversation as the panel shows it. */
export interface HelpChatMessage {
  readonly id: string;
  readonly role: 'student' | 'help';
  readonly text: string;
  readonly guide?: HelpGuide;
}

/**
 * Why a message got no answer. llm-service has no quota or credit failure for the help chat (its
 * only model call is the local embedding), so the set is short.
 *
 * - `forbidden`: 403, the person has none of the help grants. A 401 is not this: the session
 *   expired and the auth flow takes over, so the chat must not hide itself for good.
 * - `unavailable`: 404 without a session, the request has no organization to answer from.
 * - `blocked`: 400, the message was refused (too long or empty).
 * - `failed`: anything else; it can be retried.
 */
export type HelpChatFailure = 'forbidden' | 'unavailable' | 'blocked' | 'failed';

/**
 * Maps a failed `POST /help/chat` to what the panel tells. A 404 is two different things:
 * with a `session_id` the session is gone (expired or closed) and the caller opens a new one
 * (`sessionExpired`); without one, there is no organization to answer from.
 */
export function helpChatFailure(
  error: unknown,
  hadSession: boolean,
): HelpChatFailure | 'sessionExpired' {
  const status = errorStatus(error);
  if (status === 404) return hadSession ? 'sessionExpired' : 'unavailable';
  if (status === 403) return 'forbidden';
  if (status === 400) return 'blocked';
  return 'failed';
}
