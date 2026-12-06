/**
 * Institutional calibration run as T07 reports it. T07 owns the calibration and
 * its schema is a free object that is not closed yet, so the known fields are
 * all optional and any unknown field is preserved instead of rejected.
 */
export interface CalibrationRun {
  /** Run id, when T07 sends it. */
  id?: string;

  /** Camel-case alias of the run id. */
  runId?: string;

  /** Snake-case alias of the run id. */
  run_id?: string;

  /** Run state/verdict (e.g. `PASSED` / `FAILED`), when T07 sends it. */
  state?: string;

  /** Alias some answers use for the verdict. */
  verdict?: string;

  /** Alias some answers use for the state. */
  status?: string;

  /** Per-dimension errors under an untyped key, when present. */
  errors?: unknown;

  /** Creation instant, when T07 sends it. */
  timestamp?: string;

  /** Mean absolute error, when T07 sends it. */
  mae?: number;

  /** Camel-case alias of the MAE. */
  maeFinal?: number;

  /** Snake-case alias of the MAE. */
  mae_final?: number;

  /** Per-dimension errors, when T07 sends them. */
  errorsByDimension?: Record<string, number>;

  /** Snake-case alias of the per-dimension errors. */
  errors_by_dimension?: Record<string, number>;

  /** Creation instant, when T07 sends it. */
  createdAt?: string;

  /** Snake-case alias of the creation instant. */
  created_at?: string;

  /** Any other field T07 sends; the view tolerates it. */
  [key: string]: unknown;
}

/** One per-dimension error of a calibration run. */
export interface DimensionError {
  /** Rubric dimension name. */
  dimension: string;

  /** Error value reported by T07 for the dimension. */
  value: unknown;
}

/** Candidate wrapper keys under which a list answer may hide its array. */
const LIST_WRAPPER_KEYS = ['items', 'content', 'data', 'runs', 'results'] as const;

/**
 * Normalizes the list answer of T07 into an array of runs. Accepts either a bare
 * array or an object that wraps it (the schema is not closed yet), and returns
 * an empty array for anything unrecognized.
 *
 * @param value the raw list answer.
 * @returns the runs, empty when the answer carries none.
 */
export function toCalibrationRuns(value: unknown): CalibrationRun[] {
  if (Array.isArray(value)) {
    return value as CalibrationRun[];
  }
  if (value !== null && typeof value === 'object') {
    const record = value as Record<string, unknown>;
    for (const key of LIST_WRAPPER_KEYS) {
      if (Array.isArray(record[key])) {
        return record[key] as CalibrationRun[];
      }
    }
  }
  return [];
}

/**
 * Flattens the run detail of llm-service, `{ run, dimension_errors }`, into one run that
 * carries its errors under `errors_by_dimension`, so the page reads it like a list row.
 * An answer with another shape is returned as it came.
 *
 * @param value the raw detail answer.
 * @returns the run with its per-dimension errors.
 */
export function toRunDetail(value: unknown): unknown {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) {
    return value;
  }
  const detail = value as Record<string, unknown>;
  const run = detail['run'];
  if (run === null || typeof run !== 'object' || Array.isArray(run)) {
    return value;
  }
  return {
    ...(run as Record<string, unknown>),
    errors_by_dimension: detail['dimension_errors'],
    evaluator_promotion: detail['evaluator_promotion'],
  };
}

/**
 * Reads the id of a run, tolerating the aliases T07 may use.
 *
 * @param run the run.
 * @returns the id, or undefined when it is absent.
 */
export function readRunId(run: CalibrationRun): string | undefined {
  return firstString(run.id, run.runId, run.run_id);
}

/**
 * Reads the verdict/state of a run, tolerating the aliases T07 may use.
 *
 * @param run the run.
 * @returns the verdict, or undefined when it is absent.
 */
export function readRunVerdict(run: CalibrationRun): string | undefined {
  return firstString(run.state, run.verdict, run.status);
}

/**
 * Reads the MAE of a run, tolerating the aliases T07 may use.
 *
 * @param run the run.
 * @returns the MAE, or undefined when it is absent.
 */
export function readRunMae(run: CalibrationRun): number | undefined {
  return firstNumber(run.mae, run.maeFinal, run.mae_final);
}

/**
 * Reads the creation instant of a run, tolerating the aliases T07 may use.
 *
 * @param run the run.
 * @returns the ISO-8601 instant, or undefined when it is absent.
 */
export function readRunDate(run: CalibrationRun): string | undefined {
  return firstString(run.createdAt, run.created_at, run.timestamp);
}

/**
 * Reads a text field of a run under any of its wire-case aliases.
 *
 * @param run the run.
 * @param keys the candidate keys, in priority order.
 * @returns the first non-empty string, or undefined.
 */
export function readRunText(run: CalibrationRun, ...keys: string[]): string | undefined {
  return firstString(...keys.map(key => run[key]));
}

/**
 * Reads a numeric field of a run under any of its wire-case aliases.
 *
 * @param run the run.
 * @param keys the candidate keys, in priority order.
 * @returns the first finite number, or undefined.
 */
export function readRunNumber(run: CalibrationRun, ...keys: string[]): number | undefined {
  return firstNumber(...keys.map(key => run[key]));
}

/**
 * Reads the per-dimension errors of a run, tolerating the aliases T07 may use.
 *
 * @param run the run.
 * @returns the errors, empty when the run carries none.
 */
export function readDimensionErrors(run: CalibrationRun): DimensionError[] {
  const map = run.errorsByDimension ?? run.errors_by_dimension ?? run.errors;
  if (map !== null && typeof map === 'object' && !Array.isArray(map)) {
    return Object.entries(map as Record<string, unknown>).map(([dimension, value]) => ({
      dimension,
      value,
    }));
  }
  return [];
}

/**
 * Reads the scalar fields of a run that are not the ones already rendered, so the
 * detail can show an unknown field instead of hiding it.
 *
 * @param run the run.
 * @param exclude keys already shown elsewhere in the detail.
 * @returns the scalar entries, in insertion order.
 */
export function readScalarFields(
  run: CalibrationRun,
  exclude: readonly string[],
): { key: string; value: string }[] {
  return Object.entries(run)
    .filter(([key, value]) => !exclude.includes(key) && isScalar(value))
    .map(([key, value]) => ({ key, value: String(value) }));
}

/**
 * Returns the first argument that is a non-empty string.
 *
 * @param values the candidate values.
 * @returns the first string, or undefined.
 */
function firstString(...values: unknown[]): string | undefined {
  for (const value of values) {
    if (typeof value === 'string' && value.trim() !== '') {
      return value;
    }
  }
  return undefined;
}

/**
 * Returns the first argument that is a finite number.
 *
 * @param values the candidate values.
 * @returns the first number, or undefined.
 */
function firstNumber(...values: unknown[]): number | undefined {
  for (const value of values) {
    if (typeof value === 'number' && Number.isFinite(value)) {
      return value;
    }
  }
  return undefined;
}

/**
 * Whether a value is a scalar that can be shown as text.
 *
 * @param value the value.
 * @returns true for strings, numbers and booleans.
 */
function isScalar(value: unknown): boolean {
  return typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean';
}

/** What happened to the evaluator when a run passed (OpenAPI 4.19.0). */
export interface EvaluatorPromotion {
  /** `PROMOTED`, `FAILED` or `NONE` (it passed before this was recorded). */
  state: string;
  /** Why it failed, as a catalog code; null otherwise. */
  reason_code?: string | null;
  /** When the trace was left; null when there is none. */
  at?: string | null;
}

/**
 * Reads the evaluator promotion of a run detail, tolerating its absence (a run that did not pass,
 * or an older llm-service).
 *
 * @param run the run detail.
 * @returns the promotion, or null when the run carries none.
 */
export function readEvaluatorPromotion(run: CalibrationRun): EvaluatorPromotion | null {
  const value = run['evaluator_promotion'];
  if (value === null || typeof value !== 'object' || Array.isArray(value)) {
    return null;
  }
  const record = value as Record<string, unknown>;
  return typeof record['state'] === 'string'
    ? {
        state: record['state'],
        reason_code: typeof record['reason_code'] === 'string' ? record['reason_code'] : null,
        at: typeof record['at'] === 'string' ? record['at'] : null,
      }
    : null;
}

/** An evaluator model candidate as `/admin/evaluator-models` lists it (wire casing). */
export interface EvaluatorCandidate {
  id: string;
  credential_name?: string | null;
  display_name?: string | null;
  provider_key?: string | null;
  model_id?: string | null;
  state?: string | null;
  candidate_slot?: number | null;
  chat_verified_at?: string | null;
  [key: string]: unknown;
}

/**
 * Normalizes a deployment answer into a candidate, or null when it is not an object with an id.
 *
 * @param value the raw deployment answer.
 * @returns the candidate, or null.
 */
export function toEvaluatorCandidate(value: unknown): EvaluatorCandidate | null {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) {
    return null;
  }
  const record = value as Record<string, unknown>;
  return typeof record['id'] === 'string' ? (record as EvaluatorCandidate) : null;
}

/**
 * Normalizes the candidates list answer.
 *
 * @param value the raw list answer.
 * @returns the candidates, empty when the answer carries none.
 */
export function toEvaluatorCandidates(value: unknown): EvaluatorCandidate[] {
  return toCalibrationRuns(value)
    .map(item => toEvaluatorCandidate(item))
    .filter((item): item is EvaluatorCandidate => item !== null);
}
