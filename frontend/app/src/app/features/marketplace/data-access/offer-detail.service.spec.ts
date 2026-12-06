import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { OfferDetailService } from './offer-detail.service';

/** `StorefrontOfferDto` as tpi-market serializes it. */
const BOOST_OFFER_WIRE = {
  id: 42,
  course_id: 'COURSE_PROG4_2026',
  template_id: 'tpl-boost-xp',
  item_type: 'BOOST_XP',
  name: 'Doble XP',
  description: 'Duplica la XP',
  coin_price: 120,
  total_stock: null,
  available_stock: null,
  limited_stock: false,
  active: true,
  configuration: {
    multiplier: 2,
    boost_mode: 'TTL',
    duration_minutes: 60,
    consumption_rule: 'ALWAYS_CONSUME',
    effect_summary: 'x2 XP por 60 minutos',
  },
  updated_at: '2026-10-04T10:00:00',
};

const AI_CREDITS_OFFER_WIRE = {
  id: 43,
  course_id: 'COURSE_PROG4_2026',
  template_id: 'tpl-ai-credits',
  item_type: 'AI_CREDITS',
  name: 'Créditos de IA',
  coin_price: 250,
  total_stock: null,
  available_stock: null,
  limited_stock: false,
  active: true,
  packages_available: 3,
  configuration: {
    credits_quantity: 50,
    packages_available: 3,
  },
};

describe('OfferDetailService', () => {
  let service: OfferDetailService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(OfferDetailService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('requests the tpi-market offer detail endpoint and reads the snake_case body as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() => service.detail(() => '42'));
    TestBed.tick();

    const req = http.expectOne(r => r.url.endsWith('/market/offers/42'));
    expect(req.request.method).toBe('GET');
    // The page shows its own error states.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(BOOST_OFFER_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()).toEqual({
      id: 42,
      courseId: 'COURSE_PROG4_2026',
      templateId: 'tpl-boost-xp',
      itemType: 'BOOST_XP',
      name: 'Doble XP',
      description: 'Duplica la XP',
      coinPrice: 120,
      totalStock: null,
      availableStock: null,
      limitedStock: false,
      active: true,
      configuration: {
        multiplier: 2,
        boostMode: 'TTL',
        durationMinutes: 60,
        consumptionRule: 'ALWAYS_CONSUME',
        effectSummary: 'x2 XP por 60 minutos',
      },
      updatedAt: '2026-10-04T10:00:00',
    });
  });

  it('encodes the offer id before adding it to the URL', () => {
    TestBed.runInInjectionContext(() => service.detail(() => 'a/b c'));
    TestBed.tick();

    http.expectOne(r => r.url.endsWith('/market/offers/a%2Fb%20c')).flush(BOOST_OFFER_WIRE);
  });

  it('reads the AI credit quota returned in the detail offer configuration', async () => {
    const resource = TestBed.runInInjectionContext(() => service.detail(() => '43'));
    TestBed.tick();

    http.expectOne(r => r.url.endsWith('/market/offers/43')).flush(AI_CREDITS_OFFER_WIRE);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.configuration.packagesAvailable).toBe(3);
  });

  it('does not request anything while there is no offer id', () => {
    TestBed.runInInjectionContext(() => service.detail(() => undefined));
    TestBed.tick();

    http.expectNone(() => true);
  });
});
