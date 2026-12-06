import type { BadgeIconTier } from '../../data-access/badges/badges.models';
import type { GenericIcon } from './generic-icons';

/** Color the icons use for their outline and dark details; a metal never repaints it. */
const DARK = 'var(--color-neutral)';

/** Main color and highlight of each metal; fixed so every course uses the same tones. */
export const TIER_COLORS: Record<BadgeIconTier, { main: string; light: string }> = {
  BRONZE: { main: '#b87333', light: '#e3a672' },
  SILVER: { main: '#b4bec9', light: '#eef2f6' },
  GOLD: { main: '#e6b422', light: '#fff0a6' },
  PLATINUM: { main: '#9db0c8', light: '#e4edf8' },
  EMERALD: { main: '#1fa65b', light: '#8ff0ba' },
  RUBY: { main: '#d11f4a', light: '#ff8fa8' },
};

/**
 * Paints a pixel icon with a metal: the main color and the details take the metal's tones, while
 * the outline and the dark details keep the theme so the icon reads on any background.
 * @param icon pixel art of the icon
 * @param tier metal to paint it with; none returns the icon untouched
 * @returns the icon with the metal's palette
 */
export function tintIcon(icon: GenericIcon, tier: BadgeIconTier | null | undefined): GenericIcon {
  if (!tier) return icon;
  const { main, light } = TIER_COLORS[tier];
  const colors: Record<number, string> = {};
  for (const [index, color] of Object.entries(icon.colors)) {
    const key = Number(index);
    colors[key] = color === DARK ? color : key === 2 ? main : light;
  }
  return { grid: icon.grid, colors };
}
