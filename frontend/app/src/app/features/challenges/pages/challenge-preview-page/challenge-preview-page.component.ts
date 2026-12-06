import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, UrlTree } from '@angular/router';

import {
  GenericBadge,
  GenericCallout,
  GenericCard,
  GenericDataList,
  GenericPageLoading,
  GenericSubtitle,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { RegionalFormatService } from '../../../../core/format';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  RoadmapReturnContext,
  roadmapReturnTarget,
} from '../../data-access/roadmap-return-context';
import { ChallengesService } from '../../data-access/challenges.service';
import {
  type GradeScale,
  gradeScaleOf,
} from '../../theoretical-challenges/data-access/grade-scale';
import {
  isTheoryItemType,
  type TheoryItemType,
} from '../../theoretical-challenges/data-access/theory-bank.models';
import { TheoryQuestionViewComponent } from '../../theoretical-challenges/ui/theory-question-view/theory-question-view.component';
import type { ChallengePreview } from '../../types/challenge-preview';

/**
 * Read-only preview of a challenge for teaching and management staff (issue #302).
 *
 * <p>It renders the statement, the current version metadata and, for theoretical challenges,
 * the questions as the student will see them. There is deliberately no start action: the
 * preview endpoint never opens an attempt nor consumes lives, coins or items.
 */
@Component({
  selector: 'app-challenge-preview-page',
  providers: [RoadmapReturnContext],
  imports: [
    ErrorStateComponent,
    GenericBadge,
    GenericCallout,
    GenericCard,
    GenericDataList,
    GenericPageLoading,
    GenericSubtitle,
    GenericTitle,
    PageComponent,
    TPipe,
    TheoryQuestionViewComponent,
  ],
  template: `
    <app-page
      [title]="'challengePreview.title' | t"
      [subtitle]="'challengePreview.subtitle' | t"
      [backLink]="backLink()"
      [backLabel]="backLabelKey() | t"
    >
      <section class="preview-page">
        <generic-page-loading
          [title]="'challengePreview.loading' | t"
          [loading]="preview.isLoading()"
        />

        @if (preview.isLoading()) {
          <!-- The page loading above covers the first load. -->
        } @else if (preview.error()) {
          <app-error-state
            [title]="'challengePreview.errorTitle' | t"
            [description]="'challengePreview.errorDescription' | t"
            [retryLabel]="'challengePreview.retry' | t"
            (retry)="preview.reload()"
          />
        } @else if (preview.value(); as p) {
          <generic-card padding="md">
            <div class="preview-heading">
              <div>
                <generic-title [level]="2">{{ p.title }}</generic-title>
                <p class="preview-description">
                  {{ p.description || ('challengePreview.noDescription' | t) }}
                </p>
              </div>
              <div class="preview-badges">
                <generic-badge tone="primary">{{ typeLabel(p.type) }}</generic-badge>
                <generic-badge tone="neutral">{{ difficultyLabel(p.difficulty) }}</generic-badge>
                <generic-badge tone="gold">{{ statusLabel(p.status) }}</generic-badge>
              </div>
            </div>

            <generic-data-list [items]="facts(p)" [columns]="3" />

            <generic-callout tone="info" density="compact" class="preview-note">
              {{ 'challengePreview.noAttempt' | t }}
            </generic-callout>
          </generic-card>

          @if (p.type === 'THEORETICAL' && p.theoreticalContent; as theoretical) {
            <section class="questions" aria-labelledby="challenge-preview-questions">
              <div>
                <generic-title id="challenge-preview-questions" [level]="2">
                  {{ 'challengePreview.theoreticalTitle' | t }}
                </generic-title>
                <generic-subtitle>
                  {{ 'challengePreview.questionsCount' | t: { n: theoretical.questions.length } }}
                </generic-subtitle>
              </div>

              @if (theoretical.questions.length === 0) {
                <generic-callout tone="info" density="compact">
                  {{ 'challengePreview.noQuestions' | t }}
                </generic-callout>
              } @else {
                <div class="question-list">
                  @for (question of theoretical.questions; track question.order) {
                    <app-theory-question-view
                      [statement]="question.statement"
                      [type]="questionType(question.type)"
                      [payload]="question.payload"
                      [points]="question.points"
                      [gradeScale]="gradeScaleOf(theoretical.gradeScale)"
                    />
                  }
                </div>
              }
            </section>
          } @else if (p.type === 'PRACTICAL') {
            <generic-callout tone="info" [title]="'challengePreview.practicalTitle' | t">
              <p>{{ 'challengePreview.practicalBody' | t }}</p>
            </generic-callout>
          }
        }
      </section>
    </app-page>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .preview-page {
        display: grid;
        gap: var(--page-gap);
        max-width: 72rem;
        margin-inline: auto;
      }

      .preview-header,
      .preview-heading {
        display: flex;
        align-items: flex-start;
        justify-content: space-between;
        gap: var(--space-4);
        flex-wrap: wrap;
      }

      .preview-description {
        margin: var(--space-2) 0 0;
        color: var(--tpi-text-secondary);
        white-space: pre-line;
      }

      .preview-badges {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
      }

      .preview-note {
        margin-top: var(--space-4);
      }

      .questions {
        display: grid;
        gap: var(--space-3);
      }

      .question-list {
        display: grid;
        gap: var(--space-3);
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengePreviewPageComponent {
  /** Challenge id bound from the `:challengeId` route segment. */
  readonly challengeId = input.required<string>();

  private readonly challenges = inject(ChallengesService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly returnContext = inject(RoadmapReturnContext);
  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  constructor() {
    inject(BreadcrumbService).bindParentCrumb(() => this.returnContext.parents());
  }

  readonly preview = this.challenges.getChallengePreviewResource(() => this.challengeId());

  /**
   * The view that opened the preview: the world or the course page it came from. Both are accepted
   * (the list sends its own address), and the courses are the fallback when it named neither.
   */
  private readonly backOrigin = computed(() =>
    roadmapReturnTarget(this.router, this.router.url, this.query().get('returnUrl')),
  );

  /** The origin as a tree: a serialized string would have its query escaped by `routerLink`. */
  protected readonly backLink = computed<UrlTree | string>(
    () => this.backOrigin()?.tree ?? '/courses',
  );

  protected readonly backLabelKey = computed(() => {
    switch (this.backOrigin()?.kind) {
      case 'world':
        return 'challengePreview.backToRoadmap';
      case 'course':
        return 'challengePreview.backToCourse';
      default:
        return 'challengePreview.back';
    }
  });

  protected typeLabel(type: ChallengePreview['type']): string {
    return this.i18n.t(`challengePreview.type.${type}`);
  }

  protected difficultyLabel(difficulty: ChallengePreview['difficulty']): string {
    return this.i18n.t(`challengePreview.difficulty.${difficulty}`);
  }

  protected statusLabel(status: ChallengePreview['status']): string {
    return this.i18n.t(`challengePreview.status.${status}`);
  }

  protected gradeScaleOf(scale: number): GradeScale {
    return gradeScaleOf(scale);
  }

  protected questionType(type: string): TheoryItemType {
    return isTheoryItemType(type) ? type : 'OPEN_ANSWER';
  }

  private dateTime(value: string): string {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return value;
    return this.regionalFormat.dateTime(value);
  }

  protected facts(p: ChallengePreview): { label: string; value: string | number }[] {
    const no = this.i18n.t('challengePreview.no');
    const yes = this.i18n.t('challengePreview.yes');
    return [
      { label: this.i18n.t('challengePreview.fields.version'), value: p.currentVersion },
      {
        label: this.i18n.t('challengePreview.fields.mandatory'),
        value: p.mandatory ? yes : no,
      },
      { label: this.i18n.t('challengePreview.fields.retries'), value: p.retries },
      {
        label: this.i18n.t('challengePreview.fields.threshold'),
        value: p.approvalThreshold,
      },
      {
        label: this.i18n.t('challengePreview.fields.material'),
        value: p.contentReference ?? this.i18n.t('challengePreview.noMaterial'),
      },
      {
        label: this.i18n.t('challengePreview.fields.dueDate'),
        value: p.dueDate ? this.dateTime(p.dueDate) : this.i18n.t('challengePreview.noDueDate'),
      },
    ];
  }
}
