import { describe, expect, it } from 'vitest';

import {
  DEFAULT_GRADE_SCALE,
  GRADE_SCALES,
  convertScaleCents,
  formatCents,
  formatInScale,
  fullScoreCents,
  gradeScaleOf,
  toScaleCents,
  toStoredCents,
} from './grade-scale';

describe('grade scale (HU71)', () => {
  describe('gradeScaleOf', () => {
    it('reads 10 and 100 as they come', () => {
      expect(gradeScaleOf(10)).toBe(10);
      expect(gradeScaleOf(100)).toBe(100);
    });

    it('reads a missing scale as 100, like a content composed before HU71 (CA3)', () => {
      expect(DEFAULT_GRADE_SCALE).toBe(100);
      expect(gradeScaleOf(undefined)).toBe(100);
      expect(gradeScaleOf(null)).toBe(100);
    });
  });

  describe('toScaleCents', () => {
    it('divides by 10 on a scale of 10 and rounds 87,55 up to 8,76 (escenario 3)', () => {
      expect(toScaleCents(87.55, 10)).toBe(876);
    });

    it('leaves a value on 100 as it is', () => {
      expect(toScaleCents(87.55, 100)).toBe(8755);
      expect(toScaleCents(33.33, 100)).toBe(3333);
    });

    it('converts the full score and the zero grade (D16)', () => {
      expect(toScaleCents(100, 10)).toBe(1000);
      expect(toScaleCents(0, 10)).toBe(0);
    });

    it('rounds half away from zero, also for penalties (HU69)', () => {
      expect(toScaleCents(0.05, 10)).toBe(1);
      expect(toScaleCents(-0.05, 10)).toBe(-1);
      expect(toScaleCents(-87.55, 10)).toBe(-876);
      expect(toScaleCents(-2.5, 10)).toBe(-25);
    });

    it('rounds down below half', () => {
      expect(toScaleCents(33.33, 10)).toBe(333);
      expect(toScaleCents(66.67, 10)).toBe(667);
    });

    it('gives 0 and not -0 when a penalty rounds to nothing', () => {
      expect(toScaleCents(-0.04, 10)).toBe(0);
    });
  });

  describe('formatCents and formatInScale', () => {
    it('formats cents with a decimal comma', () => {
      expect(formatCents(876)).toBe('8,76');
      expect(formatCents(10000)).toBe('100,00');
      expect(formatCents(-50)).toBe('-0,50');
    });

    it('writes the decimal separator of the locale it is given', () => {
      expect(formatCents(876, 'en')).toBe('8.76');
      expect(formatCents(10000, 'en')).toBe('100.00');
      expect(formatCents(-50, 'en')).toBe('-0.50');
      expect(formatInScale(87.55, 10, 'en')).toBe('8.76');
      expect(formatInScale(87.55, 100, 'es-AR')).toBe('87,55');
    });

    it('never writes a minus sign in front of a zero', () => {
      expect(formatCents(0)).toBe('0,00');
      expect(formatCents(-0, 'en')).toBe('0.00');
    });

    it('shows a grade on 100 in the scale of the content', () => {
      expect(formatInScale(87.55, 10)).toBe('8,76');
      expect(formatInScale(87.55, 100)).toBe('87,55');
      expect(formatInScale(0, 10)).toBe('0,00');
      expect(formatInScale(-5, 10)).toBe('-0,50');
    });
  });

  describe('toStoredCents', () => {
    it('multiplies by 10 what is typed on a scale of 10, exactly (escenario 1)', () => {
      expect(toStoredCents(1000, 10)).toBe(10000);
      expect(toStoredCents(333, 10)).toBe(3330);
      expect(toStoredCents(1, 10)).toBe(10);
    });

    it('leaves what is typed on a scale of 100 as it is', () => {
      expect(toStoredCents(3333, 100)).toBe(3333);
    });

    it('turns a split that adds up to 10,00 into one that adds up to 100,00', () => {
      const typed = [334, 333, 333];
      const stored = typed.map(cents => toStoredCents(cents, 10));
      expect(stored.reduce((sum, cents) => sum + cents, 0)).toBe(10000);
    });
  });

  describe('convertScaleCents', () => {
    it('moves 50,00 on 100 to 5,00 on 10 and back', () => {
      expect(convertScaleCents(5000, 100, 10)).toBe(500);
      expect(convertScaleCents(500, 10, 100)).toBe(5000);
    });

    it('rounds when going down loses a decimal', () => {
      expect(convertScaleCents(3333, 100, 10)).toBe(333);
      expect(convertScaleCents(6667, 100, 10)).toBe(667);
    });

    it('leaves the amount as it is on the same scale', () => {
      expect(convertScaleCents(3333, 100, 100)).toBe(3333);
      expect(convertScaleCents(333, 10, 10)).toBe(333);
    });
  });

  describe('fullScoreCents', () => {
    it('offers 100 first and then 10', () => {
      expect(GRADE_SCALES).toEqual([100, 10]);
    });

    it('totals 10,00 on a scale of 10 and 100,00 on a scale of 100', () => {
      expect(fullScoreCents(10)).toBe(1000);
      expect(fullScoreCents(100)).toBe(10000);
    });
  });
});
