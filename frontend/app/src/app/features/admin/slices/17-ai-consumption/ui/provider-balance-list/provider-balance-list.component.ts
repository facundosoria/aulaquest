import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { SortDirection, SortHeaderComponent } from '../sort-header/sort-header.component';

/** A provider with every amount already formatted once for the locale. */
export interface ProviderBalanceRow {
  readonly providerKey: string;
  readonly displayName: string;
  readonly funded: string;
  readonly consumed: string;
  readonly remaining: string;
  readonly consumedPct: string;
  /** How much of the funds is used, 0 to 100, or null when nothing was funded. */
  readonly consumedPercent: number | null;
  readonly periodSpent: string;
  readonly periodWithoutKey: string | null;
  readonly liveStatus: 'LIVE' | 'DECLARED_ONLY';
  readonly lastUpdate: string | null;
  /** "2 keys · US$ 0,08 sin key": what the provider adds up, and its usage that has no balance. */
  readonly keysSummary: string;
}

/** The columns that order the providers, as the `sort` field the page keeps in the URL. */
export type ProviderSortField =
  'name' | 'funded' | 'consumed' | 'remaining' | 'periodSpent' | 'lastUpdate';

/**
 * "Saldo por proveedor" as a table of rows that fits one screen: the numbers first and sort
 * arrows on every column title.
 */
@Component({
  selector: 'app-provider-balance-list',
  imports: [GenericBadge, SortHeaderComponent, TPipe],
  template: `
    <div class="balance">
      <div
        class="balance-inner"
        role="table"
        [attr.aria-label]="'admin.aiConsumption.providers.tableCaption' | t"
      >
        <div class="row head" role="row">
          <app-sort-header
            [label]="'admin.aiConsumption.providers.columns.provider' | t"
            [direction]="directionOf('name')"
            (sorted)="sortBy.emit('name')"
          />
          <app-sort-header
            class="num"
            [label]="'admin.aiConsumption.providers.columns.funded' | t"
            [direction]="directionOf('funded')"
            (sorted)="sortBy.emit('funded')"
          />
          <app-sort-header
            class="num"
            [label]="'admin.aiConsumption.providers.columns.consumed' | t"
            [direction]="directionOf('consumed')"
            (sorted)="sortBy.emit('consumed')"
          />
          <app-sort-header
            class="num"
            [label]="'admin.aiConsumption.providers.columns.remaining' | t"
            [direction]="directionOf('remaining')"
            (sorted)="sortBy.emit('remaining')"
          />
          <app-sort-header
            class="num"
            [label]="'admin.aiConsumption.providers.columns.periodSpent' | t"
            [direction]="directionOf('periodSpent')"
            (sorted)="sortBy.emit('periodSpent')"
          />
          <app-sort-header
            class="end"
            [label]="'admin.aiConsumption.providers.columns.lastUpdate' | t"
            [direction]="directionOf('lastUpdate')"
            (sorted)="sortBy.emit('lastUpdate')"
          />
          <span class="end" role="columnheader">
            {{ 'admin.aiConsumption.providers.columns.keys' | t }}
          </span>
        </div>

        <div role="rowgroup">
          @for (item of items(); track item.providerKey) {
            <div class="row" role="row">
              <span class="name" role="cell">
                <span class="name-main">{{ item.displayName }}</span>
                @if (item.displayName.toLowerCase() !== item.providerKey.toLowerCase()) {
                  <span class="name-sub mono">{{ item.providerKey }}</span>
                }
                @if (item.liveStatus === 'LIVE') {
                  <generic-badge class="state" tone="success" size="sm">
                    {{ 'admin.aiConsumption.providers.status.live' | t }}
                  </generic-badge>
                } @else {
                  <generic-badge class="state" tone="neutral" size="sm">
                    {{ 'admin.aiConsumption.providers.status.declaredOnly' | t }}
                  </generic-badge>
                }
              </span>

              <span class="num" role="cell">{{ item.funded }}</span>
              <span class="num" role="cell">{{ item.consumed }}</span>

              <span class="left" role="cell">
                <span
                  class="amount"
                  [class.spent]="item.consumedPercent !== null && item.consumedPercent > 100"
                >
                  {{ item.remaining }}
                </span>
                <span class="meter">
                  <span class="bar" aria-hidden="true">
                    <span class="fill" [style.inline-size.%]="item.consumedPercent ?? 0"></span>
                  </span>
                  {{ item.consumedPct }}
                </span>
              </span>

              <span class="num" role="cell">
                {{ item.periodSpent }}
                @if (item.periodWithoutKey; as withoutKey) {
                  <span class="also">{{ withoutKey }}</span>
                }
              </span>

              <span class="small end" role="cell">{{ item.lastUpdate ?? '-' }}</span>

              <span class="small end" role="cell">{{ item.keysSummary }}</span>
            </div>
          }
        </div>
      </div>
    </div>
  `,
  styleUrls: ['../balance-rows.css', './provider-balance-list.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProviderBalanceListComponent {
  readonly items = input.required<readonly ProviderBalanceRow[]>();
  /** The field and direction the providers are ordered by now. */
  readonly sort = input<{ field: string; direction: SortDirection }>({
    field: 'name',
    direction: 'asc',
  });

  readonly sortBy = output<ProviderSortField>();

  protected directionOf(field: ProviderSortField): SortDirection | null {
    return this.sort().field === field ? this.sort().direction : null;
  }
}
