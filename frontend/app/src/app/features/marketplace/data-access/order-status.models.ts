/**
 * Order statuses streamed by Market over SSE: the wire label of its persisted order status
 * (tpi-market `PurchaseOrderMapper.toWireStatus`, where `CREATED` is reported as `PROCESSING`).
 * Contract: tpi-market `openspec/specs/order-progress-stream/`.
 */
const IN_PROGRESS_ORDER_STATUSES = [
  'PROCESSING',
  'CREATED',
  'HOLD_REQUESTED',
  'HOLD_GRANTED',
  'ITEM_PROVISION_REQUESTED',
  'ITEM_PROVISIONED',
] as const;

const FINAL_ORDER_STATUSES = [
  'CONFIRMED',
  'REJECTED_INSUFFICIENT_FUNDS',
  'REJECTED',
  'CANCELLED',
  'EXPIRED',
  // Wire-only label for a CONFIRMED order whose coins were debited but the item was not credited.
  'SETTLED_UNCREDITED',
] as const;

export type OrderStatus =
  (typeof IN_PROGRESS_ORDER_STATUSES)[number] | (typeof FINAL_ORDER_STATUSES)[number];

/**
 * Delivery of the credits of an AI credits order (tpi-market `AiCreditDeliveryStatus`). The order is
 * `CONFIRMED` once the coins are charged; LLM adds the credits afterwards, in the background.
 */
export type AiCreditsDeliveryStatus = 'NOT_REQUESTED' | 'PENDING' | 'DELIVERED' | 'FAILED';

/**
 * Message pushed by `GET /api/market/orders/stream/{orderId}` (tpi-market `OrderStatusEventDto`),
 * already converted to camelCase. `reason` and `message` are only present for rejected, expired
 * and cancelled orders.
 */
export interface OrderStatusEvent {
  readonly orderId: string;
  readonly status: OrderStatus;
  readonly courseId: string;
  readonly offerId: number;
  readonly createdAt: string;
  readonly reason?: string;
  readonly message?: string;
  /** The order buys AI credits: a confirmed order still waits for LLM to deliver them. */
  readonly awaitsAiCredits?: boolean;
  /** Delivery of those credits, from the order detail (the stream does not carry it). */
  readonly aiCreditsDelivery?: AiCreditsDeliveryStatus;
}

const ORDER_STATUSES: readonly string[] = [...IN_PROGRESS_ORDER_STATUSES, ...FINAL_ORDER_STATUSES];

/** Type guard for untrusted SSE payloads. */
export function isOrderStatusEvent(value: unknown): value is OrderStatusEvent {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    typeof candidate['orderId'] === 'string' &&
    typeof candidate['status'] === 'string' &&
    ORDER_STATUSES.includes(candidate['status'])
  );
}

/**
 * Cancellable order statuses while the purchase saga is still before the commit point (US-9734).
 * `ITEM_PROVISIONED` and any final status cannot be cancelled.
 */
export const CANCELLABLE_ORDER_STATUSES = [
  'PROCESSING',
  'CREATED',
  'HOLD_REQUESTED',
  'HOLD_GRANTED',
  'ITEM_PROVISION_REQUESTED',
] as const;

export type CancellableOrderStatus = (typeof CANCELLABLE_ORDER_STATUSES)[number];

/**
 * Whether a confirmed AI credits order is still waiting for LLM to deliver its credits. A delivery
 * that failed is an ending too: Mercado gave up and the order waits for a manual review.
 * @param event the latest order status event
 * @returns true while the credits are on their way
 */
export function isAwaitingAiCredits(event: OrderStatusEvent): boolean {
  return (
    event.status === 'CONFIRMED' &&
    !!event.awaitsAiCredits &&
    event.aiCreditsDelivery !== 'DELIVERED' &&
    event.aiCreditsDelivery !== 'FAILED'
  );
}

/**
 * Whether nothing else will happen to the order: it reached a final status and, when it buys AI
 * credits, their delivery ended too.
 * @param event the latest order status event
 * @returns true once the tracker can stop
 */
export function isSettledOrder(event: OrderStatusEvent): boolean {
  return isFinalOrderStatus(event.status) && !isAwaitingAiCredits(event);
}

/** An order stops being "in progress" once it is confirmed, rejected, cancelled, expired or settled without credit. */
export function isFinalOrderStatus(status: OrderStatus): boolean {
  return (FINAL_ORDER_STATUSES as readonly string[]).includes(status);
}

/**
 * An order can be cancelled while it is in an in-progress status before item provisioning (US-9734).
 */
export function isCancellableOrderStatus(status: OrderStatus): boolean {
  return (CANCELLABLE_ORDER_STATUSES as readonly string[]).includes(status);
}
