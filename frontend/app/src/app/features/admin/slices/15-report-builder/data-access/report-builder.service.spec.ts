import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import {
  authInterceptor,
  SKIP_ERROR_TOAST,
} from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

import {
  ReportConfig,
  ReportRunRequest,
  ReportTemplate,
} from '../../../data-access/reports.models';
import {
  DEFAULT_PAGE_SIZE,
  MAX_LOADED_ROWS,
  MAX_PAGE_SIZE,
  configRunRequest,
} from './report-builder.models';
import { ReportBuilderService } from './report-builder.service';

const API_RUN = '/api/backoffice/reports/run';
const API_TEMPLATES = '/api/backoffice/reports/templates';

const CONFIG: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE'],
  groupBy: ['WEEK'],
  riskLevels: [],
  from: '2026-09-01',
  to: '2026-09-30',
};

/** A run response exactly as the Backoffice report engine sends it on the snake_case wire (Backoffice #115). */
const SNAKE_RUN_RESPONSE = {
  metrics: ['APPROVAL_RATE'],
  group_by: ['WEEK'],
  rows: [{ dimensions: { COURSE: 'CURS-2W2' }, values: { WEEKLY_ACTIVITY: 12 } }],
  unavailable_metrics: ['AVG_SCORE'],
  page: 0,
  size: DEFAULT_PAGE_SIZE,
  total_elements: 1,
  freshness: {
    as_of: '2026-09-30T12:00:00Z',
    stale: false,
    threshold_minutes: 60,
    sources: [
      {
        source_team: 'THEME-02',
        status: 'OK',
        last_event_at: '2026-09-30T11:55:00Z',
        minutes_since_last_event: 5,
      },
    ],
  },
};

describe('ReportBuilderService', () => {
  let service: ReportBuilderService;
  let httpTesting: HttpTestingController;
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        ReportBuilderService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: {
            url: '/admin/reports',
            navigate: vi.fn().mockResolvedValue(true),
            navigateByUrl: vi.fn().mockResolvedValue(true),
          },
        },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: ToastService, useValue: toast },
      ],
    });

    service = TestBed.inject(ReportBuilderService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('metricsResource_called_queriesTheMetricsCatalog', () => {
    // WHEN
    TestBed.runInInjectionContext(() => service.metricsResource());
    TestBed.tick();

    // THEN
    const req = httpTesting.expectOne('/api/backoffice/reports/metrics');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush([]);
  });

  it('templatesResource_called_queriesTheCallerTemplates', () => {
    // WHEN
    TestBed.runInInjectionContext(() => service.templatesResource());
    TestBed.tick();

    // THEN
    const req = httpTesting.expectOne(API_TEMPLATES);
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush([]);
  });

  it('runResource_withoutRequest_doesNotCallTheBackend', () => {
    // WHEN
    TestBed.runInInjectionContext(() =>
      service.runResource(signal<ReportRunRequest | undefined>(undefined)),
    );
    TestBed.tick();

    // THEN: an undefined request keeps the resource idle
    httpTesting.expectNone(API_RUN);
  });

  it('runResource_withRequest_postsTheConfigInSnakeCaseAndReadsTheRunBack', async () => {
    // GIVEN
    const request = signal<ReportRunRequest | undefined>(configRunRequest(CONFIG));

    // WHEN
    const resource = TestBed.runInInjectionContext(() => service.runResource(request));
    TestBed.tick();

    // THEN: the wire carries the names ReportRunRequestDto/ReportConfigDto read (Backoffice #115)
    const req = httpTesting.expectOne(API_RUN);
    expect(req.request.method).toBe('POST');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      template_id: null,
      config: {
        course_id: 'CURS-2W2',
        metrics: ['APPROVAL_RATE'],
        group_by: ['WEEK'],
        risk_levels: [],
        from: '2026-09-01',
        to: '2026-09-30',
      },
      page: 0,
      size: MAX_PAGE_SIZE,
    });

    // AND the snake_case response is read back in camelCase, keeping the UPPER_SNAKE data keys
    req.flush(SNAKE_RUN_RESPONSE);
    await TestBed.inject(ApplicationRef).whenStable();
    const value = resource.value();
    expect(value?.unavailableMetrics).toEqual(['AVG_SCORE']);
    expect(value?.totalElements).toBe(1);
    expect(value?.freshness?.asOf).toBe('2026-09-30T12:00:00Z');
    expect(value?.rows[0].dimensions.COURSE).toBe('CURS-2W2');
    expect(value?.rows[0].values.WEEKLY_ACTIVITY).toBe(12);
  });

  it('runResource_requestChanges_sendsTheNewRequest', () => {
    // GIVEN
    const request = signal<ReportRunRequest | undefined>(configRunRequest(CONFIG));
    TestBed.runInInjectionContext(() => service.runResource(request));
    TestBed.tick();
    const initial = httpTesting.expectOne(API_RUN);
    expect(initial.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    initial.flush(SNAKE_RUN_RESPONSE);

    // WHEN
    request.set(configRunRequest({ ...CONFIG, metrics: ['FAILURE_RATE'] }));
    TestBed.tick();

    // THEN
    const req = httpTesting.expectOne(API_RUN);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect((req.request.body as { config: { metrics: string[] } }).config.metrics).toEqual([
      'FAILURE_RATE',
    ]);
    req.flush(SNAKE_RUN_RESPONSE);
  });

  describe('runPageResource', () => {
    it('postsOnePageWithTheFiltersInSnakeCase_andAsksNothingElse', () => {
      // GIVEN
      const request = signal<ReportRunRequest | undefined>({
        ...configRunRequest(CONFIG),
        page: 3,
        size: 20,
        sort: ['APPROVAL_RATE,desc'],
        includeAny: [{ dimension: 'WEEK', values: ['2026-W10'] }],
        ranges: [{ metric: 'APPROVAL_RATE', min: 0, minExclusive: true }],
      });

      // WHEN
      TestBed.runInInjectionContext(() => service.runPageResource(request));
      TestBed.tick();

      // THEN: one request, the enum names untouched and the contract keys in snake_case
      const req = httpTesting.expectOne(API_RUN);
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      const body = req.request.body as Record<string, unknown>;
      expect(body['page']).toBe(3);
      expect(body['size']).toBe(20);
      expect(body['sort']).toEqual(['APPROVAL_RATE,desc']);
      expect(body['include_any']).toEqual([{ dimension: 'WEEK', values: ['2026-W10'] }]);
      expect(body['ranges']).toEqual([{ metric: 'APPROVAL_RATE', min: 0, min_exclusive: true }]);
      req.flush(SNAKE_RUN_RESPONSE);
    });

    it('withoutRequest_doesNotCallTheBackend', () => {
      // GIVEN / WHEN
      TestBed.runInInjectionContext(() => service.runPageResource(() => undefined));
      TestBed.tick();

      // THEN
      httpTesting.expectNone(API_RUN);
    });
  });

  describe('dimensionValuesResource', () => {
    it('asksOneShortRunPerDimension_groupedByItAlone_andReadsItsValues', async () => {
      // GIVEN
      const request = signal({ config: CONFIG, dimensions: ['WEEK', 'CHALLENGE'] as const });

      // WHEN
      const resource = TestBed.runInInjectionContext(() =>
        service.dimensionValuesResource(() => ({
          config: request().config,
          dimensions: [...request().dimensions],
        })),
      );
      TestBed.tick();

      // THEN
      const runs = httpTesting.match(API_RUN);
      expect(runs).toHaveLength(2);
      const bodies = runs.map(run => run.request.body as Record<string, unknown>);
      expect(bodies.map(body => (body['config'] as { group_by: string[] }).group_by)).toEqual([
        ['WEEK'],
        ['CHALLENGE'],
      ]);
      expect(bodies.every(body => body['size'] === 1000)).toBe(true);
      expect((bodies[0]['config'] as { metrics: string[] }).metrics).toEqual(['ACTIVE_STUDENTS']);
      runs[0].flush({
        ...SNAKE_RUN_RESPONSE,
        rows: [
          { dimensions: { WEEK: '2026-W01' }, values: {} },
          { dimensions: {}, values: {} },
        ],
      });
      runs[1].flush({
        ...SNAKE_RUN_RESPONSE,
        rows: [{ dimensions: { CHALLENGE: 'ch-1' }, values: {} }],
      });
      await TestBed.inject(ApplicationRef).whenStable();
      expect(resource.value()).toEqual({ WEEK: ['2026-W01'], CHALLENGE: ['ch-1'] });
    });

    it('withoutDimensions_asksNothing', async () => {
      // GIVEN / WHEN
      const resource = TestBed.runInInjectionContext(() =>
        service.dimensionValuesResource(() => ({ config: CONFIG, dimensions: [] })),
      );
      TestBed.tick();
      await TestBed.inject(ApplicationRef).whenStable();

      // THEN
      httpTesting.expectNone(API_RUN);
      expect(resource.value()).toEqual({});
    });
  });

  describe('runResource with a report bigger than a page', () => {
    /** A page of the run as the backend sends it: 100 rows named after their position. */
    const answer = (page: number, total: number): typeof SNAKE_RUN_RESPONSE => {
      const first = page * MAX_PAGE_SIZE;
      const count = Math.max(0, Math.min(MAX_PAGE_SIZE, total - first));
      return {
        ...SNAKE_RUN_RESPONSE,
        rows: Array.from({ length: count }, (_, index) => ({
          dimensions: { COURSE: `row-${first + index}` },
          values: { WEEKLY_ACTIVITY: first + index },
        })),
        page,
        size: MAX_PAGE_SIZE,
        total_elements: total,
      };
    };

    /** Answers every pending page, last first, and returns the pages in the order they were asked. */
    const answerAll = async (total: number): Promise<number[]> => {
      const asked: number[] = [];
      for (let pending = httpTesting.match(API_RUN); pending.length > 0;) {
        for (const req of pending.reverse()) {
          const page = (req.request.body as { page: number }).page;
          asked.push(page);
          req.flush(answer(page, total));
        }
        // The next pages are asked as soon as a slot frees up, so the app is not stable yet.
        TestBed.tick();
        pending = httpTesting.match(API_RUN);
      }
      await TestBed.inject(ApplicationRef).whenStable();
      TestBed.tick();
      return asked;
    };

    it('asksTheOtherPagesAndJoinsTheRowsInOrder', async () => {
      // GIVEN a report of 250 rows
      const request = signal<ReportRunRequest | undefined>(configRunRequest(CONFIG));
      const resource = TestBed.runInInjectionContext(() => service.runResource(request));
      TestBed.tick();
      httpTesting.expectOne(API_RUN).flush(answer(0, 250));
      TestBed.tick();

      // WHEN the other two pages answer, the last one first
      const asked = await answerAll(250);

      // THEN each page is asked once, with the size of the backend, and the rows are in order
      expect(asked.sort()).toEqual([1, 2]);
      const rows = resource.value()?.rows ?? [];
      expect(rows).toHaveLength(250);
      expect(rows.map(row => row.dimensions.COURSE)).toEqual(
        Array.from({ length: 250 }, (_, index) => `row-${index}`),
      );
      expect(resource.value()?.totalElements).toBe(250);
    });

    it('asksOnePageAtATime_becauseTheBackendRecomputesTheWholeReportOnEachOne', async () => {
      // GIVEN a report of 350 rows, that is pages 1, 2 and 3 after the first
      const request = signal<ReportRunRequest | undefined>(configRunRequest(CONFIG));
      const resource = TestBed.runInInjectionContext(() => service.runResource(request));
      TestBed.tick();
      httpTesting.expectOne(API_RUN).flush(answer(0, 350));
      TestBed.tick();

      // WHEN each page answers before the next one is asked
      const inFlight: number[] = [];
      for (
        let pending = httpTesting.match(API_RUN);
        pending.length > 0;
        pending = httpTesting.match(API_RUN)
      ) {
        inFlight.push(pending.length);
        for (const req of pending) {
          req.flush(answer((req.request.body as { page: number }).page, 350));
        }
        TestBed.tick();
      }
      await TestBed.inject(ApplicationRef).whenStable();
      TestBed.tick();

      // THEN there was never more than one page in flight, and the report is whole
      expect(inFlight).toEqual([1, 1, 1]);
      expect(resource.value()?.rows).toHaveLength(350);
    });

    it('stopsAtTheCapAndKeepsTheTotalOfTheBackend', async () => {
      // GIVEN a report with far more rows than the builder loads
      const request = signal<ReportRunRequest | undefined>(configRunRequest(CONFIG));
      const resource = TestBed.runInInjectionContext(() => service.runResource(request));
      TestBed.tick();
      httpTesting.expectOne(API_RUN).flush(answer(0, 5000));
      TestBed.tick();

      // WHEN
      const asked = await answerAll(5000);

      // THEN only the pages that fit the cap are asked
      expect(asked.sort((a, b) => a - b)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9]);
      expect(resource.value()?.rows).toHaveLength(MAX_LOADED_ROWS);
      expect(resource.value()?.totalElements).toBe(5000);
    });

    it('aPageFails_failsTheWholeRun', async () => {
      // GIVEN
      const request = signal<ReportRunRequest | undefined>(configRunRequest(CONFIG));
      const resource = TestBed.runInInjectionContext(() => service.runResource(request));
      TestBed.tick();
      httpTesting.expectOne(API_RUN).flush(answer(0, 150));
      TestBed.tick();

      // WHEN the second page fails
      httpTesting
        .expectOne(API_RUN)
        .flush({ message: 'boom' }, { status: 500, statusText: 'Server Error' });
      await TestBed.inject(ApplicationRef).whenStable();
      TestBed.tick();

      // THEN no half report is shown
      expect(resource.error()).toBeTruthy();
      expect(resource.hasValue()).toBe(false);
    });
  });

  it('saveTemplate_postsTheTemplateInSnakeCase', () => {
    // GIVEN
    const template: ReportTemplate = {
      id: null,
      name: 'Reporte semanal',
      courseId: 'CURS-2W2',
      config: CONFIG,
      favorite: false,
    };
    const snakeConfig = {
      course_id: 'CURS-2W2',
      metrics: ['APPROVAL_RATE'],
      group_by: ['WEEK'],
      risk_levels: [],
      from: '2026-09-01',
      to: '2026-09-30',
    };
    let saved: ReportTemplate | undefined;

    // WHEN
    service.saveTemplate(template).subscribe(result => (saved = result));

    // THEN
    const req = httpTesting.expectOne(API_TEMPLATES);
    expect(req.request.method).toBe('POST');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      id: null,
      name: 'Reporte semanal',
      course_id: 'CURS-2W2',
      config: snakeConfig,
      favorite: false,
    });

    req.flush({
      id: 7,
      name: 'Reporte semanal',
      course_id: 'CURS-2W2',
      config: snakeConfig,
      favorite: false,
    });
    expect(saved?.id).toBe(7);
    expect(saved?.courseId).toBe('CURS-2W2');
  });

  it('saveTemplate_doesNotToastUnknownProblemDetailBeforeThePageShowsSafeCopy', () => {
    let failure: unknown;
    const template: ReportTemplate = {
      id: null,
      name: 'Reporte seguro',
      courseId: 'CURS-2W2',
      config: CONFIG,
      favorite: false,
    };

    service.saveTemplate(template).subscribe({
      error: (error: unknown) => (failure = error),
    });

    const req = httpTesting.expectOne(API_TEMPLATES);
    req.flush(
      {
        type: 'about:blank',
        status: 500,
        title: 'Internal Server Error',
        detail: 'SECRET: report database query details',
      },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(failure).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
  });
});
