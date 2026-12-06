import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { authInterceptor, SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../core/models/problem-details.model';
import { ToastService } from '../../../core/services/toast.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { wireCatalogPage } from './catalog-page.testing';
import { MarketplaceItemType } from './marketplace.models';
import { MarketplaceService, StorefrontSort } from './marketplace.service';

const CATALOG_URL = '/api/market/courses/c-1/catalog';

const wireOffer = (id: number): Record<string, unknown> => ({
  id,
  course_id: 'c-1',
  template_id: 'tpl-1',
  item_type: 'SHIELD',
  name: `Shield ${id}`,
  coin_price: 120,
  limited_stock: false,
});

describe('MarketplaceService · catalog', () => {
  let service: MarketplaceService;
  let http: HttpTestingController;
  const toastError = vi.fn();

  beforeEach(() => {
    toastError.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: { url: '/marketplace' } },
        { provide: ToastService, useValue: { error: toastError } },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
      ],
    });
    service = TestBed.inject(MarketplaceService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('stays idle without a course id', () => {
    TestBed.runInInjectionContext(() => service.catalog({ courseId: () => undefined }));

    TestBed.tick();

    http.expectNone(() => true);
  });

  it('asks for the first page when nothing else is set', () => {
    TestBed.runInInjectionContext(() => service.catalog({ courseId: () => 'c-1' }));

    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(CATALOG_URL));
    expect(req.request.urlWithParams).toBe(`${CATALOG_URL}?page=0`);
    req.flush(wireCatalogPage([]));
  });

  it('exposes a failed catalog to the screen without a global error toast', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.catalog({ courseId: () => 'c-1' }),
    );
    TestBed.tick();

    const request = http.expectOne(`${CATALOG_URL}?page=0`);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(
      { type: '/errors/internal-error', title: 'Catalog unavailable', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.error()).toBeInstanceOf(ApiError);
    expect(toastError).not.toHaveBeenCalled();
  });

  it('sends the filters in snake_case and leaves out the empty ones', () => {
    TestBed.runInInjectionContext(() =>
      service.catalog({
        courseId: () => 'c-1',
        itemType: () => 'SHIELD',
        q: () => '  escudo rúnico ',
        sort: () => 'price_asc',
        affordableUpTo: () => 350,
        page: () => 1,
        size: () => 12,
      }),
    );

    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(CATALOG_URL));
    expect(req.request.urlWithParams).toBe(
      `${CATALOG_URL}?item_type=SHIELD&q=escudo+r%C3%BAnico&sort=price_asc&affordable_up_to=350&page=1&size=12`,
    );
    req.flush(wireCatalogPage([]));
  });

  it('sends a ceiling of zero coins, which is a real filter', () => {
    TestBed.runInInjectionContext(() =>
      service.catalog({ courseId: () => 'c-1', affordableUpTo: () => 0, q: () => ' ' }),
    );

    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(CATALOG_URL));
    expect(req.request.urlWithParams).toBe(`${CATALOG_URL}?affordable_up_to=0&page=0`);
    req.flush(wireCatalogPage([]));
  });

  it('fetches again when a part of the query changes', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const itemType = signal<MarketplaceItemType | undefined>('SHIELD');
    const sort = signal<StorefrontSort | undefined>(undefined);
    const page = signal(0);
    TestBed.runInInjectionContext(() =>
      service.catalog({ courseId: () => 'c-1', itemType, sort, page }),
    );
    TestBed.tick();
    http.expectOne(`${CATALOG_URL}?item_type=SHIELD&page=0`).flush(wireCatalogPage([]));
    await appRef.whenStable();

    sort.set('name');
    TestBed.tick();
    http.expectOne(`${CATALOG_URL}?item_type=SHIELD&sort=name&page=0`).flush(wireCatalogPage([]));
    await appRef.whenStable();

    page.set(2);
    TestBed.tick();
    http.expectOne(`${CATALOG_URL}?item_type=SHIELD&sort=name&page=2`).flush(wireCatalogPage([]));
  });

  it('converts the snake_case page into the camelCase model', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const resource = TestBed.runInInjectionContext(() =>
      service.catalog({ courseId: () => 'c-1' }),
    );

    TestBed.tick();

    http
      .expectOne(r => r.url.startsWith(CATALOG_URL))
      .flush(
        wireCatalogPage(
          [
            {
              ...wireOffer(7),
              configuration: { charges: 2, applicable_challenges: 'THEORETICAL_ONLY' },
            },
          ],
          { total: 13, size: 12 },
        ),
      );
    await appRef.whenStable();

    expect(resource.value()?.content[0]).toEqual({
      id: 7,
      courseId: 'c-1',
      templateId: 'tpl-1',
      itemType: 'SHIELD',
      name: 'Shield 7',
      coinPrice: 120,
      limitedStock: false,
      configuration: { charges: 2, applicableChallenges: 'THEORETICAL_ONLY' },
    });
    expect(resource.value()?.page).toEqual({
      number: 0,
      size: 12,
      totalElements: 13,
      totalPages: 2,
    });
  });
});

describe('MarketplaceService · catalogTotal', () => {
  let service: MarketplaceService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(MarketplaceService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('counts the offers of a type with a page of one', async () => {
    const resource = TestBed.runInInjectionContext(() => service.catalogTotal(() => 'c-1', 'LIFE'));

    TestBed.tick();

    http
      .expectOne(`${CATALOG_URL}?item_type=LIFE&page=0&size=1`)
      .flush(wireCatalogPage([wireOffer(1)], { total: 5, size: 1 }));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.page.totalElements).toBe(5);
  });

  it('counts every offer when no type is given, and stays idle without a course', () => {
    TestBed.runInInjectionContext(() => service.catalogTotal(() => 'c-1'));
    TestBed.runInInjectionContext(() => service.catalogTotal(() => undefined));

    TestBed.tick();

    http.expectOne(`${CATALOG_URL}?page=0&size=1`).flush(wireCatalogPage([]));
  });
});
