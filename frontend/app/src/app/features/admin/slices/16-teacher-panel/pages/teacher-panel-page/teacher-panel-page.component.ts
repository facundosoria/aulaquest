import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  LOCALE_ID,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCoinCounter,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericLevelBadge,
  GenericProgress,
  GenericSkeleton,
  GenericSubtitle,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { RegionalFormatService } from '../../../../../../core/format';
import { studentProgressLink } from '../../../../../courses/data-access/student-progress-link';
import { backofficeErrorText } from '../../../08-resilience-error-api';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../../../core/organization/organization-route.util';
import { ToastService } from '../../../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { BackofficeStatusService } from '../../../07-admin-dashboard-shell/data-access/backoffice-status.service';
import { serviceWhenAllowed } from '../../../07-admin-dashboard-shell/data-access/when-allowed';
import { FreshnessHeaderBadgeComponent } from '../../../06-ingestion-monitor/ui/freshness-header-badge/freshness-header-badge.component';
import { KpiDashboardService } from '../../../15-kpi-dashboard/data-access/kpi-dashboard.service';
import {
  RiskFilter,
  TeacherPanel,
  TrendFilter,
  countTrends,
  filterByName,
  filterByTrend,
  filterStudents,
  mergeLiveFreshness,
  sortStudentsByUrgency,
  toFreshnessStats,
  toIdentityMap,
} from '../../data-access/teacher-panel.models';
import { createAttentionState } from '../../data-access/teacher-panel.attention-state';
import { TeacherPanelService } from '../../data-access/teacher-panel.service';
import { MANUAL_ALERT_MAX_SELECTED_STUDENTS } from '../../../14-alerts/data-access/alerts.models';
import { TEACHER_PANEL_HELP_TOPICS } from '../../help-topics';
import {
  DETAIL_ACTION,
  REMIND_ACTION,
  buildStudentTableActions,
  StudentRowView,
  buildStudentTableColumns,
  describePanelFailure,
  hasGamificationData,
  isAccessDenied,
  livesSourceNoteKey,
  platformRowKey,
  riskFilterItems,
  rowStudentIds,
  sameIds,
  toCourseHeading,
  toRiskFilter,
  toStudentRows,
  toTableRows,
  toTrendFilter,
  trendFilterItems,
} from '../../data-access/teacher-panel.view';
import { TeacherPanelAttentionListComponent } from '../../ui/attention-list/attention-list.component';
import { TeacherPanelCourseFormComponent } from '../../ui/course-form/course-form.component';
import { TeacherPanelFilterMenuComponent } from '../../ui/filter-menu/filter-menu.component';
import { TeacherPanelLivesHeartsComponent } from '../../ui/lives-hearts/lives-hearts.component';
import { ManualNoticeDrawerComponent } from '../../ui/manual-notice-drawer/manual-notice-drawer.component';
import { TeacherPanelRiskSummaryComponent } from '../../ui/risk-summary/risk-summary.component';
import { TeacherPanelStudentComparatorComponent } from '../../ui/student-comparator/student-comparator.component';
import { TeacherPanelStudentDetailComponent } from '../../ui/student-detail/student-detail.component';
import { TeacherPanelCourseInsightsComponent } from '../course-insights/course-insights.component';

/** How often the panel is read again while a course stays on screen. */
export const PANEL_REFRESH_MS = 60_000;

/** How often the freshness of the sources behind the panel is read: a light read, not the panel. */
export const FRESHNESS_REFRESH_MS = 5_000;

/** Ticks of the freshness between two tries after a failed read: once a minute, like the panel. */
const FRESHNESS_RETRY_TICKS = PANEL_REFRESH_MS / FRESHNESS_REFRESH_MS;

/**
 * Letters a search needs before it looks for anyone. One letter is in nearly every name, so it
 * would ask users-service for every student of the course and still tell the teacher nothing.
 */
export const SEARCH_MIN_LENGTH = 2;

/** What `scope` holds for the whole platform: a text no course id has. */
const PLATFORM_SCOPE = '*platform*';

/**
 * Smart page of the teacher panel (HU12). The course comes from the `courseId` route parameter
 * (`withComponentInputBinding`), so asking for another course reloads the panel without leaving
 * the page. It lists the students of the course most urgent first, filtered by risk level, with
 * their name and email looked up in users-service for the students on screen, and shows how fresh
 * the data behind them is. The teacher can search them by name: that asks for the name of every
 * student of the course, not only the ten on screen. A professor outside the course gets a 403 and
 * no data. There is no refresh button: the panel is read again by itself every minute, in silence,
 * and a read that fails keeps the last data on screen with a note. The freshness badge follows the
 * sources every five seconds with a light read of its own.
 *
 * Under the table it lists the students who need attention first, with the reason in words, then
 * the summary of the course and its insights (`TeacherPanelCourseInsightsComponent`), which read
 * the report engine on their own: whatever happens to them, the table stays.
 */
@Component({
  selector: 'app-teacher-panel-page',
  imports: [
    FreshnessHeaderBadgeComponent,
    GenericBadge,
    GenericCoinCounter,
    GenericIcon,
    GenericLevelBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericProgress,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericSubtitle,
    GenericTitle,
    HelpHintComponent,
    ManualNoticeDrawerComponent,
    TeacherPanelAttentionListComponent,
    TeacherPanelCourseFormComponent,
    TeacherPanelCourseInsightsComponent,
    TeacherPanelFilterMenuComponent,
    TeacherPanelLivesHeartsComponent,
    TeacherPanelRiskSummaryComponent,
    TeacherPanelStudentComparatorComponent,
    TeacherPanelStudentDetailComponent,
    TPipe,
  ],
  providers: [UserLookupService],
  templateUrl: './teacher-panel-page.component.html',
  styleUrl: './teacher-panel-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelPageComponent {
  /** Help of the heading of the page. */
  protected readonly help = TEACHER_PANEL_HELP_TOPICS;

  private readonly router = inject(Router);
  private readonly teacherPanel = inject(TeacherPanelService);
  private readonly userLookup = inject(UserLookupService);
  private readonly locale = inject(LOCALE_ID);
  private readonly format = inject(RegionalFormatService);
  private readonly document = inject(DOCUMENT);

  /**
   * On a professor's tab of a course (`courses/:cohortId/teacher-panel`) the course is the cohort:
   * the names are read through the cohort endpoint. Elsewhere the general profile lookup stays.
   */
  private readonly scopeLookupToCohort = effect(() => {
    const cohortId = this.inCourse() ? this.courseId()?.trim() : undefined;
    // Nullish, not logical or: an empty id would survive as '' instead of null. The lookup
    // reads the cohort by truthiness, so both reach the general profile either way, and the
    // linter asks for the safer operator.
    this.userLookup.scopeToCohort(cohortId ?? null);
  });
  private readonly permissions = inject(PermissionsService);
  private readonly toastService = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly catalog = inject(AdminCourseCatalogService);
  private readonly backofficeStatus = inject(BackofficeStatusService);
  private readonly injector = inject(Injector);
  /**
   * The platform KPIs answer 403 to anyone but an ADMIN, and the service reads as soon as it exists,
   * so only an ADMIN even creates it. The permission follows the snapshot, which can still be on its
   * way when the page is built: the service is there from the moment it holds.
   */
  private readonly kpiDashboard = serviceWhenAllowed(this.injector, KpiDashboardService, () =>
    this.permissions.can('viewPlatformKpis'),
  );

  /** Course from the `reports/teacher/:courseId` route; absent on `reports/teacher`. */
  readonly courseId = input<string | undefined>(undefined);

  /**
   * Whether the panel is a tab of the course of a professor (`courses/:cohortId/teacher-panel`):
   * the course is the one of the tab, so there is no picker, no panel of the whole platform and
   * the links come back to that tab. The course layout owns the h1, so the heading is an h2.
   */
  readonly inCourse = input(false);

  /**
   * Whether picking a course opens it in its own tab (`courses/:id/teacher-panel`): the picker of a
   * professor, whose panel lives in the course. The Backoffice staff stays on `reports/teacher`.
   */
  readonly pickerOpensCourseTab = input(false);

  /**
   * Courses the overview already knows (by its alerts and KPIs), offered only when the T02 catalog
   * failed. With the catalog in, the list stays the catalog's: an alert or KPI of a course it does
   * not list would only add an unnamed option.
   */
  readonly knownCourseIds = computed<readonly string[]>(() => {
    if (this.catalog.state() !== 'error') {
      return [];
    }
    const ids = new Set<string>();
    for (const alert of this.backofficeStatus.alerts()) {
      if (alert.courseId && alert.courseId !== 'ALL') {
        ids.add(alert.courseId);
      }
    }
    for (const kpi of this.kpiDashboard()?.courseKpis() ?? []) {
      if (kpi.courseId && kpi.courseId !== 'ALL') {
        ids.add(kpi.courseId);
      }
    }
    return [...ids].sort();
  });

  /** Risk level the panel opens filtered by (`?risk=RED`), as the overview links to it. */
  readonly risk = input<string | undefined>(undefined);

  /** Whether the role may read the panel of every course together. */
  readonly canSeePlatform = computed(() => this.permissions.can('viewPlatformTeacherPanel'));

  /**
   * An account that only holds the organization-wide code reads the panel of every course together
   * and nothing of a single course (its endpoint asks `backoffice.reports.read`): it is not offered
   * the course picker, and a course in the URL is not read for it (#1716).
   */
  readonly aggregateOnly = computed(
    () => !this.inCourse() && this.canSeePlatform() && !this.permissions.can('viewTeacherPanel'),
  );

  /**
   * The course to show: the route parameter without spaces, or undefined when there is none, or
   * when the account has no course panel to read.
   */
  readonly course = computed(() => {
    if (this.aggregateOnly()) {
      return undefined;
    }
    const course = this.courseId()?.trim();
    return course === '' ? undefined : course;
  });

  /**
   * The panel of the whole platform: `reports/teacher` without a course, for a role that may read
   * it. Any other role still has to pick a course.
   */
  readonly isPlatform = computed(() => !this.inCourse() && this.canSeePlatform() && !this.course());

  /**
   * What is on screen, the course or the whole platform: the filters, the search, the open detail
   * and the page of the table start again when it changes.
   */
  private readonly scope = computed(() => (this.isPlatform() ? PLATFORM_SCOPE : this.course()));

  readonly panelResource = this.teacherPanel.panelResource(
    () => this.course(),
    () => this.isPlatform(),
  );

  /** Names of the courses of the catalog, for the course column of the panel of the platform. */
  private readonly courseNames = computed(
    () => new Map(this.catalog.entries().map(entry => [entry.id, entry.name])),
  );

  /**
   * Whether the list of courses is still on its way: not asked for yet by a role that gets one, or
   * asked and not answered. A role that gets none (or a list that failed) is not waiting for it.
   */
  private readonly courseListPending = computed(() => {
    const state = this.catalog.state();
    return (
      state === 'loading' || (state === 'idle' && this.permissions.can('pickTeacherPanelCourse'))
    );
  });

  /** The course on screen as the course catalog has it, so its name needs no extra request. */
  private readonly listedCourse = computed(() => {
    const course = this.course();
    const entry = course ? this.catalog.entries().find(candidate => candidate.id === course) : null;
    return entry
      ? {
          courseBaseName: entry.name,
          status: entry.status,
          startDate: entry.startDate,
          endDate: entry.endDate,
        }
      : undefined;
  });

  /**
   * The course on screen read by its id, only when the catalog cannot name it: a course that is not
   * the user's. It waits for the catalog, so a course the catalog names sends nothing more. An
   * ADMIN never sends it: T02 answers it with a 403 to them until tpi-course#139, so a course the
   * catalog does not list reads as an unnamed course.
   */
  readonly courseResource = this.teacherPanel.courseResource(() =>
    this.listedCourse() || this.courseListPending() ? undefined : this.course(),
  );

  /**
   * The course on screen by its name, status and dates, instead of its identifier; the identifier
   * when the name could not be read. Null without a course and while the name is on its way, so
   * the identifier does not flash before the name.
   */
  readonly courseHeading = computed(() => {
    const course = this.course();
    if (!course) {
      return null;
    }
    this.i18n.lang();
    const listed = this.listedCourse();
    if (listed) {
      return toCourseHeading(listed, this.locale, this.i18n, this.format);
    }
    if (this.courseListPending() || this.courseResource.isLoading()) {
      return null;
    }
    const cohort = this.courseResource.hasValue() ? this.courseResource.value() : undefined;
    return toCourseHeading(cohort, this.locale, this.i18n, this.format);
  });

  constructor() {
    // The picker asks for the courses too, but the heading and the by-id read wait for them from the start.
    this.catalog.ensureLoaded();
  }

  /**
   * Last panel that loaded fine for the course on screen. Reading it again in the background keeps
   * it, and so does a read that fails: the table and the open detail stay with the latest data
   * instead of vanishing. A read that answers 403 does not keep it: access that was taken away
   * leaves no data on screen, as in a first read. Another course starts from nothing. value()
   * throws while a resource is in error, so it is only read once hasValue() says so.
   */
  private readonly lastPanel = linkedSignal<
    { course: string | undefined; panel: TeacherPanel | undefined; denied: boolean },
    TeacherPanel | undefined
  >({
    source: () => ({
      course: this.scope(),
      panel: this.panelResource.hasValue() ? this.panelResource.value() : undefined,
      denied: isAccessDenied(this.panelResource.error()),
    }),
    computation: (current, previous) => {
      if (current.panel) {
        return current.panel;
      }
      if (current.denied) {
        return undefined;
      }
      return previous && previous.source.course === current.course ? previous.value : undefined;
    },
  });

  readonly panel = this.lastPanel.asReadonly();

  /** Why the panel cannot be shown at all: its first read failed. Null with a panel on screen. */
  readonly failure = computed(() => {
    this.i18n.lang();
    const error = this.panelResource.error();
    return error && !this.panel() ? describePanelFailure(error, this.i18n) : null;
  });

  /** Why the panel on screen could not be updated; the last data stays. */
  readonly refreshFailure = computed(() => {
    this.i18n.lang();
    const error = this.panelResource.error();
    return error && this.panel() ? describePanelFailure(error, this.i18n) : null;
  });

  /** Who each student is, for the accounts looked up so far; a student not in it is shown by id. */
  readonly identities = computed(() => toIdentityMap(this.userLookup.users()));

  /** Risk filter; another course starts again from the level in the link, or from everyone. */
  readonly filter = linkedSignal<
    { course: string | undefined; risk: string | undefined },
    RiskFilter
  >({
    source: () => ({ course: this.scope(), risk: this.risk() }),
    computation: ({ risk }) => toRiskFilter(risk),
  });

  /** Evolution filter; asking for another course starts again from everyone. */
  readonly trendFilter = linkedSignal<string | undefined, TrendFilter>({
    source: () => this.scope(),
    computation: () => 'ALL',
  });

  /** What the teacher typed to find a student by name; another course starts without it. */
  readonly search = linkedSignal<string | undefined, string>({
    source: () => this.scope(),
    computation: () => '',
  });

  /** True once there are enough letters to search for. */
  readonly searching = computed(() => this.search().trim().length >= SEARCH_MIN_LENGTH);

  /** True while one letter is typed: not enough to search yet, and the page says so. */
  readonly searchTooShort = computed(() => this.search().trim().length === 1);

  private readonly students = computed(() => this.panel()?.students ?? []);

  /**
   * Who needs attention (rule in `teacher-panel.attention.ts`, state in
   * `teacher-panel.attention-state.ts`). The days without activity are counted from `Date.now()`
   * each time the panel is read and the list is worked out again; it does not follow the clock in
   * between.
   */
  private readonly attention = createAttentionState({
    students: () => this.students(),
    identities: () => this.identities(),
    visibleStudentIds: () => this.visibleStudentIds(),
    namePending: studentId =>
      this.userLookup.pending() &&
      !this.userLookup.users().has(studentId) &&
      !this.userLookup.unknown().has(studentId) &&
      !this.userLookup.failed().has(studentId),
    rowIdOf: student => this.rowIdOf(student),
    // On the platform a student has a row per course: the block says which one, as the table does.
    courseOf: student => (this.isPlatform() ? this.courseLabel(student.courseId) : ''),
    i18n: this.i18n,
  });

  /** How many students need attention, listed in the block or not. */
  readonly attentionTotal = this.attention.total;

  /** Rows of the attention block, with the name of each student once users-service answered. */
  readonly attentionRows = this.attention.rows;

  /** True while the names of the students of the attention block are still being looked up. */
  readonly attentionNamesPending = this.attention.namesPending;

  /** The students whose name matches the search, all of them without one. */
  private readonly searched = computed(() =>
    filterByName(this.students(), this.identities(), this.searching() ? this.search() : ''),
  );

  /**
   * Each menu counts the students the OTHER filter and the search let through, so when they are in
   * use the numbers on the menus match what the table would show if that item were picked.
   */
  readonly filterItems = computed(() => {
    this.i18n.lang();
    return riskFilterItems(filterByTrend(this.searched(), this.trendFilter()), this.i18n);
  });

  readonly trendItems = computed(() => {
    this.i18n.lang();
    return trendFilterItems(filterStudents(this.searched(), this.filter()), this.i18n);
  });

  /** How many students got worse and better, for the cards of the summary. */
  readonly trendCounts = computed(() => countTrends(this.panel()?.students ?? []));

  readonly rows = computed(() => {
    this.i18n.lang();
    const students = this.searched();
    const visible = filterByTrend(
      filterStudents(sortStudentsByUrgency(students), this.filter()),
      this.trendFilter(),
    );
    return toStudentRows(
      visible,
      this.identities(),
      this.i18n,
      this.panel()?.livesConfig,
      this.format,
    );
  });

  /**
   * i18n key of the note that says the hearts follow the global PAR-12 or the factory default,
   * because the course has no configuration of its own. Only while some student on screen has
   * hearts: without them there is no maximum to explain.
   */
  readonly livesSourceNote = computed(() => {
    const rows = this.rows();
    const withHearts = rows.find(row => row.lives !== null && row.maxLives !== null);
    return withHearts ? livesSourceNoteKey(withHearts.livesSource) : null;
  });

  /**
   * Row whose detail is open: the student id, or on the platform the course and the student, since a
   * student has a row per course. Asking for another course closes it.
   */
  readonly selectedStudentId = linkedSignal<string | undefined, string | null>({
    source: () => this.scope(),
    computation: () => null,
  });

  /**
   * Students the reminder drawer is about: one from a row, the whole list from the toolbar. They
   * belong to what is on screen (a course, or the whole platform), so asking for another empties them.
   */
  readonly remindStudents = linkedSignal<string | undefined, readonly StudentRowView[]>({
    source: () => this.scope(),
    computation: () => [],
  });

  /**
   * Course the drawer sends to, and what was on screen when it opened: the notice only goes out
   * while the same course (or the same panel of the platform) is still on screen.
   */
  private remindCourseId: string | null = null;
  private remindScope: string | undefined = undefined;

  /** What the drawer shows as the recipient: the student's name, or how many students. */
  readonly remindRecipientLabel = computed(() => {
    this.i18n.lang();
    const students = this.remindStudents();
    if (students.length === 0) return '';
    return students.length === 1
      ? students[0].name
      : this.i18n.t('admin.teacherPanel.notice.manyRecipients', { count: students.length });
  });

  /** Whether the account can send notices (`backoffice.alerts.write`). */
  readonly canSendNotices = computed(() => this.permissions.can('sendStudentNotices'));

  /**
   * Whether the toolbar offers a notice to every student of the list on screen. A notice belongs to
   * one course, so the panel of the whole platform, which mixes courses, only offers it per row.
   */
  readonly canNoticeList = computed(
    () =>
      this.canSendNotices() &&
      !this.isPlatform() &&
      !!this.course() &&
      this.rows().length > 0 &&
      this.rows().length <= MANUAL_ALERT_MAX_SELECTED_STUDENTS,
  );

  /**
   * Whether the list on screen has more students than one notice can name. The action is not
   * offered then, so the page says why instead of dropping the button without a word.
   */
  readonly noticeListTooLong = computed(
    () =>
      this.canSendNotices() &&
      !this.isPlatform() &&
      !!this.course() &&
      this.rows().length > MANUAL_ALERT_MAX_SELECTED_STUDENTS,
  );

  /** Most students one notice can name, exposed for the note that explains the limit. */
  readonly noticeListMax = MANUAL_ALERT_MAX_SELECTED_STUDENTS;

  /** Whether the reminder drawer is open; asking for another course (or the platform) closes it. */
  readonly remindDrawerOpen = linkedSignal<string | undefined, boolean>({
    source: () => this.scope(),
    computation: () => false,
  });

  /** Whether a notice of the drawer is in flight. */
  readonly remindSending = signal(false);

  /**
   * Idempotency key generated when the drawer opens. A retry of the same notice keeps it; another
   * reason, list or course gets a new one, or the backend would answer 409 for the changed body.
   */
  readonly remindIdempotencyKey = signal('');
  private remindPayload: { courseId: string; studentIds: string; reason: string } | null = null;

  /** Whether a notice of the detail form is in flight; it guards that form against a double send. */
  readonly inlineNoticeSending = signal(false);

  /** Idempotency key generated for inline notices and kept across retries. */
  readonly inlineNoticeIdempotencyKey = signal('');
  private inlineNoticePayload: { courseId: string; studentId: string; reason: string } | null =
    null;

  /** Timestamp emitted when an inline notice is successfully confirmed, resetting the inline form. */
  readonly inlineNoticeSent = signal(0);

  /**
   * Losing `backoffice.alerts.write` with the drawer open hides it through the template, and a hidden
   * drawer cannot emit `closed`, so the flag stayed set and the student detail could never close.
   * Clearing it here leaves the page as if the teacher had closed the drawer, retry key included.
   */
  private readonly dropRemindDrawerWithoutThePermission = effect(() => {
    if (this.canSendNotices() || !this.remindDrawerOpen()) {
      return;
    }
    untracked(() => {
      this.remindDrawerOpen.set(false);
      this.remindStudents.set([]);
      this.remindIdempotencyKey.set('');
      this.remindPayload = null;
    });
  });

  /** Rows of the kit table; on the platform each one also says its course. */
  readonly tableRows = computed(() => {
    if (!this.isPlatform()) {
      return toTableRows(this.rows());
    }
    this.i18n.lang();
    return toTableRows(this.rows(), courseId => this.courseLabel(courseId));
  });

  /**
   * A course in words for the panel of the platform: its name in the course catalog, the only
   * source of names the page has (the panel only carries the id), or "unnamed course" when the
   * catalog does not list it. The id is never shown.
   */
  private courseLabel(courseId: string): string {
    return this.courseNames().get(courseId) ?? this.i18n.t('admin.courseCatalog.unnamed');
  }

  /** Id of a row: the student, or on the platform the course and the student. */
  private rowIdOf(row: Pick<StudentRowView, 'courseId' | 'studentId'>): string {
    return this.isPlatform() ? platformRowKey(row.courseId, row.studentId) : row.studentId;
  }

  /** Looks up the typed StudentRowView for a table row (Taiga #11109). */
  studentRow(row: GenericTableRow): StudentRowView | undefined {
    const id = typeof row['id'] === 'string' ? row['id'] : '';
    return this.rows().find(r => this.rowIdOf(r) === id);
  }

  /**
   * The legajo and the email come from users-service for the students of the course the caller
   * teaches (cohort endpoint, tpi-users#274), and for every student on the platform panel. So the
   * two columns follow what the screen reads, not the role: a PROFESSOR in the course sees them too.
   * Known from the start, so they do not flicker while the accounts load.
   */
  readonly columns = computed(() => {
    this.i18n.lang();
    const onOneCourse = this.inCourse() || this.course() !== undefined;
    return buildStudentTableColumns(
      this.i18n,
      this.isPlatform(),
      this.canSeePlatform() || onOneCourse,
      this.hasGamification(),
    );
  });

  /**
   * Whether any student of the panel (not only the ones a filter leaves) has gamification data.
   * Without it the column is left out: a column of dashes tells the teacher nothing.
   */
  private readonly hasGamification = computed(() =>
    hasGamificationData(this.students(), this.panel()?.livesConfig),
  );

  /** A sort on a column that is no longer offered (e.g. the email after losing the role) is dropped. */
  private readonly dropTheSortOfAMissingColumn = effect(() => {
    const column = this.sortedColumn();
    if (column !== null && !this.columns().some(candidate => candidate.key === column)) {
      untracked(() => this.sortedColumn.set(null));
    }
  });
  readonly actions = computed(() => {
    this.i18n.lang();
    return buildStudentTableActions(this.i18n, this.canSendNotices());
  });
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  private readonly table = viewChild(GenericTable);

  /**
   * Ids of the students on the page of the table on screen (one page at most). The rows of the table are
   * rebuilt every time a name arrives, but the ids on the page are the same: comparing them by
   * content keeps whatever reads this signal from running again for each answered lookup.
   */
  private readonly visibleStudentIds = computed(
    () => rowStudentIds(this.table()?.pageRows() ?? []),
    { equal: sameIds },
  );

  /**
   * True when the accounts of the students on screen could not be read (e.g. users-service is
   * down): the panel still works, but shows ids instead of names. It looks at the visible page
   * only, so a page that failed warns and can be retried even when another page resolved before.
   * It waits for every lookup to answer, so it does not flash while some are in flight, and a
   * student users-service does not know (404) only falls back to its own id, with no warning.
   * With no page on screen (a filter or the search leaves the table empty) the names on screen are
   * the ones of the attention block, which looks them up itself, so it looks at those instead.
   */
  readonly directoryUnavailable = computed(() => {
    if (this.userLookup.pending()) {
      return false;
    }
    const visible = this.visibleStudentIds();
    const ids = visible.length > 0 ? visible : this.attention.idsOffThePage();
    const users = this.userLookup.users();
    const failed = this.userLookup.failed();
    return ids.some(id => failed.has(id)) && !ids.some(id => users.has(id));
  });

  /** How many students of the course have no account data (not found, or not read). */
  private readonly studentsWithoutAccount = computed(() => {
    const identities = this.identities();
    return this.students().filter(student => !identities.has(student.studentId)).length;
  });

  /** True while a search waits for the names of the students, which it needs to match them. */
  readonly searchPending = computed(() => this.searching() && this.userLookup.pending());

  /**
   * What the search cannot do right now, in words: the names are still arriving, or some students
   * have no name to match (users-service did not know them or could not be read). Empty when the
   * search sees everyone.
   */
  readonly searchNote = computed(() => {
    this.i18n.lang();
    if (!this.searching()) {
      return '';
    }
    if (this.userLookup.pending()) {
      return this.i18n.t('admin.teacherPanel.page.loadingNames');
    }
    const missing: number = this.studentsWithoutAccount();
    if (missing === 0) {
      return '';
    }
    return missing === 1
      ? this.i18n.t('admin.teacherPanel.page.searchMissingOne')
      : this.i18n.t('admin.teacherPanel.page.searchMissingMany', { count: missing });
  });

  /**
   * The kit table keeps its own page number and never resets it when its rows change. After a new
   * filter, search or course it would show a page that no longer exists, empty, with no pager to
   * come back from. It starts again at the first page only for those, never because the rows were
   * rebuilt (a refresh, or the names arriving after the panel), which would throw the user off
   * their page.
   */
  private readonly resetPageOnNewFilter = effect(() => {
    this.filter();
    this.trendFilter();
    this.search();
    this.scope();
    // `go` reads the table's page; tracked, the effect would send the user back on every page change.
    untracked(() => this.table()?.go(1));
  });

  /**
   * Column the table is sorted by, or null while it keeps the urgency order. The sort lives in the
   * kit table, so it is forgotten with it: another course (or the platform) starts without one, and
   * so does a table that went away and came back (see `forgetTheSortWithTheTable`).
   */
  private readonly sortedColumn = linkedSignal<string | undefined, string | null>({
    source: () => this.scope(),
    computation: () => null,
  });

  /** True once a header was clicked: the list is no longer in the urgency order of the note. */
  readonly sortedByHeader = computed(() => this.sortedColumn() !== null);

  /**
   * The table is replaced by an empty state (a search or a filter that matches nobody) or by the
   * loading skeleton, and its own sort is destroyed with it. When it comes back it is in the urgency
   * order, so the page must not keep believing in a sort that no longer exists.
   */
  private readonly forgetTheSortWithTheTable = effect(() => {
    if (this.table() === undefined) {
      untracked(() => this.sortedColumn.set(null));
    }
  });

  /**
   * Sorting by a header orders the whole list, so the sorted page restarts at the first one instead
   * of keeping a page number that now holds other students.
   */
  onSortChange(sort: { key: string; direction: 'asc' | 'desc' }): void {
    this.sortedColumn.set(sort.key);
    this.table()?.go(1);
  }

  /** True while the list is sorted by identity data supplied by users-service. */
  private readonly sortedByIdentity = computed(() => {
    const column = this.sortedColumn();
    return column === 'student' || column === 'email' || column === 'legajo';
  });

  /**
   * The name, the email and the legajo come from users-service, which is asked only for the page on
   * screen. A list sorted by any of them needs them for every student, or the students without an
   * account yet would be placed as if they had none. Same lookup as the search; ones already asked
   * for are skipped.
   */
  private readonly lookUpEveryStudentWhenSortingByIdentity = effect(() => {
    if (this.sortedByIdentity()) {
      this.userLookup.request(this.students().map(student => student.studentId));
    }
  });

  /**
   * What the sort cannot do right now, in words: the accounts are still arriving, or some students
   * have none to sort by (users-service did not know them or could not be read) and are placed as if
   * they had no data. Empty unless the list is sorted by name, email or legajo.
   */
  readonly sortNote = computed(() => {
    this.i18n.lang();
    if (!this.sortedByIdentity()) {
      return '';
    }
    if (this.userLookup.pending()) {
      return this.i18n.t('admin.teacherPanel.page.loadingNames');
    }
    const missing: number = this.studentsWithoutAccount();
    if (missing === 0) {
      return '';
    }
    return missing === 1
      ? this.i18n.t('admin.teacherPanel.page.sortMissingOne')
      : this.i18n.t('admin.teacherPanel.page.sortMissingMany', { count: missing });
  });

  /**
   * Asks users-service only for the students on the page of the table on screen (one page at most), one
   * id each, instead of the whole users directory; the open detail is always one of them. The
   * lookup skips the ids it already asked for, so going back to a page, a filter or a refresh sends
   * nothing again. It depends on the ids of the page only, not on its rows, so a name that arrives
   * does not run it again. It is optional: a student that cannot be read keeps its id.
   */
  private readonly lookUpVisibleStudents = effect(() => {
    this.userLookup.request(this.visibleStudentIds());
  });

  /**
   * The attention block names its students, and some may not be on the page of the table on
   * screen, or there may be no page at all (a filter or the search matches nobody), so their
   * accounts are asked for too (eight at most). Ones already asked for are skipped.
   */
  private readonly lookUpStudentsNeedingAttention = effect(() => {
    const ids = this.attention.idsOffThePage();
    if (ids.length > 0) {
      this.userLookup.request(ids);
    }
  });

  /**
   * A search matches names, and a name is only known once users-service answered for that student,
   * so while something is typed it asks for the name of every student of the course, one id each, a
   * few at a time. The ones already asked for are skipped, so typing more, or reading the panel
   * again, sends nothing twice. Nothing typed, nothing extra.
   */
  private readonly lookUpEveryStudentWhenSearching = effect(() => {
    if (this.searching()) {
      this.userLookup.request(this.students().map(student => student.studentId));
    }
  });

  /**
   * Reads the panel again every minute while a course is on screen, so a panel left open does not
   * show an old one, and the freshness of its sources every five seconds, so the badge follows the
   * events as they arrive. Neither stacks: each skips a read still in flight and the ticks after a
   * read that failed (the panel is retried by the user from the note, so a backend that is down is
   * not asked again and again; the freshness is tried again once a minute). Both skip the ticks of
   * a hidden tab and read once the tab is visible again. Another course restarts them and leaving
   * the page stops them.
   */
  private readonly keepPanelFresh = effect(onCleanup => {
    if (!this.scope()) {
      return;
    }
    let missedWhileHidden = false;
    let freshnessMissedWhileHidden = false;
    let freshnessTicks = 0;
    const timer = setInterval(() => {
      if (this.document.visibilityState === 'hidden') {
        missedWhileHidden = true;
        return;
      }
      this.readAgainInBackground();
    }, PANEL_REFRESH_MS);
    const freshnessTimer = setInterval(() => {
      freshnessTicks += 1;
      if (this.document.visibilityState === 'hidden') {
        freshnessMissedWhileHidden = true;
        return;
      }
      this.readFreshnessAgain(freshnessTicks % FRESHNESS_RETRY_TICKS === 0);
    }, FRESHNESS_REFRESH_MS);
    const onVisibilityChange = (): void => {
      if (this.document.visibilityState !== 'visible') {
        return;
      }
      if (missedWhileHidden) {
        missedWhileHidden = false;
        this.readAgainInBackground();
      }
      if (freshnessMissedWhileHidden) {
        freshnessMissedWhileHidden = false;
        this.readFreshnessAgain(true);
      }
    };
    this.document.addEventListener('visibilitychange', onVisibilityChange);
    onCleanup(() => {
      clearInterval(timer);
      clearInterval(freshnessTimer);
      this.document.removeEventListener('visibilitychange', onVisibilityChange);
    });
  });

  /** The student of the open detail, built from the whole panel so a filter does not close it. */
  readonly selectedRow = computed(() => {
    this.i18n.lang();
    const id = this.selectedStudentId();
    const student = this.panel()?.students.find(candidate => this.rowIdOf(candidate) === id);
    return student
      ? toStudentRows(
          [student],
          this.identities(),
          this.i18n,
          this.panel()?.livesConfig,
          this.format,
        )[0]
      : null;
  });

  /** Goes from the open detail to the full progress of that student. */
  openSelectedProgress(): void {
    const link = this.selectedProgressLink();
    if (link) {
      void this.router.navigate([...link.commands], { queryParams: link.queryParams });
    }
  }

  /**
   * Where the open detail leads to: the full progress of the student. The course of the panel (on
   * the platform, the course of the row) is the cohort of the progress screen, and "back" returns to
   * this same panel.
   */
  readonly selectedProgressLink = computed(() => {
    const student = this.selectedRow();
    if (!student) {
      return null;
    }
    if (this.isPlatform()) {
      return studentProgressLink(student.courseId, student.studentId, '/admin/reports/teacher');
    }
    const course = this.courseId()?.trim();
    return course ? studentProgressLink(course, student.studentId, this.panelPath(course)) : null;
  });

  /** Where the panel of a course lives: the tab of the course, or the Backoffice report. */
  private panelPath(course: string): string {
    const id = encodeURIComponent(course);
    return this.inCourse()
      ? `${this.coursesPath()}/${id}/teacher-panel`
      : `/admin/reports/teacher/${id}`;
  }

  /** `/courses`, inside the organization of the URL (`/o/:slug`) when there is one. */
  private coursesPath(): string {
    return scopeOrganizationPath(organizationPathPrefix(this.router.url), '/courses');
  }

  /** The freshness the panel came with: the sources it reads from and how late they were. */
  private readonly panelFreshness = computed(() =>
    toFreshnessStats(this.panel()?.freshness ?? null),
  );

  /** False when the backend sent no freshness, or no source to measure it from. */
  readonly hasFreshness = computed(() => this.panelFreshness().length > 0);

  /**
   * The freshness of the sources is followed only by a role the backend serves it to (ADMIN): for
   * any other it would be a read bound to answer 403, on opening and then every minute.
   */
  private readonly followsFreshness = computed(
    () => this.hasFreshness() && this.permissions.can('followSourcesFreshness'),
  );

  /**
   * Freshness of every source, read on its own while the panel on screen carries one and the role
   * may read it. It is optional: when it cannot be read the badge keeps the freshness the panel
   * came with, and no toast is raised.
   */
  private readonly sourcesFreshnessResource = this.teacherPanel.freshnessResource(() =>
    this.followsFreshness(),
  );

  /**
   * What the badge shows: for the sources the panel reads from, the last light read when there is
   * one, and the freshness the panel came with otherwise.
   */
  readonly freshnessStats = computed(() =>
    this.sourcesFreshnessResource.hasValue()
      ? mergeLiveFreshness(this.panelFreshness(), this.sourcesFreshnessResource.value() ?? [])
      : this.panelFreshness(),
  );

  /**
   * Short status for screen readers (aria-live): the panel appears below the form and the rows
   * change with the filter without moving the focus, so the change is announced instead. A
   * failure is not repeated here: its message already has role="alert". A read in the background
   * keeps the same text, so the minute never makes the region speak, unless it fails: the note of a
   * stale panel is said here, once, and not by the callout (a region that appears together with its
   * text may not be announced). While a search waits for the names it says so, and when it cannot
   * reach some students it says that too.
   */
  readonly status = computed(() => {
    this.i18n.lang();
    const panel = this.panel();
    if (!panel) {
      return this.panelResource.isLoading()
        ? this.i18n.t('admin.teacherPanel.page.loadingPanel')
        : '';
    }
    if (this.refreshFailure()) {
      return this.i18n.t('admin.teacherPanel.page.statusRefreshFailed');
    }
    if (this.searchPending()) {
      return this.searchNote();
    }
    const shown = this.i18n.t('admin.teacherPanel.page.statusLoaded', {
      shown: this.rows().length,
      total: panel.students.length,
    });
    const note = this.searchNote();
    return note ? `${shown} ${note}` : shown;
  });

  /**
   * Opens the panel of the course picked, or of the whole platform for an empty value. A professor
   * goes to the tab of that course, where their panel lives.
   */
  onCourseSelected(courseId: string): void {
    if (courseId && this.pickerOpensCourseTab()) {
      void this.router.navigate([this.coursesPath(), courseId, 'teacher-panel']);
      return;
    }
    void this.router.navigate(
      courseId ? ['/admin/reports/teacher', courseId] : ['/admin/reports/teacher'],
    );
  }

  onTableAction(event: { row: GenericTableRow; action: GenericTableAction }): void {
    if (event.action.id === DETAIL_ACTION) {
      this.openDetail(String(event.row['id']));
      return;
    }
    if (event.action.id === REMIND_ACTION) {
      const student = this.studentRow(event.row);
      if (student) {
        this.openRemindDrawer([student]);
      }
    }
  }

  onRiskFilterChange(id: string): void {
    this.filter.set(toRiskFilter(id));
  }

  onTrendFilterChange(id: string): void {
    this.trendFilter.set(toTrendFilter(id));
  }

  openDetail(studentId: string): void {
    this.selectedStudentId.set(studentId);
  }

  closeDetail(): void {
    if (this.remindDrawerOpen()) {
      return;
    }
    this.selectedStudentId.set(null);
  }

  /**
   * Opens the reminder drawer for students of one course: on the platform, the course of the row.
   * Without permission to send notices, or with students of more than one course, it does not open.
   */
  openRemindDrawer(students: readonly StudentRowView[]): void {
    if (students.length === 0 || !this.canSendNotices()) {
      return;
    }
    const course = this.noticeCourseOf(students[0]);
    if (!course || students.some(student => this.noticeCourseOf(student) !== course)) {
      return;
    }
    this.remindStudents.set(students);
    this.remindCourseId = course;
    this.remindScope = this.scope();
    this.remindIdempotencyKey.set(crypto.randomUUID());
    this.remindPayload = null;
    this.remindDrawerOpen.set(true);
  }

  closeRemindDrawer(): void {
    if (this.remindSending()) {
      return;
    }
    this.remindDrawerOpen.set(false);
    this.remindIdempotencyKey.set('');
    this.remindPayload = null;
  }

  /** Whether the cross-student comparator drawer is open (Taiga #11598). */
  readonly comparatorOpen = signal<boolean>(false);

  /** Opens the student comparator drawer. */
  openComparator(): void {
    this.comparatorOpen.set(true);
  }

  /** Closes the student comparator drawer. */
  closeComparator(): void {
    this.comparatorOpen.set(false);
  }

  onInlineSendNotice(event: { student: StudentRowView; reason: string }): void {
    const currentCourse = this.noticeCourseOf(event.student);
    if (!this.canSendNotices() || !currentCourse || this.inlineNoticeSending()) {
      return;
    }
    this.inlineNoticeSending.set(true);

    const currentPayload = {
      courseId: currentCourse,
      studentId: event.student.studentId,
      reason: event.reason,
    };
    const isSamePayload =
      this.inlineNoticePayload !== null &&
      this.inlineNoticePayload.courseId === currentPayload.courseId &&
      this.inlineNoticePayload.studentId === currentPayload.studentId &&
      this.inlineNoticePayload.reason === currentPayload.reason;

    let idempotencyKey = this.inlineNoticeIdempotencyKey();
    if (!idempotencyKey || !isSamePayload) {
      idempotencyKey = crypto.randomUUID();
      this.inlineNoticeIdempotencyKey.set(idempotencyKey);
      this.inlineNoticePayload = currentPayload;
    }

    this.teacherPanel
      .sendManualNotice(currentCourse, event.student.studentId, event.reason, idempotencyKey)
      .subscribe({
        next: () => {
          this.inlineNoticeSending.set(false);
          this.inlineNoticeIdempotencyKey.set('');
          this.inlineNoticePayload = null;
          this.inlineNoticeSent.set(Date.now());
          this.toastService.success(this.i18n.t('admin.teacherPanel.notice.sent'));
        },
        error: (error: unknown) => {
          this.inlineNoticeSending.set(false);
          this.toastService.error(
            `${this.i18n.t('admin.teacherPanel.notice.failed')} ${backofficeErrorText(error, this.i18n).message}`,
          );
        },
      });
  }

  confirmRemindNotice(reason: string): void {
    // The permission can be taken away while the drawer is open: nothing is sent and it closes.
    if (!this.canSendNotices()) {
      this.closeRemindDrawer();
      return;
    }
    const students = this.remindStudents();
    const currentCourse = this.remindCourseId;
    if (students.length === 0 || !currentCourse || this.remindSending()) {
      return;
    }
    // Another course (or the platform) on screen than the one the drawer was opened on: its students
    // are not the ones on screen now, so nothing is sent and the drawer closes.
    if (this.remindScope !== this.scope()) {
      this.closeRemindDrawer();
      return;
    }

    this.remindSending.set(true);
    const payload = {
      courseId: currentCourse,
      // Sorted, so the same students in another order are still the same notice.
      studentIds: students
        .map(student => student.studentId)
        .sort()
        .join(','),
      reason,
    };
    const samePayload =
      this.remindPayload !== null &&
      this.remindPayload.courseId === payload.courseId &&
      this.remindPayload.studentIds === payload.studentIds &&
      this.remindPayload.reason === payload.reason;
    let idempotencyKey = this.remindIdempotencyKey();
    if (!idempotencyKey || (this.remindPayload !== null && !samePayload)) {
      idempotencyKey = crypto.randomUUID();
      this.remindIdempotencyKey.set(idempotencyKey);
    }
    this.remindPayload = payload;

    this.teacherPanel
      .sendManualNotices(
        currentCourse,
        students.map(student => student.studentId),
        reason,
        idempotencyKey,
      )
      .subscribe({
        next: () => {
          this.remindSending.set(false);
          this.remindDrawerOpen.set(false);
          this.remindIdempotencyKey.set('');
          this.remindPayload = null;
          this.toastService.success(
            students.length === 1
              ? this.i18n.t('admin.teacherPanel.notice.sent')
              : this.i18n.t('admin.teacherPanel.notice.sentMany', { count: students.length }),
          );
        },
        error: (error: unknown) => {
          this.remindSending.set(false);
          this.toastService.error(
            `${this.i18n.t('admin.teacherPanel.notice.failed')} ${backofficeErrorText(error, this.i18n).message}`,
          );
        },
      });
  }

  /** Course a notice to the student goes to: the one on screen, or on the platform the one of the row. */
  private noticeCourseOf(student: StudentRowView): string | undefined {
    return this.isPlatform() ? student.courseId : this.course();
  }

  /**
   * The retry of a failed read: asking for the course already on screen does not navigate anywhere.
   * The names already resolved are kept; only the lookups that failed are tried again.
   */
  refresh(): void {
    this.panelResource.reload();
    this.userLookup.retryFailed();
  }

  /** Asks again for the names that could not be read, without reading the panel again. */
  retryNames(): void {
    this.userLookup.retryFailed();
  }

  /**
   * The light read of the freshness, unless there is nothing to follow, one is open, or the last
   * one failed and it is not yet time to try again (`retryAllowed`).
   */
  private readFreshnessAgain(retryAllowed: boolean): void {
    const resource = this.sourcesFreshnessResource;
    if (!this.followsFreshness() || resource.isLoading() || (resource.error() && !retryAllowed)) {
      return;
    }
    resource.reload();
  }

  /** The read of the minute, unless one is open or the last one failed. */
  private readAgainInBackground(): void {
    if (this.panelResource.isLoading() || this.panelResource.error()) {
      return;
    }
    this.panelResource.reload();
  }
}
