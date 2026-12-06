import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericCard, GenericTable, GenericTableColumn, GenericTableRow } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { ContentSummary } from '../../data-access/content-catalog.models';
import { formatInScale, gradeScaleOf } from '../../data-access/grade-scale';

/** A row of the quiz table; keeps `contentId` for navigation, hidden from the columns. */
interface QuizRow extends GenericTableRow {
  contentId: string;
  mode: string;
  correction: string;
  totalPoints: string;
  gradeScale: string;
  itemCount: number;
  createdAt: string;
}

/**
 * Formats an ISO instant with the active system date-time settings.
 * @param iso the instant sent by the backend, always UTC
 * @param formatter regional formatter backed by SYS-02..04
 * @returns the formatted date, or the raw value when it cannot be parsed
 */
export const formatQuizDate = (
  iso: string,
  formatter: Pick<RegionalFormatService, 'dateTime'>,
): string => {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return formatter.dateTime(iso);
};

/**
 * Maps composed contents to table rows, with the total in the scale the
 * professor chose: 10,00 on a scale of 10, although it is stored on 100 (HU71).
 * @param i18n translation port, read in the active language
 * @param items the contents to show
 * @returns one row per content
 */
export const toQuizRows = (
  i18n: I18nPort,
  items: readonly ContentSummary[],
  formatter: Pick<RegionalFormatService, 'dateTime'>,
): QuizRow[] =>
  items.map(item => {
    const scale = gradeScaleOf(item.gradeScale);
    return {
      contentId: item.contentId,
      mode: i18n.t(`quizList.mode.${item.presentationMode ?? 'CLASSIC'}`),
      correction: i18n.has(`quizList.correction.${item.correction}`)
        ? i18n.t(`quizList.correction.${item.correction}`)
        : item.correction,
      totalPoints: formatInScale(item.totalPoints, scale, i18n.locale()),
      gradeScale: i18n.t('quizList.gradeScaleRange', { max: scale }),
      itemCount: item.itemCount,
      createdAt: formatQuizDate(item.createdAt, formatter),
    };
  });

/**
 * Table of "Mis cuestionarios". Presentational: it receives the contents
 * already loaded and emits which one was opened.
 */
@Component({
  selector: 'app-quiz-list-table',
  imports: [GenericCard, GenericTable, TPipe],
  template: `
    <generic-card padding="none">
      <generic-table
        [caption]="'quizList.caption' | t"
        [columns]="columns()"
        [rows]="rows()"
        [searchable]="false"
        [(pageSize)]="pageSize"
        [pageSizeOptions]="pageSizeOptions"
        allowCustomPageSize
        [emptyMessage]="'quizList.empty' | t"
        (rowClick)="onRowClick($event)"
      />
    </generic-card>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizListTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** Contents to show. */
  readonly items = input.required<readonly ContentSummary[]>();

  /** Emits the `contentId` of the row the professor opened. */
  readonly openContent = output<string>();

  /** Columns of the quiz table. */
  readonly columns = computed((): GenericTableColumn[] => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`quizList.${key}`);
    return [
      { key: 'mode', header: header('columnMode'), sortable: true, width: '110px' },
      { key: 'correction', header: header('columnCorrection'), sortable: true, width: '140px' },
      {
        key: 'totalPoints',
        header: header('columnPoints'),
        sortable: true,
        align: 'right',
        width: '100px',
      },
      { key: 'gradeScale', header: header('columnScale'), sortable: true, width: '100px' },
      {
        key: 'itemCount',
        header: header('columnQuestions'),
        sortable: true,
        align: 'right',
        width: '110px',
      },
      { key: 'createdAt', header: header('columnCreated'), sortable: true, width: '180px' },
    ];
  });

  /** Contents flattened into table rows. */
  readonly rows = computed(() => {
    this.i18n.lang();
    return toQuizRows(this.i18n, this.items(), this.regionalFormat);
  });

  /**
   * Forwards the clicked row's content id.
   * @param row the row the professor clicked
   */
  onRowClick(row: GenericTableRow): void {
    this.openContent.emit((row as QuizRow).contentId);
  }
}
