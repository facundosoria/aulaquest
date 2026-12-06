import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import type { ProblemDetails } from '../../../core/models/problem-details.model';
import { isRejectedPage } from './access-history.errors';

const problem = (status: number): ProblemDetails => ({
  type: 'https://api.example/errors/validation',
  title: 'Bad Request',
  status,
  detail: 'Requested page is out of range.',
  instance: '/api/users/me/access-history',
  requestId: 'req-1',
});

describe('isRejectedPage', () => {
  it('recognises the 400 users-service answers for a page that does not exist', () => {
    expect(isRejectedPage(new HttpErrorResponse({ status: 400 }))).toBe(true);
  });

  it('recognises it once the auth interceptor has wrapped it in an ApiError', () => {
    expect(isRejectedPage(new ApiError(problem(400), 'validation'))).toBe(true);
  });

  it('does not treat other failures as a rejected page', () => {
    expect(isRejectedPage(new HttpErrorResponse({ status: 500 }))).toBe(false);
    expect(isRejectedPage(new ApiError(problem(500), null))).toBe(false);
    expect(isRejectedPage(new Error('boom'))).toBe(false);
    expect(isRejectedPage(undefined)).toBe(false);
  });
});
