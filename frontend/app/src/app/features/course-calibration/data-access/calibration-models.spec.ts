import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  CalibrationModelsService,
  isDefaultMissing,
  modelFailureKey,
  modelOptionLabel,
  isModelChosen,
  modelOptionsOf,
  onlyCandidates,
  relaunchModelOf,
  startingModelId,
  isPlatformModel,
} from './calibration-models';

describe('calibration models', () => {
  it('reads "provider · model", falling back to the credential and then to the id', () => {
    expect(modelOptionLabel({ id: 'd1', provider_key: 'anthropic', model_id: 'claude-a' })).toBe(
      'anthropic · claude-a',
    );
    expect(modelOptionLabel({ id: 'd1', credential_name: 'main', model_id: 'claude-a' })).toBe(
      'main · claude-a',
    );
    expect(modelOptionLabel({ id: 'd1' })).toBe('d1');
  });

  it('says where a model comes from when the server does, and nothing when it does not', () => {
    const labels = {
      COURSE_ASSIGNED: 'asignado al curso',
      PLATFORM_ACTIVE: 'en uso en tu organización',
      CANDIDATE: 'candidato',
    } as const;
    const model = { id: 'd1', provider_key: 'openai', model_id: 'gpt-b' };
    expect(modelOptionLabel({ ...model, source: 'COURSE_ASSIGNED' }, labels)).toBe(
      'openai · gpt-b — asignado al curso',
    );
    expect(modelOptionLabel({ ...model, source: 'PLATFORM_ACTIVE' }, labels)).toBe(
      'openai · gpt-b — en uso en tu organización',
    );
    expect(modelOptionLabel({ ...model, source: 'CANDIDATE' }, labels)).toBe(
      'openai · gpt-b — candidato',
    );
    // An older back sends no source: the label stays as it was.
    expect(modelOptionLabel(model, labels)).toBe('openai · gpt-b');
    expect(modelOptionLabel({ ...model, source: 'CANDIDATE' })).toBe('openai · gpt-b');
  });

  it('offers only the models that hold a candidate place', () => {
    const items = [
      { id: 'course', candidate_slot: null },
      { id: 'first', candidate_slot: 1 },
      { id: 'second', candidate_slot: 2 },
    ];
    expect(onlyCandidates(items).map(item => item.id)).toEqual(['first', 'second']);
    expect(onlyCandidates([{ id: 'inUse', candidate_slot: null }])).toEqual([]);
  });

  it('keeps every model when an older back sends no candidate place at all', () => {
    const items: { id: string; candidate_slot?: number | null }[] = [{ id: 'a' }, { id: 'b' }];
    expect(onlyCandidates(items).map(item => item.id)).toEqual(['a', 'b']);
  });

  it('knows when the default model the server names is not in the list', () => {
    const options = [{ id: 'd1' }, { id: 'd2' }];
    expect(isDefaultMissing('d2', options)).toBe(false);
    expect(isDefaultMissing('d9', options)).toBe(true);
    // No default named is not a default that is missing.
    expect(isDefaultMissing(null, options)).toBe(false);
    expect(isDefaultMissing(undefined, [])).toBe(false);
    expect(isDefaultMissing('d1', [])).toBe(true);
  });

  it('tells apart two models that read the same by their credential', () => {
    expect(
      modelOptionsOf([
        { id: 'a', label: 'openai · gpt', credential: 'cuenta 1' },
        { id: 'b', label: 'openai · gpt', credential: 'cuenta 2' },
        { id: 'c', label: 'anthropic · claude', credential: 'cuenta 1' },
      ]).map(item => item.label),
    ).toEqual(['openai · gpt (cuenta 1)', 'openai · gpt (cuenta 2)', 'anthropic · claude']);
  });

  it.each([
    [409, { code: 'CALIBRATION_MODEL_NOT_SELECTED' }, 'unavailable'],
    [409, { code: 'CALIBRATED_PROVIDER_UNAVAILABLE' }, 'unavailable'],
    [422, { errors: [{ path: 'deployment_id', code: 'INVALID_VALUE' }] }, 'invalid'],
    [
      422,
      {
        code: 'VALIDATION_ERROR',
        errors: [{ field: 'deployment_id', code: 'VALIDATION_INVALID_VALUE' }],
      },
      'invalid',
    ],
  ])('explains a %s about the model (%j)', (status, error, key) => {
    expect(modelFailureKey(new HttpErrorResponse({ status, error }))).toBe(
      `calibrationFlow.model.errors.${key}`,
    );
  });

  it('starts on the first preferred model that is listed, else on the first one', () => {
    const options = [{ id: 'a' }, { id: 'b' }];
    expect(startingModelId(options, 'gone', 'b')).toBe('b');
    expect(startingModelId(options, null, undefined)).toBe('a');
    expect(startingModelId([], 'a')).toBe('');
  });

  it('leaves any other failure to the screen', () => {
    expect(modelFailureKey(new HttpErrorResponse({ status: 500 }))).toBeNull();
    expect(
      modelFailureKey(
        new HttpErrorResponse({ status: 422, error: { errors: [{ path: 'bundle' }] } }),
      ),
    ).toBeNull();
    expect(modelFailureKey(new Error('x'))).toBeNull();
  });
});

describe('isModelChosen', () => {
  const options = [{ id: 'd1' }, { id: 'd2' }];

  it('is true only for a listed model, and never when the list could not be read', () => {
    expect(isModelChosen(options, 'd2', false)).toBe(true);
    expect(isModelChosen(options, 'd9', false)).toBe(false);
    expect(isModelChosen(options, '', false)).toBe(false);
    expect(isModelChosen(options, 'd2', true)).toBe(false);
  });
});

describe('relaunchModelOf', () => {
  const options = [{ id: 'd1' }, { id: 'd2' }];

  it('keeps the model of the run while it is still offered', () => {
    expect(relaunchModelOf('d2', options, false)).toEqual({ id: 'd2' });
  });

  it('never picks another model: it says why there is none', () => {
    expect(relaunchModelOf('d1', [], false)).toEqual({ refusal: 'ModelsPending' });
    expect(relaunchModelOf('d1', options, true)).toEqual({ refusal: 'ModelsPending' });
    expect(relaunchModelOf(undefined, options, false)).toEqual({ refusal: 'ModelUnknown' });
    expect(relaunchModelOf('d9', options, false)).toEqual({ refusal: 'ModelGone' });
  });
});

describe('course calibration models (wire contract)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the candidates of the course quietly, idle without a course', () => {
    const service = TestBed.inject(CalibrationModelsService);
    const injector = TestBed.inject(Injector);
    runInInjectionContext(injector, () => service.modelsResource(() => 'c 1'));
    runInInjectionContext(injector, () => service.modelsResource(() => undefined));
    TestBed.inject(ApplicationRef).tick();
    TestBed.tick();
    const request = http.expectOne('/api/llm/courses/c%201/calibration-models');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ default_deployment_id: null, items: [] });
  });

  it('isPlatformModel_leavesOutTheModelsOfTheTeacherKeys', () => {
    expect(isPlatformModel({ source: 'PERSONAL_KEY' })).toBe(false);
    expect(isPlatformModel({ source: 'CANDIDATE' })).toBe(true);
    expect(isPlatformModel({ source: 'COURSE_ASSIGNED' })).toBe(true);
    expect(isPlatformModel({})).toBe(true);
  });
});
