/**
 * The consultation budget the mock attempt reports, from `MOCK_AI_BUDGET`, so the robot wear and the chat ring can be
 * tried by hand in the whole app without a backend. Format `used/max` (`1/5`), or just `used` (or `used/inf`) for
 * unlimited consultations. Unset or unreadable means the attempt has no budget at all (the platform sends no `ai_budget`).
 */
export interface MockAiBudgetWire {
  readonly turns_used: number;
  readonly turns_max: number | null;
  readonly steps_used: number;
}

const COUNT = /^\d+$/;

export function mockAiBudget(raw: string | undefined): MockAiBudgetWire | undefined {
  if (raw === undefined) return undefined;
  const [used, max, ...rest] = raw.trim().split('/');
  if (used === undefined || !COUNT.test(used) || rest.length > 0) return undefined;
  const turnsUsed = Number(used);
  if (max === undefined || max.toLowerCase() === 'inf' || max === '') {
    return { turns_used: turnsUsed, turns_max: null, steps_used: turnsUsed * 4 };
  }
  if (!COUNT.test(max) || Number(max) < 1) return undefined;
  return { turns_used: turnsUsed, turns_max: Number(max), steps_used: turnsUsed * 4 };
}
