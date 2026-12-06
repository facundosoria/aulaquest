import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { describe, expect, it, beforeEach, afterEach } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ChestManageService } from './chest-manage.service';
import { ChestRequest } from './chest.models';

describe('ChestManageService', () => {
  let service: ChestManageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ChestManageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function inContext<T>(build: () => T): T {
    return runInInjectionContext(TestBed.inject(Injector), build);
  }

  describe('queries', () => {
    it('stays idle when courseId is undefined', () => {
      inContext(() => service.chests(() => undefined));
      TestBed.tick();
      http.expectNone(() => true);
    });

    it('fetches paged chests with params and converts snake_case to camelCase', async () => {
      const page = signal(0);
      const status = signal<'DRAFT' | 'PUBLISHED' | 'DEACTIVATED' | undefined>('PUBLISHED');

      const resource = inContext(() =>
        service.chests(() => 'COURSE_1', {
          page,
          size: () => 10,
          status,
        }),
      );
      TestBed.tick();

      const req = http.expectOne(
        r =>
          r.url === '/api/market/courses/COURSE_1/chests' &&
          r.params.get('page') === '0' &&
          r.params.get('size') === '10' &&
          r.params.get('status') === 'PUBLISHED',
      );
      expect(req.request.method).toBe('GET');
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

      req.flush({
        content: [
          {
            chest_id: 10,
            course_id: 'COURSE_1',
            name: 'Cofre Épico',
            status: 'PUBLISHED',
            coin_price: 150,
            show_probabilities: true,
            version: 2,
            created_at: '2026-10-26T10:00:00Z',
            prizes: [],
            warnings: [],
          },
        ],
        page: {
          number: 0,
          size: 10,
          total_elements: 1,
          total_pages: 1,
        },
      });

      await TestBed.inject(ApplicationRef).whenStable();

      const result = resource.value();
      expect(result).toBeDefined();
      expect(result?.content[0].chestId).toBe(10);
      expect(result?.content[0].coinPrice).toBe(150);
      expect(result?.content[0].showProbabilities).toBe(true);
      expect(result?.page.totalElements).toBe(1);
    });

    describe('name search (Taiga #14158)', () => {
      function requestFor(search: string): string {
        inContext(() => service.chests(() => 'COURSE_1', { search: () => search }));
        TestBed.tick();
        const req = http.expectOne(r => r.url.startsWith('/api/market/courses/COURSE_1/chests'));
        req.flush({
          content: [],
          page: { number: 0, size: 20, total_elements: 0, total_pages: 0 },
        });
        return req.request.urlWithParams;
      }

      it('sends the trimmed term as `search` next to the paging', () => {
        const url = requestFor('  Práctica  ');
        const query = new URL(url, 'http://localhost').searchParams;

        expect(query.get('search')).toBe('Práctica');
        expect(query.get('page')).toBe('0');
        expect(query.get('size')).toBe('20');
      });

      it('leaves `search` out when the term is empty or only spaces', () => {
        expect(requestFor('')).not.toContain('search=');
        expect(requestFor('   ')).not.toContain('search=');
      });

      it('encodes a plus sign, so Tomcat does not read it as a space', () => {
        const url = requestFor('C++');

        expect(url).toContain('search=C%2B%2B');
        expect(new URL(url, 'http://localhost').searchParams.get('search')).toBe('C++');
      });

      it('keeps the query separators and quotes of the term inside its value', () => {
        const term = `100% a_b & c=d #1 !"'\\`;
        const query = new URL(requestFor(term), 'http://localhost').searchParams;

        expect(query.get('search')).toBe(term);
        expect([...query.keys()].sort()).toEqual(['page', 'search', 'size']);
      });
    });

    it('stays idle for single chest when courseId or chestId is missing', () => {
      inContext(() =>
        service.chest(
          () => undefined,
          () => 1,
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

    it('fetches single chest detail with prizes and warnings', async () => {
      const resource = inContext(() =>
        service.chest(
          () => 'COURSE 1',
          () => 42,
        ),
      );
      TestBed.tick();

      const req = http.expectOne('/api/market/courses/COURSE%201/chests/42');
      expect(req.request.method).toBe('GET');

      req.flush({
        chest_id: 42,
        course_id: 'COURSE 1',
        name: 'Cofre Raro',
        status: 'DRAFT',
        coin_price: 100,
        show_probabilities: true,
        rarity_weights: {
          common: 60,
          rare: 25,
          epic: 12,
          legendary: 3,
        },
        purchase_limit: {
          max_per_student: 3,
          period: 'DAY',
        },
        version: 1,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [
          {
            prize_id: 101,
            chest_id: 42,
            source_offer_id: 50,
            item_type: 'SHIELD',
            name: 'Poción de energía',
            item_value: 120,
            suggested_rarity: 'RARE',
            rarity: 'RARE',
            probability: 25.0,
          },
        ],
        warnings: [
          {
            code: 'PRIZE_WORTH_MORE_THAN_CHEST',
            message: 'El premio vale más que el cofre.',
            prize_id: 101,
          },
        ],
      });

      await TestBed.inject(ApplicationRef).whenStable();

      const chest = resource.value();
      expect(chest).toBeDefined();
      expect(chest?.chestId).toBe(42);
      expect(chest?.rarityWeights.common).toBe(60);
      expect(chest?.purchaseLimit?.maxPerStudent).toBe(3);
      expect(chest?.purchaseLimit?.period).toBe('DAY');
      expect(chest?.prizes[0].sourceOfferId).toBe(50);
      expect(chest?.prizes[0].suggestedRarity).toBe('RARE');
      expect(chest?.warnings[0].code).toBe('PRIZE_WORTH_MORE_THAN_CHEST');
    });
  });

  describe('commands', () => {
    const requestPayload: ChestRequest = {
      name: 'Nuevo Cofre',
      coinPrice: 80,
      showProbabilities: true,
      rarityWeights: {
        common: 60,
        rare: 25,
        epic: 12,
        legendary: 3,
      },
      purchaseLimit: {
        maxPerStudent: 2,
        period: 'WEEK',
      },
      prizes: [
        {
          sourceOfferId: 10,
          rarity: 'COMMON',
        },
      ],
      version: 0,
    };

    it('creates a chest and transforms request/response cases', async () => {
      const createPromise = firstValueFrom(service.create('COURSE_1', requestPayload));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({
        name: 'Nuevo Cofre',
        coin_price: 80,
        show_probabilities: true,
        rarity_weights: {
          common: 60,
          rare: 25,
          epic: 12,
          legendary: 3,
        },
        purchase_limit: {
          max_per_student: 2,
          period: 'WEEK',
        },
        prizes: [
          {
            source_offer_id: 10,
            rarity: 'COMMON',
          },
        ],
        version: 0,
      });

      req.flush({
        chest_id: 5,
        course_id: 'COURSE_1',
        name: 'Nuevo Cofre',
        status: 'DRAFT',
        coin_price: 80,
        show_probabilities: true,
        rarity_weights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        version: 0,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [],
        warnings: [],
      });

      const result = await createPromise;
      expect(result.chestId).toBe(5);
      expect(result.coinPrice).toBe(80);
      expect(result.status).toBe('DRAFT');
    });

    it('updates a chest with version', async () => {
      const updatePayload: ChestRequest = {
        ...requestPayload,
        version: 1,
        coinPrice: 90,
      };

      const updatePromise = firstValueFrom(service.update('COURSE_1', 5, updatePayload));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests/5');
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual(
        expect.objectContaining({
          coin_price: 90,
          version: 1,
        }),
      );

      req.flush({
        chest_id: 5,
        course_id: 'COURSE_1',
        name: 'Nuevo Cofre',
        status: 'DRAFT',
        coin_price: 90,
        show_probabilities: true,
        rarity_weights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        version: 2,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [],
        warnings: [],
      });

      const result = await updatePromise;
      expect(result.coinPrice).toBe(90);
      expect(result.version).toBe(2);
    });

    it('publishes a chest', async () => {
      const publishPromise = firstValueFrom(service.publish('COURSE_1', 5));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests/5/publish');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({});

      req.flush({
        chest_id: 5,
        course_id: 'COURSE_1',
        name: 'Cofre',
        status: 'PUBLISHED',
        coin_price: 90,
        show_probabilities: true,
        rarity_weights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        version: 3,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [],
        warnings: [],
      });

      const result = await publishPromise;
      expect(result.status).toBe('PUBLISHED');
      expect(result.version).toBe(3);
    });

    it('deactivates a chest', async () => {
      const deactivatePromise = firstValueFrom(service.deactivate('COURSE_1', 5));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests/5/deactivate');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({});

      req.flush({
        chest_id: 5,
        course_id: 'COURSE_1',
        name: 'Cofre',
        status: 'DEACTIVATED',
        coin_price: 90,
        show_probabilities: true,
        rarity_weights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        version: 4,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [],
        warnings: [],
      });

      const result = await deactivatePromise;
      expect(result.status).toBe('DEACTIVATED');
    });

    it('deletes a chest', async () => {
      const deletePromise = firstValueFrom(service.delete('COURSE_1', 5));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests/5');
      expect(req.request.method).toBe('DELETE');

      req.flush(null);
      await deletePromise;
    });

    it('fetches a chest once as Observable', async () => {
      const fetchPromise = firstValueFrom(service.fetch('COURSE_1', 5));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests/5');
      expect(req.request.method).toBe('GET');

      req.flush({
        chest_id: 5,
        course_id: 'COURSE_1',
        name: 'Cofre',
        status: 'DRAFT',
        coin_price: 50,
        show_probabilities: true,
        rarity_weights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        version: 7,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [],
        warnings: [],
      });

      const result = await fetchPromise;
      expect(result.version).toBe(7);
    });

    it('returns known version immediately without network request in versionOf', async () => {
      const version = await firstValueFrom(service.versionOf('COURSE_1', 5, 4));
      expect(version).toBe(4);
      http.expectNone(() => true);
    });

    it('fetches version when not known in versionOf', async () => {
      const versionPromise = firstValueFrom(service.versionOf('COURSE_1', 5));

      const req = http.expectOne('/api/market/courses/COURSE_1/chests/5');
      req.flush({
        chest_id: 5,
        course_id: 'COURSE_1',
        name: 'Cofre',
        status: 'DRAFT',
        coin_price: 50,
        show_probabilities: true,
        rarity_weights: { common: 60, rare: 25, epic: 12, legendary: 3 },
        version: 9,
        created_at: '2026-10-26T10:00:00Z',
        prizes: [],
        warnings: [],
      });

      const version = await versionPromise;
      expect(version).toBe(9);
    });
  });
});
