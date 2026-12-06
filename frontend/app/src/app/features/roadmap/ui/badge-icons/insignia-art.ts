import type { InsigniaKind } from '@2026-p4-fe/ui';

import type { BadgeIconTier } from '../../data-access/badges/badges.models';
import { BADGE_ICONS } from './badge-icons';
import { TIER_COLORS } from './badge-icon-tier';
import { GENERIC_ICONS } from './generic-icons';

// Closest `GenericInsigniaIcon` art for each badge icon code (badge-icons.ts + generic-icons.ts).
// The UI kit only draws 8 arts, so several codes share one; the catalog picker still shows the
// original pixel icon.
const ART: Record<string, InsigniaKind> = {
  badge_perfect_section: 'shield',
  badge_first_try: 'target',
  badge_second_chance: 'heart',
  badge_milestone_xp_bronze: 'trophy',
  badge_milestone_xp_silver: 'trophy',
  badge_milestone_xp_gold: 'trophy',
  badge_level_up: 'up',
  badge_elite_zone: 'crown',
  badge_first_steps: 'flag',
  badge_explorer: 'flag',
  badge_marathon: 'bolt',
  // The catalog draws its own flame grid (badge-icons.ts); the kit only has 8 arts and none is a
  // flame, so the showcase reuses 'bolt' until a streak kind is added to the kit. The badge keeps
  // its own color (insigniaColorOf reads it from the pixel icon), so it never falls back to the
  // default accent.
  badge_streak_flame: 'bolt',
  badge_pioneer: 'flag',
  badge_boss: 'crown',
  badge_event: 'bolt',
  badge_ide_tutorial: 'flag',
  generic_star: 'trophy',
  generic_gem: 'crown',
  generic_sword: 'shield',
  generic_book: 'target',
  generic_lightning: 'bolt',
  generic_medal: 'trophy',
  generic_key: 'shield',
  generic_skull: 'target',
};

/** Art for a badge code; codes arrive in either case from the backend. Unknown codes get a shield. */
export function insigniaArtOf(code: string | undefined): InsigniaKind {
  return ART[code?.toLowerCase() ?? ''] ?? 'shield';
}

/** Index of the main fill in the pixel icons' palette (1 is the outline). */
const MAIN_FILL = 2;

/**
 * The pixel icons' palette names the roadmap theme variables (`--color-*`), which only exist
 * inside roadmap pages: out of them (the ranking) the art would turn black. These are the kit's
 * global tokens the roadmap theme maps them to, so the color is the same everywhere.
 */
const GLOBAL_TOKEN: Record<string, string> = {
  'var(--color-primary)': 'var(--accent-primary)',
  'var(--color-secondary)': 'var(--accent-secondary)',
  'var(--color-accent)': 'var(--accent-gold)',
  'var(--color-warning)': 'var(--accent-gold)',
  'var(--color-neutral)': 'var(--text-primary)',
  'var(--color-base-content)': 'var(--text-primary)',
};

/**
 * Main color of a badge's own pixel icon, the one the catalog draws. The kit only has 8 arts, so
 * badges that share one (bronze, silver and gold milestones are all a trophy) are told apart by
 * this color, as in the catalog.
 * @param code badge icon code, in either case
 * @param tier metal the teacher painted the badge with; it replaces the icon's own color
 * @returns the color as a global kit token, or undefined for the kit's default accent
 */
export function insigniaColorOf(
  code: string | undefined,
  tier?: BadgeIconTier | null,
): string | undefined {
  const key = code?.toLowerCase() ?? '';
  if (tier) return TIER_COLORS[tier].main;
  const fill = (BADGE_ICONS[key] ?? GENERIC_ICONS[key])?.colors[MAIN_FILL];
  return fill ? (GLOBAL_TOKEN[fill] ?? fill) : undefined;
}
