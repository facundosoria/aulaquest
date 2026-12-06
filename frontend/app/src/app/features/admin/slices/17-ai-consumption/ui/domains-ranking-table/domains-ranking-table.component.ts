import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';

import { ConsumptionFilters, DomainConsumption } from '../../data-access/ai-consumption.models';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { formatPercent, formatUsd } from '../../data-access/decimal-usd';

/** Display row contract for the GenericTable in the domains ranking view. */
export interface DomainsRankingRow extends GenericTableRow {
  [key: string]: string | number | boolean | null;
  domain: string;
  domainCode: string;
  label: string;
  calls: number;
  callsFormatted: string;
  tokensFormatted: string;
  cost: number;
  costFormatted: string;
  avgCost: number;
  avgCostFormatted: string;
  errors: number;
  errorsFormatted: string;
}

/**
 * Presentational table displaying the domain consumption ranking, preserving the order
 * given by the backend (highest cost first). Uses institutional GenericTable with filtering
 * and actions drawer integration (menu with three dots).
 */
@Component({
  selector: 'app-domains-ranking-table',
  standalone: true,
  imports: [GenericButton, GenericTable, GenericTableCell, TPipe],
  template: `
    <div
      class="table-wrapper"
      role="region"
      [attr.aria-label]="'admin.aiConsumption.domainsRanking.tableCaption' | t"
    >
      <generic-table
        [columns]="columns()"
        [rows]="rows()"
        [searchable]="false"
        [pageSize]="rows().length"
        [caption]="'admin.aiConsumption.domainsRanking.tableCaption' | t"
        actionsMode="menu"
        actionsLabelKey="label"
        [actionsHeader]="'admin.aiConsumption.domainsRanking.actions' | t"
        [actions]="rowActions()"
        (actionClick)="onActionClick($any($event.row), $event.action)"
      >
        <ng-template genericTableCell="domain" let-row>
          <generic-button
            variant="quiet"
            size="sm"
            class="domain-btn"
            (click)="detailRequested.emit(row.domainCode)"
          >
            {{ row.label }}
          </generic-button>
        </ng-template>

        <ng-template genericTableCell="calls" let-row>
          <span class="num-cell">{{ row.callsFormatted }}</span>
        </ng-template>

        <ng-template genericTableCell="tokens" let-row>
          <span class="num-cell">{{ row.tokensFormatted }}</span>
        </ng-template>

        <ng-template genericTableCell="cost" let-row>
          <span class="num-cell cost-val">{{ row.costFormatted }}</span>
        </ng-template>

        <ng-template genericTableCell="avgCost" let-row>
          <span class="num-cell">{{ row.avgCostFormatted }}</span>
        </ng-template>

        <ng-template genericTableCell="errors" let-row>
          <span class="num-cell" [class.has-errors]="row.errors > 0">
            {{ row.errorsFormatted }}
          </span>
        </ng-template>
      </generic-table>
    </div>
  `,
  styleUrl: './domains-ranking-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainsRankingTableComponent {
  readonly items = input.required<readonly DomainConsumption[]>();
  readonly filters = input<ConsumptionFilters>({ includeNonAi: false });
  readonly viewMode = input<ViewMode>('list');

  /** Emitted when the user requests the detail drawer for a domain. */
  readonly detailRequested = output<string>();

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly rowActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'detail',
        label: this.i18n.t('admin.aiConsumption.domainsRanking.viewDetail'),
      },
    ];
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'domain',
      header: this.i18n.t('admin.aiConsumption.domainsRanking.domain'),
      sortable: true,
    },
    {
      key: 'calls',
      header: this.i18n.t('admin.aiConsumption.domainsRanking.calls'),
      align: 'right',
      sortable: true,
    },
    {
      key: 'tokens',
      header: this.i18n.t('admin.aiConsumption.domainsRanking.tokens'),
      align: 'right',
    },
    {
      key: 'cost',
      header: this.i18n.t('admin.aiConsumption.domainsRanking.cost'),
      align: 'right',
      sortable: true,
    },
    {
      key: 'avgCost',
      header: this.i18n.t('admin.aiConsumption.domainsRanking.avgCost'),
      align: 'right',
      sortable: true,
    },
    {
      key: 'errors',
      header: this.i18n.t('admin.aiConsumption.domainsRanking.errors'),
      align: 'right',
      sortable: true,
    },
  ]);

  protected readonly rows = computed<DomainsRankingRow[]>(() => {
    const locale = this.i18n.locale();
    const numberFormatter = { format: (n: number): string => this.regionalFormat.number(n) };

    return this.items().map(item => {
      const label = domainLabel(item.domain, this.i18n);
      return {
        domain: label,
        domainCode: item.domain,
        label,
        calls: item.calls,
        callsFormatted: numberFormatter.format(item.calls),
        tokensFormatted: `${numberFormatter.format(item.tokensIn)} / ${numberFormatter.format(item.tokensOut)}`,
        cost: Number(item.costUsd),
        costFormatted: formatUsd(item.costUsd, locale),
        avgCost: Number(item.avgCostPerCallUsd),
        avgCostFormatted: formatUsd(item.avgCostPerCallUsd, locale),
        errors: item.errors,
        errorsFormatted:
          item.errors > 0
            ? `${numberFormatter.format(item.errors)} (${formatPercent(item.errorRatePct, locale)})`
            : '0',
      };
    });
  });

  protected onActionClick(row: DomainsRankingRow, action: GenericTableAction): void {
    if (action.id === 'detail') {
      this.detailRequested.emit(row.domainCode);
    }
  }
}
