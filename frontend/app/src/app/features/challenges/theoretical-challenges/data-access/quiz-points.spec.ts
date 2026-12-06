import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { beforeAll, describe, expect, it } from 'vitest';

import {
  isWithinSumTolerance,
  pointsFormatProblem,
  QuizPointsEntry,
  rebalancePoints,
  sumToleranceCents,
  toCents,
} from './quiz-points';

const entry = (pointsInput = ''): QuizPointsEntry => ({ pointsInput });
const points = (entries: QuizPointsEntry[]): string[] => entries.map(item => item.pointsInput);
const total = (entries: QuizPointsEntry[]): number =>
  entries.reduce((sum, item) => sum + toCents(item.pointsInput), 0);

// The points are written in es-AR; without its locale data the result depends on which spec ran first.
beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

describe('pointsFormatProblem', () => {
  it('tells an empty, a malformed and a non positive points text apart', () => {
    expect(pointsFormatProblem('')).toBe('empty');
    expect(pointsFormatProblem('   ')).toBe('empty');
    expect(pointsFormatProblem('abc')).toBe('invalid');
    expect(pointsFormatProblem('12,345')).toBe('invalid');
    expect(pointsFormatProblem('0')).toBe('notPositive');
    expect(pointsFormatProblem('-3')).toBe('notPositive');
  });

  it('accepts a positive amount with a comma or a dot and up to 2 decimals', () => {
    expect(pointsFormatProblem('12,25')).toBeNull();
    expect(pointsFormatProblem('12.5')).toBeNull();
    expect(pointsFormatProblem('2')).toBeNull();
  });
});

describe('rebalancePoints', () => {
  it('gives every question the same points rounded to the cent, accepting the 99,99 shortfall', () => {
    expect(points(rebalancePoints([entry(), entry(), entry()], 10000))).toEqual([
      '33,33',
      '33,33',
      '33,33',
    ]);
  });

  it('never goes over the full score: with 7 questions the leftover cents are handed out one by one', () => {
    const seven = rebalancePoints(
      Array.from({ length: 7 }, () => entry()),
      10000,
    );
    expect(points(seven)).toEqual(['14,29', '14,29', '14,29', '14,29', '14,28', '14,28', '14,28']);
    expect(total(seven)).toBe(10000);
  });

  it('keeps the total exact with many questions, where equal rounded shares would drift', () => {
    const entries = rebalancePoints(
      Array.from({ length: 22 }, () => entry()),
      10000,
      'es',
    );
    expect(total(entries)).toBe(10000);
  });

  it('gives one question the full score', () => {
    expect(points(rebalancePoints([entry()], 10000))).toEqual(['100,00']);
  });

  it('overwrites the points typed before, since nothing is typed by hand any more', () => {
    expect(points(rebalancePoints([entry('40'), entry('abc')], 10000))).toEqual(['50,00', '50,00']);
  });

  it('returns nothing for a quiz without questions', () => {
    expect(rebalancePoints([], 10000)).toEqual([]);
  });
});

describe('sum tolerance (0,005 per question, up to 0,05)', () => {
  const within = (sum: number, questions: number, scale: 10 | 100 = 100): boolean =>
    isWithinSumTolerance(sum, scale * 100, questions, scale);

  it('allows half a cent per question, in whole cents', () => {
    expect([1, 2, 3, 6, 7, 10, 20].map(sumToleranceCents)).toEqual([0, 1, 1, 3, 3, 5, 5]);
  });

  it('accepts 3 x 33,33 (99,99) and rejects 99,98 with 3 questions', () => {
    expect(within(9999, 3)).toBe(true);
    expect(within(9998, 3)).toBe(false);
  });

  it('rejects every overshoot, including 100,01 with 3 questions', () => {
    expect(within(10001, 3)).toBe(false);
    expect(within(10002, 6)).toBe(false);
    expect(within(10003, 7)).toBe(false);
  });

  it('caps the tolerance at 0,05 from 10 questions on', () => {
    expect(within(9995, 10)).toBe(true);
    expect(within(9994, 10)).toBe(false);
    expect(within(10005, 20)).toBe(false);
    expect(within(10006, 20)).toBe(false);
  });

  it('accepts the exact total and a small shortfall only', () => {
    expect(within(10000, 1)).toBe(true);
    expect(within(10001, 3)).toBe(false);
    expect(within(9999, 1)).toBe(false);
  });

  it('measures the tolerance on 100 when the quiz is graded on 10', () => {
    // On 10, a hundredth missing is a tenth on 100 (10 cents), far above the 1 cent of 3 questions.
    expect(isWithinSumTolerance(999, 1000, 3, 10)).toBe(false);
    expect(isWithinSumTolerance(1000, 1000, 3, 10)).toBe(true);
  });
});
