import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, ItemKind } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { itemIconColorOf } from '../../data-access/item-icon';
import { ChestStudentPrize, formatProbability } from '../../data-access/chest.models';
import { chestPrizeKind, chestPrizeLabel } from '../../data-access/chest-prize-display';
import { ItemArtComponent } from '../item-art/item-art.component';
import {
  chestRarityBadgeStyle,
  chestRarityClass,
  chestRarityTone,
} from '../chest-rarity/chest-rarity';

/**
 * Presentational component displaying a single potential prize inside the chest details view. A
 * coins prize shows a coin and its amount.
 */
@Component({
  selector: 'app-chest-prize-card',
  imports: [GenericBadge, ItemArtComponent, TPipe],
  template: `
    <div [class]="'prize-card tpi-card tpi-studs ' + rarityClass()">
      <app-item-art
        [kind]="itemKind()"
        [size]="48"
        [tier]="prize().iconShape ?? 1"
        [color]="iconVariant()"
      />

      <div class="prize-text">
        <div class="prize-header">
          <!-- ui-review: the title repeats the name cut by the ellipsis; it is not help text. -->
          <span class="prize-name" [title]="label()">{{ label() }}</span>
          <generic-badge size="sm" appearance="soft" [tone]="tone()" [style]="badgeStyle()">
            {{ 'marketplace.chests.rarity.' + prize().rarity | t }}
          </generic-badge>
        </div>
        @if (prize().description) {
          <span class="prize-desc" [title]="prize().description">{{ prize().description }}</span>
        }
      </div>

      <div class="prize-chance-box">
        @if (showProbability() && hasProbability()) {
          <span class="chance">{{ formattedProbability() }}</span>
        } @else {
          <span
            class="chance-hidden"
            [title]="'marketplace.chests.student.probabilitiesHiddenHint' | t"
          >
            {{ 'marketplace.chests.student.probabilitiesHidden' | t }}
          </span>
        }
      </div>
    </div>
  `,
  styleUrl: './chest-prize-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestPrizeCardComponent {
  private readonly i18n = inject(I18nPort);

  readonly prize = input.required<ChestStudentPrize>();
  readonly showProbability = input(true);

  protected readonly tone = computed(() => chestRarityTone(this.prize().rarity));
  protected readonly rarityClass = computed(() => chestRarityClass(this.prize().rarity));
  protected readonly badgeStyle = computed(() => chestRarityBadgeStyle(this.prize().rarity));
  protected readonly itemKind = computed<ItemKind>(() => chestPrizeKind(this.prize()));
  protected readonly label = computed(() =>
    chestPrizeLabel(this.prize(), this.prize().name, this.i18n),
  );
  protected readonly iconVariant = computed(() => itemIconColorOf(this.prize().iconVariant));

  protected readonly hasProbability = computed(
    () => this.prize().probability !== null && this.prize().probability !== undefined,
  );
  protected readonly formattedProbability = computed(() =>
    formatProbability(this.prize().probability, this.i18n.locale()),
  );
}
