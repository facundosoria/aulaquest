import { Injectable, inject } from '@angular/core';

import { Observable, catchError, of, switchMap, tap, throwError } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { errorCode, errorStatus } from '../../../core/http/user-error-message';
import { generateUuidV4 } from '../../../core/utils/secure-random-uuid';
import { CatalogOfferPublishRequest, CourseCatalogManageOffer } from './catalog-manage.models';
import { CatalogManageService } from './catalog-manage.service';
import { CreditMarketPoolLf7Stub } from './credit-market-pool-lf7.stub';

/** Where the three-step publication of an AI credits package stopped. */
export type AiCreditsPublishStage = 'create' | 'reserve' | 'activate';

/**
 * Failure of the publication. `create` means nothing was saved. `reserve` and `activate` mean the
 * offer exists, paused, and `offerId` is the one to finish.
 */
export class AiCreditsPublishError extends Error {
  constructor(
    readonly stage: AiCreditsPublishStage,
    override readonly cause: unknown,
    readonly offerId?: number,
  ) {
    super(`AI credits publication failed at ${stage}`);
  }
}

/** What a package still to be finished needs: its offer and the quota it reserves. */
export interface AiCreditsPublishPlan {
  readonly offerId: number;
  readonly packageCredits: number;
  /** Packages to reserve; undefined when not known, which only matters if no quota exists yet. */
  readonly packages?: number;
}

/** The quota has to be reserved but the packages it should hold are not known any more. */
export class AiCreditsPackagesNeeded extends Error {
  constructor() {
    super('The number of packages to reserve is not known');
  }
}

const PACKAGES_KEY_PREFIX = 'tpi.market.ai-credits-packages';
const IDEMPOTENCY_KEY_PREFIX = 'tpi.market.ai-credits-reserve-key';

/**
 * Publishes an AI credits package (guide MK2b): the offer is created paused, LLM reserves its quota
 * and the offer is activated, which makes Mercado link the quota. Any failure after the first step
 * leaves the offer paused; {@link resume} finishes it without duplicating the quota.
 */
@Injectable({ providedIn: 'root' })
export class AiCreditsPublishService {
  private readonly manage = inject(CatalogManageService);
  private readonly pools = inject(CreditMarketPoolLf7Stub);
  private readonly inMemoryKeys = new Map<string, string>();

  /**
   * Runs the three steps.
   * @param courseId the course
   * @param request the form's publication, as for any other offer
   * @param packages how many packages to reserve in LLM; never sent to Mercado as stock
   * @returns the activated offer
   */
  publish(
    courseId: string,
    request: CatalogOfferPublishRequest,
    packages: number,
  ): Observable<CourseCatalogManageOffer> {
    return this.manage.publish(courseId, { ...request, totalStock: null, active: false }).pipe(
      catchError((error: unknown) => throwError(() => new AiCreditsPublishError('create', error))),
      tap(offer => this.remember(courseId, offer.id, packages)),
      switchMap(offer =>
        this.finish(courseId, {
          offerId: offer.id,
          packageCredits:
            request.configuration.itemType === 'AI_CREDITS'
              ? request.configuration.creditsQuantity
              : 0,
          packages,
        }),
      ),
    );
  }

  /**
   * Finishes a paused offer. It first asks LLM for the quotas of the course across all pages:
   * one already holding the offer skips the reservation, so a retry (or a reload in the middle)
   * never reserves twice. Otherwise it reserves with a stable `Idempotency-Key` across retries.
   * Then it activates the offer.
   * @param courseId the course
   * @param plan the paused offer and the quota it reserves
   * @returns the activated offer
   */
  resume(courseId: string, plan: AiCreditsPublishPlan): Observable<CourseCatalogManageOffer> {
    return this.finish(courseId, plan);
  }

  /** The packages typed for an offer that is still paused, kept in this browser; undefined if lost. */
  rememberedPackages(courseId: string, offerId: number): number | undefined {
    try {
      const value = Number(localStorage.getItem(this.key(courseId, offerId)));
      return Number.isSafeInteger(value) && value > 0 ? value : undefined;
    } catch {
      return undefined;
    }
  }

  private finish(
    courseId: string,
    plan: AiCreditsPublishPlan,
  ): Observable<CourseCatalogManageOffer> {
    const offerId = String(plan.offerId);
    return this.hasPool(courseId, offerId).pipe(
      switchMap(exists =>
        exists
          ? of(undefined)
          : plan.packages === undefined
            ? throwError(() => new AiCreditsPackagesNeeded())
            : this.pools.provisionMarketPool(
                courseId,
                offerId,
                plan.packageCredits,
                plan.packages,
                this.reserveKey(courseId, plan.offerId),
              ),
      ),
      catchError((error: unknown) =>
        throwError(() => new AiCreditsPublishError('reserve', error, plan.offerId)),
      ),
      switchMap(() =>
        this.manage
          .update(courseId, plan.offerId, { active: true })
          .pipe(
            catchError((error: unknown) =>
              throwError(() => new AiCreditsPublishError('activate', error, plan.offerId)),
            ),
          ),
      ),
      tap(() => this.forget(courseId, plan.offerId)),
    );
  }

  /**
   * Checks whether LLM already holds a quota for the offer, walking all pages of marketPools
   * if needed so an offer outside the first page is never reserved again.
   */
  private hasPool(courseId: string, offerId: string): Observable<boolean> {
    const limit = 200;
    const fetchAt = (offset: number): Observable<boolean> =>
      this.pools.marketPools(courseId, offset, limit).pipe(
        switchMap(page => {
          if (page.items.some(pool => pool.offerId === offerId)) {
            return of(true);
          }
          const nextOffset = offset + page.items.length;
          if (nextOffset < page.total && page.items.length > 0) {
            return fetchAt(nextOffset);
          }
          return of(false);
        }),
      );
    return fetchAt(0);
  }

  private key(courseId: string, offerId: number): string {
    return `${PACKAGES_KEY_PREFIX}.${courseId}.${offerId}`;
  }

  private reserveKey(courseId: string, offerId: number): string {
    const storageKey = `${IDEMPOTENCY_KEY_PREFIX}.${courseId}.${offerId}`;
    try {
      const stored = localStorage.getItem(storageKey);
      if (stored) {
        return stored;
      }
      const fresh = generateUuidV4();
      localStorage.setItem(storageKey, fresh);
      return fresh;
    } catch {
      let inMemory = this.inMemoryKeys.get(storageKey);
      if (!inMemory) {
        inMemory = generateUuidV4();
        this.inMemoryKeys.set(storageKey, inMemory);
      }
      return inMemory;
    }
  }

  private remember(courseId: string, offerId: number, packages: number): void {
    try {
      localStorage.setItem(this.key(courseId, offerId), String(packages));
    } catch {
      // Storage may be blocked: the retry then asks for the packages again.
    }
  }

  private forget(courseId: string, offerId: number): void {
    const storageKey = `${IDEMPOTENCY_KEY_PREFIX}.${courseId}.${offerId}`;
    try {
      localStorage.removeItem(this.key(courseId, offerId));
      localStorage.removeItem(storageKey);
    } catch {
      // Nothing to clean if storage is blocked.
    }
    this.inMemoryKeys.delete(storageKey);
  }
}

/**
 * Text for a refused reservation, by the RFC 7807 `code` llm-service sends (guide 4.2).
 * @param i18n translation port, read in the active language
 * @param error what the reservation threw
 * @returns the message to show, or '' for an answer the guide does not list
 */
export function aiCreditsReserveMessage(i18n: I18nPort, error: unknown): string {
  const status = errorStatus(error);
  const code = errorCode(error);
  const key =
    // 404: llm-service with Mercado's channel off, told like a quota that cannot be reserved.
    (status === 409 && code === 'credit_state_conflict') || status === 404
      ? 'reserveFailed'
      : status === 403 && code === 'credit_permission_denied'
        ? 'forbidden'
        : status === 400 && code === 'credit_request_invalid'
          ? 'invalid'
          : status === 503 && code === 'credit_store_unavailable'
            ? 'tryAgain'
            : null;
  return key ? i18n.t(`marketplace.manage.aiCreditsPublish.${key}`) : '';
}
