import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpResourceRef } from '@angular/common/http';
import {
  EMPTY,
  Observable,
  Subject,
  catchError,
  concatMap,
  defer,
  exhaustMap,
  filter,
  map,
  merge,
  of,
  switchMap,
  retry,
  take,
  takeWhile,
  throwError,
  timeout,
  timer,
} from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  ChestOrderDetail,
  ChestOrderStatusEvent,
  ChestPurchaseOrderResponse,
  ChestPurchaseRequest,
  ChestStudentView,
  toChestOrderStatusEvent,
} from './chest.models';
import { OrderStatusStreamService } from './order-status-stream.service';
import { isFinalOrderStatus } from './order-status.models';
import {
  ORDER_FAST_READS_MS,
  ORDER_POLL_INTERVAL_MS,
  ORDER_POLL_LIMIT,
} from './order-tracking.service';
import { PURCHASE_REQUEST_TIMEOUT_MS } from './orders.service';

export const CHEST_DETAIL_RETRY_LIMIT = 3;
export const CHEST_DETAIL_RETRY_BACKOFF_MS = 500;

export interface ChestOrderTrackingOptions {
  readonly pollIntervalMs?: number;
  readonly maxPollAttempts?: number;
  readonly maxDetailRetries?: number;
  readonly detailRetryBackoffMs?: number;
}

/** The screens show their own error or toast for every call, so the interceptor stays quiet. */
function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

/**
 * Student service for course chests (US-12003 / US-12004):
 * - Reads published chests as `httpResource` queries that stay idle without a courseId
 * - Purchases chests with an idempotency key returning HTTP 202
 * - Reuses the order status SSE stream and fallback polling to track the order
 *   until its drawn prize is revealed and it reaches a final state.
 */
@Injectable({ providedIn: 'root' })
export class ChestStudentService {
  private readonly http = inject(HttpGenericService);
  private readonly orderStream = inject(OrderStatusStreamService);

  /** `GET /api/market/courses/{courseId}/catalog/chests`: published chests of the course. */
  chests(
    courseId: () => string | undefined,
  ): HttpResourceRef<readonly ChestStudentView[] | undefined> {
    return this.http.resource<readonly ChestStudentView[]>(() => {
      const id = courseId();
      if (!id) return undefined;
      return {
        url: API.marketStudentChests(id),
        context: quiet(),
      };
    });
  }

  /** `GET /api/market/courses/{courseId}/catalog/chests/{chestId}`: single published chest with its prizes. */
  chest(
    courseId: () => string | undefined,
    chestId: () => string | number | undefined,
  ): HttpResourceRef<ChestStudentView | undefined> {
    return this.http.resource<ChestStudentView>(() => {
      const id = courseId();
      const cid = chestId();
      if (!id || cid == null) return undefined;
      return {
        url: API.marketStudentChest(id, cid),
        context: quiet(),
      };
    });
  }

  /**
   * Requests the purchase of a chest. Fails with an RxJS `TimeoutError` after 30s;
   * retries must reuse the same idempotency key.
   */
  purchase(
    courseId: string,
    chestId: string | number,
    request: ChestPurchaseRequest,
  ): Observable<ChestPurchaseOrderResponse> {
    return this.http
      .post<ChestPurchaseOrderResponse, ChestPurchaseRequest>(
        API.marketStudentChestPurchase(courseId, chestId),
        request,
        { context: quiet() },
      )
      .pipe(timeout(PURCHASE_REQUEST_TIMEOUT_MS));
  }

  /**
   * Fetches the detail of a single order once (returns `ChestOrderDetail` with `drawnPrize`).
   */
  getOrder(orderId: string | number): Observable<ChestOrderDetail> {
    return this.http.get<ChestOrderDetail>(
      `/api/market/orders/${encodeURIComponent(String(orderId))}`,
      { context: quiet() },
    );
  }

  /**
   * Polls `getOrder` until a final status is reached, mapping each read to `ChestOrderStatusEvent`.
   * Reads on every `intervalMs` after the start, plus on every `firstReads$` emission (right away by
   * default). Only the interval reads count towards `maxAttempts` and fail the poll: a failed early
   * read is ignored. A trigger arriving while a read is in flight is dropped. Emits the progress
   * events and terminates immediately after emitting the final event.
   */
  pollOrder(
    orderId: string | number,
    intervalMs = ORDER_POLL_INTERVAL_MS,
    maxAttempts = ORDER_POLL_LIMIT,
    firstReads$: Observable<unknown> = of(0),
  ): Observable<ChestOrderStatusEvent> {
    const id = String(orderId);
    let attempts = 0;

    return merge(
      firstReads$.pipe(map(() => false)),
      timer(intervalMs, intervalMs).pipe(map(() => true)),
    ).pipe(
      exhaustMap(counted => {
        if (!counted) return this.getOrder(id).pipe(catchError(() => EMPTY));
        attempts++;
        return this.getOrder(id);
      }),
      map(detail => toChestOrderStatusEvent(detail)),
      takeWhile(event => !isFinalOrderStatus(event.status), true),
      concatMap(event => {
        if (!isFinalOrderStatus(event.status) && attempts >= maxAttempts) {
          return throwError(
            () => new Error(`Polling timed out after ${attempts} attempts for order ${id}`),
          );
        }
        return of(event);
      }),
    );
  }

  /**
   * Fetches the order detail of a confirmed order until it carries the drawn prize, with bounded
   * backoff; when it never does, emits the confirmed event flagged with `prizePending: true`.
   */
  private resolveConfirmedPrize(
    orderId: string,
    fallbackEvent: ChestOrderStatusEvent,
    options: ChestOrderTrackingOptions,
  ): Observable<ChestOrderStatusEvent> {
    const maxRetries = options.maxDetailRetries ?? CHEST_DETAIL_RETRY_LIMIT;
    const backoffMs = options.detailRetryBackoffMs ?? CHEST_DETAIL_RETRY_BACKOFF_MS;

    return this.getOrder(orderId).pipe(
      map(detail => {
        const mapped = toChestOrderStatusEvent(detail);
        if (!mapped.drawnPrize) {
          throw new Error(`Order ${orderId} confirmed but drawnPrize not present`);
        }
        return mapped;
      }),
      retry(
        backoffMs > 0
          ? {
              count: maxRetries,
              delay: (_err: unknown, retryCount: number) => timer(retryCount * backoffMs),
            }
          : { count: maxRetries },
      ),
      catchError(() =>
        of({
          ...fallbackEvent,
          status: 'CONFIRMED' as const,
          prizePending: true,
        }),
      ),
    );
  }

  /**
   * Follows a chest purchase order from creation to resolution:
   * 1. Listens to the SSE order status stream via `OrderStatusStreamService.watch(orderId)`.
   * 2. If the SSE stream completes with `CONFIRMED` but `drawnPrize` is missing,
   *    retries fetching the order detail with bounded backoff. If it still fails,
   *    emits a dedicated final state (`CONFIRMED` with `prizePending: true`).
   * 3. Bounded polling runs alongside the stream, so a silent or reconnecting stream cannot
   *    stall the purchase; the first final status from either source wins.
   */
  trackOrder(
    orderId: string | number,
    options: ChestOrderTrackingOptions = {},
  ): Observable<ChestOrderStatusEvent> {
    const id = String(orderId);
    const pollIntervalMs = options.pollIntervalMs ?? ORDER_POLL_INTERVAL_MS;
    const maxPollAttempts = options.maxPollAttempts ?? ORDER_POLL_LIMIT;

    const ensurePrizeIfConfirmed = (
      event: ChestOrderStatusEvent,
    ): Observable<ChestOrderStatusEvent> => {
      if (event.status === 'CONFIRMED' && !event.drawnPrize) {
        return this.resolveConfirmedPrize(id, event, options);
      }
      return of(event);
    };

    // The stream may go quiet or reconnect forever, so bounded polling always runs alongside it:
    // a few early reads (most orders settle in under 1 s), one right away when the stream fails,
    // then every interval.
    return defer(() => {
      const streamFailed$ = new Subject<void>();
      const streamFinal$ = this.orderStream.watch(id).pipe(
        map(event => event as ChestOrderStatusEvent),
        filter(event => isFinalOrderStatus(event.status)),
        catchError(() => {
          streamFailed$.next();
          return EMPTY;
        }),
      );
      // An early read at or after the first interval tick would only duplicate it.
      const firstReads$ = merge(
        ...ORDER_FAST_READS_MS.filter(ms => ms < pollIntervalMs).map(ms => timer(ms)),
        streamFailed$,
      );
      const pollFinal$ = this.pollOrder(id, pollIntervalMs, maxPollAttempts, firstReads$).pipe(
        filter(event => isFinalOrderStatus(event.status)),
      );

      // Polling subscribes first so it already listens when the stream fails synchronously.
      return merge(pollFinal$, streamFinal$).pipe(take(1), switchMap(ensurePrizeIfConfirmed));
    });
  }
}
