import type { ItemKind } from './item-icon.models';
import { ITEM_SPRITES } from './item-sprites';
import { applyItemVariant, isItemIconVariant, ItemIconVariant } from './item-variants';

const MAX_TIER: Partial<Record<ItemKind, number>> = {
  shield: 4,
  heart: 3,
  'xp-boost': 3,
  'coins-boost': 3,
};

/** Shared selection and colour options for flat artwork and sprite geometry consumers. */
export interface ItemSpriteOptions {
  /** Strength tier; finite values are rounded and clamped, other values use tier one. */
  readonly tier?: number;
  /** Named palette used when tint is missing or invalid. */
  readonly variant?: ItemIconVariant;
  /** Valid six-digit `#rrggbb` overrides the named palette. */
  readonly tint?: string;
}

/** Resolves a sprite key; untiered kinds ignore tier, invalid tiers fall back to one. */
export function resolveItemSpriteName(kind: ItemKind, tier?: number): string {
  const max = Object.hasOwn(MAX_TIER, kind) ? MAX_TIER[kind] : undefined;
  if (!max) return kind;
  const value =
    typeof tier === 'number' && Number.isFinite(tier)
      ? Math.min(max, Math.max(1, Math.round(tier)))
      : 1;
  return `${kind}${value}`;
}

/**
 * Returns plain recoloured sprite paths, without render-only clipping or seam underlay.
 * Flat and 3D consumers share tier/colour rules; unknown sprite kinds return an empty string.
 */
export function resolveItemSprite(kind: ItemKind, options: ItemSpriteOptions = {}): string {
  const name = resolveItemSpriteName(kind, options.tier);
  const sprite = Object.hasOwn(ITEM_SPRITES, name) ? ITEM_SPRITES[name] : '';
  if (!sprite) return '';
  const variant = isItemIconVariant(options.variant) ? options.variant : 'default';
  return applyItemVariant(sprite, kind, variant, options.tint);
}
