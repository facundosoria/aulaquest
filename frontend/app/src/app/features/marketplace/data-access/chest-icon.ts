import {
  ITEM_ICON_CHEST_KINDS,
  ItemIconVariant,
  ItemKind,
  itemIconVariantsFor,
} from '@2026-p4-fe/ui';

import { isItemTint, itemIconColorOf, type ItemIconColor, StoredItemIcon } from './item-icon';

/**
 * Chest drawings the professor picks from. The kit draws each one as its own kind, not as a `tier`
 * of one kind, so the stored `iconShape` is the 1-based position in this list.
 */
export const CHEST_ICON_KINDS = ITEM_ICON_CHEST_KINDS satisfies readonly ItemKind[];

/** Dictionary keys of the names of the drawings, in the order of `CHEST_ICON_KINDS`. */
export const CHEST_ICON_NAME_KEYS: readonly string[] = [
  'marketplace.chests.iconShapes.classic',
  'marketplace.chests.iconShapes.cheap',
  'marketplace.chests.iconShapes.iron',
  'marketplace.chests.iconShapes.emerald',
  'marketplace.chests.iconShapes.coins',
  'marketplace.chests.iconShapes.hearts',
];

/** Kit colour that looks like a drawing's own artwork, so the picker leaves it out. */
const LOOKALIKE_VARIANT: Readonly<Partial<Record<ItemKind, ItemIconVariant>>> = {
  chest: 'amber',
  'chest-emerald': 'emerald',
  'chest-coins': 'amber',
  'chest-hearts': 'crimson',
};

/** Icon of a chest as `GenericItemIcon` draws it, with the shape it was stored as. */
export interface ChestIcon {
  readonly shape: number;
  readonly kind: ItemKind;
  /** A kit palette or a free colour, like an item's. */
  readonly variant: ItemIconColor;
}

/**
 * Icon to draw for a chest: the stored one, or the classic chest while the backend does not send
 * it. A stored shape out of range is brought into it.
 * @param stored icon fields of the answer
 * @returns shape, kit kind and colour
 */
export function chestIconOf(stored: StoredItemIcon | null | undefined): ChestIcon {
  const shape = Math.min(
    CHEST_ICON_KINDS.length,
    Math.max(1, Math.round(stored?.iconShape ?? 1) || 1),
  );
  const variant = stored?.iconVariant;
  return {
    shape,
    kind: CHEST_ICON_KINDS[shape - 1],
    variant: itemIconColorOf(variant),
  };
}

/**
 * Colours the picker offers for a chest shape: the kit's list without the one that repeats the
 * drawing's own artwork, so no two options look the same.
 * @param shape chest shape
 * @returns variant ids, `default` first
 */
export function pickableChestVariants(shape: number): readonly ItemIconVariant[] {
  const { kind } = chestIconOf({ iconShape: shape });
  return itemIconVariantsFor(kind).filter(variant => variant !== LOOKALIKE_VARIANT[kind]);
}

/**
 * Colour a chest keeps when the professor moves to another shape: the same one, or `default` when
 * the new shape does not offer it, which looks the same on that drawing.
 * @param shape the new shape
 * @param variant the current colour
 * @returns the colour to keep
 */
export function chestVariantForShape(shape: number, variant: ItemIconColor): ItemIconColor {
  // A free colour fits every drawing: only a kit palette may be missing on the new one.
  if (isItemTint(variant)) return variant;
  return pickableChestVariants(shape).includes(variant) ? variant : 'default';
}
