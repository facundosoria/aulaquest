import { CodeOriginBreakdown, ratioPercent } from './evidence-ai-usage';

/**
 * The AI usage profile of an attempt (`profile_version: "aiu-v1"`), as the teacher reads it. The
 * wire is snake_case and the shared case converter makes it camelCase here. Every field may be
 * missing, and a code this client does not know is shown verbatim, never dropped.
 */

/** Patterns of use the backend detects, strongest first. */
export const AI_PROFILE_PATTERNS = [
  'FULL_DELEGATION',
  'ITERATIVE_BUILDING',
  'PLAN_FIRST',
  'CONCEPTUAL_CONSULTATION',
  'TRIAL_AND_ERROR',
  'LIMIT_PUSHING',
] as const;

/** Feedback codes with a text in the dictionaries. */
export const AI_FEEDBACK_CODES = [
  'TRIED_BEFORE_ASKING',
  'ASKED_FOR_EXPLANATIONS',
  'GAVE_CONTEXT',
  'REVIEWED_AGENT_CHANGES',
  'VERIFIED_AI_CHANGES',
  'ITERATED_WITH_OWN_WORK',
  'PLANNED_FIRST',
  'OWN_CODE_MAJORITY',
  'ASKED_FOR_FULL_SOLUTION',
  'NO_ATTEMPT_BEFORE_ASKING',
  'ACCEPTED_WITHOUT_VERIFYING',
  'PROMPTS_WITHOUT_CONTEXT',
  'REPEATED_SAME_QUESTION',
  'PASTED_AI_CODE_UNCHANGED',
  'ANSWERS_NOT_USED',
  'HIT_LIMITS',
  'NO_AI_USED',
] as const;
export type KnownAiFeedbackCode = (typeof AI_FEEDBACK_CODES)[number];

/** STRENGTH and IMPROVE are formative; NOTE is neutral. */
export type AiFeedbackKind = 'STRENGTH' | 'IMPROVE' | 'NOTE';

/** A pattern of use with how strongly it showed (0 to 1) and the turns that justify it. */
export interface AiProfilePattern {
  readonly code: string;
  readonly strength?: number | null;
  readonly turnIds?: readonly string[] | null;
}

/** One feedback item: the text is built by the front from `code` and `params`. */
export interface AiProfileFeedback {
  readonly code: string;
  readonly kind?: AiFeedbackKind | (string & {}) | null;
  readonly params?: Readonly<Record<string, number | string>> | null;
  readonly turnIds?: readonly string[] | null;
}

export interface AiProfileIntents {
  readonly asksSolution?: number | null;
  readonly asksHowTo?: number | null;
  readonly asksExplanation?: number | null;
  readonly asksDebug?: number | null;
  readonly offTopic?: number | null;
  readonly other?: number | null;
}

export interface AiProfileIndicators {
  readonly promptsTotal?: number | null;
  readonly turnsTotal?: number | null;
  readonly beforeFirstPrompt?: {
    readonly minutes?: number | null;
    readonly ownEdits?: number | null;
    readonly ownRuns?: number | null;
  } | null;
  readonly turnsWithPriorOwnActivityRatio?: number | null;
  readonly intents?: AiProfileIntents | null;
  readonly promptQuality?: {
    readonly avgChars?: number | null;
    readonly withErrorOrTraceRatio?: number | null;
    readonly withCodeReferenceRatio?: number | null;
    readonly withContextRatio?: number | null;
    readonly planLikePrompts?: number | null;
  } | null;
  readonly iteration?: {
    readonly cycles?: number | null;
    readonly reAsks?: number | null;
    readonly answersWithoutFollowup?: number | null;
  } | null;
  readonly ownership?: {
    readonly finalCodeAiSimilarity?: number | null;
    readonly codeOrigin?: CodeOriginBreakdown | null;
    readonly agentChanges?: {
      readonly proposed?: number | null;
      readonly accepted?: number | null;
      readonly modified?: number | null;
      readonly rejected?: number | null;
      readonly reverted?: number | null;
      readonly editedAfter?: number | null;
    } | null;
  } | null;
  readonly verification?: {
    readonly aiChangesFollowedByOwnRunRatio?: number | null;
    readonly testsImprovedAfterOwnEdits?: number | null;
  } | null;
  readonly limits?: {
    readonly policyDenials?: number | null;
    readonly solutionRequests?: number | null;
    readonly guardActions?: number | null;
  } | null;
}

/** `GET .../evidence/ai-usage/profile`. */
export interface AiUsageProfile {
  readonly attemptId?: string;
  readonly aiPolicy?: string | null;
  readonly profileVersion?: string | null;
  readonly computedAt?: string | null;
  readonly available?: boolean | null;
  readonly indicators?: AiProfileIndicators | null;
  readonly patterns?: readonly AiProfilePattern[] | null;
  readonly feedback?: readonly AiProfileFeedback[] | null;
}

/** Whether the block has anything to show: `available: false` hides it. */
export function isProfileAvailable(profile: AiUsageProfile | null | undefined): boolean {
  return !!profile && profile.available !== false;
}

/** Patterns from the strongest to the weakest; the backend order breaks ties. */
export function sortedPatterns(profile: AiUsageProfile | null | undefined): AiProfilePattern[] {
  return [...(profile?.patterns ?? [])]
    .map((pattern, index) => ({ pattern, index }))
    .sort((a, b) => (b.pattern.strength ?? 0) - (a.pattern.strength ?? 0) || a.index - b.index)
    .map(entry => entry.pattern);
}

/** Feedback of one kind, at most three, in the order the backend ranked them. */
export function feedbackOfKind(
  profile: AiUsageProfile | null | undefined,
  kind: AiFeedbackKind,
): AiProfileFeedback[] {
  return (profile?.feedback ?? []).filter(item => item.kind === kind).slice(0, 3);
}

const DECIMALS = 10;

/** Params ready to interpolate: numbers are rounded to one decimal so `4.0000001` reads `4`. */
export function feedbackParams(
  params: Readonly<Record<string, number | string>> | null | undefined,
): Record<string, number | string> {
  return Object.fromEntries(
    Object.entries(params ?? {}).map(([name, value]) => [
      name,
      typeof value === 'number' && Number.isFinite(value)
        ? Math.round(value * DECIMALS) / DECIMALS
        : value,
    ]),
  );
}

/** A ratio as `NN %`, or a dash when the backend sent none. */
export function percentText(ratio: number | null | undefined): string {
  const value = ratioPercent(ratio);
  return value === null ? '—' : `${value} %`;
}
