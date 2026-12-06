import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/**
 * Signed coin movement for ledgers: green `+20 monedas` for gains, red `−350 monedas` for spends.
 *
 * @example
 * ```html
 * <generic-coin-delta [amount]="-350" />
 * ```
 */
@Component({
  selector: 'generic-coin-delta',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<b class="tpi-num">{{ text() }}</b> {{ unit() }}`,
  host: {
    '[class.tpi-pos]': 'amount() >= 0',
    '[class.tpi-neg]': 'amount() < 0',
  },
})
export class GenericCoinDelta {
  /** Signed change: positive is a gain, negative a spend. */
  readonly amount = input.required<number>();
  /** Unit written after the amount. */
  readonly unit = input('monedas');

  /** Amount with its sign: `+` for gains, a true minus (U+2212) for spends, none for zero. */
  readonly text = computed(() => {
    const amount = this.amount();
    if (amount === 0) return '0';
    return `${amount > 0 ? '+' : '−'}${Math.abs(amount)}`;
  });
}
