import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  AttemptLifeOutcomeState,
  awaitsManualCorrection,
  canRetryLifeOutcome,
  isLifeOutcomeConfirmed,
  lifeOutcomePendingBodyKey,
  lifeOutcomePendingTitleKey,
  lifeOutcomeRetryLabelKey,
  parseAttemptLifeOutcome,
} from './attempt-life-outcome.models';
import { SKIP_CASE_CONVERSION } from '../../../core/interceptors/case-converter.interceptor';
import { AttemptLifeOutcomeService } from './attempt-life-outcome.service';

describe('awaitsManualCorrection (#2433)', () => {
  it('holds while the professor still has to grade this attempt', () => {
    expect(awaitsManualCorrection({ attemptId: 'att-1', status: 'UNDER_REVIEW' }, 'att-1')).toBe(
      true,
    );
  });

  it('does not hold for the result of another attempt, even under review', () => {
    expect(awaitsManualCorrection({ attemptId: 'att-2', status: 'UNDER_REVIEW' }, 'att-1')).toBe(
      false,
    );
  });

  it('does not hold once the attempt is graded, nor without a result', () => {
    expect(awaitsManualCorrection({ attemptId: 'att-1', status: 'GRADED' }, 'att-1')).toBe(false);
    expect(awaitsManualCorrection(null, 'att-1')).toBe(false);
    expect(awaitsManualCorrection(undefined, 'att-1')).toBe(false);
  });
});

describe('parseAttemptLifeOutcome', () => {
  it('keeps PENDING unconfirmed and preserves metadata', () => {
    const state = parseAttemptLifeOutcome(
      {
        attempt_id: 'att-1',
        status: 'PENDING',
        life_delta: null,
        reason: 'HOLD_IN_FLIGHT',
        result_revision: 1,
        confirmed_at: null,
      },
      { expectedAttemptId: 'att-1', expectedRevision: 1 },
    );

    expect(state).toEqual({
      kind: 'pending',
      attemptId: 'att-1',
      status: 'PENDING',
      pendingReason: null,
      lifeDelta: null,
      reason: 'HOLD_IN_FLIGHT',
      resultRevision: 1,
      confirmedAt: null,
    });
    expect(isLifeOutcomeConfirmed(state)).toBe(false);
    expect(canRetryLifeOutcome(state)).toBe(true);
    expect(lifeOutcomePendingBodyKey(state)).toBe('practicalReview.states.lifePending.body');
  });

  it('parses pending_reason values from Motor AttemptLifeOutcomePendingReason', () => {
    for (const reason of ['AWAITING_MANUAL_CORRECTION', 'RESULTS_HIDDEN', 'NOT_SETTLED'] as const) {
      const state = parseAttemptLifeOutcome({
        attempt_id: 'att-1',
        status: 'PENDING',
        pending_reason: reason,
        life_delta: null,
        result_revision: null,
      });
      expect(state).toMatchObject({
        kind: 'pending',
        status: 'PENDING',
        pendingReason: reason,
      });
      expect(lifeOutcomePendingBodyKey(state)).toBe(
        reason === 'RESULTS_HIDDEN'
          ? 'practicalReview.states.hidden.body'
          : `practicalReview.states.lifePending.reasons.${reason}`,
      );
      expect(lifeOutcomePendingTitleKey(state)).toBe(
        reason === 'RESULTS_HIDDEN'
          ? 'practicalReview.states.hidden.title'
          : 'practicalReview.states.lifePending.title',
      );
      expect(canRetryLifeOutcome(state)).toBe(true);
      expect(lifeOutcomeRetryLabelKey(state)).toBe(
        reason === 'RESULTS_HIDDEN' ? 'attemptResult.refreshResult' : 'common.actions.retry',
      );
    }
  });

  it('confirms CONFIRMED_NO_LOSS with zero delta (e.g. FAILED without hold or rewards_suppressed)', () => {
    const state = parseAttemptLifeOutcome(
      {
        attempt_id: 'att-2',
        status: 'CONFIRMED_NO_LOSS',
        life_delta: 0,
        reason: 'REWARDS_SUPPRESSED',
        result_revision: 2,
        confirmed_at: '2026-04-19T12:00:00Z',
      },
      { expectedAttemptId: 'att-2', expectedRevision: 2 },
    );

    expect(state).toEqual({
      kind: 'confirmed',
      attemptId: 'att-2',
      status: 'CONFIRMED_NO_LOSS',
      outcome: 'no-loss',
      lifeDelta: 0,
      reason: 'REWARDS_SUPPRESSED',
      resultRevision: 2,
      confirmedAt: '2026-04-19T12:00:00Z',
    });
    expect(isLifeOutcomeConfirmed(state)).toBe(true);
    expect(canRetryLifeOutcome(state)).toBe(false);
  });

  it('confirms CONFIRMED_LOSS with negative delta', () => {
    const state = parseAttemptLifeOutcome({
      attempt_id: 'att-3',
      status: 'CONFIRMED_LOSS',
      life_delta: -1,
      reason: 'ATTEMPT_FAILED',
      result_revision: 1,
      confirmed_at: '2026-04-19T12:05:00Z',
    });

    expect(state).toEqual({
      kind: 'confirmed',
      attemptId: 'att-3',
      status: 'CONFIRMED_LOSS',
      outcome: 'loss',
      lifeDelta: -1,
      reason: 'ATTEMPT_FAILED',
      resultRevision: 1,
      confirmedAt: '2026-04-19T12:05:00Z',
    });
    expect(isLifeOutcomeConfirmed(state)).toBe(true);
  });

  it('keeps nullable deltas unknown while accepting either explicit confirmation', () => {
    for (const status of ['CONFIRMED_NO_LOSS', 'CONFIRMED_LOSS'] as const) {
      expect(
        parseAttemptLifeOutcome({ attempt_id: 'att-1', status, life_delta: null }),
      ).toMatchObject({ kind: 'confirmed', status, lifeDelta: null });
    }
  });

  it('accepts snake_case only and rejects camelCase-only payloads', () => {
    expect(
      parseAttemptLifeOutcome({
        attemptId: 'att-1',
        status: 'CONFIRMED_LOSS',
        lifeDelta: -1,
        resultRevision: 3,
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
  });

  it('shows UNVERIFIED (historical closure) as a final result with no lives data', () => {
    expect(parseAttemptLifeOutcome({ attempt_id: 'att-1', status: 'UNVERIFIED' })).toMatchObject({
      kind: 'confirmed',
      attemptId: 'att-1',
      status: 'UNVERIFIED',
      outcome: 'unknown',
      lifeDelta: null,
    });
  });

  it('rejects contradictory delta signs or unknown statuses safely', () => {
    expect(
      parseAttemptLifeOutcome({
        attempt_id: 'att-1',
        status: 'CONFIRMED_NO_LOSS',
        life_delta: -1,
      }),
    ).toEqual({
      kind: 'rejected',
      reason: 'contradictory-delta',
      retryable: false,
    });

    expect(
      parseAttemptLifeOutcome({
        attempt_id: 'att-1',
        status: 'CONFIRMED_LOSS',
        life_delta: 0,
      }),
    ).toEqual({
      kind: 'rejected',
      reason: 'contradictory-delta',
      retryable: false,
    });

    expect(
      parseAttemptLifeOutcome({
        attempt_id: 'att-1',
        status: 'SETTLED_V2',
        life_delta: 0,
      }),
    ).toEqual({
      kind: 'rejected',
      reason: 'unknown-status',
      retryable: false,
    });
  });

  it('flags stale revision when result_revision does not match expected revision', () => {
    const state = parseAttemptLifeOutcome(
      {
        attempt_id: 'att-1',
        status: 'CONFIRMED_LOSS',
        life_delta: -1,
        reason: 'ATTEMPT_FAILED',
        result_revision: 1,
        confirmed_at: '2026-04-19T12:05:00Z',
      },
      { expectedAttemptId: 'att-1', expectedRevision: 2 },
    );

    expect(state).toEqual({
      kind: 'stale-revision',
      attemptId: 'att-1',
      expectedRevision: 2,
      actualRevision: 1,
      retryable: true,
    });
    expect(isLifeOutcomeConfirmed(state)).toBe(false);
    expect(canRetryLifeOutcome(state)).toBe(true);
  });
});

describe('AttemptLifeOutcomeService', () => {
  let service: AttemptLifeOutcomeService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [AttemptLifeOutcomeService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AttemptLifeOutcomeService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    vi.useRealTimers();
  });

  it('polls from PENDING to CONFIRMED_NO_LOSS', async () => {
    const promise = firstValueFrom(service.resolve('att-1', { retryDelaysMs: [0, 200] }));

    const first = httpMock.expectOne('/api/engine-challenge/attempts/att-1/life-outcome');
    expect(first.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    first.flush({
      attempt_id: 'att-1',
      status: 'PENDING',
      life_delta: null,
      reason: null,
      result_revision: 1,
      confirmed_at: null,
    });

    await vi.advanceTimersByTimeAsync(200);

    const second = httpMock.expectOne('/api/engine-challenge/attempts/att-1/life-outcome');
    second.flush({
      attempt_id: 'att-1',
      status: 'CONFIRMED_NO_LOSS',
      life_delta: 0,
      reason: 'NO_HOLD',
      result_revision: 1,
      confirmed_at: '2026-04-19T12:00:00Z',
    });

    const result = await promise;
    expect(result).toEqual({
      kind: 'confirmed',
      attemptId: 'att-1',
      status: 'CONFIRMED_NO_LOSS',
      outcome: 'no-loss',
      lifeDelta: 0,
      reason: 'NO_HOLD',
      resultRevision: 1,
      confirmedAt: '2026-04-19T12:00:00Z',
    });
  });

  it('polls from PENDING to CONFIRMED_LOSS', async () => {
    const promise = firstValueFrom(service.resolve('att-1', { retryDelaysMs: [0, 200] }));

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/life-outcome').flush({
      attempt_id: 'att-1',
      status: 'PENDING',
      life_delta: null,
      reason: null,
      result_revision: 1,
      confirmed_at: null,
    });

    await vi.advanceTimersByTimeAsync(200);

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/life-outcome').flush({
      attempt_id: 'att-1',
      status: 'CONFIRMED_LOSS',
      life_delta: -1,
      reason: 'ATTEMPT_FAILED',
      result_revision: 1,
      confirmed_at: '2026-04-19T12:00:01Z',
    });

    const result = await promise;
    expect(result).toEqual({
      kind: 'confirmed',
      attemptId: 'att-1',
      status: 'CONFIRMED_LOSS',
      outcome: 'loss',
      lifeDelta: -1,
      reason: 'ATTEMPT_FAILED',
      resultRevision: 1,
      confirmedAt: '2026-04-19T12:00:01Z',
    });
  });

  it('returns timeout when all retries remain PENDING without inferring confirmation', async () => {
    const promise = firstValueFrom(service.resolve('att-1', { retryDelaysMs: [0, 100] }));

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/life-outcome').flush({
      attempt_id: 'att-1',
      status: 'PENDING',
      life_delta: null,
      reason: null,
      result_revision: 1,
      confirmed_at: null,
    });

    await vi.advanceTimersByTimeAsync(100);

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/life-outcome').flush({
      attempt_id: 'att-1',
      status: 'PENDING',
      life_delta: null,
      reason: null,
      result_revision: 1,
      confirmed_at: null,
    });

    const result: AttemptLifeOutcomeState = await promise;
    expect(result).toEqual({ kind: 'timeout', retryable: true });
    expect(isLifeOutcomeConfirmed(result)).toBe(false);
  });

  it('maps 404 (undeployed endpoint or unknown historical attempt) and 500 to unconfirmed states', async () => {
    const notFoundPromise = firstValueFrom(service.resolve('att-legacy', { retryDelaysMs: [0] }));
    httpMock
      .expectOne('/api/engine-challenge/attempts/att-legacy/life-outcome')
      .flush('Not found', { status: 404, statusText: 'Not Found' });
    expect(await notFoundPromise).toEqual({
      kind: 'unavailable',
      reason: 'not-found',
      retryable: true,
    });

    const errorPromise = firstValueFrom(service.resolve('att-err', { retryDelaysMs: [0] }));
    httpMock
      .expectOne('/api/engine-challenge/attempts/att-err/life-outcome')
      .flush('Server error', { status: 503, statusText: 'Service Unavailable' });
    expect(await errorPromise).toEqual({
      kind: 'error',
      statusCode: 503,
      retryable: true,
    });

    const conflictPromise = firstValueFrom(service.resolve('att-409', { retryDelaysMs: [0] }));
    httpMock
      .expectOne('/api/engine-challenge/attempts/att-409/life-outcome')
      .flush('Conflict', { status: 409, statusText: 'Conflict' });
    expect(await conflictPromise).toEqual({ kind: 'error', statusCode: 409, retryable: true });
  });

  it('stops polling immediately when pending_reason is AWAITING_MANUAL_CORRECTION or RESULTS_HIDDEN', async () => {
    const promise = firstValueFrom(service.resolve('att-manual', { retryDelaysMs: [0, 200] }));

    httpMock.expectOne('/api/engine-challenge/attempts/att-manual/life-outcome').flush({
      attempt_id: 'att-manual',
      status: 'PENDING',
      pending_reason: 'AWAITING_MANUAL_CORRECTION',
      life_delta: null,
      reason: null,
      result_revision: null,
      confirmed_at: null,
    });

    const result = await promise;
    expect(result).toMatchObject({
      kind: 'pending',
      pendingReason: 'AWAITING_MANUAL_CORRECTION',
    });
  });
});
