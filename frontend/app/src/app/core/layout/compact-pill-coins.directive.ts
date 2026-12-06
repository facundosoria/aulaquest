import { Directive, ElementRef, afterRenderEffect, computed, inject, input } from '@angular/core';

const COMPACT_UNITS: readonly (readonly [number, string])[] = [
  [1_000_000_000, 'B'],
  [1_000_000, 'M'],
  [1_000, 'K'],
];

/**
 * Formats coin balances from 1,000 upwards in compact game notation (`1K`, `10K`, `1.7M`, `1B`).
 * Returns `null` below `1_000` (or for missing/non-finite counts) so the underlying kit pill keeps
 * its normal grouped number.
 */
export function formatCompactCoinCount(coins: number | null | undefined): string | null {
  if (coins == null || !Number.isFinite(coins)) return null;
  const normalized = Math.max(0, Math.trunc(coins));
  if (normalized < 1_000) return null;

  const match = COMPACT_UNITS.find(([threshold]) => normalized >= threshold);
  if (!match) return null;

  const [size, suffix] = match;
  // Floor to tenths in integer math so 999,999 displays as 999.9K instead of rounding up to 1M.
  const tenths = Math.floor((normalized * 10) / size);
  const whole = Math.floor(tenths / 10);
  const remainder = tenths % 10;
  return remainder === 0 ? `${whole}${suffix}` : `${whole}.${remainder}${suffix}`;
}

/**
 * Temporary client-side workaround (ui-kit#550): keeps `[coins]` wired on `GenericCoursePill` so
 * the button's `aria-label` still announces the exact count while exposing `data-compact-coins`
 * for the global stylesheet rule to display the abbreviated amount (`1K`, `1M`, `1B`).
 *
 * Replace with `[compactCoins]="true"` once `@2026-p4-fe/ui` > `0.21.0` is released.
 */
@Directive({
  selector: 'generic-course-pill[appCompactPillCoins]',
})
export class CompactPillCoinsDirective {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Raw coin count bound to `GenericCoursePill.coins`. */
  readonly appCompactPillCoins = input<number | null | undefined>(null);

  private readonly compactText = computed(() => formatCompactCoinCount(this.appCompactPillCoins()));

  protected readonly syncCompactCoins = afterRenderEffect({
    write: () => {
      const compact = this.compactText();
      const coinsEl = this.host.nativeElement.querySelector<HTMLElement>('.stat.coins');
      if (!coinsEl) return;

      if (compact === null) {
        delete coinsEl.dataset['compactCoins'];
        return;
      }
      coinsEl.dataset['compactCoins'] = compact;
    },
  });
}
