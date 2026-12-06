import { HttpErrorResponse } from '@angular/common/http';

import { TimeoutError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import {
  MANAGED_FROZEN_AND_RESERVED_POSITION,
  MANAGED_FROZEN_POSITION,
  MANAGED_SUBSTITUTED_POSITION,
  MANAGED_WITHDRAWN_POSITION,
  MODELESS_POSITION,
  TRACKING_POSITION,
  READY_ACTIVATION,
} from '../testing/credit-economy-v2.fixtures';
import {
  activationReady,
  creditCommandFailure,
  creditEconomyAbsent,
  creditEconomyAccess,
  creditEconomyLabelKey,
  creditEconomyRetryable,
  creditEconomyMode,
  creditProvenanceGroups,
  creditPurchaseState,
  studentCreditView,
} from './credit-economy-presentation';
import type { CreditActivationDiagnosis, StudentCreditPosition } from './credit-economy-v2.models';

/** The wire payload as the screens receive it, after the global camelCase interceptor. */
function camel<T>(wire: unknown): T {
  return transformKeys(wire, snakeToCamel) as T;
}

function failure(status: number, code?: string): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: code ? { code, status } : null });
}

describe('credit economy presentation', () => {
  it('only accepts the modes the contract names', () => {
    expect(creditEconomyMode('TRACKING')).toBe('TRACKING');
    expect(creditEconomyMode('MANAGED')).toBe('MANAGED');
    expect(creditEconomyMode('managed')).toBeNull();
    expect(creditEconomyMode('HYBRID')).toBeNull();
    expect(creditEconomyMode(undefined)).toBeNull();
  });

  it('keeps the V1 balance for a TRACKING cohort', () => {
    expect(studentCreditView(camel<StudentCreditPosition>(TRACKING_POSITION))).toEqual({
      view: 'V1',
    });
  });

  it('enables no V2 balance without a mode or without a position', () => {
    expect(studentCreditView(camel<StudentCreditPosition>(MODELESS_POSITION))).toEqual({
      view: 'UNKNOWN',
    });
    expect(studentCreditView(undefined)).toEqual({ view: 'UNKNOWN' });
    expect(
      studentCreditView({ ...camel<StudentCreditPosition>(TRACKING_POSITION), mode: 'FUTURE' }),
    ).toEqual({
      view: 'UNKNOWN',
    });
  });

  it('shows 20,000 spendable and 80,000 frozen out of 100,000 historical credits', () => {
    const view = studentCreditView(camel<StudentCreditPosition>(MANAGED_FROZEN_POSITION));
    expect(view).toMatchObject({
      view: 'MANAGED',
      accounting: '100000.000',
      spendable: '20000.000',
      frozenUnreserved: '80000.000',
      reserved: '0.000',
    });
  });

  it('keeps 20,000 spendable and 40,000 free frozen after the purchased 40,000 are withdrawn', () => {
    const position = camel<StudentCreditPosition>(MANAGED_WITHDRAWN_POSITION);
    expect(studentCreditView(position)).toMatchObject({
      spendable: '20000.000',
      frozenUnreserved: '40000.000',
    });
    const [purchase] = position.purchases ?? [];
    expect(creditPurchaseState(purchase)).toBe('WITHDRAWN');
    expect(purchase).toMatchObject({
      delivered: '40000.000',
      withdrawn: '40000.000',
      remaining: '0.000',
    });
  });

  it('shows 60,000 spendable after the substitution and never brings the withdrawn 40,000 back', () => {
    const position = camel<StudentCreditPosition>(MANAGED_SUBSTITUTED_POSITION);
    expect(studentCreditView(position)).toMatchObject({
      spendable: '60000.000',
      frozenUnreserved: '0.000',
    });
    expect(creditPurchaseState(position.purchases![0])).toBe('WITHDRAWN');
    const acquisitions = creditProvenanceGroups(position.breakdown).map(
      group => group.acquisitionKey,
    );
    expect(acquisitions).not.toContain('aiCredits.economy.acquisition.DIRECT_PURCHASE');
  });

  it('shows a frozen and reserved lot without counting it twice', () => {
    const view = studentCreditView(
      camel<StudentCreditPosition>(MANAGED_FROZEN_AND_RESERVED_POSITION),
    );
    expect(view).toMatchObject({ reserved: '5000.000', frozenUnreserved: '35000.000' });
    const [, frozen] = creditProvenanceGroups(
      camel<StudentCreditPosition>(MANAGED_FROZEN_AND_RESERVED_POSITION).breakdown,
    );
    expect(frozen.rows[0]).toMatchObject({
      reserved: '5000.000',
      frozenUnreserved: '35000.000',
      restricted: true,
    });
  });

  it('reads a missing or unreadable spendable as not available, never as zero', () => {
    const position = camel<StudentCreditPosition>(MANAGED_FROZEN_POSITION);
    const broken = {
      ...position,
      balance: { ...position.balance, usable: undefined as unknown as string },
    };
    expect(studentCreditView(broken)).toMatchObject({ view: 'MANAGED', spendable: null });
    const text = { ...position, balance: { ...position.balance, usable: 'n/a' } };
    expect(studentCreditView(text)).toMatchObject({ spendable: null });
  });

  it('groups the provenance by funding and acquisition without summing rows', () => {
    const groups = creditProvenanceGroups(
      camel<StudentCreditPosition>(MANAGED_FROZEN_POSITION).breakdown,
    );
    expect(groups.map(group => [group.fundingKey, group.acquisitionKey])).toEqual([
      ['aiCredits.economy.funding.ADMIN', 'aiCredits.economy.acquisition.FREE'],
      ['aiCredits.economy.funding.TEACHER', 'aiCredits.economy.acquisition.FREE'],
      ['aiCredits.economy.funding.TEACHER', 'aiCredits.economy.acquisition.DIRECT_PURCHASE'],
    ]);
    expect(groups[1].rows[0]).toMatchObject({
      backingKey: 'aiCredits.economy.backing.FROZEN',
      reasonKey: 'aiCredits.economy.reason.BACKING_INVALID',
      restrictedAt: '2026-11-10T12:00:00Z',
    });
    expect(creditProvenanceGroups(undefined)).toEqual([]);
  });

  it('gives unknown wire values a safe label', () => {
    expect(creditEconomyLabelKey('funding', 'MARKET_FUTURE')).toBe(
      'aiCredits.economy.funding.unknown',
    );
    expect(creditEconomyLabelKey('reason', null)).toBe('aiCredits.economy.reason.unknown');
    expect(creditEconomyLabelKey('approval', 'PENDING')).toBe('aiCredits.economy.approval.PENDING');
  });

  it('names every purchase disposition without deciding refunds', () => {
    const base = { orderId: 'o', delivered: '1.000', withdrawn: '0.000', remaining: '1.000' };
    expect(creditPurchaseState({ ...base, disposition: null })).toBe('DELIVERED');
    expect(creditPurchaseState({ ...base, disposition: 'CLOSED_UNDELIVERED' })).toBe('CLOSED');
    expect(creditPurchaseState({ ...base, disposition: 'SOMETHING_NEW' })).toBe('UNKNOWN');
  });

  it('allows activation only from TRACKING with every precondition met', () => {
    const ready = camel<CreditActivationDiagnosis>(READY_ACTIVATION);
    expect(activationReady(ready)).toBe(true);
    for (const flag of ['reconciled', 'backed', 'drained', 'configured'] as const)
      expect(activationReady({ ...ready, [flag]: false })).toBe(false);
    expect(activationReady({ ...ready, mode: 'MANAGED' })).toBe(false);
    expect(activationReady(undefined)).toBe(false);
  });

  it('maps each command failure to what the screen must do next', () => {
    expect(creditCommandFailure(failure(400))).toBe('validation');
    expect(creditCommandFailure(failure(422))).toBe('validation');
    expect(creditCommandFailure(failure(401))).toBe('forbidden');
    expect(creditCommandFailure(failure(403))).toBe('forbidden');
    expect(creditCommandFailure(failure(404, 'credit_resource_not_found'))).toBe('unavailable');
    expect(creditCommandFailure(failure(409, 'credit_funding_credential_unavailable'))).toBe(
      'credential',
    );
    expect(creditCommandFailure(failure(409, 'credit_funding_limits_required'))).toBe(
      'limitsRequired',
    );
    expect(creditCommandFailure(failure(409, 'credit_funding_limit_exhausted'))).toBe(
      'limitExhausted',
    );
    expect(creditCommandFailure(failure(409, 'credit_state_conflict'))).toBe('conflict');
    expect(creditCommandFailure(failure(503, 'credit_store_unavailable'))).toBe('unknownOutcome');
    expect(creditCommandFailure(failure(0))).toBe('unknownOutcome');
    expect(creditCommandFailure(new TimeoutError())).toBe('unknownOutcome');
  });

  it('tells a rate limit apart from bad data, and a request timeout from a refusal', () => {
    expect(creditCommandFailure(failure(429, 'rate_limited'))).toBe('rateLimited');
    // Nothing says whether a timed-out request was applied: the outcome is unknown.
    expect(creditCommandFailure(failure(408))).toBe('unknownOutcome');
    expect(creditCommandFailure(failure(413))).toBe('validation');
  });

  it('tells V2 off, a cohort without economy, a lost session, a denial and a failure apart', () => {
    expect(creditEconomyAccess(undefined)).toBeNull();
    expect(creditEconomyAccess(failure(404, 'ROUTE_NOT_FOUND'))).toBe('disabled');
    // A 404 with another code or none (a proxy or a gateway) is no proof that V2 is off.
    expect(creditEconomyAccess(failure(404))).toBe('failed');
    expect(creditEconomyAccess(failure(404, 'not_found'))).toBe('failed');
    expect(creditEconomyAccess(failure(501))).toBe('disabled');
    expect(creditEconomyAccess(failure(404, 'credit_resource_not_found'))).toBe('missing');
    expect(creditEconomyAccess(failure(401))).toBe('unauthenticated');
    expect(creditEconomyAccess(failure(403, 'credit_permission_denied'))).toBe('forbidden');
    for (const status of [0, 409, 429, 500, 503])
      expect(creditEconomyAccess(failure(status))).toBe('failed');
  });

  it('treats only V2 off or a cohort without economy as absent; a denial is never absence', () => {
    expect(creditEconomyAbsent(failure(404, 'ROUTE_NOT_FOUND'))).toBe(true);
    expect(creditEconomyAbsent(failure(404, 'credit_resource_not_found'))).toBe(true);
    expect(creditEconomyAbsent(failure(501))).toBe(true);
    for (const status of [401, 403, 0, 500])
      expect(creditEconomyAbsent(failure(status))).toBe(false);
    expect(creditEconomyAbsent(undefined)).toBe(false);
    expect(creditEconomyRetryable(failure(503))).toBe(true);
    expect(creditEconomyRetryable(failure(403))).toBe(false);
  });
});
