import { HttpErrorResponse } from '@angular/common/http';
import { expect } from 'vitest';

import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';
import { calibrationErrorCode, failureAnswer, isNotFound } from './calibration.models';
import { IdempotencyKeys, mayRetry } from './course-calibration-api';

/** What the auth interceptor throws for every problem+json answer of llm-service. */
function wrapped(status: number, code?: string): ApiError {
  const problem = {
    type: 'about:blank',
    title: 'Conflict',
    status,
    detail: 'detalle del servidor',
    instance: '/api/llm/courses/c1/calibrations',
    requestId: 'r1',
    ...(code ? { code } : {}),
  } as ProblemDetails;
  return new ApiError(problem, null);
}

describe('calibration failures wrapped by the auth interceptor', () => {
  it('reads the stable code of a problem the interceptor wrapped', () => {
    expect(calibrationErrorCode(wrapped(409, 'CALIBRATION_MODEL_NOT_SELECTED'))).toBe(
      'CALIBRATION_MODEL_NOT_SELECTED',
    );
    expect(calibrationErrorCode(wrapped(409, 'SOMETHING_ELSE'))).toBeNull();
    expect(calibrationErrorCode(wrapped(409))).toBeNull();
  });

  it('reads the code a resource keeps as the cause of its error', () => {
    expect(calibrationErrorCode({ cause: wrapped(409, 'CALIBRATION_MODEL_NOT_SELECTED') })).toBe(
      'CALIBRATION_MODEL_NOT_SELECTED',
    );
  });

  it('still reads the code of a raw failure', () => {
    const raw = new HttpErrorResponse({
      status: 409,
      error: { code: 'CALIBRATION_PREVIEW_INVALID' },
    });

    expect(calibrationErrorCode(raw)).toBe('CALIBRATION_PREVIEW_INVALID');
    expect(calibrationErrorCode(new HttpErrorResponse({ status: 500, error: 'texto' }))).toBeNull();
  });

  it('tells "not found" apart whatever shape the failure has', () => {
    expect(isNotFound(wrapped(404))).toBe(true);
    expect(isNotFound(new HttpErrorResponse({ status: 404 }))).toBe(true);
    expect(isNotFound({ cause: new HttpErrorResponse({ status: 404 }) })).toBe(true);
    expect(isNotFound({ cause: wrapped(403) })).toBe(false);
    expect(isNotFound(new Error('boom'))).toBe(false);
    expect(failureAnswer(undefined)).toBeNull();
  });

  it('does not retry an answer that will not change, wrapped or not', () => {
    expect(mayRetry(wrapped(409, 'CALIBRATION_VERSIONS_NOT_PUBLISHED'))).toBe(false);
    expect(mayRetry(wrapped(503))).toBe(true);
    expect(mayRetry(wrapped(429))).toBe(true);
    expect(mayRetry(new HttpErrorResponse({ status: 0 }))).toBe(true);
    expect(mayRetry(new Error('sin respuesta'))).toBe(true);
  });

  it('starts a new idempotency intent after a wrapped conflict', () => {
    const keys = new IdempotencyKeys();
    const first = keys.for('start|r1|g1');

    keys.settle(wrapped(409, 'CALIBRATION_VERSIONS_NOT_PUBLISHED'));

    expect(keys.for('start|r1|g1')).not.toBe(first);
  });
});
