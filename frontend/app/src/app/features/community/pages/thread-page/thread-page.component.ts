import { DOCUMENT } from '@angular/common';
import { Title } from '@angular/platform-browser';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';

import {
  ActivatedRoute,
  NavigationCancel,
  NavigationCancellationCode,
  NavigationEnd,
  NavigationError,
  Router,
  RouterLink,
} from '@angular/router';
import type { Subscription } from 'rxjs';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericConfirmModal,
  GenericDropdown,
  GenericIcon,
  type GenericMenuItem,
  GenericSkeleton,
  GenericTextarea,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../core/format';
import type { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ThreadAttachmentsCoordinator } from '../../data-access/thread-attachments';
import { attachmentPreviewKind } from '../../data-access/attachment-preview';
import {
  communityAttachmentContentType,
  createAttachmentUploadItem,
  revalidateAttachmentQueue,
} from '../../data-access/community-attachments';
import { CohortChallengesService } from '../../data-access/cohort-challenges.service';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { communityFailureCause } from '../../data-access/community.errors';
import {
  AttachmentUploadItem,
  AgentNote,
  PostAttachment,
  PostComment,
  PostContentFormat,
  PostDetail,
  PostStatus,
  ThreadAnswer,
  VoteValue,
} from '../../data-access/community.models';
import { CommunityService } from '../../data-access/community.service';
import { feedContextParams } from '../../data-access/feed-filters';
import { moderationQuery, readModerationReturn } from '../../data-access/moderation-return';
import { PageComponent } from '../../../../core/layout/page/page.component';
import {
  DUPLICATE_ITEM_ID,
  MODERATION_ITEM_PREFIX,
  ThreadViewerContext,
  buildAnswerMenuItems,
  buildPostMenuItems,
  canDeleteAnswer,
  canDeletePost,
  canEditAnswer,
  canEditPost,
  canReport,
} from '../../data-access/thread-permissions';
import { acceptsAnswers } from '../../data-access/post-moderation';
import { postDeleteErrorKey } from '../../data-access/post-delete-errors';
import { errorCodeMessage } from '../../../../core/http/user-error-message';
import { answerAgentNotes, postAgentNotes } from '../../data-access/agent-notes';
import { ThreadModerationCoordinator, resolveEditError } from '../../data-access/thread-moderation';
import { ThreadReactionsCoordinator } from '../../data-access/thread-reactions';
import { CommunityStore } from '../../data-access/community.store';
import { COMMUNITY_HELP_TOPICS } from '../../help-topics';
import { ChallengeResolutionLinkComponent } from '../../ui/challenge-resolution-link/challenge-resolution-link.component';
import { CommentButtonComponent } from '../../ui/comment-button/comment-button.component';
import { CommentThreadComponent } from '../../ui/comment-thread/comment-thread.component';
import { CommunityAuthorComponent } from '../../ui/community-author/community-author.component';
import { postMarkupFormat } from '../../data-access/content-format';
import { CommunityContentEditorComponent } from '../../ui/community-content-editor/community-content-editor.component';
import { CommunityMarkdownComponent } from '../../ui/community-markdown/community-markdown.component';
import { HiddenContentNoticeComponent } from '../../ui/hidden-content-notice/hidden-content-notice.component';
import { PostAttachmentsComponent } from '../../ui/post-attachments/post-attachments.component';
import {
  PostModerationPanelComponent,
  type ModerationSubmission,
  type PostModerationPanelAction,
} from '../../ui/post-moderation-panel/post-moderation-panel.component';
import { PostAttachmentUploadComponent } from '../../ui/post-attachment-upload/post-attachment-upload.component';
import { RelativeTimePipe } from '../../ui/relative-time.pipe';
import { ReportButtonComponent } from '../../ui/report-button/report-button.component';
import { tagTone } from '../../ui/community-post-card/community-post-card.component';
import { VoteButtonsComponent } from '../../ui/vote-buttons/vote-buttons.component';
import { AgentNoteComponent } from '../../ui/agent-note/agent-note.component';

/** Status the backend always leaves after these actions; UNLOCK restores a previous one, so it refreshes. */
const STATUS_AFTER_ACTION: Partial<Record<PostModerationPanelAction, PostStatus>> = {
  CLOSE: 'CLOSED',
  REOPEN: 'OPEN',
  LOCK: 'LOCKED',
};

/** Class that highlights the answer or comment a link of the thread points at. */
export const REVEALED_CLASS = 'is-revealed';

/** How long that highlight lasts before it fades out, in milliseconds. */
export const REVEALED_HIGHLIGHT_MS = 1000;

/**
 * Container page displaying a complete community question thread,
 * its answers with accepted solution marking, and an answer submission form.
 */
@Component({
  selector: 'app-thread-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [
    ThreadAttachmentsCoordinator,
    ThreadReactionsCoordinator,
    ThreadModerationCoordinator,
  ],
  imports: [
    AppDateTimePipe,
    RouterLink,
    TPipe,
    GenericBadge,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericConfirmModal,
    GenericDropdown,
    GenericIcon,
    GenericSkeleton,
    GenericTextarea,
    GenericTooltip,
    ChallengeResolutionLinkComponent,
    CommentButtonComponent,
    CommentThreadComponent,
    CommunityAuthorComponent,
    CommunityContentEditorComponent,
    CommunityMarkdownComponent,
    HelpHintComponent,
    HiddenContentNoticeComponent,
    PostAttachmentsComponent,
    PostModerationPanelComponent,
    PostAttachmentUploadComponent,
    RelativeTimePipe,
    ReportButtonComponent,
    VoteButtonsComponent,
    AgentNoteComponent,
    PageComponent,
  ],
  templateUrl: './thread-page.component.html',
  styleUrl: './thread-page.component.css',
})
export class ThreadPageComponent implements OnInit, LeaveConfirmable {
  readonly store = inject(CommunityStore);
  private readonly cohortLoader = inject(CommunityCohortLoader);
  private readonly communityService = inject(CommunityService);
  private readonly cohortChallenges = inject(CohortChallengesService);
  private readonly permissions = inject(PermissionsService);
  private readonly toastService = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);
  private readonly titleService = inject(Title);
  private readonly injector = inject(Injector);

  readonly helpTopics = COMMUNITY_HELP_TOPICS;

  /** Format the kit view reads a post or an answer in, from the one the backend stored. */
  protected readonly postMarkupFormat = postMarkupFormat;

  /** Active thread detail. */
  readonly post = signal<PostDetail | null>(null);

  /**
   * Published challenges of the cohort of a resolution post. Keyed by cohort, so moving between
   * threads of one cohort reuses the list and a stale response can never replace a newer one.
   */
  private readonly resolutionCohortId = computed(() => {
    const post = this.post();
    return post?.postType === 'CHALLENGE_RESOLUTION' && post.challengeId
      ? (post.cohortId ?? undefined)
      : undefined;
  });

  private readonly cohortChallengeList = rxResource({
    params: () => this.resolutionCohortId(),
    stream: ({ params }) => this.cohortChallenges.list(params),
  });

  /** Title of the challenge a resolution answers; `null` while unknown or when the lookup fails. */
  readonly resolutionChallengeTitle = computed<string | null>(() => {
    const challengeId = this.post()?.challengeId;
    if (!challengeId || this.cohortChallengeList.error() || !this.cohortChallengeList.hasValue()) {
      return null;
    }
    return (
      this.cohortChallengeList.value()?.find(challenge => challenge.challengeId === challengeId)
        ?.title ?? null
    );
  });

  /** Only staff may open the read-only preview of a challenge. */
  readonly canOpenChallenge = computed(() => this.permissions.can('previewChallenges'));

  /** Ordered list of answers for the thread. */
  readonly answers = signal<ThreadAnswer[]>([]);

  /**
   * Status shown in the header badge. The backend never sets `SOLVED`, so an open post with an
   * accepted answer reads as solved, like the feed card. Moderation states keep priority.
   */
  readonly displayStatus = computed<PostStatus | null>(() => {
    const post = this.post();
    if (!post) return null;
    const isOpenLike = post.status === 'OPEN' || post.status === 'ANSWERED';
    return isOpenLike && this.answers().some(a => a.isAccepted) ? 'SOLVED' : post.status;
  });

  /** The post is a challenge resolution, told apart from a question by its own badge. */
  readonly isResolution = computed(() => this.post()?.postType === 'CHALLENGE_RESOLUTION');

  /**
   * Whether the header shows the status badge. A resolution is not a question that waits for an
   * answer, so it hides the open, answered and solved states; moderation states always show.
   */
  readonly showStatusBadge = computed(() => {
    const status = this.displayStatus();
    if (!status) return false;
    return !(this.isResolution() && ['OPEN', 'ANSWERED', 'SOLVED'].includes(status));
  });

  /** Visible answers that have not been deleted. */
  readonly visibleAnswers = computed(() => this.answers().filter(a => !a.isDeleted));

  /** Map of preview URLs for attachments, keeping view-state out of the domain model. */
  /** Kit tone of a tag, the same one the feed cards give it. */
  readonly tagTone = tagTone;

  readonly attachments = inject(ThreadAttachmentsCoordinator);

  /** Signed download URLs already obtained, keyed by attachment id, reused by «Descargar». */
  readonly attachmentUrls = this.attachments.attachmentUrls;

  /** Per-file upload state for the post author, kept separate from persisted attachments. */
  readonly attachmentUploads = this.attachments.attachmentUploads;
  readonly answerAttachmentUploads = signal<AttachmentUploadItem[]>([]);
  private nextAttachmentUploadId = 0;

  /** Prevents concurrent upload batches from starting in the same thread. */
  readonly isUploadingAttachments = this.attachments.isUploadingAttachments;
  private readonly pageToastIds = new Set<string>();

  /** Loading state flag for initial thread load. */
  readonly isLoading = signal(true);

  /** Loading state flag for pagination. */
  readonly isLoadingMore = signal(false);

  /** Submitting state flag for answer form. */
  readonly isSubmitting = signal(false);

  /** Error state flag. */
  readonly hasError = signal(false);

  /** Why the thread could not be loaded, so the callout names the cause instead of the connection. */
  private readonly loadFailureCause = signal<'notFound' | 'forbidden' | null>(null);

  /** Key prefix of the callout text for the current load failure. */
  readonly loadErrorKey = computed(() => {
    const cause = this.loadFailureCause();
    return cause ? `community.errorState.${cause}` : 'community.errorState';
  });

  /** A thread that does not exist stays missing: retrying only helps for the other failures. */
  readonly canRetryLoad = computed(() => this.loadFailureCause() !== 'notFound');

  readonly reactions = inject(ThreadReactionsCoordinator);

  /** Double-click guard for accepting an answer. */
  readonly isAcceptingAnswer = this.reactions.isAcceptingAnswer;

  /** Bound value for the new answer textarea. Backed by a signal for zoneless support. */
  readonly answerText = signal('');

  /** Format the new answer is written in. */
  readonly answerFormat = signal<PostContentFormat>('MARKDOWN');

  /** Old notes of the course @agente that answer the post itself or its comments. */
  readonly postAgentNotes = computed(() => postAgentNotes(this.post()?.agentNotes));

  /** Validation error for the new answer textarea. */
  readonly answerError = signal('');

  /** Editor of the answer being edited inline; only one answer is edited at a time. */
  private readonly answerEditEditor =
    viewChild<CommunityContentEditorComponent>('answerEditEditor');

  /** Tracks in-flight vote on the main post. */
  readonly isVotingPost = this.reactions.isVotingPost;

  /** Tracks in-flight votes on answers by their ID. */
  readonly votingAnswerIds = this.reactions.votingAnswerIds;

  /** Double-click guard for validating the main post. */
  readonly isValidatingPost = this.reactions.isValidatingPost;

  /** Tracks in-flight validations on answers by their ID. */
  readonly validatingAnswerIds = this.reactions.validatingAnswerIds;

  /** Whether the user has permission to validate content officially in this cohort. */
  readonly canValidateOfficially = computed(() => {
    const p = this.post();
    if (!p || p.status === 'LOCKED' || this.store.isReadOnly()) return false;
    return this.store.me()?.permissions.canValidateOfficially ?? false;
  });

  /** Whether the main post can be officially validated (must be a challenge resolution). */
  readonly canValidatePost = computed(
    () => this.post()?.postType === 'CHALLENGE_RESOLUTION' && this.canValidateOfficially(),
  );

  /** Current cohort ID resolved from store or route tree. */
  readonly cohortId = computed(
    () =>
      this.store.currentCohortId() ??
      this.route.parent?.snapshot.paramMap.get('cohortId') ??
      this.route.snapshot.paramMap.get('cohortId') ??
      '',
  );

  /** Current post UUID from route params. */
  readonly postId = signal<string>('');

  private readonly queryParamMap = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  /** The question is the page title; a neutral one while it loads or fails. */
  readonly pageTitle = computed(() => {
    this.i18n.lang();
    return this.post()?.title ?? this.i18n.t('community.thread.pageTitle');
  });

  /**
   * Where the back link goes: the exact place of moderation the thread was opened from, or the
   * community feed with the forum, filters and page its card kept on the link.
   */
  readonly back = computed(() => {
    this.i18n.lang();
    const community = ['/courses', this.cohortId(), 'community'];
    const place = readModerationReturn(this.queryParamMap());
    if (place) {
      return {
        link: [...community, 'moderation'],
        label: this.i18n.t('community.moderation.title'),
        query: moderationQuery(place),
      };
    }
    return {
      link: community,
      label: this.i18n.t('community.title'),
      query: feedContextParams(this.queryParamMap()),
    };
  });

  /** Authenticated user ID. */
  readonly currentUserId = computed(() => this.store.me()?.userId ?? '');

  /** The forum of the post is archived: the backend allows answering there, the UI does not. */
  readonly forumArchived = computed(() => {
    const post = this.post();
    if (!post) return false;
    return this.store.forums().find(forum => forum.id === post.forumId)?.isArchived ?? false;
  });

  /** Read only: the whole community, or the archived forum of this post (staff moderation stays). */
  readonly isReadOnly = computed(() => this.store.isReadOnly() || this.forumArchived());

  /** Current viewer's effective cohort role. */
  readonly cohortRole = computed(() => this.store.me()?.cohortRole ?? 'STUDENT');

  /** Whether the current viewer has staff privileges (docent, admin, gestor). */
  readonly isStaff = computed(() => {
    const role = this.cohortRole();
    return role === 'PROFESSOR' || role === 'ADMIN' || role === 'GESTOR';
  });

  /** Context snapshot for thread action and permission evaluation. */
  readonly viewerContext = computed<ThreadViewerContext>(() => ({
    userId: this.currentUserId(),
    cohortRole: this.cohortRole(),
    isStaff: this.isStaff(),
    isReadOnly: this.isReadOnly(),
    permissions: this.store.me()?.permissions,
  }));

  /** Whether user can edit the post. */
  canEditPost(post: PostDetail): boolean {
    return canEditPost(post, this.viewerContext());
  }

  /** Whether user can delete the post. */
  canDeletePost(post: PostDetail): boolean {
    return canDeletePost(post, this.viewerContext());
  }

  /** Whether user can edit an answer. */
  canEditAnswer(answer: ThreadAnswer): boolean {
    return canEditAnswer(answer, this.post(), this.viewerContext());
  }

  /** Whether user can delete an answer. */
  canDeleteAnswer(answer: ThreadAnswer): boolean {
    return canDeleteAnswer(answer, this.viewerContext());
  }

  /**
   * Whether the viewer can report content by the given author: the backend refuses
   * reports in a read-only community, and reporting your own content makes no sense.
   */
  canReport(authorUserId: string): boolean {
    return canReport(authorUserId, this.viewerContext());
  }

  /**
   * Whether moderation hid the answer from this viewer: the backend flags it hidden and sends no
   * text. Whoever may read it (staff, student moderators, its author) still gets the text.
   */
  hiddenFromViewer(answer: ThreadAnswer): boolean {
    return answer.isHidden && answer.contentMarkdown === null;
  }

  /** Gets menu items for post ⋮ dropdown. */
  getPostMenuItems(post: PostDetail): GenericMenuItem[] {
    return buildPostMenuItems(post, this.viewerContext(), key => this.i18n.t(key));
  }

  /** Gets menu items for answer ⋮ dropdown. */
  getAnswerMenuItems(answer: ThreadAnswer): GenericMenuItem[] {
    return buildAnswerMenuItems(answer, this.post(), this.viewerContext(), key => this.i18n.t(key));
  }

  readonly moderation = inject(ThreadModerationCoordinator);
  /** ID of answer currently being edited inline, or null. */
  readonly editingAnswerId = this.moderation.editingAnswerId;

  /** Form fields for editing answer. */
  readonly editAnswerContent = this.moderation.editAnswerContent;
  readonly editAnswerFormat = this.moderation.editAnswerFormat;
  readonly editAnswerReason = this.moderation.editAnswerReason;

  /** Tracks whether submit was attempted for answer edit form. */
  readonly editAnswerSubmitted = this.moderation.editAnswerSubmitted;

  /** Whether answer update request is in flight. */
  readonly isUpdatingAnswer = this.moderation.isUpdatingAnswer;

  /** The answer entity currently being edited. */
  readonly currentEditingAnswer = computed(() => {
    const id = this.editingAnswerId();
    if (!id) return null;
    return this.answers().find(a => a.id === id) ?? null;
  });

  /** Whether reason is required for editing current answer. */
  readonly isAnswerReasonRequired = computed(() => {
    const answer = this.currentEditingAnswer();
    if (!answer) return false;
    return answer.authorUserId !== this.currentUserId();
  });

  /** Validation issues for editing answer. */
  readonly editAnswerIssues = computed<{ content?: string; reason?: string }>(() => {
    const issues: { content?: string; reason?: string } = {};
    const content = this.editAnswerContent().trim();
    if (!content) {
      issues.content = 'community.thread.edit.errors.contentRequired';
    } else if (content.length > 30000) {
      issues.content = 'community.thread.edit.errors.contentLength';
    }

    if (this.isAnswerReasonRequired()) {
      const reason = this.editAnswerReason().trim();
      if (!reason) {
        issues.reason = 'community.thread.edit.errors.reasonRequired';
      } else if (reason.length > 500) {
        issues.reason = 'community.thread.edit.errors.reasonLength';
      }
    }

    return issues;
  });

  /** Summary items to show in the error banner for answer edit form. */
  readonly editAnswerSummary = computed<string[]>(() => {
    if (!this.editAnswerSubmitted()) return [];
    const issues = this.editAnswerIssues();
    const items: string[] = [];
    if (issues.content) items.push(this.i18n.t(issues.content));
    if (issues.reason) items.push(this.i18n.t(issues.reason));
    return items;
  });

  /** Target being confirmed for deletion. */
  readonly deleteTarget = this.moderation.deleteTarget;

  /** Whether the confirm modal is open. */
  readonly isDeleteConfirmOpen = this.moderation.isDeleteConfirmOpen;

  /** ID of the comment whose inline delete confirmation is open (one at a time). */
  readonly confirmingCommentId = this.moderation.confirmingCommentId;

  /** Failure of the last comment delete attempt, shown in that comment. */
  readonly commentDeleteFailure = this.moderation.commentDeleteFailure;

  /** Whether deletion request is in flight. */
  readonly isDeleting = this.moderation.isDeleting;

  readonly moderationAction = this.moderation.moderationAction;
  readonly isModerating = this.moderation.isModerating;
  readonly moderationErrorKey = this.moderation.moderationErrorKey;
  readonly duplicateResults = this.moderation.duplicateResults;
  readonly isSearchingDuplicates = this.moderation.isSearchingDuplicates;
  readonly duplicateSearchFailed = this.moderation.duplicateSearchFailed;

  /** Title of the deletion confirm modal. */
  readonly deleteConfirmTitle = computed(() => {
    const target = this.deleteTarget();
    if (target?.type === 'post') {
      return this.i18n.t('community.thread.deleteConfirm.postTitle');
    }
    return this.i18n.t('community.thread.deleteConfirm.answerTitle');
  });

  /** Message of the deletion confirm modal. */
  readonly deleteConfirmMessage = computed(() => {
    const target = this.deleteTarget();
    if (target?.type === 'post') {
      return this.i18n.t('community.thread.deleteConfirm.postMessage');
    }
    return this.i18n.t('community.thread.deleteConfirm.answerMessage');
  });

  /** Target whose comment composer is open: `'post'` or an answer ID. */
  readonly commentComposerTarget = signal<string | null>(null);

  /** Whether a comment is being sent. */
  readonly isCommenting = signal(false);

  /** Translation key of the last failed comment, or an empty string. */
  readonly commentSubmitError = signal('');

  /** Comments of the question that are still visible. */
  readonly postCommentCount = computed(() => this.countVisibleComments(this.post()?.comments));

  /** Total count of non-deleted answers. */
  readonly totalAnswersCount = computed(() => {
    const p = this.post();
    const visibleCount = this.visibleAnswers().length;
    if (!p) return visibleCount;
    const deletedCount = this.answers().filter(a => a.isDeleted).length;
    const serverTotal = p.totalAnswers ?? p.answersCount ?? visibleCount;
    if (visibleCount === 0 && (p.totalPages ?? 1) <= 1) {
      return 0;
    }
    return Math.max(visibleCount, serverTotal - deletedCount);
  });

  /** Size of the conversation: the answers plus the visible comments of the post itself. */
  readonly conversationSize = computed(() => this.totalAnswersCount() + this.postCommentCount());

  /**
   * Whether the viewer can comment the question. Only a locked thread or a read-only community
   * refuse comments (tpi-community CommentService): a closed or duplicated question still takes
   * them, so this does not depend on {@link canReply}, which closing a question turns off.
   */
  readonly canCommentPost = computed(() => {
    const p = this.post();
    if (!p || p.isDeleted || p.status === 'LOCKED' || this.isReadOnly()) return false;
    return this.store.me()?.permissions.canReply ?? false;
  });

  /** Comments of an answer that are still visible. */
  answerCommentCount(answer: ThreadAnswer): number {
    return this.countVisibleComments(answer.comments);
  }

  /** Whether the viewer can comment this answer. */
  canCommentAnswer(answer: ThreadAnswer): boolean {
    return !answer.isDeleted && this.canCommentPost();
  }

  /** Only the author deletes a comment, and never in a read-only community. */
  canDeleteComment(comment: PostComment): boolean {
    return (
      !comment.isDeleted && !this.isReadOnly() && comment.authorUserId === this.currentUserId()
    );
  }

  private countVisibleComments(comments: readonly PostComment[] | undefined): number {
    return comments?.filter(comment => !comment.isDeleted).length ?? 0;
  }

  private readonly answerEditTriggers = new Map<string, HTMLElement | null>();

  /** ID of the own comment being edited inline, or an empty string; one comment at a time. */
  readonly editingCommentId = signal('');

  /** Text of the comment being edited. */
  readonly commentEditDraft = signal('');

  /** Whether the edited comment is being saved. */
  readonly isUpdatingComment = signal(false);

  /**
   * Something typed in the thread that leaving would lose: an answer or a comment being edited,
   * or an answer draft. Posts are edited in the editor route (`posts/:postId/edit`), which has its
   * own guard.
   */
  readonly hasUnsavedWork = computed(
    () => this.isAnswerEditDirty() || this.isCommentEditDirty() || this.answerText().trim() !== '',
  );

  /** True while the "leave without saving?" confirmation is up. */
  readonly confirmLeave = signal(false);
  private leaveDecision?: Promise<boolean>;
  private leaveResolver?: (leave: boolean) => void;
  /** The person confirmed leaving: later checks of the same leaving flow pass without asking. */
  private leaveApproved = false;
  /** Set once the post is deleted: the page leaves on its own and nothing is left to keep. */
  private postDeleted = false;

  /**
   * Asked by the route guard before leaving the thread. With unsaved work it asks with a
   * confirmation and lets the navigation go on only if the person agrees.
   */
  canLeave(): boolean | Promise<boolean> {
    if (this.postDeleted || !this.hasUnsavedWork()) return true;
    if (this.leaveApproved) return true;
    this.confirmLeave.set(true);
    this.leaveDecision ??= new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
    return this.leaveDecision;
  }

  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    this.leaveApproved = leave;
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
    this.leaveDecision = undefined;
  }

  isAnswerEditDirty(): boolean {
    return this.moderation.isAnswerEditDirty(this.currentEditingAnswer());
  }

  private restorePostFocus(): void {
    afterNextRender(
      () => {
        const trigger =
          this.document.querySelector<HTMLElement>('#post-actions-dropdown button') ??
          this.document.querySelector<HTMLElement>('#post-actions-dropdown');
        trigger?.focus();
      },
      { injector: this.injector },
    );
  }

  startEditAnswer(answer: ThreadAnswer): void {
    if (this.isUpdatingComment()) {
      this.showPageToast('info', this.i18n.t('community.thread.edit.savingInProgress'));
      return;
    }
    const otherEditDirty = this.isAnswerEditDirty() || this.isCommentEditDirty();
    const started = this.moderation.startEditAnswer(answer, false, otherEditDirty, () => {
      this.showPageToast('info', this.i18n.t('community.thread.edit.unsavedWarning'));
    });
    if (!started) return;
    this.cancelEditComment();

    this.answerEditTriggers.set(answer.id, (this.document.activeElement as HTMLElement) ?? null);
    afterNextRender(() => this.answerEditEditor()?.focus(), { injector: this.injector });
  }

  cancelEditAnswer(): void {
    const id = this.editingAnswerId();
    this.moderation.cancelEditAnswer();
    if (id) {
      this.restoreAnswerFocus(id);
    }
  }

  private restoreAnswerFocus(answerId: string): void {
    afterNextRender(
      () => {
        const trigger =
          this.document.querySelector<HTMLElement>(`#answer-actions-dropdown-${answerId} button`) ??
          this.document.querySelector<HTMLElement>(`#answer-actions-dropdown-${answerId}`) ??
          this.answerEditTriggers.get(answerId);
        trigger?.focus();
      },
      { injector: this.injector },
    );
  }

  submitEditAnswer(): void {
    this.editAnswerSubmitted.set(true);
    const issues = this.editAnswerIssues();
    if (Object.keys(issues).length > 0) return;

    const answerId = this.editingAnswerId();
    if (!answerId) return;

    const editedAnswer = this.answers().find(a => a.id === answerId);
    this.moderation.submitEditAnswer(
      answerId,
      this.isAnswerReasonRequired(),
      updated => {
        this.answers.update(list => list.map(a => (a.id === answerId ? { ...a, ...updated } : a)));
        this.showPageToast('success', this.i18n.t('community.thread.edit.successAnswer'));
        this.restoreAnswerFocus(answerId);
      },
      msg => {
        this.showPageToast('error', msg);
      },
      editedAnswer?.isHidden === true,
    );
  }

  /** Whether the comment being edited has a text different from the saved one. */
  isCommentEditDirty(): boolean {
    const id = this.editingCommentId();
    if (!id) return false;
    const saved = this.findComment(id);
    // A comment gone from the thread (reloaded without it) has nothing left to keep.
    if (!saved) return false;
    return this.commentEditDraft() !== (saved.contentText ?? '');
  }

  /**
   * Opens the inline editor of an own comment, unless another edit holds unsaved changes or an
   * answer is still being saved (closing its editor then would lose the text if the save fails).
   */
  startEditComment(comment: PostComment): void {
    if (this.editingCommentId() === comment.id) return;
    if (this.isUpdatingAnswer()) {
      this.showPageToast('info', this.i18n.t('community.thread.edit.savingInProgress'));
      return;
    }
    if (this.isCommentEditDirty() || this.isAnswerEditDirty()) {
      this.showPageToast('info', this.i18n.t('community.thread.edit.unsavedWarning'));
      return;
    }
    this.moderation.cancelEditAnswer();
    this.commentEditDraft.set(comment.contentText ?? '');
    this.editingCommentId.set(comment.id);
  }

  /** Closes the inline editor without saving; the comment block gives the focus back. */
  cancelEditComment(): void {
    if (this.isUpdatingComment()) return;
    this.editingCommentId.set('');
    this.commentEditDraft.set('');
  }

  /** Saves the edited comment; a refusal keeps the editor open and is explained in a toast. */
  submitEditComment(): void {
    const commentId = this.editingCommentId();
    if (!commentId || this.isUpdatingComment()) return;
    const text = this.commentEditDraft().trim();
    if (!text) return;

    const edited = this.findComment(commentId);
    this.isUpdatingComment.set(true);
    this.communityService
      .updateComment(commentId, text)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          // Sent as Markdown: if the response does not say so, it still is.
          this.replaceComment(commentId, {
            ...updated,
            contentFormat: updated.contentFormat ?? 'MARKDOWN',
          });
          this.isUpdatingComment.set(false);
          this.editingCommentId.set('');
          this.commentEditDraft.set('');
          this.showPageToast('success', this.i18n.t('community.thread.comments.editSuccess'));
        },
        error: err => {
          this.isUpdatingComment.set(false);
          this.showPageToast('error', resolveEditError(err, this.i18n, edited?.isHidden === true));
        },
      });
  }

  requestDeletePost(post: PostDetail): void {
    this.moderation.requestDeletePost(post);
  }

  requestDeleteAnswer(answer: ThreadAnswer): void {
    this.moderation.requestDeleteAnswer(answer);
  }

  /** Opens the inline confirmation of a comment, closing any other one. */
  requestDeleteComment(comment: PostComment): void {
    if (this.isDeleting()) return;
    this.commentDeleteFailure.set(null);
    this.confirmingCommentId.set(comment.id);
  }

  /** Closes the inline confirmation without deleting. */
  cancelDeleteComment(): void {
    if (this.isDeleting()) return;
    this.commentDeleteFailure.set(null);
    this.confirmingCommentId.set('');
  }

  /** Deletes the confirmed comment; a failure stays inline in that comment. */
  confirmDeleteComment(comment: PostComment): void {
    if (this.isDeleting()) return;

    const { target, next } = this.locateComment(comment.id);
    this.isDeleting.set(true);
    this.commentDeleteFailure.set(null);

    this.communityService
      .deleteComment(comment.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isDeleting.set(false);
          this.confirmingCommentId.set('');
          this.markCommentDeleted(comment.id);
          this.toastService.success(this.i18n.t('community.thread.comments.deleteConfirm.success'));
          this.focusAfterCommentDeleted(comment.id, target, next);
        },
        error: err => {
          this.isDeleting.set(false);
          this.commentDeleteFailure.set({
            commentId: comment.id,
            message: errorCodeMessage(err, this.i18n) ?? this.i18n.t(postDeleteErrorKey(err)),
          });
        },
      });
  }

  cancelDelete(): void {
    this.moderation.cancelDelete();
  }

  confirmDelete(): void {
    this.moderation.confirmDelete(
      _id => {
        // Untracked toast: it must outlive the thread, which is left for the forum feed.
        this.toastService.success(this.i18n.t('community.thread.deleteConfirm.successPost'));
        this.postDeleted = true;
        void this.router.navigate(['/courses', this.cohortId(), 'community'], {
          queryParams: { foro: this.post()?.forumId ?? null },
        });
      },
      id => {
        this.answers.update(list => list.filter(a => a.id !== id));
        this.post.update(p =>
          p
            ? {
                ...p,
                answersCount: Math.max(0, (p.answersCount ?? 1) - 1),
                totalAnswers: Math.max(0, (p.totalAnswers ?? 1) - 1),
              }
            : null,
        );
        this.showPageToast('success', this.i18n.t('community.thread.deleteConfirm.successAnswer'));
      },
      msg => {
        this.showPageToast('error', msg);
      },
    );
  }

  private openModerationPanel(action: PostModerationPanelAction): void {
    this.moderation.openModerationPanel(action);
  }

  cancelModeration(): void {
    this.moderation.cancelModeration();
    this.restorePostFocus();
  }

  onDuplicateSearch(query: string): void {
    this.moderation.onDuplicateSearch(this.cohortId(), query, this.post()?.id);
  }

  confirmModeration(submission: ModerationSubmission): void {
    const post = this.post();
    if (!post) return;
    this.moderation.confirmModeration(
      post,
      submission,
      (action, isDuplicate) => {
        this.toastService.success(
          this.i18n.t(
            isDuplicate ? 'community.duplicate.toast' : `community.postModeration.toast.${action}`,
          ),
        );
        const status = STATUS_AFTER_ACTION[action];
        if (status) {
          this.post.update(p => (p ? { ...p, status } : p));
        } else {
          this.refreshPostState(post.id);
        }
        this.focusPostHeading();
      },
      is409 => {
        if (is409) {
          this.refreshPostState(post.id);
        }
      },
    );
  }

  private focusPostHeading(): void {
    // The page header renders the title focusable (tabindex -1).
    afterNextRender(
      () => this.document.querySelector<HTMLElement>('app-page generic-title')?.focus(),
      {
        injector: this.injector,
      },
    );
  }

  private refreshPostState(id: string): void {
    this.communityService
      .getPostThread(id, 0, 1)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: fresh =>
          this.post.update(current =>
            current
              ? {
                  ...current,
                  status: fresh.status,
                  isFeatured: fresh.isFeatured,
                  canonicalPostId: fresh.canonicalPostId,
                  canonicalPost: fresh.canonicalPost,
                  updatedAt: fresh.updatedAt,
                }
              : current,
          ),
        error: () => this.toastService.error(this.i18n.t('community.errorState.description')),
      });
  }

  /** Opens the comment composer of a target, or closes it when it is already open. */
  toggleCommentComposer(target: string): void {
    if (this.commentComposerTarget() === target) {
      this.cancelComment(target);
      return;
    }
    if (!this.canCommentTarget(target)) return;
    this.commentSubmitError.set('');
    this.commentComposerTarget.set(target);
  }

  /** Closes the composer of a target and gives the focus back to its comment button. */
  cancelComment(target: string): void {
    this.commentComposerTarget.set(null);
    this.commentSubmitError.set('');
    this.focusCommentButton(target);
  }

  /** Sends a comment on the question (`'post'`) or on the answer with that ID. */
  submitComment(target: string, text: string): void {
    if (this.isCommenting()) return;

    const request$ =
      target === 'post'
        ? this.communityService.commentPost(this.postId(), text)
        : this.communityService.commentAnswer(target, text);

    this.isCommenting.set(true);
    this.commentSubmitError.set('');

    request$.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: created => {
        // Sent as Markdown: if the response does not say so, it still is.
        this.appendComment(target, {
          ...created,
          contentFormat: created.contentFormat ?? 'MARKDOWN',
        });
        this.isCommenting.set(false);
        this.commentComposerTarget.set(null);
        this.toastService.success(this.i18n.t('community.thread.comments.success'));
        this.focusComment(created.id);
      },
      error: err => {
        this.isCommenting.set(false);
        this.commentSubmitError.set(this.resolveCommentError(err));
      },
    });
  }

  private canCommentTarget(target: string): boolean {
    if (target === 'post') return this.canCommentPost();
    const answer = this.answers().find(a => a.id === target);
    return !!answer && this.canCommentAnswer(answer);
  }

  private appendComment(target: string, created: PostComment): void {
    if (target === 'post') {
      this.post.update(p => (p ? { ...p, comments: [...(p.comments ?? []), created] } : p));
      return;
    }
    this.answers.update(list =>
      list.map(a => (a.id === target ? { ...a, comments: [...(a.comments ?? []), created] } : a)),
    );
  }

  private markCommentDeleted(commentId: string): void {
    this.post.update(p =>
      p ? { ...p, comments: (p.comments ?? []).filter(c => c.id !== commentId) } : p,
    );
    this.answers.update(list =>
      list.map(a =>
        a.comments ? { ...a, comments: a.comments.filter(c => c.id !== commentId) } : a,
      ),
    );
  }

  /** Puts the edited comment in place of the old one, in the question or in its answer. */
  private replaceComment(commentId: string, updated: PostComment): void {
    // The edit response carries no attachments: an edit only changes the text, so the ones
    // already shown are kept.
    const swap = (comments: PostComment[]): PostComment[] =>
      comments.map(c =>
        c.id === commentId
          ? {
              ...c,
              ...updated,
              attachments: updated.attachments?.length ? updated.attachments : c.attachments,
            }
          : c,
      );
    this.post.update(p => (p?.comments ? { ...p, comments: swap(p.comments) } : p));
    this.answers.update(list =>
      list.map(a => (a.comments ? { ...a, comments: swap(a.comments) } : a)),
    );
  }

  /** The comment with that ID, in the question or in any answer. */
  private findComment(commentId: string): PostComment | undefined {
    return (
      this.post()?.comments?.find(c => c.id === commentId) ??
      this.answers()
        .flatMap(a => a.comments ?? [])
        .find(c => c.id === commentId)
    );
  }

  private focusCommentButton(target: string): void {
    const hostId = target === 'post' ? 'post-comment-button' : `answer-comment-button-${target}`;
    afterNextRender(
      () => {
        const host = this.document.getElementById(hostId);
        (host?.querySelector<HTMLElement>('button') ?? host)?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Finds the thread a comment belongs to and the comment that follows it there. */
  private locateComment(commentId: string): { target: string; next: PostComment | undefined } {
    const find = (
      comments: readonly PostComment[] | undefined,
      target: string,
    ): { target: string; next: PostComment | undefined } | null => {
      const index = (comments ?? []).findIndex(c => c.id === commentId);
      return index < 0 ? null : { target, next: comments?.[index + 1] };
    };
    const inPost = find(this.post()?.comments, 'post');
    if (inPost) return inPost;
    for (const answer of this.answers()) {
      const found = find(answer.comments, answer.id);
      if (found) return found;
    }
    return { target: 'post', next: undefined };
  }

  /** Moves the focus to the next comment, or to the comment button, or to the removed comment. */
  private focusAfterCommentDeleted(
    commentId: string,
    target: string,
    next: PostComment | undefined,
  ): void {
    if (next) {
      this.focusComment(next.id);
      return;
    }
    const hostId = target === 'post' ? 'post-comment-button' : `answer-comment-button-${target}`;
    afterNextRender(
      () => {
        const host = this.document.getElementById(hostId);
        const button = host?.querySelector<HTMLElement>('button') ?? host;
        (button ?? this.document.getElementById(`comment-${commentId}`))?.focus();
      },
      { injector: this.injector },
    );
  }

  private focusComment(commentId: string): void {
    afterNextRender(
      () => {
        this.document.getElementById(`comment-${commentId}`)?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Resolves the translation key of the message for a failed comment. */
  private resolveCommentError(error: unknown): string {
    if (error instanceof ApiError) {
      const type = error.problem.type ?? '';
      const slug = error.slug ?? type.split('/').pop() ?? '';
      const status = error.problem.status;
      if (slug === 'community-read-only') {
        return 'community.thread.comments.errors.readOnly';
      }
      if (slug === 'conflict' || status === 409) {
        return 'community.thread.comments.errors.locked';
      }
      if (slug === 'access-denied' || status === 403) {
        return 'community.thread.comments.errors.accessDenied';
      }
      if (status === 404) {
        return 'community.thread.comments.errors.notFound';
      }
      if (slug === 'validation' || slug === 'validation-failed' || status === 422) {
        return 'community.thread.comments.errors.validationFailed';
      }
    }
    return 'community.thread.comments.errors.submitFailed';
  }

  onPostMenuSelect(item: GenericMenuItem): void {
    const p = this.post();
    if (!p) return;
    if (item.id === 'edit') {
      void this.router.navigate(['/courses', this.cohortId(), 'community', 'posts', p.id, 'edit']);
    } else if (item.id === 'delete') {
      this.requestDeletePost(p);
    } else if (item.id === DUPLICATE_ITEM_ID) {
      this.openModerationPanel('DUPLICATE');
    } else if (item.id.startsWith(MODERATION_ITEM_PREFIX)) {
      this.openModerationPanel(
        item.id.slice(MODERATION_ITEM_PREFIX.length) as PostModerationPanelAction,
      );
    }
  }

  onAnswerMenuSelect(answer: ThreadAnswer, item: GenericMenuItem): void {
    if (item.id === 'edit') {
      this.startEditAnswer(answer);
    } else if (item.id === 'delete') {
      this.requestDeleteAnswer(answer);
    }
  }

  /** Whether the current viewer is the author of this post. */
  readonly isAuthor = computed(() => {
    const p = this.post();
    return p?.authorUserId === this.currentUserId();
  });

  /** Upload is restricted to the post author while both community and post accept changes. */
  readonly canUploadAttachments = computed(() => {
    const post = this.post();
    return (
      !!post &&
      this.isAuthor() &&
      !post.isDeleted &&
      post.status !== 'LOCKED' &&
      post.status !== 'HIDDEN' &&
      !this.isReadOnly()
    );
  });

  constructor() {
    // The breadcrumb is the way back (no back link): Comunidad, then the post once it loads.
    inject(BreadcrumbService).bindPageCrumbs(() => {
      const community = {
        label: this.i18n.t('community.title'),
        path: `/courses/${this.cohortId()}/community`,
      };
      const title = this.post()?.title;
      return title ? [community, { label: title }] : [community];
    });
    effect(() => {
      this.i18n.lang();
      const postTitle = this.post()?.title;
      const communityLabel = this.i18n.t('community.title');
      this.titleService.setTitle(postTitle ? `${postTitle} · ${communityLabel}` : communityLabel);
    });
    // A reload can bring the thread back without the comment being edited: drop that edit.
    effect(() => {
      const id = this.editingCommentId();
      if (!id || !this.post() || this.findComment(id)) return;
      untracked(() => {
        this.editingCommentId.set('');
        this.commentEditDraft.set('');
        this.isUpdatingComment.set(false);
      });
    });
    this.router.events.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(event => {
      const redirected =
        event instanceof NavigationCancel && event.code === NavigationCancellationCode.Redirect;
      if (
        event instanceof NavigationEnd ||
        event instanceof NavigationError ||
        (event instanceof NavigationCancel && !redirected)
      ) {
        this.leaveApproved = false;
      }
    });
    this.destroyRef.onDestroy(() => {
      for (const id of this.pageToastIds) this.toastService.dismiss(id);
      this.pageToastIds.clear();
      this.moderation.reset();
      this.reactions.reset();
      this.attachments.reset();
      this.clearHighlight();
    });
    // Warns before the tab is closed or reloaded with unsaved work. In-app navigation is covered
    // by the leave guard; the browser shows its own text for this event.
    effect(onCleanup => {
      if (!this.hasUnsavedWork() || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
    // A link to an answer or a comment (`#answer-<id>`, `#comment-<id>`): once the thread is on
    // screen, bring that element into view. The answers are read too, so every page of them that
    // arrives is searched again.
    effect(() => {
      const target = this.pendingReveal();
      this.answers();
      if (!target || this.isLoading() || this.hasError() || !this.post()) return;
      untracked(() => this.revealFragment(target));
    });
  }

  /**
   * Id of the answer or comment the URL points at (its fragment) that is still waiting to be
   * brought into view. It is cleared once shown, or once there is nowhere left to look for it.
   */
  private readonly pendingReveal = signal<string | null>(null);

  /**
   * Element id (`answer-<id>` or `comment-<id>`) currently highlighted with
   * {@link REVEALED_CLASS}. The templates read it, so the mark follows the id even if the node is
   * created again.
   */
  protected readonly revealedId = signal('');

  /** Timer that takes the highlight away. */
  private revealTimer: ReturnType<typeof setTimeout> | null = null;

  /** Whether the content the URL points at was not found once every page of answers was read. */
  protected readonly revealMissing = signal(false);

  /**
   * Scrolls to the element with that id, gives it the focus, so a screen reader reads it, and
   * highlights it for a moment, so the eye finds it among the rest of the thread. It may sit in a
   * page of answers that is not loaded yet: then the next page is read and the search starts again
   * when it arrives. If it is nowhere, the thread stays at the top and a notice says it is gone.
   */
  private revealFragment(id: string): void {
    afterNextRender(
      () => {
        const element = this.document.getElementById(id);
        if (element) {
          element.scrollIntoView?.({ block: 'center' });
          element.focus({ preventScroll: true });
          this.highlight(id);
          this.pendingReveal.set(null);
        } else if (this.hasMoreAnswers()) {
          if (!this.isLoadingMore()) this.onLoadMoreAnswers();
        } else {
          this.revealMissing.set(true);
          this.pendingReveal.set(null);
        }
      },
      { injector: this.injector },
    );
  }

  /**
   * Marks the revealed answer or comment (by its element id) for {@link REVEALED_HIGHLIGHT_MS}; the
   * styles of the thread and of the comments fade it out when the mark goes away. A new reveal
   * moves the mark, and leaving the thread drops it.
   */
  private highlight(id: string): void {
    this.clearHighlight();
    this.revealedId.set(id);
    this.revealTimer = setTimeout(() => this.clearHighlight(), REVEALED_HIGHLIGHT_MS);
  }

  private clearHighlight(): void {
    if (this.revealTimer !== null) clearTimeout(this.revealTimer);
    this.revealTimer = null;
    this.revealedId.set('');
  }

  /** Whether the user can post answers to this thread. */
  readonly canReply = computed(() => {
    const p = this.post();
    if (!p || !acceptsAnswers(p.status) || this.isReadOnly()) return false;
    return this.store.me()?.permissions.canReply ?? false;
  });

  /** Whether the user can vote on posts and answers in this thread. */
  readonly canVote = computed(() => {
    const p = this.post();
    if (!p || p.status === 'LOCKED' || this.isReadOnly()) return false;
    return this.store.me()?.permissions.canVote ?? false;
  });

  /** Whether there are more answers to paginate. */
  readonly hasMoreAnswers = computed(() => this.visibleAnswers().length < this.totalAnswersCount());

  /** Old notes of the agent under one answer. */
  agentNotesOf(answerId: string): AgentNote[] {
    return answerAgentNotes(this.post()?.agentNotes, answerId);
  }

  ngOnInit(): void {
    this.route.fragment.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(fragment => {
      this.revealMissing.set(false);
      this.pendingReveal.set(fragment);
    });
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      const id = params.get('postId');
      if (id) {
        this.revealMissing.set(false);
        this.moderation.reset();
        this.reactions.reset();
        this.attachments.reset();
        this.postId.set(id);
        this.loadThread(id);
      } else {
        this.hasError.set(true);
        this.isLoading.set(false);
      }
    });
  }

  private threadLoadSub?: Subscription;

  private normalizeThreadData(data: PostDetail): { post: PostDetail; answers: ThreadAnswer[] } {
    const rawAnswers = data.answers ?? [];
    const visibleCount = rawAnswers.filter(a => !a.isDeleted).length;
    const deletedCount = rawAnswers.filter(a => a.isDeleted).length;
    const serverTotal = data.totalAnswers ?? data.answersCount ?? visibleCount;
    const adjustedTotal =
      visibleCount === 0 && (data.totalPages ?? 1) <= 1
        ? 0
        : Math.max(visibleCount, serverTotal - deletedCount);
    const post: PostDetail = {
      ...data,
      answersCount: adjustedTotal,
      totalAnswers: adjustedTotal,
    };
    return { post, answers: rawAnswers };
  }

  /**
   * Loads the thread data and its answers from the backend, cancelling any in-flight request
   * to eliminate response races.
   */
  loadThread(id = this.postId()): void {
    if (!id) {
      this.hasError.set(true);
      this.isLoading.set(false);
      return;
    }

    // Cancel in-flight thread loading request
    this.threadLoadSub?.unsubscribe();

    this.isLoading.set(true);
    this.hasError.set(false);
    this.loadFailureCause.set(null);

    this.threadLoadSub = this.communityService
      .getPostThread(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: data => {
          const normalized = this.normalizeThreadData(data);
          this.post.set(normalized.post);
          this.answers.set(normalized.answers);
          this.isLoading.set(false);
        },
        error: err => {
          const cause = communityFailureCause(err);
          this.loadFailureCause.set(cause === 'notFound' || cause === 'forbidden' ? cause : null);
          this.hasError.set(true);
          this.isLoading.set(false);
        },
      });
  }

  /**
   * Loads the next page of answers when pagination exists.
   */
  onLoadMoreAnswers(): void {
    const id = this.postId();
    if (!id || this.isLoadingMore() || !this.hasMoreAnswers()) {
      return;
    }

    this.isLoadingMore.set(true);
    const nextPage = Math.floor(this.answers().length / 50);

    this.communityService
      .getPostThread(id, nextPage, 50)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: data => {
          this.answers.update(list => [...list, ...(data.answers ?? [])]);
          this.post.update(p => (p ? { ...p, page: data.page } : null));
          this.isLoadingMore.set(false);
        },
        error: () => {
          this.isLoadingMore.set(false);
          this.showPageToast('error', this.i18n.t('community.errorState.description'));
        },
      });
  }

  /**
   * Submits a new answer to the thread and focuses the created element.
   */
  onSubmitAnswer(): void {
    const content = this.answerText().trim();
    if (!content) {
      this.answerError.set('community.thread.answerRequired');
      return;
    }

    this.answerError.set('');
    this.isSubmitting.set(true);
    const format = this.answerFormat();

    this.communityService
      .createAnswer(this.postId(), content, format)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          // If the response does not echo the format, the one that was sent still describes it.
          const created = { ...response, contentFormat: response.contentFormat ?? format };
          const queued = this.answerAttachmentUploads().filter(item => item.status === 'queued');
          if (queued.length > 0) {
            this.uploadAnswerAttachments(created, queued, 0, []);
          } else {
            this.finishAnswerCreation(created);
          }
        },
        error: err => {
          this.isSubmitting.set(false);
          this.showPageToast('error', this.resolveAnswerError(err));
        },
      });
  }

  private uploadAnswerAttachments(
    answer: ThreadAnswer,
    pending: AttachmentUploadItem[],
    index: number,
    uploaded: PostAttachment[],
    failed: string[] = [],
  ): void {
    if (index >= pending.length) {
      const finalAnswer: ThreadAnswer = {
        ...answer,
        attachments: [...(answer.attachments ?? []), ...uploaded],
      };
      this.answerAttachmentUploads.set([]);
      this.finishAnswerCreation(finalAnswer);
      if (failed.length > 0) {
        this.showPageToast(
          'error',
          this.i18n.t('community.thread.errors.answerAttachmentsFailed', {
            filenames: failed.join(', '),
          }),
        );
      }
      return;
    }

    const item = pending[index];
    this.communityService
      .uploadAnswerAttachment(
        answer.id,
        item.file,
        {
          filename: item.file.name,
          contentType: communityAttachmentContentType(item.file),
          size: item.file.size,
        },
        () => undefined,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: att => {
          this.loadUploadedAttachmentPreview(att);
          this.uploadAnswerAttachments(answer, pending, index + 1, [...uploaded, att], failed);
        },
        error: () => {
          this.uploadAnswerAttachments(answer, pending, index + 1, uploaded, [
            ...failed,
            item.file.name,
          ]);
        },
      });
  }

  private finishAnswerCreation(created: ThreadAnswer): void {
    this.answers.update(list => [...list, created]);
    this.answerText.set('');
    this.answerFormat.set('MARKDOWN');
    this.isSubmitting.set(false);
    this.post.update(p =>
      p
        ? {
            ...p,
            answersCount: p.answersCount + 1,
            totalAnswers: p.totalAnswers + 1,
          }
        : null,
    );
    afterNextRender(
      () => {
        const el = this.document.getElementById(`answer-${created.id}`);
        el?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Loads the cohort again. The button leaves the page, so focus moves to the post. */
  retryCohort(): void {
    const cohortId = this.cohortId();
    if (!cohortId) return;
    this.cohortLoader.retry(cohortId, null);
    afterNextRender(() => this.document.getElementById('thread-main')?.focus(), {
      injector: this.injector,
    });
  }

  /**
   * Toggles the accepted state of an answer as solution with double-click guard.
   */
  onToggleAccept(answer: ThreadAnswer): void {
    this.reactions.onToggleAccept(answer, updatedThread => {
      const normalized = this.normalizeThreadData(updatedThread);
      this.post.set(normalized.post);
      this.answers.set(normalized.answers);
    });
  }

  /**
   * Returns whether a vote request is currently in flight for a given answer ID.
   */
  isVotingAnswer(answerId: string): boolean {
    return this.reactions.isVotingAnswer(answerId);
  }

  /**
   * Orchestrates voting on the main post with optimistic update and rollback.
   */
  onVotePost(value: VoteValue): void {
    this.reactions.onVotePost(this.post(), this.canVote(), value, patch => {
      this.post.update(p => (p ? { ...p, ...patch } : null));
    });
  }

  /**
   * Orchestrates voting on an answer with optimistic update and rollback.
   */
  onVoteAnswer(answerId: string, value: VoteValue): void {
    this.reactions.onVoteAnswer(answerId, this.answers(), this.canVote(), value, (id, patch) => {
      this.answers.update(list => list.map(a => (a.id === id ? { ...a, ...patch } : a)));
    });
  }

  /**
   * Resolves a user-facing error message for failed answer submissions.
   */
  private resolveAnswerError(error: unknown): string {
    if (error instanceof ApiError) {
      const type = error.problem.type ?? '';
      const slug = type.split('/').pop() ?? '';
      // The backend answers a read-only community with 409, so it must be told apart from a lock first.
      if (slug === 'community-read-only') {
        return this.i18n.t('community.thread.errors.readOnly');
      }
      if (slug === 'conflict' || error.problem.status === 409) {
        return this.i18n.t('community.thread.errors.locked');
      }
      if (slug === 'access-denied' || error.problem.status === 403) {
        return this.i18n.t('community.thread.errors.accessDenied');
      }
    }
    return this.i18n.t('community.thread.errors.submitFailed');
  }

  /**
   * Returns whether a validation request is currently in flight for a given answer ID.
   */
  isValidatingAnswer(answerId: string): boolean {
    return this.reactions.isValidatingAnswer(answerId);
  }

  /**
   * Toggles the teacher validation state of the main post with double-click guard.
   */
  onToggleValidatePost(): void {
    this.reactions.onToggleValidatePost(this.post(), this.canValidatePost(), isValidated => {
      this.post.update(p => (p ? { ...p, isTeacherValidated: isValidated } : null));
    });
  }

  /**
   * Toggles the teacher validation state of an answer with double-click guard.
   */
  onToggleValidateAnswer(answer: ThreadAnswer): void {
    this.reactions.onToggleValidateAnswer(
      answer,
      this.canValidateOfficially(),
      (id, isValidated) => {
        this.answers.update(list =>
          list.map(a => (a.id === id ? { ...a, isTeacherValidated: isValidated } : a)),
        );
      },
    );
  }

  /**
   * Resolves the badge tone corresponding to the post status.
   */
  statusBadgeTone(status: PostStatus): 'success' | 'primary' | 'gold' | 'neutral' | 'danger' {
    switch (status) {
      case 'SOLVED':
        return 'success';
      case 'ANSWERED':
        return 'primary';
      case 'LOCKED':
      case 'HIDDEN':
      case 'DUPLICATE':
        return 'danger';
      default:
        return 'neutral';
    }
  }

  /** Query params that open the community feed filtered by a tag of this post, in its forum. */
  tagQueryParams(post: PostDetail, tag: string): Record<string, string> {
    return { foro: post.forumId, tag };
  }

  /**
  /**
   * The upload answer carries no preview URL, so a just-uploaded image or text file gets one from
   * the download endpoint (signed the same way). The detail sends it for everything else.
   */
  private loadUploadedAttachmentPreview(attachment: PostAttachment): void {
    if (
      attachment.previewUrl ||
      !attachment.filename ||
      attachmentPreviewKind(attachment.filename) === 'none'
    )
      return;
    this.attachments.loadUploadedAttachmentPreview(attachment, url => {
      this.post.update(post =>
        post
          ? {
              ...post,
              attachments: post.attachments.map(item =>
                item.id === attachment.id ? { ...item, previewUrl: url } : item,
              ),
            }
          : post,
      );
      if (attachment.answerId) {
        this.answers.update(answers =>
          answers.map(ans =>
            ans.id === attachment.answerId
              ? {
                  ...ans,
                  attachments: ans.attachments?.map(item =>
                    item.id === attachment.id ? { ...item, previewUrl: url } : item,
                  ),
                }
              : ans,
          ),
        );
      }
    });
  }
  /**
   * Handles download request from the attachments component.
   */
  onDownloadAttachment(attachment: PostAttachment): void {
    this.attachments.onDownloadAttachment(attachment);
  }

  /**
   * Handles attachment deletion confirmed by the author.
   */
  onDeleteAttachment(attachment: PostAttachment): void {
    this.attachments.onDeleteAttachment(attachment, deletedId => {
      this.post.update(p => {
        if (!p) return null;
        return {
          ...p,
          attachments: p.attachments.filter(a => a.id !== deletedId),
          comments: p.comments?.map(c => ({
            ...c,
            attachments: c.attachments?.filter(a => a.id !== deletedId),
          })),
        };
      });
      this.answers.update(answers =>
        answers.map(ans => ({
          ...ans,
          attachments: ans.attachments?.filter(a => a.id !== deletedId),
          comments: ans.comments?.map(c => ({
            ...c,
            attachments: c.attachments?.filter(a => a.id !== deletedId),
          })),
        })),
      );
    });
  }

  /** Adds selected files to the thread queue after checking author, lock, and read-only rules. */
  onAnswerAttachmentFilesSelected(files: File[]): void {
    if (this.isReadOnly() || this.post()?.status === 'LOCKED') return;
    const selected = files.map(file =>
      createAttachmentUploadItem(file, `answer-attachment-${++this.nextAttachmentUploadId}`),
    );
    this.answerAttachmentUploads.update(items =>
      revalidateAttachmentQueue([...items, ...selected], 0),
    );
  }

  onAnswerAttachmentUploadRemoved(id: string): void {
    this.answerAttachmentUploads.update(items =>
      revalidateAttachmentQueue(
        items.filter(item => item.id !== id),
        0,
      ),
    );
  }

  onAttachmentFilesSelected(files: File[]): void {
    this.attachments.onAttachmentFilesSelected(
      files,
      this.canUploadAttachments(),
      this.post()?.attachments.length ?? 0,
    );
  }

  /** Removes a queued file and recalculates any capacity errors for the remaining files. */
  onAttachmentUploadRemoved(id: string): void {
    this.attachments.onAttachmentUploadRemoved(id, this.post()?.attachments.length ?? 0);
  }

  private appendUploadedAttachment(attachment: PostAttachment): void {
    this.post.update(post => {
      if (!post || post.attachments.some(existing => existing.id === attachment.id)) {
        return post;
      }
      return { ...post, attachments: [...post.attachments, attachment] };
    });
  }

  private updateAttachmentPreviewUrl(attachmentId: string, previewUrl: string | null): void {
    this.post.update(post =>
      post
        ? {
            ...post,
            attachments: post.attachments.map(item =>
              item.id === attachmentId ? { ...item, previewUrl } : item,
            ),
          }
        : post,
    );
  }

  /** Starts all valid queued files in order, leaving individual failures available for retry. */
  onUploadAttachments(): void {
    this.attachments.onUploadAttachments(
      this.postId(),
      this.canUploadAttachments(),
      att => this.appendUploadedAttachment(att),
      (id, url) => this.updateAttachmentPreviewUrl(id, url),
    );
  }

  /** Retries only the selected failed file. */
  onRetryAttachmentUpload(id: string): void {
    this.attachments.onRetryAttachmentUpload(
      id,
      this.postId(),
      this.canUploadAttachments(),
      att => this.appendUploadedAttachment(att),
      (id, url) => this.updateAttachmentPreviewUrl(id, url),
    );
  }

  /** Tracks page-owned toasts so transient feedback is dismissed when the thread is left. */
  private showPageToast(kind: 'success' | 'info' | 'error', message: string): void {
    this.pageToastIds.add(this.toastService[kind](message));
  }
}
