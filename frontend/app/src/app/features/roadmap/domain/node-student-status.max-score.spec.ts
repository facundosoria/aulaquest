import { describe, expect, it } from 'vitest';

import es from '../../../../assets/i18n/es.json';
import en from '../../../../assets/i18n/en.json';
import pt from '../../../../assets/i18n/pt.json';
import {
  DEFAULT_MAX_SCORE,
  resolveStudentNodeStatus,
  type StudentNodeBadge,
} from './node-student-status';
import type { LivesPolicy } from '../data-access/roadmap/roadmap.models';

/**
 * Front issue #2374: the student card showed «80/10». The score comes from the Motor over the
 * challenge max score, so the card shows it over that scale («80/100», «45/50»), 100 by default.
 */
describe('resolveStudentNodeStatus — score out of the challenge max score', () => {
  const passed = (countedScore: number, maxScore?: number | null): StudentNodeBadge | null =>
    resolveStudentNodeStatus({
      nodeType: 'theoretical-challenge',
      countedAttempt: { state: 'COUNTED', verdict: 'PASSED', countedScore, maxScore },
    });

  const failed = (
    countedScore: number,
    maxScore?: number | null,
    attemptsLeft?: number | null,
    livesPolicy?: LivesPolicy,
  ): StudentNodeBadge | null =>
    resolveStudentNodeStatus({
      nodeType: 'practical-challenge',
      livesPolicy,
      countedAttempt: { state: 'COUNTED', verdict: 'FAILED', countedScore, maxScore, attemptsLeft },
    });

  it('shows a passed score over 100 when the Motor sends no max score', () => {
    expect(passed(80)?.labelParams).toEqual({ score: 80, max: 100 });
  });

  it('shows a passed score over the challenge max score', () => {
    expect(passed(45, 50)?.labelParams).toEqual({ score: 45, max: 50 });
  });

  it('shows a perfect score as 100/100, never 100/10', () => {
    expect(passed(100, 100)?.labelParams).toEqual({ score: 100, max: 100 });
  });

  it('reads a null max score as 100', () => {
    expect(passed(70, null)?.labelParams).toEqual({ score: 70, max: 100 });
  });

  it('reads a zero or negative max score as 100, so the card never shows «/0»', () => {
    expect(passed(70, 0)?.labelParams?.['max']).toBe(100);
    expect(passed(70, -5)?.labelParams?.['max']).toBe(100);
  });

  it('keeps a large scale as it is', () => {
    expect(passed(850, 1000)?.labelParams).toEqual({ score: 850, max: 1000 });
  });

  it('shows a failed score with retries over the challenge max score', () => {
    expect(failed(20, 50, 2)).toMatchObject({
      labelKey: 'studentNodeStatus.redoWithGradeAndRetries',
      labelParams: { score: 20, max: 50, count: 2 },
    });
  });

  it('shows a failed score with one retry over the challenge max score', () => {
    expect(failed(3, 10, 1, 'RECOVERY')).toMatchObject({
      labelKey: 'studentNodeStatus.redoWithGradeAndOneRetry',
      labelParams: { score: 3, max: 10, count: 1 },
    });
  });

  it('shows a failed score without retries info over the challenge max score', () => {
    expect(failed(40, 200, null)).toMatchObject({
      labelKey: 'studentNodeStatus.redoWithGrade',
      labelParams: { score: 40, max: 200 },
    });
  });

  it('shows a failed score that risks a life over the challenge max score', () => {
    expect(failed(30, 60, 0)).toMatchObject({
      labelKey: 'studentNodeStatus.redoRiskLifeWithGrade',
      labelParams: { score: 30, max: 60 },
    });
  });

  it('adds no max score to a badge without a score', () => {
    const badge = resolveStudentNodeStatus({
      nodeType: 'practical-challenge',
      countedAttempt: { state: 'COUNTED', verdict: 'FAILED', countedScore: null, attemptsLeft: 3 },
    });
    expect(badge?.labelParams).toEqual({ count: 3 });
  });

  it('defaults to the usual challenge max score', () => {
    expect(DEFAULT_MAX_SCORE).toBe(100);
  });

  describe('dictionary texts', () => {
    const keys = [
      'passedWithGrade',
      'redoWithGrade',
      'redoWithGradeAndRetries',
      'redoWithGradeAndOneRetry',
      'redoRiskLifeWithGrade',
    ] as const;

    for (const [lang, dictionary] of [
      ['es', es],
      ['en', en],
      ['pt', pt],
    ] as const) {
      it(`${lang}: every graded text shows the score over {{ max }}, not over a fixed 10`, () => {
        for (const key of keys) {
          const text = dictionary.studentNodeStatus[key];
          expect(text).toContain('{{ score }}/{{ max }}');
          expect(text).not.toContain('/10');
        }
      });
    }

    it('renders «80/100» and «45/50» once the params are filled', () => {
      const fill = (text: string, params: Record<string, string | number>): string =>
        text.replace(/\{\{\s*(\w+)\s*\}\}/g, (_, name: string) => String(params[name]));

      const text = es.studentNodeStatus.passedWithGrade;
      expect(fill(text, passed(80)?.labelParams ?? {})).toBe('Aprobado · 80/100');
      expect(fill(text, passed(45, 50)?.labelParams ?? {})).toBe('Aprobado · 45/50');
    });
  });
});
