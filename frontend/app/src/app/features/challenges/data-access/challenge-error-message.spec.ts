import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import {
  ApiError,
  ERROR_MESSAGES,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../core/models/problem-details.model';
import { challengeErrorMessage, challengeErrorStatus } from './challenge-error-message';

/** Problem response as the auth interceptor hands it over. */
function apiError(status: number): ApiError {
  const problem = {
    type: 'https://tpi.utn.frc/errors/conflict',
    title: 'Conflict',
    status,
    detail: 'The request conflicts with the current resource state.',
    instance: '/api/engine-challenge/challenges/c1',
    requestId: 'request-1',
  };
  return new ApiError(problem, null);
}

/** A problem the interceptor resolved to a slug, so the closed catalog can answer for it. */
function apiErrorWithSlug(slug: ErrorTypeSlug, detail: string): ApiError {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Backend title',
    status: 404,
    detail,
    instance: '/api/engine-challenge/challenges/c1',
    requestId: 'request-1',
  };
  return new ApiError(problem, slug);
}

describe('challengeErrorStatus', () => {
  it('reads the status of a problem the interceptor turned into an ApiError', () => {
    expect(challengeErrorStatus(apiError(409))).toBe(409);
  });

  it('reads the status of a raw HttpErrorResponse', () => {
    expect(challengeErrorStatus(new HttpErrorResponse({ status: 503 }))).toBe(503);
  });

  it('answers 0 when there is no HTTP answer to read', () => {
    expect(challengeErrorStatus(new Error('timeout'))).toBe(0);
    expect(challengeErrorStatus(undefined)).toBe(0);
  });
});

describe('challengeErrorMessage', () => {
  it('hides the engine placeholder detail behind the fallback', () => {
    expect(challengeErrorMessage(apiError(409), 'fallback')).toBe('fallback');
  });

  it('answers with the agreed copy of the catalog for a covered slug (UUID-011)', () => {
    const error = apiErrorWithSlug('challenge-not-found', 'Challenge c1 does not exist');

    expect(challengeErrorMessage(error, 'fallback')).toBe(ERROR_MESSAGES['challenge-not-found']);
  });

  it('keeps a field validation detail out and uses the screen text (ERR-335)', () => {
    const error = apiErrorWithSlug('validation', 'title: must not be blank');

    expect(challengeErrorMessage(error, 'fallback')).toBe('fallback');
  });

  it('never renders the message of a raw response body (UUID-011)', () => {
    const raw = new HttpErrorResponse({
      status: 500,
      error: { detail: 'Error al archivar desafío en el servidor.' },
    });
    const rawMessage = new HttpErrorResponse({
      status: 409,
      error: { message: 'El intento ya se entregó' },
    });

    expect(challengeErrorMessage(raw, 'fallback')).toBe('fallback');
    expect(challengeErrorMessage(rawMessage, 'fallback')).toBe('fallback');
  });
});
