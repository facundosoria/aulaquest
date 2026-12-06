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
  signal,
} from '@angular/core';
import { CdkDrag, CdkDropList } from '@angular/cdk/drag-drop';
import type { CdkDragDrop } from '@angular/cdk/drag-drop';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericInput,
  GenericItemIcon,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CodeFieldDirective } from '../../../../../../core/ui/code-field/code-field.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  ChestEditorFormValue,
  hasCustomChestRarities,
  moveChestEditorPrize,
  resetAllChestPrizeRarities,
  resetChestRarityWeights,
  validateChestRaritiesStep,
} from '../../../../data-access/chest-editor-form';
import {
  ChestRarityColumn,
  ChestRarityPrizeRow,
  ChestRaritiesView,
} from '../../../../data-access/chest-editor-rarities';
import {
  CHEST_RARITY_ORDER,
  ChestRarity,
  ChestRarityWeights,
  formatProbability,
} from '../../../../data-access/chest.models';
import {
  DIGIT_CHAR,
  MARKET_FIELD_LENGTH,
  MAX_CHEST_RARITY_WEIGHT,
} from '../../../../data-access/market-input-limits';
import { chestRarityLabelKey, chestRarityToken } from '../../../chest-rarity';
import { ItemArtComponent } from '../../../item-art/item-art.component';
import { CHEST_EDITOR_HELP_TOPICS } from '../../chest-editor-help';

let nextKeysHintId = 0;

/** Id of the drop list of a rarity, so the four columns connect with each other. */
function dropListId(rarity: ChestRarity): string {
  return `chest-rarity-drop-${rarity.toLowerCase()}`;
}

/**
 * Step 3 (Rarezas) of the chest editor wizard (Taiga #14155).
 * One column per rarity, from Common to Legendary, with its weight and its prizes. Each prize
 * starts in its suggested rarity (DEC-032) and moves with the arrow buttons or by dragging it to
 * another column; a moved prize stays where the professor put it until it goes back to its
 * suggestion. The probability of each prize is the one tpi-market shows (`ChestEvaluator`). The
 * rules live in the form model; this component only paints the view and emits the new values. A
 * published or deactivated chest shows the same columns, read only.
 */
@Component({
  selector: 'app-chest-step-rarities',
  standalone: true,
  imports: [
    CdkDrag,
    CdkDropList,
    CodeFieldDirective,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericInput,
    GenericItemIcon,
    GenericTooltip,
    HelpHintComponent,
    TPipe,
    ItemArtComponent,
  ],
  templateUrl: './chest-step-rarities.component.html',
  styleUrl: './chest-step-rarities.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestStepRaritiesComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly digitChar = DIGIT_CHAR;
  protected readonly weightLength = MARKET_FIELD_LENGTH.chestWeight;
  protected readonly help = CHEST_EDITOR_HELP_TOPICS;
  /** The line that tells a keyboard how to move a prize, read with each prize. */
  protected readonly keysHintId = `chest-rarity-keys-${nextKeysHintId++}`;
  protected readonly dropListIds = CHEST_RARITY_ORDER.map(dropListId);
  protected readonly dropListId = dropListId;
  protected readonly rarityToken = chestRarityToken;

  readonly form = input.required<ChestEditorFormValue>();
  /** The columns and the summary, from `chestRaritiesView`. */
  readonly view = input.required<ChestRaritiesView>();
  readonly isFrozen = input(false);
  /** Set once "Siguiente" was tried: the step shows its errors from then on. */
  readonly touched = input(false);

  readonly formChange = output<Partial<ChestEditorFormValue>>();

  /** Weights whose field lost the focus: their error shows from then on. */
  private readonly blurredWeights = signal<ReadonlySet<keyof ChestRarityWeights>>(new Set());

  /** The last thing the professor did that the live region reads: a prize moved, or a reset. */
  private readonly lastAction = signal<
    { readonly movedPrizeId: number } | { readonly text: string } | null
  >(null);

  /**
   * What the live region says. A move is read from the view, so it names the new rarity and the new
   * probability once the editor applied it ("Escudo pasó a Épica: 12,5 %.").
   */
  protected readonly announcement = computed<string>(() => {
    const action = this.lastAction();
    if (!action) return '';
    if ('text' in action) return action.text;
    const row = this.view()
      .columns.flatMap(column => column.rows)
      .find(candidate => candidate.prize.id === action.movedPrizeId);
    if (!row) return '';
    const params = { name: row.item.name, rarity: this.rarityLabel(row.prize.rarity) };
    return row.probability == null
      ? this.i18n.t('marketplace.chests.editor.rarities.movedNoDraw', params)
      : this.i18n.t('marketplace.chests.editor.rarities.moved', {
          ...params,
          probability: this.probabilityText(row),
        });
  });

  protected readonly errors = computed(() => validateChestRaritiesStep(this.form(), this.i18n));

  /** The step error, once "Siguiente" was tried: no rarity with prizes has weight. */
  protected readonly drawError = computed<string>(() =>
    this.touched() && !this.isFrozen() ? (this.errors().draw ?? '') : '',
  );

  protected readonly canResuggest = computed(() => hasCustomChestRarities(this.form()));

  protected weightError(column: ChestRarityColumn): string {
    const shown = this.touched() || this.blurredWeights().has(column.weightKey);
    return shown && !this.isFrozen() ? (this.errors().weights?.[column.weightKey] ?? '') : '';
  }

  protected weightBlurred(column: ChestRarityColumn): void {
    this.blurredWeights.update(keys => new Set(keys).add(column.weightKey));
  }

  protected weightChanged(column: ChestRarityColumn, raw: string): void {
    if (this.isFrozen()) return;
    // A new weight changes every probability: the last move is not news any more.
    this.lastAction.set(null);
    this.formChange.emit({
      rarityWeights: { ...this.form().rarityWeights, [column.weightKey]: raw },
    });
  }

  protected rarityLabel(rarity: ChestRarity | null | undefined): string {
    return this.i18n.t(chestRarityLabelKey(rarity));
  }

  /**
   * Share of the draw of the rarity, only the number. A rarity with no prizes or with weight 0 takes
   * no part in the draw and shows "0 %"; while a weight is not valid there is no draw, and "—".
   */
  protected columnShare(column: ChestRarityColumn): string {
    const locale = this.i18n.locale();
    if (column.rows.length === 0 || column.cannotBeDrawn) return formatProbability(0, locale);
    return column.shareHundredths == null
      ? '—'
      : formatProbability(column.shareHundredths / 100, locale);
  }

  protected countText(column: ChestRarityColumn): string {
    const count = column.rows.length;
    if (count === 0) return this.i18n.t('marketplace.chests.editor.rarities.countNone');
    return count === 1
      ? this.i18n.t('marketplace.chests.editor.preview.prizesCountOne')
      : this.i18n.t('marketplace.chests.editor.preview.prizesCountMany', { count });
  }

  protected probabilityText(row: ChestRarityPrizeRow): string {
    return row.probability == null ? '—' : formatProbability(row.probability, this.i18n.locale());
  }

  /** The rarity one step down (-1) or up (+1), or `null` at the end. */
  protected neighbour(rarity: ChestRarity, step: -1 | 1): ChestRarity | null {
    return CHEST_RARITY_ORDER[CHEST_RARITY_ORDER.indexOf(rarity) + step] ?? null;
  }

  protected moveLabel(row: ChestRarityPrizeRow, step: -1 | 1): string {
    const target = this.neighbour(row.prize.rarity, step);
    return this.i18n.t(
      step < 0
        ? 'marketplace.chests.editor.rarities.moveDown'
        : 'marketplace.chests.editor.rarities.moveUp',
      { name: row.item.name, rarity: this.rarityLabel(target ?? row.prize.rarity) },
    );
  }

  /**
   * Keys on a prize (#14228): ← and → move it to the rarity beside at once, and the focus stays on
   * it; ↑ and ↓ go to the prize above or below in the same column and stop at its ends.
   */
  protected prizeKeydown(event: KeyboardEvent, row: ChestRarityPrizeRow): void {
    if (this.isFrozen() || event.target !== event.currentTarget) return;
    const prize = event.currentTarget as HTMLElement;
    if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
      event.preventDefault();
      const sibling =
        event.key === 'ArrowUp' ? prize.previousElementSibling : prize.nextElementSibling;
      if (sibling instanceof HTMLElement && sibling.matches('.prize')) sibling.focus();
      return;
    }
    const step = event.key === 'ArrowLeft' ? -1 : event.key === 'ArrowRight' ? 1 : 0;
    if (!step) return;
    event.preventDefault();
    this.step(row, step);
  }

  /** ↑ and ↓ on a weight add or take 1, within 0 and the largest weight; an empty field counts as 0. */
  protected weightKeydown(column: ChestRarityColumn, event: KeyboardEvent): void {
    const step = event.key === 'ArrowUp' ? 1 : event.key === 'ArrowDown' ? -1 : 0;
    if (!step || this.isFrozen()) return;
    event.preventDefault();
    const raw = this.form().rarityWeights[column.weightKey].trim();
    const current = /^\d+$/.test(raw) ? Number(raw) : 0;
    const next = Math.min(MAX_CHEST_RARITY_WEIGHT, Math.max(0, current + step));
    if (String(next) !== raw) this.weightChanged(column, String(next));
  }

  /**
   * Moves the prize one rarity down or up with its arrow button. The keyboard goes to the moved
   * prize, not to its arrow, so its new probability shows (the arrows cover it while focused).
   */
  protected step(row: ChestRarityPrizeRow, step: -1 | 1): void {
    const target = this.neighbour(row.prize.rarity, step);
    if (!target) return;
    this.move(row, target);
  }

  /** Drops a dragged prize in another column. */
  protected dropped(event: CdkDragDrop<ChestRarity, ChestRarity, ChestRarityPrizeRow>): void {
    if (event.container === event.previousContainer) return;
    this.move(event.item.data, event.container.data);
  }

  protected resetAll(): void {
    if (this.isFrozen()) return;
    this.formChange.emit({ prizes: resetAllChestPrizeRarities(this.form()).prizes });
    this.lastAction.set({ text: this.i18n.t('marketplace.chests.editor.rarities.allResuggested') });
    // The button goes away with the last moved prize: the keyboard goes to "Restablecer pesos".
    this.focusAfterRender('.reset-weights button');
  }

  protected resetWeights(): void {
    if (this.isFrozen()) return;
    this.formChange.emit({ rarityWeights: resetChestRarityWeights(this.form()).rarityWeights });
    this.blurredWeights.set(new Set());
    this.lastAction.set({ text: this.i18n.t('marketplace.chests.editor.rarities.weightsReset') });
  }

  private move(row: ChestRarityPrizeRow, rarity: ChestRarity): void {
    if (this.isFrozen() || row.prize.rarity === rarity) return;
    this.formChange.emit({
      prizes: moveChestEditorPrize(this.form(), row.prize.id, rarity).prizes,
    });
    this.lastAction.set({ movedPrizeId: row.prize.id });
    this.focusAfterRender(`[data-prize="${row.prize.id}"]`);
  }

  /** Focuses the first of `selectors` that is there and enabled, after the next render. */
  private focusAfterRender(...selectors: string[]): void {
    afterNextRender(
      () => {
        const root = this.host.nativeElement;
        for (const selector of selectors) {
          const element = root.querySelector<HTMLElement>(selector);
          // A prize card takes the focus itself; a kit button, on its inner native button.
          const target = element?.matches('[tabindex]')
            ? element
            : (element?.querySelector<HTMLButtonElement>('button') ?? element);
          if (target && !(target as HTMLButtonElement).disabled) {
            target.focus();
            return;
          }
        }
      },
      { injector: this.injector },
    );
  }
}
