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

export interface MatrixOption {
  code: string;
  labelKey: string;
  shortLabel: string;
}

export const UTN_STANDARD_OPTIONS: MatrixOption[] = [
  { code: 'EXCELENTE', labelKey: 'surveys.scale.utn.excelente', shortLabel: 'E' },
  { code: 'MUY_BUENO', labelKey: 'surveys.scale.utn.muyBueno', shortLabel: 'MB' },
  { code: 'BUENO', labelKey: 'surveys.scale.utn.bueno', shortLabel: 'B' },
  { code: 'REGULAR', labelKey: 'surveys.scale.utn.regular', shortLabel: 'R' },
  { code: 'MALO', labelKey: 'surveys.scale.utn.malo', shortLabel: 'M' },
  { code: 'NO_CONTESTA', labelKey: 'surveys.scale.utn.noContesta', shortLabel: 'N/C' },
];

/**
 * Matrix layout for evaluating criteria against standard Likert scale options.
 * Composes the institutional GenericTable for accessible table semantics.
 */
@Component({
  selector: 'app-survey-matrix',
  standalone: true,
  imports: [GenericButton, GenericTable, GenericTableCell, TPipe],
  template: `
    <div
      class="matrix-wrapper"
      role="region"
      [attr.aria-label]="title() || ('surveys.matrix.label' | t)"
    >
      <generic-table
        [caption]="title() || ('surveys.matrix.label' | t)"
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
  styleUrl: './survey-matrix.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyMatrixComponent {
  private readonly i18n = inject(I18nPort);

  readonly title = input<string>('');
  readonly promptColumnLabel = input<string>('');
  readonly questions = input<FormQuestion[]>([]);
  readonly targetProfessorId = input<string | null>(null);
  readonly answers = input<Record<string, AnswerSubmission>>({});

  readonly answerSelected = output<AnswerSubmission>();

  readonly options = UTN_STANDARD_OPTIONS;

  readonly columns = computed<GenericTableColumn[]>(() => {
    const promptHeader = this.promptColumnLabel() || this.i18n.t('surveys.matrix.promptHeader');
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
      EXCELENTE: 'EXCELENTE',
      MUY_BUENO: 'MUY_BUENO',
      BUENO: 'BUENO',
      REGULAR: 'REGULAR',
      MALO: 'MALO',
      NO_CONTESTA: 'NO_CONTESTA',
    }));
  });

  private answerKey(questionId: string): string {
    const profId = this.targetProfessorId();
    return profId ? `${questionId}_${profId}` : questionId;
  }

  isQuestionAnswered(questionId: string): boolean {
    const key = this.answerKey(questionId);
    const ans = this.answers()[key];
    return !!ans && !!ans.selectedOption;
  }

  isSelected(questionId: string, optionCode: string): boolean {
    const key = this.answerKey(questionId);
    const ans = this.answers()[key];
    return ans?.selectedOption === optionCode;
  }

  selectOption(questionId: string, optionCode: string): void {
    this.answerSelected.emit({
      questionId,
      targetProfessorId: this.targetProfessorId(),
      selectedOption: optionCode,
    });
  }
}
