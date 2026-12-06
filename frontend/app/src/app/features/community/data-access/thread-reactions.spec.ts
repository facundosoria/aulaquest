import '@angular/compiler';
import { Injector, runInInjectionContext } from '@angular/core';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { of, throwError } from 'rxjs';

import { I18nPort } from '../../../core/i18n/i18n.port';
import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';
import { ToastService } from '../../../core/services/toast.service';
import { PostDetail, ThreadAnswer } from './community.models';
import { CommunityService } from './community.service';
import {
  ThreadReactionsCoordinator,
  resolveAcceptError,
  resolveValidateError,
} from './thread-reactions';

function makeApiError(status: number, slug: string): ApiError {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Failure',
    status,
    detail: 'detail',
    instance: '/api/community',
    requestId: 'req-1',
  };
  return new ApiError(problem, slug as never);
}

describe('ThreadReactionsCoordinator', () => {
  let coordinator: ThreadReactionsCoordinator;
  let mockCommunityService: {
    acceptAnswer: ReturnType<typeof vi.fn>;
    votePost: ReturnType<typeof vi.fn>;
    voteAnswer: ReturnType<typeof vi.fn>;
    validatePost: ReturnType<typeof vi.fn>;
    invalidatePost: ReturnType<typeof vi.fn>;
    validateAnswer: ReturnType<typeof vi.fn>;
    invalidateAnswer: ReturnType<typeof vi.fn>;
  };
  let mockToastService: {
    error: ReturnType<typeof vi.fn>;
    success: ReturnType<typeof vi.fn>;
    dismiss: ReturnType<typeof vi.fn>;
  };
  let mockI18n: {
    t: ReturnType<typeof vi.fn>;
  };

  const samplePost: PostDetail = {
    id: 'post-1',
    cohortId: 'cohort-1',
    forumId: 'forum-1',
    authorUserId: 'user-1',
    title: 'Question title',
    contentMarkdown: 'Question body',
    status: 'OPEN',
    postType: 'QUESTION',
    score: 5,
    upvotesCount: 5,
    downvotesCount: 0,
    myVote: 0,
    answersCount: 1,
    viewsCount: 1,
    isFeatured: false,
    isDeleted: false,
    createdAt: '2026-10-25T12:00:00Z',
    updatedAt: '2026-10-25T12:00:00Z',
    comments: [],
    answers: [],
    page: 0,
    size: 50,
    totalAnswers: 0,
    totalPages: 1,
    tags: [],
    attachments: [],
    isTeacherValidated: false,
    author: {
      userId: 'user-1',
      displayName: 'Author Name',
      avatarUrl: null,
    },
  };

  const sampleAnswer: ThreadAnswer = {
    id: 'ans-1',
    postId: 'post-1',
    authorUserId: 'user-2',
    contentMarkdown: 'Answer body',
    score: 2,
    upvotesCount: 2,
    downvotesCount: 0,
    myVote: 0,
    isAccepted: false,
    isTeacherValidated: false,
    isHidden: false,
    isDeleted: false,
    createdAt: '2026-10-25T13:00:00Z',
    updatedAt: '2026-10-25T13:00:00Z',
    comments: [],
    author: {
      userId: 'user-2',
      displayName: 'Answerer',
      avatarUrl: null,
    },
  };

  beforeEach(() => {
    mockCommunityService = {
      acceptAnswer: vi.fn().mockReturnValue(of({ ...samplePost, answers: [sampleAnswer] })),
      votePost: vi.fn().mockReturnValue(of({ score: 6, myVote: 1 })),
      voteAnswer: vi.fn().mockReturnValue(of({ score: 3, myVote: 1 })),
      validatePost: vi.fn().mockReturnValue(of(void 0)),
      invalidatePost: vi.fn().mockReturnValue(of(void 0)),
      validateAnswer: vi.fn().mockReturnValue(of(void 0)),
      invalidateAnswer: vi.fn().mockReturnValue(of(void 0)),
    };

    mockToastService = {
      error: vi.fn().mockReturnValue('toast-err-1'),
      success: vi.fn().mockReturnValue('toast-ok-1'),
      dismiss: vi.fn(),
    };

    mockI18n = {
      t: vi.fn().mockImplementation((key: string) => key),
    };

    const injector = Injector.create({
      providers: [
        { provide: CommunityService, useValue: mockCommunityService },
        { provide: ToastService, useValue: mockToastService },
        { provide: I18nPort, useValue: mockI18n },
      ],
    });

    coordinator = runInInjectionContext(injector, () => new ThreadReactionsCoordinator());
  });

  describe('error resolution', () => {
    it('resolves accept errors properly', () => {
      expect(
        resolveAcceptError(makeApiError(409, 'conflict'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.locked');
      expect(
        resolveAcceptError(makeApiError(403, 'access-denied'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.notAuthor');
      expect(
        resolveAcceptError(
          makeApiError(422, 'community-read-only'),
          mockI18n as unknown as I18nPort,
        ),
      ).toBe('community.thread.errors.readOnly');
      expect(resolveAcceptError(new Error('other'), mockI18n as unknown as I18nPort)).toBe(
        'community.thread.errors.acceptFailed',
      );
    });

    it('resolves validate errors properly', () => {
      expect(
        resolveValidateError(
          makeApiError(422, 'community-read-only'),
          mockI18n as unknown as I18nPort,
        ),
      ).toBe('community.thread.errors.readOnly');
      expect(
        resolveValidateError(makeApiError(409, 'conflict'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.locked');
      expect(
        resolveValidateError(makeApiError(403, 'access-denied'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.accessDenied');
      expect(resolveValidateError(new Error('other'), mockI18n as unknown as I18nPort)).toBe(
        'community.thread.errors.validateFailed',
      );
    });
  });

  describe('accept answer', () => {
    it('accepts answer and calls onUpdated with new thread state', () => {
      const onUpdated = vi.fn();
      coordinator.onToggleAccept(sampleAnswer, onUpdated);

      expect(mockCommunityService.acceptAnswer).toHaveBeenCalledWith('ans-1');
      expect(onUpdated).toHaveBeenCalled();
      expect(coordinator.isAcceptingAnswer()).toBe(false);
    });

    it('guards against double-click while accepting', () => {
      coordinator.isAcceptingAnswer.set(true);
      const onUpdated = vi.fn();

      coordinator.onToggleAccept(sampleAnswer, onUpdated);

      expect(mockCommunityService.acceptAnswer).not.toHaveBeenCalled();
    });

    it('handles accept error and displays toast', () => {
      mockCommunityService.acceptAnswer.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      const onUpdated = vi.fn();

      coordinator.onToggleAccept(sampleAnswer, onUpdated);

      expect(coordinator.isAcceptingAnswer()).toBe(false);
      expect(mockToastService.error).toHaveBeenCalledWith('community.thread.errors.locked');
      expect(onUpdated).not.toHaveBeenCalled();
    });
  });

  describe('vote post', () => {
    it('optimistically updates post score and vote, and confirms on server response', () => {
      const onUpdated = vi.fn();
      coordinator.onVotePost(samplePost, true, 1, onUpdated);

      expect(onUpdated).toHaveBeenNthCalledWith(1, { score: 6, myVote: 1 });
      expect(mockCommunityService.votePost).toHaveBeenCalledWith('post-1', 1);
      expect(onUpdated).toHaveBeenNthCalledWith(2, { score: 6, myVote: 1 });
      expect(coordinator.isVotingPost()).toBe(false);
    });

    it('guards when post is null, cannot vote, or already voting', () => {
      const onUpdated = vi.fn();
      coordinator.onVotePost(null, true, 1, onUpdated);
      coordinator.onVotePost(samplePost, false, 1, onUpdated);

      coordinator.isVotingPost.set(true);
      coordinator.onVotePost(samplePost, true, 1, onUpdated);

      expect(mockCommunityService.votePost).not.toHaveBeenCalled();
      expect(onUpdated).not.toHaveBeenCalled();
    });

    it('rolls back optimistic update on server error and shows error toast', () => {
      mockCommunityService.votePost.mockReturnValue(throwError(() => new Error('Offline')));
      const onUpdated = vi.fn();

      coordinator.onVotePost(samplePost, true, 1, onUpdated);

      expect(onUpdated).toHaveBeenNthCalledWith(1, { score: 6, myVote: 1 });
      expect(onUpdated).toHaveBeenNthCalledWith(2, { score: 5, myVote: 0 });
      expect(mockToastService.error).toHaveBeenCalled();
      expect(coordinator.isVotingPost()).toBe(false);
    });
  });

  describe('vote answer', () => {
    it('optimistically updates answer vote and confirms on server response', () => {
      const onUpdated = vi.fn();
      coordinator.onVoteAnswer('ans-1', [sampleAnswer], true, 1, onUpdated);

      expect(onUpdated).toHaveBeenNthCalledWith(1, 'ans-1', { score: 3, myVote: 1 });
      expect(mockCommunityService.voteAnswer).toHaveBeenCalledWith('ans-1', 1);
      expect(onUpdated).toHaveBeenNthCalledWith(2, 'ans-1', { score: 3, myVote: 1 });
      expect(coordinator.isVotingAnswer('ans-1')).toBe(false);
    });

    it('rolls back answer vote on failure', () => {
      mockCommunityService.voteAnswer.mockReturnValue(throwError(() => new Error('Server error')));
      const onUpdated = vi.fn();

      coordinator.onVoteAnswer('ans-1', [sampleAnswer], true, 1, onUpdated);

      expect(onUpdated).toHaveBeenNthCalledWith(1, 'ans-1', { score: 3, myVote: 1 });
      expect(onUpdated).toHaveBeenNthCalledWith(2, 'ans-1', { score: 2, myVote: 0 });
      expect(coordinator.isVotingAnswer('ans-1')).toBe(false);
      expect(mockToastService.error).toHaveBeenCalled();
    });
  });

  describe('validate post', () => {
    it('validates post when currently false and invalidates when true', () => {
      const onUpdated = vi.fn();
      coordinator.onToggleValidatePost(samplePost, true, onUpdated);

      expect(mockCommunityService.validatePost).toHaveBeenCalledWith('post-1');
      expect(onUpdated).toHaveBeenCalledWith(true);

      const validatedPost = { ...samplePost, isTeacherValidated: true };
      coordinator.onToggleValidatePost(validatedPost, true, onUpdated);

      expect(mockCommunityService.invalidatePost).toHaveBeenCalledWith('post-1');
      expect(onUpdated).toHaveBeenCalledWith(false);
    });

    it('handles validate post failure with error toast', () => {
      mockCommunityService.validatePost.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      const onUpdated = vi.fn();

      coordinator.onToggleValidatePost(samplePost, true, onUpdated);

      expect(coordinator.isValidatingPost()).toBe(false);
      expect(mockToastService.error).toHaveBeenCalledWith('community.thread.errors.locked');
      expect(onUpdated).not.toHaveBeenCalled();
    });
  });

  describe('validate answer', () => {
    it('validates answer when false and invalidates when true', () => {
      const onUpdated = vi.fn();
      coordinator.onToggleValidateAnswer(sampleAnswer, true, onUpdated);

      expect(mockCommunityService.validateAnswer).toHaveBeenCalledWith('ans-1');
      expect(onUpdated).toHaveBeenCalledWith('ans-1', true);

      const validatedAnswer = { ...sampleAnswer, isTeacherValidated: true };
      coordinator.onToggleValidateAnswer(validatedAnswer, true, onUpdated);

      expect(mockCommunityService.invalidateAnswer).toHaveBeenCalledWith('ans-1');
      expect(onUpdated).toHaveBeenCalledWith('ans-1', false);
    });

    it('handles validate answer failure with error toast', () => {
      mockCommunityService.validateAnswer.mockReturnValue(
        throwError(() => makeApiError(403, 'access-denied')),
      );
      const onUpdated = vi.fn();

      coordinator.onToggleValidateAnswer(sampleAnswer, true, onUpdated);

      expect(coordinator.isValidatingAnswer('ans-1')).toBe(false);
      expect(mockToastService.error).toHaveBeenCalledWith('community.thread.errors.accessDenied');
      expect(onUpdated).not.toHaveBeenCalled();
    });
  });

  describe('reset', () => {
    it('clears all in-flight reaction states and dismisses tracked toasts', () => {
      // Trigger an error to track a toast
      mockCommunityService.votePost.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      coordinator.onVotePost(samplePost, true, 1, vi.fn());
      expect(mockToastService.error).toHaveBeenCalled();

      coordinator.isAcceptingAnswer.set(true);
      coordinator.isVotingPost.set(true);
      coordinator.votingAnswerIds.set(new Set(['ans-1']));
      coordinator.isValidatingPost.set(true);
      coordinator.validatingAnswerIds.set(new Set(['ans-2']));

      coordinator.reset();

      expect(coordinator.isAcceptingAnswer()).toBe(false);
      expect(coordinator.isVotingPost()).toBe(false);
      expect(coordinator.votingAnswerIds().size).toBe(0);
      expect(coordinator.isValidatingPost()).toBe(false);
      expect(coordinator.validatingAnswerIds().size).toBe(0);
      expect(mockToastService.dismiss).toHaveBeenCalledWith('toast-err-1');
    });

    it('dismisses toast tracked from failed acceptAnswer on reset', () => {
      mockToastService.error.mockReturnValueOnce('toast-accept-err');
      mockCommunityService.acceptAnswer.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      coordinator.onToggleAccept(sampleAnswer, vi.fn());
      expect(mockToastService.error).toHaveBeenCalled();

      coordinator.reset();

      expect(mockToastService.dismiss).toHaveBeenCalledWith('toast-accept-err');
    });

    it('dismisses toast tracked from failed voteAnswer on reset', () => {
      mockToastService.error.mockReturnValueOnce('toast-vote-ans-err');
      mockCommunityService.voteAnswer.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      coordinator.onVoteAnswer('ans-1', [sampleAnswer], true, 1, vi.fn());
      expect(mockToastService.error).toHaveBeenCalled();

      coordinator.reset();

      expect(mockToastService.dismiss).toHaveBeenCalledWith('toast-vote-ans-err');
    });
  });
});
