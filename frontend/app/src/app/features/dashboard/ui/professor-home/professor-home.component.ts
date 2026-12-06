import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  GenericAtRiskStudentsWidget,
  GenericButtonStyle,
  GenericCalendarWidget,
  GenericCallout,
  GenericDashboardLayoutItem,
  GenericListItem,
  GenericModal,
  GenericPendingCorrectionsWidget,
  GenericSkeleton,
  GenericStat,
  GenericText,
  GenericTitle,
  GenericToResolveWidget,
  GenericTodayClassWidget,
} from '@2026-p4-fe/ui';

import { I18nParams, I18nPort, TPipe } from '../../../../core/i18n';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { RegionalFormatService } from '../../../../core/format/regional-format.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { parseWidgetLayout } from '../../data-access/home-widgets';
import {
  appealCourses,
  atRiskStudents,
  calendarEvents,
  challengeNames,
  mostAtRisk,
  closingThisWeek,
  correctionsByCourse,
  enrollmentCourses,
  pendingAppeals,
  pendingCorrections,
  pendingEnrollments,
  todayClassCourses,
  todayClasses,
  ungradedTotals,
  type CourseToResolve,
} from '../../data-access/professor-widgets';
import { ProfessorWidgetsService, WidgetCourse } from '../../data-access/professor-widgets.service';
import { HomeBentoComponent, HomeWidgetTemplate } from '../home-bento/home-bento.component';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { professorTotals, runningCoursesFirst } from '../../data-access/professor-overview.models';
import { ProfessorOverviewService } from '../../data-access/professor-overview.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import {
  ALL_COURSES,
  HomeCourseFilterService,
  type HomeFilterCourse,
} from '../../../../core/layout/home-course-filter.service';

/** What the course chooser of the home picks a course for. */
type ChooserKind = 'appeals' | 'enrollments';

/** Today as `YYYY-MM-DD` in the professor's time zone. */
function localDay(date: Date): string {
  const pad = (value: number): string => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

const DAY_MS = 86_400_000;

/** Students the at-risk widget lists; only their names are read. */
const AT_RISK_SHOWN = 4;

/** The professor's board lives apart from the student's (one key per role). */
const STORAGE_FEATURE = 'professor-home';
const LAYOUT_KEY = 'widgets';

/**
 * Professor home: a sentence and a few numbers that sum up the day, then "Mi resumen", the same
 * bento board as the student's, with the professor's widgets.
 */
@Component({
  selector: 'app-professor-home',
  standalone: true,
  imports: [
    RouterLink,
    ErrorStateComponent,
    GenericAtRiskStudentsWidget,
    GenericButtonStyle,
    GenericCalendarWidget,
    GenericCallout,
    GenericListItem,
    GenericModal,
    GenericPendingCorrectionsWidget,
    GenericSkeleton,
    GenericStat,
    GenericText,
    GenericTitle,
    GenericToResolveWidget,
    GenericTodayClassWidget,
    HomeBentoComponent,
    HomeWidgetTemplate,
    OverlayFocusDirective,
    TPipe,
  ],
  // The widgets' reads use the roadmap port of the dashboard route.
  providers: [ProfessorWidgetsService],
  templateUrl: './professor-home.component.html',
  styleUrl: './professor-home.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfessorHomeComponent {
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly format = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  private readonly storage = inject(OrganizationScopedStorageService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly widgetsData = inject(ProfessorWidgetsService);

  readonly cohorts = input.required<readonly CourseCohortItem[]>();
  readonly totalCourses = input.required<number>();

  /** Same greeting the dashboard page gave every staff role. */
  protected readonly greeting = computed(() => {
    this.i18n.lang();
    const user = this.auth.currentUser();
    if (!user) return this.i18n.t('dashboard.greeting');
    return this.i18n.t('dashboard.greetingNamed', { name: `${user.firstName} ${user.lastName}` });
  });

  protected readonly visible = computed(() =>
    // Every course: "Todos" sums all of them and one course chosen has its own numbers.
    runningCoursesFirst(this.cohorts(), localDay(new Date())),
  );
  protected readonly overview = inject(ProfessorOverviewService).overview(this.visible);
  protected readonly courses = computed(() =>
    this.overview.hasValue() ? (this.overview.value() ?? []) : [],
  );
  protected readonly firstCourse = computed(() => {
    const [only] = this.courses();
    // Only a confirmed empty course: a count that could not be read (`null`) is unknown, not zero.
    return this.courses().length === 1 && only.enrolled === 0 ? only : null;
  });

  /**
   * Nothing could be read: every value of every course came back empty. The service turns each
   * failed read into `null`, so this is how a gateway or session failure shows up.
   */
  protected readonly failed = computed(() => {
    const list = this.courses();
    return (
      list.length > 0 &&
      list.every(
        course =>
          course.active === null &&
          course.enrolled === null &&
          course.pendingChallenges === null &&
          course.appeals === null &&
          course.requests === null,
      )
    );
  });

  protected readonly canOpenPanel = computed(() => this.permissions.can('viewTeacherPanel'));

  // ── Course filter: «Todos los cursos» or one ────────────

  /**
   * Course filter, drawn in the topbar next to messages and notifications. The home publishes its
   * courses there while it is on screen and every number and widget below follows the choice.
   */
  private readonly homeFilter = inject(HomeCourseFilterService);
  protected readonly courseFilter = this.homeFilter.selected;
  private published: readonly HomeFilterCourse[] | null = null;
  private readonly publishCourses = effect(() => {
    const cohorts = this.visible();
    this.published =
      cohorts.length > 1
        ? [
            { id: ALL_COURSES, name: this.i18n.t('homeSummary.professor.allCourses') },
            ...cohorts.map(cohort => ({ id: cohort.id, name: cohortDisplayName(cohort) })),
          ]
        : null;
    this.homeFilter.courses.set(this.published);
  });
  // Only its own list: a new home can be created before the old one is destroyed (a reload of the
  // same route), and clearing then would hide the new home's filter.
  private readonly unpublishCourses = inject(DestroyRef).onDestroy(() => {
    if (this.homeFilter.courses() !== this.published) return;
    this.homeFilter.courses.set(null);
    this.homeFilter.selected.set(null);
  });
  // «Clase de hoy» opens on the chosen course.
  private readonly followFilter = effect(() => {
    const course = this.courseFilter();
    untracked(() => this.todayCourseId.set(course));
  });

  private readonly scopedCourses = computed(() => {
    const course = this.courseFilter();
    return course ? this.courses().filter(entry => entry.id === course) : this.courses();
  });
  private readonly scopedCohorts = computed(() => {
    const course = this.courseFilter();
    return course ? this.visible().filter(cohort => cohort.id === course) : this.visible();
  });

  protected readonly totals = computed(() => professorTotals(this.scopedCourses()));

  // ── Mi resumen ───────────────────────────────────────────

  // Same rules as the student board: re-read on a scope change, keep it on logout.
  protected readonly layout = linkedSignal<string, readonly GenericDashboardLayoutItem[]>({
    source: this.storage.scope,
    computation: (_scope, previous) =>
      previous && this.tokenStore.userId() === null
        ? previous.value
        : parseWidgetLayout(this.storage.getItem(STORAGE_FEATURE, LAYOUT_KEY), 'professor'),
  });

  protected saveLayout(layout: readonly GenericDashboardLayoutItem[]): void {
    this.layout.set(layout);
    this.storage.setItem(STORAGE_FEATURE, LAYOUT_KEY, JSON.stringify(layout));
  }

  /** At-risk students come from backoffice, which answers 403 without this permission. */
  protected readonly excluded = computed(() =>
    this.permissions.can('readCohortRiskSummary') ? [] : ['at-risk'],
  );

  private readonly now = new Date();
  protected readonly lang = this.i18n.lang;
  protected readonly today = this.now;
  protected readonly calendarMonth = signal<Date | string | null>(this.now);
  protected readonly todayCourseId = signal<string | null>(null);

  private has(id: string): boolean {
    return this.layout().some(item => item.id === id) && !this.excluded().includes(id);
  }
  // Memoized presence, so moving or resizing a widget never re-fires its reads.
  private readonly hasToGrade = computed(() => this.has('to-grade'));
  private readonly hasCalendar = computed(() => this.has('calendar'));
  private readonly hasAtRisk = computed(() => this.has('at-risk'));
  private readonly hasToResolve = computed(() => this.has('to-resolve'));

  /** The courses the overview reads, which are the ones every widget reads too. */
  private readonly widgetCourses = computed<WidgetCourse[]>(() =>
    this.courses().map(course => ({ id: course.id, name: course.name })),
  );
  private readonly overviewLoading = computed(() => this.overview.isLoading());

  // Roadmaps feed the «cierran esta semana» KPI, the challenge names and the calendar.
  private readonly roadmaps = this.widgetsData.roadmaps(() =>
    this.widgetCourses().length ? this.widgetCourses() : undefined,
  );
  private readonly roadmapMap = computed(() =>
    this.roadmaps.hasValue() ? (this.roadmaps.value() ?? new Map()) : new Map(),
  );
  private readonly scopedRoadmaps = computed(() => {
    const course = this.courseFilter();
    const all = this.roadmapMap();
    return course ? new Map([...all].filter(([id]) => id === course)) : all;
  });
  private readonly risk = this.widgetsData.atRisk(() =>
    this.hasAtRisk() && this.widgetCourses().length ? this.widgetCourses() : undefined,
  );
  /** Only the courses with requests waiting: the others have no oldest one to read. */
  private readonly oldest = this.widgetsData.oldestRequests(() => {
    if (!this.hasToResolve()) return undefined;
    const waiting = this.courses().filter(course => !!course.requests);
    return waiting.length
      ? waiting.map(course => ({ id: course.id, name: course.name }))
      : undefined;
  });

  /**
   * One course only, so the widget's own course dropdown stays disabled: the topbar filter picks
   * the course. With every course, the class going on now, else the first one today, else the
   * first course.
   */
  protected readonly todayCourses = computed(() => {
    const courses = todayClassCourses(this.scopedCohorts());
    const classes = this.classes();
    const id = (classes.find(item => item.live) ?? classes[0])?.courseId;
    const chosen = courses.find(course => course.id === id) ?? courses[0];
    return chosen ? [chosen] : [];
  });
  protected readonly classes = computed(() =>
    todayClasses(this.scopedCohorts(), this.scopedCourses(), this.now, modality =>
      this.i18n.t(`courses.modality.${modality}`),
    ),
  );
  protected readonly corrections = computed(() =>
    pendingCorrections(
      this.scopedCourses(),
      challengeNames(this.scopedRoadmaps()),
      this.i18n.t('homeSummary.professor.widgets.to-grade.untitled'),
    ),
  );
  protected readonly appeals = computed(() => pendingAppeals(this.scopedCourses()));
  protected readonly enrollments = computed(() =>
    pendingEnrollments(
      this.scopedCourses(),
      this.oldest.hasValue() ? (this.oldest.value() ?? new Map()) : new Map(),
    ),
  );
  /**
   * "Ir a corregir": every challenge to grade, by course. The widget shows two rows (ui-kit#629), so
   * this list is where the rest are; each course also leads to its Entregas.
   */
  protected readonly allCorrections = signal(false);
  protected readonly correctionGroups = computed(() => {
    this.i18n.lang();
    if (!this.allCorrections()) return [];
    const t = (key: string, params?: I18nParams): string =>
      this.i18n.t(`homeSummary.professor.${key}`, params);
    return correctionsByCourse(
      this.scopedCourses(),
      challengeNames(this.scopedRoadmaps()),
      t('widgets.to-grade.untitled'),
    ).map(group => ({
      ...group,
      items: group.items.map(item => {
        const count = t(`chooser.corrections${item.count === 1 ? 'One' : 'Many'}`, {
          count: item.count,
        });
        const due = item.aiDueAt
          ? t('allCorrections.dueOn', { date: this.format.date(item.aiDueAt) })
          : '';
        return { ...item, meta: due ? `${count} · ${due}` : count };
      }),
    }));
  });

  /** Entregas asks for `authorChallenges`; without it the full list only leads to the corrections. */
  protected readonly canOpenSubmissions = this.permissions.can('authorChallenges');

  /** A challenge picked in the full list: its correction. */
  protected correctFromList(contentId: string): void {
    this.allCorrections.set(false);
    this.openCorrection(contentId);
  }

  /**
   * "Todos" with appeals or enrollment requests in several courses: the pages behind them are per
   * course, so "Resolver" and "Revisar" first ask which course.
   */
  protected readonly chooser = signal<ChooserKind | null>(null);
  protected readonly chooserRows = computed(() => {
    this.i18n.lang();
    const kind = this.chooser();
    if (!kind) return [];
    const courses =
      kind === 'appeals'
        ? appealCourses(this.scopedCourses())
        : enrollmentCourses(this.enrollments());
    return courses.map(entry => ({ ...entry, meta: this.chooserMeta(kind, entry) }));
  });

  /** «4 apelaciones · la más vieja es de hace 6 días». */
  private chooserMeta(kind: ChooserKind, entry: CourseToResolve): string {
    const t = (key: string, params?: I18nParams): string =>
      this.i18n.t(`homeSummary.professor.chooser.${key}`, params);
    const count = t(`${kind}${entry.count === 1 ? 'One' : 'Many'}`, { count: entry.count });
    if (!entry.oldestAt) return count;
    const days = Math.max(0, Math.floor((this.now.getTime() - entry.oldestAt.getTime()) / DAY_MS));
    const oldest = t(days === 0 ? 'oldestToday' : days === 1 ? 'oldestOneDay' : 'oldestDays', {
      days,
    });
    return `${count} · ${oldest}`;
  }

  /** The four most at risk of the chosen course (or of all), the only ones whose name is read. */
  private readonly shownAtRisk = computed(() => {
    const read = this.risk.hasValue() ? this.risk.value() : undefined;
    if (!read) return undefined;
    const course = this.courseFilter();
    return mostAtRisk(
      course ? read.filter(entry => entry.courseId === course) : read,
      AT_RISK_SHOWN,
    );
  });
  private readonly riskNames = this.widgetsData.names(() => this.shownAtRisk());
  protected readonly atRisk = computed(() =>
    atRiskStudents(
      this.shownAtRisk() ?? [],
      this.riskNames.hasValue() ? (this.riskNames.value() ?? new Map()) : new Map(),
      this.i18n.t('homeSummary.professor.widgets.at-risk.unnamed'),
    ),
  );
  protected readonly events = computed(() => {
    this.i18n.lang();
    const month = this.calendarMonth();
    return calendarEvents(
      this.scopedCohorts(),
      this.corrections(),
      this.scopedRoadmaps(),
      month instanceof Date ? month : new Date(month ?? this.now),
      {
        classOf: course =>
          this.i18n.t('homeSummary.professor.widgets.calendar.classOf', { course }),
        aiGrades: title =>
          this.i18n.t('homeSummary.professor.widgets.calendar.aiGrades', { title }),
      },
    );
  });

  // Each widget waits only for its own reads.
  protected readonly todayClassLoading = this.overviewLoading;
  protected readonly toGradeLoading = computed(
    () => this.overviewLoading() || (this.hasToGrade() && this.roadmaps.isLoading()),
  );
  protected readonly calendarLoading = computed(
    () => this.overviewLoading() || (this.hasCalendar() && this.roadmaps.isLoading()),
  );
  protected readonly atRiskLoading = computed(
    () => this.risk.isLoading() || this.riskNames.isLoading(),
  );
  protected readonly toResolveLoading = computed(
    () => this.overviewLoading() || this.oldest.isLoading(),
  );
  /**
   * One skeleton for the whole board until every widget on it has its data, so they show up
   * together on the first load; later reloads (a course picked) stay per widget.
   */
  protected readonly boardLoading = linkedSignal<boolean, boolean>({
    source: computed(
      () =>
        this.todayClassLoading() ||
        this.toGradeLoading() ||
        this.calendarLoading() ||
        (this.hasAtRisk() && this.atRiskLoading()) ||
        (this.hasToResolve() && this.toResolveLoading()),
    ),
    computation: (loading, previous) => previous?.value !== false && loading,
  });

  /** Every course of a block failed: the widget says so instead of looking empty. */
  protected unavailable(block: 'answers' | 'appeals' | 'risk'): boolean {
    if (block === 'risk') return this.risk.hasValue() && this.risk.value() === null;
    const list = this.scopedCourses();
    const field = block === 'answers' ? 'pendingByContent' : 'pendingAppeals';
    return list.length > 0 && list.every(course => course[field] === null);
  }

  // ── KPIs (the four cards of the design) ──────────────────

  private readonly ungraded = computed(() => ungradedTotals(this.scopedCourses()));
  private readonly closing = computed(() =>
    this.roadmaps.hasValue() ? closingThisWeek(this.scopedRoadmaps(), this.now) : null,
  );
  private readonly oldestAppeal = computed(() => this.appeals()[0]?.createdAt ?? null);

  /** «Sin datos» when a number could not be read: a failed read never shows as 0. */
  protected readonly kpis = computed(() => {
    this.i18n.lang();
    const t = (key: string, params?: I18nParams): string =>
      this.i18n.t(`homeSummary.professor.kpis.${key}`, params);
    const none = this.i18n.t('homeSummary.unavailable');
    const ungraded = this.ungraded();
    const totals = this.totals();
    const closing = this.closing();
    const oldest = this.oldestAppeal();
    const share =
      totals.active !== null && totals.enrolled
        ? Math.round((totals.active / totals.enrolled) * 100)
        : null;
    const days = oldest
      ? Math.max(0, Math.floor((this.now.getTime() - oldest.getTime()) / DAY_MS))
      : 0;
    return [
      {
        key: 'ungraded',
        label: t('ungraded'),
        value: ungraded ? String(ungraded.answers) : '—',
        of: '',
        hint: !ungraded
          ? none
          : ungraded.contents
            ? t('ungradedIn', { count: ungraded.contents })
            : '',
        alert: !!ungraded?.answers,
      },
      {
        key: 'closing',
        label: t('closing'),
        value: closing === null ? '—' : String(closing),
        of: '',
        hint: closing === null ? none : '',
        alert: false,
      },
      {
        key: 'active',
        label: t('active'),
        value: totals.active === null ? '—' : String(totals.active),
        of: totals.active !== null && totals.enrolled ? `/ ${totals.enrolled}` : '',
        hint: share === null ? none : t('activeShare', { percent: share }),
        alert: false,
      },
      {
        key: 'appeals',
        label: t('appeals'),
        value: totals.appeals === null ? '—' : String(totals.appeals),
        of: '',
        hint:
          totals.appeals === null
            ? none
            : oldest
              ? t(
                  days === 0
                    ? 'oldestAppealToday'
                    : days === 1
                      ? 'oldestAppealOneDay'
                      : 'oldestAppeal',
                  { days },
                )
              : '',
        alert: !!totals.appeals,
      },
    ];
  });

  protected widgetTitle(id: string): string {
    return this.i18n.t(`homeSummary.professor.widgets.${id}.title`);
  }

  /**
   * A page of one of the professor's courses. A course the widgets name but this list does not
   * (the mock, until tpi-backoffice#433 ships) opens the course list instead.
   */
  private openCourse(
    courseId: string | undefined,
    page: readonly string[],
    queryParams?: Record<string, string>,
  ): void {
    const known = courseId && this.cohorts().some(cohort => cohort.id === courseId);
    void this.router.navigate(known ? ['/courses', courseId, ...page] : ['/courses'], {
      ...(known && queryParams ? { queryParams } : {}),
    });
  }

  protected openClass(classId: string): void {
    this.openCourse(this.classes().find(item => item.id === classId)?.courseId, ['attendance']);
  }

  /** The correction queue of the course, opened on that content (as «Para atender» did). */
  protected openCorrection(contentId: string): void {
    const course = this.courses().find(entry =>
      entry.pendingByContent?.some(item => item.contentId === contentId),
    );
    this.openCourse(course?.id, ['grades', 'corrections'], { content: contentId });
  }

  /**
   * The open appeals: Entregas of the course that has them, narrowed to the challenges with appeals
   * (as its "Ver desafíos con apelaciones" button does). Without Entregas, the appeals queue.
   */
  protected openAppeals(): void {
    const courses = appealCourses(this.scopedCourses());
    if (courses.length > 1) {
      this.chooser.set('appeals');
    } else {
      this.openAppealsOf(courses[0]?.courseId);
    }
  }

  private openAppealsOf(courseId: string | undefined): void {
    if (this.permissions.can('authorChallenges')) {
      this.openCourse(courseId, ['submissions'], { show: 'appeals' });
    } else {
      this.openCourse(courseId, ['grades', 'appeals']);
    }
  }

  /**
   * A course picked in the chooser: its appeals or its enrollment requests. A second click, once the
   * chooser closed, does nothing.
   */
  protected choose(courseId: string): void {
    const kind = this.chooser();
    this.chooser.set(null);
    if (kind === 'appeals') {
      this.openAppealsOf(courseId);
    } else if (kind === 'enrollments') {
      this.openCourse(courseId, ['pending-requests']);
    }
  }

  /** "Ir a corregir": the full list of challenges to grade. */
  protected openPendingCorrections(): void {
    this.allCorrections.set(true);
  }

  /** The widget passes the course when only one has requests, and null when several do. */
  protected openEnrollments(courseId: string | null): void {
    const courses = enrollmentCourses(this.enrollments());
    if (!courseId && courses.length > 1) {
      this.chooser.set('enrollments');
    } else {
      this.openCourse(courseId ?? courses[0]?.courseId, ['pending-requests']);
    }
  }

  /** The at-risk id is `courseId:studentId`: the progress of that student in that course. */
  protected openAtRisk(id: string): void {
    const [courseId, studentId] = id.split(':');
    this.openCourse(courseId, ['students', studentId, 'progress']);
  }

  protected openPanel(): void {
    void this.router.navigateByUrl('/admin/reports/teacher');
  }

  protected openCourses(): void {
    void this.router.navigateByUrl('/courses');
  }
}
