import { HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { DimensionScores, failureAnswer, RunMetric } from './calibration.models';
import { coursePath, QUIET_WIRE } from './course-calibration-api';

/** A reference score that changes more than this many points needs the teacher's confirmation. */
export const CONFIRMATION_THRESHOLD = 20;

/**
 * The derived run every correction creates (`201`, or `202` when the case is evaluated again). The
 * original run does not change.
 */
export interface ScoreCorrectionRun {
  run_id: string;
  parent_run_id: string;
  state: string;
  golden_set_version_id: string;
  /** Cases the derived run evaluates with the provider; 0 means it was worked out instantly. */
  cases_to_reevaluate: number;
  /** Some reference score is the model's own (`MODEL_ACCEPTED`): no independent human check. */
  sin_referencia_humana_independiente: boolean;
}

/** One case of a batch correction: every criterion of the rubric, as the teacher leaves it. */
export interface CaseScoreCorrection {
  caseId: string;
  referenceScores: Record<string, number>;
}

/** One reference score that would change more than the threshold (the 409 asks to confirm it). */
export interface ScoreDifference {
  caseOrder: number | null;
  dimension: string;
  original: number;
  proposed: number;
  difference: number;
}

/** What the page remembers of the run it came from, carried in the query params of its follow-up. */
export interface DerivedRunInfo {
  parent: string;
  reevaluating: number;
  withoutHumanReference: boolean;
}

/**
 * @param run the derived run a correction created
 * @param draft the draft the follow-up came from, kept so "back" still reaches its review
 * @returns the query params of the derived run's follow-up
 */
export function derivedRunQuery(run: ScoreCorrectionRun, draft?: string): Record<string, string> {
  return {
    parent: run.parent_run_id,
    reevaluating: String(run.cases_to_reevaluate),
    ...(run.sin_referencia_humana_independiente ? { noHumanRef: '1' } : {}),
    ...(draft ? { draft } : {}),
  };
}

/** @returns what the query params say about the run's origin, or null when it is not derived */
export function derivedRunInfo(params: {
  parent?: string | null;
  reevaluating?: string | null;
  noHumanRef?: string | null;
}): DerivedRunInfo | null {
  if (!params.parent) return null;
  const count = Number(params.reevaluating ?? 0);
  return {
    parent: params.parent,
    reevaluating: Number.isInteger(count) && count > 0 ? count : 0,
    withoutHumanReference: params.noHumanRef === '1',
  };
}

/**
 * @param failure the failure of a correction
 * @returns the differences a `409 confirmation_required` lists, or null for any other failure
 */
export function confirmationDifferences(failure: unknown): ScoreDifference[] | null {
  const answer = failureAnswer(failure);
  if (answer?.status !== 409 || answer.body?.['error'] !== 'confirmation_required') return null;
  const list = answer.body['differences'];
  if (!Array.isArray(list)) return [];
  return list.flatMap((entry: unknown): ScoreDifference[] => {
    const item = entry as Record<string, unknown> | null;
    const dimension = item?.['dimension'];
    const original = item?.['original'];
    const proposed = item?.['proposed'];
    if (typeof dimension !== 'string' || typeof original !== 'number') return [];
    if (typeof proposed !== 'number') return [];
    const order = item?.['caseOrder'] ?? item?.['case_order'];
    return [
      {
        caseOrder: typeof order === 'number' ? order : null,
        dimension,
        original,
        proposed,
        difference:
          typeof item?.['difference'] === 'number'
            ? item['difference']
            : Math.abs(proposed - original),
      },
    ];
  });
}

/** What went wrong in a correction, in the words of the screen (never the server's text). */
export type CorrectionProblem =
  | 'forbidden'
  | 'notFinished'
  | 'notEvaluated'
  | 'nothingToAccept'
  | 'notRetriable'
  | 'invalid'
  | 'levelsMissing'
  | 'failed';

/** @returns whether a 422 body is the "the levels of some criterion are no longer covered" rule */
function isLevelsMissing(body: Record<string, unknown> | null): boolean {
  if (body?.['code'] === 'LEVELS_MISSING') return true;
  const errors = body?.['errors'];
  return (
    Array.isArray(errors) &&
    errors.some(entry => (entry as Record<string, unknown> | null)?.['code'] === 'LEVELS_MISSING')
  );
}

/**
 * @param failure the failure of a correction
 * @returns the dimension the server says holds the invalid score, or null when it names none
 */
export function correctionInvalidField(failure: unknown): string | null {
  const body = failureAnswer(failure)?.body;
  const field = body?.['field'];
  if (typeof field === 'string' && field) return field;
  const errors = body?.['errors'];
  if (Array.isArray(errors)) {
    for (const entry of errors) {
      const named = (entry as Record<string, unknown> | null)?.['field'];
      if (typeof named === 'string' && named) return named;
    }
  }
  return null;
}

/** @returns the problem a failed correction maps to */
export function correctionProblem(failure: unknown): CorrectionProblem {
  const answer = failureAnswer(failure);
  const code = answer?.body?.['code'];
  switch (answer?.status) {
    case 403:
      return 'forbidden';
    case 400:
      return 'invalid';
    case 422:
      return isLevelsMissing(answer.body) ? 'levelsMissing' : 'invalid';
    case 409:
      switch (code) {
        case 'CALIBRATION_RUN_NOT_FINISHED':
          return 'notFinished';
        case 'CALIBRATION_CASE_NOT_EVALUATED':
          return 'notEvaluated';
        case 'CALIBRATION_NOTHING_TO_ACCEPT':
          return 'nothingToAccept';
        case 'CALIBRATION_CASE_NOT_RETRIABLE':
          return 'notRetriable';
        default:
          return 'failed';
      }
    default:
      return 'failed';
  }
}

/**
 * @param metrics the metrics of a run
 * @returns the ids of the cases the model scored very differently on each repetition
 */
export function unstableCaseIds(metrics: readonly RunMetric[] | null | undefined): Set<string> {
  return new Set((metrics ?? []).filter(row => row.unstable === true).map(row => row.case_id));
}

/** @returns the model's score of each dimension of a case, from the metrics of the run */
export function modelScoresOf(
  metrics: readonly RunMetric[] | null | undefined,
  caseId: string,
): DimensionScores {
  const scores: Record<string, number> = {};
  for (const row of metrics ?? []) {
    if (row.case_id === caseId && row.dimension) scores[row.dimension] = row.model_score;
  }
  return scores;
}

/**
 * Fixing the scores of a finished course run: every operation creates a derived run and leaves the
 * original as it was. The screen explains the failures itself, so none is toasted. A retry after a
 * lost answer passes the same `idempotencyKey` (see `IdempotencyKeys`).
 */
@Injectable({ providedIn: 'root' })
export class CalibrationCorrectionsService {
  private readonly http = inject(HttpGenericService);

  private runPath(courseId: string, runId: string): string {
    return `${coursePath(courseId)}/calibrations/${encodeURIComponent(runId)}`;
  }

  private options(key: string): { context: typeof QUIET_WIRE.context; headers: HttpHeaders } {
    return { ...QUIET_WIRE, headers: new HttpHeaders({ 'Idempotency-Key': key }) };
  }

  /**
   * Fixes the reference scores of several cases in one go: all or nothing, one derived run. The
   * whole batch needs the teacher's yes (`confirm`) when some score moves more than 20 points.
   * A retry with the same key and the same body answers the same run; the same key with another
   * body is refused (422).
   */
  correctReferenceScoresBatch(
    courseId: string,
    runId: string,
    cases: readonly CaseScoreCorrection[],
    confirm: boolean,
    key: string,
  ): Observable<ScoreCorrectionRun> {
    return this.http.post<ScoreCorrectionRun>(
      `${this.runPath(courseId, runId)}:correct-reference-scores`,
      {
        cases: cases.map(item => ({
          case_id: item.caseId,
          reference_scores: item.referenceScores,
        })),
        confirm,
      },
      this.options(key),
    );
  }

  /**
   * Sets the reference score of the dimensions of a case; instant, no model call. The screen no
   * longer uses it (it sends a batch); kept for clients that still fix one case at a time.
   */
  correctReferenceScores(
    courseId: string,
    runId: string,
    caseId: string,
    referenceScores: Record<string, number>,
    confirm: boolean,
    key: string,
  ): Observable<ScoreCorrectionRun> {
    return this.http.patch<ScoreCorrectionRun>(
      `${this.runPath(courseId, runId)}/cases/${encodeURIComponent(caseId)}/reference-scores`,
      { reference_scores: referenceScores, ...(confirm ? { confirm: true } : {}) },
      this.options(key),
    );
  }

  /** Takes the model's median as the reference of one case; instant, no model call. */
  acceptCaseModelScores(
    courseId: string,
    runId: string,
    caseId: string,
    confirm: boolean,
    key: string,
  ): Observable<ScoreCorrectionRun> {
    return this.http.post<ScoreCorrectionRun>(
      `${this.runPath(courseId, runId)}/cases/${encodeURIComponent(caseId)}:accept-model-scores`,
      confirm ? { confirm: true } : {},
      this.options(key),
    );
  }

  /** Takes the model's median as the reference of every evaluated case; instant. */
  acceptAllModelScores(
    courseId: string,
    runId: string,
    confirm: boolean,
    key: string,
  ): Observable<ScoreCorrectionRun> {
    return this.http.post<ScoreCorrectionRun>(
      `${this.runPath(courseId, runId)}:accept-model-scores`,
      confirm ? { confirm: true } : {},
      this.options(key),
    );
  }

  /** Evaluates only that case again (3 repetitions): the derived run waits in the queue (202). */
  retryCase(
    courseId: string,
    runId: string,
    caseId: string,
    key: string,
  ): Observable<ScoreCorrectionRun> {
    return this.http.post<ScoreCorrectionRun>(
      `${this.runPath(courseId, runId)}/cases/${encodeURIComponent(caseId)}:retry`,
      null,
      this.options(key),
    );
  }

  /** Judges the run again with the saved outputs; instant, no model call. */
  reVerdict(courseId: string, runId: string, key: string): Observable<ScoreCorrectionRun> {
    return this.http.post<ScoreCorrectionRun>(
      `${this.runPath(courseId, runId)}:re-verdict`,
      null,
      this.options(key),
    );
  }
}
