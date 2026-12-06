import {
  HttpResourceRef,
  HttpResourceRequest,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { HttpGenericService, RequestOptions } from '../../../../../core/http/http-generic.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import {
  authInterceptor,
  SKIP_ERROR_TOAST,
} from '../../../../../core/interceptors/auth.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import {
  ALERT_THRESHOLDS_ENDPOINT,
  ALERTS_ENDPOINT,
  AlertPageQuery,
  AlertThresholdRequest,
  MANUAL_ALERTS_ENDPOINT,
  ManualAlertRequest,
} from './alerts.models';
import { AlertsService } from './alerts.service';
import { SKIP_ADMIN_ERROR_NOTIFICATION } from '../../08-resilience-error-api';

interface CapturedCall {
  method: 'POST' | 'PUT' | 'DELETE';
  endpoint: string;
  body?: unknown;
  options?: RequestOptions;
}

class HttpGenericServiceStub {
  readonly capturedCalls: CapturedCall[] = [];
  readonly capturedResourceFns: (() => string | HttpResourceRequest | undefined)[] = [];

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    this.capturedResourceFns.push(urlOrRequestFn);
    return {
      value: signal<T | undefined>(undefined),
      isLoading: signal(false),
      error: signal(null),
      status: signal('idle'),
      reload: () => true,
    } as unknown as HttpResourceRef<T | undefined>;
  }

  post<T, B>(endpoint: string, body: B, options?: RequestOptions): Observable<T> {
    this.capturedCalls.push({ method: 'POST', endpoint, body, options });
    return of(body as unknown as T);
  }

  put<T, B>(endpoint: string, body: B, options?: RequestOptions): Observable<T> {
    this.capturedCalls.push({ method: 'PUT', endpoint, body, options });
    return of(body as unknown as T);
  }

  delete<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.capturedCalls.push({ method: 'DELETE', endpoint, options });
    return of({} as T);
  }
}

describe('AlertsService', () => {
  let httpStub: HttpGenericServiceStub;
  let service: AlertsService;

  beforeEach(() => {
    httpStub = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [AlertsService, { provide: HttpGenericService, useValue: httpStub }],
    });
    service = TestBed.inject(AlertsService);
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  it('deletes only the selected alert and leaves error feedback to the page', () => {
    service.deleteAlert('alert/one').subscribe();
    const call = httpStub.capturedCalls[0];
    expect(call.method).toBe('DELETE');
    expect(call.endpoint).toBe(`${ALERTS_ENDPOINT}/alert%2Fone`);
    expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(call.options?.context?.get(SKIP_ADMIN_ERROR_NOTIFICATION)).toBe(true);
  });

  it('deletes only the selected manual alert and leaves error feedback to the page', () => {
    service.deleteManualAlert('manual/one').subscribe();
    const call = httpStub.capturedCalls[0];
    expect(call.method).toBe('DELETE');
    expect(call.endpoint).toBe(`${MANUAL_ALERTS_ENDPOINT}/manual%2Fone`);
    expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(call.options?.context?.get(SKIP_ADMIN_ERROR_NOTIFICATION)).toBe(true);
  });

  describe('thresholdsResource', () => {
    it('configures resource URL without courseId filter', () => {
      service.thresholdsResource();
      expect(httpStub.capturedResourceFns.length).toBe(1);
      const urlFn = httpStub.capturedResourceFns[0];
      expect(urlFn()).toBe(ALERT_THRESHOLDS_ENDPOINT);
    });

    it('configures resource URL with courseId filter', () => {
      const courseSig = signal('CURS-2W2');
      service.thresholdsResource(courseSig);
      expect(httpStub.capturedResourceFns.length).toBe(1);
      const urlFn = httpStub.capturedResourceFns[0];
      expect(urlFn()).toBe(`${ALERT_THRESHOLDS_ENDPOINT}?courseId=CURS-2W2`);
    });

    it('requests nothing when the account cannot read the thresholds', () => {
      service.thresholdsResource(undefined, false);
      expect(httpStub.capturedResourceFns.length).toBe(1);
      expect(httpStub.capturedResourceFns[0]()).toBeUndefined();
    });

    it('returns undefined when enabled signal evaluates to false', () => {
      const enabled = signal(false);
      service.thresholdsResource(undefined, enabled);
      expect(httpStub.capturedResourceFns.length).toBe(1);
      const urlFn = httpStub.capturedResourceFns[0];
      expect(urlFn()).toBeUndefined();
    });

    it('returns endpoint URL when enabled signal evaluates to true', () => {
      const enabled = signal(true);
      service.thresholdsResource(undefined, enabled);
      expect(httpStub.capturedResourceFns.length).toBe(1);
      const urlFn = httpStub.capturedResourceFns[0];
      expect(urlFn()).toBe(ALERT_THRESHOLDS_ENDPOINT);
    });
  });

  describe('bounded history resources', () => {
    it('does not request a hidden tab and tracks its visible page and filters', () => {
      const query = signal({
        page: 2,
        size: 6,
        courseId: 'course / one',
        status: 'ACTIVE' as const,
      });
      const enabled = signal(false);
      service.alertsPage(query, enabled);
      const url = httpStub.capturedResourceFns.at(-1)!;
      expect(url()).toBeUndefined();
      enabled.set(true);
      expect(url()).toBe(
        ALERTS_ENDPOINT + '/page?page=2&size=6&status=ACTIVE&courseId=course+%2F+one',
      );
      query.set({ ...query(), page: 3 });
      expect(url()).toContain('page=3');
    });

    it('alertsPage_sortSet_sendsTheWireValueAsTheSortParam', () => {
      // GIVEN
      const query = signal<AlertPageQuery>({ page: 0, size: 6 });
      service.alertsPage(query, signal(true));
      const url = httpStub.capturedResourceFns.at(-1)!;

      // WHEN / THEN: no sort, no param
      expect(url()).toBe(ALERTS_ENDPOINT + '/page?page=0&size=6');
      query.set({ page: 0, size: 6, sort: 'triggered_at,desc' });
      const sent = new URLSearchParams((url() as string).split('?')[1]);
      expect(sent.get('sort')).toBe('triggered_at,desc');
    });

    it('alertsPage_indicatorSet_sendsTheExactIndicatorParamOnlyThen', () => {
      // GIVEN
      const query = signal<AlertPageQuery>({ page: 0, size: 6 });
      service.alertsPage(query, signal(true));
      const url = httpStub.capturedResourceFns.at(-1)!;

      // WHEN / THEN: no indicator, no param (and the search candidates are another param)
      expect(new URLSearchParams((url() as string).split('?')[1]).has('indicator')).toBe(false);
      query.set({ page: 0, size: 6, indicator: 'FAILURE_RATE' });
      const sent = new URLSearchParams((url() as string).split('?')[1]);
      expect(sent.get('indicator')).toBe('FAILURE_RATE');
      expect(sent.has('indicators')).toBe(false);
    });

    it('manualAlertsPage_indicatorNeverSent_becauseTheManualPageHasNoSuchFilter', () => {
      // GIVEN
      const query = signal<AlertPageQuery>({ page: 0, size: 10 });

      // WHEN
      service.manualAlertsPage(query, signal(true));
      const request = httpStub.capturedResourceFns.at(-1)?.() as HttpResourceRequest;

      // THEN
      expect(new URLSearchParams(request.url.split('?')[1]).has('indicator')).toBe(false);
    });

    it('manualAlertsPage_sortSet_sendsTheWireValueAsTheSortParam', () => {
      // GIVEN
      const query = signal<AlertPageQuery>({ page: 1, size: 10, sort: 'notices_count,asc' });

      // WHEN
      service.manualAlertsPage(query, signal(true));
      const request = httpStub.capturedResourceFns.at(-1)?.() as HttpResourceRequest;

      // THEN
      expect(new URLSearchParams(request.url.split('?')[1]).get('sort')).toBe('notices_count,asc');
    });

    it('requests a manual window and aggregate counters, never entire histories', () => {
      service.manualAlertsPage(signal({ page: 4, size: 10 }), signal(true));
      const manual = httpStub.capturedResourceFns.at(-1)?.() as HttpResourceRequest;
      expect(manual.url).toBe(MANUAL_ALERTS_ENDPOINT + '/page?page=4&size=10');
      // The page shows a failed manual list in its callout, and the counters go blank.
      expect(manual.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      service.summaryResource();
      const summary = httpStub.capturedResourceFns.at(-1)?.() as HttpResourceRequest;
      expect(summary.url).toBe(ALERTS_ENDPOINT + '/summary');
      expect(summary.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('asks the backend to sort the whole manual history by the picked column', () => {
      service.manualAlertsPage(
        signal({ page: 0, size: 10, sort: 'notices_count,desc' }),
        signal(true),
      );
      const manual = httpStub.capturedResourceFns.at(-1)?.() as HttpResourceRequest;
      expect(manual.url).toBe(
        MANUAL_ALERTS_ENDPOINT + '/page?page=0&size=10&sort=notices_count%2Cdesc',
      );
    });
  });

  describe('mutations', () => {
    it('creates threshold via post()', () => {
      const payload: AlertThresholdRequest = {
        indicator: 'FAILURE_RATE',
        minValue: 0,
        maxValue: 40,
        enabled: true,
      };

      service.createThreshold(payload).subscribe();
      const [call] = httpStub.capturedCalls;
      expect(call.method).toBe('POST');
      expect(call.endpoint).toBe(ALERT_THRESHOLDS_ENDPOINT);
      expect(call.body).toEqual(payload);
      // The threshold drawer shows the failure: no toast, no Backoffice banner.
      expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('updates threshold via put()', () => {
      const payload: AlertThresholdRequest = {
        indicator: 'FAILURE_RATE',
        minValue: 10,
        maxValue: 50,
      };

      service.updateThreshold('th-1', payload).subscribe();
      const [call] = httpStub.capturedCalls;
      expect(call.method).toBe('PUT');
      expect(call.endpoint).toBe(`${ALERT_THRESHOLDS_ENDPOINT}/th-1`);
      expect(call.body).toEqual(payload);
      expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('deletes threshold via delete()', () => {
      service.deleteThreshold('th-1').subscribe();
      const [call] = httpStub.capturedCalls;
      expect(call.method).toBe('DELETE');
      expect(call.endpoint).toBe(`${ALERT_THRESHOLDS_ENDPOINT}/th-1`);
      // The page shows the failure in its callout.
      expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('notifies alert without payload via post() to notify endpoint', () => {
      service.notifyAlert('al-1').subscribe();
      const [call] = httpStub.capturedCalls;
      expect(call.method).toBe('POST');
      expect(call.endpoint).toBe(`${ALERTS_ENDPOINT}/al-1/notify`);
      expect(call.body).toEqual({});
      expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('notifies alert with payload containing student IDs and reason', () => {
      const payload = {
        studentIds: ['stu-1', 'stu-2'],
        reason: 'Riesgo académico detectado',
      };
      service.notifyAlert('al-1', payload).subscribe();
      const [call] = httpStub.capturedCalls;
      expect(call.method).toBe('POST');
      expect(call.endpoint).toBe(`${ALERTS_ENDPOINT}/al-1/notify`);
      expect(call.body).toEqual(payload);
      expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });
  });

  describe('manual alerts (#11865)', () => {
    it('createManualAlert_postsTheBodyWithTheIdempotencyKeyHeader', () => {
      // GIVEN
      const request: ManualAlertRequest = {
        courseId: 'c-1',
        title: 'Recuperatorio',
        message: 'Es el lunes.',
        recipients: 'SELECTED',
        studentIds: ['stu-1'],
      };

      // WHEN
      service.createManualAlert(request, 'key-1').subscribe();

      // THEN
      const [call] = httpStub.capturedCalls;
      expect(call.method).toBe('POST');
      expect(call.endpoint).toBe(MANUAL_ALERTS_ENDPOINT);
      expect(call.body).toEqual(request);
      expect(call.options?.headers).toEqual({ 'Idempotency-Key': 'key-1' });
      // The drawer shows the failure: no toast, no Backoffice banner.
      expect(call.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('courseStudentsResource_readsTheTeacherPanelOfTheCourseOnlyOnceOneIsPicked', () => {
      // GIVEN
      const course = signal('');
      service.courseStudentsResource(course);
      const urlOf = httpStub.capturedResourceFns.at(-1);

      // WHEN / THEN
      expect(urlOf?.()).toBeUndefined();
      course.set('cur 2026/2w2');
      const request = urlOf?.() as HttpResourceRequest;
      expect(request.url).toBe('/backoffice/reports/courses/cur%202026%2F2w2/teacher');
      // The drawer shows a failed read with its retry.
      expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });
  });
});

describe('AlertsService notifyAlert interceptor contract', () => {
  let service: AlertsService;
  let http: HttpTestingController;
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        AlertsService,
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: { url: '/admin/alerts', navigate: vi.fn(), navigateByUrl: vi.fn() },
        },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: ToastService, useValue: toast },
      ],
    });
    service = TestBed.inject(AlertsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('doesNotToastUnknownProblemDetailBeforeThePageCanShowItsSafeNotificationMessage', () => {
    let failure: unknown;
    service.notifyAlert('al-1').subscribe({ error: (error: unknown) => (failure = error) });

    const request = http.expectOne(`/api${ALERTS_ENDPOINT}/al-1/notify`);
    request.flush(
      {
        type: 'about:blank',
        status: 422,
        title: 'Unprocessable Entity',
        detail: 'SECRET: notification worker diagnostics',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(failure).toBeInstanceOf(ApiError);
    expect(toast.error).not.toHaveBeenCalled();
  });
});
