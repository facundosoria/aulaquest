import { describe, expect, it } from 'vitest';

import { isSessionFailure } from './load-failure';
import { ApiError } from '../../../core/models/problem-details.model';

describe('isSessionFailure', () => {
  it('recognizes the ApiError emitted by the interceptor without treating a server error as a lost session', () => {
    expect(
      isSessionFailure(
        new ApiError(
          {
            status: 401,
            type: 'about:blank',
            title: 'private',
            detail: 'private',
            instance: '/test',
            requestId: 'test-request',
          },
          null,
        ),
      ),
    ).toBe(true);
    expect(
      isSessionFailure(
        new ApiError(
          {
            status: 403,
            type: 'about:blank',
            title: 'private',
            detail: 'private',
            instance: '/test',
            requestId: 'test-request',
          },
          null,
        ),
      ),
    ).toBe(true);
    expect(
      isSessionFailure(
        new ApiError(
          {
            status: 500,
            type: 'about:blank',
            title: 'private',
            detail: 'private',
            instance: '/test',
            requestId: 'test-request',
          },
          null,
        ),
      ),
    ).toBe(false);
  });
  it('is true for a missing or forbidden session and false for anything else', () => {
    expect(isSessionFailure({ status: 401 })).toBe(true);
    expect(isSessionFailure({ status: 403 })).toBe(true);
    expect(isSessionFailure({ status: 500 })).toBe(false);
    expect(isSessionFailure({ status: 0 })).toBe(false);
    expect(isSessionFailure(new Error('down'))).toBe(false);
    expect(isSessionFailure(null)).toBe(false);
  });
});
