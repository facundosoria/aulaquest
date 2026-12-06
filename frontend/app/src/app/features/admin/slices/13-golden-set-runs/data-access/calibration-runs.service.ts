import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { map, Observable } from 'rxjs';

import { RunMetric } from '../../../../course-calibration/data-access/calibration.models';
import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../../core/interceptors/case-converter.interceptor';
import { GOLDEN_SET_API_BASE } from '../../../data-access/calibration-facade';
import { CalibrationRun, toRunDetail } from './calibration-run.models';

/** Endpoint of the institutional calibration runs of llm-service (T07). */
export const CALIBRATION_RUNS_ENDPOINT = `${GOLDEN_SET_API_BASE}/runs`;

/** Evaluator model candidates of llm-service (T07): the models a run can calibrate. */
export const EVALUATOR_MODELS_ENDPOINT = '/llm/admin/evaluator-models';

interface CalibrationRunPage {
  readonly items: readonly unknown[];
  readonly total: number;
}

function parseRunPage(value: unknown): CalibrationRunPage {
  if (typeof value === 'object' && value !== null && 'items' in value && 'total' in value) {
    const { items, total } = value;
    if (
      Array.isArray(items) &&
      typeof total === 'number' &&
      Number.isSafeInteger(total) &&
      total >= 0
    ) {
      return { items, total };
    }
  }
  throw new Error('Invalid institutional calibration page');
}

/**
 * Data-access service of the golden set runs slice (S13, HU06).
 *
 * llm-service (T07) owns the institutional calibration and is called through the
 * Gateway. The pages read the answers through the tolerant helpers of
 * `calibration-run.models`. Every call skips the case converter: the per-dimension
 * error keys are data, not field names, and must arrive as T07 sent them.
 */
@Injectable({ providedIn: 'root' })
export class CalibrationRunsService {
  private readonly httpService = inject(HttpGenericService);

  /** Fresh context for a request handled by this page; it preserves the wire and hides global errors. */
  private requestContext(): HttpContext {
    return new HttpContext().set(SKIP_CASE_CONVERSION, true).set(SKIP_ERROR_TOAST, true);
  }

  /**
   * Reactive query of the calibration runs. Run fields are normalized by the caller.
   *
   * @returns the runs and their global total; undefined while it is loading.
   */
  runsResource(
    query?: () => { page: number; size: number } | undefined,
  ): HttpResourceRef<CalibrationRunPage | undefined> {
    return this.httpService.resource<CalibrationRunPage>(
      () => {
        const page = query?.();
        if (query && !page) return undefined;
        return {
          url: CALIBRATION_RUNS_ENDPOINT,
          context: this.requestContext(),
          ...(page ? { params: { limit: page.size, offset: page.page * page.size } } : {}),
        };
      },
      { parse: parseRunPage },
    );
  }

  /**
   * Starts an institutional calibration with the institutional profile. The model travels in the
   * body as `deployment_id`; without it T07 uses its calibration target, which is never changed
   * here. The `Idempotency-Key` is fresh unless a retry passes its own; another model needs
   * another key (T07 answers 409 `LLM_IDEMPOTENCY_KEY_REUSED` otherwise).
   *
   * @param deploymentId the evaluator candidate to calibrate, or nothing for T07's default.
   * @param idempotencyKey the key of this intent; a new one when omitted.
   * @returns the started run, as T07 reports it; null when the answer has no body.
   */
  startRun(deploymentId?: string, idempotencyKey?: string): Observable<CalibrationRun | null> {
    return this.httpService.post<CalibrationRun | null, { deployment_id: string } | undefined>(
      CALIBRATION_RUNS_ENDPOINT,
      deploymentId ? { deployment_id: deploymentId } : undefined,
      {
        context: this.requestContext(),
        headers: { 'Idempotency-Key': idempotencyKey ?? crypto.randomUUID() },
      },
    );
  }

  /**
   * One calibration run with its per-dimension errors and the evaluator promotion, read once.
   *
   * @param runId the run.
   * @returns the run flattened by `toRunDetail`.
   */
  run(runId: string): Observable<CalibrationRun> {
    return this.httpService
      .get<unknown>(`${CALIBRATION_RUNS_ENDPOINT}/${encodeURIComponent(runId)}`, {
        context: this.requestContext(),
      })
      .pipe(map(detail => toRunDetail(detail) as CalibrationRun));
  }

  /**
   * The case by case numbers of one finished run (`GET .../runs/{runId}/metrics`, same schema as a
   * course's): the reference score, the evaluator's and the gap of each case in each criterion.
   * Quiet: the screen says a failure itself. A back without the endpoint answers 404.
   *
   * @param runId the run.
   * @returns one row per case and criterion.
   */
  metrics(runId: string): Observable<RunMetric[]> {
    return this.httpService
      .get<{ metrics?: RunMetric[] } | RunMetric[]>(
        `${CALIBRATION_RUNS_ENDPOINT}/${encodeURIComponent(runId)}/metrics`,
        { context: this.requestContext() },
      )
      .pipe(map(answer => (Array.isArray(answer) ? answer : (answer?.metrics ?? []))));
  }

  /**
   * Reactive query of one calibration run with its per-dimension errors, keyed
   * by the selected run. A newer id cancels the request in flight, so a late
   * response never replaces it.
   *
   * @param runId the selected run; null or empty sends no request.
   * @returns the run with its errors, flattened by `toRunDetail`; undefined while it loads.
   */
  runResource(runId: () => string | null): HttpResourceRef<unknown> {
    return this.httpService.resource<unknown>(
      () => {
        const id = runId();
        if (!id) {
          return undefined;
        }
        return {
          url: `${CALIBRATION_RUNS_ENDPOINT}/${encodeURIComponent(id)}`,
          context: this.requestContext(),
        };
      },
      { parse: toRunDetail },
    );
  }

  /**
   * Reactive query of the evaluator candidates (the models with a card): one of them is the
   * calibration target a run judges. Raw, in the wire casing.
   *
   * @returns the raw list answer; undefined while it loads.
   */
  candidatesResource(): HttpResourceRef<unknown> {
    return this.httpService.resource<unknown>(() => ({
      url: EVALUATOR_MODELS_ENDPOINT,
      context: this.requestContext(),
    }));
  }

  /**
   * Reactive query of the evaluator in use: the model that grades every course without its own.
   *
   * @returns the raw deployment, null when there is none; undefined while it loads.
   */
  activeEvaluatorResource(): HttpResourceRef<unknown> {
    return this.httpService.resource<unknown>(() => ({
      url: `${EVALUATOR_MODELS_ENDPOINT}/active`,
      context: this.requestContext(),
    }));
  }

  /**
   * Reactive query of the candidate the next run calibrates.
   *
   * @returns the raw deployment, null when none is selected; undefined while it loads.
   */
  calibrationTargetResource(): HttpResourceRef<unknown> {
    return this.httpService.resource<unknown>(() => ({
      url: `${EVALUATOR_MODELS_ENDPOINT}/calibration-target`,
      context: this.requestContext(),
    }));
  }

  /**
   * Makes a candidate the one the next run calibrates. llm-service only takes a candidate with
   * a card and not archived (409 otherwise), which is what a passed run can activate.
   *
   * @param deploymentId the candidate.
   * @returns the candidate, as T07 reports it.
   */
  selectForCalibration(deploymentId: string): Observable<unknown> {
    return this.httpService.post<unknown, void>(
      `${EVALUATOR_MODELS_ENDPOINT}/${encodeURIComponent(deploymentId)}/select-for-calibration`,
      undefined,
      { context: this.requestContext() },
    );
  }

  /**
   * Sends a test prompt to a candidate. A reply counts as its chat verification, the one
   * llm-service asks for before activating a model by hand.
   *
   * @param deploymentId the candidate.
   * @param message what to ask it.
   * @returns the reply (`text`, `input_tokens`, `output_tokens`).
   */
  chat(deploymentId: string, message: string): Observable<unknown> {
    return this.httpService.post<unknown>(
      `${EVALUATOR_MODELS_ENDPOINT}/${encodeURIComponent(deploymentId)}/chat`,
      { message },
      { context: this.requestContext() },
    );
  }
}
