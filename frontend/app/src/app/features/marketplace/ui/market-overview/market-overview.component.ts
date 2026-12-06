import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStat } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';

/** The course goal the overview shows: the open one, with how far it has got. */
export interface MarketOverviewGoal {
  readonly percent: number;
  readonly confirmed: number;
  readonly target: number;
}

const DASH = '—';

/**
 * The three figures over the professor's catalog: what is published now (and how much is paused),
 * what the store sold this week, and how far the course goal has got. A figure that is still
 * loading or could not be read shows a dash. Presentational: the page reads the numbers.
 */
@Component({
  selector: 'app-market-overview',
  imports: [GenericStat, TPipe],
  template: `
    <section class="overview" [attr.aria-label]="'marketplace.professor.store.overview.label' | t">
      <generic-stat
        [label]="'marketplace.professor.store.overview.publishedLabel' | t"
        [value]="publishedValue()"
        [hint]="pausedHint()"
      />
      <generic-stat
        [label]="'marketplace.professor.store.overview.purchasesLabel' | t"
        [value]="purchasesValue()"
        [hint]="purchasesHint()"
      />
      <generic-stat
        [label]="'marketplace.professor.store.overview.goalLabel' | t"
        [value]="goalValue()"
        [hint]="goalHint()"
      />
    </section>
  `,
  styleUrl: './market-overview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketOverviewComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  /** Offers on sale now; `null` while unknown. */
  readonly published = input<number | null>(null);
  /** Offers the professor paused; `null` while unknown. */
  readonly paused = input<number | null>(null);
  /** Orders the store confirmed this week; `null` while unknown. */
  readonly purchases = input<number | null>(null);
  /** Coins those orders spent; `null` while unknown. */
  readonly purchaseCoins = input<number | null>(null);
  /** The open goal, `null` when there is none, `undefined` while it loads. */
  readonly goal = input<MarketOverviewGoal | null | undefined>(undefined);

  protected readonly publishedValue = computed(() => this.count(this.published()));

  protected readonly pausedHint = computed(() => {
    this.i18n.lang();
    const paused = this.paused();
    if (paused === null) return '';
    if (paused === 0) return this.i18n.t('marketplace.professor.store.overview.pausedNone');
    const key = paused === 1 ? 'pausedOne' : 'pausedMany';
    return this.i18n.t(`marketplace.professor.store.overview.${key}`, { count: paused });
  });

  protected readonly purchasesValue = computed(() => this.count(this.purchases()));

  protected readonly purchasesHint = computed(() => {
    this.i18n.lang();
    const coins = this.purchaseCoins();
    return coins === null
      ? ''
      : this.i18n.t('marketplace.professor.store.overview.purchasesHint', {
          amount: this.format.number(coins),
        });
  });

  protected readonly goalValue = computed(() => {
    const goal = this.goal();
    return goal ? `${this.format.number(Math.round(goal.percent))} %` : DASH;
  });

  protected readonly goalHint = computed(() => {
    this.i18n.lang();
    const goal = this.goal();
    if (goal === undefined) return '';
    return goal === null
      ? this.i18n.t('marketplace.professor.store.overview.goalNone')
      : this.i18n.t('marketplace.professor.store.overview.goalHint', {
          confirmed: this.format.number(goal.confirmed),
          target: this.format.number(goal.target),
        });
  });

  private count(value: number | null): string {
    return value === null ? DASH : this.format.number(value);
  }
}
