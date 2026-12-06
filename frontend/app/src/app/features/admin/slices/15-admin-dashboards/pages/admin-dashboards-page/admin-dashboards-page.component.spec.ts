// @vitest-environment jsdom
import '@angular/compiler';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericChart } from '@2026-p4-fe/ui';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { API } from '../../../../../../core/config/api.config';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import {
  PERIOD_TOO_LONG_KEY,
  PERIOD_TOO_SHORT_KEY,
  defaultPeriodStartIsoDate,
  todayIsoDate,
} from '../../../../utils/date-range.util';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettings,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../../../core/config/system-settings/system-settings.testing';
import { AdminDashboardsPageComponent } from './admin-dashboards-page.component';
import { AdminDashboardsService } from '../../data-access/admin-dashboards.service';
import { HttpAdminAccountingSource } from '../../data-access/http-admin-accounting-source.service';
import {
  AccountingMetricsData,
  CourseMetricsData,
  MarketMetricsData,
  UserMetricsData,
} from '../../data-access/admin-dashboards.models';

type CatalogState = 'idle' | 'loading' | 'ready' | 'error';

interface FakeDashboardsService {
  courseCatalogState: WritableSignal<CatalogState>;
  hasAccountingSource: boolean;
  explainCourseFailures: ReturnType<typeof vi.fn>;
  retryCourses: ReturnType<typeof vi.fn>;
  getCourseMetrics: () => Observable<CourseMetricsData>;
  getUserMetrics: () => Observable<UserMetricsData>;
  getAccountingMetrics: () => Observable<AccountingMetricsData>;
  getMarketMetrics: () => Observable<MarketMetricsData>;
}

describe('AdminDashboardsPageComponent', () => {
  let component: AdminDashboardsPageComponent;
  let fixture: ComponentFixture<AdminDashboardsPageComponent>;
  let i18n: I18nPort;
  let catalogStateSignal: ReturnType<typeof signal<'idle' | 'loading' | 'ready' | 'error'>>;
  let settingsSignal: WritableSignal<SystemSettings>;
  let settingsLoaded: WritableSignal<boolean>;

  // A fresh fake per test: a test that makes a read fail must not leak into the next one.
  const createFakeDashboardsService = (): FakeDashboardsService & {
    accountingRefreshSignal: WritableSignal<number>;
    invalidateAccountingMetrics: ReturnType<typeof vi.fn>;
  } => ({
    courseCatalogState: signal<'idle' | 'loading' | 'ready' | 'error'>('ready'),
    hasAccountingSource: true,
    accountingRefreshSignal: signal(0),
    invalidateAccountingMetrics: vi.fn(),
    explainCourseFailures: vi.fn(),
    retryCourses: vi.fn(),
    getCourseMetrics: (): Observable<CourseMetricsData> =>
      of<CourseMetricsData>({
        totalCourses: 5,
        activeCourses: 3,
        plannedCourses: 1,
        finishedCourses: 1,
        statusDistribution: [
          { label: 'ACTIVE', value: 3 },
          { label: 'DRAFT', value: 1 },
          { label: 'ARCHIVED', value: 1 },
        ],
        totalEnrollments: 50,
        activeEnrollments: 45,
        totalProfessors: 4,
      }),
    getUserMetrics: (): Observable<UserMetricsData> =>
      of<UserMetricsData>({
        totalUsers: 17,
        activeUsers: 8,
        roleDistribution: [{ label: 'STUDENT', value: 7 }],
        statusDistribution: [
          { label: 'ACTIVE', value: 8 },
          { label: 'PENDING_COURSE', value: 5 },
          { label: 'PENDING_EMAIL', value: 4 },
        ],
        activeLast24h: 3,
        activeLast7d: 8,
        activeLast30d: 12,
        twoFactorEnabledPct: 60,
        signups: [{ period: '2026-10', count: 17 }],
      }),
    getAccountingMetrics: (): Observable<AccountingMetricsData> =>
      of<AccountingMetricsData>({
        totalCoins: 500,
        totalLives: 15,
        courseBalances: [{ courseId: 'c1', courseName: 'Curso 1', coins: 200, lives: 5 }],
        coinsEarned: 600,
        coinsSpent: 100,
        coinsInCirculation: 500,
        coinsReserved: 20,
        avgCoinsPerStudent: 25,
        livesLost: 5,
        studentsWithoutLives: 1,
        cohortsWithAccounts: 2,
      }),
    getMarketMetrics: (): Observable<MarketMetricsData> =>
      of<MarketMetricsData>({
        status: 'OK',
        coursesWithSales: 2,
        coinsSpent: 3000,
        confirmedOrders: 9,
        failedOrders: 1,
        orderStatusDistribution: [
          { label: 'CONFIRMED', value: 9 },
          { label: 'FAILED', value: 1 },
        ],
      }),
  });
  let fakeDashboardsService: FakeDashboardsService;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    catalogStateSignal = signal<'idle' | 'loading' | 'ready' | 'error'>('ready');
    const systemSettingsStub = createSystemSettingsStub();
    settingsSignal = systemSettingsStub.settings;
    settingsLoaded = systemSettingsStub.isLoaded;
    fakeDashboardsService = createFakeDashboardsService();
    fakeDashboardsService.courseCatalogState = catalogStateSignal;
    fakeDashboardsService.hasAccountingSource = true;

    await TestBed.configureTestingModule({
      imports: [AdminDashboardsPageComponent],
      providers: [
        provideSwitchableI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: { get: (): null => null } } },
        },
        { provide: AdminDashboardsService, useValue: fakeDashboardsService },
        {
          provide: SystemSettingsService,
          useValue: systemSettingsStub,
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AdminDashboardsPageComponent);
    component = fixture.componentInstance;
    i18n = TestBed.inject(I18nPort);
    fixture.detectChanges();
  });

  it('should create and display title', (): void => {
    expect(component).toBeTruthy();
    expect(component.selectedTab()).toBe('courses');
  });

  it('renders contextual help beside title in title-row and never nested inside generic-title', (): void => {
    const host = fixture.nativeElement as HTMLElement;
    const titleRowHelp = host.querySelector('.title-row app-help-hint');
    const nestedInTitle = host.querySelector('generic-title app-help-hint');

    expect(titleRowHelp).not.toBeNull();
    expect(nestedInTitle).toBeNull();
  });

  it('renders contextual help beside each active dashboard tab header and never inside generic-title', (): void => {
    const host = fixture.nativeElement as HTMLElement;

    // Courses tab active
    component.onTabSelected('courses');
    fixture.detectChanges();
    const coursesTabHelp = host.querySelector(
      '#admin-dashboards-panel-courses .title-row app-help-hint',
    );
    expect(coursesTabHelp).not.toBeNull();
    expect(
      host.querySelector('#admin-dashboards-panel-courses generic-title app-help-hint'),
    ).toBeNull();

    // Users tab active
    component.onTabSelected('users');
    fixture.detectChanges();
    const usersTabHelp = host.querySelector(
      '#admin-dashboards-panel-users .title-row app-help-hint',
    );
    expect(usersTabHelp).not.toBeNull();
    expect(
      host.querySelector('#admin-dashboards-panel-users generic-title app-help-hint'),
    ).toBeNull();

    // Accounting tab active
    component.onTabSelected('accounting');
    fixture.detectChanges();
    const accountingTabHelp = host.querySelector(
      '#admin-dashboards-panel-accounting .title-row app-help-hint',
    );
    expect(accountingTabHelp).not.toBeNull();
    expect(
      host.querySelector('#admin-dashboards-panel-accounting generic-title app-help-hint'),
    ).toBeNull();

    // Market tab active
    component.onTabSelected('market');
    fixture.detectChanges();
    const marketTabHelp = host.querySelector(
      '#admin-dashboards-panel-market .title-row app-help-hint',
    );
    expect(marketTabHelp).not.toBeNull();
    expect(
      host.querySelector('#admin-dashboards-panel-market generic-title app-help-hint'),
    ).toBeNull();
  });

  it('should switch tabs and update active tab signal', (): void => {
    component.onTabSelected('users');
    expect(component.selectedTab()).toBe('users');

    component.onTabSelected('accounting');
    expect(component.selectedTab()).toBe('accounting');

    component.onTabSelected('market');
    expect(component.selectedTab()).toBe('market');
  });

  it('defaults date filter to the configured SYS-05 default reporting period (30 days)', (): void => {
    expect(component.fromDate()).toBe(defaultPeriodStartIsoDate());
    expect(component.toDate()).toBe(todayIsoDate());
    expect(component.hasCustomFilter()).toBe(false);
    expect(component.dateRangeError()).toBeNull();
  });

  it('updates default fromDate reactively without reload when SYS-05 defaultDays changes', (): void => {
    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 14, maxDays: 180 },
    });
    fixture.detectChanges();

    expect(component.fromDate()).toBe(defaultPeriodStartIsoDate(new Date(), 14));
    expect(component.hasCustomFilter()).toBe(false);
  });

  it('renders the filter toolbar with from and to date inputs', (): void => {
    const host = fixture.nativeElement as HTMLElement;
    const toolbar = host.querySelector<HTMLElement>('.filters-toolbar');
    expect(toolbar).not.toBeNull();
    expect(toolbar?.getAttribute('role')).toBe('search');

    const inputs = host.querySelectorAll('generic-input');
    expect(inputs.length).toBe(2);
  });

  it('validates date range when reversed (to < from)', (): void => {
    component.setFromDate('2026-10-25');
    component.setToDate('2026-10-20');
    fixture.detectChanges();

    expect(component.dateRangeError()).toBe(i18n.t('admin.dashboards.filters.reversed'));
  });

  it('validates date range when future dates are entered', (): void => {
    component.setFromDate('2099-01-01');
    component.setToDate('2099-01-07');
    fixture.detectChanges();

    expect(component.dateRangeError()).toBe(i18n.t('admin.dashboards.filters.future'));
  });

  it('blocks dashboard queries and shows error when range is shorter than SYS-05 minDays', (): void => {
    const courseSpy = vi.spyOn(fakeDashboardsService, 'getCourseMetrics');
    courseSpy.mockClear();

    component.setFromDate('2026-10-01');
    component.setToDate('2026-10-06');
    fixture.detectChanges();

    expect(component.dateRangeError()).toBe(i18n.t(PERIOD_TOO_SHORT_KEY, { min: 7 }));
    expect(courseSpy).not.toHaveBeenCalled();
  });

  it('blocks dashboard queries and shows error when range exceeds SYS-05 maxDays', (): void => {
    const courseSpy = vi.spyOn(fakeDashboardsService, 'getCourseMetrics');
    courseSpy.mockClear();

    component.setFromDate('2026-01-01');
    component.setToDate('2026-10-01');
    fixture.detectChanges();

    expect(component.dateRangeError()).toBe(i18n.t(PERIOD_TOO_LONG_KEY, { max: 180 }));
    expect(courseSpy).not.toHaveBeenCalled();
  });

  it('accepts a range equal to SYS-05 maxDays (180 days)', (): void => {
    component.setFromDate('2026-01-01');
    component.setToDate('2026-06-29');
    fixture.detectChanges();

    expect(component.dateRangeError()).toBeNull();
  });

  it('re-evaluates minDays and maxDays live without reload when SYS-05 limits change', (): void => {
    component.setFromDate('2026-10-01');
    component.setToDate('2026-10-10');
    fixture.detectChanges();
    expect(component.dateRangeError()).toBeNull();

    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 15, defaultDays: 30, maxDays: 180 },
    });
    fixture.detectChanges();

    expect(component.dateRangeError()).toBe(i18n.t(PERIOD_TOO_SHORT_KEY, { min: 15 }));
  });

  it('preserves both fromDate and toDate when only toDate is edited and SYS-05 defaultDays changes, and re-links after resetFilters', (): void => {
    const initialFrom = component.fromDate();
    component.setToDate('2026-10-15');

    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 14, maxDays: 180 },
    });
    fixture.detectChanges();

    expect(component.fromDate()).toBe(initialFrom);
    expect(component.toDate()).toBe('2026-10-15');

    component.resetFilters();
    expect(component.fromDate()).toBe(defaultPeriodStartIsoDate(new Date(), 14));
    expect(component.toDate()).toBe(todayIsoDate());

    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 21, maxDays: 180 },
    });
    fixture.detectChanges();

    expect(component.fromDate()).toBe(defaultPeriodStartIsoDate(new Date(), 21));
  });

  it('allows resetting dates back to the configured default period', (): void => {
    component.setFromDate('2026-09-01');
    component.setToDate('2026-09-10');
    expect(component.hasCustomFilter()).toBe(true);

    component.resetDates();
    expect(component.fromDate()).toBe(defaultPeriodStartIsoDate());
    expect(component.toDate()).toBe(todayIsoDate());
    expect(component.hasCustomFilter()).toBe(false);
  });

  it('provides WCAG 2.2 AA accessible tabpanel containers matching GenericTabs aria-controls', (): void => {
    const host = fixture.nativeElement as HTMLElement;

    // Initial tab: courses
    const coursesPanel = host.querySelector<HTMLElement>('#admin-dashboards-panel-courses');
    expect(coursesPanel).not.toBeNull();
    expect(coursesPanel?.getAttribute('role')).toBe('tabpanel');
    expect(coursesPanel?.getAttribute('aria-labelledby')).toBe('admin-dashboards-tab-courses');
    expect(coursesPanel?.getAttribute('tabindex')).toBe('0');

    // Switch to users
    component.onTabSelected('users');
    fixture.detectChanges();

    const usersPanel = host.querySelector<HTMLElement>('#admin-dashboards-panel-users');
    expect(usersPanel).not.toBeNull();
    expect(usersPanel?.getAttribute('role')).toBe('tabpanel');
    expect(usersPanel?.getAttribute('aria-labelledby')).toBe('admin-dashboards-tab-users');
    expect(usersPanel?.getAttribute('tabindex')).toBe('0');

    // Switch to accounting
    component.onTabSelected('accounting');
    fixture.detectChanges();

    const accountingPanel = host.querySelector<HTMLElement>('#admin-dashboards-panel-accounting');
    expect(accountingPanel).not.toBeNull();
    expect(accountingPanel?.getAttribute('role')).toBe('tabpanel');
    expect(accountingPanel?.getAttribute('aria-labelledby')).toBe(
      'admin-dashboards-tab-accounting',
    );
    expect(accountingPanel?.getAttribute('tabindex')).toBe('0');

    // Switch to market
    component.onTabSelected('market');
    fixture.detectChanges();

    const marketPanel = host.querySelector<HTMLElement>('#admin-dashboards-panel-market');
    expect(marketPanel).not.toBeNull();
    expect(marketPanel?.getAttribute('role')).toBe('tabpanel');
    expect(marketPanel?.getAttribute('aria-labelledby')).toBe('admin-dashboards-tab-market');
    expect(marketPanel?.getAttribute('tabindex')).toBe('0');
  });

  it('renders loading skeleton when course catalog state is loading', (): void => {
    const host = fixture.nativeElement as HTMLElement;
    catalogStateSignal.set('loading');
    fixture.detectChanges();

    const loadingContainer = host.querySelector<HTMLElement>('[data-testid="courses-loading"]');
    expect(loadingContainer).not.toBeNull();
  });

  it('renders danger callout when course catalog state is error', (): void => {
    const host = fixture.nativeElement as HTMLElement;
    catalogStateSignal.set('error');
    fixture.detectChanges();

    const errorContainer = host.querySelector<HTMLElement>('[data-testid="courses-error"]');
    expect(errorContainer).not.toBeNull();
  });

  it('hides the accounting tab while there is no real accounting source', (): void => {
    fakeDashboardsService.hasAccountingSource = false;
    const withoutSource = TestBed.createComponent(AdminDashboardsPageComponent);
    withoutSource.detectChanges();

    expect(withoutSource.componentInstance.tabs().map(tab => tab.id)).toEqual([
      'courses',
      'users',
      'market',
    ]);
    withoutSource.componentInstance.onTabSelected('accounting');
    expect(withoutSource.componentInstance.selectedTab()).toBe('courses');
    withoutSource.detectChanges();
    expect(
      (withoutSource.nativeElement as HTMLElement).querySelector(
        '#admin-dashboards-panel-accounting',
      ),
    ).toBeNull();
  });

  it('explains a failed course read itself, with a retry, and keeps the toast out', (): void => {
    const host = fixture.nativeElement as HTMLElement;
    expect(fakeDashboardsService.explainCourseFailures).toHaveBeenCalled();
    catalogStateSignal.set('error');
    fixture.detectChanges();

    host
      .querySelector<HTMLButtonElement>('[data-testid="courses-error"] generic-button button')
      ?.click();

    expect(fakeDashboardsService.retryCourses).toHaveBeenCalledTimes(1);
  });

  it('renders danger callout when user metrics fail to load', (): void => {
    component.usersLoading.set(false);
    component.usersError.set('No se pudieron cargar las métricas de usuarios.');
    component.onTabSelected('users');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const errorContainer = host.querySelector<HTMLElement>('[data-testid="users-error"]');
    expect(errorContainer).not.toBeNull();
    expect(errorContainer?.textContent).toContain(
      'No se pudieron cargar las métricas de usuarios.',
    );
  });

  it('renders loading skeleton and danger callout on market tab when appropriate', (): void => {
    component.onTabSelected('market');
    component.marketLoading.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[data-testid="market-loading"]')).not.toBeNull();

    component.marketLoading.set(false);
    component.marketError.set('No se pudieron cargar las métricas de mercado.');
    fixture.detectChanges();

    const errorContainer = host.querySelector<HTMLElement>('[data-testid="market-error"]');
    expect(errorContainer).not.toBeNull();
    expect(errorContainer?.textContent).toContain('No se pudieron cargar las métricas de mercado.');
  });

  it('shows the coins spent and the average ticket per confirmed purchase on the market tab', (): void => {
    component.onTabSelected('market');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const kpis = host.querySelector<HTMLElement>('#admin-dashboards-panel-market .kpi-grid');
    expect(kpis?.textContent).toContain('Monedas gastadas');
    // The regional number format groups thousands (develop: system-settings-number-format).
    expect(kpis?.textContent).toContain('3.000');
    // Market reports neither total sales, gross revenue nor active offers.
    expect(kpis?.textContent).not.toContain('Ventas totales');
    expect(kpis?.textContent).not.toContain('Ingresos brutos');
    expect(kpis?.textContent).not.toContain('Ofertas activas');
    // 3000 coins over 9 confirmed purchases.
    expect(component.avgTicket()).toBe(333.3);
    expect(component.orderSuccessRate()).toBe(90);
  });

  it('shows an empty state instead of zero counters when no purchase closed in the period', (): void => {
    fakeDashboardsService.getMarketMetrics = (): Observable<MarketMetricsData> =>
      of<MarketMetricsData>({
        status: 'NO_DATA',
        coursesWithSales: 0,
        coinsSpent: 0,
        confirmedOrders: 0,
        failedOrders: 0,
        orderStatusDistribution: [],
      });
    component.onTabSelected('market');
    component.setFromDate('2026-10-01');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[data-testid="market-no-data"]')).not.toBeNull();
    expect(host.querySelector('#admin-dashboards-panel-market .kpi-grid')).toBeNull();
  });

  it('translates user status and role enums in the active language', async (): Promise<void> => {
    // Starts in Spanish
    expect(component.userStatusChartPoints()).toEqual([
      { label: 'Activo', value: 8 },
      { label: 'Pendiente de curso', value: 5 },
      { label: 'Pendiente de email', value: 4 },
    ]);
    expect(component.userRoleChartPoints()).toEqual([{ label: 'Estudiante', value: 7 }]);

    // Switch to English
    await i18n.setLang('en');
    fixture.detectChanges();

    expect(component.userStatusChartPoints()).toEqual([
      { label: 'Active', value: 8 },
      { label: 'Pending course', value: 5 },
      { label: 'Pending email', value: 4 },
    ]);
    expect(component.userRoleChartPoints()).toEqual([{ label: 'Student', value: 7 }]);
  });

  it('translates course status enums in the active language', async (): Promise<void> => {
    // Starts in Spanish
    expect(component.courseChartPoints()).toEqual([
      { label: 'Activo', value: 3 },
      { label: 'Planificado', value: 1 },
      { label: 'Finalizado', value: 1 },
    ]);

    // Switch to English
    await i18n.setLang('en');
    fixture.detectChanges();

    expect(component.courseChartPoints()).toEqual([
      { label: 'Active', value: 3 },
      { label: 'Planned', value: 1 },
      { label: 'Finished', value: 1 },
    ]);
  });

  it('translates market order statuses in the active language', async (): Promise<void> => {
    // Starts in Spanish
    expect(component.marketChartPoints()).toEqual([
      { label: 'Confirmada', value: 9 },
      { label: 'Fallida', value: 1 },
    ]);

    // Switch to English
    await i18n.setLang('en');
    fixture.detectChanges();

    expect(component.marketChartPoints()).toEqual([
      { label: 'Confirmed', value: 9 },
      { label: 'Failed', value: 1 },
    ]);
  });

  it('safely recovers when accounting metrics or course metrics fail, keeping reactive pipeline alive', (): void => {
    fakeDashboardsService.getAccountingMetrics = (): Observable<never> =>
      throwError(() => new Error('Accounting unavailable'));
    fakeDashboardsService.getCourseMetrics = (): Observable<never> =>
      throwError(() => new Error('Courses unavailable'));

    component.onTabSelected('accounting');
    component.setFromDate('2026-10-01');
    component.setToDate('2026-10-10');
    fixture.detectChanges();

    // The pipeline stays alive and the page reports the failure; no figure is invented.
    expect(component.accountingMetrics().totalCoins).toBeNull();
    expect(component.accountingError()).not.toBeNull();
    expect(component.courseMetrics().totalCourses).toBe(0);
  });

  describe('accounting tab', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    let httpMock: HttpTestingController;

    /** Wires the page to the real accounting source, so the HTTP answers reach the page. */
    function useRealAccountingSource(): void {
      const source = TestBed.inject(HttpAdminAccountingSource);
      fakeDashboardsService.getAccountingMetrics = (): Observable<AccountingMetricsData> =>
        source.getAccountingData();
      httpMock = TestBed.inject(HttpTestingController);
      component.onTabSelected('accounting');
      // A new range makes the page ask again, now through the real source.
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();
    }

    const summaryRequest = (): TestRequest =>
      httpMock.expectOne(req => req.url.startsWith(API.accountingEconomySummary));

    describe.each([403, 503])('when the economy summary answers %i', status => {
      it('showsTheErrorStateAndNoFigures', () => {
        useRealAccountingSource();

        summaryRequest().flush('nope', { status, statusText: 'error' });
        fixture.detectChanges();

        expect(host().querySelector('[data-testid="accounting-error"]')).not.toBeNull();
        expect(host().textContent).toContain(i18n.t('admin.dashboards.accounting.error'));
        expect(host().querySelectorAll('#admin-dashboards-panel-accounting .kpi-card').length).toBe(
          0,
        );
      });
    });

    it('aGenuineZeroFromTheBackend_isShownAsZero', () => {
      useRealAccountingSource();

      summaryRequest().flush({
        cohorts: { withAccounts: 0 },
        coins: { earned: 0, spent: 0, inCirculation: 0, reserved: 0, averagePerStudent: 0 },
        lives: { lostTotal: 0, studentsWithoutLives: 0, averagePerStudent: 0 },
      });
      fixture.detectChanges();

      const values = Array.from(host().querySelectorAll('.kpi-card .tpi-v')).map(el =>
        el.textContent?.trim(),
      );
      const unavailable = i18n.t('admin.dashboards.unavailable');
      expect(values).toEqual(['0', '0', '0', '0', '0', '0', '0', '0', '0%', unavailable, '0']);
      expect(host().querySelector('[data-testid="accounting-error"]')).toBeNull();
      // coinsVelocity is unavailable when earned is 0
      expect(host().querySelectorAll('.kpi-value-unavailable').length).toBe(1);
    });

    it('aFieldTheBackendOmits_isShownAsUnavailableNotZero', () => {
      useRealAccountingSource();

      summaryRequest().flush({ cohorts: { withAccounts: 2 }, coins: { earned: 40 } });
      fixture.detectChanges();

      const unavailable = i18n.t('admin.dashboards.unavailable');
      const values = Array.from(host().querySelectorAll('.kpi-card .tpi-v')).map(el =>
        el.textContent?.trim(),
      );
      // total coins, coins earned, coins spent, coins reserved, avg coins, total lives, lives lost, cohorts, students without lives
      expect(values).toEqual([
        unavailable,
        '40',
        unavailable,
        unavailable,
        unavailable,
        unavailable,
        unavailable,
        '2',
        unavailable,
        unavailable,
        unavailable,
      ]);
      expect(host().querySelectorAll('.kpi-value-unavailable').length).toBe(9);
    });
  });

  describe('users tab', () => {
    it('figuresTheFallbackCannotMeasure_areShownAsUnavailableNotZero', () => {
      fakeDashboardsService.getUserMetrics = (): Observable<UserMetricsData> =>
        of<UserMetricsData>({
          totalUsers: 17,
          activeUsers: 8,
          roleDistribution: [{ label: 'STUDENT', value: 7 }],
          statusDistribution: [{ label: 'ACTIVE', value: 8 }],
          activeLast24h: null,
          activeLast7d: null,
          activeLast30d: null,
          twoFactorEnabledPct: null,
          signups: [],
        });
      component.onTabSelected('users');
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();

      const unavailable = i18n.t('admin.dashboards.unavailable');
      const values = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('.kpi-card .tpi-v'),
      ).map(el => el.textContent?.trim());
      // total users, active users, active 30d, active 7d, active 24h, students, professors, gestors, admins, two-factor
      expect(values).toEqual([
        '17',
        '8',
        unavailable,
        unavailable,
        unavailable,
        '7',
        '0',
        '0',
        '0',
        unavailable,
        unavailable,
      ]);
    });

    it('aReportedTwoFactorPercentage_keepsItsUnit', () => {
      component.onTabSelected('users');
      fixture.detectChanges();

      const values = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('.kpi-card .tpi-v'),
      ).map(el => el.textContent?.trim());
      expect(values.at(-1)).toBe('60%');
    });

    it('stickinessRatio_whenLast30dZeroOrNull_returnsNull', () => {
      // GIVEN
      fakeDashboardsService.getUserMetrics = (): Observable<UserMetricsData> =>
        of<UserMetricsData>({
          totalUsers: 10,
          activeUsers: 5,
          roleDistribution: [
            { label: 'STUDENT', value: 3 },
            { label: 'PROFESSOR', value: 2 },
            { label: 'GESTOR', value: 1 },
            { label: 'ADMIN', value: 4 },
          ],
          statusDistribution: [{ label: 'UNKNOWN_STATUS', value: 5 }],
          activeLast24h: 0,
          activeLast7d: 0,
          activeLast30d: 0,
          twoFactorEnabledPct: null,
          signups: [{ period: '2026-11', count: 5 }],
        });

      // WHEN
      component.onTabSelected('users');
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();

      // THEN
      expect(component.stickinessRatio()).toBeNull();
      expect(component.studentsCount()).toBe(3);
      expect(component.professorsCount()).toBe(2);
      expect(component.gestorsCount()).toBe(1);
      expect(component.adminsCount()).toBe(4);
    });

    it('userSignupsChart_startsAsALineWithAValueAxisAndTheBarePeriodAsLabel', () => {
      // GIVEN the default metrics, with the signups of one period
      // WHEN the users tab is shown before the system settings are loaded: once they are, their
      // default chart type (SYS-09) replaces the view the chart starts with
      settingsLoaded.set(false);
      component.onTabSelected('users');
      fixture.detectChanges();

      // THEN the signups are the only chart that starts as a line, with the axis that shows the
      // count (the kit draws no value labels on a line) and the period alone as the label
      const line = fixture.debugElement
        .queryAll(By.directive(GenericChart))
        .map(chart => chart.componentInstance as GenericChart)
        .find(chart => chart.type() === 'line');
      expect(line?.valueAxis()).toBe(true);
      expect(line?.data()).toEqual([{ label: '2026-10', value: 17 }]);
      // Its accessible name describes the signups, not the roles chart that shares the tab
      expect(line?.caption()).toBe(i18n.t('admin.dashboards.users.signupsCaption'));
      expect(line?.caption()).not.toBe(i18n.t('admin.dashboards.users.caption'));
    });

    it('userActivityWindowChartPoints_populatesOnlyPositiveValues', () => {
      // GIVEN
      fakeDashboardsService.getUserMetrics = (): Observable<UserMetricsData> =>
        of<UserMetricsData>({
          totalUsers: 20,
          activeUsers: 10,
          roleDistribution: [],
          statusDistribution: [],
          activeLast24h: 5,
          activeLast7d: 0,
          activeLast30d: 15,
          twoFactorEnabledPct: null,
          signups: [{ period: '2026-11', count: 10 }],
        });

      // WHEN
      component.onTabSelected('users');
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();

      // THEN
      const points = component.userActivityWindowChartPoints();
      expect(points.length).toBe(2);
      expect(points[0].value).toBe(5);
      expect(points[1].value).toBe(15);
    });
  });

  describe('market and course status branches', () => {
    it('avgTicketAndOrderSuccessRate_calculatesExpectedRatios', () => {
      // GIVEN
      fakeDashboardsService.getMarketMetrics = (): Observable<MarketMetricsData> =>
        of<MarketMetricsData>({
          status: 'OK',
          coursesWithSales: 2,
          coinsSpent: 75,
          confirmedOrders: 3,
          failedOrders: 1,
          orderStatusDistribution: [
            { label: 'CONFIRMED', value: 3 },
            { label: 'UNKNOWN_ORDER_STATUS', value: 1 },
          ],
        });

      // WHEN
      component.onTabSelected('market');
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();

      // THEN
      expect(component.avgTicket()).toBe(25);
      expect(component.orderSuccessRate()).toBe(75);
      const points = component.marketChartPoints();
      expect(points.length).toBe(2);
      expect(points[1].label).toBe('UNKNOWN_ORDER_STATUS');
    });

    it('avgTicketAndOrderSuccessRate_whenZeroTotals_returnNull', () => {
      // GIVEN
      fakeDashboardsService.getMarketMetrics = (): Observable<MarketMetricsData> =>
        of<MarketMetricsData>({
          status: 'OK',
          coursesWithSales: 0,
          coinsSpent: 0,
          confirmedOrders: 0,
          failedOrders: 0,
          orderStatusDistribution: [],
        });

      // WHEN
      component.onTabSelected('market');
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();

      // THEN
      expect(component.avgTicket()).toBeNull();
      expect(component.orderSuccessRate()).toBeNull();
    });

    it('courseStatuses_normalizedTranslationsCoverSpanishAndFallback', () => {
      // GIVEN
      fakeDashboardsService.getCourseMetrics = (): Observable<CourseMetricsData> =>
        of<CourseMetricsData>({
          totalCourses: 10,
          activeCourses: 0,
          plannedCourses: 0,
          finishedCourses: 0,
          statusDistribution: [
            { label: 'ACTIVOS', value: 2 },
            { label: 'PLANIFICADOS', value: 3 },
            { label: 'FINALIZADOS', value: 4 },
            { label: 'CUSTOM_STATUS', value: 1 },
          ],
          totalEnrollments: 0,
          activeEnrollments: 0,
          totalProfessors: 0,
        });

      // WHEN
      component.onTabSelected('courses');
      component.setFromDate('2026-10-01');
      component.setToDate('2026-10-10');
      fixture.detectChanges();

      // THEN
      const points = component.courseChartPoints();
      expect(points.length).toBe(4);
      expect(points[3].label).toBe('CUSTOM_STATUS');
      expect(component.avgEnrollmentsPerCourse()).toBe(0);
      expect(component.studentsPerProfessor()).toBeNull();
    });

    it('resetDates_callsResetFiltersAndRestoresDefaults', () => {
      // GIVEN
      component.setFromDate('2026-01-01');
      component.setToDate('2026-01-05');
      component.setCourseId('c-test');

      // WHEN
      component.resetDates();

      // THEN
      expect(component.fromDate()).toBe(defaultPeriodStartIsoDate());
      expect(component.toDate()).toBe(todayIsoDate());
      expect(component.selectedCourseId()).toBe('');
    });

    it('onTabSelected_withInvalidTabId_doesNotChangeSelectedTab', () => {
      // GIVEN
      expect(component.selectedTab()).toBe('courses');

      // WHEN
      component.onTabSelected('invalid-tab-id');

      // THEN
      expect(component.selectedTab()).toBe('courses');
    });

    it('refreshToday_updatesTodaySignal', () => {
      // GIVEN & WHEN
      component.refreshToday();

      // THEN
      expect(component.today()).toBe(todayIsoDate());
    });

    it('accountingLazyLoading_doesNotFetchAccountingMetricsWhenOtherTabIsSelected', () => {
      // GIVEN
      const accountingSpy = vi.spyOn(fakeDashboardsService, 'getAccountingMetrics');
      expect(component.selectedTab()).toBe('courses');

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(accountingSpy).not.toHaveBeenCalled();
      expect(component.accountingLoading()).toBe(false);

      // WHEN switching to accounting tab
      component.onTabSelected('accounting');
      fixture.detectChanges();

      // THEN
      expect(accountingSpy).toHaveBeenCalled();
    });
  });
});
