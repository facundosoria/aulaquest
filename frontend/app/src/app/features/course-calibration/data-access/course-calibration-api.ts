import { HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { HttpGenericService, SafeResource, safeResource } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../core/interceptors/case-converter.interceptor';
import {
  ActiveCalibration,
  CalibrationRun,
  failureAnswer,
  GoldenSetCaseInput,
  GoldenSetCaseSummary,
  GoldenSetDetail,
  GoldenSetVersion,
  HistoryPage,
  ImportBatch,
  Page,
  RubricDimension,
  RubricVersion,
  RunMetrics,
  PersonalKeyFunding,
} from './calibration.models';
import { ImportFormat, ImportRow } from './golden-set-import';

/** A resource whose `value()` never throws: see `SafeResource` in `core/http`. */
export type CalibrationResource<T> = SafeResource<T>;

/** Kept for the calibration callers; new code uses `safeResource` from `core/http`. */
export const safe = safeResource;

/** All these endpoints keep their wire casing (see `calibration.models.ts`). */
const WIRE = { context: skipCaseConversion() };

/** How a request goes out: `WIRE`, or `QUIET_WIRE` when its screen explains its own failure. */
export type WireOptions = typeof WIRE;

/**
 * The wire casing, without the global error toast: for requests whose screen explains its own
 * failures (otherwise the same failure shows twice).
 */
export const QUIET_WIRE = { context: skipCaseConversion().set(SKIP_ERROR_TOAST, true) };

/**
 * @param courseId the course cohort
 * @returns base path of its calibration resources
 */
export const coursePath = (courseId: string): string =>
  `/llm/courses/${encodeURIComponent(courseId)}`;

/**
 * The Idempotency-Key the start endpoints require: fresh unless a retry passes its own.
 *
 * @param options the wire options to send it with (`QUIET_WIRE` for screens that explain their
 *   own failures)
 */
export const idempotent = (
  key: string = crypto.randomUUID(),
  options: typeof WIRE = WIRE,
): { headers: HttpHeaders; context: typeof WIRE.context } => ({
  ...options,
  headers: new HttpHeaders({ 'Idempotency-Key': key }),
});

/**
 * One Idempotency-Key per intent: after a lost answer (no response, 5xx, 408 or 429) the retry
 * sends the same key, so the backend replays the first result instead of starting again. A
 * success or any other answer ends the intent; a different body starts a new one.
 */
export class IdempotencyKeys {
  private current: { intent: string; key: string } | null = null;

  /** @param intent what a request does @returns whether a retry of it may still be pending */
  isPending(intent: string): boolean {
    return this.current?.intent === intent;
  }

  /** @param intent what the request does (e.g. its ids) @returns the key to send */
  for(intent: string): string {
    if (this.current?.intent !== intent) {
      this.current = { intent, key: crypto.randomUUID() };
    }
    return this.current.key;
  }

  /** @param failure the request's failure, or nothing when it succeeded */
  settle(failure?: unknown): void {
    if (!failure || !mayRetry(failure)) {
      this.current = null;
    }
  }

  /**
   * Sends a request with the key of its intent and settles the intent with its outcome.
   *
   * @param intent what the request does (its ids, or its body)
   * @param request builds the request with the key to send
   * @returns the request, settling the key when it answers
   */
  send<T>(intent: string, request: (key: string) => Observable<T>): Observable<T> {
    return request(this.for(intent)).pipe(
      // `complete` also ends the intent: a request that completes without a value succeeded.
      tap({
        next: () => this.settle(),
        error: (failure: unknown) => this.settle(failure),
        complete: () => this.settle(),
      }),
    );
  }
}

/**
 * @returns whether the failure may pass on its own (no answer, 5xx, 408, 429): the server may have
 *   done the work without the answer reaching the page, and asking again makes sense
 */
export function mayRetry(failure: unknown): boolean {
  const status = failureAnswer(failure)?.status;
  if (status === undefined) {
    return true;
  }
  return status === 0 || status >= 500 || [408, 429].includes(status);
}

/** Course rubrics: versions, the editable draft, publish and next version. */
@Injectable({ providedIn: 'root' })
export class CourseRubricsService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param courseId course cohort, or undefined to stay idle
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  rubricsResource(
    courseId: () => string | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<Page<RubricVersion>> {
    return safe(
      this.http.resource<Page<RubricVersion>>(() => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/rubrics`, context: options.context } : undefined;
      }),
    );
  }

  /**
   * @param ids course cohort and rubric version, or undefined to stay idle
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  rubricResource(
    ids: () => { courseId: string; versionId: string } | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<RubricVersion> {
    return safe(
      this.http.resource<RubricVersion>(() => {
        const value = ids();
        return value
          ? {
              url: `${coursePath(value.courseId)}/rubrics/${encodeURIComponent(value.versionId)}`,
              context: options.context,
            }
          : undefined;
      }),
    );
  }

  /**
   * Published institutional templates a course rubric starts from.
   *
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  templatesResource(
    when: () => boolean,
    options: WireOptions = WIRE,
  ): CalibrationResource<Page<RubricVersion>> {
    return safe(
      this.http.resource<Page<RubricVersion>>(() =>
        when() ? { url: '/llm/rubric-templates', context: options.context } : undefined,
      ),
    );
  }

  /**
   * Every rubric write carries the Idempotency-Key the contract requires. The rubric tab explains
   * a failed create itself.
   */
  createFromTemplate(
    courseId: string,
    templateVersionId: string,
    name: string,
    idempotencyKey?: string,
  ): Observable<RubricVersion> {
    return this.http.post<RubricVersion>(
      `${coursePath(courseId)}/rubrics`,
      { template_version_id: templateVersionId, name },
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /**
   * Saves the draft; `revision` is the optimistic lock (409 when another device saved first). The
   * rubric editor explains a failed save or publish on the page.
   */
  save(
    courseId: string,
    versionId: string,
    revision: number,
    draft: { name: string; dimensions: RubricDimension[] },
  ): Observable<RubricVersion> {
    return this.http.patch<RubricVersion>(
      `${coursePath(courseId)}/rubrics/${encodeURIComponent(versionId)}`,
      draft,
      {
        ...QUIET_WIRE,
        headers: new HttpHeaders({
          'If-Match': String(revision),
          'Idempotency-Key': crypto.randomUUID(),
        }),
      },
    );
  }

  publish(courseId: string, versionId: string, idempotencyKey?: string): Observable<void> {
    return this.http.post<void>(
      `${coursePath(courseId)}/rubrics/${encodeURIComponent(versionId)}/publish`,
      null,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /** Both callers (the rubric tab and the rubric editor) explain a failure themselves. */
  nextVersion(
    courseId: string,
    versionId: string,
    idempotencyKey?: string,
  ): Observable<RubricVersion> {
    return this.http.post<RubricVersion>(
      `${coursePath(courseId)}/rubrics/${encodeURIComponent(versionId)}/next-version`,
      null,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }
}

/** Course Golden Sets: versions, cases, the copyable base, publish and next version. */
@Injectable({ providedIn: 'root' })
export class CourseGoldenSetsService {
  private readonly http = inject(HttpGenericService);

  /** @param options `QUIET_WIRE` when the screen shows a failed read itself */
  goldenSetsResource(
    courseId: () => string | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<Page<GoldenSetVersion>> {
    return safe(
      this.http.resource<Page<GoldenSetVersion>>(() => {
        const id = courseId();
        return id ? { url: `${coursePath(id)}/golden-sets`, context: options.context } : undefined;
      }),
    );
  }

  /** @param options `QUIET_WIRE` when the screen shows a failed read itself */
  detailResource(
    ids: () => { courseId: string; versionId: string } | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<GoldenSetDetail> {
    return safe(
      this.http.resource<GoldenSetDetail>(() => {
        const value = ids();
        return value
          ? {
              url: `${coursePath(value.courseId)}/golden-sets/${encodeURIComponent(value.versionId)}`,
              context: options.context,
            }
          : undefined;
      }),
    );
  }

  /**
   * @returns one version with its full cases, read once (the editors use `detailResource`). Its
   *   callers (the corrections flow and the context estimate) explain a failure themselves.
   */
  detail(courseId: string, versionId: string): Observable<GoldenSetDetail> {
    return this.http.get<GoldenSetDetail>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}`,
      QUIET_WIRE,
    );
  }

  /**
   * A retry after a lost answer passes the same `idempotencyKey` (see `IdempotencyKeys`). Every
   * Golden Set write below is explained by the screen that sends it, so none is toasted.
   */
  create(courseId: string, name: string, idempotencyKey?: string): Observable<GoldenSetVersion> {
    return this.http.post<GoldenSetVersion>(
      `${coursePath(courseId)}/golden-sets`,
      { name },
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  addCase(
    courseId: string,
    versionId: string,
    input: GoldenSetCaseInput,
    idempotencyKey?: string,
  ): Observable<GoldenSetCaseSummary> {
    return this.http.post<GoldenSetCaseSummary>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}/cases`,
      input,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /** Replaces the whole case: send every editable field, as the detail returned it. */
  updateCase(
    courseId: string,
    versionId: string,
    caseId: string,
    input: GoldenSetCaseInput,
  ): Observable<GoldenSetCaseSummary> {
    return this.http.patch<GoldenSetCaseSummary>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}/cases/${encodeURIComponent(caseId)}`,
      input,
      QUIET_WIRE,
    );
  }

  deleteCase(courseId: string, versionId: string, caseId: string): Observable<void> {
    return this.http.delete<void>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}/cases/${encodeURIComponent(caseId)}`,
      QUIET_WIRE,
    );
  }

  publish(courseId: string, versionId: string, idempotencyKey?: string): Observable<void> {
    return this.http.post<void>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}/publish`,
      null,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /**
   * The key is sent like on every other write, so a retry of a lost answer can be recognized.
   * TODO(llm-service): the 3.21.0 contract does not read it yet for this operation.
   */
  nextVersion(
    courseId: string,
    versionId: string,
    idempotencyKey?: string,
  ): Observable<GoldenSetVersion> {
    return this.http.post<GoldenSetVersion>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}/next-version`,
      null,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /** Only an unused draft can be removed. */
  remove(courseId: string, versionId: string): Observable<void> {
    return this.http.delete<void>(
      `${coursePath(courseId)}/golden-sets/${encodeURIComponent(versionId)}`,
      QUIET_WIRE,
    );
  }
}

/** Course calibration: the runs of the course and the active calibration. */
@Injectable({ providedIn: 'root' })
export class CourseCalibrationRunsService {
  private readonly http = inject(HttpGenericService);

  /**
   * Every run of the course, newest first, one zero-based page at a time.
   *
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  historyResource(
    query: () => { courseId: string; page: number; size: number } | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<HistoryPage> {
    return safe(
      this.http.resource<HistoryPage>(() => {
        const value = query();
        return value
          ? {
              url: `${coursePath(value.courseId)}/calibration-history`,
              params: { page: value.page, size: value.size },
              context: options.context,
            }
          : undefined;
      }),
    );
  }

  /**
   * A 404 error means the course has no active calibration yet: check it with `isNotFound`.
   *
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  activeResource(
    courseId: () => string | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<ActiveCalibration> {
    return safe(
      this.http.resource<ActiveCalibration>(() => {
        const id = courseId();
        return id
          ? { url: `${coursePath(id)}/active-calibration`, context: options.context }
          : undefined;
      }),
    );
  }

  /**
   * The per-case PAR-14 numbers of a finished run.
   *
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  metricsResource(
    ids: () => { courseId: string; runId: string } | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<RunMetrics> {
    return safe(
      this.http.resource<RunMetrics>(() => {
        const value = ids();
        return value
          ? {
              url: `${coursePath(value.courseId)}/calibrations/${encodeURIComponent(value.runId)}/metrics`,
              context: options.context,
            }
          : undefined;
      }),
    );
  }

  /** The per-case numbers of one run, read once (the 3 runs of a group, side by side). */
  metrics(courseId: string, runId: string): Observable<RunMetrics> {
    return this.http.get<RunMetrics>(
      `${coursePath(courseId)}/calibrations/${encodeURIComponent(runId)}/metrics`,
      QUIET_WIRE,
    );
  }

  /**
   * Starts a group of 3 runs. The model goes as `deployment_id`; without it the server uses its
   * default (`default_deployment_id` of the calibration models). Another model needs another
   * Idempotency-Key: the server answers 409 `LLM_IDEMPOTENCY_KEY_REUSED` otherwise.
   */
  start(
    courseId: string,
    rubricVersionId: string,
    goldenSetVersionId: string,
    idempotencyKey?: string,
    deploymentId?: string,
    personalKey?: PersonalKeyFunding,
  ): Observable<CalibrationRun> {
    return this.http.post<CalibrationRun>(
      `${coursePath(courseId)}/calibrations`,
      {
        rubric_version_id: rubricVersionId,
        golden_set_version_id: goldenSetVersionId,
        ...(personalKey
          ? {
              funding: 'TEACHER_KEY',
              personal_deployment_id: personalKey.personalDeploymentId,
              accept_terms_version: personalKey.acceptTermsVersion,
            }
          : deploymentId
            ? { deployment_id: deploymentId }
            : {}),
      },
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }
}

/**
 * The runs of the course and of its challenges, read by the calibration run page and the launch
 * screen; the failures are explained by those screens, so the read goes with `QUIET_WIRE`.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeCalibrationService {
  private readonly http = inject(HttpGenericService);

  /**
   * A run of the course or one of its challenges (they share the course list).
   *
   * @param options `QUIET_WIRE` when the screen shows a failed read itself
   */
  runResource(
    ids: () => { courseId: string; runId: string } | undefined,
    options: WireOptions = WIRE,
  ): CalibrationResource<CalibrationRun> {
    return safe(
      this.http.resource<CalibrationRun>(() => {
        const value = ids();
        return value
          ? {
              url: `${coursePath(value.courseId)}/calibrations/${encodeURIComponent(value.runId)}`,
              context: options.context,
            }
          : undefined;
      }),
    );
  }
}

/**
 * Golden Set import in batches: create, validate, fix a row, commit into the draft. The import
 * modal explains a failed import in its own callout, so create, validate and commit are not toasted.
 */
@Injectable({ providedIn: 'root' })
export class CourseGoldenSetImportsService {
  private readonly http = inject(HttpGenericService);

  private path(courseId: string, batchId?: string): string {
    const base = `${coursePath(courseId)}/golden-set-imports`;
    return batchId ? `${base}/${encodeURIComponent(batchId)}` : base;
  }

  /** A retry after a lost answer passes the same `idempotencyKey` (see `IdempotencyKeys`). */
  create(
    courseId: string,
    versionId: string,
    format: ImportFormat,
    rows: readonly ImportRow[],
    idempotencyKey?: string,
  ): Observable<ImportBatch> {
    return this.http.post<ImportBatch>(
      this.path(courseId),
      { golden_set_version_id: versionId, format, rows },
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /** The service checks every row and answers READY or FAILED, never which row failed. */
  validate(courseId: string, batchId: string): Observable<ImportBatch> {
    return this.http.post<ImportBatch>(
      `${this.path(courseId, batchId)}/validate`,
      null,
      QUIET_WIRE,
    );
  }

  /** Replaces one row (numbered from 1) of a batch that failed validation. */
  replaceRow(
    courseId: string,
    batchId: string,
    rowNumber: number,
    row: ImportRow,
  ): Observable<void> {
    return this.http.patch<void>(`${this.path(courseId, batchId)}/rows/${rowNumber}`, row, WIRE);
  }

  /** Adds the rows of a READY batch to the draft as cases. */
  commit(courseId: string, batchId: string): Observable<void> {
    return this.http.post<void>(`${this.path(courseId, batchId)}/commit`, null, QUIET_WIRE);
  }
}
