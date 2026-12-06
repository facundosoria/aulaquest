import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NEVER, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../../core/http';
import { CourseLookupService } from '../../../data-access/course-lookup.service';
import { ReportRunResponse } from '../../../data-access/reports.models';
import {
  PLATFORM_OVERVIEW_ENDPOINT,
  PlatformOverview,
  REPORT_RUN_ENDPOINT,
} from './academic-summary.models';
import { AcademicSummaryService } from './academic-summary.service';

describe('AcademicSummaryService', () => {
  const PAGE = { page: 0, size: 20 };
  let service: AcademicSummaryService;
  let httpGenericServiceMock: {
    get: ReturnType<typeof vi.fn>;
    post: ReturnType<typeof vi.fn>;
  };
  let courseLookupMock: {
    request: ReturnType<typeof vi.fn>;
    names: ReturnType<typeof signal<Map<string, string>>>;
    label: ReturnType<typeof vi.fn>;
  };

  const mockOverview: PlatformOverview = {
    generatedAt: '2026-11-01T20:00:00Z',
    approvalRate: {
      status: 'AVAILABLE',
      pct: 85,
      resolvedChallenges: 120,
    },
    riskDistribution: {
      status: 'AVAILABLE',
      enrollments: 150,
      levels: { RED: 10, YELLOW: 40, GREEN: 100 },
    },
  };

  const mockReport: ReportRunResponse = {
    metrics: ['ACTIVE_STUDENTS', 'APPROVAL_RATE'],
    groupBy: ['COURSE'],
    rows: [
      {
        dimensions: { COURSE: 'uuid-course-1' },
        values: { ACTIVE_STUDENTS: 30, APPROVAL_RATE: 92 },
      },
    ],
    unavailableMetrics: [],
    page: 0,
    size: 100,
    totalElements: 1,
    freshness: null,
  };

  beforeEach(() => {
    httpGenericServiceMock = {
      get: vi.fn().mockReturnValue(of(mockOverview)),
      post: vi.fn().mockReturnValue(of(mockReport)),
    };

    const namesMap = new Map<string, string>([['uuid-course-1', 'Laboratorio IV']]);
    courseLookupMock = {
      request: vi.fn(),
      names: signal(namesMap),
      label: vi.fn().mockReturnValue('Laboratorio IV'),
    };

    TestBed.configureTestingModule({
      providers: [
        AcademicSummaryService,
        { provide: HttpGenericService, useValue: httpGenericServiceMock },
        { provide: CourseLookupService, useValue: courseLookupMock },
      ],
    });

    service = TestBed.inject(AcademicSummaryService);
  });

  it('fetches platform overview from the correct endpoint', () => {
    service.fetchOverview().subscribe(res => {
      expect(res).toEqual(mockOverview);
    });

    expect(httpGenericServiceMock.get).toHaveBeenCalledWith(
      PLATFORM_OVERVIEW_ENDPOINT,
      expect.objectContaining({ context: expect.anything() as unknown }) as unknown,
    );
  });

  it('runs one page with course grouping, the requested metrics, the order and the filters', () => {
    service
      .fetchReportPage('2026-10-01', '2026-10-31', {
        page: 2,
        size: 20,
        sort: ['APPROVAL_RATE,desc'],
        include: [{ dimension: 'COURSE', values: ['uuid-course-1'] }],
      })
      .subscribe(res => {
        expect(res).toEqual(mockReport);
      });

    expect(httpGenericServiceMock.post).toHaveBeenCalledTimes(1);
    expect(httpGenericServiceMock.post).toHaveBeenCalledWith(
      REPORT_RUN_ENDPOINT,
      expect.objectContaining({
        config: expect.objectContaining({
          courseId: null,
          groupBy: ['COURSE'],
          from: '2026-10-01',
          to: '2026-10-31',
        }) as unknown,
        page: 2,
        size: 20,
        sort: ['APPROVAL_RATE,desc'],
        include: [{ dimension: 'COURSE', values: ['uuid-course-1'] }],
      }) as unknown,
      expect.objectContaining({ context: expect.anything() as unknown }) as unknown,
    );
  });

  it('leaves out the order, the sort and the filters when the page asks for none', () => {
    service.fetchReportPage('2026-10-01', '2026-10-31', { page: 0, size: 20 }).subscribe();

    const body = httpGenericServiceMock.post.mock.calls[0][1] as Record<string, unknown>;
    expect(Object.keys(body).sort()).toEqual(['config', 'page', 'size', 'templateId']);
  });

  it('clearCourses shows no course and no error', () => {
    service.courses.set([
      {
        courseId: 'c',
        courseName: 'C',
        activeStudents: 1,
        approvalRate: null,
        failureRate: null,
        promotionRate: null,
        dropoutRate: null,
        lateSubmissions: null,
      },
    ]);
    service.error.set('LOAD_FAILED');

    service.clearCourses();

    expect(service.courses()).toEqual([]);
    expect(service.error()).toBeNull();
    expect(service.totalElements()).toBe(0);
  });

  it('load populates signals and asks courseLookup for course names', () => {
    service.load('2026-10-01', '2026-10-31', PAGE).subscribe(success => {
      expect(success).toBe(true);
      expect(service.overview()).toEqual(mockOverview);
      expect(service.report()).toEqual(mockReport);
      expect(service.courses().length).toBe(1);
      expect(service.courses()[0].courseName).toBe('Laboratorio IV');
      expect(courseLookupMock.request).toHaveBeenCalledWith(['uuid-course-1']);
    });
  });

  it('toggles isLoading signal to true while request is in flight and false on completion', () => {
    expect(service.isLoading()).toBe(false);
    let capturedLoadingDuringFlight = false;

    httpGenericServiceMock.get.mockImplementation(() => {
      capturedLoadingDuringFlight = service.isLoading();
      return of(mockOverview);
    });

    service.load('2026-10-01', '2026-10-31', PAGE).subscribe();

    expect(capturedLoadingDuringFlight).toBe(true);
    expect(service.isLoading()).toBe(false);
  });

  it('resets isLoading signal to false when in-flight load is unsubscribed', () => {
    httpGenericServiceMock.get.mockReturnValue(NEVER);
    const sub = service.load('2026-10-01', '2026-10-31', PAGE).subscribe();

    expect(service.isLoading()).toBe(true);
    sub.unsubscribe();
    expect(service.isLoading()).toBe(false);
  });

  it('drops the rows on screen and says so when another page fails after a success', () => {
    service.load('2026-10-01', '2026-10-31', PAGE).subscribe();
    expect(service.courses().length).toBe(1);

    httpGenericServiceMock.post.mockReturnValue(throwError(() => new Error('page 2 failed')));
    service.load('2026-10-01', '2026-10-31', { ...PAGE, page: 1 }).subscribe();

    expect(service.courses()).toEqual([]);
    expect(service.report()).toBeNull();
    expect(service.error()).toBe('LOAD_FAILED');
  });

  it('keeps the rows when only a refresh of the same page fails', () => {
    service.load('2026-10-01', '2026-10-31', PAGE).subscribe();

    httpGenericServiceMock.post.mockReturnValue(throwError(() => new Error('poll failed')));
    service.load('2026-10-01', '2026-10-31', PAGE).subscribe();

    expect(service.courses().length).toBe(1);
    expect(service.error()).toBeNull();
  });

  it('handles errors gracefully without breaking', () => {
    httpGenericServiceMock.get.mockReturnValue(
      throwError(() => new Error('Overview network fail')),
    );
    httpGenericServiceMock.post.mockReturnValue(throwError(() => new Error('Report network fail')));

    service.load('2026-10-01', '2026-10-31', PAGE).subscribe(success => {
      expect(success).toBe(false);
      expect(service.error()).toBe('LOAD_FAILED');
    });
    expect(service.isLoading()).toBe(false);
  });
});
