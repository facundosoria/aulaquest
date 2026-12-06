import {
  MAX_REFERENCE_SCORE,
  MIN_REFERENCE_SCORE,
  parseReferenceScore,
  ScoreCorrection,
} from './calibration.models';

/** One score of one case in one criterion, as the "Modificar puntaje" editor lists it. */
export interface ScoreEditRow {
  /** Unique in the editor: the case and the criterion it scores. */
  key: string;
  caseId: string;
  caseLabel: string;
  /** The key of the criterion (a dimension, or the subcriterion of a modular rubric). */
  dimension: string;
  criterion: string;
  /** What the evaluator gave in the last finished run (read only). */
  evaluator: number;
  /** The teacher's reference score the run used. */
  original: number;
}

/** Why a typed score cannot be used: it is a negative number, or anything else that is not valid. */
export type ScoreError = 'negative' | 'invalid';

/** Keys that never go into a score: they would write a sign, an exponent or a decimal. */
export const BLOCKED_SCORE_KEYS: readonly string[] = ['-', '+', 'e', 'E', '.', ','];

/** The scores typed so far, by row key. They stay text until they are accepted. */
export type ScoreDraft = Readonly<Record<string, string>>;

/**
 * @param key a keyboard `key` (`KeyboardEvent.key`)
 * @returns whether it must not reach a score input
 */
export function isBlockedScoreKey(key: string): boolean {
  return BLOCKED_SCORE_KEYS.includes(key);
}

/**
 * @param text a score as typed or pasted
 * @returns null when it is a whole number from 0 to 100; `negative` when it starts with a minus
 *   sign; `invalid` for empty text, decimals, leading zeros and values off the scale
 */
export function rowError(text: string): ScoreError | null {
  const value = text.trim();
  if (value.startsWith('-')) return 'negative';
  return parseReferenceScore(value) === null ? 'invalid' : null;
}

/**
 * @param rows the rows of the editor
 * @param draft what was typed, by row key
 * @returns the rows whose score is valid and different from the teacher's original; a row that
 *   went back to its original value does not count
 */
export function changedRows(
  rows: readonly ScoreEditRow[],
  draft: ScoreDraft,
): readonly ScoreEditRow[] {
  return rows.filter(row => {
    const value = parseReferenceScore(draft[row.key] ?? '');
    return value !== null && value !== row.original;
  });
}

/**
 * @param rows the rows of the editor
 * @param draft what was typed, by row key
 * @returns the keys of the rows with an invalid score, each with its error
 */
export function rowErrors(
  rows: readonly ScoreEditRow[],
  draft: ScoreDraft,
): ReadonlyMap<string, ScoreError> {
  const errors = new Map<string, ScoreError>();
  for (const row of rows) {
    const error = rowError(draft[row.key] ?? '');
    if (error) errors.set(row.key, error);
  }
  return errors;
}

/**
 * @param opened what the editor showed when it opened
 * @param draft what is typed now
 * @returns whether they differ in any row (ignoring spaces around the numbers)
 */
export function draftDiffers(opened: ScoreDraft, draft: ScoreDraft): boolean {
  const keys = new Set([...Object.keys(opened), ...Object.keys(draft)]);
  return [...keys].some(key => (opened[key] ?? '').trim() !== (draft[key] ?? '').trim());
}

/**
 * @param rows the rows of the editor
 * @param accepted the scores accepted so far, by row key (empty when none)
 * @returns the draft the editor opens with: the last accepted score of each row, else the
 *   teacher's original
 */
export function initialDraft(
  rows: readonly ScoreEditRow[],
  accepted: Readonly<Record<string, number>>,
): ScoreDraft {
  const draft: Record<string, string> = {};
  for (const row of rows) draft[row.key] = String(accepted[row.key] ?? row.original);
  return draft;
}

/**
 * @param rows the rows of the editor
 * @param draft valid scores, by row key
 * @returns the draft as numbers, ready to be accepted; rows with an invalid score are left out
 */
export function acceptedScores(
  rows: readonly ScoreEditRow[],
  draft: ScoreDraft,
): Record<string, number> {
  const scores: Record<string, number> = {};
  for (const row of rows) {
    const value = parseReferenceScore(draft[row.key] ?? '');
    if (value !== null) scores[row.key] = value;
  }
  return scores;
}

/**
 * @param rows the rows of the editor
 * @param accepted the accepted scores, by row key
 * @returns how many of them differ from the teacher's original
 */
export function acceptedChanges(
  rows: readonly ScoreEditRow[],
  accepted: Readonly<Record<string, number>>,
): number {
  return rows.filter(row => row.key in accepted && accepted[row.key] !== row.original).length;
}

/**
 * @param rows the rows of the editor
 * @param accepted the accepted scores, by row key
 * @param reasonOf the automatic reason a changed score is kept with, from its old and new value
 * @returns one correction per changed score, in the order of the rows
 */
export function toCorrections(
  rows: readonly ScoreEditRow[],
  accepted: Readonly<Record<string, number>>,
  reasonOf: (change: { from: number; to: number }) => string,
): ScoreCorrection[] {
  return rows
    .filter(row => row.key in accepted && accepted[row.key] !== row.original)
    .map(row => ({
      case_id: row.caseId,
      dimension: row.dimension,
      from: row.original,
      to: accepted[row.key],
      reason: reasonOf({ from: row.original, to: accepted[row.key] }),
    }));
}

/** The range every score lives in, for the input and its description. */
export const SCORE_RANGE = { min: MIN_REFERENCE_SCORE, max: MAX_REFERENCE_SCORE } as const;
