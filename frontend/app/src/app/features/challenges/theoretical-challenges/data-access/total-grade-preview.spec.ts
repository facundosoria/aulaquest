import { describe, expect, it } from 'vitest';

import { PreviewQuestion, previewTotalGrade } from './total-grade-preview';

/** Three questions of 33,33 each, all graded: the total is 100,00 on a scale of 100. */
const threeOfThirtyThree = (obtained: readonly (number | null)[]): PreviewQuestion[] =>
  obtained.map((points, index) => ({
    key: `q${index + 1}`,
    pointsPossible: 33.33,
    pointsObtained: points,
  }));

describe('previewTotalGrade (10.3b)', () => {
  it('gives 100,00 when the three questions of 33,33 are all right', () => {
    const questions = threeOfThirtyThree([33.33, 33.33, 33.33]);

    const preview = previewTotalGrade(questions, {}, 100);

    expect(preview.before).toBe(100);
    expect(preview.after).toBe(100);
    expect(preview.delta).toBe(0);
  });

  it('gives 66,67 when one of the three is wrong (66,66 over 99,99, half up)', () => {
    const questions = threeOfThirtyThree([33.33, 33.33, 0]);

    expect(previewTotalGrade(questions, {}, 100).before).toBe(66.67);
  });

  it('divides by 10 on a scale of 10: 66,67 is 6,67', () => {
    const questions = threeOfThirtyThree([33.33, 33.33, 0]);

    expect(previewTotalGrade(questions, {}, 10).before).toBe(6.67);
  });

  it('does not change the grade when the points possible add up to 100,00', () => {
    const halves: PreviewQuestion[] = [
      { key: 'a', pointsPossible: 50, pointsObtained: 50 },
      { key: 'b', pointsPossible: 50, pointsObtained: 0 },
    ];
    const quarters: PreviewQuestion[] = [25, 25, 25, 25].map((max, index) => ({
      key: `q${index}`,
      pointsPossible: max,
      pointsObtained: index < 2 ? max : 0,
    }));

    // Both sets sum 100,00 of points possible: the grade is the share obtained, not a rescaled one.
    expect(previewTotalGrade(halves, {}, 100).before).toBe(50);
    expect(previewTotalGrade(quarters, {}, 100).before).toBe(50);
  });

  it('applies an edit without touching the other questions', () => {
    const questions = threeOfThirtyThree([33.33, 33.33, 0]);

    const preview = previewTotalGrade(questions, { q3: 33.33 }, 100);

    expect(preview.before).toBe(66.67);
    expect(preview.after).toBe(100);
    expect(preview.delta).toBe(33.33);
  });

  it('shows the difference in the scale, as 8,75 between 72,50 and 81,25', () => {
    const questions: PreviewQuestion[] = [
      { key: 'a', pointsPossible: 50, pointsObtained: 36.25 },
      { key: 'b', pointsPossible: 50, pointsObtained: 36.25 },
    ];

    const preview = previewTotalGrade(questions, { a: 45 }, 100);

    expect(preview.before).toBe(72.5);
    expect(preview.after).toBe(81.25);
    expect(preview.delta).toBe(8.75);
  });

  it('keeps the total between 0 and 100 when a penalty takes it below zero', () => {
    const questions: PreviewQuestion[] = [{ key: 'a', pointsPossible: 50, pointsObtained: 50 }];

    expect(previewTotalGrade(questions, { a: -50 }, 100).after).toBe(0);
  });

  it('returns null when a question has no points yet and no edit covers it', () => {
    const questions: PreviewQuestion[] = [
      { key: 'a', pointsPossible: 50, pointsObtained: 50 },
      { key: 'b', pointsPossible: 50, pointsObtained: null },
    ];

    const preview = previewTotalGrade(questions, {}, 100);

    expect(preview).toEqual({ before: null, after: null, delta: null });
    expect(previewTotalGrade(questions, { b: 50 }, 100).after).toBe(100);
  });

  it('returns null when the questions add up to no points at all', () => {
    const questions: PreviewQuestion[] = [{ key: 'a', pointsPossible: 0, pointsObtained: 0 }];

    expect(previewTotalGrade(questions, {}, 100).before).toBeNull();
  });
});
