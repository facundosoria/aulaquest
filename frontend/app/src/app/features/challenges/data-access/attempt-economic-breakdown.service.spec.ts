import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_CASE_CONVERSION } from '../../../core/interceptors/case-converter.interceptor';
import { parseAttemptEconomicBreakdown } from './attempt-economic-breakdown.models';
import { AttemptEconomicBreakdownService } from './attempt-economic-breakdown.service';

describe('parseAttemptEconomicBreakdown', () => {
  it('parses a full ACCOUNTING payload in snake_case', () => {
    const state = parseAttemptEconomicBreakdown(
      {
        attempt_id: 'att-1',
        source: 'ACCOUNTING',
        result_revision: 1,
        settlement_status: 'SETTLED',
        reversed: false,
        lives: { status: 'CONFIRMED', net_life_delta: -1, life_reason: 'LIFE_DEDUCTED' },
        coins: { status: 'CONFIRMED', net_amount: 12.5 },
        items: {
          status: 'CONFIRMED',
          summary: [
            {
              item_instance_id: 'item-1',
              item_name: 'Escudo',
              item_type: 'SHIELD',
              item_effect: 'ABSORB_FAILURE',
              icon_shape: 1,
              icon_variant: 'gold',
              net_charges_spent: 1,
              remaining_uses_after: 1,
              max_charges: 2,
            },
          ],
          entries: [
            {
              sequence: 1,
              occurred_at: '2026-11-12T19:00:00Z',
              item_instance_id: 'item-1',
              transition_type: 'RESOLVED',
              charge_spent: true,
              remaining_uses_after: 1,
              max_charges: 2,
            },
          ],
        },
        account_now: {
          observed_at: '2026-11-12T20:00:00Z',
          current_lives: 2,
          reserved_lives: 0,
          max_lives: null,
          total_balance: 120,
        },
      },
      { expectedAttemptId: 'att-1', expectedRevision: 1 },
    );

    expect(state).toMatchObject({
      kind: 'parsed',
      breakdown: {
        attemptId: 'att-1',
        source: 'ACCOUNTING',
        resultRevision: 1,
        settlementStatus: 'SETTLED',
        reversed: false,
        lives: { status: 'CONFIRMED', netLifeDelta: -1, lifeReason: 'LIFE_DEDUCTED' },
        coins: { status: 'CONFIRMED', netAmount: 12.5 },
        items: {
          status: 'CONFIRMED',
          summary: [
            {
              itemInstanceId: 'item-1',
              itemName: 'Escudo',
              netChargesSpent: 1,
              remainingUsesAfter: 1,
              maxCharges: 2,
            },
          ],
        },
        accountNow: {
          currentLives: 2,
          maxLives: null,
          totalBalance: 120,
        },
      },
    });
  });

  it('rejects unknown source or unknown block status', () => {
    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'MAGIC',
        reversed: false,
      }),
    ).toEqual({ kind: 'rejected', reason: 'unknown-status', retryable: false });

    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'ACCOUNTING',
        reversed: false,
        lives: { status: 'MAYBE', net_life_delta: null, life_reason: null },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'PENDING', summary: null, entries: null },
      }),
    ).toEqual({ kind: 'rejected', reason: 'unknown-status', retryable: false });
  });

  it('rejects camelCase-only payloads (snake_case only)', () => {
    expect(
      parseAttemptEconomicBreakdown({
        attemptId: 'att-1',
        source: 'ACCOUNTING',
        reversed: false,
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
  });

  it('rejects missing attempt_id and non-boolean reversed, while preserving nullable reversed for non-ACCOUNTING sources', () => {
    expect(
      parseAttemptEconomicBreakdown(
        {
          source: 'DISABLED',
          result_revision: null,
          settlement_status: null,
          reversed: null,
          lives: null,
          coins: null,
          items: null,
          account_now: null,
        },
        { expectedAttemptId: 'att-1' },
      ),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });

    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'ACCOUNTING',
        reversed: 'yes',
        lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'PENDING', summary: null, entries: null },
        account_now: null,
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });

    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'DISABLED',
        result_revision: null,
        settlement_status: null,
        reversed: true,
        lives: null,
        coins: null,
        items: null,
        account_now: null,
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
  });

  it('rejects CONFIRMED blocks with missing/null values or missing items arrays', () => {
    const base = {
      attempt_id: 'att-1',
      source: 'ACCOUNTING',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
      coins: { status: 'CONFIRMED', net_amount: 0 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: null,
    };

    expect(
      parseAttemptEconomicBreakdown({
        ...base,
        lives: { status: 'CONFIRMED', net_life_delta: null, life_reason: null },
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });

    expect(
      parseAttemptEconomicBreakdown({
        ...base,
        coins: { status: 'CONFIRMED', net_amount: null },
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });

    expect(
      parseAttemptEconomicBreakdown({
        ...base,
        items: { status: 'CONFIRMED', summary: null, entries: [] },
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });

    expect(
      parseAttemptEconomicBreakdown({
        ...base,
        items: { status: 'CONFIRMED', summary: [], entries: null },
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
  });

  it('enforces exact Motor payloads and source-dependent block/null rules', () => {
    for (const source of ['DISABLED', 'UNAVAILABLE', 'MISMATCH'] as const) {
      expect(
        parseAttemptEconomicBreakdown({
          attempt_id: 'att-1',
          source,
          result_revision: source === 'DISABLED' ? null : 1,
          settlement_status: null,
          reversed: null,
          lives: null,
          coins: null,
          items: null,
          account_now: null,
        }),
      ).toMatchObject({ kind: 'parsed', breakdown: { source, reversed: null } });

      expect(
        parseAttemptEconomicBreakdown({
          attempt_id: 'att-1',
          source,
          reversed: null,
          lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
          coins: null,
          items: null,
          account_now: null,
        }),
      ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
    }

    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'PENDING_CLOSURE',
        result_revision: null,
        settlement_status: null,
        reversed: null,
        lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'PENDING', summary: null, entries: null },
        account_now: null,
      }),
    ).toMatchObject({ kind: 'parsed', breakdown: { source: 'PENDING_CLOSURE', reversed: null } });

    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'PENDING_CLOSURE',
        reversed: null,
        lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'PENDING', summary: null, entries: null },
        account_now: null,
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
  });

  it('rejects non-null values inside PENDING or UNKNOWN blocks', () => {
    expect(
      parseAttemptEconomicBreakdown({
        attempt_id: 'att-1',
        source: 'ACCOUNTING',
        reversed: false,
        lives: { status: 'UNKNOWN', net_life_delta: 0, life_reason: null },
        coins: { status: 'PENDING', net_amount: null },
        items: { status: 'UNKNOWN', summary: null, entries: null },
        account_now: null,
      }),
    ).toEqual({ kind: 'rejected', reason: 'invalid-payload', retryable: false });
  });
});

describe('AttemptEconomicBreakdownService', () => {
  let service: AttemptEconomicBreakdownService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [AttemptEconomicBreakdownService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(AttemptEconomicBreakdownService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    vi.useRealTimers();
  });

  it('polls when a block is PENDING until all blocks settle', async () => {
    const promise = firstValueFrom(service.resolve('att-1', { retryDelaysMs: [0, 200] }));

    const first = httpMock.expectOne('/api/engine-challenge/attempts/att-1/economic-breakdown');
    expect(first.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    first.flush({
      attempt_id: 'att-1',
      source: 'ACCOUNTING',
      result_revision: 1,
      settlement_status: 'PENDING',
      reversed: false,
      lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
      coins: { status: 'CONFIRMED', net_amount: 10 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: null,
    });

    await vi.advanceTimersByTimeAsync(200);

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/economic-breakdown').flush({
      attempt_id: 'att-1',
      source: 'ACCOUNTING',
      result_revision: 1,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
      coins: { status: 'CONFIRMED', net_amount: 10 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: {
        observed_at: '2026-11-12T20:00:00Z',
        current_lives: 3,
        reserved_lives: 0,
        max_lives: 3,
        total_balance: 50,
      },
    });

    const result = await promise;
    expect(result).toMatchObject({
      kind: 'parsed',
      breakdown: {
        source: 'ACCOUNTING',
        lives: { status: 'CONFIRMED', netLifeDelta: 0 },
        coins: { status: 'CONFIRMED', netAmount: 10 },
      },
    });
  });

  it('returns timeout with lastBreakdown when retries remain PENDING', async () => {
    const promise = firstValueFrom(service.resolve('att-1', { retryDelaysMs: [0, 100] }));

    const pendingDto = {
      attempt_id: 'att-1',
      source: 'PENDING_CLOSURE',
      result_revision: null,
      settlement_status: null,
      reversed: null,
      lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
      coins: { status: 'PENDING', net_amount: null },
      items: { status: 'PENDING', summary: null, entries: null },
      account_now: null,
    };

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/economic-breakdown').flush(pendingDto);
    await vi.advanceTimersByTimeAsync(100);
    httpMock.expectOne('/api/engine-challenge/attempts/att-1/economic-breakdown').flush(pendingDto);

    const result = await promise;
    expect(result).toMatchObject({
      kind: 'timeout',
      lastBreakdown: { source: 'PENDING_CLOSURE', reversed: null },
      retryable: true,
    });
  });

  it('polls PENDING_CLOSURE until ACCOUNTING settles', async () => {
    const promise = firstValueFrom(service.resolve('att-1', { retryDelaysMs: [0, 150] }));

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/economic-breakdown').flush({
      attempt_id: 'att-1',
      source: 'PENDING_CLOSURE',
      result_revision: null,
      settlement_status: null,
      reversed: null,
      lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
      coins: { status: 'PENDING', net_amount: null },
      items: { status: 'PENDING', summary: null, entries: null },
      account_now: null,
    });

    await vi.advanceTimersByTimeAsync(150);

    httpMock.expectOne('/api/engine-challenge/attempts/att-1/economic-breakdown').flush({
      attempt_id: 'att-1',
      source: 'ACCOUNTING',
      result_revision: 1,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: 'PASSED' },
      coins: { status: 'CONFIRMED', net_amount: 10 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: null,
    });

    const result = await promise;
    expect(result).toMatchObject({
      kind: 'parsed',
      breakdown: { source: 'ACCOUNTING', reversed: false },
    });
  });

  it('retains historical UNKNOWN and NOT_SETTLED ACCOUNTING payloads when result_revision is null despite expectedRevision, while flagging non-null mismatch as stale', async () => {
    const unknownState = parseAttemptEconomicBreakdown(
      {
        attempt_id: 'att-hist',
        source: 'ACCOUNTING',
        result_revision: null,
        settlement_status: 'SETTLED',
        reversed: false,
        lives: { status: 'UNKNOWN', net_life_delta: null, life_reason: null },
        coins: { status: 'UNKNOWN', net_amount: null },
        items: { status: 'UNKNOWN', summary: null, entries: null },
        account_now: null,
      },
      { expectedAttemptId: 'att-hist', expectedRevision: 2 },
    );
    expect(unknownState).toMatchObject({
      kind: 'parsed',
      breakdown: {
        source: 'ACCOUNTING',
        resultRevision: null,
        lives: { status: 'UNKNOWN' },
        coins: { status: 'UNKNOWN' },
        items: { status: 'UNKNOWN' },
      },
    });

    const staleState = parseAttemptEconomicBreakdown(
      {
        attempt_id: 'att-hist',
        source: 'ACCOUNTING',
        result_revision: 1,
        settlement_status: 'SETTLED',
        reversed: false,
        lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
        coins: { status: 'CONFIRMED', net_amount: 0 },
        items: { status: 'CONFIRMED', summary: [], entries: [] },
        account_now: null,
      },
      { expectedAttemptId: 'att-hist', expectedRevision: 2 },
    );
    expect(staleState).toEqual({
      kind: 'stale-revision',
      attemptId: 'att-hist',
      expectedRevision: 2,
      actualRevision: 1,
      retryable: true,
    });

    const promise = firstValueFrom(
      service.resolve('att-not-settled', { expectedRevision: 2, retryDelaysMs: [0, 100] }),
    );
    httpMock.expectOne('/api/engine-challenge/attempts/att-not-settled/economic-breakdown').flush({
      attempt_id: 'att-not-settled',
      source: 'ACCOUNTING',
      result_revision: null,
      settlement_status: 'NOT_SETTLED',
      reversed: null,
      lives: { status: 'PENDING', net_life_delta: null, life_reason: null },
      coins: { status: 'PENDING', net_amount: null },
      items: { status: 'PENDING', summary: null, entries: null },
      account_now: null,
    });
    await vi.advanceTimersByTimeAsync(100);
    httpMock.expectOne('/api/engine-challenge/attempts/att-not-settled/economic-breakdown').flush({
      attempt_id: 'att-not-settled',
      source: 'ACCOUNTING',
      result_revision: 2,
      settlement_status: 'SETTLED',
      reversed: false,
      lives: { status: 'CONFIRMED', net_life_delta: 0, life_reason: null },
      coins: { status: 'CONFIRMED', net_amount: 10 },
      items: { status: 'CONFIRMED', summary: [], entries: [] },
      account_now: null,
    });
    expect(await promise).toMatchObject({
      kind: 'parsed',
      breakdown: { resultRevision: 2, coins: { status: 'CONFIRMED', netAmount: 10 } },
    });
  });

  it('maps 404 to unavailable not-found', async () => {
    const promise = firstValueFrom(service.resolve('att-404', { retryDelaysMs: [0] }));
    httpMock
      .expectOne('/api/engine-challenge/attempts/att-404/economic-breakdown')
      .flush('Not found', { status: 404, statusText: 'Not Found' });
    expect(await promise).toEqual({
      kind: 'unavailable',
      reason: 'not-found',
      retryable: true,
    });
  });
});
