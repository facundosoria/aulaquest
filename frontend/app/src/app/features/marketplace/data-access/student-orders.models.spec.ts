import { describe, expect, it } from 'vitest';

import { StudentOrder, toOrderStatusEvent } from './student-orders.models';

const order: StudentOrder = {
  orderId: 42,
  offerId: 1,
  coinPrice: 10,
  status: 'CREATED',
  createdAt: '2026-10-06T12:00:00',
};
describe('toOrderStatusEvent', () => {
  it('normalizes numeric ids and persisted CREATED status', () => {
    expect(toOrderStatusEvent(order, 'c-1')).toMatchObject({
      orderId: '42',
      status: 'PROCESSING',
      courseId: 'c-1',
    });
  });
  it('does not misreport charged-but-uncredited purchases as successful delivery', () => {
    expect(
      toOrderStatusEvent(
        { ...order, status: 'CONFIRMED', settlementMark: 'SETTLED_UNCREDITED' },
        'c-1',
      ).status,
    ).toBe('SETTLED_UNCREDITED');
  });
  it('maps insufficient funds to the existing student-facing reason', () => {
    expect(
      toOrderStatusEvent({ ...order, status: 'REJECTED_INSUFFICIENT_FUNDS' }, 'c-1').reason,
    ).toBe('INSUFFICIENT_FUNDS');
  });
});
