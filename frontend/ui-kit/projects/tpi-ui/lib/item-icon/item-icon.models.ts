/** Kind of game item; only shields, hearts and boost potions select sprites by `tier`. */
export type ItemKind =
  | 'shield'
  | 'heart'
  | 'xp'
  | 'xp-boost'
  | 'coins-boost'
  | 'coin'
  | 'ai-token'
  | 'chest'
  | 'chest-cheap'
  | 'chest-iron'
  | 'chest-emerald'
  | 'chest-coins'
  | 'chest-hearts'
  | 'fire'
  | 'trophy';

/** Chest kinds supported by the item icon, in display order. */
export const ITEM_ICON_CHEST_KINDS = [
  'chest',
  'chest-cheap',
  'chest-iron',
  'chest-emerald',
  'chest-coins',
  'chest-hearts',
] as const satisfies readonly ItemKind[];
