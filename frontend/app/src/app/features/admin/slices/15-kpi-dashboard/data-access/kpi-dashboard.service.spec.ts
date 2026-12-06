// @vitest-environment jsdom
import '@angular/compiler';
import { HttpContext, HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

import { CsatKpi } from './csat-kpi.models';
import {
  KpiDashboardService,
  KPI_ENDPOINT,
  courseKpiPageBody,
  toCourseKpiPage,
  KPI_EXPORT_EXTENSIONS,
  PLATFORM_KPIS_EXPORT_ENDPOINT,
  courseKpisExportEndpoint,
  kpiExportFileName,
} from './kpi-dashboard.service';
import { REPORT_EXPORT_FORMATS } from '../../07-admin-dashboard-shell/services/report-export.models';

const CONSOLIDATED: CsatKpi = {
  courseId: 'ALL',
  distribution: { '1': 12, '2': 18, '3': 40, '4': 80, '5': 150 },
  responses: 300,
  abstentions: 15,
  satisfiedPct: 76.7,
  detractorPct: 10,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

const COURSE_KPI: CsatKpi = {
  courseId: 'C-101',
  distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
  responses: 15,
  abstentions: 1,
  satisfiedPct: 60,
  detractorPct: 20,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

class HttpGenericServiceStub {
  readonly value = signal<CsatKpi[] | undefined>(undefined);
  readonly hasValue = signal<boolean>(true);
  readonly isLoading = signal(false);
  readonly error = signal<unknown>(undefined);
  capturedRequestFn?: () => string | { url: string; context: HttpContext } | undefined;
  getBlobMock = vi.fn();
  reloadMock = vi.fn(() => true);

  resource<T>(
    urlOrRequestFn: () => string | { url: string; context: HttpContext } | undefined,
  ): HttpResourceRef<T | undefined> {
    this.capturedRequestFn = urlOrRequestFn;
    return {
      value: (() => {
        if (!this.hasValue()) {
          throw new Error('ResourceValueError: Resource is currently in an error state');
        }
        return this.value();
      }) as unknown as ReturnType<typeof signal<T | undefined>>,
      hasValue: this.hasValue,
      isLoading: this.isLoading,
      error: this.error,
      reload: this.reloadMock,
    } as unknown as HttpResourceRef<T | undefined>;
  }

  getBlob(endpoint: string, options?: unknown): Observable<Blob> {
    return this.getBlobMock(endpoint, options) as Observable<Blob>;
  }
}

describe('KpiDashboardService', () => {
  let httpService: HttpGenericServiceStub;
  let service: KpiDashboardService;
  let authenticated: ReturnType<typeof signal<boolean>>;
  let scopeRevision: ReturnType<typeof signal<number>>;

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    authenticated = signal(true);
    scopeRevision = signal(0);
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpService },
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: authenticated.asReadonly(),
            scopeRevision: scopeRevision.asReadonly(),
          },
        },
      ],
    });
    service = TestBed.inject(KpiDashboardService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('queries the platform KPIs through HttpGenericService, without the global toast', () => {
    // Both screens that read the KPIs tell a failure themselves (ERR-097).
    const request = httpService.capturedRequestFn?.() as unknown as {
      url: string;
      context: HttpContext;
    };
    expect(request.url).toBe(KPI_ENDPOINT);
    expect(request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(KPI_ENDPOINT).toBe('/backoffice/reports/platform');
  });

  it('asks nothing while nobody is signed in', () => {
    authenticated.set(false);

    expect(httpService.capturedRequestFn?.()).toBeUndefined();
  });

  it('asks again when the session scope changes, so the next account never sees old KPIs', () => {
    const request = computed(() => httpService.capturedRequestFn?.());
    const first = request();

    scopeRevision.update(revision => revision + 1);

    expect(request()).not.toBe(first);
  });

  it('exposes no KPI while the platform view is empty', () => {
    expect(service.kpi()).toBeNull();
  });

  it('exposes the consolidated platform KPI with a null course id', () => {
    httpService.value.set([CONSOLIDATED, COURSE_KPI]);

    expect(service.kpi()?.courseId).toBeNull();
    expect(service.kpi()?.responses).toBe(CONSOLIDATED.responses);
  });

  it('exposes no course KPI while the platform view is empty', () => {
    expect(service.courseKpis()).toEqual([]);
  });

  it('exposes one KPI per course, without the consolidated platform entry', () => {
    httpService.value.set([CONSOLIDATED, COURSE_KPI, { ...COURSE_KPI, courseId: 'C-102' }]);

    expect(service.courseKpis().map(entry => entry.courseId)).toEqual(['C-101', 'C-102']);
  });

  it('does not take the entry of the whole platform for a course', () => {
    httpService.value.set([{ ...CONSOLIDATED, courseId: null }, CONSOLIDATED, COURSE_KPI]);

    expect(service.courseKpis().map(entry => entry.courseId)).toEqual(['C-101']);
  });

  it('falls back to the first entry when no entry carries the platform marker', () => {
    httpService.value.set([COURSE_KPI]);

    expect(service.kpi()?.courseId).toBeNull();
    expect(service.kpi()?.responses).toBe(COURSE_KPI.responses);
  });

  it('does not throw ResourceValueError when platformKpis is in error and has no value (#984)', () => {
    httpService.hasValue.set(false);
    httpService.error.set(new HttpErrorResponse({ status: 502, statusText: 'Bad Gateway' }));

    expect(() => service.kpi()).not.toThrow();
    expect(service.kpi()).toBeNull();
    expect(() => service.courseKpis()).not.toThrow();
    expect(service.courseKpis()).toEqual([]);
  });

  describe('page of the KPIs by course', () => {
    it('leaves out the ids and the sort when the screen asks for every course in its order', () => {
      expect(courseKpiPageBody({ courseIds: null, sort: null, page: 0, size: 20 })).toEqual({
        page: 0,
        size: 20,
      });
    });

    it('reads the items and the total of the page envelope', () => {
      expect(toCourseKpiPage({ content: [COURSE_KPI], totalElements: 31 })).toEqual({
        items: [COURSE_KPI],
        total: 31,
      });
    });

    it('reads a malformed envelope as an empty page, counting what it has', () => {
      expect(toCourseKpiPage(null)).toEqual({ items: [], total: 0 });
      expect(toCourseKpiPage({ content: [COURSE_KPI] })).toEqual({ items: [COURSE_KPI], total: 1 });
    });
  });

  describe('KPI export (HU22)', () => {
    it('builds the export endpoint of a course, encoding its id', () => {
      expect(courseKpisExportEndpoint('CURS-101')).toBe(
        '/backoffice/reports/courses/CURS-101/kpis/export',
      );
      expect(courseKpisExportEndpoint('curso con espacios')).toBe(
        '/backoffice/reports/courses/curso%20con%20espacios/kpis/export',
      );
      expect(PLATFORM_KPIS_EXPORT_ENDPOINT).toBe('/backoffice/reports/platform/kpis/export');
    });

    it('has an extension for every format of the export panel', () => {
      for (const option of REPORT_EXPORT_FORMATS) {
        expect(KPI_EXPORT_EXTENSIONS[option.format]).toMatch(/^[a-z]+$/);
      }
    });

    it('names the saved file by scope, day and format, never by the course id', () => {
      const day = new Date(2026, 9, 22, 18, 30);

      expect(kpiExportFileName('course', 'CSV', day)).toBe('kpis-curso_20261022.csv');
      expect(kpiExportFileName('course', 'PDF', day)).toBe('kpis-curso_20261022.pdf');
      expect(kpiExportFileName('platform', 'XLSX', day)).toBe('kpis-plataforma_20261022.xlsx');
      expect(kpiExportFileName('course', 'CSV', new Date(2026, 0, 5))).toBe(
        'kpis-curso_20260105.csv',
      );
    });
  });
});
