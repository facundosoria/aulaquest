import { formatAmount } from '../../../../../core/format';
import { I18nPort } from '../../../../../core/i18n';

/**
 * Calibration verdict of the active evaluator model (#284, HU07).
 *
 * llm-service (T07) runs the calibration against the Golden Set and decides the verdict; the
 * Backoffice only governs the tolerance (PAR-14) and shows the result. The shapes below follow
 * `CalibrationRun` of the T07 contract (Skill Hub `backoffice-admin-and-llm-service-integration-contract`
 * v2). The Backoffice facade that will expose them (07-T2) does not exist yet, so nothing calls
 * the backend: the screen gets these values from the page once that endpoint lands.
 */

/** State of a calibration run in llm-service (`CalibrationRun.state` of the T07 OpenAPI). */
export type CalibrationRunState = 'QUEUED' | 'RUNNING' | 'PASSED' | 'FAILED' | 'CANCELLED';

/** PAR-14: the largest mean error and the largest error of a single case, in 0-100 points. */
export interface CalibrationTolerance {
  average: number;
  dimension: number;
}

/** Last calibration run of the active evaluator model, as T07 reports it. */
export interface CalibrationRunSummary {
  runId: string;
  state: CalibrationRunState;
  /** Mean absolute error against the Golden Set; null or absent until the run ends (optional in T07). */
  maeFinal?: number | null;
  /** Largest error of a single Golden Set case; null or absent until the run ends (optional in T07). */
  maxIndividualError?: number | null;
  /** ISO instant the run ended; null while it runs. */
  finishedAt: string | null;
}

/** What the screen says about the active evaluator. */
export type CalibrationVerdict =
  'WITHIN_TOLERANCE' | 'OUT_OF_TOLERANCE' | 'IN_PROGRESS' | 'NOT_CALIBRATED';

/** Badge tones the verdict uses; it never relies on the color alone. */
export type CalibrationVerdictTone = 'success' | 'danger' | 'primary' | 'neutral';

/** Translation port subset required by the verdict formatters. */
export type VerdictI18n = Pick<I18nPort, 't'>;

/** One error measured by the run against its PAR-14 limit. */
export interface CalibrationMeasureView {
  label: string;
  /** e.g. "6,2 puntos" or "6.2 points" */
  value: string;
  /** e.g. "máximo 5 puntos" or "maximum 5 points" */
  limit: string;
  exceeded: boolean;
}

/** The verdict ready to print. */
export interface CalibrationVerdictView {
  verdict: CalibrationVerdict;
  label: string;
  tone: CalibrationVerdictTone;
  /** One sentence on what the verdict means for the admin. */
  summary: string;
  /** Errors of a finished run against PAR-14; empty while there is none. */
  measures: CalibrationMeasureView[];
  /** Run the view was built from, so a component can word it again in another language. */
  run: CalibrationRunSummary | null;
  /** PAR-14 the view was built from, for the same reason. */
  tolerance: CalibrationTolerance;
}

/** i18n dictionary keys for each verdict badge label. */
const CALIBRATION_VERDICT_LABEL_KEYS: Readonly<Record<CalibrationVerdict, string>> = {
  WITHIN_TOLERANCE: 'admin.calibration.verdict.labels.WITHIN_TOLERANCE',
  OUT_OF_TOLERANCE: 'admin.calibration.verdict.labels.OUT_OF_TOLERANCE',
  IN_PROGRESS: 'admin.calibration.verdict.labels.IN_PROGRESS',
  NOT_CALIBRATED: 'admin.calibration.verdict.labels.NOT_CALIBRATED',
};

const VERDICT_TONES: Readonly<Record<CalibrationVerdict, CalibrationVerdictTone>> = {
  WITHIN_TOLERANCE: 'success',
  OUT_OF_TOLERANCE: 'danger',
  IN_PROGRESS: 'primary',
  NOT_CALIBRATED: 'neutral',
};

const VERDICT_SUMMARY_KEYS: Readonly<Record<CalibrationVerdict, string>> = {
  WITHIN_TOLERANCE: 'admin.calibration.verdict.summaries.WITHIN_TOLERANCE',
  OUT_OF_TOLERANCE: 'admin.calibration.verdict.summaries.OUT_OF_TOLERANCE',
  IN_PROGRESS: 'admin.calibration.verdict.summaries.IN_PROGRESS',
  NOT_CALIBRATED: 'admin.calibration.verdict.summaries.NOT_CALIBRATED',
};

/** Formats a point score with the SYS-04 number locale and the active dictionary. */
export function pointsText(value: number, i18n: VerdictI18n, locale: string): string {
  return i18n.t('admin.calibration.verdict.measures.points', {
    value: formatAmount(value, locale, '1.0-1'),
  });
}

/**
 * Verdict of the last run. The pass or fail comes from llm-service (it owns the verdict); the
 * Backoffice does not recompute it from PAR-14.
 *
 * @param run last run of the active evaluator, or null when it never ran
 */
export function verdictOf(run: CalibrationRunSummary | null): CalibrationVerdict {
  if (!run) {
    return 'NOT_CALIBRATED';
  }
  switch (run.state) {
    case 'PASSED':
      return 'WITHIN_TOLERANCE';
    case 'FAILED':
      return 'OUT_OF_TOLERANCE';
    case 'QUEUED':
    case 'RUNNING':
      return 'IN_PROGRESS';
    // A cancelled run never reached a verdict, and a state llm-service adds later must not
    // read as a calibration in progress.
    case 'CANCELLED':
    default:
      return 'NOT_CALIBRATED';
  }
}

/**
 * Errors of a finished run next to their PAR-14 limits. `exceeded` only points the admin to the
 * limit that was crossed; a measure missing from the run is left out.
 */
export function measuresOf(
  run: CalibrationRunSummary | null,
  tolerance: CalibrationTolerance,
  i18n: VerdictI18n,
  locale: string,
): CalibrationMeasureView[] {
  if (!run || (run.state !== 'PASSED' && run.state !== 'FAILED')) {
    return [];
  }
  const measures: CalibrationMeasureView[] = [];
  // A limit that is not a number (a broken PAR-14) is left out instead of printing "NaN puntos".
  const limitOf = (max: number): string =>
    Number.isFinite(max)
      ? i18n.t('admin.calibration.verdict.measures.maxLimit', {
          value: pointsText(max, i18n, locale),
        })
      : '';
  // `!= null` also leaves out a measure absent from the JSON, which would print "NaN puntos".
  if (run.maeFinal != null) {
    measures.push({
      label: i18n.t('admin.calibration.verdict.measures.averageError'),
      value: pointsText(run.maeFinal, i18n, locale),
      limit: limitOf(tolerance.average),
      exceeded: run.maeFinal > tolerance.average,
    });
  }
  if (run.maxIndividualError != null) {
    measures.push({
      label: i18n.t('admin.calibration.verdict.measures.worstCase'),
      value: pointsText(run.maxIndividualError, i18n, locale),
      limit: limitOf(tolerance.dimension),
      exceeded: run.maxIndividualError > tolerance.dimension,
    });
  }
  return measures;
}

/**
 * Everything the indicator prints for the last run of the active evaluator.
 *
 * @param run last run, or null when the evaluator was never calibrated
 * @param tolerance PAR-14 in force
 * @param i18n active translation port
 * @param locale regional number locale (SYS-04)
 */
export function toVerdictView(
  run: CalibrationRunSummary | null,
  tolerance: CalibrationTolerance,
  i18n: VerdictI18n,
  locale: string,
): CalibrationVerdictView {
  const verdict = verdictOf(run);
  return {
    verdict,
    label: i18n.t(CALIBRATION_VERDICT_LABEL_KEYS[verdict]),
    tone: VERDICT_TONES[verdict],
    summary: i18n.t(VERDICT_SUMMARY_KEYS[verdict]),
    measures: measuresOf(run, tolerance, i18n, locale),
    run,
    tolerance,
  };
}
