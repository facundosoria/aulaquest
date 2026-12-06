import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericCallout, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Institutional UTN FRC header banner displayed at the top of the evaluation survey.
 * Provides context on the subject, cohort, and anonymity guarantee.
 */
@Component({
  selector: 'app-survey-header',
  standalone: true,
  imports: [GenericCallout, GenericTitle, TPipe],
  template: `
    <header class="survey-header">
      <div class="institution-branding">
        <span class="institution-name">{{ 'surveys.header.institution' | t }}</span>
        <span class="institution-faculty">{{ 'surveys.header.faculty' | t }}</span>
      </div>

      <div class="survey-titles">
        <generic-title [level]="1" class="survey-main-title">
          {{ effectiveTitle() || ('surveys.header.defaultTitle' | t) }}
        </generic-title>
        <div class="survey-meta">
          <span class="meta-item">
            <span class="meta-label">{{ 'surveys.header.subject' | t }}:</span>
            <span class="meta-value">{{ subjectName() }}</span>
          </span>
        </div>
      </div>

      <generic-callout tone="info" [title]="'surveys.header.anonymityTitle' | t">
        <p>{{ 'surveys.header.anonymityText' | t }}</p>
      </generic-callout>
    </header>
  `,
  styleUrl: './survey-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyHeaderComponent {
  readonly surveyTitle = input<string>('');
  readonly title = input<string>('');
  readonly subjectName = input<string>('');

  readonly effectiveTitle = computed(() => this.surveyTitle() || this.title());
}
