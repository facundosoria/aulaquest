import { AiCreditsDeliveryStatus, OrderStatus, OrderStatusEvent } from './order-status.models';
import type { StoredItemIcon } from './item-icon';
import type { MarketplaceItemType } from './marketplace.models';

/** Spring PagedModel is a raw body, not the platform API envelope. */
export interface StudentOrdersPage {
  readonly content: readonly StudentOrder[];
  readonly page: {
    readonly number: number;
    readonly size: number;
    readonly totalElements: number;
    readonly totalPages: number;
  };
}

/** Package and delivery of an AI credits order (tpi-market `OrderAiCreditsDto`). */
export interface StudentOrderAiCredits {
  readonly creditsQuantity?: number | null;
  readonly deliveryStatus?: AiCreditsDeliveryStatus | null;
}

/** An order of the student; its icon is the one copied from the offer when buying. */
export interface StudentOrder extends StoredItemIcon {
  readonly orderId: number | string;
  readonly offerId: number;
  readonly customName?: string | null;
  readonly itemType?: MarketplaceItemType | null;
  readonly coinPrice: number;
  readonly status: OrderStatus;
  readonly createdAt: string;
  readonly failureReason?: string | null;
  readonly settlementMark?: 'SETTLED_UNCREDITED' | null;
  readonly cancellationReason?: string | null;
  /** Only on AI credits orders. */
  readonly aiCredits?: StudentOrderAiCredits | null;
}

export interface StudentOrderDetail extends StudentOrder {
  readonly courseId: string;
  readonly updatedAt: string;
}

export function toOrderStatusEvent(order: StudentOrder, courseId: string): OrderStatusEvent {
  return {
    orderId: String(order.orderId),
    courseId,
    offerId: order.offerId,
    status: order.settlementMark ?? (order.status === 'CREATED' ? 'PROCESSING' : order.status),
    createdAt: order.createdAt,
    reason:
      order.status === 'REJECTED_INSUFFICIENT_FUNDS'
        ? 'INSUFFICIENT_FUNDS'
        : (order.cancellationReason ?? undefined),
    message: order.failureReason ?? undefined,
    awaitsAiCredits: order.itemType === 'AI_CREDITS' || order.aiCredits != null,
    aiCreditsDelivery: order.aiCredits?.deliveryStatus ?? undefined,
  };
}
