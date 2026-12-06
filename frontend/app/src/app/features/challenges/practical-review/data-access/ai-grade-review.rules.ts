import type { AiEvaluationDimensionDetail } from '../../../courses/data-access/ai-grade-review.models';

/** A change bigger than this many points of a dimension is confirmed next to its field. */
export const LARGE_CHANGE_POINTS = 20;

/** Longest reason the backend accepts. */
export const MAX_REASON_LENGTH = 2000;

/** What is wrong with a typed score. */
export type ScoreProblem = 'required' | 'integer' | 'range';

/** What is wrong with the reason. */
export type ReasonProblem = 'required' | 'tooLong';

/**
 * Reads a typed score of a dimension: a whole number from 0 to 100.
 *
 * @param text what the teacher typed
 * @returns the score, or why it is not one
 */
export function readScore(text: string): { value: number } | { problem: ScoreProblem } {
  const trimmed = text.trim();
  if (trimmed === '') return { problem: 'required' };
  if (!/^-?\d+$/.test(trimmed)) return { problem: 'integer' };
  const value = Number(trimmed);
  return value < 0 || value > 100 ? { problem: 'range' } : { value };
}

/** One dimension of the correction: what the AI gave, what is typed and how far it goes, recalculated as the teacher types. */
export interface CorrectionRow {
  readonly key: string;
  readonly label: string;
  readonly weight: number;
  /** The score the AI gave. */
  readonly ai: number;
  readonly typed: string;
  /** The typed score; null while it is not a valid one. */
  readonly value: number | null;
  readonly problem: ScoreProblem | null;
  /** Points over the AI's score; null while the typed score is not valid. */
  readonly delta: number | null;
  /** The change is bigger than {@link LARGE_CHANGE_POINTS}, so it asks for a confirmation. */
  readonly large: boolean;
}

/**
 * The dimensions of a correction with the live difference of each against the AI's score.
 *
 * @param dimensions the dimensions of the evaluation
 * @param typed what the teacher typed, by key; a dimension not typed keeps the AI's score
 */
export function correctionRows(
  dimensions: readonly AiEvaluationDimensionDetail[],
  typed: Readonly<Record<string, string>>,
): CorrectionRow[] {
  return dimensions.map(dimension => {
    const text = typed[dimension.key] ?? String(dimension.score);
    const read = readScore(text);
    const value = 'value' in read ? read.value : null;
    const delta = value === null ? null : value - dimension.score;
    return {
      key: dimension.key,
      label: dimension.label,
      weight: dimension.weight,
      ai: dimension.score,
      typed: text,
      value,
      problem: 'problem' in read ? read.problem : null,
      delta,
      large: delta !== null && Math.abs(delta) > LARGE_CHANGE_POINTS,
    };
  });
}

/**
 * The final score of a correction: the weighted mean of its dimensions, rounded to a whole number.
 *
 * @param rows the dimensions with their typed scores
 * @returns the score, or null while a dimension has no valid score or no dimension weighs
 */
export function correctedTotal(rows: readonly CorrectionRow[]): number | null {
  if (rows.length === 0 || rows.some(row => row.value === null)) return null;
  const weights = rows.reduce((sum, row) => sum + row.weight, 0);
  if (weights <= 0) return null;
  const weighted = rows.reduce((sum, row) => sum + row.weight * (row.value ?? 0), 0);
  return Math.round(weighted / weights);
}

/**
 * @param reason what the teacher wrote
 * @returns why it cannot be sent, or null when it can
 */
export function reasonProblem(reason: string): ReasonProblem | null {
  if (reason.trim() === '') return 'required';
  return reason.trim().length > MAX_REASON_LENGTH ? 'tooLong' : null;
}

/** Whether the dimensions differ from the AI's: a correction that changes nothing is a confirmation. */
export function hasChanges(rows: readonly CorrectionRow[]): boolean {
  return rows.some(row => row.delta !== null && row.delta !== 0);
}

/**
 * Whether a correction can be sent: every score valid, something changed, every big change confirmed
 * and a reason written.
 *
 * @param rows the dimensions with their typed scores
 * @param confirmed the keys of the big changes the teacher confirmed
 * @param reason what the teacher wrote
 */
export function canSendCorrection(
  rows: readonly CorrectionRow[],
  confirmed: ReadonlySet<string>,
  reason: string,
): boolean {
  return (
    rows.every(row => row.value !== null) &&
    hasChanges(rows) &&
    rows.every(row => !row.large || confirmed.has(row.key)) &&
    reasonProblem(reason) === null
  );
}
