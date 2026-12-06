import { describe, expect, it } from 'vitest';

import {
  CRITERIA_WITH_VALUE,
  CRITERION_LABEL,
  badgeCategory,
  describeBadge,
  isBuiltDescription,
} from './badges.models';

describe('badge criteria', () => {
  it('labels the streak criterion (HU-73, T-73.6)', () => {
    expect(CRITERION_LABEL.MAX_STREAK).toBe('Racha máxima alcanzada');
  });

  it('knows the IDE tutorial criterion: labelled, with no value and in the nodes category', () => {
    expect(CRITERION_LABEL.IDE_TUTORIAL_COMPLETED).toBe('Tutorial del IDE completado');
    expect(CRITERIA_WITH_VALUE.has('IDE_TUTORIAL_COMPLETED')).toBe(false);
    expect(badgeCategory({ type: 'CROSS_CUTTING', criterion: 'IDE_TUTORIAL_COMPLETED' })).toBe(
      'NODES',
    );
  });

  it('keeps the exact list of criteria the roadmap service fixes in its own test', () => {
    // BadgeCriterionTest (tpi-roadmap) lists these in this order; the front must name every one of them.
    expect(Object.keys(CRITERION_LABEL)).toEqual([
      'MIN_XP',
      'SECTION_NO_LIVES_LOST',
      'NODE_NO_RETRIES',
      'LIFE_RECOVERED',
      'LEVEL_REACHED',
      'ZONE_P90',
      'SPECIFIC_MANDATORY_NODE',
      'OPTIONAL_NODE_COMPLETED',
      'SECTION_IN_ONE_DAY',
      'FIRST_ON_NODE',
      'MAX_STREAK',
      'IDE_TUTORIAL_COMPLETED',
    ]);
  });

  it('requires a value for the streak criterion, as for XP and level', () => {
    expect(CRITERIA_WITH_VALUE.has('MAX_STREAK')).toBe(true);
  });
});

describe('the description built from the rule', () => {
  const zone = { type: 'CROSS_CUTTING', criterion: 'ZONE_P90', valueCriterion: 20 } as const;

  it('says the percent of the ranking for the elite zone, not «zona P90»', () => {
    expect(describeBadge(zone)).toBe('Top 20 % del ranking');
  });

  it('still takes the older elite zone description as the one the system built', () => {
    expect(isBuiltDescription('Top 20 % del ranking', zone)).toBe(true);
    expect(isBuiltDescription('Entrada a zona P90: 20', zone)).toBe(true);
    expect(isBuiltDescription('Lo que escribí yo', zone)).toBe(false);
  });
});

describe('badgeCategory', () => {
  it('puts what the student gathers in progress', () => {
    for (const criterion of ['MIN_XP', 'LEVEL_REACHED', 'MAX_STREAK', 'ZONE_P90'] as const) {
      expect(badgeCategory({ type: 'CROSS_CUTTING', criterion })).toBe('PROGRESS');
    }
  });

  it('puts how the student plays in performance', () => {
    for (const criterion of [
      'SECTION_NO_LIVES_LOST',
      'NODE_NO_RETRIES',
      'LIFE_RECOVERED',
    ] as const) {
      expect(badgeCategory({ type: 'CROSS_CUTTING', criterion })).toBe('PERFORMANCE');
    }
  });

  it('puts the nodes in nodes, as a per-node badge or one without a criterion', () => {
    expect(badgeCategory({ type: 'CROSS_CUTTING', criterion: 'FIRST_ON_NODE' })).toBe('NODES');
    expect(badgeCategory({ type: 'PER_NODE', criterion: 'MIN_XP' })).toBe('NODES');
    expect(badgeCategory({ type: 'CROSS_CUTTING' })).toBe('NODES');
  });
});
