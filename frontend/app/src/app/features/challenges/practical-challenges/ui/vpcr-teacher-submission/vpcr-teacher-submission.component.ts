import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { DatePipe } from '@angular/common';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericPageLoading,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { ReviewSubmissionService } from '../../data-access/review-submission.service';
import { VpcrDecision, VpcrReviewCommentResponse } from '../../data-access/review-challenge.models';
import { VpcrCommentCardComponent } from '../vpcr-comment-card/vpcr-comment-card.component';
import { vpcrCommentLocation } from '../vpcr-comment-location';

/** Teacher read of one student's submitted virtual peer code review. */
@Component({
  selector: 'app-vpcr-teacher-submission',
  standalone: true,
  imports: [
    DatePipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericPageLoading,
    TPipe,
    VpcrCommentCardComponent,
  ],
  template: `
    @if (loading()) {
      <generic-page-loading [title]="'vpcr.loadingReview' | t" [loading]="true" />
    } @else if (error(); as message) {
      <generic-callout tone="danger" [title]="'vpcr.errorLoadingTitle' | t">
        <p>{{ message }}</p>
        <generic-button action variant="ghost" size="sm" (click)="reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (!submission()) {
      <generic-empty-state
        [title]="'vpcr.teacher.noSubmissionTitle' | t"
        [description]="'vpcr.teacher.noSubmissionBody' | t"
      >
        <generic-button action variant="secondary" size="sm" (click)="reload()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-empty-state>
    } @else if (submission(); as review) {
      <section class="submission">
        <header class="head">
          <div class="actions">
            <generic-badge tone="success">{{ 'vpcr.submissionStatusSubmitted' | t }}</generic-badge>
            <generic-badge tone="primary">{{ decisionLabel(review.decision) | t }}</generic-badge>
          </div>
          @if (review.submittedAt) {
            <span class="muted">
              {{ 'vpcr.submittedAt' | t }}: {{ review.submittedAt | date: 'medium' }}
            </span>
          }
        </header>
        @if (review.grade; as grade) {
          <generic-callout tone="info" [title]="'vpcr.autoGrade.title' | t">
            <p class="grade-value">{{ 'vpcr.autoGrade.quality' | t }}: {{ grade.quality }}/100</p>
            <p class="muted">
              {{ gradeSourceLabel(grade.source) | t }}
              @if (grade.gradedAt) {
                · {{ 'vpcr.autoGrade.gradedAt' | t }}: {{ grade.gradedAt | date: 'medium' }}
              }
            </p>
          </generic-callout>
        }
        @if (review.summary) {
          <generic-callout tone="info" [title]="'vpcr.submissionSummary' | t">
            {{ review.summary }}
          </generic-callout>
        }
        <h3>{{ 'vpcr.yourComments' | t }}</h3>
        @for (comment of review.comments; track comment.id ?? $index) {
          <app-vpcr-comment-card
            [severity]="comment.severity"
            [location]="commentLocation(comment)"
            [body]="comment.body ?? ''"
            [suggestedFix]="comment.suggestedFix"
          />
        } @empty {
          <p class="muted">{{ 'vpcr.noCommentsYet' | t }}</p>
        }
      </section>
    }
  `,
  styles: `
    .submission {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }
    .head,
    .actions {
      display: flex;
      align-items: center;
      gap: 0.75rem;
      flex-wrap: wrap;
    }
    .head {
      justify-content: space-between;
    }
    .muted {
      color: var(--text-secondary);
      font-size: var(--fs-small);
    }
    .grade-value {
      font-size: var(--fs-lead);
      font-weight: 600;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class VpcrTeacherSubmissionComponent {
  readonly attemptId = input.required<string>();

  private readonly service = inject(ReviewSubmissionService);
  private readonly i18n = inject(I18nPort);

  readonly submissionResource = this.service.teacherSubmission(() => this.attemptId());
  readonly submission = computed(() =>
    this.submissionResource.hasValue() ? this.submissionResource.value() : undefined,
  );
  readonly loading = computed(
    () => this.submissionResource.isLoading() && !this.submissionResource.hasValue(),
  );
  readonly error = computed(() => {
    const error = this.submissionResource.error();
    if (!error || httpStatusOf(error) === 404) return null;
    return httpStatusOf(error) === 403
      ? this.i18n.t('vpcr.errors.forbidden')
      : this.i18n.t('vpcr.errorLoadingMessage');
  });

  protected reload(): void {
    this.submissionResource.reload();
  }

  decisionLabel(decision: VpcrDecision | null): string {
    if (decision === 'APPROVE') return 'vpcr.decisionApprove';
    if (decision === 'REQUEST_CHANGES') return 'vpcr.decisionRequestChanges';
    if (decision === 'COMMENT_ONLY') return 'vpcr.decisionCommentOnly';
    return 'vpcr.decision';
  }

  gradeSourceLabel(source: string | null): string {
    return source === 'AUTOMATIC'
      ? 'vpcr.autoGrade.sourceAutomatic'
      : (source ?? 'vpcr.autoGrade.sourceAutomatic');
  }

  commentLocation(comment: VpcrReviewCommentResponse): string {
    return vpcrCommentLocation(this.i18n, comment);
  }
}
