import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { RetestBatch, phaseOf, progressOf } from '../../data-access/challenge-retest.models';

/**
 * Every batch the challenge already had, so the professor can go back to one or ask for another without losing
 * the open one.
 *
 * Presentational: it lists the headers the backend returns (state, request time and reason) and reports the
 * batch the professor wants to open. The page owns the navigation and the reads.
 */
@Component({
  selector: 'tpi-retest-batches',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericButton, GenericTable, GenericTableCell, TPipe],
  template: `
    <generic-table
      [columns]="columns()"
      [rows]="rows()"
      rowKey="id"
      [(pageSize)]="pageSize"
      [pageSizeOptions]="pageSizeOptions"
      allowCustomPageSize
      [caption]="'challengeRetest.batches.caption' | t"
      [emptyMessage]="'challengeRetest.batches.caption' | t"
    >
      <ng-template genericTableCell="status" let-row>
        <generic-badge [tone]="row['tone']">{{ row['statusText'] }}</generic-badge>
      </ng-template>
      <ng-template genericTableCell="action" let-row>
        @if (row['current']) {
          <span>{{ 'challengeRetest.batches.current' | t }}</span>
        } @else {
          <generic-button
            variant="quiet"
            size="sm"
            [ariaLabel]="'challengeRetest.batches.openOne' | t: { date: row['requestedAt'] }"
            (click)="open.emit(row['id'] + '')"
          >
            {{ 'challengeRetest.batches.column.open' | t }}
          </generic-button>
        }
      </ng-template>
    </generic-table>
  `,
})
export class RetestBatchesComponent {
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** The batches of the challenge, newest first. */
  readonly batches = input.required<readonly RetestBatch[]>();

  /** The batch the page is showing, if any, read with its summary: its row tells where it stands now. */
  readonly currentBatch = input<RetestBatch | null>(null);

  /** The professor wants to open one of the batches. */
  readonly open = output<string>();

  /** The columns of the table, with their translated headers. */
  protected readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'status', header: this.i18n.t('challengeRetest.batches.column.status') },
    {
      key: 'requestedAt',
      header: this.i18n.t('challengeRetest.batches.column.requestedAt'),
      sortable: true,
    },
    { key: 'reason', header: this.i18n.t('challengeRetest.batches.column.reason') },
    { key: 'action', header: this.i18n.t('challengeRetest.batches.column.open') },
  ]);

  /** One row per batch: plain values only, the cells that need markup are templates. */
  protected readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const current = this.currentBatch();
    return this.batches().map(header => {
      const isCurrent = header.batchId === current?.batchId;
      const batch = isCurrent && current !== null ? current : header;
      const requestedAt = this.format.dateTime(batch.requestedAt);
      return {
        id: batch.batchId,
        statusText: this.statusText(batch, isCurrent),
        tone: batch.confirmedAt == null ? 'gold' : 'success',
        requestedAt,
        reason: batch.reason,
        current: isCurrent,
      };
    });
  });

  /**
   * Where a batch stands in words: the phase of the one on screen, which was read with its summary, and open or
   * confirmed for the others, whose header is all the list carries.
   * @param batch the batch
   * @param withSummary whether the batch was read with its summary
   * @returns the translated status
   */
  private statusText(batch: RetestBatch, withSummary: boolean): string {
    if (batch.confirmedAt != null) {
      return this.i18n.t('challengeRetest.batches.status.confirmed');
    }
    if (!withSummary || batch.summary == null) {
      return this.i18n.t('challengeRetest.batches.status.open');
    }
    const phase = phaseOf(batch);
    if (phase === 'RUNNING') {
      const { done, total } = progressOf(batch);
      return this.i18n.t('challengeRetest.batches.status.running', { done, total });
    }
    return this.i18n.t(`challengeRetest.batch.phase.${phase}.label`);
  }
}
