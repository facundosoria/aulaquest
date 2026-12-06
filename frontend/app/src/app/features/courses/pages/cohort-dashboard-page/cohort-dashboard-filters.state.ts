import { HttpResourceRef } from '@angular/common/http';
import {
  Signal,
  WritableSignal,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { map } from 'rxjs';

import { injectCurrentUrl } from '../../../../core/layout/navigation/navigation';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { BlockState, blockStateOf } from '../../../../core/utils/block-state';
import {
  CohortDashboardFilters,
  CohortDashboardQuery,
  CohortDates,
  CohortDashboardStudentOption,
  FROM_QUERY_PARAM,
  STUDENT_QUERY_PARAM,
  TO_QUERY_PARAM,
  defaultDashboardFilters,
  filtersFromQuery,
  filtersToQuery,
  periodProblem,
  sameDashboardFilters,
  upcomingStartOf,
} from '../../data-access/cohort-dashboard-filters';
import {
  CohortDashboardStudentService,
  StudentTarget,
} from '../../data-access/cohort-dashboard-student.service';
import { getParticipantDisplayName } from '../../data-access/cohort-participant.models';
import { RoadmapXpTimeline } from '../../data-access/cohort-progress.models';
import { CohortRosterService } from '../../data-access/cohort-roster.service';
import {
  StudentPeriodAttendance,
  countedClassesInPeriod,
  studentAttendanceInPeriod,
  studentXpAsSeries,
} from '../../data-access/cohort-student-period';
import { XpWeekRange, dayInStudentZone } from '../../data-access/cohort-xp-weeks';
import { errorStatus } from '../../data-access/http-error.utils';
import { StudentProgressLink, studentProgressLink } from '../../data-access/student-progress-link';
import type { DashboardBlock } from './cohort-dashboard-page.component';

/** Status Courses and Roadmap answer to someone who may not read what was asked. */
const FORBIDDEN = 403;

/** The filters of the summary tab, what they apply to and the blocks only a student has. */
export interface CohortDashboardFiltersState {
  /** Latest day that may be asked, fixed for the life of the page so a retry asks the same. */
  readonly today: string;
  /** The filters the tab opens with, and the ones "reset" goes back to: from the cohort dates. */
  readonly defaults: Signal<CohortDashboardFilters>;
  /** The filters as the person leaves them in the toolbar, valid or not. */
  readonly draft: WritableSignal<CohortDashboardFilters>;
  /** The period the reads ask for: always a valid one. */
  readonly period: Signal<XpWeekRange>;
  /**
   * First day of the cohort, `YYYY-MM-DD`, while it is after `today`; `null` once it started or
   * while its dates are not known. Until then the period has no classes or XP to show.
   */
  readonly upcomingStart: Signal<string | null>;
  readonly roster: DashboardBlock<readonly CohortDashboardStudentOption[]>;
  readonly students: Signal<readonly CohortDashboardStudentOption[]>;
  /** The student the numbers are filtered by; `null` for the whole cohort. */
  readonly student: Signal<CohortDashboardStudentOption | null>;
  /** The link named a student the roster of the cohort does not have; it was dropped. */
  readonly studentNotFound: Signal<boolean>;
  /** The cohort whose weekly XP is read: `undefined` while a student's series is shown instead. */
  readonly cohortXpId: Signal<string | undefined>;
  readonly progressLink: Signal<StudentProgressLink | null>;
  /**
   * Whether the attendance of the chosen student is offered. Courses answers its attendance reads
   * only with `course.attendances.read`, which the ADMIN pack lacks (CRS-AUTHZ3), the same rule
   * that hides the attendance tab of the cohort; without it nothing is read and nothing is drawn.
   */
  readonly canReadAttendance: Signal<boolean>;
  readonly attendance: DashboardBlock<StudentPeriodAttendance | null>;
  /** The weekly XP block of the cohort, or of the chosen student when there is one. */
  xpBlock(cohort: DashboardBlock<RoadmapXpTimeline>): DashboardBlock<RoadmapXpTimeline>;
  /** Takes a change of the toolbar; only a valid one reaches the URL and the reads. */
  change(next: CohortDashboardFilters): void;
}

/**
 * The progress link of a student kept inside the `/o/:slug` namespace of the screen (the same
 * `scopePath` rule as the layout), both the screen it opens and the summary "back" returns to.
 *
 * @param prefix the organization prefix of the current URL, `''` outside an organization
 * @param ref the cohort and the student
 * @returns the link, ready for `routerLink` and `queryParams`
 */
function scopedProgressLink(prefix: string, ref: StudentTarget): StudentProgressLink {
  const summaryPath = `/courses/${encodeURIComponent(ref.cohortId)}/dashboard`;
  const link = studentProgressLink(
    ref.cohortId,
    ref.studentId,
    scopeOrganizationPath(prefix, summaryPath),
  );
  const [root = '/courses', ...rest] = link.commands;
  return { ...link, commands: [scopeOrganizationPath(prefix, root), ...rest] };
}

/** The value of a read, or `undefined` while it has none (an errored read throws on `value()`). */
function valueOf<T>(resource: HttpResourceRef<T | undefined>): T | undefined {
  return resource.hasValue() ? resource.value() : undefined;
}

/**
 * The filters of the cohort summary, kept in the URL (`?student=&from=&to=`) like the other
 * filters of the course, so a reload or a shared link lands on the same view. The reads only ever
 * see the filters of the URL, which are valid by construction: while the toolbar holds a period
 * that cannot be asked for, nothing new is read and the toolbar says which period is on screen.
 *
 * A student is only applied once the roster says they are a student of the cohort, so a link with
 * any id never reaches Roadmap or Courses; once the roster answered without them, the id is taken
 * out of the URL and the toolbar says why. Must be called in an injection context.
 *
 * The default period comes from the dates of the cohort (see `defaultPeriod`). Every read waits for
 * `cohortId`, which is only set once the cohort of the URL is loaded, and the dates come with that
 * same cohort: no read ever asks a provisional period. Until then the toolbar shows the twelve-week
 * fallback without reading anything.
 *
 * @param cohortId the cohort the reads may run for, or `undefined` while they may not
 * @param cohortDates the days of that cohort, or `null` while they are not known
 */
export function createCohortDashboardFilters(
  cohortId: Signal<string | undefined>,
  cohortDates: Signal<CohortDates | null> = signal(null),
): CohortDashboardFiltersState {
  const route = inject(ActivatedRoute);
  const router = inject(Router);
  const currentUrl = injectCurrentUrl();
  const permissions = inject(PermissionsService);
  const roster = inject(CohortRosterService);
  const reads = inject(CohortDashboardStudentService);
  const today = dayInStudentZone();

  const query = toSignal(
    route.queryParamMap.pipe(
      map((params): CohortDashboardQuery => ({
        student: params.get(STUDENT_QUERY_PARAM),
        from: params.get(FROM_QUERY_PARAM),
        to: params.get(TO_QUERY_PARAM),
      })),
    ),
    { initialValue: {} },
  );
  const dates = computed<CohortDates | null>(
    () => {
      const cohort = cohortDates();
      return cohort ? { startDate: cohort.startDate, endDate: cohort.endDate } : null;
    },
    {
      equal: (first, second) =>
        first?.startDate === second?.startDate && first?.endDate === second?.endDate,
    },
  );
  const defaults = computed(() => defaultDashboardFilters(today, dates()), {
    equal: sameDashboardFilters,
  });
  const applied = computed(() => filtersFromQuery(query(), today, dates()), {
    equal: sameDashboardFilters,
  });
  const draft = linkedSignal(() => applied());
  const period = computed<XpWeekRange>(() => ({ from: applied().from, to: applied().to }), {
    equal: (first, second) => first.from === second.from && first.to === second.to,
  });

  /** Keeps the filters in the URL without adding a history entry. */
  const writeQuery = (queryParams: Params): void => {
    void router.navigate([], {
      relativeTo: route,
      queryParams,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  };

  const rosterRead = rxResource({
    params: () => cohortId(),
    stream: ({ params }) => roster.students(params),
  });
  const students = computed<readonly CohortDashboardStudentOption[]>(() =>
    (rosterRead.hasValue() ? rosterRead.value() : [])
      .map(participant => ({
        id: participant.userId,
        name: getParticipantDisplayName(participant),
      }))
      .sort((first, second) => first.name.localeCompare(second.name)),
  );
  const rosterState = computed<BlockState>(() =>
    cohortId() ? blockStateOf(rosterRead, rosterRead.hasValue()) : 'loading',
  );

  const student = computed<CohortDashboardStudentOption | null>(() => {
    const id = applied().studentId;
    return id ? (students().find(option => option.id === id) ?? null) : null;
  });
  /** A link names a student while the roster still loads: neither series is read meanwhile. */
  const studentPending = computed(() => !!applied().studentId && rosterState() === 'loading');

  const studentNotFound = signal(false);
  // Only a roster that answered can say the student is not there; a failed one keeps the id.
  effect(() => {
    const id = applied().studentId;
    if (!id || !cohortId() || rosterRead.isLoading() || !rosterRead.hasValue()) {
      return;
    }
    if (students().some(option => option.id === id)) {
      return;
    }
    untracked(() => {
      studentNotFound.set(true);
      writeQuery({ [STUDENT_QUERY_PARAM]: null });
    });
  });

  const target = computed<StudentTarget | undefined>(
    () => {
      const id = cohortId();
      const chosen = student();
      return id && chosen ? { cohortId: id, studentId: chosen.id } : undefined;
    },
    {
      equal: (first, second) =>
        first?.cohortId === second?.cohortId && first?.studentId === second?.studentId,
    },
  );

  const xpRead = reads.xpTimelineResource(target, period);
  const canReadAttendance = computed(() => permissions.can('readCourseAttendance'));
  const history = reads.attendanceHistoryResource(() =>
    canReadAttendance() ? target()?.cohortId : undefined,
  );
  /**
   * The statuses only matter when the student has classes that count in the period. Reading them
   * otherwise is avoided on purpose: Courses creates the default settings of a cohort on that read.
   */
  const needsStatuses = computed<boolean>(() => {
    const ref = target();
    const matrix = valueOf(history);
    return (
      !!ref &&
      !!matrix &&
      matrix.students.some(row => row.studentId === ref.studentId) &&
      countedClassesInPeriod(matrix, period()).length > 0
    );
  });
  const settings = reads.attendanceSettingsResource(() =>
    needsStatuses() ? target()?.cohortId : undefined,
  );

  const studentXp = blockOver([xpRead], () => {
    const ref = target();
    const value = valueOf(xpRead);
    return ref && value ? studentXpAsSeries(value, ref.cohortId) : undefined;
  });
  const attendance = blockOver<StudentPeriodAttendance | null>([history, settings], () => {
    const ref = target();
    const matrix = valueOf(history);
    if (!ref || !matrix) {
      return undefined;
    }
    if (!needsStatuses()) {
      return studentAttendanceInPeriod(matrix, [], ref.studentId, period());
    }
    const config = valueOf(settings);
    return config
      ? studentAttendanceInPeriod(matrix, config.statuses ?? [], ref.studentId, period())
      : undefined;
  });

  return {
    today,
    defaults,
    draft,
    period,
    upcomingStart: computed(() => upcomingStartOf(today, dates())),
    roster: {
      state: rosterState,
      data: students,
      forbidden: computed(
        () => rosterState() === 'error' && errorStatus(rosterRead.error()) === FORBIDDEN,
      ),
      reload: () => rosterRead.reload(),
    },
    students,
    student,
    studentNotFound,
    cohortXpId: computed(() => (student() || studentPending() ? undefined : cohortId())),
    progressLink: computed(() => {
      const ref = target();
      return ref ? scopedProgressLink(organizationPathPrefix(currentUrl()), ref) : null;
    }),
    canReadAttendance,
    attendance,
    xpBlock: cohort => ({
      state: computed(() => (target() ? studentXp.state() : cohort.state())),
      data: computed(() => (target() ? studentXp.data() : cohort.data())),
      forbidden: computed(() => (target() ? studentXp.forbidden() : cohort.forbidden())),
      reload: () => (target() ? studentXp.reload() : cohort.reload()),
    }),
    change: (next: CohortDashboardFilters): void => {
      draft.set(next);
      studentNotFound.set(false);
      if (
        periodProblem(next.from, next.to, today) !== null ||
        sameDashboardFilters(next, applied())
      ) {
        return;
      }
      writeQuery(filtersToQuery(next, today, dates()));
    },
  };
}

/**
 * A block drawn from one or more reads: it fails when any of them fails and is ready once the
 * value can be worked out from all of them. An idle read (nothing to ask) counts as done.
 *
 * @param resources the reads behind the block
 * @param value what the block shows, `undefined` while it cannot be worked out yet
 */
function blockOver<T>(
  resources: readonly HttpResourceRef<unknown>[],
  value: () => T | undefined,
): DashboardBlock<T> {
  const state = computed<BlockState>(() => {
    const states = resources.map(resource => blockStateOf(resource));
    if (states.includes('error')) {
      return 'error';
    }
    return states.includes('loading') || value() === undefined ? 'loading' : 'ready';
  });
  return {
    state,
    data: computed(() => (state() === 'ready' ? value() : undefined)),
    forbidden: computed(
      () =>
        state() === 'error' &&
        resources.some(resource => errorStatus(resource.error()) === FORBIDDEN),
    ),
    reload: () => resources.filter(resource => resource.error()).forEach(r => r.reload()),
  };
}
