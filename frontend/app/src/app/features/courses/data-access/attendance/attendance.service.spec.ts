import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';
import { vi } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';

import { DEFAULT_ALERT_RULES } from './attendance.models';
import { AttendanceService } from './attendance.service';

type StubRequest = string | { url: string; context?: HttpContext } | undefined;
type StubOptions = { context?: HttpContext; params?: unknown } | undefined;

class HttpStub {
  resourceUrls: (string | undefined)[] = [];
  /** Whether each request skipped the global toast, in the order they were made. */
  quiet: boolean[] = [];
  captured: { method: string; endpoint: string; body?: unknown; params?: unknown }[] = [];
  nextGetResponse: unknown = [];

  resource<T>(urlFn: () => StubRequest): HttpResourceRef<T | undefined> {
    const request = urlFn();
    this.resourceUrls.push(typeof request === 'object' ? request.url : request);
    if (typeof request === 'object') this.track(request);
    return {} as HttpResourceRef<T | undefined>;
  }

  get<T>(endpoint: string, options?: StubOptions): Observable<T> {
    const entry: { method: string; endpoint: string; body?: unknown; params?: unknown } = {
      method: 'GET',
      endpoint,
    };
    if (options?.params !== undefined) {
      entry.params = options.params;
    }
    this.captured.push(entry);
    this.track(options);
    return of(this.nextGetResponse as T);
  }

  post<T>(endpoint: string, body: unknown, options?: StubOptions): Observable<T> {
    this.captured.push({ method: 'POST', endpoint, body });
    this.track(options);
    return of({} as T);
  }

  put<T>(endpoint: string, body: unknown, options?: StubOptions): Observable<T> {
    this.captured.push({ method: 'PUT', endpoint, body });
    this.track(options);
    return of({} as T);
  }

  patch<T>(endpoint: string, body: unknown, options?: StubOptions): Observable<T> {
    this.captured.push({ method: 'PATCH', endpoint, body });
    this.track(options);
    return of({} as T);
  }

  delete<T>(endpoint: string, options?: StubOptions): Observable<T> {
    this.captured.push({ method: 'DELETE', endpoint });
    this.track(options);
    return of(undefined as T);
  }

  private track(options: StubOptions): void {
    this.quiet.push(options?.context?.get(SKIP_ERROR_TOAST) === true);
  }
}

describe('AttendanceService', () => {
  let http: HttpStub;
  let service: AttendanceService;
  const base = '/course/course-cohorts/cohort-1/attendance';

  beforeEach(() => {
    http = new HttpStub();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: http }],
    });
    service = TestBed.inject(AttendanceService);
  });

  it('reads the settings of the cohort, and nothing while there is no cohort', () => {
    service.settings(() => 'cohort-1');
    service.settings(() => undefined);

    expect(http.resourceUrls).toEqual([`${base}/settings`, undefined]);
  });

  it('replaces the settings with a PUT', () => {
    service.updateSettings('cohort-1', {
      entryMode: 'KEYS',
      nextStudentKey: 'ArrowDown',
      absenceThresholdType: 'COUNT',
      absenceThresholdCount: 3,
      absenceThresholdPercent: 25,
      qrStepSeconds: 4,
      alertRules: [...DEFAULT_ALERT_RULES],
    });

    expect(http.captured[0].method).toBe('PUT');
    expect(http.captured[0].endpoint).toBe(`${base}/settings`);
  });

  it('manages statuses under the cohort', () => {
    service.createStatus('cohort-1', { name: 'Tarde', letter: 'T', color: 'AMBER' });
    service.updateStatus('cohort-1', 's 1', { active: false });
    service.deleteStatus('cohort-1', 's 1');
    service.deleteStatus('cohort-1', 's 1', true);

    expect(http.captured.map(call => `${call.method} ${call.endpoint}`)).toEqual([
      `POST ${base}/statuses`,
      `PATCH ${base}/statuses/s%201`,
      `DELETE ${base}/statuses/s%201`,
      `DELETE ${base}/statuses/s%201?force=true`,
    ]);
  });

  it('looks for the classes of one day and creates classes', () => {
    service.classesOfDay('cohort-1', '2026-10-15');
    service.createClass('cohort-1', { method: 'MANUAL', label: 'Mañana' });

    expect(http.captured[0]).toEqual({
      method: 'GET',
      endpoint: `${base}/classes?date=2026-10-15&size=100`,
    });
    expect(http.captured[1]).toEqual({
      method: 'POST',
      endpoint: `${base}/classes`,
      body: { method: 'MANUAL', label: 'Mañana' },
    });
  });

  it('unwraps content when classesOfDay receives a paginated response', () => {
    const sampleClass = {
      id: 'c-1',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-15',
      method: 'MANUAL',
      status: 'OPEN',
    };
    http.nextGetResponse = {
      content: [sampleClass],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    };

    let result: unknown;
    service.classesOfDay('cohort-1', '2026-10-15').subscribe(res => {
      result = res;
    });

    expect(result).toEqual([sampleClass]);
  });

  it('queries paginated classes with parameters', () => {
    service.classes('cohort-1', { date: '2026-10-15', page: 2, size: 10 });

    expect(http.captured[0]).toEqual({
      method: 'GET',
      endpoint: `${base}/classes`,
      params: { date: '2026-10-15', page: 2, size: 10 },
    });
  });

  it('reads a class without a cohort in the path and saves records in bulk', () => {
    service.classDetail(() => 'class-1');
    service.saveRecords('class-1', [{ studentId: 'st-1', statusId: 'present' }]);
    service.history(() => 'cohort-1');

    expect(http.resourceUrls).toEqual(['/course/attendance/classes/class-1', `${base}/history`]);
    expect(http.captured[0]).toEqual({
      method: 'PUT',
      endpoint: '/course/attendance/classes/class-1/records',
      body: { records: [{ studentId: 'st-1', statusId: 'present' }] },
    });
  });

  it('reads the histories without the global toast: their screens show the failure', () => {
    service.history(() => 'cohort-1');
    service.myHistory(() => 'cohort-1');

    expect(http.resourceUrls).toEqual([`${base}/history`, `${base}/me`]);
    expect(http.quiet).toEqual([true, true]);
  });

  it('reads the history of the student and the ranking of the cohort', () => {
    service.myHistory(() => 'cohort-1');
    service.ranking(() => 'cohort-1');
    service.ranking(() => undefined);

    expect(http.resourceUrls).toEqual([`${base}/me`, `${base}/ranking`, undefined]);
  });

  it('closes and reopens a QR class and asks for its code', () => {
    service.closeClass('class-1');
    service.reopenClass('class-1');
    service.qrToken('class-1');

    expect(http.captured.map(call => `${call.method} ${call.endpoint}`)).toEqual([
      'POST /course/attendance/classes/class-1/close',
      'POST /course/attendance/classes/class-1/reopen',
      'GET /course/attendance/classes/class-1/qr',
    ]);
  });

  it('closes a class on exit with a request that outlives the page', () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response());

    service.closeClassOnExit('class-1');

    expect(fetchSpy).toHaveBeenCalledTimes(1);
    const [url, init] = fetchSpy.mock.calls[0] as [string, RequestInit];
    expect(url.endsWith('/course/attendance/classes/class-1/close')).toBe(true);
    expect(init.method).toBe('POST');
    expect(init.keepalive).toBe(true);
    expect(init.credentials).toBe('include');
    fetchSpy.mockRestore();
  });

  it('reads the live state with the optional filters', () => {
    service.live('class-1');
    service.live('class-1', 'HIGH', 'EXTERNAL');

    expect(http.captured.map(call => call.endpoint)).toEqual([
      '/course/attendance/classes/class-1/live',
      '/course/attendance/classes/class-1/live?level=HIGH&network=EXTERNAL',
    ]);
  });

  it('reviews an alert, naming the student only when one is chosen', () => {
    service.resolveAlert('class-1', 'alert-1', 'CONFIRM_PRESENT');
    service.resolveAlert('class-1', 'alert-1', 'SET_ABSENT', 'st-2');

    expect(http.captured[0].body).toEqual({ action: 'CONFIRM_PRESENT' });
    expect(http.captured[1].body).toEqual({ action: 'SET_ABSENT', studentId: 'st-2' });
    expect(http.captured[1].endpoint).toBe(
      '/course/attendance/classes/class-1/alerts/alert-1/resolve',
    );
  });

  it('claims through the public route and confirms through the student route', () => {
    service.claim('class-1', 'token');
    service.currentClaim();
    service.confirm();

    expect(http.captured[0]).toEqual({
      method: 'POST',
      endpoint: '/course/public/attendance/claims',
      body: { classId: 'class-1', token: 'token' },
    });
    expect(http.captured[1]).toEqual({ method: 'GET', endpoint: '/course/attendance/claim' });
    expect(http.captured[2].endpoint).toBe('/course/attendance/confirm');
  });

  it('never shows the global toast: every screen explains the failure itself', () => {
    service.settings(() => 'cohort-1');
    service.classDetail(() => 'class-1');
    service.history(() => 'cohort-1');
    service.myHistory(() => 'cohort-1');
    service.ranking(() => 'cohort-1');
    service.updateSettings('cohort-1', {} as never);
    service.createStatus('cohort-1', {} as never);
    service.updateStatus('cohort-1', 'status-1', {});
    service.deleteStatus('cohort-1', 'status-1');
    service.deleteStatus('cohort-1', 'status-1', true);
    service.classesOfDay('cohort-1', '2026-10-28');
    service.classes('cohort-1');
    service.createClass('cohort-1', {} as never);
    service.saveRecords('class-1', []);
    service.saveStudentObservation('cohort-1', 'st-1', 'nota');
    service.closeClass('class-1');
    service.reopenClass('class-1');
    service.qrToken('class-1');
    service.live('class-1');
    service.resolveAlert('class-1', 'alert-1', 'CONFIRM_PRESENT');
    service.claim('class-1', 'token');
    service.currentClaim();
    service.confirm();

    expect(http.quiet.length).toBe(23);
    expect(http.quiet.every(Boolean)).toBe(true);
  });
});
