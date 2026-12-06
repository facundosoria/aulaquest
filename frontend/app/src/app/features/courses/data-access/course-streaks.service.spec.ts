import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { camelToSnake, transformKeys } from '../../../core/utils/case-converter.util';
import { CourseStreaksService } from './course-streaks.service';
import { streakProgressFixture, streakSettingsFixture } from './course-streaks.testing';

const settle = async (): Promise<void> => {
  await new Promise(resolve => setTimeout(resolve));
  TestBed.tick();
};

describe('CourseStreaksService', () => {
  let service: CourseStreaksService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CourseStreaksService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('keeps both reads idle without a cohort or course', () => {
    TestBed.runInInjectionContext(() => {
      service.settingsResource(() => undefined);
      service.progressResource(() => undefined);
    });
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('reads settings reactively with encoded cohort ids and camelCase response fields', async () => {
    const id = signal('cohort/1');
    const resource = TestBed.runInInjectionContext(() => service.settingsResource(id));
    TestBed.tick();
    const request = http.expectOne('/api/course/course-cohorts/cohort%2F1/streak-settings');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(transformKeys(streakSettingsFixture(), camelToSnake) as Record<string, unknown>);
    await settle();
    expect(resource.value()).toEqual(streakSettingsFixture());
    id.set('cohort-2');
    TestBed.tick();
    http
      .expectOne('/api/course/course-cohorts/cohort-2/streak-settings')
      .flush(streakSettingsFixture());
  });

  it('PUTs the complete settings in snake_case without If-Match', () => {
    const settings = streakSettingsFixture();
    settings.dailyGoal.enabled = true;
    let saved: unknown;
    service.saveSettings('c/1', settings).subscribe(value => {
      saved = value;
    });
    const request = http.expectOne('/api/course/course-cohorts/c%2F1/streak-settings');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual(transformKeys(settings, camelToSnake));
    expect(request.request.headers.has('If-Match')).toBe(false);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(transformKeys(settings, camelToSnake) as Record<string, unknown>);
    expect(saved).toEqual(settings);
  });

  it('reads current student streaks from Engine using only the session identity', async () => {
    const resource = TestBed.runInInjectionContext(() => service.progressResource(() => 'c/1'));
    TestBed.tick();
    const request = http.expectOne('/api/engine-challenge/courses/c%2F1/streaks/me');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.params.keys()).toEqual([]);
    request.flush(transformKeys(streakProgressFixture(), camelToSnake) as Record<string, unknown>);
    await settle();
    expect(resource.value()).toEqual(streakProgressFixture());
  });

  for (const status of [400, 403, 404]) {
    it(`preserves settings load and save errors (${status}) for the screen`, async () => {
      const resource = TestBed.runInInjectionContext(() => service.settingsResource(() => 'c1'));
      TestBed.tick();
      http
        .expectOne('/api/course/course-cohorts/c1/streak-settings')
        .flush({}, { status, statusText: 'Rejected' });
      await settle();
      expect((resource.error() as HttpErrorResponse).status).toBe(status);
      let failure: HttpErrorResponse | undefined;
      service.saveSettings('c1', streakSettingsFixture()).subscribe({
        error: (error: unknown) => {
          if (error instanceof HttpErrorResponse) failure = error;
        },
      });
      http
        .expectOne('/api/course/course-cohorts/c1/streak-settings')
        .flush({}, { status, statusText: 'Rejected' });
      expect(failure?.status).toBe(status);
    });
  }

  it('preserves a failed progress read and can retry it', async () => {
    const resource = TestBed.runInInjectionContext(() => service.progressResource(() => 'c1'));
    TestBed.tick();
    http
      .expectOne('/api/engine-challenge/courses/c1/streaks/me')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(resource.error()).toBeTruthy();
    resource.reload();
    TestBed.tick();
    http.expectOne('/api/engine-challenge/courses/c1/streaks/me').flush(streakProgressFixture());
    await settle();
    expect(resource.value()).toEqual(streakProgressFixture());
  });
});
