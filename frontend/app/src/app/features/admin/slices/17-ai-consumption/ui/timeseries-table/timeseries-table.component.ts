import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericTable, GenericTableColumn, GenericTableRow } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';

/** One period of the table, every figure already formatted and translated. */
export interface TimeseriesTableRow {
  /** Stable identity of the period (its start date). */
  readonly key: string;
  /** Period label, without the state suffix: the state has its own column. */
  readonly period: string;
  /** State of the period in words: "Cerrado", "Parcial", "Recortado" or "Por venir". */
  readonly status: string;
  /** Exact cost, with every decimal the server sends. */
  readonly cost: string;
  readonly calls: string;
  /** Cost per call, or "—" for a period without calls. */
  readonly average: string;
  readonly tokensIn: string;
  readonly tokensOut: string;
}

/** Prefix of the translation keys of the column headers. */
const COLUMN_KEYS = 'admin.aiConsumption.timeseries.table.columns';

/**
 * Same periods as the chart, as a data table: the text alternative of the bars (WCAG 1.1.1, 1.3.1).
 * A screen reader moves through it cell by cell with every header read, and a sighted admin can
 * compare the exact figures of every period at once instead of opening them one by one. It shows the
 * page of periods the page hands it, so the pager under it is the one of the chart; with at most one
 * page of rows, `generic-table` draws no pager of its own.
 */
@Component({
  selector: 'app-timeseries-table',
  standalone: true,
  imports: [GenericTable],
  template: `
    <generic-table
      [columns]="columns()"
      [rows]="tableRows()"
      [caption]="caption()"
      [searchable]="false"
      [striped]="true"
      [pageSize]="pageSize()"
    />
  `,
  styleUrl: './timeseries-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TimeseriesTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Periods of the page on screen, in the order the server sent them. */
  readonly rows = input.required<readonly TimeseriesTableRow[]>();

  /** Accessible name of the table, e.g. "Costo por semana. Períodos 1 a 8 de 12". */
  readonly caption = input('');

  /** Every row fits in one page of the kit table, so it never paginates on its own. */
  protected readonly pageSize = computed(() => Math.max(1, this.rows().length));

  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.rows().map(row => ({ ...row })),
  );

  /** Each column with its translated header; the figures align right. */
  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'period', header: this.t('period') },
      { key: 'cost', header: this.t('cost'), align: 'right' },
      { key: 'calls', header: this.t('calls'), align: 'right' },
      { key: 'average', header: this.t('average'), align: 'right' },
      { key: 'tokensIn', header: this.t('tokensIn'), align: 'right' },
      { key: 'tokensOut', header: this.t('tokensOut'), align: 'right' },
      { key: 'status', header: this.t('status') },
    ];
  });

  private t(key: string): string {
    return this.i18n.t(`${COLUMN_KEYS}.${key}`);
  }
}
