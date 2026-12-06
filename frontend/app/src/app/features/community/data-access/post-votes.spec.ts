import { describe, expect, it } from 'vitest';

import { ApiError, type ProblemDetails } from '../../../core/models/problem-details.model';
import { applyVote, voteErrorKey } from './post-votes';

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

describe('applyVote', () => {
  it('an upvote from no vote adds one', () => {
    expect(applyVote({ score: 3, myVote: 0 }, 1)).toEqual({ score: 4, myVote: 1 });
  });

  it('a downvote from no vote takes one', () => {
    expect(applyVote({ score: 3, myVote: 0 }, -1)).toEqual({ score: 2, myVote: -1 });
  });

  it('the same vote again cancels it', () => {
    expect(applyVote({ score: 4, myVote: 1 }, 1)).toEqual({ score: 3, myVote: 0 });
    expect(applyVote({ score: 2, myVote: -1 }, -1)).toEqual({ score: 3, myVote: 0 });
  });

  it('switching sides moves the score by two', () => {
    expect(applyVote({ score: 4, myVote: 1 }, -1)).toEqual({ score: 2, myVote: -1 });
    expect(applyVote({ score: 2, myVote: -1 }, 1)).toEqual({ score: 4, myVote: 1 });
  });
});

describe('voteErrorKey', () => {
  it.each([
    [apiError(422, 'self-vote'), 'community.votes.errors.selfVote'],
    [apiError(409, 'conflict'), 'community.votes.errors.conflict'],
    [apiError(409, 'other'), 'community.votes.errors.conflict'],
    [apiError(403, 'access-denied'), 'community.votes.errors.forbidden'],
    [apiError(422, 'community-read-only'), 'community.votes.errors.readOnly'],
    [apiError(500, 'internal'), 'community.votes.errors.generic'],
    [new Error('offline'), 'community.votes.errors.generic'],
  ])('maps %o to %s', (error, key) => {
    expect(voteErrorKey(error)).toBe(key);
  });
});
