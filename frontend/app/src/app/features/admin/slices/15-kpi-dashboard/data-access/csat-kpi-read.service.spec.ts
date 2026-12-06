// @vitest-environment jsdom
import '@angular/compiler';
import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { TokenStoreService } from '../../../../../core/services/token-store.service';

import {
  CsatKpiReadService,
  PLATFORM_CONSOLIDATED_KPIS_ENDPOINT,
  courseKpisEndpoint,
} from './csat-kpi-read.service';
import { COURSE_KPIS_PAGE_ENDPOINT, CourseKpiPageQuery } from './kpi-dashboard.service';

/** What a resource of the service asks for: its url, method, body and context. */
interface CapturedRequest {
  url: string;
  method?: string;
  body?: unknown;
  context: HttpContext;
}

/** Keeps the request function of the last resource created, and the downloads asked for. */
class HttpGenericServiceStub {
  capturedRequestFn?: () => CapturedRequest | undefined;
  readonly getBlobMock = vi.fn();

  resource<T>(requestFn: () => CapturedRequest | undefined): HttpResourceRef<T | undefined> {
    this.capturedRequestFn = requestFn;
    return {} as HttpResourceRef<T | undefined>;
  }

  getBlob(endpoint: string, options?: unknown): Observable<Blob> {
    return this.getBlobMock(endpoint, options) as Observable<Blob>;
  }
}

describe('CsatKpiReadService', () => {
  let httpService: HttpGenericServiceStub;
  let service: CsatKpiReadService;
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
    service = TestBed.inject(CsatKpiReadService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  /** The request the last resource created asks for now. */
  const request = (): CapturedRequest | undefined => httpService.capturedRequestFn?.();

  it('asks nothing when it is created: the page asks only what it shows', () => {
    expect(httpService.capturedRequestFn).toBeUndefined();
    expect(httpService.getBlobMock).not.toHaveBeenCalled();
  });

  describe('consolidated of the platform', () => {
    it('reads the consolidated alone, without the global toast', () => {
      service.consolidatedResource();

      expect(request()?.url).toBe(PLATFORM_CONSOLIDATED_KPIS_ENDPOINT);
      expect(PLATFORM_CONSOLIDATED_KPIS_ENDPOINT).toBe('/backoffice/reports/platform/kpis');
      expect(request()?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('asks nothing while nobody is signed in', () => {
      authenticated.set(false);
      service.consolidatedResource();

      expect(request()).toBeUndefined();
    });

    it('asks again when the session scope changes, so the next account never sees old KPIs', () => {
      service.consolidatedResource();
      const first = request();

      scopeRevision.set(1);

      expect(request()).not.toBe(first);
      expect(request()?.url).toBe(PLATFORM_CONSOLIDATED_KPIS_ENDPOINT);
    });
  });

  describe('KPIs of one course', () => {
    it('reads the course asked for, encoding its id, without the global toast', () => {
      service.courseResource(() => 'curso con espacios');

      expect(request()?.url).toBe('/backoffice/reports/courses/curso%20con%20espacios/kpis');
      expect(request()?.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(courseKpisEndpoint('C-101')).toBe('/backoffice/reports/courses/C-101/kpis');
    });

    it('follows the course on screen', () => {
      const course = signal<string | undefined>('C-101');
      service.courseResource(() => course());

      course.set('C-102');

      expect(request()?.url).toBe('/backoffice/reports/courses/C-102/kpis');
    });

    it('asks nothing without a course, for a blank one or while nobody is signed in', () => {
      const course = signal<string | undefined>(undefined);
      service.courseResource(() => course());
      expect(request()).toBeUndefined();

      course.set('   ');
      expect(request()).toBeUndefined();

      course.set('C-101');
      authenticated.set(false);
      expect(request()).toBeUndefined();
    });
  });

  describe('page of the KPIs by course', () => {
    const query: CourseKpiPageQuery = {
      courseIds: ['C-2', 'C-1'],
      sort: { column: 'satisfied_pct', direction: 'desc' },
      page: 2,
      size: 10,
    };

    it('posts the ids, the column and the page to the Backoffice, without the global toast', () => {
      service.coursePageResource(() => query);

      expect(request()?.url).toBe(COURSE_KPIS_PAGE_ENDPOINT);
      expect(COURSE_KPIS_PAGE_ENDPOINT).toBe('/backoffice/reports/platform/courses/query');
      expect(request()?.method).toBe('POST');
      expect(request()?.body).toEqual({
        courseIds: ['C-2', 'C-1'],
        sort: 'satisfied_pct,desc',
        page: 2,
        size: 10,
      });
      expect(request()?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('asks nothing without a query or while nobody is signed in', () => {
      const asked = signal<CourseKpiPageQuery | undefined>(undefined);
      service.coursePageResource(() => asked());
      expect(request()).toBeUndefined();

      asked.set(query);
      authenticated.set(false);
      expect(request()).toBeUndefined();
    });
  });

  describe('KPI export (HU22)', () => {
    it('asks for the file of a course with the format and no dates', () => {
      httpService.getBlobMock.mockReturnValue(of(new Blob(['data'], { type: 'application/pdf' })));

      service.downloadKpisExport('CURS-101', 'PDF');

      expect(httpService.getBlobMock).toHaveBeenCalledWith(
        '/backoffice/reports/courses/CURS-101/kpis/export',
        expect.objectContaining({ params: { format: 'PDF' } }),
      );
    });

    it('asks for the platform file when there is no course', () => {
      httpService.getBlobMock.mockReturnValue(of(new Blob(['data'], { type: 'text/csv' })));

      service.downloadKpisExport(null, 'XLSX');

      expect(httpService.getBlobMock).toHaveBeenCalledWith(
        '/backoffice/reports/platform/kpis/export',
        expect.objectContaining({ params: { format: 'XLSX' } }),
      );
    });

    it('downloads without the global toast: the page words a failure, a refused one included', () => {
      httpService.getBlobMock.mockReturnValue(of(new Blob(['data'], { type: 'text/csv' })));

      service.downloadKpisExport(null, 'CSV');

      const options = vi.mocked(httpService.getBlobMock).mock.calls[0][1] as {
        context?: HttpContext;
      };
      expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });
  });
});
