import { Signal, computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  AttemptHistoryFocus,
  AttemptHistoryQuery,
  AttemptHistoryResponse,
  AttemptHistorySummary,
  CourseGradeBreakdown,
  CourseGradeChallenge,
} from '../../data-access/cohort-grades.models';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { gradeCellState } from '../../data-access/cohort-grades.view';
import { CohortAttemptsPageComponent } from './cohort-attempts-page.component';

const challenge = (id: string, attempts = true): CourseGradeChallenge => ({
  challengeId: id,
  title: `Challenge ${id}`,
  contentType: 'PRACTICAL',
  mandatory: null,
  weight: null,
  approvalThreshold: null,
  bestScore: null,
  countedScore: null,
  countedAttemptId: null,
  verdict: null,
  status: 'IN_PROGRESS',
  attemptsUsed: attempts ? 1 : 0,
  attemptsLeft: null,
  pendingCorrection: false,
  attempts: attempts
    ? [
        {
          attemptId: `attempt-${id}`,
          attemptNumber: 1,
          category: 'NORMAL',
          status: 'STARTED',
          score: null,
          verdict: null,
          late: false,
          closureReason: null,
          startedAt: null,
          submittedAt: null,
          completedAt: null,
          evaluatedAt: null,
          durationMinutes: null,
          resolutionDurationSeconds: null,
        },
      ]
    : [],
});

function latestAttemptTime(c: CourseGradeChallenge): number {
  return c.attempts.reduce((latest, attempt) => {
    const date = attempt.startedAt ?? attempt.submittedAt ?? attempt.completedAt;
    const time = date ? Date.parse(date) : NaN;
    return Number.isFinite(time) ? Math.max(latest, time) : latest;
  }, 0);
}

describe('CohortAttemptsPageComponent', () => {
  let fixture: ComponentFixture<CohortAttemptsPageComponent>;
  const value = signal<CourseGradeBreakdown>({
    studentId: 'student',
    finalScore: null,
    status: 'IN_PROGRESS',
    rule: 'AVERAGE_ALL',
    approvalThreshold: 60,
    calculatedAt: null,
    challenges: [
      ...Array.from({ length: 15 }, (_, index) => challenge(String(index))),
      challenge('empty', false),
    ],
  });

  const summary = computed<AttemptHistorySummary>(() => {
    const current = value();
    const xp = current.challenges.reduce((sum, c) => sum + Math.max(0, c.xpReward ?? c.xp ?? 0), 0);
    const coins = current.challenges.reduce(
      (sum, c) => sum + Math.max(0, c.coinsReward ?? c.coins ?? 0),
      0,
    );
    return {
      studentId: current.studentId,
      finalScore: current.finalScore,
      status: current.status,
      rule: current.rule,
      approvalThreshold: current.approvalThreshold,
      calculatedAt: current.calculatedAt,
      challengesTotal: current.challenges.length,
      challengesPassed: 0,
      mandatoryTotal: 0,
      mandatoryPassed: 0,
      pendingCorrection: 0,
      xp,
      coins,
    };
  });

  const loading = signal(false);
  const error = signal<unknown>(undefined);
  const recordedQueries: AttemptHistoryQuery[] = [];
  const responseOverride = signal<AttemptHistoryResponse | undefined | null>(null);
  const reloadTrigger = signal(0);
  const reload = vi.fn(() => reloadTrigger.update(n => n + 1));

  beforeEach(async () => {
    vi.useFakeTimers();
    localStorage.removeItem('tpi.view.courses.myAttempts');
    loading.set(false);
    error.set(undefined);
    recordedQueries.length = 0;
    responseOverride.set(null);
    reloadTrigger.set(0);
    reload.mockClear();

    await TestBed.configureTestingModule({
      imports: [CohortAttemptsPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'course-1' }) } },
        {
          provide: CohortGradesService,
          useValue: {
            ownAttemptHistory: (
              queryFn: () => AttemptHistoryQuery | undefined,
            ): {
              hasValue: () => boolean;
              value: Signal<AttemptHistoryResponse | undefined>;
              isLoading: Signal<boolean>;
              error: Signal<unknown>;
              reload: () => void;
            } => {
              const response = computed<AttemptHistoryResponse | undefined>(() => {
                reloadTrigger();
                if (error()) return undefined;
                const q = queryFn();
                if (!q?.courseId) return undefined;
                recordedQueries.push({ ...q });

                const override = responseOverride();
                if (override !== null) return override;

                const attempted = value()
                  .challenges.filter(c => c.attempts.length > 0)
                  .slice()
                  .sort((a, b) => latestAttemptTime(b) - latestAttemptTime(a));

                const search = q.search?.trim().toLowerCase();
                const filtered = attempted.filter(c => {
                  const matchesSearch = !search || (c.title ?? '').toLowerCase().includes(search);
                  const matchesState = !q.state || gradeCellState(c) === q.state;
                  const matchesType = !q.type || c.contentType === q.type;
                  return matchesSearch && matchesState && matchesType;
                });

                const pageSize = q.pageSize || 10;
                let page = q.page;
                let focus: AttemptHistoryFocus | undefined;

                if (q.challengeId) {
                  const idx = filtered.findIndex(c => c.challengeId === q.challengeId);
                  if (idx >= 0) {
                    page = Math.floor(idx / pageSize);
                    focus = { found: true, page, index: idx };
                  } else {
                    focus = { found: false, page: q.page, index: -1 };
                  }
                }

                const totalItems = filtered.length;
                const totalPages = Math.ceil(totalItems / pageSize);
                const start = page * pageSize;
                const data = filtered.slice(start, start + pageSize);

                return {
                  data,
                  pagination: {
                    page,
                    pageSize,
                    totalItems,
                    totalPages,
                  },
                  summary: summary(),
                  focus,
                  success: true,
                  timestamp: new Date().toISOString(),
                };
              });

              return {
                hasValue: (): boolean => !error() && !!response(),
                value: response,
                isLoading: loading,
                error,
                reload,
              };
            },
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortAttemptsPageComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('refreshes the history on its own every 15 seconds, and not before', () => {
    expect(reload).not.toHaveBeenCalled();
    vi.advanceTimersByTime(14_999);
    expect(reload).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('groups the course history by challenge, hides unattempted challenges and paginates', () => {
    const page = fixture.componentInstance;
    expect(page.cohortId()).toBe('course-1');
    expect(page.totalItems()).toBe(15);
    expect(page.data()).toHaveLength(10);
    page.setPage(1);
    fixture.detectChanges();
    expect(page.data().map(item => item.challengeId)).toEqual(['10', '11', '12', '13', '14']);
    page.setSearch('Challenge 14');
    vi.advanceTimersByTime(300);
    fixture.detectChanges();
    expect(page.page()).toBe(0);
    expect(page.totalItems()).toBe(1);
  });

  describe('clear filters beside the funnel', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const clearButton = (): HTMLButtonElement | undefined =>
      [...host().querySelectorAll<HTMLButtonElement>('.filter-group button')].find(button =>
        button.textContent?.trim().startsWith('Limpiar filtros'),
      );

    it('is hidden while no filter is active', () => {
      expect(fixture.componentInstance.filtering()).toBe(false);
      expect(clearButton()).toBeUndefined();
    });

    it('shows up right after the funnel, outside its popover, once a filter is active', () => {
      fixture.componentInstance.setStateFilter('passed');
      fixture.detectChanges();

      const button = clearButton();
      expect(button?.textContent?.trim()).toBe('Limpiar filtros (1)');
      expect(button?.closest('generic-popover')).toBeNull();
      expect(button?.closest('generic-button')?.previousElementSibling?.tagName).toBe(
        'GENERIC-POPOVER',
      );
      expect(button?.closest('.toolbar')).toBe(host().querySelector('.toolbar'));
    });

    it('counts the search together with the state and the type', () => {
      const page = fixture.componentInstance;
      page.setSearch('zzz');
      page.setStateFilter('passed');
      page.setTypeFilter('THEORETICAL');
      fixture.detectChanges();

      expect(clearButton()?.textContent?.trim()).toBe('Limpiar filtros (3)');
    });

    it('clears every filter and hides itself', () => {
      const page = fixture.componentInstance;
      page.setSearch('zzz');
      page.setStateFilter('passed');
      fixture.detectChanges();

      clearButton()?.click();
      fixture.detectChanges();

      expect(page.filtering()).toBe(false);
      expect(page.search()).toBe('');
      expect(page.stateFilter()).toBe('ALL');
      expect(clearButton()).toBeUndefined();
    });

    it('keeps only the close button inside the filters panel', () => {
      fixture.componentInstance.setStateFilter('passed');
      fixture.componentInstance.filtersOpen.set(true);
      fixture.detectChanges();

      const labels = [
        ...document.querySelectorAll<HTMLButtonElement>('.filters-actions button'),
      ].map(button => button.textContent?.trim());
      expect(labels).toEqual(['Cerrar']);
    });
  });

  it('closes the filters without clearing their selection', () => {
    const page = fixture.componentInstance;
    page.setStateFilter('passed');
    page.filtersOpen.set(true);
    fixture.detectChanges();
    const close = [...document.querySelectorAll<HTMLButtonElement>('button')].find(
      button => button.textContent?.trim() === 'Cerrar',
    );
    expect(close).toBeTruthy();
    close?.click();
    fixture.detectChanges();
    expect(page.filtersOpen()).toBe(false);
    expect(page.stateFilter()).toBe('passed');
  });

  it('orders attempted challenges by their latest attempt before paginating', () => {
    const original = value();
    const older = challenge('older');
    const newer = challenge('newer');
    older.attempts[0].startedAt = '2026-10-01T10:00:00Z';
    newer.attempts[0].startedAt = '2026-10-10T10:00:00Z';
    older.attempts.push({
      ...older.attempts[0],
      attemptId: 'latest',
      startedAt: '2026-11-01T10:00:00Z',
    });
    value.set({ ...original, challenges: [challenge('empty', false), newer, older] });
    fixture.detectChanges();

    expect(fixture.componentInstance.data().map(item => item.challengeId)).toEqual([
      'older',
      'newer',
    ]);
    value.set(original);
  });

  it('restores the challenge page when returning from feedback', () => {
    fixture.componentRef.setInput('challengeId', '12');
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(1);
    expect(fixture.componentInstance.data().map(item => item.challengeId)).toContain('12');
  });

  it('gives the kit pager a full-width host instead of a shrinking flex item', () => {
    const root = fixture.nativeElement as HTMLElement;
    const wrapper = root.querySelector<HTMLElement>('.pagination')!;
    const pager = wrapper.querySelector<HTMLElement>('generic-pagination')!;
    expect(getComputedStyle(wrapper).display).toBe('block');
    expect(getComputedStyle(pager).width).toBe('100%');
    expect(getComputedStyle(pager).display).toBe('block');
    const secondPage = pager.querySelector<HTMLButtonElement>('button[aria-label="Página 2"]');
    expect(secondPage).not.toBeNull();
    secondPage!.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.page()).toBe(1);
  });

  it('uses twelve challenge groups in cards mode and resets the page after filtering', () => {
    const page = fixture.componentInstance;
    page.setMode('cards');
    fixture.detectChanges();
    expect(page.data()).toHaveLength(12);
    page.setPage(1);
    fixture.detectChanges();
    page.setSearch('no matching title');
    vi.advanceTimersByTime(300);
    fixture.detectChanges();
    expect(page.page()).toBe(0);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No hay intentos con estos filtros',
    );
  });

  it('distinguishes failed reads from empty history and exposes retry', () => {
    error.set(new Error('offline'));
    fixture.detectChanges();
    expect(fixture.componentInstance.state()).toBe('error');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No pudimos cargar');
  });

  describe('server-side pagination and hardening (Contract & Acceptance Criteria)', () => {
    it('a) sends first request with page=0, page_size=10 (table) / 12 (cards after setMode), no search/state/type/challenge_id', () => {
      const page = fixture.componentInstance;
      expect(recordedQueries.length).toBeGreaterThan(0);
      const first = recordedQueries[0];
      expect(first).toEqual({
        courseId: 'course-1',
        page: 0,
        pageSize: 10,
        search: undefined,
        state: undefined,
        type: undefined,
        challengeId: undefined,
      });

      recordedQueries.length = 0;
      page.setMode('cards');
      fixture.detectChanges();

      expect(recordedQueries[0]).toEqual({
        courseId: 'course-1',
        page: 0,
        pageSize: 12,
        search: undefined,
        state: undefined,
        type: undefined,
        challengeId: undefined,
      });
    });

    it('b) debounces search (~300ms) with page reset to 0 even from page 2, and clears search immediately', () => {
      const page = fixture.componentInstance;
      const originalValue = value();
      value.set({
        ...originalValue,
        challenges: Array.from({ length: 25 }, (_, i) => challenge(String(i))),
      });
      page.setPage(2);
      fixture.detectChanges();
      expect(page.page()).toBe(2);

      recordedQueries.length = 0;
      page.setSearch('Challenge');
      fixture.detectChanges();

      // No new query fired yet; debounce timer is pending
      expect(recordedQueries).toHaveLength(0);

      vi.advanceTimersByTime(200);
      fixture.detectChanges();
      expect(recordedQueries).toHaveLength(0);

      // After 300ms, exactly one request fires with page 0 and search 'Challenge'
      vi.advanceTimersByTime(100);
      fixture.detectChanges();
      expect(recordedQueries).toHaveLength(1);
      expect(recordedQueries[0]?.page).toBe(0);
      expect(recordedQueries[0]?.search).toBe('Challenge');
      expect(page.page()).toBe(0);

      // Clearing search is immediate
      page.setPage(2);
      fixture.detectChanges();

      recordedQueries.length = 0;
      page.setSearch('');
      fixture.detectChanges();
      expect(recordedQueries).toHaveLength(1);
      expect(recordedQueries[0]?.page).toBe(0);
      expect(recordedQueries[0]?.search).toBeUndefined();
      expect(page.page()).toBe(0);
      value.set(originalValue);
    });

    it('c) resets page to 0 and sends filter on state, type, and pageSize(view-mode) changes (omitting ALL)', () => {
      const page = fixture.componentInstance;
      page.setPage(1);
      fixture.detectChanges();
      expect(page.page()).toBe(1);

      // State filter change
      recordedQueries.length = 0;
      page.setStateFilter('failed');
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      expect(recordedQueries[0]?.state).toBe('failed');

      // State reset to ALL (omitted)
      recordedQueries.length = 0;
      page.setStateFilter('ALL');
      fixture.detectChanges();
      expect(recordedQueries[0]?.state).toBeUndefined();

      // Type filter change
      page.setPage(1);
      fixture.detectChanges();
      recordedQueries.length = 0;
      page.setTypeFilter('THEORETICAL');
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      expect(recordedQueries[0]?.type).toBe('THEORETICAL');

      // Type reset to ALL (omitted)
      recordedQueries.length = 0;
      page.setTypeFilter('ALL');
      fixture.detectChanges();
      expect(recordedQueries[0]?.type).toBeUndefined();

      // View-mode change
      page.setPage(1);
      fixture.detectChanges();
      recordedQueries.length = 0;
      page.setMode('cards');
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      expect(recordedQueries[0]?.pageSize).toBe(12);
    });

    it('d) derives pager and filtered count from response.pagination (totalItems/totalPages), not data.length', () => {
      const page = fixture.componentInstance;
      responseOverride.set({
        data: Array.from({ length: 8 }, (_, i) => challenge(`c-${i}`)),
        pagination: { page: 0, pageSize: 10, totalItems: 23, totalPages: 3 },
        summary: summary(),
        success: true,
        timestamp: new Date().toISOString(),
      });
      fixture.detectChanges();

      expect(page.data()).toHaveLength(8);
      expect(page.totalItems()).toBe(23);
      expect(page.totalPages()).toBe(3);

      const root = fixture.nativeElement as HTMLElement;
      const paginationEl = root.querySelector('generic-pagination');
      expect(paginationEl).not.toBeNull();
      const pageButtons = paginationEl?.querySelectorAll('button[aria-label*="Página"]');
      expect(pageButtons?.length).toBeGreaterThanOrEqual(3);
    });

    it('updates page size and resets page when setPageSize is called', () => {
      const page = fixture.componentInstance;
      page.page.set(2);
      page.setPageSize(16);
      fixture.detectChanges();

      expect(page.pageSize()).toBe(16);
      expect(page.page()).toBe(0);
    });

    it('e) reads XP, coins and grade from response.summary and preserves them across page or filter changes', () => {
      const page = fixture.componentInstance;
      const customSummary: AttemptHistorySummary = {
        studentId: 'student',
        finalScore: 88,
        status: 'APPROVED',
        rule: 'AVERAGE_ALL',
        approvalThreshold: 60,
        calculatedAt: null,
        challengesTotal: 12,
        challengesPassed: 7,
        mandatoryTotal: 8,
        mandatoryPassed: 5,
        pendingCorrection: 1,
        xp: 1500,
        coins: 450,
      };

      responseOverride.set({
        data: Array.from({ length: 8 }, (_, i) => challenge(`c-${i}`)),
        pagination: { page: 0, pageSize: 10, totalItems: 12, totalPages: 2 },
        summary: customSummary,
        success: true,
        timestamp: new Date().toISOString(),
      });
      fixture.detectChanges();

      expect(page.totals()).toEqual({ xp: 1500, coins: 450 });
      expect(page.finalLabel()).toContain('88');
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('[data-total="xp"]')?.textContent?.trim()).toBe('1500');
      expect(root.querySelector('[data-total="coins"]')?.textContent?.trim()).toBe('450');

      // Second response on page 1 with different data keeps the same summary totals
      responseOverride.set({
        data: [challenge('c-99')],
        pagination: { page: 1, pageSize: 10, totalItems: 12, totalPages: 2 },
        summary: customSummary,
        success: true,
        timestamp: new Date().toISOString(),
      });
      page.setPage(1);
      fixture.detectChanges();

      expect(page.data()).toHaveLength(1);
      expect(page.totals()).toEqual({ xp: 1500, coins: 450 });
      expect(root.querySelector('[data-total="xp"]')?.textContent?.trim()).toBe('1500');
      expect(root.querySelector('[data-total="coins"]')?.textContent?.trim()).toBe('450');
    });

    it('f) resolves deep link target, requests page with challenge_id, removes challenge_id on follow-up, retries without filters once when not found, or closes quietly', () => {
      const page = fixture.componentInstance;

      // 1. Target on page 1 (since 15 items, 10 per page, '12' is on page 1)
      recordedQueries.length = 0;
      fixture.componentRef.setInput('challengeId', '12');
      fixture.detectChanges();

      expect(recordedQueries[0]?.challengeId).toBe('12');
      expect(page.page()).toBe(1);
      expect(page.selectedId()).toBe('12');

      // Follow-up query does not carry challengeId
      expect(recordedQueries.length).toBe(2);
      expect(recordedQueries[1]?.page).toBe(1);
      expect(recordedQueries[1]?.challengeId).toBeUndefined();

      // 2. Not found with active filters: retries once without filters
      page.setStateFilter('passed');
      fixture.detectChanges();
      recordedQueries.length = 0;
      fixture.componentRef.setInput('challengeId', 'unknown-with-filter');
      fixture.detectChanges();

      // First query had state filter and challengeId
      expect(recordedQueries[0]?.state).toBe('passed');
      expect(recordedQueries[0]?.challengeId).toBe('unknown-with-filter');
      // Retried without filters
      expect(page.stateFilter()).toBe('ALL');
      const queryWithoutFilters = recordedQueries.find(
        q => q.challengeId === 'unknown-with-filter' && !q.state,
      );
      expect(queryWithoutFilters).toBeDefined();
      expect(page.selected()).toBeNull();

      // 3. Not found without filters: closes quietly, no looping
      recordedQueries.length = 0;
      fixture.componentRef.setInput('challengeId', 'unknown-clean');
      fixture.detectChanges();

      expect(page.selected()).toBeNull();
      const queries = recordedQueries.filter(q => q.challengeId === 'unknown-clean');
      expect(queries).toHaveLength(1);
    });

    it('g) steps drawer across page boundaries and disables navigation at global ends', () => {
      const page = fixture.componentInstance;
      // Open last item of page 0 ('9')
      page.open('9');
      fixture.detectChanges();
      expect(page.selectedIndex()).toBe(9);
      expect(page.page()).toBe(0);

      // Next on last row of page 0 loads page 1 and selects its first row ('10')
      page.step(1);
      fixture.detectChanges();
      expect(page.page()).toBe(1);
      expect(page.selectedId()).toBe('10');

      // Previous on first row of page 1 loads page 0 and selects its last row ('9')
      page.step(-1);
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      expect(page.selectedId()).toBe('9');

      // Global first item ('0') has previous disabled
      page.open('0');
      fixture.detectChanges();
      expect(page.canStepPrev()).toBe(false);

      // Global last item ('14' on page 1) has next disabled
      page.setPage(1);
      fixture.detectChanges();
      page.open('14');
      fixture.detectChanges();
      expect(page.canStepNext()).toBe(false);
    });

    it('h) jumps to last valid page on refresh when page vanished, or shows empty state without loop if totalItems=0', () => {
      const page = fixture.componentInstance;
      const originalValue = value();
      value.set({
        ...originalValue,
        challenges: Array.from({ length: 25 }, (_, i) => challenge(String(i))),
      });
      page.setPage(2);
      fixture.detectChanges();
      expect(page.page()).toBe(2);

      // Response with empty data, totalItems 9, totalPages 2
      responseOverride.set({
        data: [],
        pagination: { page: 2, pageSize: 10, totalItems: 9, totalPages: 2 },
        summary: summary(),
        success: true,
        timestamp: new Date().toISOString(),
      });
      fixture.detectChanges();

      // Page jumps to totalPages - 1 = 1
      expect(page.page()).toBe(1);

      // Response with totalItems 0 does not request another page
      responseOverride.set({
        data: [],
        pagination: { page: 1, pageSize: 10, totalItems: 0, totalPages: 0 },
        summary: summary(),
        success: true,
        timestamp: new Date().toISOString(),
      });
      fixture.detectChanges();
      const queryCountAfterZero = recordedQueries.length;
      fixture.detectChanges();

      expect(page.data()).toHaveLength(0);
      expect(page.totalItems()).toBe(0);
      // No further requests triggered by vanished page logic
      expect(recordedQueries.length).toBe(queryCountAfterZero);
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('generic-empty-state')).not.toBeNull();
      value.set(originalValue);
    });

    it('i) manages states: initial loading, refreshing retains previous rows and summary (aria-busy true), empty vs filtered empty, and error with retry', () => {
      const root = fixture.nativeElement as HTMLElement;
      const page = fixture.componentInstance;

      // Refreshing keeps previous rows and summary visible with aria-busy
      expect(page.data()).toHaveLength(10);
      loading.set(true);
      responseOverride.set(undefined);
      fixture.detectChanges();

      expect(page.isRefreshing()).toBe(true);
      expect(page.state()).toBe('ready');
      expect(root.querySelector('section')?.getAttribute('aria-busy')).toBe('true');
      expect(root.querySelectorAll('tbody tr')).toHaveLength(10);
      expect(root.querySelector('.course-summary')).not.toBeNull();

      // Restore
      loading.set(false);
      responseOverride.set(null);
      fixture.detectChanges();
      expect(root.querySelector('section')?.getAttribute('aria-busy')).toBe('false');

      // Filtered empty state with clear filters button
      page.setSearch('no matching string');
      vi.advanceTimersByTime(300);
      fixture.detectChanges();

      expect(page.data()).toHaveLength(0);
      expect(page.filtering()).toBe(true);
      const clearBtn = root.querySelector<HTMLButtonElement>('generic-empty-state button');
      expect(clearBtn).not.toBeNull();
      clearBtn?.click();
      fixture.detectChanges();

      expect(page.page()).toBe(0);
      expect(page.filtering()).toBe(false);
      expect(page.data()).toHaveLength(10);

      // Error state shows role=alert and retry calls reload
      error.set(new Error('Network error'));
      fixture.detectChanges();

      expect(page.state()).toBe('error');
      const errorEl = root.querySelector('app-error-state');
      expect(
        errorEl?.querySelector('[role="alert"]') ?? errorEl?.getAttribute('role'),
      ).toBeTruthy();
      const retryBtn = errorEl?.querySelector<HTMLButtonElement>('button');
      retryBtn?.click();
      expect(reload).toHaveBeenCalled();
    });

    it('hardens drawer pendingSelection against closing or filter changes while page is in flight', () => {
      const page = fixture.componentInstance;
      page.setPage(0);
      fixture.detectChanges();
      page.open('9');
      fixture.detectChanges();
      page.step(1);
      expect(page.pendingSelection()).toBe('first');

      // User closes drawer before response arrives
      page.close();
      expect(page.pendingSelection()).toBeNull();
      expect(page.selectedId()).toBeNull();
      fixture.detectChanges();
      expect(page.selectedId()).toBeNull();

      // Filter change cancels pendingSelection
      page.setPage(0);
      fixture.detectChanges();
      page.open('9');
      fixture.detectChanges();
      page.step(1);
      expect(page.pendingSelection()).toBe('first');
      page.setStateFilter('failed');
      expect(page.pendingSelection()).toBeNull();
    });

    it('hardens race between debounced search and view-mode toggle', () => {
      const page = fixture.componentInstance;
      recordedQueries.length = 0;

      page.setSearch('Challenge');
      page.setMode('cards');
      fixture.detectChanges();

      expect(page.pageSize()).toBe(12);
      expect(page.page()).toBe(0);

      vi.advanceTimersByTime(300);
      fixture.detectChanges();

      const lastQuery = recordedQueries[recordedQueries.length - 1];
      expect(lastQuery?.pageSize).toBe(12);
      expect(lastQuery?.search).toBe('Challenge');
      expect(lastQuery?.page).toBe(0);
    });

    it('hardens accessible focus and polite live status announcement', () => {
      const page = fixture.componentInstance;
      const root = fixture.nativeElement as HTMLElement;

      const liveStatus = root.querySelector('.visually-hidden[role="status"]');
      expect(liveStatus?.textContent).toContain(String(page.totalItems()));

      page.setPage(1);
      fixture.detectChanges();

      const heading = root.querySelector('section#heading, section[tabindex="-1"]');
      expect(document.activeElement).toBe(heading);

      loading.set(true);
      fixture.detectChanges();
      expect(liveStatus?.textContent).toContain(String(page.totalItems()));
    });
  });

  describe('gradebook layout', () => {
    const base = value();
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const rich = (
      id: string,
      changes: Partial<CourseGradeChallenge> = {},
    ): CourseGradeChallenge => ({
      ...challenge(id),
      ...changes,
    });

    afterEach(() => value.set(base));

    const useChallenges = (challenges: CourseGradeChallenge[]): void => {
      value.set({ ...base, challenges });
      fixture.detectChanges();
    };

    it('shows one table row per attempted challenge instead of the attempts themselves', () => {
      expect(root().querySelector('app-student-attempts-table')).not.toBeNull();
      expect(root().querySelectorAll('tbody tr')).toHaveLength(10);
      expect(root().querySelector('section app-cohort-grade-breakdown')).toBeNull();
    });

    it('switches the same challenges to cards with the view toggle', () => {
      fixture.componentInstance.setMode('cards');
      fixture.detectChanges();
      expect(root().querySelector('table')).toBeNull();
      expect(root().querySelectorAll('ul.cards > li')).toHaveLength(12);
    });

    it('keeps the chosen view for the next visit', () => {
      fixture.componentInstance.setMode('cards');
      expect(localStorage.getItem('tpi.view.courses.myAttempts')).toContain('cards');
    });

    it('opens the drawer with only the clicked challenge attempts', () => {
      const page = fixture.componentInstance;
      page.open('3');
      fixture.detectChanges();
      expect(page.selected()?.challengeId).toBe('3');
      expect(root().querySelector('.drawer-counter')?.textContent?.trim()).toBe('Challenge 3');
      expect(page.selectedBreakdown()?.challenges.map(item => item.challengeId)).toEqual(['3']);
    });

    it('opens the drawer when the eye button of a row is pressed', () => {
      root().querySelector<HTMLButtonElement>('button.row-detail[data-challenge="2"]')!.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.selectedId()).toBe('2');
    });

    it('hides the course summary inside the drawer breakdown', () => {
      fixture.componentInstance.open('1');
      fixture.detectChanges();
      expect(document.querySelector('app-cohort-grade-breakdown .summary-banner')).toBeNull();
    });

    it('closes the drawer and forgets the selection', () => {
      const page = fixture.componentInstance;
      page.open('1');
      page.close();
      expect(page.selected()).toBeNull();
      expect(page.selectedBreakdown()).toBeNull();
    });

    it('walks to the next and previous challenge from the drawer', () => {
      const page = fixture.componentInstance;
      page.open('4');
      page.step(1);
      expect(page.selectedId()).toBe('5');
      page.step(-1);
      page.step(-1);
      expect(page.selectedId()).toBe('3');
    });

    it('does not walk past the first or the last challenge', () => {
      const page = fixture.componentInstance;
      page.open('0');
      page.step(-1);
      expect(page.selectedId()).toBe('0');
      page.setPage(1);
      fixture.detectChanges();
      page.open('14');
      page.step(1);
      expect(page.selectedId()).toBe('14');
    });

    it('moves the table to the page of the challenge reached from the drawer', () => {
      const page = fixture.componentInstance;
      page.open('9');
      page.step(1);
      fixture.detectChanges();
      expect(page.page()).toBe(1);
      expect(page.selectedId()).toBe('10');
      page.step(-1);
      fixture.detectChanges();
      expect(page.page()).toBe(0);
      expect(page.selectedId()).toBe('9');
    });

    it('shows the selected challenge name in the drawer navigation', () => {
      fixture.componentInstance.open('2');
      fixture.detectChanges();
      expect(document.body.querySelector('.drawer-counter')?.textContent?.trim()).toBe(
        'Challenge 2',
      );
    });

    it('opens the drawer of the challenge named by the route', () => {
      fixture.componentRef.setInput('challengeId', '6');
      fixture.detectChanges();
      expect(fixture.componentInstance.selected()?.challengeId).toBe('6');
    });

    it('ignores a route challenge that has no attempts', () => {
      fixture.componentRef.setInput('challengeId', 'empty');
      fixture.detectChanges();
      expect(fixture.componentInstance.selected()).toBeNull();
    });

    it('filters the challenges by state', () => {
      useChallenges([
        rich('a', { verdict: 'PASSED', status: 'COMPLETED', countedScore: 90 }),
        rich('b', { verdict: 'FAILED', status: 'FAILED', countedScore: 20 }),
        rich('c'),
      ]);
      const page = fixture.componentInstance;
      page.setStateFilter('failed');
      fixture.detectChanges();
      expect(page.data().map(item => item.challengeId)).toEqual(['b']);
      page.setStateFilter('ALL');
      fixture.detectChanges();
      expect(page.data()).toHaveLength(3);
    });

    it('filters the challenges by type', () => {
      useChallenges([rich('p'), rich('t', { contentType: 'THEORETICAL' })]);
      const page = fixture.componentInstance;
      page.setTypeFilter('THEORETICAL');
      fixture.detectChanges();
      expect(page.data().map(item => item.challengeId)).toEqual(['t']);
      page.setTypeFilter('PRACTICAL');
      fixture.detectChanges();
      expect(page.data().map(item => item.challengeId)).toEqual(['p']);
    });

    it('clears search, state and type filters together', () => {
      const page = fixture.componentInstance;
      page.setSearch('zzz');
      page.setStateFilter('passed');
      page.setTypeFilter('THEORETICAL');
      expect(page.filtering()).toBe(true);
      page.clearFilters();
      fixture.detectChanges();
      expect(page.filtering()).toBe(false);
      expect(page.totalItems()).toBe(15);
    });

    describe('filters and pagination (review #1745)', () => {
      /** Fifteen attempted challenges: 0-3 theoretical and failed, the rest practical and running. */
      const mixed = (): void =>
        useChallenges(
          Array.from({ length: 15 }, (_, index) =>
            index < 4
              ? rich(String(index), {
                  contentType: 'THEORETICAL',
                  verdict: 'FAILED',
                  status: 'FAILED',
                })
              : rich(String(index)),
          ),
        );

      it.each([
        ['state', (page: CohortAttemptsPageComponent): void => page.setStateFilter('failed')],
        ['type', (page: CohortAttemptsPageComponent): void => page.setTypeFilter('THEORETICAL')],
        [
          'search',
          (page: CohortAttemptsPageComponent): void => {
            page.setSearch('Challenge 1');
            vi.advanceTimersByTime(300);
          },
        ],
      ] as const)(
        'goes back to the first page when the %s filter shrinks the list',
        (_f, apply) => {
          mixed();
          const page = fixture.componentInstance;
          page.setPage(1);
          fixture.detectChanges();
          expect(page.page()).toBe(1);

          apply(page);
          fixture.detectChanges();

          expect(page.page()).toBe(0);
          expect(page.data().length).toBeGreaterThan(0);
          expect(root().querySelectorAll('tbody tr').length).toBe(page.data().length);
        },
      );

      it('never leaves the table blank with results on a page that no longer exists', () => {
        mixed();
        const page = fixture.componentInstance;
        page.setPage(1);
        fixture.detectChanges();
        page.setTypeFilter('THEORETICAL');
        fixture.detectChanges();

        expect(page.totalItems()).toBe(4);
        expect(page.data().map(item => item.challengeId)).toEqual(['0', '1', '2', '3']);
        expect(root().querySelector('generic-empty-state')).toBeNull();
      });

      it('goes back to the first page in cards mode too', () => {
        mixed();
        const page = fixture.componentInstance;
        page.setMode('cards');
        page.setPage(1);
        fixture.detectChanges();
        page.setStateFilter('failed');
        fixture.detectChanges();
        expect(page.page()).toBe(0);
        expect(page.data()).toHaveLength(4);
      });

      it('closes the drawer for real when a filter hides the open challenge', () => {
        mixed();
        const page = fixture.componentInstance;
        page.open('7');
        page.setTypeFilter('THEORETICAL');

        expect(page.selectedId()).toBeNull();
        expect(page.selected()).toBeNull();
      });

      it('does not reopen the hidden challenge when the filters are cleared', () => {
        mixed();
        const page = fixture.componentInstance;
        page.open('7');
        page.setStateFilter('failed');
        page.clearFilters();

        expect(page.selected()).toBeNull();
      });

      it('keeps the drawer open when the filter still shows its challenge', () => {
        mixed();
        const page = fixture.componentInstance;
        page.open('2');
        page.setTypeFilter('THEORETICAL');

        expect(page.selected()?.challengeId).toBe('2');
        expect(page.selectedIndex()).toBe(2);
      });

      it('keeps the drawer open while the search still matches it', () => {
        mixed();
        const page = fixture.componentInstance;
        page.open('5');
        page.setSearch('Challenge 5');
        expect(page.selected()?.challengeId).toBe('5');
        page.setSearch('Challenge 9');
        expect(page.selected()).toBeNull();
      });

      it('opens the route challenge even when a filter set earlier hides it', () => {
        mixed();
        const page = fixture.componentInstance;
        page.setTypeFilter('THEORETICAL');
        fixture.detectChanges();
        fixture.componentRef.setInput('challengeId', '8');
        fixture.detectChanges();

        expect(page.selected()?.challengeId).toBe('8');
      });

      it('hides the walk buttons for a challenge the filtered list does not show', () => {
        mixed();
        const page = fixture.componentInstance;
        page.setTypeFilter('THEORETICAL');
        fixture.detectChanges();
        page.selectedId.set('8');
        fixture.detectChanges();

        expect(document.querySelector('[data-nav="next"]')).toBeNull();
      });

      it('shows the walk buttons again for a challenge the list shows', () => {
        mixed();
        const page = fixture.componentInstance;
        page.open('1');
        fixture.detectChanges();

        expect(document.querySelector('[data-nav="next"]')).not.toBeNull();
      });
    });

    it('offers every state and type filter in Spanish', () => {
      const page = fixture.componentInstance;
      expect(page.stateOptions().map(option => option.value)).toEqual([
        'ALL',
        'passed',
        'failed',
        'pendingCorrection',
        'inProgress',
      ]);
      expect(page.typeOptions().map(option => option.label)).toEqual([
        'Todos los tipos',
        'Teórico',
        'Práctico',
      ]);
    });

    it('adds up the experience and coins of the whole course', () => {
      useChallenges([
        rich('a', { xp: 120, coins: 15 }),
        rich('b', { xpReward: 30, xp: 999, coinsReward: 5 }),
        rich('c', { xp: null, coins: null }),
      ]);
      expect(fixture.componentInstance.totals()).toEqual({ xp: 150, coins: 20 });
      expect(root().querySelector('[data-total="xp"]')?.textContent?.trim()).toBe('150');
      expect(root().querySelector('[data-total="coins"]')?.textContent?.trim()).toBe('20');
    });

    it('never subtracts negative rewards from the totals', () => {
      useChallenges([rich('a', { xp: -10, coins: -3 }), rich('b', { xp: 5, coins: 1 })]);
      expect(fixture.componentInstance.totals()).toEqual({ xp: 5, coins: 1 });
    });

    it('shows the course score and status once, above the table', () => {
      value.set({ ...base, challenges: [rich('a')], finalScore: 72, status: 'APPROVED' });
      fixture.detectChanges();
      const summary = root().querySelector('.course-summary')!;
      expect(summary.textContent).toContain('Aprobado');
      expect(summary.querySelector('.final.passed')).not.toBeNull();
      expect(fixture.componentInstance.isClosed()).toBe(true);
    });

    it('treats a course still in progress as open', () => {
      expect(fixture.componentInstance.isClosed()).toBe(false);
      expect(fixture.componentInstance.finalLabel()).toBeNull();
    });

    it('hides the summary while the history fails to load', () => {
      error.set(new Error('offline'));
      fixture.detectChanges();
      expect(root().querySelector('.course-summary')).toBeNull();
    });

    it('shows the plain empty state when the student has no attempts yet', () => {
      useChallenges([rich('x', { attempts: [], attemptsUsed: 0 })]);
      expect(root().textContent).toContain('Todavía no tenés intentos');
    });
  });
});
