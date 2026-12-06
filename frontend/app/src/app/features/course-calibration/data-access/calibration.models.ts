import { formatNumber } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';

import type { Tone } from '@2026-p4-fe/ui';

import { ApiError } from '../../../core/models/problem-details.model';
import { weightTotal } from './rubric-weights';

/**
 * Wire types of the teacher calibration endpoints of llm-service (`/api/llm/courses/{id}/...`).
 * They keep the backend's casing because the case converter would rewrite dimension keys
 * (`AUTONOMY`) and the case input's `challengeContext`; every request skips it.
 */

/** The five institutional dimensions of a course rubric, in display order. */
export const DIMENSIONS = [
  'AUTONOMY',
  'CLARITY',
  'PROGRESSION',
  'COMPLIANCE',
  'EFFICIENCY',
] as const;
export type Dimension = (typeof DIMENSIONS)[number];

/** @param value a value from the wire (e.g. a 400's `field`) @returns whether it names a dimension */
export function isDimension(value: unknown): value is Dimension {
  return typeof value === 'string' && (DIMENSIONS as readonly string[]).includes(value);
}

/** PAR-14: a run passes with a final MAE up to 5 and no individual error above 10. */
export const MAX_FINAL_MAE = 5;
export const MAX_INDIVIDUAL_ERROR = 10;

/** A Golden Set is published with 3 to 12 cases (llm-service `RubricBundle.MAX_CASES`). */
export const MIN_CASES = 3;
export const MAX_CASES = 12;

export type VersionState = 'DRAFT' | 'PUBLISHED' | 'SUPERSEDED';

/** Anchor levels of a dimension, low to high. */
export const LEVELS = ['low', 'medium', 'high'] as const;
export type Level = (typeof LEVELS)[number];

export interface RubricAnchor {
  behavior: string | null;
  reference_score: number | null;
  example: string | null;
}

export interface RubricAnchors {
  low: RubricAnchor | null;
  medium: RubricAnchor | null;
  high: RubricAnchor | null;
}

export interface RubricDimension {
  key: Dimension;
  label: string | null;
  criterion: string | null;
  anchors: RubricAnchors | null;
  weight: number | null;
}

/** `GET /rubrics`, `GET /rubrics/{id}`, `GET /rubric-templates`. */
export interface RubricVersion {
  id: string;
  family_id: string;
  version: number;
  name: string;
  state: VersionState;
  revision: number;
  template_origin_version_id?: string | null;
  dimensions?: RubricDimension[] | null;
}

export interface Page<T> {
  items: T[];
}

/** One case as the version list shows it. */
export interface GoldenSetCaseSummary {
  id: string;
  order: number;
  author?: string | null;
  review_state?: string | null;
}

/** `GET /golden-sets` items. */
export interface GoldenSetVersion {
  id: string;
  family_id: string;
  name: string;
  version: number;
  state: VersionState;
  based_on_version_id?: string | null;
  cases?: GoldenSetCaseSummary[] | null;
  created_at?: string | null;
  /** The rubric pack version these cases were prepared for (and its keys), when there is one. */
  prepared_for_rubric_version_id?: string | null;
  prepared_dimension_keys?: string[] | null;
}

export type TranscriptRole = 'STUDENT' | 'TUTOR';

export interface TranscriptMessage {
  role: TranscriptRole;
  content: string;
  position: number;
}

export interface ChallengeContext {
  externalChallengeId?: string;
  statement?: string;
}

/**
 * Scores and notes of a case, by dimension key: the five institutional dimensions, or the free
 * keys of a rubric pack when the Golden Set was derived for one.
 */
export type DimensionScores = Partial<Record<string, number>>;
export type DimensionNotes = Partial<Record<string, string>>;

/** A case of a version detail; the editable fields round-trip into a PATCH. */
export interface GoldenSetCase {
  id: string;
  order: number;
  transcript: TranscriptMessage[];
  reference_scores: DimensionScores;
  challengeContext?: ChallengeContext | null;
  metadata?: Record<string, unknown> | null;
  author?: string | null;
  review_state?: string | null;
  score_justifications?: DimensionNotes | null;
}

/** `GET /golden-sets/{id}`. */
export interface GoldenSetDetail {
  id: string;
  family_id: string;
  name: string;
  version: number;
  state: VersionState;
  based_on_version_id?: string | null;
  cases: GoldenSetCase[];
  /** The rubric pack version this Golden Set was derived for, if any. */
  prepared_for_rubric_version_id?: string | null;
  /** The pack's dimension keys when it was derived: its cases are scored on these. */
  prepared_dimension_keys?: string[] | null;
  /** Levels per criterion (decision 13); absent on sets saved before it. */
  level_coverage?: LevelCoverage | null;
}

/** Cases still missing for one criterion, per level. */
export interface LevelCoverageGap {
  criterion: string;
  missing: Partial<Record<'LOW' | 'MEDIUM' | 'HIGH', number>>;
}

/** `UNKNOWN` means the set has no rubric yet, so the levels cannot be read. */
export interface LevelCoverage {
  status: 'COMPLETE' | 'INCOMPLETE' | 'MISSING' | 'UNKNOWN';
  criteria: LevelCoverageGap[];
}

/**
 * @param detail a Golden Set version
 * @returns the dimension keys its cases are scored on: the pack's keys when it was derived for a
 *   rubric pack, the five institutional dimensions otherwise
 */
export function caseDimensionKeys(
  detail: Pick<GoldenSetDetail, 'prepared_dimension_keys'> | null | undefined,
): readonly string[] {
  const prepared = (detail?.prepared_dimension_keys ?? []).filter(
    key => typeof key === 'string' && key.trim() !== '',
  );
  return prepared.length ? [...new Set(prepared)] : DIMENSIONS;
}

/** Body of `POST /golden-sets/{id}/cases` and `PATCH .../cases/{caseId}` (full replace). */
export interface GoldenSetCaseInput {
  transcript: TranscriptMessage[];
  challengeContext?: ChallengeContext | null;
  metadata?: Record<string, unknown> | null;
  reference_scores: DimensionScores;
  score_justifications?: DimensionNotes | null;
}

export type RunState = 'QUEUED' | 'RUNNING' | 'PASSED' | 'FAILED' | 'CANCELLED' | 'EXPIRED';

/** `GET /calibrations` items and the run of every write. Null fields are left out. */
export interface CalibrationRun {
  id: string;
  course_id: string;
  stage?: string;
  state: RunState;
  progress?: number;
  rubric_version_id?: string;
  golden_set_version_id?: string;
  model_deployment_id?: string;
  mae_final?: number;
  max_individual_error?: number;
  created_at?: string;
  finished_at?: string;
  failure_code?: string;
  failure_detail?: string;
  /** The text of the verdict when the run did not pass. */
  reason?: string;
  expiration_reason?: string;
  /** Only present (true) on the run that governs the course when its skills changed since. */
  skills_outdated?: boolean;
}

/** `GET /calibration-history` items: the run of the course list, without the course id. */
export type HistoryRun = Omit<CalibrationRun, 'course_id'>;

/** `GET /calibration-history?page&size`: zero-based page of the course's runs, newest first. */
export interface HistoryPage {
  items: HistoryRun[];
  page: number;
  size: number;
  total_elements: number;
}

/** Known technical failure codes of a run (`failure_code`); others read as a generic failure. */
export const RUN_FAILURE_CODES: readonly string[] = [
  'MALFORMED_MODEL_RESPONSE',
  'PROVIDER_RATE_LIMIT',
  'PROVIDER_UNAVAILABLE',
  'PROVIDER_TIMEOUT',
  'PROVIDER_CONNECTION_FAILED',
  'CALIBRATION_TIME_BUDGET_EXCEEDED',
  'CALIBRATION_EXECUTION_FAILED',
  'QUOTA_EXCEEDED',
  'EVALUATOR_UNAVAILABLE',
];

/** @param state a run state @returns the badge tone that goes with its text */
export function runTone(state: RunState): Tone {
  switch (state) {
    case 'PASSED':
      return 'success';
    case 'FAILED':
      return 'danger';
    case 'RUNNING':
      return 'primary';
    case 'QUEUED':
      return 'neutral';
    default:
      return 'neutral';
  }
}

/**
 * @param run a failed run
 * @returns the i18n key of why it failed: its stable code when known, a generic failure for an
 *   unknown code, and "out of tolerance" when it finished without one
 */
export function runFailureKey(run: Pick<CalibrationRun, 'failure_code'>): string {
  if (run.failure_code && RUN_FAILURE_CODES.includes(run.failure_code)) {
    return `courses.calibration.run.failure.${run.failure_code}`;
  }
  return run.failure_code
    ? 'courses.calibration.run.failure.generic'
    : 'courses.calibration.run.outOfTolerance';
}

/** A teacher's change to one human reference score, with the reason it is kept with. */
export interface ScoreCorrection {
  case_id: string;
  /** A dimension, or the key of the criterion of a rubric pack. */
  dimension: string;
  from: number;
  to: number;
  reason: string;
}

/** A case of the next version's draft to replace, built from the corrections. */
export interface CaseUpdate {
  case_id: string;
  input: GoldenSetCaseInput;
}

/**
 * Builds the case replacements of the next version's draft. The next version copies the cases with
 * new ids, so a corrected case is found in the draft by its order.
 *
 * @param base the version the run used
 * @param draft its next version, a draft
 * @param corrections the changes the teacher asked for, on cases of `base`
 * @returns one full replacement per corrected case
 * @throws Error when a correction names a case missing from either version
 */
export function planCaseUpdates(
  base: GoldenSetDetail,
  draft: GoldenSetDetail,
  corrections: readonly ScoreCorrection[],
): CaseUpdate[] {
  const byCase = new Map<string, ScoreCorrection[]>();
  for (const correction of corrections) {
    byCase.set(correction.case_id, [...(byCase.get(correction.case_id) ?? []), correction]);
  }
  return [...byCase.entries()].map(([baseCaseId, changes]) => {
    const baseCase = base.cases.find(item => item.id === baseCaseId);
    const draftCase = draft.cases.find(item => item.order === baseCase?.order);
    if (!baseCase || !draftCase) {
      throw new Error(`The next version has no case for ${baseCaseId}`);
    }
    const scores: DimensionScores = { ...draftCase.reference_scores };
    const notes: DimensionNotes = { ...draftCase.score_justifications };
    for (const change of changes) {
      scores[change.dimension] = change.to;
      notes[change.dimension] = change.reason;
    }
    return {
      case_id: draftCase.id,
      input: {
        transcript: draftCase.transcript,
        challengeContext: draftCase.challengeContext ?? null,
        metadata: draftCase.metadata ?? null,
        reference_scores: scores,
        score_justifications: notes,
      },
    };
  });
}

/** `POST /golden-set-imports` and `/validate`: READY can be committed, FAILED cannot. */
export interface ImportBatch {
  id: string;
  golden_set_version_id?: string | null;
  format?: string | null;
  state: string;
  rows: number;
}

export type StabilityState = 'RUNNING' | 'STABLE_PASSED' | 'FAILED';

/** `GET /calibrations/{runId}/metrics`: one row per case (and subcriterion). */
export interface RunMetric {
  run_id: string;
  case_id: string;
  subcriterion_id?: string | null;
  dimension?: string | null;
  human_score: number;
  model_score: number;
  absolute_error: number;
  threshold: number;
  /** Only on the per-dimension rows of a global rubric: the model's repetitions disagreed too much. */
  unstable?: boolean;
  /** Only when the run used the evaluation team: what A, B and the arbiter chose in this criterion. */
  team?: TeamDimension | null;
}

export interface RunMetrics {
  run_id: string;
  metrics: RunMetric[];
  /** Only when the run used the evaluation team. */
  team?: RunTeam | null;
  /** Only when the run measured what the teacher's package does (with and without it). */
  effect?: RunEffect | null;
}

/** Which way the package moved the evaluator from the teacher's reference. */
export type EffectVerdict = 'ACERCA' | 'SIN_EFECTO' | 'ALEJA';

/** One measurement against the teacher's reference. */
export interface EffectMeasurement {
  /** The mean error of the final score against the reference, in points. */
  distance: number;
  /** The share (0 to 1) of scores at the level of the reference; absent without anchors. */
  level_agreement?: number | null;
}

/** The same cases evaluated with and without the package (skills, instructions and rules). */
export interface RunEffect {
  with: EffectMeasurement;
  without: EffectMeasurement;
  /** Distance with the package minus distance without it: negative when it gets closer. */
  difference: number;
  verdict: EffectVerdict;
}

/** The level of an anchor of the rubric. */
export type TeamLevel = 'low' | 'medium' | 'high';

/** How the team settled a criterion: both agreed, the arbiter sided with one, or it stayed in doubt. */
export type TeamResolution = 'AGREED' | 'ARBITER_A' | 'ARBITER_B' | 'DOUBT';

/** What one evaluator chose in a criterion, with the student's turn that backs it. */
export interface TeamReading {
  level: TeamLevel;
  score: number;
  turn?: number;
  citation?: string;
}

/** The arbiter's decision when A and B differed: a side with the rule it cites, or doubt. */
export interface TeamArbiter {
  decision: 'CHOSEN' | 'DOUBT';
  side?: 'A' | 'B';
  rule?: string;
  reason?: string;
}

/** The team's reading of one criterion of one case (`dimension` rows of the metrics). */
export interface TeamDimension {
  resolution: TeamResolution;
  /** The level of the teacher's score. */
  reference_level?: TeamLevel | null;
  /** The level the team settled on; absent in doubt. */
  level?: TeamLevel | null;
  score?: number | null;
  a?: TeamReading | null;
  b?: TeamReading | null;
  arbiter?: TeamArbiter | null;
}

/** The team of a run: who certified it and whether it was complete. */
export interface RunTeam {
  complete: boolean;
  /** The functions without a model (`EVALUATOR_B`, `EVALUATOR_ARBITER`). */
  missing: string[];
  doubtful_cases: number;
  members?: {
    a?: { model_id: string } | null;
    b?: { model_id: string } | null;
    arbiter?: { model_id: string } | null;
  } | null;
}

/** `GET /active-calibration` (404 when the course has none). */
export interface ActiveCalibration {
  course_id: string;
  calibration_run_id: string;
  activated_at: string;
  /**
   * Only present (true) when the course's skills are no longer the ones the calibration ran with:
   * the grader keeps using the calibrated ones until the course is calibrated again.
   */
  skills_outdated?: boolean;
}

/** Stable `code` values the screens decide on (OpenAPI 3.21.0), never the `detail` text. */
const CALIBRATION_ERROR_CODES = [
  'CALIBRATION_VERSIONS_NOT_PUBLISHED',
  'CALIBRATION_MODEL_NOT_SELECTED',
  'CALIBRATION_PREVIEW_INVALID',
  'CALIBRATION_RUN_NOT_PASSED',
  'CALIBRATION_RECALIBRATION_REQUIRED',
  'CALIBRATION_ACTIVATION_CONFLICT',
  'CALIBRATION_PRECONDITION_REQUIRED',
  'CALIBRATION_CHALLENGE_DRAFT_REQUIRED',
  'CALIBRATION_REBASE_REQUIRED',
  'CALIBRATION_CHALLENGE_LOCKED',
  'CALIBRATION_OVERLAY_CHANGE_UNSUPPORTED',
  'CALIBRATION_GOLDEN_SET_INCOMPLETE',
  /** 409: the chosen model has no certified context window or tokenizer (admin loads them). */
  'PROVIDER_LIMITS_UNAVAILABLE',
] as const;
export type CalibrationErrorCode = (typeof CALIBRATION_ERROR_CODES)[number];

/**
 * @param failure an HTTP failure of these endpoints
 * @returns its stable calibration code, or null when the backend sent none
 */
export function calibrationErrorCode(failure: unknown): CalibrationErrorCode | null {
  const code = failureAnswer(failure)?.body?.['code'];
  return typeof code === 'string' && (CALIBRATION_ERROR_CODES as readonly string[]).includes(code)
    ? (code as CalibrationErrorCode)
    : null;
}

/**
 * What the server answered to a failed request. The auth interceptor turns every problem+json
 * answer into an `ApiError`; anything else still arrives as the raw `HttpErrorResponse`, and a
 * resource keeps it as the `cause` of its error.
 *
 * @param failure a failed request, or a resource error
 * @returns its status and body, or null when it is not an HTTP failure
 */
export function failureAnswer(
  failure: unknown,
): { status: number; body: Record<string, unknown> | null } | null {
  if (failure instanceof HttpErrorResponse) {
    const body: unknown = failure.error;
    return {
      status: failure.status,
      body: typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : null,
    };
  }
  if (failure instanceof ApiError) {
    const body = failure.problem as unknown as Record<string, unknown>;
    return { status: typeof body['status'] === 'number' ? body['status'] : 0, body };
  }
  const cause = (failure as { cause?: unknown } | null | undefined)?.cause;
  return cause && cause !== failure ? failureAnswer(cause) : null;
}

/**
 * @param failure a resource error or an HTTP failure
 * @returns whether the server said "not found" (for the active calibration: "none yet")
 */
export function isNotFound(failure: unknown): boolean {
  return failureAnswer(failure)?.status === 404;
}

/** Poll every 3 s during the first minute of a run, then every 10 s. */
export const POLL_FAST_MS = 3_000;
export const POLL_SLOW_MS = 10_000;
const POLL_FAST_WINDOW_MS = 60_000;

/**
 * @param elapsedMs time since the screen started following a run
 * @returns the wait before the next check
 */
export const nextPollDelay = (elapsedMs: number): number =>
  elapsedMs < POLL_FAST_WINDOW_MS ? POLL_FAST_MS : POLL_SLOW_MS;

/**
 * @param run a finished run
 * @returns whether its numbers meet PAR-14 (final MAE ≤ 5 and no individual error above 10)
 */
export function meetsPar14(
  run: Pick<CalibrationRun, 'mae_final' | 'max_individual_error'>,
): boolean {
  return maeWithinPar14(run) && errorWithinPar14(run);
}

/** @param run a finished run @returns whether its final MAE is at most 5 */
export function maeWithinPar14(run: Pick<CalibrationRun, 'mae_final'>): boolean {
  return run.mae_final !== undefined && run.mae_final <= MAX_FINAL_MAE;
}

/** @param run a finished run @returns whether no case went past the individual error of 10 */
export function errorWithinPar14(run: Pick<CalibrationRun, 'max_individual_error'>): boolean {
  return run.max_individual_error !== undefined && run.max_individual_error <= MAX_INDIVIDUAL_ERROR;
}

/**
 * @param value a PAR-14 number (MAE, error, spread)
 * @param locale the active language
 * @returns it with up to two decimals, or a dash when there is none yet
 */
export function formatScore(value: number | undefined, locale: string): string {
  return value === undefined ? '—' : formatNumber(value, locale, '1.0-2');
}

/** @returns whether no more state changes are expected for the run */
export function isFinalRun(state: RunState): boolean {
  return state === 'PASSED' || state === 'FAILED' || state === 'CANCELLED' || state === 'EXPIRED';
}

/**
 * Weight check of a course rubric: five whole weights from 1 to 100 adding up to exactly 100
 * (see `rubric-weights.ts`). The missing or extra amount is reported so the teacher redistributes
 * it; never autocompleted.
 *
 * @param dimensions the rubric being edited
 * @returns the total, how far from 100 it is, and whether it can be published
 */
export function weightBalance(dimensions: readonly Pick<RubricDimension, 'weight'>[]): {
  total: number;
  missing: number;
  valid: boolean;
} {
  const balance = weightTotal(dimensions);
  return { ...balance, valid: dimensions.length === DIMENSIONS.length && balance.valid };
}

/**
 * Anchors of a dimension are complete when the three levels have a behavior and reference scores
 * that strictly increase from low to high (the backend rejects anything else on publish).
 *
 * @param anchors the dimension's anchors
 * @returns whether they are complete and increasing
 */
export function anchorsComplete(anchors: RubricAnchors | null | undefined): boolean {
  const levels = [anchors?.low, anchors?.medium, anchors?.high];
  if (
    levels.some(
      level =>
        !level?.behavior?.trim() ||
        level.reference_score === null ||
        level.reference_score === undefined,
    )
  ) {
    return false;
  }
  const scores = levels.map(level => level!.reference_score!);
  return scores[0] < scores[1] && scores[1] < scores[2];
}

/**
 * The scale of a Golden Set case's human reference scores. It is the Golden Set's own contract,
 * the same for every rubric: a rubric version does not carry a scale of its own.
 */
export const MIN_REFERENCE_SCORE = 0;
export const MAX_REFERENCE_SCORE = 100;

/**
 * @param text a reference score as the teacher typed it
 * @returns the whole number it names within the reference scale, or null for anything else (a
 *   sign, decimals, leading zeros such as `007`, or a value off the scale)
 */
export function parseReferenceScore(text: string): number | null {
  const value = text.trim();
  if (!/^(0|[1-9]\d*)$/.test(value)) {
    return null;
  }
  const parsed = Number(value);
  return parsed >= MIN_REFERENCE_SCORE && parsed <= MAX_REFERENCE_SCORE ? parsed : null;
}

/**
 * @param scores a case's human reference scores
 * @param keys the dimensions the case is scored on (see `caseDimensionKeys`)
 * @returns whether every dimension has a whole score within the reference scale
 */
export function scoresComplete(
  scores: DimensionScores | null | undefined,
  keys: readonly string[] = DIMENSIONS,
): boolean {
  return keys.every(key => {
    const value = scores?.[key];
    return (
      Number.isInteger(value) && value! >= MIN_REFERENCE_SCORE && value! <= MAX_REFERENCE_SCORE
    );
  });
}

/**
 * "Calibrar con mi key": the run is paid with a model of one of the teacher's own keys. The terms
 * version in force goes with it, accepted by the teacher when they launch.
 */
export interface PersonalKeyFunding {
  /** Model of one of the teacher's keys (`PERSONAL_KEY` of the calibration models). */
  readonly personalDeploymentId: string;
  readonly acceptTermsVersion: string;
}
