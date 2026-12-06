import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ResourceInvalidationService } from '../../../../core/realtime/resource-invalidation.service';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortParticipant } from '../../data-access/cohort-participant.models';
import { CohortRosterService } from '../../data-access/cohort-roster.service';
import { COHORT_SURVEY_COMMENTS_ENABLED } from '../../data-access/cohort-survey-comments.flag';
import { dayInStudentZone, lastIsoWeeksRange } from '../../data-access/cohort-xp-weeks';
import { CohortDashboardPageComponent } from './cohort-dashboard-page.component';
import { CohortDashboardFiltersState } from './cohort-dashboard-filters.state';
import {
  RecoveryEventsService,
  type RecoveryStreamEvent,
} from '../../../roadmap/data-access/recovery/recovery-events.service';

/** The cohort of the shared context, with the dates the default period comes from. */
interface LoadedCohort {
  id: string;
  startDate?: string;
  endDate?: string;
}

/** A cohort that ended long ago: the last twelve weeks hold none of its days. */
const FINISHED_COHORT: LoadedCohort = {
  id: 'cohort-a',
  startDate: '2025-03-03',
  endDate: '2025-07-15',
};

/** The page as the tests reach its filters, which the template binds. */
interface PageWithFilters {
  filters: CohortDashboardFiltersState;
}

const summaryUrl = (cohortId: string): string => `/api/course/course-cohorts/${cohortId}/summary`;
const progressUrl = (cohortId: string): string =>
  `/api/roadmap/courses/${cohortId}/progress/summary`;
const timelineUrl = (cohortId: string): string => `/api/roadmap/courses/${cohortId}/xp-timeline`;
const communityUrl = (cohortId: string): string => `/api/community/cohorts/${cohortId}/stats`;
const riskUrl = (cohortId: string): string => `/api/backoffice/reports/courses/${cohortId}/teacher`;
const aiUrl = (cohortId: string): string => `/api/llm/courses/${cohortId}/ai-consumption`;
const surveyUrl = (cohortId: string): string => `/api/backoffice/reports/courses/${cohortId}/kpis`;
const commentsUrl = (cohortId: string): string =>
  `/api/course/course-cohorts/${cohortId}/survey/analytics/comments`;

/**
 * Reads of the risk, AI and survey blocks (#1734) and of the survey comments, which most cases
 * here do not look at.
 */
const isRiskAiOrSurveyRead = (url: string): boolean =>
  url.endsWith('/teacher') ||
  url.endsWith('/ai-consumption') ||
  url.endsWith('/kpis') ||
  url.endsWith('/survey/analytics/comments');

/** What each block of another backend needs, the same ones its endpoint asks. */
const BLOCK_CAPABILITIES = [
  'readCohortCommunityStats',
  'readCohortRiskSummary',
  'readCohortAiConsumption',
  'readCohortSurveyKpis',
  'readCohortSurveyComments',
] as const;

const wireRisk = (cohortId: string): Record<string, unknown> => ({
  course_id: cohortId,
  risk_distribution: { GREEN: 30, YELLOW: 7, RED: 3 },
  course_approval_rate: 85,
});

const wireAi = (cohortId: string, from: string, to: string): Record<string, unknown> => ({
  course_cohort_id: cohortId,
  period: { from, to },
  include_non_ai: false,
  estimated: true,
  calls: 120,
  tokens_in: 30000,
  tokens_out: 15000,
  cost_usd: '1.45',
  providers: [
    { provider: 'OPENAI', calls: 120, tokens_in: 30000, tokens_out: 15000, cost_usd: '1.45' },
  ],
});

const wireSurvey = (cohortId: string): Record<string, unknown> => ({
  course_id: cohortId,
  distribution: { 1: 1, 2: 1, 3: 2, 4: 10, 5: 14 },
  responses: 28,
  abstentions: 12,
  satisfied_pct: 85.7,
  detractor_pct: 7.1,
  insufficient_sample: false,
  available_after_course_close: false,
});

const wireSummary = (cohortId: string, validated = 38): Record<string, unknown> => ({
  cohort_id: cohortId,
  cohort_status: 'ACTIVE',
  status: 'OK',
  enrollments: {
    total: 42,
    by_status: { PENDING: 1, VALIDATED: validated, REJECTED: 3 },
    withdrawn: 3,
  },
  invitations: {
    total: 45,
    counts: {},
    expired_count: 1,
    registration_alert_days: 7,
    unfinished_after_alert_days: 1,
  },
  groups: 3,
  professors: 2,
  attendance: { status: 'OK', classes_given: 12, average_percent: 81.5, flagged_students: 4 },
  last_connection_buckets: null,
  generated_at: '2026-10-22T23:00:00Z',
});

const envelope = (data: unknown): Record<string, unknown> => ({
  data,
  success: true,
  timestamp: '2026-10-25T18:00:00Z',
});

const wireProgress = (cohortId: string, average = 820.5): Record<string, unknown> =>
  envelope({
    course_id: cohortId,
    roadmap_id: 'roadmap-1',
    generated_at: '2026-10-25T18:00:00Z',
    status: 'AVAILABLE',
    total_enrolled: 38,
    active_last_7_days: 29,
    xp: { total: 31160, average, median: 790, p10: 200, p90: 1500 },
    nodes: {
      completed_pct_average: 46.3,
      by_status: { completed: 120, enabled: null, blocked: null },
    },
  });

const wireTimeline = (cohortId: string): Record<string, unknown> =>
  envelope({
    course_id: cohortId,
    generated_at: '2026-10-25T18:00:00Z',
    granularity: 'week',
    from: '2026-08-03',
    to: '2026-10-25',
    status: 'AVAILABLE',
    points: [
      { period: '2026-W42', xp_total: 900, active_students: 25 },
      { period: '2026-W43', xp_total: 1200, active_students: 29 },
    ],
  });

const wireCommunity = (cohortId: string, posts = 64, unanswered = 5): Record<string, unknown> => ({
  cohort_id: cohortId,
  status: 'OK',
  generated_at: '2026-10-26T12:00:00Z',
  posts,
  questions_unanswered: unanswered,
  answers_validated_by_teacher: 12,
  open_reports: 1,
  active_participants_7d: 17,
  median_first_response_seconds: 5400,
});

const ROSTER: CohortParticipant[] = [
  {
    id: 'membership-2',
    userId: 'student-2',
    fullName: 'Alan Turing',
    email: 'alan@example.com',
    role: 'STUDENT',
    status: 'ACTIVE',
  },
  {
    id: 'membership-1',
    userId: 'student-1',
    fullName: 'Ada Lovelace',
    email: 'ada@example.com',
    role: 'STUDENT',
    status: 'ACTIVE',
  },
];

const studentXpUrl = (cohortId: string, studentId: string): string =>
  `/api/roadmap/courses/${cohortId}/students/${studentId}/xp-timeline`;
const historyUrl = (cohortId: string): string =>
  `/api/course/course-cohorts/${cohortId}/attendance/history`;
const attendanceSettingsUrl = (cohortId: string): string =>
  `/api/course/course-cohorts/${cohortId}/attendance/settings`;

/** A period of four ISO weeks that ends today: valid whatever day the suite runs. */
const customPeriod = (): { from: string; to: string } => lastIsoWeeksRange(dayInStudentZone(), 4);

const wireStudentTimeline = (from: string, to: string): Record<string, unknown> =>
  envelope({
    generated_at: '2026-10-25T18:00:00Z',
    granularity: 'week',
    from,
    to,
    status: 'AVAILABLE',
    points: [{ period: '2026-W43', xp: 75 }],
  });

/** The cohort has two classes in the period; the student was present in one of them. */
const wireHistory = (day: string, firstMark = 'present'): Record<string, unknown> => ({
  classes: [
    { id: 'c1', course_cohort_id: 'cohort-a', class_date: day, method: 'MANUAL', status: 'CLOSED' },
    { id: 'c2', course_cohort_id: 'cohort-a', class_date: day, method: 'MANUAL', status: 'CLOSED' },
  ],
  students: [
    {
      student_id: 'student-1',
      status_by_class: { c1: firstMark, c2: 'absent' },
      absences: 1,
      flagged: false,
    },
  ],
  summary: { classes_given: 2, flagged_count: 0 },
});

const wireAttendanceSettings = (): Record<string, unknown> => ({
  statuses: [
    {
      id: 'present',
      code: 'PRESENT',
      name: 'Presente',
      letter: 'P',
      color: 'GREEN',
      value: 1,
      system_defined: true,
      active: true,
      sort_order: 0,
    },
    {
      id: 'absent',
      code: 'ABSENT',
      name: 'Ausente',
      letter: 'A',
      color: 'RED',
      value: 0,
      system_defined: true,
      active: true,
      sort_order: 1,
    },
  ],
});

describe('CohortDashboardPageComponent', () => {
  let fixture: ComponentFixture<CohortDashboardPageComponent>;
  let http: HttpTestingController;
  let routeCohort: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let loadedCohort: WritableSignal<LoadedCohort | null>;
  let canView: WritableSignal<boolean>;
  let canReadAttendance: WritableSignal<boolean>;
  /** The capabilities of the blocks of other backends the person holds right now (#1725). */
  let blockCapabilities: WritableSignal<ReadonlySet<string>>;
  let routeQuery: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let rosterRead: (cohortId: string) => Observable<CohortParticipant[]>;
  /** Value of COHORT_SURVEY_COMMENTS_ENABLED for the next page created; on, as outside production. */
  let surveyCommentsSwitch: boolean;
  let emitRoadmapEvent: (type: RecoveryStreamEvent) => void;
  let unsubscribeRoadmapEvents: ReturnType<typeof vi.fn>;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => el().textContent ?? '';
  const communityText = (): string =>
    el().querySelector('app-cohort-community-summary')?.textContent ?? '';

  async function settle(): Promise<void> {
    await new Promise(resolve => setTimeout(resolve));
    TestBed.tick();
    fixture.detectChanges();
  }

  /** Opens the weekly XP section from its title button: the chart is drawn once it is open. */
  async function openXp(): Promise<void> {
    el().querySelector<HTMLButtonElement>('app-cohort-xp-timeline button.toggle')?.click();
    await settle();
  }

  /** The reads of a cohort, in the order the page makes them. */
  function reads(cohortId: string): {
    summary: TestRequest;
    progress: TestRequest;
    xp: TestRequest;
    community: TestRequest;
  } {
    return {
      summary: http.expectOne(req => req.url === summaryUrl(cohortId)),
      progress: http.expectOne(req => req.url === progressUrl(cohortId)),
      xp: http.expectOne(req => req.url === timelineUrl(cohortId)),
      community: http.expectOne(communityUrl(cohortId)),
    };
  }

  /** Answers the risk, AI and survey reads (#1734) and the survey comments of a cohort. */
  function answerRiskAiAndSurvey(cohortId: string): void {
    http.expectOne(riskUrl(cohortId)).flush(wireRisk(cohortId));
    const ai = http.expectOne(req => req.url === aiUrl(cohortId));
    ai.flush(
      wireAi(cohortId, ai.request.params.get('from') ?? '', ai.request.params.get('to') ?? ''),
    );
    http.expectOne(surveyUrl(cohortId)).flush(wireSurvey(cohortId));
    http.expectOne(req => req.url === commentsUrl(cohortId)).flush([]);
  }

  /** Answers the reads of a cohort with good data. */
  function answerAll(cohortId: string): void {
    const { summary, progress, xp, community } = reads(cohortId);
    summary.flush(wireSummary(cohortId));
    progress.flush(wireProgress(cohortId));
    xp.flush(wireTimeline(cohortId));
    community.flush(wireCommunity(cohortId));
    answerRiskAiAndSurvey(cohortId);
  }

  beforeEach(async () => {
    routeCohort = new BehaviorSubject(convertToParamMap({ cohortId: 'cohort-a' }));
    loadedCohort = signal<LoadedCohort | null>({ id: 'cohort-a' });
    canView = signal(true);
    canReadAttendance = signal(true);
    blockCapabilities = signal(new Set(BLOCK_CAPABILITIES));
    // The roster is stubbed so the reads of the blocks stay the only HTTP calls of the page.
    routeQuery = new BehaviorSubject(convertToParamMap({}));
    rosterRead = (): Observable<CohortParticipant[]> => of(ROSTER);
    surveyCommentsSwitch = true;
    emitRoadmapEvent = () => undefined;
    unsubscribeRoadmapEvents = vi.fn();

    await TestBed.configureTestingModule({
      imports: [CohortDashboardPageComponent],
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        {
          provide: ResourceInvalidationService,
          useValue: { watch: (): (() => void) => () => undefined },
        },
        provideRouter([]),
        {
          provide: RecoveryEventsService,
          useValue: {
            subscribe: vi.fn((_courseId: string, listener: (type: RecoveryStreamEvent) => void) => {
              emitRoadmapEvent = listener;
              return unsubscribeRoadmapEvents;
            }),
          },
        },
        {
          provide: ActivatedRoute,
          useValue: { parent: { paramMap: routeCohort }, queryParamMap: routeQuery },
        },
        {
          provide: CohortRosterService,
          useValue: { students: (id: string): Observable<CohortParticipant[]> => rosterRead(id) },
        },
        {
          provide: CohortContextFacade,
          useValue: { cohort: loadedCohort, canViewDashboard: canView },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              (capability === 'readCourseAttendance' && canReadAttendance()) ||
              blockCapabilities().has(capability),
          },
        },
      ],
    })
      // Provided on the page itself, so a case can create a new page with the switch off.
      .overrideComponent(CohortDashboardPageComponent, {
        add: {
          providers: [
            {
              provide: COHORT_SURVEY_COMMENTS_ENABLED,
              useFactory: (): boolean => surveyCommentsSwitch,
            },
          ],
        },
      })
      .compileComponents();

    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CohortDashboardPageComponent);
  });

  afterEach(() => {
    // The risk, AI and survey blocks read on their own; the cases about them answer them first.
    http
      .match(req => isRiskAiOrSurveyRead(req.url))
      .filter(req => !req.cancelled)
      .forEach(req => req.flush(null));
    http.verify();
  });

  it('page_cohortLoadedAndReadable_readsEveryBlockAndDrawsThem', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // THEN
    expect(text()).toContain('Inscripciones validadas');
    expect(text()).toContain('38');
    expect(text()).toContain('Avance promedio');
    expect(text()).toContain('820,5');
    expect(text()).toContain('XP generada por semana');
    expect(el().querySelector('app-cohort-xp-timeline app-dashboard-accessible-chart')).toBeNull();
    await openXp();
    expect(
      el().querySelector('app-cohort-xp-timeline app-dashboard-accessible-chart'),
    ).not.toBeNull();
  });

  it('reloads the XP timeline once for a burst of progress events and unsubscribes on destroy', async () => {
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    vi.useFakeTimers();
    try {
      emitRoadmapEvent('progress_changed');
      emitRoadmapEvent('progress_changed');
      emitRoadmapEvent('progress_changed');
      await vi.advanceTimersByTimeAsync(2000);
      fixture.detectChanges();

      const reload = http.expectOne(req => req.url === timelineUrl('cohort-a'));
      const progressReload = http.expectOne(req => req.url === progressUrl('cohort-a'));
      expect(http.match(req => req.url === timelineUrl('cohort-a')).length).toBe(0);
      expect(http.match(req => req.url === progressUrl('cohort-a')).length).toBe(0);
      reload.flush(wireTimeline('cohort-a'));
      progressReload.flush(wireProgress('cohort-a'));
      fixture.detectChanges();
      fixture.destroy();

      expect(unsubscribeRoadmapEvents).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('page_header_hasTheHelpOfTheSummaryBesideTheTitleAndNotInsideIt', () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    http.match(() => true);

    // THEN: the button is named after the topic and sits next to the heading, never inside it
    const labels = Array.from(
      el().querySelectorAll('.tab-header-title-row app-help-hint button'),
    ).map(button => button.getAttribute('aria-label'));
    expect(labels).toEqual(['Ayuda: Resumen del curso']);
    expect(el().querySelector('h2 app-help-hint')).toBeNull();
  });

  it('page_roadmapReads_useTheCohortAsTheCourseAndAskTheTwelveWeeksInFull', () => {
    // GIVEN / WHEN
    fixture.detectChanges();

    // THEN: never the roadmap id nor the course base, and from/to/granularity always sent
    const { summary, progress, xp } = reads('cohort-a');
    const range = lastIsoWeeksRange(dayInStudentZone());
    expect(xp.request.params.get('granularity')).toBe('week');
    expect(xp.request.params.get('from')).toBe(range.from);
    expect(xp.request.params.get('to')).toBe(range.to);
    expect(progress.request.params.get('group_id')).toBeNull();
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
  });

  it('page_cohortOfTheUrlNotLoadedYet_sendsNothingAndKeepsEveryBlockLoading', () => {
    // GIVEN: the shared context still holds another cohort
    loadedCohort.set({ id: 'cohort-previous' });

    // WHEN
    fixture.detectChanges();

    // THEN
    http.expectNone(() => true);
    expect(el().querySelectorAll('[role="status"]').length).toBe(8);
  });

  it('page_userCannotReadTheSummary_sendsNothing', () => {
    // GIVEN
    canView.set(false);

    // WHEN
    fixture.detectChanges();

    // THEN
    http.expectNone(() => true);
  });

  it('page_cohortChanges_dropsEveryOldNumberAndAsksNothingUntilTheNewCohortIsLoaded', async () => {
    // GIVEN: cohort A is on screen with its numbers
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();
    expect(text()).toContain('820,5');
    expect(communityText()).toContain('Publicaciones: 64 · Preguntas sin responder: 5');

    // WHEN: the URL moves to B while the context still holds A
    routeCohort.next(convertToParamMap({ cohortId: 'cohort-b' }));
    await settle();

    // THEN: nothing of A stays, and nothing is read for B yet
    http.expectNone(() => true);
    expect(text()).not.toContain('Inscripciones validadas');
    expect(text()).not.toContain('820,5');
    expect(communityText()).not.toContain('Publicaciones: 64');
    expect(el().querySelector('app-cohort-xp-timeline app-dashboard-accessible-chart')).toBeNull();

    // WHEN: B finishes loading in the context
    loadedCohort.set({ id: 'cohort-b' });
    fixture.detectChanges();
    const next = reads('cohort-b');
    next.summary.flush(wireSummary('cohort-b', 7));
    next.progress.flush(wireProgress('cohort-b', 111.5));
    next.xp.flush(wireTimeline('cohort-b'));
    next.community.flush(wireCommunity('cohort-b', 23, 2));
    await settle();

    // THEN
    expect(text()).toContain('111,5');
    expect(text()).not.toContain('820,5');
    expect(communityText()).toContain('Publicaciones: 23 · Preguntas sin responder: 2');
    expect(communityText()).not.toContain('Publicaciones: 64');
  });

  it('page_previousCohortStillInFlight_isCancelledAndNeverReplacesTheNewOne', async () => {
    // GIVEN: A is requested, and the user moves to B before A answers
    fixture.detectChanges();
    const late = reads('cohort-a');
    routeCohort.next(convertToParamMap({ cohortId: 'cohort-b' }));
    loadedCohort.set({ id: 'cohort-b' });
    fixture.detectChanges();
    await settle();

    // WHEN: B is answered
    const next = reads('cohort-b');
    next.summary.flush(wireSummary('cohort-b', 7));
    next.progress.flush(wireProgress('cohort-b', 111.5));
    next.xp.flush(wireTimeline('cohort-b'));
    next.community.flush(wireCommunity('cohort-b', 23, 2));
    await settle();

    // THEN
    expect(late.summary.cancelled).toBe(true);
    expect(late.progress.cancelled).toBe(true);
    expect(late.xp.cancelled).toBe(true);
    expect(late.community.cancelled).toBe(true);
    expect(text()).toContain('111,5');
    expect(text()).not.toContain('820,5');
    expect(communityText()).toContain('Publicaciones: 23 · Preguntas sin responder: 2');
    expect(communityText()).not.toContain('Publicaciones: 64');
  });

  it('page_answerNamingAnotherCohort_isNotDrawnAndTheOtherBlocksStayUsable', async () => {
    // GIVEN / WHEN: the Roadmap progress names a cohort different from the one asked
    fixture.detectChanges();
    const { summary, progress, xp } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-x', 999.5));
    xp.flush(wireTimeline('cohort-a'));
    await settle();

    // THEN
    expect(text()).not.toContain('999,5');
    expect(text()).toContain('No pudimos cargar el avance');
    expect(text()).toContain('Inscripciones validadas');
    await openXp();
    expect(
      el().querySelector('app-cohort-xp-timeline app-dashboard-accessible-chart'),
    ).not.toBeNull();
  });

  it('page_coursesForbiddenButRoadmapAnswers_failsOnlyTheCoursesBlock', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    const { summary, progress, xp } = reads('cohort-a');
    summary.flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    await settle();

    // THEN
    expect(text()).toContain('No tenés acceso a este resumen');
    expect(text()).toContain('820,5');
    await openXp();
    expect(
      el().querySelector('app-cohort-xp-timeline app-dashboard-accessible-chart'),
    ).not.toBeNull();
  });

  it('page_roadmapRefusesAProfessorWhoDoesNotOwnTheCohort_failsOnlyTheRoadmapBlocks', async () => {
    // GIVEN / WHEN: Courses lets the professor in, Roadmap answers 403 to both of its reads
    fixture.detectChanges();
    const { summary, progress, xp } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush({ title: 'course.not-owner' }, { status: 403, statusText: 'Forbidden' });
    xp.flush({ title: 'course.not-owner' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    // THEN
    expect(text()).toContain('Inscripciones validadas');
    expect(text()).toContain('No tenés acceso a este avance');
    expect(text()).toContain('No tenés acceso a la XP semanal');
    expect(el().querySelectorAll('app-error-state button').length).toBe(0);
  });

  it('page_roadmapUnavailable_showsRetryAndRetryingReadsOnlyThatBlockAgain', async () => {
    // GIVEN: the weekly XP fails with a 503 and the rest is fine
    fixture.detectChanges();
    const { summary, progress, xp } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush({ title: 'Unavailable' }, { status: 503, statusText: 'Service Unavailable' });
    await settle();
    expect(text()).toContain('No pudimos cargar la XP semanal');

    // WHEN
    el().querySelector<HTMLButtonElement>('app-error-state button')?.click();
    fixture.detectChanges();

    // THEN: only the series is asked again
    http.expectOne(req => req.url === timelineUrl('cohort-a')).flush(wireTimeline('cohort-a'));
    await settle();
    expect(text()).not.toContain('No pudimos cargar la XP semanal');
    await openXp();
    expect(
      el().querySelector('app-cohort-xp-timeline app-dashboard-accessible-chart'),
    ).not.toBeNull();
  });

  it('page_coursesServerError_showsRetryAndRetryReadsAgain', async () => {
    // GIVEN
    fixture.detectChanges();
    const { summary, progress, xp } = reads('cohort-a');
    summary.flush({ title: 'Unavailable' }, { status: 503, statusText: 'Service Unavailable' });
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    await settle();
    expect(text()).toContain('No pudimos cargar el resumen');

    // WHEN
    el().querySelector<HTMLButtonElement>('app-error-state button')?.click();
    fixture.detectChanges();
    http.expectOne(req => req.url === summaryUrl('cohort-a')).flush(wireSummary('cohort-a'));
    await settle();

    // THEN
    expect(text()).toContain('Inscripciones validadas');
    expect(text()).not.toContain('No pudimos cargar el resumen');
  });

  it('page_communityAnswers_drawsItsBlockLastWithTheNumbersOfTheCohort', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // THEN
    const sections = el().querySelector('.sections')?.children;
    expect(sections?.[sections.length - 1]?.tagName.toLowerCase()).toBe(
      'app-cohort-community-summary',
    );
    const block = el().querySelector('app-cohort-community-summary');
    expect(block?.textContent).toContain('Publicaciones: 64 · Preguntas sin responder: 5');
    expect(block?.textContent).toContain('2 h');
  });

  it('page_communityNotProvisioned_isANeutralNoticeAndTheOtherBlocksStayUsable', async () => {
    // GIVEN / WHEN: the community of the cohort was not provisioned yet
    fixture.detectChanges();
    const { summary, progress, xp, community } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await settle();

    // THEN
    const block = el().querySelector('app-cohort-community-summary');
    expect(block?.querySelector('app-error-state')).toBeNull();
    expect(block?.textContent).toContain('La comunidad de este curso todavía no está activa');
    expect(el().querySelectorAll('app-error-state').length).toBe(0);
    expect(text()).toContain('820,5');
  });

  it('page_riskAiAndSurveyAnswer_drawsTheirBlocksWithTheNumbersOfTheCohort', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // THEN
    expect(el().querySelector('app-cohort-risk-summary')?.textContent).toContain('Hay 3 alumno(s)');
    expect(el().querySelector('app-cohort-ai-summary')?.textContent).toContain('$1.45');
    expect(el().querySelector('app-cohort-survey-summary')?.textContent).toContain('28');
  });

  it('page_aiUsage_readsThePeriodOfTheTabWithTutorCallsOnly', () => {
    // GIVEN / WHEN
    fixture.detectChanges();

    // THEN: the same query as the AI consumption section (T07), over the period of the filters
    const range = lastIsoWeeksRange(dayInStudentZone());
    const ai = http.expectOne(req => req.url === aiUrl('cohort-a'));
    expect(ai.request.params.get('from')).toBe(range.from);
    expect(ai.request.params.get('to')).toBe(range.to);
    expect(ai.request.params.get('include_non_ai')).toBe('false');
    ai.flush(wireAi('cohort-a', range.from, range.to));
    // Matched before reading their URLs above, so the other reads are answered by hand.
    http.match(req => !isRiskAiOrSurveyRead(req.url)).forEach(req => req.flush(null));
  });

  it('page_riskForbidden_failsOnlyTheRiskBlockWithoutRetry', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    const { summary, progress, xp, community } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush(wireCommunity('cohort-a'));
    http
      .expectOne(riskUrl('cohort-a'))
      .flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    // THEN
    const risk = el().querySelector('app-cohort-risk-summary');
    expect(risk?.textContent).toContain('No tenés acceso a este panel de riesgo');
    expect(risk?.querySelector('app-error-state button')).toBeNull();
    expect(text()).toContain('Inscripciones validadas');
  });

  it('page_communityForbidden_failsOnlyTheCommunityBlockWithoutRetry', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    const { summary, progress, xp, community } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    // THEN
    expect(text()).toContain('No tenés acceso a la actividad de la comunidad');
    expect(text()).toContain('Inscripciones validadas');
    expect(el().querySelectorAll('app-error-state button').length).toBe(0);
  });

  it('page_communityAnswerNamingAnotherCohort_failsOnlyTheCommunityBlockWithoutItsNumbers', async () => {
    // GIVEN / WHEN: Community answers the numbers of a cohort different from the one asked
    fixture.detectChanges();
    const { summary, progress, xp, community } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush(wireCommunity('cohort-x', 999, 77));
    await settle();

    // THEN
    expect(communityText()).toContain('No pudimos cargar la actividad de la comunidad');
    expect(text()).not.toContain('999');
    expect(text()).not.toContain('77');
    expect(el().querySelector('app-cohort-community-summary generic-stat')).toBeNull();
    expect(text()).toContain('Inscripciones validadas');
    expect(text()).toContain('820,5');
    expect(el().querySelectorAll('app-error-state').length).toBe(1);
  });

  it('page_communityUnavailable_retryReadsOnlyTheCommunityAgain', async () => {
    // GIVEN
    fixture.detectChanges();
    const { summary, progress, xp, community } = reads('cohort-a');
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush({ title: 'Unavailable' }, { status: 503, statusText: 'Service Unavailable' });
    await settle();
    expect(text()).toContain('No pudimos cargar la actividad de la comunidad');

    // WHEN
    el()
      .querySelector<HTMLButtonElement>('app-cohort-community-summary app-error-state button')
      ?.click();
    fixture.detectChanges();

    // THEN
    http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
    await settle();
    expect(text()).not.toContain('No pudimos cargar la actividad de la comunidad');
  });

  it('page_noFilters_asksBothSummariesForThePeriodTheToolbarShows', () => {
    // GIVEN / WHEN: the plain tab, whose toolbar says it shows the last twelve weeks
    fixture.detectChanges();

    // THEN: Courses and Roadmap get that same period, so "of the period" is true on screen
    const { summary, progress, xp, community } = reads('cohort-a');
    const range = lastIsoWeeksRange(dayInStudentZone());
    for (const request of [summary, progress]) {
      expect(request.request.params.get('from')).toBe(range.from);
      expect(request.request.params.get('to')).toBe(range.to);
    }
    // Community has no period: its figures are of the moment
    expect(community.request.params.keys()).toEqual([]);
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush(wireCommunity('cohort-a'));
  });

  it('page_cohortFinishedLongAgo_opensOnItsWholeCourseInEveryRead', () => {
    // GIVEN
    loadedCohort.set(FINISHED_COHORT);

    // WHEN
    fixture.detectChanges();

    // THEN: summaries, weekly XP and AI usage ask the days of the cohort, not the last 12 weeks
    const { summary, progress, xp, community } = reads('cohort-a');
    const ai = http.expectOne(req => req.url === aiUrl('cohort-a'));
    for (const request of [summary, progress, xp, ai]) {
      expect(request.request.params.get('from')).toBe('2025-03-03');
      expect(request.request.params.get('to')).toBe('2025-07-15');
    }
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush(wireCommunity('cohort-a'));
    ai.flush(wireAi('cohort-a', '2025-03-03', '2025-07-15'));
  });

  it('page_cohortDatesArriveWithTheCohort_noReadEverAsksAProvisionalPeriod', () => {
    // GIVEN: the shared context still holds another cohort, so nothing may be read yet
    loadedCohort.set({ id: 'cohort-previous' });
    fixture.detectChanges();
    http.expectNone(() => true);

    // WHEN: the cohort of the URL arrives with its dates
    loadedCohort.set(FINISHED_COHORT);
    fixture.detectChanges();

    // THEN: the first read of every block already carries the period of the cohort
    const withPeriod = http.match(req => req.params.has('from'));
    expect(withPeriod.length).toBeGreaterThanOrEqual(4);
    for (const request of withPeriod) {
      expect(request.request.params.get('from')).toBe('2025-03-03');
      expect(request.request.params.get('to')).toBe('2025-07-15');
    }
    http.match(() => true);
  });

  it('page_cohortDefaultPeriod_isNotWrittenInTheUrl', async () => {
    // GIVEN
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    loadedCohort.set(FINISHED_COHORT);
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // WHEN: the toolbar hands the same default back with a student
    (fixture.componentInstance as unknown as PageWithFilters).filters.change({
      studentId: 'student-1',
      from: '2025-03-03',
      to: '2025-07-15',
    });

    // THEN: only the student reaches the URL
    expect(navigate.mock.calls[0][1]?.queryParams).toEqual({
      student: 'student-1',
      from: null,
      to: null,
    });
    http.match(() => true);
  });

  it('page_periodInTheUrl_reachesBothSummariesAndTheWeeklyXp', () => {
    // GIVEN
    const period = customPeriod();
    routeQuery.next(convertToParamMap(period));

    // WHEN
    fixture.detectChanges();

    // THEN
    const { summary, progress, xp, community } = reads('cohort-a');
    for (const request of [summary, progress, xp]) {
      expect(request.request.params.get('from')).toBe(period.from);
      expect(request.request.params.get('to')).toBe(period.to);
    }
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush(wireCommunity('cohort-a'));
  });

  it('page_periodChanges_readsBothSummariesAgainWithTheNewPeriod', async () => {
    // GIVEN: the cohort is on screen with the default period
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();
    const period = customPeriod();

    // WHEN: the toolbar writes a valid period in the URL
    routeQuery.next(convertToParamMap(period));
    await settle();

    // THEN: both summaries are read again with it; the community is not
    const summary = http.expectOne(req => req.url === summaryUrl('cohort-a'));
    const progress = http.expectOne(req => req.url === progressUrl('cohort-a'));
    expect(summary.request.params.get('from')).toBe(period.from);
    expect(progress.request.params.get('to')).toBe(period.to);
    http.expectNone(communityUrl('cohort-a'));
    summary.flush({ ...wireSummary('cohort-a'), ...period });
    progress.flush(wireProgress('cohort-a'));
    http.expectOne(req => req.url === timelineUrl('cohort-a')).flush(wireTimeline('cohort-a'));
    http
      .match(req => req.url === aiUrl('cohort-a'))
      .forEach(req => req.flush(wireAi('cohort-a', period.from, period.to)));
    await settle();
    expect(text()).toContain('Cuenta solo las clases del');
  });

  it('page_invalidPeriodInTheUrl_asksTheSummariesForTheDefaultPeriodInstead', () => {
    // GIVEN: a link with the start after the end
    const { from, to } = customPeriod();
    routeQuery.next(convertToParamMap({ from: to, to: from }));

    // WHEN
    fixture.detectChanges();

    // THEN: a bad link never reaches Courses or Roadmap as a bad request (Roadmap answers 400)
    const { summary, progress, xp, community } = reads('cohort-a');
    const range = lastIsoWeeksRange(dayInStudentZone());
    expect(summary.request.params.get('from')).toBe(range.from);
    expect(progress.request.params.get('from')).toBe(range.from);
    expect(progress.request.params.get('to')).toBe(range.to);
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    xp.flush(wireTimeline('cohort-a'));
    community.flush(wireCommunity('cohort-a'));
  });

  it('page_noStudent_showsTheFiltersAndSaysWhichBlocksDoNotDependOnThePeriod', async () => {
    // GIVEN / WHEN
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // THEN: the plain tab reads the cohort as before, with the filters on their defaults
    const options = Array.from(
      el().querySelectorAll<HTMLOptionElement>('app-cohort-dashboard-filters select option'),
    ).map(option => option.textContent?.trim());
    expect(options).toEqual(['Todo el curso', 'Ada Lovelace', 'Alan Turing']);
    expect(text()).toContain(
      'Matrícula, asistencia del curso y avance son de todo el curso. ' +
        'Cada bloque aclara qué cifras son del período y cuáles son del momento.',
    );
    expect(text()).not.toContain('no dependen del período elegido');
    expect(el().querySelector('app-cohort-student-attendance')).toBeNull();
  });

  it('page_studentAndPeriodInTheUrl_readsThePersonalSeriesAndAttendanceAndKeepsTheCohortBlocks', async () => {
    // GIVEN
    const period = customPeriod();
    routeQuery.next(convertToParamMap({ student: 'student-1', ...period }));

    // WHEN
    fixture.detectChanges();
    await settle();

    // THEN: Courses and Roadmap summaries are still the cohort ones, of the same period; the
    // series is the student's
    const summary = http.expectOne(req => req.url === summaryUrl('cohort-a'));
    const progress = http.expectOne(req => req.url === progressUrl('cohort-a'));
    expect(summary.request.params.get('from')).toBe(period.from);
    expect(progress.request.params.get('to')).toBe(period.to);
    expect(summary.request.url).not.toContain('student-1');
    expect(progress.request.params.has('student')).toBe(false);
    summary.flush(wireSummary('cohort-a'));
    progress.flush(wireProgress('cohort-a'));
    http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
    http.expectNone(req => req.url === timelineUrl('cohort-a'));
    const xp = http.expectOne(req => req.url === studentXpUrl('cohort-a', 'student-1'));
    expect(xp.request.params.get('from')).toBe(period.from);
    expect(xp.request.params.get('to')).toBe(period.to);
    xp.flush(wireStudentTimeline(period.from, period.to));
    http.expectOne(historyUrl('cohort-a')).flush(wireHistory(period.to));
    await settle();
    http.expectOne(attendanceSettingsUrl('cohort-a')).flush(wireAttendanceSettings());
    await settle();

    expect(text()).toContain('Asistencia de Ada Lovelace');
    expect(text()).toContain('Presente en 1 de 2 clases');
    expect(text()).toContain('XP generada por semana: Ada Lovelace');
    expect(text()).toContain(
      'Matrícula, asistencia del curso y avance siguen siendo de todo el curso, no de Ada Lovelace.',
    );
    expect(text()).toContain('Inscripciones validadas');
    const link = el().querySelector<HTMLAnchorElement>('a.progress-link');
    expect(link?.getAttribute('href')).toContain('/courses/cohort-a/students/student-1/progress');
  });

  it('page_studentPicked_writesItInTheUrlWithoutTheDefaultPeriod', async () => {
    // GIVEN
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // WHEN
    const select = el().querySelector<HTMLSelectElement>('app-cohort-dashboard-filters select')!;
    select.value = 'student-1';
    select.dispatchEvent(new Event('change'));

    // THEN
    const [commands, extras] = navigate.mock.calls[0];
    expect(commands).toEqual([]);
    expect(extras?.queryParams).toEqual({ student: 'student-1', from: null, to: null });
    expect(extras?.queryParamsHandling).toBe('merge');
    expect(extras?.replaceUrl).toBe(true);
  });

  it('page_invalidPeriod_readsNothingNewAndWarnsTheNumbersAreOld', async () => {
    // GIVEN: the cohort is on screen
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();
    const { from, to } = customPeriod();

    // WHEN: the start is moved after the end
    (fixture.componentInstance as unknown as PageWithFilters).filters.change({
      studentId: '',
      from: to,
      to: from,
    });
    fixture.detectChanges();
    await settle();

    // THEN
    http.expectNone(() => true);
    expect(navigate).not.toHaveBeenCalled();
    expect(text()).toContain('No actualizamos el resumen');
    expect(text()).toContain('La fecha de inicio tiene que ser anterior o igual a la de fin.');
    expect(text()).toContain('XP generada por semana');
  });

  it('page_rosterFails_keepsTheCohortUsableAndOffersARetry', async () => {
    // GIVEN
    rosterRead = (): Observable<CohortParticipant[]> =>
      throwError(() => new HttpErrorResponse({ status: 503, statusText: 'Unavailable' }));

    // WHEN
    fixture.detectChanges();
    answerAll('cohort-a');
    await settle();

    // THEN
    expect(text()).toContain('No pudimos cargar los alumnos');
    expect(text()).toContain('Inscripciones validadas');
  });
  /** Opens the tab on a student and a period from the URL, with the roster already read. */
  async function openOnStudent(period: { from: string; to: string }): Promise<void> {
    routeQuery.next(convertToParamMap({ student: 'student-1', ...period }));
    fixture.detectChanges();
    await settle();
  }

  it('page_studentInsideAnOrganization_linksToTheProgressAndBackWithinTheSameOrganization', async () => {
    // GIVEN: the tab is open under the namespace of an organization
    const router = TestBed.inject(Router);
    router.resetConfig([{ path: '**', children: [] }]);
    await router.navigateByUrl('/o/acme/courses/cohort-a/dashboard');

    // WHEN
    await openOnStudent(customPeriod());
    http.match(() => true);

    // THEN: neither the progress nor the way back leave /o/acme
    const link = el().querySelector<HTMLAnchorElement>('a.progress-link');
    expect(link?.getAttribute('href')).toBe(
      '/o/acme/courses/cohort-a/students/student-1/progress' +
        '?returnTo=%2Fo%2Facme%2Fcourses%2Fcohort-a%2Fdashboard',
    );
  });

  it('page_studentChosenByAMemberWithoutAttendancePermission_readsNoAttendanceAndKeepsTheXp', async () => {
    // GIVEN: an ADMIN, whose pack has no course.attendances.read (Courses answers 403)
    canReadAttendance.set(false);
    const period = customPeriod();

    // WHEN
    await openOnStudent(period);

    // THEN: the personal series is read, the attendance history never is
    http.expectOne(req => req.url === summaryUrl('cohort-a')).flush(wireSummary('cohort-a'));
    http.expectOne(req => req.url === progressUrl('cohort-a')).flush(wireProgress('cohort-a'));
    http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
    http.expectOne(req => req.url === studentXpUrl('cohort-a', 'student-1'));
    http.expectNone(historyUrl('cohort-a'));
    await settle();
    expect(el().querySelector('app-cohort-student-attendance')).toBeNull();
    expect(text()).toContain('XP generada por semana: Ada Lovelace');
    expect(el().querySelector('a.progress-link')).not.toBeNull();
  });

  it('page_studentOfTheLinkNotInTheRoster_dropsItFromTheUrlAndSaysSo', async () => {
    // GIVEN
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    routeQuery.next(convertToParamMap({ student: 'someone-else' }));

    // WHEN: the roster answers without that student
    fixture.detectChanges();
    await settle();
    answerAll('cohort-a');
    await settle();

    // THEN: the id leaves the URL without a history entry, and the person is told why
    const [, extras] = navigate.mock.calls[0];
    expect(extras?.queryParams).toEqual({ student: null });
    expect(extras?.queryParamsHandling).toBe('merge');
    expect(extras?.replaceUrl).toBe(true);
    expect(text()).toContain('El alumno del enlace no está en este curso');
  });

  it('page_rosterFailsWithAStudentInTheLink_keepsTheLinkAsItIs', async () => {
    // GIVEN
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    rosterRead = (): Observable<CohortParticipant[]> =>
      throwError(() => new HttpErrorResponse({ status: 503, statusText: 'Unavailable' }));
    routeQuery.next(convertToParamMap({ student: 'student-1' }));

    // WHEN
    fixture.detectChanges();
    await settle();
    answerAll('cohort-a');
    await settle();

    // THEN: a roster that could not answer cannot say the student is not there
    expect(navigate).not.toHaveBeenCalled();
    expect(text()).not.toContain('El alumno del enlace no está en este curso');
    expect(text()).toContain('No pudimos cargar los alumnos');
  });

  it('page_noClassCountsInThePeriod_neverReadsTheAttendanceSettings', async () => {
    // GIVEN: the only classes of the cohort are before the period
    const period = customPeriod();
    await openOnStudent(period);

    // WHEN
    http.expectOne(req => req.url === summaryUrl('cohort-a')).flush(wireSummary('cohort-a'));
    http.expectOne(req => req.url === progressUrl('cohort-a')).flush(wireProgress('cohort-a'));
    http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
    http
      .expectOne(req => req.url === studentXpUrl('cohort-a', 'student-1'))
      .flush(wireStudentTimeline(period.from, period.to));
    http.expectOne(historyUrl('cohort-a')).flush(wireHistory('2020-01-06'));
    await settle();

    // THEN: Courses creates the default settings on that read, so it is not made
    http.expectNone(attendanceSettingsUrl('cohort-a'));
    expect(text()).toContain('Sin clases en el período');
  });

  it('page_attendanceSettingsForbidden_showsTheAttendanceBlockAsForbidden', async () => {
    // GIVEN
    const period = customPeriod();
    await openOnStudent(period);
    http.expectOne(req => req.url === summaryUrl('cohort-a')).flush(wireSummary('cohort-a'));
    http.expectOne(req => req.url === progressUrl('cohort-a')).flush(wireProgress('cohort-a'));
    http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
    http
      .expectOne(req => req.url === studentXpUrl('cohort-a', 'student-1'))
      .flush(wireStudentTimeline(period.from, period.to));
    http.expectOne(historyUrl('cohort-a')).flush(wireHistory(period.to));
    await settle();

    // WHEN
    http
      .expectOne(attendanceSettingsUrl('cohort-a'))
      .flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    // THEN: only that block fails, and there is nothing to retry in it
    expect(text()).toContain('No tenés acceso a la asistencia del alumno');
    expect(el().querySelector('app-cohort-student-attendance app-error-state button')).toBeNull();
    expect(text()).toContain('XP generada por semana: Ada Lovelace');
  });

  it('page_cohortChangesWithAStudentChosen_readsTheStudentInTheNewCohortAndDropsTheOldNumbers', async () => {
    // GIVEN: Ada is on screen in cohort A, present in 1 of 2 classes
    const period = customPeriod();
    await openOnStudent(period);
    http.expectOne(req => req.url === summaryUrl('cohort-a')).flush(wireSummary('cohort-a'));
    http.expectOne(req => req.url === progressUrl('cohort-a')).flush(wireProgress('cohort-a'));
    http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
    http
      .expectOne(req => req.url === studentXpUrl('cohort-a', 'student-1'))
      .flush(wireStudentTimeline(period.from, period.to));
    http.expectOne(historyUrl('cohort-a')).flush(wireHistory(period.to));
    await settle();
    http.expectOne(attendanceSettingsUrl('cohort-a')).flush(wireAttendanceSettings());
    await settle();
    expect(text()).toContain('Presente en 1 de 2 clases');

    // WHEN: the URL moves to B, which is loaded afterwards
    routeCohort.next(convertToParamMap({ cohortId: 'cohort-b' }));
    await settle();
    expect(text()).not.toContain('Presente en 1 de 2 clases');
    loadedCohort.set({ id: 'cohort-b' });
    fixture.detectChanges();
    await settle();

    // THEN: the same student is read in B, with the same period
    http.expectOne(req => req.url === summaryUrl('cohort-b')).flush(wireSummary('cohort-b'));
    http.expectOne(req => req.url === progressUrl('cohort-b')).flush(wireProgress('cohort-b'));
    http.expectOne(communityUrl('cohort-b')).flush(wireCommunity('cohort-b'));
    const xp = http.expectOne(req => req.url === studentXpUrl('cohort-b', 'student-1'));
    expect(xp.request.params.get('from')).toBe(period.from);
    xp.flush(wireStudentTimeline(period.from, period.to));
    http.expectOne(historyUrl('cohort-b')).flush(wireHistory(period.to, 'absent'));
    await settle();
    http.expectOne(attendanceSettingsUrl('cohort-b')).flush(wireAttendanceSettings());
    await settle();
    expect(text()).toContain('Presente en 0 de 2 clases');
    expect(text()).not.toContain('Presente en 1 de 2 clases');
  });

  // #1725: each of these blocks belongs to a backend that asks its own permission, so the page
  // neither reads nor offers it to someone who would only get a 403.
  describe('blocks of other backends', () => {
    const BLOCKS = [
      ['readCohortCommunityStats', 'app-cohort-community-summary', communityUrl],
      ['readCohortRiskSummary', 'app-cohort-risk-summary', riskUrl],
      ['readCohortAiConsumption', 'app-cohort-ai-summary', aiUrl],
      ['readCohortSurveyKpis', 'app-cohort-survey-summary', surveyUrl],
      ['readCohortSurveyComments', 'app-cohort-survey-comments', commentsUrl],
    ] as const;

    // The cases below look at what was and was not asked for, not at the answers.
    afterEach(() => {
      http.match(() => true);
    });

    const without = (capability: string): ReadonlySet<string> =>
      new Set(BLOCK_CAPABILITIES.filter(candidate => candidate !== capability));

    for (const [capability, selector, urlOf] of BLOCKS) {
      it(`page_withoutTheCapabilityOf_${selector}_sendsNoRequestAndHidesTheBlock`, async () => {
        // GIVEN: the person holds every capability but one
        blockCapabilities.set(without(capability));

        // WHEN
        fixture.detectChanges();
        await settle();

        // THEN: no request for that block, and no block; the others are untouched
        http.expectNone(req => req.url === urlOf('cohort-a'));
        expect(el().querySelector(selector)).toBeNull();
        expect(el().querySelector('app-cohort-courses-summary')).not.toBeNull();
        for (const [other, otherSelector] of BLOCKS) {
          if (other !== capability) {
            expect(el().querySelector(otherSelector)).not.toBeNull();
          }
        }
      });

      it(`page_withTheCapabilityOf_${selector}_readsAndDrawsTheBlock`, async () => {
        // GIVEN / WHEN
        fixture.detectChanges();
        await settle();

        // THEN
        expect(http.match(req => req.url === urlOf('cohort-a')).length).toBe(1);
        expect(el().querySelector(selector)).not.toBeNull();
      });
    }

    it('page_noCapabilityAtAll_readsOnlyTheBlocksOfItsOwnBackends', async () => {
      // GIVEN: a member who may read the summary, but none of the other backends' numbers
      blockCapabilities.set(new Set());

      // WHEN
      fixture.detectChanges();
      await settle();

      // THEN
      for (const [, selector, urlOf] of BLOCKS) {
        http.expectNone(req => req.url === urlOf('cohort-a'));
        expect(el().querySelector(selector)).toBeNull();
      }
      http.expectOne(req => req.url === summaryUrl('cohort-a'));
      http.expectOne(req => req.url === progressUrl('cohort-a'));
    });

    it('page_capabilityGrantedWhenTheSnapshotIsReady_startsReadingTheCommunityAndDrawsIt', async () => {
      // GIVEN: the community block is not offered yet
      blockCapabilities.set(without('readCohortCommunityStats'));
      fixture.detectChanges();
      await settle();
      http.expectNone(communityUrl('cohort-a'));

      // WHEN: the snapshot arrives and grants it
      blockCapabilities.set(new Set(BLOCK_CAPABILITIES));
      fixture.detectChanges();
      await settle();

      // THEN
      http.expectOne(communityUrl('cohort-a')).flush(wireCommunity('cohort-a'));
      await settle();
      expect(communityText()).toContain('Publicaciones: 64');
    });

    it('page_capabilityDeniedWhenTheSnapshotIsReady_dropsTheBlockAndItsNumbers', async () => {
      // GIVEN: the role fallback let the block in while the snapshot was loading
      fixture.detectChanges();
      answerAll('cohort-a');
      await settle();
      expect(communityText()).toContain('Publicaciones: 64');
      expect(el().querySelector('app-cohort-survey-summary')).not.toBeNull();

      // WHEN: the ready snapshot denies the community and the survey
      blockCapabilities.set(
        new Set(['readCohortRiskSummary', 'readCohortAiConsumption'] as readonly string[]),
      );
      fixture.detectChanges();
      await settle();

      // THEN: both blocks are gone with their numbers, and nothing is read for them again
      expect(el().querySelector('app-cohort-community-summary')).toBeNull();
      expect(el().querySelector('app-cohort-survey-summary')).toBeNull();
      expect(text()).not.toContain('Publicaciones: 64');
      http.expectNone(req => req.url === communityUrl('cohort-a'));
      http.expectNone(req => req.url === surveyUrl('cohort-a'));
      expect(el().querySelector('app-cohort-risk-summary')).not.toBeNull();
    });
  });

  // #14217: the anonymous free-text comments of the survey, read one page at a time from Courses.
  describe('survey comments', () => {
    const comment = (text: string): Record<string, unknown> => ({
      answer_id: `answer-${text}`,
      question_text: '¿Qué mejorarías del curso?',
      text_value: text,
    });
    const fullPage = (prefix: string): Record<string, unknown>[] =>
      Array.from({ length: 20 }, (_, index) => comment(`${prefix} ${index + 1}`));
    const commentsText = (): string =>
      el().querySelector('app-cohort-survey-comments')?.textContent ?? '';
    const commentsRead = (cohortId: string): TestRequest =>
      http.expectOne(req => req.url === commentsUrl(cohortId));
    const showMore = (): void =>
      el().querySelector<HTMLButtonElement>('app-cohort-survey-comments .more button')?.click();

    /** Opens the page and answers everything but the comments of cohort A. */
    async function openWithoutComments(): Promise<void> {
      fixture.detectChanges();
      const { summary, progress, xp, community } = reads('cohort-a');
      summary.flush(wireSummary('cohort-a'));
      progress.flush(wireProgress('cohort-a'));
      xp.flush(wireTimeline('cohort-a'));
      community.flush(wireCommunity('cohort-a'));
      await settle();
    }

    it('page_withoutTheCommentsCapability_asksNothingAndDrawsNoBlock', async () => {
      // GIVEN
      blockCapabilities.set(
        new Set(BLOCK_CAPABILITIES.filter(capability => capability !== 'readCohortSurveyComments')),
      );

      // WHEN
      await openWithoutComments();

      // THEN
      http.expectNone(req => req.url === commentsUrl('cohort-a'));
      expect(el().querySelector('app-cohort-survey-comments')).toBeNull();
    });

    it('page_switchedOff_asksNothingAndDrawsNoBlockEvenWithTheCapability', async () => {
      // GIVEN: the switch of production, off until Courses stops ordering by date (tpi-course#287)
      fixture.destroy();
      surveyCommentsSwitch = false;
      fixture = TestBed.createComponent(CohortDashboardPageComponent);

      // WHEN
      await openWithoutComments();

      // THEN
      http.expectNone(req => req.url === commentsUrl('cohort-a'));
      expect(el().querySelector('app-cohort-survey-comments')).toBeNull();
    });

    it('page_withTheCapability_asksTheFirstPageOfTwentyAndDrawsItBelowTheSurvey', async () => {
      // GIVEN
      await openWithoutComments();

      // WHEN
      const first = commentsRead('cohort-a');
      first.flush([comment('Más ejercicios'), comment('  ')]);
      await settle();

      // THEN
      expect(first.request.params.get('page')).toBe('0');
      expect(first.request.params.get('size')).toBe('20');
      expect(first.request.params.has('questionId')).toBe(false);
      expect(commentsText()).toContain('Más ejercicios');
      expect(commentsText()).toContain('¿Qué mejorarías del curso?');
      expect(el().querySelectorAll('app-cohort-survey-comments li').length).toBe(1);
      const survey = el().querySelector('app-cohort-survey-summary');
      expect(survey?.nextElementSibling?.tagName.toLowerCase()).toBe('app-cohort-survey-comments');
    });

    it('page_showMore_asksTheNextPageAndAppendsIt', async () => {
      // GIVEN: a full first page
      await openWithoutComments();
      commentsRead('cohort-a').flush(fullPage('Primera'));
      await settle();

      // WHEN
      showMore();
      await settle();
      const second = commentsRead('cohort-a');
      second.flush([comment('Segunda 1')]);
      await settle();

      // THEN: both pages on screen, and no more to ask
      expect(second.request.params.get('page')).toBe('1');
      expect(el().querySelectorAll('app-cohort-survey-comments li').length).toBe(21);
      expect(commentsText()).toContain('Primera 1');
      expect(commentsText()).toContain('Segunda 1');
      expect(el().querySelector('app-cohort-survey-comments .more')).toBeNull();
    });

    it('page_nextPageFails_keepsTheFirstPageAndRetriesTheSamePage', async () => {
      // GIVEN: a full first page and a failed second one
      await openWithoutComments();
      commentsRead('cohort-a').flush(fullPage('Primera'));
      await settle();
      showMore();
      await settle();
      commentsRead('cohort-a').flush(
        { title: 'Error' },
        { status: 503, statusText: 'Service Unavailable' },
      );
      await settle();
      expect(el().querySelectorAll('app-cohort-survey-comments li').length).toBe(20);

      // WHEN
      el()
        .querySelector<HTMLButtonElement>('app-cohort-survey-comments generic-callout button')
        ?.click();
      await settle();

      // THEN
      const retried = commentsRead('cohort-a');
      expect(retried.request.params.get('page')).toBe('1');
      retried.flush([comment('Segunda 1')]);
      await settle();
      expect(el().querySelectorAll('app-cohort-survey-comments li').length).toBe(21);
    });

    it('page_noActiveSurvey_showsTheEmptyStateInsteadOfAFailure', async () => {
      // GIVEN
      await openWithoutComments();

      // WHEN: Courses answers 404 while the cohort has no active survey
      commentsRead('cohort-a').flush(
        { title: 'Not Found' },
        { status: 404, statusText: 'Not Found' },
      );
      await settle();

      // THEN
      expect(commentsText()).toContain(
        'Los comentarios se muestran cuando la encuesta está cerrada',
      );
      expect(el().querySelector('app-cohort-survey-comments app-error-state')).toBeNull();
    });

    it('page_forbidden_explainsItWithoutRetry', async () => {
      // GIVEN
      await openWithoutComments();

      // WHEN
      commentsRead('cohort-a').flush(
        { title: 'Forbidden' },
        { status: 403, statusText: 'Forbidden' },
      );
      await settle();

      // THEN
      expect(commentsText()).toContain('No tenés acceso a estos comentarios');
      expect(el().querySelector('app-cohort-survey-comments app-error-state button')).toBeNull();
    });

    it('page_cohortChanges_startsAgainFromTheFirstPageWithoutTheOldComments', async () => {
      // GIVEN: cohort A on screen, its second page still on its way
      await openWithoutComments();
      commentsRead('cohort-a').flush(fullPage('Cohorte A'));
      await settle();
      showMore();
      await settle();
      const lateSecondPage = commentsRead('cohort-a');

      // WHEN: the person moves to cohort B
      routeCohort.next(convertToParamMap({ cohortId: 'cohort-b' }));
      loadedCohort.set({ id: 'cohort-b' });
      fixture.detectChanges();
      await settle();

      // THEN: the late page is dropped and B starts from page 0 with nothing of A
      expect(lateSecondPage.cancelled).toBe(true);
      expect(commentsText()).not.toContain('Cohorte A');
      const firstOfB = commentsRead('cohort-b');
      expect(firstOfB.request.params.get('page')).toBe('0');
      firstOfB.flush([comment('Cohorte B 1')]);
      await settle();
      expect(el().querySelectorAll('app-cohort-survey-comments li').length).toBe(1);
      expect(commentsText()).toContain('Cohorte B 1');
      expect(commentsText()).not.toContain('Cohorte A');
      http.match(() => true);
    });
  });
});
