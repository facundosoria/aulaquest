import { DestroyRef, Injectable, Injector, computed, inject } from '@angular/core';
import { HttpContext, HttpParams } from '@angular/common/http';
import { toObservable } from '@angular/core/rxjs-interop';
import {
  EMPTY,
  Observable,
  catchError,
  forkJoin,
  map,
  of,
  shareReplay,
  switchMap,
  throwError,
} from 'rxjs';

import { API } from '../../../../../core/config/api.config';
import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../data-access/admin-course-catalog.service';
import { AdminUsersService } from '../../../data-access/admin-users.service';
import { AdminUser } from '../../../data-access/admin-users.model';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';
import { economyWindowBounds } from '../../../utils/date-range.util';
import {
  ADMIN_ACCOUNTING_SOURCE,
  AccountingMetricsData,
  CourseBalanceMetrics,
  CourseCohortsSummaryDto,
  CourseMetricsData,
  EconomySummaryDto,
  MarketCourseSalesSummaryDto,
  MarketMetricsData,
  MarketSalesDataStatus,
  MarketSalesSummaryDto,
  UserAdminStatsDto,
  UserMetricsData,
} from './admin-dashboards.models';

const PARTICIPANTS_PAGE_SIZE = 100;

interface CourseParticipantRow {
  readonly role?: string;
  readonly status?: string;
}

interface CourseParticipantsPageDto {
  readonly content?: readonly CourseParticipantRow[];
  readonly totalElements?: number;
}

/**
 * What the fallbacks cannot measure: the activity windows and the two-factor adoption only come
 * from the admin stats endpoint. They are "not available" (null), not 0 and not the count of
 * accounts whose status is ACTIVE, which is a different figure.
 */
const UNMEASURED_USER_FIGURES = {
  activeLast24h: null,
  activeLast7d: null,
  activeLast30d: null,
  twoFactorEnabledPct: null,
} as const;

/** A figure the backend reported, or null when it did not: a missing figure is never a 0. */
function reportedFigure(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

/** Confirmed and failed orders of the chart; a figure that was not reported is left out. */
function orderStatusDistribution(
  confirmed: number | null,
  failed: number | null,
): MarketMetricsData['orderStatusDistribution'] {
  return [
    ...(confirmed === null ? [] : [{ label: 'CONFIRMED', value: confirmed }]),
    ...(failed === null ? [] : [{ label: 'FAILED', value: failed }]),
  ];
}

/** `NO_DATA` when no purchase closed in the period, the same rule Market applies to its status. */
function statusFromOrders(confirmed: number | null, failed: number | null): MarketSalesDataStatus {
  return (confirmed ?? 0) + (failed ?? 0) === 0 ? 'NO_DATA' : 'OK';
}

function toPlatformMarketMetrics(dto: MarketSalesSummaryDto): MarketMetricsData {
  const confirmed = reportedFigure(dto.confirmedOrders);
  const failed = reportedFigure(dto.failedOrders);
  const status: unknown = dto.status;
  return {
    status: status === 'OK' || status === 'NO_DATA' ? status : statusFromOrders(confirmed, failed),
    coursesWithSales: reportedFigure(dto.coursesWithSales),
    coinsSpent: reportedFigure(dto.totalCoinsSpent),
    confirmedOrders: confirmed,
    failedOrders: failed,
    orderStatusDistribution: orderStatusDistribution(confirmed, failed),
  };
}

/**
 * The course summary has no `status` nor `coursesWithSales`: both follow from its orders (the one
 * course has sales when it has a confirmed purchase).
 */
function toCourseMarketMetrics(dto: MarketCourseSalesSummaryDto): MarketMetricsData {
  const confirmed = reportedFigure(dto.confirmedOrders);
  const failed = reportedFigure(dto.failedOrders);
  return {
    status: statusFromOrders(confirmed, failed),
    coursesWithSales: confirmed === null ? null : confirmed > 0 ? 1 : 0,
    coinsSpent: reportedFigure(dto.totalCoinsSpent),
    confirmedOrders: confirmed,
    failedOrders: failed,
    orderStatusDistribution: orderStatusDistribution(confirmed, failed),
  };
}

function extractIsoDate(dateStr?: string | null): string {
  if (!dateStr) return '';
  const trimmed = dateStr.trim();
  return /^\d{4}-\d{2}-\d{2}/.test(trimmed) ? trimmed.slice(0, 10) : '';
}

/** Freshness window (5 minutes) for accounting metrics to prevent excessive requests. */
export const ACCOUNTING_METRICS_FRESHNESS_MS = 5 * 60 * 1000;

interface CachedAccountingEntry {
  readonly timestamp: number;
  readonly observable: Observable<AccountingMetricsData>;
}

@Injectable({ providedIn: 'root' })
export class AdminDashboardsService {
  private readonly courseCatalog = inject(AdminCourseCatalogService);
  private readonly usersService = inject(AdminUsersService);
  private readonly accountingSource = inject(ADMIN_ACCOUNTING_SOURCE);
  private readonly injector = inject(Injector);
  private readonly http = inject(HttpGenericService);
  private readonly scope = inject(OrganizationScopedStorageService).scope;

  readonly courseCatalogState = computed(() => this.courseCatalog.state());

  /** Whether a real accounting source exists; without one the accounting tab is not offered. */
  readonly hasAccountingSource = this.accountingSource !== null;

  /** Cache for accounting metrics with 5-minute freshness window. */
  private readonly accountingCache = new Map<string, CachedAccountingEntry>();

  /**
   * Invalidates the accounting metrics cache, forcing subsequent queries to re-fetch fresh data.
   */
  invalidateAccountingMetrics(): void {
    this.accountingCache.clear();
  }

  /**
   * The courses tab shows a failed course read itself, with a retry: while the screen is on
   * display the catalog raises no toast on top of it.
   *
   * @param destroyRef the screen's
   */
  explainCourseFailures(destroyRef: DestroyRef): void {
    this.courseCatalog.explainFailuresWhileOnDisplay(destroyRef);
  }

  /** Reads the courses again after a failure. */
  retryCourses(): void {
    this.courseCatalog.reload();
  }

  getCourseMetrics(from?: string, to?: string, courseId?: string): Observable<CourseMetricsData> {
    this.courseCatalog.ensureLoaded();
    return toObservable(this.courseCatalog.entries, { injector: this.injector }).pipe(
      switchMap(courses => {
        const isFiltered = Boolean(from ?? to ?? courseId);
        let filtered = courses;
        if (from || to) {
          filtered = filtered.filter(c => this.isCourseInRange(c, from, to));
        }
        if (courseId) {
          filtered = filtered.filter(c => c.id === courseId);
        }

        const total = filtered.length;
        const active = filtered.filter(c => c.status === 'ACTIVE').length;
        const planned = filtered.filter(c => c.status === 'DRAFT').length;
        const finished = filtered.filter(c => c.status === 'ARCHIVED').length;

        const fallbackDistribution: { label: string; value: number }[] = [];
        if (active > 0) fallbackDistribution.push({ label: 'ACTIVE', value: active });
        if (planned > 0) fallbackDistribution.push({ label: 'DRAFT', value: planned });
        if (finished > 0) fallbackDistribution.push({ label: 'ARCHIVED', value: finished });

        const fallbackMetrics: CourseMetricsData = {
          totalCourses: total,
          activeCourses: active,
          plannedCourses: planned,
          finishedCourses: finished,
          statusDistribution: fallbackDistribution,
          totalEnrollments: 0,
          activeEnrollments: 0,
          totalProfessors: 0,
        };

        let params = new HttpParams();
        if (from) {
          params = params.set('from', from);
        }
        if (to) {
          params = params.set('to', to);
        }
        if (courseId) {
          params = params.set('courseId', courseId);
        }

        return this.http
          .get<CourseCohortsSummaryDto>(API.courseCohortsSummary, {
            params,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          })
          .pipe(
            map(summary => {
              const byStatus = summary.cohorts?.byStatus ?? {};
              const summaryActive = byStatus['ACTIVE'] ?? byStatus['ACTIVO'] ?? active;
              const summaryDraft =
                byStatus['DRAFT'] ?? byStatus['BORRADOR'] ?? byStatus['PLANIFICADO'] ?? planned;
              const summaryArchived =
                byStatus['ARCHIVED'] ?? byStatus['ARCHIVADO'] ?? byStatus['FINALIZADO'] ?? finished;
              const distribution = Object.entries(byStatus).map(([label, value]) => ({
                label,
                value,
              }));

              return {
                totalCourses: isFiltered ? total : (summary.cohorts?.total ?? total),
                activeCourses: isFiltered ? active : summaryActive,
                plannedCourses: isFiltered ? planned : summaryDraft,
                finishedCourses: isFiltered ? finished : summaryArchived,
                statusDistribution:
                  isFiltered || distribution.length === 0
                    ? fallbackMetrics.statusDistribution
                    : distribution,
                totalEnrollments: summary.enrollments?.total ?? 0,
                activeEnrollments: summary.enrollments?.active ?? 0,
                totalProfessors: summary.professors?.total ?? 0,
              };
            }),
            catchError(() => of(fallbackMetrics)),
          );
      }),
    );
  }

  getUserMetrics(from?: string, to?: string, courseId?: string): Observable<UserMetricsData> {
    let params = new HttpParams();
    if (from) {
      params = params.set('from', from);
    }
    if (to) {
      params = params.set('to', to);
    }
    if (courseId) {
      params = params.set('courseId', courseId);
    }

    return this.http
      .get<UserAdminStatsDto>(API.adminUserStats, {
        params,
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        map(stats => {
          const roleDistribution = Object.entries(stats.users?.byRole ?? {}).map(
            ([label, value]) => ({ label, value }),
          );
          const statusDistribution = Object.entries(stats.users?.byStatus ?? {}).map(
            ([label, value]) => ({ label, value }),
          );
          return {
            totalUsers: stats.users?.total ?? 0,
            activeUsers: stats.activeUsers?.last30d ?? 0,
            roleDistribution,
            statusDistribution,
            activeLast24h: stats.activeUsers?.last24h ?? null,
            activeLast7d: stats.activeUsers?.last7d ?? null,
            activeLast30d: stats.activeUsers?.last30d ?? null,
            twoFactorEnabledPct: stats.twoFactorEnabledPct ?? null,
            signups: stats.signups ?? [],
          };
        }),
        catchError(() => this.fallbackUserMetrics(from, to, courseId)),
      );
  }

  getAccountingMetrics(
    from?: string,
    to?: string,
    courseId?: string,
  ): Observable<AccountingMetricsData> {
    // Without a source it emits nothing: there is no data, and no tab asks for it.
    if (!this.accountingSource) return EMPTY;

    const cacheKey = `${this.scope()}|${from ?? ''}|${to ?? ''}|${courseId ?? ''}`;
    const now = Date.now();
    const cached = this.accountingCache.get(cacheKey);

    if (cached && now - cached.timestamp < ACCOUNTING_METRICS_FRESHNESS_MS) {
      return cached.observable;
    }

    const source$ = courseId
      ? this.accountingSource.getAccountingData(from, to, courseId)
      : this.accountingSource.getAccountingData(from, to);

    const request$: Observable<AccountingMetricsData> = source$.pipe(
      catchError((error: unknown) => this.fallbackAccountingMetrics(from, to, courseId, error)),
      catchError((error: unknown) => {
        if (this.accountingCache.get(cacheKey)?.observable === request$) {
          this.accountingCache.delete(cacheKey);
        }
        return throwError((): unknown => error);
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );

    this.accountingCache.set(cacheKey, {
      timestamp: now,
      observable: request$,
    });

    return request$;
  }

  getMarketMetrics(from?: string, to?: string, courseId?: string): Observable<MarketMetricsData> {
    // The platform summary takes no course: a course is read from its own summary.
    let params = new HttpParams();
    if (from) {
      params = params.set('from', from);
    }
    if (to) {
      params = params.set('to', to);
    }
    const options = { params, context: new HttpContext().set(SKIP_ERROR_TOAST, true) };

    if (courseId) {
      return this.http
        .get<MarketCourseSalesSummaryDto>(API.marketCourseSalesSummary(courseId), options)
        .pipe(map(toCourseMarketMetrics));
    }
    return this.http
      .get<MarketSalesSummaryDto>(API.marketSalesSummary, options)
      .pipe(map(toPlatformMarketMetrics));
  }

  private fallbackUserMetrics(
    from?: string,
    to?: string,
    courseId?: string,
  ): Observable<UserMetricsData> {
    if (courseId) {
      // A failure here is not turned into zeros: it reaches the page, which shows its error state.
      return this.fetchAllParticipants(courseId).pipe(
        map(({ participants, total }) => {
          const active = participants.filter(
            p => (p.status ?? '').toUpperCase() === 'ACTIVE',
          ).length;

          const roleCounts = participants.reduce<Record<string, number>>((acc, p) => {
            const role = p.role ?? 'STUDENT';
            acc[role] = (acc[role] ?? 0) + 1;
            return acc;
          }, {});

          const statusCounts = participants.reduce<Record<string, number>>((acc, p) => {
            const status = (p.status ?? 'ACTIVE').toUpperCase();
            acc[status] = (acc[status] ?? 0) + 1;
            return acc;
          }, {});

          return {
            totalUsers: total,
            activeUsers: active,
            roleDistribution: Object.entries(roleCounts).map(([label, value]) => ({
              label,
              value,
            })),
            statusDistribution: Object.entries(statusCounts).map(([label, value]) => ({
              label,
              value,
            })),
            ...UNMEASURED_USER_FIGURES,
            signups: [],
          };
        }),
      );
    }

    return this.usersService.listUsers({ quiet: true }).pipe(
      map(users => {
        const isFiltered = Boolean(from ?? to);
        const filtered = isFiltered ? users.filter(u => this.isUserInRange(u, from, to)) : users;

        const total = filtered.length;
        const active = filtered.filter(
          u => (u.accountStatus ?? '').toUpperCase() === 'ACTIVE',
        ).length;

        const roleCounts = filtered.reduce<Record<string, number>>((acc, u) => {
          const role = u.role ?? 'OTHER';
          acc[role] = (acc[role] ?? 0) + 1;
          return acc;
        }, {});

        const statusCounts = filtered.reduce<Record<string, number>>((acc, u) => {
          const status = u.accountStatus ?? 'UNKNOWN';
          acc[status] = (acc[status] ?? 0) + 1;
          return acc;
        }, {});

        const signupsByPeriod = filtered.reduce<Record<string, number>>((acc, u) => {
          const created = extractIsoDate(u.createdAt);
          const period = created ? created.slice(0, 7) : 'General';
          acc[period] = (acc[period] ?? 0) + 1;
          return acc;
        }, {});
        const signups = Object.entries(signupsByPeriod)
          .sort(([a], [b]) => a.localeCompare(b))
          .map(([period, count]) => ({ period, count }));

        return {
          totalUsers: total,
          activeUsers: active,
          roleDistribution: Object.entries(roleCounts).map(([label, value]) => ({
            label,
            value,
          })),
          statusDistribution: Object.entries(statusCounts).map(([label, value]) => ({
            label,
            value,
          })),
          ...UNMEASURED_USER_FIGURES,
          signups,
        };
      }),
    );
  }

  /**
   * Reads every page of the course participants, so the counts taken from the rows (active
   * participants, roles, statuses) cover the same people as the total and never mix a partial
   * page with `totalElements`.
   */
  private fetchAllParticipants(
    courseId: string,
  ): Observable<{ participants: readonly CourseParticipantRow[]; total: number }> {
    const url = `/api/course/course-cohorts/${encodeURIComponent(courseId)}/participants`;
    const readFrom = (
      page: number,
      collected: readonly CourseParticipantRow[],
    ): Observable<{ participants: readonly CourseParticipantRow[]; total: number }> =>
      this.http
        .get<CourseParticipantsPageDto>(url, {
          params: { page, size: PARTICIPANTS_PAGE_SIZE },
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        })
        .pipe(
          switchMap(res => {
            const rows = res.content ?? [];
            const participants = [...collected, ...rows];
            const total = res.totalElements ?? participants.length;
            // An empty page ends the walk even if the total says otherwise, so it cannot loop.
            return rows.length === 0 || participants.length >= total
              ? of({ participants, total })
              : readFrom(page + 1, participants);
          }),
        );
    return readFrom(0, []);
  }

  private isCourseInRange(c: CourseCatalogEntry, from?: string, to?: string): boolean {
    const start = extractIsoDate(c.startDate);
    const end = extractIsoDate(c.endDate);

    if (!start && !end) {
      return true;
    }
    if (from && end && end < from) {
      return false;
    }
    if (to && start && start > to) {
      return false;
    }
    if (from && !end && start && start < from && c.status === 'ARCHIVED') {
      return false;
    }
    return true;
  }

  private isUserInRange(u: AdminUser, from?: string, to?: string): boolean {
    const created = extractIsoDate(u.createdAt);
    if (!created) {
      return true;
    }
    if (from && created < from) {
      return false;
    }
    if (to && created > to) {
      return false;
    }
    return true;
  }

  /**
   * Fallback for accounting metrics when the global economy summary endpoint fails (e.g., 400 when
   * `tpi-accounting` expects OffsetDateTime bounds, or 404 when only course-scoped summaries are
   * exposed). Preserves 401/403/5xx errors so the page shows its error callout.
   */
  private fallbackAccountingMetrics(
    from: string | undefined,
    to: string | undefined,
    courseId: string | undefined,
    originalError: unknown,
  ): Observable<AccountingMetricsData> {
    const status = (originalError as { status?: number } | null)?.status;
    if (status === 401 || status === 403 || (typeof status === 'number' && status >= 500)) {
      return throwError(() => originalError);
    }

    const params = this.buildEconomyWindowParams(from, to);
    if (courseId) {
      const courseEntry = this.courseCatalog.entries().find(c => c.id === courseId);
      return this.fetchCourseEconomySummary(courseId, params).pipe(
        map(dto =>
          this.aggregateCourseEconomies([
            {
              course: courseEntry ?? {
                id: courseId,
                name: courseId,
                status: 'ACTIVE',
                startDate: '',
                endDate: '',
              },
              dto,
            },
          ]),
        ),
        catchError(() => throwError(() => originalError)),
      );
    }

    this.courseCatalog.ensureLoaded();
    const courses = this.courseCatalog.entries();
    if (courses.length === 0) {
      return throwError(() => originalError);
    }

    const requests = courses.map(course =>
      this.fetchCourseEconomySummary(course.id, params).pipe(
        map(dto => ({ course, dto })),
        catchError(() => of(null)),
      ),
    );

    return forkJoin(requests).pipe(
      switchMap(results => {
        const valid = results.filter(
          (item): item is { course: CourseCatalogEntry; dto: EconomySummaryDto } => item !== null,
        );
        if (valid.length === 0) {
          return throwError(() => originalError);
        }
        return of(this.aggregateCourseEconomies(valid));
      }),
    );
  }

  private fetchCourseEconomySummary(
    courseId: string,
    params: HttpParams,
  ): Observable<EconomySummaryDto> {
    return this.http.get<EconomySummaryDto>(API.accountingCourseEconomySummary(courseId), {
      params,
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }

  private buildEconomyWindowParams(from?: string, to?: string): HttpParams {
    return new HttpParams({ fromObject: { ...economyWindowBounds(from, to) } });
  }

  private aggregateCourseEconomies(
    items: readonly { course: CourseCatalogEntry; dto: EconomySummaryDto }[],
  ): AccountingMetricsData {
    let totalCoins = 0;
    let coinsEarned = 0;
    let coinsSpent = 0;
    let coinsReserved = 0;
    let totalLives = 0;
    let studentsWithoutLives = 0;
    let cohortsWithAccounts = 0;
    const averages: number[] = [];
    const courseBalances: CourseBalanceMetrics[] = [];

    for (const { course, dto } of items) {
      const inCirc = reportedFigure(dto.coins?.inCirculation) ?? 0;
      const earned = reportedFigure(dto.coins?.earned) ?? 0;
      const spent = reportedFigure(dto.coins?.spent) ?? 0;
      const reserved = reportedFigure(dto.coins?.reserved) ?? 0;
      const avg = reportedFigure(dto.coins?.averagePerStudent);
      const lost = reportedFigure(dto.lives?.lostTotal) ?? 0;
      const withoutLives = reportedFigure(dto.lives?.studentsWithoutLives) ?? 0;

      totalCoins += inCirc;
      coinsEarned += earned;
      coinsSpent += spent;
      coinsReserved += reserved;
      totalLives += lost;
      studentsWithoutLives += withoutLives;

      if (avg !== null) {
        averages.push(avg);
      }

      const hasActivity =
        avg !== null ||
        inCirc > 0 ||
        earned > 0 ||
        spent > 0 ||
        reserved > 0 ||
        lost > 0 ||
        withoutLives > 0;
      if (hasActivity) {
        cohortsWithAccounts += 1;
      }

      if (inCirc > 0 || lost > 0) {
        courseBalances.push({
          courseId: course.id,
          courseName: course.name || course.id,
          coins: inCirc,
          lives: lost,
        });
      }
    }

    const avgCoinsPerStudent =
      averages.length > 0
        ? Math.round((averages.reduce((sum, val) => sum + val, 0) / averages.length) * 10) / 10
        : 0;

    return {
      totalCoins,
      totalLives,
      courseBalances,
      coinsEarned,
      coinsSpent,
      coinsInCirculation: totalCoins,
      coinsReserved,
      avgCoinsPerStudent,
      livesLost: totalLives,
      studentsWithoutLives,
      cohortsWithAccounts,
    };
  }
}
