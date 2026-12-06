import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericDataItem,
  GenericDataList,
  GenericDataValue,
  GenericIcon,
  GenericItemIcon,
  GenericSectionCard,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  ChestEditorFormValue,
  chestEditorWeights,
} from '../../../../data-access/chest-editor-form';
import { ChestRaritySummaryPrize } from '../../../../data-access/chest-editor-rarities';
import { chestPrizeCountText } from '../../../../data-access/chest-count.text';
import { ChestPrizeSummary } from '../../../../data-access/chest-prize-groups';
import { ChestStatus, formatProbability } from '../../../../data-access/chest.models';
import { formatCoinAmount } from '../../../../data-access/coin-amount.format';
import { chestRarityLabelKey } from '../../../chest-rarity';

/**
 * Step 4 (Revisar) of the chest editor wizard (Taiga #14156).
 * Left, the summary of the chest with the average value of a draw, as the chest detail shows them;
 * right, at full height, the warnings tpi-market will answer for it (`chestEditorWarnings`). To
 * change something the professor goes back with the stepper. Saving and publishing are the
 * editor's buttons below, not part of this step.
 */
@Component({
  selector: 'app-chest-step-review',
  standalone: true,
  imports: [
    GenericBadge,
    GenericDataList,
    GenericDataValue,
    GenericIcon,
    GenericItemIcon,
    GenericSectionCard,
    TPipe,
  ],
  templateUrl: './chest-step-review.component.html',
  styleUrl: './chest-step-review.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestStepReviewComponent {
  private readonly i18n = inject(I18nPort);

  readonly form = input.required<ChestEditorFormValue>();
  /** Groups and average value of the rarities step; `null` while there is no draw. */
  readonly summary = input<ChestPrizeSummary<ChestRaritySummaryPrize> | null>(null);
  /** Texts of the warnings, already naming their prize (`chestWarningText`). */
  readonly warnings = input<readonly string[]>([]);
  /** Status of the saved chest; `null` while it is new. */
  readonly status = input<ChestStatus | null>(null);
  readonly isFrozen = input(false);

  /** The facts of the summary, named as the chest detail names them. */
  readonly facts = computed<GenericDataItem[]>(() => {
    const form = this.form();
    const status = this.status();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    return [
      { label: t('marketplace.chests.manage.form.nameLabel'), value: form.name.trim() },
      {
        label: t('marketplace.chests.manage.form.priceLabel'),
        value: formatCoinAmount(this.i18n, Number(form.coinPrice.trim())),
      },
      // Drawn by its own template, with the share of the price and the badge.
      {
        key: 'average',
        label: t('marketplace.chests.manage.detail.groups.averageLabel'),
        value: this.averageView()?.value ?? '',
      },
      {
        label: t('marketplace.chests.manage.detail.statusTitle'),
        value: status
          ? t(`marketplace.chests.manage.status.${status}`)
          : t('marketplace.chests.editor.review.statusNew'),
      },
      {
        label: t('marketplace.chests.manage.detail.limitTitle'),
        value: form.limitEnabled
          ? t('marketplace.chests.manage.detail.limitText', {
              max: Number(form.limitMax.trim()),
              period: t(`marketplace.chests.manage.period.${form.limitPeriod}`),
            })
          : t('marketplace.chests.manage.detail.unlimited'),
      },
      {
        label: t('marketplace.chests.editor.review.probabilitiesLabel'),
        value: form.showProbabilities
          ? t('marketplace.chests.editor.review.probabilitiesShown')
          : t('marketplace.chests.editor.review.probabilitiesHidden'),
      },
      { label: t('marketplace.chests.manage.detail.weightsTitle'), value: this.weightsText() },
    ];
  });

  /** "6 premios en 3 rarezas", the first line of the warnings. */
  readonly prizesText = computed<string>(() => {
    const groups = this.summary()?.groups.length ?? 0;
    return this.i18n.t('marketplace.chests.manage.detail.groups.prizesInRarities', {
      prizes: chestPrizeCountText(this.form().prizes.length, this.i18n),
      rarities:
        groups === 1
          ? this.i18n.t('marketplace.chests.manage.detail.groups.raritiesOne')
          : this.i18n.t('marketplace.chests.manage.detail.groups.raritiesMany', { count: groups }),
    });
  });

  /** Average value in coins and against the price, or null when there is no draw to average. */
  readonly averageView = computed(() => {
    const average = this.summary()?.average;
    if (!average) return null;
    return {
      value: formatCoinAmount(this.i18n, average.valueHundredths / 100),
      ofPrice: this.i18n.t('marketplace.chests.manage.detail.groups.averageOfPrice', {
        percent: formatProbability(average.percentOfPriceHundredths / 100, this.i18n.locale()),
      }),
      abovePrice: average.abovePrice,
    };
  });

  /** The four weights from Legendary to Common, named, so no number stands alone. */
  private weightsText(): string {
    const weights = chestEditorWeights(this.form());
    if (!weights) return '';
    const rarities = [
      ['LEGENDARY', weights.legendary],
      ['EPIC', weights.epic],
      ['RARE', weights.rare],
      ['COMMON', weights.common],
    ] as const;
    return rarities
      .map(([rarity, weight]) => `${this.i18n.t(chestRarityLabelKey(rarity))} ${weight}`)
      .join(' · ');
  }
}
