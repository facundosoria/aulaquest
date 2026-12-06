import { NgTemplateOutlet } from '@angular/common';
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
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericItemIcon,
  GenericOfferCard,
  GenericOfferFact,
  GenericPagination,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSearchField,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { CodeFieldDirective } from '../../../../../../core/ui/code-field/code-field.directive';
import { ItemType } from '../../../../data-access/catalog-manage.models';
import { CHEST_COIN_PRIZES_ENABLED } from '../../../../data-access/chest-coin-prizes.flag';
import { CHEST_XP_PRIZES_ENABLED } from '../../../../data-access/chest-xp-prizes.flag';
import {
  ChestEditorFormValue,
  MAX_CHEST_PRIZES,
  isChestEditorCoinsPrize,
  isChestEditorXpPrize,
  parseChestCoinAmount,
  parseChestXpAmount,
  validateChestPrizesStep,
} from '../../../../data-access/chest-editor-form';
import { chestPrizeLabel } from '../../../../data-access/chest-prize-display';
import { ChestOfferOption } from '../../../../data-access/chest-prize-offers';
import { ChestRaritiesView } from '../../../../data-access/chest-editor-rarities';
import {
  ChestRarity,
  formatProbability,
  suggestRarity,
} from '../../../../data-access/chest.models';
import { DIGIT_CHAR, MARKET_FIELD_LENGTH } from '../../../../data-access/market-input-limits';
import { OfferPicker } from '../../../../data-access/offer-picker';
import { CatalogOfferView } from '../../../catalog-offer/catalog-offer-view';
import { chestRarityBadgeStyle, chestRarityLabelKey, chestRarityTone } from '../../../chest-rarity';
import { ItemArtComponent } from '../../../item-art/item-art.component';
import { ManageMarketFrameComponent } from '../../../manage-market-frame/manage-market-frame.component';
import { CHEST_EDITOR_HELP_TOPICS } from '../../chest-editor-help';

/** One already-added coin or XP prize of the chest shown under its card. */
export interface AddedPrizeView {
  readonly id: number;
  readonly name: string;
  readonly rarity: ChestRarity;
}

/** One course offer of the prize grid: the offer as a prize and its catalog card. */
export interface ChestPickerOffer {
  readonly option: ChestOfferOption;
  readonly view: CatalogOfferView;
}

/** One card of the grid, resolved for the current editor state. */
interface ChestPickerCard {
  readonly offer: ChestPickerOffer;
  /** How many prizes of the chest come from this offer. */
  readonly count: number;
  readonly hint: string;
  readonly facts: GenericOfferFact[];
  /** Cannot be added: the chest is full. */
  readonly locked: boolean;
}

/** Offers per page: six fit the grid without page scroll at 1366×768 (US-14145 CA3). */
export const CHEST_PRIZE_PAGE_SIZE = 6;

/** Cards or list, remembered per browser like the other lists of the market. */
const VIEW_STORAGE_KEY = 'tpi.view.marketplace';

const ITEM_TYPES: readonly ItemType[] = ['LIFE', 'SHIELD', 'BOOST_XP', 'BOOST_COINS'];

let nextKeysHintId = 0;
/**
 * Step 2 (Premios) of the chest editor wizard (Taiga #14154).
 * A grid of the course offers that can be a prize, searched, filtered by type and paged by the
 * server (`purpose=CHEST_PRIZE`, tpi-market#353): a click adds the offer as a prize and another
 * takes it out. Offers that cannot be prizes are not listed; a fixed note says so. A published or
 * deactivated chest shows no grid: its prizes are fixed.
 */
@Component({
  selector: 'app-chest-step-prizes',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    CodeFieldDirective,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericIcon,
    GenericInput,
    GenericItemIcon,
    GenericOfferCard,
    GenericPagination,
    GenericRadioGroup,
    GenericSearchField,
    GenericSkeleton,
    GenericViewToggle,
    HelpHintComponent,
    ManageMarketFrameComponent,
    RouterLink,
    TPipe,
    ItemArtComponent,
  ],
  templateUrl: './chest-step-prizes.component.html',
  styleUrl: './chest-step-prizes.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestStepPrizesComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  protected readonly maxPrizes = MAX_CHEST_PRIZES;
  protected readonly pageSize = CHEST_PRIZE_PAGE_SIZE;
  /** Whether the professor can add coins prizes (DEC-035 H6). */
  protected readonly coinPrizesEnabled = inject(CHEST_COIN_PRIZES_ENABLED);
  protected readonly coinAmountLength = MARKET_FIELD_LENGTH.chestCoinPrize;
  /** Whether the professor can add XP prizes (DEC-033). */
  protected readonly xpPrizesEnabled = inject(CHEST_XP_PRIZES_ENABLED);
  protected readonly xpAmountLength = MARKET_FIELD_LENGTH.chestXpPrize;
  protected readonly digitChar = DIGIT_CHAR;
  protected readonly help = CHEST_EDITOR_HELP_TOPICS;
  /** The line that tells a keyboard how to go through the grid, read with each button. */
  protected readonly keysHintId = `chest-prize-keys-${nextKeysHintId++}`;

  readonly form = input.required<ChestEditorFormValue>();
  /**
   * The server page behind the grid: its search, type and page are bound here, and its state
   * (loading, failure, total) picks what the grid shows.
   */
  readonly picker = input<OfferPicker | null>(null);
  /** The offers of the visible page, with their catalog card. */
  readonly offers = input<readonly ChestPickerOffer[]>([]);
  readonly isFrozen = input(false);
  /** The prizes by rarity with their probability: what a frozen chest lists, to read only. */
  readonly view = input<ChestRaritiesView | null>(null);
  readonly touched = input(false);

  /**
   * The prizes of a chest whose prizes are frozen, by rarity from Legendary to Common, as the chest
   * detail lists them: they cannot change, but the professor still sees what the chest gives.
   */
  protected readonly frozenGroups = computed(() => {
    const view = this.view();
    if (!view) return [];
    this.i18n.lang();
    const locale = this.i18n.locale();
    return [...view.columns]
      .reverse()
      .filter(column => column.rows.length > 0)
      .map(column => ({
        rarity: column.rarity,
        label: this.i18n.t(chestRarityLabelKey(column.rarity)),
        tone: chestRarityTone(column.rarity),
        style: chestRarityBadgeStyle(column.rarity),
        share:
          column.cannotBeDrawn || column.shareHundredths == null || column.weight == null
            ? this.i18n.t('marketplace.chests.manage.detail.groups.notDrawn')
            : this.i18n.t('marketplace.chests.manage.detail.groups.share', {
                weight: column.weight,
                share: formatProbability(column.shareHundredths / 100, locale),
              }),
        rows: column.rows.map(row => ({
          id: row.prize.id,
          item: row.item,
          probability: row.probability == null ? '—' : formatProbability(row.probability, locale),
        })),
      }));
  });
  /** A side panel has no room for cards: the offers go in rows, whatever the saved view is. */
  readonly compact = input(false);
  /** Where the professor creates an offer when the course has none to give. */
  readonly createOfferLink = input<readonly (string | number)[] | null>(null);

  /** The professor adds or takes out an offer. */
  readonly offerToggled = output<number>();
  /** The professor adds a coins prize, of this amount. */
  readonly coinsPrizeAdded = output<number>();
  /** The professor adds an XP prize, of this amount. */
  readonly xpPrizeAdded = output<number>();
  /** The professor removes a prize by its editor id. */
  readonly prizeRemoved = output<number>();

  /** What the professor typed in the coins amount, kept until it is added. */
  readonly coinAmount = signal('');
  /** Set when "Agregar" finds the amount invalid, so its error shows. */
  private readonly coinAmountTried = signal(false);

  protected readonly parsedCoinAmount = computed(() => parseChestCoinAmount(this.coinAmount()));

  protected readonly coinAmountError = computed(() =>
    this.parsedCoinAmount() == null && (this.coinAmountTried() || this.coinAmount().trim() !== '')
      ? this.i18n.t('marketplace.chests.manage.form.coinAmountError')
      : '',
  );

  /** "Rareza sugerida" of the typed amount at the current price, as an offer card shows it. */
  protected readonly coinAmountHint = computed(() =>
    this.suggestedHint(this.parsedCoinAmount(), 'marketplace.chests.manage.form.coinAmountHint'),
  );

  /** What the professor typed in the XP amount, kept until it is added. */
  readonly xpAmount = signal('');
  /** Set when "Agregar XP" finds the amount invalid, so its error shows. */
  private readonly xpTried = signal(false);

  protected readonly parsedXpAmount = computed(() => parseChestXpAmount(this.xpAmount()));

  protected readonly xpAmountError = computed(() =>
    this.parsedXpAmount() == null && (this.xpTried() || this.xpAmount().trim() !== '')
      ? this.i18n.t('marketplace.chests.manage.form.xpAmountError')
      : '',
  );

  /** "Rareza sugerida" of the typed XP at the current price, one XP judged as one coin. */
  protected readonly xpAmountHint = computed(() =>
    this.suggestedHint(this.parsedXpAmount(), 'marketplace.chests.manage.form.xpAmountHint'),
  );

  /** Already added coins prizes of the chest, shown with a remove button under the card. */
  protected readonly coinPrizes = computed<readonly AddedPrizeView[]>(() =>
    this.form()
      .prizes.filter(isChestEditorCoinsPrize)
      .map(prize => ({
        id: prize.id,
        name: chestPrizeLabel({ rewardKind: 'COINS', coinAmount: prize.coinAmount }, '', this.i18n),
        rarity: prize.rarity,
      })),
  );

  /** Already added XP prizes of the chest, shown with a remove button under the card. */
  protected readonly xpPrizes = computed<readonly AddedPrizeView[]>(() =>
    this.form()
      .prizes.filter(isChestEditorXpPrize)
      .map(prize => ({
        id: prize.id,
        name: chestPrizeLabel({ rewardKind: 'XP', xpAmount: prize.xpAmount }, '', this.i18n),
        rarity: prize.rarity,
      })),
  );

  protected readonly rarityTone = chestRarityTone;
  protected readonly rarityBadgeStyle = chestRarityBadgeStyle;

  protected rarityLabel(rarity: ChestRarity): string {
    return this.i18n.t(chestRarityLabelKey(rarity));
  }

  /** What the search field shows: the typed text, sent to the server once the typing stops. */
  readonly search = computed(() => this.picker()?.term() ?? '');
  /** Item type the grid shows, or `''` for every type. */
  readonly typeFilter = computed(() => this.picker()?.itemType() ?? '');
  readonly page = computed(() => this.picker()?.page() ?? 0);
  readonly viewMode = signal<ViewMode>(readPersistedViewMode(VIEW_STORAGE_KEY, 'cards'));
  /** The view on screen: rows in a compact panel, else the one the professor chose. */
  readonly shownView = computed<ViewMode>(() => (this.compact() ? 'list' : this.viewMode()));

  protected readonly error = computed<string>(() =>
    this.touched() ? (validateChestPrizesStep(this.form(), this.i18n).prizes ?? '') : '',
  );

  protected readonly full = computed(() => this.form().prizes.length >= MAX_CHEST_PRIZES);

  /** Offers that match the search and the type, as the server counted them. */
  protected readonly total = computed(() => this.picker()?.total() ?? this.offers().length);

  /** Nothing to show yet: the first page of this search is still on its way. */
  protected readonly loadingFirst = computed(
    () => !!this.picker()?.loading() && this.picker()?.total() === undefined,
  );

  /**
   * The offers could not be read. The step says so with its own words and a retry: a backend
   * `detail` never reaches the professor (AGENTS.md FORBIDDEN #12).
   */
  protected readonly loadFailed = computed(() => !!this.picker()?.error());

  /**
   * The course has no offer that can be a prize: the server found none without search or type.
   * Not while a request runs: right after the filters are cleared, the total is still the one of
   * the filtered answer, and the toolbar must stay so the search keeps its focus.
   */
  protected readonly noneEligible = computed(
    () => !this.picker()?.loading() && this.total() === 0 && (this.picker()?.unfiltered() ?? true),
  );

  /** One placeholder card per offer of a page while the first one loads. */
  protected readonly placeholders = Array.from({ length: CHEST_PRIZE_PAGE_SIZE }, (_, i) => i);

  protected readonly typeOptions = computed<GenericRadioOption[]>(() => [
    { value: '', label: this.i18n.t('marketplace.chests.editor.prizes.typeAll') },
    ...ITEM_TYPES.map(type => ({
      value: type,
      label: this.i18n.t(`marketplace.chests.editor.prizes.types.${type}`),
    })),
  ]);

  private readonly counts = computed<ReadonlyMap<number, number>>(() => {
    const counts = new Map<number, number>();
    for (const prize of this.form().prizes) {
      if (prize.sourceOfferId != null) {
        counts.set(prize.sourceOfferId, (counts.get(prize.sourceOfferId) ?? 0) + 1);
      }
    }
    return counts;
  });

  protected readonly cards = computed<readonly ChestPickerCard[]>(() =>
    this.offers().map(offer => this.cardOf(offer)),
  );

  /** Offer whose button the keyboard was last on in the grid. */
  protected readonly activeOfferId = signal<number | null>(null);

  /**
   * The one button of the grid that Tab reaches: the last one the keyboard was on while it is on
   * the page and enabled, else the first enabled one.
   */
  protected readonly tabStopId = computed<number | null>(() => {
    const enabled = this.cards().filter(card => !card.locked);
    const active = this.activeOfferId();
    return (
      enabled.find(card => card.offer.option.id === active)?.offer.option.id ??
      enabled[0]?.offer.option.id ??
      null
    );
  });

  /** The picker sends the term once the typing stops and goes back to the first page itself. */
  onSearch(value: string): void {
    this.picker()?.term.set(value);
  }

  onTypeFilter(value: string | null | undefined): void {
    this.picker()?.itemType.set(ITEM_TYPES.find(type => type === value));
  }

  onPage(page: number): void {
    this.picker()?.page.set(page);
  }

  /** Clears the search and the type, and moves the focus to the search: the button goes away. */
  clearFilters(): void {
    this.picker()?.term.set('');
    this.picker()?.itemType.set(undefined);
    afterNextRender(
      () =>
        this.host.nativeElement.querySelector<HTMLElement>('generic-search-field input')?.focus(),
      { injector: this.injector },
    );
  }

  protected onCoinAmountChange(value: string): void {
    this.coinAmount.set(value);
    this.coinAmountTried.set(false);
  }

  /** Adds the typed amount as a coins prize and clears the field; an invalid one shows its error. */
  protected addCoins(): void {
    if (this.isFrozen() || this.full()) return;
    const amount = this.parsedCoinAmount();
    if (amount == null) {
      this.coinAmountTried.set(true);
      return;
    }
    this.coinsPrizeAdded.emit(amount);
    this.coinAmount.set('');
    this.coinAmountTried.set(false);
  }

  protected onXpAmountChange(value: string): void {
    this.xpAmount.set(value);
    this.xpTried.set(false);
  }

  /** Adds the typed amount as an XP prize and clears the field; an invalid one shows its error. */
  protected addXp(): void {
    if (this.isFrozen() || this.full()) return;
    const amount = this.parsedXpAmount();
    if (amount == null) {
      this.xpTried.set(true);
      return;
    }
    this.xpPrizeAdded.emit(amount);
    this.xpAmount.set('');
    this.xpTried.set(false);
  }

  /** Removes an already added coin or XP prize by its editor id. */
  protected removePrize(prizeId: number, kind: 'COINS' | 'XP'): void {
    if (this.isFrozen()) return;
    this.prizeRemoved.emit(prizeId);
    afterNextRender(
      () => {
        const selector = kind === 'COINS' ? '.coins-card' : '.xp-card';
        const cardEl = this.host.nativeElement.querySelector<HTMLElement>(selector);
        if (!cardEl) return;
        const remainingButtons = cardEl.querySelectorAll<HTMLElement>('.prize-remove button');
        const target =
          remainingButtons[remainingButtons.length - 1] ??
          cardEl.querySelector<HTMLElement>('generic-input input') ??
          cardEl.querySelector<HTMLElement>('input');
        target?.focus();
      },
      { injector: this.injector },
    );
  }

  /** The suggested rarity of a valid amount at a valid price, else the field's own hint. */
  private suggestedHint(amount: number | null, fallbackKey: string): string {
    const price = Number(this.form().coinPrice);
    return amount != null && Number.isInteger(price) && price > 0
      ? this.i18n.t('marketplace.chests.editor.prizes.suggested', {
          rarity: this.i18n.t(chestRarityLabelKey(suggestRarity(amount, price))),
        })
      : this.i18n.t(fallbackKey);
  }

  protected toggle(card: ChestPickerCard): void {
    if (this.isFrozen() || card.locked) return;
    this.offerToggled.emit(card.offer.option.id);
  }

  protected toggleLabel(card: ChestPickerCard): string {
    return this.i18n.t(
      card.count > 0
        ? 'marketplace.chests.editor.prizes.removeAria'
        : 'marketplace.chests.editor.prizes.addAria',
      { name: card.offer.option.name },
    );
  }

  /**
   * Arrow keys in the grid (#14228): ← and → go to the offer before or after, ↑ and ↓ to the one in
   * the row above or below, Home and End to the first and the last. A disabled offer is skipped,
   * and at an end the focus stays. Enter and Space are the button's own.
   */
  protected gridKeydown(event: KeyboardEvent): void {
    const from = event.currentTarget as HTMLButtonElement;
    const buttons = Array.from(
      from.closest('ul')?.querySelectorAll<HTMLButtonElement>('button[data-offer]') ?? [],
    );
    const index = buttons.indexOf(from);
    const columns = this.shownView() === 'list' ? 1 : gridColumns(buttons);
    const moves: Readonly<Record<string, number>> = {
      ArrowLeft: -1,
      ArrowRight: 1,
      ArrowUp: -columns,
      ArrowDown: columns,
    };
    let target: HTMLButtonElement | undefined;
    if (event.key === 'Home') target = buttons.find(button => !button.disabled);
    else if (event.key === 'End') target = [...buttons].reverse().find(button => !button.disabled);
    else if (moves[event.key] !== undefined) {
      const step = moves[event.key];
      for (let next = index + step; next >= 0 && next < buttons.length; next += step) {
        if (!buttons[next].disabled) {
          target = buttons[next];
          break;
        }
      }
    } else return;
    event.preventDefault();
    target?.focus();
  }

  protected onViewModeChange(mode: ViewMode): void {
    this.viewMode.set(mode);
    persistViewMode(VIEW_STORAGE_KEY, mode);
  }

  private cardOf(offer: ChestPickerOffer): ChestPickerCard {
    const count = this.counts().get(offer.option.id) ?? 0;
    const facts: GenericOfferFact[] = [offer.view.stock];
    const paused = offer.option.state === 'INACTIVE';
    const hint =
      count > 1
        ? this.i18n.t('marketplace.chests.editor.prizes.repeated', { count })
        : count === 0 && paused
          ? this.i18n.t('marketplace.chests.editor.prizes.pausedReason')
          : '';
    // An offer that is already a prize can always be taken out, even when paused or full.
    const locked = count === 0 && (this.full() || paused);
    return { offer, count, hint, facts, locked };
  }
}

/** How many offers sit in each row of the grid: those on the same line as the first one. */
function gridColumns(buttons: readonly HTMLElement[]): number {
  const cells = buttons.map(button => button.closest('li') ?? button);
  const top = cells[0]?.getBoundingClientRect().top;
  const sameRow = cells.filter(cell => cell.getBoundingClientRect().top === top).length;
  return Math.max(1, sameRow);
}
