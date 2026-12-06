import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, Subscription, firstValueFrom } from 'rxjs';
import { describe, expect, it, beforeEach, afterEach, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ChestStudentService } from './chest-student.service';
import { OrderStatusStreamService } from './order-status-stream.service';
import { OrderStatusEvent } from './order-status.models';
import { ChestOrderStatusEvent } from './chest.models';

describe('ChestStudentService', () => {
  let service: ChestStudentService;
  let http: HttpTestingController;
  let stream: Subject<OrderStatusEvent>;
  let sub: Subscription | undefined;

  beforeEach(() => {
    stream = new Subject<OrderStatusEvent>();
    sub = undefined;

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        ChestStudentService,
        {
          provide: OrderStatusStreamService,
          useValue: { watch: vi.fn(() => stream.asObservable()) },
        },
      ],
    });

    service = TestBed.inject(ChestStudentService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    sub?.unsubscribe();
    http.verify();
  });

  function inContext<T>(build: () => T): T {
    return runInInjectionContext(TestBed.inject(Injector), build);
  }

  describe('queries', () => {
    it('stays idle when courseId is undefined', () => {
      inContext(() => service.chests(() => undefined));
      TestBed.tick();
      http.expectNone(() => true);
    });

    it('fetches published chests in catalog and transforms snake_case to camelCase', async () => {
      const resource = inContext(() => service.chests(() => 'COURSE_1'));
      TestBed.tick();

      const req = http.expectOne('/api/market/courses/COURSE_1/catalog/chests');
      expect(req.request.method).toBe('GET');
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

      req.flush([
        {
          chest_id: 10,
          course_id: 'COURSE_1',
          name: 'Cofre Raro',
          coin_price: 100,
          show_probabilities: true,
          purchase_limit: {
            max_per_student: 1,
            period: 'DAY',
            remaining_in_period: 1,
          },
          prizes: [
            {
              prize_id: 1,
              reward_kind: 'ITEM',
              rarity: 'COMMON',
              probability: 60.0,
              item_type: 'SHIELD',
              name: 'Escudo básico',
              icon_shape: 1,
              icon_variant: 'default',
            },
          ],
        },
      ]);

      await TestBed.inject(ApplicationRef).whenStable();

      const chests = resource.value();
      expect(chests).toBeDefined();
      expect(chests?.length).toBe(1);
      expect(chests?.[0].chestId).toBe(10);
      expect(chests?.[0].coinPrice).toBe(100);
      expect(chests?.[0].purchaseLimit?.maxPerStudent).toBe(1);
      expect(chests?.[0].purchaseLimit?.remainingInPeriod).toBe(1);
      expect(chests?.[0].prizes[0].rewardKind).toBe('ITEM');
      expect(chests?.[0].prizes[0].probability).toBe(60.0);
    });

    it('stays idle for single chest query without courseId or chestId', () => {
      inContext(() =>
        service.chest(
          () => undefined,
          () => 10,
        ),
      );
      inContext(() =>
        service.chest(
          () => 'COURSE_1',
          () => undefined,
        ),
      );
      TestBed.tick();
      http.expectNone(() => true);
    });

    it('fetches single published chest in catalog', async () => {
      const resource = inContext(() =>
        service.chest(
          () => 'COURSE_1',
          () => 10,
        ),
      );
      TestBed.tick();

      const req = http.expectOne('/api/market/courses/COURSE_1/catalog/chests/10');
      expect(req.request.method).toBe('GET');

      req.flush({
        chest_id: 10,
        course_id: 'COURSE_1',
        name: 'Cofre Raro',
        coin_price: 100,
        show_probabilities: true,
        prizes: [],
      });

      await TestBed.inject(ApplicationRef).whenStable();

      const chest = resource.value();
      expect(chest?.chestId).toBe(10);
      expect(chest?.showProbabilities).toBe(true);
    });
  });

  describe('purchase', () => {
    it('posts purchase request with idempotency key and converts snake_case response', async () => {
      const purchasePromise = firstValueFrom(
        service.purchase('COURSE 1', 10, { idempotencyKey: 'idem-uuid-123' }),
      );

      const req = http.expectOne('/api/market/courses/COURSE%201/catalog/chests/10/orders');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({
        idempotency_key: 'idem-uuid-123',
      });
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

      req.flush(
        {
          order_id: '42',
          order_ref: 'uuid-ref-42',
          status: 'PROCESSING',
          course_id: 'COURSE 1',
          chest_id: 10,
          order_kind: 'CHEST',
          sse_stream_url: '/api/market/orders/stream/42',
          created_at: '2026-10-26T12:00:00Z',
        },
        { status: 202, statusText: 'Accepted' },
      );

      const response = await purchasePromise;
      expect(response.orderId).toBe('42');
      expect(response.orderRef).toBe('uuid-ref-42');
      expect(response.status).toBe('PROCESSING');
      expect(response.orderKind).toBe('CHEST');
      expect(response.chestId).toBe(10);
      expect(response.sseStreamUrl).toBe('/api/market/orders/stream/42');
    });
  });

  describe('getOrder', () => {
    it('fetches order detail with drawn prize', async () => {
      const orderPromise = firstValueFrom(service.getOrder(42));

      const req = http.expectOne('/api/market/orders/42');
      expect(req.request.method).toBe('GET');

      req.flush({
        order_id: 42,
        order_ref: 'uuid-ref-42',
        order_kind: 'CHEST',
        chest_id: 10,
        course_id: 'COURSE_1',
        coin_price: 100,
        status: 'CONFIRMED',
        created_at: '2026-10-26T12:00:00Z',
        drawn_prize: {
          reward_id: 1,
          chest_id: 10,
          chest_name: 'Cofre Raro',
          reward_name: 'Escudo legendario',
          rarity: 'LEGENDARY',
          item_type: 'SHIELD',
          item_value: 300,
          icon_shape: 2,
          icon_variant: 'amber',
        },
      });

      const detail = await orderPromise;
      expect(detail.orderId).toBe(42);
      expect(detail.status).toBe('CONFIRMED');
      expect(detail.orderKind).toBe('CHEST');
      expect(detail.drawnPrize?.rewardName).toBe('Escudo legendario');
      expect(detail.drawnPrize?.rarity).toBe('LEGENDARY');
      expect(detail.drawnPrize?.itemType).toBe('SHIELD');
    });
  });

  describe('trackOrder', () => {
    it('emits the final SSE event and completes when confirmed with drawn prize', () => {
      const events: ChestOrderStatusEvent[] = [];
      let completed = false;

      sub = service.trackOrder('42').subscribe({
        next: ev => events.push(ev),
        complete: () => {
          completed = true;
        },
      });

      // 1. Initial processing event pushed by SSE
      stream.next({
        orderId: '42',
        courseId: 'COURSE_1',
        offerId: 0,
        status: 'PROCESSING',
        createdAt: '2026-10-26T12:00:00Z',
      });

      // Non-final events are not emitted: callers only act on the resolution
      expect(events.length).toBe(0);

      // 2. Confirmed event pushed by SSE with drawn prize already present
      stream.next({
        orderId: '42',
        courseId: 'COURSE_1',
        offerId: 0,
        status: 'CONFIRMED',
        createdAt: '2026-10-26T12:00:00Z',
        drawnPrize: {
          rewardId: 1,
          chestId: 10,
          chestName: 'Cofre',
          rewardName: 'Escudo',
          rarity: 'RARE',
          itemType: 'SHIELD',
          itemValue: 120,
        },
      } as ChestOrderStatusEvent);
      stream.complete();

      expect(events.length).toBe(1);
      expect(events[0].status).toBe('CONFIRMED');
      expect(events[0].drawnPrize?.rewardName).toBe('Escudo');
      expect(completed).toBe(true);

      // No extra HTTP call was needed because drawnPrize was in the SSE payload
      http.expectNone(() => true);
    });

    it('fetches order detail if SSE confirmed event is missing drawnPrize', () => {
      const events: ChestOrderStatusEvent[] = [];
      let completed = false;

      sub = service.trackOrder('42').subscribe({
        next: ev => events.push(ev),
        complete: () => {
          completed = true;
        },
      });

      // Confirmed event without drawnPrize
      stream.next({
        orderId: '42',
        courseId: 'COURSE_1',
        offerId: 0,
        status: 'CONFIRMED',
        createdAt: '2026-10-26T12:00:00Z',
      });

      // Service should query order detail
      const req = http.expectOne('/api/market/orders/42');
      expect(req.request.method).toBe('GET');

      req.flush({
        order_id: 42,
        course_id: 'COURSE_1',
        coin_price: 100,
        status: 'CONFIRMED',
        created_at: '2026-10-26T12:00:00Z',
        chest_id: 10,
        order_kind: 'CHEST',
        drawn_prize: {
          reward_id: 2,
          chest_id: 10,
          chest_name: 'Cofre',
          reward_name: 'Espada Mágica',
          rarity: 'EPIC',
          item_type: 'SHIELD',
          item_value: 200,
        },
      });

      stream.complete();

      expect(events.length).toBe(1);
      expect(events[0].status).toBe('CONFIRMED');
      expect(events[0].drawnPrize?.rewardName).toBe('Espada Mágica');
      expect(events[0].drawnPrize?.rarity).toBe('EPIC');
      expect(completed).toBe(true);
    });

    it('falls back to polling when SSE stream errors', () => {
      const events: ChestOrderStatusEvent[] = [];
      let completed = false;

      sub = service.trackOrder('42', { pollIntervalMs: 1000 }).subscribe({
        next: ev => events.push(ev),
        complete: () => {
          completed = true;
        },
      });

      // SSE errors
      stream.error(new Error('SSE connection failed'));

      // First poll tick (timer(0))
      const pollReq = http.expectOne('/api/market/orders/42');
      expect(pollReq.request.method).toBe('GET');

      pollReq.flush({
        order_id: 42,
        course_id: 'COURSE_1',
        coin_price: 100,
        status: 'CONFIRMED',
        created_at: '2026-10-26T12:00:00Z',
        chest_id: 10,
        order_kind: 'CHEST',
        drawn_prize: {
          reward_id: 3,
          chest_id: 10,
          chest_name: 'Cofre Raro',
          reward_name: 'Poción Épica',
          rarity: 'EPIC',
          item_type: 'SHIELD',
          item_value: 180,
        },
      });

      expect(events.length).toBe(1);
      expect(events[0].status).toBe('CONFIRMED');
      expect(events[0].drawnPrize?.rewardName).toBe('Poción Épica');
      expect(completed).toBe(true);
    });

    it('polls alongside an SSE stream that goes quiet after PROCESSING', () => {
      vi.useFakeTimers();
      try {
        const events: ChestOrderStatusEvent[] = [];
        sub = service.trackOrder('42', { pollIntervalMs: 1000 }).subscribe(ev => events.push(ev));

        stream.next({
          orderId: '42',
          courseId: 'COURSE_1',
          offerId: 0,
          status: 'PROCESSING',
          createdAt: '2026-10-26T12:00:00Z',
        });
        http.expectNone('/api/market/orders/42');

        // The first early read, well before the 1 s interval.
        vi.advanceTimersByTime(250);
        http.expectOne('/api/market/orders/42').flush({
          order_id: 42,
          course_id: 'COURSE_1',
          coin_price: 100,
          status: 'REJECTED',
          created_at: '2026-10-26T12:00:00Z',
          chest_id: 10,
          order_kind: 'CHEST',
        });

        expect(events.map(e => e.status)).toEqual(['REJECTED']);
      } finally {
        vi.useRealTimers();
      }
    });

    describe('early reads', () => {
      const processing = {
        order_id: 42,
        course_id: 'COURSE_1',
        coin_price: 100,
        status: 'PROCESSING',
        created_at: '2026-10-26T12:00:00Z',
        chest_id: 10,
        order_kind: 'CHEST',
      };

      beforeEach(() => vi.useFakeTimers());
      afterEach(() => vi.useRealTimers());

      it('ignores a failed early read and keeps tracking', () => {
        const events: ChestOrderStatusEvent[] = [];
        const errors: unknown[] = [];
        sub = service.trackOrder('42', { pollIntervalMs: 1000 }).subscribe({
          next: ev => events.push(ev),
          error: err => errors.push(err),
        });

        vi.advanceTimersByTime(250);
        http
          .expectOne('/api/market/orders/42')
          .flush(null, { status: 502, statusText: 'Bad Gateway' });
        expect(errors).toEqual([]);

        vi.advanceTimersByTime(250);
        http.expectOne('/api/market/orders/42').flush({ ...processing, status: 'REJECTED' });
        expect(events.map(e => e.status)).toEqual(['REJECTED']);
      });

      it('does not spend maxPollAttempts on early reads', () => {
        const errors: unknown[] = [];
        sub = service
          .trackOrder('42', { pollIntervalMs: 3000, maxPollAttempts: 1 })
          .subscribe({ error: err => errors.push(err) });

        for (const ms of [250, 250, 500]) {
          vi.advanceTimersByTime(ms);
          http.expectOne('/api/market/orders/42').flush(processing);
        }
        expect(errors).toEqual([]);

        // The first interval read is the only counted one, so it hits the limit.
        vi.advanceTimersByTime(2000);
        http.expectOne('/api/market/orders/42').flush(processing);
        expect(errors.length).toBe(1);
      });

      it('skips early reads that coincide with the interval tick', () => {
        sub = service.trackOrder('42', { pollIntervalMs: 1000 }).subscribe();

        for (const ms of [250, 250]) {
          vi.advanceTimersByTime(ms);
          http.expectOne('/api/market/orders/42').flush(processing);
        }
        // The 1000 ms early read is left out: only the interval tick reads here.
        vi.advanceTimersByTime(500);
        http.expectOne('/api/market/orders/42').flush(processing);
        http.expectNone('/api/market/orders/42');
      });

      it('drops a trigger while a read is still in flight', () => {
        sub = service.trackOrder('42', { pollIntervalMs: 500 }).subscribe();

        vi.advanceTimersByTime(250);
        // Left pending: the 500 ms tick must not queue a second GET behind it.
        vi.advanceTimersByTime(250);
        http.expectOne('/api/market/orders/42').flush(processing);
      });
    });

    it('retries fetching order detail with bounded backoff when initial detail fetch fails', () => {
      const events: ChestOrderStatusEvent[] = [];
      let completed = false;

      sub = service.trackOrder('42', { maxDetailRetries: 2, detailRetryBackoffMs: 0 }).subscribe({
        next: ev => events.push(ev),
        complete: () => {
          completed = true;
        },
      });

      // Confirmed event without drawnPrize
      stream.next({
        orderId: '42',
        courseId: 'COURSE_1',
        offerId: 0,
        status: 'CONFIRMED',
        createdAt: '2026-10-26T12:00:00Z',
      });

      // Initial request fails with 500
      const req1 = http.expectOne('/api/market/orders/42');
      req1.flush('Server error', { status: 500, statusText: 'Internal Server Error' });

      // First retry succeeds with drawn prize
      const req2 = http.expectOne('/api/market/orders/42');
      req2.flush({
        order_id: 42,
        course_id: 'COURSE_1',
        coin_price: 100,
        status: 'CONFIRMED',
        created_at: '2026-10-26T12:00:00Z',
        chest_id: 10,
        order_kind: 'CHEST',
        drawn_prize: {
          reward_id: 2,
          chest_id: 10,
          chest_name: 'Cofre',
          reward_name: 'Espada Mágica',
          rarity: 'EPIC',
          item_type: 'SHIELD',
          item_value: 200,
        },
      });

      stream.complete();

      expect(events.length).toBe(1);
      expect(events[0].status).toBe('CONFIRMED');
      expect(events[0].drawnPrize?.rewardName).toBe('Espada Mágica');
      expect(completed).toBe(true);
    });

    it('emits confirmed-without-prize state when order detail fetch fails after bounded retries', () => {
      const events: ChestOrderStatusEvent[] = [];
      let completed = false;

      sub = service.trackOrder('42', { maxDetailRetries: 2, detailRetryBackoffMs: 0 }).subscribe({
        next: ev => events.push(ev),
        complete: () => {
          completed = true;
        },
      });

      // Confirmed event without drawnPrize
      stream.next({
        orderId: '42',
        courseId: 'COURSE_1',
        offerId: 0,
        status: 'CONFIRMED',
        createdAt: '2026-10-26T12:00:00Z',
      });

      // Initial request fails
      const req1 = http.expectOne('/api/market/orders/42');
      req1.flush('Server error', { status: 500, statusText: 'Internal Server Error' });

      // Retry 1 fails
      const req2 = http.expectOne('/api/market/orders/42');
      req2.flush('Server error', { status: 500, statusText: 'Internal Server Error' });

      // Retry 2 fails
      const req3 = http.expectOne('/api/market/orders/42');
      req3.flush('Server error', { status: 500, statusText: 'Internal Server Error' });

      stream.complete();

      expect(events.length).toBe(1);
      expect(events[0].status).toBe('CONFIRMED');
      expect(events[0].prizePending).toBe(true);
      expect(events[0].drawnPrize).toBeUndefined();
      expect(completed).toBe(true);
    });
  });
});
