import { httpStatusOf } from '../../../../core/models/problem-details.model';

import { MyAttempt } from '../../data-access/my-attempts.models';
import { LlmGradingCriterion } from '../../practical-challenges/data-access/llm-grading-rubric.models';
import { GradingFeedback } from './code-review.models';
import { nonBlank, normalizeLanguage } from './feedback-language';
import {
  AttemptHistoryRow,
  ChallengeAttempt,
  ChallengeAttemptList,
  ComponentOutcome,
  Correction,
  CorrectionRubric,
  DIMENSION_TYPES,
  DimensionEvidence,
  DimensionReason,
  DimensionResult,
  DimensionType,
  FEEDBACK_SEVERITIES,
  FeedbackItem,
  FeedbackSeverity,
  GradingPlanItemResult,
  GradingPlanResult,
  MotorAttemptCriterion,
  MotorAttemptResult,
  MotorAttemptReview,
  NodeCountedAttempt,
  RefactoringEvidence,
  SuiteOutcome,
} from './attempt-feedback.models';

/** The only place the back button goes to: never a URL taken from the address bar. */
export const REVIEW_BACK_URL = '/attempts';

/** Dimension of a finding that does not belong to any of the four. */
export const GENERAL_DIMENSION = 'GENERAL';

/** Reads a number the back may send as a number or as a decimal string. */
export function toNumber(value: unknown): number | null {
  if (typeof value === 'number') return Number.isFinite(value) ? value : null;
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

/**
 * Whether Motor lets the student see the academic result of the attempt.
 * - `visible`: corrected, with score and verdict.
 * - `notCorrected`: the attempt is not in a corrected state (in progress or waiting).
 * - `awaitingAi`: Practical already corrected it (Motor holds the correction), but Motor keeps it
 *   `SUBMITTED` until the AI-use evaluation arrives. The grade still waits: it is shown together with
 *   the lives, which settle when the attempt closes.
 * - `hidden`: corrected but Motor returns no score or verdict, as happens while the visibility
 *   policy is `AFTER_CLOSE` and the challenge has not closed.
 */
export type ResultGate = 'visible' | 'notCorrected' | 'awaitingAi' | 'hidden';

/**
 * Decides if the technical feedback of Practical may be requested.
 * This is a protection of the interface, not a security control: Practical enforces its own
 * access rules, and the screen only avoids showing technical detail while Motor hides the grade.
 */
export function resultGate(result: MotorAttemptResult | undefined): ResultGate {
  if (result?.status === 'SUBMITTED' && result.correctionId) return 'awaitingAi';
  if (result?.status !== 'COMPLETED') return 'notCorrected';
  return result.score === null || result.verdict === null ? 'hidden' : 'visible';
}

/** How the engine ended, which decides what the technical block can promise. */
export type TechnicalState =
  'completed' | 'noCompile' | 'notScored' | 'error' | 'pending' | 'unknown';

/**
 * What the attempt status means once the components are read. `NO_COMPILE` is also what an attempt
 * whose components all lack hidden tests reports, so the status alone never decides that the code
 * did not compile; the components do. Runs graded before a challenge had several components send
 * no components and keep the status as is.
 */
export function technicalState(correction: Correction): TechnicalState {
  switch (correction.status) {
    case 'COMPLETED':
      return 'completed';
    case 'NO_COMPILE': {
      const components = runComponents(correction);
      if (components.length === 0) return 'noCompile';
      if (components.every(component => component.state === 'failedCompile')) return 'noCompile';
      if (components.every(component => component.state === 'doesNotScore')) return 'notScored';
      // A component compiled and scored, so the delivery is not a compile failure as a whole:
      // each component reports its own state in the breakdown.
      return 'completed';
    }
    case 'ERROR':
      return 'error';
    case 'PARTIAL_PENDING':
      return 'pending';
    default:
      return 'unknown';
  }
}

/**
 * Why a correction that ended in `ERROR` has no result: the reason it gives (an environment failure, for
 * example `ENVIRONMENT_UNEXPECTED_EXIT`), or null when the backend gives none. Undefined for any other state,
 * so a screen can tell "failed" from "not corrected yet".
 */
export function correctionErrorOf(
  correction: Correction | undefined,
): { reason: string | null } | undefined {
  if (correction?.status !== 'ERROR') return undefined;
  const reason = correction.reason?.trim() ?? '';
  return { reason: reason.length > 0 ? reason : null };
}

/** Technical quality 0-100, or null while it is not graded. Zero is a real score. */
export function qualityOf(correction: Correction): number | null {
  return toNumber(correction.quality);
}

/** What the feedback block can show: structured findings, legacy text, or nothing. */
export type FeedbackKind = 'items' | 'legacy' | 'none';

export function feedbackKind(correction: Correction): FeedbackKind {
  if (allFindings(correction).length > 0) return 'items';
  return legacyFeedback(correction).length > 0 ? 'legacy' : 'none';
}

/** Plain-text feedback of corrections stored before findings were structured. Shown as is. */
export function legacyFeedback(correction: Correction): string[] {
  return (correction.feedback ?? []).filter(line => line.trim() !== '');
}

function severityOf(item: FeedbackItem): FeedbackSeverity {
  const value = (item.severity ?? '').toUpperCase();
  return (FEEDBACK_SEVERITIES as readonly string[]).includes(value)
    ? (value as FeedbackSeverity)
    : 'INFO';
}

function stableValue(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(stableValue);
  if (value !== null && typeof value === 'object') {
    const record = value as Record<string, unknown>;
    const sorted: Record<string, unknown> = {};
    for (const key of Object.keys(record).sort()) {
      sorted[key] = stableValue(record[key]);
    }
    return sorted;
  }
  return value;
}

function identityOf(item: FeedbackItem): string {
  const code = nonBlank(item.code);
  if (code !== null) {
    return JSON.stringify([
      item.dimension ?? null,
      code,
      stableValue(item.params ?? null),
      item.file ?? null,
      item.method ?? null,
      item.line ?? null,
      item.column ?? null,
    ]);
  }
  return JSON.stringify([
    item.source,
    item.category,
    item.dimension,
    item.file,
    item.method,
    item.line,
    item.column,
    item.caseName,
    item.messageKey,
    item.messageArgs,
    item.messageKey ? null : item.message,
  ]);
}

function caseNameOf(item: FeedbackItem): string | null {
  const fromItem = nonBlank(item.caseName);
  if (fromItem !== null) return fromItem;
  const fromParams = item.params?.['caseName'];
  return typeof fromParams === 'string' ? nonBlank(fromParams) : null;
}

/**
 * Whether a finding is already represented by the CORRECTNESS row's `failedCases` list,
 * so neither the breakdown row nor the residual findings list repeats it.
 */
function isCoveredByFailedCases(item: FeedbackItem, failedCases: ReadonlySet<string>): boolean {
  if (failedCases.size === 0) return false;
  if (item.dimension !== 'CORRECTNESS' || item.category !== 'CASE_FAILED') return false;
  const caseName = caseNameOf(item);
  return caseName !== null && failedCases.has(caseName);
}

/** Findings of the correction plus the ones only present as dimension evidence, without repeats. */
export function allFindings(correction: Correction): FeedbackItem[] {
  const seen = new Set<string>();
  const result: FeedbackItem[] = [];
  const evidenceItems = (correction.dimensions ?? []).flatMap(row => row.evidence?.issues ?? []);
  for (const item of [...(correction.feedbackItems ?? []), ...evidenceItems]) {
    const key = identityOf(item);
    if (seen.has(key)) continue;
    seen.add(key);
    result.push(item);
  }
  return result;
}

export interface SeverityBucket {
  severity: FeedbackSeverity;
  items: FeedbackItem[];
}

export interface FindingGroup {
  dimension: string;
  buckets: SeverityBucket[];
  total: number;
}

/** Findings grouped by dimension and severity, excluding findings already shown elsewhere. */
export function groupFindings(
  correction: Correction,
  displayedFindings: readonly FeedbackItem[] = [],
): FindingGroup[] {
  const displayed = new Set(displayedFindings);
  const failedCases = new Set(evidenceOf(correction, 'CORRECTNESS')?.failedCases ?? []);
  const byDimension = new Map<string, FeedbackItem[]>();
  for (const item of allFindings(correction)) {
    if (displayed.has(item) || isCoveredByFailedCases(item, failedCases)) continue;
    const declared = item.dimension ?? '';
    const dimension = (DIMENSION_TYPES as readonly string[]).includes(declared)
      ? declared
      : GENERAL_DIMENSION;
    byDimension.set(dimension, [...(byDimension.get(dimension) ?? []), item]);
  }
  return [...DIMENSION_TYPES, GENERAL_DIMENSION]
    .filter(dimension => byDimension.has(dimension))
    .map(dimension => {
      const items = byDimension.get(dimension) ?? [];
      return {
        dimension,
        total: items.length,
        buckets: FEEDBACK_SEVERITIES.map(severity => ({
          severity,
          items: items.filter(item => severityOf(item) === severity),
        })).filter(bucket => bucket.items.length > 0),
      };
    });
}

export interface DimensionRow {
  dimension: string;
  state: string;
  subScore: number | null;
  weight: number | null;
  contribution: number | null;
}

/** The four dimensions in canonical order, with the numbers the engine used. */
export function dimensionRows(correction: Correction): DimensionRow[] {
  const rows = new Map((correction.dimensions ?? []).map(row => [row.dimension, row]));
  return DIMENSION_TYPES.flatMap(dimension => {
    const row: DimensionResult | undefined = rows.get(dimension);
    return row
      ? [
          {
            dimension,
            state: row.state,
            subScore: toNumber(row.subScore),
            weight: toNumber(row.weight),
            contribution: toNumber(row.contribution),
          },
        ]
      : [];
  });
}

export interface Telemetry {
  testsPassed: number | null;
  testsTotal: number | null;
  failedCases: string[];
  avgExecutionTimeMs: number | null;
  avgRamKb: number | null;
  timedOutCount: number | null;
}

function evidenceOf(correction: Correction, dimension: string): DimensionEvidence | null {
  return correction.dimensions?.find(row => row.dimension === dimension)?.evidence ?? null;
}

/**
 * Measurements of the run. `testsPassed` and `testsTotal` are informative and never feed a
 * grade. Returns null when the engine reported none of them.
 */
export function telemetryOf(correction: Correction): Telemetry | null {
  const correctness = evidenceOf(correction, 'CORRECTNESS');
  const performance = evidenceOf(correction, 'PERFORMANCE');
  const telemetry: Telemetry = {
    testsPassed: toNumber(correctness?.testsPassed),
    testsTotal: toNumber(correctness?.testsTotal),
    failedCases: correctness?.failedCases ?? [],
    avgExecutionTimeMs: toNumber(performance?.avgExecutionTimeMs),
    avgRamKb: toNumber(performance?.avgRamKb),
    timedOutCount: toNumber(performance?.timedOutCount),
  };
  const empty =
    telemetry.testsPassed === null &&
    telemetry.testsTotal === null &&
    telemetry.failedCases.length === 0 &&
    telemetry.avgExecutionTimeMs === null &&
    telemetry.avgRamKb === null &&
    telemetry.timedOutCount === null;
  return empty ? null : telemetry;
}

/** Metrics shown for a refactoring solution, in the order the panel reads them. */
export const REFACTORING_METRIC_KEYS = [
  'complexityScore',
  'styleScore',
  'cyclomaticComplexity',
  'maxNestingDepth',
  'complexityIssueCount',
  'styleIssueCount',
] as const;
export type RefactoringMetricKey = (typeof REFACTORING_METRIC_KEYS)[number];

/** One refactoring metric with its frozen baseline and submitted values. */
export interface RefactoringMetricRow {
  readonly key: RefactoringMetricKey;
  readonly baseline: number | null;
  readonly submitted: number | null;
}

/** Behavior gate of a refactoring correction; `null` when the back did not report it. */
export interface RefactoringBehaviorView {
  readonly preserved: boolean | null;
  readonly testsPassed: number | null;
  readonly testsTotal: number | null;
}

/** Maintainability gate of a refactoring correction. */
export interface RefactoringMaintainabilityView {
  readonly improved: boolean | null;
  readonly rows: readonly RefactoringMetricRow[];
  readonly complexityImprovementPct: number | null;
  readonly styleRegressionPct: number | null;
  readonly minComplexityImprovementPct: number | null;
  readonly maxStyleRegressionPct: number | null;
}

/** Refactoring evidence ready for the review panel. */
export interface RefactoringEvidenceView {
  readonly behavior: RefactoringBehaviorView | null;
  readonly maintainability: RefactoringMaintainabilityView | null;
  readonly hasMetrics: boolean;
  readonly policyVersion: number | null;
  readonly testsSha: string | null;
}

/**
 * Normalizes the refactoring evidence the correction carries. The gates come from the backend as
 * booleans and are never recomputed: the screen only presents them with their measurements.
 * @param evidence the wire block, absent for other modalities and for older corrections
 * @returns the view, or null when there is nothing to present
 */
export function refactoringEvidenceView(
  evidence: RefactoringEvidence | null | undefined,
): RefactoringEvidenceView | null {
  if (!evidence) return null;
  const behavior: RefactoringBehaviorView | null = evidence.behavior
    ? {
        preserved:
          evidence.behavior.preserved === true
            ? true
            : evidence.behavior.preserved === false
              ? false
              : null,
        testsPassed: toNumber(evidence.behavior.testsPassed),
        testsTotal: toNumber(evidence.behavior.testsTotal),
      }
    : null;
  const maintainability = evidence.maintainability ?? null;
  const baseline = maintainability?.baseline ?? null;
  const submitted = maintainability?.submitted ?? null;
  const hasMetrics =
    !!baseline &&
    !!submitted &&
    REFACTORING_METRIC_KEYS.some(
      key => toNumber(baseline[key]) !== null || toNumber(submitted[key]) !== null,
    );
  const rows: readonly RefactoringMetricRow[] = hasMetrics
    ? REFACTORING_METRIC_KEYS.map(key => ({
        key,
        baseline: baseline ? toNumber(baseline[key]) : null,
        submitted: submitted ? toNumber(submitted[key]) : null,
      }))
    : [];
  const complexityImprovementPct = toNumber(maintainability?.delta?.complexityImprovementPct);
  const styleRegressionPct = toNumber(maintainability?.delta?.styleRegressionPct);
  const minComplexityImprovementPct = toNumber(
    maintainability?.thresholds?.minComplexityImprovementPct,
  );
  const maxStyleRegressionPct = toNumber(maintainability?.thresholds?.maxStyleRegressionPct);
  const maintainabilityView: RefactoringMaintainabilityView | null = maintainability
    ? {
        improved:
          maintainability.improved === true
            ? true
            : maintainability.improved === false
              ? false
              : null,
        rows,
        complexityImprovementPct,
        styleRegressionPct,
        minComplexityImprovementPct,
        maxStyleRegressionPct,
      }
    : null;
  return {
    behavior,
    maintainability: maintainabilityView,
    hasMetrics,
    policyVersion: toNumber(evidence.policyVersion),
    testsSha: evidence.testsSha ?? null,
  };
}

export interface RubricView {
  mode: 'preset' | 'custom';
  presetName: string | null;
  presetVersion: number | null;
  profileName: string | null;
  profileVersion: number | null;
  correctnessThreshold: number | null;
  weights: { dimension: string; weight: number }[];
  styleChecks: string[] | null;
}

/** Raw percentage of one dimension in the rubric weights, or null when the rubric has none. */
function weightOf(
  weights: NonNullable<CorrectionRubric['weights']>,
  dimension: DimensionType,
): number | null {
  switch (dimension) {
    case 'CORRECTNESS':
      return toNumber(weights.correctness);
    case 'PERFORMANCE':
      return toNumber(weights.performance);
    case 'COMPLEXITY':
      return toNumber(weights.complexity);
    case 'STYLE':
      return toNumber(weights.style);
    case 'CUSTOM_CRITERIA':
      return toNumber(weights.customCriteria);
  }
}

/** Normalizes the rubric snapshot; null when the correction predates it. */
export function rubricView(rubric: CorrectionRubric | null | undefined): RubricView | null {
  if (!rubric) return null;
  const raw = rubric.weights;
  const weights = raw
    ? DIMENSION_TYPES.flatMap(dimension => {
        const weight = weightOf(raw, dimension);
        // The criteria block only exists in rubrics that configure it.
        return dimension === 'CUSTOM_CRITERIA' && weight === null
          ? []
          : [{ dimension, weight: weight ?? 0 }];
      })
    : [];
  return {
    mode: rubric.mode === 'custom' ? 'custom' : 'preset',
    presetName: rubric.presetName ?? null,
    presetVersion: rubric.presetVersion ?? null,
    profileName: rubric.profileName ?? null,
    profileVersion: rubric.profileVersion ?? null,
    correctnessThreshold: toNumber(rubric.correctnessThreshold),
    weights,
    styleChecks: rubric.styleChecks ?? null,
  };
}

/** Why a read failed, in the terms the screen distinguishes. */
export type ReadFailure = 'unavailable' | 'conflict' | 'tooLarge' | 'serviceDown' | 'generic';

/**
 * Maps a failed read. 404 (not yours or unknown) and 403 look the same on purpose: the screen
 * must not reveal whether an attempt exists. The status is read from the `ApiError` the
 * interceptor makes of every problem+json answer, or from the raw `HttpErrorResponse`.
 */
export function readFailure(error: unknown): ReadFailure {
  const status = httpStatusOf(error);
  if (status === 404 || status === 403) return 'unavailable';
  if (status === 409) return 'conflict';
  if (status === 413) return 'tooLarge';
  if (status === 503) return 'serviceDown';
  return 'generic';
}

function toChallengeAttempt(attempt: MyAttempt): ChallengeAttempt {
  const detail = attempt.detail;
  return {
    attemptId: detail.attemptId,
    attemptNumber: detail.attemptNumber,
    status: detail.status,
    startedAt: detail.startedAt,
    completedAt: detail.completedAt,
    score: detail.score,
    effectiveScore: detail.effectiveScore,
    verdict: detail.verdict,
    closureReason: detail.closureReason,
    late: detail.late,
  };
}

function byAttemptOrder(a: ChallengeAttempt, b: ChallengeAttempt): number {
  const left = a.attemptNumber ?? Number.MAX_SAFE_INTEGER;
  const right = b.attemptNumber ?? Number.MAX_SAFE_INTEGER;
  if (left !== right) return left - right;
  return (a.startedAt ?? '').localeCompare(b.startedAt ?? '');
}

/**
 * Practical attempts of one challenge in one course, in attempt order, out of the student's own
 * list. The same challenge can be taken in several courses, so both ids filter the list.
 */
export function attemptsOfChallenge(
  all: readonly MyAttempt[],
  challengeId: string,
  courseId: string,
): ChallengeAttemptList | null {
  const own = all.filter(
    attempt => attempt.challengeId === challengeId && attempt.courseId === courseId,
  );
  if (own.length === 0) return null;
  return {
    courseId,
    title: own.find(attempt => attempt.title)?.title ?? null,
    attempts: own.map(toChallengeAttempt).sort(byAttemptOrder),
  };
}

/**
 * Attempts of one challenge from Motor's history of one student, in attempt order. Motor already
 * filters by challenge, course and student, so this only maps the rows. `null` when there are none.
 */
export function historyOfChallenge(
  rows: readonly AttemptHistoryRow[],
  courseId: string,
): ChallengeAttemptList | null {
  if (rows.length === 0) return null;
  return {
    courseId,
    title: null,
    attempts: rows.map(toHistoryAttempt).sort(byAttemptOrder),
  };
}

function toHistoryAttempt(row: AttemptHistoryRow): ChallengeAttempt {
  return {
    attemptId: row.attemptId,
    attemptNumber: row.attemptNumber,
    status: row.status,
    startedAt: row.startedAt,
    completedAt: row.completedAt,
    score: row.score,
    effectiveScore: row.effectiveScore,
    verdict: row.verdict,
    closureReason: row.closureReason,
    late: row.late === true,
  };
}

/** Splits milliseconds into whole hours, minutes and seconds. */
export function splitDuration(ms: number): { hours: number; minutes: number; seconds: number } {
  const total = Math.max(0, Math.floor(ms / 1000));
  return {
    hours: Math.floor(total / 3600),
    minutes: Math.floor((total % 3600) / 60),
    seconds: total % 60,
  };
}

/** `1 h 05 min 09 s`, dropping the empty leading units. */
export function formatDuration(ms: number): string {
  const { hours, minutes, seconds } = splitDuration(ms);
  if (hours > 0) return `${hours} h ${String(minutes).padStart(2, '0')} min`;
  if (minutes > 0) return `${minutes} min ${String(seconds).padStart(2, '0')} s`;
  return `${seconds} s`;
}

/**
 * The review's technical detail in the shape the existing technical components read, so the
 * findings, the breakdown, the telemetry and the rubric render the same correction Motor graded.
 * `null` unless Motor included it (`feedbackState` `AVAILABLE`).
 */
export function correctionOfReview(review: MotorAttemptReview | undefined): Correction | undefined {
  const detail = review?.correction;
  if (review?.feedbackState !== 'AVAILABLE' || !detail) return undefined;
  return {
    correctionId: review.correctionId ?? null,
    challengeId: review.challengeId,
    attemptId: review.attemptId,
    status: detail.status,
    verdict: detail.technicalVerdict ?? null,
    quality: detail.technicalQuality,
    reason: detail.reason ?? null,
    feedback: detail.feedback ?? null,
    feedbackItems: detail.feedbackItems ?? null,
    dimensions: detail.dimensions ?? null,
    rubric: detail.rubric ?? null,
    gradingPlan: detail.gradingPlan ?? null,
    submittedSha: detail.submittedSha ?? null,
    evaluatedAt: detail.evaluatedAt ?? null,
  };
}

/**
 * How the technical block reads a review without feedback, in the failure terms it already shows.
 * A temporarily unavailable Practical can be retried; a missing reference or a non-practical
 * challenge cannot. Hidden and not-corrected attempts never reach the technical block.
 */
export function technicalFailureOf(feedbackState: string | undefined): ReadFailure | null {
  switch (feedbackState) {
    case undefined:
    case 'AVAILABLE':
    case 'WITHHELD_BY_POLICY':
    case 'NOT_CORRECTED':
      return null;
    case 'TEMPORARILY_UNAVAILABLE':
      return 'serviceDown';
    default:
      return 'unavailable';
  }
}

/** Rules Motor uses to pick the attempt that counts. */
export const COUNTED_ATTEMPT_RULES = ['BEST', 'LAST', 'FIRST_PASSED'] as const;

/** What the screen says about the attempt that counts for the node. */
export interface CountedAttemptView {
  /** Whether the reviewed attempt is the one that counts. */
  isThisAttempt: boolean;
  /** Attempt that counts, to link to its own review; null when it is this one. */
  otherAttemptId: string | null;
  countedScore: number | null;
  /** One of {@link COUNTED_ATTEMPT_RULES}, or null when Motor sends an unknown rule. */
  rule: string | null;
  attemptsLeft: number | null;
}

/**
 * Reads Motor's counted attempt of the node. `null` while no attempt counts yet (in progress,
 * pending correction, no result or no attempts): the screen then says nothing rather than guess.
 */
export function countedAttemptView(
  counted: NodeCountedAttempt | null | undefined,
  attemptId: string | null,
): CountedAttemptView | null {
  if (counted?.state !== 'COUNTED' || !counted.countedAttemptId) return null;
  const isThisAttempt = counted.countedAttemptId === attemptId;
  const rule = counted.countedAttemptRule ?? null;
  return {
    isThisAttempt,
    otherAttemptId: isThisAttempt ? null : counted.countedAttemptId,
    countedScore: toNumber(counted.countedScore),
    rule:
      rule !== null && (COUNTED_ATTEMPT_RULES as readonly string[]).includes(rule) ? rule : null,
    attemptsLeft: toNumber(counted.attemptsLeft),
  };
}
/** Who grades a row of the breakdown: fixed rules or an LLM; null when the source does not say. */
export type BreakdownGrader = 'automatic' | 'ai' | null;

/** Where a row of the breakdown stands. */
export type BreakdownRowState =
  | 'graded'
  | 'pending'
  | 'pendingReview'
  | 'aiPending'
  | 'notApplicable'
  | 'notGraded'
  | 'unavailable';

/** One test suite of the run, as the student may see it. */
export interface BreakdownSuite {
  readonly id: string;
  readonly approved: boolean | null;
  readonly earned: number | null;
  readonly max: number | null;
}

/** Where one component of the run stands. */
export type ComponentState =
  'scored' | 'doesNotScore' | 'failedCompile' | 'timedOut' | 'outOfMemory' | 'unknown';

/** One component of the run, with its own state, its points and the suites it ran. */
export interface BreakdownComponent {
  readonly id: string;
  readonly state: ComponentState;
  /** Points the component earned; a null amount is read as 0. */
  readonly earned: number;
  /** Points the component could earn; a null amount is read as 0. */
  readonly max: number;
  readonly suites: readonly BreakdownSuite[];
}

/** One evaluation of the result: what it weighs, what it scored, what it added and why. */
export interface BreakdownRow {
  readonly id: string;
  /** Engine dimension of the row, named through the dictionary; null for rubric criteria. */
  readonly dimension: string | null;
  /** Name of a rubric criterion, as the teacher wrote it; null for dimensions. */
  readonly label: string | null;
  /** Public expectations of a criterion; dimensions are described by the dictionary. */
  readonly description: string | null;
  readonly grader: BreakdownGrader;
  /** `SANDBOX` or `STATIC` for dimensions; null otherwise. */
  readonly measuredBy: string | null;
  readonly state: BreakdownRowState;
  /** Percentage applied to the row, already redistributed by the back. */
  readonly weight: number | null;
  /** Percentage the teacher configured, only when it differs from the applied one. */
  readonly configuredWeight: number | null;
  readonly score: number | null;
  readonly contribution: number | null;
  /** Original score before rectification, present only when the rectified score changed. */
  readonly originalScore?: number | null;
  /** Original contribution before rectification, present only when the rectified contribution changed. */
  readonly originalContribution?: number | null;
  readonly minimum: number | null;
  /** Whether the row did not reach its minimum. */
  readonly belowMinimum: boolean;
  /** Whether a graded row adds nothing because correctness stayed under its minimum. */
  readonly cappedByCorrectness: boolean;
  readonly testsPassed: number | null;
  readonly testsTotal: number | null;
  readonly failedCases: readonly string[];
  readonly suites: readonly BreakdownSuite[];
  /** Components of the run, each with its own state and points; empty on single-component runs. */
  readonly components: readonly BreakdownComponent[];
  readonly avgExecutionTimeMs: number | null;
  readonly avgRamKb: number | null;
  readonly timedOutCount: number | null;
  /** One line per criterion of the criteria block. */
  readonly summaries: readonly string[];
  /** Published explanation of a rubric criterion. */
  readonly feedback: string | null;
  /** Actionable guidance on how to score higher on a criterion; null when absent. */
  readonly scoringGuidance: string | null;
  /** Language code of the stored criterion feedback (`es`, `en`, `pt`), or null when localized/legacy. */
  readonly feedbackLanguage: string | null;
  /** Things done well, from the published AI feedback; absent when none were published. */
  readonly strengths?: readonly string[];
  /** Things to improve, from the published AI feedback; absent when none were published. */
  readonly improvements?: readonly string[];
  /** When the next background AI attempt of a pending row runs; null when none is scheduled. */
  readonly nextAttemptAt?: string | null;
  /** Findings of the row, errors first. */
  readonly findings: readonly FeedbackItem[];
  /** Active style criteria; only for the style dimension. */
  readonly styleChecks: readonly string[] | null;
  /** Average cyclomatic complexity per function; only the static complexity dimension has it. */
  readonly cyclomaticComplexity?: number | null;
  /** Deepest nesting level; only the static complexity dimension has it. */
  readonly maxNestingDepth?: number | null;
  /** Findings of a static dimension; `0` means the code is clean, `null` that nothing was measured. */
  readonly issueCount?: number | null;
  /** Why a dimension has no usable score; only dimensions can have it. */
  readonly reason?: DimensionReason | null;
}

const DIMENSION_REASONS: readonly DimensionReason[] = [
  'WEIGHT_ZERO',
  'PARSE_FAILURE',
  'STATIC_ANALYSIS_UNAVAILABLE',
  'NO_STATIC_ANALYZER',
];

/** Narrows the wire code of a reason; a code from a newer back is ignored instead of shown raw. */
function reasonOf(value: string | null | undefined): DimensionReason | null {
  return DIMENSION_REASONS.find(reason => reason === value) ?? null;
}

/** Where the rows of the breakdown come from. */
export type BreakdownKind = 'criteria' | 'dimensions';

/** How the result of the attempt was computed, row by row. */
export interface ResultBreakdown {
  readonly kind: BreakdownKind;
  readonly rows: readonly BreakdownRow[];
  /** Total the rows add up to, 0-100, as the back computed it; null while it is not known. */
  readonly total: number | null;
  /** Score that passes, on the 0-100 scale of the rows; null when the back does not send it. */
  readonly passingThreshold: number | null;
  readonly thresholdInclusive: boolean;
  /** Whether every minimum was met; null when the source has no minimums. */
  readonly minimumsMet: boolean | null;
  /** The total was published without the AI criteria that are still pending. */
  readonly provisional?: boolean;
}

const SEVERITY_ORDER: Readonly<Record<FeedbackSeverity, number>> = {
  ERROR: 0,
  WARNING: 1,
  INFO: 2,
};

function bySeverity(left: FeedbackItem, right: FeedbackItem): number {
  return SEVERITY_ORDER[severityOf(left)] - SEVERITY_ORDER[severityOf(right)];
}

function rowStateOf(state: string): BreakdownRowState {
  switch (state) {
    case 'COMPLETED':
      return 'graded';
    case 'PENDING_SANDBOX':
      return 'pending';
    case 'PENDING_REVIEW':
      return 'pendingReview';
    case 'NOT_APPLICABLE':
      return 'notApplicable';
    default:
      return 'notGraded';
  }
}

function suiteViewOf(suite: SuiteOutcome): BreakdownSuite {
  return {
    id: suite.id,
    approved: suite.approved ?? null,
    earned: toNumber(suite.earned),
    max: toNumber(suite.max),
  };
}

/**
 * Suites no component of the run names: they are the flat list of the row. On a single-component
 * run that is every suite, exactly as before the grouping existed.
 */
function suitesOf(evidence: DimensionEvidence | null): BreakdownSuite[] {
  const grouped = new Set(
    (evidence?.components ?? []).flatMap(component =>
      component.componentId ? [component.componentId] : [],
    ),
  );
  return (evidence?.suites ?? [])
    .filter(suite => !suite.componentId || !grouped.has(suite.componentId))
    .map(suiteViewOf);
}

/**
 * How the engine ended one component. A timeout or a run out of memory never reached the compiler,
 * so the compilation status it did not send says nothing about a compile failure.
 */
function componentStateOf(component: ComponentOutcome): ComponentState {
  const status = (component.status ?? '').toUpperCase();
  if (status === 'TIMEOUT') return 'timedOut';
  if (status === 'OOM' || status === 'OUT_OF_MEMORY') return 'outOfMemory';
  switch ((component.compilationStatus ?? '').toUpperCase()) {
    case 'FAILED':
      return 'failedCompile';
    case 'NO_HIDDEN_TESTS':
      return 'doesNotScore';
    case 'OK':
      return 'scored';
    default:
      // A component that finished without a compilation status scored whatever it earned; a state
      // this screen does not know is never guessed as a compile failure.
      return status === 'COMPLETED' ? 'scored' : 'unknown';
  }
}

/** Components of the run with their points and the suites each one ran. */
function componentsOf(evidence: DimensionEvidence | null): BreakdownComponent[] {
  const suites = evidence?.suites ?? [];
  return (evidence?.components ?? []).map(component => ({
    id: component.componentId,
    state: componentStateOf(component),
    earned: toNumber(component.earned) ?? 0,
    max: toNumber(component.max) ?? 0,
    suites: suites.filter(suite => suite.componentId === component.componentId).map(suiteViewOf),
  }));
}

/** Components the correction reports, wherever it attached them; empty on single-component runs. */
function runComponents(correction: Correction): BreakdownComponent[] {
  for (const result of correction.dimensions ?? []) {
    const components = componentsOf(result.evidence ?? null);
    if (components.length > 0) return components;
  }
  return [];
}

/** Findings of the correction by dimension, errors first. */
function findingsByDimension(correction: Correction): Map<string, FeedbackItem[]> {
  const byDimension = new Map<string, FeedbackItem[]>();
  for (const item of allFindings(correction)) {
    const key = item.dimension ?? GENERAL_DIMENSION;
    byDimension.set(key, [...(byDimension.get(key) ?? []), item]);
  }
  for (const items of byDimension.values()) items.sort(bySeverity);
  return byDimension;
}

function dimensionBreakdown(
  correction: Correction,
  academicResult: MotorAttemptResult | undefined,
): ResultBreakdown | null {
  const results = new Map((correction.dimensions ?? []).map(row => [row.dimension, row]));
  const findings = findingsByDimension(correction);
  const rubric = correction.rubric ?? null;
  const threshold = toNumber(rubric?.correctnessThreshold);
  const correctness = results.get('CORRECTNESS');
  const correctnessScore =
    correctness?.state === 'COMPLETED' ? toNumber(correctness.subScore) : null;
  const correctnessBelow =
    threshold !== null && correctnessScore !== null && correctnessScore < threshold;
  const rows = DIMENSION_TYPES.flatMap((dimension): BreakdownRow[] => {
    const result = results.get(dimension);
    if (!result) return [];
    const evidence = result.evidence ?? null;
    const state = rowStateOf(result.state);
    const score = state === 'graded' ? toNumber(result.subScore) : null;
    const contribution = toNumber(result.contribution);
    const isCorrectness = dimension === 'CORRECTNESS';
    const failedCases = evidence?.failedCases ?? [];
    const failedCaseSet = isCorrectness ? new Set(failedCases) : null;
    const rowFindings = (findings.get(dimension) ?? []).filter(
      item => !failedCaseSet || !isCoveredByFailedCases(item, failedCaseSet),
    );
    return [
      {
        id: dimension,
        dimension,
        label: null,
        // The back explains the dimension under the applied rubric; the dictionary is the fallback.
        description: nonBlank(result.description),
        grader: 'automatic',
        measuredBy: result.source ?? null,
        state,
        weight: toNumber(result.weight),
        configuredWeight: null,
        score,
        contribution,
        minimum: isCorrectness ? threshold : null,
        belowMinimum: isCorrectness && correctnessBelow,
        // The back zeroes the other contributions once correctness is under its minimum.
        cappedByCorrectness:
          !isCorrectness && correctnessBelow && contribution === 0 && (score ?? 0) > 0,
        testsPassed: toNumber(evidence?.testsPassed),
        testsTotal: toNumber(evidence?.testsTotal),
        failedCases,
        suites: suitesOf(evidence),
        components: componentsOf(evidence),
        avgExecutionTimeMs: toNumber(evidence?.avgExecutionTimeMs),
        avgRamKb: toNumber(evidence?.avgRamKb),
        timedOutCount: toNumber(evidence?.timedOutCount),
        summaries: evidence?.findings ?? [],
        feedback: null,
        scoringGuidance: null,
        feedbackLanguage: null,
        findings: rowFindings,
        styleChecks: dimension === 'STYLE' ? (rubric?.styleChecks ?? null) : null,
        cyclomaticComplexity: toNumber(evidence?.cyclomaticComplexity),
        maxNestingDepth: toNumber(evidence?.maxNestingDepth),
        issueCount: toNumber(evidence?.issueCount),
        reason: reasonOf(result.reason),
      },
    ];
  });
  if (rows.length === 0) return null;
  return {
    kind: 'dimensions',
    rows,
    total: qualityOf(correction),
    passingThreshold: academicResult ? thresholdOf(academicResult) : null,
    thresholdInclusive: academicResult?.thresholdInclusive === true,
    minimumsMet: threshold === null || correctnessScore === null ? null : !correctnessBelow,
  };
}

function graderOf(source: string | null | undefined): BreakdownGrader {
  if (source === 'DETERMINISTIC') return 'automatic';
  return source === 'NON_DETERMINISTIC' ? 'ai' : null;
}

/** Threshold of the result on the 0-100 scale of the criteria; null without a usable scale. */
function thresholdOf(result: MotorAttemptResult): number | null {
  const threshold = toNumber(result.approvalThreshold);
  const max = toNumber(result.maxScore);
  if (threshold === null) return null;
  if (max === null || max === 100) return threshold;
  return max > 0 ? (threshold * 100) / max : null;
}

/** Non-blank entries of an optional list of short texts. */
function listOf(values: readonly string[] | null | undefined): string[] {
  return (values ?? []).flatMap(value => {
    const text = nonBlank(value);
    return text ? [text] : [];
  });
}

/** Row of an AI criterion that only Practical's grading plan knows: pending or rectified. */
function aiCriterionRowOf(
  item: GradingPlanItemResult,
  pinned: readonly LlmGradingCriterion[],
  published: GradingFeedback | null | undefined,
): BreakdownRow {
  const snapshot = pinned.find(criterion => criterion.criterionId === item.itemId);
  const explanation = published?.content.criteria.find(
    criterion => criterion.criterionId === item.itemId,
  );
  const score = toNumber(item.score);
  const weight = toNumber(item.weight) ?? toNumber(snapshot?.weight);
  const effective = toNumber(item.effectiveWeight);
  const aiPending = item.aiPending === true && score === null;
  return {
    id: item.itemId,
    dimension: null,
    label: nonBlank(item.label) ?? nonBlank(snapshot?.label) ?? item.itemId,
    description: nonBlank(item.description) ?? nonBlank(snapshot?.description),
    grader: 'ai',
    measuredBy: null,
    state: aiPending ? 'aiPending' : score === null ? 'unavailable' : 'graded',
    weight: effective ?? weight,
    configuredWeight: effective !== null && effective !== weight ? weight : null,
    score,
    contribution: toNumber(item.contribution),
    minimum: toNumber(item.minimum),
    belowMinimum: false,
    cappedByCorrectness: false,
    testsPassed: null,
    testsTotal: null,
    failedCases: [],
    suites: [],
    components: [],
    avgExecutionTimeMs: null,
    avgRamKb: null,
    timedOutCount: null,
    summaries: [],
    feedback: nonBlank(explanation?.feedback),
    scoringGuidance: nonBlank(explanation?.scoringGuidance),
    feedbackLanguage: normalizeLanguage(published?.content.language),
    strengths: listOf(explanation?.strengths),
    improvements: listOf(explanation?.improvements),
    nextAttemptAt: aiPending ? (item.nextAttemptAt ?? null) : null,
    findings: [],
    styleChecks: null,
  };
}

/** Result criteria enriched only with the attempt-pinned public rubric. */
function criteriaBreakdown(
  result: MotorAttemptResult | undefined,
  correction: Correction | undefined,
  pinned: readonly LlmGradingCriterion[],
  published: GradingFeedback | null | undefined,
  plan: GradingPlanResult | null | undefined,
): ResultBreakdown | null {
  const list: readonly MotorAttemptCriterion[] = result?.criteria?.length
    ? result.criteria
    : (published?.content.criteria ?? []).map(criterion => ({
        criterionId: criterion.criterionId,
        feedback: criterion.feedback,
      }));
  const gradingPlanOfRows = plan ?? correction?.gradingPlan;
  // Practical's plan can carry an AI criterion the Motor result lacks: still pending, or graded
  // after the provisional grade was published (rectified).
  const extraItems = (gradingPlanOfRows?.items ?? []).filter(
    item =>
      item.source === 'NON_DETERMINISTIC' &&
      !list.some(criterion => criterion.criterionId === item.itemId) &&
      !item.notApplicable &&
      (item.aiPending === true || toNumber(item.score) !== null),
  );
  if (list.length === 0 && extraItems.length === 0) {
    return null;
  }
  const rows = list.map((criterion: MotorAttemptCriterion): BreakdownRow => {
    const snapshot = pinned.find(item => item.criterionId === criterion.criterionId);
    const explanation = published?.content.criteria.find(
      item => item.criterionId === criterion.criterionId,
    );
    // Practical's grading plan says which items stayed under their minimum, so the row can name
    // them even when Motor's copy of the criterion carries no minimum.
    const gradingPlan = plan ?? correction?.gradingPlan;
    const planItem = gradingPlan?.items?.find(item => item.itemId === criterion.criterionId);
    const failedByPlan = gradingPlan?.failedMinimumItemIds?.includes(criterion.criterionId);
    const score = toNumber(criterion.score);
    const weight = toNumber(criterion.weight) ?? toNumber(snapshot?.weight);
    const effective = toNumber(criterion.effectiveWeight);
    const aiPending = planItem?.aiPending === true && score === null;
    return {
      id: criterion.criterionId,
      dimension: null,
      label:
        nonBlank(criterion.label) ??
        nonBlank(snapshot?.label) ??
        nonBlank(planItem?.label) ??
        criterion.criterionId,
      description:
        nonBlank(criterion.description) ??
        nonBlank(snapshot?.description) ??
        nonBlank(planItem?.description),
      grader: graderOf(criterion.source),
      measuredBy: null,
      state: criterion.notApplicable
        ? 'notApplicable'
        : aiPending
          ? 'aiPending'
          : score === null
            ? 'unavailable'
            : 'graded',
      weight: effective ?? weight,
      configuredWeight: effective !== null && effective !== weight ? weight : null,
      score,
      contribution: toNumber(criterion.contribution),
      minimum: toNumber(criterion.minimum) ?? toNumber(planItem?.minimum),
      belowMinimum: criterion.minimumMet === false || failedByPlan === true,
      cappedByCorrectness: false,
      testsPassed: null,
      testsTotal: null,
      failedCases: [],
      suites: [],
      components: [],
      avgExecutionTimeMs: null,
      avgRamKb: null,
      timedOutCount: null,
      summaries: [],
      // What the student reads is the published explanation, which the teacher may have edited;
      // Motor's copy is only the original, kept for when nothing was published.
      feedback: nonBlank(explanation?.feedback) ?? nonBlank(criterion.feedback),
      scoringGuidance:
        nonBlank(criterion.scoringGuidance) ?? nonBlank(explanation?.scoringGuidance),
      feedbackLanguage:
        criterion.source === 'DETERMINISTIC'
          ? null
          : (normalizeLanguage(criterion.feedbackLanguage) ??
            normalizeLanguage(published?.content.language)),
      strengths: listOf(explanation?.strengths),
      improvements: listOf(explanation?.improvements),
      nextAttemptAt: aiPending ? (planItem?.nextAttemptAt ?? null) : null,
      findings: [],
      styleChecks: null,
    };
  });
  const extraRows = extraItems.map((item): BreakdownRow =>
    aiCriterionRowOf(item, pinned, published),
  );
  return {
    kind: 'criteria',
    rows: [...rows, ...extraRows],
    total: correction ? qualityOf(correction) : null,
    passingThreshold: result ? thresholdOf(result) : null,
    thresholdInclusive: result?.thresholdInclusive === true,
    minimumsMet: result?.requiredMinimumsMet ?? null,
    provisional: gradingPlanOfRows?.provisional === true,
  };
}

/** Attaches `originalScore` / `originalContribution` only when the rectified value actually changed. */
function originalDeltas(
  score: number | null,
  contribution: number | null,
  origScore: number | null,
  origContribution: number | null,
): Pick<BreakdownRow, 'originalScore' | 'originalContribution'> {
  return {
    ...(origScore !== null && origScore !== score ? { originalScore: origScore } : {}),
    ...(origContribution !== null && origContribution !== contribution
      ? { originalContribution: origContribution }
      : {}),
  };
}

function rectifiedDimensionRowOf(
  row: MotorAttemptCriterion,
  correction: Correction | undefined,
  findings: Map<string, FeedbackItem[]>,
  correctnessThreshold: number | null,
  correctnessScore: number | null,
): BreakdownRow {
  const dimResult = correction?.dimensions?.find(item => item.dimension === row.criterionId);
  const evidence = dimResult?.evidence ?? null;
  const rubric = correction?.rubric ?? null;
  const score = toNumber(row.score);
  const contribution = toNumber(row.contribution);
  const weight = toNumber(row.weight) ?? toNumber(dimResult?.weight);
  const effective = toNumber(row.effectiveWeight);
  const isCorrectness = row.criterionId === 'CORRECTNESS';
  const failedCases = evidence?.failedCases ?? [];
  const failedCaseSet = isCorrectness ? new Set(failedCases) : null;
  const rowFindings = (findings.get(row.criterionId) ?? []).filter(
    item => !failedCaseSet || !isCoveredByFailedCases(item, failedCaseSet),
  );
  const correctnessBelow =
    correctnessThreshold !== null &&
    correctnessScore !== null &&
    correctnessScore < correctnessThreshold;
  const origScore =
    dimResult && rowStateOf(dimResult.state) === 'graded' ? toNumber(dimResult.subScore) : null;
  const origContribution = toNumber(dimResult?.contribution);

  return {
    id: row.criterionId,
    dimension: row.criterionId,
    label: nonBlank(row.label),
    description: nonBlank(row.description) ?? nonBlank(dimResult?.description),
    grader: row.source ? graderOf(row.source) : 'automatic',
    measuredBy: dimResult?.source ?? null,
    state: row.notApplicable
      ? 'notApplicable'
      : score === null
        ? dimResult
          ? rowStateOf(dimResult.state)
          : 'unavailable'
        : 'graded',
    weight: effective ?? weight,
    configuredWeight: effective !== null && weight !== null && effective !== weight ? weight : null,
    score,
    contribution,
    ...originalDeltas(score, contribution, origScore, origContribution),
    minimum: isCorrectness ? correctnessThreshold : toNumber(row.minimum),
    belowMinimum: isCorrectness
      ? correctnessThreshold !== null && score !== null && score < correctnessThreshold
      : row.minimumMet === false,
    cappedByCorrectness:
      typeof row.capped === 'boolean'
        ? row.capped
        : !isCorrectness && correctnessBelow && contribution === 0 && (score ?? 0) > 0,
    testsPassed: toNumber(evidence?.testsPassed),
    testsTotal: toNumber(evidence?.testsTotal),
    failedCases,
    suites: suitesOf(evidence),
    components: componentsOf(evidence),
    avgExecutionTimeMs: toNumber(evidence?.avgExecutionTimeMs),
    avgRamKb: toNumber(evidence?.avgRamKb),
    timedOutCount: toNumber(evidence?.timedOutCount),
    summaries: evidence?.findings ?? [],
    feedback: null,
    scoringGuidance: null,
    feedbackLanguage: null,
    findings: rowFindings,
    styleChecks: row.criterionId === 'STYLE' ? (rubric?.styleChecks ?? null) : null,
    cyclomaticComplexity: toNumber(evidence?.cyclomaticComplexity),
    maxNestingDepth: toNumber(evidence?.maxNestingDepth),
    issueCount: toNumber(evidence?.issueCount),
    reason: reasonOf(dimResult?.reason),
  };
}

function rectifiedCriterionRowOf(
  row: MotorAttemptCriterion,
  result: MotorAttemptResult | undefined,
  correction: Correction | undefined,
  pinned: readonly LlmGradingCriterion[],
  published: GradingFeedback | null | undefined,
  plan: GradingPlanResult | null | undefined,
): BreakdownRow {
  const origCriterion = result?.criteria?.find(item => item.criterionId === row.criterionId);
  const snapshot = pinned.find(item => item.criterionId === row.criterionId);
  const explanation = published?.content.criteria.find(
    item => item.criterionId === row.criterionId,
  );
  const gradingPlan = plan ?? correction?.gradingPlan;
  const planItem = gradingPlan?.items?.find(item => item.itemId === row.criterionId);
  const score = toNumber(row.score);
  const contribution = toNumber(row.contribution);
  const weight =
    toNumber(row.weight) ?? toNumber(origCriterion?.weight) ?? toNumber(snapshot?.weight);
  const effective = toNumber(row.effectiveWeight);
  const minimum =
    toNumber(row.minimum) ?? toNumber(origCriterion?.minimum) ?? toNumber(planItem?.minimum);
  const belowMinimum =
    row.minimumMet === false
      ? true
      : row.minimumMet === true
        ? false
        : minimum !== null && score !== null
          ? score < minimum
          : false;
  const source = row.source ?? origCriterion?.source ?? planItem?.source;
  const origScore = toNumber(origCriterion?.score) ?? toNumber(planItem?.score);
  const origContribution =
    toNumber(origCriterion?.contribution) ?? toNumber(planItem?.contribution);

  return {
    id: row.criterionId,
    dimension: null,
    label:
      nonBlank(row.label) ??
      nonBlank(origCriterion?.label) ??
      nonBlank(snapshot?.label) ??
      nonBlank(planItem?.label) ??
      row.criterionId,
    description:
      nonBlank(row.description) ??
      nonBlank(origCriterion?.description) ??
      nonBlank(snapshot?.description) ??
      nonBlank(planItem?.description),
    grader: graderOf(source),
    measuredBy: null,
    state: row.notApplicable ? 'notApplicable' : score === null ? 'unavailable' : 'graded',
    weight: effective ?? weight,
    configuredWeight: effective !== null && weight !== null && effective !== weight ? weight : null,
    score,
    contribution,
    ...originalDeltas(score, contribution, origScore, origContribution),
    minimum,
    belowMinimum,
    cappedByCorrectness: false,
    testsPassed: null,
    testsTotal: null,
    failedCases: [],
    suites: [],
    components: [],
    avgExecutionTimeMs: null,
    avgRamKb: null,
    timedOutCount: null,
    summaries: [],
    feedback:
      nonBlank(explanation?.feedback) ??
      nonBlank(row.feedback) ??
      nonBlank(origCriterion?.feedback),
    scoringGuidance:
      nonBlank(row.scoringGuidance) ??
      nonBlank(origCriterion?.scoringGuidance) ??
      nonBlank(explanation?.scoringGuidance),
    feedbackLanguage:
      source === 'DETERMINISTIC'
        ? null
        : (normalizeLanguage(row.feedbackLanguage) ??
          normalizeLanguage(origCriterion?.feedbackLanguage) ??
          normalizeLanguage(published?.content.language)),
    strengths: listOf(explanation?.strengths),
    improvements: listOf(explanation?.improvements),
    findings: [],
    styleChecks: null,
  };
}

/** Breakdown derived from Motor's `rectification.criteria` snapshot when present and non-empty. */
function rectifiedBreakdown(
  correction: Correction | undefined,
  result: MotorAttemptResult | undefined,
  pinned: readonly LlmGradingCriterion[],
  published: GradingFeedback | null | undefined,
  plan: GradingPlanResult | null | undefined,
): ResultBreakdown | null {
  const rectified = result?.rectification;
  const criteria = rectified?.criteria;
  if (!criteria?.length) return null;

  const kind: BreakdownKind = criteria.some(row => row.kind === 'DIMENSION')
    ? 'dimensions'
    : 'criteria';
  const findings = correction ? findingsByDimension(correction) : new Map<string, FeedbackItem[]>();
  const correctnessThreshold = toNumber(correction?.rubric?.correctnessThreshold);
  const correctnessRow = criteria.find(row => row.criterionId === 'CORRECTNESS');
  const correctnessScore = correctnessRow ? toNumber(correctnessRow.score) : null;

  const rows = criteria.map(row =>
    kind === 'dimensions' || row.kind === 'DIMENSION'
      ? rectifiedDimensionRowOf(row, correction, findings, correctnessThreshold, correctnessScore)
      : rectifiedCriterionRowOf(row, result, correction, pinned, published, plan),
  );

  const minimumsMet = rectified?.requiredMinimumsMet ?? result?.requiredMinimumsMet ?? null;

  const total = toNumber(rectified?.sourceQuality) ?? (correction ? qualityOf(correction) : null);

  return {
    kind,
    rows,
    total,
    passingThreshold: result ? thresholdOf(result) : null,
    thresholdInclusive: result?.thresholdInclusive === true,
    minimumsMet,
    ...(kind === 'criteria'
      ? { provisional: (plan ?? correction?.gradingPlan)?.provisional === true }
      : {}),
  };
}

/**
 * How the result of the attempt was computed. The rubric criteria Motor keeps for the grade win,
 * since they are what set it; without them, the engine dimensions of the correction. Each source
 * retains available rows, and every number is the back's: the screen never
 * recomputes a weight, a total or a minimum.
 * @param correction the correction that set the grade, when it is visible
 * @param result Motor's result of the attempt
 * @param pinned public criteria of the rubric the attempt was graded with
 * @param published published LLM feedback of the attempt
 * @param plan grading plan of Practical's own correction, which names the criteria under their
 *        minimum when Motor's copy of the criteria does not
 * @returns the breakdown, or null when no source can be shown
 */
export function resultBreakdown(
  correction: Correction | undefined,
  result: MotorAttemptResult | undefined,
  pinned: readonly LlmGradingCriterion[] = [],
  published?: GradingFeedback | null,
  plan?: GradingPlanResult | null,
): ResultBreakdown | null {
  const breakdown =
    rectifiedBreakdown(correction, result, pinned, published, plan) ??
    criteriaBreakdown(
      result,
      correction,
      pinned,
      result?.criteria?.length ? published : null,
      plan,
    ) ??
    (correction ? dimensionBreakdown(correction, result) : null) ??
    criteriaBreakdown(result, undefined, pinned, published, plan);
  if (!breakdown) return null;
  const rectifiedMinimumsMet = result?.rectification?.requiredMinimumsMet;
  return rectifiedMinimumsMet !== undefined && rectifiedMinimumsMet !== null
    ? { ...breakdown, minimumsMet: rectifiedMinimumsMet }
    : breakdown;
}
