import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { RegionalFormatService } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { MotorExperienceBreakdown } from '../practical-review/data-access/attempt-feedback.models';
import { ExperienceLine, experienceBreakdownLines } from './experience-breakdown-lines';

const breakdown = (
  modifiers: MotorExperienceBreakdown['modifiers'],
  base = 85,
): MotorExperienceBreakdown => ({
  totalAwarded: 139,
  rows: [{ rowId: 'base', xpAwarded: base }],
  modifiers,
});

describe('experienceBreakdownLines', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const lines = (value: MotorExperienceBreakdown | null | undefined): ExperienceLine[] => {
    return experienceBreakdownLines(
      value,
      TestBed.inject(I18nPort),
      TestBed.inject(RegionalFormatService),
      { baseLabelKey: 'attemptResult.reward.xpBase' },
    );
  };

  it('is empty without a breakdown', () => {
    expect(lines(null)).toEqual([]);
    expect(lines(undefined)).toEqual([]);
  });

  it('does not add a coin-only multiplier to the XP breakdown', () => {
    const result = lines(
      breakdown([
        {
          type: 'ITEM_COINS_BOOST',
          effect: 'BOOST_COINS',
          multiplier: 1.35,
          bonusXp: 0,
          bonusCoins: 3.5,
        },
      ]),
    );
    expect(result.map(line => line.kind)).toEqual(['base']);
  });

  it('starts with the base row and follows the order of Motor', () => {
    const result = lines(
      breakdown([
        { type: 'DAILY_STREAK', bonusXp: 5, streakLength: 7, bonusCoins: 20 },
        { type: 'DAILY_GOAL', bonusXp: 50, streakLength: 3, bonusCoins: 100 },
        { type: 'DAILY_STREAK_BOOST', bonusXp: 4, streakLength: 10, boostPercent: 5 },
        { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 10 },
        { type: 'CAP', bonusXp: -3 },
      ]),
    );

    expect(result.map(line => line.kind)).toEqual([
      'base',
      'adjustment',
      'item',
      'streak-boost',
      'streak-bonus',
      'streak-bonus',
    ]);
    expect(result.map(line => line.xp)).toEqual([85, -3, 10, 4, 50, 5]);
  });

  describe('of a practical challenge', () => {
    const rubric: MotorExperienceBreakdown = {
      totalAwarded: 112,
      rows: [
        { rowId: 'criterion-tests', xpAwarded: 60 },
        { rowId: 'dimension-quality', xpAwarded: 40 },
        { rowId: 'criterion-docs', xpAwarded: 0 },
      ],
      modifiers: [
        { type: 'AI_ADJUSTMENT', aiUsageScore: 35, bonusXp: -8 },
        { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 1.2, bonusXp: 20 },
      ],
    };
    const names: Record<string, string> = {
      'criterion-tests': 'Pruebas',
      'dimension-quality': 'Calidad',
    };
    const practical = (value: MotorExperienceBreakdown): ExperienceLine[] =>
      experienceBreakdownLines(
        value,
        TestBed.inject(I18nPort),
        TestBed.inject(RegionalFormatService),
        { rowLabel: rowId => names[rowId] ?? rowId },
      );

    it('has a line for each rubric row that earned XP, named by the criterion', () => {
      const result = practical(rubric);

      expect(
        result.filter(line => line.kind === 'criterion').map(line => [line.label, line.xp]),
      ).toEqual([
        ['Pruebas', 60],
        ['Calidad', 40],
      ]);
    });

    it('adds the adjustment for the use of AI after the rubric rows', () => {
      const result = practical(rubric);

      expect(result.map(line => line.kind)).toEqual([
        'criterion',
        'criterion',
        'adjustment',
        'item',
      ]);
      expect(result.map(line => line.id)).toEqual([
        'criterion-tests',
        'dimension-quality',
        'AI_ADJUSTMENT',
        'ITEM_XP_BOOST',
      ]);
      expect(result[2].xp).toBe(-8);
    });

    it('falls back to the row id when nobody names the row', () => {
      const result = experienceBreakdownLines(
        rubric,
        TestBed.inject(I18nPort),
        TestBed.inject(RegionalFormatService),
      );

      expect(result[0].label).toBe('criterion-tests');
    });
  });

  it('leaves out the modifiers that moved no XP but keeps the bonuses that gave coins', () => {
    const result = lines(
      breakdown([
        { type: 'CAP', bonusXp: 0 },
        { type: 'AI_ADJUSTMENT', aiUsageScore: 40, bonusXp: 0 },
        { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 0 },
        { type: 'DAILY_STREAK_BOOST', bonusXp: 0, streakLength: 2, boostPercent: 1 },
        { type: 'DAILY_GOAL', bonusXp: 0, streakLength: 3, bonusCoins: 100 },
      ]),
    );

    expect(result.map(line => line.kind)).toEqual(['base', 'streak-bonus']);
    expect(result[1].label).toContain('100');
  });

  it('writes the unit of a streak in singular and plural', () => {
    const one = lines(
      breakdown([
        { type: 'DAILY_STREAK_BOOST', bonusXp: 1, streakLength: 1, boostPercent: 5 },
        { type: 'CHALLENGE_STREAK_BOOST', bonusXp: 1, streakLength: 1, boostPercent: 5 },
      ]),
    );
    const many = lines(
      breakdown([
        { type: 'DAILY_STREAK_BOOST', bonusXp: 1, streakLength: 10, boostPercent: 5 },
        { type: 'CHALLENGE_STREAK_BOOST', bonusXp: 1, streakLength: 4, boostPercent: 5 },
      ]),
    );

    expect(one[1].label).toContain('1 día ');
    expect(one[2].label).toContain('1 desafío ');
    expect(many[1].label).toContain('10 días');
    expect(many[2].label).toContain('4 desafíos');
  });

  it('formats the numbers with the region and signs the XP in the text', () => {
    const result = lines(
      breakdown([{ type: 'DAILY_STREAK_BOOST', bonusXp: 4, streakLength: 10, boostPercent: 2.5 }]),
    );

    expect(result[1].label).toContain('2,5');
    expect(result[1].label).toContain('10');
  });

  it('puts the signed XP of a bonus with coins in its sentence', () => {
    const [, bonus] = lines(
      breakdown([{ type: 'DAILY_GOAL', bonusXp: 50, streakLength: 3, bonusCoins: 100 }]),
    );

    expect(bonus.label).toBe('Meta diaria (3): +50 XP, +100 monedas');
  });

  it('does not cap XP, AI scores, coins or streaks at the display limit', () => {
    const [base, ai, bonus] = experienceBreakdownLines(
      breakdown(
        [
          { type: 'AI_ADJUSTMENT', aiUsageScore: 150, bonusXp: 1 },
          { type: 'DAILY_GOAL', bonusXp: 250, streakLength: 150, bonusCoins: 250 },
        ],
        250,
      ),
      TestBed.inject(I18nPort),
      TestBed.inject(RegionalFormatService),
    );

    expect(base.label).toContain('250');
    expect(ai.label).toContain('150');
    expect(bonus.label).toContain('(150)');
    expect(bonus.label).toContain('+250 monedas');
  });
});
