import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  booleanAttribute,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDropdown,
  type GenericMenuItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  MAX_COMMENT_LENGTH,
  PostAttachment,
  PostComment,
} from '../../data-access/community.models';
import { commentMarkupFormat } from '../../data-access/content-format';
import { canReport } from '../../data-access/thread-permissions';
import { CommunityContentEditorComponent } from '../community-content-editor/community-content-editor.component';
import { CommunityMarkdownComponent } from '../community-markdown/community-markdown.component';
import { PostAttachmentsComponent } from '../post-attachments/post-attachments.component';
import { CommunityAuthorComponent } from '../community-author/community-author.component';
import { RelativeTimePipe } from '../relative-time.pipe';
import { ReportButtonComponent } from '../report-button/report-button.component';

/**
 * Pure presentational comment block of a question or an answer: the compact list of its
 * comments plus, when the host opens it, a Markdown composer (write / preview tabs, formatting bar
 * and a counter). Each comment is read in the format it was stored with: `TEXT` for the ones
 * written before formats existed, `MARKDOWN` for the new ones.
 *
 * The host owns the requests: this component only validates the text (errors are recomputed
 * from the current value once a first submit was attempted) and reports what the person did.
 */
@Component({
  selector: 'app-comment-thread',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    TPipe,
    CommunityAuthorComponent,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericDropdown,
    CommunityContentEditorComponent,
    CommunityMarkdownComponent,
    PostAttachmentsComponent,
    RelativeTimePipe,
    ReportButtonComponent,
  ],
  templateUrl: './comment-thread.component.html',
  styleUrl: './comment-thread.component.css',
})
export class CommentThreadComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);

  /** Comments of the question or the answer, oldest first. */
  readonly comments = input.required<readonly PostComment[]>();

  /**
   * Element id (`comment-<id>`) of the comment a link points at, highlighted while it matches.
   * Driven by the page, so the mark survives the comment's node being created again.
   */
  readonly revealedId = input('');

  /** Signed-in user, the only one who can delete a comment. */
  readonly currentUserId = input('');

  /** Whether deleting is allowed at all (false while the community is read only). */
  readonly canDelete = input(false, { transform: booleanAttribute });
  readonly isReadOnly = input(false, { transform: booleanAttribute });
  readonly isLocked = input(false, { transform: booleanAttribute });

  /** Cohort the comments belong to; reporting a comment needs it. */
  readonly cohortId = input('');

  /** Whether the composer is shown. */
  readonly composerOpen = input(false, { transform: booleanAttribute });

  /** Whether the host is sending the comment. */
  readonly submitting = input(false, { transform: booleanAttribute });

  /** Translation key of the failure the host got from the backend, or an empty string. */
  readonly submitError = input('');

  /** Emitted with the trimmed text of a valid comment. */
  readonly submitted = output<string>();

  /** The dialog every comment of this thread is reported through. */
  private readonly reportDialog = viewChild(ReportButtonComponent);

  /** Comment whose report dialog is open, or null. */
  protected readonly reportingComment = signal<PostComment | null>(null);

  /** Emitted when the person gives up writing. */
  readonly cancelled = output<void>();

  /** ID of the comment whose delete confirmation modal is open, or an empty string. */
  readonly confirmingCommentId = input('');

  /** Whether the host is deleting the comment under confirmation. */
  readonly deleting = input(false, { transform: booleanAttribute });

  /** Failure of the last delete attempt, already translated, shown in the confirm modal. */
  readonly deleteFailure = input<{ commentId: string; message: string } | null>(null);

  /** Emitted when the person asks to delete one of their comments (opens the confirmation). */
  readonly deleteRequested = output<PostComment>();

  /** Emitted when the person confirms the deletion of a comment. */
  readonly deleteConfirmed = output<PostComment>();

  /** Emitted when the person dismisses the confirmation without deleting. */
  readonly deleteCancelled = output<PostComment>();
  readonly downloadAttachmentRequested = output<PostAttachment>();
  readonly deleteAttachmentRequested = output<PostAttachment>();

  /** ID of the comment the host is editing inline, or an empty string. */
  readonly editingCommentId = input('');

  /** Text of the comment being edited, owned by the host so it can tell unsaved work. */
  readonly editDraft = model('');

  /** Whether the host is saving the edited comment. */
  readonly updating = input(false, { transform: booleanAttribute });

  /** Emitted when the person asks to edit one of their comments. */
  readonly editRequested = output<PostComment>();

  /** Emitted with the comment and its trimmed new text when a valid edit is saved. */
  readonly editSubmitted = output<{ comment: PostComment; text: string }>();

  /** Emitted when the person gives up editing a comment. */
  readonly editCancelled = output<PostComment>();

  protected readonly maxLength = MAX_COMMENT_LENGTH;

  /** Text of the field, bound two-way to the editor. */
  protected readonly draft = signal('');

  /** Format the kit view reads a comment in. */
  protected readonly commentFormat = (comment: PostComment) =>
    commentMarkupFormat(comment.contentFormat);

  /** The editor of the composer, to give it the focus. */
  private readonly composerEditor = viewChild<CommunityContentEditorComponent>('composerEditor');

  /** The inline editor of the comment being edited, to give it the focus. */
  private readonly commentEditEditor =
    viewChild<CommunityContentEditorComponent>('commentEditEditor');

  /** Whether a submit was attempted since the composer opened. */
  private readonly attempted = signal(false);

  /** Whether a save was attempted since the current edit started. */
  private readonly editAttempted = signal(false);

  /** Translation key of what is wrong with the current text, or an empty string. */
  private readonly issueKey = computed(() => commentIssueKey(this.draft()));

  /** Translation key of what is wrong with the edited text, or an empty string. */
  private readonly editIssueKey = computed(() => commentIssueKey(this.editDraft()));

  /** Error shown under the field: only after the first submit, then always up to date. */
  protected readonly errorKey = computed(() => (this.attempted() ? this.issueKey() : ''));

  /** Error shown under the inline editor, with the same rule as the composer. */
  protected readonly editErrorKey = computed(() =>
    this.editAttempted() ? this.editIssueKey() : '',
  );

  /** Non-deleted comments visible in the thread. */
  protected readonly visibleComments = computed(() =>
    this.comments().filter(comment => !comment.isDeleted),
  );

  /** Comment being confirmed when it belongs to this thread, or null. */
  protected readonly confirmingComment = computed<PostComment | null>(() => {
    const id = this.confirmingCommentId();
    if (!id) return null;
    return this.comments().find(comment => comment.id === id) ?? null;
  });

  /** Comment being edited when it belongs to this thread, or null. */
  protected readonly editingComment = computed<PostComment | null>(() => {
    const id = this.editingCommentId();
    if (!id) return null;
    return this.comments().find(comment => comment.id === id) ?? null;
  });

  /** Error message for the active confirmation when the failure belongs to this comment. */
  protected readonly activeDeleteFailure = computed<string | null>(() => {
    const target = this.confirmingComment();
    const failure = this.deleteFailure();
    if (!target || failure?.commentId !== target.id) return null;
    return failure.message;
  });

  constructor() {
    let previousConfirming = '';
    effect(() => {
      const current = this.confirmingComment()?.id ?? '';
      const before = previousConfirming;
      previousConfirming = current;
      if (!current && before) {
        // No-op when the comment was deleted: the host then moves the focus on its own
        afterNextRender(() => this.focusInComment(before, 'generic-dropdown button'), {
          injector: this.injector,
        });
      }
    });

    effect(() => {
      if (!this.composerOpen()) return;
      untracked(() => {
        this.draft.set('');
        this.attempted.set(false);
      });
      afterNextRender(() => this.focusField(), { injector: this.injector });
    });

    let previousEditing = '';
    effect(() => {
      const current = this.editingComment()?.id ?? '';
      const before = previousEditing;
      previousEditing = current;
      if (current && current !== before) {
        untracked(() => this.editAttempted.set(false));
        afterNextRender(() => this.commentEditEditor()?.focus(), { injector: this.injector });
      } else if (!current && before) {
        // Saved or cancelled: back to the menu that opened the edit
        afterNextRender(() => this.focusInComment(before, 'generic-dropdown button'), {
          injector: this.injector,
        });
      }
    });
  }

  /**
   * Whether the viewer can edit this comment: their own live comment, as for deleting, as long as
   * the post is not locked and moderation did not hide it (the backend refuses both).
   */
  protected canEditComment(comment: PostComment): boolean {
    return this.canDeleteComment(comment) && !this.isLocked() && !comment.isHidden;
  }

  /** Whether the viewer can delete this comment. */
  protected canDeleteComment(comment: PostComment): boolean {
    return (
      this.canDelete() &&
      !comment.isDeleted &&
      comment.contentText !== null &&
      comment.authorUserId === this.currentUserId()
    );
  }

  /** Whether the viewer can report this comment: someone else's, readable, in a live community. */
  protected canReportComment(comment: PostComment): boolean {
    return (
      this.cohortId() !== '' &&
      !comment.isDeleted &&
      comment.contentText !== null &&
      canReport(comment.authorUserId, {
        userId: this.currentUserId(),
        cohortRole: '',
        isStaff: false,
        isReadOnly: this.isReadOnly(),
      })
    );
  }

  /** Items of the actions menu of a comment; empty when the viewer can do nothing with it. */
  protected menuItems(comment: PostComment): GenericMenuItem[] {
    const items: GenericMenuItem[] = [];
    if (this.canEditComment(comment)) {
      items.push({ id: 'edit', label: this.i18n.t('community.thread.actions.edit') });
    }
    if (this.canDeleteComment(comment)) {
      items.push({
        id: 'delete',
        label: this.i18n.t('community.thread.actions.delete'),
        danger: true,
      });
    }
    if (this.canReportComment(comment)) {
      items.push({ id: 'report', label: this.i18n.t('community.report.action') });
    }
    return items;
  }

  protected onMenuSelect(comment: PostComment, item: GenericMenuItem): void {
    if (item.id === 'edit') {
      this.editRequested.emit(comment);
    } else if (item.id === 'delete') {
      this.deleteRequested.emit(comment);
    } else if (item.id === 'report') {
      this.reportingComment.set(comment);
      this.reportDialog()?.openDialog();
    }
  }

  /** Puts the focus back on the menu of the reported comment once its dialog is gone. */
  protected onReportDialogClosed(): void {
    const comment = this.reportingComment();
    if (!comment) return;
    afterNextRender(() => this.focusInComment(comment.id, 'generic-dropdown button'), {
      injector: this.injector,
    });
  }

  protected submit(): void {
    if (this.submitting()) return;
    this.attempted.set(true);
    if (this.issueKey()) {
      this.focusField();
      return;
    }
    this.submitted.emit(this.draft().trim());
  }

  protected saveEdit(): void {
    const comment = this.editingComment();
    if (!comment || this.updating()) return;
    this.editAttempted.set(true);
    if (this.editIssueKey()) {
      this.commentEditEditor()?.focus();
      return;
    }
    this.editSubmitted.emit({ comment, text: this.editDraft().trim() });
  }

  protected cancelEdit(): void {
    const comment = this.editingComment();
    if (!comment || this.updating()) return;
    this.editCancelled.emit(comment);
  }

  protected confirmDelete(): void {
    const comment = this.confirmingComment();
    if (!comment || this.deleting()) return;
    this.deleteConfirmed.emit(comment);
  }

  protected cancelDelete(): void {
    const comment = this.confirmingComment();
    if (!comment || this.deleting()) return;
    this.deleteCancelled.emit(comment);
  }

  protected cancel(): void {
    if (this.submitting()) return;
    this.cancelled.emit();
  }

  private focusInComment(commentId: string, selector: string): void {
    this.host.nativeElement
      .querySelector<HTMLElement>(`#comment-${commentId} ${selector}`)
      ?.focus();
  }

  private focusField(): void {
    this.composerEditor()?.focus();
  }
}

/** Translation key of what is wrong with a comment text, or an empty string when it is valid. */
function commentIssueKey(value: string): string {
  const text = value.trim();
  if (!text) return 'community.thread.comments.errors.required';
  return text.length > MAX_COMMENT_LENGTH ? 'community.thread.comments.errors.tooLong' : '';
}
