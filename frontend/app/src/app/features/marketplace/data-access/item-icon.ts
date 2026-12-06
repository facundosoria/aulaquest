import { ItemIconVariant, isItemIconVariant, itemIconVariantsFor } from '@2026-p4-fe/ui';

import { ItemType } from './catalog-manage.models';

/**
 * Icon of an item as `GenericItemIcon` draws it: the shape the professor picked (the kit's
 * `tier`) and its colour (the kit's `variant`), stored with the offer and copied to orders,
 * goals and auctions (DEC-046).
 */
export interface ItemIcon {
  readonly shape: number;
  readonly variant: ItemIconColor;
}

/** A colour the professor mixed freely, `#rrggbb`; stored in the same `iconVariant` field. */
export type ItemTint = `#${string}`;

/** Colour of an item's icon: one of the kit's palettes or a free tint. */
export type ItemIconColor = ItemIconVariant | ItemTint;

const TINT_PATTERN = /^#[0-9a-f]{6}$/i;

/**
 * Whether a colour is a free tint (`#rrggbb`) rather than one of the kit's palettes.
 * @param value the stored or picked colour
 * @returns true for a six-digit hex colour
 */
export function isItemTint(value: unknown): value is ItemTint {
  return typeof value === 'string' && TINT_PATTERN.test(value);
}

/**
 * Colour to draw from a stored value: a kit palette, a free tint (in lower case), or `default`.
 * @param value `iconVariant` as the backend sends it
 * @returns a colour the item icons can draw
 */
export function itemIconColorOf(value: unknown): ItemIconColor {
  if (isItemIconVariant(value)) return value;
  return isItemTint(value) ? (value.toLowerCase() as ItemTint) : 'default';
}

/** Icon fields as tpi-market sends them, after the case converter; absent on an older backend. */
export interface StoredItemIcon {
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
}

/** Item strength the shape was computed from before it was stored. */
export interface ItemIconStrength {
  readonly charges?: number | null;
  readonly livesGranted?: number | null;
  readonly multiplier?: number | null;
}

/** Shapes the kit draws for each item type. */
export const MAX_ICON_SHAPE: Readonly<Record<ItemType, number>> = {
  SHIELD: 4,
  LIFE: 3,
  BOOST_XP: 3,
  BOOST_COINS: 3,
  // The kit draws one AI token whatever the tier.
  AI_CREDITS: 1,
  // A skin is drawn with the IDE robot (RobotSkinIconComponent), not with a kit sprite.
  ROBOT_SKIN: 1,
};

/** Kit colour that looks like each type's own artwork, so the picker leaves it out. */
const LOOKALIKE_VARIANT: Readonly<Partial<Record<ItemType, ItemIconVariant>>> = {
  SHIELD: 'azure',
  LIFE: 'crimson',
  BOOST_XP: 'amethyst',
  BOOST_COINS: 'amber',
};

const KIT_KINDS = {
  SHIELD: 'shield',
  LIFE: 'heart',
  BOOST_XP: 'xp-boost',
  BOOST_COINS: 'coins-boost',
  AI_CREDITS: 'ai-token',
  // Never drawn: a skin card shows the recoloured robot; the kit still needs a kind.
  ROBOT_SKIN: 'shield',
} as const satisfies Record<ItemType, string>;

function clampShape(value: number, max: number): number {
  return Math.min(max, Math.max(1, Math.round(value) || 1));
}

/**
 * Shape an item had before the professor could pick it: it grew with the item's strength. The
 * migration of the stored offers fills the same value, so it is the fallback for an answer without
 * `iconShape`.
 * @param itemType item type
 * @param config the item's configuration, when known
 * @returns shield by charges (up to 4), life by lives (up to 3), boosts by multiplier
 */
export function derivedIconShape(itemType: ItemType, config?: ItemIconStrength | null): number {
  switch (itemType) {
    case 'SHIELD':
      return clampShape(config?.charges ?? 1, MAX_ICON_SHAPE.SHIELD);
    case 'LIFE':
      return clampShape(config?.livesGranted ?? 1, MAX_ICON_SHAPE.LIFE);
    case 'BOOST_XP':
    case 'BOOST_COINS': {
      const multiplier = config?.multiplier ?? 1;
      return multiplier <= 1.25 ? 1 : multiplier <= 1.75 ? 2 : 3;
    }
    case 'AI_CREDITS':
    case 'ROBOT_SKIN':
      return 1;
  }
}

/**
 * Icon to draw for an item: the stored one, or the derived shape and `default` while the backend
 * does not send it. A stored shape out of the type's range is brought into it.
 * @param itemType item type; when unknown, the stored shape (up to the widest range, 4) or 1
 * @param stored icon fields of the answer
 * @param config the item's configuration, for the fallback shape
 * @returns shape and colour for `GenericItemIcon`
 */
export function itemIconOf(
  itemType: ItemType | null | undefined,
  stored: StoredItemIcon | null | undefined,
  config?: ItemIconStrength | null,
): ItemIcon {
  const variant = stored?.iconVariant;
  const shape = stored?.iconShape;
  return {
    shape: !itemType
      ? clampShape(shape ?? 1, MAX_ICON_SHAPE.SHIELD)
      : typeof shape === 'number'
        ? clampShape(shape, MAX_ICON_SHAPE[itemType])
        : derivedIconShape(itemType, config),
    variant: itemIconColorOf(variant),
  };
}

/**
 * Colours the picker offers for a type: the kit's list without the one that repeats the type's
 * own artwork, so no two options look the same.
 * @param itemType item type
 * @returns five variant ids, `default` first
 */
export function pickableIconVariants(itemType: ItemType): readonly ItemIconVariant[] {
  return itemIconVariantsFor(KIT_KINDS[itemType]).filter(
    variant => variant !== LOOKALIKE_VARIANT[itemType],
  );
}

/**
 * Whether an auction lot and a goal's template reward can take an icon of their own.
 * TODO(backend): off until tpi-market stores it. Today it rejects `icon_shape`/`icon_variant` in
 * an auction lot (400) and ignores them in a goal reward, so the forms neither offer nor send
 * them: the lot and the reward keep the icon tpi-market derives. Turn on with the backend change.
 */
export const LOT_ICON_CHOICE_AVAILABLE = false as boolean;
