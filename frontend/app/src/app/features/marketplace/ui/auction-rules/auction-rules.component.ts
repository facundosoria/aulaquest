import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericDataItem, GenericDataList } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort } from '../../../../core/i18n';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { parseMarketDateTime } from '../../data-access/offer-publication';

const KEY = 'marketplace.studentAuctions.rules.';

/**
 * Rules of an auction as label–value pairs: mode, lot, base offer, minimum increment (visible
 * auctions only, a blind one has none), whether a blind auction lets a student bid again after
 * withdrawing, and closing date.
 */
@Component({
  selector: 'app-auction-rules',
  imports: [GenericDataList],
  template: `
    <generic-data-list [items]="items()" [columns]="columns()" />
  `,
  styles: `
    :host {
      display: block;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionRulesComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly auction = input.required<StudentAuctionItem>();
  readonly columns = input(2);

  protected readonly items = computed((): GenericDataItem[] => {
    this.i18n.lang();
    const a = this.auction();
    const coins = (amount: number): string =>
      this.i18n.t(KEY + (amount === 1 ? 'coinsOne' : 'coins'), {
        amount: formatCoinAmount(this.i18n, amount),
      });
    return [
      { label: this.i18n.t(KEY + 'mode'), value: this.i18n.t(KEY + 'modes.' + a.mode) },
      { label: this.i18n.t(KEY + 'lot'), value: this.i18n.t(KEY + 'lotValue') },
      {
        label: this.i18n.t(KEY + 'base'),
        value: a.baseAmount != null ? coins(a.baseAmount) : this.i18n.t(KEY + 'noBase'),
      },
      ...(a.mode === 'VISIBLE'
        ? [{ label: this.i18n.t(KEY + 'increment'), value: coins(a.minIncrement ?? 1) }]
        : []),
      ...(a.mode === 'BLIND'
        ? [
            {
              label: this.i18n.t(KEY + 'withdrawal'),
              value: this.i18n.t(
                KEY + (a.allowRebidAfterWithdrawal ? 'withdrawalRebid' : 'withdrawalFinal'),
              ),
            },
          ]
        : []),
      {
        label: this.i18n.t(KEY + 'closes'),
        value: a.endsAt ? this.format.dateTime(parseMarketDateTime(a.endsAt)) : null,
      },
    ];
  });
}
