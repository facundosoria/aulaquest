import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { Subject } from 'rxjs';
import { vi } from 'vitest';

import {
  OrderTrackingService,
  ORDER_FAST_READS_MS,
  ORDER_POLL_INTERVAL_MS,
  ORDER_POLL_LIMIT,
} from './order-tracking.service';
import { OrderStatusStreamService } from './order-status-stream.service';
import { OrderStatusEvent } from './order-status.models';
import { StudentOrderDetail } from './student-orders.models';
import { StudentOrdersService } from './student-orders.service';

const initial: OrderStatusEvent = {
  orderId: '42',
  offerId: 1,
  courseId: 'c-1',
  status: 'PROCESSING',
  createdAt: '2026-10-06',
};
describe('OrderTrackingService', () => {
  let tracker: OrderTrackingService;
  let stream: Subject<OrderStatusEvent>;
  const detail = signal<StudentOrderDetail | undefined>(undefined);
  const loading = signal(false);
  const reload = vi.fn();
  beforeEach(() => {
    vi.useFakeTimers();
    detail.set(undefined);
    loading.set(false);
    reload.mockReset();
    stream = new Subject();
    TestBed.configureTestingModule({
      providers: [
        OrderTrackingService,
        { provide: OrderStatusStreamService, useValue: { watch: () => stream } },
        {
          provide: StudentOrdersService,
          useValue: {
            detail: () => ({ value: detail, reload, error: () => undefined, isLoading: loading }),
          },
        },
      ],
    });
    tracker = TestBed.inject(OrderTrackingService);
    TestBed.tick();
  });
  afterEach(() => {
    tracker.reset();
    vi.useRealTimers();
  });
  it('falls back to bounded GET reloads after a one-shot SSE completion', () => {
    tracker.start(initial);
    stream.next(initial);
    expect(stream.observed).toBe(false);
    stream.complete();
    vi.advanceTimersByTime(ORDER_FAST_READS_MS[0]);
    expect(reload).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS);
    expect(reload).toHaveBeenCalledTimes(ORDER_FAST_READS_MS.length + 1);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * ORDER_POLL_LIMIT);
    expect(tracker.interrupted()).toBe(true);
    const calls = reload.mock.calls.length;
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * 10);
    expect(reload).toHaveBeenCalledTimes(calls);
  });
  it('settles from a GET result without another SSE event', () => {
    tracker.start(initial);
    detail.set({
      orderId: 42,
      offerId: 1,
      courseId: 'c-1',
      coinPrice: 10,
      status: 'CONFIRMED',
      createdAt: '2026-10-06',
      updatedAt: '2026-10-06',
    });
    TestBed.tick();
    expect(tracker.event()?.status).toBe('CONFIRMED');
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * 3);
    expect(reload).not.toHaveBeenCalled();
  });
  it('rejects another order event and stops all work on course reset', () => {
    tracker.start(initial);
    stream.next({ ...initial, orderId: '99', status: 'CONFIRMED' });
    expect(tracker.event()?.status).toBe('PROCESSING');
    tracker.reset();
    stream.next({ ...initial, status: 'CONFIRMED' });
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS);
    expect(tracker.event()).toBeNull();
    expect(reload).not.toHaveBeenCalled();
  });
  it('retries only status lookup, never creates another purchase', () => {
    tracker.start(initial);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * ORDER_POLL_LIMIT);
    tracker.retry();
    expect(tracker.interrupted()).toBe(false);
    expect(tracker.event()?.orderId).toBe('42');
  });
  it('skips a tick while the previous read is still pending', () => {
    tracker.start(initial);
    loading.set(true);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * 3);
    expect(reload).not.toHaveBeenCalled();
    loading.set(false);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS);
    expect(reload).toHaveBeenCalledTimes(1);
  });
  it('does not read nor spend attempts while the tab is hidden', () => {
    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    tracker.start(initial);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * ORDER_POLL_LIMIT * 2);
    expect(reload).not.toHaveBeenCalled();
    expect(tracker.interrupted()).toBe(false);
    visibility.mockRestore();
  });
  it('runs a fast read skipped while the tab was hidden once the tab is shown again', () => {
    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    tracker.start(initial);
    vi.advanceTimersByTime(ORDER_FAST_READS_MS[0]);
    expect(reload).not.toHaveBeenCalled();
    visibility.mockReturnValue('visible');
    document.dispatchEvent(new Event('visibilitychange'));
    expect(reload).toHaveBeenCalledTimes(1);
    visibility.mockRestore();
  });
  it('retries once the last fast read when it was skipped while a read was pending', () => {
    tracker.start(initial);
    vi.advanceTimersByTime(ORDER_FAST_READS_MS[1]);
    expect(reload).toHaveBeenCalledTimes(2);
    loading.set(true);
    vi.advanceTimersByTime(ORDER_FAST_READS_MS[2] - ORDER_FAST_READS_MS[1]);
    expect(reload).toHaveBeenCalledTimes(2);
    loading.set(false);
    vi.advanceTimersByTime(ORDER_FAST_READS_MS[0]);
    expect(reload).toHaveBeenCalledTimes(3);
  });
  it('follows an AI credits order past CONFIRMED until LLM delivered the credits', () => {
    tracker.start({ ...initial, awaitsAiCredits: true });
    const order: StudentOrderDetail = {
      orderId: 42,
      offerId: 1,
      courseId: 'c-1',
      itemType: 'AI_CREDITS',
      coinPrice: 250,
      status: 'CONFIRMED',
      createdAt: '2026-11-09',
      updatedAt: '2026-11-09',
      aiCredits: { creditsQuantity: 50, deliveryStatus: 'PENDING' },
    };
    detail.set(order);
    TestBed.tick();
    expect(tracker.event()?.aiCreditsDelivery).toBe('PENDING');
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS);
    expect(reload).toHaveBeenCalledTimes(ORDER_FAST_READS_MS.length + 1);

    detail.set({ ...order, aiCredits: { creditsQuantity: 50, deliveryStatus: 'DELIVERED' } });
    TestBed.tick();
    expect(tracker.event()?.aiCreditsDelivery).toBe('DELIVERED');
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS * 3);
    expect(reload).toHaveBeenCalledTimes(ORDER_FAST_READS_MS.length + 1);
  });
  it('keeps knowing an order buys AI credits when the stream does not say it', () => {
    tracker.start({ ...initial, awaitsAiCredits: true });
    stream.next({ ...initial, status: 'CONFIRMED' });
    expect(tracker.event()?.awaitsAiCredits).toBe(true);
    vi.advanceTimersByTime(ORDER_POLL_INTERVAL_MS);
    expect(reload).toHaveBeenCalledTimes(ORDER_FAST_READS_MS.length + 1);
  });
});
