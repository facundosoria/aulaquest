import { NgTemplateOutlet } from '@angular/common';
import { rxResource } from '@angular/core/rxjs-interop';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  Injector,
  inject,
  linkedSignal,
  signal,
  type Signal,
} from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, map, of, startWith, switchMap, type Observable } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericChart,
  type GenericChartPoint,
  GenericEmptyState,
  GenericIcon,
  GenericProgress,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSkeleton,
  GenericStat,
  GenericStatusLabel,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  AppCompactNumberPipe,
  AppDateTimePipe,
  RegionalFormatService,
  formatRelativeTime,
} from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { BlockState, blockStateOf } from '../../../../core/utils/block-state';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { pollEvery } from '../../../../core/utils/poll-every';

import { AdminCourseCatalogService } from '../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../data-access/course-lookup.service';
import { RiskLevel } from '../../data-access/reports.models';
import { teamName } from '../../data-access/team-names';
import {
  MONITOR_KEY,
  SOURCE_STATUS_GUIDE,
  SOURCE_STATUS_ORDER,
} from '../06-ingestion-monitor/data-access/ingestion-guidance';
import { AdminAuditService } from '../11-admin-audit/data-access/admin-audit.service';
import { AuditEntry } from '../11-admin-audit/data-access/admin-audit.models';
import {
  MISSING_VALUE,
  isUuid,
  resourceNameOf,
} from '../11-admin-audit/data-access/audit-entry.view';
import { eventLabelKey } from '../11-admin-audit/data-access/audit-event-types';
import { AdminDashboardsService } from '../15-admin-dashboards/data-access/admin-dashboards.service';
import type {
  AccountingMetricsData,
  CourseMetricsData,
  UserMetricsData,
} from '../15-admin-dashboards/data-access/admin-dashboards.models';
import { CsatKpi, csatKpiStatus } from '../15-kpi-dashboard/data-access/csat-kpi.models';
import { KpiDashboardService } from '../15-kpi-dashboard/data-access/kpi-dashboard.service';
import {
  TeacherPanel,
  countAtLevel,
  countTrends,
} from '../16-teacher-panel/data-access/teacher-panel.models';
import { TeacherPanelService } from '../16-teacher-panel/data-access/teacher-panel.service';
import { ALERTS_TAB_QUERY, agoOf, buildAttentionItems } from './data-access/attention';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { AdminAiCreditsService } from '../17-ai-consumption/data-access/admin-ai-credits.service';
import { AiConsumptionService } from '../17-ai-consumption/data-access/ai-consumption.service';
import { BackofficeStatusService } from './data-access/backoffice-status.service';
import { platformRiskCounts } from './data-access/platform-overview.models';
import { PlatformOverviewService } from './data-access/platform-overview.service';
import { lastLoaded, serviceWhenAllowed, sessionScope } from './data-access/when-allowed';
import { AdminHomeCourseScopeService } from '../../../../core/layout/topbar/admin-home-course-scope.service';
import { AttentionQueueComponent } from './ui/attention-queue/attention-queue.component';
import { ManagerHomeComponent } from '../../../dashboard/ui/manager-home/manager-home.component';
import { ADMIN_DASHBOARD_HELP_TOPICS } from './help-topics';

/** Most courses the satisfaction block lists; the screen with the whole list is one click away. */
const MAX_CSAT_COURSES = 3;

/** Latest changes listed next to the attention queue. */
const MAX_RECENT_CHANGES = 3;

/** How often an ADMIN's overview reads every block again while it stays open, silently (5 minutes). */
export const HOME_REFRESH_MS = 5 * 60 * 1000;

/** What the teacher panel answers for a course the Backoffice has no data of. */
const HTTP_NOT_FOUND = 404;

/**
 * Reads of the overview between two tries of a panel that answered 404 (6 × 5 minutes = 30
 * minutes): often enough that a course that gets its first student shows up on its own, seldom
 * enough that a course without data does not fill the network with the same 404.
 */
export const NOT_FOUND_RETRY_TICKS = 6;

type DashboardPreview<T> =
  | { readonly status: 'loading' }
  | { readonly status: 'error' }
  | { readonly status: 'ready'; readonly value: T };

const DASHBOARD_PREVIEW_LOADING = { status: 'loading' } as const;

function dashboardPreviewOf<T>(source: Observable<T>): Observable<DashboardPreview<T>> {
  return source.pipe(
    map((value): DashboardPreview<T> => ({ status: 'ready', value })),
    catchError(() => of<DashboardPreview<T>>({ status: 'error' })),
    startWith(DASHBOARD_PREVIEW_LOADING),
  );
}

/** One bar of a block: what it measures, how much, and the color of its tone. */
interface MeterRow {
  key: string;
  label: string;
  value: number;
  tone: 'primary' | 'gold' | 'success' | 'danger';
}

/** One risk level of the course: a slice of the donut and a card that links to its students. */
interface RiskRow extends MeterRow {
  key: 'high' | 'medium' | 'low';
  level: RiskLevel;
  /** Color of its slice, the same as the tone of its card. */
  color: string;
  /** "5 % del curso": the share of the course in this level, said in words. */
  hint: string;
  /** Accessible name of the link: how many students it lists, not only the level. */
  linkLabel: string;
}

/** How the risk block draws the course: the donut, or one card per level that links to its students. */
export type RiskView = 'chart' | 'levels';

/** Where the chosen view of the risk block is remembered (`list-views` §1). */
export const RISK_VIEW_KEY = 'tpi.view.admin.overview.risk';

/** The view the risk block was left in; the donut by default. */
function savedRiskView(): RiskView {
  try {
    return localStorage.getItem(RISK_VIEW_KEY) === 'levels' ? 'levels' : 'chart';
  } catch {
    return 'chart';
  }
}

/** Risk levels, most urgent first, with the kit tone of their card and the color of their slice. */
const RISK_ROWS: readonly Pick<RiskRow, 'key' | 'level' | 'tone' | 'color'>[] = [
  { key: 'high', level: 'RED', tone: 'danger', color: 'var(--tpi-danger)' },
  { key: 'medium', level: 'YELLOW', tone: 'gold', color: 'var(--tpi-warning)' },
  { key: 'low', level: 'GREEN', tone: 'success', color: 'var(--tpi-success)' },
];

/**
 * Factors of the backend classifier (AcademicRiskClassifier) that explain a risk. The approval one
 * only says a student is fine, so it is not a reason; a code not listed here is left out.
 */
const RISK_REASONS = [
  'INACTIVITY_GT_10_DAYS',
  'INACTIVITY_5_TO_10_DAYS',
  'FAILURE_RATE_GT_60',
  'FAILURE_RATE_40_TO_60',
  'LIVES_EXHAUSTED',
  'INSUFFICIENT_SAMPLE',
  'MODERATE_PERFORMANCE_GAP',
] as const;

/** How many reasons the block lists: the most frequent ones, the panel has the rest. */
const RISK_REASONS_SHOWN = 3;

/** A reason of risk and how many students at high or medium risk have it. */
interface RiskReason {
  code: string;
  count: number;
  text: string;
}

/** One line of the latest changes: when it happened and the readable name of the event. */
interface RecentChange {
  eventId: string;
  occurredAt: string;
  label: string;
}

/** Course id the platform marks the consolidated KPI with. */
const PLATFORM_COURSE = 'ALL';

const EMPTY_AUDIT_FILTERS = { resource: '', actorId: '', eventType: '', from: '', to: '' };

/**
 * Backoffice overview (/admin): what is wrong on the platform right now and where to go to fix it.
 * Every number comes from the backend; each block loads, fails and retries on its own.
 *
 * An ADMIN sees the status band, the attention queue and the charts. A GESTOR, who may enter /admin
 * but whose endpoints are ADMIN only, sees the links to the accounts they manage and triggers no request.
 *
 * What a person may read follows the capability snapshot, which arrives after the page is built and
 * can change while it is open, so every permission is a signal and every read is gated by it. The
 * resources always exist and stay idle while their permission does not hold; losing it, or a new
 * account or organization taking over, drops what they had loaded.
 */
@Component({
  selector: 'app-admin-dashboard-home',
  standalone: true,
  imports: [
    AppCompactNumberPipe,
    AppDateTimePipe,
    NgTemplateOutlet,
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericChart,
    GenericEmptyState,
    GenericIcon,
    GenericProgress,
    GenericSegmented,
    GenericSkeleton,
    GenericStat,
    GenericStatusLabel,
    AttentionQueueComponent,
    HelpHintComponent,
    ManagerHomeComponent,
    TPipe,
  ],
  templateUrl: './admin-dashboard-home.component.html',
  styleUrl: './admin-dashboard-home.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [CourseLookupService],
})
export class AdminDashboardHomeComponent {
  protected readonly help = ADMIN_DASHBOARD_HELP_TOPICS;

  private readonly permissions = inject(PermissionsService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly courseCatalog = inject(AdminCourseCatalogService);
  private readonly courses = inject(CourseLookupService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly auth = inject(AuthService);
  private readonly adminUsers = inject(AdminUsersService);
  private readonly aiCredits = inject(AdminAiCreditsService);
  private readonly aiConsumption = inject(AiConsumptionService);
  private readonly status = inject(BackofficeStatusService);
  private readonly injector = inject(Injector);
  private readonly session = sessionScope(inject(TokenStoreService));

  /** Whether the health blocks apply: their endpoints answer 403 to anyone but an ADMIN. */
  readonly isAdmin = computed(() => this.permissions.can('editGlobalConfig'));
  /** A platform session (no organization): its courses are not limited to an organization catalog. */
  readonly isPlatformSession = computed(() => this.permissions.can('readPlatformAccess'));
  /** The administrative audit is the organization's: only an ADMIN holding its permission reads it. */
  readonly canReadAudit = computed(() => this.permissions.can('readAdministrativeAudit'));
  /**
   * The "whole platform" option: `GET /reports/platform/overview` asks `backoffice.overview.read`
   * on top of the organization-wide scope that `isAdmin` stands for.
   */
  readonly canReadPlatformOverview = computed(
    () => this.isAdmin() && this.permissions.can('viewPlatformOverview'),
  );
  /**
   * Where the risk links lead: the teacher panel for whoever enters it (the course staff, such as a
   * GESTOR), else the academic summary (an ADMIN, who has no teacher panel), else nowhere: the
   * figures are read, not opened, so no link bounces off a closed route.
   */
  readonly riskTarget = computed<'panel' | 'summary' | null>(() => {
    if (this.permissions.can('openTeacherPanel')) {
      return 'panel';
    }
    return this.permissions.can('viewAcademicSummary') ? 'summary' : null;
  });
  readonly riskOpensSummary = computed(() => this.riskTarget() === 'summary');
  /** Whether the risk levels of the whole platform lead somewhere: the summary or the panel. */
  readonly canOpenPlatformPanel = computed(
    () => this.riskOpensSummary() || this.permissions.can('viewPlatformTeacherPanel'),
  );
  readonly canManageUsers = computed(() => this.permissions.can('manageUsers'));
  readonly canManageWhitelist = computed(() => this.permissions.can('manageWhitelist'));
  /** Ingestion freshness needs `backoffice.ingestion.read` in the organization. */
  readonly canReadSourcesFreshness = computed(() => this.permissions.can('followSourcesFreshness'));

  /**
   * Whether a read may go out: its permission holds. It also follows the session scope, so a new
   * account or organization asks again instead of keeping the answer of the one before.
   */
  private mayRead(allowed: () => boolean): boolean {
    this.session();
    return allowed();
  }

  /** Scope of what a read loaded: `null` while its permission does not hold, so nothing is kept. */
  private scopeOf(allowed: () => boolean): () => string | null {
    return () => (allowed() ? this.session() : null);
  }

  /** These two read as soon as they exist, so they are only created once an ADMIN is signed in. */
  private readonly kpiService = serviceWhenAllowed(
    this.injector,
    KpiDashboardService,
    this.isAdmin,
  );
  private readonly satisfaction = computed(() => this.kpiService()?.platformKpis);
  private readonly dashboardsService = serviceWhenAllowed(
    this.injector,
    AdminDashboardsService,
    this.isAdmin,
  );

  /** The accounting shortcut shows only while the dashboards have a real accounting source. */
  protected get hasAccountingDashboard(): boolean {
    return this.dashboardsService()?.hasAccountingSource ?? false;
  }

  /**
   * A preview of the dashboards: it reads while an ADMIN is signed in and starts again for another
   * account or organization, or when the selected course changes, and it is back to loading, with
   * no value, when the permission is lost.
   */
  private previewOf<T>(
    read: (service: AdminDashboardsService, courseId?: string) => Observable<T>,
  ): Signal<DashboardPreview<T>> {
    const source = computed(
      () => {
        const service = this.dashboardsService();
        const courseId = this.selectedCourse() ?? undefined;
        return service ? { service, session: this.session(), courseId } : undefined;
      },
      {
        equal: (a, b) =>
          a?.service === b?.service && a?.session === b?.session && a?.courseId === b?.courseId,
      },
    );
    return toSignal(
      toObservable(source).pipe(
        switchMap(current =>
          current
            ? dashboardPreviewOf(read(current.service, current.courseId))
            : of<DashboardPreview<T>>(DASHBOARD_PREVIEW_LOADING),
        ),
      ),
      { initialValue: DASHBOARD_PREVIEW_LOADING },
    );
  }

  /** User preview distinguishes a pending request from missing or failed data. */
  private readonly dashboardUserPreview = this.previewOf<UserMetricsData>((service, courseId) =>
    service.getUserMetrics(undefined, undefined, courseId),
  );
  readonly dashboardUserPreviewState = computed(() => this.dashboardUserPreview().status);

  /** Course metrics can emit an empty initial catalog while its source is still loading. */
  private readonly dashboardCoursePreview = this.previewOf<CourseMetricsData>((service, courseId) =>
    service.getCourseMetrics(undefined, undefined, courseId),
  );
  readonly dashboardCoursePreviewState = computed(() => {
    const catalogState = this.dashboardsService()?.courseCatalogState() ?? 'idle';
    const previewState = this.dashboardCoursePreview().status;

    if (catalogState === 'idle' || catalogState === 'loading' || previewState === 'loading') {
      return 'loading';
    }
    return catalogState === 'error' || previewState === 'error' ? 'error' : 'ready';
  });

  readonly dashboardUserPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    const preview = this.dashboardUserPreview();
    if (preview.status !== 'ready') {
      return [];
    }

    return preview.value.statusDistribution.map(({ label, value }) => ({
      label: this.translatePreviewStatus('userStatuses', label),
      value,
    }));
  });
  readonly dashboardAllQueryParams = computed(() =>
    this.selectedCourse() ? { courseId: this.selectedCourse()! } : undefined,
  );
  readonly dashboardCourseQueryParams = computed(() => {
    const courseId = this.selectedCourse();
    return courseId ? { tab: 'courses', courseId } : { tab: 'courses' };
  });

  readonly dashboardCoursePoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    const preview = this.dashboardCoursePreview();
    if (
      this.dashboardCoursePreviewState() !== 'ready' ||
      preview.status !== 'ready' ||
      preview.value.totalCourses === 0
    ) {
      return [];
    }

    return preview.value.statusDistribution.map(({ label, value }) => ({
      label: this.translatePreviewStatus('courseStatuses', label),
      value,
    }));
  });

  /**
   * Economy preview: the coins issued, consumed and reserved, as the accounting tab reports them. A
   * figure the backend does not report (`null`) is left out instead of drawn as zero; with none of
   * them the tile says there is no preview, like the other tiles.
   */
  private readonly dashboardAccountingPreview = this.previewOf<AccountingMetricsData | null>(
    // Without an accounting source the service emits nothing, which would leave the preview
    // loading forever: it answers "no figures" instead, and no request goes out.
    (service, courseId) =>
      service.hasAccountingSource
        ? service.getAccountingMetrics(undefined, undefined, courseId)
        : of(null),
  );
  readonly dashboardAccountingPreviewState = computed(
    () => this.dashboardAccountingPreview().status,
  );
  readonly dashboardAccountingPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    const preview = this.dashboardAccountingPreview();
    if (preview.status !== 'ready' || preview.value === null) {
      return [];
    }
    const figures: readonly [string, number | null | undefined][] = [
      ['coinsEarned', preview.value.coinsEarned],
      ['coinsSpent', preview.value.coinsSpent],
      ['coinsReserved', preview.value.coinsReserved],
    ];
    // Only real numbers are drawn: a figure the backend leaves out (`null`, or missing from the
    // payload) would reach the chart as `NaN`.
    return figures.flatMap(([key, value]) =>
      typeof value === 'number' && Number.isFinite(value)
        ? [{ label: this.i18n.t(`admin.backoffice.home.dashboards.economy.${key}`), value }]
        : [],
    );
  });
  readonly formatCompactNumber = (value: number): string =>
    this.regionalFormat.compactNumber(value);

  /** The same figures in words, for screen readers: the chart itself is hidden from them. */
  readonly dashboardAccountingSummary = computed(() =>
    this.dashboardAccountingPoints()
      .map(point => `${point.label}: ${this.regionalFormat.compactNumber(point.value)}`)
      .join('. '),
  );
  /** The economy tab opens on the course the preview shows, like the courses tile. */
  readonly dashboardAccountingQueryParams = computed(() => {
    const courseId = this.selectedCourse();
    return courseId ? { tab: 'accounting', courseId } : { tab: 'accounting' };
  });

  private translatePreviewStatus(kind: 'userStatuses' | 'courseStatuses', status: string): string {
    const normalizedStatus = status.trim().toUpperCase();
    const key = `admin.dashboards.${kind}.${normalizedStatus}`;
    const translated = this.i18n.t(key);
    if (translated !== key) {
      return translated;
    }

    const unknownKey = `admin.dashboards.${kind}.UNKNOWN`;
    const unknownTranslation = this.i18n.t(unknownKey);
    return unknownTranslation !== unknownKey ? unknownTranslation : status;
  }

  private readonly lastSatisfaction = lastLoaded(this.satisfaction, this.scopeOf(this.isAdmin));
  private readonly kpiList = computed<CsatKpi[]>(() => this.lastSatisfaction() ?? []);
  private readonly catalogCourseIds = computed(
    () => new Set(this.courseCatalog.entries().map(course => course.id)),
  );

  /** Organization admins can only select cohorts that T02 lists for their organization. */
  private isCourseAvailable(courseId: string): boolean {
    return (
      this.isPlatformSession() ||
      (this.courseCatalog.state() === 'ready' && this.catalogCourseIds().has(courseId))
    );
  }

  /** Courses with data, limited to the organization catalog for an organization admin. */
  private readonly courseChoice = computed(() => {
    const alertsPerCourse = new Map<string, number>();
    for (const alert of this.status.alerts()) {
      if (
        alert.courseId &&
        alert.courseId !== PLATFORM_COURSE &&
        this.isCourseAvailable(alert.courseId)
      ) {
        alertsPerCourse.set(alert.courseId, (alertsPerCourse.get(alert.courseId) ?? 0) + 1);
      }
    }
    const ids = new Set<string>(alertsPerCourse.keys());
    for (const kpi of this.kpiList()) {
      if (
        kpi.courseId &&
        kpi.courseId !== PLATFORM_COURSE &&
        this.isCourseAvailable(kpi.courseId)
      ) {
        ids.add(kpi.courseId);
      }
    }
    const busiest = [...alertsPerCourse].sort((a, b) => b[1] - a[1])[0]?.[0] ?? null;
    const catalogDefault =
      !this.isPlatformSession() && this.courseCatalog.state() === 'ready'
        ? (this.courseCatalog.entries()[0]?.id ?? null)
        : null;
    return { ids: [...ids].sort(), busiest, catalogDefault };
  });

  /** Ids of the courses that already show up in the surveys or in the alerts. */
  readonly seenCourseIds = computed(() => this.courseChoice().ids);

  /**
   * What the admin picked: a course id, an empty text for the whole platform (the value of the
   * "whole platform" option of the picker), or undefined before picking. The overview opens on the
   * whole platform when the caller may read it, and on the busiest course otherwise.
   */
  private readonly explicitPick = signal<string | null | undefined>(undefined);

  /** Initial courseId parameter from the URL, if any. */
  private readonly initialCourseParam =
    this.route.snapshot?.queryParamMap?.get('courseId')?.trim() ?? null;

  /** Whether a course is valid within the accessible courses. */
  private isAccessibleCourse(courseId: string): boolean {
    if (!courseId) {
      return false;
    }
    if (this.seenCourseIds().includes(courseId)) {
      return true;
    }
    if (this.courseCatalog.state() === 'ready' && this.catalogCourseIds().has(courseId)) {
      return true;
    }
    return false;
  }

  /** What the admin sees picked: explicit pick, or valid initial URL param, or fallback default. */
  private readonly pickedCourse = computed<string | null | undefined>(() => {
    const explicit = this.explicitPick();
    const platform = this.canReadPlatformOverview();
    if (explicit !== undefined) {
      return explicit === '' && !platform ? null : explicit;
    }

    const urlCourse = this.initialCourseParam;
    if (urlCourse) {
      if (this.isAccessibleCourse(urlCourse)) {
        return urlCourse;
      }
      if (this.courseCatalog.state() === 'idle' || this.courseCatalog.state() === 'loading') {
        return undefined;
      }
      return platform ? '' : null;
    }

    return platform ? '' : null;
  });

  /** Whether the admin asked for the whole platform instead of one course. */
  readonly isPlatformView = computed(() => this.pickedCourse() === '');

  /**
   * Course whose risk is shown, or null for the whole platform, which has no course. Before any
   * pick, the course with most alerts, as develop does.
   */
  readonly selectedCourse = computed<string | null>(() => {
    const picked = this.pickedCourse();
    if (picked !== undefined && picked !== null) {
      return picked || null;
    }
    if (picked === undefined) {
      return null;
    }
    const { ids, busiest, catalogDefault } = this.courseChoice();
    return busiest ?? ids[0] ?? catalogDefault;
  });

  /** Name of the course on screen ("unnamed course" if T02 (Cursos) gives none), for the risk hint. */
  readonly selectedCourseName = computed(() => {
    const id = this.selectedCourse();
    return id ? this.courses.label(id) : '';
  });

  /** Panel of the course on screen; idle without a course, or while the admin may not read it. */
  private readonly panel = inject(TeacherPanelService).panelResource(() =>
    this.mayRead(this.isAdmin) ? (this.selectedCourse() ?? undefined) : undefined,
  );

  /** Aggregates of the whole platform; read only while the admin asks for the whole platform. */
  private readonly overview = inject(PlatformOverviewService).overviewResource(
    () => this.mayRead(this.canReadPlatformOverview) && this.isPlatformView(),
  );

  private readonly lastOverview = lastLoaded(
    () => this.overview,
    this.scopeOf(this.canReadPlatformOverview),
  );

  private readonly audit = inject(AdminAuditService).auditResource(() =>
    this.mayRead(this.canReadAudit) ? { filters: EMPTY_AUDIT_FILTERS, offset: 0 } : undefined,
  );

  private readonly lastAudit = lastLoaded(() => this.audit, this.scopeOf(this.canReadAudit));

  /**
   * True when the panel of the course on screen answered 404: the Backoffice has no data of that
   * course yet (a course with no students nor teacher was never announced to it). The risk block
   * says so instead of failing, and the overview asks for it only once every
   * {@link NOT_FOUND_RETRY_TICKS} reads instead of on every one, since it would answer the same
   * until the course has activity. It stays true while one of those tries is on its way, so the
   * block does not flash a loading state. Choosing another course and coming back, or opening the
   * overview again, asks at once.
   */
  readonly courseWithoutData = linkedSignal<
    { course: string | null; notFound: boolean; loading: boolean },
    boolean
  >({
    source: () => ({
      course: this.selectedCourse(),
      notFound: !this.isPlatformView() && httpStatusOf(this.panel.error()) === HTTP_NOT_FOUND,
      loading: this.panel.isLoading(),
    }),
    computation: (current, previous) =>
      current.notFound ||
      (current.loading && previous?.source.course === current.course && previous.value),
  }).asReadonly();

  /** Reads of the overview skipped since the panel of the course on screen answered 404. */
  private notFoundSkips = 0;

  /**
   * Last panel read for the course on screen; picking another course drops the old one, and so does
   * losing the permission, another account or organization taking over, or a 404 (no data).
   */
  private readonly lastPanel = linkedSignal<
    {
      course: string | null;
      scope: string | null;
      panel: TeacherPanel | undefined;
      noData: boolean;
    },
    TeacherPanel | undefined
  >({
    source: () => ({
      course: this.selectedCourse(),
      scope: this.scopeOf(this.isAdmin)(),
      panel: this.panel.hasValue() ? this.panel.value() : undefined,
      noData: this.courseWithoutData(),
    }),
    computation: (current, previous) => {
      if (current.scope === null || current.noData) {
        return undefined;
      }
      if (current.panel) {
        return current.panel;
      }
      return previous?.source.course === current.course && previous.source.scope === current.scope
        ? previous.value
        : undefined;
    },
  });

  // ── Block states ──────────────────────────────────────────────────────────────────────────────
  readonly alertsState = computed(() =>
    blockStateOf(this.status.activeAlerts, this.status.hasAlerts()),
  );
  readonly sourcesState = computed(() =>
    blockStateOf(this.status.freshness, this.status.hasSources()),
  );
  readonly satisfactionState = computed(() =>
    blockStateOf(this.satisfaction(), this.lastSatisfaction() !== undefined),
  );
  readonly riskState = computed(() =>
    this.isPlatformView()
      ? blockStateOf(this.overview, this.lastOverview() !== undefined)
      : blockStateOf(this.panel, this.lastPanel() !== undefined || this.courseWithoutData()),
  );
  readonly changesState = computed(() => blockStateOf(this.audit, this.lastAudit() !== undefined));

  /** Whether a reload failed while a block keeps showing older data (shown as "Sin actualizar"). */
  readonly refreshFailed = computed(
    () =>
      this.status.refreshFailed() ||
      (this.lastSatisfaction() !== undefined && Boolean(this.satisfaction()?.error())) ||
      (this.lastPanel() !== undefined && Boolean(this.panel.error())) ||
      (this.lastOverview() !== undefined && Boolean(this.overview.error())) ||
      (this.lastAudit() !== undefined && Boolean(this.audit.error())),
  );

  /** Freshness has its own block; it cannot hide usable alert data from the attention queue. */
  readonly attentionState = computed<BlockState>(() => this.alertsState());

  // ── Status band ───────────────────────────────────────────────────────────────────────────────
  readonly activeAlertCount = this.status.activeAlertCount;
  readonly sourcesNeedingAttention = this.status.sourcesNeedingAttention;

  private readonly riskCounts = computed(() => {
    if (this.isPlatformView()) {
      return platformRiskCounts(this.lastOverview());
    }
    const panel = this.lastPanel();
    return panel
      ? {
          high: countAtLevel(panel, 'RED'),
          medium: countAtLevel(panel, 'YELLOW'),
          low: countAtLevel(panel, 'GREEN'),
        }
      : null;
  });

  readonly highRiskStudents = computed(() => this.riskCounts()?.high ?? null);
  /**
   * All students returned by the panel, including those without a computed risk; for the whole
   * platform, the enrollments with a computed risk.
   */
  readonly studentsInCourse = computed(() =>
    this.isPlatformView()
      ? (this.lastOverview()?.riskDistribution.enrollments ?? 0)
      : (this.lastPanel()?.students.length ?? 0),
  );

  /**
   * Why the whole platform has no risk to show: too few students to tell them apart (PAR-18) or
   * nothing computed yet. Null when it has values, or when a course is on screen.
   */
  readonly platformRiskGap = computed<'INSUFFICIENT_SAMPLE' | 'NO_DATA' | null>(() => {
    const status = this.isPlatformView() ? this.lastOverview()?.riskDistribution.status : undefined;
    return status === 'INSUFFICIENT_SAMPLE' || status === 'NO_DATA' ? status : null;
  });
  /** The classified population represented by the risk chart and its percentages. */
  readonly studentsWithRisk = computed(() => {
    const counts = this.riskCounts();
    return counts ? counts.high + counts.medium + counts.low : 0;
  });

  /**
   * Where the risk link goes: for an ADMIN, the academic summary; for the course staff, the panel of
   * the course on screen, or the course picker without one.
   */
  readonly riskRoute = computed(() => {
    if (this.riskOpensSummary()) {
      return [this.scopePath('/admin/reports/academic-summary')];
    }
    const path = this.scopePath('/admin/reports/teacher');
    const course = this.selectedCourse();
    return course ? [path, course] : [path];
  });

  /** The academic summary opens on the course on screen; the panel needs no query. */
  readonly riskQueryParams = computed<Record<string, string>>(() => {
    const course = this.selectedCourse();
    const query: Record<string, string> = {};
    if (this.riskOpensSummary() && course) {
      query['courseId'] = course;
    }
    return query;
  });

  /** Query of the link of a risk level: the panel filters by it, the summary has no such filter. */
  protected riskLevelQueryParams(level: string): Record<string, string> {
    return this.riskOpensSummary() ? this.riskQueryParams() : { risk: level };
  }

  /** Keeps cross-feature links within the active organization URL namespace. */
  protected scopePath(path: string): string {
    return scopeOrganizationPath(organizationPathPrefix(this.router.url), path);
  }

  /** Consolidated satisfaction of the platform: the entry the backend marks as such, or the first. */
  private readonly consolidated = computed(
    () =>
      this.kpiList().find(kpi => kpi.courseId === null || kpi.courseId === PLATFORM_COURSE) ??
      this.kpiList()[0] ??
      null,
  );

  readonly satisfactionValue = computed(() => {
    const kpi = this.consolidated();
    return !kpi || csatKpiStatus(kpi) !== 'AVAILABLE' || kpi.satisfiedPct === null
      ? '—'
      : `${Math.round(kpi.satisfiedPct)}%`;
  });

  readonly satisfactionHint = computed(() => {
    this.i18n.lang();
    const kpi = this.consolidated();
    if (!kpi) {
      return '';
    }
    return csatKpiStatus(kpi) === 'INSUFFICIENT_SAMPLE'
      ? this.i18n.t('admin.backoffice.home.stats.csat.insufficient')
      : this.i18n.t('admin.backoffice.home.stats.csat.hint', { count: kpi.responses });
  });

  /** Sources the Backoffice ingests; a disabled one is off on purpose, as the monitor says. */
  readonly sourceTotal = this.status.watchedSourceCount;
  /** Ingested sources the monitor does not flag (working or without events). */
  readonly sourcesUpToDate = computed(
    () => this.sourceTotal() - this.status.sourcesNeedingAttention(),
  );

  readonly dataHint = computed(() => {
    this.i18n.lang();
    const flagged = this.status.sourcesNeedingAttention();
    return flagged === 0
      ? this.i18n.t('admin.backoffice.home.stats.data.ok')
      : this.i18n.t('admin.backoffice.home.stats.data.attention', { count: flagged });
  });

  // ── Attention queue ───────────────────────────────────────────────────────────────────────────
  readonly attention = computed(() => {
    this.i18n.lang();
    const queue = buildAttentionItems(
      {
        alerts: this.status.alerts(),
        sources: this.status.sources(),
        highRiskStudents: this.highRiskStudents() ?? 0,
        riskCourseId: this.selectedCourse(),
        riskTarget: this.riskTarget(),
        courseName: id => this.courses.label(id),
        scope: path => this.scopePath(path),
      },
      (key, params) => this.i18n.t(key, params),
    );
    // The open alerts the banner could not read (more than it carries) are still open: they count
    // as left out, so the queue never says fewer than the navigation counter does.
    const unread = this.status.activeAlertOverflow();
    return { ...queue, total: queue.total + unread, hidden: queue.hidden + unread };
  });

  protected readonly canViewAiConsumption = computed(
    () => this.permissions.can('viewAiConsumption') && Boolean(this.session()),
  );

  private readonly whitelistRequests = rxResource({
    // Only the ADMIN overview counts them: the GESTOR home reads the same page on its own.
    params: () => (this.isAdmin() && this.canManageWhitelist() ? true : undefined),
    stream: () =>
      this.adminUsers.listWhitelistRequestsPage({ status: 'PENDING', size: 1, quiet: true }),
  });

  readonly pendingRequestsCount = computed<number | string>(() => {
    if (!this.canManageWhitelist()) {
      return 0;
    }
    if (this.whitelistRequests.isLoading() || this.whitelistRequests.error()) {
      return '—';
    }
    return this.whitelistRequests.hasValue() ? this.whitelistRequests.value().totalElements : '—';
  });

  private readonly selectedCourseBudget = this.aiCredits.budgetResource(() =>
    this.canViewAiConsumption() ? (this.selectedCourse() ?? '') : '',
  );

  private readonly aiSummary = this.aiConsumption.summaryResource(() => {
    if (!this.canViewAiConsumption()) {
      return undefined;
    }
    const now = new Date();
    const formatLocalDate = (d: Date): string => {
      const y = d.getFullYear();
      const m = String(d.getMonth() + 1).padStart(2, '0');
      const day = String(d.getDate()).padStart(2, '0');
      return `${y}-${m}-${day}`;
    };
    const from = formatLocalDate(new Date(now.getFullYear(), now.getMonth(), 1));
    const to = formatLocalDate(now);
    return { from, to, includeNonAi: false };
  });

  readonly alertsKpiHint = computed(() => {
    const count = this.activeAlertCount();
    if (count === 0) {
      return this.i18n.t('admin.backoffice.home.stats.alerts.none');
    }
    const alerts = this.status.alerts() ?? [];
    const courses = new Set(alerts.map(a => a.courseId).filter(Boolean)).size || 1;
    return this.i18n.t('admin.backoffice.home.stats.alerts.inCourses', { courses });
  });

  readonly aiCostValue = computed(() => {
    if (!this.aiSummary.hasValue()) {
      return '—';
    }
    const raw = this.aiSummary.value()?.month?.costUsd;
    const cost = raw !== undefined ? Number(raw) : 0;
    if (Number.isNaN(cost)) {
      return '—';
    }
    const lang = this.i18n.lang();
    const locale = lang === 'en' ? 'en-US' : lang === 'pt' ? 'pt-BR' : 'es-AR';
    return new Intl.NumberFormat(locale, {
      style: 'currency',
      currency: 'USD',
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(cost);
  });

  readonly aiCostHint = computed(() => {
    if (this.aiSummary.error()) {
      return this.i18n.t('homeSummary.loadError');
    }
    if (!this.aiSummary.hasValue()) {
      return this.i18n.t('admin.backoffice.home.stats.aiCost.hint');
    }
    const month = this.aiSummary.value()?.month;
    const ceiling = month?.ceilingUsd !== undefined ? Number(month.ceilingUsd) : 0;
    if (Number.isNaN(ceiling) || ceiling <= 0 || !month?.ceilingUsedPct) {
      return this.i18n.t('admin.backoffice.home.stats.aiCost.hint');
    }
    const pct = String(month.ceilingUsedPct).replace('.', ',');
    return this.i18n.t('admin.backoffice.home.stats.aiCost.percentOfLimit', { pct });
  });

  readonly pendingRequestsMeta = computed(() => {
    if (!this.whitelistRequests.hasValue()) {
      return this.i18n.t('admin.backoffice.home.attention.subtitles.requests');
    }
    const first = this.whitelistRequests.value()?.content?.[0];
    return first
      ? this.i18n.t('admin.backoffice.home.attention.subtitles.requestsSummary', {
          email: first.email,
        })
      : this.i18n.t('admin.backoffice.home.attention.subtitles.requests');
  });

  readonly alertsSummaryMeta = computed(() => {
    const alerts = this.status.alerts();
    if (!alerts || alerts.length === 0) {
      return this.i18n.t('admin.backoffice.home.attention.subtitles.alerts');
    }
    const courses = new Set(alerts.map(a => a.courseId).filter(Boolean)).size || 1;
    const oldestMs = alerts.reduce((min, a) => {
      const raw =
        (a as { openedAt?: string; createdAt?: string }).openedAt ??
        (a as { createdAt?: string }).createdAt;
      const ts = raw ? Date.parse(raw) : Date.now();
      return Number.isNaN(ts) ? min : Math.min(min, ts);
    }, Date.now());
    const days = Math.max(0, Math.floor((Date.now() - oldestMs) / 86_400_000));
    return this.i18n.t('admin.backoffice.home.attention.subtitles.alertsSummary', {
      courses,
      days,
    });
  });

  readonly aiCreditsVerifiedOk = computed(() => {
    const selected = this.selectedCourse();
    if (!selected || this.selectedCourseBudget.isLoading() || this.selectedCourseBudget.error()) {
      return false;
    }
    const val = this.selectedCourseBudget.value();
    return this.selectedCourseBudget.hasValue() && val !== null && val !== undefined;
  });

  readonly aiCreditsTitle = computed(() => {
    const selected = this.selectedCourse();
    if (!selected) {
      return this.i18n.t('admin.backoffice.home.attention.rows.aiCreditsSelectCourse');
    }
    if (this.selectedCourseBudget.isLoading()) {
      return this.i18n.t('admin.backoffice.home.attention.loading');
    }
    const err = this.selectedCourseBudget.error();
    if (err) {
      if ((err as { status?: number }).status === 404) {
        return this.i18n.t('admin.backoffice.home.attention.rows.aiCredits', {
          course: this.selectedCourseName(),
        });
      }
      return this.i18n.t('homeSummary.loadError');
    }
    if (this.aiCreditsVerifiedOk()) {
      return this.i18n.t('admin.backoffice.home.attention.rows.aiCreditsCourseOk', {
        course: this.selectedCourseName(),
      });
    }
    return this.i18n.t('admin.backoffice.home.attention.rows.aiCredits', {
      course: this.selectedCourseName(),
    });
  });

  /** "Alertas abiertas" and "see more" open the list of alerts, not the thresholds tab. */
  protected readonly alertsTab = ALERTS_TAB_QUERY;

  /** Welcome with the user's name, as on the generic home; the section title when it is unknown. */
  readonly greeting = computed(() => {
    this.i18n.lang();
    const user = this.auth.currentUser();
    return user
      ? this.i18n.t('admin.backoffice.home.greeting', {
          name: `${user.firstName} ${user.lastName}`,
        })
      : this.i18n.t('admin.backoffice.home.title');
  });

  readonly lede = computed(() => {
    this.i18n.lang();
    const rawRequests = this.pendingRequestsCount();
    const requests = this.canManageWhitelist() && typeof rawRequests === 'number' ? rawRequests : 0;
    const alerts = this.alertsState() === 'ready' ? Number(this.activeAlertCount()) : 0;
    const sources =
      this.canReadSourcesFreshness() && this.sourcesState() === 'ready'
        ? Number(this.sourcesNeedingAttention())
        : 0;
    const aiBudgetMissing =
      this.canViewAiConsumption() &&
      this.selectedCourse() &&
      !this.selectedCourseBudget.isLoading() &&
      (!this.selectedCourseBudget.error() ||
        (this.selectedCourseBudget.error() as { status?: number }).status === 404) &&
      !this.aiCreditsVerifiedOk()
        ? 1
        : 0;
    const total = requests + alerts + sources + aiBudgetMissing;
    if (total === 0) {
      return this.i18n.t('admin.backoffice.home.lede.none');
    }
    return this.i18n.t(`admin.backoffice.home.lede.${total === 1 ? 'one' : 'many'}`, {
      count: total,
    });
  });

  // ── Bars ─────────────────────────────────────────────────────────────────────────────────────
  /**
   * One card per risk level of the course, most urgent first: its name, count and share are text,
   * color only adds to them. Each one opens the teacher panel filtered by that level.
   */
  readonly riskRows = computed<RiskRow[]>(() => {
    this.i18n.lang();
    const counts = this.riskCounts();
    if (!counts) {
      return [];
    }
    const total = this.studentsWithRisk();
    return RISK_ROWS.map(({ key, level, tone, color }) => {
      const value = counts[key];
      const share = total > 0 ? Math.round((value / total) * 100) : 0;
      const label = this.i18n.t(`admin.backoffice.home.riskChart.${key}`);
      return {
        key,
        level,
        tone,
        color,
        label,
        value,
        hint: this.i18n.t(
          this.isPlatformView()
            ? 'admin.backoffice.home.riskChart.sharePlatform'
            : 'admin.backoffice.home.riskChart.share',
          { share },
        ),
        linkLabel: this.i18n.t(
          this.riskOpensSummary()
            ? 'admin.backoffice.home.riskChart.levelLinkSummary'
            : 'admin.backoffice.home.riskChart.levelLink',
          { count: value, level: label },
        ),
      };
    });
  });

  /** The same levels as slices of the donut, in the color of their card. */
  readonly riskSlices = computed<GenericChartPoint[]>(() =>
    this.riskRows().map(({ label, value, color }) => ({ label, value, color })),
  );

  /** Which view of the risk the block shows: one at a time, the donut unless the admin picked the cards. */
  readonly riskView = signal<RiskView>(savedRiskView());

  /** The two views of the risk block, as the options of its switch. */
  readonly riskViewOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'chart', label: this.i18n.t('admin.backoffice.home.riskChart.view.chart') },
      { value: 'levels', label: this.i18n.t('admin.backoffice.home.riskChart.view.levels') },
    ];
  });

  /** Shows the view the admin picked and remembers it for the next visit. */
  setRiskView(view: string): void {
    const picked: RiskView = view === 'levels' ? 'levels' : 'chart';
    this.riskView.set(picked);
    try {
      localStorage.setItem(RISK_VIEW_KEY, picked);
    } catch {
      // The preference is a convenience: without storage the donut is shown.
    }
  }

  /** Approval rate of the course and when its risk was last computed, whichever of them is known. */
  readonly riskFacts = computed(() => {
    this.i18n.lang();
    if (this.isPlatformView()) {
      const approval = this.lastOverview()?.approvalRate;
      return approval?.status === 'AVAILABLE' && approval.pct !== null
        ? this.i18n.t('admin.backoffice.home.riskChart.approvalPlatform', {
            rate: Math.round(approval.pct),
          })
        : '';
    }
    const panel = this.lastPanel();
    if (!panel) {
      return '';
    }
    const facts: string[] = [];
    if (panel.courseApprovalRate !== null) {
      facts.push(
        this.i18n.t('admin.backoffice.home.riskChart.approval', {
          rate: Math.round(panel.courseApprovalRate),
        }),
      );
    }
    const computedAt = Math.max(
      ...panel.students.map(student => Date.parse(student.riskComputedAt ?? '') || 0),
      0,
    );
    if (computedAt > 0) {
      const { unit, count } = agoOf((Date.now() - computedAt) / 60_000);
      facts.push(
        this.i18n.t('admin.backoffice.home.riskChart.computedAt', {
          when: this.i18n.t(`admin.backoffice.home.ago.${unit}`, { count }),
        }),
      );
    }
    return facts.join(' · ');
  });

  /** How many students got worse and how many better since the previous computation, as text. */
  readonly riskTrend = computed(() => {
    this.i18n.lang();
    if (!this.selectedCourse()) {
      return null;
    }
    const panel = this.lastPanel();
    // The overview carries no previous computation, so the whole platform has no trend to tell.
    if (!panel || this.isPlatformView()) {
      return null;
    }
    const { WORSENED: worsened, IMPROVED: improved, SAME: same } = countTrends(panel.students);
    // With no earlier computation there is nothing to compare: better say nothing than "no change".
    if (worsened + improved + same === 0) {
      return null;
    }
    const say = (key: 'worsened' | 'improved', count: number): string =>
      this.i18n.t(`admin.backoffice.home.riskChart.${key}${count === 1 ? 'One' : 'Many'}`, {
        count,
      });
    return {
      worsened: worsened > 0 ? say('worsened', worsened) : '',
      improved: improved > 0 ? say('improved', improved) : '',
    };
  });

  /** The most frequent reasons of risk among the students at high or medium risk. */
  readonly riskReasons = computed<RiskReason[]>(() => {
    this.i18n.lang();
    if (!this.selectedCourse()) {
      return [];
    }
    const counts = new Map<string, number>();
    // The overview does not break the risk down by reason, only the panel of a course does.
    const students = this.isPlatformView() ? [] : (this.lastPanel()?.students ?? []);
    for (const student of students) {
      if (student.riskLevel !== 'RED' && student.riskLevel !== 'YELLOW') {
        continue;
      }
      const codes = new Set((student.riskFactors ?? '').split(',').map(code => code.trim()));
      for (const code of RISK_REASONS.filter(reason => codes.has(reason))) {
        counts.set(code, (counts.get(code) ?? 0) + 1);
      }
    }
    return [...counts]
      .sort(([, a], [, b]) => b - a)
      .slice(0, RISK_REASONS_SHOWN)
      .map(([code, count]) => ({
        code,
        count,
        text: this.i18n.t(`admin.backoffice.home.riskChart.reasons.${code}`),
      }));
  });

  /** Satisfaction of the courses that have enough answers to show it, the least satisfied first. */
  readonly satisfactionRows = computed<MeterRow[]>(() =>
    this.kpiList()
      .filter(
        kpi =>
          kpi.courseId !== null &&
          kpi.courseId !== PLATFORM_COURSE &&
          this.isCourseAvailable(kpi.courseId) &&
          csatKpiStatus(kpi) === 'AVAILABLE' &&
          kpi.satisfiedPct !== null,
      )
      .map(kpi => ({
        key: kpi.courseId ?? '',
        label: this.courses.label(kpi.courseId ?? ''),
        value: Math.round(kpi.satisfiedPct ?? 0),
        tone: 'primary' as const,
      }))
      .sort((a, b) => a.value - b.value)
      .slice(0, MAX_CSAT_COURSES),
  );

  /**
   * One row per source, as the data monitor lists them: its state, with the same words and tone,
   * and when its last event arrived. The order is the monitor's too: what needs attention first.
   */
  readonly freshnessRows = computed(() => {
    this.i18n.lang();
    const now = Date.now();
    return [...this.status.sources()]
      .sort((a, b) => SOURCE_STATUS_ORDER[a.status] - SOURCE_STATUS_ORDER[b.status])
      .map(source => {
        const guide = SOURCE_STATUS_GUIDE[source.status];
        return {
          name: teamName(source.sourceTeam, key => this.i18n.t(key)),
          status: this.i18n.t(guide.labelKey),
          tone: guide.tone,
          lastEvent:
            source.lastEventAt === null
              ? this.i18n.t(`${MONITOR_KEY}.sources.neverPublished`)
              : formatRelativeTime(source.lastEventAt, { locale: this.i18n.locale(), now }),
        };
      });
  });

  /** Latest audit changes, each named as the audit screen names it (the code when it has no name). */
  readonly recentChanges = computed<RecentChange[]>(() => {
    this.i18n.lang();
    return (this.lastAudit()?.items ?? []).slice(0, MAX_RECENT_CHANGES).map((entry: AuditEntry) => {
      const key = eventLabelKey(entry.eventType);
      return {
        eventId: entry.eventId,
        occurredAt: entry.occurredAt,
        label: this.changeLabel(entry, key),
      };
    });
  });

  readonly loading = computed(
    () =>
      this.status.loading() ||
      (this.satisfaction()?.isLoading() ?? false) ||
      this.panel.isLoading() ||
      this.overview.isLoading() ||
      this.audit.isLoading(),
  );

  private readonly adminHomeCourseScope = inject(AdminHomeCourseScopeService);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    effect(() => {
      if (this.isAdmin()) {
        this.adminHomeCourseScope.register(courseId => this.selectCourse(courseId));
        this.adminHomeCourseScope.allowAll.set(this.canReadPlatformOverview());
        this.adminHomeCourseScope.value.set(this.selectedCourse() ?? '');
        this.adminHomeCourseScope.extraIds.set(this.seenCourseIds());
        this.adminHomeCourseScope.extraNames.set(this.courses.names());
      } else {
        this.adminHomeCourseScope.unregister();
      }
    });
    this.destroyRef.onDestroy(() => this.adminHomeCourseScope.unregister());

    // The courses the admin can pick, and the ones the satisfaction rows list, are shown by name.
    effect(() => {
      const ids = new Set(this.courseChoice().ids);
      for (const kpi of this.kpiList()) {
        if (
          kpi.courseId &&
          kpi.courseId !== PLATFORM_COURSE &&
          this.isCourseAvailable(kpi.courseId)
        ) {
          ids.add(kpi.courseId);
        }
      }
      const selected = this.selectedCourse();
      if (selected) {
        ids.add(selected);
      }
      this.courses.request(ids);
    });
    // The blocks are a live picture of the platform (open alerts, minutes without events), so an
    // overview left open reads them again on its own, silently: nothing on screen says it. A GESTOR
    // has no blocks, so nothing is polled: the tick is skipped while the admin permission does not
    // hold. The blocks keep their data while they reload.
    pollEvery(() => this.reloadAll(), {
      intervalMs: HOME_REFRESH_MS,
      isBusy: () => !this.isAdmin() || this.loading(),
    });
  }

  /**
   * Readable line for a change of the audit: the name of the event and, for a parameter, which one
   * by the name its catalog declares (e.g. "Actualización de parámetro «Tope de monedas por
   * ajuste»"), not its key. An event without a name is shown as its code.
   */
  private changeLabel(entry: AuditEntry, key: string | null): string {
    const parameter = resourceNameOf(entry);
    const parameterName =
      parameter !== MISSING_VALUE && !isUuid(parameter) ? { name: parameter } : null;
    if (parameterName && entry.eventType === 'PARAMETER_CHANGED') {
      return this.i18n.t('admin.backoffice.home.changes.parameterChanged', parameterName);
    }
    return key ? this.i18n.t(key) : entry.eventType;
  }

  /**
   * Picks the course whose risk is shown, or the whole platform.
   *
   * @param courseId course the admin chose; an empty value is the whole platform.
   */
  selectCourse(courseId: string): void {
    this.explicitPick.set(courseId);
  }

  /** Reads every block again; a request still in flight ignores the reload, so reads never pile up. */
  private reloadAll(): void {
    this.status.reload();
    this.satisfaction()?.reload();
    this.reloadPanel();
    this.overview.reload();
    this.audit.reload();
  }

  /**
   * The read of the panel on each read of the overview; a course without data (404) is asked again
   * only once every {@link NOT_FOUND_RETRY_TICKS} reads.
   */
  private reloadPanel(): void {
    if (!this.courseWithoutData()) {
      this.notFoundSkips = 0;
      this.panel.reload();
      return;
    }
    this.notFoundSkips += 1;
    if (this.notFoundSkips % NOT_FOUND_RETRY_TICKS === 0) {
      this.panel.reload();
    }
  }

  // Arrow functions: the shared error block of the template receives them as plain callbacks.

  /** Reads the alerts behind the attention queue without retrying the separate freshness block. */
  readonly reloadAttention = (): void => this.status.reloadAlerts();

  readonly reloadSatisfaction = (): void => {
    this.satisfaction()?.reload();
  };

  readonly reloadRisk = (): void => {
    if (this.isPlatformView()) {
      this.overview.reload();
    } else {
      this.panel.reload();
    }
  };

  readonly reloadChanges = (): void => {
    this.audit.reload();
  };
}
