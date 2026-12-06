import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import {
  GenericAuctionCard,
  GenericButton,
  GenericGoalCard,
  GenericCoinDelta,
  GenericItemIcon,
  GenericItemSlot,
  GenericItemTile,
  GenericOfferCard,
  GenericWallet,
  ITEM_ICON_CHEST_KINDS,
  ITEM_ICON_VARIANTS,
  ItemKind,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Economía e ítems. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-economy',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericAuctionCard,
    GenericButton,
    GenericGoalCard,
    GenericCoinDelta,
    GenericItemIcon,
    GenericItemSlot,
    GenericItemTile,
    GenericOfferCard,
    GenericWallet,
  ],
  templateUrl: './economy.page.html',
})
export class EconomyPage {
  readonly economyEvent = signal('');
  private readonly hour = 3_600_000;
  readonly auctionStart = new Date(Date.now() - 46 * this.hour).toISOString();
  readonly auctionEnd = new Date(Date.now() + 2 * this.hour).toISOString();
  readonly auctionLater = new Date(Date.now() + 27 * this.hour).toISOString();
  readonly closedStart = new Date(Date.now() - 10 * 24 * this.hour).toISOString();
  readonly closedEnd = new Date(Date.now() - 3 * 24 * this.hour).toISOString();
  readonly goalEnd = new Date(Date.now() + 5 * 24 * this.hour).toISOString();
  readonly coins = signal(1240);
  readonly coinsLabel = computed(() => this.coins().toLocaleString('es-AR'));
  readonly slotA = signal<'filled' | 'ready'>('filled');

  /** Spends coins from the sample balance, or says there is not enough. */
  buy(price: number, name: string): void {
    if (this.coins() < price) {
      this.economyEvent.set(`Saldo insuficiente para "${name}" (${price} monedas)`);
      return;
    }
    this.coins.update(coins => coins - price);
    this.economyEvent.set(`Compraste "${name}" por ${price} monedas. Saldo: ${this.coinsLabel()}`);
  }

  resetCoins(): void {
    this.coins.set(1240);
    this.economyEvent.set('Restableciste el saldo a 1.240 monedas');
  }

  removeSlot(): void {
    this.slotA.set('ready');
    this.economyEvent.set('Sacaste el escudo de la ranura');
  }

  placeSlot(): void {
    this.slotA.set('filled');
    this.economyEvent.set('Equipaste el escudo en la ranura');
  }

  readonly pickedItem = signal<string | null>(null);
  readonly itemVariants = ITEM_ICON_VARIANTS;

  readonly sprites: { kind: ItemKind; tier?: number; name: string }[] = [
    ...[1, 2, 3, 4].map(tier => ({ kind: 'shield' as ItemKind, tier, name: `shield ${tier}` })),
    ...[1, 2, 3].map(tier => ({ kind: 'heart' as ItemKind, tier, name: `heart ${tier}` })),
    ...[1, 2, 3].map(tier => ({ kind: 'xp-boost' as ItemKind, tier, name: `xp-boost ${tier}` })),
    ...[1, 2, 3].map(tier => ({
      kind: 'coins-boost' as ItemKind,
      tier,
      name: `coins-boost ${tier}`,
    })),
    ...ITEM_ICON_CHEST_KINDS.map(kind => ({ kind, name: kind })),
    ...(['coin', 'ai-token', 'fire', 'trophy'] as ItemKind[]).map(kind => ({
      kind,
      name: kind,
    })),
  ];
}
