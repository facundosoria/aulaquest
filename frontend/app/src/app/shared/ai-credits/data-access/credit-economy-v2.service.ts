import { HttpContext, type HttpResourceRef } from '@angular/common/http';
import { Injectable, inject, resource, type ResourceRef } from '@angular/core';

import { type Observable, firstValueFrom, fromEvent, takeUntil } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { errorStatus } from '../../../core/http/user-error-message';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { generateUuidV4 } from '../../../core/utils/secure-random-uuid';
import {
  MARKET_POOLS_MAX_LIMIT,
  isMarketPoolPage,
  type MarketPoolPageWire,
  type MarketPoolWire,
  type MarketPoolReplenished,
  type ProvisionedMarketPool,
} from './credit-market-pool.models';
import type {
  CourseCreditEconomy,
  CreditActivationDiagnosis,
  CreditEconomyMovement,
  CreditFundingPolicy,
  CreditFundingSource,
  StudentCreditPosition,
} from './credit-economy-v2.models';

/** Cohort of a V2 read; the student is only sent for the teacher's view of one student. */
export interface CreditEconomyScope {
  cohortId: string;
}

export interface CreditEconomyStudentScope extends CreditEconomyScope {
  studentId: string;
}

/** One page of the Market pools of a cohort. */
export interface CreditMarketPoolsScope extends CreditEconomyScope {
  offset: number;
  limit: number;
}

/**
 * Client of the credit economy V2 (`/api/llm/v2/credits/courses/{course}`): its reads and the
 * Market pool commands the course screens and Mercado share. Identity, tenant, membership and
 * permissions are resolved by the gateway and the service: no user id nor identity header is ever
 * sent. Every call is quiet, because each screen tells its own failure (`errors.byCode` holds the
 * texts of the pool codes).
 */
@Injectable({ providedIn: 'root' })
export class CreditEconomyV2Service {
  private readonly http = inject(HttpGenericService);

  /** `GET /economy` (`llm.budget.read`): mode, version and cohort finances. */
  economyResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CourseCreditEconomy | undefined> {
    return this.cohortRead<CourseCreditEconomy>(scope, '/economy');
  }

  /** `GET /funding/economy` (`llm.funding-origin.read`): the same position for funding admins. */
  fundingEconomyResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CourseCreditEconomy | undefined> {
    return this.cohortRead<CourseCreditEconomy>(scope, '/funding/economy');
  }

  /** `GET /funding/sources` (`llm.funding-origin.read`). */
  fundingSourcesResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CreditFundingSource[] | undefined> {
    return this.listRead<CreditFundingSource>(scope, '/funding/sources');
  }

  /** `GET /funding/limits` (`llm.funding-origin.read`). */
  fundingLimitsResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CreditFundingPolicy[] | undefined> {
    return this.listRead<CreditFundingPolicy>(scope, '/funding/limits');
  }

  /** `GET /funding/requests/me` (`llm.funding.request`): the caller's own funding requests. */
  myFundingRequestsResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CreditFundingSource[] | undefined> {
    return this.listRead<CreditFundingSource>(scope, '/funding/requests/me');
  }

  /** `GET /economy/activation` (ADMIN, `llm.budget-admin.write`): MANAGED preconditions. */
  activationResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CreditActivationDiagnosis | undefined> {
    return this.http.resource<CreditActivationDiagnosis>(() => {
      const s = scope();
      return s?.cohortId
        ? { url: creditEconomyBase(s.cohortId) + '/economy/activation', context: quiet() }
        : undefined;
    });
  }

  /** `GET /me` (`llm.my-budget.read`): the signed-in student's position, identity from session. */
  myPositionResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<StudentCreditPosition | undefined> {
    return this.cohortRead<StudentCreditPosition>(scope, '/me');
  }

  /** `GET /me/history` (`llm.my-budget.read`): the last 100 public postings. */
  myHistoryResource(
    scope: () => CreditEconomyScope | undefined,
  ): HttpResourceRef<CreditEconomyMovement[] | undefined> {
    return this.listRead<CreditEconomyMovement>(scope, '/me/history');
  }

  /**
   * `GET /market/pools` (PROPOSED in credit-economy 0.9.0, tpi-llm#506): one page of the Market B8
   * pools of the cohort, for an active teacher (read-only too) or the ADMIN, with `llm.budget.read`.
   * The body is left as sent: `creditMarketPoolDetailOf` checks its shape before anything is
   * shown, so an unexpected shape can be reported as a retryable failure.
   */
  marketPoolsResource(scope: () => CreditMarketPoolsScope | undefined): HttpResourceRef<unknown> {
    return this.http.resource<unknown>(() => {
      const s = scope();
      return s?.cohortId
        ? {
            url: creditEconomyBase(s.cohortId) + '/market/pools',
            params: { limit: String(s.limit), offset: String(s.offset) },
            context: quiet(),
          }
        : undefined;
    });
  }

  /**
   * `POST /market/pools` (teacher with `llm.budget.write` and write membership, MANAGED cohort):
   * reserves part of the cohort credits as the quota of a Market offer, `packages × packageCredits`.
   * It creates no credits and does not resize a pool: a pool grows with `replenishMarketPool`.
   *
   * @param cohortId the course.
   * @param offerId id of the Market offer, as the decimal string llm-service expects (`"123"`).
   * @param packageCredits credits of one package (a multiple of 10).
   * @param packages how many packages the quota holds (1 to 100 000).
   * @param idempotencyKey key kept across retries of the same publication, so a lost answer never
   *   reserves twice; a fresh UUID when omitted. Another body with the same key answers 409.
   */
  provisionMarketPool(
    cohortId: string,
    offerId: string,
    packageCredits: number,
    packages: number,
    idempotencyKey?: string,
  ): Observable<ProvisionedMarketPool> {
    return this.http.post<ProvisionedMarketPool>(
      creditEconomyBase(cohortId) + '/market/pools',
      { offerId, packageCredits, packages },
      commandOptions(idempotencyKey),
    );
  }

  /**
   * `POST /market/pools/{pool}/replenishments` (teacher with `llm.budget.write` and write
   * membership): adds `additionalPackages` packages to the same pool of the same offer, committing
   * `additionalPackages × packageCredits` free credits of the cohort. The package never changes.
   *
   * @param cohortId the course.
   * @param poolId `capacity_pool_id` of the pool.
   * @param offerId the Market offer of the pool; another one answers 409 `offer_mismatch`.
   * @param additionalPackages packages to add (a positive delta, never a total).
   * @param expectedVersion the `version` of the pool as it was read; a pool changed meanwhile
   *   answers 409 `capacity_pool_version_conflict`.
   * @param idempotencyKey key kept while the same replenishment is retried; a fresh UUID when omitted.
   */
  replenishMarketPool(
    cohortId: string,
    poolId: string,
    offerId: string,
    additionalPackages: number,
    expectedVersion: number,
    idempotencyKey?: string,
  ): Observable<MarketPoolReplenished> {
    return this.http.post<MarketPoolReplenished>(
      creditEconomyBase(cohortId) +
        '/market/pools/' +
        encodeURIComponent(poolId) +
        '/replenishments',
      { offerId, additionalPackages, expectedVersion },
      commandOptions(idempotencyKey),
    );
  }

  /**
   * `GET /market/pools` as one imperative read (teacher or ADMIN, `llm.budget.read`): one page of
   * the pools of the cohort, open ones first. Screens that only show pools use
   * `marketPoolsResource`; this one is for flows that need the list at a given moment.
   *
   * @param cohortId the course.
   * @param offset first pool of the page.
   * @param limit pools per page, the contract maximum (200) by default.
   */
  marketPools(
    cohortId: string,
    offset = 0,
    limit = MARKET_POOLS_MAX_LIMIT,
  ): Observable<MarketPoolPageWire> {
    return this.http.get<MarketPoolPageWire>(creditEconomyBase(cohortId) + '/market/pools', {
      params: { limit: String(limit), offset: String(offset) },
      context: quiet(),
    });
  }

  /**
   * Every pool of the cohort, all pages (`GET /market/pools`, 200 at a time): what the course has
   * committed in Market is the sum over all of them, never over the page on display. A course
   * where Market cannot sell (404 of the route or of the economy, 405 of an older llm-service) has
   * no pools: it reads as an empty list. Any other failure, or an answer of another shape, is an
   * error, so the screen says "unknown" instead of 0.
   */
  allMarketPoolsResource(
    scope: () => CreditEconomyScope | undefined,
  ): ResourceRef<MarketPoolWire[] | undefined> {
    return resource({
      params: () => {
        const s = scope();
        return s?.cohortId ? { cohortId: s.cohortId } : undefined;
      },
      loader: async ({ params, abortSignal }) => {
        const pools: MarketPoolWire[] = [];
        for (let offset = 0; ;) {
          abortSignal.throwIfAborted();
          let page: unknown;
          try {
            page = await firstValueFrom(
              this.marketPools(params.cohortId, offset).pipe(
                takeUntil(fromEvent(abortSignal, 'abort')),
              ),
              { defaultValue: undefined },
            );
          } catch (error: unknown) {
            if ([404, 405].includes(errorStatus(error))) return [];
            throw error;
          }
          abortSignal.throwIfAborted();
          if (!isMarketPoolPage(page)) throw new Error('Unexpected Market pool page');
          pools.push(...page.items);
          offset += page.items.length;
          if (page.items.length === 0 || offset >= page.total) return pools;
        }
      },
    });
  }

  /** `GET /students/{student}` (teacher scope, `llm.budget.read`). */
  studentPositionResource(
    scope: () => CreditEconomyStudentScope | undefined,
  ): HttpResourceRef<StudentCreditPosition | undefined> {
    return this.http.resource<StudentCreditPosition>(
      () => {
        const s = scope();
        return s?.cohortId && s.studentId
          ? {
              url: creditEconomyBase(s.cohortId) + '/students/' + encodeURIComponent(s.studentId),
              context: quiet(),
            }
          : undefined;
      },
      {
        parse: value => {
          const position = sameCohort(value as StudentCreditPosition, scope()?.cohortId);
          if (position.studentId !== scope()?.studentId)
            throw new Error('Unexpected student in credit position');
          return position;
        },
      },
    );
  }

  private cohortRead<T extends { courseCohortId: string }>(
    scope: () => CreditEconomyScope | undefined,
    suffix: string,
  ): HttpResourceRef<T | undefined> {
    return this.http.resource<T>(
      () => {
        const s = scope();
        return s?.cohortId
          ? { url: creditEconomyBase(s.cohortId) + suffix, context: quiet() }
          : undefined;
      },
      { parse: value => sameCohort(value as T, scope()?.cohortId) },
    );
  }

  private listRead<T>(
    scope: () => CreditEconomyScope | undefined,
    suffix: string,
  ): HttpResourceRef<T[] | undefined> {
    return this.http.resource<T[]>(
      () => {
        const s = scope();
        return s?.cohortId
          ? { url: creditEconomyBase(s.cohortId) + suffix, context: quiet() }
          : undefined;
      },
      {
        parse: value => {
          if (!Array.isArray(value)) throw new Error('Unexpected credit economy list');
          return value as T[];
        },
      },
    );
  }
}

/** Base path of the V2 credit economy of a cohort, relative to `environment.apiUrl`. */
export function creditEconomyBase(cohortId: string): string {
  return '/llm/v2/credits/courses/' + encodeURIComponent(cohortId);
}

/** A stale answer for another cohort must never be shown after a context change. */
function sameCohort<T extends { courseCohortId: string }>(
  value: T,
  cohortId: string | undefined,
): T {
  if (!value || value.courseCohortId !== cohortId)
    throw new Error('Unexpected cohort in credit economy');
  return value;
}

function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

/** A quiet command with its `Idempotency-Key`: the given one, or a fresh one for a new command. */
function commandOptions(idempotencyKey: string | undefined): {
  headers: Record<string, string>;
  context: HttpContext;
} {
  return {
    headers: { 'Idempotency-Key': idempotencyKey ?? generateUuidV4() },
    context: quiet(),
  };
}
