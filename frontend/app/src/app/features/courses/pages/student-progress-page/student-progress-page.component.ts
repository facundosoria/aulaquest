import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { forkJoin, map, of } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { AuthService } from '../../../../core/auth/auth.service';

import { AccountingService } from '../../../accounting/data-access/accounting.service';
import {
  StudentCourseRef,
  StudentProgressService,
} from '../../../dashboard/data-access/student-progress.service';
import { RankingDataPort } from '../../../ranking/data-access/ranking-data.port';

import { AttendanceService } from '../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { MembershipRole } from '../../data-access/course-cohort.models';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { CourseGradeBreakdown } from '../../data-access/cohort-grades.models';
import {
  AttemptLifeOutcomeService,
  LIST_LIFE_OUTCOME_OPTIONS,
} from '../../../challenges/data-access/attempt-life-outcome.service';
import {
  ProgressBlockState,
  StudentProgressBlock,
  progressBlockStateOf,
  rankingProgress,
  studentProgressView,
} from '../../data-access/student-progress.view';
import { BlockState, blockStateOf } from '../../../../core/utils/block-state';
import { errorStatus } from '../../data-access/http-error.utils';
import { CohortDashboardStudentService } from '../../data-access/cohort-dashboard-student.service';
import { RoadmapXpTimeline } from '../../data-access/cohort-progress.models';
import { studentXpAsSeries } from '../../data-access/cohort-student-period';
import {
  dayInStudentZone,
  lastIsoWeeksRange,
  parseIsoWeek,
  XpWeekRange,
} from '../../data-access/cohort-xp-weeks';
import { XpPeriodUnit, getQueryRangeForSelection } from '../../data-access/cohort-xp-filter';
import { CohortXpTimelineComponent } from '../../ui/cohort-xp-timeline/cohort-xp-timeline.component';
import { CourseStreaksService } from '../../data-access/course-streaks.service';
import { courseStreakBlocks } from '../../data-access/course-streaks.view';
import { courseErrorMessage } from '../../data-access/http-error.utils';
import { CourseStreakProgressComponent } from '../../ui/course-streak-progress/course-streak-progress.component';
import { StudentProgressViewComponent } from '../../ui/student-progress-view/student-progress-view.component';

/**
 * "Mi progreso" of the signed-in student in one course. Every section reads its own source and
 * explains its own failure, so one unavailable service does not hide the rest.
 */
@Component({
  selector: 'app-student-progress-page',
  imports: [CohortXpTimelineComponent, CourseStreakProgressComponent, StudentProgressViewComponent],
  template: `
    <app-student-progress-view
      [view]="view()"
      [cohortId]="cohortId() ?? ''"
      [weekXp]="weekXp()"
      (retry)="retry()"
    >
      <app-cohort-xp-timeline
        class="student-progress-xp"
        progressActivity
        [state]="xpState()"
        [timeline]="xpTimeline()"
        [student]="studentName()"
        [own]="true"
        [startOpen]="true"
        [showFilters]="true"
        [cohortStartDate]="cohortStartDate()"
        [chartType]="'bar'"
        [forbidden]="xpForbidden()"
        (filterRangeChange)="onXpFilterChange($event)"
        (retry)="xpRead.reload()"
      />
      <app-course-streak-progress
        progressStreaks
        [blocks]="streakBlocks()"
        [loading]="streaks.isLoading()"
        [error]="streakError()"
        [retryAllowed]="streakRetryAllowed()"
        (retry)="streaks.reload()"
      />
    </app-student-progress-view>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentProgressPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly auth = inject(AuthService);
  private readonly progressService = inject(StudentProgressService);
  private readonly accounting = inject(AccountingService);
  private readonly grades = inject(CohortGradesService);
  private readonly attendanceService = inject(AttendanceService);
  private readonly rankingPort = inject(RankingDataPort);

  /** Cohort of the route, resolved by the course shell. */
  readonly cohortId = computed<string | undefined>(() => {
    const id = this.facade.cohort()?.id?.trim();
    return id?.length ? id : undefined;
  });

  /** This page belongs to a student member: any other role does not even ask for progress. */
  private readonly isStudentMember = computed(
    () => this.facade.membership()?.role === MembershipRole.Student,
  );

  /** Student and course the progress read needs; the signed-in student is `me`. */
  private readonly progressRef = computed<StudentCourseRef | undefined>(() => {
    const courseId = this.cohortId();
    const studentId = this.auth.currentUser()?.id?.trim();
    return this.isStudentMember() && courseId && studentId ? { courseId, studentId } : undefined;
  });

  private readonly streakService = inject(CourseStreaksService);
  private readonly permissions = inject(PermissionsService);
  private readonly i18n = inject(I18nPort);
  readonly streaks = this.streakService.progressResource(() =>
    this.isStudentMember() && this.permissions.can('viewOwnAttempts') ? this.cohortId() : undefined,
  );
  readonly streakBlocks = computed(() =>
    courseStreakBlocks(this.streaks.hasValue() ? this.streaks.value() : undefined),
  );
  readonly streakError = computed(() => {
    this.i18n.lang();
    const error = this.streaks.error();
    return error
      ? courseErrorMessage(error, this.i18n, {
          fallbackKey: 'courses.streaks.progress.error',
          byStatus: {
            403: 'courses.streaks.errors.progressForbidden',
            404: 'courses.streaks.errors.progressNotFound',
          },
        })
      : '';
  });
  readonly streakRetryAllowed = computed(
    () => ![403, 404].includes(errorStatus(this.streaks.error())),
  );

  /** XP, streak and node statuses of the student in the course. */
  readonly progress = this.progressService.progressResource(this.progressRef);

  /** Level and XP bar, resolved by Roadmap against the level curve. */
  readonly level = this.progressService.ownLevelResource(() =>
    this.isStudentMember() ? this.cohortId() : undefined,
  );

  /** Coins and lives of the course, from Accounting. */
  private readonly accountResource = this.accounting.userAccounting;

  /** Balance of this course; Accounting leaves out the courses it cannot read. */
  readonly account = computed(() => {
    const courseId = this.cohortId();
    return courseId && this.accountResource.hasValue()
      ? (this.accountResource.value()?.courses.find(course => course.courseId === courseId) ?? null)
      : null;
  });

  /** Grade Motor computed for the signed-in student. */
  readonly grade = this.grades.ownBreakdown(() => this.cohortId());

  private readonly lifeOutcomes = inject(AttemptLifeOutcomeService);

  /** Counted attempts whose lives result is confirmed: only these may show their score. */
  private readonly confirmedAttempts = rxResource({
    params: () => (this.grade.hasValue() ? this.grade.value() : undefined),
    stream: ({ params }) => {
      const ids = [
        ...new Set(
          (params?.challenges ?? [])
            .map(challenge => challenge.countedAttemptId)
            .filter((id): id is string => !!id),
        ),
      ];
      return ids.length
        ? forkJoin(
            ids.map(id =>
              this.lifeOutcomes
                .resolve(id, LIST_LIFE_OUTCOME_OPTIONS)
                .pipe(map(outcome => (outcome.kind === 'confirmed' ? id : null))),
            ),
          ).pipe(map(confirmed => confirmed.filter((id): id is string => id !== null)))
        : of([] as string[]);
    },
  });

  /**
   * The breakdown without any score whose attempt has not confirmed its lives yet. While the
   * confirmation is pending or fails, that challenge reads as pending and the final score is
   * withheld, so the course progress never shows a grade before the attempt page does.
   */
  readonly safeGrade = computed<CourseGradeBreakdown | null>(() => {
    if (!this.grade.hasValue()) return null;
    const breakdown = this.grade.value();
    if (!breakdown) return null;
    const confirmed = new Set(
      this.confirmedAttempts.isLoading() || !this.confirmedAttempts.hasValue()
        ? []
        : this.confirmedAttempts.value(),
    );
    let withheld = false;
    const challenges = breakdown.challenges.map(challenge => {
      const hasResult =
        challenge.countedScore !== null ||
        challenge.verdict === 'PASSED' ||
        challenge.verdict === 'FAILED';
      if (!hasResult || (challenge.countedAttemptId && confirmed.has(challenge.countedAttemptId))) {
        return challenge;
      }
      withheld = true;
      return {
        ...challenge,
        countedScore: null,
        bestScore: null,
        verdict: null,
        pendingCorrection: true,
        attempts: [],
      };
    });
    return withheld
      ? { ...breakdown, challenges, finalScore: null, status: 'IN_PROGRESS' }
      : breakdown;
  });

  /** Attendance history of the signed-in student. */
  readonly attendance = this.attendanceService.myHistory(() => this.cohortId());

  /** Course ranking; the port returns the student view for a student session. */
  readonly ranking = rxResource({
    params: () => this.cohortId(),
    stream: ({ params }) => this.rankingPort.getRanking(params),
  });

  /** Cohort start date for antiquity bound in filters. */
  readonly cohortStartDate = computed<string | undefined>(() => {
    return this.facade.cohort()?.startDate;
  });

  /** Weeks the personal XP series covers for fixed weekly view and weekXp. */
  private readonly xpRange = lastIsoWeeksRange(dayInStudentZone());

  /** Dynamic query range determined by the period and range filters. */
  private readonly dynamicRange = signal<XpWeekRange>(
    getQueryRangeForSelection('week', '12', dayInStudentZone()),
  );

  onXpFilterChange(event: { unit: XpPeriodUnit; target: string }): void {
    const today = dayInStudentZone();
    const range = getQueryRangeForSelection(event.unit, event.target, today);
    const start = this.cohortStartDate();
    if (start && range.from < start) {
      this.dynamicRange.set({ from: start, to: range.to });
      return;
    }
    this.dynamicRange.set(range);
  }

  /** Weekly XP of the student (Roadmap), driven by the selected filter range. */
  readonly xpRead = inject(CohortDashboardStudentService).xpTimelineResource(
    () => {
      const ref = this.progressRef();
      return ref ? { cohortId: ref.courseId, studentId: ref.studentId } : undefined;
    },
    () => this.dynamicRange(),
  );

  /** A 4xx other than 403 (a student without an active enrolment) is an empty series, not a failure. */
  private readonly xpEmpty = computed<boolean>(() => {
    const status = errorStatus(this.xpRead.error());
    return status >= 400 && status < 500 && status !== 403;
  });

  /** The series as the chart takes it; `NO_DATA` when Roadmap has nothing for the student. */
  readonly xpTimeline = computed<RoadmapXpTimeline | undefined>(() => {
    const courseId = this.progressRef()?.courseId ?? '';
    if (this.xpEmpty()) {
      return {
        courseId,
        generatedAt: '',
        granularity: 'week',
        ...this.xpRange,
        status: 'NO_DATA',
        points: [],
      };
    }
    return this.xpRead.hasValue() ? studentXpAsSeries(this.xpRead.value(), courseId) : undefined;
  });

  /**
   * XP of the week that holds today: the last week of the series when it reaches today. `null`
   * while the series is unknown or Roadmap hides it, so the screen never shows a 0 it did not get.
   */
  readonly weekXp = computed<number | null>(() => {
    const timeline = this.xpTimeline();
    if (timeline?.status !== 'AVAILABLE') {
      return null;
    }
    const last = timeline.points.at(-1);
    const week = last ? parseIsoWeek(last.period) : null;
    const today = this.xpRange.to;
    const holdsToday = !!week && week.monday <= today && today <= week.sunday;
    return holdsToday && typeof last?.xpTotal === 'number' ? last.xpTotal : null;
  });

  /** Roadmap refused the series (403): there is nothing to retry. */
  readonly xpForbidden = computed<boolean>(() => errorStatus(this.xpRead.error()) === 403);

  readonly xpState = computed<BlockState>(() =>
    this.xpEmpty() ? 'ready' : blockStateOf(this.xpRead, this.xpRead.hasValue()),
  );

  /** Name the chart title carries, so the series is never taken for the cohort's. */
  readonly studentName = computed<string>(() => {
    const user = this.auth.currentUser();
    return user ? `${user.firstName} ${user.lastName}`.trim() : '';
  });

  /** State of every section, computed from its own request. */
  readonly states = computed<Record<StudentProgressBlock, ProgressBlockState>>(() => ({
    roadmap: progressBlockStateOf(this.progress, this.progress.hasValue()),
    level: progressBlockStateOf(this.level, this.level.hasValue()),
    account: progressBlockStateOf(this.accountResource, this.account() !== null),
    grade: progressBlockStateOf(this.grade, this.grade.hasValue()),
    attendance: progressBlockStateOf(this.attendance, this.attendance.hasValue()),
    ranking: progressBlockStateOf(
      this.ranking,
      this.ranking.hasValue() && rankingProgress(this.ranking.value()) !== null,
    ),
  }));

  /** Screen model, with the wire models mapped once. */
  readonly view = computed(() =>
    studentProgressView(
      {
        progress: this.progress.hasValue() ? this.progress.value() : null,
        level: this.level.hasValue() ? this.level.value() : null,
        account: this.account(),
        grade: this.safeGrade(),
        attendance: this.attendance.hasValue() ? this.attendance.value() : null,
        ranking: this.ranking.hasValue() ? this.ranking.value() : null,
      },
      this.states(),
    ),
  );

  /** Reloads every section that failed, keeping the ones that already answered. */
  retry(): void {
    this.progress.reload();
    this.level.reload();
    this.accountResource.reload();
    this.grade.reload();
    this.confirmedAttempts.reload();
    this.attendance.reload();
    this.ranking.reload();
    this.xpRead.reload();
    this.streaks.reload();
  }
}
