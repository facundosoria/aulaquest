import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { QuestionEditorService } from './question-editor.service';

describe('QuestionEditorService wire contract', () => {
  let service: QuestionEditorService;
  let controller: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(QuestionEditorService);
    controller = TestBed.inject(HttpTestingController);
  });
  afterEach(() => controller.verify());
  it('scopes suggestions to the cohort and cancels a superseded prefix', async () => {
    const query = signal({ cohortId: 'cohort-1', prefix: 'ja' });
    const resource = TestBed.runInInjectionContext(() => service.tags(query));
    TestBed.tick();
    const previous = controller.expectOne('/api/community/cohorts/cohort-1/tags?q=ja');
    query.set({ cohortId: 'cohort-2', prefix: 'sp' });
    TestBed.tick();
    expect(previous.cancelled).toBe(true);
    controller
      .expectOne('/api/community/cohorts/cohort-2/tags?q=sp')
      .flush([{ id: 'spring', normalized_name: 'spring' }]);
    await Promise.resolve();
    expect(resource.value()?.[0].normalizedName).toBe('spring');
  });
  it('keeps suggestion failures inline and supports an explicit retry', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      service.tags(() => ({ cohortId: 'cohort-1', prefix: 'ja' })),
    );
    TestBed.tick();
    const request = controller.expectOne('/api/community/cohorts/cohort-1/tags?q=ja');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({}, { status: 503, statusText: 'Unavailable' });
    await Promise.resolve();
    expect(resource.error()).toBeTruthy();
    resource.reload();
    TestBed.tick();
    controller.expectOne('/api/community/cohorts/cohort-1/tags?q=ja').flush([]);
    await Promise.resolve();
    expect(resource.error()).toBeUndefined();
    expect(resource.value()).toEqual([]);
  });
});
