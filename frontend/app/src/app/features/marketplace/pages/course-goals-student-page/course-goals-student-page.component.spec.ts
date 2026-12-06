import { Signal, computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { provideMarketHeaderTesting } from '../../../../testing/market-header.testing';
import { GoalPageResponse } from '../../data-access/course-goals-manage.models';
import { GoalStatus, GoalSummary } from '../../data-access/course-goals-student.models';
import { CourseGoalsStudentService } from '../../data-access/course-goals-student.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { MARKET_LIST_POLL_MS } from '../../data-access/market-list-live-refresh';
import { CourseGoalsStudentPageComponent } from './course-goals-student-page.component';

function goal(goalId: number, status: GoalStatus, title = `Meta ${goalId}`): GoalSummary {
  return {
    goalId,
    title,
    status,
    benefitType: 'ITEM',
    contributionMode: 'FREE',
    targetAmount: 1000,
    confirmedAmount: 500,
    progressPercent: 50,
    contributorsCount: 5,
    closesAt: '2026-12-01T23:59:59',
    remainingSeconds: status === 'OPEN' ? 3600 : 0,
  };
}

function page(content: GoalSummary[], total = content.length, number = 0): GoalPageResponse {
  return {
    content,
    page: { size: 3, number, totalElements: total, totalPages: Math.ceil(total / 3) },
  };
}

describe('CourseGoalsStudentPageComponent', () => {
  let fixture: ComponentFixture<CourseGoalsStudentPageComponent>;
  let router: Router;

  const value = signal<GoalPageResponse | undefined>(undefined);
  const loading = signal(false);
  const hasValue = signal(true);
  const error = signal<unknown>(undefined);
  const reload = vi.fn();
  const list = vi.fn();

  const native = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    value.set(
      page([
        goal(1, 'OPEN', 'Meta abierta'),
        goal(2, 'SETTLING', 'Meta cobrándose'),
        goal(3, 'FORFEITING', 'Meta cerrándose'),
      ]),
    );
    loading.set(false);
    hasValue.set(true);
    error.set(undefined);
    reload.mockClear();
    const safeValue = computed(() => {
      if (error()) throw new Error('Resource value read in error state');
      return value();
    });
    list
      .mockReset()
      .mockReturnValue({ value: safeValue, isLoading: loading, hasValue, error, reload });
    try {
      localStorage.removeItem('tpi.view.marketplace');
    } catch {
      // Storage unavailable in this environment.
    }

    await TestBed.configureTestingModule({
      imports: [CourseGoalsStudentPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideMarketHeaderTesting(signal(undefined), vi.fn()),
        {
          provide: CourseGoalsStudentService,
          useValue: {
            list,
            get: (): { hasValue: () => boolean } => ({ hasValue: (): boolean => false }),
          },
        },
        {
          provide: CourseMarketContextService,
          useValue: {
            courseName: (): Signal<string> => signal('Programación IV'),
            canSeeOwnInventory: signal(true),
            courseClosed: (): Signal<boolean> => signal(false),
          },
        },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    fixture = TestBed.createComponent(CourseGoalsStudentPageComponent);
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.detectChanges();
  });

  it('asks the service for the goals of the course', () => {
    const courseId = list.mock.calls[0][0] as () => string;
    expect(courseId()).toBe('COURSE_PROG4_2026');
  });

  it('keeps open, settling and forfeiting goals under "Abierta"', () => {
    const text = native().textContent ?? '';
    expect(text).toContain('Metas del curso');
    expect(text).toContain('Meta abierta');
    expect(text).toContain('Meta cobrándose');
    expect(text).toContain('Meta cerrándose');
    expect(text).not.toContain('Meta cumplida');
    expect(native().querySelectorAll('app-goal-student-card')).toHaveLength(3);
  });

  it('shows funded, failed and cancelled goals under "Terminadas"', () => {
    fixture.componentInstance.setStatus('finished');
    value.set(
      page([
        goal(4, 'FUNDED', 'Meta cumplida'),
        goal(5, 'FAILED', 'Meta fallida'),
        goal(6, 'CANCELLED', 'Meta cancelada'),
      ]),
    );
    fixture.detectChanges();

    const text = native().textContent ?? '';
    expect(text).toContain('Meta cumplida');
    expect(text).toContain('Meta fallida');
    expect(text).toContain('Meta cancelada');
    expect(text).not.toContain('Meta abierta');
  });

  it('shows every goal under "Todas"', () => {
    fixture.componentInstance.setStatus('all');
    value.set(page([goal(1, 'OPEN')], 6));
    fixture.detectChanges();

    expect(native().textContent).toContain('6 metas');
  });

  it('ignores unknown status ids', () => {
    fixture.componentInstance.setStatus('ALL');
    expect(fixture.componentInstance.statusFilter()).toBe('inProgress');
  });

  it('clears the status filter and enables the clear action for non-default statuses', () => {
    fixture.componentInstance.setStatus('all');
    expect(fixture.componentInstance.hasFilters()).toBe(true);

    fixture.componentInstance.clearFilters();

    expect(fixture.componentInstance.statusFilter()).toBe('inProgress');
    expect(fixture.componentInstance.hasFilters()).toBe(false);
  });

  it('explains the empty open status', () => {
    value.set(page([]));
    fixture.detectChanges();
    expect(native().textContent).toContain('No hay metas abiertas');
  });

  it('explains the empty finished status', () => {
    value.set(page([]));
    fixture.componentInstance.setStatus('finished');
    fixture.detectChanges();
    expect(native().textContent).toContain('Todavía no hay metas terminadas');
  });

  it('explains the empty list under "Todas"', () => {
    value.set(page([]));
    fixture.componentInstance.setStatus('all');
    fixture.detectChanges();
    expect(native().textContent).toContain('No hay metas todavía');
  });

  it('shows skeletons while the first load is in flight', () => {
    loading.set(true);
    hasValue.set(false);
    value.set(undefined);
    const fresh = TestBed.createComponent(CourseGoalsStudentPageComponent);
    fresh.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fresh.detectChanges();
    const el = fresh.nativeElement as HTMLElement;
    expect(el.querySelector('generic-skeleton')).not.toBeNull();
    expect(el.querySelector('.results[tabindex="-1"]')?.getAttribute('aria-busy')).toBe('true');
    expect(el.textContent).toContain('Cargando las metas...');
  });

  it('shows the error as an error state with a retry button inside it', () => {
    hasValue.set(false);
    value.set(undefined);
    error.set(new Error('boom'));
    const fresh = TestBed.createComponent(CourseGoalsStudentPageComponent);
    fresh.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fresh.detectChanges();

    const el = fresh.nativeElement as HTMLElement;
    const state = el.querySelector('app-error-state');
    expect(state?.querySelector('[role="alert"]')).not.toBeNull();
    expect(el.textContent).toContain('No pudimos cargar las metas');
    expect(el.querySelector('generic-callout')).toBeNull();
    Array.from(state?.querySelectorAll<HTMLButtonElement>('button') ?? [])
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();
    expect(reload).toHaveBeenCalled();
  });

  it('uses server totals to navigate beyond one hundred goals without slicing the returned page', () => {
    value.set(page([goal(1, 'OPEN'), goal(2, 'OPEN'), goal(3, 'OPEN')], 507));
    fixture.detectChanges();
    expect(native().textContent).toContain('507 metas');
    expect(native().querySelector('generic-pagination')).not.toBeNull();
    fixture.componentInstance.onPageChange(35);
    loading.set(true);
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(35);
    expect(fixture.componentInstance.query().page).toBe(35);
    value.set(page([goal(106, 'OPEN'), goal(107, 'SETTLING')], 507, 35));
    loading.set(false);
    fixture.detectChanges();
    expect(native().querySelectorAll('app-goal-student-card')).toHaveLength(2);
    expect(native().textContent).toContain('Meta 107');
    expect(fixture.componentInstance.pageAnnouncement()).toContain('421');
    expect(document.activeElement).toBe(native().querySelector('.results[tabindex="-1"]'));
  });

  it('asks for the size the student picks in each view, from the first page', () => {
    value.set(page([goal(1, 'OPEN'), goal(2, 'OPEN'), goal(3, 'OPEN')], 107));
    fixture.detectChanges();
    const goals = fixture.componentInstance;
    expect(goals.pageSizeOptions()).toEqual([12, 24, 48]);
    goals.onPageChange(5);

    goals.setPageSize(24);
    expect(goals.query()).toMatchObject({ page: 0, size: 24 });

    goals.onViewModeChange('list');
    expect(goals.pageSizeOptions()).toEqual([10, 20, 50]);
    expect(goals.query().size).toBe(10);
    goals.onViewModeChange('cards');
    expect(goals.query().size).toBe(12);
    localStorage.removeItem('tpi.view.marketplace');
  });

  it('clamps the page only after a completed response reports fewer pages', () => {
    value.set(page([goal(1, 'OPEN')], 107));
    fixture.componentInstance.onPageChange(35);
    loading.set(true);
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(35);
    value.set(page([], 1, 35));
    loading.set(false);
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(0);
  });

  it('sends grouped statuses and all filters to the service and resets the page when they change', () => {
    vi.useFakeTimers();
    const component = fixture.componentInstance;
    component.onPageChange(35);
    component.setStatus('finished');
    expect(component.query().page).toBe(0);
    expect(component.query().statuses).toEqual(['FUNDED', 'FAILED', 'CANCELLED']);
    component.onPageChange(2);
    component.benefitFilter.set('EXTERNAL');
    expect(component.query().page).toBe(0);
    component.toggleMode('FIXED', true);
    component.searchQuery.set('escudo');
    TestBed.tick();
    vi.advanceTimersByTime(300);
    component.setSort('progress');
    expect(component.query()).toMatchObject({
      size: 12,
      benefitType: 'EXTERNAL',
      contributionModes: ['FIXED'],
      search: 'escudo',
      sort: 'PROGRESS',
    });
    component.onPageChange(2);
    component.setSort('name');
    expect(component.query().page).toBe(0);
    fixture.componentRef.setInput('courseId', 'OTHER');
    TestBed.tick();
    expect(component.query()).toMatchObject({
      page: 0,
      statuses: ['OPEN', 'SETTLING', 'FORFEITING'],
      search: '',
    });
    vi.useRealTimers();
  });

  it('asks the server for a search only once the person stops typing', () => {
    vi.useFakeTimers();
    const component = fixture.componentInstance;

    for (const term of ['e', 'es', 'esc', 'escudo']) {
      component.searchQuery.set(term);
      TestBed.tick();
      vi.advanceTimersByTime(100);
    }
    expect(component.query().search).toBe('');

    vi.advanceTimersByTime(300);
    expect(component.query().search).toBe('escudo');

    // Clearing the search applies at once.
    component.searchQuery.set('');
    TestBed.tick();
    expect(component.query().search).toBe('');
    vi.useRealTimers();
  });

  it('queries global benefit totals independently of search, contribution mode and current page', () => {
    const counters = list.mock.calls.slice(1).map(call => call[1] as () => Record<string, unknown>);
    expect(counters).toHaveLength(3);
    fixture.componentInstance.searchQuery.set('escudo');
    fixture.componentInstance.toggleMode('FIXED', true);
    fixture.componentInstance.onPageChange(35);
    expect(counters.map(query => query())).toEqual([
      { page: 0, size: 1, statuses: ['OPEN', 'SETTLING', 'FORFEITING'], benefitType: undefined },
      { page: 0, size: 1, statuses: ['OPEN', 'SETTLING', 'FORFEITING'], benefitType: 'ITEM' },
      { page: 0, size: 1, statuses: ['OPEN', 'SETTLING', 'FORFEITING'], benefitType: 'EXTERNAL' },
    ]);
  });

  it('shows the same goals as compact rows and opens a goal from its row', () => {
    fixture.componentInstance.onViewModeChange('list');
    fixture.detectChanges();

    expect(native().querySelector('.goals-rows')).not.toBeNull();
    expect(native().querySelectorAll('app-goal-student-card')).toHaveLength(3);
    expect(native().textContent).toContain('5 aportantes');
    native()
      .querySelector('.goal-item .art')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    expect(router.navigate).toHaveBeenCalledWith([
      '/courses',
      'COURSE_PROG4_2026',
      'market',
      'goals',
      '1',
    ]);
  });

  it('keeps the full title of a long goal visible to assistive technology', () => {
    const longTitle = 'Escudo para el parcial integrador '.repeat(4).trim();
    value.set(page([goal(1, 'OPEN', longTitle)]));
    fixture.componentInstance.onViewModeChange('list');
    fixture.detectChanges();

    expect(native().querySelector('.goal-item h3')?.textContent?.trim()).toBe(longTitle);
  });

  it('has no back link of its own: the breadcrumb goes up to the course market', () => {
    expect(native().querySelector('app-back-link')).toBeNull();
  });

  describe('background refresh', () => {
    function pollingPage(): ComponentFixture<CourseGoalsStudentPageComponent> {
      const page = TestBed.createComponent(CourseGoalsStudentPageComponent);
      page.componentRef.setInput('courseId', 'course-prog4');
      page.detectChanges();
      return page;
    }

    afterEach(() => vi.useRealTimers());

    it('reads the goals and benefit counts on every tick, and skips while a read is running', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      reload.mockClear();

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reload).toHaveBeenCalled();
      const callsAfterFirstTick = reload.mock.calls.length;

      loading.set(true);
      page.detectChanges();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reload).toHaveBeenCalledTimes(callsAfterFirstTick);

      loading.set(false);
      page.detectChanges();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reload.mock.calls.length).toBeGreaterThan(callsAfterFirstTick);
    });

    it('keeps aria-busy false and fitContent stable during background reloads', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      const el = page.nativeElement as HTMLElement;
      const fitBefore = page.componentInstance.fitContent();
      expect(el.querySelector('.results[tabindex="-1"]')?.getAttribute('aria-busy')).toBe('false');

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      loading.set(true);
      page.detectChanges();

      expect(el.querySelector('.results[tabindex="-1"]')?.getAttribute('aria-busy')).toBe('false');
      expect(page.componentInstance.fitContent()).toBe(fitBefore);
      expect(el.querySelector('generic-skeleton')).toBeNull();
    });

    it('keeps the last good goals without error or skeletons when a background tick fails and retries', () => {
      vi.useFakeTimers();
      const pageFixture = pollingPage();
      const el = pageFixture.nativeElement as HTMLElement;
      const fitBefore = pageFixture.componentInstance.fitContent();
      expect(el.querySelectorAll('app-goal-student-card')).toHaveLength(3);

      // Background tick fails with 500.
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      value.set(undefined);
      hasValue.set(false);
      error.set(new Error('500'));
      pageFixture.detectChanges();

      expect(el.querySelectorAll('app-goal-student-card')).toHaveLength(3);
      expect(el.querySelector('app-error-state')).toBeNull();
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('3 metas');
      expect(pageFixture.componentInstance.fitContent()).toBe(fitBefore);

      // Next background tick starts loading from the errored state: still no skeletons or aria-busy.
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      error.set(undefined);
      loading.set(true);
      pageFixture.detectChanges();

      expect(el.querySelectorAll('app-goal-student-card')).toHaveLength(3);
      expect(el.querySelector('generic-skeleton')).toBeNull();
      expect(el.querySelector('.results[tabindex="-1"]')?.getAttribute('aria-busy')).toBe('false');
      expect(pageFixture.componentInstance.fitContent()).toBe(fitBefore);

      // Recovery tick succeeds with updated goals.
      value.set(page([goal(9, 'OPEN', 'Meta nueva')]));
      hasValue.set(true);
      loading.set(false);
      pageFixture.detectChanges();

      expect(el.querySelectorAll('app-goal-student-card')).toHaveLength(1);
      expect(el.textContent).toContain('Meta nueva');
    });
  });
});
