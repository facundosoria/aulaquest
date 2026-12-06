import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericIcon,
  GenericItemIcon,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../core/format';
import { ChestEditorFormValue } from '../../../data-access/chest-editor-form';
import { ChestEditorPrizeItem } from '../../../data-access/chest-editor-prizes';
import { ChestRaritiesView } from '../../../data-access/chest-editor-rarities';
import { chestIconOf } from '../../../data-access/chest-icon';
import { formatProbability } from '../../../data-access/chest.models';
import { formatCoinAmount } from '../../../data-access/coin-amount.format';
import { chestRarityBadgeStyle, chestRarityLabelKey, chestRarityTone } from '../../chest-rarity';
import { ItemArtComponent } from '../../item-art/item-art.component';

/**
 * Presentational live preview of the chest being built in the wizard.
 * Renders in a 21.25rem right column, reflecting name, coin price,
 * purchase limit, probabilities visibility, and the prizes in real time;
 * each prize can be taken out from here while the prizes are not fixed (#14154).
 */
@Component({
  selector: 'app-chest-preview',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericIcon,
    GenericItemIcon,
    TPipe,
    ItemArtComponent,
  ],
  templateUrl: './chest-preview.component.html',
  styleUrl: './chest-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestPreviewComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly form = input.required<ChestEditorFormValue>();
  /** The prizes, in their order, with the name and icon to show. */
  readonly prizes = input<readonly ChestEditorPrizeItem[]>([]);
  /**
   * Probability of each prize and average value of a draw, from the rarities step; `null` while a
   * weight is not valid or nothing can be drawn.
   */
  readonly summary = input<ChestRaritiesView['summary']>(null);
  /** Whether each prize shows its "Quitar" button: not in a published or deactivated chest. */
  readonly canRemove = input(false);

  /** The professor takes a prize out, by its editor id. */
  readonly prizeRemoved = output<number>();

  protected readonly icon = computed(() => chestIconOf(this.form()));
  readonly trimmedName = computed<string>(() => this.form().name.trim());
  readonly trimmedDesc = computed<string>(() => this.form().description.trim());
  readonly priceDisplay = computed<string | null>(() => {
    const raw = this.form().coinPrice.trim();
    if (!raw) return null;
    const num = Number(raw);
    return Number.isFinite(num) && num > 0 ? this.regionalFormat.number(num) : raw;
  });

  readonly limitText = computed<string>(() => {
    const { limitEnabled, limitMax, limitPeriod } = this.form();
    if (!limitEnabled) {
      return this.i18n.t('marketplace.chests.editor.preview.unlimited');
    }
    const max = limitMax.trim();
    if (!max) {
      return this.i18n.t('marketplace.chests.editor.preview.unlimited');
    }
    const periodLabel = this.i18n.t(`marketplace.chests.manage.period.${limitPeriod}`);
    return this.i18n.t('marketplace.chests.editor.preview.limit', {
      max,
      period: periodLabel,
    });
  });

  readonly prizesCount = computed<number>(() => this.form().prizes.length);

  /** Probability of each prize, by editor id, as the student would see it. */
  private readonly probabilities = computed<ReadonlyMap<number, string>>(() => {
    const locale = this.i18n.locale();
    return new Map(
      (this.summary()?.groups ?? []).flatMap(group =>
        group.prizes.map(prize => [prize.id, formatProbability(prize.probability, locale)]),
      ),
    );
  });

  /** Average value of a draw and how it compares with the price, as the chest detail shows it. */
  protected readonly averageView = computed(() => {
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

  protected probabilityOf(item: ChestEditorPrizeItem): string {
    return this.probabilities().get(item.id) ?? '';
  }

  protected readonly rarityTone = chestRarityTone;
  protected readonly rarityBadgeStyle = chestRarityBadgeStyle;

  protected rarityLabel(item: ChestEditorPrizeItem): string {
    return this.i18n.t(chestRarityLabelKey(item.rarity));
  }

  /**
   * Takes the prize out and keeps the keyboard where it was: on the "Quitar" of the next prize, of
   * the previous one when it was the last, or on the prize count ("Sin premios todavía") when none
   * is left, since the list and its heading go away with the last prize.
   */
  protected remove(index: number): void {
    const item = this.prizes()[index];
    if (!item) return;
    this.prizeRemoved.emit(item.id);
    afterNextRender(
      () => {
        const root = this.host.nativeElement;
        const buttons = root.querySelectorAll<HTMLElement>('.prize-remove button');
        const target =
          buttons[Math.min(index, buttons.length - 1)] ??
          root.querySelector<HTMLElement>('.prizes-title') ??
          root.querySelector<HTMLElement>('.preview-prizes-summary');
        target?.focus();
      },
      { injector: this.injector },
    );
  }
}
