import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { wireCatalogPage } from './catalog-page.testing';
import { SEARCH_DEBOUNCE_MS } from './catalog-paging';
import { OfferPicker, offerPicker } from './offer-picker';

const URL = '/api/market/courses/C1/catalog/manage';

const raw = (id: number): Record<string, unknown> => ({
  id,
  course_id: 'C1',
  item_type: 'SHIELD',
  name: `Offer ${id}`,
  coin_price: 10,
  units_sold: 0,
  limited_stock: false,
  active: true,
  configuration: {},
});

describe('offerPicker', () => {
  let http: HttpTestingController;
  const course = signal<string | undefined>('C1');

  beforeEach(() => {
    course.set('C1');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  function picker(size = 6): OfferPicker {
    const built = TestBed.runInInjectionContext(() => offerPicker(course, 'CHEST_PRIZE', size));
    TestBed.tick();
    return built;
  }

  async function settle(): Promise<void> {
    await TestBed.inject(ApplicationRef).whenStable();
  }

  it('asks for the first page of the purpose with its size and nothing else', async () => {
    const offers = picker();

    http
      .expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`)
      .flush(wireCatalogPage([raw(1), raw(2)], { total: 8, size: 6 }));
    await settle();

    expect(offers.offers().map(offer => offer.id)).toEqual([1, 2]);
    expect(offers.offers()[0].coinPrice).toBe(10);
    expect(offers.total()).toBe(8);
    expect(offers.unfiltered()).toBe(true);
  });

  it('sends the search once the typing stops and goes back to the first page', () => {
    vi.useFakeTimers();
    const offers = picker();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`).flush(wireCatalogPage([]));
    offers.page.set(2);
    TestBed.tick();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=2&size=6`).flush(wireCatalogPage([]));

    offers.term.set(' escudo ');
    TestBed.tick();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    TestBed.tick();
    http.expectNone(r => r.url.includes('q='));

    vi.advanceTimersByTime(1);
    TestBed.tick();

    http.expectOne(`${URL}?q=escudo&purpose=CHEST_PRIZE&page=0&size=6`).flush(wireCatalogPage([]));
    expect(offers.page()).toBe(0);
    expect(offers.unfiltered()).toBe(false);
  });

  it('filters by type on the server and goes back to the first page', () => {
    const offers = picker();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`).flush(wireCatalogPage([]));
    offers.page.set(1);
    TestBed.tick();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=1&size=6`).flush(wireCatalogPage([]));

    offers.itemType.set('LIFE');
    TestBed.tick();

    http
      .expectOne(`${URL}?item_type=LIFE&purpose=CHEST_PRIZE&page=0&size=6`)
      .flush(wireCatalogPage([]));
    expect(offers.page()).toBe(0);
    expect(offers.unfiltered()).toBe(false);
  });

  it('keeps the previous page on screen while the next one loads', async () => {
    const offers = picker();
    http
      .expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`)
      .flush(wireCatalogPage([raw(1)], { total: 7, size: 6 }));
    await settle();
    // The screen reads the list while it shows; what it showed is what stays.
    expect(offers.offers().map(offer => offer.id)).toEqual([1]);

    offers.page.set(1);
    TestBed.tick();

    expect(offers.loading()).toBe(true);
    expect(offers.offers().map(offer => offer.id)).toEqual([1]);
    http
      .expectOne(`${URL}?purpose=CHEST_PRIZE&page=1&size=6`)
      .flush(wireCatalogPage([raw(7)], { total: 7, size: 6, page: 1 }));
    await settle();
    expect(offers.offers().map(offer => offer.id)).toEqual([7]);
  });

  it('pulls the page back when the list got shorter', async () => {
    const offers = picker();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`).flush(wireCatalogPage([]));
    offers.page.set(3);
    TestBed.tick();

    http
      .expectOne(`${URL}?purpose=CHEST_PRIZE&page=3&size=6`)
      .flush(wireCatalogPage([], { total: 7, size: 6, page: 3 }));
    // Not `whenStable`: the clamp asks for page 1 at once, and an open request keeps it unstable.
    await vi.waitFor(() => {
      TestBed.tick();
      expect(offers.page()).toBe(1);
    });
    http
      .expectOne(`${URL}?purpose=CHEST_PRIZE&page=1&size=6`)
      .flush(wireCatalogPage([raw(7)], { total: 7, size: 6, page: 1 }));
  });

  it('exposes a failure and asks again on reload', async () => {
    const offers = picker();
    http
      .expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`)
      .flush({ status: 500 }, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(offers.error()).toBeTruthy();
    expect(offers.offers()).toEqual([]);
    expect(offers.total()).toBeUndefined();

    offers.reload();
    TestBed.tick();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`).flush(wireCatalogPage([raw(1)]));
    await settle();
    expect(offers.error()).toBeUndefined();
    expect(offers.offers().map(offer => offer.id)).toEqual([1]);
  });

  it('starts over in another course and waits while there is none', async () => {
    const offers = picker();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=0&size=6`).flush(wireCatalogPage([raw(1)]));
    await settle();
    offers.page.set(1);
    TestBed.tick();
    http.expectOne(`${URL}?purpose=CHEST_PRIZE&page=1&size=6`).flush(wireCatalogPage([]));

    course.set(undefined);
    TestBed.tick();
    http.expectNone(() => true);
    expect(offers.offers()).toEqual([]);

    course.set('C2');
    TestBed.tick();
    http
      .expectOne('/api/market/courses/C2/catalog/manage?purpose=CHEST_PRIZE&page=0&size=6')
      .flush(wireCatalogPage([]));
    expect(offers.page()).toBe(0);
  });

  it('asks for the goal rewards with their own purpose and size', () => {
    TestBed.runInInjectionContext(() => offerPicker(course, 'GOAL_REWARD', 20));
    TestBed.tick();

    http.expectOne(`${URL}?purpose=GOAL_REWARD&page=0&size=20`).flush(wireCatalogPage([]));
  });
});
