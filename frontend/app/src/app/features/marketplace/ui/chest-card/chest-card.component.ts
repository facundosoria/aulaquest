import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { GenericBadge, GenericButton, GenericCard, GenericItemIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { chestIconOf } from '../../data-access/chest-icon';
import { ChestStudentView } from '../../data-access/chest.models';
import {
  bestPrizeRarity,
  chestRarityBadgeStyle,
  chestRarityClass,
  chestRarityTone,
} from '../chest-rarity/chest-rarity';

import { ItemArtComponent } from '../item-art/item-art.component';

/**
 * Presentational card showing a published chest in the student chest selector grid:
 * includes rarity glow derived from its best prize, name, price, remaining purchases, and selection button.
 * A click anywhere on the card picks it; the button is the keyboard and screen reader control (a
 * native button, so Enter and Space click it and the click reaches the card).
 */
@Component({
  selector: 'app-chest-card',
  imports: [ItemArtComponent, GenericBadge, GenericButton, GenericCard, GenericItemIcon, TPipe],
  host: { '(click)': 'onCard()', '[class.can-pick]': '!isBlocked()' },
  template: `
    <generic-card padding="md" [class]="'chest-card ' + rarityClass()">
      <div class="tile-body">
        <generic-badge size="md" appearance="soft" [tone]="tone()" [style]="badgeStyle()">
          {{ 'marketplace.chests.rarity.' + bestRarity() | t }}
        </generic-badge>

        <app-item-art class="chest-art" [kind]="icon().kind" [color]="icon().variant" [size]="96" />

        <span class="chest-name" [title]="chest().name">{{ chest().name }}</span>

        <span class="price">
          <generic-item-icon kind="coin" [size]="18" />
          <span class="tpi-num">{{ chest().coinPrice }}</span>
        </span>

        @if (chest().purchaseLimit; as limit) {
          <span class="limit-badge" [class.exhausted]="limit.remainingInPeriod <= 0">
            {{
              'marketplace.chests.student.remainingInPeriod'
                | t: { remaining: limit.remainingInPeriod, max: limit.maxPerStudent }
            }}
          </span>
        } @else {
          <span class="unlimited-badge">
            {{ 'marketplace.chests.student.unlimited' | t }}
          </span>
        }

        <generic-button
          [variant]="isBlocked() ? 'secondary' : 'primary'"
          [disabled]="isBlocked()"
          [ariaLabel]="ctaAriaLabel()"
        >
          {{ ctaLabel() }}
        </generic-button>
      </div>
    </generic-card>
  `,
  styleUrl: './chest-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestCardComponent {
  private readonly i18n = inject(I18nPort);

  readonly chest = input.required<ChestStudentView>();
  readonly disabled = input(false);
  /** Student's available coins in the course; when below the chest price, the card shows the blocked state. */
  readonly balance = input<number | null | undefined>(undefined);
  readonly selected = output<ChestStudentView>();

  protected readonly icon = computed(() => chestIconOf(this.chest()));
  protected readonly bestRarity = computed(() => bestPrizeRarity(this.chest().prizes));
  protected readonly tone = computed(() => chestRarityTone(this.bestRarity()));
  protected readonly rarityClass = computed(() => chestRarityClass(this.bestRarity()));
  protected readonly badgeStyle = computed(() => chestRarityBadgeStyle(this.bestRarity()));
  protected readonly isLimitExhausted = computed(() => {
    const limit = this.chest().purchaseLimit;
    return limit != null && limit.remainingInPeriod <= 0;
  });
  protected readonly isInsufficientBalance = computed(() => {
    const b = this.balance();
    return typeof b === 'number' && b < this.chest().coinPrice;
  });
  protected readonly isBlocked = computed(
    () => this.disabled() || this.isLimitExhausted() || this.isInsufficientBalance(),
  );
  protected readonly ctaLabel = computed(() => {
    this.i18n.lang();
    if (this.isInsufficientBalance() && !this.isLimitExhausted()) {
      return this.i18n.t('marketplace.shop.insufficientBalance');
    }
    return this.i18n.t('marketplace.chests.student.pick');
  });
  protected readonly ctaAriaLabel = computed(() => {
    this.i18n.lang();
    const name = this.chest().name;
    if (this.isInsufficientBalance() && !this.isLimitExhausted()) {
      return this.i18n.t('marketplace.shop.blockedAria', {
        name,
        reason: this.ctaLabel(),
      });
    }
    return this.i18n.t('marketplace.chests.student.pickAria', { name });
  });

  /** Click anywhere on the card, or on its button: picks it while nothing blocks it. */
  protected onCard(): void {
    if (!this.isBlocked()) this.selected.emit(this.chest());
  }
}
