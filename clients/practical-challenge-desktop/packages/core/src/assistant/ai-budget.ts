import type { AiBudget } from '@tpi/contracts';

/** Headers the platform adds to every assistant step of an attempt that has a turn budget. */
export const AI_BUDGET_TURNS_USED_HEADER = 'X-AI-Budget-Turns-Used';
export const AI_BUDGET_TURNS_MAX_HEADER = 'X-AI-Budget-Turns-Max';
export const AI_BUDGET_STEPS_USED_HEADER = 'X-AI-Budget-Steps-Used';

/** The part of `Headers` the parser reads. */
interface HeaderSource {
  get(name: string): string | null;
}

/** A header holding only decimal digits, as a safe integer; anything else is `undefined`. */
function integerOf(value: string | null): number | undefined {
  if (value === null || !/^\d{1,15}$/.test(value.trim())) return undefined;
  return Number(value.trim());
}

/**
 * Reads the budget of the attempt off the response headers of one assistant step.
 *
 * Returns `undefined` (no budget, the old behaviour) when the platform did not send the two `Used`
 * headers, or when any header it did send is malformed: the budget only informs the student, the server
 * is the one that enforces it, so a doubtful reading is never turned into a number. A missing `Max`
 * header means the turns are unlimited (`null`). The steps are only a metric and have no maximum. A `Max` of zero is not a valid limit and counts as
 * malformed.
 */
export function parseAiBudgetHeaders(headers: HeaderSource): AiBudget | undefined {
  const turnsUsedRaw = headers.get(AI_BUDGET_TURNS_USED_HEADER);
  const stepsUsedRaw = headers.get(AI_BUDGET_STEPS_USED_HEADER);
  if (turnsUsedRaw === null && stepsUsedRaw === null) return undefined;
  const turnsUsed = integerOf(turnsUsedRaw);
  const stepsUsed = integerOf(stepsUsedRaw);
  if (turnsUsed === undefined || stepsUsed === undefined) return undefined;
  const turnsMaxRaw = headers.get(AI_BUDGET_TURNS_MAX_HEADER);
  let turnsMax: number | null = null;
  if (turnsMaxRaw !== null) {
    const value = integerOf(turnsMaxRaw);
    if (value === undefined || value < 1) return undefined;
    turnsMax = value;
  }
  return { turnsUsed, turnsMax, stepsUsed };
}
