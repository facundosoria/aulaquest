import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { EMPTY, Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../../core/interceptors/case-converter.interceptor';

import {
  CALIBRATION_RUNS_ENDPOINT,
  CalibrationRunsService,
  EVALUATOR_MODELS_ENDPOINT,
} from './calibration-runs.service';

interface PostCall {
  url: string;
  body: unknown;
  options?: { context?: HttpContext; headers?: Record<string, string> };
}

interface GetCall {
  url: string;
  options?: { context?: HttpContext };
}

class HttpGenericServiceStub {
  readonly capturedRequestFns: (() => string | HttpResourceRequest | undefined)[] = [];
  readonly capturedOptions: ({ parse?: (raw: unknown) => unknown } | undefined)[] = [];
  readonly postCalls: PostCall[] = [];
  readonly getCalls: GetCall[] = [];
  getAnswer: Observable<unknown> = EMPTY;

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
    options?: { parse?: (raw: unknown) => unknown },
  ): HttpResourceRef<T | undefined> {
    this.capturedRequestFns.push(urlOrRequestFn);
    this.capturedOptions.push(options);
    return {} as HttpResourceRef<T | undefined>;
  }

  post<T, B>(
    url: string,
    body: B,
    options?: { context?: HttpContext; headers?: Record<string, string> },
  ): Observable<T> {
    this.postCalls.push({ url, body, options });
    return EMPTY;
  }

  get<T>(url: string, options?: { context?: HttpContext }): Observable<T> {
    this.getCalls.push({ url, options });
    return this.getAnswer as Observable<T>;
  }
}

describe('CalibrationRunsService', () => {
  let httpService: HttpGenericServiceStub;
  let service: CalibrationRunsService;

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpService }],
    });
    service = TestBed.inject(CalibrationRunsService);
  });

  it('queries the runs through the facade endpoint, skipping the case converter', () => {
    service.runsResource();

    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;

    expect(request.url).toBe(CALIBRATION_RUNS_ENDPOINT);
    expect(CALIBRATION_RUNS_ENDPOINT).toBe('/llm/admin/institutional-calibration/runs');
    expect(request.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('requests only the selected institutional page', () => {
    service.runsResource(() => ({ page: 2, size: 10 }));

    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.params).toEqual({ limit: 10, offset: 20 });
  });

  it('keeps the global total and rejects missing or invalid totals', () => {
    service.runsResource(() => ({ page: 2, size: 10 }));
    const parse = httpService.capturedOptions[0]?.parse;
    const items = [{ id: 'r21' }];

    expect(parse?.({ items, total: 21 })).toEqual({ items, total: 21 });
    for (const invalid of [{ items }, { items, total: '21' }, { items, total: -1 }]) {
      expect(() => parse?.(invalid)).toThrow('Invalid institutional calibration page');
    }
  });

  it('createsAFreshContextForEachRunsQuery', () => {
    service.runsResource();
    service.runsResource();

    const first = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    const second = httpService.capturedRequestFns[1]() as HttpResourceRequest;

    expect(first.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(second.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(first.context).not.toBe(second.context);
  });

  it('starts a run with POST, no body, no case conversion and a fresh Idempotency-Key', () => {
    service.startRun().subscribe();
    service.startRun().subscribe();

    expect(httpService.postCalls[0].url).toBe(CALIBRATION_RUNS_ENDPOINT);
    expect(httpService.postCalls[0].body).toBeUndefined();
    expect(httpService.postCalls[0].options?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(httpService.postCalls[0].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(httpService.postCalls[1].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(httpService.postCalls[0].options?.context).not.toBe(
      httpService.postCalls[1].options?.context,
    );
    const first = httpService.postCalls[0].options?.headers?.['Idempotency-Key'];
    expect(first).toMatch(/^[0-9a-f-]{36}$/);
    expect(httpService.postCalls[1].options?.headers?.['Idempotency-Key']).not.toBe(first);
  });

  it('sends the chosen model as deployment_id with the key of the intent', () => {
    service.startRun('d 2', 'key-1').subscribe();

    expect(httpService.postCalls[0].body).toEqual({ deployment_id: 'd 2' });
    expect(httpService.postCalls[0].options?.headers?.['Idempotency-Key']).toBe('key-1');
  });

  it('reads one run once, flattened with its errors and promotion', () => {
    const answers: unknown[] = [];
    httpService.getAnswer = new Observable(subscriber => {
      subscriber.next({
        run: { id: 'r 1', state: 'PASSED' },
        dimension_errors: { CLARITY: 1 },
        evaluator_promotion: { state: 'PROMOTED' },
      });
      subscriber.complete();
    });

    service.run('r 1').subscribe(answer => answers.push(answer));

    expect(httpService.getCalls[0].url).toBe(`${CALIBRATION_RUNS_ENDPOINT}/r%201`);
    expect(httpService.getCalls[0].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(answers).toEqual([
      {
        id: 'r 1',
        state: 'PASSED',
        errors_by_dimension: { CLARITY: 1 },
        evaluator_promotion: { state: 'PROMOTED' },
      },
    ]);
  });

  it('queries one run detail by id, skipping the case converter', () => {
    service.runResource(() => 'run-9');

    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;

    expect(request.url).toBe('/llm/admin/institutional-calibration/runs/run-9');
    expect(request.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('encodes the run id in the detail URL', () => {
    service.runResource(() => 'run 9/x');

    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;

    expect(request.url).toBe('/llm/admin/institutional-calibration/runs/run%209%2Fx');
  });

  it('sends no detail request while no run is selected', () => {
    service.runResource(() => null);

    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('flattens the detail of llm-service into one run with its errors by dimension', () => {
    service.runResource(() => 'run-9');

    const detail = httpService.capturedOptions[0]?.parse?.({
      run: { id: 'run-9', state: 'PASSED', mae_final: 0.4 },
      dimension_errors: { CORRECTNESS: 0.5 },
    });

    expect(detail).toEqual({
      id: 'run-9',
      state: 'PASSED',
      mae_final: 0.4,
      errors_by_dimension: { CORRECTNESS: 0.5 },
    });
  });

  it('queries the candidates, the evaluator in use and the calibration target of T07', () => {
    service.candidatesResource();
    service.activeEvaluatorResource();
    service.calibrationTargetResource();

    const urls = httpService.capturedRequestFns.map(fn => (fn() as HttpResourceRequest).url);

    expect(EVALUATOR_MODELS_ENDPOINT).toBe('/llm/admin/evaluator-models');
    expect(urls).toEqual([
      '/llm/admin/evaluator-models',
      '/llm/admin/evaluator-models/active',
      '/llm/admin/evaluator-models/calibration-target',
    ]);
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('selects a candidate for calibration and tests its chat, keeping the wire casing', () => {
    service.selectForCalibration('d 1').subscribe();
    service.chat('d 1', 'Hola').subscribe();

    expect(httpService.postCalls.map(call => [call.url, call.body])).toEqual([
      ['/llm/admin/evaluator-models/d%201/select-for-calibration', undefined],
      ['/llm/admin/evaluator-models/d%201/chat', { message: 'Hola' }],
    ]);
    expect(httpService.postCalls[1].options?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
  });
});
