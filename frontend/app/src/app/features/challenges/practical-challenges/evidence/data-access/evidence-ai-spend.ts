import { AiUsage, hasAiActivity } from './evidence-ai-usage';

/** What an attempt spent of AI: tokens, steps and the turns of the budget. */
export interface AiSpend {
  readonly tokens: number;
  readonly promptTokens: number;
  readonly completionTokens: number;
  readonly steps: number;
  /** Turns used against the budget; null when the attempt has no budget. */
  readonly turnsUsed: number | null;
  /** The turn limit; null when the budget is unlimited or absent. */
  readonly turnsMax: number | null;
  /** Share of the limit used, 0 to 100; undefined without a limit, so no bar is drawn. */
  readonly turnsPercent: number | undefined;
}

const PERCENT = 100;

const count = (value: number | null | undefined): number =>
  typeof value === 'number' && Number.isFinite(value) ? Math.max(0, value) : 0;

/**
 * The AI spend of an attempt, for the summary band. Steps come from the budget when there is one (it
 * counts every step of the attempt), else from the usage read.
 * @param usage the AI usage read of the attempt
 * @returns the spend, or null when the attempt has no AI activity
 */
export function aiSpend(usage: AiUsage | null | undefined): AiSpend | null {
  if (!usage || !hasAiActivity(usage)) return null;
  const promptTokens = count(usage.promptTokens);
  const completionTokens = count(usage.completionTokens);
  const budget = usage.aiBudget ?? null;
  const turnsMax = budget && budget.turnsMax !== null ? count(budget.turnsMax) : null;
  const turnsUsed = budget ? count(budget.turnsUsed) : null;
  return {
    tokens: promptTokens + completionTokens,
    promptTokens,
    completionTokens,
    steps: budget ? count(budget.stepsUsed) : count(usage.steps),
    turnsUsed,
    turnsMax,
    turnsPercent:
      turnsUsed !== null && turnsMax
        ? Math.min(PERCENT, Math.round((turnsUsed * PERCENT) / turnsMax))
        : undefined,
  };
}

/**
 * The question that opened each AI turn, by turn id, to name the rows of the timeline.
 * @param usage the AI usage read of the attempt
 * @returns the questions of the turns that carry one
 */
export function turnQuestions(usage: AiUsage | null | undefined): ReadonlyMap<string, string> {
  const questions = new Map<string, string>();
  for (const turn of usage?.turns ?? []) {
    const question = turn.questionPreview?.trim();
    if (turn.turnId && question) questions.set(turn.turnId, question);
  }
  return questions;
}
