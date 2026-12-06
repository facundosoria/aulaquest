import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericNavTabs,
  GenericWallet,
  GenericStat,
  GenericCountdownTimer,
  GenericBadge,
  GenericFilterChips,
  GenericOfferCard,
  GenericItemIcon,
  GenericButton,
  GenericStatusLabel,
  GenericCallout,
  GenericProgress,
  GenericSectionCard,
  GenericFitPage,
  GenericMarketHero,
  ITEM_ICON_CHEST_KINDS,
} from '@2026-p4-fe/ui/public-api';

/** Showcase of reusable market presentation APIs. */
@Component({
  selector: 'tpi-showcase-market-capabilities',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericNavTabs,
    GenericWallet,
    GenericStat,
    GenericCountdownTimer,
    GenericBadge,
    GenericFilterChips,
    GenericOfferCard,
    GenericItemIcon,
    GenericButton,
    GenericStatusLabel,
    GenericCallout,
    GenericProgress,
    GenericSectionCard,
    GenericFitPage,
    GenericMarketHero,
  ],
  templateUrl: './market-capabilities.page.html',
  styleUrl: './market-capabilities.page.css',
})
export class MarketCapabilitiesPage {
  readonly chestKinds = ITEM_ICON_CHEST_KINDS;
  readonly heroIndex = signal(0);
  readonly demoDeadline = new Date(Date.now() + (2 * 24 + 4) * 3600000);
}
