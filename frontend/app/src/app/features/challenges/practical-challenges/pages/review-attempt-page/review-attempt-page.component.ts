import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, UrlTree } from '@angular/router';
import { finalize } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericEmptyState,
  GenericPageLoading,
  GenericRadioGroup,
  type GenericRadioOption,
  GenericSectionCard,
  GenericSelect,
  type GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { generateUuidV4 } from '../../../../../core/utils/secure-random-uuid';
import {
  AttemptReturnLink,
  attemptReturnLink,
  goToReturnLink,
} from '../../../data-access/attempt-roadmap-link';
import { ReviewSubmissionService } from '../../data-access/review-submission.service';
import {
  VpcrStudentDraft,
  clearVpcrStudentDraft,
  readVpcrStudentDraft,
  saveVpcrStudentDraft,
  vpcrStudentDraftKey,
} from '../../data-access/review-challenge-drafts.store';
import {
  VPCR_BRANCH_ROLES,
  VPCR_MAX_BODY_CHARS,
  VPCR_MAX_COMMENTS,
  VPCR_MAX_SUGGESTED_FIX_CHARS,
  VPCR_MAX_SUMMARY_CHARS,
  VPCR_PR_PARTS,
  VPCR_SEVERITIES,
  VpcrBranchRole,
  VpcrCommentDraft,
  VpcrDecision,
  VpcrPrPart,
  VpcrReviewContentStudentResponse,
  VpcrReviewSubmissionResponse,
  VpcrSeverity,
  VpcrSide,
  VpcrSubmissionLimits,
  VpcrTargetType,
  isVpcrBranchRole,
  isVpcrLanguage,
  isVpcrPrPart,
  isVpcrSeverity,
  isVpcrTargetType,
  toVpcrCommentInput,
  vpcrCommentProblems,
} from '../../data-access/review-challenge.models';
import {
  VpcrDiffLinePick,
  VpcrDiffSelection,
  VpcrDiffViewerComponent,
} from '../../ui/vpcr-diff-viewer/vpcr-diff-viewer.component';
import { VpcrCommentCardComponent } from '../../ui/vpcr-comment-card/vpcr-comment-card.component';
import { vpcrCommentLocation } from '../../ui/vpcr-comment-location';
import { vpcrSeverityLabelKey } from '../../ui/vpcr-severity';
import { ReviewSubmissionSummaryComponent } from '../../ui/review-submission-summary/review-submission-summary.component';

/** Beyond this many conventions the section folds: the list would push the rest of the screen away. */
const FOLDED_CONVENTIONS = 6;

/**
 * The problems the composer hint already covers while no line is picked: the file and the range
 * both come from the line picked in the diff, so asking for them there would name the wrong thing.
 */
const RANGE_PROBLEMS: readonly string[] = [
  'vpcr.validation.fileRequired',
  'vpcr.validation.startLineRequired',
  'vpcr.validation.endLineRequired',
  'vpcr.validation.sideRequired',
];

/** A heading of the comment list: the pull request message, or one file of the diff. */
interface VpcrCommentGroup {
  readonly key: string;
  readonly label: string;
  readonly comments: readonly VpcrCommentDraft[];
}

const DEFAULT_LIMITS: VpcrSubmissionLimits = {
  maxComments: VPCR_MAX_COMMENTS,
  maxBodyChars: VPCR_MAX_BODY_CHARS,
  maxSuggestedFixChars: VPCR_MAX_SUGGESTED_FIX_CHARS,
  maxSummaryChars: VPCR_MAX_SUMMARY_CHARS,
};

/** Student attempt screen for a virtual peer code review. */
@Component({
  selector: 'app-review-attempt-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericBadge,
    GenericDisclosure,
    GenericEmptyState,
    GenericPageLoading,
    GenericRadioGroup,
    GenericSectionCard,
    GenericSelect,
    GenericTextarea,
    PageComponent,
    TPipe,
    VpcrCommentCardComponent,
    VpcrDiffViewerComponent,
    ReviewSubmissionSummaryComponent,
  ],
  template: `
    @if (loading()) {
      <generic-page-loading [title]="'vpcr.loadingContent' | t" [loading]="true" />
    } @else if (contentError(); as message) {
      <generic-callout tone="danger" [title]="'vpcr.errorLoadingTitle' | t">
        <p>{{ message }}</p>
        <generic-button action variant="ghost" size="sm" (click)="reloadContent()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (!content()) {
      <generic-empty-state
        [title]="'vpcr.unavailableTitle' | t"
        [description]="'vpcr.unavailableBody' | t"
      >
        <generic-button action variant="secondary" size="sm" (click)="reloadContent()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-empty-state>
    } @else if (submittedReview(); as review) {
      <app-review-submission-summary [submission]="review" (back)="back()" />
    } @else if (content(); as current) {
      <app-page
        focusTitle
        [title]="current.title || ('vpcr.untitled' | t)"
        [subtitle]="metaLine()"
        [backLink]="backTarget()"
        [backLabel]="'vpcr.backToCourse' | t"
      >
        <div class="review">
          @if (pendingLocalDraft()) {
            <generic-callout tone="info" [title]="'vpcr.localDraft.restoreTitle' | t">
              <p>{{ 'vpcr.localDraft.restoreMessage' | t }}</p>
              <div action>
                <generic-button variant="primary" size="sm" (click)="restoreLocalDraft()">
                  {{ 'vpcr.localDraft.restore' | t }}
                </generic-button>
                <generic-button variant="ghost" size="sm" (click)="discardLocalDraft()">
                  {{ 'vpcr.localDraft.discard' | t }}
                </generic-button>
              </div>
            </generic-callout>
          }
          @if (localDraftMessage(); as message) {
            <generic-callout tone="warning" [title]="'vpcr.localDraft.unavailableTitle' | t">
              {{ message | t }}
            </generic-callout>
          }
          @if (submissionError(); as message) {
            <generic-callout tone="danger" [title]="'vpcr.errors.submissionReadTitle' | t">
              <p>{{ message }}</p>
              <generic-button action variant="ghost" size="sm" (click)="reloadSubmission()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          @if (localDraftState() === 'saving') {
            <p aria-live="polite">{{ 'vpcr.localDraft.saving' | t }}</p>
          } @else if (localDraftState() === 'saved') {
            <p aria-live="polite">{{ 'vpcr.localDraft.saved' | t }}</p>
          }

          @if (current.statement) {
            <section class="section statement">{{ current.statement }}</section>
          }

          @if (current.pullRequest; as pr) {
            <generic-section-card [title]="'vpcr.pullRequest' | t" [headingLevel]="2">
              <dl class="details">
                <dt>{{ 'vpcr.prTitle' | t }}</dt>
                <dd>{{ pr.title }}</dd>
                @if (pr.author) {
                  <dt>{{ 'vpcr.prAuthor' | t }}</dt>
                  <dd>{{ pr.author }}</dd>
                }
                <dt>{{ 'vpcr.prDescription' | t }}</dt>
                <dd>{{ pr.description }}</dd>
                <dt>{{ 'vpcr.headBranch' | t }}</dt>
                <dd>{{ pr.headBranch }}</dd>
                <dt>{{ 'vpcr.baseBranch' | t }}</dt>
                <dd>{{ pr.baseBranch }}</dd>
              </dl>
            </generic-section-card>
          }

          @if (current.conventions.length) {
            <generic-disclosure
              appearance="section"
              [title]="'vpcr.conventions' | t"
              [count]="foldedConventions() ? current.conventions.length : undefined"
              [collapsible]="foldedConventions()"
            >
              <ul class="conventions">
                @for (convention of current.conventions; track convention) {
                  <li>{{ convention }}</li>
                }
              </ul>
            </generic-disclosure>
          }

          <section class="section">
            <h2>{{ 'vpcr.codeChanges' | t }}</h2>
            <app-vpcr-diff-viewer
              [files]="current.diff.files"
              [allowedSides]="commentSides"
              [selection]="selection()"
              [toggleMode]="true"
              (lineToggled)="toggleLine($event)"
              (rangePicked)="setRange($event)"
            />
          </section>

          <generic-section-card [title]="'vpcr.addComment' | t" [headingLevel]="2">
            <div class="grid three">
              <generic-select
                [label]="'vpcr.targetType' | t"
                [options]="targetOptions()"
                [value]="targetType()"
                (valueChange)="setTargetType($event)"
              />
              <generic-select
                [label]="'vpcr.severity' | t"
                [options]="severityOptions()"
                [value]="severity()"
                (valueChange)="setSeverity($event)"
              />
              @if (targetType() === 'FILE') {
                <generic-select
                  [label]="'vpcr.file' | t"
                  [options]="fileOptions()"
                  [value]="filePath()"
                  (valueChange)="setFilePath($event)"
                />
              }
            </div>
            @if (targetType() === 'FILE') {
              <!-- The range is picked in the diff: one source, so the comment cannot point elsewhere. -->
              @if (selection()) {
                <p class="muted">{{ 'vpcr.selectedRange' | t }}: {{ selectionLabel() }}</p>
              } @else {
                <p class="muted">{{ 'vpcr.pickLineHint' | t }}</p>
              }
            } @else {
              <div class="grid two">
                <generic-select
                  [label]="'vpcr.prPart' | t"
                  [options]="prPartOptions()"
                  [value]="prPart()"
                  (valueChange)="setPrPart($event)"
                />
                @if (prPart() === 'BRANCH') {
                  <generic-select
                    [label]="'vpcr.branchRole' | t"
                    [options]="branchRoleOptions()"
                    [value]="branchRole() ?? ''"
                    (valueChange)="setBranchRole($event)"
                  />
                }
              </div>
            }
            <generic-textarea
              [label]="'vpcr.commentBody' | t"
              [placeholder]="'vpcr.commentPlaceholder' | t"
              [value]="body()"
              (valueChange)="setBody($event)"
              [maxLength]="limits().maxBodyChars"
              [showCount]="true"
              [rows]="3"
            />
            <generic-textarea
              [label]="'vpcr.suggestedFix' | t"
              [placeholder]="'vpcr.suggestedFixPlaceholder' | t"
              [value]="suggestedFix()"
              (valueChange)="setSuggestedFix($event)"
              [maxLength]="limits().maxSuggestedFixChars"
              [showCount]="true"
              [rows]="2"
            />
            <generic-button
              variant="secondary"
              size="sm"
              (click)="addComment()"
              [disabled]="comments().length >= limits().maxComments"
            >
              {{ 'vpcr.addComment' | t }}
            </generic-button>
            @if (composerProblems().length) {
              <generic-callout tone="danger" [title]="'vpcr.errors.invalidComment' | t">
                <ul>
                  @for (problem of composerProblems(); track problem) {
                    <li>{{ problem | t }}</li>
                  }
                </ul>
              </generic-callout>
            }
          </generic-section-card>

          <generic-section-card [title]="'vpcr.yourComments' | t" [headingLevel]="2">
            @if (commentGroups().length) {
              <!-- A long review scrolls here instead of pushing the panel away. -->
              <div
                class="comment-list"
                tabindex="0"
                role="region"
                [attr.aria-label]="'vpcr.yourComments' | t"
              >
                @for (group of commentGroups(); track group.key) {
                  <section class="comment-group">
                    <h3 class="group-title">
                      {{ group.label }}
                      <generic-badge size="sm" tone="neutral">
                        {{ 'vpcr.commentCount' | t: { count: group.comments.length } }}
                      </generic-badge>
                    </h3>
                    @for (comment of group.comments; track comment) {
                      <app-vpcr-comment-card
                        [severity]="comment.severity"
                        [location]="commentLocation(comment)"
                        [body]="comment.body"
                        [suggestedFix]="comment.suggestedFix || null"
                      >
                        <generic-button
                          actions
                          variant="ghost"
                          size="sm"
                          (click)="removeComment(comment)"
                        >
                          {{ 'common.actions.delete' | t }}
                        </generic-button>
                      </app-vpcr-comment-card>
                    }
                  </section>
                }
              </div>
            } @else {
              <p class="muted">{{ 'vpcr.noCommentsYet' | t }}</p>
            }
          </generic-section-card>

          <generic-section-card [title]="'vpcr.yourReview' | t" [headingLevel]="2">
            <generic-badge headerEnd size="sm" tone="neutral">
              {{ 'vpcr.commentCount' | t: { count: comments().length } }}
            </generic-badge>
            <p class="muted">
              {{
                (comments().length ? 'vpcr.reviewHelpWithComments' : 'vpcr.reviewHelpEmpty')
                  | t: { count: comments().length }
              }}
            </p>
            <generic-textarea
              [label]="'vpcr.summaryLabel' | t"
              [placeholder]="'vpcr.summaryPlaceholder' | t"
              [value]="summary()"
              (valueChange)="setSummary($event)"
              [maxLength]="limits().maxSummaryChars"
              [showCount]="true"
              [rows]="4"
            />
            <generic-radio-group
              name="vpcr-decision"
              orientation="horizontal"
              [label]="'vpcr.decision' | t"
              [options]="decisionOptions()"
              [value]="decision() ?? undefined"
              (valueChange)="setDecision($event)"
            />
            @if (submitMessage(); as message) {
              <generic-callout [tone]="submitTone()" [title]="'vpcr.submissionError' | t">
                {{ message }}
              </generic-callout>
            }
            @if (submitProblems().length) {
              <generic-callout tone="danger" [title]="'vpcr.validation.submission' | t">
                <ul>
                  @for (problem of submitProblems(); track problem) {
                    <li>{{ problem | t }}</li>
                  }
                </ul>
              </generic-callout>
            }
            <generic-button
              variant="primary"
              size="md"
              block
              (click)="submit()"
              [busy]="submitting()"
              [disabled]="!canSubmit()"
              [ariaDescribedBy]="canSubmit() ? null : sendHintId"
            >
              {{ 'vpcr.submitReview' | t }}
            </generic-button>
            <!-- Why the button is disabled, told once and next to it; nothing to say once it opens. -->
            @if (!canSubmit()) {
              <p class="muted" [id]="sendHintId">{{ 'vpcr.sendBlocked' | t }}</p>
            }
          </generic-section-card>
        </div>
      </app-page>
    }
  `,
  styleUrls: ['./review-attempt-page.component.css', '../../ui/vpcr-layout.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewAttemptPageComponent {
  readonly attemptId = input.required<string>();

  private readonly submissionService = inject(ReviewSubmissionService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly resolvedAttemptId = computed(() => this.attemptId());
  readonly contentResource = this.submissionService.getReviewChallenge(() =>
    this.resolvedAttemptId(),
  );
  readonly submissionResource = this.submissionService.getSubmission(() =>
    this.resolvedAttemptId(),
  );

  readonly localSubmission = signal<VpcrReviewSubmissionResponse | null>(null);
  readonly submittedReview = computed(
    () =>
      this.localSubmission() ??
      (this.submissionResource.hasValue() ? this.submissionResource.value() : undefined),
  );
  readonly content = computed<VpcrReviewContentStudentResponse | undefined>(() =>
    this.contentResource.hasValue() ? this.contentResource.value() : undefined,
  );
  readonly loading = computed(
    () => this.contentResource.isLoading() && !this.contentResource.hasValue(),
  );
  readonly contentError = computed(() => {
    const error = this.contentResource.error();
    if (!error || httpStatusOf(error) === 404) return null;
    return httpStatusOf(error) === 403
      ? this.i18n.t('vpcr.errors.forbidden')
      : this.i18n.t('vpcr.errorLoadingMessage');
  });
  /**
   * The read of the own submission failed. The screen says it: the draft keeps being saved
   * and the student can try again, instead of the failure going unnoticed.
   */
  readonly submissionError = computed(() => {
    const error = this.submissionResource.error();
    if (!error || httpStatusOf(error) === 404) return null;
    return this.i18n.t('vpcr.errors.submissionUnavailable');
  });
  readonly limits = computed(() => this.content()?.limits ?? DEFAULT_LIMITS);
  /** Whether the conventions are many enough to fold, so they do not push the review down. */
  readonly foldedConventions = computed(
    () => (this.content()?.conventions.length ?? 0) > FOLDED_CONVENTIONS,
  );

  readonly targetType = signal<VpcrTargetType>('FILE');
  readonly severity = signal<VpcrSeverity>('MAJOR');
  readonly filePath = signal('');
  readonly prPart = signal<VpcrPrPart>('GENERAL');
  readonly branchRole = signal<VpcrBranchRole | null>(null);
  readonly body = signal('');
  readonly suggestedFix = signal('');
  readonly comments = signal<readonly VpcrCommentDraft[]>([]);
  /** Null until the student picks one: sending a review is a decision, not a default. */
  readonly decision = signal<VpcrDecision | null>(null);
  readonly summary = signal('');
  /**
   * The problems of the comment being written. They follow the draft as it is typed, so a
   * message does not disappear while the student is fixing it.
   */
  readonly commentProblems = computed(() => {
    const problems = [...vpcrCommentProblems(this.draft(), this.limits())];
    if (this.comments().length >= this.limits().maxComments) {
      problems.push('vpcr.validation.commentsLimit');
    }
    return problems;
  });
  /**
   * What the composer tells as an error. While no line is picked, `vpcr.pickLineHint` asks for one,
   * so the range problems are not repeated; they still block adding the comment.
   */
  protected readonly composerProblems = computed(() =>
    this.selection()
      ? this.commentProblems()
      : this.commentProblems().filter(problem => !RANGE_PROBLEMS.includes(problem)),
  );
  /**
   * The comments as the list shows them: the message about the pull request first, then one group
   * per file in the order the diff draws them, each one ordered by line. A file without comments
   * makes no group, so the list re-sorts itself as comments are added or removed.
   */
  readonly commentGroups = computed<readonly VpcrCommentGroup[]>(() => {
    const comments = this.comments();
    if (!comments.length) return [];
    const messages: VpcrCommentDraft[] = [];
    const byFile = new Map<string, VpcrCommentDraft[]>();
    for (const comment of comments) {
      if (comment.targetType === 'PR_MESSAGE') {
        messages.push(comment);
        continue;
      }
      const group = byFile.get(comment.filePath);
      if (group) group.push(comment);
      else byFile.set(comment.filePath, [comment]);
    }
    const fileOrder = new Map(
      (this.content()?.diff.files ?? []).map((file, index) => [file.path, index]),
    );
    const groups: VpcrCommentGroup[] = [];
    if (messages.length) {
      groups.push({
        key: 'pr-message',
        label: this.i18n.t('vpcr.targetTypePrMessage'),
        comments: [...messages].sort(
          (first, second) =>
            VPCR_PR_PARTS.indexOf(first.prPart) - VPCR_PR_PARTS.indexOf(second.prPart),
        ),
      });
    }
    const files = [...byFile.entries()].sort(
      ([first], [second]) =>
        (fileOrder.get(first) ?? Number.MAX_SAFE_INTEGER) -
        (fileOrder.get(second) ?? Number.MAX_SAFE_INTEGER),
    );
    for (const [path, group] of files) {
      groups.push({
        key: `file:${path}`,
        label: path,
        comments: [...group].sort(
          (first, second) => first.startLine - second.startLine || first.endLine - second.endLine,
        ),
      });
    }
    return groups;
  });

  /** The problems that keep the review from being sent. They belong to the submit action. */
  /**
   * The problems the hint at the foot of the panel does not explain. A missing comment or decision
   * is told there, next to the button it disables, so it never reaches this list.
   */
  readonly submitProblems = computed<readonly string[]>(() => {
    const problems: string[] = [];
    if (this.summary().length > this.limits().maxSummaryChars) {
      problems.push('vpcr.validation.summaryLimit');
    }
    return problems;
  });
  readonly submitMessage = signal<string | null>(null);
  readonly submitTone = signal<'info' | 'success' | 'warning' | 'danger'>('danger');
  /** True while a 409 waits for the reload that brings the existing submission. */
  readonly conflictPending = signal(false);
  readonly submitting = signal(false);
  readonly selection = signal<VpcrDiffSelection | null>(null);
  readonly pendingLocalDraft = signal<VpcrStudentDraft | null>(null);
  readonly localDraftMessage = signal<string | null>(null);
  readonly localDraftState = signal<'idle' | 'saving' | 'saved'>('idle');

  private idempotencyKey: string | null = null;
  private readonly checkedDraftKey = signal<string | null>(null);
  private readonly draftTouched = signal(false);
  private readonly studentDraftKey = computed(() => {
    const attemptId = this.resolvedAttemptId();
    const contentVersionId = this.content()?.contentVersionId;
    return attemptId && contentVersionId ? vpcrStudentDraftKey(attemptId, contentVersionId) : null;
  });

  protected readonly targetOptions = computed<GenericSelectOption[]>(() => [
    { value: 'FILE', label: this.i18n.t('vpcr.targetTypeFile') },
    { value: 'PR_MESSAGE', label: this.i18n.t('vpcr.targetTypePrMessage') },
  ]);
  /** Only the proposed code can be commented: the base side is what the change replaces. */
  protected readonly commentSides: readonly VpcrSide[] = ['NEW'];
  /** Where the picked range points, in the words the comment cards use. */
  protected readonly selectionLabel = computed(() => {
    const selection = this.selection();
    if (!selection) return '';
    return vpcrCommentLocation(this.i18n, {
      targetType: 'FILE',
      filePath: selection.filePath,
      startLine: selection.startLine,
      endLine: selection.endLine,
      prPart: null,
      branchRole: null,
    });
  });
  protected readonly prPartOptions = computed<GenericSelectOption[]>(() =>
    VPCR_PR_PARTS.map(part => ({
      value: part,
      label: this.i18n.t(`vpcr.prPart${this.capitalize(part)}`),
    })),
  );
  protected readonly branchRoleOptions = computed<GenericSelectOption[]>(() =>
    VPCR_BRANCH_ROLES.map(role => ({
      value: role,
      label: this.i18n.t(`vpcr.branchRole${this.capitalize(role)}`),
    })),
  );
  protected readonly decisionOptions = computed<GenericRadioOption[]>(() => [
    { value: 'APPROVE', label: this.i18n.t('vpcr.decisionApprove') },
    { value: 'REQUEST_CHANGES', label: this.i18n.t('vpcr.decisionRequestChanges') },
    { value: 'COMMENT_ONLY', label: this.i18n.t('vpcr.decisionCommentOnly') },
  ]);
  protected readonly severityOptions = computed<GenericSelectOption[]>(() =>
    (this.content()?.severityScale ?? VPCR_SEVERITIES).map(severity => ({
      value: severity,
      label: this.i18n.t(vpcrSeverityLabelKey(severity)),
    })),
  );
  protected readonly fileOptions = computed<GenericSelectOption[]>(() =>
    (this.content()?.diff.files ?? []).map(file => ({ value: file.path, label: file.path })),
  );

  constructor() {
    effect(() => {
      const files = this.content()?.diff.files ?? [];
      if (!this.filePath() && files[0]) this.filePath.set(files[0].path);
    });
    effect(() => {
      const submission = this.submittedReview();
      if (submission) this.comments.set([]);
    });
    effect(() => {
      if (!this.conflictPending()) return;
      const submission = this.submissionResource.value();
      if (!submission) return;
      this.conflictPending.set(false);
      if (submission.submittedAt) {
        this.submitMessage.set(
          `${this.i18n.t('vpcr.errors.submissionConflict')} (${submission.submittedAt})`,
        );
      }
    });
    effect(() => {
      const content = this.content();
      if (content && !content.contentVersionId) {
        this.localDraftMessage.set('vpcr.localDraft.versionUnavailable');
        return;
      }
      const key = this.studentDraftKey();
      if (!key || this.checkedDraftKey() === key) return;

      const status = this.submissionResource.status();
      const readFailed =
        status === 'error' && httpStatusOf(this.submissionResource.error()) !== 404;
      if (status !== 'resolved' && !readFailed) return;

      // A failed read of the own submission does not stop the draft: the work keeps
      // being saved and the failure is told on screen (submissionError).
      if (!readFailed && this.submittedReview()) {
        if (!clearVpcrStudentDraft(key)) {
          this.localDraftMessage.set('vpcr.localDraft.storageError');
        }
        this.draftTouched.set(false);
        this.checkedDraftKey.set(key);
        return;
      }

      const result = readVpcrStudentDraft(key);
      this.checkedDraftKey.set(key);
      if (result.kind === 'draft') {
        if (result.value.contentVersionId !== this.content()?.contentVersionId) {
          // Another version: the draft is dropped rather than kept under a key nobody reads.
          clearVpcrStudentDraft(key);
          this.localDraftMessage.set('vpcr.localDraft.invalid');
          return;
        }
        this.pendingLocalDraft.set(result.value);
      } else if (result.kind === 'invalid') {
        this.localDraftMessage.set('vpcr.localDraft.invalid');
      } else if (result.kind === 'unavailable') {
        this.localDraftMessage.set('vpcr.localDraft.storageError');
      }
    });
    effect(onCleanup => {
      const key = this.studentDraftKey();
      if (
        !key ||
        this.checkedDraftKey() !== key ||
        this.pendingLocalDraft() ||
        !this.draftTouched() ||
        this.submittedReview()
      )
        return;

      const draft = this.currentLocalDraft();
      if (!draft) return;
      const timeout = setTimeout(() => {
        if (saveVpcrStudentDraft(key, draft)) {
          this.localDraftMessage.set(null);
          this.localDraftState.set('saved');
        } else {
          this.localDraftMessage.set('vpcr.localDraft.storageError');
          this.localDraftState.set('idle');
        }
      }, 1000);
      onCleanup(() => clearTimeout(timeout));
    });
  }

  protected setTargetType(value: string): void {
    if (isVpcrTargetType(value)) {
      this.targetType.set(value);
      // A message comment targets no file: the range picked for a file no longer applies.
      if (value !== 'FILE') this.selection.set(null);
      this.invalidateKey();
    }
  }

  protected setSeverity(value: string): void {
    if (isVpcrSeverity(value)) {
      this.severity.set(value);
      this.invalidateKey();
    }
  }

  protected setFilePath(value: string): void {
    this.filePath.set(value);
    this.selection.set(null);
    this.invalidateKey();
  }

  protected setPrPart(value: string): void {
    if (isVpcrPrPart(value)) {
      this.prPart.set(value);
      if (value !== 'BRANCH') this.branchRole.set(null);
      this.invalidateKey();
    }
  }

  protected setBranchRole(value: string): void {
    if (isVpcrBranchRole(value)) {
      this.branchRole.set(value);
      this.invalidateKey();
    }
  }

  protected setBody(value: string): void {
    this.body.set(value);
    this.invalidateKey();
  }

  protected setSuggestedFix(value: string): void {
    this.suggestedFix.set(value);
    this.invalidateKey();
  }

  /** The radio group hands `undefined` when it is cleared: no pick is a pick the student has to make. */
  protected setDecision(value: string | undefined): void {
    if (value === 'APPROVE' || value === 'REQUEST_CHANGES' || value === 'COMMENT_ONLY') {
      this.decision.set(value);
      this.invalidateKey();
    }
  }

  /** Whether the review can travel: one comment at least and the decision the student picked. */
  readonly canSubmit = computed(() => this.comments().length > 0 && this.decision() !== null);

  /** Id of the line that explains the disabled button, so the button points at it. */
  protected readonly sendHintId = 'vpcr-send-hint';

  protected setSummary(value: string): void {
    this.summary.set(value);
    this.invalidateKey();
  }

  /**
   * A click on a line of the proposed code grows the range when the line is outside it, shrinks it
   * from its end when the line is on the edge, and clears it when the line sits in the middle —
   * the same gesture the authoring screen offers. A deleted line carries no number on the
   * modified side, so it is never part of the range.
   */
  protected toggleLine(pick: VpcrDiffLinePick): void {
    const number = pick.newLine;
    if (number === null) return;
    const current = this.selection();
    if (current?.filePath !== pick.filePath) {
      this.selectRange(pick.filePath, number, number);
      return;
    }
    if (number < current.startLine || number > current.endLine) {
      this.selectRange(
        pick.filePath,
        Math.min(current.startLine, number),
        Math.max(current.endLine, number),
      );
      return;
    }
    if (current.startLine === current.endLine) {
      this.selection.set(null);
      this.invalidateKey();
      return;
    }
    if (number === current.startLine) {
      this.selectRange(pick.filePath, current.startLine + 1, current.endLine);
      return;
    }
    if (number === current.endLine) {
      this.selectRange(pick.filePath, current.startLine, current.endLine - 1);
      return;
    }
    this.selection.set(null);
    this.invalidateKey();
  }

  /** The range a drag covered, from the pressed line to the hovered one. */
  protected setRange(range: {
    readonly filePath: string;
    readonly startLine: number;
    readonly endLine: number;
  }): void {
    this.selectRange(range.filePath, range.startLine, range.endLine);
  }

  private selectRange(filePath: string, startLine: number, endLine: number): void {
    this.selection.set({ filePath, side: 'NEW', startLine, endLine });
    this.filePath.set(filePath);
    this.invalidateKey();
  }

  protected addComment(): void {
    const draft = this.draft();
    // The problems are on screen already: they follow the draft as it is typed.
    if (this.commentProblems().length) return;
    this.comments.update(comments => [...comments, draft]);
    this.body.set('');
    this.suggestedFix.set('');
    this.selection.set(null);
    this.invalidateKey();
  }

  /** Removes the comment by its identity: a draft has no id, and the list is grouped. */
  protected removeComment(comment: VpcrCommentDraft): void {
    this.comments.update(comments => comments.filter(current => current !== comment));
    this.invalidateKey();
  }

  protected restoreLocalDraft(): void {
    const draft = this.pendingLocalDraft();
    if (!draft) return;
    if (
      draft.comments.length > this.limits().maxComments ||
      draft.summary.length > this.limits().maxSummaryChars ||
      draft.comments.some(comment => vpcrCommentProblems(comment, this.limits()).length > 0) ||
      // A comment on the base side can no longer be drawn or edited here: its lines belong to the
      // other side, and the composer only offers the proposed code.
      draft.comments.some(comment => comment.targetType === 'FILE' && comment.side !== 'NEW')
    ) {
      this.localDraftMessage.set('vpcr.localDraft.incompatible');
      return;
    }

    this.comments.set(draft.comments);
    this.decision.set(draft.decision);
    this.summary.set(draft.summary);
    this.filePath.set(draft.activeFile);
    const pendingComment = draft.pendingComment;
    if (pendingComment) {
      this.targetType.set(pendingComment.targetType);
      this.filePath.set(pendingComment.filePath);
      this.prPart.set(pendingComment.prPart);
      this.branchRole.set(pendingComment.branchRole);
      this.severity.set(pendingComment.severity);
      this.body.set(pendingComment.body);
      this.suggestedFix.set(pendingComment.suggestedFix);
      // The range comes from a line picked in the diff: a draft written on the base side keeps its
      // text but not its range, which would point at the wrong lines.
      this.selection.set(
        pendingComment.side === 'NEW' && pendingComment.targetType === 'FILE'
          ? {
              filePath: pendingComment.filePath,
              side: 'NEW',
              startLine: pendingComment.startLine,
              endLine: pendingComment.endLine,
            }
          : null,
      );
    }
    this.pendingLocalDraft.set(null);
    this.draftTouched.set(true);
    this.localDraftState.set('saving');
    this.invalidateKey();
  }

  protected discardLocalDraft(): void {
    const key = this.studentDraftKey();
    if (key && !clearVpcrStudentDraft(key)) {
      this.localDraftMessage.set('vpcr.localDraft.storageError');
      return;
    }
    this.pendingLocalDraft.set(null);
    this.localDraftMessage.set(null);
  }

  protected submit(): void {
    if (this.submitting()) return;
    // The submit problems are on screen, next to the button that sends the review.
    if (this.submitProblems().length) return;
    const decision = this.decision();
    if (!decision) return;
    this.idempotencyKey ??= generateUuidV4();
    this.submitting.set(true);
    this.submitMessage.set(null);
    this.submissionService
      .submitReview(
        this.resolvedAttemptId(),
        {
          summary: this.summary().trim() || null,
          decision,
          comments: this.comments().map(toVpcrCommentInput),
        },
        this.idempotencyKey,
      )
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.submitting.set(false)),
      )
      .subscribe({
        next: response => {
          const key = this.studentDraftKey();
          if (key && !clearVpcrStudentDraft(key)) {
            this.localDraftMessage.set('vpcr.localDraft.storageError');
          }
          this.draftTouched.set(false);
          this.localDraftState.set('idle');
          this.localSubmission.set(response);
          this.submitTone.set('success');
          this.submitMessage.set(this.i18n.t('vpcr.submissionSuccess'));
        },
        error: (error: unknown) => {
          const status = httpStatusOf(error);
          if (status === 409) {
            this.submissionResource.reload();
            this.submitTone.set('warning');
            this.submitMessage.set(this.i18n.t('vpcr.submissionAlreadySubmitted'));
            this.conflictPending.set(true);
            return;
          }
          this.submitTone.set('danger');
          this.submitMessage.set(
            status === 404
              ? this.i18n.t('vpcr.errors.notFound')
              : status === 403
                ? this.i18n.t('vpcr.errors.forbidden')
                : this.i18n.t('vpcr.errors.submit'),
          );
        },
      });
  }

  protected reloadContent(): void {
    this.contentResource.reload();
    this.submissionResource.reload();
  }

  /** Reads the own submission again, after its read failed. */
  protected reloadSubmission(): void {
    this.submissionResource.reload();
  }

  /** Where the way back goes: the screen that opened the attempt, or the course list. */
  readonly backTarget = computed<readonly string[] | UrlTree>(() => {
    // The attempt is the dependency: the target reads the URL, which cannot change without a
    // new screen, so the reference stays the same for the shell's input.
    this.resolvedAttemptId();
    return this.returnLink()?.target ?? ['/courses'];
  });

  /** The line under the title: the language of the review and the pull request it is about. */
  protected readonly metaLine = computed(() => {
    const content = this.content();
    if (!content) return '';
    const parts: string[] = [this.languageLabel(content.language)];
    const pullRequest = content.pullRequest;
    if (pullRequest) {
      const base = this.i18n.t('vpcr.pullRequest');
      parts.push(
        pullRequest.number === null || pullRequest.number === undefined
          ? base
          : `${base} #${pullRequest.number}`,
      );
    }
    return parts.filter(part => part !== '').join(' · ');
  });

  protected back(): void {
    const link = this.returnLink();
    if (link) {
      goToReturnLink(this.router, link.target);
    } else {
      void this.router.navigate(['/courses']);
    }
  }

  protected targetLabel(target: VpcrTargetType): string {
    return target === 'PR_MESSAGE' ? 'vpcr.targetTypePrMessage' : 'vpcr.targetTypeFile';
  }

  /** Where a comment points, in the words every screen that shows a review uses. */
  protected readonly commentLocation = (comment: VpcrCommentDraft): string =>
    vpcrCommentLocation(this.i18n, comment);

  protected languageLabel(language: string | null): string {
    if (!language) return '';
    return isVpcrLanguage(language)
      ? this.i18n.t(`vpcr.programmingLanguage.${language.toLowerCase()}`)
      : language;
  }

  private returnLink(): AttemptReturnLink | null {
    return attemptReturnLink(this.router, this.router.url, this.route.snapshot.queryParamMap);
  }

  /**
   * The comment being written. On a file, where it points is the range picked in the diff: nothing
   * else can name a line, so the card and the range can never disagree.
   */
  private draft(): VpcrCommentDraft {
    const range = this.targetType() === 'FILE' ? this.selection() : null;
    return {
      targetType: this.targetType(),
      filePath: range?.filePath ?? '',
      side: 'NEW',
      startLine: range?.startLine ?? 0,
      endLine: range?.endLine ?? 0,
      prPart: this.targetType() === 'PR_MESSAGE' ? this.prPart() : 'GENERAL',
      branchRole: this.targetType() === 'PR_MESSAGE' ? this.branchRole() : null,
      severity: this.severity(),
      body: this.body(),
      suggestedFix: this.suggestedFix(),
    };
  }

  private invalidateKey(): void {
    this.idempotencyKey = null;
    this.draftTouched.set(true);
    this.localDraftState.set('saving');
  }

  private currentLocalDraft(): VpcrStudentDraft | null {
    const contentVersionId = this.content()?.contentVersionId;
    if (!contentVersionId) return null;
    return {
      schemaVersion: 1,
      contentVersionId,
      comments: this.comments(),
      // The comment being written travels with the draft: the text is not lost
      // when the tab is reloaded.
      pendingComment: this.draft(),
      decision: this.decision(),
      summary: this.summary(),
      activeFile: this.filePath(),
      updatedAt: new Date().toISOString(),
    };
  }

  private capitalize(value: string): string {
    // ui-review: capitalize() builds the severity translation keys, not avatar initials
    return value.charAt(0) + value.slice(1).toLowerCase();
  }
}
