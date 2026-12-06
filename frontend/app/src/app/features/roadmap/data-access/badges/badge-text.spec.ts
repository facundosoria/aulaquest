import { describe, expect, it } from 'vitest';

import type { I18nPort } from '../../../../core/i18n';
import {
  badgeDescription,
  badgeName,
  nodeOfBadge,
  ruleKey,
  type BadgeNodeRef,
  type BadgeTextSource,
} from './badge-text';
import { describeBadge } from './badges.models';

/** A port that answers every key with «T(key)», to see which key a badge text asks for. */
const i18n = {
  lang: () => 'en',
  has: () => true,
  t: (key: string, params?: Record<string, unknown>) =>
    params ? `T(${key}|${JSON.stringify(params)})` : `T(${key})`,
} as unknown as I18nPort;

const SYSTEM: BadgeTextSource = {
  code: 'badge_first_steps',
  name: 'Primeros pasos',
  description: 'Completaste tu primer nodo obligatorio.',
  type: 'CROSS_CUTTING',
  criterion: 'SPECIFIC_MANDATORY_NODE',
};

describe('badge text', () => {
  describe('a fixed badge of the platform', () => {
    it('is translated by its icon code, when it has the name it was seeded with', () => {
      expect(badgeName(i18n, SYSTEM)).toBe('T(badges.system.badge_first_steps.name)');
      expect(badgeDescription(i18n, SYSTEM)).toBe('T(badges.system.badge_first_steps.description)');
    });

    it('translates the welcome badge of the IDE tutorial by its icon code, as the backend seeds it', () => {
      const tutorial: BadgeTextSource = {
        code: 'badge_ide_tutorial',
        name: 'Bienvenido al IDE',
        description: 'Completaste el tutorial del IDE.',
        type: 'CROSS_CUTTING',
        criterion: 'IDE_TUTORIAL_COMPLETED',
      };

      expect(badgeName(i18n, tutorial)).toBe('T(badges.system.badge_ide_tutorial.name)');
      expect(badgeDescription(i18n, tutorial)).toBe(
        'T(badges.system.badge_ide_tutorial.description)',
      );
      expect(ruleKey('IDE_TUTORIAL_COMPLETED', undefined)).toBe(
        'badges.rule.IDE_TUTORIAL_COMPLETED',
      );
    });

    it('is not taken for a badge of the teacher who picked the same icon with another name', () => {
      const teacher = { ...SYSTEM, name: 'Mi hito', description: 'Lo que escribí yo.' };

      expect(badgeName(i18n, teacher)).toBe('Mi hito');
      expect(badgeDescription(i18n, teacher)).toBe('Lo que escribí yo.');
    });
  });

  describe('the description of a badge of the teacher', () => {
    it('translates the rule of an elite zone badge saved with the older description', () => {
      const zone: BadgeTextSource = {
        code: 'generic_star',
        name: 'Elite',
        type: 'CROSS_CUTTING',
        criterion: 'ZONE_P90',
        valueCriterion: 20,
        description: 'Entrada a zona P90: 20',
      };

      expect(badgeDescription(i18n, zone)).toBe('T(badges.rule.ZONE_P90|{"value":20,"node":""})');
    });

    const base: BadgeTextSource = {
      code: 'generic_star',
      name: 'Constante',
      type: 'CROSS_CUTTING',
      criterion: 'MAX_STREAK',
      valueCriterion: 30,
    };

    it('says the rule in the active language when it is the one the system built', () => {
      const built = { ...base, description: describeBadge(base) };

      expect(badgeDescription(i18n, built)).toBe(
        'T(badges.rule.MAX_STREAK|{"value":30,"node":""})',
      );
    });

    it('says a streak of one day in singular, never «1 días seguidos»', () => {
      const oneDay = { ...base, valueCriterion: 1 };
      const built = { ...oneDay, description: describeBadge(oneDay) };

      expect(badgeDescription(i18n, built)).toBe(
        'T(badges.rule.MAX_STREAKOne|{"value":1,"node":""})',
      );
      expect(ruleKey('MAX_STREAK', 2)).toBe('badges.rule.MAX_STREAK');
      expect(ruleKey('MIN_XP', 1)).toBe('badges.rule.MIN_XP');
    });

    it('names the node of a badge of a node when its name is known', () => {
      const node: BadgeTextSource = {
        ...base,
        type: 'PER_NODE',
        criterion: undefined,
        node: { name: 'Variables y tipos', unit: 'Unidad 1' },
      };

      expect(badgeDescription(i18n, { ...node, description: describeBadge(node) })).toBe(
        'T(badges.rule.perNodeInUnit|{"node":"Variables y tipos","unit":"Unidad 1"})',
      );
    });

    it('names only the node when its unit is not known', () => {
      const node: BadgeTextSource = {
        ...base,
        type: 'PER_NODE',
        criterion: undefined,
        node: { name: 'Variables y tipos', unit: '' },
      };

      expect(badgeDescription(i18n, { ...node, description: describeBadge(node) })).toBe(
        'T(badges.rule.perNode|{"node":"Variables y tipos","unit":""})',
      );
    });

    it('names the node of a specific-node badge when its name is known', () => {
      const node: BadgeTextSource = {
        ...base,
        criterion: 'SPECIFIC_MANDATORY_NODE',
        node: { name: 'Bucles', unit: 'Unidad 2' },
      };

      expect(badgeDescription(i18n, { ...node, description: describeBadge(node) })).toBe(
        'T(badges.rule.specificNodeInUnit|{"node":"Bucles","unit":"Unidad 2"})',
      );
    });

    it('says the rule of a badge of a node the same way', () => {
      const node: BadgeTextSource = { ...base, type: 'PER_NODE', criterion: undefined };

      expect(badgeDescription(i18n, { ...node, description: describeBadge(node) })).toBe(
        'T(badges.rule.perNodeAuto)',
      );
    });

    it('shows what the teacher wrote, as written', () => {
      expect(badgeDescription(i18n, { ...base, description: 'Para los constantes.' })).toBe(
        'Para los constantes.',
      );
    });

    it('is empty when there is none', () => {
      expect(badgeDescription(i18n, { ...base, description: '' })).toBe('');
    });
  });

  describe('nodeOfBadge', () => {
    const nodes = new Map<string, BadgeNodeRef>([['n-1', { name: 'Lectura', unit: 'Unidad 1' }]]);

    it('uses the node the roadmap has now', () => {
      expect(
        nodeOfBadge({ nodeId: 'n-1', nodeName: 'Nombre viejo', unitName: 'Otra' }, nodes),
      ).toEqual({ name: 'Lectura', unit: 'Unidad 1' });
    });

    it('keeps the name it was earned with when the node was deleted', () => {
      expect(
        nodeOfBadge({ nodeId: 'n-gone', nodeName: 'Lectura vieja', unitName: 'Unidad 1' }, nodes),
      ).toEqual({ name: 'Lectura vieja', unit: 'Unidad 1' });
    });

    it('is nothing when the badge is not tied to a node', () => {
      expect(nodeOfBadge({}, nodes)).toBeUndefined();
    });
  });
});
