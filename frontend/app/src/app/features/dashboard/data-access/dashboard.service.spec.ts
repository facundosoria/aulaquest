import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { DashboardService } from './dashboard.service';

describe('DashboardService', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reads the active courses quietly, and only while enabled', () => {
    const enabled = signal(false);
    TestBed.runInInjectionContext(() => TestBed.inject(DashboardService).activeCohorts(enabled));
    TestBed.tick();
    http.expectNone(() => true);

    enabled.set(true);
    TestBed.tick();
    const request = http.expectOne('/api/course/course-cohorts/me?page=0&size=10&status=ACTIVE');
    // The homes show their own error state.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('asks for as many courses as the home picks from', () => {
    TestBed.runInInjectionContext(() =>
      TestBed.inject(DashboardService).activeCohorts(
        () => true,
        () => 20,
      ),
    );
    TestBed.tick();

    http
      .expectOne('/api/course/course-cohorts/me?page=0&size=20&status=ACTIVE')
      .flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  });
});
