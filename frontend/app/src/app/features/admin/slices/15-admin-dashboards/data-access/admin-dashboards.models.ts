import { InjectionToken, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpAdminAccountingSource } from './http-admin-accounting-source.service';

export interface DashboardMetricSummary {
  readonly label: string;
  readonly value: number | string;
  readonly unit?: string;
}

/** External contract DTO from tpi-course#199: GET /api/course/course-cohorts/summary */
export interface CourseCohortsSummaryDto {
  readonly cohorts: {
    readonly total: number;
    readonly byStatus: Record<string, number>;
  };
  readonly enrollments: {
    readonly total: number;
    readonly active: number;
  };
  readonly professors: {
    readonly total: number;
  };
}

/** External contract DTO from tpi-users#196: GET /api/users/admin/stats */
export interface UserAdminStatsDto {
  readonly users: {
    readonly total: number;
    readonly byRole: Record<string, number>;
    readonly byStatus: Record<string, number>;
  };
  readonly activeUsers: {
    readonly last24h: number;
    readonly last7d: number;
    readonly last30d: number;
  };
  readonly signups: readonly { readonly period: string; readonly count: number }[];
  readonly twoFactorEnabledPct: number;
}

/** External contract DTO from tpi-accounting#374: GET /api/accounting/economy/summary */
export interface EconomySummaryDto {
  readonly cohorts: {
    readonly withAccounts: number;
  };
  readonly coins: {
    readonly earned: number;
    readonly spent: number;
    readonly inCirculation: number;
    readonly reserved: number;
    readonly averagePerStudent: number;
  };
  readonly lives: {
    readonly lostTotal: number;
    readonly studentsWithoutLives: number;
    readonly averagePerStudent: number;
  };
}

/**
 * External contract DTO from tpi-accounting: GET /api/accounting/courses/{courseId}/economy/summary.
 * It has no `cohorts`, and an average is null when the cohort has no active account.
 */
export interface CourseEconomySummaryDto {
  readonly coins: {
    readonly earned: number;
    readonly spent: number;
    readonly inCirculation: number;
    readonly reserved: number;
    readonly averagePerStudent: number | null;
  };
  readonly lives: {
    readonly lostTotal: number;
    readonly studentsWithoutLives: number;
    readonly averagePerStudent: number | null;
  };
}

/**
 * Whether any purchase closed in the period. With `NO_DATA` every counter comes at zero, which is
 * not a measured zero.
 */
export type MarketSalesDataStatus = 'OK' | 'NO_DATA';

/**
 * External contract DTO from tpi-market#272: GET /api/market/sales/summary
 * (`PlatformSalesSummaryDto`). The wire is snake_case (`total_coins_spent`, ...); the case-converter
 * interceptor hands it over in camelCase. It also carries `topOffers` and `failures`, which this
 * dashboard does not show yet.
 */
export interface MarketSalesSummaryDto {
  readonly from: string | null;
  readonly to: string | null;
  readonly generatedAt: string;
  readonly status: MarketSalesDataStatus;
  readonly totalCoinsSpent: number;
  readonly confirmedOrders: number;
  readonly failedOrders: number;
  readonly coursesWithSales: number;
}

/**
 * External contract DTO from tpi-market: GET /api/market/courses/{courseId}/sales/summary
 * (`CourseSalesSummaryDto`). The same counters as the platform summary for one course, without
 * `status` or `coursesWithSales`. It also carries `offers` and `failures`, not shown yet.
 */
export interface MarketCourseSalesSummaryDto {
  readonly courseId: string;
  readonly from: string | null;
  readonly to: string | null;
  readonly totalCoinsSpent: number;
  readonly confirmedOrders: number;
  readonly failedOrders: number;
}

export interface CourseMetricsData {
  readonly totalCourses: number;
  readonly activeCourses: number;
  readonly plannedCourses: number;
  readonly finishedCourses: number;
  readonly statusDistribution: readonly { readonly label: string; readonly value: number }[];
  readonly totalEnrollments: number;
  readonly activeEnrollments: number;
  readonly totalProfessors: number;
}

/**
 * A `null` figure is "not available": the source did not report it. It is never shown as 0,
 * which would read as a measured zero (the fallbacks, for one, cannot measure the activity
 * windows or the two-factor adoption).
 */
export interface UserMetricsData {
  readonly totalUsers: number;
  readonly activeUsers: number;
  readonly roleDistribution: readonly { readonly label: string; readonly value: number }[];
  readonly statusDistribution: readonly { readonly label: string; readonly value: number }[];
  readonly activeLast24h: number | null;
  readonly activeLast7d: number | null;
  readonly activeLast30d: number | null;
  readonly twoFactorEnabledPct: number | null;
  readonly signups: readonly { readonly period: string; readonly count: number }[];
}

export interface CourseBalanceMetrics {
  readonly courseId: string;
  readonly courseName?: string;
  readonly coins: number;
  readonly lives: number;
}

/** A `null` figure is "not available": the backend omitted it, which is not the same as 0. */
export interface AccountingMetricsData {
  readonly totalCoins: number | null;
  readonly totalLives: number | null;
  readonly courseBalances: readonly CourseBalanceMetrics[];
  readonly coinsEarned: number | null;
  readonly coinsSpent: number | null;
  readonly coinsInCirculation: number | null;
  readonly coinsReserved: number | null;
  readonly avgCoinsPerStudent: number | null;
  readonly livesLost: number | null;
  readonly studentsWithoutLives: number | null;
  readonly cohortsWithAccounts: number | null;
}

/**
 * Market figures of the period. A `null` figure is "not available": the backend did not report it,
 * which is not the same as 0. With `status` `NO_DATA` no purchase closed in the period and the
 * page shows an empty state instead of the counters.
 */
export interface MarketMetricsData {
  readonly status: MarketSalesDataStatus;
  readonly coursesWithSales: number | null;
  /** Coins spent on the confirmed purchases of the period (`total_coins_spent`). */
  readonly coinsSpent: number | null;
  readonly confirmedOrders: number | null;
  readonly failedOrders: number | null;
  readonly orderStatusDistribution: readonly { readonly label: string; readonly value: number }[];
}

/** Port for administrative accounting/economy data. Decoupled from personal student wallet. */
export interface AdminAccountingSource {
  getAccountingData(
    from?: string,
    to?: string,
    courseId?: string,
  ): Observable<AccountingMetricsData>;
}

/**
 * The platform's accounting totals. By default they come from the backend; a provider that answers
 * null means there is no real source, and the dashboards then hide their accounting tab: showing
 * zeros would read as an economy where nothing moved.
 */
export const ADMIN_ACCOUNTING_SOURCE = new InjectionToken<AdminAccountingSource | null>(
  'ADMIN_ACCOUNTING_SOURCE',
  {
    providedIn: 'root',
    factory: (): AdminAccountingSource | null => inject(HttpAdminAccountingSource),
  },
);
