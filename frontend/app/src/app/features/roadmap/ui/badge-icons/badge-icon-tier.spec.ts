import { describe, expect, it } from 'vitest';

import { BADGE_ICON_TIERS } from '../../data-access/badges/badges.models';
import { TIER_COLORS, tintIcon } from './badge-icon-tier';
import { GENERIC_ICONS } from './generic-icons';

describe('tintIcon', () => {
  it('paints the main color and the details with the metal and keeps the outline', () => {
    const star = GENERIC_ICONS['generic_gem'];

    const gold = tintIcon(star, 'GOLD');

    expect(gold.colors[1]).toBe(star.colors[1]);
    expect(gold.colors[2]).toBe(TIER_COLORS.GOLD.main);
    expect(gold.colors[3]).toBe(TIER_COLORS.GOLD.light);
  });

  it('keeps the dark details dark, like the eyes of the skull', () => {
    const skull = GENERIC_ICONS['generic_skull'];

    const ruby = tintIcon(skull, 'RUBY');

    expect(ruby.colors[3]).toBe(skull.colors[3]);
    expect(ruby.colors[2]).toBe(TIER_COLORS.RUBY.main);
  });

  it('returns the icon untouched without a metal', () => {
    const star = GENERIC_ICONS['generic_star'];

    expect(tintIcon(star, null)).toBe(star);
    expect(tintIcon(star, undefined)).toBe(star);
  });

  it('never changes the shape of the icon or the original', () => {
    const star = GENERIC_ICONS['generic_star'];
    const before = JSON.stringify(star);

    const silver = tintIcon(star, 'SILVER');

    expect(silver.grid).toBe(star.grid);
    expect(JSON.stringify(star)).toBe(before);
  });

  it('has the tones of every metal the backend accepts, all different', () => {
    const mains = BADGE_ICON_TIERS.map(tier => TIER_COLORS[tier].main);

    expect(mains).toHaveLength(6);
    expect(new Set(mains).size).toBe(6);
  });
});
