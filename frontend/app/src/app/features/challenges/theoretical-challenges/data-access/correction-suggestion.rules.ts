import { GradeScale, formatInScale, toScaleCents } from './grade-scale';
import {
  AiUnavailableReason,
  CorrectionSuggestion,
  CriterionScore,
  PenaltyScore,
  ReviewReason,
} from './manual-correction.models';

/** D24 (T-R3): one criterion of the breakdown, with its numbers already as text. */
export interface CriterionScoreView {
  readonly key: string;
  readonly name: string;
  /** The weight on 100, e.g. "33,3". */
  readonly weight: string;
  /** The share of the criterion the answer meets, on 100, e.g. "80". */
  readonly score: string;
  /** The same share as a number from 0 to 100, for the bar that draws it. */
  readonly percent: number;
  /**
   * What the criterion gave and the most it gives, in points on the content's scale, e.g. "23,33"
   * of "33,33". Worked out here only to show it: the back sends the weight and the score, never
   * these points. Null when the question's points are not known.
   */
  readonly points: string | null;
  readonly max: string | null;
  readonly justification: string;
}

/** One penalty the AI checked, with its numbers already as text. */
export interface PenaltyScoreView {
  readonly key: string;
  readonly name: string;
  /** The most it takes off, on 100 of the question, e.g. "30". */
  readonly weight: string;
  /** How much the answer breaks the rule, on 100, e.g. "50". */
  readonly breach: string;
  /** What it takes off, in points on the content's scale, as the back rounded them. */
  readonly points: string;
  /** The most it takes off, in points on the content's scale; null without the question's points. */
  readonly max: string | null;
  /** Whether it took anything off: a rule the answer keeps takes off nothing. */
  readonly applied: boolean;
  readonly justification: string;
}

/**
 * The penalties of a suggestion by the rubric. Nothing is recalculated: each line and the final
 * points are what the back sent, each rounded on its own, so they need not add up to the cent.
 */
export interface PenaltiesView {
  /** What the rubric gave before the penalties, on the content's scale. */
  readonly rubricPoints: string | null;
  readonly rows: readonly PenaltyScoreView[];
  /** What all of them took off, on the content's scale: the sum of the back's points. */
  readonly taken: string;
  /**
   * Whether "rubric − taken = final" holds to the cent as shown. When each number was rounded on
   * its own and the subtraction does not close, or the points stopped at 0, only the final shows.
   */
  readonly closes: boolean;
  /** The penalties took off more than the rubric gave: the final points stopped at 0. */
  readonly floored: boolean;
}

/**
 * What the professor sees of the Servicio de LLM / Inteligencia Artificial suggestion of an answer (HU123):
 * - `none`: the answer was queued before HU91;
 * - `requested`: Servicio de LLM / Inteligencia Artificial has not answered yet;
 * - `unavailable`: Servicio de LLM / Inteligencia Artificial failed, or the AI could not grade it and there is no usable
 *   suggestion by key terms either;
 * - `noMaterial`: the question has no material to suggest from;
 * - `review`: the AI could not decide, or a value this front does not know;
 * - `rubric`: the AI graded it with the professor's rubric (`APPLIED`);
 * - `terms`: the suggestion comes from the key terms: the AI was not used (`NOT_APPLIED`),
 *   or it failed (`UNAVAILABLE`) and the key terms gave a verdict (`aiFailed`).
 *
 * `unavailable` and a `terms` with `aiFailed` carry why the AI could not grade it, or null when
 * the service did not say.
 *
 * Points are already on the content's scale, as text.
 */
export type SuggestionView =
  | { readonly kind: 'none' }
  | { readonly kind: 'requested' }
  | { readonly kind: 'unavailable'; readonly reason: AiUnavailableReason | null }
  | { readonly kind: 'noMaterial' }
  | { readonly kind: 'review' }
  | {
      readonly kind: 'rubric';
      readonly met: boolean;
      readonly points: string;
      /** The suggested points as a share of the question, 0 to 100, to draw them on a bar. */
      readonly percent: number;
      readonly justification: string | null;
      /** D24 (T-R3): one row per weighted criterion; empty for a rubric of one text. */
      readonly criteria: readonly CriterionScoreView[];
      /** The penalties of the question, or null when it has none; `points` is already net. */
      readonly penalties: PenaltiesView | null;
    }
  | {
      readonly kind: 'terms';
      readonly correct: boolean;
      readonly points: string;
      readonly matchedTerms: readonly string[];
      readonly missingTerms: readonly string[];
      /** True when the AI failed and this is the fallback by key terms: the professor checks it. */
      readonly aiFailed: boolean;
      /** Why the AI failed, with `aiFailed`; null without it or when the service did not say. */
      readonly aiFailedReason: AiUnavailableReason | null;
    };

/** The reasons this front knows; any other one reads as `TECHNICAL`. */
const KNOWN_UNAVAILABLE_REASONS: ReadonlySet<string> = new Set<AiUnavailableReason>([
  'BLANK_ANSWER',
  'AI_DISABLED',
  'FUNCTION_OFF',
  'TEACHER_KEY_REQUIRED',
  'TEACHER_KEY_SUSPENDED',
  'TEACHER_KEY_NO_BALANCE',
  'USAGE_CAP',
  'TECHNICAL',
]);

/**
 * Why the AI could not grade the answer, as this front shows it.
 * @param suggestion the suggestion of the answer
 * @returns the known reason, `TECHNICAL` for one this front does not know, or null when absent
 */
const unavailableReasonOf = (suggestion: CorrectionSuggestion): AiUnavailableReason | null => {
  const reason = suggestion.unavailableReason;
  if (reason == null) {
    return null;
  }
  return KNOWN_UNAVAILABLE_REASONS.has(reason) ? (reason as AiUnavailableReason) : 'TECHNICAL';
};

/** The text of each reason, under `manualCorrection.suggestion.aiUnavailable`. */
const UNAVAILABLE_REASON_KEYS: Record<AiUnavailableReason, string> = {
  BLANK_ANSWER: 'blankAnswer',
  AI_DISABLED: 'aiDisabled',
  FUNCTION_OFF: 'functionOff',
  TEACHER_KEY_REQUIRED: 'teacherKeyRequired',
  TEACHER_KEY_SUSPENDED: 'teacherKeySuspended',
  TEACHER_KEY_NO_BALANCE: 'teacherKeyNoBalance',
  USAGE_CAP: 'usageCap',
  TECHNICAL: 'technical',
};

const AI_UNAVAILABLE = 'manualCorrection.suggestion.aiUnavailable';

/**
 * The text keys of the notice the professor reads when the AI could not grade an answer: why,
 * then what to do (grade it by hand, or check the suggestion by key terms). A blank answer needs
 * no next step. Without a reason from the service, the generic text of before.
 * @param view what the professor sees of the suggestion
 * @returns the keys to show in order, or null when the case has no such notice
 */
export const aiUnavailableNoticeKeys = (view: SuggestionView): readonly string[] | null => {
  if (view.kind === 'unavailable') {
    if (view.reason == null) {
      return ['manualCorrection.suggestion.unavailable'];
    }
    const reason = `${AI_UNAVAILABLE}.${UNAVAILABLE_REASON_KEYS[view.reason]}`;
    return view.reason === 'BLANK_ANSWER' ? [reason] : [reason, `${AI_UNAVAILABLE}.gradeByHand`];
  }
  if (view.kind === 'terms' && view.aiFailed) {
    if (view.aiFailedReason == null) {
      return ['manualCorrection.suggestion.aiFailedTerms'];
    }
    return [
      `${AI_UNAVAILABLE}.${UNAVAILABLE_REASON_KEYS[view.aiFailedReason]}`,
      `${AI_UNAVAILABLE}.reviewTerms`,
    ];
  }
  return null;
};

/** The reasons this front knows: any other one reads as "review it". */
const KNOWN_REASONS: ReadonlySet<string> = new Set<ReviewReason>([
  'FULL_COVERAGE',
  'PARTIAL_COVERAGE',
  'NO_COVERAGE',
  'NO_SUPPORT',
  'SEMANTIC_MATCH',
  'SEMANTIC_MISMATCH',
  'JUDGED_CONFIDENT',
  'JUDGED_LOW_CONFIDENCE',
  'SEMANTIC_UNCERTAIN',
  'RUBRIC_MET',
  'RUBRIC_NOT_MET',
  'REVIEW',
]);

/** Reasons that say the AI could not decide: the professor reviews it. */
const UNDECIDED_REASONS: ReadonlySet<string> = new Set<ReviewReason>([
  'SEMANTIC_UNCERTAIN',
  'REVIEW',
]);

const REVIEW: SuggestionView = { kind: 'review' };

/**
 * Whether the reason leaves the verdict in doubt: one this front does not know, or one
 * that says the AI could not decide.
 * @param reviewReason the reason Servicio de LLM / Inteligencia Artificial sent, if any
 * @returns false for no reason or a known, decided one
 */
const isUnclearReason = (reviewReason: string | null): boolean =>
  reviewReason != null && (!KNOWN_REASONS.has(reviewReason) || UNDECIDED_REASONS.has(reviewReason));

/**
 * Translates the suggestion into what the professor sees. It never reads an
 * unknown status, outcome or reason as a verdict: those ask to review it.
 * @param suggestion the suggestion of the answer, if any
 * @param scale the scale the professor reads grades in
 * @param locale the language the points are written in, for the decimal separator
 * @param maxPoints the question's points on 100, to write each criterion and penalty in points
 * @returns the case to show
 */
export const suggestionView = (
  suggestion: CorrectionSuggestion | null | undefined,
  scale: GradeScale,
  locale?: string,
  maxPoints?: number | null,
): SuggestionView => {
  if (!suggestion) {
    return { kind: 'none' };
  }
  switch (suggestion.status) {
    case 'REQUESTED':
      return { kind: 'requested' };
    case 'UNAVAILABLE':
      return { kind: 'unavailable', reason: unavailableReasonOf(suggestion) };
    case 'NO_ORIGIN':
      return { kind: 'noMaterial' };
    case 'SUGGESTED':
      return suggestedView(suggestion, scale, locale, maxPoints ?? null);
    default:
      return REVIEW;
  }
};

const suggestedView = (
  suggestion: CorrectionSuggestion,
  scale: GradeScale,
  locale: string | undefined,
  maxPoints: number | null,
): SuggestionView => {
  const { aiOutcome, reviewReason, correct, suggestedPoints } = suggestion;
  if (aiOutcome === 'UNAVAILABLE') {
    return termsFallbackView(suggestion, scale, locale);
  }
  if (reviewReason === 'NO_SUPPORT') {
    return { kind: 'noMaterial' };
  }
  if (isUnclearReason(reviewReason)) {
    return REVIEW;
  }
  if (correct == null || suggestedPoints == null) {
    return REVIEW;
  }
  const points = formatInScale(suggestedPoints, scale, locale);
  switch (aiOutcome) {
    case 'APPLIED':
      return {
        kind: 'rubric',
        met: correct,
        points,
        // Points of the question: the bar fills over its maximum when known, else over 100.
        percent: Math.min(
          100,
          Math.max(0, maxPoints ? (suggestedPoints / maxPoints) * 100 : suggestedPoints),
        ),
        justification: suggestion.justification,
        criteria: (suggestion.criteriaScores ?? []).map(each =>
          criterionScoreView(each, scale, locale, maxPoints),
        ),
        penalties: penaltiesView(suggestion, scale, locale, maxPoints),
      };
    // A suggestion saved before D19 has no outcome: it comes from the terms.
    case 'NOT_APPLIED':
    case null:
      return termsView(suggestion, correct, points, null);
    default:
      return REVIEW;
  }
};

/**
 * When the AI failed, Servicio de LLM / Inteligencia Artificial still sends the result by key terms. It is shown only
 * when it gives a clear verdict with points; otherwise the AI simply could not help.
 * @param suggestion the suggestion whose AI outcome is `UNAVAILABLE`
 * @param scale the scale the professor reads grades in
 * @param locale the language the points are written in
 * @returns the suggestion by key terms flagged as a fallback, or `unavailable`
 */
const termsFallbackView = (
  suggestion: CorrectionSuggestion,
  scale: GradeScale,
  locale?: string,
): SuggestionView => {
  const { reviewReason, correct, suggestedPoints } = suggestion;
  const reason = unavailableReasonOf(suggestion);
  if (
    reviewReason === 'NO_SUPPORT' ||
    isUnclearReason(reviewReason) ||
    correct == null ||
    suggestedPoints == null
  ) {
    return { kind: 'unavailable', reason };
  }
  return termsView(suggestion, correct, formatInScale(suggestedPoints, scale, locale), {
    reason,
  });
};

/**
 * The suggestion by key terms.
 * @param suggestion the suggestion of the answer
 * @param correct whether it suggests the answer is correct
 * @param points the suggested points, as text
 * @param aiFailure null when the AI was not used; when it failed, why (null if not said)
 * @returns the `terms` case
 */
const termsView = (
  suggestion: CorrectionSuggestion,
  correct: boolean,
  points: string,
  aiFailure: { readonly reason: AiUnavailableReason | null } | null,
): SuggestionView => ({
  kind: 'terms',
  correct,
  points,
  matchedTerms: suggestion.matchedTerms ?? [],
  missingTerms: suggestion.missingTerms ?? [],
  aiFailed: aiFailure !== null,
  aiFailedReason: aiFailure?.reason ?? null,
});

/**
 * Writes one criterion of the breakdown as the professor reads it. Its points are worked out only
 * to show them: the suggested points already are the weighted total (D24), never their sum here.
 * @param criterion the criterion as the service sends it
 * @param scale the scale the professor reads grades in
 * @param locale the language the numbers are written in
 * @param maxPoints the question's points on 100, if known
 * @returns the criterion with its weight and score on 100 and its points on the scale, as text
 */
const criterionScoreView = (
  criterion: CriterionScore,
  scale: GradeScale,
  locale: string | undefined,
  maxPoints: number | null,
): CriterionScoreView => {
  const max = maxPoints == null ? null : (criterion.weight / 100) * maxPoints;
  return {
    key: criterion.key,
    name: criterion.name,
    weight: formatOn100(criterion.weight, locale),
    score: formatOn100(criterion.score * 100, locale),
    percent: Math.min(100, Math.max(0, criterion.score * 100)),
    points: max == null ? null : formatInScale(max * criterion.score, scale, locale),
    max: max == null ? null : formatInScale(max, scale, locale),
    justification: criterion.justification,
  };
};

/** Below this the subtraction of the back's rounded points is taken as exact (one cent). */
const ROUNDING = 0.005;

/**
 * The penalties of a suggestion by the rubric, as the professor reads them: what the rubric gave,
 * what each penalty took off, and whether the points stopped at 0. Nothing is recalculated: the
 * final points are `suggestedPoints`, already net.
 * @param suggestion the suggestion of the answer
 * @param scale the scale the professor reads grades in
 * @param locale the language the numbers are written in
 * @param maxPoints the question's points on 100, if known
 * @returns the penalties, or null when the question has none
 */
const penaltiesView = (
  suggestion: CorrectionSuggestion,
  scale: GradeScale,
  locale: string | undefined,
  maxPoints: number | null,
): PenaltiesView | null => {
  const scores = suggestion.penaltyScores ?? [];
  if (scores.length === 0) {
    return null;
  }
  const rubricPoints = suggestion.rubricPoints ?? null;
  const taken = scores.reduce((sum, each) => sum + each.deductionPoints, 0);
  const final = suggestion.suggestedPoints;
  // Compared in the cents the professor reads, so the line never shows a sum that does not add up.
  const closes =
    rubricPoints != null &&
    final != null &&
    toScaleCents(rubricPoints, scale) - toScaleCents(taken, scale) === toScaleCents(final, scale);
  return {
    rubricPoints: rubricPoints == null ? null : formatInScale(rubricPoints, scale, locale),
    rows: scores.map(each => penaltyScoreView(each, scale, locale, maxPoints)),
    taken: formatInScale(taken, scale, locale),
    closes,
    floored: rubricPoints != null && final === 0 && taken - rubricPoints > ROUNDING,
  };
};

/**
 * Writes one penalty as the professor reads it.
 * @param penalty the penalty as the service sends it
 * @param scale the scale the professor reads grades in
 * @param locale the language the numbers are written in
 * @param maxPoints the question's points on 100, if known
 * @returns the penalty with its weight and breach on 100 and its points on the scale, as text
 */
const penaltyScoreView = (
  penalty: PenaltyScore,
  scale: GradeScale,
  locale: string | undefined,
  maxPoints: number | null,
): PenaltyScoreView => ({
  key: penalty.key,
  name: penalty.name,
  weight: formatOn100(penalty.weight, locale),
  breach: formatOn100(penalty.breach * 100, locale),
  points: formatInScale(penalty.deductionPoints, scale, locale),
  max: maxPoints == null ? null : formatInScale((penalty.weight / 100) * maxPoints, scale, locale),
  applied: penalty.deductionPoints > 0,
  justification: penalty.justification,
});

/** A number on 100 with up to 2 decimals and no trailing zeros, e.g. "33,3" or "80". */
const formatOn100 = (value: number, locale = 'es-AR'): string =>
  new Intl.NumberFormat(locale, { maximumFractionDigits: 2, useGrouping: false }).format(value);

/**
 * Whether "Aceptar sugerencia" makes sense: only when the AI graded the answer
 * with the professor's rubric. A suggestion by key terms did not go through the AI,
 * so it is read and graded by hand. The service answers 409 to an answer without a suggestion.
 * @param view what the professor sees of the suggestion
 * @returns true for a suggestion by the rubric
 */
export const canAcceptSuggestion = (view: SuggestionView): boolean => view.kind === 'rubric';

/**
 * Whether the answer seems to carry instructions for a model. It is shown
 * whatever the suggestion says, because it does not change it.
 * @param suggestion the suggestion of the answer, if any
 * @returns true when Servicio de LLM / Inteligencia Artificial marked it
 */
export const isSuspectAnswer = (suggestion: CorrectionSuggestion | null | undefined): boolean =>
  suggestion?.suspectAnswer === true;
