import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericRadioGroup, GenericRadioOption } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { AnswerSubmission, FormQuestion } from '../../data-access/survey.models';

export interface ImportanceOption {
  code: string;
  labelKey: string;
}

export const IMPORTANCE_OPTIONS: ImportanceOption[] = [
  { code: 'MUY_IMPORTANTE', labelKey: 'surveys.scale.importance.muyImportante' },
  { code: 'IMPORTANTE', labelKey: 'surveys.scale.importance.importante' },
  { code: 'POCO_IMPORTANTE', labelKey: 'surveys.scale.importance.pocoImportante' },
  { code: 'SIN_IMPORTANCIA', labelKey: 'surveys.scale.importance.sinImportancia' },
  { code: 'NO_CONTESTA', labelKey: 'surveys.scale.importance.noDeseaContestar' },
];

/**
 * Option selector for Importance scale questions using GenericRadioGroup from the UI kit.
 */
@Component({
  selector: 'app-survey-importance-options',
  standalone: true,
  imports: [GenericRadioGroup],
  template: `
    <div class="importance-question" [class.is-answered]="isAnswered()">
      <generic-radio-group
        [name]="'importance_' + question().questionId"
        [label]="question().questionText"
        [required]="question().required"
        [options]="radioOptions()"
        [value]="selectedOption() ?? undefined"
        (valueChange)="onValueChange($event)"
      />
    </div>
  `,
  styleUrl: './survey-importance-options.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyImportanceOptionsComponent {
  private readonly i18n = inject(I18nPort);

  readonly question = input.required<FormQuestion>();
  readonly selectedOption = input<string | null>(null);

  readonly answerSelected = output<AnswerSubmission>();

  readonly options = IMPORTANCE_OPTIONS;

  readonly radioOptions = computed<GenericRadioOption[]>(() => {
    return this.options.map(opt => ({
      value: opt.code,
      label: this.i18n.t(opt.labelKey),
    }));
  });

  isAnswered(): boolean {
    return !!this.selectedOption();
  }

  onValueChange(val: string | undefined): void {
    if (val) {
      this.answerSelected.emit({
        questionId: this.question().questionId,
        selectedOption: val,
      });
    }
  }
}
