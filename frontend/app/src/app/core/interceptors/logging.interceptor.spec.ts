import { HttpClient, HttpContext, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoggerService } from '../logger/logger.service';
import { BOOT_SESSION_CHECK, SILENT_AUTH_CHECK } from './auth.interceptor';
import { ApiError } from '../models/problem-details.model';
import { loggingInterceptor } from './logging.interceptor';

describe('loggingInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let logger: {
    debug: ReturnType<typeof vi.fn>;
    info: ReturnType<typeof vi.fn>;
    warn: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([loggingInterceptor])),
        provideHttpClientTesting(),
        { provide: LoggerService, useValue: logger },
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  const silent = (): HttpContext => new HttpContext().set(SILENT_AUTH_CHECK, true);
  const boot = (): HttpContext =>
    new HttpContext().set(SILENT_AUTH_CHECK, true).set(BOOT_SESSION_CHECK, true);

  it('logs a successful request as info', () => {
    http.get('/api/users/me').subscribe();
    httpMock.expectOne('/api/users/me').flush({});

    expect(logger.info).toHaveBeenCalledOnce();
    expect(logger.error).not.toHaveBeenCalled();
  });

  it('logs a failed request as error', () => {
    http.get('/api/users/me').subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users/me').flush({}, { status: 500, statusText: 'Server Error' });

    expect(logger.error).toHaveBeenCalledOnce();
    expect(logger.debug).not.toHaveBeenCalled();
  });

  it('logs a 401 as error when the request is not a silent session check', () => {
    http.get('/api/users/me').subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users/me').flush({}, { status: 401, statusText: 'Unauthorized' });

    expect(logger.error).toHaveBeenCalledOnce();
    expect(logger.debug).not.toHaveBeenCalled();
  });

  it('logs a 401 of a silent background refresh as error: a session was lost', () => {
    http.get('/api/auth/refresh', { context: silent() }).subscribe({ error: () => undefined });
    httpMock.expectOne('/api/auth/refresh').flush({}, { status: 401, statusText: 'Unauthorized' });

    expect(logger.error).toHaveBeenCalledOnce();
    expect(logger.debug).not.toHaveBeenCalled();
  });

  it('logs the expected 401 of the boot session check as debug, not error', () => {
    http.get('/api/users/me', { context: boot() }).subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users/me').flush({}, { status: 401, statusText: 'Unauthorized' });

    expect(logger.debug).toHaveBeenCalledOnce();
    expect(logger.error).not.toHaveBeenCalled();
  });

  it('still logs a non-401 failure of the boot session check as error', () => {
    http.get('/api/users/me', { context: boot() }).subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users/me').flush({}, { status: 503, statusText: 'Unavailable' });

    expect(logger.error).toHaveBeenCalledOnce();
    expect(logger.debug).not.toHaveBeenCalled();
  });

  it('logs a 429 as a one-line warning, not as an error, without the response body', () => {
    http.post('/api/users/me/secondary-email', {}).subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users/me/secondary-email').flush(
      {
        status: 429,
        code: 'USERS_TOO_MANY_ATTEMPTS',
        params: { retryAfterSeconds: 30 },
        requestId: 'req-429',
        instance: '/api/users/me/secondary-email',
      },
      { status: 429, statusText: 'Too Many Requests' },
    );

    expect(logger.error).not.toHaveBeenCalled();
    expect(logger.warn).toHaveBeenCalledOnce();
    const [message, data] = logger.warn.mock.calls[0] as [string, unknown];
    expect(message).toMatch(
      /^\[HTTP\] POST \/api\/users\/me\/secondary-email 429 USERS_TOO_MANY_ATTEMPTS failed in \d+ ms\.$/,
    );
    expect(data).toBeUndefined();
  });

  it('keeps the params of a 4xx at debug level only', () => {
    http.post('/api/users/me/secondary-email', {}).subscribe({ error: () => undefined });
    httpMock
      .expectOne('/api/users/me/secondary-email')
      .flush(
        { code: 'USERS_TOO_MANY_ATTEMPTS', params: { retryAfterSeconds: 30 } },
        { status: 429, statusText: 'Too Many Requests' },
      );

    expect(logger.warn.mock.calls[0]).toHaveLength(1);
    expect(logger.debug).toHaveBeenCalledOnce();
    expect(logger.debug.mock.calls[0][1]).toEqual({ retryAfterSeconds: 30 });
  });

  it('logs a validation 400 as a warning', () => {
    http.post('/api/users', {}).subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users').flush({}, { status: 400, statusText: 'Bad Request' });

    expect(logger.warn).toHaveBeenCalledOnce();
    expect(logger.error).not.toHaveBeenCalled();
  });

  it('logs a network failure as error', () => {
    http.get('/api/users/me').subscribe({ error: () => undefined });
    httpMock.expectOne('/api/users/me').error(new ProgressEvent('error'));

    expect(logger.error).toHaveBeenCalledOnce();
    expect(logger.warn).not.toHaveBeenCalled();
  });

  it('leaves the query string out of the message', () => {
    http.get('/api/users', { params: { q: 'secret-term' } }).subscribe({ error: () => undefined });
    httpMock
      .expectOne(r => r.url === '/api/users')
      .flush({}, { status: 500, statusText: 'Server Error' });

    expect(logger.error.mock.calls[0][0]).not.toContain('secret-term');
  });
});

describe('loggingInterceptor with the ApiError that authInterceptor throws', () => {
  it('logs the expected 401 of the boot session check as debug', () => {
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const apiError = new ApiError(
      {
        type: 'https://tpi.utn.frc/errors/not-authenticated',
        title: 'Not authenticated',
        status: 401,
        detail: 'The token is invalid or absent.',
        instance: '/api/users/me',
        requestId: 'req-1',
      },
      'not-authenticated',
    );
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(
          withInterceptors([
            loggingInterceptor,
            (): Observable<never> => throwError(() => apiError),
          ]),
        ),
        provideHttpClientTesting(),
        { provide: LoggerService, useValue: logger },
      ],
    });

    TestBed.inject(HttpClient)
      .get('/api/users/me', {
        context: new HttpContext().set(BOOT_SESSION_CHECK, true),
      })
      .subscribe({ error: () => undefined });

    expect(logger.debug).toHaveBeenCalledOnce();
    expect(logger.error).not.toHaveBeenCalled();
  });
});
