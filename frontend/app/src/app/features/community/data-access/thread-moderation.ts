import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, Subscription } from 'rxjs';

import { I18nPort } from '../../../core/i18n/i18n.port';
import { errorCodeMessage, errorStatus } from '../../../core/http/user-error-message';
import { ApiError } from '../../../core/models/problem-details.model';
import {
  FeedItem,
  ModerationSubmission,
  PostContentFormat,
  PostDetail,
  PostModerationPanelAction,
  ThreadAnswer,
  UpdateAnswerRequest,
  UpdatePostRequest,
} from './community.models';
import { CommunityService } from './community.service';
import { draftPostFormat } from './content-format';
import { moderationErrorKey } from './post-moderation';

/** Parses a comma-separated string into cleaned tag names. */
export function parseTags(tagsStr: string): string[] {
  return tagsStr
    .split(',')
    .map(t => t.trim().replace(/^#+/, ''))
    .filter(t => t.length > 0);
}

/**
 * Resolves a user-facing error message for failed inline edit operations.
 *
 * @param error What the edit request threw.
 * @param i18n Translator.
 * @param contentHidden Whether the client knows the edited content is hidden by moderation. The
 *   backend answers the same generic 409 for locked and hidden content, so this tells them apart.
 */
export function resolveEditError(error: unknown, i18n: I18nPort, contentHidden = false): string {
  const byCode = errorCodeMessage(error, i18n);
  if (byCode) return byCode;
  if (error instanceof ApiError) {
    const type = error.problem.type ?? '';
    const slug = error.slug ?? type.split('/').pop() ?? '';
    if (slug === 'validation' || slug === 'validation-failed' || errorStatus(error) === 422) {
      return i18n.t('community.thread.edit.errors.validationFailed');
    }
    if (slug === 'community-read-only') {
      return i18n.t('community.thread.errors.readOnly');
    }
    if (slug === 'conflict' || errorStatus(error) === 409) {
      return i18n.t(
        contentHidden ? 'community.thread.errors.hidden' : 'community.thread.errors.locked',
      );
    }
    if (slug === 'access-denied' || errorStatus(error) === 403) {
      return i18n.t('community.thread.errors.accessDenied');
    }
    if (errorStatus(error) === 404) {
      return i18n.t('community.thread.errors.unavailable');
    }
  }
  return i18n.t('community.thread.edit.error');
}

/** Resolves a user-facing error message for failed delete operations. */
export function resolveDeleteError(error: unknown, i18n: I18nPort): string {
  const byCode = errorCodeMessage(error, i18n);
  if (byCode) return byCode;
  if (error instanceof ApiError) {
    const type = error.problem.type ?? '';
    const slug = type.split('/').pop() ?? '';
    if (slug === 'community-read-only') {
      return i18n.t('community.thread.errors.readOnly');
    }
    if (slug === 'conflict' || errorStatus(error) === 409) {
      return i18n.t('community.thread.errors.locked');
    }
    if (slug === 'access-denied' || errorStatus(error) === 403) {
      return i18n.t('community.thread.errors.accessDenied');
    }
  }
  return i18n.t('community.thread.deleteConfirm.error');
}

/**
 * Coordinates post and answer inline editing, deletion confirmation flows,
 * duplicate searches, and moderation actions for a community thread.
 */
@Injectable()
export class ThreadModerationCoordinator {
  // Post Edit state
  readonly isEditingPost = signal(false);
  readonly editPostTitle = signal('');
  readonly editPostTags = signal('');
  readonly editPostContent = signal('');
  readonly editPostFormat = signal<PostContentFormat>('MARKDOWN');
  readonly editPostReason = signal('');
  readonly editPostSubmitted = signal(false);
  readonly isUpdatingPost = signal(false);

  // Answer Edit state
  readonly editingAnswerId = signal<string | null>(null);
  readonly editAnswerContent = signal('');
  readonly editAnswerFormat = signal<PostContentFormat>('MARKDOWN');
  readonly editAnswerReason = signal('');
  readonly editAnswerSubmitted = signal(false);
  readonly isUpdatingAnswer = signal(false);

  // Deletion state
  readonly deleteTarget = signal<{ type: 'post' | 'answer'; id: string } | null>(null);
  readonly isDeleteConfirmOpen = signal(false);
  readonly confirmingCommentId = signal('');
  readonly commentDeleteFailure = signal<{ commentId: string; message: string } | null>(null);
  readonly isDeleting = signal(false);

  // Moderation state
  readonly moderationAction = signal<PostModerationPanelAction | null>(null);
  readonly isModerating = signal(false);
  readonly moderationErrorKey = signal<string | null>(null);
  readonly duplicateResults = signal<FeedItem[]>([]);
  readonly isSearchingDuplicates = signal(false);
  readonly duplicateSearchFailed = signal(false);

  private duplicateSearch: Subscription | null = null;

  private readonly communityService = inject(CommunityService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  /** Reset all moderation and edit signals. */
  reset(): void {
    this.isEditingPost.set(false);
    this.editPostSubmitted.set(false);
    this.isUpdatingPost.set(false);

    this.editingAnswerId.set(null);
    this.editAnswerSubmitted.set(false);
    this.isUpdatingAnswer.set(false);

    this.deleteTarget.set(null);
    this.isDeleteConfirmOpen.set(false);
    this.confirmingCommentId.set('');
    this.commentDeleteFailure.set(null);
    this.isDeleting.set(false);

    this.forgetDuplicateSearch();
    this.moderationAction.set(null);
    this.moderationErrorKey.set(null);
    this.isModerating.set(false);
  }

  // --- Inline Edit Methods ---

  isPostEditDirty(post: PostDetail | null): boolean {
    if (!this.isEditingPost() || !post) return false;
    const originalTags = post.tags?.map(t => t.name).join(', ') ?? '';
    const originalContent = post.contentMarkdown ?? '';
    return (
      this.editPostTitle() !== post.title ||
      this.editPostTags() !== originalTags ||
      this.editPostContent() !== originalContent ||
      this.editPostFormat() !== draftPostFormat(post.contentFormat) ||
      this.editPostReason().trim() !== ''
    );
  }

  isAnswerEditDirty(answer: ThreadAnswer | null): boolean {
    const answerId = this.editingAnswerId();
    if (!answerId || answer?.id !== answerId) return false;
    const originalContent = answer.contentMarkdown ?? '';
    return (
      this.editAnswerContent() !== originalContent ||
      this.editAnswerFormat() !== draftPostFormat(answer.contentFormat) ||
      this.editAnswerReason().trim() !== ''
    );
  }

  startEditPost(post: PostDetail, isAnswerDirty = false, onUnsavedWarning?: () => void): boolean {
    if (this.isEditingPost()) return false;
    if (isAnswerDirty) {
      onUnsavedWarning?.();
      return false;
    }

    this.cancelEditAnswer();
    this.editPostTitle.set(post.title);
    this.editPostTags.set(post.tags?.map(t => t.name).join(', ') ?? '');
    this.editPostContent.set(post.contentMarkdown ?? '');
    this.editPostFormat.set(draftPostFormat(post.contentFormat));
    this.editPostReason.set('');
    this.editPostSubmitted.set(false);
    this.isEditingPost.set(true);
    return true;
  }

  cancelEditPost(): void {
    this.isEditingPost.set(false);
  }

  submitEditPost(
    postId: string,
    canEditBody: boolean,
    isReasonRequired: boolean,
    onSuccess: (updated: PostDetail) => void,
    onError: (msg: string) => void,
  ): void {
    this.isUpdatingPost.set(true);

    const tags = parseTags(this.editPostTags());
    const request: UpdatePostRequest = {
      title: this.editPostTitle().trim(),
      tags,
    };

    if (canEditBody) {
      request.contentMarkdown = this.editPostContent().trim();
      request.contentFormat = this.editPostFormat();
    }
    if (isReasonRequired) {
      request.reason = this.editPostReason().trim();
    }

    this.communityService
      .updatePost(postId, request)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: updated => {
          this.isEditingPost.set(false);
          this.isUpdatingPost.set(false);
          onSuccess(updated);
        },
        error: err => {
          this.isUpdatingPost.set(false);
          onError(resolveEditError(err, this.i18n));
        },
      });
  }

  startEditAnswer(
    answer: ThreadAnswer,
    isPostDirty: boolean,
    isAnswerDirty = false,
    onUnsavedWarning?: () => void,
  ): boolean {
    if (this.editingAnswerId() === answer.id) return false;

    if (isPostDirty || (isAnswerDirty && this.editingAnswerId() !== answer.id)) {
      onUnsavedWarning?.();
      return false;
    }

    this.cancelEditPost();
    this.editingAnswerId.set(answer.id);
    this.editAnswerContent.set(answer.contentMarkdown ?? '');
    this.editAnswerFormat.set(draftPostFormat(answer.contentFormat));
    this.editAnswerReason.set('');
    this.editAnswerSubmitted.set(false);
    return true;
  }

  cancelEditAnswer(): void {
    this.editingAnswerId.set(null);
  }

  submitEditAnswer(
    answerId: string,
    isReasonRequired: boolean,
    onSuccess: (updated: Partial<ThreadAnswer>) => void,
    onError: (msg: string) => void,
    isHidden = false,
  ): void {
    this.isUpdatingAnswer.set(true);

    const request: UpdateAnswerRequest = {
      contentMarkdown: this.editAnswerContent().trim(),
      contentFormat: this.editAnswerFormat(),
    };
    if (isReasonRequired) {
      request.reason = this.editAnswerReason().trim();
    }

    this.communityService
      .updateAnswer(answerId, request)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: updated => {
          this.editingAnswerId.set(null);
          this.isUpdatingAnswer.set(false);
          // If the response does not echo the format, the one that was sent still describes the body.
          onSuccess({ contentFormat: request.contentFormat, ...updated });
        },
        error: err => {
          this.isUpdatingAnswer.set(false);
          onError(resolveEditError(err, this.i18n, isHidden));
        },
      });
  }

  // --- Deletion Methods ---

  requestDeletePost(post: PostDetail): void {
    this.deleteTarget.set({ type: 'post', id: post.id });
    this.isDeleteConfirmOpen.set(true);
  }

  requestDeleteAnswer(answer: ThreadAnswer): void {
    this.deleteTarget.set({ type: 'answer', id: answer.id });
    this.isDeleteConfirmOpen.set(true);
  }

  cancelDelete(): void {
    this.isDeleteConfirmOpen.set(false);
    this.deleteTarget.set(null);
  }

  confirmDelete(
    onPostDeleted: (id: string) => void,
    onAnswerDeleted: (id: string) => void,
    onError: (msg: string) => void,
  ): void {
    const target = this.deleteTarget();
    if (!target || this.isDeleting()) return;

    this.isDeleting.set(true);

    if (target.type === 'post') {
      this.communityService
        .deletePost(target.id)
        .pipe(this.untilDestroyed())
        .subscribe({
          next: () => {
            this.isDeleting.set(false);
            this.isDeleteConfirmOpen.set(false);
            this.deleteTarget.set(null);
            onPostDeleted(target.id);
          },
          error: err => {
            this.isDeleting.set(false);
            onError(resolveDeleteError(err, this.i18n));
          },
        });
    } else {
      this.communityService
        .deleteAnswer(target.id)
        .pipe(this.untilDestroyed())
        .subscribe({
          next: () => {
            this.isDeleting.set(false);
            this.isDeleteConfirmOpen.set(false);
            this.deleteTarget.set(null);
            onAnswerDeleted(target.id);
          },
          error: err => {
            this.isDeleting.set(false);
            onError(resolveDeleteError(err, this.i18n));
          },
        });
    }
  }

  // --- Moderation & Duplicate Search Methods ---

  openModerationPanel(action: PostModerationPanelAction): void {
    this.forgetDuplicateSearch();
    this.moderationErrorKey.set(null);
    this.moderationAction.set(action);
  }

  cancelModeration(): void {
    if (this.isModerating()) return;
    this.closeModerationPanel();
  }

  closeModerationPanel(): void {
    this.forgetDuplicateSearch();
    this.moderationAction.set(null);
    this.moderationErrorKey.set(null);
  }

  forgetDuplicateSearch(): void {
    this.duplicateSearch?.unsubscribe();
    this.duplicateResults.set([]);
    this.isSearchingDuplicates.set(false);
    this.duplicateSearchFailed.set(false);
  }

  onDuplicateSearch(cohortId: string, query: string, currentPostId?: string): void {
    this.duplicateSearch?.unsubscribe();
    this.duplicateSearchFailed.set(false);
    if (!query) {
      this.duplicateResults.set([]);
      this.isSearchingDuplicates.set(false);
      return;
    }
    this.isSearchingDuplicates.set(true);
    this.duplicateSearch = this.communityService
      .searchPosts(cohortId, query)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: page => {
          this.duplicateResults.set(
            page.items.filter(item => item.id !== currentPostId && item.status !== 'DUPLICATE'),
          );
          this.isSearchingDuplicates.set(false);
        },
        error: () => {
          this.duplicateResults.set([]);
          this.duplicateSearchFailed.set(true);
          this.isSearchingDuplicates.set(false);
        },
      });
  }

  confirmModeration(
    post: PostDetail,
    submission: ModerationSubmission,
    onSuccess: (action: PostModerationPanelAction, isDuplicate: boolean) => void,
    onError: (is409: boolean) => void,
  ): void {
    const action = this.moderationAction();
    if (!action || !post || this.isModerating()) return;

    this.isModerating.set(true);
    this.moderationErrorKey.set(null);
    const isDuplicate = action === 'DUPLICATE';

    this.communityService
      .moderate('POST', post.id, {
        action: action === 'UNFEATURE' ? 'FEATURE' : action,
        reason: submission.reason,
        reportId: null,
        ...(isDuplicate && { canonicalPostId: submission.canonicalPostId }),
      })
      .pipe(this.untilDestroyed())
      .subscribe({
        next: () => {
          this.isModerating.set(false);
          this.closeModerationPanel();
          onSuccess(action, isDuplicate);
        },
        error: err => {
          this.isModerating.set(false);
          const base = isDuplicate
            ? 'community.duplicate.errors.'
            : 'community.postModeration.errors.';
          const key = moderationErrorKey(err, base);
          this.moderationErrorKey.set(key);
          const is409 = err instanceof ApiError && err.problem.status === 409;
          onError(is409);
        },
      });
  }

  private untilDestroyed<T>(): (source: Observable<T>) => Observable<T> {
    return (source: Observable<T>): Observable<T> =>
      source.pipe(takeUntilDestroyed<T>(this.destroyRef));
  }
}
