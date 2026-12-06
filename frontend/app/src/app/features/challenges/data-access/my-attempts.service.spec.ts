import { HttpContext, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { firstValueFrom } from 'rxjs';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { MyAttemptsQuery } from './my-attempts.models';
import { MyAttemptsService } from './my-attempts.service';

describe('MyAttemptsService', () => {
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
  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('loads a single unified page and maps snake_case pagination without accepting a student id', async () => {
    const query = signal<MyAttemptsQuery>({
      page: 0,
      size: 12,
      search: 'Arrays & lists',
      status: '',
      type: '',
    });
    const resource = TestBed.runInInjectionContext(() =>
      TestBed.inject(MyAttemptsService).resource(query),
    );
    TestBed.tick();
    const request = http.expectOne(req => req.url.startsWith('/api/engine-challenge/attempts/me?'));
    const params = new URL(request.request.url, 'https://test.invalid').searchParams;
    expect(params.get('search')).toBe('Arrays & lists');
    expect(params.has('studentId')).toBe(false);
    request.flush({ content: [], page: 0, size: 12, total_elements: 25, total_pages: 3 });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.pagination.totalItems).toBe(25);
    expect(resource.value()?.pagination.pageSize).toBe(12);
    expect(resource.value()?.data).toEqual([]);
  });

  it('keeps global error handling enabled for existing callers by default', async () => {
    const resource = TestBed.runInInjectionContext(() =>
      TestBed.inject(MyAttemptsService).resource(() => ({
        page: 0,
        size: 12,
        search: '',
        status: '',
        type: '',
      })),
    );
    TestBed.tick();
    const request = http.expectOne(req => req.url.startsWith('/api/engine-challenge/attempts/me?'));
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    request.flush({}, { status: 503, statusText: 'Service Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.error()).toBeTruthy();
  });

  it('preserves an optional caller context so inline failure handling can suppress the global toast', async () => {
    const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
    const resource = TestBed.runInInjectionContext(() => {
      const service = TestBed.inject(MyAttemptsService);
      return service.resource(
        () => ({ page: 0, size: 48, search: '', status: 'COMPLETED', type: '' }),
        context,
      );
    });
    TestBed.tick();
    const request = http.expectOne(req => req.url.startsWith('/api/engine-challenge/attempts/me?'));
    expect(request.request.context).toBe(context);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({}, { status: 503, statusText: 'Service Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.error()).toBeTruthy();
  });

  it('sends nothing while the caller has no query, such as a role without own attempts', () => {
    TestBed.runInInjectionContext(() =>
      TestBed.inject(MyAttemptsService).resource(() => undefined),
    );
    TestBed.tick();
    http.expectNone(req => req.url.includes('/engine-challenge/attempts/me'));
  });

  it('asks a context factory for a fresh context on every request', () => {
    const factory = vi.fn(() => new HttpContext().set(SKIP_ERROR_TOAST, true));
    const query = signal<MyAttemptsQuery>({
      page: 0,
      size: 10,
      search: '',
      status: '',
      type: '',
    });
    TestBed.runInInjectionContext(() =>
      TestBed.inject(MyAttemptsService).resource(() => query(), factory),
    );
    TestBed.tick();
    const first = http.expectOne(req => req.url.startsWith('/api/engine-challenge/attempts/me?'));
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    first.flush({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 });

    query.set({ ...query(), page: 1 });
    TestBed.tick();
    const second = http.expectOne(req => req.url.includes('page=1'));
    expect(second.request.context).not.toBe(first.request.context);
    expect(second.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    second.flush({ content: [], page: 1, size: 10, totalElements: 0, totalPages: 0 });
  });

  it('cancels stale pages when filters change', () => {
    const query = signal<MyAttemptsQuery>({ page: 0, size: 12, search: '', status: '', type: '' });
    TestBed.runInInjectionContext(() => TestBed.inject(MyAttemptsService).resource(query));
    TestBed.tick();
    const previous = http.expectOne(req =>
      req.url.startsWith('/api/engine-challenge/attempts/me?'),
    );
    query.set({ ...query(), page: 1, type: 'PRACTICAL', status: 'STARTED' });
    TestBed.tick();
    expect(previous.cancelled).toBe(true);
    http
      .expectOne(
        req =>
          req.url.includes('page=1') &&
          req.url.includes('type=PRACTICAL') &&
          req.url.includes('status=STARTED'),
      )
      .flush({ content: [], page: 1, size: 12, total_elements: 0, total_pages: 0 });
  });

  describe('listAll', () => {
    const query = { size: 2, search: '', status: 'COMPLETED', type: '' } as const;
    const attempt = (challengeId: string): Record<string, unknown> => ({
      challenge_id: challengeId,
      course_id: 'course-1',
      title: null,
      type: null,
      detail: { status: 'COMPLETED' },
    });
    const isPage =
      (page: number) =>
      (req: { url: string }): boolean =>
        req.url.startsWith('/api/engine-challenge/attempts/me?') &&
        new URL(req.url, 'https://test.invalid').searchParams.get('page') === String(page);

    it('walks every page of the engine, which caps each one, and joins the attempts', async () => {
      const result = firstValueFrom(TestBed.inject(MyAttemptsService).listAll(query));

      http.expectOne(isPage(0)).flush({
        content: [attempt('a'), attempt('b')],
        page: 0,
        size: 2,
        total_elements: 3,
        total_pages: 2,
      });
      http
        .expectOne(isPage(1))
        .flush({ content: [attempt('c')], page: 1, size: 2, total_elements: 3, total_pages: 2 });

      expect((await result).map(item => item.challengeId)).toEqual(['a', 'b', 'c']);
    });

    it('asks once when everything fits in the first page, without the error toast when told so', async () => {
      const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
      const result = firstValueFrom(TestBed.inject(MyAttemptsService).listAll(query, context));

      const first = http.expectOne(isPage(0));
      expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(first.request.url).toContain('status=COMPLETED');
      first.flush({ content: [attempt('a')], page: 0, size: 2, total_elements: 1, total_pages: 1 });

      expect((await result).map(item => item.challengeId)).toEqual(['a']);
      http.expectNone(isPage(1));
    });

    it('fails as a whole when a later page fails, instead of returning a partial list', async () => {
      const result = firstValueFrom(TestBed.inject(MyAttemptsService).listAll(query));
      const settled = result.then(
        () => 'ok',
        () => 'error',
      );

      http
        .expectOne(isPage(0))
        .flush({ content: [attempt('a')], page: 0, size: 2, total_elements: 3, total_pages: 2 });
      http.expectOne(isPage(1)).flush({}, { status: 503, statusText: 'Service Unavailable' });

      expect(await settled).toBe('error');
    });
  });
});
