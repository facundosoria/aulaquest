import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { TimeoutError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { FIXTURE_COHORT } from '../testing/credit-economy-v2.fixtures';
import type { CreditFundingRequestInput } from './credit-economy-v2.models';
import {
  CreditFundingV2Service,
  isDefinitiveRejection,
  isValidCreditReference,
  isValidFundingAmount,
  isValidTotalAmount,
  parseUsdAmount,
} from './credit-funding-v2.service';

const BASE = '/api/llm/v2/credits/courses/' + FIXTURE_COHORT;
const RESULT = { id: '66666666-6666-4666-8666-666666666666' };
const request: CreditFundingRequestInput = {
  credential: '77777777-7777-4777-8777-777777777777',
  amountUsd: '0.2000',
  evidence: '  Aporte para el práctico 3  ',
};

describe('CreditFundingV2Service', () => {
  let http: HttpTestingController;
  let service: CreditFundingV2Service;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CreditFundingV2Service);
  });
  afterEach(() => http.verify());

  it('validates amounts and references as the contract does', () => {
    expect(isValidFundingAmount('1')).toBe(true);
    expect(isValidFundingAmount('0.0001')).toBe(true);
    expect(isValidFundingAmount('0')).toBe(false);
    expect(isValidFundingAmount('0.00')).toBe(false);
    expect(isValidFundingAmount('1.23456')).toBe(false);
    expect(isValidFundingAmount('-1')).toBe(false);
    expect(isValidFundingAmount('1,5')).toBe(false);
    expect(isValidCreditReference('   ')).toBe(false);
    expect(isValidCreditReference('x'.repeat(200))).toBe(true);
    expect(isValidCreditReference('x'.repeat(201))).toBe(false);
    // A total replaces the current one: zero is a valid total, a negative or inexact one is not.
    expect(isValidTotalAmount('0')).toBe(true);
    expect(isValidTotalAmount('0.0000')).toBe(true);
    expect(isValidTotalAmount('12.5')).toBe(true);
    expect(isValidTotalAmount('-1')).toBe(false);
    expect(isValidTotalAmount('1.23456')).toBe(false);
    expect(isValidTotalAmount('')).toBe(false);
  });

  it('sends a zero institutional total, which the service accepts as a total', () => {
    service
      .contribute(FIXTURE_COHORT, { amountUsd: '0', version: 2, evidence: 'Cierre' })
      .subscribe();
    const req = http.expectOne(BASE + '/funding/admin-contribution');
    expect(req.request.body).toEqual({ amount_usd: '0', version: 2, evidence: 'Cierre' });
    req.flush(RESULT);
  });

  it('sends a funding request in wire keys, with a key, quietly and without identity headers', () => {
    let result: unknown;
    service.request(FIXTURE_COHORT, request).subscribe(value => (result = value));
    const req = http.expectOne(BASE + '/funding/requests');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      credential: request.credential,
      amount_usd: '0.2000',
      evidence: 'Aporte para el práctico 3',
    });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(/^[\da-f-]{36}$/);
    expect(req.request.headers.has('X-User-Id')).toBe(false);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(RESULT);
    expect(result).toEqual(RESULT);
  });

  it('never sends an invalid command', () => {
    const failures: unknown[] = [];
    const record = { error: (error: unknown): number => failures.push(error) };
    service.request(FIXTURE_COHORT, { ...request, amountUsd: '0' }).subscribe(record);
    service.request(FIXTURE_COHORT, { ...request, evidence: ' ' }).subscribe(record);
    service.request('', request).subscribe(record);
    service
      .changeBacking(FIXTURE_COHORT, {
        source: 's',
        state: 'FROZEN',
        credential: request.credential,
        sourceVersion: 1,
        cohortVersion: 1,
        evidence: 'freeze',
      })
      .subscribe(record);
    service
      .activate(FIXTURE_COHORT, {
        checkpointReference: 'c',
        transitionReference: 't',
        compatibilityReference: 'k',
        reason: 'r',
        version: 0,
      })
      .subscribe(record);
    expect(failures).toHaveLength(5);
    http.expectNone(() => true);
  });

  it('keeps the key after a lost answer and uses a new one after a success', () => {
    service.request(FIXTURE_COHORT, request).subscribe({ error: () => undefined });
    const first = http.expectOne(BASE + '/funding/requests');
    const key = first.request.headers.get('Idempotency-Key');
    first.flush({ code: 'credit_store_unavailable' }, { status: 503, statusText: 'Unavailable' });

    service.request(FIXTURE_COHORT, request).subscribe({ error: () => undefined });
    const network = http.expectOne(BASE + '/funding/requests');
    expect(network.request.headers.get('Idempotency-Key')).toBe(key);
    network.error(new ProgressEvent('error'));

    service.request(FIXTURE_COHORT, request).subscribe();
    const retry = http.expectOne(BASE + '/funding/requests');
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    retry.flush(RESULT);

    service.request(FIXTURE_COHORT, request).subscribe();
    const next = http.expectOne(BASE + '/funding/requests');
    expect(next.request.headers.get('Idempotency-Key')).not.toBe(key);
    next.flush(RESULT);
  });

  it('keeps the key after a generic conflict and drops it after a definitive rejection', () => {
    service.request(FIXTURE_COHORT, request).subscribe({ error: () => undefined });
    const first = http.expectOne(BASE + '/funding/requests');
    const key = first.request.headers.get('Idempotency-Key');
    first.flush({ code: 'credit_state_conflict' }, { status: 409, statusText: 'Conflict' });

    service.request(FIXTURE_COHORT, request).subscribe({ error: () => undefined });
    const second = http.expectOne(BASE + '/funding/requests');
    expect(second.request.headers.get('Idempotency-Key')).toBe(key);
    second.flush(
      { code: 'credit_funding_limit_exhausted' },
      { status: 409, statusText: 'Conflict' },
    );

    service.request(FIXTURE_COHORT, request).subscribe({ error: () => undefined });
    const third = http.expectOne(BASE + '/funding/requests');
    expect(third.request.headers.get('Idempotency-Key')).not.toBe(key);
    third.flush({ code: 'credit_request_invalid' }, { status: 400, statusText: 'Bad Request' });
  });

  it('gives a different body a different key', () => {
    service.request(FIXTURE_COHORT, request).subscribe({ error: () => undefined });
    const first = http.expectOne(BASE + '/funding/requests');
    first.flush({}, { status: 503, statusText: 'Unavailable' });
    service.request(FIXTURE_COHORT, { ...request, amountUsd: '0.3000' }).subscribe();
    const other = http.expectOne(BASE + '/funding/requests');
    expect(other.request.headers.get('Idempotency-Key')).not.toBe(
      first.request.headers.get('Idempotency-Key'),
    );
    other.flush(RESULT);
  });

  it('posts every ADMIN command to its own route in wire keys', () => {
    const evidence = 'Resolución 12/2026';
    service.cancel(FIXTURE_COHORT, { source: 's', evidence }).subscribe();
    service.contribute(FIXTURE_COHORT, { amountUsd: '1.5', version: 2, evidence }).subscribe();
    service
      .decide(FIXTURE_COHORT, {
        source: 's',
        approve: true,
        sourceVersion: 1,
        cohortVersion: 2,
        evidence,
      })
      .subscribe();
    service
      .setLimit(FIXTURE_COHORT, {
        kind: 'COHORT',
        subject: FIXTURE_COHORT,
        amountUsd: '10',
        version: 0,
        evidence,
      })
      .subscribe();
    service
      .changeBacking(FIXTURE_COHORT, {
        source: 's',
        state: 'FROZEN',
        sourceVersion: 1,
        cohortVersion: 2,
        evidence,
      })
      .subscribe();
    service
      .substitute(FIXTURE_COHORT, {
        source: 's',
        amountUsd: '0.4',
        sourceVersion: 1,
        cohortVersion: 2,
        evidence,
      })
      .subscribe();
    service.checkpoint(FIXTURE_COHORT, { reference: ' checkpoint-1 ' }).subscribe();
    service
      .activate(FIXTURE_COHORT, {
        checkpointReference: 'checkpoint-1',
        transitionReference: 'transition-1',
        compatibilityReference: 'compat-1',
        reason: 'Piloto aprobado',
        version: 3,
      })
      .subscribe();
    const bodies = Object.fromEntries(
      http
        .match(() => true)
        .map(req => {
          expect(req.request.headers.get('Idempotency-Key')).toMatch(/^[\da-f-]{36}$/);
          req.flush(RESULT);
          return [req.request.url.slice(BASE.length), req.request.body];
        }),
    );
    expect(bodies['/funding/cancellations']).toEqual({ source: 's', evidence });
    expect(bodies['/funding/admin-contribution']).toEqual({
      amount_usd: '1.5',
      version: 2,
      evidence,
    });
    expect(bodies['/funding/decisions']).toEqual({
      source: 's',
      approve: true,
      source_version: 1,
      cohort_version: 2,
      evidence,
    });
    expect(bodies['/funding/limits']).toMatchObject({
      kind: 'COHORT',
      amount_usd: '10',
      version: 0,
    });
    expect(bodies['/funding/backing']).toMatchObject({ state: 'FROZEN', source_version: 1 });
    expect(bodies['/funding/backing']).not.toHaveProperty('credential');
    expect(bodies['/funding/substitutions']).toMatchObject({
      amount_usd: '0.4',
      cohort_version: 2,
    });
    expect(bodies['/economy/checkpoint']).toEqual({ reference: 'checkpoint-1' });
    expect(bodies['/economy/activation']).toEqual({
      checkpoint_reference: 'checkpoint-1',
      transition_reference: 'transition-1',
      compatibility_reference: 'compat-1',
      reason: 'Piloto aprobado',
      version: 3,
    });
  });

  it('treats only proven refusals as definitive', () => {
    const error = (status: number, code?: string): HttpErrorResponse =>
      new HttpErrorResponse({ status, error: code ? { code } : null });
    expect(isDefinitiveRejection(error(0))).toBe(false);
    expect(isDefinitiveRejection(error(503))).toBe(false);
    expect(isDefinitiveRejection(new TimeoutError())).toBe(false);
    expect(isDefinitiveRejection(error(409, 'credit_state_conflict'))).toBe(false);
    expect(isDefinitiveRejection(error(409, 'credit_funding_credential_unavailable'))).toBe(true);
    expect(isDefinitiveRejection(error(409, 'credit_funding_limits_required'))).toBe(true);
    expect(isDefinitiveRejection(error(403))).toBe(true);
    expect(isDefinitiveRejection(error(422))).toBe(true);
    expect(isDefinitiveRejection(error(429))).toBe(true);
    // A request timeout may follow an applied command: its key stays for the retry.
    expect(isDefinitiveRejection(error(408))).toBe(false);
  });

  it('reads a typed amount with either decimal mark, and refuses what reads like thousands', () => {
    expect(parseUsdAmount('12,5', false)).toBe('12.5');
    expect(parseUsdAmount(' 12.50 ', false)).toBe('12.50');
    expect(parseUsdAmount('10', false)).toBe('10');
    expect(parseUsdAmount('0,125', false)).toBe('0.125');
    expect(parseUsdAmount('1250,125', false)).toBe('1250.125');
    // Short integer and three decimals: a thousands group or a decimal? Never guessed.
    expect(parseUsdAmount('1.500', false)).toBeNull();
    expect(parseUsdAmount('1,500', false)).toBeNull();
    // Where the dot is the decimal mark, only the comma reads as a thousands group.
    expect(parseUsdAmount('1.500', true)).toBe('1.500');
    expect(parseUsdAmount('1,500', true)).toBeNull();
    expect(parseUsdAmount('1.23456', false)).toBeNull();
    expect(parseUsdAmount('1e3', false)).toBeNull();
    expect(parseUsdAmount('', false)).toBeNull();
  });
});
