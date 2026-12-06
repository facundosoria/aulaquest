import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  model,
  signal,
  viewChildren,
} from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericCheckbox,
  GenericIcon,
  GenericItemIcon,
  GenericSearchField,
  GenericSelect,
  type GenericSelectOption,
  type ItemIconVariant,
  type ItemKind,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type {
  BaseTemplate,
  CourseCatalogManageOffer,
} from '../../../marketplace/data-access/catalog-manage.models';
import { itemIconOf } from '../../../marketplace/data-access/item-icon';
import { ITEM_EFFECTS, type ItemEffect } from '../../data-access/roadmap/roadmap.models';
import { foldText } from '../../../../core/utils/fold-text';

/** Market item types a challenge can restrict; a life is used outside the attempt. */
export const ALLOWED_ITEM_TYPES = ['SHIELD', 'BOOST_XP', 'BOOST_COINS'] as const;
export type AllowedItemType = (typeof ALLOWED_ITEM_TYPES)[number];
type ItemTypeFilter = 'ALL' | AllowedItemType;

/** Motor effect behind each item type, and back. */
const EFFECT_OF_TYPE: Record<AllowedItemType, ItemEffect> = {
  SHIELD: 'ABSORB_FAILURE',
  BOOST_XP: 'XP_MULTIPLIER',
  BOOST_COINS: 'COIN_MULTIPLIER',
};
export const TYPE_OF_EFFECT: Record<ItemEffect, AllowedItemType> = {
  ABSORB_FAILURE: 'SHIELD',
  XP_MULTIPLIER: 'BOOST_XP',
  COIN_MULTIPLIER: 'BOOST_COINS',
};
/** Kit sprite of each item type, for the list and anything else that draws an allowed item. */
export const KIND_OF_TYPE: Record<AllowedItemType, ItemKind> = {
  SHIELD: 'shield',
  BOOST_XP: 'xp-boost',
  BOOST_COINS: 'coins-boost',
};

/** One row of the list: a course offer, or a bare effect while the course has no offers. */
export interface AllowedItemRow {
  key: string;
  effect: ItemEffect;
  type: AllowedItemType;
  name: string;
  effectLabel: string;
  kind: ItemKind;
  tier?: number;
  variant?: ItemIconVariant;
}

function isAllowedItemType(value: string): value is AllowedItemType {
  return (ALLOWED_ITEM_TYPES as readonly string[]).includes(value);
}

/**
 * Items a challenge node lets the student use, listed like the challenge catalog of the same
 * editor: searchable by name, filterable by type and with a "select all" toggle on top.
 *
 * The node stores Motor effects, not offers, so two offers with the same effect are ticked and
 * unticked together. With no course offers the list falls back to one row per effect.
 */
@Component({
  selector: 'app-allowed-items-picker',
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericCheckbox,
    GenericIcon,
    GenericItemIcon,
    GenericSearchField,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './allowed-items-picker.component.html',
  styleUrl: './allowed-items-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[class.fill]': 'fill()',
    '[class.no-effect]': '!showEffect()',
    '[class.cards]': "layout() === 'cards'",
  },
})
export class AllowedItemsPickerComponent {
  private readonly i18n = inject(I18nPort);

  /** Offers of the course catalog; the ones without a Motor effect are left out. */
  readonly offers = input<readonly CourseCatalogManageOffer[]>([]);
  /**
   * Every item the market can sell (its base templates). When given, the list shows them instead
   * of the course offers: what a challenge allows is a kind of item, whatever the course stocks.
   */
  readonly templates = input<readonly BaseTemplate[]>([]);
  /**
   * The list takes the height its host gives it instead of its own cap, for a page that lays the
   * picker in a panel of fixed height. In a dialog it keeps the cap and scrolls inside.
   */
  readonly fill = input(false);
  /** Whether each row says what the item does; a compact panel leaves it to the type. */
  readonly showEffect = input(true);
  /**
   * `table` lists the items in rows with column titles; `cards` shows them as a grid of cards
   * (name over type) with the ticked count beside «select all», as the new challenge wizard does.
   */
  readonly layout = input<'table' | 'cards'>('table');
  /** Effects the node allows. */
  readonly selected = model<ItemEffect[]>([]);
  /** Read-only / disabled: search and filters keep working while selection cannot change. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /**
   * Effects the linked challenge allows, so the node can only narrow them (issue #1954): `null`
   * offers every effect, `[]` means the challenge takes no item, and a list leaves the rest out.
   */
  readonly availableEffects = input<readonly ItemEffect[] | null>(null);

  /** Whether the challenge takes no item at all, so nothing here can be ticked. */
  readonly noneAvailable = computed(() => this.availableEffects()?.length === 0);

  /** Whether some effect of the list cannot be allowed, to explain why its rows are off. */
  readonly someUnavailable = computed(() => this.rows().some(row => !this.isAvailable(row)));

  readonly search = signal('');
  readonly typeFilter = signal<ItemTypeFilter>('ALL');

  /** Every row the list can show, before the filters. */
  readonly rows = computed<AllowedItemRow[]>(() => {
    this.i18n.lang();
    const fromTemplates = this.templates().flatMap(template => {
      if (!isAllowedItemType(template.itemType)) return [];
      const effect = EFFECT_OF_TYPE[template.itemType];
      const icon = itemIconOf(template.itemType, null, template.defaultConfiguration);
      return [
        {
          key: `template-${template.templateId}`,
          effect,
          type: template.itemType,
          name: template.name,
          effectLabel:
            template.defaultConfiguration.effectSummary ??
            this.i18n.t(`entityEditor.itemEffects.${effect}`),
          kind: KIND_OF_TYPE[template.itemType],
          tier: icon.shape,
          variant: icon.variant,
        },
      ];
    });
    if (fromTemplates.length) return fromTemplates;
    const fromOffers = this.offers().flatMap(offer => {
      if (!isAllowedItemType(offer.itemType)) return [];
      const effect = EFFECT_OF_TYPE[offer.itemType];
      return [
        {
          key: `offer-${offer.id}`,
          effect,
          type: offer.itemType,
          name: offer.customName,
          effectLabel: offer.effectSummary ?? this.i18n.t(`entityEditor.itemEffects.${effect}`),
          kind: KIND_OF_TYPE[offer.itemType],
          tier: offer.icon.shape,
          variant: offer.icon.variant,
        },
      ];
    });
    if (fromOffers.length) return fromOffers;
    return ITEM_EFFECTS.map(effect => {
      const type = TYPE_OF_EFFECT[effect];
      return {
        key: `effect-${effect}`,
        effect,
        type,
        name: this.i18n.t(`entityEditor.itemList.types.${type}`),
        effectLabel: this.i18n.t(`entityEditor.itemEffects.${effect}`),
        kind: KIND_OF_TYPE[type],
      };
    });
  });

  /** Rows that pass the name search and the type filter, ordered by type and then by name. */
  readonly filteredRows = computed(() => {
    const query = foldText(this.search().trim());
    const type = this.typeFilter();
    return this.rows()
      .filter(row => (type === 'ALL' || row.type === type) && foldText(row.name).includes(query))
      .sort(
        (a, b) =>
          ALLOWED_ITEM_TYPES.indexOf(a.type) - ALLOWED_ITEM_TYPES.indexOf(b.type) ||
          a.name.localeCompare(b.name),
      );
  });

  readonly filtersActive = computed(
    () => this.search().trim() !== '' || this.typeFilter() !== 'ALL',
  );

  /**
   * Effects of the rows on screen that the challenge allows; "select all" acts on them, like the
   * filters show, and never ticks one the challenge leaves out.
   */
  readonly visibleEffects = computed(() => [
    ...new Set(
      this.filteredRows()
        .filter(row => this.isAvailable(row))
        .map(row => row.effect),
    ),
  ]);

  /** Ticked only while every row on screen is, so it follows the rows ticked by hand. */
  readonly allSelected = computed(() => {
    const selected = this.selected();
    const visible = this.visibleEffects();
    return visible.length > 0 && visible.every(effect => selected.includes(effect));
  });

  /** Items ticked out of every item listed, before the filters: «3 of 3 allowed». */
  readonly allowedCount = computed(() => {
    this.i18n.lang();
    const rows = this.rows();
    const selected = this.selected();
    return this.i18n.t('entityEditor.itemList.allowedCount', {
      count: rows.filter(row => selected.includes(row.effect)).length,
      total: rows.length,
    });
  });

  readonly typeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    // Without its visible label (cards), «Todos» says what it filters: «Todos los tipos».
    const all = this.layout() === 'cards' ? 'entityEditor.itemList.allTypes' : null;
    return (['ALL', ...ALLOWED_ITEM_TYPES] as const).map(value => ({
      value,
      label: this.i18n.t(value === 'ALL' && all ? all : `entityEditor.itemList.types.${value}`),
    }));
  });

  private readonly optionButtons = viewChildren<ElementRef<HTMLButtonElement>>('option');
  /** Row the teacher last focused; the list is a single tab stop that comes back to it. */
  private readonly activeKey = signal<string | null>(null);

  /** Row that takes the tab stop: the focused one while it is listed, otherwise the first. */
  readonly focusKey = computed(() => {
    const rows = this.filteredRows();
    const active = this.activeKey();
    return rows.some(row => row.key === active) ? active : (rows[0]?.key ?? null);
  });

  tabIndexOf(row: AllowedItemRow): number {
    return row.key === this.focusKey() ? 0 : -1;
  }

  onOptionFocus(row: AllowedItemRow): void {
    this.activeKey.set(row.key);
  }

  /**
   * Listbox keyboard pattern: arrows move one row, Home and End jump to the ends. Space and Enter
   * already toggle the focused row, since every option is a button.
   */
  onListKeydown(event: KeyboardEvent): void {
    const rows = this.filteredRows();
    const current = rows.findIndex(row => row.key === this.focusKey());
    let next: number;
    switch (event.key) {
      case 'ArrowDown':
        next = Math.min(current + 1, rows.length - 1);
        break;
      case 'ArrowUp':
        next = Math.max(current - 1, 0);
        break;
      case 'Home':
        next = 0;
        break;
      case 'End':
        next = rows.length - 1;
        break;
      default:
        return;
    }
    event.preventDefault();
    this.activeKey.set(rows[next].key);
    this.optionButtons()[next]?.nativeElement.focus();
  }

  isSelected(row: AllowedItemRow): boolean {
    return this.selected().includes(row.effect);
  }

  /** Whether the challenge lets the node allow this row's effect. */
  isAvailable(row: AllowedItemRow): boolean {
    const available = this.availableEffects();
    return available === null || available.includes(row.effect);
  }

  /**
   * Ticks or unticks a row. A row the challenge leaves out cannot be ticked; one a node saved
   * before the challenge changed can still be unticked, and opening the editor never drops it.
   */
  toggle(row: AllowedItemRow): void {
    if (this.disabled()) return;
    if (!this.isAvailable(row) && !this.isSelected(row)) return;
    this.selected.update(current =>
      current.includes(row.effect)
        ? current.filter(effect => effect !== row.effect)
        : [...current, row.effect],
    );
  }

  /**
   * Ticking adds the effects on screen and unticking removes them. Without filters, unticking
   * clears the whole selection, so no effect missing from the course catalog stays allowed.
   */
  setAll(checked: boolean): void {
    if (this.disabled()) return;
    const visible = this.visibleEffects();
    if (checked) {
      this.selected.update(current => [...new Set([...current, ...visible])]);
    } else if (!this.filtersActive()) {
      this.selected.set([]);
    } else {
      this.selected.update(current => current.filter(effect => !visible.includes(effect)));
    }
  }

  setTypeFilter(value: string): void {
    if (value === 'ALL' || isAllowedItemType(value)) this.typeFilter.set(value);
  }
}
