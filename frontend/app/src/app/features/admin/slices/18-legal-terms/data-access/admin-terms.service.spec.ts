import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { AdminTermsService } from './admin-terms.service';

describe('AdminTermsService', () => {
  let service: AdminTermsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      // The real case-converter interceptor is included on purpose: it is what
      // mangles Role-enum keys (STUDENT -> _s_t_u_d_e_n_t) unless create/update
      // opt out of it, and the tests below assert against that actual bug.
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(AdminTermsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('creates a draft with POST /admin/legal/terms-versions, sending version_code/change_summary and role keys untouched', () => {
    let created: unknown;
    service
      .create({
        versionCode: 'v2',
        sections: { STUDENT: { es: 'texto' }, PROFESSOR: {}, GESTOR: {}, ADMIN: {} },
        changeSummary: { es: 'resumen' },
      })
      .subscribe(result => (created = result));
    const req = http.expectOne('/api/users/admin/legal/terms-versions');
    expect(req.request.method).toBe('POST');
    // The editor shows a failed save itself.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    // Regression: sections/change_summary must bypass the app's case-converter
    // interceptor (STUDENT/PROFESSOR/... are Role enum keys, not camelCase fields -
    // the interceptor's camelToSnake mangles all-caps keys into "_s_t_u_d_e_n_t").
    expect(req.request.body).toEqual({
      version_code: 'v2',
      sections: { STUDENT: { es: 'texto' }, PROFESSOR: {}, GESTOR: {}, ADMIN: {} },
      change_summary: { es: 'resumen' },
    });
    // Regression: the backend's create endpoint answers 201 with only `{ id }`, not the
    // full version - create() must not assume a full resource comes back.
    req.flush({ id: 'new1' }, { status: 201, statusText: 'Created' });
    expect(created).toEqual({ id: 'new1' });
  });

  it('omits version_code when the draft has none yet (blank), instead of sending ""', () => {
    service
      .create({
        versionCode: '',
        sections: { STUDENT: { es: 'texto' }, PROFESSOR: {}, GESTOR: {}, ADMIN: {} },
        changeSummary: { es: 'resumen' },
      })
      .subscribe();
    const req = http.expectOne('/api/users/admin/legal/terms-versions');
    // Regression: `""` made the backend answer 400 VALIDATION_REQUIRED on version_code, which the
    // page showed as the misleading "falta algo en el idioma de resguardo".
    expect(req.request.body).not.toHaveProperty('version_code');
    req.flush({ id: 'new1' }, { status: 201, statusText: 'Created' });
  });

  it('updates a draft with PATCH /admin/legal/terms-versions/{id}, without version_code', () => {
    let completed = false;
    let errored: unknown;
    service
      .update('d1', {
        sections: { STUDENT: { es: 'texto' }, PROFESSOR: {}, GESTOR: {}, ADMIN: {} },
        changeSummary: { es: 'resumen' },
      })
      .subscribe({ next: () => (completed = true), error: (e: unknown) => (errored = e) });
    const req = http.expectOne('/api/users/admin/legal/terms-versions/d1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({
      sections: { STUDENT: { es: 'texto' }, PROFESSOR: {}, GESTOR: {}, ADMIN: {} },
      change_summary: { es: 'resumen' },
    });
    // Regression: the backend's edit endpoint answers 204 No Content with an empty body -
    // update() must not crash trying to parse a version out of it (that crash was the
    // "No pudimos guardar el borrador" bug reported when editing an existing draft).
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(errored).toBeUndefined();
    expect(completed).toBe(true);
  });

  it('schedules a version with POST .../{id}/schedule, whose 200 reply has no body', () => {
    let errored: unknown;
    service
      .schedule('d1', { effectiveFrom: '2026-01-01T00:00:00Z' })
      .subscribe({ error: (e: unknown) => (errored = e) });
    const req = http.expectOne('/api/users/admin/legal/terms-versions/d1/schedule');
    expect(req.request.method).toBe('POST');
    req.flush(null, { status: 200, statusText: 'OK' });
    expect(errored).toBeUndefined();
  });

  it('cancels a scheduled version with POST .../{id}/cancel, whose 200 reply has no body', () => {
    let errored: unknown;
    service.cancel('s1').subscribe({ error: (e: unknown) => (errored = e) });
    const req = http.expectOne('/api/users/admin/legal/terms-versions/s1/cancel');
    expect(req.request.method).toBe('POST');
    req.flush(null, { status: 200, statusText: 'OK' });
    expect(errored).toBeUndefined();
  });

  it('deletes a never-scheduled draft with DELETE', () => {
    service.deleteDraft('d1').subscribe();
    const req = http.expectOne('/api/users/admin/legal/terms-versions/d1');
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
  });

  it('patches the legal settings', () => {
    service.updateSettings({ minDaysBetweenVersions: 10 }).subscribe();
    const req = http.expectOne('/api/users/admin/legal/settings');
    expect(req.request.method).toBe('PATCH');
    // minDaysBetweenVersions is a plain camelCase field, so the app-wide
    // interceptor converts it the normal way (unlike sections/change_summary above).
    expect(req.request.body).toEqual({ min_days_between_versions: 10 });
    req.flush({});
  });

  it('reads the versions without a global toast, the page shows a failure itself', () => {
    const resource = TestBed.runInInjectionContext(() => service.versionsResource());
    TestBed.tick();
    const req = http.expectOne('/api/users/admin/legal/terms-versions');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush([]);
    resource.destroy();
  });

  describe('auditResource', () => {
    const query = (url: string): boolean => url.startsWith('/api/users/admin/legal/terms-audit');
    const ask = (filters: object, page = 0): URLSearchParams => {
      const resource = TestBed.runInInjectionContext(() =>
        service.auditResource(() => ({
          filters: { action: '', version: '', user: '', role: '', from: '', to: '', ...filters },
          page,
          size: 10,
        })),
      );
      TestBed.tick();
      const req = http.expectOne(r => query(r.url));
      // The audit panel shows a failed read in its own callout.
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      const params = new URLSearchParams(req.request.urlWithParams.split('?')[1] ?? '');
      req.flush({ content: [], page, size: 10, totalElements: 0, totalPages: 0 });
      resource.destroy();
      return params;
    };

    it('asks only for what was filled in, as the log expects it', () => {
      expect(ask({}).toString()).toBe('page=0&size=10');

      const params = ask(
        {
          action: 'REJECTED',
          version: ' 1.0.4 ',
          user: 'sol',
          role: 'STUDENT',
          from: '2026-10-01',
          to: '2026-10-31',
        },
        2,
      );

      expect(Object.fromEntries(params)).toEqual({
        page: '2',
        size: '10',
        action: 'REJECTED',
        version: '1.0.4',
        user: 'sol',
        role: 'STUDENT',
        // Local midnights, the days the date fields show, whatever the zone the tests run in.
        from: new Date(2026, 9, 1).toISOString(),
        // The last day counts whole: the log is read up to the start of the next one.
        to: new Date(2026, 10, 1).toISOString(),
      });
    });

    it('reads the picked days in local time, not as UTC days', () => {
      const params = ask({ from: '2026-11-03', to: '2026-11-03' });
      const from = new Date(params.get('from')!);
      const to = new Date(params.get('to')!);

      // From the local start of the 3rd: nothing of the evening before.
      expect([from.getDate(), from.getHours(), from.getMinutes()]).toEqual([3, 0, 0]);
      // Up to the local start of the 4th: the whole evening of the 3rd is in.
      expect([to.getDate(), to.getHours(), to.getMinutes()]).toEqual([4, 0, 0]);
    });

    it('asks for nothing while the audit is closed', () => {
      TestBed.runInInjectionContext(() => service.auditResource(() => undefined));
      TestBed.tick();

      http.expectNone(r => query(r.url));
    });
  });
});
