import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  MAX_REASON_LENGTH,
  badgeDate,
  badgeReason,
  badgeShowcaseItem,
  clampReason,
} from './badge-showcase';
import type { StudentBadge } from './badges.models';

const i18n = spanishI18n();
const format = {
  date: (_value: string | number | Date | null | undefined): string => '12/10/2026',
};

const badge = (over: Partial<StudentBadge> = {}): StudentBadge => ({
  badgeId: 'b-1',
  code: 'GENERIC_STAR',
  name: 'Sin rasguños',
  description: 'Descripción del profe',
  type: 'CROSS_CUTTING',
  criterion: 'SECTION_NO_LIVES_LOST',
  ...over,
});

describe('badge showcase', () => {
  describe('badgeReason', () => {
    it('says the criterion in words', () => {
      expect(badgeReason(i18n, badge())).toBe('Sección completada sin perder vidas');
    });

    it('adds the value of criteria that have one', () => {
      expect(badgeReason(i18n, badge({ criterion: 'MIN_XP', valueCriterion: 500 }))).toBe(
        'XP mínimo acumulado: 500',
      );
    });

    it('says the streak criterion with its value instead of the badge description', () => {
      expect(badgeReason(i18n, badge({ criterion: 'MAX_STREAK', valueCriterion: 7 }))).toBe(
        'Racha máxima alcanzada: 7',
      );
    });

    it('falls back to the badge description without a known criterion (system badges)', () => {
      expect(badgeReason(i18n, badge({ criterion: undefined }))).toBe('Descripción del profe');
    });

    it('is empty with neither criterion nor description', () => {
      expect(badgeReason(i18n, badge({ criterion: undefined, description: '' }))).toBe('');
    });
  });

  describe('clampReason', () => {
    it('leaves a short text as it is', () => {
      expect(clampReason('Completaste tu primer nodo.')).toBe('Completaste tu primer nodo.');
    });

    it('shortens a long text at a word, with an ellipsis, so the card does not overflow', () => {
      const long =
        'Los criterios los completa el sistema con lo que escribiste en cada uno. '.repeat(5);

      const clamped = clampReason(long);

      expect(clamped.length).toBeLessThanOrEqual(MAX_REASON_LENGTH);
      expect(clamped.endsWith('…')).toBe(true);
      expect(clamped).not.toMatch(/\s…$/);
    });
  });

  describe('badgeDate', () => {
    it('formats the award date as dd/mm/yyyy in Spanish', () => {
      expect(badgeDate(format, '2026-10-12T15:00:00Z')).toBe('12/10/2026');
    });

    it('is empty for a missing or broken date', () => {
      expect(badgeDate(format, undefined)).toBe('');
      expect(badgeDate(format, 'not-a-date')).toBe('');
    });
  });

  describe('badgeShowcaseItem', () => {
    it('an earned badge says why it was earned and when', () => {
      const item = badgeShowcaseItem(
        i18n,
        format,
        badge({ grantedIn: '2026-10-12T15:00:00Z' }),
        true,
      );
      expect(item.earned).toBe(true);
      expect(item.label).toBe('Sin rasguños');
      expect(item.description).toBe('Sección completada sin perder vidas · Obtenida el 12/10/2026');
    });

    it('an earned badge without a date still says why', () => {
      expect(badgeShowcaseItem(i18n, format, badge(), true).description).toBe(
        'Sección completada sin perder vidas',
      );
    });

    it('removes terminal punctuation before the award-date separator', () => {
      const item = badgeShowcaseItem(
        i18n,
        format,
        badge({
          criterion: undefined,
          description: 'Completaste el nodo.',
          grantedIn: '2026-10-12T15:00:00Z',
        }),
        true,
      );

      expect(item.description).toBe('Completaste el nodo · Obtenida el 12/10/2026');
    });

    it('a pending badge says what earns it, never a date', () => {
      const item = badgeShowcaseItem(
        i18n,
        format,
        badge({ grantedIn: '2026-10-12T15:00:00Z' }),
        false,
      );
      expect(item.earned).toBe(false);
      expect(item.description).toBe('Sección completada sin perder vidas');
    });

    it('carries the badge own color, so bronze, silver and gold do not look alike', () => {
      const bronze = badgeShowcaseItem(
        i18n,
        format,
        badge({ code: 'BADGE_MILESTONE_XP_BRONZE' }),
        true,
      );
      const gold = badgeShowcaseItem(
        i18n,
        format,
        badge({ code: 'BADGE_MILESTONE_XP_GOLD' }),
        true,
      );
      expect(bronze.art).toBe(gold.art);
      expect(bronze.color).toBeDefined();
      expect(bronze.color).not.toBe(gold.color);
    });

    it('leaves the description out when there is nothing to say', () => {
      const item = badgeShowcaseItem(
        i18n,
        format,
        badge({ criterion: undefined, description: '' }),
        false,
      );
      expect(item.description).toBeUndefined();
    });
  });
});
