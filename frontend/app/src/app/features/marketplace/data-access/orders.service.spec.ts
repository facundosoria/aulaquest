import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TimeoutError } from 'rxjs';
import { vi } from 'vitest';

import {
  SKIP_CASE_CONVERSION,
  caseConverterInterceptor,
} from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/http';
import { CreateOrderResponse } from './orders.models';
import { OrdersService, PURCHASE_REQUEST_TIMEOUT_MS } from './orders.service';

const ORDERS_URL = '/api/market/courses/COURSE%201/orders';

/** `PurchaseOrderResponseDto` as tpi-market serializes it. */
const ACCEPTED_ORDER_WIRE = {
  order_id: 'order-1',
  status: 'PROCESSING',
  course_id: 'COURSE 1',
  offer_id: 7,
  sse_stream_url: '/api/market/orders/order-1/stream',
  created_at: '2026-09-27T10:00:00Z',
};

describe('OrdersService', () => {
  let service: OrdersService;
  let http: HttpTestingController;

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(OrdersService);
    http = TestBed.inject(HttpTestingController);
  });

  it('posts the purchase to the course orders endpoint and reads the snake_case response as camelCase', () => {
    let response: CreateOrderResponse | undefined;

    service
      .createOrder({ offerId: 7, courseId: 'COURSE 1', idempotencyKey: 'key-1' })
      .subscribe(order => (response = order));

    const req = http.expectOne(ORDERS_URL);
    expect(req.request.method).toBe('POST');
    req.flush(ACCEPTED_ORDER_WIRE);

    expect(response).toEqual({
      orderId: 'order-1',
      status: 'PROCESSING',
      courseId: 'COURSE 1',
      offerId: 7,
      sseStreamUrl: '/api/market/orders/order-1/stream',
      createdAt: '2026-09-27T10:00:00Z',
    });
  });

  it('sends only offer_id and idempotency_key on the wire (courseId goes in the path)', () => {
    service.createOrder({ offerId: 7, courseId: 'COURSE 1', idempotencyKey: 'key-1' }).subscribe();

    const req = http.expectOne(ORDERS_URL);

    expect(req.request.body).toEqual({ offer_id: 7, idempotency_key: 'key-1' });
    req.flush(ACCEPTED_ORDER_WIRE);
  });

  it('leaves the case conversion to the global interceptor (does not skip it)', () => {
    service.createOrder({ offerId: 7, courseId: 'COURSE 1', idempotencyKey: 'key-1' }).subscribe();

    const req = http.expectOne(ORDERS_URL);

    expect(req.request.context.get(SKIP_CASE_CONVERSION)).toBe(false);
    req.flush(ACCEPTED_ORDER_WIRE);
  });

  it('skips the global toast: the purchase modal explains a refusal itself', () => {
    service.createOrder({ offerId: 7, courseId: 'COURSE 1', idempotencyKey: 'key-1' }).subscribe();

    const req = http.expectOne(ORDERS_URL);

    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(ACCEPTED_ORDER_WIRE);
  });

  it('waits 30 seconds for tpi-market to accept the purchase', () => {
    expect(PURCHASE_REQUEST_TIMEOUT_MS).toBe(30_000);
    http.verify();
  });

  it('fails with a TimeoutError when tpi-market does not answer in time', () => {
    vi.useFakeTimers();
    let failure: unknown;

    service
      .createOrder({ offerId: 7, courseId: 'COURSE 1', idempotencyKey: 'key-1' })
      .subscribe({ error: (error: unknown) => (failure = error) });
    http.expectOne(ORDERS_URL);

    vi.advanceTimersByTime(PURCHASE_REQUEST_TIMEOUT_MS - 1);
    expect(failure).toBeUndefined();

    vi.advanceTimersByTime(1);
    expect(failure).toBeInstanceOf(TimeoutError);
  });

  it('posts cancel order to /api/market/orders/{orderId}/cancel with URL encoding', () => {
    let response: unknown;

    service.cancelOrder('order/special 1').subscribe(res => (response = res));

    const req = http.expectOne('/api/market/orders/order%2Fspecial%201/cancel');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({});
    // The screens show why a cancellation failed next to the order.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      order_id: 'order/special 1',
      status: 'CANCELLED',
      cancellation_reason: 'CANCELLED_BY_STUDENT',
    });

    expect(response).toEqual({
      orderId: 'order/special 1',
      status: 'CANCELLED',
      cancellationReason: 'CANCELLED_BY_STUDENT',
    });
  });
});
