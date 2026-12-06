import {
  HttpClient,
  HttpContext,
  HttpErrorResponse,
  HttpInterceptorFn,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { catchError, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST, skipErrorToast } from '../../../../core/interceptors/auth.interceptor';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { AdminErrorNotificationService } from './data-access/admin-error-notification.service';
import { ERROR_API_FIXTURES } from './data-access/error-api.fixtures';
import { adminErrorInterceptor, SKIP_ADMIN_ERROR_NOTIFICATION } from './admin-error.interceptor';

type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

describe('adminErrorInterceptor', () => {
  let httpClient: HttpClient;
  let httpTestingController: HttpTestingController;
  let notificationService: AdminErrorNotificationService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([adminErrorInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });

    httpClient = TestBed.inject(HttpClient);
    httpTestingController = TestBed.inject(HttpTestingController);
    notificationService = TestBed.inject(AdminErrorNotificationService);
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  function requestAndCaptureError(method: HttpMethod, url: string): { error: unknown } {
    const captured: { error: unknown } = { error: undefined };

    httpClient.request(method, url, { body: method === 'GET' ? null : { value: '10' } }).subscribe({
      next: () => {
        throw new Error('Expected request to fail');
      },
      error: (err: unknown) => {
        captured.error = err;
      },
    });

    return captured;
  }

  it('notifies a failed Backoffice mutation and rethrows the original HttpErrorResponse', () => {
    const captured = requestAndCaptureError('PUT', '/api/backoffice/parameters/PAR-01');

    httpTestingController
      .expectOne('/api/backoffice/parameters/PAR-01')
      .flush(ERROR_API_FIXTURES.conflict, { status: 409, statusText: 'Conflict' });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    const httpError = captured.error as HttpErrorResponse;
    expect(httpError.status).toBe(409);
    expect(httpError.error).toEqual(ERROR_API_FIXTURES.conflict);

    const notifications = notificationService.notifications();
    expect(notifications.length).toBe(1);
    expect(notifications[0]?.type).toBe('error');
    // The banner speaks to the admin: never the status phrase nor the server text in English.
    expect(notifications[0]?.title).toBe('Hubo un conflicto con los datos actuales');
    expect(notifications[0]?.message).toBe(
      'Ya existe algo igual o alguien lo cambió al mismo tiempo. Recargá la página, revisá los datos y volvé a intentar.',
    );
    expect(notifications[0]?.status).toBe(409);
    expect(notificationService.activeError()).toBe(notifications[0] ?? null);
  });

  it('preserves unrelated notifications and rethrows a locally handled failure without another banner', () => {
    notificationService.showError('An unrelated operation failed');
    const previous = notificationService.notifications();
    let caught: unknown;
    httpClient
      .delete('/api/backoffice/reports/alerts/alert-id', {
        context: new HttpContext().set(SKIP_ADMIN_ERROR_NOTIFICATION, true),
      })
      .subscribe({
        error: error => {
          caught = error;
        },
      });
    httpTestingController
      .expectOne('/api/backoffice/reports/alerts/alert-id')
      .flush({}, { status: 500, statusText: 'Internal Server Error' });
    expect(caught instanceof HttpErrorResponse).toBe(true);
    expect(notificationService.notifications()).toEqual(previous);
  });

  for (const method of ['POST', 'PATCH', 'DELETE'] as const) {
    it(`notifies a failed Backoffice ${method} mutation`, () => {
      const captured = requestAndCaptureError(method, '/api/backoffice/llm/providers');

      httpTestingController
        .expectOne('/api/backoffice/llm/providers')
        .flush(ERROR_API_FIXTURES.badRequest, { status: 400, statusText: 'Bad Request' });

      expect(captured.error instanceof HttpErrorResponse).toBe(true);
      expect(notificationService.notifications().length).toBe(1);
      expect(notificationService.notifications()[0]?.status).toBe(400);
    });
  }

  it('notifies a failed Backoffice reports mutation', () => {
    const captured = requestAndCaptureError('POST', '/api/backoffice/reports/exports');

    httpTestingController
      .expectOne('/api/backoffice/reports/exports')
      .flush(ERROR_API_FIXTURES.serviceUnavailable, {
        status: 503,
        statusText: 'Service Unavailable',
      });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    expect(notificationService.notifications().length).toBe(1);
    expect(notificationService.notifications()[0]?.title).toBe('El servicio no está disponible');
  });

  it('does not notify a failed Backoffice administration read, leaving it to the screen', () => {
    const captured = requestAndCaptureError('GET', '/api/backoffice/parameters');

    httpTestingController
      .expectOne('/api/backoffice/parameters')
      .flush(ERROR_API_FIXTURES.badRequest, { status: 400, statusText: 'Bad Request' });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    expect((captured.error as HttpErrorResponse).error).toEqual(ERROR_API_FIXTURES.badRequest);
    expect(notificationService.notifications().length).toBe(0);
  });

  it('does not notify a failed Backoffice reports read, leaving it to the screen', () => {
    const captured = requestAndCaptureError('GET', '/api/backoffice/reports/health/freshness');

    httpTestingController
      .expectOne('/api/backoffice/reports/health/freshness')
      .flush(ERROR_API_FIXTURES.serviceUnavailable, {
        status: 503,
        statusText: 'Service Unavailable',
      });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    expect(notificationService.notifications().length).toBe(0);
  });

  it('bypasses failed mutations to other teams endpoints without notification', () => {
    const captured = requestAndCaptureError('PUT', '/api/courses/institution');

    httpTestingController
      .expectOne('/api/courses/institution')
      .flush({ status: 404 }, { status: 404, statusText: 'Not Found' });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    expect(notificationService.notifications().length).toBe(0);
    expect(notificationService.activeError()).toBeNull();
  });

  it('bypasses failed mutations to lookalike Backoffice URLs without notification', () => {
    const captured = requestAndCaptureError('PUT', '/api/backoffices/parameters');

    httpTestingController
      .expectOne('/api/backoffices/parameters')
      .flush(ERROR_API_FIXTURES.conflict, { status: 409, statusText: 'Conflict' });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    expect(notificationService.notifications().length).toBe(0);
  });

  it('bypasses failed mutations to legacy reports URLs the Gateway no longer routes without notification', () => {
    const captured = requestAndCaptureError('POST', '/api/reports/dashboard');

    httpTestingController
      .expectOne('/api/reports/dashboard')
      .flush(ERROR_API_FIXTURES.conflict, { status: 409, statusText: 'Conflict' });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);
    expect(notificationService.notifications().length).toBe(0);
  });

  it('notifies a safe generic message for a malformed Backoffice mutation error body', () => {
    const captured = requestAndCaptureError('PUT', '/api/backoffice/parameters/PAR-01');

    httpTestingController
      .expectOne('/api/backoffice/parameters/PAR-01')
      .flush({ unexpected: 'shape' }, { status: 500, statusText: 'Internal Server Error' });

    expect(captured.error instanceof HttpErrorResponse).toBe(true);

    const notifications = notificationService.notifications();
    expect(notifications.length).toBe(1);
    expect(notifications[0]?.status).toBe(500);
    expect(notifications[0]?.title).toBe('No se pudo completar la operación');
    expect(notifications[0]?.message).toContain('no se guardó ningún cambio');
    expect(notifications[0]?.message).not.toContain('/api/backoffice');
    expect(notifications[0]?.message).not.toContain('Internal Server Error');
  });

  it('passes Backoffice successful responses transparently', () => {
    let capturedData: unknown;

    httpClient.get('/api/backoffice/llm-providers').subscribe({
      next: data => {
        capturedData = data;
      },
    });

    const samplePayload = { providers: ['openai', 'anthropic'] };
    httpTestingController.expectOne('/api/backoffice/llm-providers').flush(samplePayload);

    expect(capturedData).toEqual(samplePayload);
    expect(notificationService.notifications().length).toBe(0);
  });

  it('passes non-Backoffice successful responses transparently', () => {
    let capturedData: unknown;

    httpClient.get('/api/auth/me').subscribe({
      next: data => {
        capturedData = data;
      },
    });

    const sampleUser = { id: 'u1', username: 'admin' };
    httpTestingController.expectOne('/api/auth/me').flush(sampleUser);

    expect(capturedData).toEqual(sampleUser);
    expect(notificationService.notifications().length).toBe(0);
  });
});

describe('adminErrorInterceptor with an upstream ApiError (API Gateway problem+json)', () => {
  /**
   * Stands in for the core `authInterceptor`: it runs "inside" `adminErrorInterceptor` in the
   * interceptor chain (registered after it) and, like the real one, converts a Gateway
   * `application/problem+json` failure into an `ApiError` before `adminErrorInterceptor` ever
   * sees it. This reproduces the real ordering in `app.config.ts`
   * (`adminErrorInterceptor, loggingInterceptor, authInterceptor, caseConverterInterceptor`),
   * where `adminErrorInterceptor` is outermost and receives errors only after this transformation.
   */
  const fakeGatewayProblemInterceptor: HttpInterceptorFn = (req, next) =>
    next(req).pipe(
      catchError((error: unknown) => {
        if (error instanceof HttpErrorResponse && isProblemDetails(error.error)) {
          return throwError(() => new ApiError(error.error as ProblemDetails, null));
        }
        return throwError(() => error);
      }),
    );

  function isProblemDetails(value: unknown): value is ProblemDetails {
    return (
      typeof value === 'object' &&
      value !== null &&
      typeof (value as Record<string, unknown>)['title'] === 'string' &&
      typeof (value as Record<string, unknown>)['status'] === 'number'
    );
  }

  let httpClient: HttpClient;
  let httpTestingController: HttpTestingController;
  let notificationService: AdminErrorNotificationService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([adminErrorInterceptor, fakeGatewayProblemInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });

    httpClient = TestBed.inject(HttpClient);
    httpTestingController = TestBed.inject(HttpTestingController);
    notificationService = TestBed.inject(AdminErrorNotificationService);
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  it('notifies a failed Backoffice mutation that surfaced as an ApiError in the admin words, never the Gateway text', () => {
    const problem: ProblemDetails = {
      type: 'https://api.example.com/errors/service-unavailable',
      title: 'Service Unavailable',
      status: 503,
      detail: 'The administration service is temporarily unavailable.',
      instance: '/api/backoffice/parameters/PAR-01',
      requestId: 'req-503-interceptor',
    };

    const captured: { error: unknown } = { error: undefined };
    httpClient.put('/api/backoffice/parameters/PAR-01', { value: '10' }).subscribe({
      next: () => {
        throw new Error('Expected request to fail');
      },
      error: (err: unknown) => {
        captured.error = err;
      },
    });

    httpTestingController
      .expectOne('/api/backoffice/parameters/PAR-01')
      .flush(problem, { status: 503, statusText: 'Service Unavailable' });

    expect(captured.error instanceof ApiError).toBe(true);

    const notifications = notificationService.notifications();
    expect(notifications.length).toBe(1);
    expect(notifications[0]?.type).toBe('error');
    expect(notifications[0]?.title).toBe('El servicio no está disponible');
    expect(notifications[0]?.message).toBe(
      'El servidor no responde en este momento. Intentá de nuevo en unos minutos.',
    );
    expect(notifications[0]?.status).toBe(503);
  });
});

describe('adminErrorInterceptor and the global toast', () => {
  let httpClient: HttpClient;
  let httpTestingController: HttpTestingController;
  let notificationService: AdminErrorNotificationService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([adminErrorInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });

    httpClient = TestBed.inject(HttpClient);
    httpTestingController = TestBed.inject(HttpTestingController);
    notificationService = TestBed.inject(AdminErrorNotificationService);
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  function skipsToast(method: 'GET' | 'PUT', url: string): boolean {
    httpClient.request(method, url, { body: method === 'GET' ? null : {} }).subscribe();
    const request = httpTestingController.expectOne(url);
    const skipped = request.request.context.get(SKIP_ERROR_TOAST);
    request.flush({});
    return skipped;
  }

  it('asks for no global toast on a Backoffice mutation while the banner is on screen', () => {
    const detach = notificationService.attachOutlet();

    expect(skipsToast('PUT', '/api/backoffice/parameters/PAR-01')).toBe(true);
    detach();
  });

  it('keeps the global toast of a Backoffice mutation made where no banner is shown', () => {
    // A course page outside the Backoffice layout (e.g. the AI keys of a course) has no banner.
    expect(skipsToast('PUT', '/api/backoffice/llm/providers/mine')).toBe(false);
  });

  it('keeps the global toast again once the banner leaves the screen', () => {
    notificationService.attachOutlet()();

    expect(notificationService.hasOutlet()).toBe(false);
    expect(skipsToast('PUT', '/api/backoffice/parameters/PAR-01')).toBe(false);
  });

  it('leaves reads and other teams requests as they are', () => {
    const detach = notificationService.attachOutlet();

    expect(skipsToast('GET', '/api/backoffice/parameters')).toBe(false);
    expect(skipsToast('PUT', '/api/courses/institution')).toBe(false);
    detach();
  });

  it('keeps the banner out of a mutation whose screen shows its own error', () => {
    const detach = notificationService.attachOutlet();
    const url = '/api/backoffice/parameters/PAR-01';

    httpClient.put(url, {}, { context: skipErrorToast() }).subscribe({ error: () => undefined });
    httpTestingController
      .expectOne(url)
      .flush(ERROR_API_FIXTURES.conflict, { status: 409, statusText: 'Conflict' });

    expect(notificationService.notifications()).toEqual([]);
    detach();
  });
});
