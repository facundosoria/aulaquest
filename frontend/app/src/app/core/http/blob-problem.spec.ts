import { HttpErrorResponse } from '@angular/common/http';

import { firstValueFrom, throwError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { FakeI18nPort } from '../i18n/i18n-testing';
import { ApiError } from '../models/problem-details.model';
import { mapBlobProblem } from './blob-problem';

function blobError(body: string, status = 403): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: new Blob([body], { type: 'application/json' }) });
}

describe('mapBlobProblem', () => {
  it('turns a problem+json Blob into an ApiError with its slug', async () => {
    const body = JSON.stringify({
      type: 'https://api.utn.edu.ar/problems/access-denied',
      title: 'Forbidden',
      status: 403,
      detail: 'nope',
      request_id: 'req-1',
    });

    const error = await firstValueFrom(
      throwError(() => blobError(body)).pipe(mapBlobProblem),
    ).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).slug).toBe('access-denied');
    expect((error as ApiError).problem.requestId).toBe('req-1');
  });

  it('preserves the business code and params of a problem+json Blob', async () => {
    const body = JSON.stringify({
      type: 'https://tpi.utn.frc/errors/student-git-not-configured',
      title: 'Unprocessable Entity',
      status: 422,
      detail: 'The student has no Git account configured for the course provider.',
      code: 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED',
      params: { provider: 'github' },
    });

    const error = await firstValueFrom(
      throwError(() => blobError(body, 422)).pipe(mapBlobProblem),
    ).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).problem.code).toBe('PRACTICAL_STUDENT_GIT_NOT_CONFIGURED');
    expect((error as ApiError).problem.params).toEqual({ provider: 'github' });
  });

  it('resolves the text like the interceptor and never shows the detail (ERR-333)', async () => {
    const body = JSON.stringify({
      status: 409,
      code: 'MARKET_OFFER_OUT_OF_STOCK',
      params: {},
      detail: 'Offer 34 is out of stock.',
      instance: '/api/v1/market/offers/34',
    });
    const i18n = new FakeI18nPort({
      'errors.unexpected': 'Unexpected',
      'errors.byStatus.409': 'Conflict text',
    });

    const error = await firstValueFrom(
      throwError(() => blobError(body, 409)).pipe(source => mapBlobProblem(source, i18n)),
    ).catch((e: unknown) => e);

    expect((error as ApiError).message).toBe('Conflict text');
  });

  it('keeps the original error when the Blob is not a problem document', async () => {
    const original = blobError('<html>bad gateway</html>', 502);

    const error = await firstValueFrom(throwError(() => original).pipe(mapBlobProblem)).catch(
      (e: unknown) => e,
    );

    expect(error).toBe(original);
  });

  it('rethrows non-HTTP errors untouched', async () => {
    const original = new Error('boom');

    const error = await firstValueFrom(throwError(() => original).pipe(mapBlobProblem)).catch(
      (e: unknown) => e,
    );

    expect(error).toBe(original);
  });
});
