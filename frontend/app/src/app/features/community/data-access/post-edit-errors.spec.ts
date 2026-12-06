import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import { postEditErrorKey } from './post-edit-errors';

function failure(status: number, type = 'about:blank'): ApiError {
  return new ApiError(
    { type, title: '', status, detail: 'raw backend text', instance: '/x', requestId: 'r' },
    null,
  );
}

describe('postEditErrorKey', () => {
  it.each([
    [failure(422), 'community.thread.edit.errors.validationFailed'],
    [failure(400, 'https://x/errors/validation'), 'community.thread.edit.errors.validationFailed'],
    [
      failure(400, 'https://x/errors/validation-failed'),
      'community.thread.edit.errors.validationFailed',
    ],
    [failure(409, 'https://x/errors/community-read-only'), 'community.thread.errors.readOnly'],
    [failure(409), 'community.thread.errors.locked'],
    [failure(409, 'https://x/errors/conflict'), 'community.thread.errors.locked'],
    [failure(403), 'community.thread.errors.accessDenied'],
    [failure(403, 'https://x/errors/access-denied'), 'community.thread.errors.accessDenied'],
    [failure(404), 'community.thread.errors.unavailable'],
    [failure(500), 'community.thread.edit.error'],
    [new Error('boom'), 'community.thread.edit.error'],
    [null, 'community.thread.edit.error'],
  ])('maps %# to its message key', (error, key) => {
    expect(postEditErrorKey(error)).toBe(key);
  });
});
