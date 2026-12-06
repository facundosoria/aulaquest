import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { ButtonVariant, GenericBadge, GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { AnswerSubmission, FormQuestion } from '../../data-access/survey.models';

export interface NpsOption {
  value: string;
  label: string;
}

/**
 * Net Promoter Score (NPS) 1 to 10 rating component.
 * Uses official GenericButtonStyle primitives from @2026-p4-fe/ui arranged in an accessible,
 * responsive 10-column rating scale that spans the full width of the container.
 */
@Component({
  selector: 'app-survey-nps',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, TPipe],
  template: `
    <div class="nps-box" [class.is-answered]="isAnswered()">
      <header class="nps-header">
        <div class="header-left">
          <span class="prompt-text">{{ question().questionText }}</span>
          @if (question().required) {
            <span class="required-star" aria-hidden="true">*</span>
          }
        </div>

        @if (selectedValue(); as score) {
          <generic-badge [tone]="scoreBadgeTone()">{{ score }} / 10</generic-badge>
        }
      </header>

      <div class="nps-scale" role="radiogroup" [attr.aria-label]="question().questionText">
        @for (opt of scoreOptions; track opt.value) {
          <button
            genericButton
            type="button"
            role="radio"
            class="nps-score-btn"
            [class.is-selected]="selectedScoreString() === opt.value"
            [attr.aria-checked]="selectedScoreString() === opt.value"
            [attr.aria-label]="opt.value"
            [variant]="
              selectedScoreString() === opt.value ? scoreButtonVariant(opt.value) : 'secondary'
            "
            size="md"
            (click)="onScoreChanged(opt.value)"
          >
            {{ opt.label }}
          </button>
        }
      </div>

      <footer class="nps-legend">
        <span class="legend-detractor">1 • {{ 'surveys.nps.notLikely' | t }}</span>
        <span class="legend-promoter">10 • {{ 'surveys.nps.veryLikely' | t }}</span>
      </footer>
    </div>
  `,
  styleUrl: './survey-nps.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyNpsComponent {
  readonly question = input.required<FormQuestion>();
  readonly selectedValue = input<number | null>(null);

  readonly answerSelected = output<AnswerSubmission>();

  readonly scoreOptions: readonly NpsOption[] = [
    { value: '1', label: '1' },
    { value: '2', label: '2' },
    { value: '3', label: '3' },
    { value: '4', label: '4' },
    { value: '5', label: '5' },
    { value: '6', label: '6' },
    { value: '7', label: '7' },
    { value: '8', label: '8' },
    { value: '9', label: '9' },
    { value: '10', label: '10' },
  ];

  readonly selectedScoreString = computed(() => {
    const val = this.selectedValue();
    return val !== null && val !== undefined ? String(val) : '';
  });

  isAnswered(): boolean {
    return this.selectedValue() !== null && this.selectedValue() !== undefined;
  }

  scoreBadgeTone(): 'danger' | 'primary' | 'success' {
    const score = this.selectedValue();
    if (score === null || score === undefined) {
      return 'primary';
    }
    if (score <= 6) {
      return 'danger';
    }
    if (score <= 8) {
      return 'primary';
    }
    return 'success';
  }

  scoreButtonVariant(val: string): ButtonVariant {
    const score = parseInt(val, 10);
    if (score <= 6) {
      return 'danger';
    }
    if (score <= 8) {
      return 'primary';
    }
    return 'success';
  }

  onScoreChanged(val: string): void {
    const num = parseInt(val, 10);
    if (!isNaN(num)) {
      this.answerSelected.emit({
        questionId: this.question().questionId,
        numericValue: num,
      });
    }
  }
}
