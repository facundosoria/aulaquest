import '@angular/compiler';
import { HttpErrorResponse } from '@angular/common/http';
import { Injector, signal } from '@angular/core';

import { signalStore } from '@ngrx/signals';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../../../../core/http';
import { SKIP_CASE_CONVERSION } from '../../../../../../core/interceptors/case-converter.interceptor';
import { TestCard } from '../cards/test-card.model';

import { GradingValidationResult } from './grading-validation.models';
import { gradingConfigValidateEndpoint, validateGradingConfig } from './grading-validation.service';
import { AUTO_VALIDATION_DELAY_MS, withGradingValidation } from './grading-validation.store-slice';

interface PostCall {
  readonly endpoint: string;
  readonly body: unknown;
  readonly options?: RequestOptions;
  readonly response: Subject<unknown>;
}

/** Records every POST and answers it through its own subject. */
class FakeHttpGenericService {
  readonly calls: PostCall[] = [];
  next: (() => Observable<unknown>) | null = null;

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    const response = new Subject<unknown>();
    this.calls.push({ endpoint, body, options, response });
    return (this.next ? this.next() : response.asObservable()) as Observable<T>;
  }
}

function httpError(status: number, error: unknown = null): HttpErrorResponse {
  return new HttpErrorResponse({ status, error });
}

const THREE_ERRORS = {
  type: 'about:blank',
  title: 'Invalid grading configuration',
  status: 422,
  detail: 'server detail text',
  code: 'SANDBOX_INVALID_GRADING_CONFIG',
  params: { errorCount: 73 },
  errors: [
    { field: 'suites[0].id', code: 'VALIDATION_INVALID_VALUE', params: { rule: 'REQUIRED' } },
    {
      field: 'suites[1].select.classes',
      code: 'VALIDATION_INVALID_VALUE',
      params: { rule: 'OVERLAP', otherSuiteIndex: 0 },
    },
    {
      field: 'suites',
      code: 'VALIDATION_INVALID_VALUE',
      params: { rule: 'POINTS_SUM', expected: 100, actual: 90 },
    },
  ],
};

describe('validateGradingConfig', () => {
  let http: FakeHttpGenericService;

  beforeEach(() => {
    http = new FakeHttpGenericService();
  });

  function run(response: Observable<unknown>): GradingValidationResult | undefined {
    http.next = (): Observable<unknown> => response;
    let result: GradingValidationResult | undefined;
    validateGradingConfig(http as unknown as HttpGenericService, 'schemaVersion: 1\n').subscribe(
      value => (result = value),
    );
    return result;
  }

  it('posts the text as is under grading_config, skipping case conversion', () => {
    validateGradingConfig(
      http as unknown as HttpGenericService,
      'schemaVersion: 1\nprofile: java21-junit\n',
    ).subscribe();

    expect(http.calls.length).toBe(1);
    expect(http.calls[0].endpoint).toBe('/sandbox/grading/config/validate');
    expect(gradingConfigValidateEndpoint()).toBe('/sandbox/grading/config/validate');
    expect(http.calls[0].body).toEqual({
      grading_config: 'schemaVersion: 1\nprofile: java21-junit\n',
    });
    expect(http.calls[0].options?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
  });

  it('200 is valid and its warnings are ignored', () => {
    expect(run(of({ valid: true, warnings: [{ field: 'x', code: 'W' }] }))).toEqual({
      kind: 'valid',
    });
  });

  it('422 is invalid with the errors and the total errorCount', () => {
    const result = run(throwError(() => httpError(422, THREE_ERRORS)));

    expect(result?.kind).toBe('invalid');
    if (result?.kind === 'invalid') {
      expect(result.errors.length).toBe(3);
      expect(result.errorCount).toBe(73);
    }
  });

  it('422 without errorCount counts the errors received', () => {
    const result = run(throwError(() => httpError(422, { errors: THREE_ERRORS.errors })));

    expect(result).toEqual({ kind: 'invalid', errors: THREE_ERRORS.errors, errorCount: 3 });
  });

  const ERROR_CASES: readonly (readonly [number, string])[] = [
    [400, 'badRequest'],
    [401, 'forbidden'],
    [403, 'forbidden'],
    [500, 'unavailable'],
    [503, 'unavailable'],
    [0, 'unavailable'],
    [404, 'unavailable'],
  ];
  for (const [status, kind] of ERROR_CASES) {
    it(`${status} is the error ${kind}`, () => {
      expect(run(throwError(() => httpError(status)))).toEqual({ kind: 'error', error: kind });
    });
  }

  it('a non-HTTP failure is unavailable', () => {
    expect(run(throwError(() => new Error('boom')))).toEqual({
      kind: 'error',
      error: 'unavailable',
    });
  });
});

const cards = signal<TestCard[]>([]);
const hasLocalErrors = signal(false);

const ValidationHostStore = signalStore(
  withGradingValidation({ cards: cards.asReadonly(), hasLocalErrors: hasLocalErrors.asReadonly() }),
);

function card(uid: string): TestCard {
  return {
    uid,
    typeId: 'methods',
    name: uid,
    id: uid,
    idEdited: false,
    points: 50,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'a.B',
    methods: [],
    collapsed: false,
  };
}

describe('withGradingValidation (without TestBed)', () => {
  let http: FakeHttpGenericService;
  let store: InstanceType<typeof ValidationHostStore>;

  beforeEach(() => {
    vi.useFakeTimers();
    cards.set([card('uid-a'), card('uid-b')]);
    hasLocalErrors.set(false);
    http = new FakeHttpGenericService();
    const injector = Injector.create({
      providers: [ValidationHostStore, { provide: HttpGenericService, useValue: http }],
    });
    store = injector.get(ValidationHostStore);
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('starts idle with nothing validated', () => {
    expect(store.validation()).toEqual({
      status: 'idle',
      yaml: null,
      errors: [],
      errorKind: null,
      errorCount: 0,
    });
  });

  it('validates the current text now, without waiting', () => {
    store.resetValidation('yaml-1');

    store.validateGradingYaml();

    expect(http.calls.length).toBe(1);
    expect(http.calls[0].body).toEqual({ grading_config: 'yaml-1' });
    expect(store.validation.status()).toBe('validating');
  });

  it('200 leaves it valid with the validated text and no errors', () => {
    store.resetValidation('yaml-1');
    store.validateGradingYaml();

    http.calls[0].response.next({ valid: true, warnings: [] });

    expect(store.validation()).toEqual({
      status: 'valid',
      yaml: 'yaml-1',
      errors: [],
      errorKind: null,
      errorCount: 0,
    });
  });

  it('422 with three errors puts three mapped errors in the state', () => {
    store.resetValidation('yaml-1');
    store.validateGradingYaml();

    http.calls[0].response.error(httpError(422, THREE_ERRORS));

    const state = store.validation();
    expect(state.status).toBe('invalid');
    expect(state.yaml).toBe('yaml-1');
    expect(state.errorCount).toBe(73);
    expect(state.errors.length).toBe(3);
    expect(state.errors.map(error => error.target)).toEqual([
      { kind: 'card', cardUid: 'uid-a', field: 'id' },
      { kind: 'card', cardUid: 'uid-b', field: 'classes' },
      { kind: 'totals' },
    ]);
    expect(state.errors[1].rule).toBe('OVERLAP');
    expect(state.errors[1].params).toEqual({ otherSuiteIndex: 0 });
    expect(JSON.stringify(state)).not.toContain('server detail text');
  });

  const ERROR_CASES: readonly (readonly [number, string])[] = [
    [403, 'forbidden'],
    [400, 'badRequest'],
    [500, 'unavailable'],
  ];
  for (const [status, kind] of ERROR_CASES) {
    it(`${status} leaves the error state ${kind}`, () => {
      store.resetValidation('yaml-1');
      store.validateGradingYaml();

      http.calls[0].response.error(httpError(status));

      expect(store.validation.status()).toBe('error');
      expect(store.validation.errorKind()).toBe(kind);
    });
  }

  it('a change discards the call in flight and its late response is ignored', () => {
    store.resetValidation('yaml-1');
    store.validateGradingYaml();

    store.gradingYamlChanged('yaml-2');
    http.calls[0].response.error(httpError(422, THREE_ERRORS));

    expect(http.calls[0].response.observed).toBe(false);
    expect(store.validation.status()).toBe('idle');
    expect(store.validation.errors()).toEqual([]);
    expect(store.validation.yaml()).toBeNull();
  });

  it('ignores a response whose sent text is no longer the current one', () => {
    let respond: Subject<unknown> | null = null;
    // A transport that cannot be cancelled: the response still arrives after the change.
    http.next = (): Observable<unknown> => {
      const late = new Subject<unknown>();
      respond = late;
      return new Observable(subscriber => {
        late.subscribe(subscriber);
      });
    };
    store.resetValidation('yaml-1');
    store.validateGradingYaml();
    store.resetValidation('yaml-2');

    (respond as Subject<unknown> | null)?.next({ valid: true });

    expect(store.validation.status()).toBe('idle');
    expect(store.validation.yaml()).toBeNull();
  });

  it('auto-validates 1000 ms after the last change', () => {
    store.gradingYamlChanged('yaml-1');
    vi.advanceTimersByTime(AUTO_VALIDATION_DELAY_MS - 1);
    store.gradingYamlChanged('yaml-2');
    vi.advanceTimersByTime(AUTO_VALIDATION_DELAY_MS - 1);

    expect(AUTO_VALIDATION_DELAY_MS).toBe(1000);
    expect(http.calls.length).toBe(0);

    vi.advanceTimersByTime(1);

    expect(http.calls.length).toBe(1);
    expect(http.calls[0].body).toEqual({ grading_config: 'yaml-2' });
  });

  it('does not auto-validate while there are local errors', () => {
    hasLocalErrors.set(true);

    store.gradingYamlChanged('yaml-1');
    vi.advanceTimersByTime(AUTO_VALIDATION_DELAY_MS * 3);

    expect(http.calls.length).toBe(0);
    expect(store.validation.status()).toBe('idle');
  });

  it('the button validates even with local errors', () => {
    hasLocalErrors.set(true);
    store.resetValidation('yaml-1');

    store.validateGradingYaml();

    expect(http.calls.length).toBe(1);
  });

  it('the button cancels a pending auto-validation', () => {
    store.gradingYamlChanged('yaml-1');
    store.validateGradingYaml();
    vi.advanceTimersByTime(AUTO_VALIDATION_DELAY_MS * 2);

    expect(http.calls.length).toBe(1);
  });

  it('does nothing without a text to validate', () => {
    store.validateGradingYaml();

    expect(http.calls.length).toBe(0);
    expect(store.validation.status()).toBe('idle');
  });

  it('schedules the text resetValidation loaded when the page reports it as a change', () => {
    store.resetValidation('yaml-1');

    store.gradingYamlChanged('yaml-1');
    vi.advanceTimersByTime(AUTO_VALIDATION_DELAY_MS);

    expect(http.calls.length).toBe(1);
    expect(http.calls[0].body).toEqual({ grading_config: 'yaml-1' });
  });

  it('clears the server errors of one target only', () => {
    store.resetValidation('yaml-1');
    store.validateGradingYaml();
    http.calls[0].response.error(httpError(422, THREE_ERRORS));

    const countBefore = store.validation.errorCount();

    store.clearServerErrors({ kind: 'card', cardUid: 'uid-b', field: 'classes' });

    expect(store.validation.errors().map(error => error.field)).toEqual(['suites[0].id', 'suites']);
    // The errors the Sandbox did not send stay the same: only the cleared one leaves the total.
    expect(store.validation.errorCount()).toBe(countBefore - 1);
  });

  it('resetValidation clears the state and cancels the pending work', () => {
    store.resetValidation('yaml-1');
    store.validateGradingYaml();
    http.calls[0].response.error(httpError(422, THREE_ERRORS));
    store.gradingYamlChanged('yaml-2');
    store.validateGradingYaml();

    store.resetValidation();
    vi.advanceTimersByTime(AUTO_VALIDATION_DELAY_MS * 2);

    expect(http.calls[1].response.observed).toBe(false);
    expect(http.calls.length).toBe(2);
    expect(store.validation()).toEqual({
      status: 'idle',
      yaml: null,
      errors: [],
      errorKind: null,
      errorCount: 0,
    });
  });
});
