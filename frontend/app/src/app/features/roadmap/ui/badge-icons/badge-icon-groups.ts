/** What a badge rewards; the same kinds the editor offers. */
export type BadgeRewardKind = 'MIN_XP' | 'LEVEL_REACHED' | 'MAX_STREAK' | 'ZONE_P90' | 'NODE';

/**
 * The icons that fit each reward, best first. The picker shows these by default once the teacher
 * chose what the badge rewards, so it does not open with every icon at once; the rest stay one
 * click away. Codes are the picker's own (lower case).
 */
const RECOMMENDED: Record<BadgeRewardKind, readonly string[]> = {
  MIN_XP: [
    'badge_milestone_xp_bronze',
    'badge_milestone_xp_silver',
    'badge_milestone_xp_gold',
    'generic_star',
    'generic_gem',
    'generic_medal',
  ],
  LEVEL_REACHED: [
    'badge_level_up',
    'generic_star',
    'generic_medal',
    'badge_milestone_xp_gold',
    'generic_gem',
  ],
  MAX_STREAK: ['badge_streak_flame', 'generic_lightning', 'badge_marathon'],
  ZONE_P90: ['badge_elite_zone', 'generic_medal', 'generic_gem', 'badge_milestone_xp_gold'],
  NODE: [
    'badge_first_steps',
    'badge_explorer',
    'badge_pioneer',
    'badge_perfect_section',
    'badge_first_try',
    'badge_second_chance',
    'badge_boss',
    'badge_event',
    'generic_key',
    'generic_book',
    'generic_sword',
    'generic_skull',
  ],
};

/**
 * Icons that fit a reward, best first.
 * @param kind what the badge rewards, or null while the teacher has not chosen yet
 * @returns the recommended icon codes; empty when there is nothing to recommend
 */
export function recommendedIcons(kind: string | null): readonly string[] {
  return kind && kind in RECOMMENDED ? RECOMMENDED[kind as BadgeRewardKind] : [];
}
