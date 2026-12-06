import { ChangeDetectionStrategy, Component, Resource, computed, inject } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import { map } from 'rxjs';

import { GenericButton, GenericCallout, GenericEmptyState, GenericSelect } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import { TeacherPanelService } from '../../../admin/slices/16-teacher-panel/data-access/teacher-panel.service';
import {
  StudentCourseRef,
  StudentProgressService,
} from '../../../dashboard/data-access/student-progress.service';
import { RankingDataPort } from '../../../ranking/data-access/ranking-data.port';

import { AttendanceService } from '../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import { getParticipantDisplayName } from '../../data-access/cohort-participant.models';
import { CohortRosterService } from '../../data-access/cohort-roster.service';
import { RETURN_TO_QUERY_PARAM, safeReturnPath } from '../../data-access/student-progress-link';
import {
  ProgressBlockState,
  StudentProgressBlock,
  progressBlockStateOf,
  staffAttendanceClasses,
  staffAttendanceProgress,
  staffRankingProgress,
  staffStudentProgressView,
} from '../../data-access/student-progress.view';
import { BlockState, blockStateOf } from '../../../../core/utils/block-state';
import { errorStatus } from '../../data-access/http-error.utils';
import { CohortDashboardStudentService } from '../../data-access/cohort-dashboard-student.service';
import { RoadmapXpTimeline } from '../../data-access/cohort-progress.models';
import { studentXpAsSeries } from '../../data-access/cohort-student-period';
import { dayInStudentZone, lastIsoWeeksRange } from '../../data-access/cohort-xp-weeks';
import { CohortXpTimelineComponent } from '../../ui/cohort-xp-timeline/cohort-xp-timeline.component';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { StudentProgressViewComponent } from '../../ui/student-progress-view/student-progress-view.component';
import { StudentStaffAttendanceComponent } from '../../ui/student-staff-attendance/student-staff-attendance.component';
import { StudentStaffPracticalComponent } from '../../ui/student-staff-practical/student-staff-practical.component';
import { StudentStaffRiskComponent } from '../../ui/student-staff-risk/student-staff-risk.component';

/** Query parameter that carries the group a professor picked for a student with several. */
export const GROUP_QUERY_PARAM = 'group';

/** The trimmed text, or `undefined` when there is none (a blank parameter means "not given"). */
function nonBlank(value: string | null): string | undefined {
  const trimmed = value?.trim();
  return trimmed?.length ? trimmed : undefined;
}

/**
 * The value of a resource, or `undefined` while it has none. Reading `value()` of a resource in
 * error throws, which would take down every computed that depends on it; here a failed source is
 * just a missing one and its section shows its own error.
 */
function valueOf<T>(resource: Resource<T>): Exclude<T, undefined> | undefined {
  return resource.hasValue() ? (resource.value() as Exclude<T, undefined>) : undefined;
}

/**
 * Progress of one student in one course, read by the professor, manager or admin of the course.
 * It draws the same sections as the student's own "Mi progreso" from the explicit-student reads,
 * and adds the academic risk. Every section reads its own source and explains its own failure, so
 * one unavailable service does not hide the rest.
 */
@Component({
  selector: 'app-staff-student-progress-page',
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericSelect,
    CohortXpTimelineComponent,
    HelpHintComponent,
    PageComponent,
    StudentProgressViewComponent,
    StudentStaffAttendanceComponent,
    StudentStaffPracticalComponent,
    StudentStaffRiskComponent,
    TPipe,
  ],
  templateUrl: './staff-student-progress-page.component.html',
  styleUrl: './staff-student-progress-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StaffStudentProgressPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly facade = inject(CohortContextFacade);
  private readonly progressService = inject(StudentProgressService);
  private readonly accountingApi = inject(AccountingApiService);
  private readonly grades = inject(CohortGradesService);
  private readonly attendanceService = inject(AttendanceService);
  private readonly rankingPort = inject(RankingDataPort);
  private readonly roster = inject(CohortRosterService);
  private readonly teacherPanel = inject(TeacherPanelService);
  private readonly permissions = inject(PermissionsService);
  private readonly i18n = inject(I18nPort);

  /** Help of the screen, beside its title. */
  protected readonly help = COURSES_HELP_TOPICS;

  /**
   * Whether the caller may open the delivery and the evidence of an attempt. The practical backend
   * reserves it for the professor, so an admin or a manager reads the attempts (they come from
   * Motor) but gets no button.
   */
  readonly canReviewEvidence = computed<boolean>(() => this.permissions.can('viewAttemptEvidence'));

  /** Cohort of the route, resolved by the course shell. */
  readonly cohortId = computed<string | undefined>(() => {
    const id = this.facade.cohort()?.id?.trim();
    return id?.length ? id : undefined;
  });

  /** Course name shown above the sections. */
  readonly courseName = computed<string>(() => {
    const cohort = this.facade.cohort();
    return cohort ? cohortDisplayName(cohort).trim() : '';
  });

  /** User id of the student, from the route. It is the `studentId` the other services use. */
  readonly studentId = toSignal<string | undefined>(
    this.route.paramMap.pipe(map(params => nonBlank(params.get('studentId')))),
    { initialValue: undefined },
  );

  /** Group the professor picked, when the student has several. */
  private readonly pickedGroupId = toSignal<string | undefined>(
    this.route.queryParamMap.pipe(map(params => nonBlank(params.get(GROUP_QUERY_PARAM)))),
    { initialValue: undefined },
  );

  /** In-app path "back" goes to, when the screen that linked here asked for one. */
  private readonly returnPath = toSignal<string | undefined>(
    this.route.queryParamMap.pipe(map(params => safeReturnPath(params.get(RETURN_TO_QUERY_PARAM)))),
    { initialValue: undefined },
  );

  /** Where "back" goes: the screen that linked here, or else the participants of the course. */
  readonly backLink = computed<string | readonly string[]>(
    () => this.returnPath() ?? ['/courses', this.cohortId() ?? '', 'participants'],
  );

  /** The student as Courses knows them: name and groups. */
  readonly participant = this.roster.participantResource(() => {
    const cohortId = this.cohortId();
    const userId = this.studentId();
    return cohortId && userId ? { cohortId, userId } : undefined;
  });

  /**
   * Whether the roster answered and the student is not in it. It is different from a roster that is
   * still loading or failed: then the student is not known to be missing and the sections load as
   * usual.
   */
  readonly notInCourse = computed<boolean>(
    () =>
      !this.participant.isLoading() &&
      this.participant.hasValue() &&
      this.participant.value() === null,
  );

  /** Cohort the cohort-wide reads ask for; none when the student is not in it, so nothing is read. */
  private readonly readCohortId = computed<string | undefined>(() =>
    this.notInCourse() ? undefined : this.cohortId(),
  );

  /** Name of the student for the title; empty while unknown. */
  readonly studentName = computed<string>(() => {
    const participant = valueOf(this.participant);
    if (!participant) {
      return '';
    }
    const name = getParticipantDisplayName(participant);
    return name === '—' ? '' : name;
  });

  /** The `h1`: it names the student once the roster knows them. */
  readonly title = computed<string>(() => {
    this.i18n.lang();
    const name = this.studentName();
    return name
      ? this.i18n.t('dashboard.studentProgress.staff.titleNamed', { name })
      : this.i18n.t('dashboard.studentProgress.staff.title');
  });

  /** Course and what the screen shows, under the title. */
  readonly subtitle = computed<string>(() => {
    this.i18n.lang();
    const what = this.i18n.t('dashboard.studentProgress.staff.subtitle');
    const course = this.courseName();
    return course ? `${course} · ${what}` : what;
  });

  /** Groups of the student. Roadmap asks to pick one only when there is more than one. */
  readonly groups = computed(() => valueOf(this.participant)?.groups ?? []);

  /** Options of the group selector. */
  readonly groupOptions = computed(() =>
    this.groups().map(group => ({ value: group.id, label: group.name })),
  );

  /** Group to send to Roadmap: the picked one if it is one of the student's, else none. */
  readonly groupId = computed<string | undefined>(() => {
    const picked = this.pickedGroupId();
    return picked && this.groups().some(group => group.id === picked) ? picked : undefined;
  });

  /** A student with several groups needs one picked before Roadmap can answer. */
  readonly needsGroup = computed<boolean>(
    () => this.groups().length > 1 && this.groupId() === undefined,
  );

  /** Student and course every explicit-student read needs. */
  private readonly studentRef = computed<StudentCourseRef | undefined>(() => {
    const courseId = this.readCohortId();
    const studentId = this.studentId();
    return courseId && studentId ? { courseId, studentId } : undefined;
  });

  /** Reference for the progress read: it waits for the groups, and for a pick when one is needed. */
  private readonly progressRef = computed<StudentCourseRef | undefined>(() => {
    const ref = this.studentRef();
    if (!ref || this.participant.isLoading() || this.needsGroup()) {
      return undefined;
    }
    const groupId = this.groupId();
    return groupId ? { ...ref, groupId } : ref;
  });

  /** XP, streak and node statuses of the student in the course. */
  readonly progress = this.progressService.progressResource(this.progressRef);

  /** Weeks the personal XP series covers. */
  private readonly xpRange = lastIsoWeeksRange(dayInStudentZone());

  /** Weekly XP of the student (Roadmap). */
  readonly xpRead = inject(CohortDashboardStudentService).xpTimelineResource(
    () => {
      const ref = this.studentRef();
      return ref ? { cohortId: ref.courseId, studentId: ref.studentId } : undefined;
    },
    () => this.xpRange,
  );

  /** A 4xx other than 403 (a student without an active enrolment) is an empty series, not a failure. */
  private readonly xpEmpty = computed<boolean>(() => {
    const status = errorStatus(this.xpRead.error());
    return status >= 400 && status < 500 && status !== 403;
  });

  /** The series as the chart takes it; `NO_DATA` when Roadmap has nothing for the student. */
  readonly xpTimeline = computed<RoadmapXpTimeline | undefined>(() => {
    const courseId = this.studentRef()?.courseId ?? '';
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

  /** Roadmap refused the series (403): there is nothing to retry. */
  readonly xpForbidden = computed<boolean>(() => errorStatus(this.xpRead.error()) === 403);

  readonly xpState = computed<BlockState>(() =>
    this.xpEmpty() ? 'ready' : blockStateOf(this.xpRead, this.xpRead.hasValue()),
  );

  /** Level and XP bar; Roadmap lets only an admin and the professor of the course read it. */
  readonly level = this.progressService.studentLevelResource(this.studentRef);

  /** Coins and lives of the student in the course, from Accounting. */
  readonly account = this.accountingApi.studentAccountResource(this.studentRef);

  /** Grade Motor computed for the student. */
  readonly grade = this.grades.studentBreakdown(() => {
    const ref = this.studentRef();
    return ref ? { cohortId: ref.courseId, studentId: ref.studentId } : undefined;
  });

  /** Attendance of the whole cohort; the student's row is picked from it. */
  readonly attendance = this.attendanceService.history(() => this.readCohortId());

  /** Statuses of the cohort: the history leaves them out and the per-class marks need them. */
  readonly attendanceSettings = this.attendanceService.settings(() => this.readCohortId());

  /** Course ranking; the port returns the staff view for a professor session. */
  readonly ranking = rxResource({
    params: () => this.readCohortId(),
    stream: ({ params }) => this.rankingPort.getRanking(params),
  });

  /** Teacher panel of the course, where Backoffice publishes the risk of each student. */
  readonly panel = this.teacherPanel.panelResource(() => this.readCohortId());

  /** Row of the student in the teacher panel. */
  private readonly panelStudent = computed(
    () => valueOf(this.panel)?.students.find(row => row.studentId === this.studentId()) ?? null,
  );

  /** State of every section of the shared view, computed from its own request. */
  private readonly states = computed<Record<StudentProgressBlock, ProgressBlockState>>(() => {
    const studentId = this.studentId() ?? '';
    return {
      roadmap: progressBlockStateOf(this.progress, this.progress.hasValue()),
      level: progressBlockStateOf(this.level, this.level.hasValue()),
      account: progressBlockStateOf(this.account, this.account.hasValue()),
      grade: progressBlockStateOf(this.grade, this.grade.hasValue()),
      attendance: progressBlockStateOf(
        this.attendance,
        staffAttendanceProgress(valueOf(this.attendance) ?? null, studentId) !== null,
      ),
      ranking: progressBlockStateOf(
        this.ranking,
        staffRankingProgress(valueOf(this.ranking) ?? null, studentId) !== null,
      ),
    };
  });

  /** State of the risk section. */
  private readonly riskState = computed<ProgressBlockState>(() =>
    progressBlockStateOf(this.panel, this.panelStudent() !== null),
  );

  /**
   * State of the attendance by class. It needs two reads, the history and the statuses, so it
   * fails or loads if either does, it is forbidden when one of them refuses the reader, and it is
   * empty when the student or the statuses are missing.
   */
  private readonly attendanceClassesState = computed<ProgressBlockState>(() => {
    const history = progressBlockStateOf(this.attendance, this.attendance.hasValue());
    const settings = progressBlockStateOf(
      this.attendanceSettings,
      this.attendanceSettings.hasValue(),
    );
    if (history === 'forbidden' || settings === 'forbidden') {
      return 'forbidden';
    }
    if (history === 'error' || settings === 'error') {
      return 'error';
    }
    if (history === 'loading' || settings === 'loading') {
      return 'loading';
    }
    const classes = staffAttendanceClasses(
      valueOf(this.attendance) ?? null,
      valueOf(this.attendanceSettings)?.statuses,
      this.studentId() ?? '',
    );
    return classes === null ? 'empty' : 'ready';
  });

  /** Screen model, with the wire models mapped once. */
  readonly view = computed(() =>
    staffStudentProgressView(
      {
        studentId: this.studentId() ?? '',
        progress: valueOf(this.progress) ?? null,
        level: valueOf(this.level) ?? null,
        grade: valueOf(this.grade) ?? null,
        accountState: valueOf(this.account) ?? null,
        attendanceHistory: valueOf(this.attendance) ?? null,
        attendanceStatuses: valueOf(this.attendanceSettings)?.statuses ?? null,
        rankingView: valueOf(this.ranking) ?? null,
        student: this.panelStudent(),
      },
      this.states(),
      this.riskState(),
      this.attendanceClassesState(),
    ),
  );

  /** Keeps the pick in the URL, so the link can be shared and survives a refresh. */
  chooseGroup(groupId: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { [GROUP_QUERY_PARAM]: groupId || null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** Reloads every section that failed, keeping the ones that already answered. */
  retry(): void {
    this.participant.reload();
    this.progress.reload();
    this.level.reload();
    this.account.reload();
    this.grade.reload();
    this.attendance.reload();
    this.attendanceSettings.reload();
    this.ranking.reload();
    this.panel.reload();
    this.xpRead.reload();
  }
}
