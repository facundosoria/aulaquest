import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpParams } from '@angular/common/http';
import { Observable, map } from 'rxjs';

import { API } from '../../../../../core/config/api.config';
import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { economyWindowBounds } from '../../../utils/date-range.util';
import type {
  AccountingMetricsData,
  AdminAccountingSource,
  CourseEconomySummaryDto,
  EconomySummaryDto,
} from './admin-dashboards.models';

/** What both economy summaries have in common: the course one carries no `cohorts`. */
type EconomySummaryFigures = CourseEconomySummaryDto & Partial<Pick<EconomySummaryDto, 'cohorts'>>;

@Injectable({ providedIn: 'root' })
export class HttpAdminAccountingSource implements AdminAccountingSource {
  private readonly http = inject(HttpGenericService);

  /**
   * The economy totals of the platform, or of one course when `courseId` is set. The days become the
   * zoned instants the backend expects, with `to` exclusive, and the course goes in the path: the
   * platform endpoint has no `courseId` parameter.
   */
  getAccountingData(
    from?: string,
    to?: string,
    courseId?: string,
  ): Observable<AccountingMetricsData> {
    const url = courseId
      ? API.accountingCourseEconomySummary(courseId)
      : API.accountingEconomySummary;

    return this.http
      .get<EconomySummaryFigures>(url, {
        params: new HttpParams({ fromObject: { ...economyWindowBounds(from, to) } }),
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        // A failure (403, 503...) is not mapped to figures: it reaches the page, which shows its
        // error state. A field the backend omits is unavailable (null); a reported 0 stays 0.
        map(dto => ({
          totalCoins: dto.coins?.inCirculation ?? null,
          totalLives: dto.lives?.lostTotal ?? null,
          courseBalances: [],
          coinsEarned: dto.coins?.earned ?? null,
          coinsSpent: dto.coins?.spent ?? null,
          coinsInCirculation: dto.coins?.inCirculation ?? null,
          coinsReserved: dto.coins?.reserved ?? null,
          avgCoinsPerStudent: dto.coins?.averagePerStudent ?? null,
          livesLost: dto.lives?.lostTotal ?? null,
          studentsWithoutLives: dto.lives?.studentsWithoutLives ?? null,
          cohortsWithAccounts: dto.cohorts?.withAccounts ?? null,
        })),
      );
  }
}
