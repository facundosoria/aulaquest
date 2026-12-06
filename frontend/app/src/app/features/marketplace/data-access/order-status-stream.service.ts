import { Injectable, InjectionToken, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import { OrderStatusEvent, isFinalOrderStatus, isOrderStatusEvent } from './order-status.models';

/** Opens the SSE connection. Provided as a token so tests can replace it. */
export type EventSourceFactory = (url: string) => EventSource;

export const EVENT_SOURCE_FACTORY = new InjectionToken<EventSourceFactory>('EVENT_SOURCE_FACTORY', {
  providedIn: 'root',
  factory:
    (): EventSourceFactory =>
    (url: string): EventSource =>
      new EventSource(url),
});

/** Name of the SSE event tpi-market emits (`PurchaseOrderController.ORDER_STATUS_EVENT_NAME`). */
const ORDER_STATUS_EVENT = 'order-status';

/** Numeric value of `EventSource.CLOSED`, so tests do not depend on the browser global. */
const EVENT_SOURCE_CLOSED = 2;

/**
 * Listens to the live progress of a purchase order (US-139 · Task #988).
 *
 * The returned Observable:
 * - emits every status event pushed by the backend,
 * - completes when the order leaves PROCESSING (CONFIRMED or FAILED),
 * - errors if the payload is invalid or the connection is closed for good,
 * - closes the SSE connection on completion, error or unsubscribe.
 *
 * Expected usage from the container that hosts the purchase button:
 *
 * ```typescript
 * readonly isProcessing = signal(false);
 *
 * purchase(): void {
 *   this.isProcessing.set(true);
 *   this.orders
 *     .create(offerId) // POST /api/market/courses/{courseId}/orders (task #977)
 *     .pipe(
 *       switchMap(({ orderId }) => this.orderStatusStream.watch(orderId)),
 *       finalize(() => this.isProcessing.set(false)),
 *     )
 *     .subscribe();
 * }
 * ```
 */
@Injectable({ providedIn: 'root' })
export class OrderStatusStreamService {
  private readonly createEventSource = inject(EVENT_SOURCE_FACTORY);
  /** tpi-market `GET /api/market/orders/stream/{orderId}`; there is no `/v1` alias. */
  private readonly streamBaseUrl = `${environment.apiUrl}/market/orders/stream`;

  watch(orderId: string): Observable<OrderStatusEvent> {
    return new Observable<OrderStatusEvent>(subscriber => {
      const source = this.createEventSource(`${this.streamBaseUrl}/${encodeURIComponent(orderId)}`);

      // tpi-market sends a named event; `onmessage` only receives unnamed ones.
      source.addEventListener(ORDER_STATUS_EVENT, (message: Event): void => {
        const payload = this.parse((message as MessageEvent<string>).data);
        if (!payload) {
          subscriber.error(new Error(`Invalid SSE payload for order ${orderId}`));
          return;
        }
        subscriber.next(payload);
        if (isFinalOrderStatus(payload.status)) {
          subscriber.complete();
        }
      });

      source.onerror = (): void => {
        // A dropped connection is retried by EventSource itself.
        // Only a closed connection is reported, so the container can re-enable the button.
        if (source.readyState === EVENT_SOURCE_CLOSED) {
          subscriber.error(new Error(`SSE connection closed for order ${orderId}`));
        }
      };

      return (): void => source.close();
    });
  }

  /**
   * `EventSource` bypasses the HttpClient interceptors, so the snake_case keys tpi-market
   * sends are converted to camelCase here, the same way `caseConverterInterceptor` does.
   */
  private parse(data: string): OrderStatusEvent | null {
    try {
      const value = transformKeys(JSON.parse(data), snakeToCamel);
      if (
        typeof value === 'object' &&
        value !== null &&
        'orderId' in value &&
        typeof value.orderId === 'number' &&
        Number.isSafeInteger(value.orderId)
      ) {
        value.orderId = String(value.orderId);
      }
      return isOrderStatusEvent(value) ? value : null;
    } catch {
      return null;
    }
  }
}
