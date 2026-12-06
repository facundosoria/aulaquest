import { Injectable, inject } from '@angular/core';
import { Observable, timeout } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../core/http';
import { CreateOrderRequest, CreateOrderResponse } from './orders.models';
import { StudentOrderDetail } from './student-orders.models';

/**
 * Longest wait for tpi-market to accept a purchase (`202`). tpi-market answers only
 * after its synchronous Banco hold request, so this must exceed the backend's Banco hold wait
 * (to be confirmed with the backend team). A timed out request may still be processed:
 * callers must retry it with the same idempotency key.
 */
export const PURCHASE_REQUEST_TIMEOUT_MS = 30_000;

/**
 * Purchase commands against tpi-market (US-138). The order is accepted
 * asynchronously (`202`); its final outcome arrives through the order status stream.
 */
@Injectable({ providedIn: 'root' })
export class OrdersService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Requests the purchase of one offer. Fails with an RxJS `TimeoutError` after
   * {@link PURCHASE_REQUEST_TIMEOUT_MS}; retries must reuse the same idempotency key. Quiet on
   * failure: the purchase modal explains the refusal itself.
   */
  createOrder(request: CreateOrderRequest): Observable<CreateOrderResponse> {
    const { courseId, offerId, idempotencyKey } = request;
    return this.httpService
      .post<CreateOrderResponse, Omit<CreateOrderRequest, 'courseId'>>(
        `/api/market/courses/${encodeURIComponent(courseId)}/orders`,
        { offerId, idempotencyKey },
        { context: skipErrorToast() },
      )
      .pipe(timeout(PURCHASE_REQUEST_TIMEOUT_MS));
  }

  /**
   * Cancels an in-progress purchase order (US-9734).
   * Calls `POST /api/market/orders/{orderId}/cancel` without body. Quiet on failure: the
   * screens show why next to the order (`cancelOrderErrorMessage`).
   */
  cancelOrder(orderId: string | number): Observable<StudentOrderDetail> {
    return this.httpService
      .post<StudentOrderDetail>(
        `/api/market/orders/${encodeURIComponent(orderId)}/cancel`,
        {},
        { context: skipErrorToast() },
      )
      .pipe(timeout(PURCHASE_REQUEST_TIMEOUT_MS));
  }
}
