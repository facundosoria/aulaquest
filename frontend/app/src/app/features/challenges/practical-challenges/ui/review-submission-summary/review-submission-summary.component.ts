import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { DatePipe } from '@angular/common';
import { GenericBadge, GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  VpcrDecision,
  VpcrReviewCommentResponse,
  VpcrReviewSubmissionResponse,
} from '../../data-access/review-challenge.models';
import { VpcrCommentCardComponent } from '../vpcr-comment-card/vpcr-comment-card.component';
import { vpcrCommentLocation } from '../vpcr-comment-location';

/** Read-only summary of a student's submitted virtual peer code review. */
@Component({
  selector: 'app-review-submission-summary',
  standalone: true,
  imports: [DatePipe, GenericBadge, GenericButton, GenericCallout, TPipe, VpcrCommentCardComponent],
  template: `
    <section class="page">
      <header class="page-header">
        <h1>{{ 'vpcr.submittedReview' | t }}</h1>
        <div class="actions">
          <generic-badge tone="success">{{ 'vpcr.submissionStatusSubmitted' | t }}</generic-badge>
          <generic-badge tone="primary">{{ decisionLabel(data().decision) | t }}</generic-badge>
        </div>
      </header>
      <div class="meta">
        @if (data().submittedAt) {
          <span>{{ 'vpcr.submittedAt' | t }}: {{ data().submittedAt | date: 'medium' }}</span>
        }
        <span>{{ 'vpcr.decision' | t }}: {{ decisionLabel(data().decision) | t }}</span>
      </div>
      @if (data().grade; as grade) {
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
      @if (data().summary) {
        <generic-callout tone="info" [title]="'vpcr.submissionSummary' | t">
          {{ data().summary }}
        </generic-callout>
      }
      <section class="section">
        <h2>{{ 'vpcr.yourComments' | t }}</h2>
        @for (comment of data().comments; track comment.id ?? $index) {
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
      <generic-button variant="secondary" size="sm" (click)="back.emit()">
        {{ 'vpcr.backToCourse' | t }}
      </generic-button>
    </section>
  `,
  styles: `
    .page {
      display: flex;
      flex-direction: column;
      gap: 1rem;
    }
    .page-header {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      align-items: flex-start;
    }
    .actions {
      display: flex;
      gap: 0.5rem;
      flex-wrap: wrap;
      margin-top: 0.25rem;
    }
    .meta {
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
      font-size: var(--fs-small);
      color: var(--text-secondary);
    }
    .section {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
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
export class ReviewSubmissionSummaryComponent {
  readonly submission = input.required<VpcrReviewSubmissionResponse>();
  readonly back = output<void>();

  private readonly i18n = inject(I18nPort);
  readonly data = computed(() => this.submission());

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
