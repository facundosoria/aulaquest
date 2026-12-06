import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** Which action the banner forwards: the in-world shop entrance or the Market screen. */
export type MarketAccessMode = 'enter-shop' | 'open-market';

/**
 * Prompt shown for the market of the hexagonal world. It forwards the action the
 * consumer selects through {@link MarketAccessMode}: at the world entrance it
 * emits `enterShop` (opens the 3D shop interior), inside the interior it emits
 * `openMarket` (navigates to the real Market, which owns all commerce per acta
 * Roadmap <-> Accounting v1, section 2). The component never decides, holds no
 * commerce state and never sells locally.
 */
@Component({
  selector: 'app-market-access',
  imports: [GenericButton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <aside class="market-access" aria-live="polite">
      <span class="market-access-icon" aria-hidden="true">🏪</span>
      <p class="market-access-hint">
        {{ 'market.pressAction' | t }}
        <kbd class="market-access-key">E</kbd>
        {{ mode() === 'enter-shop' ? ('market.enterShop' | t) : ('market.openMarket' | t) }}
      </p>
      <generic-button variant="primary" size="sm" class="market-access-cta" (click)="onActivate()">
        {{ mode() === 'enter-shop' ? ('market.enterCta' | t) : ('market.openCta' | t) }}
      </generic-button>
    </aside>
  `,
  styleUrl: './market-access.component.css',
})
export class MarketAccessComponent {
  /** World entrance (`enter-shop`) or prompt inside the shop (`open-market`). */
  readonly mode = input.required<MarketAccessMode>();

  /** Asks the page to open the 3D shop interior. */
  readonly enterShop = output<void>();

  /** Asks the page to open the Market screen; the banner itself holds no state. */
  readonly openMarket = output<void>();

  protected onActivate(): void {
    if (this.mode() === 'enter-shop') this.enterShop.emit();
    else this.openMarket.emit();
  }
}
