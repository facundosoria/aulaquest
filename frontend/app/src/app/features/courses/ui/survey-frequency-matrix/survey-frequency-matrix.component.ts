import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { AnswerSubmission, FormQuestion } from '../../data-access/survey.models';

export interface FrequencyOption {
  code: string;
  labelKey: string;
  shortLabel: string;
}

export const FREQUENCY_OPTIONS: FrequencyOption[] = [
  { code: 'SIEMPRE', labelKey: 'surveys.scale.frequency.siempre', shortLabel: 'S' },
  { code: 'MUCHAS_VECES', labelKey: 'surveys.scale.frequency.muchasVeces', shortLabel: 'MV' },
  { code: 'A_VECES', labelKey: 'surveys.scale.frequency.aVeces', shortLabel: 'AV' },
  { code: 'CASI_NUNCA', labelKey: 'surveys.scale.frequency.casiNunca', shortLabel: 'CN' },
  { code: 'NUNCA', labelKey: 'surveys.scale.frequency.nunca', shortLabel: 'N' },
  { code: 'NO_CONTESTA', labelKey: 'surveys.scale.frequency.noDeseaContestar', shortLabel: 'N/C' },
];

/**
 * Matrix layout for frequency questions (study habits, material usage) using GenericTable.
 */
@Component({
  selector: 'app-survey-frequency-matrix',
  standalone: true,
  imports: [GenericButton, GenericTable, GenericTableCell, TPipe],
  template: `
    <div
      class="matrix-wrapper"
      role="region"
      [attr.aria-label]="title() || ('surveys.frequency.label' | t)"
    >
      <generic-table
        [caption]="title() || ('surveys.frequency.label' | t)"
        [columns]="columns()"
        [rows]="tableRows()"
        [searchable]="false"
        [pageSize]="tableRows().length || 10"
        [emptyMessage]="'surveys.matrix.empty' | t"
      >
        <ng-template genericTableCell="prompt" let-row>
          <div class="cell-prompt">
            <span class="prompt-text">{{ row.prompt }}</span>
            @if (row.required) {
              <span class="required-star" aria-hidden="true">*</span>
            }
          </div>
        </ng-template>

        @for (opt of options; track opt.code) {
          <ng-template [genericTableCell]="opt.code" let-row>
            <div class="cell-option">
              <generic-button
                [variant]="isSelected(row.questionId, opt.code) ? 'primary' : 'ghost'"
                size="sm"
                [ariaLabel]="row.prompt + ': ' + (opt.labelKey | t)"
                [attr.aria-pressed]="isSelected(row.questionId, opt.code)"
                (click)="selectOption(row.questionId, opt.code)"
              >
                {{ opt.shortLabel }}
              </generic-button>
            </div>
          </ng-template>
        }
      </generic-table>
    </div>
  `,
  styleUrl: './survey-frequency-matrix.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyFrequencyMatrixComponent {
  private readonly i18n = inject(I18nPort);

  readonly title = input<string>('');
  readonly promptColumnLabel = input<string>('');
  readonly questions = input<FormQuestion[]>([]);
  readonly answers = input<Record<string, AnswerSubmission>>({});

  readonly answerSelected = output<AnswerSubmission>();

  readonly options = FREQUENCY_OPTIONS;

  readonly columns = computed<GenericTableColumn[]>(() => {
    const promptHeader = this.promptColumnLabel() || this.i18n.t('surveys.frequency.promptHeader');
    const cols: GenericTableColumn[] = [
      {
        key: 'prompt',
        header: promptHeader,
        align: 'left',
        width: '42%',
      },
    ];

    for (const opt of this.options) {
      cols.push({
        key: opt.code,
        header: this.i18n.t(opt.labelKey),
        align: 'center',
        width: '9.6%',
      });
    }

    return cols;
  });

  readonly tableRows = computed<GenericTableRow[]>(() => {
    return this.questions().map((q, idx) => ({
      questionId: q.questionId,
      prompt: `${idx + 1}. ${q.questionText}`,
      required: q.required,
      SIEMPRE: 'SIEMPRE',
      MUCHAS_VECES: 'MUCHAS_VECES',
      A_VECES: 'A_VECES',
      CASI_NUNCA: 'CASI_NUNCA',
      NUNCA: 'NUNCA',
      NO_CONTESTA: 'NO_CONTESTA',
    }));
  });

  isQuestionAnswered(questionId: string): boolean {
    const ans = this.answers()[questionId];
    return !!ans && !!ans.selectedOption;
  }

  isSelected(questionId: string, optionCode: string): boolean {
    const ans = this.answers()[questionId];
    return ans?.selectedOption === optionCode;
  }

  selectOption(questionId: string, optionCode: string): void {
    this.answerSelected.emit({
      questionId,
      selectedOption: optionCode,
    });
  }
}
