import { describe, expect, it } from 'vitest';

import { DIMENSIONS, RubricDimension } from './calibration.models';
import {
  balanceMessage,
  institutionalDimensions,
  institutionalRubricErrors,
  parseNumber,
} from './rubric-editing';

const complete = (key: (typeof DIMENSIONS)[number], weight: number | null): RubricDimension => ({
  key,
  label: null,
  criterion: 'c',
  weight,
  anchors: {
    low: { behavior: 'b', reference_score: 10, example: null },
    medium: { behavior: 'b', reference_score: 50, example: null },
    high: { behavior: 'b', reference_score: 90, example: null },
  },
});

const rubric = (weights: (number | null)[]): RubricDimension[] =>
  DIMENSIONS.map((key, i) => complete(key, weights[i]));

describe('institutional rubric editing', () => {
  it('fills the five dimensions in display order, whatever the backend sent', () => {
    const dimensions = institutionalDimensions([complete('EFFICIENCY', 40)]);

    expect(dimensions.map(dimension => dimension.key)).toEqual([...DIMENSIONS]);
    expect(dimensions[4].weight).toBe(40);
    expect(dimensions[0].anchors?.low).toEqual({
      behavior: '',
      reference_score: null,
      example: '',
    });
  });

  it('keeps the typed number, or null when the field is empty or not a number', () => {
    expect(parseNumber('35')).toBe(35);
    expect(parseNumber('35.5')).toBe(35.5);
    expect(parseNumber(' ')).toBeNull();
    expect(parseNumber('abc')).toBeNull();
  });

  it('says how much weight is missing, extra or that it is complete', () => {
    expect(balanceMessage(rubric([20, 20, 20, 20, 10]))).toEqual({
      key: 'courses.calibration.rubricEditor.balance.missing',
      params: { total: 90, missing: 10 },
    });
    expect(balanceMessage(rubric([20, 20, 20, 20, 30])).key).toBe(
      'courses.calibration.rubricEditor.balance.extra',
    );
    expect(balanceMessage(rubric([20, 20, 20, 20, 20])).key).toBe(
      'courses.calibration.rubricEditor.balance.complete',
    );
  });

  it('accepts a complete rubric and points at each invalid field otherwise', () => {
    const t = (key: string): string => key;

    expect(institutionalRubricErrors('R', rubric([20, 20, 20, 20, 20]), t, 'b')).toEqual({});

    const invalid = rubric([20, 20, 20, 20, 20.5]);
    invalid[1] = { ...invalid[1], anchors: { ...invalid[1].anchors!, high: null } };
    const errors = institutionalRubricErrors(' ', invalid, t, 'b');

    expect(errors['name']).toBe('courses.calibration.rubricEditor.errors.name');
    expect(errors['EFFICIENCY.weight']).toBe('courses.calibration.rubricEditor.errors.weight');
    expect(errors['CLARITY.high.behavior']).toBe(
      'courses.calibration.rubricEditor.errors.behavior',
    );
  });

  it('shows the weight summary on the first weight when only the total is wrong', () => {
    const errors = institutionalRubricErrors(
      'R',
      rubric([20, 20, 20, 20, 10]),
      k => k,
      'faltan 10',
    );

    expect(errors).toEqual({ 'AUTONOMY.weight': 'faltan 10' });
  });

  it('rejects anchors whose scores do not increase', () => {
    const flat = rubric([20, 20, 20, 20, 20]);
    flat[0] = {
      ...flat[0],
      anchors: {
        low: { behavior: 'b', reference_score: 50, example: null },
        medium: { behavior: 'b', reference_score: 50, example: null },
        high: { behavior: 'b', reference_score: 90, example: null },
      },
    };

    expect(institutionalRubricErrors('R', flat, k => k, 'b')).toEqual({
      'AUTONOMY.high.reference_score': 'courses.calibration.rubricEditor.errors.increasing',
    });
  });
});
