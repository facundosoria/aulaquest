import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../core/models/problem-details.model';
import { CourseCatalogManageOffer } from './catalog-manage.models';
import { wireCatalogPage } from './catalog-page.testing';
import { togglePayload } from './catalog-manage-update';
import { CatalogManageService, mapApiError, mapOffer } from './catalog-manage.service';
import { isMarketNotFound } from './market-api-error';

describe('mapOffer', () => {
  const rawBase = {
    id: 1,
    courseId: 'COURSE_PROG4_2026',
    templateId: 'tpl-shield-base',
    itemType: 'SHIELD' as const,
    name: 'Escudo Rúnico',
    description: 'Protege al alumno',
    coinPrice: 350,
    unitsSold: 3,
    limitedStock: true,
    active: true,
    configuration: {
      charges: 2,
      applicableChallenges: 'ALL' as const,
      effectSummary: 'Absorbs 2 hits',
    },
  };

  it('maps the backend display fields name/description to customName/customDescription', () => {
    const offer = mapOffer(rawBase);

    expect(offer.customName).toBe('Escudo Rúnico');
    expect(offer.customDescription).toBe('Protege al alumno');
  });

  it('maps the stored icon shape and colour (DEC-046)', () => {
    expect(mapOffer({ ...rawBase, iconShape: 4, iconVariant: 'crimson' }).icon).toEqual({
      shape: 4,
      variant: 'crimson',
    });
  });

  it('falls back to the shape of the charges and the classic colour without icon fields', () => {
    expect(mapOffer(rawBase).icon).toEqual({ shape: 2, variant: 'default' });
  });

  it('treats a null totalStock/availableStock as unlimited (undefined), not 0', () => {
    const offer = mapOffer({ ...rawBase, totalStock: null, availableStock: null });

    expect(offer.totalStock).toBeUndefined();
    expect(offer.availableStock).toBeUndefined();
  });

  it('keeps a finite availableStock as-is', () => {
    const offer = mapOffer({ ...rawBase, totalStock: 10, availableStock: 7 });

    expect(offer.availableStock).toBe(7);
  });

  it('maps packagesAvailable from the root or from the configuration', () => {
    expect(mapOffer({ ...rawBase, packagesAvailable: 5 }).packagesAvailable).toBe(5);
    expect(
      mapOffer({ ...rawBase, configuration: { packagesAvailable: 6 } }).packagesAvailable,
    ).toBe(6);
  });

  it('keeps an explicit null packagesAvailable as unknown instead of a stale configuration count', () => {
    expect(
      mapOffer({ ...rawBase, packagesAvailable: null, configuration: { packagesAvailable: 6 } })
        .packagesAvailable,
    ).toBeUndefined();
  });

  it('maps own duration, balance and explicit cohort expiry', () => {
    const offer = mapOffer({
      ...rawBase,
      publicationDurationMinutes: 90,
      publicationRemainingMinutes: 45,
      publicationExpiredAt: '2026-12-01T03:00:00',
    });
    expect(offer.publicationDurationMinutes).toBe(90);
    expect(offer.publicationRemainingMinutes).toBe(45);
    expect(offer.publicationExpiredAt).toBe('2026-12-01T03:00:00');
  });

  it('passes through the backend-computed effectSummary instead of recomputing it', () => {
    const offer = mapOffer(rawBase);

    expect(offer.effectSummary).toBe('Absorbs 2 hits');
  });

  it('maps a null description to undefined', () => {
    const offer = mapOffer({ ...rawBase, description: null });

    expect(offer.customDescription).toBeUndefined();
  });

  it('keeps the publication deadline and the last update', () => {
    const offer = mapOffer({
      ...rawBase,
      publicationExpiresAt: '2026-10-11T18:30:00',
      updatedAt: '2026-10-04T10:00:00',
    });

    expect(offer.publicationExpiresAt).toBe('2026-10-11T18:30:00');
    expect(offer.updatedAt).toBe('2026-10-04T10:00:00');
  });

  it('keeps the scope and exam flag of a boost offer', () => {
    const offer = mapOffer({
      ...rawBase,
      itemType: 'BOOST_XP',
      configuration: {
        multiplier: 1.5,
        boostMode: 'TTL',
        durationMinutes: 60,
        applicableChallenges: 'PRACTICAL_ONLY',
        usableInExams: false,
      },
    });

    expect(offer.configuration).toEqual({
      itemType: 'BOOST_XP',
      multiplier: 1.5,
      boostMode: 'TTL',
      durationMinutes: 60,
      attempts: undefined,
      consumptionRule: undefined,
      applicableChallenges: 'PRACTICAL_ONLY',
      usableInExams: false,
    });
  });

  it('reads a boost without scope fields as all challenges and usable in exams', () => {
    const offer = mapOffer({
      ...rawBase,
      itemType: 'BOOST_COINS',
      configuration: { multiplier: 2, boostMode: 'PER_EXAM', attempts: 3 },
    });

    expect(offer.configuration).toEqual({
      itemType: 'BOOST_COINS',
      multiplier: 2,
      boostMode: 'PER_EXAM',
      durationMinutes: undefined,
      attempts: 3,
      consumptionRule: undefined,
      applicableChallenges: 'ALL',
      usableInExams: true,
    });
  });

  it('maps a null publication deadline to undefined for an inactive or legacy offer', () => {
    expect(
      mapOffer({ ...rawBase, publicationExpiresAt: null }).publicationExpiresAt,
    ).toBeUndefined();
  });
});

describe('mapApiError', () => {
  /** Builds the ApiError that authInterceptor throws for a tpi-market problem+json response. */
  function apiError(
    detail: string,
    errors?: { field: string; message: string }[],
    slug = 'validation-error',
  ): ApiError {
    const problem = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: 'Bad Request',
      status: 400,
      detail,
      instance: '/api/market/courses/COURSE_PROG4_2026/catalog/manage',
      requestId: 'request-1',
      errors,
    } as ProblemDetails;
    return new ApiError(problem, problemTypeSlug(problem));
  }

  it('extracts the problem+json detail', () => {
    const { detail } = mapApiError(
      apiError('Stock cannot be reduced below units sold', undefined, 'offer-update-not-allowed'),
    );

    expect(detail).toBe('Stock cannot be reduced below units sold');
  });

  it('maps top-level field errors by name', () => {
    const { fieldErrors } = mapApiError(
      apiError(
        'Stock cannot be reduced below units sold',
        [{ field: 'totalStock', message: 'must not be lower than unitsSold' }],
        'offer-update-not-allowed',
      ),
    );

    expect(fieldErrors['totalStock']).toBe('must not be lower than unitsSold');
  });

  it('strips the configuration. prefix from nested field errors', () => {
    const { fieldErrors } = mapApiError(
      apiError('La solicitud contiene campos inválidos.', [
        { field: 'configuration.charges', message: 'Este campo es requerido' },
      ]),
    );

    expect(fieldErrors['charges']).toBe('Este campo es requerido');
    expect(fieldErrors['configuration.charges']).toBeUndefined();
  });

  it('returns an empty fieldErrors map when the problem has no errors', () => {
    const { fieldErrors } = mapApiError(apiError('Acceso denegado', undefined, 'access-denied'));

    expect(fieldErrors).toEqual({});
  });

  it('still reads a problem body that did not go through the interceptor', () => {
    const { detail, fieldErrors } = mapApiError(
      new HttpErrorResponse({
        status: 400,
        error: { detail: 'Invalid', errors: [{ field: 'coinPrice', message: 'must be positive' }] },
      }),
    );

    expect(detail).toBe('Invalid');
    expect(fieldErrors['coinPrice']).toBe('must be positive');
  });

  it('returns no detail and no field errors for an error without a body', () => {
    const { fieldErrors, detail } = mapApiError(new HttpErrorResponse({ status: 504 }));

    expect(fieldErrors).toEqual({});
    expect(detail).toBeUndefined();
  });
});

describe('CatalogManageService · resources through caseConverterInterceptor', () => {
  let service: CatalogManageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CatalogManageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('stays idle and issues no request when disabled', () => {
    TestBed.runInInjectionContext(() => service.templatesResource(() => false));

    TestBed.tick();

    http.expectNone(() => true);
  });

  it('fetches the templates when enabled and reads the snake_case BaseTemplateDto as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() => service.templatesResource());

    TestBed.tick();

    http.expectOne('/api/market/templates').flush([
      {
        template_id: 'tpl-boost-xp',
        item_type: 'BOOST_XP',
        name: 'Boost XP',
        default_coin_price: 120,
        parameters: [
          {
            name: 'durationMinutes',
            label: 'Duración',
            type: 'INTEGER',
            required: true,
            min_value: 1,
            allowed_values: ['TTL'],
            applies_when: { parameter: 'boostMode', value: 'TTL' },
          },
        ],
        default_configuration: { multiplier: 2, boost_mode: 'TTL', duration_minutes: 60 },
      },
    ]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()).toEqual([
      {
        templateId: 'tpl-boost-xp',
        itemType: 'BOOST_XP',
        name: 'Boost XP',
        defaultCoinPrice: 120,
        parameters: [
          {
            name: 'durationMinutes',
            label: 'Duración',
            type: 'INTEGER',
            required: true,
            minValue: 1,
            allowedValues: ['TTL'],
            appliesWhen: { parameter: 'boostMode', value: 'TTL' },
          },
        ],
        defaultConfiguration: { multiplier: 2, boostMode: 'TTL', durationMinutes: 60 },
      },
    ]);
  });

  it('reads the snake_case CourseCatalogManageDto list of the catalog as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));

    TestBed.tick();

    http.expectOne('/api/market/courses/C1/catalog/manage?page=0&size=100').flush(
      wireCatalogPage([
        {
          id: 7,
          course_id: 'C1',
          template_id: 'tpl-shield-base',
          item_type: 'SHIELD',
          name: 'Escudo Rúnico',
          coin_price: 350,
          total_stock: 10,
          available_stock: 7,
          units_sold: 3,
          limited_stock: true,
          active: true,
          publication_expires_at: '2026-10-11T18:30:00',
          configuration: {
            charges: 2,
            applicable_challenges: 'ALL',
            effect_summary: 'Absorbs 2 hits',
          },
          updated_at: '2026-10-04T10:00:00',
        },
      ]),
    );
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.[0]).toEqual({
      id: 7,
      courseId: 'C1',
      templateId: 'tpl-shield-base',
      itemType: 'SHIELD',
      name: 'Escudo Rúnico',
      coinPrice: 350,
      totalStock: 10,
      availableStock: 7,
      unitsSold: 3,
      limitedStock: true,
      active: true,
      publicationExpiresAt: '2026-10-11T18:30:00',
      configuration: { charges: 2, applicableChallenges: 'ALL', effectSummary: 'Absorbs 2 hits' },
      updatedAt: '2026-10-04T10:00:00',
    });
  });
});

describe('CatalogManageService · paged catalog', () => {
  const CATALOG_URL = '/api/market/courses/C1/catalog/manage';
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
  let service: CatalogManageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CatalogManageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends every filter in snake_case and leaves the empty ones out', () => {
    TestBed.runInInjectionContext(() =>
      service.catalogPageResource({
        courseId: () => 'C1',
        itemType: () => 'BOOST_XP',
        status: () => 'EXPIRED',
        q: () => '  rúnico ',
        sort: () => 'price_desc',
        page: () => 2,
        size: () => 10,
      }),
    );
    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(CATALOG_URL));
    expect(req.request.urlWithParams).toBe(
      `${CATALOG_URL}?item_type=BOOST_XP&status=EXPIRED&q=r%C3%BAnico&sort=price_desc&page=2&size=10`,
    );
    req.flush(wireCatalogPage([]));
  });

  it('asks for the first page with nothing else when no filter is set', () => {
    TestBed.runInInjectionContext(() =>
      service.catalogPageResource({ courseId: () => 'C1', q: () => '' }),
    );
    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(CATALOG_URL));
    expect(req.request.urlWithParams).toBe(`${CATALOG_URL}?page=0`);
    req.flush(wireCatalogPage([]));
  });

  it('sends the purpose with the search, the type and the page', () => {
    TestBed.runInInjectionContext(() =>
      service.catalogPageResource({
        courseId: () => 'C1',
        itemType: () => 'SHIELD',
        q: () => 'escudo',
        purpose: () => 'CHEST_PRIZE',
        page: () => 1,
        size: () => 6,
      }),
    );
    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(CATALOG_URL));
    expect(req.request.urlWithParams).toBe(
      `${CATALOG_URL}?item_type=SHIELD&q=escudo&purpose=CHEST_PRIZE&page=1&size=6`,
    );
    req.flush(wireCatalogPage([]));
  });

  it('reads one offer by id as camelCase and stays idle without both ids', async () => {
    const offerId = signal<number | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() =>
      service.catalogOfferResource(() => 'C1', offerId),
    );
    TestBed.tick();
    http.expectNone(() => true);

    offerId.set(42);
    TestBed.tick();
    const req = http.expectOne(`${CATALOG_URL}/42`);
    expect(req.request.method).toBe('GET');
    req.flush({ ...raw(42), units_sold: 3, publication_duration_minutes: 60 });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.id).toBe(42);
    expect(resource.value()?.unitsSold).toBe(3);
    expect(resource.value()?.publicationDurationMinutes).toBe(60);
  });

  it('keeps the 404 of an unknown offer as the resource error', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.catalogOfferResource(
        () => 'C1',
        () => 7,
      ),
    );
    TestBed.tick();
    http
      .expectOne(`${CATALOG_URL}/7`)
      .flush({ status: 404, title: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.error()).toBeTruthy();
    expect(isMarketNotFound(resource.error())).toBe(true);
  });

  it('stays idle without a course and re-fetches when a filter changes', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const course = signal<string | undefined>(undefined);
    const status = signal<'ALL' | 'ACTIVE'>('ALL');
    TestBed.runInInjectionContext(() => service.catalogPageResource({ courseId: course, status }));
    TestBed.tick();
    http.expectNone(() => true);

    course.set('C1');
    TestBed.tick();
    http.expectOne(`${CATALOG_URL}?status=ALL&page=0`).flush(wireCatalogPage([]));
    await appRef.whenStable();

    status.set('ACTIVE');
    TestBed.tick();
    http.expectOne(`${CATALOG_URL}?status=ACTIVE&page=0`).flush(wireCatalogPage([]));
  });

  it('reads the page envelope as camelCase', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.catalogPageResource({ courseId: () => 'C1' }),
    );
    TestBed.tick();
    http
      .expectOne(r => r.url.startsWith(CATALOG_URL))
      .flush(wireCatalogPage([raw(1)], { total: 41, size: 20, page: 1 }));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.content.length).toBe(1);
    expect(resource.value()?.page).toEqual({
      number: 1,
      size: 20,
      totalElements: 41,
      totalPages: 3,
    });
  });

  it('counts with a page of one', () => {
    TestBed.runInInjectionContext(() =>
      service.catalogTotalResource({
        courseId: () => 'C1',
        itemType: () => 'LIFE',
        status: () => 'ACTIVE',
      }),
    );
    TestBed.tick();

    http
      .expectOne(`${CATALOG_URL}?item_type=LIFE&status=ACTIVE&page=0&size=1`)
      .flush(wireCatalogPage([], { total: 4 }));
  });

  it('loads a course with a single page of offers', async () => {
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));
    TestBed.tick();

    http.expectOne(`${CATALOG_URL}?page=0&size=100`).flush(wireCatalogPage([raw(1), raw(2)]));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.map(offer => offer.id)).toEqual([1, 2]);
    expect(resource.hasValue()).toBe(true);
    expect(resource.isLoading()).toBe(false);
  });

  it('shares one walk among the sections asking for the same course at once', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const [first, second] = TestBed.runInInjectionContext(() => [
      service.catalogResource(() => 'C1'),
      service.catalogResource(() => 'C1'),
    ]);
    TestBed.tick();

    http.expectOne(`${CATALOG_URL}?page=0&size=100`).flush(wireCatalogPage([raw(1)]));
    await appRef.whenStable();

    expect(first.value()?.map(offer => offer.id)).toEqual([1]);
    expect(second.value()?.map(offer => offer.id)).toEqual([1]);
  });

  it('walks every page when the catalog is longer than one', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));
    TestBed.tick();

    http
      .expectOne(`${CATALOG_URL}?page=0&size=100`)
      .flush(wireCatalogPage([raw(1)], { total: 201 }));
    http
      .expectOne(`${CATALOG_URL}?page=1&size=100`)
      .flush(wireCatalogPage([raw(2)], { total: 201, page: 1 }));
    http
      .expectOne(`${CATALOG_URL}?page=2&size=100`)
      .flush(wireCatalogPage([raw(3)], { total: 201, page: 2 }));
    await appRef.whenStable();

    expect(resource.value()?.map(offer => offer.id)).toEqual([1, 2, 3]);
  });

  it('cancels the active page and stops walking when the resource is destroyed', () => {
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));
    TestBed.tick();
    http
      .expectOne(`${CATALOG_URL}?page=0&size=100`)
      .flush(wireCatalogPage([raw(1)], { total: 301 }));
    const pending = http.expectOne(`${CATALOG_URL}?page=1&size=100`);

    resource.destroy();

    expect(pending.cancelled).toBe(true);
    http.expectNone(() => true);
  });

  it('answers an empty list for a course without offers', async () => {
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));
    TestBed.tick();

    http.expectOne(`${CATALOG_URL}?page=0&size=100`).flush(wireCatalogPage([]));
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()).toEqual([]);
    expect(resource.hasValue()).toBe(true);
  });

  it('stops at the page that fails and reports the error', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));
    TestBed.tick();

    http
      .expectOne(`${CATALOG_URL}?page=0&size=100`)
      .flush(wireCatalogPage([raw(1)], { total: 201 }));
    http
      .expectOne(`${CATALOG_URL}?page=1&size=100`)
      .flush(null, { status: 503, statusText: 'Service Unavailable' });
    await appRef.whenStable();

    http.expectNone(() => true);
    expect(resource.error()).toBeTruthy();
    expect(resource.hasValue()).toBe(false);
  });

  it('reloads from the first page', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const resource = TestBed.runInInjectionContext(() => service.catalogResource(() => 'C1'));
    TestBed.tick();
    http.expectOne(`${CATALOG_URL}?page=0&size=100`).flush(wireCatalogPage([raw(1)]));
    await appRef.whenStable();

    resource.reload();
    TestBed.tick();

    http.expectOne(`${CATALOG_URL}?page=0&size=100`).flush(wireCatalogPage([raw(1), raw(2)]));
    await appRef.whenStable();
    expect(resource.value()?.length).toBe(2);
  });

  it('stays idle without a course', () => {
    TestBed.runInInjectionContext(() => service.catalogResource(() => undefined));
    TestBed.tick();

    http.expectNone(() => true);
  });
});

describe('CatalogManageService · wire format through caseConverterInterceptor', () => {
  const CATALOG_URL = '/api/market/courses/C1/catalog/manage';
  let service: CatalogManageService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CatalogManageService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends inactive duration and restart on the wire with no retired fields', () => {
    service
      .publish('C1', {
        templateId: 'shield',
        itemType: 'SHIELD',
        customName: 'Shield',
        coinPrice: 10,
        active: false,
        publicationDurationMinutes: 90,
        configuration: {
          itemType: 'SHIELD',
          charges: 1,
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
      })
      .subscribe();
    const publish = http.expectOne(CATALOG_URL);
    // The publish form shows a refusal above the form and on its fields.
    expect(publish.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    const body = publish.request.body as Record<string, unknown>;
    expect(body['active']).toBe(false);
    expect(body['publication_duration_minutes']).toBe(90);
    expect(body['publication_ttl_minutes']).toBeUndefined();
    expect(body['publication_expires_at']).toBeUndefined();
    publish.flush({ id: 7, item_type: 'SHIELD', configuration: {} });
    service
      .update('C1', 7, { publicationDurationMinutes: 90, restartPublication: true })
      .subscribe();
    const update = http.expectOne(CATALOG_URL + '/7');
    expect(update.request.body).toEqual({
      publication_duration_minutes: 90,
      restart_publication: true,
    });
    update.flush({ id: 7, item_type: 'SHIELD', configuration: {} });
  });

  it('sends the icon as icon_shape / icon_variant and reads it back', () => {
    let offer: CourseCatalogManageOffer | undefined;

    service
      .publish('C1', {
        templateId: 'tpl-life-potion',
        itemType: 'LIFE',
        customName: 'Vida',
        coinPrice: 100,
        configuration: { itemType: 'LIFE', livesGranted: 1 },
        iconShape: 3,
        iconVariant: 'emerald',
      })
      .subscribe(created => (offer = created));
    const request = http.expectOne(CATALOG_URL);

    const body = request.request.body as Record<string, unknown>;
    expect([body['icon_shape'], body['icon_variant']]).toEqual([3, 'emerald']);
    request.flush({
      id: 8,
      course_id: 'C1',
      template_id: 'tpl-life-potion',
      item_type: 'LIFE',
      name: 'Vida',
      coin_price: 100,
      units_sold: 0,
      limited_stock: false,
      active: true,
      configuration: { lives_granted: 1 },
      icon_shape: 3,
      icon_variant: 'emerald',
    });

    expect(offer?.icon).toEqual({ shape: 3, variant: 'emerald' });
  });

  it('clamps out-of-range icon_shape and falls back to default for unknown icon_variant over HTTP', () => {
    let offer: CourseCatalogManageOffer | undefined;

    service
      .publish('C1', {
        templateId: 'tpl-life-potion',
        itemType: 'LIFE',
        customName: 'Vida',
        coinPrice: 100,
        configuration: { itemType: 'LIFE', livesGranted: 2 },
      })
      .subscribe(created => (offer = created));
    http.expectOne(CATALOG_URL).flush({
      id: 9,
      course_id: 'C1',
      template_id: 'tpl-life-potion',
      item_type: 'LIFE',
      name: 'Vida',
      coin_price: 100,
      units_sold: 0,
      limited_stock: false,
      active: true,
      configuration: { lives_granted: 2 },
      icon_shape: 99,
      icon_variant: 'unknown-backend-enum',
    });

    expect(offer?.icon).toEqual({ shape: 3, variant: 'default' });
  });

  it('sends snake_case keys and maps the snake_case response back to the FE model', () => {
    let offer: CourseCatalogManageOffer | undefined;

    service
      .publish('C1', {
        templateId: 'tpl-shield-base',
        itemType: 'SHIELD',
        customName: 'Escudo Rúnico',
        coinPrice: 350,
        configuration: {
          itemType: 'SHIELD',
          charges: 2,
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
      })
      .subscribe(created => (offer = created));
    const request = http.expectOne(CATALOG_URL);

    expect(request.request.body).toEqual({
      template_id: 'tpl-shield-base',
      item_type: 'SHIELD',
      custom_name: 'Escudo Rúnico',
      coin_price: 350,
      configuration: {
        item_type: 'SHIELD',
        charges: 2,
        applicable_challenges: 'ALL',
        usable_in_exams: true,
      },
    });

    request.flush({
      id: 7,
      course_id: 'C1',
      template_id: 'tpl-shield-base',
      item_type: 'SHIELD',
      name: 'Escudo Rúnico',
      coin_price: 350,
      units_sold: 0,
      limited_stock: false,
      active: true,
      configuration: { charges: 2, applicable_challenges: 'ALL', effect_summary: 'Absorbs 2 hits' },
    });

    expect(offer?.id).toBe(7);
    expect(offer?.courseId).toBe('C1');
    expect(offer?.customName).toBe('Escudo Rúnico');
    expect(offer?.coinPrice).toBe(350);
    expect(offer?.unitsSold).toBe(0);
    expect(offer?.effectSummary).toBe('Absorbs 2 hits');
    const configuration = offer?.configuration;
    expect(configuration?.itemType === 'SHIELD' ? configuration.usableInExams : undefined).toBe(
      true,
    );
  });

  it('omits the intact legacy price from the actual PATCH body when toggling its status', () => {
    const offer: CourseCatalogManageOffer = {
      id: 7,
      courseId: 'C1',
      templateId: 'shield',
      itemType: 'SHIELD',
      customName: 'Legacy',
      coinPrice: 1234567,
      unitsSold: 0,
      icon: { shape: 1, variant: 'default' },
      active: true,
      configuration: {
        itemType: 'SHIELD',
        charges: 2,
        applicableChallenges: 'ALL',
        usableInExams: true,
      },
    };
    service.update('C1', 7, togglePayload(offer, false)).subscribe();
    const request = http.expectOne(`${CATALOG_URL}/7`);
    expect(request.request.method).toBe('PATCH');
    // The toggle and the edit form show their own message.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({ custom_name: 'Legacy', active: false });
    request.flush({ ...offer, active: false });
  });

  it('sends the PATCH body in snake_case and maps the snake_case response back', () => {
    let offer: CourseCatalogManageOffer | undefined;

    service
      .update('C1', 7, {
        customName: 'Escudo Nuevo',
        coinPrice: 400,
        totalStock: 20,
        unlimitedStock: false,
      })
      .subscribe(updated => (offer = updated));
    const request = http.expectOne(`${CATALOG_URL}/7`);

    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual({
      custom_name: 'Escudo Nuevo',
      coin_price: 400,
      total_stock: 20,
      unlimited_stock: false,
    });

    request.flush({
      id: 7,
      course_id: 'C1',
      template_id: 'tpl-shield-base',
      item_type: 'SHIELD',
      name: 'Escudo Nuevo',
      coin_price: 400,
      total_stock: 20,
      available_stock: 17,
      units_sold: 3,
      limited_stock: true,
      active: true,
      configuration: { charges: 2, applicable_challenges: 'ALL' },
    });

    expect(offer?.customName).toBe('Escudo Nuevo');
    expect(offer?.coinPrice).toBe(400);
    expect(offer?.totalStock).toBe(20);
    expect(offer?.availableStock).toBe(17);
    expect(offer?.unitsSold).toBe(3);
  });

  it('converts the snake_case problem+json error body to camelCase (requestId)', () => {
    let failure: HttpErrorResponse | undefined;

    service
      .publish('C1', {
        templateId: 'tpl-shield-base',
        itemType: 'SHIELD',
        customName: 'Escudo Rúnico',
        coinPrice: 350,
        configuration: {
          itemType: 'SHIELD',
          charges: 2,
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
      })
      .subscribe({ error: (error: HttpErrorResponse) => (failure = error) });
    http
      .expectOne(CATALOG_URL)
      .flush(
        { request_id: 'req-1', detail: 'Invalid' },
        { status: 400, statusText: 'Bad Request' },
      );

    expect((failure?.error as { requestId?: string }).requestId).toBe('req-1');
  });
});
