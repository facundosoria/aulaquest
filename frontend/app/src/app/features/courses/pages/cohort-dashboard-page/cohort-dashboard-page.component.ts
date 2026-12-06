import {
  ChangeDetectionStrategy,
  Component,
  ResourceRef,
  Signal,
  computed,
  effect,
  inject,
  linkedSignal,
  type EffectRef,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';

import { TPipe } from '../../../../core/i18n';
import { ResourceInvalidationService } from '../../../../core/realtime/resource-invalidation.service';
import { Capability, PermissionsService } from '../../../../core/services/permissions.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { BlockState, blockStateOf } from '../../../../core/utils/block-state';
import { pollEvery } from '../../../../core/utils/poll-every';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortDashboardService } from '../../data-access/cohort-dashboard.service';
import { debounceBurst } from '../../../roadmap/data-access/recovery/event-burst';
import { RecoveryEventsService } from '../../../roadmap/data-access/recovery/recovery-events.service';
import { CohortGradesSummaryService } from '../../data-access/cohort-grades-summary.service';
import { CohortPracticalSummaryService } from '../../data-access/cohort-practical-summary.service';
import { COHORT_SURVEY_COMMENTS_ENABLED } from '../../data-access/cohort-survey-comments.flag';
import { COHORT_ID_PARAM } from '../../data-access/cohort-membership.guard';
import type { CourseAiQuery } from '../../data-access/course-ai-consumption.models';
import { CourseAiConsumptionService } from '../../data-access/course-ai-consumption.service';
import { errorStatus } from '../../data-access/http-error.utils';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { CohortCommunitySummaryComponent } from '../../ui/cohort-community-summary/cohort-community-summary.component';
import { CohortAiSummaryComponent } from '../../ui/cohort-ai-summary/cohort-ai-summary.component';
import { CohortCoursesSummaryComponent } from '../../ui/cohort-courses-summary/cohort-courses-summary.component';
import { CohortGradesSummaryComponent } from '../../ui/cohort-grades-summary/cohort-grades-summary.component';
import { CohortPracticalSummaryComponent } from '../../ui/cohort-practical-summary/cohort-practical-summary.component';
import { CohortDashboardFiltersComponent } from '../../ui/cohort-dashboard-filters/cohort-dashboard-filters.component';
import { CohortProgressSummaryComponent } from '../../ui/cohort-progress-summary/cohort-progress-summary.component';
import { CohortStudentAttendanceComponent } from '../../ui/cohort-student-attendance/cohort-student-attendance.component';
import { CohortRiskSummaryComponent } from '../../ui/cohort-risk-summary/cohort-risk-summary.component';
import { CohortSurveyCommentsComponent } from '../../ui/cohort-survey-comments/cohort-survey-comments.component';
import { CohortSurveySummaryComponent } from '../../ui/cohort-survey-summary/cohort-survey-summary.component';
import { CohortXpTimelineComponent } from '../../ui/cohort-xp-timeline/cohort-xp-timeline.component';
import { createCohortDashboardFilters } from './cohort-dashboard-filters.state';
import { createCohortSurveyComments } from './cohort-survey-comments.state';

/** Status Courses and Roadmap answer to someone who may not read the summary of the cohort. */
const FORBIDDEN = 403;

/** Status Community answers while the community of the cohort is not provisioned yet. */
const NOT_FOUND = 404;

/** How often the practical summary is read again while a teacher keeps the tab open. */
const DASHBOARD_REFRESH_MS = 60_000;

/** What a block of the tab needs from its request to be drawn. */
export interface DashboardBlock<T> {
  state: Signal<BlockState>;
  /** The answer, only once it is the one of this cohort. */
  data: Signal<T | undefined>;
  forbidden: Signal<boolean>;
  reload: () => void;
}

/**
 * Summary tab of a cohort: the counters of the whole cohort, one block per request so a failure in
 * one leaves the others usable. This page decides *when* a request may run and keeps the answer of
 * one cohort from showing on another; the blocks only draw what they are given.
 *
 * The community, risk, AI and survey blocks belong to other backends that ask their own permission
 * (the same ones the endpoints check), so each one is offered, and read, only while the person holds
 * it. The permission follows the capability snapshot, which can change with the tab open: a block
 * that loses it is hidden at once and its numbers are dropped.
 */
@Component({
  selector: 'app-cohort-dashboard-page',
  imports: [
    CohortCommunitySummaryComponent,
    CohortAiSummaryComponent,
    CohortCoursesSummaryComponent,
    CohortDashboardFiltersComponent,
    CohortGradesSummaryComponent,
    CohortPracticalSummaryComponent,
    CohortProgressSummaryComponent,
    CohortStudentAttendanceComponent,
    CohortRiskSummaryComponent,
    CohortSurveyCommentsComponent,
    CohortSurveySummaryComponent,
    CohortXpTimelineComponent,
    CourseTabHeaderComponent,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './cohort-dashboard-page.component.html',
  styleUrl: './cohort-dashboard-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortDashboardPageComponent {
  protected readonly help = COURSES_HELP_TOPICS;
  private readonly route = inject(ActivatedRoute);
  private readonly facade = inject(CohortContextFacade);
  private readonly dashboard = inject(CohortDashboardService);
  private readonly recoveryEvents = inject(RecoveryEventsService);
  private readonly aiConsumption = inject(CourseAiConsumptionService);
  private readonly gradesSummary = inject(CohortGradesSummaryService);
  private readonly practicalSummary = inject(CohortPracticalSummaryService);
  private readonly permissions = inject(PermissionsService);

  /**
   * Cohort of the URL. The layout route owns `:cohortId` and this page is its child, which does
   * not inherit the parameter, so it is read from the parent and follows every navigation.
   */
  private readonly routeCohortId = toSignal(
    (this.route.parent ?? this.route).paramMap.pipe(map(params => params.get(COHORT_ID_PARAM))),
    { initialValue: null },
  );

  /**
   * The cohort the requests may run for. The shared context keeps the previous cohort while the
   * next one loads, so nothing is read until the loaded cohort is the one of the URL and the user
   * may read its summary; changing cohort sends the id back to `undefined` and drops the old data.
   */
  protected readonly cohortId = computed<string | undefined>(() => {
    const id = this.routeCohortId();
    return id && this.facade.cohort()?.id === id && this.facade.canViewDashboard() ? id : undefined;
  });

  /**
   * The cohort a block of another backend may read: the one of the tab, while the person holds the
   * capability of that endpoint. Without it the request has no cohort, so nothing is sent.
   */
  private cohortFor(capability: Capability): Signal<string | undefined> {
    return computed(() => (this.permissions.can(capability) ? this.cohortId() : undefined));
  }

  /**
   * Student and period of the tab, kept in the URL. The student applies to the weekly XP and to
   * the attendance of that student. The period, always a valid one, also reaches the cohort
   * attendance (Courses), the average XP (Roadmap) and the AI usage; the toolbar always shows one
   * (by default the course of the cohort, see `defaultPeriod`), so it is always sent and every
   * "of the period" on screen is the period the toolbar shows.
   */
  protected readonly filters = createCohortDashboardFilters(
    this.cohortId,
    computed(() => (this.cohortId() ? this.facade.cohort() : null)),
  );

  /** Enrollments, groups and team (current) and the attendance of the period: Courses. */
  protected readonly courses = this.blockOf(
    this.dashboard.summaryResource(this.cohortId, this.filters.period),
    summary => summary.cohortId,
  );

  /**
   * Progress and active students (current) and the XP of the period: Roadmap, whose `courseId` is
   * the id of the cohort. Still the whole cohort when a student is chosen.
   */
  protected readonly progress = this.blockOf(
    this.dashboard.progressResource(this.cohortId, this.filters.period),
    progress => progress.courseId,
    this.cohortId,
    // Re-read on every Roadmap progress event: keep the figures drawn while it reads again.
    true,
  );

  /** XP generated per week in the period, of the cohort or of the chosen student: Roadmap. */
  protected readonly xpTimeline = this.filters.xpBlock(
    this.blockOf(
      this.dashboard.xpTimelineResource(this.filters.cohortXpId, this.filters.period),
      timeline => timeline.courseId,
      this.filters.cohortXpId,
      true,
    ),
  );

  /** Re-read this dashboard's timeline when Roadmap reports a course progress change. */
  private readonly timelineEvents: EffectRef = effect(onCleanup => {
    const courseId = this.cohortId();
    if (!courseId) return;
    const reload = debounceBurst(() => {
      this.xpTimeline.reload();
      this.progress.reload();
    });
    const unsubscribe = this.recoveryEvents.subscribe(courseId, type => {
      if (type === 'progress_changed' || type === 'resync') reload();
    });
    onCleanup(() => {
      unsubscribe();
      reload.cancel();
    });
  });

  /**
   * Posts, questions, reports and activity of the community of the cohort: Community, which asks
   * `community.audit.read` (#1725).
   */
  protected readonly canReadCommunity = computed(() =>
    this.permissions.can('readCohortCommunityStats'),
  );
  private readonly communityCohort = this.cohortFor('readCohortCommunityStats');
  private readonly communityStats = this.dashboard.communityStatsResource(this.communityCohort);
  protected readonly community = this.blockOf(
    this.communityStats,
    stats => stats.cohortId,
    this.communityCohort,
  );

  /** A 404 means the cohort was not activated yet: a notice, not a failure to retry. */
  protected readonly communityNotProvisioned = computed(
    () =>
      this.community.state() === 'error' && errorStatus(this.communityStats.error()) === NOT_FOUND,
  );

  /** Student risk distribution and course approval rate: Backoffice, `backoffice.reports.read`. */
  protected readonly canReadRisk = computed(() => this.permissions.can('readCohortRiskSummary'));
  private readonly riskCohort = this.cohortFor('readCohortRiskSummary');
  protected readonly risk = this.blockOf(
    this.dashboard.riskResource(this.riskCohort),
    riskSummary => riskSummary.courseId,
    this.riskCohort,
  );

  /**
   * AI tutor usage (calls, tokens, estimated cost and providers) of the period of the tab: LLM
   * service (`llm.budget.read`), read with the same query as the AI consumption section (T07),
   * tutor calls only.
   */
  protected readonly canReadAi = computed(() => this.permissions.can('readCohortAiConsumption'));
  private readonly aiCohort = this.cohortFor('readCohortAiConsumption');
  private readonly aiQuery = computed<CourseAiQuery | undefined>(() => {
    const cohortId = this.aiCohort();
    if (!cohortId) {
      return undefined;
    }
    const { from, to } = this.filters.period();
    return { cohortId, from, to, includeNonAi: false };
  });
  protected readonly aiSummary = this.blockOf(
    this.aiConsumption.summaryResource(this.aiQuery),
    summary => summary.courseCohortId,
    this.aiCohort,
  );

  /** CSAT / NPS satisfaction metrics and rating distribution: Backoffice, `backoffice.csat.read`. */
  protected readonly canReadSurvey = computed(() => this.permissions.can('readCohortSurveyKpis'));
  private readonly surveyCohort = this.cohortFor('readCohortSurveyKpis');
  protected readonly survey = this.blockOf(
    this.dashboard.surveyKpiResource(this.surveyCohort),
    survey => survey.courseId,
    this.surveyCohort,
  );

  /**
   * Free-text comments of the survey, anonymous: Courses, `course.surveys.read`. Courses names no
   * cohort in the answer, so the pages are kept per cohort and start again when it changes. Behind
   * {@link COHORT_SURVEY_COMMENTS_ENABLED}: off, the block is not drawn and nothing is asked.
   */
  private readonly surveyCommentsEnabled = inject(COHORT_SURVEY_COMMENTS_ENABLED);
  protected readonly canReadSurveyComments = computed(
    () => this.surveyCommentsEnabled && this.permissions.can('readCohortSurveyComments'),
  );
  private readonly surveyCommentsCohort = computed(() =>
    this.canReadSurveyComments() ? this.cohortId() : undefined,
  );
  protected readonly surveyComments = createCohortSurveyComments(this.surveyCommentsCohort);

  /**
   * Approval, scores and difficulty of the challenges: Motor's `grades/summary` aggregate, which adds
   * up the whole cohort on the server (`grade-roster.read`).
   */
  protected readonly canReadGrades = computed(() =>
    this.permissions.can('readCohortGradesSummary'),
  );
  private readonly gradesCohort = this.cohortFor('readCohortGradesSummary');
  protected readonly grades = this.blockOf(
    this.gradesSummary.summaryResource(this.gradesCohort),
    data => data.summary.courseId,
    this.gradesCohort,
    true,
  );

  /** Where the whole gradebook is, offered under the grades of each student. */
  protected readonly gradesLink = computed(() => {
    const id = this.cohortId();
    return id ? ['/courses', id, 'grades'] : null;
  });

  /** Deliveries, late ones, time to submit and tutor usage: Prácticos, `course-attempt-summary.read`. */
  protected readonly canReadPractical = computed(() =>
    this.permissions.can('readCohortPracticalSummary'),
  );
  private readonly practicalCohort = this.cohortFor('readCohortPracticalSummary');
  protected readonly practical = this.blockOf(
    this.practicalSummary.summaryResource(this.practicalCohort),
    summary => summary.courseId,
    this.practicalCohort,
    true,
  );

  /**
   * Corrections keep arriving while a teacher looks at the dashboard. The grades are read again,
   * keeping what is on screen, when Motor says the attempts of the course changed.
   */
  private readonly watchGrades = inject(ResourceInvalidationService).watch(
    'course-attempts',
    () => {
      const courseId = this.gradesCohort();
      return courseId ? { courseId } : null;
    },
    () => this.grades.reload(),
  );

  /**
   * The practical summary comes from Prácticos, not from Motor, so no event tells it to change: it
   * keeps its timer (the only poll left in the tab), in the background and at once when the tab
   * comes back.
   */
  private readonly keepPracticalFresh = pollEvery(
    () => {
      if (this.canReadPractical()) this.practical.reload();
    },
    { intervalMs: DASHBOARD_REFRESH_MS },
  );

  /** Prácticos does not store the title of a challenge: the gradebook, when read, knows them. */
  protected readonly challengeTitles = computed<Record<string, string>>(() =>
    Object.fromEntries(
      (this.grades.data()?.gradebook.columns ?? []).map(column => [
        column.challengeId,
        column.title,
      ]),
    ),
  );

  /**
   * @param resource the request of the block
   * @param cohortOf id of the cohort an answer names, to refuse the answer of another one
   * @param scope cohort the request runs for; the one of the tab unless the block needs a
   *   permission as well, in which case it has none while the permission does not hold
   * @param polled whether the page reads the block again in the background: a failed refresh then
   *   keeps the last answer for the same cohort on screen
   * @returns what the block needs to be drawn
   */
  private blockOf<T>(
    resource: ResourceRef<T | undefined>,
    cohortOf: (value: T) => string,
    scope: () => string | undefined = this.cohortId,
    polled = false,
  ): DashboardBlock<T> {
    /** The last answer read for the cohort in scope; another cohort drops it. */
    const kept = linkedSignal<{ id: string | undefined; value: T | undefined }, T | undefined>({
      source: () => ({ id: scope(), value: resource.hasValue() ? resource.value() : undefined }),
      computation: ({ id, value }, previous) => {
        if (id && value !== undefined && cohortOf(value) === id) return value;
        return previous && previous.source.id === id ? previous.value : undefined;
      },
    });
    /** `loading` also covers the wait for the cohort of the URL, which is not an idle `ready`. */
    const state = computed<BlockState>(() => {
      const id = scope();
      if (!id) {
        return 'loading';
      }
      if (polled && kept() !== undefined) {
        return 'ready';
      }
      const requestState = blockStateOf(resource);
      if (requestState !== 'ready') {
        return requestState;
      }
      const value = resource.value();
      if (!value) {
        return 'loading';
      }
      // An answer for another cohort is never drawn here: it counts as a failed read.
      return cohortOf(value) === id ? 'ready' : 'error';
    });
    return {
      state,
      data: computed(() => (state() !== 'ready' ? undefined : polled ? kept() : resource.value())),
      forbidden: computed(() => state() === 'error' && errorStatus(resource.error()) === FORBIDDEN),
      reload: () => resource.reload(),
    };
  }
}
