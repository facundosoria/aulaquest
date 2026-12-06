import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CatalogSummaryService, MAX_SUMMARY_COURSE_IDS } from './catalog-summary.service';

const SUMMARY_URL = '/api/market/courses/catalog/summary';

describe('CatalogSummaryService · summaryResource', () => {
  let service: CatalogSummaryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CatalogSummaryService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('stays idle without course ids', () => {
    TestBed.runInInjectionContext(() => service.summaryResource(() => []));

    TestBed.tick();

    http.expectNone(() => true);
  });

  it('requests every id of the page in one call, de-duplicated and encoded', () => {
    TestBed.runInInjectionContext(() => service.summaryResource(() => ['c-1', 'c 2', 'c-1']));

    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(SUMMARY_URL));
    expect(req.request.method).toBe('GET');
    expect(req.request.urlWithParams).toBe(`${SUMMARY_URL}?courseIds=c-1,c%202`);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush([]);
  });

  it(`never asks for more than ${MAX_SUMMARY_COURSE_IDS} ids`, () => {
    const ids = Array.from({ length: MAX_SUMMARY_COURSE_IDS + 5 }, (_, i) => `c-${i}`);
    TestBed.runInInjectionContext(() => service.summaryResource(() => ids));

    TestBed.tick();

    const req = http.expectOne(r => r.url.startsWith(SUMMARY_URL));
    expect(req.request.urlWithParams.split('=')[1]?.split(',').length).toBe(MAX_SUMMARY_COURSE_IDS);
    req.flush([]);
  });

  it('reads the snake_case wire format as camelCase and re-fetches when the ids change', async () => {
    const appRef = TestBed.inject(ApplicationRef);
    const ids = signal(['c-1']);
    const resource = TestBed.runInInjectionContext(() => service.summaryResource(ids));
    TestBed.tick();
    http
      .expectOne(r => r.url.startsWith(SUMMARY_URL))
      .flush([{ course_id: 'c-1', active_offers: 2, inactive_offers: 1, last_updated_at: null }]);
    await appRef.whenStable();
    expect(resource.value()?.[0]?.activeOffers).toBe(2);

    ids.set(['c-2']);
    TestBed.tick();
    http
      .expectOne(r => r.url.startsWith(SUMMARY_URL))
      .flush([
        {
          course_id: 'c-2',
          active_offers: 5,
          inactive_offers: 0,
          last_updated_at: '2026-10-04T10:00:00',
        },
      ]);
    await appRef.whenStable();
    expect(resource.value()?.[0]).toEqual({
      courseId: 'c-2',
      activeOffers: 5,
      inactiveOffers: 0,
      lastUpdatedAt: '2026-10-04T10:00:00',
    });
  });
});
