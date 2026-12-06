import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SKIP_ERROR_TOAST } from '../../../../core/http';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import { HttpChestGame } from './http-chest-game.adapter';

describe('HttpChestGame', () => {
  let service: HttpChestGame;
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpChestGame,
      ],
    });
    service = TestBed.inject(HttpChestGame);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('opens an attempt via POST /api/roadmap/courses/{courseId}/chest-game/attempts and maps snake_case wire keys', async () => {
    const promise = service.open('course-101');

    const req = httpTesting.expectOne('/api/roadmap/courses/course-101/chest-game/attempts');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({});
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    const wireResponse: ApiResponse<{
      attempt_id: string;
      cards: { id: string; symbol: string }[];
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        attempt_id: 'att-uuid-1',
        cards: [
          { id: 'c-0', symbol: 'kotlin' },
          { id: 'c-1', symbol: 'go' },
        ],
      },
    };
    req.flush(wireResponse);

    const result = await promise;
    expect(result.attemptId).toBe('att-uuid-1');
    expect(result.cards).toHaveLength(2);
    expect(result.cards[0].symbol).toBe('kotlin');
  });

  it('starts game via POST .../{attemptId}/start converting wire card_count to cardCount', async () => {
    const promise = service.begin('course-101', 'att-uuid-1');

    const req = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1/start',
    );
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({});

    const wireResponse: ApiResponse<{ card_count: number }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: { card_count: 28 },
    };
    req.flush(wireResponse);

    const result = await promise;
    expect(result.cardCount).toBe(28);
  });

  it('picks a card via POST .../{attemptId}/picks with { index }', async () => {
    const promise = service.pick('course-101', 'att-uuid-1', 5);

    const req = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1/picks',
    );
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ index: 5 });

    const wireResponse: ApiResponse<{
      state: 'FIRST';
      symbol: string;
      reward: { status: 'NONE'; amount: null; balance_after: null };
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        state: 'FIRST',
        symbol: 'rust',
        reward: { status: 'NONE', amount: null, balance_after: null },
      },
    };
    req.flush(wireResponse);

    const result = await promise;
    expect(result.state).toBe('FIRST');
    expect(result.symbol).toBe('rust');
    expect(result.reward.status).toBe('NONE');
    expect(result.reward.amount).toBeNull();
    expect(result.reward.balanceAfter).toBeUndefined();
  });

  it('preserves null and undefined reward.amount across NONE, PENDING and FAILED states', async () => {
    const pendingPickPromise = service.pick('course-101', 'att-uuid-1', 6);
    const pendingPickReq = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1/picks',
    );
    pendingPickReq.flush({
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        state: 'WON',
        symbol: 'rust',
        reward: { status: 'PENDING', amount: null, balance_after: null },
      },
    } satisfies ApiResponse<{
      state: 'WON';
      symbol: string;
      reward: { status: 'PENDING'; amount: null; balance_after: null };
    }>);
    const pendingPick = await pendingPickPromise;
    expect(pendingPick.reward).toEqual({
      status: 'PENDING',
      amount: null,
      balanceAfter: undefined,
    });

    const failedAttemptPromise = service.getAttempt('course-101', 'att-uuid-1');
    const failedAttemptReq = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1',
    );
    failedAttemptReq.flush({
      success: true,
      timestamp: '2026-11-01T12:00:05Z',
      data: {
        state: 'WON',
        reward: { status: 'FAILED', amount: null, balance_after: null },
      },
    } satisfies ApiResponse<{
      state: 'WON';
      reward: { status: 'FAILED'; amount: null; balance_after: null };
    }>);
    const failedAttempt = await failedAttemptPromise;
    expect(failedAttempt.reward).toEqual({
      status: 'FAILED',
      amount: null,
      balanceAfter: undefined,
    });

    const omittedAmountPromise = service.getAttempt('course-101', 'att-uuid-2');
    const omittedAmountReq = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-2',
    );
    omittedAmountReq.flush({
      success: true,
      timestamp: '2026-11-01T12:00:10Z',
      data: {
        state: 'LOST',
        reward: { status: 'NONE' },
      },
    } satisfies ApiResponse<{
      state: 'LOST';
      reward: { status: 'NONE'; amount?: number | null };
    }>);
    const omittedAmount = await omittedAmountPromise;
    expect(omittedAmount.reward.status).toBe('NONE');
    expect(omittedAmount.reward.amount).toBeUndefined();
    expect(omittedAmount.reward.balanceAfter).toBeUndefined();
  });

  it('picks winning card with confirmed reward and updated balanceAfter from wire balance_after', async () => {
    const promise = service.pick('course-101', 'att-uuid-1', 12);

    const req = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1/picks',
    );
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ index: 12 });

    const wireResponse: ApiResponse<{
      state: 'WON';
      symbol: string;
      reward: { status: 'CONFIRMED'; amount: number; balance_after: number };
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        state: 'WON',
        symbol: 'rust',
        reward: { status: 'CONFIRMED', amount: 2, balance_after: 10 },
      },
    };
    req.flush(wireResponse);

    const result = await promise;
    expect(result.state).toBe('WON');
    expect(result.symbol).toBe('rust');
    expect(result.reward.status).toBe('CONFIRMED');
    expect(result.reward.amount).toBe(2);
    expect(result.reward.balanceAfter).toBe(10);
  });

  it('fetches attempt details via GET .../{attemptId} converting balance_after to balanceAfter', async () => {
    const promise = service.getAttempt('course-101', 'att-uuid-1');

    const req = httpTesting.expectOne(
      '/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1',
    );
    expect(req.request.method).toBe('GET');

    const wireResponse: ApiResponse<{
      state: 'WON';
      reward: { status: 'CONFIRMED'; amount: 2; balance_after: 12 };
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        state: 'WON',
        reward: { status: 'CONFIRMED', amount: 2, balance_after: 12 },
      },
    };
    req.flush(wireResponse);

    const result = await promise;
    expect(result.state).toBe('WON');
    expect(result.reward.status).toBe('CONFIRMED');
    expect(result.reward.amount).toBe(2);
    expect(result.reward.balanceAfter).toBe(12);
  });

  it('gets student status via GET /api/roadmap/courses/{courseId}/chest-game/status converting snake_case fields', async () => {
    const promise = service.getStatus('course-101');

    const req = httpTesting.expectOne('/api/roadmap/courses/course-101/chest-game/status');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    const wireResponse: ApiResponse<{
      enabled: boolean;
      reward_coins: number;
      available: boolean;
      cooldown_remaining_seconds: number;
      next_available_at: string | null;
      expires_at: string | null;
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        enabled: true,
        reward_coins: 3,
        available: false,
        cooldown_remaining_seconds: 1800,
        next_available_at: '2026-11-01T12:30:00Z',
        expires_at: null,
      },
    };
    req.flush(wireResponse);

    const result = await promise;
    expect(result).toEqual({
      showCountdown: true,
      enabled: true,
      rewardCoins: 3,
      available: false,
      cooldownRemainingSeconds: 1800,
      nextAvailableAt: '2026-11-01T12:30:00Z',
      expiresAt: null,
    });
  });

  it('preserves a hidden countdown from the snake_case student response', async () => {
    const promise = service.getStatus('course-101');
    const req = httpTesting.expectOne('/api/roadmap/courses/course-101/chest-game/status');
    req.flush({
      success: true,
      data: {
        enabled: true,
        reward_coins: 2,
        available: false,
        cooldown_remaining_seconds: 1500,
        next_available_at: null,
        expires_at: null,
        show_countdown: false,
      },
    });
    const result = await promise;
    expect(result.showCountdown).toBe(false);
    expect(result.available).toBe(false);
    expect(result.cooldownRemainingSeconds).toBe(1500);
  });

  it('close is a no-op that produces no network requests', () => {
    service.close('course-101', 'att-uuid-1');
    httpTesting.expectNone('/api/roadmap/courses/course-101/chest-game/attempts/att-uuid-1');
  });
});
