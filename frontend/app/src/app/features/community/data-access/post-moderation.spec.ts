import { ApiError, type ProblemDetails } from '../../../core/models/problem-details.model';
import type { PostStatus } from './community.models';
import { acceptsAnswers, availableStatusActions, moderationErrorKey } from './post-moderation';

const apiError = (status: number, slug: string): ApiError => {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Failure',
    status,
    detail: 'detail',
    instance: '/api/community',
    requestId: 'req-1',
  };
  return new ApiError(problem, slug as never);
};

describe('availableStatusActions', () => {
  const both = { canCloseQuestions: true, canLockPosts: true };

  it('offers close and lock on an open question', () => {
    expect(availableStatusActions('OPEN', both)).toEqual(['CLOSE', 'LOCK']);
  });

  it('offers reopen and lock on a closed question', () => {
    expect(availableStatusActions('CLOSED', both)).toEqual(['REOPEN', 'LOCK']);
  });

  it('offers only unlock on a locked question', () => {
    expect(availableStatusActions('LOCKED', both)).toEqual(['UNLOCK']);
  });

  it('offers nothing the backend would reject', () => {
    const none: PostStatus[] = ['ANSWERED', 'SOLVED', 'DUPLICATE'];
    for (const status of none) {
      expect(availableStatusActions(status, both)).toEqual([]);
    }
  });

  it('follows each permission on its own', () => {
    const onlyClose = { canCloseQuestions: true, canLockPosts: false };
    const onlyLock = { canCloseQuestions: false, canLockPosts: true };
    const neither = { canCloseQuestions: false, canLockPosts: false };

    expect(availableStatusActions('OPEN', onlyClose)).toEqual(['CLOSE']);
    expect(availableStatusActions('OPEN', onlyLock)).toEqual(['LOCK']);
    expect(availableStatusActions('LOCKED', onlyClose)).toEqual([]);
    expect(availableStatusActions('OPEN', neither)).toEqual([]);
  });
});

describe('acceptsAnswers', () => {
  it('stops at closed, locked, duplicated and hidden questions', () => {
    expect(acceptsAnswers('OPEN')).toBe(true);
    expect(acceptsAnswers('ANSWERED')).toBe(true);
    expect(acceptsAnswers('SOLVED')).toBe(true);
    expect(acceptsAnswers('CLOSED')).toBe(false);
    expect(acceptsAnswers('LOCKED')).toBe(false);
    expect(acceptsAnswers('DUPLICATE')).toBe(false);
    expect(acceptsAnswers('HIDDEN')).toBe(false);
  });
});

describe('moderationErrorKey', () => {
  const base = 'community.postModeration.errors.';

  it('maps each backend failure to its text under the base', () => {
    expect(moderationErrorKey(apiError(409, 'community-read-only'), base)).toBe(`${base}readOnly`);
    expect(moderationErrorKey(apiError(409, 'conflict'), base)).toBe(`${base}conflict`);
    expect(moderationErrorKey(apiError(403, 'access-denied'), base)).toBe(`${base}forbidden`);
    expect(moderationErrorKey(apiError(404, 'not-found'), base)).toBe(`${base}notFound`);
    expect(moderationErrorKey(apiError(400, 'validation'), base)).toBe(`${base}invalid`);
    expect(moderationErrorKey(apiError(422, 'other'), base)).toBe(`${base}invalid`);
    expect(moderationErrorKey(apiError(500, 'internal'), base)).toBe(`${base}generic`);
  });

  it('falls back to the generic text for a failure that is not an API error', () => {
    expect(moderationErrorKey(new Error('offline'), 'community.duplicate.errors.')).toBe(
      'community.duplicate.errors.generic',
    );
  });
});
