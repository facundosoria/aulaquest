import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { catchError, distinctUntilChanged, filter, of, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericChartPoint,
  GenericEmptyState,
  GenericInput,
  GenericSkeleton,
  GenericStat,
  GenericSubtitle,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { AppNumberPipe, RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  PERIOD_TOO_LONG_KEY,
  PERIOD_TOO_SHORT_KEY,
  createLinkedDateRange,
  defaultPeriodStartIsoDate,
  todayIsoDate,
  validatePeriodBounds,
} from '../../../../utils/date-range.util';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { DashboardAccessibleChartComponent } from '../../../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import { AdminDashboardsService } from '../../data-access/admin-dashboards.service';
import {
  AccountingMetricsData,
  CourseMetricsData,
  MarketMetricsData,
  UserMetricsData,
} from '../../data-access/admin-dashboards.models';
import { ADMIN_DASHBOARDS_HELP_TOPICS } from '../../help-topics';

export type DashboardTab = 'courses' | 'users' | 'accounting' | 'market';

interface DashboardQueryRange {
  from: string;
  to: string;
  courseId?: string;
}

@Component({
  selector: 'app-admin-dashboards-page',
  standalone: true,
  imports: [
    CoursePickerComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericInput,
    GenericSkeleton,
    GenericStat,
    GenericTabs,
    GenericSubtitle,
    GenericTitle,
    AppNumberPipe,
    TPipe,
    DashboardAccessibleChartComponent,
    HelpHintComponent,
  ],
  templateUrl: './admin-dashboards-page.component.html',
  styleUrl: './admin-dashboards-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminDashboardsPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly dashboardsService = inject(AdminDashboardsService);
  private readonly i18n = inject(I18nPort);
  private readonly systemSettings = inject(SystemSettingsService, { optional: true });
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly help = ADMIN_DASHBOARDS_HELP_TOPICS;

  readonly reportLimits = computed(
    () => this.systemSettings?.settings().reportLimits ?? DEFAULT_SYSTEM_SETTINGS.reportLimits,
  );

  private readonly defaultFromDate = computed(() =>
    defaultPeriodStartIsoDate(new Date(), this.reportLimits().defaultDays),
  );

  private readonly defaultRange = computed(() => ({
    from: this.defaultFromDate(),
    to: todayIsoDate(),
  }));

  private readonly dateRange = createLinkedDateRange(this.defaultRange);

  readonly selectedTab = signal<DashboardTab>(this.initialTab());
  readonly selectedCourseId = signal<string>(this.initialCourseId());

  readonly coursesLoading = signal(true);
  readonly coursesError = signal<string | null>(null);

  readonly usersLoading = signal(true);
  readonly usersError = signal<string | null>(null);

  readonly accountingLoading = signal(this.initialTab() === 'accounting');
  readonly accountingError = signal<string | null>(null);

  readonly marketLoading = signal(true);
  readonly marketError = signal<string | null>(null);

  readonly coursesState = this.dashboardsService.courseCatalogState;

  // Date filters initialized with the configured SYS-05 default reporting period.
  readonly fromDate = this.dateRange.from;
  readonly toDate = this.dateRange.to;
  readonly today = signal<string>(todayIsoDate());

  readonly dateRangeError = computed<string | null>(() => {
    this.i18n.lang();
    const from = this.fromDate();
    const to = this.toDate();
    const today = this.today();
    const limits = this.reportLimits();

    if (!from || !to) {
      return this.i18n.t('admin.dashboards.filters.missing');
    }
    if (to < from) {
      return this.i18n.t('admin.dashboards.filters.reversed');
    }
    if (from > today || to > today) {
      return this.i18n.t('admin.dashboards.filters.future');
    }
    const violation = validatePeriodBounds(from, to, limits);
    if (violation === 'PERIOD_TOO_SHORT') {
      return this.i18n.t(PERIOD_TOO_SHORT_KEY, { min: limits.minDays });
    }
    if (violation === 'PERIOD_TOO_LONG') {
      return this.i18n.t(PERIOD_TOO_LONG_KEY, { max: limits.maxDays });
    }
    return null;
  });

  readonly hasCustomFilter = computed<boolean>(() => {
    return (
      this.fromDate() !== this.defaultFromDate() ||
      this.toDate() !== todayIsoDate() ||
      this.selectedCourseId() !== ''
    );
  });

  private readonly initialCourseMetrics: CourseMetricsData = {
    totalCourses: 0,
    activeCourses: 0,
    plannedCourses: 0,
    finishedCourses: 0,
    statusDistribution: [],
    totalEnrollments: 0,
    activeEnrollments: 0,
    totalProfessors: 0,
  };

  private readonly initialUserMetrics: UserMetricsData = {
    totalUsers: 0,
    activeUsers: 0,
    roleDistribution: [],
    statusDistribution: [],
    activeLast24h: null,
    activeLast7d: null,
    activeLast30d: null,
    twoFactorEnabledPct: null,
    signups: [],
  };

  private readonly initialAccountingMetrics: AccountingMetricsData = {
    totalCoins: null,
    totalLives: null,
    courseBalances: [],
    coinsEarned: null,
    coinsSpent: null,
    coinsInCirculation: null,
    coinsReserved: null,
    avgCoinsPerStudent: null,
    livesLost: null,
    studentsWithoutLives: null,
    cohortsWithAccounts: null,
  };

  private readonly initialMarketMetrics: MarketMetricsData = {
    status: 'OK',
    coursesWithSales: null,
    coinsSpent: null,
    confirmedOrders: null,
    failedOrders: null,
    orderStatusDistribution: [],
  };

  private readonly queryRange = computed<DashboardQueryRange | null>(() => {
    if (this.dateRangeError() !== null) {
      return null;
    }
    const courseId = this.selectedCourseId();
    return {
      from: this.fromDate(),
      to: this.toDate(),
      ...(courseId ? { courseId } : {}),
    };
  });

  private readonly queryRange$ = toObservable(this.queryRange);

  /**
   * Evaluates queryRange and tab together so accounting metrics load lazily only when
   * the active tab is 'accounting', avoiding unnecessary requests on other tabs.
   */
  private readonly accountingQueryRange = computed(() => {
    const range = this.queryRange();
    if (!range || this.selectedTab() !== 'accounting') return null;
    return range;
  });

  private readonly accountingQueryRange$ = toObservable(this.accountingQueryRange);

  readonly courseMetrics = toSignal(
    this.queryRange$.pipe(
      filter((range): range is DashboardQueryRange => range !== null),
      tap(() => {
        this.coursesLoading.set(true);
        this.coursesError.set(null);
      }),
      switchMap(range =>
        this.dashboardsService.getCourseMetrics(range.from, range.to, range.courseId).pipe(
          tap({
            next: () => {
              this.coursesLoading.set(false);
              this.coursesError.set(null);
            },
            error: () => {
              this.coursesLoading.set(false);
              this.coursesError.set(this.i18n.t('admin.courseCatalog.loadError'));
            },
          }),
          catchError(() => of(this.initialCourseMetrics)),
        ),
      ),
    ),
    {
      initialValue: this.initialCourseMetrics,
    },
  );

  readonly userMetrics = toSignal(
    this.queryRange$.pipe(
      filter((range): range is DashboardQueryRange => range !== null),
      tap(() => {
        this.usersLoading.set(true);
        this.usersError.set(null);
      }),
      switchMap(range =>
        this.dashboardsService.getUserMetrics(range.from, range.to, range.courseId).pipe(
          tap({
            next: () => {
              this.usersLoading.set(false);
              this.usersError.set(null);
            },
            error: () => {
              this.usersLoading.set(false);
              this.usersError.set(this.i18n.t('admin.dashboards.users.error'));
            },
          }),
          catchError(() => of(this.initialUserMetrics)),
        ),
      ),
    ),
    {
      initialValue: this.initialUserMetrics,
    },
  );

  readonly accountingMetrics = toSignal(
    this.accountingQueryRange$.pipe(
      filter((query): query is NonNullable<typeof query> => query !== null),
      distinctUntilChanged(
        (prev, curr) =>
          prev.from === curr.from && prev.to === curr.to && prev.courseId === curr.courseId,
      ),
      tap(() => {
        this.accountingLoading.set(true);
        this.accountingError.set(null);
      }),
      switchMap(range =>
        this.dashboardsService.getAccountingMetrics(range.from, range.to, range.courseId).pipe(
          tap({
            next: () => {
              this.accountingLoading.set(false);
              this.accountingError.set(null);
            },
            error: () => {
              this.accountingLoading.set(false);
              this.accountingError.set(this.i18n.t('admin.dashboards.accounting.error'));
            },
          }),
          catchError(() => of(this.initialAccountingMetrics)),
        ),
      ),
    ),
    {
      initialValue: this.initialAccountingMetrics,
    },
  );

  readonly marketMetrics = toSignal(
    this.queryRange$.pipe(
      filter((range): range is DashboardQueryRange => range !== null),
      tap(() => {
        this.marketLoading.set(true);
        this.marketError.set(null);
      }),
      switchMap(range =>
        this.dashboardsService.getMarketMetrics(range.from, range.to, range.courseId).pipe(
          tap({
            next: () => {
              this.marketLoading.set(false);
              this.marketError.set(null);
            },
            error: () => {
              this.marketLoading.set(false);
              this.marketError.set(this.i18n.t('admin.dashboards.market.error'));
            },
          }),
          catchError(() => of(this.initialMarketMetrics)),
        ),
      ),
    ),
    {
      initialValue: this.initialMarketMetrics,
    },
  );

  /** The accounting tab shows only with a real source: no zeros stand in for missing data. */
  readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'courses', label: this.i18n.t('admin.dashboards.tabs.courses') },
    { id: 'users', label: this.i18n.t('admin.dashboards.tabs.users') },
    ...(this.dashboardsService.hasAccountingSource
      ? [{ id: 'accounting', label: this.i18n.t('admin.dashboards.tabs.accounting') }]
      : []),
    { id: 'market', label: this.i18n.t('admin.dashboards.tabs.market') },
  ]);

  readonly courseEnrollmentChartPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    const total = this.courseMetrics().totalEnrollments;
    const active = this.courseMetrics().activeEnrollments;
    const inactive = Math.max(0, total - active);
    const points: GenericChartPoint[] = [];
    if (active > 0) {
      points.push({
        label: this.i18n.t('admin.dashboards.courses.activeEnrollmentsLabel'),
        value: active,
      });
    }
    if (inactive > 0) {
      points.push({
        label: this.i18n.t('admin.dashboards.courses.inactiveEnrollmentsLabel'),
        value: inactive,
      });
    }
    return points;
  });

  readonly courseChartPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    return this.courseMetrics().statusDistribution.map(item => ({
      label: this.translateCourseStatus(item.label),
      value: item.value,
    }));
  });

  readonly userRoleChartPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    return this.userMetrics().roleDistribution.map(item => ({
      label: this.translateRole(item.label),
      value: item.value,
    }));
  });

  readonly userStatusChartPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    return this.userMetrics().statusDistribution.map(item => ({
      label: this.translateAccountStatus(item.label),
      value: item.value,
    }));
  });

  readonly activeEnrollmentRate = computed<number | null>(() => {
    const total = this.courseMetrics().totalEnrollments;
    if (!total || total <= 0) return null;
    const active = this.courseMetrics().activeEnrollments;
    return Math.round((active / total) * 100);
  });

  readonly avgEnrollmentsPerCourse = computed<number | null>(() => {
    const courses = this.courseMetrics().activeCourses || this.courseMetrics().totalCourses;
    if (!courses || courses <= 0) return null;
    const total = this.courseMetrics().totalEnrollments;
    return Math.round((total / courses) * 10) / 10;
  });

  readonly studentsPerProfessor = computed<number | null>(() => {
    const profs = this.courseMetrics().totalProfessors;
    if (!profs || profs <= 0) return null;
    const enrollments = this.courseMetrics().totalEnrollments;
    return Math.round((enrollments / profs) * 10) / 10;
  });

  readonly studentsCount = computed<number>(() => {
    const item = this.userMetrics().roleDistribution.find(r => r.label.toUpperCase() === 'STUDENT');
    return item ? item.value : 0;
  });

  readonly professorsCount = computed<number>(() => {
    const item = this.userMetrics().roleDistribution.find(
      r => r.label.toUpperCase() === 'PROFESSOR',
    );
    return item ? item.value : 0;
  });

  readonly gestorsCount = computed<number>(() => {
    const item = this.userMetrics().roleDistribution.find(r => r.label.toUpperCase() === 'GESTOR');
    return item ? item.value : 0;
  });

  readonly adminsCount = computed<number>(() => {
    const item = this.userMetrics().roleDistribution.find(r => r.label.toUpperCase() === 'ADMIN');
    return item ? item.value : 0;
  });

  readonly stickinessRatio = computed<number | null>(() => {
    const last30d = this.userMetrics().activeLast30d;
    const last24h = this.userMetrics().activeLast24h;
    if (last30d === null || last24h === null || last30d <= 0) return null;
    return Math.round((last24h / last30d) * 100);
  });

  readonly userActivityWindowChartPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    const points: GenericChartPoint[] = [];
    const h24 = this.userMetrics().activeLast24h;
    const d7 = this.userMetrics().activeLast7d;
    const d30 = this.userMetrics().activeLast30d;
    if (h24 !== null && h24 > 0) {
      points.push({
        label: this.i18n.t('admin.dashboards.users.active24hLabel'),
        value: h24,
      });
    }
    if (d7 !== null && d7 > 0) {
      points.push({
        label: this.i18n.t('admin.dashboards.users.active7dLabel'),
        value: d7,
      });
    }
    if (d30 !== null && d30 > 0) {
      points.push({
        label: this.i18n.t('admin.dashboards.users.active30dLabel'),
        value: d30,
      });
    }
    return points;
  });

  /** The label is only the period: the count is drawn by the chart as its value, not in the label. */
  readonly userSignupChartPoints = computed<GenericChartPoint[]>(() =>
    this.userMetrics().signups.map(s => ({ label: s.period, value: s.count })),
  );

  readonly studentsWithoutLivesPct = computed<number | null>(() => {
    const withoutLives = this.accountingMetrics().studentsWithoutLives;
    const students = this.studentsCount();
    if (withoutLives === null || students <= 0) return null;
    return Math.round((withoutLives / students) * 100);
  });

  readonly coinsVelocity = computed<number | null>(() => {
    const spent = this.accountingMetrics().coinsSpent;
    const earned = this.accountingMetrics().coinsEarned;
    if (spent === null || earned === null || earned <= 0) return null;
    return Math.round((spent / earned) * 100);
  });

  /** Coins spent per confirmed purchase: every confirmed purchase is a sale. */
  readonly avgTicket = computed<number | null>(() => {
    const spent = this.marketMetrics().coinsSpent;
    const sales = this.marketMetrics().confirmedOrders;
    if (spent === null || sales === null || sales <= 0) return null;
    return Math.round((spent / sales) * 10) / 10;
  });

  readonly orderSuccessRate = computed<number | null>(() => {
    const confirmed = this.marketMetrics().confirmedOrders;
    const failed = this.marketMetrics().failedOrders;
    if (confirmed === null || failed === null) return null;
    const total = confirmed + failed;
    if (total <= 0) return null;
    return Math.round((confirmed / total) * 100);
  });

  readonly accountingChartPoints = computed<GenericChartPoint[]>(() => {
    const m = this.accountingMetrics();
    if (m.courseBalances.length > 0) {
      return m.courseBalances.map(item => ({
        label: item.courseName ?? item.courseId,
        value: item.coins,
      }));
    }
    const pts: GenericChartPoint[] = [];
    if ((m.coinsEarned ?? 0) > 0) {
      pts.push({
        label: this.i18n.t('admin.dashboards.accounting.coinsEarned'),
        value: m.coinsEarned!,
      });
    }
    if ((m.coinsSpent ?? 0) > 0) {
      pts.push({
        label: this.i18n.t('admin.dashboards.accounting.coinsSpent'),
        value: m.coinsSpent!,
      });
    }
    if ((m.coinsReserved ?? 0) > 0) {
      pts.push({
        label: this.i18n.t('admin.dashboards.accounting.coinsReserved'),
        value: m.coinsReserved!,
      });
    }
    return pts;
  });

  constructor() {
    const destroyRef = inject(DestroyRef);
    // The courses tab says itself when the courses cannot be read: no toast repeats it.
    this.dashboardsService.explainCourseFailures(destroyRef);

    if (this.route.queryParamMap) {
      this.route.queryParamMap.pipe(takeUntilDestroyed(destroyRef)).subscribe(params => {
        const tabParam = params.get('tab');
        if (tabParam === 'accounting' && this.dashboardsService.hasAccountingSource) {
          if (this.selectedTab() !== 'accounting') {
            this.selectedTab.set('accounting');
          }
        } else if (tabParam === 'users' || tabParam === 'market' || tabParam === 'courses') {
          if (this.selectedTab() !== tabParam) {
            this.selectedTab.set(tabParam);
          }
        }

        const courseParam = params.get('courseId') ?? '';
        if (this.selectedCourseId() !== courseParam) {
          this.selectedCourseId.set(courseParam);
        }
      });
    }
  }

  readonly marketChartPoints = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    return this.marketMetrics().orderStatusDistribution.map(item => ({
      label: this.translateMarketOrderStatus(item.label),
      value: item.value,
    }));
  });

  readonly formatCompactNumber = (value: number): string =>
    this.regionalFormat.compactNumber(value);

  /**
   * A KPI as text: the number, or "not available" when the source did not report it. A missing
   * figure is never shown as 0, which would read as a measured zero.
   *
   * @param value figure reported by the source, or null when it is not available.
   * @param suffix unit appended to a reported figure (for example `%`).
   */
  figure(value: number | null, suffix = ''): string {
    this.i18n.lang();
    return value === null
      ? this.i18n.t('admin.dashboards.unavailable')
      : `${this.regionalFormat.number(value)}${suffix}`;
  }

  /**
   * Compact KPI text (`K`, `M`, `B`, `T`, up to 2 decimals), or "not available" when null.
   */
  compactFigure(value: number | null, suffix = ''): string {
    this.i18n.lang();
    return value === null
      ? this.i18n.t('admin.dashboards.unavailable')
      : `${this.regionalFormat.compactNumber(value)}${suffix}`;
  }

  onTabSelected(tabId: string): void {
    if (this.tabs().some(tab => tab.id === tabId)) {
      this.selectedTab.set(tabId as DashboardTab);
    }
    this.syncQueryParams();
  }

  /** "Reintentar" of the courses tab. */
  retryCourses(): void {
    this.dashboardsService.retryCourses();
  }

  private initialTab(): DashboardTab {
    const tab = this.route.snapshot.queryParamMap.get('tab');
    if (tab === 'accounting' && this.dashboardsService.hasAccountingSource) {
      return tab;
    }
    return tab === 'users' || tab === 'market' ? tab : 'courses';
  }

  private initialCourseId(): string {
    return this.route.snapshot.queryParamMap.get('courseId') ?? '';
  }

  setCourseId(courseId: string): void {
    this.selectedCourseId.set(courseId);
    this.syncQueryParams();
  }

  setFromDate(value: string): void {
    this.fromDate.set(value);
    this.syncQueryParams();
  }

  setToDate(value: string): void {
    this.toDate.set(value);
    this.syncQueryParams();
  }

  resetFilters(): void {
    this.dateRange.reset();
    this.selectedCourseId.set('');
    this.syncQueryParams();
  }

  resetDates(): void {
    this.resetFilters();
  }

  private syncQueryParams(): void {
    const queryParams: Record<string, string | null> = {
      tab: this.selectedTab() === 'courses' ? null : this.selectedTab(),
      courseId: this.selectedCourseId() || null,
      from: this.fromDate() !== this.defaultFromDate() ? this.fromDate() : null,
      to: this.toDate() !== todayIsoDate() ? this.toDate() : null,
    };
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  refreshToday(): void {
    this.today.set(todayIsoDate());
  }

  private translateCourseStatus(status: string): string {
    const normalized = this.normalizeCourseStatus(status);
    const key = `admin.dashboards.courseStatuses.${normalized}`;
    const translated = this.i18n.t(key);
    return translated !== key ? translated : status;
  }

  private normalizeCourseStatus(status: string): string {
    const upper = (status ?? '').trim().toUpperCase();
    if (upper === 'ACTIVE' || upper === 'ACTIVOS' || upper === 'ACTIVO') {
      return 'ACTIVE';
    }
    if (
      upper === 'DRAFT' ||
      upper === 'BORRADOR' ||
      upper === 'PLANIFICADOS' ||
      upper === 'PLANIFICADO'
    ) {
      return 'DRAFT';
    }
    if (
      upper === 'ARCHIVED' ||
      upper === 'ARCHIVADOS' ||
      upper === 'FINALIZADOS' ||
      upper === 'FINALIZADO'
    ) {
      return 'ARCHIVED';
    }
    return upper;
  }

  private translateRole(role: string): string {
    const key = `admin.dashboards.roles.${role}`;
    const translated = this.i18n.t(key);
    return translated !== key ? translated : role;
  }

  private translateAccountStatus(status: string): string {
    const key = `admin.dashboards.userStatuses.${status}`;
    const translated = this.i18n.t(key);
    return translated !== key ? translated : status;
  }

  private translateMarketOrderStatus(status: string): string {
    const key = `admin.dashboards.marketOrderStatuses.${status}`;
    const translated = this.i18n.t(key);
    return translated !== key ? translated : status;
  }
}
