import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import { I18nPort } from '../../../core/i18n/i18n.port';
import { errorCodeMessage, errorStatus } from '../../../core/http/user-error-message';
import { ApiError } from '../../../core/models/problem-details.model';
import { ToastService } from '../../../core/services/toast.service';
import { PostDetail, ThreadAnswer, VoteValue } from './community.models';
import { CommunityService } from './community.service';
import { VoteState, applyVote, voteErrorKey } from './post-votes';

/**
 * Resolves a user-facing error message for failed solution acceptance.
 */
export function resolveAcceptError(error: unknown, i18n: I18nPort): string {
  const byCode = errorCodeMessage(error, i18n);
  if (byCode) return byCode;
  if (error instanceof ApiError) {
    const type = error.problem.type ?? '';
    const slug = type.split('/').pop() ?? '';
    if (slug === 'conflict' || errorStatus(error) === 409) {
      return i18n.t('community.thread.errors.locked');
    }
    if (slug === 'access-denied' || errorStatus(error) === 403) {
      return i18n.t('community.thread.errors.notAuthor');
    }
    if (slug === 'community-read-only') {
      return i18n.t('community.thread.errors.readOnly');
    }
  }
  return i18n.t('community.thread.errors.acceptFailed');
}

/**
 * Resolves a user-facing error message for failed teacher validation operations.
 */
export function resolveValidateError(error: unknown, i18n: I18nPort): string {
  const byCode = errorCodeMessage(error, i18n);
  if (byCode) return byCode;
  if (error instanceof ApiError) {
    const type = error.problem.type ?? '';
    const slug = type.split('/').pop() ?? '';
    // The backend answers a read-only community with 409, so it must be told apart from a lock first.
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
  return i18n.t('community.thread.errors.validateFailed');
}

/**
 * Coordinates community thread reaction flows:
 * post/answer votes with optimistic updates and rollbacks,
 * solution acceptance, and official teacher validations.
 */
@Injectable()
export class ThreadReactionsCoordinator {
  /** Guard flag preventing concurrent accept/unaccept toggles. */
  readonly isAcceptingAnswer = signal(false);

  /** In-flight vote state for the main post. */
  readonly isVotingPost = signal(false);

  /** In-flight vote states per answer ID. */
  readonly votingAnswerIds = signal<Set<string>>(new Set());

  /** In-flight validation toggle for the main post. */
  readonly isValidatingPost = signal(false);

  /** In-flight validation toggles per answer ID. */
  readonly validatingAnswerIds = signal<Set<string>>(new Set());

  private readonly toastIds = new Set<string>();

  private readonly communityService = inject(CommunityService);
  private readonly toastService = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    this.destroyRef.onDestroy(() => this.dismissToasts());
  }

  /** Resets state between threads. */
  reset(): void {
    this.isAcceptingAnswer.set(false);
    this.isVotingPost.set(false);
    this.votingAnswerIds.set(new Set());
    this.isValidatingPost.set(false);
    this.validatingAnswerIds.set(new Set());
    this.dismissToasts();
  }

  /** Dismisses any active page toasts created by this coordinator. */
  dismissToasts(): void {
    for (const id of this.toastIds) {
      this.toastService.dismiss(id);
    }
    this.toastIds.clear();
  }

  private showErrorToast(message: string): void {
    this.toastIds.add(this.toastService.error(message));
  }

  /** Returns whether a vote request is currently in flight for a given answer ID. */
  isVotingAnswer(answerId: string): boolean {
    return this.votingAnswerIds().has(answerId);
  }

  /** Returns whether a validation request is currently in flight for a given answer ID. */
  isValidatingAnswer(answerId: string): boolean {
    return this.validatingAnswerIds().has(answerId);
  }

  /**
   * Toggles the accepted state of an answer as solution with double-click guard.
   */
  onToggleAccept(answer: ThreadAnswer, onUpdated: (updatedThread: PostDetail) => void): void {
    if (this.isAcceptingAnswer()) {
      return;
    }

    this.isAcceptingAnswer.set(true);
    this.communityService
      .acceptAnswer(answer.id)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: updatedThread => {
          this.isAcceptingAnswer.set(false);
          onUpdated(updatedThread);
        },
        error: err => {
          this.isAcceptingAnswer.set(false);
          this.showErrorToast(resolveAcceptError(err, this.i18n));
        },
      });
  }

  /**
   * Orchestrates voting on the main post with optimistic update and rollback.
   */
  onVotePost(
    post: PostDetail | null,
    canVote: boolean,
    value: VoteValue,
    onUpdated: (patch: Partial<PostDetail>) => void,
  ): void {
    if (!post || this.isVotingPost() || !canVote) {
      return;
    }

    const previous: VoteState = { score: post.score, myVote: post.myVote };
    const next = applyVote(previous, value);

    onUpdated(next);
    this.isVotingPost.set(true);

    this.communityService
      .votePost(post.id, value)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: res => {
          onUpdated({ score: res.score, myVote: res.myVote });
          this.isVotingPost.set(false);
        },
        error: err => {
          onUpdated(previous);
          this.isVotingPost.set(false);
          this.showErrorToast(errorCodeMessage(err, this.i18n) ?? this.i18n.t(voteErrorKey(err)));
        },
      });
  }

  /**
   * Orchestrates voting on an answer with optimistic update and rollback.
   */
  onVoteAnswer(
    answerId: string,
    answers: readonly ThreadAnswer[],
    canVote: boolean,
    value: VoteValue,
    onUpdated: (answerId: string, patch: Partial<ThreadAnswer>) => void,
  ): void {
    const answer = answers.find(a => a.id === answerId);
    if (!answer || this.isVotingAnswer(answerId) || !canVote) {
      return;
    }

    const previous: VoteState = { score: answer.score, myVote: answer.myVote };
    const next = applyVote(previous, value);

    onUpdated(answerId, next);
    this.votingAnswerIds.update(ids => new Set(ids).add(answerId));

    this.communityService
      .voteAnswer(answerId, value)
      .pipe(this.untilDestroyed())
      .subscribe({
        next: res => {
          onUpdated(answerId, { score: res.score, myVote: res.myVote });
          this.votingAnswerIds.update(ids => {
            const copy = new Set(ids);
            copy.delete(answerId);
            return copy;
          });
        },
        error: err => {
          onUpdated(answerId, previous);
          this.votingAnswerIds.update(ids => {
            const copy = new Set(ids);
            copy.delete(answerId);
            return copy;
          });
          this.showErrorToast(errorCodeMessage(err, this.i18n) ?? this.i18n.t(voteErrorKey(err)));
        },
      });
  }

  /**
   * Toggles the teacher validation state of the main post with double-click guard.
   */
  onToggleValidatePost(
    post: PostDetail | null,
    canValidate: boolean,
    onUpdated: (isValidated: boolean) => void,
  ): void {
    if (!post || this.isValidatingPost() || !canValidate) {
      return;
    }

    const nextState = !post.isTeacherValidated;
    this.isValidatingPost.set(true);

    const call$ = nextState
      ? this.communityService.validatePost(post.id)
      : this.communityService.invalidatePost(post.id);

    call$.pipe(this.untilDestroyed()).subscribe({
      next: () => {
        this.isValidatingPost.set(false);
        onUpdated(nextState);
      },
      error: err => {
        this.isValidatingPost.set(false);
        this.toastService.error(resolveValidateError(err, this.i18n));
      },
    });
  }

  /**
   * Toggles the teacher validation state of an answer with double-click guard.
   */
  onToggleValidateAnswer(
    answer: ThreadAnswer,
    canValidate: boolean,
    onUpdated: (answerId: string, isValidated: boolean) => void,
  ): void {
    if (this.isValidatingAnswer(answer.id) || !canValidate) {
      return;
    }

    const nextState = !answer.isTeacherValidated;
    this.validatingAnswerIds.update(ids => new Set(ids).add(answer.id));

    const call$ = nextState
      ? this.communityService.validateAnswer(answer.id)
      : this.communityService.invalidateAnswer(answer.id);

    call$.pipe(this.untilDestroyed()).subscribe({
      next: () => {
        this.validatingAnswerIds.update(ids => {
          const copy = new Set(ids);
          copy.delete(answer.id);
          return copy;
        });
        onUpdated(answer.id, nextState);
      },
      error: err => {
        this.validatingAnswerIds.update(ids => {
          const copy = new Set(ids);
          copy.delete(answer.id);
          return copy;
        });
        this.toastService.error(resolveValidateError(err, this.i18n));
      },
    });
  }

  private untilDestroyed<T>(): (source: Observable<T>) => Observable<T> {
    return (source: Observable<T>): Observable<T> =>
      source.pipe(takeUntilDestroyed<T>(this.destroyRef));
  }
}
