import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, Injector, runInInjectionContext } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CourseRubricPacksService } from './catalogs-api';

describe('calibration catalog services (wire contract)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /** Runs the pending resource requests. */
  function flushResources(): void {
    TestBed.inject(ApplicationRef).tick();
    TestBed.tick();
  }

  it('reads the packs of the course and one pack, idle without a course', () => {
    const packs = TestBed.inject(CourseRubricPacksService);
    const injector = TestBed.inject(Injector);
    runInInjectionContext(injector, () => packs.packsResource(() => 'c1'));
    runInInjectionContext(injector, () =>
      packs.packResource(() => ({ courseId: 'c1', versionId: 'p1' })),
    );
    runInInjectionContext(injector, () => packs.packResource(() => undefined));
    flushResources();

    http.expectOne('/api/llm/courses/c1/rubric-packs').flush({ items: [] });
    http.expectOne('/api/llm/courses/c1/rubric-packs/p1').flush({});
  });

  it('retires a published pack with DELETE, quiet: the screen explains a refusal', () => {
    TestBed.inject(CourseRubricPacksService).retire('c1', 'p 1').subscribe();

    const request = http.expectOne('/api/llm/courses/c1/rubric-packs/p%201');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null, { status: 204, statusText: 'No Content' });
  });
});
