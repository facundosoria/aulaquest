import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ResourceInvalidationService } from '../../../../core/realtime/resource-invalidation.service';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import {
  GradebookColumn,
  GradebookPage,
  GradebookPageQuery,
} from '../../data-access/cohort-grades.models';
import { CohortParticipant } from '../../data-access/cohort-participant.models';
import { CohortRosterService } from '../../data-access/cohort-roster.service';
import { CohortDashboardPageComponent } from './cohort-dashboard-page.component';

/**
 * The grades and practical blocks of the summary (module D). They live in their own spec so the
 * big one of the page keeps its reads as they are: here only these two blocks are asked about, and
 * every other read of the page is let through.
 */

const GRADES = 'readCohortGradesSummary';
const PRACTICAL = 'readCohortPracticalSummary';
const practicalUrl = (cohortId: string): string =>
  `/api/practical-challenge/courses/${cohortId}/attempts/summary`;

const wirePractical = (courseId: string): Record<string, unknown> => ({
  course_id: courseId,
  generated_at: '2026-10-31T12:00:00Z',
  status: 'AVAILABLE',
  attempts: { total: 120, submitted: 96, in_progress: 18, late: 9, pending_review: 14 },
  time_to_submit_minutes: { average: 142, median: 130 },
  tutor: { students_using: 31, interactions_total: 540, average_per_attempt: 4.5 },
  challenges: [{ challenge_id: 'c1', title: null, submitted: 30, late: 3, average_score: 72.1 }],
});

const summaryUrl = (cohortId: string): string =>
  `/api/engine-challenge/courses/${cohortId}/grades/summary`;

/** Motor's grades summary of the cohort, as it travels (snake_case). */
const wireSummary = (courseId: string): Record<string, unknown> => ({
  course_id: courseId,
  generated_at: '2026-10-31T10:00:00Z',
  status: 'AVAILABLE',
  rule: 'AVERAGE_MANDATORY',
  approval_threshold: 60,
  students: {
    total: 2,
    approved: 1,
    failed: 0,
    in_progress: 0,
    not_started: 1,
    pending_correction_attempts: 0,
  },
  final_score: {
    average: 80,
    median: 80,
    distribution: { '0-19': 0, '20-39': 0, '40-59': 0, '60-79': 0, '80-100': 1 },
  },
  challenges: [
    {
      challenge_id: 'c1',
      title: 'Quiz 1',
      mandatory: true,
      approval_rate_pct: 100,
      average_attempts: 1,
      avg_resolution_seconds: null,
      late_submissions: 0,
      pending_correction: 0,
      annulled_attempts: 0,
      passed: 1,
      failed: 0,
      submitted: 1,
    },
  ],
});

const snapshot: GradebookPage = {
  columns: [
    {
      challengeId: 'c1',
      title: 'Quiz 1',
      sectionId: 's1',
      sectionName: 'Unit 1',
      mandatory: true,
      approvalThreshold: null,
    },
  ],
  students: [
    { userId: 'ana', fullName: 'Ana', studentNumber: null, groupIds: [] },
    { userId: 'bruno', fullName: 'Bruno', studentNumber: null, groupIds: [] },
  ],
  matrix: {
    courseId: 'cohort-a',
    calculatedAt: '2026-10-31T10:00:00',
    rule: 'AVERAGE_MANDATORY',
    approvalThreshold: 60,
    challenges: [],
    rows: [
      {
        studentId: 'ana',
        finalScore: 80,
        status: 'APPROVED',
        cells: [
          {
            challengeId: 'c1',
            countedScore: 80,
            countedAttemptId: 'a1',
            verdict: 'PASSED',
            status: 'COMPLETED',
            attemptsUsed: 1,
            pendingCorrection: false,
          },
        ],
      },
    ],
  },
  pagination: { page: 0, size: 10, totalElements: 2, totalPages: 1 },
};

describe('CohortDashboardPageComponent · grades and practical blocks', () => {
  let fixture: ComponentFixture<CohortDashboardPageComponent>;
  let http: HttpTestingController;
  let capabilities: WritableSignal<ReadonlySet<string>>;
  let summaryFails = false;
  let watched: { scope: () => unknown; onChange: () => void } | undefined;
  let loadGradebookPage: ReturnType<
    typeof vi.fn<(query: GradebookPageQuery) => Observable<GradebookPage>>
  >;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const grades = (): HTMLElement | null => el().querySelector('app-cohort-grades-summary');
  const practical = (): HTMLElement | null => el().querySelector('app-cohort-practical-summary');
  const summaryLine = (block: HTMLElement | null): string =>
    (block?.querySelector('.tpi-disc-sum')?.textContent ?? '').trim();

  /** Answers every open read of the grades summary, the way the engine does or with a failure. */
  function answerSummaries(): void {
    for (const request of http.match(req => req.url === summaryUrl('cohort-a'))) {
      if (request.cancelled) continue;
      if (summaryFails) {
        request.flush({}, { status: 500, statusText: 'Server Error' });
      } else {
        request.flush(wireSummary('cohort-a'));
      }
    }
  }

  async function settle(): Promise<void> {
    await new Promise(resolve => setTimeout(resolve));
    answerSummaries();
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    fixture.detectChanges();
  }

  /** Lets every read the page makes for other blocks through, and returns the practical one. */
  function practicalRead(): ReturnType<HttpTestingController['expectOne']> {
    return http.expectOne(practicalUrl('cohort-a'));
  }

  beforeEach(async () => {
    capabilities = signal(new Set([GRADES, PRACTICAL]));
    summaryFails = false;
    watched = undefined;
    loadGradebookPage = vi.fn((_query: GradebookPageQuery) => of(snapshot));

    await TestBed.configureTestingModule({
      imports: [CohortDashboardPageComponent],
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            parent: { paramMap: new BehaviorSubject(convertToParamMap({ cohortId: 'cohort-a' })) },
            queryParamMap: new BehaviorSubject(convertToParamMap({})),
          },
        },
        {
          provide: CohortRosterService,
          useValue: { students: (): Observable<CohortParticipant[]> => of([]) },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'cohort-a' }), canViewDashboard: signal(true) },
        },
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => capabilities().has(capability) },
        },
        {
          provide: CohortGradesService,
          useValue: {
            loadGradebookPage,
            pagedRoadmapColumns: (): Observable<GradebookColumn[]> => of(snapshot.columns),
            rosterPage: (): Observable<{ totalElements: number }> => of({ totalElements: 2 }),
          },
        },
        {
          provide: ResourceInvalidationService,
          useValue: {
            watch: (
              _resource: string,
              scope: () => unknown,
              onChange: () => void,
            ): (() => void) => {
              watched = { scope, onChange };
              return () => undefined;
            },
          },
        },
      ],
    }).compileComponents();

    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CohortDashboardPageComponent);
  });

  afterEach(() => {
    // The other blocks read on their own; only the practical read is looked at here.
    http.match(req => !req.url.includes('/practical-challenge/'));
  });

  it('withoutTheCapabilities_neitherBlockIsDrawnNorRead', async () => {
    capabilities.set(new Set());

    fixture.detectChanges();
    await settle();

    expect(grades()).toBeNull();
    expect(practical()).toBeNull();
    expect(loadGradebookPage).not.toHaveBeenCalled();
    http.expectNone(practicalUrl('cohort-a'));
  });

  it('withTheGradesCapability_readsTheEngineSummaryAndOnlyTheFirstPageOfTheGradebook', async () => {
    capabilities.set(new Set([GRADES]));

    fixture.detectChanges();
    await settle();

    expect(loadGradebookPage).toHaveBeenCalledWith({ cohortId: 'cohort-a', page: 0, size: 10 });
    expect(summaryLine(grades())).toBe('Aprobados: 1 de 2 · A corregir: 0');
    http.expectNone(practicalUrl('cohort-a'));
  });

  it('gradesBlock_offersTheHeatmapWithALinkToTheGradebook', async () => {
    capabilities.set(new Set([GRADES]));

    fixture.detectChanges();
    await settle();

    const link = grades()?.querySelector('app-cohort-grades-heatmap a');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-a/grades');
  });

  it('withThePracticalCapability_readsPracticalsAndDrawsTheSummary', async () => {
    capabilities.set(new Set([PRACTICAL]));

    fixture.detectChanges();
    practicalRead().flush(wirePractical('cohort-a'));
    await settle();

    expect(summaryLine(practical())).toBe('Entregados: 96 de 120 · Tardías: 9');
    expect(loadGradebookPage).not.toHaveBeenCalled();
  });

  it('practicalBlock_namesAChallengeWithTheTitleOfTheGradebookWhenPracticalsSendsNone', async () => {
    fixture.detectChanges();
    practicalRead().flush(wirePractical('cohort-a'));
    await settle();

    expect(practical()?.querySelector('tbody')?.textContent).toContain('Quiz 1');
  });

  it('practicalBlock_refused_explainsItAndLeavesTheGradesBlockAlone', async () => {
    fixture.detectChanges();
    practicalRead().flush({}, { status: 403, statusText: 'Forbidden' });
    await settle();

    expect(practical()?.textContent).toContain('No tenés acceso a los prácticos');
    expect(practical()?.querySelector('app-error-state button')).toBeNull();
    expect(summaryLine(grades())).toBe('Aprobados: 1 de 2 · A corregir: 0');
  });

  it('practicalBlock_failsWithAServerError_offersARetryAndLeavesTheGradesBlockAlone', async () => {
    fixture.detectChanges();
    practicalRead().flush({}, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(practical()?.querySelector('app-error-state button')).not.toBeNull();
    expect(summaryLine(grades())).toBe('Aprobados: 1 de 2 · A corregir: 0');
  });

  it('practicalBlock_answerOfAnotherCohort_isNeverDrawn', async () => {
    fixture.detectChanges();
    practicalRead().flush(wirePractical('cohort-b'));
    await settle();

    expect(practical()?.querySelector('generic-stat')).toBeNull();
    expect(practical()?.querySelector('app-error-state')).not.toBeNull();
  });

  it('gradesBlock_readFails_offersARetryThatReadsAgain', async () => {
    summaryFails = true;
    capabilities.set(new Set([GRADES]));

    fixture.detectChanges();
    await settle();
    const retry = grades()?.querySelector<HTMLButtonElement>('app-error-state button');
    expect(retry).not.toBeNull();

    summaryFails = false;
    retry?.click();
    await settle();

    expect(loadGradebookPage).toHaveBeenCalledTimes(2);
    expect(summaryLine(grades())).toBe('Aprobados: 1 de 2 · A corregir: 0');
  });

  it('backgroundReloadFails_keepsTheNumbersOfTheLastGoodRead', async () => {
    fixture.detectChanges();
    practicalRead().flush(wirePractical('cohort-a'));
    await settle();

    summaryFails = true;
    (fixture.componentInstance as unknown as { grades: { reload(): void } }).grades.reload();
    (fixture.componentInstance as unknown as { practical: { reload(): void } }).practical.reload();
    await settle();
    practicalRead().flush({}, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(summaryLine(grades())).toBe('Aprobados: 1 de 2 · A corregir: 0');
    expect(summaryLine(practical())).toBe('Entregados: 96 de 120 · Tardías: 9');
    expect(el().querySelector('app-error-state')).toBeNull();
  });

  it('gradesReloadOnInvalidationAndPracticalStillPolls', async () => {
    fixture.destroy();
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    try {
      fixture = TestBed.createComponent(CohortDashboardPageComponent);
      fixture.detectChanges();
      practicalRead().flush(wirePractical('cohort-a'));
      await settle();
      expect(watched?.scope()).toEqual({ courseId: 'cohort-a' });
      http.match(() => true);

      // The engine says the attempts changed: only the grades are read again.
      watched?.onChange();
      await new Promise(resolve => setTimeout(resolve));
      expect(http.match(req => req.url === summaryUrl('cohort-a')).length).toBe(1);
      http.expectNone(practicalUrl('cohort-a'));

      // The practical summary has no event: it keeps its timer, and the grades do not.
      vi.advanceTimersByTime(60_000);
      await new Promise(resolve => setTimeout(resolve));
      expect(http.match(req => req.url === practicalUrl('cohort-a')).length).toBe(1);
      expect(http.match(req => req.url === summaryUrl('cohort-a')).length).toBe(0);
    } finally {
      vi.useRealTimers();
    }
  });

  it('gradesBlock_losesTheCapability_isHiddenAtOnce', async () => {
    capabilities.set(new Set([GRADES]));
    fixture.detectChanges();
    await settle();
    expect(grades()).not.toBeNull();

    capabilities.set(new Set());
    await settle();

    expect(grades()).toBeNull();
  });
});
