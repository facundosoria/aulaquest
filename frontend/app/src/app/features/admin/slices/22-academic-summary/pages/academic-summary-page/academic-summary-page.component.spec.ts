import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { Observable, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { AcademicCourseRow } from '../../data-access/academic-summary.models';
import {
  AcademicSummaryQuery,
  AcademicSummaryService,
} from '../../data-access/academic-summary.service';
import {
  ACADEMIC_SUMMARY_POLL_INTERVAL_MS,
  AcademicSummaryPageComponent,
} from './academic-summary-page.component';

describe('AcademicSummaryPageComponent', () => {
  let fixture: ComponentFixture<AcademicSummaryPageComponent>;
  let component: AcademicSummaryPageComponent;

  const mockCourses: AcademicCourseRow[] = [
    {
      courseId: 'c-101',
      courseName: 'Laboratorio de Computación IV',
      activeStudents: 30,
      approvalRate: 90,
      failureRate: 10,
      promotionRate: 70,
      dropoutRate: 2,
      lateSubmissions: 3,
    },
    {
      courseId: 'c-102',
      courseName: 'Programación IV',
      activeStudents: 25,
      approvalRate: 80,
      failureRate: 20,
      promotionRate: 60,
      dropoutRate: 5,
      lateSubmissions: 4,
    },
  ];

  let serviceMock: {
    overview: ReturnType<typeof signal>;
    report: ReturnType<typeof signal>;
    courses: ReturnType<typeof signal>;
    isLoading: ReturnType<typeof signal>;
    error: ReturnType<typeof signal>;
    totalElements: ReturnType<typeof signal>;
    load: ReturnType<typeof vi.fn>;
    clearCourses: ReturnType<typeof vi.fn>;
  };

  /** The page the screen asked the Backoffice for last. */
  const lastQuery = (): AcademicSummaryQuery =>
    serviceMock.load.mock.calls.at(-1)?.[2] as AcademicSummaryQuery;

  beforeEach(async () => {
    serviceMock = {
      overview: signal({
        generatedAt: '2026-11-01T20:00:00Z',
        approvalRate: { status: 'AVAILABLE', pct: 85, resolvedChallenges: 55 },
        riskDistribution: {
          status: 'AVAILABLE',
          enrollments: 55,
          levels: { RED: 5, YELLOW: 15, GREEN: 35 },
        },
      }),
      report: signal(null),
      courses: signal(mockCourses),
      isLoading: signal(false),
      error: signal(null),
      totalElements: signal(2),
      load: vi.fn().mockReturnValue(of(true)),
      clearCourses: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [AcademicSummaryPageComponent],
      providers: [
        provideFakeI18n(spanishSubset('admin')),
        provideSystemSettingsTesting({ timeZone: 'America/Argentina/Buenos_Aires' }),
        {
          provide: AdminCourseCatalogService,
          useValue: {
            state: signal('ready'),
            entries: signal([
              { id: 'c-102', name: 'Programación IV' },
              { id: 'c-101', name: 'Laboratorio de Computación IV' },
            ]),
            ensureLoaded: vi.fn(),
          },
        },
        {
          provide: Router,
          useValue: { url: '/admin/reports/academic-summary', navigateByUrl: vi.fn() },
        },
      ],
    })
      .overrideComponent(AcademicSummaryPageComponent, {
        set: {
          providers: [{ provide: AcademicSummaryService, useValue: serviceMock }],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(AcademicSummaryPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('renders title, KPIs, and courses', () => {
    const host = fixture.nativeElement as HTMLElement;
    const title = host.querySelector('#academic-summary-title');
    expect(title?.textContent).toContain('Resumen académico');
    expect(host.querySelector('app-help-hint')).not.toBeNull();
    expect(host.querySelector('.privacy-banner')).toBeNull();
    expect(host.querySelector('.pager-row')).not.toBeNull();

    const cards = host.querySelectorAll('app-academic-course-card');
    expect(cards.length).toBe(2);
  });

  it('shows the generation time in the system time zone and pattern (24h by default)', () => {
    expect(component.generatedAt()).toBe('01/11/2026 17:00');
  });

  it('switches between cards and table view modes', () => {
    const host = fixture.nativeElement as HTMLElement;
    component.viewMode.set('list');
    fixture.detectChanges();

    const table = host.querySelector('app-academic-courses-table');
    expect(table).toBeTruthy();
    expect(host.querySelector('app-academic-course-card')).toBeNull();
  });

  it('asks the first page ordered by the course names of the catalog, filtering none', () => {
    expect(lastQuery()).toEqual({
      page: 0,
      size: component.pageSize(),
      order: { dimension: 'COURSE', values: ['c-101', 'c-102'] },
    });
  });

  it('sends the courses whose name matches the search, accents and case aside', () => {
    component.searchQuery.set('programacion');
    fixture.detectChanges();

    expect(lastQuery().include).toEqual([{ dimension: 'COURSE', values: ['c-102'] }]);
  });

  it('asks nothing and shows the empty state when no course matches the search', () => {
    const asked = serviceMock.load.mock.calls.length;
    component.searchQuery.set('zzz');
    fixture.detectChanges();

    expect(serviceMock.load.mock.calls.length).toBe(asked);
    expect(serviceMock.clearCourses).toHaveBeenCalled();
    expect(component.paginatedCourses()).toEqual([]);
  });

  it('sends a metric column as the sort of the Backoffice, without the name order', () => {
    const internal = component as unknown as {
      onSortChange: (s: { key: string; direction: 'asc' | 'desc' }) => void;
    };
    internal.onSortChange({ key: 'approvalRate', direction: 'desc' });
    fixture.detectChanges();

    expect(lastQuery().sort).toEqual(['APPROVAL_RATE,desc']);
    expect(lastQuery().order).toBeUndefined();
    expect(lastQuery().page).toBe(0);
  });

  it('filters courses by selectedCourseId from course picker', () => {
    component.selectedCourseId.set('c-102');
    fixture.detectChanges();

    expect(lastQuery().include).toEqual([{ dimension: 'COURSE', values: ['c-102'] }]);
  });

  it('opens on the course a link asks for, and lets the admin pick another', () => {
    // GIVEN: a risk link of the home, `?courseId=c-102`
    fixture.componentRef.setInput('courseId', 'c-102');
    fixture.detectChanges();

    // THEN: that course is picked
    expect(component.selectedCourseId()).toBe('c-102');

    // WHEN: the admin picks another one
    component.selectedCourseId.set('c-101');

    // THEN: the pick wins
    expect(component.selectedCourseId()).toBe('c-101');
  });

  it('opens detail drawer when openDetail is called', () => {
    const internal = component as unknown as { openDetail: (c: AcademicCourseRow) => void };
    internal.openDetail(mockCourses[0]);
    expect(component.drawerOpen()).toBe(true);
    expect(component.selectedCourse()).toEqual(mockCourses[0]);
  });

  it('asks each page of the Backoffice and shows its total in the pager', () => {
    const largeList: AcademicCourseRow[] = Array.from({ length: 125 }, (_, i) => ({
      courseId: `c-${i}`,
      courseName: `Curso ${String(i).padStart(3, '0')}`,
      activeStudents: 10 + (i % 20),
      approvalRate: 70 + (i % 30),
      failureRate: 10,
      promotionRate: 60,
      dropoutRate: 2,
      lateSubmissions: 1,
    }));

    // GIVEN: the Backoffice answers ten of 125 courses
    serviceMock.courses.set(largeList.slice(0, 10));
    serviceMock.totalElements.set(125);
    component.pageSize.set(10);
    fixture.detectChanges();

    // THEN: the page on screen is the one it answered, and the total is the whole platform
    expect(component.paginatedCourses().length).toBe(10);
    expect(component.totalCourses()).toBe(125);

    // WHEN: the admin goes to the last page
    component.page.set(12);
    fixture.detectChanges();

    // THEN: that page is asked for, ten at a time
    expect(lastQuery().page).toBe(12);
    expect(lastQuery().size).toBe(10);
  });

  describe('while the catalog of names is not there', () => {
    const catalogState = (): ReturnType<typeof signal<string>> =>
      (
        TestBed.inject(AdminCourseCatalogService) as unknown as {
          state: ReturnType<typeof signal<string>>;
        }
      ).state;

    it('waits for it to search, instead of asking every course and asking again', () => {
      catalogState().set('loading');
      serviceMock.load.mockClear();

      component.searchQuery.set('programacion');
      fixture.detectChanges();

      expect(serviceMock.load).not.toHaveBeenCalled();

      catalogState().set('ready');
      fixture.detectChanges();

      expect(serviceMock.load).toHaveBeenCalledTimes(1);
      expect(lastQuery().include).toEqual([{ dimension: 'COURSE', values: ['c-102'] }]);
    });

    it('says the search cannot be done when the catalog failed', () => {
      catalogState().set('error');
      component.searchQuery.set('programacion');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.textContent).toContain('La búsqueda necesita la lista de cursos');
    });
  });

  it('moves back to the last page with courses when the one asked came back empty', () => {
    component.pageSize.set(10);
    component.page.set(7);
    fixture.detectChanges();

    // The Backoffice answers no row for page 7 of 25 courses.
    serviceMock.courses.set([]);
    serviceMock.totalElements.set(25);
    fixture.detectChanges();

    expect(component.page()).toBe(2);
  });

  it('offers a retry when the courses could not be read', () => {
    serviceMock.courses.set([]);
    serviceMock.error.set('LOAD_FAILED');
    fixture.detectChanges();
    serviceMock.load.mockClear();

    const host = fixture.nativeElement as HTMLElement;
    host.querySelector<HTMLButtonElement>('generic-callout generic-button button')?.click();

    expect(serviceMock.load).toHaveBeenCalledTimes(1);
  });

  it('cancels previous in-flight request when dates change quickly', () => {
    let firstUnsubscribed = false;
    const first$ = new Observable<boolean>((): (() => void) => {
      return (): void => {
        firstUnsubscribed = true;
      };
    });
    const second$ = of(true);

    serviceMock.load.mockReturnValueOnce(first$).mockReturnValueOnce(second$);

    const internal = component as unknown as { onDateChange: () => void };
    internal.onDateChange();
    expect(firstUnsubscribed).toBe(false);

    internal.onDateChange();
    expect(firstUnsubscribed).toBe(true);
  });

  it('sets up pollEvery with 30s interval and skips reload when service is busy', () => {
    vi.useFakeTimers();
    try {
      const internal = component as unknown as { setupPolling: () => () => void };
      const stop = internal.setupPolling();
      const callsBefore = serviceMock.load.mock.calls.length;

      // When busy, tick should skip reload
      serviceMock.isLoading.set(true);
      vi.advanceTimersByTime(ACADEMIC_SUMMARY_POLL_INTERVAL_MS);
      expect(serviceMock.load.mock.calls.length).toBe(callsBefore);

      // When idle, tick should trigger reload
      serviceMock.isLoading.set(false);
      vi.advanceTimersByTime(ACADEMIC_SUMMARY_POLL_INTERVAL_MS);
      expect(serviceMock.load.mock.calls.length).toBe(callsBefore + 1);

      stop();
    } finally {
      vi.useRealTimers();
    }
  });

  it('skips polling reload when period error exists', () => {
    vi.useFakeTimers();
    try {
      // Invert dates to trigger validation error (from > to)
      component.fromDate.set('2026-11-10');
      component.toDate.set('2026-11-01');
      fixture.detectChanges();
      expect(component.periodError()).not.toBeNull();

      const internal = component as unknown as { setupPolling: () => () => void };
      const stop = internal.setupPolling();
      const callsBefore = serviceMock.load.mock.calls.length;
      vi.advanceTimersByTime(ACADEMIC_SUMMARY_POLL_INTERVAL_MS);
      expect(serviceMock.load.mock.calls.length).toBe(callsBefore);

      stop();
    } finally {
      vi.useRealTimers();
    }
  });

  it('cleans up in-flight request and stops polling on component destroy', () => {
    let loadUnsubscribed = false;
    const pending$ = new Observable<boolean>((): (() => void) => {
      return (): void => {
        loadUnsubscribed = true;
      };
    });
    serviceMock.load.mockReturnValue(pending$);

    const internal = component as unknown as { refresh: () => void };
    internal.refresh();
    expect(loadUnsubscribed).toBe(false);

    fixture.destroy();
    expect(loadUnsubscribed).toBe(true);
  });
});
