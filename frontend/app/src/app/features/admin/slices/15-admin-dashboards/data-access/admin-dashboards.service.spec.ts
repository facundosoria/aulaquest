// @vitest-environment jsdom
import '@angular/compiler';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { API } from '../../../../../core/config/api.config';
import { HttpGenericService } from '../../../../../core/http';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../data-access/admin-course-catalog.service';
import { AdminUsersService } from '../../../data-access/admin-users.service';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';
import {
  ADMIN_ACCOUNTING_SOURCE,
  AccountingMetricsData,
  AdminAccountingSource,
  CourseCohortsSummaryDto,
  MarketCourseSalesSummaryDto,
  MarketMetricsData,
  MarketSalesSummaryDto,
  UserAdminStatsDto,
  UserMetricsData,
} from './admin-dashboards.models';
import { AdminDashboardsService } from './admin-dashboards.service';
import { HttpAdminAccountingSource } from './http-admin-accounting-source.service';

describe('AdminDashboardsService', () => {
  let service: AdminDashboardsService;
  let mockCourseCatalog: Partial<AdminCourseCatalogService>;
  let mockUsersService: Partial<AdminUsersService>;
  let mockAccountingSource: AdminAccountingSource;
  let mockHttp: { get: ReturnType<typeof vi.fn> };
  let catalogEntriesSignal: ReturnType<typeof signal<CourseCatalogEntry[]>>;
  let currentScopeSignal: ReturnType<typeof signal<string>>;

  beforeEach(() => {
    TestBed.resetTestingModule();

    catalogEntriesSignal = signal<CourseCatalogEntry[]>([
      { id: 'c1', name: 'Angular 1', status: 'ACTIVE', startDate: '', endDate: '' },
      { id: 'c2', name: 'Angular 2', status: 'DRAFT', startDate: '', endDate: '' },
    ]);

    currentScopeSignal = signal<string>('org-test|account-1');

    mockCourseCatalog = {
      ensureLoaded: vi.fn(),
      entries: catalogEntriesSignal,
      state: signal('ready'),
    };

    mockUsersService = {
      listUsers: vi.fn().mockReturnValue(
        of([
          {
            id: 'u1',
            firstNames: 'Alice',
            lastNames: 'Doe',
            email: 'alice@test.com',
            role: 'STUDENT',
            accountStatus: 'ACTIVE',
          },
          {
            id: 'u2',
            firstNames: 'Bob',
            lastNames: 'Smith',
            email: 'bob@test.com',
            role: 'PROFESSOR',
            accountStatus: 'ACTIVE',
          },
        ]),
      ),
    };

    mockAccountingSource = {
      getAccountingData: vi.fn().mockReturnValue(
        of({
          totalCoins: 150,
          totalLives: 3,
          courseBalances: [{ courseId: 'c1', courseName: 'Angular 1', coins: 150, lives: 3 }],
          coinsEarned: 200,
          coinsSpent: 50,
          coinsInCirculation: 150,
          coinsReserved: 10,
          avgCoinsPerStudent: 15,
          livesLost: 2,
          studentsWithoutLives: 0,
          cohortsWithAccounts: 1,
        }),
      ),
    };

    mockHttp = {
      get: vi.fn().mockImplementation((url: string) => {
        if (url === API.courseCohortsSummary) {
          const entries = catalogEntriesSignal();
          const active = entries.filter(c => c.status === 'ACTIVE').length;
          const draft = entries.filter(c => c.status === 'DRAFT').length;
          const archived = entries.filter(c => c.status === 'ARCHIVED').length;
          return of<CourseCohortsSummaryDto>({
            cohorts: {
              total: entries.length,
              byStatus: { ACTIVE: active, DRAFT: draft, ARCHIVED: archived },
            },
            enrollments: { total: 42, active: 38 },
            professors: { total: 4 },
          });
        }
        if (url === API.adminUserStats) {
          return of<UserAdminStatsDto>({
            users: {
              total: 2,
              byRole: { STUDENT: 1, PROFESSOR: 1 },
              byStatus: { ACTIVE: 2 },
            },
            activeUsers: { last24h: 1, last7d: 2, last30d: 2 },
            signups: [{ period: '2026-10', count: 2 }],
            twoFactorEnabledPct: 50,
          });
        }
        // PlatformSalesSummaryDto of tpi-market, as the case-converter interceptor hands it over.
        if (url === API.marketSalesSummary) {
          return of<MarketSalesSummaryDto>({
            from: '2026-10-18',
            to: '2026-10-25',
            generatedAt: '2026-10-25T12:00:00Z',
            status: 'OK',
            totalCoinsSpent: 4500,
            confirmedOrders: 14,
            failedOrders: 1,
            coursesWithSales: 3,
          });
        }
        if (url === API.marketCourseSalesSummary('c1')) {
          return of<MarketCourseSalesSummaryDto>({
            courseId: 'c1',
            from: '2026-10-18',
            to: '2026-10-25',
            totalCoinsSpent: 1200,
            confirmedOrders: 6,
            failedOrders: 2,
          });
        }
        return of({});
      }),
    };

    TestBed.configureTestingModule({
      providers: [
        AdminDashboardsService,
        { provide: AdminCourseCatalogService, useValue: mockCourseCatalog },
        { provide: AdminUsersService, useValue: mockUsersService },
        { provide: ADMIN_ACCOUNTING_SOURCE, useValue: mockAccountingSource },
        { provide: HttpGenericService, useValue: mockHttp },
        {
          provide: OrganizationScopedStorageService,
          useValue: { scope: currentScopeSignal },
        },
      ],
    });

    service = TestBed.inject(AdminDashboardsService);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  it('should calculate course metrics correctly with C1 summary data', () => {
    service.getCourseMetrics().subscribe(metrics => {
      expect(metrics.totalCourses).toBe(2);
      expect(metrics.activeCourses).toBe(1);
      expect(metrics.plannedCourses).toBe(1);
      expect(metrics.totalEnrollments).toBe(42);
      expect(metrics.activeEnrollments).toBe(38);
      expect(metrics.totalProfessors).toBe(4);
    });
    TestBed.flushEffects();
  });

  it('should reactively update course metrics when catalog entries change (cold-start fix)', () => {
    const receivedTotals: number[] = [];
    service.getCourseMetrics().subscribe(metrics => {
      receivedTotals.push(metrics.totalCourses);
    });

    TestBed.flushEffects();
    expect(receivedTotals).toEqual([2]);

    // Update catalog entries asynchronously
    catalogEntriesSignal.set([
      { id: 'c1', name: 'Angular 1', status: 'ACTIVE', startDate: '', endDate: '' },
      { id: 'c2', name: 'Angular 2', status: 'DRAFT', startDate: '', endDate: '' },
      { id: 'c3', name: 'Angular 3', status: 'ARCHIVED', startDate: '', endDate: '' },
    ]);

    TestBed.flushEffects();
    expect(receivedTotals).toEqual([2, 3]);
  });

  it('should fallback to catalog metrics if C1 summary fails', () => {
    mockHttp.get.mockReturnValueOnce(throwError(() => new Error('C1 error')));

    service.getCourseMetrics().subscribe(metrics => {
      expect(metrics.totalCourses).toBe(2);
      expect(metrics.activeCourses).toBe(1);
      expect(metrics.plannedCourses).toBe(1);
      expect(metrics.totalEnrollments).toBe(0);
      expect(metrics.activeEnrollments).toBe(0);
      expect(metrics.totalProfessors).toBe(0);
    });
    TestBed.flushEffects();
  });

  it('should filter courses by date range correctly', () => {
    catalogEntriesSignal.set([
      {
        id: 'c1',
        name: 'In Range',
        status: 'ACTIVE',
        startDate: '2026-10-20',
        endDate: '2026-10-24',
      },
      {
        id: 'c2',
        name: 'Ended Past',
        status: 'ARCHIVED',
        startDate: '2026-10-01',
        endDate: '2026-10-10',
      },
      {
        id: 'c3',
        name: 'Future',
        status: 'DRAFT',
        startDate: '2026-11-01',
        endDate: '2026-11-30',
      },
      {
        id: 'c4',
        name: 'Ongoing In Range',
        status: 'ACTIVE',
        startDate: '2026-10-20',
        endDate: '',
      },
    ]);

    service.getCourseMetrics('2026-10-18', '2026-10-25').subscribe(metrics => {
      expect(metrics.totalCourses).toBe(2);
      expect(metrics.activeCourses).toBe(2);
      expect(metrics.plannedCourses).toBe(0);
      expect(metrics.finishedCourses).toBe(0);
    });
    TestBed.flushEffects();
  });

  it('should calculate user metrics correctly with U1 admin stats', () => {
    service.getUserMetrics().subscribe(metrics => {
      expect(metrics.totalUsers).toBe(2);
      expect(metrics.activeUsers).toBe(2);
      expect(metrics.activeLast24h).toBe(1);
      expect(metrics.activeLast7d).toBe(2);
      expect(metrics.twoFactorEnabledPct).toBe(50);
      expect(metrics.roleDistribution.length).toBe(2);
    });
  });

  it('should fallback to directory listing when U1 admin stats fails', () => {
    mockHttp.get.mockReturnValueOnce(throwError(() => new Error('U1 error')));

    service.getUserMetrics().subscribe(metrics => {
      expect(metrics.totalUsers).toBe(2);
      expect(metrics.activeUsers).toBe(2);
      expect(metrics.roleDistribution.length).toBe(2);
    });
  });

  it('should mark the dimensions the directory listing cannot measure as unavailable (null), not 0', () => {
    mockHttp.get.mockReturnValueOnce(throwError(() => new Error('U1 error')));
    let received: UserMetricsData | undefined;

    service.getUserMetrics().subscribe(metrics => {
      received = metrics;
    });

    expect(received?.activeLast24h).toBeNull();
    expect(received?.activeLast7d).toBeNull();
    expect(received?.activeLast30d).toBeNull();
    expect(received?.twoFactorEnabledPct).toBeNull();
  });

  it('should filter user metrics by createdAt date range when falling back to listUsers', () => {
    mockHttp.get.mockReturnValueOnce(throwError(() => new Error('U1 error')));
    mockUsersService.listUsers = vi.fn().mockReturnValue(
      of([
        {
          id: 'u1',
          firstNames: 'Alice',
          lastNames: 'Doe',
          email: 'alice@test.com',
          role: 'STUDENT',
          accountStatus: 'ACTIVE',
          createdAt: '2026-10-20T10:00:00Z',
        },
        {
          id: 'u2',
          firstNames: 'Bob',
          lastNames: 'Smith',
          email: 'bob@test.com',
          role: 'PROFESSOR',
          accountStatus: 'ACTIVE',
          createdAt: '2026-10-05T10:00:00Z',
        },
        {
          id: 'u3',
          firstNames: 'Charlie',
          lastNames: 'Brown',
          email: 'charlie@test.com',
          role: 'ADMIN',
          accountStatus: 'ACTIVE',
          createdAt: '2026-11-05T10:00:00Z',
        },
      ]),
    );

    service.getUserMetrics('2026-10-18', '2026-10-25').subscribe(metrics => {
      expect(metrics.totalUsers).toBe(1);
      expect(metrics.activeUsers).toBe(1);
      expect(metrics.roleDistribution).toEqual([{ label: 'STUDENT', value: 1 }]);
    });
  });

  it('should propagate errors from listUsers when falling back', () => {
    mockHttp.get.mockReturnValueOnce(throwError(() => new Error('U1 error')));
    mockUsersService.listUsers = vi
      .fn()
      .mockReturnValue(throwError(() => new Error('Server error')));
    let errorCaught = false;

    service.getUserMetrics().subscribe({
      next: () => {
        throw new Error('Should not succeed');
      },
      error: (err: unknown) => {
        errorCaught = true;
        expect((err as Error).message).toBe('Server error');
      },
    });

    expect(errorCaught).toBe(true);
  });

  it('should calculate accounting metrics from decoupled admin accounting source and pass date range', () => {
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe(metrics => {
      expect(metrics.totalCoins).toBe(150);
      expect(metrics.totalLives).toBe(3);
      expect(metrics.courseBalances.length).toBe(1);
    });
    expect(mockAccountingSource.getAccountingData).toHaveBeenCalledWith('2026-10-18', '2026-10-25');
    expect(service.hasAccountingSource).toBe(true);
  });

  it('has no accounting source when the provider answers null, so it offers no made-up zeros', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        AdminDashboardsService,
        { provide: AdminCourseCatalogService, useValue: mockCourseCatalog },
        { provide: AdminUsersService, useValue: mockUsersService },
        { provide: ADMIN_ACCOUNTING_SOURCE, useValue: null },
      ],
    });
    const withoutSource = TestBed.inject(AdminDashboardsService);
    const emitted: unknown[] = [];

    withoutSource.getAccountingMetrics().subscribe(metrics => emitted.push(metrics));

    expect(withoutSource.hasAccountingSource).toBe(false);
    expect(emitted).toEqual([]);
  });

  it('maps the platform sales summary of Market, its coins spent included', () => {
    const emitted: MarketMetricsData[] = [];
    service.getMarketMetrics('2026-10-18', '2026-10-25').subscribe(m => emitted.push(m));

    expect(emitted).toEqual([
      {
        status: 'OK',
        coursesWithSales: 3,
        coinsSpent: 4500,
        confirmedOrders: 14,
        failedOrders: 1,
        orderStatusDistribution: [
          { label: 'CONFIRMED', value: 14 },
          { label: 'FAILED', value: 1 },
        ],
      },
    ]);
  });

  it('keeps the NO_DATA status of a period without closed purchases', () => {
    mockHttp.get.mockReturnValueOnce(
      of<MarketSalesSummaryDto>({
        from: '2026-10-18',
        to: '2026-10-25',
        generatedAt: '2026-10-25T12:00:00Z',
        status: 'NO_DATA',
        totalCoinsSpent: 0,
        confirmedOrders: 0,
        failedOrders: 0,
        coursesWithSales: 0,
      }),
    );
    const emitted: MarketMetricsData[] = [];
    service.getMarketMetrics('2026-10-18', '2026-10-25').subscribe(m => emitted.push(m));

    expect(emitted[0]?.status).toBe('NO_DATA');
  });

  it('reports a figure Market did not send as not available, never as 0', () => {
    // A body without the counters: they must not turn into measured zeros.
    mockHttp.get.mockReturnValueOnce(of({ status: 'OK', confirmedOrders: 4 }));
    const emitted: MarketMetricsData[] = [];
    service.getMarketMetrics('2026-10-18', '2026-10-25').subscribe(m => emitted.push(m));

    expect(emitted[0]).toMatchObject({
      coinsSpent: null,
      coursesWithSales: null,
      confirmedOrders: 4,
      failedOrders: null,
      orderStatusDistribution: [{ label: 'CONFIRMED', value: 4 }],
    });
  });

  it('HttpAdminAccountingSource should call API.accountingEconomySummary and map metrics', () => {
    const source = TestBed.inject(HttpAdminAccountingSource);
    mockHttp.get.mockReturnValueOnce(
      of({
        cohorts: { withAccounts: 5 },
        coins: {
          earned: 500,
          spent: 200,
          inCirculation: 300,
          reserved: 50,
          averagePerStudent: 30,
        },
        lives: { lostTotal: 8, studentsWithoutLives: 2, averagePerStudent: 3 },
      }),
    );

    source.getAccountingData('2026-10-18', '2026-10-25').subscribe(data => {
      expect(data.totalCoins).toBe(300);
      expect(data.coinsInCirculation).toBe(300);
      expect(data.coinsEarned).toBe(500);
      expect(data.coinsSpent).toBe(200);
      expect(data.cohortsWithAccounts).toBe(5);
      expect(data.totalLives).toBe(8);
      expect(data.studentsWithoutLives).toBe(2);
    });
  });
  it('should pass courseId parameter to course cohorts summary and filter catalog entries when courseId is provided', () => {
    service.getCourseMetrics('2026-10-18', '2026-10-25', 'c1').subscribe(metrics => {
      expect(metrics.totalCourses).toBe(1);
      expect(metrics.activeCourses).toBe(1);
      expect(metrics.statusDistribution).toEqual([{ label: 'ACTIVE', value: 1 }]);
    });
    TestBed.flushEffects();

    expect(mockHttp.get).toHaveBeenCalledWith(API.courseCohortsSummary, expect.anything());
    const lastCall = mockHttp.get.mock.calls.at(-1);
    const options = lastCall?.[1] as { params?: { get(key: string): string | null } } | undefined;
    expect(options?.params?.get('courseId')).toBe('c1');
  });

  it('should pass courseId parameter to user admin stats when courseId is provided', () => {
    service.getUserMetrics('2026-10-18', '2026-10-25', 'c1').subscribe(metrics => {
      expect(metrics.totalUsers).toBe(2);
    });

    expect(mockHttp.get).toHaveBeenCalledWith(API.adminUserStats, expect.anything());
    const lastCall = mockHttp.get.mock.calls.at(-1);
    const options = lastCall?.[1] as { params?: { get(key: string): string | null } } | undefined;
    expect(options?.params?.get('courseId')).toBe('c1');
  });

  describe('participants fallback when user admin stats fails with courseId', () => {
    interface Participant {
      id: string;
      role: string;
      status: string;
    }

    function failStatsAndServeParticipants(
      participants: Participant[],
      totalElements: number,
      pageSize: number,
    ): void {
      mockHttp.get.mockImplementation(
        (url: string, options?: { params?: Record<string, number> }) => {
          if (url === API.adminUserStats) {
            return throwError(() => new Error('U1 error'));
          }
          if (url.includes('/participants')) {
            const page = Number(options?.params?.['page'] ?? 0);
            return of({
              totalElements,
              content: participants.slice(page * pageSize, (page + 1) * pageSize),
            });
          }
          return of({});
        },
      );
    }

    it('should fallback to participants endpoint when user admin stats fails with courseId', () => {
      failStatsAndServeParticipants(
        [
          { id: 'p1', role: 'STUDENT', status: 'ACTIVE' },
          { id: 'p2', role: 'STUDENT', status: 'ACTIVE' },
          { id: 'p3', role: 'PROFESSOR', status: 'INACTIVE' },
        ],
        3,
        100,
      );
      let received: UserMetricsData | undefined;

      service.getUserMetrics('2026-10-18', '2026-10-25', 'c1').subscribe(metrics => {
        received = metrics;
      });

      expect(received?.totalUsers).toBe(3);
      expect(received?.activeUsers).toBe(2);
      expect(received?.roleDistribution).toEqual([
        { label: 'STUDENT', value: 2 },
        { label: 'PROFESSOR', value: 1 },
      ]);
      expect(received?.statusDistribution).toEqual([
        { label: 'ACTIVE', value: 2 },
        { label: 'INACTIVE', value: 1 },
      ]);
      expect(received?.activeLast24h).toBeNull();
      expect(received?.activeLast7d).toBeNull();
      expect(received?.activeLast30d).toBeNull();
      expect(received?.twoFactorEnabledPct).toBeNull();
    });

    it('should read every page so counts never mix a partial page with the total elements', () => {
      // GIVEN 5 participants served 2 per page
      failStatsAndServeParticipants(
        [
          { id: 'p1', role: 'STUDENT', status: 'ACTIVE' },
          { id: 'p2', role: 'STUDENT', status: 'ACTIVE' },
          { id: 'p3', role: 'STUDENT', status: 'INACTIVE' },
          { id: 'p4', role: 'PROFESSOR', status: 'ACTIVE' },
          { id: 'p5', role: 'STUDENT', status: 'ACTIVE' },
        ],
        5,
        2,
      );
      let received: UserMetricsData | undefined;

      // WHEN
      service.getUserMetrics(undefined, undefined, 'c1').subscribe(metrics => {
        received = metrics;
      });

      // THEN all the pages feed the active count and the distributions
      expect(received?.totalUsers).toBe(5);
      expect(received?.activeUsers).toBe(4);
      expect(received?.roleDistribution).toEqual([
        { label: 'STUDENT', value: 4 },
        { label: 'PROFESSOR', value: 1 },
      ]);
      const pagesAsked = mockHttp.get.mock.calls
        .filter(call => String(call[0]).includes('/participants'))
        .map(call => (call[1] as { params: Record<string, number> }).params['page']);
      expect(pagesAsked).toEqual([0, 1, 2]);
    });

    it('should propagate the error when the participants endpoint fails instead of returning zeros', () => {
      mockHttp.get.mockImplementation((url: string) =>
        url === API.adminUserStats
          ? throwError(() => new Error('U1 error'))
          : throwError(() => new Error('Participants down')),
      );
      const values: UserMetricsData[] = [];
      let failure: Error | undefined;

      service.getUserMetrics(undefined, undefined, 'c1').subscribe({
        next: metrics => values.push(metrics),
        error: (error: Error) => {
          failure = error;
        },
      });

      expect(values.length).toBe(0);
      expect(failure?.message).toBe('Participants down');
    });
  });

  it.each([
    ['platform', undefined],
    ['course', 'c1'],
  ])(
    'getAccountingMetrics_%sSourceAnswersOk_doesNotCallTheFallback',
    (_scope: string, courseId: string | undefined) => {
      // GIVEN the accounting source answers on its first call (default mock)
      let received: AccountingMetricsData | undefined;

      // WHEN
      service.getAccountingMetrics('2026-10-18', '2026-10-25', courseId).subscribe(metrics => {
        received = metrics;
      });

      // THEN its figures are used and no course economy summary is requested
      expect(received?.totalCoins).toBe(150);
      const economyCalls = mockHttp.get.mock.calls.filter(call =>
        String(call[0]).includes('/economy/summary'),
      );
      expect(economyCalls).toEqual([]);
    },
  );

  it('should pass courseId parameter to accounting source when courseId is provided', () => {
    service.getAccountingMetrics('2026-10-18', '2026-10-25', 'c1').subscribe();
    expect(mockAccountingSource.getAccountingData).toHaveBeenCalledWith(
      '2026-10-18',
      '2026-10-25',
      'c1',
    );
  });

  it('getAccountingMetrics_whenGlobalEndpointReturns404_fallsBackToCourseEconomySummariesWithOffsetDateTime', () => {
    // GIVEN global endpoint fails with 404 and catalog has 2 courses
    mockAccountingSource.getAccountingData = vi
      .fn()
      .mockReturnValue(throwError(() => ({ status: 404 })));
    mockHttp.get.mockImplementation((url: string) => {
      if (url === '/api/accounting/courses/c1/economy/summary') {
        return of({
          coins: {
            inCirculation: 200,
            earned: 250,
            spent: 50,
            reserved: 10,
            averagePerStudent: 20,
          },
          lives: { lostTotal: 4, studentsWithoutLives: 1, averagePerStudent: 2 },
        });
      }
      if (url === '/api/accounting/courses/c2/economy/summary') {
        return of({
          coins: {
            inCirculation: 100,
            earned: 150,
            spent: 50,
            reserved: 5,
            averagePerStudent: 10,
          },
          lives: { lostTotal: 2, studentsWithoutLives: 0, averagePerStudent: 3 },
        });
      }
      return of({});
    });

    let received: unknown;

    // WHEN
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe(metrics => {
      received = metrics;
    });

    // THEN
    expect(received).toEqual({
      totalCoins: 300,
      totalLives: 6,
      courseBalances: [
        { courseId: 'c1', courseName: 'Angular 1', coins: 200, lives: 4 },
        { courseId: 'c2', courseName: 'Angular 2', coins: 100, lives: 2 },
      ],
      coinsEarned: 400,
      coinsSpent: 100,
      coinsInCirculation: 300,
      coinsReserved: 15,
      avgCoinsPerStudent: 15,
      livesLost: 6,
      studentsWithoutLives: 1,
      cohortsWithAccounts: 2,
    });

    const firstCourseCall = mockHttp.get.mock.calls.find(
      call => call[0] === '/api/accounting/courses/c1/economy/summary',
    );
    const options = firstCourseCall?.[1] as { params?: { get(key: string): string | null } };
    expect(options?.params?.get('from')).toBe('2026-10-18T00:00:00-03:00');
    expect(options?.params?.get('to')).toBe('2026-10-26T00:00:00-03:00');
  });

  it('getAccountingMetrics_whenGlobalEndpointReturns400WithCourseId_fallsBackToSelectedCourseSummary', () => {
    // GIVEN global endpoint fails with 400 (type mismatch on LocalDate vs OffsetDateTime)
    mockAccountingSource.getAccountingData = vi
      .fn()
      .mockReturnValue(throwError(() => ({ status: 400 })));
    mockHttp.get.mockImplementation((url: string) => {
      if (url === '/api/accounting/courses/c1/economy/summary') {
        return of({
          coins: {
            inCirculation: 120,
            earned: 150,
            spent: 30,
            reserved: 0,
            averagePerStudent: 12,
          },
          lives: { lostTotal: 3, studentsWithoutLives: 1, averagePerStudent: 2 },
        });
      }
      return throwError(() => ({ status: 404 }));
    });

    let received: unknown;

    // WHEN
    service.getAccountingMetrics('2026-10-18', '2026-10-25', 'c1').subscribe(metrics => {
      received = metrics;
    });

    // THEN
    expect(received).toMatchObject({
      totalCoins: 120,
      coinsEarned: 150,
      coinsSpent: 30,
      cohortsWithAccounts: 1,
      courseBalances: [{ courseId: 'c1', courseName: 'Angular 1', coins: 120, lives: 3 }],
    });
  });

  it('getAccountingMetrics_whenCalledMultipleTimesWithinFreshness_reusesCachedObservable', () => {
    // GIVEN
    let callsCount = 0;
    mockAccountingSource.getAccountingData = vi.fn().mockImplementation(() => {
      callsCount++;
      return of({
        totalCoins: 100,
        totalLives: 5,
        courseBalances: [],
        coinsEarned: 100,
        coinsSpent: 0,
        coinsInCirculation: 100,
        coinsReserved: 0,
        avgCoinsPerStudent: 10,
        livesLost: 0,
        studentsWithoutLives: 0,
        cohortsWithAccounts: 1,
      });
    });

    // WHEN
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe();
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe();

    // THEN
    expect(callsCount).toBe(1);
  });

  it('getAccountingMetrics_whenScopeChanges_fetchesFreshDataUnderDifferentKey', () => {
    // GIVEN
    let callsCount = 0;
    mockAccountingSource.getAccountingData = vi.fn().mockImplementation(() => {
      callsCount++;
      return of({
        totalCoins: 100,
        totalLives: 5,
        courseBalances: [],
        coinsEarned: 100,
        coinsSpent: 0,
        coinsInCirculation: 100,
        coinsReserved: 0,
        avgCoinsPerStudent: 10,
        livesLost: 0,
        studentsWithoutLives: 0,
        cohortsWithAccounts: 1,
      });
    });

    // WHEN first scope
    currentScopeSignal.set('org-a|account-1');
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe();

    // THEN second scope triggers a new request
    currentScopeSignal.set('org-b|account-2');
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe();

    expect(callsCount).toBe(2);
  });

  it('getAccountingMetrics_whenFallbackSucceeds_cachesFallbackResultForFreshnessWindow', () => {
    // GIVEN accounting source fails with 404
    let sourceCallsCount = 0;
    mockAccountingSource.getAccountingData = vi.fn().mockImplementation(() => {
      sourceCallsCount++;
      return throwError(() => ({ status: 404 }));
    });
    mockHttp.get.mockImplementation((url: string) => {
      if (url.includes('/economy/summary')) {
        return of({
          coins: { inCirculation: 50, earned: 60, spent: 10, reserved: 0, averagePerStudent: 5 },
          lives: { lostTotal: 1, studentsWithoutLives: 0, averagePerStudent: 3 },
        });
      }
      return of({});
    });

    // WHEN
    service.getAccountingMetrics('2026-10-18', '2026-10-25', 'c1').subscribe();
    service.getAccountingMetrics('2026-10-18', '2026-10-25', 'c1').subscribe();

    // THEN source was only invoked once because the fallback was successfully cached
    expect(sourceCallsCount).toBe(1);
  });

  it('getAccountingMetrics_whenInvalidateCalled_clearsCacheAndRefetches', () => {
    // GIVEN
    let callsCount = 0;
    mockAccountingSource.getAccountingData = vi.fn().mockImplementation(() => {
      callsCount++;
      return of({
        totalCoins: 100,
        totalLives: 5,
        courseBalances: [],
        coinsEarned: 100,
        coinsSpent: 0,
        coinsInCirculation: 100,
        coinsReserved: 0,
        avgCoinsPerStudent: 10,
        livesLost: 0,
        studentsWithoutLives: 0,
        cohortsWithAccounts: 1,
      });
    });

    // WHEN
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe();
    service.invalidateAccountingMetrics();
    service.getAccountingMetrics('2026-10-18', '2026-10-25').subscribe();

    // THEN
    expect(callsCount).toBe(2);
  });

  it('reads a selected course from its own sales summary, since the platform one ignores it', () => {
    const emitted: MarketMetricsData[] = [];
    service.getMarketMetrics('2026-10-18', '2026-10-25', 'c1').subscribe(m => emitted.push(m));

    expect(mockHttp.get).not.toHaveBeenCalledWith(API.marketSalesSummary, expect.anything());
    const lastCall = mockHttp.get.mock.calls.at(-1);
    expect(lastCall?.[0]).toBe(API.marketCourseSalesSummary('c1'));
    const options = lastCall?.[1] as { params?: { get(key: string): string | null } } | undefined;
    expect(options?.params?.get('from')).toBe('2026-10-18');
    expect(options?.params?.get('to')).toBe('2026-10-25');
    expect(options?.params?.get('courseId')).toBeNull();

    expect(emitted).toEqual([
      {
        status: 'OK',
        coursesWithSales: 1,
        coinsSpent: 1200,
        confirmedOrders: 6,
        failedOrders: 2,
        orderStatusDistribution: [
          { label: 'CONFIRMED', value: 6 },
          { label: 'FAILED', value: 2 },
        ],
      },
    ]);
  });

  it('derives NO_DATA for a course without closed purchases, whose summary has no status', () => {
    mockHttp.get.mockReturnValueOnce(
      of<MarketCourseSalesSummaryDto>({
        courseId: 'c2',
        from: '2026-10-18',
        to: '2026-10-25',
        totalCoinsSpent: 0,
        confirmedOrders: 0,
        failedOrders: 0,
      }),
    );
    const emitted: MarketMetricsData[] = [];
    service.getMarketMetrics('2026-10-18', '2026-10-25', 'c2').subscribe(m => emitted.push(m));

    expect(emitted[0]).toMatchObject({ status: 'NO_DATA', coursesWithSales: 0 });
  });
});
