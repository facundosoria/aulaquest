import type { ItemKind, Tone } from '@2026-p4-fe/ui';

import type { GoalBenefitType, GoalExternalBenefit } from './course-goals-manage.models';

/**
 * Sprites the professor can pick as the icon of an external benefit, in the order the picker
 * shows them. They are the kit's `ItemKind` keys, and the keys the backend accepts.
 */
export const EXTERNAL_ICON_KINDS = [
  'shield',
  'heart',
  'xp',
  'xp-boost',
  'coins-boost',
  'coin',
  'ai-token',
  'chest',
  'chest-cheap',
  'chest-iron',
  'chest-emerald',
  'chest-coins',
  'chest-hearts',
  'fire',
  'trophy',
] as const satisfies readonly ItemKind[];

/** What an external benefit draws when the professor picked no icon. */
export const DEFAULT_EXTERNAL_ICON: ItemKind = 'trophy';

/**
 * Icon to draw for an external benefit: the picked one, or the trophy when none was picked or the
 * server sent a key this app does not know.
 * @param externalBenefit the benefit of the goal, as the backend sends it
 * @returns a kit sprite kind
 */
export function externalBenefitIconOf(
  externalBenefit: { readonly icon?: string | null } | null | undefined,
): ItemKind {
  const icon = externalBenefit?.icon;
  return EXTERNAL_ICON_KINDS.find(kind => kind === icon) ?? DEFAULT_EXTERNAL_ICON;
}

/** Art a goal falls back to when it has no reward item to draw: the summary carries no item image. */
const ITEM_ART: { kind: ItemKind; tone: Tone } = { kind: 'chest', tone: 'primary' };

/**
 * Generic art of the benefit a goal grants. An external benefit draws its picked icon in gold; an
 * item goal keeps the chest, which callers replace with the reward item's own art when they have it.
 * @param goal benefit type and, for an external one, its details
 * @returns sprite kind and tone
 */
export function goalBenefitArt(goal: {
  readonly benefitType: GoalBenefitType;
  readonly externalBenefit?: Pick<GoalExternalBenefit, 'icon'> | null;
}): { kind: ItemKind; tone: Tone } {
  return goal.benefitType === 'EXTERNAL'
    ? { kind: externalBenefitIconOf(goal.externalBenefit), tone: 'gold' }
    : ITEM_ART;
}
