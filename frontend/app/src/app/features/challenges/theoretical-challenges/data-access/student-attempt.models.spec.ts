import { HttpErrorResponse } from '@angular/common/http';

import { describe, expect, it } from 'vitest';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../core/models/problem-details.model';

import { DEADLINE_PASSED_CODE, isDeadlinePassed } from './student-attempt.models';

describe('isDeadlinePassed (HU102)', () => {
  /** The 409 the theoretical challenges backend sends when the deadline passed (`ProblemBody`). */
  const deadlineProblem = (overrides: Partial<ProblemDetails> = {}): ProblemDetails => ({
    type: 'about:blank',
    title: 'Conflict',
    status: 409,
    detail: 'el plazo del intento ya paso',
    instance: '/attempts/a-1/draft',
    requestId: 'r-1',
    code: DEADLINE_PASSED_CODE,
    params: {},
    ...overrides,
  });

  /** What the `authInterceptor` throws for a problem+json answer. */
  const wrapped = (problem: ProblemDetails): ApiError =>
    new ApiError(problem, problemTypeSlug(problem));

  it('detects the deadline 409 once the interceptor wrapped it in an ApiError', () => {
    expect(isDeadlinePassed(wrapped(deadlineProblem()))).toBe(true);
  });

  it('ignores an ApiError with another code', () => {
    expect(isDeadlinePassed(wrapped(deadlineProblem({ code: 'THEORY_ATTEMPT_CLOSED' })))).toBe(
      false,
    );
  });

  it('ignores an ApiError with the code but another status', () => {
    expect(isDeadlinePassed(wrapped(deadlineProblem({ status: 400 })))).toBe(false);
  });

  it('still detects the raw HttpErrorResponse of a call that skips the interceptor', () => {
    expect(isDeadlinePassed(new HttpErrorResponse({ status: 409, error: deadlineProblem() }))).toBe(
      true,
    );
  });

  it('ignores a raw 409 without the code', () => {
    expect(isDeadlinePassed(new HttpErrorResponse({ status: 409, error: 'Conflict' }))).toBe(false);
  });

  it('ignores anything that is not an HTTP failure', () => {
    expect(isDeadlinePassed(new Error(DEADLINE_PASSED_CODE))).toBe(false);
  });
});
