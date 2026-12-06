import { failureAnswer, Level, LEVELS } from './calibration.models';
import { ReviewCase } from './bundle-review';
import { adjustToWholeTotal } from './rubric-weights';

/**
 * What the teacher edits in the review, before calibrating: the criteria (name, description, weight
 * and the three levels) and each test case (the conversation turn by turn, the scores and their
 * justifications). The limits are the ones llm-service applies when it loads the file
 * (`BundleDimensionsReader`, `BundleAnchorsReader`, `RubricBundleV2CasesReader`), so what passes
 * here passes there.
 */
export const REVIEW_LIMITS = {
  name: 120,
  description: 1000,
  levelText: 1000,
  turnText: 2000,
  justification: 2000,
  minTurns: 2,
  maxTurns: 12,
  minScore: 0,
  maxScore: 100,
  weightTotal: 100,
} as const;

/** A message the form shows, as an i18n key with its values. */
export interface FieldError {
  key: string;
  params?: Record<string, string | number>;
}

/** The errors of a section by field, keyed by the JSON pointer the server uses (`/dimensions/0/name`). */
export type FieldErrors = Readonly<Record<string, FieldError>>;

/** Where a section stands: nothing to save, edited, being saved, just saved, or failed. */
export type SaveStatus = 'clean' | 'dirty' | 'saving' | 'saved' | 'error';

const E = 'calibrationFlow.edit.error';

/** One of the three levels of a criterion. */
export interface LevelDraft {
  behavior: string;
  example: string;
  score: number | null;
}

/** A criterion as it is edited. The key does not change: the cases' scores use it. */
export interface CriterionDraft {
  key: string;
  name: string;
  description: string;
  weight: number | null;
  levels: Record<Level, LevelDraft>;
}

/** The criterion as the rubric read from the server gives it. */
export interface RubricSourceDimension {
  key: string;
  label?: string | null;
  criterion?: string | null;
  weight?: number | null;
  anchors?: Partial<
    Record<
      Level,
      { behavior: string | null; example: string | null; reference_score: number | null } | null
    >
  > | null;
}

/** @returns the criteria of the rubric as editable drafts */
export function criteriaFromRubric(dimensions: readonly RubricSourceDimension[]): CriterionDraft[] {
  return dimensions.map(dimension => ({
    key: dimension.key,
    name: dimension.label ?? dimension.key,
    description: dimension.criterion ?? '',
    weight: dimension.weight ?? null,
    levels: {
      low: levelOf(dimension.anchors?.low),
      medium: levelOf(dimension.anchors?.medium),
      high: levelOf(dimension.anchors?.high),
    },
  }));
}

function levelOf(
  anchor:
    | { behavior: string | null; example: string | null; reference_score: number | null }
    | null
    | undefined,
): LevelDraft {
  return {
    behavior: anchor?.behavior ?? '',
    example: anchor?.example ?? '',
    score: anchor?.reference_score ?? null,
  };
}

/** @returns whether the typed value is a score the server takes: a whole number from 0 to 100 */
export function isScore(value: number | null | undefined): value is number {
  return (
    typeof value === 'number' &&
    Number.isInteger(value) &&
    value >= REVIEW_LIMITS.minScore &&
    value <= REVIEW_LIMITS.maxScore
  );
}

/** @returns the weights of the drafts, their total (2 decimals) and what is left to reach 100 */
export function criteriaTotal(drafts: readonly CriterionDraft[]): {
  total: number;
  missing: number;
} {
  const total = Math.round(drafts.reduce((sum, item) => sum + (item.weight ?? 0), 0) * 100) / 100;
  return { total, missing: Math.round((REVIEW_LIMITS.weightTotal - total) * 100) / 100 };
}

/**
 * @returns how much each criterion counts, in percent of the total of the weights (rounded, as the
 *   copilot shows it), or null for a criterion without a valid weight
 */
export function criteriaShares(drafts: readonly CriterionDraft[]): (number | null)[] {
  const total = criteriaTotal(drafts).total;
  return drafts.map(item =>
    total > 0 && item.weight !== null && item.weight > 0
      ? Math.round((item.weight * 100) / total)
      : null,
  );
}

/** @returns whether the server adjusted the weights to add up to 100 when it saved them */
export function weightsWereAdjusted(warnings: readonly { code?: unknown }[] | undefined): boolean {
  return (warnings ?? []).some(warning => warning.code === 'WEIGHTS_NORMALIZED');
}

/** "Ajustar a 100": scales the weights proportionally to whole numbers that add up to 100. */
export function adjustWeights(drafts: readonly CriterionDraft[]): CriterionDraft[] {
  const adjusted = adjustToWholeTotal(drafts.map(item => item.weight));
  return drafts.map((item, index) => ({ ...item, weight: adjusted[index] ?? item.weight }));
}

function tooLong(value: string, max: number): FieldError | null {
  return value.length > max ? { key: `${E}.tooLong`, params: { max } } : null;
}

function blank(value: string): boolean {
  return value.trim() === '';
}

/**
 * @returns the errors of the criteria by field, with the same rules as the server's save: name,
 *   description and the text of each level are required and bounded; the weights are above 0 with
 *   at most 2 decimals (they do not have to add up to 100: the server scales them when saved); the
 *   scores of the levels go low < medium < high
 */
export function validateCriteria(drafts: readonly CriterionDraft[]): FieldErrors {
  const errors: Record<string, FieldError> = {};
  drafts.forEach((item, index) => {
    const at = `/dimensions/${index}`;
    textRule(errors, `${at}/name`, item.name, REVIEW_LIMITS.name);
    textRule(errors, `${at}/description`, item.description, REVIEW_LIMITS.description);
    const weight = item.weight;
    if (weight === null || Number.isNaN(weight)) errors[`${at}/weight`] = { key: `${E}.required` };
    else if (weight <= 0) errors[`${at}/weight`] = { key: `${E}.weightRange` };
    else if (Math.round(weight * 100) / 100 !== weight)
      errors[`${at}/weight`] = { key: `${E}.weightDecimals` };
    for (const level of LEVELS) {
      const draft = item.levels[level];
      textRule(errors, `${at}/levels/${level}/behavior`, draft.behavior, REVIEW_LIMITS.levelText);
      textRule(errors, `${at}/levels/${level}/example`, draft.example, REVIEW_LIMITS.levelText);
      if (!isScore(draft.score)) errors[`${at}/levels/${level}/reference_score`] = scoreError();
    }
    const [low, medium, high] = LEVELS.map(level => item.levels[level].score);
    if (isScore(low) && isScore(medium) && isScore(high) && !(low < medium && medium < high))
      errors[`${at}/levels`] = { key: `${E}.levelsOrder` };
  });
  return errors;
}

function textRule(
  errors: Record<string, FieldError>,
  path: string,
  value: string,
  max: number,
): void {
  const problem = blank(value) ? { key: `${E}.required` } : tooLong(value, max);
  if (problem) errors[path] = problem;
}

function scoreError(): FieldError {
  return {
    key: `${E}.score`,
    params: { min: REVIEW_LIMITS.minScore, max: REVIEW_LIMITS.maxScore },
  };
}

/** @returns the body of `PUT .../review/rubric` for the criteria */
export function criteriaPayload(drafts: readonly CriterionDraft[]): unknown[] {
  return drafts.map(item => ({
    key: item.key,
    name: item.name.trim(),
    description: item.description.trim(),
    weight: item.weight,
    levels: Object.fromEntries(
      LEVELS.map(level => [
        level,
        {
          behavior: item.levels[level].behavior.trim(),
          example: item.levels[level].example.trim(),
          reference_score: item.levels[level].score,
        },
      ]),
    ),
  }));
}

/** @returns whether two lists of drafts hold the same text and numbers */
export function sameDrafts<T>(a: readonly T[], b: readonly T[]): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

/** A turn of a conversation as it is edited; `id` only keeps the row while it moves. */
export interface TurnDraft {
  id: number;
  role: 'STUDENT' | 'TUTOR';
  content: string;
}

/** A test case as it is edited. */
export interface CaseDraft {
  turns: TurnDraft[];
  scores: Record<string, number | null>;
  reasons: Record<string, string>;
}

/** @returns the case as an editable draft, with the criteria of the rubric */
export function caseFromItem(item: ReviewCase, keys: readonly string[]): CaseDraft {
  return {
    turns: [...item.transcript]
      .sort((a, b) => a.position - b.position)
      .map((turn, index) => ({
        id: index,
        role: turn.role === 'TUTOR' ? 'TUTOR' : 'STUDENT',
        content: turn.content,
      })),
    scores: Object.fromEntries(keys.map(key => [key, item.reference_scores[key] ?? null])),
    reasons: Object.fromEntries(keys.map(key => [key, item.score_justifications?.[key] ?? ''])),
  };
}

/** @returns a draft with a new empty turn at the end, of the role that answers the last one */
export function addTurn(draft: CaseDraft): CaseDraft {
  if (draft.turns.length >= REVIEW_LIMITS.maxTurns) return draft;
  const last = draft.turns.at(-1);
  const id = Math.max(-1, ...draft.turns.map(turn => turn.id)) + 1;
  return {
    ...draft,
    turns: [
      ...draft.turns,
      { id, role: last?.role === 'STUDENT' ? 'TUTOR' : 'STUDENT', content: '' },
    ],
  };
}

/** @returns a draft without the turn (never below the minimum) */
export function removeTurn(draft: CaseDraft, id: number): CaseDraft {
  if (draft.turns.length <= REVIEW_LIMITS.minTurns) return draft;
  return { ...draft, turns: draft.turns.filter(turn => turn.id !== id) };
}

/** @returns a draft with the turn moved one place up (`-1`) or down (`1`) */
export function moveTurn(draft: CaseDraft, id: number, step: -1 | 1): CaseDraft {
  const from = draft.turns.findIndex(turn => turn.id === id);
  const to = from + step;
  if (from < 0 || to < 0 || to >= draft.turns.length) return draft;
  const turns = [...draft.turns];
  [turns[from], turns[to]] = [turns[to], turns[from]];
  return { ...draft, turns };
}

/**
 * @returns the errors of the case by field: 2 to 12 turns, each with text up to its limit, at least
 *   one of the student and one of the tutor; a whole score from 0 to 100 for each criterion and a
 *   justification within its limit
 */
export function validateCase(draft: CaseDraft, keys: readonly string[]): FieldErrors {
  const errors: Record<string, FieldError> = {};
  if (draft.turns.length < REVIEW_LIMITS.minTurns || draft.turns.length > REVIEW_LIMITS.maxTurns)
    errors['/transcript'] = {
      key: `${E}.turnCount`,
      params: { min: REVIEW_LIMITS.minTurns, max: REVIEW_LIMITS.maxTurns },
    };
  else if (
    !draft.turns.some(turn => turn.role === 'STUDENT') ||
    !draft.turns.some(turn => turn.role === 'TUTOR')
  )
    errors['/transcript'] = { key: `${E}.roles` };
  draft.turns.forEach((turn, index) =>
    textRule(errors, `/transcript/${index}/content`, turn.content, REVIEW_LIMITS.turnText),
  );
  for (const key of keys) {
    if (!isScore(draft.scores[key])) errors[`/reference_scores/${key}`] = scoreError();
    const reason = tooLong(draft.reasons[key] ?? '', REVIEW_LIMITS.justification);
    if (reason) errors[`/score_justifications/${key}`] = reason;
  }
  return errors;
}

/** @returns the body of `PUT .../review/cases/{id}` for the case */
export function casePayload(draft: CaseDraft, keys: readonly string[]): unknown {
  return {
    transcript: draft.turns.map(turn => ({ role: turn.role, content: turn.content.trim() })),
    reference_scores: Object.fromEntries(keys.map(key => [key, draft.scores[key]])),
    score_justifications: Object.fromEntries(
      keys.map(key => [key, (draft.reasons[key] ?? '').trim()]),
    ),
  };
}

/**
 * @param score the typed score
 * @param anchors the scores of the low, medium and high levels of the criterion
 * @returns the level whose anchor is nearest to the score (the lower one on a tie), or null when
 *   the score is not valid or the criterion has no anchors
 */
export function levelOfScore(
  score: number | null | undefined,
  anchors: Partial<Record<Level, number | null>>,
): Level | null {
  if (!isScore(score)) return null;
  let nearest: Level | null = null;
  let gap = Infinity;
  for (const level of LEVELS) {
    const anchor = anchors[level];
    if (typeof anchor !== 'number') continue;
    if (Math.abs(score - anchor) < gap) {
      gap = Math.abs(score - anchor);
      nearest = level;
    }
  }
  return nearest;
}

/** How a typed score compares with another one: the difference in points and its direction. */
export function pointsAway(
  score: number | null | undefined,
  other: number | null | undefined,
): number | null {
  return isScore(score) && typeof other === 'number' ? score - other : null;
}

const SERVER_CODES: Record<string, string> = {
  REQUIRED: 'required',
  TOO_LONG: 'serverTooLong',
  OUT_OF_RANGE: 'serverRange',
  INVALID_TYPE: 'serverInvalid',
  INVALID_VALUE: 'serverInvalid',
  LEVELS_NOT_ORDERED: 'levelsOrder',
  WEIGHTS_SUM_INVALID: 'weightTotalServer',
  ROLES_MISSING: 'roles',
  KEYS_MISMATCH: 'serverInvalid',
  KEYS_CHANGED: 'serverInvalid',
};

/**
 * @param failure a failed save
 * @returns the errors by field the server gave (422), in the words of the form; empty for any
 *   other failure
 */
export function serverFieldErrors(failure: unknown): FieldErrors {
  const answer = failureAnswer(failure);
  const list = answer?.body?.['errors'];
  if (answer?.status !== 422 || !Array.isArray(list)) return {};
  const errors: Record<string, FieldError> = {};
  for (const entry of list as { field?: unknown; code?: unknown }[]) {
    if (typeof entry.field !== 'string') continue;
    const code = typeof entry.code === 'string' ? SERVER_CODES[entry.code] : undefined;
    errors[entry.field] = { key: `${E}.${code ?? 'serverInvalid'}` };
  }
  return errors;
}

/** @returns the kind of failure to say in words next to the save button */
export function saveFailure(
  failure: unknown,
): 'stale' | 'calibrated' | 'invalid' | 'forbidden' | 'failed' {
  const answer = failureAnswer(failure);
  const code = answer?.body?.['code'];
  if (answer?.status === 409)
    return code === 'LLM_CALIBRATION_DRAFT_NOT_EDITABLE' || code === 'LLM_RESOURCE_NOT_DRAFT'
      ? 'calibrated'
      : 'stale';
  if (answer?.status === 422) return 'invalid';
  if (answer?.status === 403) return 'forbidden';
  return 'failed';
}
