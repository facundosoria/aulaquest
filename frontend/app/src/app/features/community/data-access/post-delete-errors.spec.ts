import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import { postDeleteErrorKey } from './post-delete-errors';

function failure(status: number, type = 'about:blank'): ApiError {
  return new ApiError(
    { type, title: '', status, detail: 'raw backend text', instance: '/x', requestId: 'r' },
    null,
  );
}

describe('postDeleteErrorKey', () => {
  it.each([
    [failure(409, 'https://x/errors/community-read-only'), 'community.thread.errors.readOnly'],
    [failure(409, 'https://x/errors/forum-archived'), 'errors.byCode.COMMUNITY_FORUM_ARCHIVED'],
    [failure(409), 'community.thread.errors.locked'],
    [failure(409, 'https://x/errors/conflict'), 'community.thread.errors.locked'],
    [failure(403), 'community.thread.errors.accessDenied'],
    [failure(403, 'https://x/errors/access-denied'), 'community.thread.errors.accessDenied'],
    [failure(500), 'community.thread.deleteConfirm.error'],
    [failure(422), 'community.thread.deleteConfirm.error'],
    [new Error('boom'), 'community.thread.deleteConfirm.error'],
    [null, 'community.thread.deleteConfirm.error'],
  ])('maps %# to its message key', (error, key) => {
    expect(postDeleteErrorKey(error)).toBe(key);
  });
});
