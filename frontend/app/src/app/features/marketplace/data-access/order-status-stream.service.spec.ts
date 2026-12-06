import { TestBed } from '@angular/core/testing';

import { take } from 'rxjs';

import { EVENT_SOURCE_FACTORY, OrderStatusStreamService } from './order-status-stream.service';
import { OrderStatusEvent } from './order-status.models';

/** Frame as tpi-market serializes it: snake_case keys, no `step`. */
function frame(status: string, extra: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    order_id: '42',
    status,
    course_id: 'COURSE_PROG4_2026',
    offer_id: 1,
    created_at: '2026-10-01T10:00:00',
    ...extra,
  };
}

/** Stand-in for EventSource that lets each test push what the backend would send. */
class FakeEventSource {
  readyState = 1;
  isClosed = false;
  onerror: (() => void) | null = null;
  private readonly listeners = new Map<string, ((event: Event) => void)[]>();

  constructor(readonly url: string) {}

  close(): void {
    this.isClosed = true;
    this.readyState = 2;
  }

  addEventListener(type: string, listener: (event: Event) => void): void {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), listener]);
  }

  /** Pushes a named `order-status` event, like tpi-market does. */
  emit(data: unknown): void {
    this.emitRaw(JSON.stringify(data));
  }

  emitRaw(data: string, type = 'order-status'): void {
    this.listeners.get(type)?.forEach(listener => listener(new MessageEvent(type, { data })));
  }

  fail(isConnectionClosed: boolean): void {
    if (isConnectionClosed) {
      this.readyState = 2;
    }
    this.onerror?.();
  }
}

describe('OrderStatusStreamService', () => {
  let service: OrderStatusStreamService;
  let source: FakeEventSource;
  let received: OrderStatusEvent[];
  let hasCompleted: boolean;
  let hasFailed: boolean;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        {
          provide: EVENT_SOURCE_FACTORY,
          useValue: (url: string): EventSource => {
            source = new FakeEventSource(url);
            return source as unknown as EventSource;
          },
        },
      ],
    });
    service = TestBed.inject(OrderStatusStreamService);
    received = [];
    hasCompleted = false;
    hasFailed = false;
  });

  function watch(orderId: string): void {
    service.watch(orderId).subscribe({
      next: event => received.push(event),
      complete: () => (hasCompleted = true),
      error: () => (hasFailed = true),
    });
  }

  it('closes the source after the tracker consumes its first nonterminal snapshot', () => {
    service
      .watch('42')
      .pipe(take(1))
      .subscribe(event => received.push(event));
    source.emit(frame('PROCESSING'));
    expect(received.length).toBe(1);
    expect(source.isClosed).toBe(true);
  });

  it('normalizes a numeric backend order id', () => {
    watch('42');
    source.emit(frame('CONFIRMED', { order_id: 42 }));
    expect(received[0]?.orderId).toBe('42');
  });

  it('opens the SSE stream of the given order through the API base URL', () => {
    watch('ord-88391a');

    expect(source.url).toBe('/api/market/orders/stream/ord-88391a');
  });

  it('encodes the order id in the stream URL', () => {
    watch('ord/1');

    expect(source.url).toBe('/api/market/orders/stream/ord%2F1');
  });

  it('emits PROCESSING events without completing', () => {
    watch('ord-1');

    source.emit(frame('HOLD_GRANTED'));

    expect(received.length).toBe(1);
    expect(hasCompleted).toBe(false);
    expect(source.isClosed).toBe(false);
  });

  it('completes and closes the connection when the order is CONFIRMED', () => {
    watch('ord-1');

    source.emit(frame('CONFIRMED'));

    expect(received[0]?.status).toBe('CONFIRMED');
    expect(hasCompleted).toBe(true);
    expect(source.isClosed).toBe(true);
  });

  it('converts the snake_case keys of the payload to camelCase', () => {
    watch('ord-1');

    source.emit(frame('CONFIRMED'));

    expect(received[0]).toEqual({
      orderId: '42',
      status: 'CONFIRMED',
      courseId: 'COURSE_PROG4_2026',
      offerId: 1,
      createdAt: '2026-10-01T10:00:00',
    });
    expect('order_id' in (received[0] ?? {})).toBe(false);
  });

  for (const status of [
    'REJECTED_INSUFFICIENT_FUNDS',
    'REJECTED',
    'CANCELLED',
    'EXPIRED',
    'SETTLED_UNCREDITED',
  ]) {
    it(`completes when the order ends as ${status}`, () => {
      watch('ord-1');

      source.emit(frame(status));

      expect(received[0]?.status).toBe(status);
      expect(hasCompleted).toBe(true);
      expect(source.isClosed).toBe(true);
    });
  }

  it('keeps the reason and message of a REJECTED order', () => {
    watch('ord-1');

    source.emit(frame('REJECTED', { reason: 'PURCHASE_REJECTED_BY_BANK', message: 'Rechazada' }));

    expect(received[0]).toEqual({
      orderId: '42',
      status: 'REJECTED',
      courseId: 'COURSE_PROG4_2026',
      offerId: 1,
      createdAt: '2026-10-01T10:00:00',
      reason: 'PURCHASE_REJECTED_BY_BANK',
      message: 'Rechazada',
    });
    expect(hasCompleted).toBe(true);
  });

  for (const status of [
    'PROCESSING',
    'HOLD_REQUESTED',
    'HOLD_GRANTED',
    'ITEM_PROVISION_REQUESTED',
    'ITEM_PROVISIONED',
  ]) {
    it(`keeps the stream open while the order is ${status}`, () => {
      watch('ord-1');

      source.emit(frame(status));

      expect(received[0]?.status).toBe(status);
      expect(hasCompleted).toBe(false);
      expect(source.isClosed).toBe(false);
    });
  }

  it('keeps the reason of a rejected order', () => {
    watch('ord-1');

    source.emit(frame('REJECTED_INSUFFICIENT_FUNDS', { reason: 'INSUFFICIENT_FUNDS' }));

    expect(received[0]?.reason).toBe('INSUFFICIENT_FUNDS');
  });

  it('ignores unnamed messages, which tpi-market never sends', () => {
    watch('ord-1');

    source.emitRaw(JSON.stringify(frame('CONFIRMED')), 'message');

    expect(received).toEqual([]);
    expect(hasCompleted).toBe(false);
  });

  it('errors on a payload with an unknown status', () => {
    watch('ord-1');

    source.emit(frame('FAILED'));

    expect(hasFailed).toBe(true);
  });

  it('errors and closes the connection on an invalid payload', () => {
    watch('ord-1');

    source.emitRaw('not-json');

    expect(hasFailed).toBe(true);
    expect(source.isClosed).toBe(true);
  });

  it('does not error while EventSource is only reconnecting', () => {
    watch('ord-1');

    source.fail(false);

    expect(hasFailed).toBe(false);
  });

  it('errors when the connection is closed for good', () => {
    watch('ord-1');

    source.fail(true);

    expect(hasFailed).toBe(true);
  });

  it('closes the connection on unsubscribe', () => {
    const subscription = service.watch('ord-1').subscribe();

    subscription.unsubscribe();

    expect(source.isClosed).toBe(true);
  });
});
