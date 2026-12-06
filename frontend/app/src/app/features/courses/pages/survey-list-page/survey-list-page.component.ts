import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  untracked,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericButtonStyle,
  GenericCard,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { userErrorMessage } from '../../data-access/http-error.utils';
import { PendingSurvey } from '../../data-access/survey.models';
import { SurveysService } from '../../data-access/surveys.service';

/**
 * Lists pending academic evaluation surveys for the student.
 * If only one survey is pending, automatically forwards to it.
 */
@Component({
  selector: 'app-survey-list-page',
  standalone: true,
  imports: [
    RouterLink,
    ErrorStateComponent,
    GenericButtonStyle,
    GenericCard,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    TPipe,
  ],
  template: `
    <section class="surveys-list-page">
      <header class="page-header">
        <generic-title [level]="1">{{ 'surveys.list.title' | t }}</generic-title>
        <p class="page-subtitle">{{ 'surveys.list.subtitle' | t }}</p>
      </header>

      @if (loading()) {
        <div class="surveys-grid" aria-busy="true">
          <generic-skeleton variant="card" />
          <generic-skeleton variant="card" />
        </div>
      } @else if (error()) {
        <app-error-state
          [title]="'surveys.list.errorTitle' | t"
          [description]="error() ?? ''"
          [retryLabel]="'surveys.list.retry' | t"
          (retry)="loadPendingSurveys()"
        />
      } @else if (pendingSurveys().length === 0) {
        <generic-empty-state
          [title]="'surveys.list.emptyTitle' | t"
          [description]="'surveys.list.emptyDescription' | t"
        />
      } @else {
        <div class="surveys-grid">
          @for (survey of pendingSurveys(); track survey.surveyId) {
            <generic-card class="survey-card">
              <div class="card-content">
                <div class="card-titles">
                  <span class="subject-badge">{{ survey.subjectName }}</span>
                  <generic-title [level]="3" class="survey-card-title">
                    {{ survey.title }}
                  </generic-title>
                  @if (survey.description) {
                    <p class="survey-card-desc">{{ survey.description }}</p>
                  }
                </div>

                <div class="card-actions">
                  <a
                    genericButton
                    variant="primary"
                    [routerLink]="['/courses', survey.cohortId, 'survey']"
                  >
                    {{ 'surveys.list.startSurvey' | t }}
                  </a>
                </div>
              </div>
            </generic-card>
          }
        </div>
      }
    </section>
  `,
  styleUrl: './survey-list-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyListPageComponent {
  private readonly surveysService = inject(SurveysService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  /** Pending surveys of the student, read when the page opens. */
  private readonly pending = this.surveysService.pendingSurveysResource();

  readonly loading = computed(() => this.pending.isLoading());
  readonly error = computed(() => {
    this.i18n.lang();
    const failure: unknown = this.pending.error();
    return failure
      ? userErrorMessage(failure, this.i18n, this.i18n.t('surveys.list.loadError'))
      : null;
  });
  readonly pendingSurveys = computed<PendingSurvey[]>(() =>
    this.pending.hasValue() ? (this.pending.value() ?? []) : [],
  );

  constructor() {
    // Each answer is kept for the guard and, with a single survey, opens it.
    effect(() => {
      if (!this.pending.hasValue()) return;
      const surveys = this.pending.value() ?? [];
      untracked(() => {
        this.surveysService.keepPendingSurveys(surveys);
        // A single pending survey replaces the list in the history: otherwise Back returns here
        // and the page forwards again.
        if (surveys.length === 1) {
          void this.router.navigate(['/courses', surveys[0].cohortId, 'survey'], {
            replaceUrl: true,
          });
        }
      });
    });
  }

  /** Reads the pending surveys again, from the retry button. */
  loadPendingSurveys(): void {
    this.pending.reload();
  }
}
