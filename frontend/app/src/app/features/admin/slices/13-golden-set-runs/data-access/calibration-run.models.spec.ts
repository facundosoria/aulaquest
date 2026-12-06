import {
  readDimensionErrors,
  readRunDate,
  readRunId,
  readRunMae,
  readRunVerdict,
  readScalarFields,
  toCalibrationRuns,
  toRunDetail,
} from './calibration-run.models';

describe('calibration-run models', () => {
  describe('toCalibrationRuns', () => {
    it('returns a bare array answer untouched', () => {
      const runs = [{ id: 'run-1' }];

      expect(toCalibrationRuns(runs)).toBe(runs);
    });

    it('unwraps an array hidden under a known wrapper key', () => {
      expect(toCalibrationRuns({ items: [{ id: 'a' }] })).toEqual([{ id: 'a' }]);
      expect(toCalibrationRuns({ content: [{ id: 'b' }] })).toEqual([{ id: 'b' }]);
      expect(toCalibrationRuns({ data: [{ id: 'c' }] })).toEqual([{ id: 'c' }]);
    });

    it('returns an empty array for an unrecognized answer', () => {
      expect(toCalibrationRuns({ total: 2 })).toEqual([]);
      expect(toCalibrationRuns(null)).toEqual([]);
      expect(toCalibrationRuns('nope')).toEqual([]);
    });
  });

  describe('field readers', () => {
    it('reads the id under any of its aliases', () => {
      expect(readRunId({ id: 'a' })).toBe('a');
      expect(readRunId({ runId: 'b' })).toBe('b');
      expect(readRunId({ run_id: 'c' })).toBe('c');
      expect(readRunId({})).toBeUndefined();
    });

    it('reads the verdict under any of its aliases', () => {
      expect(readRunVerdict({ state: 'PASSED' })).toBe('PASSED');
      expect(readRunVerdict({ verdict: 'FAILED' })).toBe('FAILED');
      expect(readRunVerdict({ status: 'RUNNING' })).toBe('RUNNING');
      expect(readRunVerdict({})).toBeUndefined();
    });

    it('reads the MAE under any of its aliases', () => {
      expect(readRunMae({ mae: 2.1 })).toBe(2.1);
      expect(readRunMae({ maeFinal: 3.4 })).toBe(3.4);
      expect(readRunMae({ mae_final: 4.5 })).toBe(4.5);
      expect(readRunMae({})).toBeUndefined();
    });

    it('reads the date under any of its aliases', () => {
      expect(readRunDate({ createdAt: '2026-10-04T12:00:00Z' })).toBe('2026-10-04T12:00:00Z');
      expect(readRunDate({ created_at: '2026-10-04T12:00:00Z' })).toBe('2026-10-04T12:00:00Z');
      expect(readRunDate({ timestamp: '2026-10-04T12:00:00Z' })).toBe('2026-10-04T12:00:00Z');
      expect(readRunDate({})).toBeUndefined();
    });
  });

  describe('readDimensionErrors', () => {
    it('reads the per-dimension errors under any of their aliases', () => {
      expect(readDimensionErrors({ errorsByDimension: { clarity: 0.5 } })).toEqual([
        { dimension: 'clarity', value: 0.5 },
      ]);
      expect(readDimensionErrors({ errors_by_dimension: { depth: 0.2 } })).toEqual([
        { dimension: 'depth', value: 0.2 },
      ]);
      expect(readDimensionErrors({ errors: { style: 0.1 } })).toEqual([
        { dimension: 'style', value: 0.1 },
      ]);
    });

    it('returns an empty list when the run carries no dimension errors', () => {
      expect(readDimensionErrors({})).toEqual([]);
      expect(readDimensionErrors({ errors: 'none' })).toEqual([]);
    });
  });

  describe('readScalarFields', () => {
    it('returns the scalar fields that are not excluded', () => {
      const run = { id: 'run-1', model: 'gpt-4o-mini', threshold: 5, nested: { a: 1 } };

      expect(readScalarFields(run, ['id'])).toEqual([
        { key: 'model', value: 'gpt-4o-mini' },
        { key: 'threshold', value: '5' },
      ]);
    });
  });
});

describe('toRunDetail', () => {
  it('merges the run and its errors by dimension', () => {
    expect(toRunDetail({ run: { id: 'r1' }, dimension_errors: { STYLE: 1 } })).toEqual({
      id: 'r1',
      errors_by_dimension: { STYLE: 1 },
    });
  });

  it('returns any other shape as it came', () => {
    const flat = { id: 'r1', errors_by_dimension: { STYLE: 1 } };
    expect(toRunDetail(flat)).toBe(flat);
    expect(toRunDetail({ run: 'r1' })).toEqual({ run: 'r1' });
    expect(toRunDetail(null)).toBeNull();
    expect(toRunDetail(['r1'])).toEqual(['r1']);
  });
});
