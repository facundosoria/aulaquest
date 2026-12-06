import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { BackofficeCourseParametersApi } from './backoffice-course-parameters.api';
import { COURSE_PARAMETERS_API } from './course-parameters.api';
import { CourseParameterView, ParameterValidation } from './course-parameters.models';
import { CourseParametersService } from './course-parameters.service';

const WIRE_PAR_12 = {
  key: 'PAR-12',
  name: 'Vidas iniciales y máximo',
  description: 'Vidas del tanque',
  value: { initial_lives: 3, max_lives: 3 },
  version: 4,
  status: 'CONFIRMED',
  lifecycle_status: 'ACTIVE',
  value_type: 'OBJECT',
  consumers: ['T08', 'T10'],
  parameter_type: 'COURSE',
  constraints: { initial_lives: { min: 1, max: 10 } },
  updated_at: '2026-10-16T10:00:00',
};

describe('CourseParametersService', () => {
  let service: CourseParametersService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CourseParametersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the course defaults and keeps the snake_case keys of the free JSON value', () => {
    let result: CourseParameterView[] = [];
    service.courseDefaults().subscribe(views => (result = views));

    http.expectOne('/api/backoffice/parameters/course-defaults').flush([WIRE_PAR_12]);

    expect(result).toEqual([
      {
        key: 'PAR-12',
        name: 'Vidas iniciales y máximo',
        description: 'Vidas del tanque',
        valueType: 'OBJECT',
        lifecycleStatus: 'ACTIVE',
        consumers: ['T08', 'T10'],
        constraints: { initial_lives: { min: 1, max: 10 } },
        globalValue: { initial_lives: 3, max_lives: 3 },
        globalVersion: 4,
        mode: 'DEFAULT',
        value: { initial_lives: 3, max_lives: 3 },
      },
    ]);
  });

  it('takes the lifecycle from lifecycle_status, not from the registry status of the row', () => {
    // GIVEN the real shape: status is CONFIRMED/CANDIDATE (registry), lifecycle_status is the lifecycle
    let result: CourseParameterView[] = [];
    service.courseDefaults().subscribe(views => (result = views));

    // WHEN a confirmed row is deprecated and another one has no lifecycle at all
    http.expectOne('/api/backoffice/parameters/course-defaults').flush([
      { ...WIRE_PAR_12, key: 'PAR-A', status: 'CONFIRMED', lifecycle_status: 'DEPRECATED' },
      { ...WIRE_PAR_12, key: 'PAR-B', status: 'CANDIDATE', lifecycle_status: undefined },
    ]);

    // THEN the view carries the lifecycle, defaulting to ACTIVE
    expect(result.map(view => view.lifecycleStatus)).toEqual(['DEPRECATED', 'ACTIVE']);
  });

  it('supports passing status filter to course-defaults request', () => {
    let result: CourseParameterView[] = [];
    service.courseDefaults('DEPRECATED').subscribe(views => (result = views));

    const req = http.expectOne('/api/backoffice/parameters/course-defaults?status=DEPRECATED');
    expect(req.request.params.get('status')).toBe('DEPRECATED');
    req.flush([WIRE_PAR_12]);

    expect(result.length).toBe(1);
  });

  it('reads a body that is not an array as no parameters', () => {
    let result: CourseParameterView[] | undefined;
    service.courseDefaults().subscribe(views => (result = views));

    http.expectOne('/api/backoffice/parameters/course-defaults').flush(null);

    expect(result).toEqual([]);
  });

  it('fills the optional fields a default may not send', () => {
    let result: CourseParameterView[] | undefined;
    service.courseDefaults().subscribe(views => (result = views));

    http
      .expectOne('/api/backoffice/parameters/course-defaults')
      .flush([{ key: 'PAR-13', value: 3, version: 1 }]);

    expect(result?.[0]).toMatchObject({
      key: 'PAR-13',
      name: 'PAR-13',
      description: '',
      valueType: '',
      consumers: [],
      constraints: {},
      mode: 'DEFAULT',
    });
  });

  it('names a default with a blank name by its key, so no title or message is left empty', () => {
    let result: CourseParameterView[] | undefined;
    service.courseDefaults().subscribe(views => (result = views));

    http.expectOne('/api/backoffice/parameters/course-defaults').flush([
      { key: 'PAR-13', name: '   ', value: 3, version: 1 },
      { key: 't08.coin_grants.max_amount', name: ' Tope de monedas ', value: 5, version: 1 },
    ]);

    expect(result?.map(view => view.name)).toEqual(['PAR-13', 'Tope de monedas']);
  });

  it('posts the value as is to validate and maps the snake_case answer', () => {
    let result: ParameterValidation | undefined;
    service.validate('PAR-12', { initial_lives: 5, max_lives: 3 }).subscribe(r => (result = r));

    const request = http.expectOne('/api/backoffice/parameters/PAR-12/validate');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ value: { initial_lives: 5, max_lives: 3 } });
    request.flush({
      valid: false,
      errors: [{ field: 'value', message: 'initial_lives must not exceed max_lives' }],
      global_version: 4,
    });

    expect(result).toEqual({
      valid: false,
      errors: [{ field: 'value', message: 'initial_lives must not exceed max_lives' }],
      globalVersion: 4,
    });
  });

  it('reads a valid answer without errors', () => {
    let result: ParameterValidation | undefined;
    service.validate('PAR-13', 5).subscribe(r => (result = r));

    http.expectOne('/api/backoffice/parameters/PAR-13/validate').flush({ valid: true });

    expect(result).toEqual({ valid: true, errors: [], globalVersion: 0 });
  });
});

describe('BackofficeCourseParametersApi', () => {
  let api: BackofficeCourseParametersApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(BackofficeCourseParametersApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('is the default implementation of the port', () => {
    expect(TestBed.inject(COURSE_PARAMETERS_API)).toBe(api);
  });

  it('shows the defaults of the system for any course and is not writable', () => {
    let result: CourseParameterView[] = [];
    api.getCourseParameters('course-1').subscribe(views => (result = views));

    http.expectOne('/api/backoffice/parameters/course-defaults?status=ALL').flush([WIRE_PAR_12]);

    expect(api.writable).toBe(false);
    expect(result.map(view => [view.key, view.mode])).toEqual([['PAR-12', 'DEFAULT']]);
  });

  it('refuses to save and to restore, because Backoffice stores no overrides', () => {
    const errors: string[] = [];
    api.updateCourseParameter('course-1', 'PAR-13', 5).subscribe({
      error: (error: Error) => errors.push(error.name),
    });
    api.restoreDefault('course-1', 'PAR-13').subscribe({
      error: (error: Error) => errors.push(error.name),
    });

    expect(errors).toEqual(['CourseParametersReadOnlyError', 'CourseParametersReadOnlyError']);
  });
});
