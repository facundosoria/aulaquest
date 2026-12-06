import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { spanishI18n } from '../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  AiCreditsPackagesNeeded,
  AiCreditsPublishError,
  AiCreditsPublishService,
  aiCreditsReserveMessage,
} from './ai-credits-publish.service';
import { CatalogOfferPublishRequest, CourseCatalogManageOffer } from './catalog-manage.models';

const COURSE = 'C1';
const MANAGE = `/api/market/courses/${COURSE}/catalog/manage`;
const POOLS = `/api/llm/v2/credits/courses/${COURSE}/market/pools`;
const REQUEST: CatalogOfferPublishRequest = {
  templateId: 'tpl-ai-credits',
  itemType: 'AI_CREDITS',
  customName: 'Créditos x5000',
  coinPrice: 250,
  active: true,
  configuration: { itemType: 'AI_CREDITS', creditsQuantity: 5000 },
};

/** An offer as tpi-market answers it: paused and without a quota the first time. */
function rawOffer(active: boolean): Record<string, unknown> {
  return {
    id: 123,
    courseId: COURSE,
    templateId: 'tpl-ai-credits',
    itemType: 'AI_CREDITS',
    name: 'Créditos x5000',
    coinPrice: 250,
    unitsSold: 0,
    limitedStock: false,
    active,
    configuration: {},
    creditsQuantity: 5000,
    capacityPoolId: active ? 'pool-1' : null,
  };
}

describe('AiCreditsPublishService', () => {
  let service: AiCreditsPublishService;
  let http: HttpTestingController;
  let done: CourseCatalogManageOffer | undefined;
  let failed: unknown;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AiCreditsPublishService);
    http = TestBed.inject(HttpTestingController);
    done = undefined;
    failed = undefined;
    localStorage.clear();
  });

  afterEach(() => http.verify());

  const listPools = (offset = 0): TestRequest =>
    http.expectOne(
      request =>
        request.method === 'GET' &&
        request.url === POOLS &&
        request.params.get('offset') === String(offset),
    );
  const provision = (): TestRequest =>
    http.expectOne(request => request.method === 'POST' && request.url === POOLS);
  const activate = (): TestRequest =>
    http.expectOne(request => request.method === 'PATCH' && request.url === `${MANAGE}/123`);

  function run(source: ReturnType<AiCreditsPublishService['publish']>): void {
    source.subscribe({
      next: offer => (done = offer),
      error: (error: unknown) => (failed = error),
    });
  }

  describe('publish', () => {
    it('creates the offer paused and unlimited, reserves the quota and activates it, in that order', () => {
      run(service.publish(COURSE, REQUEST, 40));

      const create = http.expectOne({ method: 'POST', url: MANAGE });
      const created = create.request.body as Record<string, unknown>;
      expect(created['item_type']).toBe('AI_CREDITS');
      expect(created['total_stock']).toBeNull();
      expect(created['active']).toBe(false);
      expect(created['packages']).toBeUndefined();
      create.flush(rawOffer(false), { status: 201, statusText: 'Created' });

      listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });
      const reserve = provision();
      expect(reserve.request.body).toEqual({
        offer_id: '123',
        package_credits: 5000,
        packages: 40,
      });
      expect(reserve.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
      reserve.flush({ capacity_pool_id: 'pool-1', offer_id: '123', state: 'OPEN' });

      const patch = activate();
      expect(patch.request.body).toEqual({ active: true });
      patch.flush(rawOffer(true));

      expect(done?.id).toBe(123);
      expect(done?.active).toBe(true);
      expect(failed).toBeUndefined();
    });

    it('stops at the first step without touching LLM when the offer is refused', () => {
      run(service.publish(COURSE, REQUEST, 40));

      http
        .expectOne({ method: 'POST', url: MANAGE })
        .flush({ code: 'validation' }, { status: 400, statusText: 'Bad Request' });

      expect(failed).toBeInstanceOf(AiCreditsPublishError);
      expect((failed as AiCreditsPublishError).stage).toBe('create');
      expect((failed as AiCreditsPublishError).offerId).toBeUndefined();
    });

    it('leaves the offer paused, and says which one, when the reservation fails', () => {
      run(service.publish(COURSE, REQUEST, 40));
      http.expectOne({ method: 'POST', url: MANAGE }).flush(rawOffer(false));
      listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });

      provision().flush({ code: 'credit_state_conflict' }, { status: 409, statusText: 'Conflict' });

      http.expectNone(request => request.method === 'PATCH');
      const error = failed as AiCreditsPublishError;
      expect(error.stage).toBe('reserve');
      expect(error.offerId).toBe(123);
    });

    it('leaves the offer paused, quota reserved, when the activation fails', () => {
      run(service.publish(COURSE, REQUEST, 40));
      http.expectOne({ method: 'POST', url: MANAGE }).flush(rawOffer(false));
      listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });
      provision().flush({ capacity_pool_id: 'pool-1', offer_id: '123' });

      activate().flush({ code: 'catalog-offer-inactive' }, { status: 409, statusText: 'Conflict' });

      const error = failed as AiCreditsPublishError;
      expect(error.stage).toBe('activate');
      expect(error.offerId).toBe(123);
    });

    it('remembers the packages while the offer is paused and forgets them once it is active', () => {
      run(service.publish(COURSE, REQUEST, 40));
      http.expectOne({ method: 'POST', url: MANAGE }).flush(rawOffer(false));
      expect(service.rememberedPackages(COURSE, 123)).toBe(40);
      listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });
      provision().flush({ capacity_pool_id: 'pool-1', offer_id: '123' });
      activate().flush(rawOffer(true));

      expect(service.rememberedPackages(COURSE, 123)).toBeUndefined();
    });
  });

  describe('resume ("Terminar de publicar")', () => {
    const plan = { offerId: 123, packageCredits: 5000, packages: 40 };

    it('skips the reservation when LLM already holds a quota of the offer', () => {
      run(service.resume(COURSE, plan));

      listPools().flush({
        items: [
          { capacityPoolId: 'pool-0', offerId: '99' },
          { capacityPoolId: 'pool-1', offerId: '123' },
        ],
        total: 2,
        limit: 200,
        offset: 0,
      });

      http.expectNone(request => request.method === 'POST');
      activate().flush(rawOffer(true));
      expect(done?.active).toBe(true);
    });

    it('matches the offer by its decimal id, not by prefix', () => {
      run(service.resume(COURSE, plan));

      listPools().flush({
        items: [{ capacityPoolId: 'pool-0', offerId: '1234' }],
        total: 1,
        limit: 200,
        offset: 0,
      });

      expect((provision().request.body as Record<string, unknown>)['offer_id']).toBe('123');
    });

    it('maintains a stable Idempotency-Key across retries of the same offer until activated', () => {
      const keys: string[] = [];
      for (let attempt = 0; attempt < 2; attempt++) {
        run(service.resume(COURSE, plan));
        listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });
        const reserve = provision();
        keys.push(reserve.request.headers.get('Idempotency-Key') ?? '');
        reserve.flush(
          { code: 'credit_store_unavailable' },
          { status: 503, statusText: 'Unavailable' },
        );
      }

      expect(keys[0]).not.toBe('');
      expect(keys[1]).toBe(keys[0]);
    });

    it('walks multiple pages and skips reservation when the quota is outside the first page', () => {
      run(service.resume(COURSE, plan));

      // Page 1: 200 items (not containing offer 123), total = 205
      const dummyItems = Array.from({ length: 200 }, (_, i) => ({
        capacityPoolId: `pool-${i}`,
        offerId: `other-${i}`,
      }));
      listPools(0).flush({ items: dummyItems, total: 205, limit: 200, offset: 0 });

      // Page 2: offset = 200, containing offer 123
      listPools(200).flush({
        items: [{ capacityPoolId: 'pool-found', offerId: '123' }],
        total: 205,
        limit: 200,
        offset: 200,
      });

      // Skips provision (no POST) and activates directly
      http.expectNone(request => request.method === 'POST');
      activate().flush(rawOffer(true));

      expect(done?.id).toBe(123);
      expect(done?.active).toBe(true);
    });

    it('recovers without duplicating quota when a previous reservation response was lost', () => {
      // First attempt: client provisions quota, but response is lost
      run(service.publish(COURSE, REQUEST, 40));
      http.expectOne({ method: 'POST', url: MANAGE }).flush(rawOffer(false), {
        status: 201,
        statusText: 'Created',
      });
      listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });

      const firstProvision = provision();
      const firstKey = firstProvision.request.headers.get('Idempotency-Key');
      firstProvision.error(new ProgressEvent('error'));

      expect(failed).toBeInstanceOf(AiCreditsPublishError);
      expect((failed as AiCreditsPublishError).stage).toBe('reserve');

      // Retry: quota was actually created on LLM before the response was lost
      failed = undefined;
      run(service.resume(COURSE, plan));

      listPools().flush({
        items: [{ capacityPoolId: 'pool-recovered', offerId: '123' }],
        total: 1,
        limit: 200,
        offset: 0,
      });

      http.expectNone(request => request.method === 'POST');
      activate().flush(rawOffer(true));

      expect(done?.active).toBe(true);
      expect(firstKey).toBeTruthy();
    });

    it('asks for the packages when a quota has to be reserved and they are not known', () => {
      run(service.resume(COURSE, { offerId: 123, packageCredits: 5000 }));

      listPools().flush({ items: [], total: 0, limit: 200, offset: 0 });

      http.expectNone(request => request.method === 'POST');
      const error = failed as AiCreditsPublishError;
      expect(error.stage).toBe('reserve');
      expect(error.cause).toBeInstanceOf(AiCreditsPackagesNeeded);
    });

    it('does not need the packages when the quota exists', () => {
      run(service.resume(COURSE, { offerId: 123, packageCredits: 5000 }));

      listPools().flush({
        items: [{ capacityPoolId: 'pool-1', offerId: '123' }],
        total: 1,
        limit: 200,
        offset: 0,
      });
      activate().flush(rawOffer(true));

      expect(done?.active).toBe(true);
    });

    it('does not guess when LLM cannot list the quotas: it reports the reservation step', () => {
      run(service.resume(COURSE, plan));

      listPools().flush(
        { code: 'credit_store_unavailable' },
        { status: 503, statusText: 'Unavailable' },
      );

      http.expectNone(request => request.method === 'POST');
      expect((failed as AiCreditsPublishError).stage).toBe('reserve');
    });
  });
});

describe('aiCreditsReserveMessage', () => {
  const i18n = spanishI18n();
  const problem = (status: number, code?: string): HttpErrorResponse =>
    new HttpErrorResponse({ status, error: code ? { status, code } : { status } });

  it('says the quota could not be reserved for a conflict and for a channel that is off', () => {
    const message =
      'No se pudo reservar el cupo. Revisá que el curso tenga créditos disponibles y la venta habilitada.';

    expect(aiCreditsReserveMessage(i18n, problem(409, 'credit_state_conflict'))).toBe(message);
    expect(aiCreditsReserveMessage(i18n, problem(404))).toBe(message);
  });

  it('asks to try again when LLM is unavailable', () => {
    expect(aiCreditsReserveMessage(i18n, problem(503, 'credit_store_unavailable'))).toBe(
      'No se pudo completar. Probá de nuevo.',
    );
  });

  it('tells a field error for an invalid request and a missing permission', () => {
    expect(aiCreditsReserveMessage(i18n, problem(400, 'credit_request_invalid'))).toContain(
      'créditos por paquete',
    );
    expect(aiCreditsReserveMessage(i18n, problem(403, 'credit_permission_denied'))).toContain(
      'permiso',
    );
  });

  it('leaves what the guide does not list to the caller', () => {
    expect(aiCreditsReserveMessage(i18n, problem(500))).toBe('');
    expect(aiCreditsReserveMessage(i18n, problem(409, 'other_code'))).toBe('');
  });
});
