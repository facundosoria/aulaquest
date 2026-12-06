import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Injector, runInInjectionContext, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { PLATFORM_OVERVIEW_ENDPOINT, PlatformOverview } from './platform-overview.models';
import { PlatformOverviewService } from './platform-overview.service';

const SNAPSHOT: PlatformOverview = {
  generatedAt: '2026-10-27T12:00:00Z',
  riskDistribution: {
    status: 'AVAILABLE',
    enrollments: 3,
    levels: { RED: 1, YELLOW: 1, GREEN: 1 },
  },
  approvalRate: { status: 'AVAILABLE', pct: 70, resolvedChallenges: 10 },
};

describe('PlatformOverviewService', () => {
  let service: PlatformOverviewService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(PlatformOverviewService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('overviewResource_disabled_requestsNothing', () => {
    // GIVEN
    const enabled = signal(false);

    // WHEN
    runInInjectionContext(TestBed.inject(Injector), () => service.overviewResource(enabled));
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });

  it('overviewResource_enabled_readsTheSnapshotOfThePlatform', async () => {
    // GIVEN
    const enabled = signal(false);
    const resource = runInInjectionContext(TestBed.inject(Injector), () =>
      service.overviewResource(enabled),
    );

    // WHEN
    enabled.set(true);
    TestBed.tick();
    const request = http.expectOne(request => request.url.endsWith(PLATFORM_OVERVIEW_ENDPOINT));
    request.flush(SNAPSHOT);
    await new Promise<void>(resolve => setTimeout(resolve));

    // THEN
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(resource.value()).toEqual(SNAPSHOT);
  });
});
