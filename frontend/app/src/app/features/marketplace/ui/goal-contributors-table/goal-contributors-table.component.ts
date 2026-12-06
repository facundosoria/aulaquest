import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';

import {
  GenericCallout,
  GenericEmptyState,
  GenericTabItem,
  GenericTabs,
  GenericTable,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import {
  GoalContributionMode,
  GoalContributionStatus,
  GoalContributor,
  GoalNonContributor,
} from '../../data-access/course-goals-manage.models';

/** Dictionary key of every contribution status tpi-market can return. */
const CONTRIBUTION_STATUS_KEYS: Record<GoalContributionStatus, string> = {
  HOLD_REQUESTED: 'marketplace.goals.manage.detail.contributionStatus.HOLD_REQUESTED',
  HELD: 'marketplace.goals.manage.detail.contributionStatus.HELD',
  INCREASE_REQUESTED: 'marketplace.goals.manage.detail.contributionStatus.INCREASE_REQUESTED',
  REJECTED: 'marketplace.goals.manage.detail.contributionStatus.REJECTED',
  CHARGED: 'marketplace.goals.manage.detail.contributionStatus.CHARGED',
  RELEASED: 'marketplace.goals.manage.detail.contributionStatus.RELEASED',
};

/**
 * Presentational component displaying student contributors and non-contributors (US-9478, US-9480).
 */
@Component({
  selector: 'app-goal-contributors-table',
  standalone: true,
  imports: [GenericCallout, GenericEmptyState, GenericTabs, GenericTable, TPipe],
  template: `
    <section class="contributors-section">
      <generic-tabs [tabs]="tabs()" [(activeId)]="activeTab" />

      @if (activeTab() === 'contributors') {
        @if (contributors().length === 0) {
          <generic-empty-state [title]="'marketplace.goals.manage.detail.noContributors' | t" />
        } @else {
          <div
            class="table-scroll"
            role="region"
            tabindex="0"
            [attr.aria-label]="
              'marketplace.goals.manage.detail.contributorsTab'
                | t: { count: contributors().length }
            "
          >
            <generic-table
              [caption]="
                'marketplace.goals.manage.detail.contributorsTab'
                  | t: { count: contributors().length }
              "
              [columns]="contributorColumns()"
              [rows]="contributorRows()"
              [(pageSize)]="contributorsPageSize"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [paginationLabels]="paginationLabels()"
              [searchable]="false"
            />
          </div>
        }
      } @else {
        @if (!nonContributorsAvailable()) {
          <generic-callout
            tone="warning"
            [title]="'marketplace.goals.manage.detail.nonContributorsUnavailable' | t"
          >
            <p>{{ 'marketplace.goals.manage.detail.nonContributorsUnavailableDesc' | t }}</p>
          </generic-callout>
        } @else if (nonContributors().length === 0) {
          <generic-empty-state [title]="'marketplace.goals.manage.detail.noNonContributors' | t" />
        } @else {
          <div
            class="table-scroll"
            role="region"
            tabindex="0"
            [attr.aria-label]="
              'marketplace.goals.manage.detail.nonContributorsTab'
                | t: { count: nonContributors().length }
            "
          >
            <generic-table
              [caption]="
                'marketplace.goals.manage.detail.nonContributorsTab'
                  | t: { count: nonContributors().length }
              "
              [columns]="nonContributorColumns()"
              [rows]="nonContributorRows()"
              [(pageSize)]="nonContributorsPageSize"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [paginationLabels]="paginationLabels()"
              [searchable]="false"
            />
          </div>
        }
      }
    </section>
  `,
  styleUrl: './goal-contributors-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalContributorsTableComponent {
  private readonly i18n = inject(I18nPort);

  readonly contributionMode = input<GoalContributionMode>('FREE');
  readonly contributors = input<readonly GoalContributor[]>([]);
  readonly nonContributors = input<readonly GoalNonContributor[]>([]);
  readonly nonContributorsAvailable = input(true);

  readonly activeTab = signal<string>('contributors');

  protected readonly contributorsPageSize = persistedPageSize(
    PAGE_SIZE.dense,
    'marketplace.goal.contributors',
  );
  protected readonly nonContributorsPageSize = persistedPageSize(
    PAGE_SIZE.dense,
    'marketplace.goal.nonContributors',
  );
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** The kit pager in the active language, as the auction bids table has it. */
  protected readonly paginationLabels = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`common.pagination.${key}`);
    return {
      noun: this.i18n.t('marketplace.goals.manage.detail.contributorsNoun'),
      showingLabel: t('showing'),
      ofLabel: t('of'),
      pageSizeLabel: t('pageSize'),
      navLabel: t('nav'),
      previousLabel: t('previous'),
      nextLabel: t('next'),
      pageLabel: t('page'),
    };
  });

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'contributors',
        label: this.i18n.t('marketplace.goals.manage.detail.contributorsTab', {
          count: this.contributors().length,
        }),
      },
      {
        id: 'nonContributors',
        label: this.i18n.t('marketplace.goals.manage.detail.nonContributorsTab', {
          count: this.nonContributors().length,
        }),
      },
    ];
  });

  readonly contributorColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const cols: GenericTableColumn[] = [
      { key: 'name', header: this.i18n.t('marketplace.goals.manage.detail.table.student') },
      { key: 'status', header: this.i18n.t('marketplace.goals.manage.detail.table.status') },
    ];
    if (this.contributionMode() === 'FREE') {
      cols.push({
        key: 'amount',
        header: this.i18n.t('marketplace.goals.manage.detail.table.amount'),
        align: 'right',
      });
    }
    return cols;
  });

  readonly contributorRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.contributors().map(c => {
      // A status newer than this client still renders as text, never as a raw enum.
      const status = this.i18n.t(
        CONTRIBUTION_STATUS_KEYS[c.status] ??
          'marketplace.goals.manage.detail.contributionStatus.UNKNOWN',
      );
      const row: GenericTableRow = {
        name: this.studentName(c.displayName),
        status,
      };
      if (this.contributionMode() === 'FREE') {
        row['amount'] =
          `${formatCoinAmount(this.i18n, c.confirmedAmount ?? 0)} ${this.i18n.t('marketplace.goals.manage.units.coins')}`;
      }
      return row;
    });
  });

  readonly nonContributorColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [{ key: 'name', header: this.i18n.t('marketplace.goals.manage.detail.table.student') }];
  });

  readonly nonContributorRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.nonContributors().map(nc => ({ name: this.studentName(nc.displayName) }));
  });

  /** Student name for a row; a missing name reads as text, never as the raw student UUID. */
  private studentName(displayName: string | null | undefined): string {
    const name = displayName?.trim();
    if (name !== undefined && name !== '') {
      return name;
    }
    return this.i18n.t('marketplace.goals.manage.detail.unnamedStudent');
  }
}
