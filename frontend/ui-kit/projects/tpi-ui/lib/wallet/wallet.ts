import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericItemIcon } from '../item-icon/item-icon';

/**
 * Wallet chip: a coin icon, the balance and the currency unit (the mock's `.wallet`).
 * Pass the amount already formatted if you need thousands separators.
 *
 * @example
 * ```html
 * <generic-wallet amount="1.240" />
 * ```
 */
@Component({
  selector: 'generic-wallet',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericItemIcon],
  template: `<generic-item-icon kind="coin" [size]="20" /><span
      ><b class="tpi-num">{{ amount() }}</b> {{ unit() }}
      {{ hasReserved() ? availableLabel() : '' }}</span
    >
    @if (hasReserved()) {
      <span class="reserved"
        ><b class="tpi-num">{{ reservedAmount() }}</b> {{ unit() }} {{ reservedLabel() }}</span
      >
    }`,
  host: { class: 'tpi-wallet' },
  styles: `
    :host {
      flex-wrap: wrap;
    }
    .reserved {
      border-inline-start: 1px solid var(--border-subtle);
      padding-inline-start: 8px;
    }
  `,
})
export class GenericWallet {
  /** Balance to show, as a number or an already formatted string. */
  readonly amount = input.required<number | string>();
  /** Currency unit written after the amount. */
  readonly unit = input('monedas');
  /** Reserved balance, optionally already formatted. Zero and blank values hide the block. */
  readonly reservedAmount = input<number | string | undefined>(undefined);
  /** Visible term for the available balance when a reserved balance is shown. */
  readonly availableLabel = input('disponibles');
  /** Visible term for the reserved balance. */
  readonly reservedLabel = input('reservadas');
  /** Whether an explicitly provided, nonzero reserved balance should be displayed. */
  readonly hasReserved = computed(() => {
    const amount = this.reservedAmount();
    if (amount === undefined || String(amount).trim() === '') return false;
    const numeric = Number(amount);
    if (Number.isFinite(numeric)) return numeric !== 0;
    // Formatted strings stay opaque; detecting nonzero digits does not assume a decimal locale.
    return typeof amount === 'string' && /[1-9]/.test(amount);
  });
}
