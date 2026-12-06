import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  afterRenderEffect,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { catchError, forkJoin, from, map, mergeMap, of, toArray } from 'rxjs';

import {
  GenericAttendanceCourse,
  GenericAttendanceWidget,
  GenericBackpackCourse,
  GenericBackpackWidget,
  GenericButtonStyle,
  GenericCalendarEvent,
  GenericCalendarWidget,
  GenericCourseCard,
  GenericDashboardLayoutItem,
  GenericEmptyState,
  GenericGradeEntry,
  GenericGradedWorkWidget,
  GenericGradesCourse,
  GenericIcon,
  GenericPendingSurvey,
  GenericPendingSurveysWidget,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { AuthService } from '../../../../core/auth/auth.service';
import { RegionalFormatService } from '../../../../core/format';
import { skipErrorToast } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import {
  AttemptLifeOutcomeService,
  LIST_LIFE_OUTCOME_OPTIONS,
} from '../../../challenges/data-access/attempt-life-outcome.service';
import { MyAttemptsService } from '../../../challenges/data-access/my-attempts.service';
import { AttendanceService } from '../../../courses/data-access/attendance/attendance.service';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { CourseStudentStatsService } from '../../../courses/data-access/course-student-stats.service';
import {
  StudentCourse,
  courseCategoryOf,
  hasXpMetrics,
  toStudentCourse,
  xpPercent,
} from '../../../courses/data-access/student-courses.models';
import { SurveysService } from '../../../courses/data-access/surveys.service';
import {
  SURVEY_GRACE_DAYS,
  pickPendingSurvey,
  surveyDaysLeft,
} from '../../../courses/data-access/survey-deadline';
import { PendingSurveyNoticeComponent } from '../../../courses/ui/pending-survey-notice/pending-survey-notice.component';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import type { Section } from '../../../roadmap/data-access/roadmap/roadmap.models';
import { StudentTourService } from '../../../student-tour/student-tour.service';
import { parseWidgetLayout } from '../../data-access/home-widgets';
import { HomeBackpack3dComponent } from '../home-backpack-3d/home-backpack-3d.component';
import { HomeBentoComponent, HomeWidgetTemplate } from '../home-bento/home-bento.component';

const KEY = 'homeSummary.student';
/** Wheel ticks closer than this belong to the same gesture (a mouse wheel spin, a trackpad swipe). */
const WHEEL_GESTURE_GAP_MS = 300;
/** The 0.21 home saved its widgets under the same key: parseWidgetLayout migrates them. */
const STORAGE_FEATURE = 'student-home';
const LAYOUT_KEY = 'widgets';
/** Attendance needed to keep a course regular; the widget shows how far each course is. */
const ATTENDANCE_MINIMUM = 70;
/** Points over the minimum where a course is already "near" it. */
const ATTENDANCE_NEAR_MARGIN = 10;
const DAY_MS = 24 * 60 * 60 * 1000;
/** Roadmaps read at the same time for the calendar. */
const ROADMAP_READS_AT_ONCE = 2;

/** Sections the student sees, with their subsections, flattened. */
function visibleSections(sections: readonly Section[]): Section[] {
  return sections
    .filter(section => section.visible !== false)
    .flatMap(section => [section, ...visibleSections(section.subsections ?? [])]);
}

/** Student home: the greeting, the pending survey reminder, the courses and "Mi resumen". */
@Component({
  selector: 'app-student-home',
  standalone: true,
  imports: [
    GenericAttendanceWidget,
    GenericBackpackWidget,
    GenericButtonStyle,
    GenericCalendarWidget,
    GenericCourseCard,
    GenericEmptyState,
    GenericGradedWorkWidget,
    GenericIcon,
    GenericPendingSurveysWidget,
    GenericSkeleton,
    GenericTitle,
    HomeBackpack3dComponent,
    HomeBentoComponent,
    HomeWidgetTemplate,
    PendingSurveyNoticeComponent,
    TPipe,
    VisionColorPipe,
  ],
  templateUrl: './student-home.component.html',
  styleUrl: './student-home.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentHomeComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly statsService = inject(CourseStudentStatsService);
  private readonly tour = inject(StudentTourService);
  private readonly storage = inject(OrganizationScopedStorageService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly lifeOutcomes = inject(AttemptLifeOutcomeService);
  private readonly attendanceService = inject(AttendanceService);
  private readonly accounting = inject(AccountingApiService);
  private readonly roadmapData = inject(RoadmapDataPort);

  readonly cohorts = input.required<readonly CourseCohortItem[]>();

  protected readonly greeting = computed(() => {
    this.i18n.lang();
    const firstName = this.auth.currentUser()?.firstName?.trim();
    if (!firstName) return this.i18n.t('dashboard.greeting');
    return this.i18n.t('dashboard.greetingNamed', { name: firstName });
  });

  // ── Courses ──────────────────────────────────────────────

  protected readonly statsLoading = this.statsService.isLoading;
  protected readonly courses = computed(() =>
    this.cohorts().map(cohort =>
      toStudentCourse(
        cohort,
        this.statsService.statsByCourse().get(cohort.id),
        undefined,
        undefined,
        undefined,
        this.i18n.locale(),
        this.format,
      ),
    ),
  );

  private readonly track = viewChild<ElementRef<HTMLElement>>('track');
  protected readonly atStart = signal(true);
  protected readonly atEnd = signal(true);
  private pendingScrollLeft: number | null = null;
  private pendingScrollUntil = 0;
  private tourStartHandled = false;
  /** Time stamp of the last wheel tick that scrolled the page rather than the carousel. */
  private lastPageWheelAt = Number.NEGATIVE_INFINITY;

  constructor() {
    // A wheel gesture that starts on the page keeps scrolling the page when the pointer crosses the
    // carousel; only one that starts on the carousel moves it sideways (see onTrackWheel).
    afterNextRender(() => {
      const onPageWheel = (event: WheelEvent): void => {
        if (!this.track()?.nativeElement.contains(event.target as Node)) {
          this.lastPageWheelAt = event.timeStamp;
        }
      };
      document.addEventListener('wheel', onPageWheel, { passive: true });
      this.destroyRef.onDestroy(() => document.removeEventListener('wheel', onPageWheel));
    });
    afterRenderEffect(() => {
      if (this.tourStartHandled || this.statsLoading()) return;
      this.tourStartHandled = true;
      const hasCourses = this.cohorts().length > 0;
      if (this.tour.startIfPending(hasCourses)) return;
      // `?tour=1` opens it on demand (manual testing, links from help), then leaves the URL. It is
      // read from the route: on a hard load `router.url` is not set yet when the page first renders.
      if (this.route.snapshot.queryParamMap.get('tour') !== '1') return;
      void this.router.navigate([], {
        queryParams: { tour: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
      this.tour.start(hasCourses);
    });
    // The arrows only show when the row overflows, and each one dims at its end.
    // A resize changes the cards per view, so it is watched too.
    afterRenderEffect(onCleanup => {
      this.courses();
      this.updateEdges();
      const el = this.track()?.nativeElement;
      if (!el || typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => this.updateEdges());
      observer.observe(el);
      onCleanup(() => observer.disconnect());
    });
  }

  private prefersReducedMotion(): boolean {
    return (
      typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches
    );
  }

  protected updateEdges(): void {
    const el = this.track()?.nativeElement;
    if (!el) return;
    if (this.pendingScrollLeft !== null && Math.abs(el.scrollLeft - this.pendingScrollLeft) <= 2) {
      this.pendingScrollLeft = null;
      this.pendingScrollUntil = 0;
    }
    this.atStart.set(el.scrollLeft <= 1);
    this.atEnd.set(el.scrollLeft + el.clientWidth >= el.scrollWidth - 1);
  }

  protected scrollCourses(direction: 1 | -1): void {
    const el = this.track()?.nativeElement;
    if (!el) return;
    const maxScroll = Math.max(0, el.scrollWidth - el.clientWidth);
    const now = Date.now();
    // Rapid clicks accumulate from the target rather than canceling smooth scroll mid-card.
    const base =
      this.pendingScrollLeft !== null && now < this.pendingScrollUntil
        ? this.pendingScrollLeft
        : el.scrollLeft;
    // The arrow at its end stays focusable (aria-disabled), so a click there does nothing.
    if (direction === -1 ? base <= 1 : base >= maxScroll - 1) return;

    const reduce = this.prefersReducedMotion();
    const firstCard = el.querySelector<HTMLElement>(':scope > li');
    const gap = Number.parseFloat(getComputedStyle(el).columnGap) || 0;
    const step = firstCard ? firstCard.getBoundingClientRect().width + gap : el.clientWidth;
    const next = Math.min(Math.max(0, base + direction * step), maxScroll);

    this.pendingScrollLeft = reduce ? null : next;
    this.pendingScrollUntil = reduce ? 0 : now + 600;

    if (typeof el.scrollTo === 'function') {
      el.scrollTo({ left: next, behavior: reduce ? 'auto' : 'smooth' });
    } else if (typeof el.scrollBy === 'function') {
      el.scrollBy({ left: next - el.scrollLeft, behavior: reduce ? 'auto' : 'smooth' });
    }
  }

  /**
   * Translates vertical mouse-wheel ticks inside the carousel into horizontal scrolling while
   * there is room in that direction, releasing vertical page scroll at either end. A gesture that
   * was already scrolling the page (ticks less than WHEEL_GESTURE_GAP_MS apart) is left to the
   * page, so scrolling down the home never gets caught by the carousel on the way.
   */
  protected onTrackWheel(event: WheelEvent): void {
    const el = this.track()?.nativeElement;
    if (!el || el.scrollWidth <= el.clientWidth + 1) return;
    if (Math.abs(event.deltaX) >= Math.abs(event.deltaY) || event.deltaY === 0) return;
    if (event.timeStamp - this.lastPageWheelAt < WHEEL_GESTURE_GAP_MS) {
      this.lastPageWheelAt = event.timeStamp;
      return;
    }
    const canScroll = event.deltaY > 0 ? !this.atEnd() : !this.atStart();
    if (!canScroll) {
      // The carousel is at its end: the rest of this gesture belongs to the page.
      this.lastPageWheelAt = event.timeStamp;
      return;
    }
    event.preventDefault();
    this.pendingScrollLeft = null;
    this.pendingScrollUntil = 0;
    el.scrollBy({ left: event.deltaY, behavior: 'auto' });
  }

  /** Kit category of a course, fixed by its id so it matches "Mis cursos". */
  protected categoryOf(courseId: string): number {
    return courseCategoryOf(courseId);
  }

  protected courseHref(course: StudentCourse): string {
    return this.router.serializeUrl(this.router.createUrlTree(['/courses', course.id]));
  }

  /** In-app navigation for a plain click; modified clicks open a new tab as the link would. */
  protected openCourse(event: MouseEvent, course: StudentCourse): void {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    void this.router.navigate(['/courses', course.id]);
  }

  /**
   * The line under the title: the period, and for a course whose enrollment still waits for
   * approval, that it does. Such a course has no level, lives or XP to show yet.
   */
  protected datesOf(course: StudentCourse): string {
    return this.isPending(course)
      ? this.i18n.t(`${KEY}.courses.pendingEnrollment`, { period: course.period })
      : course.period;
  }

  /** The enrollment still waits for approval: the student is not a member of the course yet. */
  protected isPending(course: StudentCourse): boolean {
    return this.statsService.pendingCourseIds()?.has(course.id) === true;
  }

  protected progressOf(course: StudentCourse): number {
    return course.stats ? xpPercent(course.stats) : 0;
  }

  protected progressLabelOf(course: StudentCourse): string {
    const stats = course.stats;
    if (!stats || !hasXpMetrics(stats)) return '';
    return this.i18n.t(`${KEY}.courses.progress`, {
      percent: xpPercent(stats),
      xp: Math.max(0, (stats.levelXp ?? 0) - (stats.currentXp ?? 0)),
    });
  }

  // ── Survey reminder ──────────────────────────────────────

  private readonly pendingSurveys = inject(SurveysService).pendingSurveysResource(() => true);
  /** The survey the reminder talks about: the same one "Mis cursos" picks (see survey-deadline). */
  protected readonly surveyNotice = computed(() => {
    const pending = this.pendingSurveys.hasValue() ? (this.pendingSurveys.value() ?? []) : [];
    return pickPendingSurvey(pending, new Date()) ?? null;
  });

  // ── Mi resumen ───────────────────────────────────────────

  // Re-read when the organization or account scope resolves or changes, so a late scope never
  // leaves the default layout whose next save would overwrite the stored one. On logout the scope
  // drops the account while the home is still on screen: the board keeps what it shows, instead
  // of falling back to the default and animating the change on the way out.
  protected readonly layout = linkedSignal<string, readonly GenericDashboardLayoutItem[]>({
    source: this.storage.scope,
    computation: (_scope, previous) =>
      previous && this.tokenStore.userId() === null
        ? previous.value
        : parseWidgetLayout(this.storage.getItem(STORAGE_FEATURE, LAYOUT_KEY), 'student'),
  });

  protected saveLayout(layout: readonly GenericDashboardLayoutItem[]): void {
    this.layout.set(layout);
    this.storage.setItem(STORAGE_FEATURE, LAYOUT_KEY, JSON.stringify(layout));
  }

  protected readonly lang = this.i18n.lang;

  protected widgetTitle(id: string): string {
    return this.i18n.t(`${KEY}.widgets.${id}.title`);
  }

  // Memoized presence, so moving or resizing a widget never re-fires its reads.
  private readonly hasGrades = computed(() => this.layout().some(item => item.id === 'grades'));
  private readonly hasAttendance = computed(() =>
    this.layout().some(item => item.id === 'attendance'),
  );
  private readonly hasBackpack = computed(() => this.layout().some(item => item.id === 'backpack'));
  private readonly hasCalendar = computed(() => this.layout().some(item => item.id === 'calendar'));

  /**
   * Courses a per-course widget reads: the validated ones. A pending one is skipped, since Course
   * and Accounting answer 403 for it, and nothing is read until it is known which are pending.
   */
  private readonly validatedCourses = computed<StudentCourse[] | undefined>(() => {
    const pending = this.statsService.pendingCourseIds();
    if (!pending) return undefined;
    return this.courses().filter(course => !pending.has(course.id));
  });
  private readonly waitsForCourses = computed(() => this.validatedCourses() === undefined);

  // Each widget reads its data only while it is on the board. A widget that cannot load shows
  // its empty state and the rest of the home stays usable, so these reads are quiet.

  // error-toast-exempt: a failed read leaves the grades widget empty on purpose.
  private readonly gradedAttempts = inject(MyAttemptsService).resource(
    () =>
      this.hasGrades()
        ? ({ page: 0, size: 30, search: '', status: 'COMPLETED', type: '' } as const)
        : undefined,
    skipErrorToast,
  );
  private readonly gradeCandidates = computed(() =>
    (this.gradedAttempts.hasValue() ? (this.gradedAttempts.value()?.data ?? []) : []).filter(
      attempt => attempt.detail.score !== null,
    ),
  );
  /** A score counts only once its life outcome is confirmed, as in the attempts list. */
  private readonly confirmedGrades = rxResource({
    params: () => this.gradeCandidates(),
    stream: ({ params }) =>
      params.length
        ? forkJoin(
            params.map(attempt =>
              this.lifeOutcomes
                .resolve(attempt.detail.attemptId, LIST_LIFE_OUTCOME_OPTIONS)
                .pipe(
                  map(outcome => (outcome.kind === 'confirmed' ? attempt.detail.attemptId : null)),
                ),
            ),
          )
        : of([]),
  });
  protected readonly gradesLoading = computed(
    () => this.gradedAttempts.isLoading() || this.confirmedGrades.isLoading(),
  );
  /** Confirmed grades by course, oldest first (the widget reads the last one as the latest). */
  private readonly gradesByCourse = computed(() => {
    const confirmed = this.confirmedGrades.hasValue() ? this.confirmedGrades.value() : [];
    const byCourse = new Map<string, GenericGradeEntry[]>();
    for (const attempt of this.gradeCandidates()) {
      if (!confirmed.includes(attempt.detail.attemptId)) continue;
      const day = attempt.detail.completedAt ?? attempt.detail.submittedAt;
      const entries = byCourse.get(attempt.courseId) ?? [];
      entries.push({
        id: attempt.detail.attemptId,
        title: attempt.title ?? this.i18n.t(`${KEY}.widgets.grades.untitled`),
        score: attempt.detail.effectiveScore ?? attempt.detail.score,
        max: 100,
        date: day ? new Date(day) : new Date(0),
      });
      byCourse.set(attempt.courseId, entries);
    }
    for (const entries of byCourse.values()) {
      entries.sort((a, b) => a.date.getTime() - b.date.getTime());
    }
    return byCourse;
  });
  protected readonly gradesCourses = computed<GenericGradesCourse[]>(() =>
    (this.validatedCourses() ?? []).map(course => {
      const scores = (this.gradesByCourse().get(course.id) ?? []).flatMap(entry =>
        entry.score === null ? [] : [entry.score],
      );
      return {
        id: course.id,
        name: course.name,
        average: scores.length
          ? Math.round(scores.reduce((sum, score) => sum + score, 0) / scores.length)
          : null,
      };
    }),
  );
  protected readonly gradesCourseId = signal('');
  protected readonly grades = computed<GenericGradeEntry[]>(() => {
    const id = this.gradesCourseId() || this.gradesCourses()[0]?.id;
    return id ? (this.gradesByCourse().get(id) ?? []) : [];
  });

  private readonly attendanceHistory = rxResource({
    params: () => (this.hasAttendance() ? this.validatedCourses() : undefined),
    stream: ({ params }) =>
      params.length
        ? forkJoin(
            params.map(course =>
              // error-toast-exempt: a course whose attendance cannot be read is left out.
              this.attendanceService.getMyHistory(course.id).pipe(
                map(history => ({ course, history })),
                catchError(() => of(null)),
              ),
            ),
          )
        : of([]),
  });
  protected readonly attendanceLoading = computed(
    () => (this.hasAttendance() && this.waitsForCourses()) || this.attendanceHistory.isLoading(),
  );
  protected readonly attendanceMinimum = ATTENDANCE_MINIMUM;
  protected readonly attendance = computed<GenericAttendanceCourse[]>(() =>
    (this.attendanceHistory.hasValue() ? this.attendanceHistory.value() : []).flatMap(entry => {
      if (!entry || entry.history.classesGiven <= 0) return [];
      const { history, course } = entry;
      const percent = Math.round(
        history.attendancePercent ??
          ((history.classesGiven - history.absences) / history.classesGiven) * 100,
      );
      const status =
        history.flagged || percent < ATTENDANCE_MINIMUM
          ? 'alert'
          : percent < ATTENDANCE_MINIMUM + ATTENDANCE_NEAR_MARGIN
            ? 'near'
            : 'ok';
      return [
        {
          id: course.id,
          name: course.name,
          percent,
          absences: history.absences,
          classes: history.classesGiven,
          status,
        },
      ];
    }),
  );

  /** Pending surveys with a known archive date: the widget needs the day each one closes. */
  protected readonly surveys = computed<GenericPendingSurvey[]>(() => {
    const now = new Date();
    return (this.pendingSurveys.hasValue() ? (this.pendingSurveys.value() ?? []) : []).flatMap(
      survey => {
        const daysLeft = surveyDaysLeft(survey.archivedAt, now);
        if (daysLeft === null || !survey.archivedAt) return [];
        return [
          {
            id: survey.surveyId,
            course: survey.subjectName,
            closesAt: new Date(Date.parse(survey.archivedAt) + SURVEY_GRACE_DAYS * DAY_MS),
            daysLeft,
            anonymous: false,
          },
        ];
      },
    );
  });
  protected readonly surveysLoading = this.pendingSurveys.isLoading;

  protected openSurvey(surveyId: string): void {
    const survey = this.pendingSurveys.value()?.find(item => item.surveyId === surveyId);
    if (survey) void this.router.navigate(['/courses', survey.cohortId, 'survey']);
  }

  private readonly inventories = rxResource({
    params: () => (this.hasBackpack() ? this.validatedCourses() : undefined),
    stream: ({ params }) =>
      params.length
        ? forkJoin(
            params.map(course =>
              this.accounting.getMyItems(course.id).pipe(
                map(inventory => ({
                  id: course.id,
                  name: course.name,
                  items: (inventory.items ?? []).filter(item => item.status !== 'CONSUMED').length,
                })),
                // error-toast-exempt: a course whose items cannot be read is left out.
                catchError(() => of(null)),
              ),
            ),
          )
        : of([]),
  });
  protected readonly backpackLoading = computed(
    () => (this.hasBackpack() && this.waitsForCourses()) || this.inventories.isLoading(),
  );
  protected readonly backpack = computed<GenericBackpackCourse[]>(() =>
    (this.inventories.hasValue() ? this.inventories.value() : []).flatMap(entry =>
      entry ? [entry] : [],
    ),
  );
  protected readonly backpackCourseId = signal('');
  /** Course the widget shows (the widget falls back to the first one), for its 3D backpack. */
  protected readonly backpackCourseName = computed(() => {
    const courses = this.backpack();
    return (courses.find(course => course.id === this.backpackCourseId()) ?? courses[0])?.name;
  });

  // The roadmap of every course is a large read: at most 2 at a time, and only with the
  // calendar on the board.
  private readonly roadmaps = rxResource({
    params: () => (this.hasCalendar() ? this.validatedCourses() : undefined),
    stream: ({ params }) =>
      from(params).pipe(
        mergeMap(
          course =>
            this.roadmapData.getRoadmap(course.id, undefined, { quiet: true }).pipe(
              map(roadmap => ({ course, roadmap })),
              // error-toast-exempt: a course whose roadmap cannot be read is left out.
              catchError(() => of(null)),
            ),
          ROADMAP_READS_AT_ONCE,
        ),
        toArray(),
      ),
  });
  protected readonly calendarLoading = computed(
    () => (this.hasCalendar() && this.waitsForCourses()) || this.roadmaps.isLoading(),
  );
  protected readonly calendarMonth = signal<Date | string | null>(new Date());
  protected readonly today = new Date();
  /** Closing dates of the visible roadmap nodes, and of the pending surveys. */
  protected readonly calendarEvents = computed<GenericCalendarEvent[]>(() => {
    const closings = (this.roadmaps.hasValue() ? this.roadmaps.value() : []).flatMap(entry =>
      entry
        ? visibleSections(entry.roadmap.sections).flatMap(section =>
            section.activities.flatMap(activity =>
              activity.availableUntil
                ? [
                    {
                      date: new Date(activity.availableUntil),
                      type: 'close' as const,
                      title: activity.name,
                      detail: entry.course.name,
                    },
                  ]
                : [],
            ),
          )
        : [],
    );
    const surveys = this.surveys().map(survey => ({
      date: survey.closesAt,
      type: 'survey' as const,
      title: this.i18n.t(`${KEY}.widgets.calendar.surveyCloses`),
      detail: survey.course,
    }));
    return [...closings, ...surveys];
  });

  /** Some widget on the board still reads its data, or waits to know which courses it reads. */
  private readonly widgetsLoading = computed(() => {
    const on = new Set(this.layout().map(item => item.id));
    return (
      (on.size > 0 && this.waitsForCourses()) ||
      (on.has('grades') && this.gradesLoading()) ||
      (on.has('attendance') && this.attendanceLoading()) ||
      (on.has('surveys') && this.surveysLoading()) ||
      (on.has('backpack') && this.backpackLoading()) ||
      (on.has('calendar') && this.calendarLoading())
    );
  });
  /**
   * First load of the home: the course cards and the board stay as skeletons until the stats of
   * the courses and the first data of every widget are in, so the whole home shows up at once.
   * Once shown it stays: a later read (another course, a new widget) uses its own skeleton.
   */
  protected readonly homeLoading = linkedSignal<boolean, boolean>({
    source: computed(() => this.statsLoading() || this.widgetsLoading()),
    computation: (loading, previous) => previous?.value !== false && loading,
  });

  protected openGrades(): void {
    void this.router.navigateByUrl('/attempts');
  }

  protected openAttendance(courseId: string): void {
    void this.router.navigate(['/courses', courseId, 'progress', 'attendance']);
  }

  protected openBackpack(courseId: string): void {
    void this.router.navigate(['/accounting', 'inventory'], { queryParams: { course: courseId } });
  }
}
