import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericEmptyState,
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
  GenericTablePaginationLabels,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { AuctionBidHistoryItem, AuctionBidStatus } from '../../data-access/auction-manage.models';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { parseMarketDateTime } from '../../data-access/offer-publication';

const STATUS_KEYS: Record<AuctionBidStatus, string> = {
  WINNING: 'marketplace.professor.auctions.bids.status.WINNING',
  ACTIVE: 'marketplace.professor.auctions.bids.status.ACTIVE',
  REPLACED: 'marketplace.professor.auctions.bids.status.REPLACED',
  WITHDRAWN: 'marketplace.professor.auctions.bids.status.WITHDRAWN',
};

/**
 * Bids of one auction for the professor: who bid, how much and when, newest first as the
 * backend sends them. Presentational: the page loads the bids.
 */
@Component({
  selector: 'app-auction-bids-table',
  imports: [GenericEmptyState, GenericTable, TPipe],
  template: `
    @if (bids().length === 0) {
      <generic-empty-state [title]="'marketplace.professor.auctions.bids.empty' | t" />
    } @else {
      <div
        class="table-scroll"
        role="region"
        tabindex="0"
        [attr.aria-label]="'marketplace.professor.auctions.bids.title' | t"
      >
        <generic-table
          [caption]="'marketplace.professor.auctions.bids.title' | t"
          [columns]="columns()"
          [rows]="rows()"
          [(pageSize)]="pageSize"
          [pageSizeOptions]="pageSizeOptions"
          allowCustomPageSize
          [paginationLabels]="paginationLabels()"
          [searchable]="false"
          [rowTone]="rowTone()"
          [rowToneLabels]="rowToneLabels()"
        />
      </div>
    }
  `,
  styleUrl: './auction-bids-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionBidsTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly bids = input<readonly AuctionBidHistoryItem[]>([]);
  /** Ids of the bids that just arrived in a background read: their rows carry the accent tone. */
  readonly newBidIds = input<ReadonlySet<string>>(new Set());

  /**
   * A new bid is marked by the kit: a bar, a tint and a hidden "new bid" at the start of the row.
   * TODO(ui-kit#546): replace the fixed row tone with GenericTable transient row highlights.
   */
  protected readonly rowTone = computed(() => {
    const ids = this.newBidIds();
    return (row: GenericTableRow): 'primary' | null =>
      ids.has(String(row['bidId'])) ? 'primary' : null;
  });

  protected readonly rowToneLabels = computed(() => {
    this.i18n.lang();
    return { primary: this.i18n.t('marketplace.professor.auctions.bids.newBid') };
  });

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  protected readonly paginationLabels = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`common.pagination.${key}`);
    return {
      noun: this.i18n.t('marketplace.professor.auctions.bids.title'),
      showingLabel: t('showing'),
      ofLabel: t('of'),
      pageSizeLabel: t('pageSize'),
      navLabel: t('nav'),
      previousLabel: t('previous'),
      nextLabel: t('next'),
      pageLabel: t('page'),
    };
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`marketplace.professor.auctions.bids.${key}`);
    return [
      { key: 'student', header: t('student') },
      { key: 'amount', header: t('amount'), align: 'right' },
      { key: 'placedAt', header: t('placedAt') },
      { key: 'status', header: t('statusHeader'), priority: 'secondary' },
    ];
  });

  protected readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.bids().map(bid => ({
      // Not a column: the key of the row for its tone.
      bidId: String(bid.bidId),
      // An empty name reads as text too, never as the raw student UUID.
      student: bid.displayName?.trim()
        ? bid.displayName.trim()
        : this.i18n.t('marketplace.goals.manage.detail.unnamedStudent'),
      amount: `${formatCoinAmount(this.i18n, bid.amount)} ${this.i18n.t('marketplace.goals.manage.units.coins')}`,
      // The backend sends the time in UTC without an offset: read as local it lands 3 h late.
      placedAt: this.format.dateTime(parseMarketDateTime(bid.placedAt)),
      // A status newer than this client still reads as text, never as a raw enum.
      status: this.i18n.t(
        STATUS_KEYS[bid.status] ?? 'marketplace.professor.auctions.bids.status.UNKNOWN',
      ),
    }));
  });
}
