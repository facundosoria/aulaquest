import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { generateUuidV4 } from '../../../core/utils/secure-random-uuid';

/** The quota llm-service answers when it is created (`POST .../market/pools`). */
export interface ProvisionedMarketPool {
  readonly capacityPoolId: string;
  readonly offerId: string;
  readonly state: string;
  readonly packageCredits: number;
  readonly packagesAvailable: number;
}

/** One quota of the course, reduced to what the publish flow reads. */
export interface MarketPoolListItem {
  readonly capacityPoolId: string;
  /** Market offer id in canonical decimal. */
  readonly offerId: string;
}

/** One page of the course quotas (`GET .../market/pools`). */
export interface MarketPoolListPage {
  readonly items: readonly MarketPoolListItem[];
  readonly total: number;
}

/** Quotas read in one go: the contract maximum, far above the quotas a course holds. */
const POOLS_PAGE_LIMIT = 200;

/**
 * TEMPORARY stub until Servicio de LLM / Inteligencia Artificial LF7 lands in shared/ai-credits; swap import and delete.
 *
 * It stands in for `provisionMarketPool(cohortId, offerId, packageCredits, packages)` and
 * `marketPools(cohortId)` of `shared/ai-credits/data-access/credit-economy-v2.service.ts`, which
 * Mercado must not edit (it is Servicio de LLM / Inteligencia Artificial's). Both call the real llm-service endpoints through the gateway
 * with the professor's session, so the publish flow works against a real LLM.
 */
@Injectable({ providedIn: 'root' })
export class CreditMarketPoolLf7Stub {
  private readonly http = inject(HttpGenericService);

  /**
   * `POST /llm/v2/credits/courses/{cohort}/market/pools`: reserves the quota of a Market offer.
   * A stable `Idempotency-Key` can be given across retries so a lost response or repeated call
   * never reserves duplicate quota.
   * @param cohortId the course
   * @param offerId id of the Market offer, sent as the decimal string llm-service expects
   * @param packageCredits credits of one package
   * @param packages how many packages the quota holds
   * @param idempotencyKey stable key for retries; when omitted, a fresh UUID is generated
   */
  provisionMarketPool(
    cohortId: string,
    offerId: string,
    packageCredits: number,
    packages: number,
    idempotencyKey?: string,
  ): Observable<ProvisionedMarketPool> {
    return this.http.post<ProvisionedMarketPool>(
      poolsPath(cohortId),
      { offerId, packageCredits, packages },
      { headers: { 'Idempotency-Key': idempotencyKey ?? generateUuidV4() }, context: quiet() },
    );
  }

  /**
   * `GET /llm/v2/credits/courses/{cohort}/market/pools`: one page of the quotas of the course.
   * @param cohortId the course
   * @param offset offset into the collection
   * @param limit page size, defaults to 200
   */
  marketPools(
    cohortId: string,
    offset = 0,
    limit = POOLS_PAGE_LIMIT,
  ): Observable<MarketPoolListPage> {
    return this.http.get<MarketPoolListPage>(poolsPath(cohortId), {
      params: { limit: String(limit), offset: String(offset) },
      context: quiet(),
    });
  }
}

function poolsPath(cohortId: string): string {
  return `/llm/v2/credits/courses/${encodeURIComponent(cohortId)}/market/pools`;
}

/** The publish flow tells every failure itself, so the interceptor stays quiet. */
function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}
