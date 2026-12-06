import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { BreakdownRow, ResultBreakdown } from './attempt-feedback.rules';
import { buildOutcomeXpBar } from './xp-bar.rules';

const row = (patch: Partial<BreakdownRow>): BreakdownRow => ({
  id: 'c1',
  dimension: 'CORRECTNESS',
  label: null,
  description: null,
  grader: 'automatic',
  measuredBy: 'SANDBOX',
  state: 'graded',
  weight: 100,
  configuredWeight: null,
  score: 100,
  contribution: 100,
  minimum: 60,
  belowMinimum: false,
  cappedByCorrectness: false,
  testsPassed: 10,
  testsTotal: 10,
  failedCases: [],
  suites: [],
  components: [],
  avgExecutionTimeMs: null,
  avgRamKb: null,
  timedOutCount: null,
  summaries: [],
  feedback: null,
  scoringGuidance: null,
  feedbackLanguage: null,
  findings: [],
  styleChecks: null,
  ...patch,
});

const breakdown: ResultBreakdown = {
  kind: 'criteria',
  total: 100,
  passingThreshold: 60,
  thresholdInclusive: true,
  minimumsMet: true,
  rows: [row({ id: 'c1', dimension: 'CORRECTNESS' })],
};

function setup(): { i18n: I18nPort; regional: RegionalFormatService } {
  TestBed.configureTestingModule({
    providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
  });
  return {
    i18n: TestBed.inject(I18nPort),
    regional: TestBed.inject(RegionalFormatService),
  };
}

describe('buildOutcomeXpBar', () => {
  it('computes fillPercent and communicates earned of max XP in ariaLabel when maxExperience is present', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 190,
      experienceBreakdown: {
        totalAwarded: 190,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 190 }],
        modifiers: [],
      },
      maxExperience: 250,
      i18n,
      regional,
    });

    expect(model.fillPercent).toBe(76);
    expect(model.ariaLabel).toContain('190 de 250 XP');
  });

  it('falls back honestly to null fillPercent (100% track) when maxExperience is missing or non-positive', () => {
    const { i18n, regional } = setup();
    const experienceBreakdown = {
      totalAwarded: 190,
      rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 190 }],
      modifiers: [],
    };

    for (const maxExperience of [null, undefined, 0, -50]) {
      const model = buildOutcomeXpBar({
        breakdown,
        verdict: 'PASSED',
        experience: 190,
        experienceBreakdown,
        maxExperience,
        i18n,
        regional,
      });

      expect(model.fillPercent).toBeNull();
      expect(model.ariaLabel).toContain('Total: 190 XP');
      expect(model.ariaLabel).not.toContain('de ');
    }
  });

  it('returns 0 fillPercent when awarded experience is 0 with valid maxExperience', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 0,
      experienceBreakdown: {
        totalAwarded: 0,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 0 }],
        modifiers: [],
      },
      maxExperience: 250,
      i18n,
      regional,
    });

    expect(model.fillPercent).toBe(0);
    expect(model.ariaLabel).toContain('0 de 250 XP');
  });

  it('caps fillPercent at 100 when awarded experience exceeds maxExperience', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 300,
      experienceBreakdown: {
        totalAwarded: 300,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 190 }],
        modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'XP_BOOST', multiplier: 1.5, bonusXp: 110 }],
      },
      maxExperience: 250,
      i18n,
      regional,
    });

    expect(model.fillPercent).toBe(100);
    expect(model.ariaLabel).toContain('300 de 250 XP');
  });

  it('includes coin-only modifiers in boosts detail without adding an XP bar segment', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 100,
      experienceBreakdown: {
        totalAwarded: 100,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 100 }],
        modifiers: [
          {
            type: 'ITEM_COINS_BOOST',
            effect: 'COINS_BOOST',
            multiplier: 2,
            bonusXp: 0,
            bonusCoins: 15,
          },
          {
            type: 'DAILY_GOAL',
            bonusXp: 0,
            streakLength: 3,
            bonusCoins: 10,
          },
        ],
      },
      maxExperience: 200,
      i18n,
      regional,
    });

    expect(model.boosts).toHaveLength(2);
    expect(model.boosts.map(boost => boost.coins)).toEqual([15, 10]);
    expect(model.boosts.map(boost => boost.xp)).toEqual([0, 0]);
    expect(model.exactBarMatch).toBe(true);
    expect(model.segments).toHaveLength(1);
    expect(model.segments[0].striped).toBe(false);
    expect(model.groups.map(group => group.key)).toEqual(['criteria']);
  });

  it('builds positive criteria segments and a signed adjustments group for RETRY_PENALTY when totals match', () => {
    const { i18n, regional } = setup();
    const twoRowsBreakdown: ResultBreakdown = {
      ...breakdown,
      rows: [
        row({ id: 'STYLE', dimension: 'STYLE', weight: 20 }),
        row({ id: 'CORRECTNESS', dimension: 'CORRECTNESS', weight: 80 }),
      ],
    };

    const model = buildOutcomeXpBar({
      breakdown: twoRowsBreakdown,
      verdict: 'PASSED',
      experience: 264,
      experienceBreakdown: {
        totalAwarded: 264,
        totalCoinsAwarded: 2010,
        rows: [
          { rowId: 'dimension-STYLE', xpAwarded: 53.4 },
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 213.6 },
        ],
        modifiers: [
          {
            type: 'RETRY_PENALTY',
            bonusXp: -3,
            occurrences: 1,
            penaltyPercent: 1,
            capped: false,
          },
          {
            type: 'ITEM_COINS_BOOST',
            effect: 'BOOST_COINS',
            multiplier: 3,
            bonusXp: 0,
            bonusCoins: 1340,
          },
        ],
      },
      maxExperience: 267,
      i18n,
      regional,
    });

    expect(model.exactBarMatch).toBe(true);
    expect(model.discrepancy).toBeNull();
    expect(model.segments).toHaveLength(2);
    expect(model.segments.every(segment => !segment.striped && segment.xp > 0)).toBe(true);
    expect(model.groups).toEqual([
      { key: 'criteria', label: 'Criterios', xp: 267, xpText: '267' },
      { key: 'adjustments', label: 'Penalizaciones', xp: -3, xpText: '−3' },
    ]);
    // The bar grows to everything earned (267) and the penalty takes its 3 XP back from the end.
    expect(model.fillPercent).toBeCloseTo(100, 5);
    expect(model.penalty).toEqual({ xp: 3, name: 'Penalizaciones', xpText: '−3' });
    expect(model.ariaLabel).toContain('Penalizaciones: −3 XP');
    expect(model.ariaLabel).toContain('264 de 267 XP');
  });

  it('yields discrepancy when criteria + boosts + adjustments do not add up to awarded XP', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 250,
      experienceBreakdown: {
        totalAwarded: 250,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 267 }],
        modifiers: [{ type: 'RETRY_PENALTY', bonusXp: -3, occurrences: 1, penaltyPercent: 1 }],
      },
      maxExperience: 267,
      i18n,
      regional,
    });

    expect(model.exactBarMatch).toBe(false);
    expect(model.segments).toEqual([]);
    expect(model.discrepancy).toContain('250 XP');
  });

  it('lists a zero-effect ITEM_XP_BOOST on PASSED without a bar segment and keeps 267/267 exact', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 267,
      experienceBreakdown: {
        totalAwarded: 267,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 267 }],
        modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 6.7, bonusXp: 0 }],
      },
      maxExperience: 267,
      i18n,
      regional,
    });

    expect(model.exactBarMatch).toBe(true);
    expect(model.discrepancy).toBeNull();
    expect(model.fillPercent).toBe(100);
    expect(model.segments).toHaveLength(1);
    expect(model.segments[0].striped).toBe(false);
    expect(model.groups).toEqual([{ key: 'criteria', label: 'Criterios', xp: 267, xpText: '267' }]);
    expect(model.boosts).toHaveLength(1);
    expect(model.boosts[0].xp).toBe(0);
    expect(model.boosts[0].detail).toContain(
      'No sumó XP: ya alcanzaste el XP máximo del desafío. El ítem se consumió igual.',
    );
  });

  it('has no penalty and fills to the awarded XP when nothing is taken back', () => {
    const { i18n, regional } = setup();
    const model = buildOutcomeXpBar({
      breakdown,
      verdict: 'PASSED',
      experience: 200,
      experienceBreakdown: {
        totalAwarded: 200,
        rows: [{ rowId: 'dimension-CORRECTNESS', xpAwarded: 200 }],
        modifiers: [],
      },
      maxExperience: 267,
      i18n,
      regional,
    });

    expect(model.penalty).toBeNull();
    expect(model.fillPercent).toBeCloseTo((200 / 267) * 100, 5);
  });
});
