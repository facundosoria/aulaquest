/** Turn budget of the assistant per challenge: GET and PUT `/challenges/{challengeId}/assistant-usage-budget`. */
export interface AssistantUsageBudget {
  readonly challengeId: string;
  readonly maxTurns: number | null;
  readonly updatedAt: string | null;
}

/** Full replacement of the budget; `null` means unlimited turns. */
export interface AssistantUsageBudgetRequest {
  readonly maxTurns: number | null;
}

/** Smallest number of turns the backend accepts. */
export const ASSISTANT_USAGE_BUDGET_MIN = 1;

/** Largest number the backend can store: the turns are a Java `Integer`. There is no product ceiling. */
export const ASSISTANT_USAGE_BUDGET_MAX = 2_147_483_647;

/** Whether the turns have no limit or a custom one. */
export type AssistantUsageBudgetMode = 'unlimited' | 'custom';

/** State of the turns field while the teacher edits it; `value` is the text of the custom field. */
export interface AssistantUsageBudgetField {
  readonly mode: AssistantUsageBudgetMode;
  readonly value: string;
}

/** Why the field cannot be saved. */
export type AssistantUsageBudgetIssue = 'required' | 'not-integer' | 'too-small' | 'too-large';

/** @returns the field that shows a stored value; `null` is unlimited */
export function budgetFieldOf(value: number | null | undefined): AssistantUsageBudgetField {
  return value === null || value === undefined
    ? { mode: 'unlimited', value: '' }
    : { mode: 'custom', value: String(value) };
}

/**
 * Validates the field. An unlimited field is always valid; a custom one needs a whole number
 * from 1 up, with no product ceiling: the teacher decides how many turns an attempt has. The only
 * bound is the largest number the backend can store.
 * @returns the issue, or `null` when the field can be saved
 */
export function budgetIssueOf(field: AssistantUsageBudgetField): AssistantUsageBudgetIssue | null {
  if (field.mode === 'unlimited') return null;
  const trimmed = field.value.trim();
  if (trimmed === '') return 'required';
  if (!/^\d+$/.test(trimmed)) return 'not-integer';
  const value = Number(trimmed);
  if (value < ASSISTANT_USAGE_BUDGET_MIN) return 'too-small';
  if (value > ASSISTANT_USAGE_BUDGET_MAX) return 'too-large';
  return null;
}

/** @returns the number of a valid field, or `null` for an unlimited one */
export function budgetValueOf(field: AssistantUsageBudgetField): number | null {
  return field.mode === 'unlimited' ? null : Number(field.value.trim());
}

/** Whether two fields mean the same limit; the text of an unlimited field does not matter. */
export function budgetFieldsEqual(
  a: AssistantUsageBudgetField,
  b: AssistantUsageBudgetField,
): boolean {
  if (a.mode !== b.mode) return false;
  return a.mode === 'unlimited' || a.value.trim() === b.value.trim();
}

/** @returns the request for a valid field */
export function budgetRequestOf(field: AssistantUsageBudgetField): AssistantUsageBudgetRequest {
  return { maxTurns: budgetValueOf(field) };
}
