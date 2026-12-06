import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { environment } from '../../../../environments/environment';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../core/interceptors/case-converter.interceptor';
import { CourseChallengesCalibrationService } from './course-challenges-api';

describe('CourseChallengesCalibrationService', () => {
  let http: HttpTestingController;
  let service: CourseChallengesCalibrationService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CourseChallengesCalibrationService);
  });

  afterEach(() => http.verify());

  it('reads the challenges of the course in their wire casing, without the global toast', async () => {
    const resource = TestBed.runInInjectionContext(() => service.challengesResource(() => 'c1'));
    TestBed.tick();

    const request = http.expectOne('/api/llm/courses/c1/calibration/challenges');
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    request.flush({ challenges: [{ challenge_id: 'r1', governing: 'OWN' }] });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(resource.value()?.challenges[0].challenge_id).toBe('r1');
  });

  it('stays idle without a course', () => {
    TestBed.runInInjectionContext(() => service.challengesResource(() => undefined));
    TestBed.runInInjectionContext(() => service.titlesResource(() => undefined));
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('names the challenges with the titles Roadmap has, skipping the ones without a title', async () => {
    const titles = TestBed.runInInjectionContext(() => service.titlesResource(() => 'c1'));
    TestBed.tick();

    http.expectOne(`${environment.apiUrl}/roadmap/courses/c1/challenges`).flush({
      data: [
        { challengeId: 'r1', title: 'Parser' },
        { challengeId: 'r2', title: null },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect([...(titles.value() ?? [])]).toEqual([['r1', 'Parser']]);
  });

  it('keeps going without names when Roadmap fails', async () => {
    const titles = TestBed.runInInjectionContext(() => service.titlesResource(() => 'c1'));
    TestBed.tick();

    http
      .expectOne(`${environment.apiUrl}/roadmap/courses/c1/challenges`)
      .flush(null, { status: 503, statusText: 'Service Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(titles.value()?.size).toBe(0);
    expect(titles.error()).toBeUndefined();
  });
});
