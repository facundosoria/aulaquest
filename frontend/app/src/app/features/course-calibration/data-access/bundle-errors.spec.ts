import { describe, expect, it } from 'vitest';

import { Criterion } from './authoring-criteria';
import { describeBundleError, describeBundleErrors } from './bundle-errors';

const criteria: Criterion[] = [
  { name: 'Claridad', weight: 60, description: 'Explica con sus palabras qué hace.' },
  { name: 'Corrección técnica', weight: 40, description: 'Funciona en los casos borde.' },
];

describe('server errors by path', () => {
  it('explains each missing level using the criterion name', () => {
    const problems = describeBundleErrors(
      {
        path: '/golden_cases',
        code: 'LEVELS_MISSING',
        message: '',
        params: { criterion: 'claridad', missing: { LOW: 2, MEDIUM: 0, HIGH: 1 } },
      },
      criteria,
    );
    expect(problems.map(problem => problem.what)).toEqual([
      { key: 'calibrationCopilot.coverage.LOW', params: { count: 2, criterion: 'Claridad' } },
      { key: 'calibrationCopilot.coverage.HIGH', params: { count: 1, criterion: 'Claridad' } },
    ]);
  });
  it('points a level field to its criterion and level', () => {
    const problem = describeBundleError(
      { path: 'dimensions[1].levels.medium.example', code: 'REQUIRED', message: 'x' },
      criteria,
    );
    expect(problem).toEqual({
      step: 'levels',
      index: 1,
      where: {
        key: 'calibrationFlow.problems.whereLevel.medium',
        params: { criterion: 'Corrección técnica' },
      },
      what: { key: 'calibrationFlow.problems.required.example' },
    });
  });

  it('points a case score to the case and the criterion of its key', () => {
    const problem = describeBundleError(
      {
        path: 'golden_cases[2].reference_scores.correccion_tecnica',
        code: 'OUT_OF_RANGE',
        message: 'x',
      },
      criteria,
    );
    expect(problem.step).toBe('cases');
    expect(problem.index).toBe(2);
    expect(problem.where).toEqual({
      key: 'calibrationFlow.problems.whereCaseCriterion',
      params: { n: 3, criterion: 'Corrección técnica' },
    });
    expect(problem.what.key).toBe('calibrationFlow.problems.code.OUT_OF_RANGE');
  });

  it('handles transcripts, whole lists and unknown codes', () => {
    expect(
      describeBundleError(
        { path: 'golden_cases[0].transcript[3].content', code: 'REQUIRED', message: '' },
        criteria,
      ).what.key,
    ).toBe('calibrationFlow.problems.required.message');
    expect(
      describeBundleError({ path: 'golden_cases', code: 'KEYS_MISMATCH', message: '' }, criteria)
        .where.key,
    ).toBe('calibrationFlow.problems.whereAllCases');
    const unknown = describeBundleError({ path: '', code: 'SOMETHING_NEW', message: '' }, criteria);
    expect(unknown.step).toBe('criteria');
    expect(unknown.what.key).toBe('calibrationFlow.problems.code.INVALID_VALUE');
    expect(
      describeBundleError(
        { path: 'dimensions[0]', code: 'LEVELS_NOT_ORDERED', message: '' },
        criteria,
      ).step,
    ).toBe('levels');
  });
});
