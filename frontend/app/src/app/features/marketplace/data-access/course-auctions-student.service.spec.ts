import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  AuctionBidResponse,
  AuctionBidWithdrawalResponse,
  AuctionOwnBidResponse,
} from './course-auctions-student.models';
import { CourseAuctionsStudentService } from './course-auctions-student.service';

describe('CourseAuctionsStudentService', () => {
  let service: CourseAuctionsStudentService;
  let http: HttpTestingController;

  const COURSE_ID = 'COURSE_PROG4_2026';
  const AUCTION_ID = 'b79e6bd3-4217-4a6c-bae9-739ce8db1831';
  const BASE_URL = `/api/market/courses/${COURSE_ID}/auctions`;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        CourseAuctionsStudentService,
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });

    service = TestBed.inject(CourseAuctionsStudentService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('queries open auctions of a course via httpResource', async () => {
    const resource = TestBed.runInInjectionContext(() => service.openAuctions(() => COURSE_ID));

    TestBed.tick();

    const req = http.expectOne(BASE_URL);
    expect(req.request.method).toBe('GET');
    req.flush([
      {
        id: AUCTION_ID,
        course_id: COURSE_ID,
        status: 'OPEN',
        mode: 'VISIBLE',
        starts_at: '2026-10-24T12:00:00',
        ends_at: '2026-10-25T12:00:00',
        best_bid: 50,
        in_final_phase: false,
        base_amount: 10,
        min_increment: 5,
        lot: {
          template_id: 'shield-1',
          item_type: 'SHIELD',
          name: 'Escudo protector',
          configuration: { charges: 2 },
        },
      },
    ]);

    await TestBed.inject(ApplicationRef).whenStable();

    const value = resource.value();
    expect(value).toHaveLength(1);
    expect(value?.[0].id).toBe(AUCTION_ID);
    expect(value?.[0].mode).toBe('VISIBLE');
    expect(value?.[0].bestBid).toBe(50);
  });

  it('reads one auction, closed ones included, from its detail route', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.detail(
        () => COURSE_ID,
        () => AUCTION_ID,
      ),
    );
    TestBed.tick();

    const req = http.expectOne(`${BASE_URL}/${AUCTION_ID}/detail`);
    expect(req.request.method).toBe('GET');
    req.flush({
      id: AUCTION_ID,
      status: 'CLOSED',
      mode: 'VISIBLE',
      ends_at: '2026-10-25T12:00:00',
      best_bid: 90,
      in_final_phase: false,
      result: null,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.status).toBe('CLOSED');
    expect(resource.value()?.bestBid).toBe(90);
  });

  it('reads the ranking in camelCase, with the own row of a private auction at no position', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.ranking(
        () => COURSE_ID,
        () => AUCTION_ID,
      ),
    );
    TestBed.tick();

    const req = http.expectOne(`${BASE_URL}/${AUCTION_ID}/ranking`);
    expect(req.request.method).toBe('GET');
    req.flush({
      mode: 'BLIND',
      total_bidders: null,
      my_position: null,
      my_amount: 300,
      my_placed_at: '2026-10-30T14:05:12',
      missing_to_lead: null,
      entries: [
        {
          position: null,
          display_name: 'Ana P.',
          amount: 300,
          placed_at: '2026-10-30T14:05:12',
          is_me: true,
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    const ranking = resource.value();
    expect(ranking?.totalBidders).toBeNull();
    expect(ranking?.myAmount).toBe(300);
    expect(ranking?.entries[0]).toEqual({
      position: null,
      displayName: 'Ana P.',
      amount: 300,
      placedAt: '2026-10-30T14:05:12',
      isMe: true,
    });
  });

  it('asks for the ranking quietly: a failed read leaves the resource in error without a toast', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.ranking(
        () => COURSE_ID,
        () => AUCTION_ID,
      ),
    );
    TestBed.tick();

    const req = http.expectOne(`${BASE_URL}/${AUCTION_ID}/ranking`);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ message: 'Not found' }, { status: 404, statusText: 'Not Found' });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.error()).toBeTruthy();
  });

  it('does not query auctions while courseId is undefined', () => {
    TestBed.runInInjectionContext(() => service.openAuctions(() => undefined));
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('queries own bid and returns null when endpoint responds 404', () => {
    let result: AuctionOwnBidResponse | null | undefined;
    service.getOwnBid(COURSE_ID, AUCTION_ID).subscribe(res => (result = res));

    const req = http.expectOne(`${BASE_URL}/${AUCTION_ID}/bids/mine`);
    expect(req.request.method).toBe('GET');
    req.flush({ message: 'Not found' }, { status: 404, statusText: 'Not Found' });

    expect(result).toBeNull();
  });

  it('places a bid attempt with idempotency key', () => {
    let response: AuctionBidResponse | undefined;
    service
      .placeBid(COURSE_ID, AUCTION_ID, { amount: 60, idempotencyKey: 'key-123' })
      .subscribe(res => (response = res));

    const req = http.expectOne(`${BASE_URL}/${AUCTION_ID}/bids`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ amount: 60, idempotency_key: 'key-123' });
    req.flush(
      {
        attempt_id: 101,
        auction_id: AUCTION_ID,
        status: 'PENDING',
        requested_total_amount: 60,
        sealed_phase: false,
        created_at: '2026-10-24T18:00:00',
      },
      { status: 202, statusText: 'Accepted' },
    );

    expect(response?.attemptId).toBe(101);
    expect(response?.status).toBe('PENDING');
  });

  it('fetches own bids for multiple auctions and isolates failures', () => {
    let result:
      { bids: Record<string, AuctionOwnBidResponse | null>; hasErrors: boolean } | undefined;
    service.fetchOwnBids(COURSE_ID, ['auc-1', 'auc-2', 'auc-3']).subscribe(res => (result = res));

    const req1 = http.expectOne(`${BASE_URL}/auc-1/bids/mine`);
    const req2 = http.expectOne(`${BASE_URL}/auc-2/bids/mine`);
    const req3 = http.expectOne(`${BASE_URL}/auc-3/bids/mine`);

    req1.flush({ bid_id: 1, auction_id: 'auc-1', amount: 45, status: 'ACTIVE' });
    req2.flush({ message: 'Not found' }, { status: 404, statusText: 'Not Found' });
    req3.flush({ message: 'Server error' }, { status: 500, statusText: 'Internal Server Error' });

    expect(result?.hasErrors).toBe(true);
    expect(result?.bids['auc-1']?.amount).toBe(45);
    expect(result?.bids['auc-2']).toBeNull();
    expect(result?.bids['auc-3']).toBeNull();
  });

  it('does not treat excluded 403 response as a failure in fetchOwnBids', () => {
    let result:
      { bids: Record<string, AuctionOwnBidResponse | null>; hasErrors: boolean } | undefined;
    service.fetchOwnBids(COURSE_ID, ['auc-1']).subscribe(res => (result = res));

    const req = http.expectOne(`${BASE_URL}/auc-1/bids/mine`);
    req.flush(
      { code: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED', message: 'Excluded' },
      { status: 403, statusText: 'Forbidden' },
    );

    expect(result?.hasErrors).toBe(false);
    expect(result?.bids['auc-1']).toBeNull();
  });

  it('withdraws a bid in a blind auction', () => {
    let withdrawal: AuctionBidWithdrawalResponse | undefined;
    service.withdrawBid(COURSE_ID, AUCTION_ID).subscribe(res => (withdrawal = res));

    const req = http.expectOne(`${BASE_URL}/${AUCTION_ID}/bids`);
    expect(req.request.method).toBe('DELETE');
    req.flush({
      bid_id: 9,
      auction_id: AUCTION_ID,
      status: 'WITHDRAWN',
      amount: 60,
      refund_pending: true,
      withdrawn_at: '2026-10-24T18:05:00',
    });

    expect(withdrawal?.status).toBe('WITHDRAWN');
    expect(withdrawal?.refundPending).toBe(true);
  });
});
