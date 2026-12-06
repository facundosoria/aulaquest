import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError, ProblemDetails } from '../models/problem-details.model';
import { asHttpFailure, describeHttpError, httpErrorParams } from './describe-http-error';

const tooManyAttempts = new ApiError(
  {
    type: 'https://tpi.utn.frc/errors/too-many-attempts',
    title: 'Too many attempts',
    status: 429,
    detail: 'Too many attempts for user 42.',
    instance: '/api/users/me/secondary-email',
    requestId: 'req-429',
    code: 'USERS_TOO_MANY_ATTEMPTS',
    params: { retryAfterSeconds: 30 },
  } satisfies ProblemDetails,
  'too-many-attempts',
);

const request = { method: 'POST', url: '/api/users/me/secondary-email?token=abc#frag' };

describe('describeHttpError', () => {
  it('summarizes a 429 in development as method, path, status and code', () => {
    expect(describeHttpError(tooManyAttempts, { request, production: false })).toBe(
      'POST /api/users/me/secondary-email 429 USERS_TOO_MANY_ATTEMPTS',
    );
  });

  it('prints only the code and the request id in production', () => {
    const line = describeHttpError(tooManyAttempts, { request, production: true });

    expect(line).toBe('code=USERS_TOO_MANY_ATTEMPTS request_id=req-429');
    expect(line).not.toContain('/api');
    expect(line).not.toContain('retryAfterSeconds');
  });

  it('falls back to the status in production when the service sends no code', () => {
    const legacy = new ApiError(
      {
        type: 'https://tpi.utn.frc/errors/route-not-found',
        title: 'Not found',
        status: 404,
        detail: '',
        instance: '/api/x',
        requestId: '',
      },
      'route-not-found',
    );

    expect(describeHttpError(legacy, { production: true })).toBe('status=404');
  });

  it('drops the origin and the query string of the request url', () => {
    const line = describeHttpError(tooManyAttempts, {
      request: { method: 'GET', url: 'https://host.example/api/a?secret=1' },
      production: false,
    });

    expect(line).toContain('GET /api/a');
    expect(line).not.toContain('secret');
    expect(line).not.toContain('host.example');
  });

  it('reads the code and request id of a raw HttpErrorResponse body', () => {
    const response = new HttpErrorResponse({
      status: 503,
      url: '/api/courses',
      error: { code: 'COURSES_DOWN', request_id: 'req-9' },
    });

    expect(describeHttpError(response, { production: false })).toBe(
      '/api/courses 503 COURSES_DOWN',
    );
    expect(describeHttpError(response, { production: true })).toBe(
      'code=COURSES_DOWN request_id=req-9',
    );
  });

  it('labels a status 0 failure as a network error', () => {
    const response = new HttpErrorResponse({ status: 0, url: '/api/courses' });

    expect(describeHttpError(response, { production: false })).toBe('/api/courses NETWORK');
  });

  it('finds the failure behind the cause of a resource error', () => {
    const wrapped = new Error('resource failed', { cause: tooManyAttempts });

    expect(asHttpFailure(wrapped)).toBe(tooManyAttempts);
  });

  it('names an error that is not an HTTP failure without dumping it', () => {
    expect(describeHttpError(new TypeError('x is undefined'), { production: false })).toBe(
      'TypeError',
    );
    expect(describeHttpError('boom', { production: false })).toBe('Unknown error');
  });
});

describe('httpErrorParams', () => {
  it('returns the contract params of a failure', () => {
    expect(httpErrorParams(tooManyAttempts)).toEqual({ retryAfterSeconds: 30 });
  });

  it('returns null when there are no params or the error is not an HTTP failure', () => {
    expect(httpErrorParams(new HttpErrorResponse({ status: 500 }))).toBeNull();
    expect(httpErrorParams(new Error('x'))).toBeNull();
  });
});
