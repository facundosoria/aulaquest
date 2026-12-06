import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import en from '../../../../assets/i18n/en.json';
import es from '../../../../assets/i18n/es.json';
import pt from '../../../../assets/i18n/pt.json';
import { errorCode, errorStatus } from '../../../core/http/user-error-message';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { FIXTURE_COHORT } from '../testing/credit-economy-v2.fixtures';
import { marketCredits } from './credit-distribution';
import { CreditEconomyV2Service } from './credit-economy-v2.service';

const POOLS = `/api/llm/v2/credits/courses/${FIXTURE_COHORT}/market/pools`;
const POOL_ID = '11111111-2222-4333-8444-555555555555';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

/** A pool as `MarketPoolDetail` sends it on the wire. */
const WIRE_POOL = {
  capacity_pool_id: POOL_ID,
  offer_id: '123',
  kind: 'DIRECT',
  state: 'OPEN',
  version: 4,
  credits_policy: 'CREDITS_V1',
  package_credits: 5000,
  allocated_credits: 225000,
  available_credits: 200000,
  reserved_credits: 25000,
  restricted_credits: 0,
  delivered_credits: 25000,
  packages_available: 40,
  replenishable: true,
};

/** Codes of the Market pool catalog that a screen shows from `errors.byCode`. */
const POOL_CODES = [
  'capacity_pool_not_found',
  'capacity_pool_closed',
  'capacity_pool_version_conflict',
  'offer_mismatch',
  'package_not_configured',
  'package_mismatch',
  'idempotency_conflict',
  'insufficient_cohort_capacity',
  'cohort_capacity_restricted',
] as const;

describe('CreditEconomyV2Service Market pool commands (LF7)', () => {
  let http: HttpTestingController;
  let service: CreditEconomyV2Service;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CreditEconomyV2Service);
  });
  afterEach(() => http.verify());

  it('provisions a pool with the snake_case body, a fresh key per call and no toast', () => {
    const answers: unknown[] = [];
    service.provisionMarketPool(FIXTURE_COHORT, '123', 5000, 40).subscribe(v => answers.push(v));
    service.provisionMarketPool(FIXTURE_COHORT, '123', 5000, 40).subscribe();

    const [first, second] = http.match(POOLS);
    expect(first.request.method).toBe('POST');
    expect(first.request.body).toEqual({ offer_id: '123', package_credits: 5000, packages: 40 });
    expect(first.request.headers.get('Idempotency-Key')).toMatch(UUID);
    expect(second.request.headers.get('Idempotency-Key')).not.toBe(
      first.request.headers.get('Idempotency-Key'),
    );
    expect(first.request.headers.has('X-User-Id')).toBe(false);
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    first.flush({
      capacity_pool_id: POOL_ID,
      offer_id: '123',
      state: 'OPEN',
      package_credits: 5000,
      packages_available: 40,
    });
    second.flush({});
    expect(answers).toEqual([
      {
        capacityPoolId: POOL_ID,
        offerId: '123',
        state: 'OPEN',
        packageCredits: 5000,
        packagesAvailable: 40,
      },
    ]);
  });

  it('reuses the key a retry passes, so a lost answer never reserves twice', () => {
    service.provisionMarketPool(FIXTURE_COHORT, '123', 5000, 40, 'retry-key').subscribe();
    const req = http.expectOne(POOLS);
    expect(req.request.headers.get('Idempotency-Key')).toBe('retry-key');
    req.flush({});
  });

  it('replenishes the same pool with a delta, the read version and its own key', () => {
    let answer: { resultingVersion: number; pool: { version: number } } | undefined;
    service
      .replenishMarketPool(FIXTURE_COHORT, POOL_ID, '123', 10, 4)
      .subscribe(value => (answer = value));

    const req = http.expectOne(`${POOLS}/${POOL_ID}/replenishments`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      offer_id: '123',
      additional_packages: 10,
      expected_version: 4,
    });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(UUID);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      replenishment_id: '99999999-2222-4333-8444-555555555555',
      capacity_pool_id: POOL_ID,
      offer_id: '123',
      added_packages: 10,
      added_credits: 50000,
      package_credits: 5000,
      resulting_version: 5,
      pool: { ...WIRE_POOL, version: 5, allocated_credits: 275000 },
    });
    expect(answer?.resultingVersion).toBe(5);
    expect(answer?.pool.version).toBe(5);
  });

  it('keeps the key of a replenishment retry and encodes the pool id', () => {
    service.replenishMarketPool(FIXTURE_COHORT, 'a/b', '123', 1, 1, 'same-key').subscribe();
    const req = http.expectOne(`${POOLS}/a%2Fb/replenishments`);
    expect(req.request.headers.get('Idempotency-Key')).toBe('same-key');
    req.flush({});
  });

  it('lists the pools of the cohort quietly, with the contract maximum by default', () => {
    let total: number | undefined;
    service.marketPools(FIXTURE_COHORT).subscribe(page => (total = page.total));
    const req = http.expectOne(r => r.url === POOLS);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('limit')).toBe('200');
    expect(req.request.params.get('offset')).toBe('0');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ items: [WIRE_POOL], total: 1, limit: 200, offset: 0 });
    expect(total).toBe(1);

    service.marketPools(FIXTURE_COHORT, 200, 50).subscribe();
    const next = http.expectOne(r => r.url === POOLS);
    expect(next.request.params.get('offset')).toBe('200');
    expect(next.request.params.get('limit')).toBe('50');
    next.flush({ items: [], total: 1, limit: 50, offset: 200 });
  });

  it.each([
    [400, 'invalid_request'],
    [403, 'credit_permission_denied'],
    [404, 'capacity_pool_not_found'],
    [409, 'capacity_pool_version_conflict'],
    [409, 'insufficient_cohort_capacity'],
    [503, 'credit_store_unavailable'],
  ])('hands a %s %s to the caller with its status and code', (status, code) => {
    let failure: unknown;
    service
      .replenishMarketPool(FIXTURE_COHORT, POOL_ID, '123', 1, 4)
      .subscribe({ error: (error: unknown) => (failure = error) });
    http
      .expectOne(`${POOLS}/${POOL_ID}/replenishments`)
      .flush({ code, status, detail: 'internal detail' }, { status, statusText: 'x' });
    expect(failure).toBeInstanceOf(HttpErrorResponse);
    expect(errorStatus(failure)).toBe(status);
    expect(errorCode(failure)).toBe(code);
  });

  /** Lets the resource loader run between two flushes. */
  async function settle(): Promise<void> {
    for (let i = 0; i < 5; i++) {
      await Promise.resolve();
      TestBed.inject(ApplicationRef).tick();
    }
  }

  it('reads every pool, page after page, so Market counts all of them and not the 12 on display', async () => {
    const all = TestBed.runInInjectionContext(() =>
      service.allMarketPoolsResource(() => ({ cohortId: FIXTURE_COHORT })),
    );
    await settle();
    const pool = (index: number, state = 'OPEN'): Record<string, unknown> => ({
      ...WIRE_POOL,
      capacity_pool_id: `${index}`,
      state,
      allocated_credits: 1000,
    });
    const first = http.expectOne(r => r.url === POOLS);
    expect(first.request.params.get('offset')).toBe('0');
    expect(first.request.params.get('limit')).toBe('200');
    first.flush({
      items: Array.from({ length: 200 }, (_, i) => pool(i)),
      total: 230,
      limit: 200,
      offset: 0,
    });
    await settle();
    const second = http.expectOne(r => r.url === POOLS);
    expect(second.request.params.get('offset')).toBe('200');
    second.flush({
      items: Array.from({ length: 30 }, (_, i) => pool(200 + i, i < 10 ? 'CLOSED' : 'OPEN')),
      total: 230,
      limit: 200,
      offset: 200,
    });
    await settle();
    expect(all.value()).toHaveLength(230);
    expect(marketCredits(all.value() ?? [])).toBe('220000');
  });

  it('reads no pools where Market cannot sell, and fails on any other error', async () => {
    const scope = { cohortId: FIXTURE_COHORT };
    const closed = TestBed.runInInjectionContext(() => service.allMarketPoolsResource(() => scope));
    await settle();
    http
      .expectOne(r => r.url === POOLS)
      .flush({ code: 'ROUTE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await settle();
    expect(closed.value()).toEqual([]);

    const failing = TestBed.runInInjectionContext(() =>
      service.allMarketPoolsResource(() => scope),
    );
    await settle();
    http
      .expectOne(r => r.url === POOLS)
      .flush({ code: 'credit_store_unavailable' }, { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(failing.error()).toBeTruthy();
  });

  it('has a user text for every Market pool code in es, en and pt', () => {
    for (const dictionary of [es, en, pt]) {
      // `byCode` also nests groups (e.g. `content`): only the flat pool codes are read here.
      const byCode = dictionary.errors.byCode as unknown as Record<string, string>;
      for (const code of POOL_CODES) expect(byCode[code], code).toBeTruthy();
    }
  });
});
