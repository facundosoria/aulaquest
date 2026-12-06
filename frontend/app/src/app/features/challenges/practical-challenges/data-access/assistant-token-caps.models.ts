/** Token limit of the assistant per challenge: GET and PUT `/challenges/{challengeId}/assistant-token-caps`. */
export interface AssistantTokenCaps {
  readonly challengeId: string;
  readonly socraticTutorMaxTokens: number | null;
  readonly assistedMaxTokens: number | null;
  readonly agentMaxTokens: number | null;
  readonly updatedAt: string | null;
}

/** Full replacement of the three caps; `null` means no cap for that level. */
export interface AssistantTokenCapsRequest {
  readonly socraticTutorMaxTokens: number | null;
  readonly assistedMaxTokens: number | null;
  readonly agentMaxTokens: number | null;
}

/** The three assistance levels the teacher caps. */
export type AssistantTokenCapLevel = 'socraticTutor' | 'assisted' | 'agent';

export const ASSISTANT_TOKEN_CAP_LEVELS: readonly AssistantTokenCapLevel[] = [
  'socraticTutor',
  'assisted',
  'agent',
];

/** Smallest and largest cap the backend accepts, in tokens. */
export const ASSISTANT_TOKEN_CAP_MIN = 1;
export const ASSISTANT_TOKEN_CAP_MAX = 100_000_000;

/** Text of the three fields while the teacher edits them. */
export type AssistantTokenCapsDraft = Record<AssistantTokenCapLevel, string>;

/** Why a field cannot be saved. */
export type AssistantTokenCapIssue = 'not-integer' | 'too-small' | 'too-large';

/** @returns the draft that shows the stored caps; an empty text is "no cap" */
export function capsDraftOf(caps: AssistantTokenCaps | null | undefined): AssistantTokenCapsDraft {
  const text = (value: number | null | undefined): string =>
    value === null || value === undefined ? '' : String(value);
  return {
    socraticTutor: text(caps?.socraticTutorMaxTokens),
    assisted: text(caps?.assistedMaxTokens),
    agent: text(caps?.agentMaxTokens),
  };
}

/**
 * Validates one field. An empty text is valid and means no cap.
 * @returns the issue, or `null` when the text is empty or a whole number inside the range
 */
export function capIssueOf(text: string): AssistantTokenCapIssue | null {
  const trimmed = text.trim();
  if (trimmed === '') return null;
  if (!/^\d+$/.test(trimmed)) return 'not-integer';
  const value = Number(trimmed);
  if (value < ASSISTANT_TOKEN_CAP_MIN) return 'too-small';
  if (value > ASSISTANT_TOKEN_CAP_MAX) return 'too-large';
  return null;
}

/** @returns the number of a valid field, or `null` for an empty one */
export function capValueOf(text: string): number | null {
  const trimmed = text.trim();
  return trimmed === '' ? null : Number(trimmed);
}

/** @returns the request for a draft whose fields are all valid */
export function capsRequestOf(draft: AssistantTokenCapsDraft): AssistantTokenCapsRequest {
  return {
    socraticTutorMaxTokens: capValueOf(draft.socraticTutor),
    assistedMaxTokens: capValueOf(draft.assisted),
    agentMaxTokens: capValueOf(draft.agent),
  };
}
