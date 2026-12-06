import { describe, expect, it } from 'vitest';

import { BADGE_ICONS } from './badge-icons';
import { GENERIC_ICONS } from './generic-icons';
import { TIER_COLORS } from './badge-icon-tier';
import { insigniaArtOf, insigniaColorOf } from './insignia-art';

describe('insigniaArtOf', () => {
  it('maps a code to its UI kit art whatever the case the backend sends', () => {
    expect(insigniaArtOf('badge_level_up')).toBe('up');
    expect(insigniaArtOf('GENERIC_LIGHTNING')).toBe('bolt');
  });

  it('falls back to the shield for unknown or missing codes', () => {
    expect(insigniaArtOf('teacher_custom_icon')).toBe('shield');
    expect(insigniaArtOf(undefined)).toBe('shield');
  });

  it('draws the welcome badge of the IDE tutorial: it has its own pixel icon and kit art', () => {
    expect(BADGE_ICONS['badge_ide_tutorial']).toBeDefined();
    expect(insigniaArtOf('badge_ide_tutorial')).toBe('flag');
    expect(insigniaArtOf('BADGE_IDE_TUTORIAL')).toBe('flag');
  });

  it('maps the streak badge to an existing kit art, not the fallback (HU-73, T-73.6)', () => {
    expect(insigniaArtOf('badge_streak_flame')).toBe('bolt');
    expect(insigniaArtOf('BADGE_STREAK_FLAME')).toBe('bolt');
  });
});

describe('insigniaColorOf with a metal', () => {
  it('takes the color of the metal on any icon, simple or art', () => {
    expect(insigniaColorOf('generic_star', 'GOLD')).toBe(TIER_COLORS.GOLD.main);
    expect(insigniaColorOf('GENERIC_GEM', 'RUBY')).toBe(TIER_COLORS.RUBY.main);
    expect(insigniaColorOf('badge_milestone_xp_bronze', 'EMERALD')).toBe(TIER_COLORS.EMERALD.main);
  });

  it('keeps the icon color without a metal', () => {
    expect(insigniaColorOf('generic_star', null)).toBe(insigniaColorOf('generic_star'));
  });
});

describe('insigniaColorOf', () => {
  it('tells apart badges sharing an art by their own color, as the catalog does', () => {
    const bronze = insigniaColorOf('BADGE_MILESTONE_XP_BRONZE');
    const silver = insigniaColorOf('badge_milestone_xp_silver');
    const gold = insigniaColorOf('badge_milestone_xp_gold');
    expect(insigniaArtOf('badge_milestone_xp_bronze')).toBe(
      insigniaArtOf('badge_milestone_xp_gold'),
    );
    expect(new Set([bronze, silver, gold]).size).toBe(3);
  });

  it('is the main fill of the badge pixel icon, as a global kit token', () => {
    expect(insigniaColorOf('badge_milestone_xp_bronze')).toBe('var(--accent-secondary)');
    expect(insigniaColorOf('badge_milestone_xp_silver')).toBe('var(--accent-primary)');
    expect(insigniaColorOf('badge_milestone_xp_gold')).toBe('var(--accent-gold)');
  });

  it('never uses the roadmap theme variables, which turn black out of the roadmap pages', () => {
    const codes = [...Object.keys(BADGE_ICONS), ...Object.keys(GENERIC_ICONS)];
    for (const code of codes) {
      expect(insigniaColorOf(code), code).toMatch(/^var\(--(accent|text)-/);
    }
  });

  it('leaves the kit default for unknown or missing codes', () => {
    expect(insigniaColorOf('nope')).toBeUndefined();
    expect(insigniaColorOf(undefined)).toBeUndefined();
  });

  it('gives the streak badge its own color, not the default and not badge_marathon\u2019s (T-73.6)', () => {
    // Both share the kit art 'bolt', so the color is the only thing telling them apart.
    expect(insigniaArtOf('badge_streak_flame')).toBe(insigniaArtOf('badge_marathon'));
    expect(insigniaColorOf('badge_streak_flame')).toBe('var(--accent-primary)');
    expect(insigniaColorOf('badge_streak_flame')).not.toBe(insigniaColorOf('badge_marathon'));
  });
});
