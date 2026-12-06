import { describe, expect, it } from 'vitest';

import {
  CANCELLABLE_ORDER_STATUSES,
  OrderStatus,
  isCancellableOrderStatus,
  isFinalOrderStatus,
  isOrderStatusEvent,
} from './order-status.models';

describe('order-status.models', () => {
  describe('isCancellableOrderStatus', () => {
    it('returns true for all cancellable statuses before provisioning', () => {
      for (const status of CANCELLABLE_ORDER_STATUSES) {
        expect(isCancellableOrderStatus(status)).toBe(true);
      }
    });

    it('returns false for ITEM_PROVISIONED and terminal statuses', () => {
      const nonCancellable: OrderStatus[] = [
        'ITEM_PROVISIONED',
        'CONFIRMED',
        'REJECTED',
        'REJECTED_INSUFFICIENT_FUNDS',
        'CANCELLED',
        'EXPIRED',
        'SETTLED_UNCREDITED',
      ];
      for (const status of nonCancellable) {
        expect(isCancellableOrderStatus(status)).toBe(false);
      }
    });
  });

  describe('isFinalOrderStatus', () => {
    it('identifies terminal statuses', () => {
      expect(isFinalOrderStatus('CONFIRMED')).toBe(true);
      expect(isFinalOrderStatus('CANCELLED')).toBe(true);
      expect(isFinalOrderStatus('PROCESSING')).toBe(false);
    });
  });

  describe('isOrderStatusEvent', () => {
    it('validates order status event shape', () => {
      expect(
        isOrderStatusEvent({
          orderId: '123',
          status: 'PROCESSING',
          courseId: 'c1',
          offerId: 1,
          createdAt: '2026-01-01',
        }),
      ).toBe(true);
      expect(isOrderStatusEvent(null)).toBe(false);
      expect(isOrderStatusEvent({ orderId: '123', status: 'INVALID_STATUS' })).toBe(false);
    });
  });
});
