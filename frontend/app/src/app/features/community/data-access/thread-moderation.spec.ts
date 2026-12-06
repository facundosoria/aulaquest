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
  ThreadModerationCoordinator,
  parseTags,
  resolveDeleteError,
  resolveEditError,
} from './thread-moderation';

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

describe('ThreadModerationCoordinator', () => {
  let coordinator: ThreadModerationCoordinator;
  let mockCommunityService: {
    updatePost: ReturnType<typeof vi.fn>;
    updateAnswer: ReturnType<typeof vi.fn>;
    deletePost: ReturnType<typeof vi.fn>;
    deleteAnswer: ReturnType<typeof vi.fn>;
    searchPosts: ReturnType<typeof vi.fn>;
    moderate: ReturnType<typeof vi.fn>;
  };
  let mockToastService: {
    error: ReturnType<typeof vi.fn>;
    success: ReturnType<typeof vi.fn>;
    info: ReturnType<typeof vi.fn>;
  };
  let mockI18n: {
    t: ReturnType<typeof vi.fn>;
  };

  const samplePost: PostDetail = {
    id: 'post-1',
    cohortId: 'cohort-1',
    forumId: 'forum-1',
    authorUserId: 'user-1',
    title: 'Original Title',
    contentMarkdown: 'Original Content',
    status: 'OPEN',
    postType: 'QUESTION',
    score: 0,
    upvotesCount: 0,
    downvotesCount: 0,
    myVote: 0,
    answersCount: 0,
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
    tags: [{ id: 1, name: 'java', slug: 'java' }],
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
    contentMarkdown: 'Original Answer',
    score: 0,
    upvotesCount: 0,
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
      updatePost: vi.fn().mockReturnValue(of({ ...samplePost, title: 'Updated' })),
      updateAnswer: vi.fn().mockReturnValue(of({ ...sampleAnswer, contentMarkdown: 'Updated' })),
      deletePost: vi.fn().mockReturnValue(of(void 0)),
      deleteAnswer: vi.fn().mockReturnValue(of(void 0)),
      searchPosts: vi.fn().mockReturnValue(
        of({
          items: [
            { id: 'post-1', title: 'Self', status: 'OPEN' },
            { id: 'post-2', title: 'Other Dup', status: 'DUPLICATE' },
            { id: 'post-3', title: 'Valid Question', status: 'OPEN' },
          ],
        }),
      ),
      moderate: vi.fn().mockReturnValue(of(void 0)),
    };

    mockToastService = {
      error: vi.fn(),
      success: vi.fn(),
      info: vi.fn(),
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

    coordinator = runInInjectionContext(injector, () => new ThreadModerationCoordinator());
  });

  describe('helper functions', () => {
    it('parses comma-separated tag strings cleanly', () => {
      expect(parseTags('#java,  angular , #spring-boot ')).toEqual([
        'java',
        'angular',
        'spring-boot',
      ]);
      expect(parseTags('')).toEqual([]);
    });

    it('resolves edit errors', () => {
      expect(
        resolveEditError(makeApiError(422, 'validation'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.edit.errors.validationFailed');
      expect(resolveEditError(makeApiError(409, 'conflict'), mockI18n as unknown as I18nPort)).toBe(
        'community.thread.errors.locked',
      );
      expect(
        resolveEditError(makeApiError(403, 'access-denied'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.accessDenied');
      expect(resolveEditError(new Error('other'), mockI18n as unknown as I18nPort)).toBe(
        'community.thread.edit.error',
      );
    });

    it('tells hidden content apart from locked content on a 409', () => {
      const i18n = mockI18n as unknown as I18nPort;
      expect(resolveEditError(makeApiError(409, 'conflict'), i18n, true)).toBe(
        'community.thread.errors.hidden',
      );
      expect(resolveEditError(makeApiError(409, 'conflict'), i18n, false)).toBe(
        'community.thread.errors.locked',
      );
    });

    it('maps a 404 on edit to the content-unavailable message', () => {
      expect(
        resolveEditError(makeApiError(404, 'not-found'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.unavailable');
    });

    it('shows the text of the backend code before the 409 of a lock', () => {
      const problem = {
        ...makeApiError(409, 'edit-window-expired').problem,
        code: 'COMMUNITY_EDIT_WINDOW_EXPIRED',
        params: { minutes: 15 },
      };
      const i18n = {
        has: (key: string) => key === 'errors.byCode.COMMUNITY_EDIT_WINDOW_EXPIRED',
        t: (key: string, params?: Record<string, unknown>) =>
          `${key}:${String(params?.['minutes'])}`,
      } as unknown as I18nPort;
      const error = new ApiError(problem, 'edit-window-expired' as never);

      expect(resolveEditError(error, i18n)).toBe('errors.byCode.COMMUNITY_EDIT_WINDOW_EXPIRED:15');
      expect(resolveDeleteError(error, i18n)).toBe(
        'errors.byCode.COMMUNITY_EDIT_WINDOW_EXPIRED:15',
      );
    });

    it('passes the hidden state of the answer to the edit error', () => {
      mockCommunityService.updateAnswer.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      const onError = vi.fn();
      coordinator.submitEditAnswer('ans-1', false, vi.fn(), onError, true);
      expect(onError).toHaveBeenCalledWith('community.thread.errors.hidden');
    });

    it('resolves delete errors', () => {
      expect(
        resolveDeleteError(makeApiError(409, 'conflict'), mockI18n as unknown as I18nPort),
      ).toBe('community.thread.errors.locked');
      expect(resolveDeleteError(new Error('other'), mockI18n as unknown as I18nPort)).toBe(
        'community.thread.deleteConfirm.error',
      );
    });
  });

  describe('post inline edit flow', () => {
    it('starts, tracks dirty state, cancels, and submits post edit', () => {
      expect(coordinator.startEditPost(samplePost)).toBe(true);
      expect(coordinator.isEditingPost()).toBe(true);
      expect(coordinator.editPostTitle()).toBe('Original Title');

      coordinator.editPostTitle.set('Changed Title');
      expect(coordinator.isPostEditDirty(samplePost)).toBe(true);

      const onSuccess = vi.fn();
      const onError = vi.fn();
      coordinator.submitEditPost('post-1', true, false, onSuccess, onError);

      expect(mockCommunityService.updatePost).toHaveBeenCalledWith(
        'post-1',
        expect.objectContaining({ title: 'Changed Title' }),
      );
      expect(onSuccess).toHaveBeenCalled();
      expect(coordinator.isEditingPost()).toBe(false);
      expect(onError).not.toHaveBeenCalled();
    });

    it('handles post edit error', () => {
      mockCommunityService.updatePost.mockReturnValue(
        throwError(() => makeApiError(409, 'conflict')),
      );
      coordinator.startEditPost(samplePost);

      const onSuccess = vi.fn();
      const onError = vi.fn();
      coordinator.submitEditPost('post-1', true, false, onSuccess, onError);

      expect(onError).toHaveBeenCalledWith('community.thread.errors.locked');
      expect(onSuccess).not.toHaveBeenCalled();
    });
  });

  describe('answer inline edit flow', () => {
    it('starts, cancels, and submits answer edit', () => {
      expect(coordinator.startEditAnswer(sampleAnswer, false, false)).toBe(true);
      expect(coordinator.editingAnswerId()).toBe('ans-1');
      expect(coordinator.editAnswerContent()).toBe('Original Answer');

      coordinator.editAnswerContent.set('Updated content');
      expect(coordinator.isAnswerEditDirty(sampleAnswer)).toBe(true);

      const onSuccess = vi.fn();
      const onError = vi.fn();
      coordinator.submitEditAnswer('ans-1', false, onSuccess, onError);

      expect(mockCommunityService.updateAnswer).toHaveBeenCalledWith(
        'ans-1',
        expect.objectContaining({ contentMarkdown: 'Updated content' }),
      );
      expect(onSuccess).toHaveBeenCalled();
      expect(coordinator.editingAnswerId()).toBeNull();
    });

    it('starts from the stored format of the answer, Markdown when it has none', () => {
      coordinator.startEditAnswer({ ...sampleAnswer, contentFormat: 'HTML' }, false, false);
      expect(coordinator.editAnswerFormat()).toBe('HTML');

      coordinator.cancelEditAnswer();
      coordinator.startEditAnswer({ ...sampleAnswer, contentFormat: null }, false, false);
      expect(coordinator.editAnswerFormat()).toBe('MARKDOWN');
    });

    it('counts a changed format as an unsaved edit and sends it with the body', () => {
      coordinator.startEditAnswer({ ...sampleAnswer, contentFormat: 'MARKDOWN' }, false, false);
      expect(coordinator.isAnswerEditDirty({ ...sampleAnswer, contentFormat: 'MARKDOWN' })).toBe(
        false,
      );

      coordinator.editAnswerFormat.set('HTML');
      expect(coordinator.isAnswerEditDirty({ ...sampleAnswer, contentFormat: 'MARKDOWN' })).toBe(
        true,
      );

      coordinator.submitEditAnswer('ans-1', false, vi.fn(), vi.fn());
      expect(mockCommunityService.updateAnswer).toHaveBeenCalledWith(
        'ans-1',
        expect.objectContaining({ contentMarkdown: 'Original Answer', contentFormat: 'HTML' }),
      );
    });

    it('keeps the sent format on the updated answer when the response does not echo it', () => {
      mockCommunityService.updateAnswer.mockReturnValue(of({ contentMarkdown: 'Updated' }));
      coordinator.startEditAnswer(sampleAnswer, false, false);
      coordinator.editAnswerFormat.set('HTML');

      const onSuccess = vi.fn();
      coordinator.submitEditAnswer('ans-1', false, onSuccess, vi.fn());

      expect(onSuccess).toHaveBeenCalledWith({ contentMarkdown: 'Updated', contentFormat: 'HTML' });
    });

    it('allows transitioning between edits when the current answer edit is pristine (not dirty)', () => {
      const secondAnswer: ThreadAnswer = {
        ...sampleAnswer,
        id: 'ans-2',
        contentMarkdown: 'Second Answer',
      };

      // 1. Open answer 1 for editing
      expect(coordinator.startEditAnswer(sampleAnswer, false, false)).toBe(true);
      expect(coordinator.editingAnswerId()).toBe('ans-1');
      expect(coordinator.isAnswerEditDirty(sampleAnswer)).toBe(false);

      // 2. Switching to post edit succeeds because answer 1 was not modified (pristine)
      const warnSpy = vi.fn();
      expect(coordinator.startEditPost(samplePost, false, warnSpy)).toBe(true);
      expect(coordinator.isEditingPost()).toBe(true);
      expect(coordinator.editingAnswerId()).toBeNull();
      expect(warnSpy).not.toHaveBeenCalled();

      coordinator.cancelEditPost();

      // 3. Open answer 1 again
      expect(coordinator.startEditAnswer(sampleAnswer, false, false)).toBe(true);
      expect(coordinator.editingAnswerId()).toBe('ans-1');

      // 4. Switching to answer 2 succeeds because answer 1 was not modified
      expect(coordinator.startEditAnswer(secondAnswer, false, false, warnSpy)).toBe(true);
      expect(coordinator.editingAnswerId()).toBe('ans-2');
      expect(warnSpy).not.toHaveBeenCalled();

      // 5. If answer 2 is modified (dirty), switching to another edit triggers warning and is blocked
      coordinator.editAnswerContent.set('Dirty answer 2 content');
      expect(coordinator.isAnswerEditDirty(secondAnswer)).toBe(true);

      expect(coordinator.startEditPost(samplePost, true, warnSpy)).toBe(false);
      expect(warnSpy).toHaveBeenCalledTimes(1);

      expect(coordinator.startEditAnswer(sampleAnswer, false, true, warnSpy)).toBe(false);
      expect(warnSpy).toHaveBeenCalledTimes(2);
    });
  });

  describe('deletion flows', () => {
    it('requests and confirms post deletion', () => {
      coordinator.requestDeletePost(samplePost);
      expect(coordinator.deleteTarget()).toEqual({ type: 'post', id: 'post-1' });
      expect(coordinator.isDeleteConfirmOpen()).toBe(true);

      const onPostDeleted = vi.fn();
      const onAnswerDeleted = vi.fn();
      const onError = vi.fn();
      coordinator.confirmDelete(onPostDeleted, onAnswerDeleted, onError);

      expect(mockCommunityService.deletePost).toHaveBeenCalledWith('post-1');
      expect(onPostDeleted).toHaveBeenCalledWith('post-1');
      expect(coordinator.isDeleteConfirmOpen()).toBe(false);
      expect(coordinator.deleteTarget()).toBeNull();
    });

    it('requests and confirms answer deletion', () => {
      coordinator.requestDeleteAnswer(sampleAnswer);
      expect(coordinator.deleteTarget()).toEqual({ type: 'answer', id: 'ans-1' });

      const onPostDeleted = vi.fn();
      const onAnswerDeleted = vi.fn();
      const onError = vi.fn();
      coordinator.confirmDelete(onPostDeleted, onAnswerDeleted, onError);

      expect(mockCommunityService.deleteAnswer).toHaveBeenCalledWith('ans-1');
      expect(onAnswerDeleted).toHaveBeenCalledWith('ans-1');
      expect(coordinator.isDeleteConfirmOpen()).toBe(false);
    });

    it('cancels deletion dialog', () => {
      coordinator.requestDeletePost(samplePost);
      coordinator.cancelDelete();

      expect(coordinator.isDeleteConfirmOpen()).toBe(false);
      expect(coordinator.deleteTarget()).toBeNull();
    });
  });

  describe('moderation panel and duplicate search', () => {
    it('opens and closes moderation panel', () => {
      coordinator.openModerationPanel('CLOSE');
      expect(coordinator.moderationAction()).toBe('CLOSE');

      coordinator.cancelModeration();
      expect(coordinator.moderationAction()).toBeNull();
    });

    it('performs duplicate search and filters out self and duplicate questions', () => {
      coordinator.onDuplicateSearch('cohort-1', 'search query', 'post-1');

      expect(mockCommunityService.searchPosts).toHaveBeenCalledWith('cohort-1', 'search query');
      expect(coordinator.duplicateResults().length).toBe(1);
      expect(coordinator.duplicateResults()[0].id).toBe('post-3');
    });

    it('confirms moderation submission', () => {
      coordinator.openModerationPanel('CLOSE');
      const onSuccess = vi.fn();
      const onError = vi.fn();

      coordinator.confirmModeration(
        samplePost,
        { reason: 'Duplicate question' },
        onSuccess,
        onError,
      );

      expect(mockCommunityService.moderate).toHaveBeenCalledWith(
        'POST',
        'post-1',
        expect.objectContaining({ action: 'CLOSE', reason: 'Duplicate question' }),
      );
      expect(onSuccess).toHaveBeenCalledWith('CLOSE', false);
      expect(coordinator.moderationAction()).toBeNull();
    });
  });

  describe('reset', () => {
    it('clears all edit, delete, and moderation states', () => {
      coordinator.isEditingPost.set(true);
      coordinator.editingAnswerId.set('ans-1');
      coordinator.deleteTarget.set({ type: 'post', id: 'post-1' });
      coordinator.moderationAction.set('LOCK');

      coordinator.reset();

      expect(coordinator.isEditingPost()).toBe(false);
      expect(coordinator.editingAnswerId()).toBeNull();
      expect(coordinator.deleteTarget()).toBeNull();
      expect(coordinator.moderationAction()).toBeNull();
    });
  });
});
