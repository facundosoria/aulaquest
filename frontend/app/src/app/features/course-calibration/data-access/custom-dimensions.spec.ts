import { describe, expect, it } from 'vitest';

import { PackDimension } from './catalogs.models';
import {
  anchorOf,
  customDimensionErrors,
  DimensionMessages,
  emptyAnchors,
  newDimension,
  parseNumber,
  withEveryAnchor,
} from './custom-dimensions';

const MESSAGES: DimensionMessages = {
  required: 'required',
  duplicateKey: 'duplicate',
  weight: 'weight',
  score: 'score',
  noDimensions: 'none',
  weights: total => `total ${total}`,
};

const complete = (key: string, weight: number | null): PackDimension => ({
  key,
  label: `Label ${key}`,
  criterion: 'Qué mira',
  weight,
  anchors: {
    low: { behavior: 'bajo', reference_score: 30, example: 'ej' },
    medium: { behavior: 'medio', reference_score: 60, example: 'ej' },
    high: { behavior: 'alto', reference_score: 90, example: 'ej' },
  },
});

describe('custom dimensions rules', () => {
  it('accepts one dimension with the whole weight, there is no minimum of five', () => {
    expect(customDimensionErrors('Rúbrica', [complete('a', 100)], MESSAGES, true)).toEqual({});
  });

  it('accepts any number of dimensions adding up to 100', () => {
    const seven = ['a', 'b', 'c', 'd', 'e', 'f', 'g'].map((key, i) =>
      complete(key, i === 0 ? 40 : 10),
    );

    expect(customDimensionErrors('Rúbrica', seven, MESSAGES, true)).toEqual({});
  });

  it('asks for a name and for every field of a draft, even when it is not published', () => {
    const errors = customDimensionErrors(
      ' ',
      [{ key: '', label: '', criterion: '', anchors: emptyAnchors(), weight: null }],
      MESSAGES,
      false,
    );

    expect(errors).toMatchObject({
      name: 'required',
      '0.key': 'required',
      '0.label': 'required',
      '0.criterion': 'required',
      '0.weight': 'weight',
      '0.low.behavior': 'required',
      '0.medium.example': 'required',
      '0.high.reference_score': 'score',
    });
    expect(errors['dimensions']).toBeUndefined();
  });

  it('flags a repeated key on the second dimension, not the first', () => {
    const errors = customDimensionErrors(
      'Rúbrica',
      [complete('a', 50), complete(' a ', 50)],
      MESSAGES,
      true,
    );

    expect(errors).toEqual({ '1.key': 'duplicate' });
  });

  it('rejects scores outside 0 to 100 or with decimals', () => {
    const dimension = complete('a', 100);
    dimension.anchors.low = { behavior: 'b', example: 'e', reference_score: 101 };
    dimension.anchors.high = { behavior: 'b', example: 'e', reference_score: 80.5 };

    const errors = customDimensionErrors('Rúbrica', [dimension], MESSAGES, false);

    expect(errors).toEqual({ '0.low.reference_score': 'score', '0.high.reference_score': 'score' });
  });

  it('needs a dimension and a total of 100 only to publish', () => {
    expect(customDimensionErrors('Rúbrica', [], MESSAGES, false)).toEqual({});
    expect(customDimensionErrors('Rúbrica', [], MESSAGES, true)).toEqual({ dimensions: 'none' });
    expect(
      customDimensionErrors('Rúbrica', [complete('a', 60), complete('b', 30)], MESSAGES, true),
    ).toEqual({ dimensions: 'total 90' });
  });

  it('builds a new dimension with a key nobody uses', () => {
    expect(newDimension([]).key).toBe('dimension_1');
    expect(newDimension([complete('dimension_2', 50)]).key).toBe('dimension_3');
    expect(newDimension([complete('dimension_2', 50), complete('x', 50)])).toMatchObject({
      key: 'dimension_3',
      label: '',
      weight: null,
    });
  });

  it('completes the anchors a dimension came without', () => {
    const loaded = {
      ...complete('a', 100),
      anchors: { low: null, medium: null, high: null },
    } as unknown as PackDimension;

    const editable = withEveryAnchor(loaded);

    expect(anchorOf(editable, 'medium')).toEqual({
      behavior: '',
      reference_score: null,
      example: '',
    });
  });

  it('reads a typed number, or null when it is empty or not a number', () => {
    expect(parseNumber('42')).toBe(42);
    expect(parseNumber(' ')).toBeNull();
    expect(parseNumber('abc')).toBeNull();
  });
});
