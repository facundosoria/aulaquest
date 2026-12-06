import { ChangeDetectionStrategy, Component, computed, effect, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';

import { EvidenceAttemptInfoService } from '../../data-access/evidence-attempt-info.service';
import {
  dimensionRows,
  readFailure,
  technicalState,
} from '../../../../practical-review/data-access/attempt-feedback.rules';
import { CommunityMarkdownComponent } from '../../../../../community/ui/community-markdown/community-markdown.component';
import { formatEvidenceTimestamp } from '../../evidence-timestamps';
import { DimensionBreakdownComponent } from '../../../../practical-review/ui/dimension-breakdown/dimension-breakdown.component';

/** Professor-authorized attempt reads; never opens a workspace or substitutes current files. */
@Component({
  selector: 'app-evidence-challenge-info',
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericSkeleton,
    TPipe,
    CommunityMarkdownComponent,
    DimensionBreakdownComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (summaryOnly()) {
      <section class="info-section" aria-labelledby="attempt-result-title">
        <h3 id="attempt-result-title">{{ 'evidencePanel.tabs.info.attemptResult' | t }}</h3>
        @if (attempt(); as data) {
          <strong>{{ data.challengeTitle }}</strong>
        }
        @if (correction.isLoading() || submission.isLoading()) {
          <generic-skeleton variant="text" [lines]="2" />
        } @else {
          @if (submissionData(); as data) {
            @if (data.submittedAt) {
              <p>
                {{ 'practicalReview.delivery.submittedAt' | t }}: {{ timestamp(data.submittedAt) }}
              </p>
            } @else {
              <p>{{ 'evidencePanel.tabs.info.notSubmitted' | t }}</p>
            }
          }
          @if (correctionData(); as data) {
            <p>{{ 'evidencePanel.tabs.info.status.' + correctionState() | t }}</p>
            <p>
              {{ 'evidencePanel.tabs.info.technicalQuality' | t }}:
              {{ data.quality ?? ('evidencePanel.tabs.info.pending' | t) }}
            </p>
          } @else {
            <p>{{ 'evidencePanel.tabs.info.summaryUnavailable' | t }}</p>
          }
          @if (correctionData()) {
            <p>{{ 'evidencePanel.tabs.info.gradeScope' | t }}</p>
          }
        }
      </section>
    } @else {
      <section
        class="info-section"
        aria-labelledby="challenge-statement-title"
        [attr.aria-busy]="context.isLoading()"
      >
        <h3 id="challenge-statement-title">{{ 'evidencePanel.tabs.info.requested' | t }}</h3>
        @if (context.isLoading()) {
          <generic-skeleton variant="text" [lines]="3" />
        } @else if (context.error()) {
          <generic-empty-state
            role="status"
            [title]="'evidencePanel.tabs.info.contextError' | t"
            [description]="'evidencePanel.tabs.info.contextErrorBody' | t"
          >
            <generic-button action variant="secondary" (click)="context.reload()">
              {{ 'common.actions.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if (attempt(); as data) {
          <strong>{{ data.challengeTitle }}</strong>
          @if (data.statementFrozen) {
            <p>{{ 'evidencePanel.tabs.info.statementScopeFrozen' | t }}</p>
          } @else {
            <p>{{ 'evidencePanel.tabs.info.statementScope' | t }}</p>
            @if (data.statementFrozen === false) {
              <generic-callout
                tone="warning"
                [title]="'evidencePanel.tabs.info.statementNotRecorded.title' | t"
              >
                {{ 'evidencePanel.tabs.info.statementNotRecorded.body' | t }}
              </generic-callout>
            }
          }
          @if (data.statement) {
            <generic-card padding="md">
              <!-- A long statement scrolls inside its card, so the delivery and the grade stay in reach. -->
              <div
                class="statement-scroll"
                role="region"
                tabindex="0"
                [attr.aria-label]="'evidencePanel.tabs.info.statementRegion' | t"
              >
                <app-community-markdown
                  class="statement"
                  [source]="data.statement"
                  [topHeadingLevel]="4"
                  [asDocument]="true"
                />
              </div>
            </generic-card>
          } @else {
            <p>{{ 'evidencePanel.tabs.info.noStatement' | t }}</p>
          }
        }
      </section>
      <section
        class="info-section"
        aria-labelledby="teacher-submission-title"
        [attr.aria-busy]="submission.isLoading()"
      >
        <h3 id="teacher-submission-title">{{ 'evidencePanel.tabs.info.delivered' | t }}</h3>
        <p>{{ 'evidencePanel.tabs.info.submissionScope' | t }}</p>
        @if (submission.isLoading()) {
          <generic-skeleton variant="text" [lines]="2" />
        } @else if (submission.error()) {
          <generic-empty-state
            role="status"
            [title]="
              (submissionFailure() === 'unavailable'
                ? 'evidencePanel.tabs.info.submissionError'
                : 'evidencePanel.tabs.info.loadFailed'
              ) | t
            "
            [description]="
              (submissionFailure() === 'unavailable'
                ? 'evidencePanel.tabs.info.submissionErrorBody'
                : 'evidencePanel.tabs.info.loadFailedBody'
              ) | t
            "
          >
            <generic-button action variant="secondary" (click)="submission.reload()">
              {{ 'common.actions.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if (submissionData(); as data) {
          @if (data.submittedAt) {
            <p>
              {{ 'practicalReview.delivery.submittedAt' | t }}: {{ timestamp(data.submittedAt) }}
            </p>
          } @else {
            <p>{{ 'evidencePanel.tabs.info.notSubmitted' | t }}</p>
          }
        }
        <!-- The code is reviewed in one place: the teacher review shows the changes like GitHub,
             with line comments and the grade. Embedded in that review, it is the Entrega tab. -->
        @if (!submission.isLoading() && !submission.error() && submissionData()?.filesAvailable) {
          @if (embedded()) {
            <p>{{ 'evidencePanel.tabs.info.reviewInTab' | t }}</p>
          } @else {
            <p>{{ 'evidencePanel.tabs.info.openReviewHint' | t }}</p>
            <div>
              <a
                genericButton
                variant="primary"
                size="sm"
                [routerLink]="['/challenges/practical', 'attempts', attemptId(), 'review']"
                [queryParams]="reviewQueryParams()"
              >
                {{ 'evidencePanel.tabs.info.openReview' | t }}
              </a>
            </div>
          }
        }
      </section>
      <section
        class="info-section"
        aria-labelledby="teacher-correction-title"
        [attr.aria-busy]="correction.isLoading()"
      >
        <h3 id="teacher-correction-title">{{ 'evidencePanel.tabs.info.correction' | t }}</h3>
        <p>{{ 'evidencePanel.tabs.info.gradeScope' | t }}</p>
        @if (correction.isLoading()) {
          <generic-skeleton variant="text" [lines]="3" />
        } @else if (correction.error()) {
          <generic-empty-state
            role="status"
            [title]="
              (correctionFailure() === 'unavailable'
                ? 'evidencePanel.tabs.info.correctionError'
                : 'evidencePanel.tabs.info.loadFailed'
              ) | t
            "
            [description]="
              (correctionFailure() === 'unavailable'
                ? 'evidencePanel.tabs.info.correctionErrorBody'
                : 'evidencePanel.tabs.info.loadFailedBody'
              ) | t
            "
          >
            <generic-button action variant="secondary" (click)="correction.reload()">
              {{ 'common.actions.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if (correctionData(); as data) {
          <p>{{ 'evidencePanel.tabs.info.status.' + correctionState() | t }}</p>
          <p>
            {{ 'evidencePanel.tabs.info.technicalQuality' | t }}:
            {{ data.quality ?? ('evidencePanel.tabs.info.pending' | t) }}
          </p>
          @if (dimensions().length) {
            <app-dimension-breakdown [rows]="dimensions()" [showWeightDetails]="false" />
          }
        }
      </section>
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--page-gap);
      min-width: 0;
    }
    .info-section {
      display: grid;
      gap: var(--space-3);
      min-width: 0;
      padding-block: var(--space-4);
      border-top: 1px solid var(--tpi-border);
    }
    h3 {
      margin: 0;
      font-family: var(--font-ui);
      font-size: var(--fs-h3);
    }
    p {
      margin: 0;
      max-width: 70ch;
      color: var(--tpi-text-secondary);
      overflow-wrap: anywhere;
    }
    .statement-scroll {
      max-height: min(60vh, 36rem);
      overflow-y: auto;
      overscroll-behavior: contain;
      padding-inline-end: var(--space-2);
    }
    .statement {
      display: block;
      min-width: 0;
      max-width: 80ch;
      color: var(--tpi-text);
    }
  `,
})
export class EvidenceChallengeInfoComponent {
  private readonly info = inject(EvidenceAttemptInfoService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  readonly attemptId = input.required<string>();
  readonly summaryOnly = input(false);
  /** Inside the teacher review the delivery is its own tab, so there is nothing to open. */
  readonly embedded = input(false);
  /** Context the teacher review needs to go back where the evidence page was opened from. */
  readonly reviewQueryParams = input<Readonly<Record<string, string | undefined>> | null>(null);
  readonly context = this.info.context;
  readonly attempt = computed(() =>
    this.context.hasValue() && this.context.value()?.id === this.attemptId()
      ? this.context.value()
      : null,
  );
  readonly correction = this.info.correction;
  readonly submission = this.info.submission;
  readonly correctionFailure = computed(() =>
    this.correction.error() ? readFailure(this.correction.error()) : null,
  );
  readonly submissionFailure = computed(() =>
    this.submission.error() ? readFailure(this.submission.error()) : null,
  );
  readonly correctionData = computed(() =>
    this.correction.hasValue() && this.correction.value()?.attemptId === this.attemptId()
      ? this.correction.value()
      : null,
  );
  readonly submissionData = computed(() =>
    this.submission.hasValue() && this.submission.value()?.attemptId === this.attemptId()
      ? this.submission.value()
      : null,
  );
  readonly correctionState = computed(() => {
    const data = this.correctionData();
    return data ? technicalState(data) : 'pending';
  });
  readonly dimensions = computed(() => {
    const data = this.correctionData();
    return data ? dimensionRows(data) : [];
  });
  timestamp(value: string | null | undefined): string {
    return formatEvidenceTimestamp(value, this.regionalFormat);
  }
  constructor() {
    effect(() => this.info.select(this.attemptId()));
  }
}
