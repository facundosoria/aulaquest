import '@angular/compiler';
import { describe, expect, it } from 'vitest';

import { CohortPermissions, PostDetail, ThreadAnswer } from './community.models';
import {
  ThreadViewerContext,
  buildAnswerMenuItems,
  buildPostMenuItems,
  canDeleteAnswer,
  canDeletePost,
  canEditAnswer,
  canEditPost,
  canFeaturePost,
  canMarkDuplicatePost,
  canReport,
  getStatusActions,
} from './thread-permissions';

function stubPermissions(overrides: Partial<CohortPermissions> = {}): CohortPermissions {
  return {
    canCreatePosts: false,
    canReply: false,
    canVote: false,
    canEditTagsAndTitles: false,
    canCloseQuestions: false,
    canMarkDuplicates: false,
    canHideContent: false,
    canManageReports: false,
    canValidateOfficially: false,
    canLockPosts: false,
    canFeaturePosts: false,
    canAssignModerators: false,
    canViewAudit: false,
    canCreateForums: false,
    ...overrides,
  };
}

describe('thread-permissions', () => {
  const basePost: PostDetail = {
    id: 'post-1',
    cohortId: 'cohort-1',
    forumId: 'forum-1',
    postType: 'QUESTION',
    title: 'Titulo de prueba',
    contentMarkdown: 'Contenido del post',
    status: 'OPEN',
    authorUserId: 'user-author',
    score: 5,
    upvotesCount: 5,
    downvotesCount: 0,
    myVote: 0,
    answersCount: 1,
    viewsCount: 10,
    isFeatured: false,
    isTeacherValidated: false,
    isDeleted: false,
    createdAt: '2026-10-24T12:00:00Z',
    updatedAt: '2026-10-24T12:00:00Z',
    author: {
      userId: 'user-author',
      displayName: 'Author User',
      avatarUrl: null,
    },
    tags: [],
    answers: [],
    comments: [],
    attachments: [],
    agentNotes: [],
    page: 0,
    size: 50,
    totalAnswers: 1,
    totalPages: 1,
  };

  const baseAnswer: ThreadAnswer = {
    id: 'ans-1',
    postId: 'post-1',
    contentMarkdown: 'Respuesta de prueba',
    authorUserId: 'user-ans-author',
    score: 2,
    upvotesCount: 2,
    downvotesCount: 0,
    myVote: 0,
    isAccepted: false,
    isTeacherValidated: false,
    isHidden: false,
    isDeleted: false,
    createdAt: '2026-10-24T12:30:00Z',
    updatedAt: '2026-10-24T12:30:00Z',
    author: {
      userId: 'user-ans-author',
      displayName: 'Answer Author',
      avatarUrl: null,
    },
    comments: [],
  };

  const studentViewer: ThreadViewerContext = {
    userId: 'user-student',
    cohortRole: 'STUDENT',
    isStaff: false,
    isReadOnly: false,
    permissions: stubPermissions(),
  };

  const authorViewer: ThreadViewerContext = {
    ...studentViewer,
    userId: 'user-author',
  };

  const staffViewer: ThreadViewerContext = {
    userId: 'user-teacher',
    cohortRole: 'PROFESSOR',
    isStaff: true,
    isReadOnly: false,
    permissions: stubPermissions({
      canEditTagsAndTitles: true,
      canFeaturePosts: true,
      canMarkDuplicates: true,
      canLockPosts: true,
      canCloseQuestions: true,
      canManageReports: true,
    }),
  };

  describe('canEditPost', () => {
    it('allows author to edit their own open post', () => {
      expect(canEditPost(basePost, authorViewer)).toBe(true);
    });

    it('denies author from editing a locked post', () => {
      expect(canEditPost({ ...basePost, status: 'LOCKED' }, authorViewer)).toBe(false);
    });

    it('denies non-author student without edit permissions', () => {
      expect(canEditPost(basePost, studentViewer)).toBe(false);
    });

    it('allows student with canEditTagsAndTitles permission', () => {
      const privilegedStudent: ThreadViewerContext = {
        ...studentViewer,
        permissions: { ...studentViewer.permissions!, canEditTagsAndTitles: true },
      };
      expect(canEditPost(basePost, privilegedStudent)).toBe(true);
    });

    it('denies the author from editing their own hidden post', () => {
      expect(canEditPost({ ...basePost, status: 'HIDDEN' }, authorViewer)).toBe(false);
    });

    it('keeps staff and privileged moderators editing a hidden post of someone else', () => {
      expect(canEditPost({ ...basePost, status: 'HIDDEN' }, staffViewer)).toBe(true);
      const moderator: ThreadViewerContext = {
        ...studentViewer,
        permissions: { ...studentViewer.permissions!, canEditTagsAndTitles: true },
      };
      expect(canEditPost({ ...basePost, status: 'HIDDEN' }, moderator)).toBe(true);
    });

    it('allows staff to edit any post, even locked', () => {
      expect(canEditPost({ ...basePost, status: 'LOCKED' }, staffViewer)).toBe(true);
    });

    it('denies editing deleted posts or in read-only mode', () => {
      expect(canEditPost({ ...basePost, isDeleted: true }, authorViewer)).toBe(false);
      expect(canEditPost(basePost, { ...authorViewer, isReadOnly: true })).toBe(false);
      expect(canEditPost(basePost, { ...staffViewer, isReadOnly: true })).toBe(false);
    });
  });

  describe('canDeletePost', () => {
    it('allows author to delete their own post', () => {
      expect(canDeletePost(basePost, authorViewer)).toBe(true);
    });

    it('allows staff to delete any post', () => {
      expect(canDeletePost(basePost, staffViewer)).toBe(true);
    });

    it('denies other students from deleting third-party post', () => {
      expect(canDeletePost(basePost, studentViewer)).toBe(false);
    });

    it('denies deleting when post is already deleted or in read-only mode', () => {
      expect(canDeletePost({ ...basePost, isDeleted: true }, authorViewer)).toBe(false);
      expect(canDeletePost(basePost, { ...authorViewer, isReadOnly: true })).toBe(false);
    });
  });

  describe('canEditAnswer & canDeleteAnswer', () => {
    const answerAuthorViewer: ThreadViewerContext = {
      ...studentViewer,
      userId: 'user-ans-author',
    };

    it('allows answer author to edit when post is open', () => {
      expect(canEditAnswer(baseAnswer, basePost, answerAuthorViewer)).toBe(true);
    });

    it('denies answer author from editing when post is locked', () => {
      expect(canEditAnswer(baseAnswer, { ...basePost, status: 'LOCKED' }, answerAuthorViewer)).toBe(
        false,
      );
    });

    it('denies answer author from editing their own hidden answer', () => {
      expect(canEditAnswer({ ...baseAnswer, isHidden: true }, basePost, answerAuthorViewer)).toBe(
        false,
      );
    });

    it('keeps staff editing a hidden answer of someone else', () => {
      expect(canEditAnswer({ ...baseAnswer, isHidden: true }, basePost, staffViewer)).toBe(true);
    });

    it('allows staff to edit answers even on locked posts', () => {
      expect(canEditAnswer(baseAnswer, { ...basePost, status: 'LOCKED' }, staffViewer)).toBe(true);
    });

    it('denies editing when answer is deleted or read-only', () => {
      expect(canEditAnswer({ ...baseAnswer, isDeleted: true }, basePost, answerAuthorViewer)).toBe(
        false,
      );
      expect(canEditAnswer(baseAnswer, basePost, { ...answerAuthorViewer, isReadOnly: true })).toBe(
        false,
      );
    });

    it('allows answer author and staff to delete answer', () => {
      expect(canDeleteAnswer(baseAnswer, answerAuthorViewer)).toBe(true);
      expect(canDeleteAnswer(baseAnswer, staffViewer)).toBe(true);
      expect(canDeleteAnswer(baseAnswer, studentViewer)).toBe(false);
    });
  });

  describe('canReport', () => {
    it('allows reporting third-party content', () => {
      expect(canReport('other-user', studentViewer)).toBe(true);
    });

    it('denies reporting own content', () => {
      expect(canReport('user-student', studentViewer)).toBe(false);
    });

    it('denies reporting in read-only community or when unauthenticated', () => {
      expect(canReport('other-user', { ...studentViewer, isReadOnly: true })).toBe(false);
      expect(canReport('other-user', { ...studentViewer, userId: null })).toBe(false);
    });
  });

  describe('canFeaturePost & canMarkDuplicatePost', () => {
    it('allows staff with permission to feature open question', () => {
      expect(canFeaturePost(basePost, staffViewer)).toBe(true);
    });

    it('denies featuring resolutions or non-questions', () => {
      expect(canFeaturePost({ ...basePost, postType: 'CHALLENGE_RESOLUTION' }, staffViewer)).toBe(
        false,
      );
    });

    it('allows staff to mark duplicate when not already duplicate', () => {
      expect(canMarkDuplicatePost(basePost, staffViewer)).toBe(true);
      expect(canMarkDuplicatePost({ ...basePost, status: 'DUPLICATE' }, staffViewer)).toBe(false);
    });

    it('returns available status actions for staff and empty for student', () => {
      expect(getStatusActions(basePost, staffViewer)).toContain('LOCK');
      expect(getStatusActions(basePost, studentViewer)).toEqual([]);
    });
  });

  describe('buildPostMenuItems & buildAnswerMenuItems', () => {
    const translate = (key: string): string => key;

    it('builds edit and delete actions for author', () => {
      const items = buildPostMenuItems(basePost, authorViewer, translate);
      expect(items.some(i => i.id === 'edit')).toBe(true);
      expect(items.some(i => i.id === 'delete')).toBe(true);
    });

    it('builds moderation and feature actions for staff', () => {
      const items = buildPostMenuItems(basePost, staffViewer, translate);
      expect(items.some(i => i.id.startsWith('moderate:'))).toBe(true);
      expect(items.some(i => i.id === 'duplicate')).toBe(true);
    });

    it('builds answer menu items correctly', () => {
      const answerAuthorViewer: ThreadViewerContext = {
        ...studentViewer,
        userId: 'user-ans-author',
      };
      const items = buildAnswerMenuItems(baseAnswer, basePost, answerAuthorViewer, translate);
      expect(items.map(i => i.id)).toEqual(['edit', 'delete']);
    });
  });
});
