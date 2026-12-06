/** Purchase request for one catalog offer of a course. */
export interface CreateOrderRequest {
  readonly offerId: number;
  /** Travels in the URL path, never in the body. */
  readonly courseId: string;
  /** Client-generated key (max 100 chars) that lets tpi-market deduplicate retries. */
  readonly idempotencyKey: string;
}

/**
 * `202 Accepted` body of `POST /api/market/courses/{courseId}/orders`.
 * tpi-market sends it snake_case (the case-converter interceptor delivers camelCase keys)
 * and NOT wrapped in `ApiResponse`.
 */
export interface CreateOrderResponse {
  readonly orderId: string;
  /** `PROCESSING` while the purchase saga runs. */
  readonly status: string;
  readonly courseId: string;
  readonly offerId: number;
  readonly message?: string;
  /** Endpoint to follow the order status over SSE. */
  readonly sseStreamUrl: string;
  readonly createdAt: string;
}
