import { describe, expect, it } from 'vitest';

import {
  backendBadgeToBadgeCatalog,
  backendStudentBadgeToStudentBadge,
  toBackendBadgeRequest,
} from './badges-mapper';
import { NewBadge } from '../badges/badges.models';
import { BackendBadgeResponse, BackendStudentBadge } from './backend-badges.dto';

describe('badges-mapper', () => {
  describe('icon metal', () => {
    it('sends the metal of the icon, or null when there is none', () => {
      const base: NewBadge = { name: 'Oro', icon: 'GENERIC_STAR', type: 'PER_NODE', nodeId: 'n-1' };

      expect(toBackendBadgeRequest({ ...base, iconTier: 'GOLD' }).iconTier).toBe('GOLD');
      expect(toBackendBadgeRequest(base).iconTier).toBeNull();
    });

    it('brings the metal back on a catalog badge and on a student badge', () => {
      const catalog = backendBadgeToBadgeCatalog({
        id: 'b-1',
        origin: 'TEACHER',
        type: 'CROSS_CUTTING',
        name: 'Rubí',
        description: 'd',
        criterion: 'MIN_XP',
        criterionValue: 100,
        iconCode: 'GENERIC_GEM',
        iconTier: 'RUBY',
      });
      const student = backendStudentBadgeToStudentBadge({
        badgeId: 'b-1',
        name: 'Rubí',
        description: 'd',
        iconCode: 'GENERIC_GEM',
        iconTier: 'RUBY',
        type: 'CROSS_CUTTING',
      });
      const none = backendBadgeToBadgeCatalog({
        id: 'b-2',
        origin: 'SYSTEM',
        type: 'CROSS_CUTTING',
        name: 'Sin metal',
        description: 'd',
        iconCode: 'badge_explorer',
        iconTier: null,
      });

      expect(catalog.iconTier).toBe('RUBY');
      expect(student.iconTier).toBe('RUBY');
      expect(none.iconTier).toBeUndefined();
    });
  });

  describe('toBackendBadgeRequest', () => {
    it('throws when criterion is missing for a CROSS_CUTTING badge', () => {
      const invalidDto: NewBadge = {
        name: 'Insignia sin criterio',
        icon: 'GENERIC_STAR',
        type: 'CROSS_CUTTING',
      };

      expect(() => toBackendBadgeRequest(invalidDto)).toThrow(
        'Criterion is required for CROSS_CUTTING badges',
      );
    });

    it('defaults to SPECIFIC_MANDATORY_NODE for PER_NODE badges when criterion is omitted', () => {
      const perNodeDto: NewBadge = {
        name: 'Insignia de nodo',
        icon: 'GENERIC_GEM',
        type: 'PER_NODE',
        nodeId: 'node-uuid-123',
      };

      const result = toBackendBadgeRequest(perNodeDto);

      expect(result.criterion).toBe('SPECIFIC_MANDATORY_NODE');
      expect(result.name).toBe('Insignia de nodo');
      expect(result.type).toBe('PER_NODE');
      expect(result.nodeId).toBe('node-uuid-123');
      expect(result.iconCode).toBe('GENERIC_GEM');
    });

    it('sends the generic icons in upper case and the milestone art as the platform stores it', () => {
      const base: NewBadge = {
        name: 'Hito',
        icon: 'generic_star',
        type: 'CROSS_CUTTING',
        criterion: 'MIN_XP',
        valueCriterion: 600,
      };

      expect(toBackendBadgeRequest(base).iconCode).toBe('GENERIC_STAR');
      expect(toBackendBadgeRequest({ ...base, icon: 'badge_milestone_xp_gold' }).iconCode).toBe(
        'badge_milestone_xp_gold',
      );
      expect(toBackendBadgeRequest({ ...base, icon: 'BADGE_STREAK_FLAME' }).iconCode).toBe(
        'badge_streak_flame',
      );
    });

    it('maps valid CROSS_CUTTING badge request properly', () => {
      const crossCuttingDto: NewBadge = {
        name: ' Gran Experto ',
        icon: 'GENERIC_STAR',
        type: 'CROSS_CUTTING',
        criterion: 'MIN_XP',
        valueCriterion: 500,
      };

      const result = toBackendBadgeRequest(crossCuttingDto);

      expect(result.name).toBe('Gran Experto');
      expect(result.criterion).toBe('MIN_XP');
      expect(result.criterionValue).toBe(500);
      expect(result.iconCode).toBe('GENERIC_STAR');
    });

    it('sends the description the teacher wrote on an edit, trimmed (T-30.1)', () => {
      const edited: NewBadge = {
        name: 'Gran Experto',
        description: '  Llegá a 500 de XP en el curso.  ',
        icon: 'GENERIC_STAR',
        type: 'CROSS_CUTTING',
        criterion: 'MIN_XP',
        valueCriterion: 500,
      };

      expect(toBackendBadgeRequest(edited).description).toBe('Llegá a 500 de XP en el curso.');
    });

    it('falls back to the description built from the rule when the edited one is left blank (T-30.1)', () => {
      const base: NewBadge = {
        name: 'Gran Experto',
        icon: 'GENERIC_STAR',
        type: 'CROSS_CUTTING',
        criterion: 'MIN_XP',
        valueCriterion: 500,
      };
      const built = toBackendBadgeRequest(base).description;

      expect(built).not.toBe('');
      expect(toBackendBadgeRequest({ ...base, description: '' }).description).toBe(built);
      expect(toBackendBadgeRequest({ ...base, description: '   ' }).description).toBe(built);
    });
  });

  describe('backendStudentBadgeToStudentBadge', () => {
    it('maps backend student badge properties correctly', () => {
      const backendDto: BackendStudentBadge = {
        badgeId: 'b-01',
        iconCode: 'badge_level_up',
        name: 'Subiste de nivel',
        description: 'Alcanzar nivel',
        type: 'CROSS_CUTTING',
        criterion: 'LEVEL_REACHED',
        criterionValue: 5,
        nodeId: null,
        awardedAt: '2026-10-09T00:00:00Z',
      };

      const mapped = backendStudentBadgeToStudentBadge(backendDto);

      expect(mapped.badgeId).toBe('b-01');
      expect(mapped.code).toBe('badge_level_up');
      expect(mapped.name).toBe('Subiste de nivel');
      expect(mapped.grantedIn).toBe('2026-10-09T00:00:00Z');
      expect(mapped.criterion).toBe('LEVEL_REACHED');
      expect(mapped.valueCriterion).toBe(5);
    });
  });

  describe('backendBadgeToBadgeCatalog', () => {
    it('maps backend badge response to catalog item', () => {
      const backendDto: BackendBadgeResponse = {
        id: 'cat-01',
        origin: 'TEACHER',
        type: 'CROSS_CUTTING',
        name: 'Super Badge',
        description: 'Catalog desc',
        criterion: 'MIN_XP',
        criterionValue: 100,
        nodeId: null,
        iconCode: 'generic_star',
      };

      const mapped = backendBadgeToBadgeCatalog(backendDto);

      expect(mapped.badgeId).toBe('cat-01');
      expect(mapped.origin).toBe('TEACHER');
      expect(mapped.code).toBe('generic_star');
    });
  });
});
