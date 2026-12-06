import { describe, expect, it } from 'vitest';

import { BADGE_ICONS } from './badge-icons';
import { type BadgeRewardKind, recommendedIcons } from './badge-icon-groups';
import { GENERIC_ICONS } from './generic-icons';

const KINDS: BadgeRewardKind[] = ['MIN_XP', 'LEVEL_REACHED', 'MAX_STREAK', 'ZONE_P90', 'NODE'];
const AVAILABLE = new Set([...Object.keys(GENERIC_ICONS), ...Object.keys(BADGE_ICONS)]);

describe('recommendedIcons', () => {
  it('recommends a few icons for every reward, none of them repeated', () => {
    for (const kind of KINDS) {
      const codes = recommendedIcons(kind);
      expect(codes.length).toBeGreaterThanOrEqual(3);
      expect(new Set(codes).size).toBe(codes.length);
    }
  });

  it('only recommends icons the picker really has', () => {
    for (const kind of KINDS) {
      for (const code of recommendedIcons(kind)) {
        expect(AVAILABLE.has(code), `${kind}: ${code}`).toBe(true);
      }
    }
  });

  it('keeps the streak flame for the streak and the trophies for the XP', () => {
    expect(recommendedIcons('MAX_STREAK')[0]).toBe('badge_streak_flame');
    expect(recommendedIcons('MIN_XP')).toContain('badge_milestone_xp_gold');
  });

  it('recommends nothing before the teacher chose a reward, or for an unknown one', () => {
    expect(recommendedIcons(null)).toEqual([]);
    expect(recommendedIcons('SOMETHING_ELSE')).toEqual([]);
  });
});
