/**
 * Wire types of the practical review screen, as they arrive once the shared case-converter
 * interceptor has turned snake_case into camelCase. Practical types come from
 * `docs/app_doc/student-feedback-contract.md` and its DTOs; Motor types from its attempt DTOs.
 */

import { GradedWith } from './code-review.models';

/** The engine's dimensions; `CUSTOM_CRITERIA` only exists for rubrics with a criteria block. */
export const DIMENSION_TYPES = [
  'CORRECTNESS',
  'PERFORMANCE',
  'COMPLEXITY',
  'STYLE',
  'CUSTOM_CRITERIA',
] as const;
export type DimensionType = (typeof DIMENSION_TYPES)[number];

export const FEEDBACK_SEVERITIES = ['ERROR', 'WARNING', 'INFO'] as const;
export type FeedbackSeverity = (typeof FEEDBACK_SEVERITIES)[number];

/**
 * Statuses of a correction. `COMPLETED` is not `PASSED`: it only says the engine finished
 * grading. The wire field stays a plain string so a new status never breaks the screen.
 */
export const ENGINE_STATUSES = ['COMPLETED', 'NO_COMPILE', 'PARTIAL_PENDING', 'ERROR'] as const;

/** One finding. Branch on `code`/`params` when present, never on `message`. */
export interface FeedbackItem {
  source?: string | null;
  category?: string | null;
  severity?: string | null;
  dimension?: string | null;
  file?: string | null;
  method?: string | null;
  line?: number | null;
  column?: number | null;
  caseName?: string | null;
  /** Localized by the back with `Accept-Language`; legacy items keep their stored language. */
  message?: string | null;
  messageKey?: string | null;
  messageArgs?: unknown[] | null;
  /** Stable code, derived by the back from the message key. Absent on unmapped items. */
  code?: string | null;
  params?: Record<string, unknown> | null;
}

/**
 * Outcome of one test suite of the run. `approved` is absent when the suite only shows its score,
 * and `earned`/`max` when the run reported no amounts. `componentId` names the component the suite
 * belongs to; absent on runs graded before a challenge had several components.
 */
export interface SuiteOutcome {
  id: string;
  approved?: boolean | null;
  earned?: number | string | null;
  max?: number | string | null;
  componentId?: string | null;
}

/**
 * Outcome of one component of a multi-component run. `compilationStatus` is `OK`, `FAILED` or
 * `NO_HIDDEN_TESTS`, and absent when the component never got to compile (a timeout, or no memory).
 * `status` is the engine state of the component; both stay plain strings so a new value never
 * breaks the screen.
 */
export interface ComponentOutcome {
  componentId: string;
  status?: string | null;
  compilationStatus?: string | null;
  compilationReason?: string | null;
  earned?: number | string | null;
  max?: number | string | null;
}

export interface DimensionEvidence {
  /** One summary line per criterion; only the criteria block (`CUSTOM_CRITERIA`) sends them. */
  findings?: string[] | null;
  issues?: FeedbackItem[] | null;
  testsPassed?: number | null;
  testsTotal?: number | null;
  failedCases?: string[] | null;
  avgExecutionTimeMs?: number | string | null;
  avgRamKb?: number | string | null;
  timedOutCount?: number | null;
  suites?: SuiteOutcome[] | null;
  /** Components of the challenge, with their own status and points; absent on single-component runs. */
  components?: ComponentOutcome[] | null;
  /** Average cyclomatic complexity per function; only the static complexity dimension sends it. */
  cyclomaticComplexity?: number | null;
  /** Deepest nesting level of the analyzed functions; only the static complexity dimension sends it. */
  maxNestingDepth?: number | null;
  /** How many findings a static dimension produced. `0` is a value (clean code), not an absence. */
  issueCount?: number | null;
}

/** Closed codes that explain a dimension without a usable score. Older backends do not send them. */
export type DimensionReason =
  'WEIGHT_ZERO' | 'PARSE_FAILURE' | 'STATIC_ANALYSIS_UNAVAILABLE' | 'NO_STATIC_ANALYZER';

export interface DimensionResult {
  dimension: string;
  /** `SANDBOX` (the code was run) or `STATIC` (the code was read without running it). */
  source?: string | null;
  state: string;
  /** 0-100. */
  subScore: number | string | null;
  /** Percentage the dimension weighed with; `contribution = subScore * weight / 100`. */
  weight: number | string | null;
  contribution: number | string | null;
  evidence?: DimensionEvidence | null;
  /** Why the dimension has no usable score; any code this client does not know is ignored. */
  reason?: string | null;
  /** What the dimension measures under the applied rubric, localized by the back. */
  description?: string | null;
}

/**
 * Deterministic maintainability metrics of a refactoring attempt, as the correction reports them.
 * Scores are 0-100 (higher is better); the counts explain them.
 */
export interface RefactoringMetricsSnapshot {
  complexityScore?: number | string | null;
  styleScore?: number | string | null;
  cyclomaticComplexity?: number | string | null;
  maxNestingDepth?: number | string | null;
  complexityIssueCount?: number | string | null;
  styleIssueCount?: number | string | null;
}

/** Behavior gate of a refactoring correction: every hidden regression test must pass. */
export interface RefactoringBehavior {
  preserved?: boolean | null;
  testsPassed?: number | string | null;
  testsTotal?: number | string | null;
}

/** Percentage comparison of the submitted metrics against the frozen baseline. */
export interface RefactoringDelta {
  complexityImprovementPct?: number | string | null;
  styleRegressionPct?: number | string | null;
}

/** Policy thresholds the submitted refactoring solution must meet. */
export interface RefactoringThresholds {
  minComplexityImprovementPct?: number | string | null;
  maxStyleRegressionPct?: number | string | null;
}

/** Maintainability gate of a refactoring correction, compared with the pinned baseline. */
export interface RefactoringMaintainability {
  baseline?: RefactoringMetricsSnapshot | null;
  submitted?: RefactoringMetricsSnapshot | null;
  delta?: RefactoringDelta | null;
  thresholds?: RefactoringThresholds | null;
  improved?: boolean | null;
}

/**
 * Deterministic refactoring evidence carried by the correction, absent for other modalities.
 * The block never exposes hidden test code, inputs or expected outputs.
 */
export interface RefactoringEvidence {
  behavior?: RefactoringBehavior | null;
  maintainability?: RefactoringMaintainability | null;
  policyVersion?: number | string | null;
  testsSha?: string | null;
}

/**
 * One item of the grading plan as the correction resolved it. `label` and `description` are the
 * public texts of the item; backends that do not send them yet leave the item without a name.
 */
export interface GradingPlanItemResult {
  itemId: string;
  /** `DETERMINISTIC` (fixed rules) or `NON_DETERMINISTIC` (an LLM). */
  source?: string | null;
  label?: string | null;
  description?: string | null;
  /** Percentage the teacher configured. */
  weight?: number | string | null;
  /** Percentage applied after redistributing the items that did not apply. */
  effectiveWeight?: number | string | null;
  notApplicable?: boolean | null;
  priority?: number | null;
  /** Score the item has to reach; null when it has no minimum. */
  minimum?: number | string | null;
  /** 0-100; null while the item is not graded. */
  score?: number | string | null;
  exactContribution?: number | string | null;
  contribution?: number | string | null;
  /** The AI has not graded this item yet and a background retry is scheduled. */
  aiPending?: boolean | null;
  /** When the next background AI attempt runs; null once the retries are exhausted. */
  nextAttemptAt?: string | null;
}

/** Global breakdown of a correction graded with a grading plan. */
export interface GradingPlanResult {
  planVersionId?: string | null;
  /** Grade the plan computed, 0-100. */
  automaticGrade?: number | string | null;
  /** The plan's reading; the academic verdict is Motor's. */
  suggestedPass?: boolean | null;
  /** Grade the plan asks to pass; backends that do not send it yet leave it absent. */
  passingThreshold?: number | string | null;
  /** Whether a grade equal to the threshold passes. */
  thresholdInclusive?: boolean | null;
  failedMinimumItemIds?: string[] | null;
  /** The grade is provisional: it was published without the AI criteria still pending. */
  provisional?: boolean | null;
  items?: GradingPlanItemResult[] | null;
}

/** Rubric snapshot of a correction. Absent (`null`) on corrections made before it existed. */
export interface CorrectionRubric {
  /** `preset` or `custom`. */
  mode: string;
  presetName?: string | null;
  presetVersion?: number | null;
  profileName?: string | null;
  profileVersion?: number | null;
  correctnessThreshold?: number | string | null;
  weights?: {
    correctness: number;
    performance: number;
    complexity: number;
    style: number;
    /** Only rubrics with a criteria block send it. */
    customCriteria?: number | null;
  } | null;
  styleChecks?: string[] | null;
}

/** `GET /attempts/{attemptId}/correction` of Practical. */
export interface Correction {
  correctionId?: string | null;
  challengeId?: string | null;
  variantId?: string | null;
  attemptId: string;
  status: string;
  verdict?: string | null;
  /** Technical quality 0-100. It is NOT the academic grade. */
  quality: number | string | null;
  reason?: string | null;
  feedback?: string[] | null;
  feedbackItems?: FeedbackItem[] | null;
  dimensions?: DimensionResult[] | null;
  /** Deterministic refactoring evidence, absent for other modalities. */
  refactoring?: RefactoringEvidence | null;
  /** Published LLM feedback; present when the final grade is the LLM one. */
  gradingFeedback?: unknown;
  /** Breakdown of the grading plan the attempt was graded with, absent for legacy corrections. */
  gradingPlan?: GradingPlanResult | null;
  /** Whether every minimum of the grading plan was met, as the back computed it. */
  requiredMinimumsMet?: boolean | null;
  /** Which key graded the AI criteria; Practical sends it to teachers only, at the root. */
  gradedWith?: GradedWith | null;
  profileVersion?: number | null;
  rubric?: CorrectionRubric | null;
  engineVersion?: string | null;
  submittedSha?: string | null;
  challengeVersionSha?: string | null;
  evaluatedAt?: string | null;
}

/** `GET /attempts/{attemptId}/submission`. */
export interface SubmissionMetadata {
  attemptId: string;
  challengeId?: string | null;
  submittedSha?: string | null;
  createdAt?: string | null;
  submittedAt?: string | null;
  /** Time between attempt creation and submission, in ms. It is not active time. */
  elapsedToSubmissionMs?: number | null;
  filesAvailable: boolean;
}

export interface SubmissionFile {
  path: string;
  content: string;
}

/** `GET /attempts/{attemptId}/submission/files`. */
export interface SubmissionFiles {
  attemptId: string;
  submittedSha?: string | null;
  files: SubmissionFile[];
}

/** Status of a file in the submission diff, as Practical reports it. */
export type DiffFileStatus = 'ADDED' | 'MODIFIED' | 'REMOVED' | 'RENAMED';

/** One changed file of the diff. `patch` is GitHub's unified patch, or `null` when not shown. */
export interface SubmissionDiffFile {
  path: string;
  /** Only for `RENAMED`. */
  previousPath: string | null;
  status: DiffFileStatus;
  additions: number;
  deletions: number;
  /** `null` for binary files and for patches that are too large. */
  patch: string | null;
}

/**
 * `GET /attempts/{attemptId}/submission/diff`: the changes between the starting template and the
 * frozen submission. `truncated` means not every changed file is in `files`.
 */
export interface SubmissionDiff {
  attemptId: string;
  baseSha: string;
  submittedSha: string;
  truncated: boolean;
  files: SubmissionDiffFile[];
}

/** `GET /challenges/{challengeId}/intentos/{attemptId}` of Motor. */
export interface MotorAttemptResult {
  attemptId: string;
  challengeId: string;
  /** Variant of the pool the student drew; equals `challengeId` when the challenge has no pool. */
  variantId?: string | null;
  /** Course of the attempt; the history and the progress are read for this course only. */
  courseId: string | null;
  /** Student who owns the attempt. The teacher route reads the history and progress of this student. */
  studentId: string | null;
  attemptNumber: number | null;
  status: string;
  startedAt: string | null;
  /**
   * Time limit Motor froze on the attempt, in minutes (the node's override when it has one); null
   * or absent without a limit. Motor does not send it yet: the summary then shows the duration alone.
   */
  timeLimitMinutes?: number | null;
  submittedAt: string | null;
  completedAt: string | null;
  resolutionDurationSeconds: number | null;
  /** Raw score. Motor masks it (null) while the visibility policy hides it. */
  score: number | null;
  verdict: string | null;
  closureReason: string | null;
  /** Score after the retry penalty; masked together with `score`. */
  countedScore?: number | null;
  /** Practical correction that set the grade; masked together with `score`. */
  correctionId?: string | null;
  /** Roadmap node the attempt was opened from; null for attempts opened without one. */
  nodeId?: string | null;
  /** Experience the engine awarded; null while the correction is pending or the score is hidden. */
  experience?: number | null;
  /** Exact XP credited to each result row, plus the modifiers Motor applied. */
  experienceBreakdown?: MotorExperienceBreakdown | null;
  /** Coins the engine awarded; null while the correction is pending or the score is hidden. */
  coins?: number | string | null;
  /** Base XP maximum before post-calculation XP item multipliers; optional on older backends. */
  maxExperience?: number | null;
  /** Score that passes, on the `maxScore` scale; absent on backends that do not send it yet. */
  approvalThreshold?: number | string | null;
  maxScore?: number | string | null;
  /** Whether a score equal to the threshold passes. */
  thresholdInclusive?: boolean | null;
  /** Whether every criterion minimum was met, as the back computed it. */
  requiredMinimumsMet?: boolean | null;
  /** Original rubric breakdown of the correction, 0-100; empty when absent or hidden. */
  criteria?: MotorAttemptCriterion[] | null;
  /** Revision of the academic result when reported directly on the result payload. */
  resultRevision?: number | null;
  /** Revision of a rectified result; null when it was never rectified. */
  rectification?: MotorRectification | null;
  /** Items Accounting reserved for the attempt, with their effect; absent on older backends. */
  reservedItems?: readonly MotorReservedItem[] | null;
  /** Item instances the closed attempt consumed; empty while open, absent on older backends. */
  consumedItemIds?: readonly string[] | null;
  /**
   * Newest Accounting liquidation confirmation (Motor #491): present after LIQUIDATION_APPLIED, even
   * when no coins or lives moved; null otherwise. Absent on Motor versions that do not send it.
   */
  accountingSettlement?: MotorLiquidationConfirmation | null;
  /**
   * Newest Accounting liquidation rejection (Motor #491); null when there is none and while the
   * result is hidden from the student. Absent on Motor versions that do not send it.
   */
  accountingRejection?: MotorLiquidationRejection | null;
  /**
   * Why the attempt earns no coins or XP: `ALREADY_APPROVED` when the student already holds a
   * definitive approval of the challenge, `IDE_TUTORIAL` when the challenge is the IDE tutorial,
   * which never grants rewards (Motor `RewardSuppressionReason`). Null when rewards were not
   * suppressed or while the result is hidden; absent on Motor versions that do not send it.
   */
  rewardsSuppressionReason?: 'ALREADY_APPROVED' | 'IDE_TUTORIAL' | null;
}

/** Newest Accounting liquidation confirmation Motor keeps for an attempt (Motor #491). */
export interface MotorLiquidationConfirmation {
  /** When Motor received the confirmation. */
  receivedAt: string;
}

/** Newest Accounting liquidation rejection Motor keeps for an attempt (Motor #491). */
export interface MotorLiquidationRejection {
  /** Accounting business reason for the rejection. */
  reason: string;
  /** When Motor received the rejection. */
  receivedAt: string;
}

/** One item Accounting reserved for an attempt (Motor `ReservedItemResponse`). */
export interface MotorReservedItem {
  itemInstanceId: string;
  /** Effect of the item, e.g. `ABSORB_FAILURE`; null when Motor does not know it. */
  itemEffect: string | null;
  /** Factor frozen by Accounting at reservation; null for historical items and non-reward effects. */
  multiplier?: number | null;
}

/** Authoritative XP award ledger returned by Motor with a completed attempt review. */
export interface MotorExperienceBreakdown {
  /** Final XP awarded; must match `MotorAttemptResult.experience`. */
  totalAwarded: number;
  totalCoinsAwarded?: number | null;
  /** Base XP credited to each rubric criterion before reward modifiers are applied. */
  rows: readonly { rowId: string; xpAwarded: number }[];
  /** Adjustments applied after rubric XP is split into rows. */
  modifiers: readonly ExperienceModifier[];
}

export const STREAK_BOOST_TYPES = ['DAILY_STREAK_BOOST', 'CHALLENGE_STREAK_BOOST'] as const;
export const STREAK_BONUS_TYPES = ['DAILY_GOAL', 'DAILY_STREAK', 'CHALLENGE_STREAK'] as const;
export const ADJUSTMENT_TYPES = [
  'AI_ADJUSTMENT',
  'CAP',
  'RETRY_PENALTY',
  'LIFE_LOSS_PENALTY',
  'RECOVERY_PENALTY',
] as const;
export interface StreakBoostModifier {
  type: (typeof STREAK_BOOST_TYPES)[number];
  bonusXp: number;
  streakLength: number;
  boostPercent: number;
}
export interface StreakBonusModifier {
  type: (typeof STREAK_BONUS_TYPES)[number];
  bonusXp: number;
  streakLength: number;
  bonusCoins: number;
}

export type ExperienceModifier =
  | { type: 'AI_ADJUSTMENT'; aiUsageScore: number; bonusXp: number }
  | { type: 'CAP'; bonusXp: number }
  | {
      type: 'RETRY_PENALTY' | 'LIFE_LOSS_PENALTY' | 'RECOVERY_PENALTY';
      bonusXp: number;
      occurrences?: number;
      penaltyPercent?: number;
      capped?: boolean;
    }
  | { type: 'ITEM_XP_BOOST'; effect: string; multiplier: number; bonusXp: number }
  | {
      type: 'ITEM_COINS_BOOST';
      effect: string;
      multiplier: number;
      bonusXp: number;
      bonusCoins: number;
    }
  | StreakBoostModifier
  | StreakBonusModifier;

export function isStreakBoost(value: ExperienceModifier): value is StreakBoostModifier {
  return (STREAK_BOOST_TYPES as readonly string[]).includes(value.type);
}
export function isStreakBonus(value: ExperienceModifier): value is StreakBonusModifier {
  return (STREAK_BONUS_TYPES as readonly string[]).includes(value.type);
}
export function isAdjustmentModifier(
  value: ExperienceModifier,
): value is Extract<
  ExperienceModifier,
  { type: 'AI_ADJUSTMENT' | 'CAP' | 'RETRY_PENALTY' | 'LIFE_LOSS_PENALTY' | 'RECOVERY_PENALTY' }
> {
  return (ADJUSTMENT_TYPES as readonly string[]).includes(value.type);
}

/** One criterion of the correction that set a practical result, as Motor keeps it. */
export interface MotorAttemptCriterion {
  criterionId: string;
  /** Readable name; null when the corrector sent none. */
  label?: string | null;
  /** Public expectations of the criterion. */
  description?: string | null;
  /** `DETERMINISTIC` (fixed rules) or `NON_DETERMINISTIC` (an LLM). */
  source?: string | null;
  weight?: number | string | null;
  /** Percentage applied after redistributing the criteria that did not apply. */
  effectiveWeight?: number | string | null;
  notApplicable?: boolean | null;
  /** Score the criterion has to reach; null when it has no minimum. */
  minimum?: number | string | null;
  /** Whether the minimum was met, as the back computed it; null without a minimum. */
  minimumMet?: boolean | null;
  score?: number | string | null;
  contribution?: number | string | null;
  /** Published explanation of the criterion; null when there is none. */
  feedback?: string | null;
  /** Actionable guidance on how to score higher on this criterion; null when absent. */
  scoringGuidance?: string | null;
  /** Language of the stored LLM feedback (`es` | `en` | `pt`); null for deterministic or legacy. */
  feedbackLanguage?: string | null;
  /** Entry kind (`CRITERION` or `DIMENSION`); absent on original criteria and older backends. */
  kind?: string | null;
  /** Whether a dimension was zeroed by the correctness threshold cap; null/absent for criteria. */
  capped?: boolean | null;
}

/** Revision of a rectified academic result. */
export interface MotorRectification {
  resultRevision?: number | null;
  source?: string | null;
  sourceRevision?: number | null;
  /** Grade of the authority, 0-100, before the late policy and rounding. */
  sourceQuality?: number | string | null;
  rectifiedAt?: string | null;
  /** Criterion or dimension breakdown of the current applied revision; empty when none applies. */
  criteria?: MotorAttemptCriterion[] | null;
  /** Processing status of the highest received `source_revision` (`PENDING`, `APPLIED`, or `CONFLICT`). */
  status?: string | null;
  /** Effective required minimums compliance of the current applied revision, or null when original governs. */
  requiredMinimumsMet?: boolean | null;
}

/**
 * Why Motor does or does not include the technical feedback. Kept as a plain string on the wire
 * so a new state never breaks the screen.
 */
export const FEEDBACK_STATES = [
  'AVAILABLE',
  'WITHHELD_BY_POLICY',
  'NOT_CORRECTED',
  'NO_HISTORICAL_REFERENCE',
  'TEMPORARILY_UNAVAILABLE',
  'NOT_PRACTICAL',
] as const;
export type FeedbackState = (typeof FEEDBACK_STATES)[number];

/** Technical detail of the correction that set the grade, as Motor composes it. */
export interface MotorReviewCorrection {
  status: string;
  technicalVerdict?: string | null;
  /** Practical's technical quality 0-100. It is NOT the academic grade. */
  technicalQuality: number | string | null;
  scoreMax?: number | null;
  reason?: string | null;
  feedback?: string[] | null;
  feedbackItems?: FeedbackItem[] | null;
  dimensions?: DimensionResult[] | null;
  rubric?: CorrectionRubric | null;
  /** Breakdown of the grading plan, with its provisional flag and pending AI items. */
  gradingPlan?: GradingPlanResult | null;
  submittedSha?: string | null;
  evaluatedAt?: string | null;
}

/**
 * `GET /engine-challenge/attempts/{attemptId}/review` of Motor: the academic result and the
 * technical detail of the same correction that set it, read by its `correction_id`.
 */
export interface MotorAttemptReview {
  attemptId: string;
  challengeId: string;
  correctionId?: string | null;
  feedbackState: string;
  result: MotorAttemptResult;
  /** Present only when `feedbackState` is `AVAILABLE`. */
  correction?: MotorReviewCorrection | null;
}

/**
 * States of the counted attempt of a roadmap node, as Motor's `NodeAttemptState`.
 * `NO_HISTORICAL_REFERENCE`: the student only has attempts recorded before Motor tracked nodes.
 */
export const NODE_ATTEMPT_STATES = [
  'COUNTED',
  'IN_PROGRESS',
  'PENDING_CORRECTION',
  'NO_RESULT',
  'NO_ATTEMPTS',
  'NO_HISTORICAL_REFERENCE',
] as const;

/**
 * `GET /engine-challenge/courses/{courseId}/students/{studentId}/nodes/{nodeId}/challenges/{challengeId}/counted-attempt`
 * of Motor (`students/me` for the signed-in student): which attempt counts for the node, by the
 * challenge rule, and the attempts left.
 */
export interface NodeCountedAttempt {
  state: string;
  countedAttemptId?: string | null;
  countedScore?: number | string | null;
  /** Top of the scale the counted score is on (`max_score`); 100 when absent. */
  maxScore?: number | null;
  verdict?: string | null;
  /** `BEST`, `LAST` or `FIRST_PASSED`. */
  countedAttemptRule?: string | null;
  attemptsUsed: number | null;
  attemptsLeft: number | null;
}

/** Where the counted attempt of the reviewed attempt is read from. */
export interface CountedAttemptRef {
  courseId: string;
  nodeId: string;
  challengeId: string;
  /** The reviewed student, when the caller is not its owner; absent reads the caller's own. */
  studentId?: string;
}

/** One attempt of the challenge, taken from the student's own attempt list. */
export interface ChallengeAttempt {
  attemptId: string;
  attemptNumber: number | null;
  status: string;
  startedAt: string | null;
  completedAt: string | null;
  score: number | null;
  /** Score after the retry penalty, as computed by Motor. */
  effectiveScore: number | null;
  verdict: string | null;
  closureReason: string | null;
  late: boolean;
}

/**
 * One row of Motor's attempt history of a challenge for one student (`AttemptDetailResponse`).
 * Motor sends no title and no course id in it: the list takes them from the request.
 */
export interface AttemptHistoryRow {
  attemptId: string;
  attemptNumber: number | null;
  status: string;
  startedAt: string | null;
  completedAt: string | null;
  score: number | null;
  effectiveScore: number | null;
  verdict: string | null;
  closureReason: string | null;
  late: boolean | null;
}

export interface ChallengeAttemptList {
  courseId: string;
  title: string | null;
  attempts: ChallengeAttempt[];
}

/** Challenge progress of the student, from Motor's course progress (existing endpoint). */
export interface ChallengeProgress {
  attemptsUsed: number | null;
  attemptsLeft: number | null;
  /** Score Motor counts for the challenge. Which attempt produced it is not exposed. */
  countedScore: number | null;
}

/** Motor's course progress page (`GET /courses/{courseId}/progress`). */
export interface CourseProgressWirePage {
  content: {
    challengeId: string;
    attemptsUsed: number | null;
    attemptsLeft: number | null;
    countedScore?: number | null;
  }[];
  page: number;
  totalPages: number;
}
