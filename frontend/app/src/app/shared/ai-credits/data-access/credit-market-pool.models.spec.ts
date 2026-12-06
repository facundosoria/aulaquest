import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { FIXTURE_COHORT } from '../testing/credit-economy-v2.fixtures';
import { CreditEconomyV2Service, type CreditMarketPoolsScope } from './credit-economy-v2.service';
import {
  creditMarketPoolDetailOf,
  creditMarketPoolKindKey,
  isMarketPoolPage,
  toCreditMarketPoolRow,
  type MarketPoolWire,
} from './credit-market-pool.models';

const URL = `/api/llm/v2/credits/courses/${FIXTURE_COHORT}/market/pools`;

/** One pool as `GET …/market/pools` sends it on the wire (credit-economy 0.9.0, snake_case). */
const WIRE_POOL = {
  capacity_pool_id: '11111111-2222-4333-8444-555555555555',
  offer_id: '42',
  kind: 'DIRECT',
  state: 'OPEN',
  version: 3,
  credits_policy: 'CREDITS_V1',
  package_credits: 5000,
  allocated_credits: 25000,
  available_credits: 20000,
  reserved_credits: 5000,
  restricted_credits: 0,
  delivered_credits: 15000,
  packages_available: 4,
  replenishable: true,
};
const WIRE_PAGE = { items: [WIRE_POOL], total: 12, limit: 10, offset: 10 };

/** The same pool after the global camelCase interceptor. */
const POOL: MarketPoolWire = {
  capacityPoolId: WIRE_POOL.capacity_pool_id,
  offerId: '42',
  kind: 'DIRECT',
  state: 'OPEN',
  version: 3,
  creditsPolicy: 'CREDITS_V1',
  packageCredits: 5000,
  allocatedCredits: 25000,
  availableCredits: 20000,
  reservedCredits: 5000,
  restrictedCredits: 0,
  deliveredCredits: 15000,
  packagesAvailable: 4,
  replenishable: true,
};

function failure(status: number, code?: string): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: code ? { code, status } : null });
}

describe('Market pools contract (credit-economy 0.9.0)', () => {
  it('reads a page only with the shape it expects, so a changed contract can be retried', () => {
    expect(isMarketPoolPage({ items: [POOL], total: 1, limit: 10, offset: 0 })).toBe(true);
    expect(isMarketPoolPage({ items: [], total: 0, limit: 10, offset: 0 })).toBe(true);
    // The provisioning answer (no credit states) is not a page of pools.
    expect(
      isMarketPoolPage({ items: [{ capacityPoolId: 'x', offerId: '1', state: 'OPEN' }] }),
    ).toBe(false);
    expect(
      isMarketPoolPage({
        items: [{ ...POOL, availableCredits: '20000' }],
        total: 1,
        limit: 10,
        offset: 0,
      }),
    ).toBe(false);
    expect(
      isMarketPoolPage({
        items: [{ ...POOL, reservedCredits: -1 }],
        total: 1,
        limit: 10,
        offset: 0,
      }),
    ).toBe(false);
    expect(isMarketPoolPage([POOL])).toBe(false);
    // A replenishment needs the version and the cards need the committed capacity.
    const { version: _version, ...withoutVersion } = POOL;
    const { allocatedCredits: _allocated, ...withoutAllocated } = POOL;
    for (const pool of [withoutVersion, withoutAllocated]) {
      const value = { items: [POOL, pool], total: 2, limit: 10, offset: 0 };
      expect(isMarketPoolPage(value)).toBe(false);
      expect(creditMarketPoolDetailOf({ value, error: undefined, loading: false }).kind).toBe(
        'failed',
      );
    }
  });

  it('turns each figure into text as sent, without adding or deriving any balance', () => {
    expect(toCreditMarketPoolRow(POOL)).toEqual({
      poolId: POOL.capacityPoolId,
      offerId: '42',
      kind: 'DIRECT',
      state: 'OPEN',
      packageCredits: '5000',
      packagesAvailable: '4',
      available: '20000',
      reserved: '5000',
      restricted: '0',
      delivered: '15000',
      allocated: '25000',
      version: 3,
      replenishable: true,
    });
    expect(toCreditMarketPoolRow({ ...POOL, packageCredits: null }).packageCredits).toBeNull();
    expect(creditMarketPoolKindKey('AUCTION')).toBe('aiCredits.economy.marketPools.kind.AUCTION');
    expect(creditMarketPoolKindKey('LOTTERY')).toBe('aiCredits.economy.marketPools.kind.unknown');
  });

  it('keeps the detail pending where the read does not exist, and tells denials and failures', () => {
    const detail = (error: unknown): string =>
      creditMarketPoolDetailOf({ value: undefined, error, loading: false }).kind;
    // Market flag or V2 off: the route is not mounted.
    expect(detail(failure(404, 'ROUTE_NOT_FOUND'))).toBe('pending');
    // A cohort without economy.
    expect(detail(failure(404, 'credit_resource_not_found'))).toBe('pending');
    // A deployed llm-service that only knows the provisioning POST of the same path.
    expect(detail(failure(405))).toBe('pending');
    expect(detail(failure(403, 'credit_permission_denied'))).toBe('forbidden');
    expect(detail(failure(401))).toBe('unauthenticated');
    expect(detail(failure(503, 'credit_store_unavailable'))).toBe('failed');
    // A 404 without the contract code (a proxy or a gateway) is a failure with a retry.
    expect(detail(failure(404))).toBe('failed');
    expect(creditMarketPoolDetailOf(undefined).kind).toBe('pending');
    expect(
      creditMarketPoolDetailOf({ value: undefined, error: undefined, loading: true }).kind,
    ).toBe('loading');
    expect(
      creditMarketPoolDetailOf({ value: { unexpected: true }, error: undefined, loading: false })
        .kind,
    ).toBe('failed');
  });
});

describe('CreditEconomyV2Service · market pools read (integration)', () => {
  let http: HttpTestingController;
  afterEach(() => http.verify());

  function setup(): {
    service: CreditEconomyV2Service;
    scope: ReturnType<typeof signal<CreditMarketPoolsScope | undefined>>;
  } {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    return {
      service: TestBed.inject(CreditEconomyV2Service),
      scope: signal<CreditMarketPoolsScope | undefined>(undefined),
    };
  }

  it('asks nothing without a scope, then one page of the cohort, quietly', async () => {
    const { service, scope } = setup();
    const pools = TestBed.runInInjectionContext(() => service.marketPoolsResource(scope));
    TestBed.inject(ApplicationRef).tick();
    http.expectNone(req => req.url === URL);

    scope.set({ cohortId: FIXTURE_COHORT, offset: 10, limit: 10 });
    TestBed.inject(ApplicationRef).tick();
    const req = http.expectOne(request => request.url === URL);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('limit')).toBe('10');
    expect(req.request.params.get('offset')).toBe('10');
    // The section tells its own failure: no global toast.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(WIRE_PAGE);
    await TestBed.inject(ApplicationRef).whenStable();

    // Wire to rows through the real camelCase interceptor and the adapter.
    const detail = creditMarketPoolDetailOf({
      value: pools.value(),
      error: pools.error(),
      loading: pools.isLoading(),
    });
    expect(detail).toEqual({
      kind: 'ready',
      total: 12,
      offset: 10,
      limit: 10,
      pools: [expect.objectContaining({ offerId: '42', available: '20000', replenishable: true })],
    });
  });

  it('leaves the detail pending when the deployed service does not know the read', async () => {
    const { service, scope } = setup();
    const pools = TestBed.runInInjectionContext(() => service.marketPoolsResource(scope));
    scope.set({ cohortId: FIXTURE_COHORT, offset: 0, limit: 10 });
    TestBed.inject(ApplicationRef).tick();
    http
      .expectOne(request => request.url === URL)
      .flush({ code: 'ROUTE_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(
      creditMarketPoolDetailOf({
        value: pools.hasValue() ? pools.value() : undefined,
        error: pools.error(),
        loading: pools.isLoading(),
      }).kind,
    ).toBe('pending');
  });
});
