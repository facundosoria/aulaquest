import { describe, expect, it } from 'vitest';

import {
  DEFAULT_EXTERNAL_ICON,
  EXTERNAL_ICON_KINDS,
  externalBenefitIconOf,
  goalBenefitArt,
} from './goal-benefit-art';

describe('goal-benefit-art', () => {
  describe('externalBenefitIconOf', () => {
    it('keeps every icon the backend accepts', () => {
      expect(EXTERNAL_ICON_KINDS).toHaveLength(15);
      for (const kind of EXTERNAL_ICON_KINDS) {
        expect(externalBenefitIconOf({ icon: kind })).toBe(kind);
      }
    });

    it('falls back to the trophy when no icon was picked', () => {
      expect(DEFAULT_EXTERNAL_ICON).toBe('trophy');
      expect(externalBenefitIconOf({ icon: null })).toBe('trophy');
      expect(externalBenefitIconOf({})).toBe('trophy');
      expect(externalBenefitIconOf(null)).toBe('trophy');
      expect(externalBenefitIconOf(undefined)).toBe('trophy');
    });

    it('sanitizes a key the server sent that this app does not know', () => {
      expect(externalBenefitIconOf({ icon: 'dragon' })).toBe('trophy');
      expect(externalBenefitIconOf({ icon: '' })).toBe('trophy');
    });
  });

  describe('goalBenefitArt', () => {
    it('draws the picked icon of an external benefit in gold', () => {
      expect(
        goalBenefitArt({ benefitType: 'EXTERNAL', externalBenefit: { icon: 'fire' } }),
      ).toEqual({ kind: 'fire', tone: 'gold' });
    });

    it('draws a gold trophy for an external benefit without an icon', () => {
      expect(goalBenefitArt({ benefitType: 'EXTERNAL', externalBenefit: { icon: null } })).toEqual({
        kind: 'trophy',
        tone: 'gold',
      });
      expect(goalBenefitArt({ benefitType: 'EXTERNAL' })).toEqual({ kind: 'trophy', tone: 'gold' });
    });

    it('keeps the chest for an item goal, whatever the external data says', () => {
      expect(goalBenefitArt({ benefitType: 'ITEM' })).toEqual({ kind: 'chest', tone: 'primary' });
      expect(goalBenefitArt({ benefitType: 'ITEM', externalBenefit: { icon: 'fire' } })).toEqual({
        kind: 'chest',
        tone: 'primary',
      });
    });
  });
});
