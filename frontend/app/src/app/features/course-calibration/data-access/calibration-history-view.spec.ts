import { describe, expect, it } from 'vitest';

import {
  casesForRubric,
  comparisonByCase,
  differenceByCriterion,
  differenceTone,
  runStatus,
  startingCasesId,
} from './calibration-history-view';
import { GoldenSetVersion, HistoryRun, RunMetric } from './calibration.models';

const run = (overrides: Partial<HistoryRun>): HistoryRun => ({
  id: 'r1',
  state: 'PASSED',
  ...overrides,
});

const metric = (caseId: string, dimension: string, human: number, model: number): RunMetric => ({
  run_id: 'r1',
  case_id: caseId,
  dimension,
  human_score: human,
  model_score: model,
  absolute_error: Math.abs(model - human),
  threshold: 10,
});

describe('calibration history in plain words', () => {
  it('names each state, telling a server failure apart from a rubric that did not pass', () => {
    expect(runStatus(run({}), 'r1')).toBe('active');
    expect(runStatus(run({ state: 'RUNNING' }), null)).toBe('running');
    expect(runStatus(run({ state: 'QUEUED' }), null)).toBe('running');
    expect(runStatus(run({}), null)).toBe('passed');
    expect(runStatus(run({ state: 'FAILED' }), null)).toBe('notPassed');
    expect(runStatus(run({ state: 'FAILED', failure_code: 'PROVIDER_UNAVAILABLE' }), null)).toBe(
      'serverFailed',
    );
    expect(runStatus(run({ state: 'FAILED', failure_code: 'PROVIDER_TIMEOUT' }), null)).toBe(
      'serverFailed',
    );
    expect(
      runStatus(run({ state: 'FAILED', failure_code: 'CALIBRATION_TIME_BUDGET_EXCEEDED' }), null),
    ).toBe('serverFailed');
    expect(runStatus(run({ state: 'FAILED', failure_code: 'SOMETHING_ELSE' }), null)).toBe(
      'notPassed',
    );
    expect(runStatus(run({ state: 'CANCELLED' }), null)).toBe('cancelled');
    expect(runStatus(run({ state: 'EXPIRED' }), null)).toBe('expired');
  });

  it('grades a distance within the limit, up to twice and beyond', () => {
    expect([2, 5, 8, 10, 11].map(points => differenceTone(points))).toEqual([
      'success',
      'success',
      'warning',
      'warning',
      'danger',
    ]);
  });

  it('averages the distance per criterion, the furthest first', () => {
    const metrics = [
      metric('a', 'claridad', 50, 52),
      metric('b', 'claridad', 50, 56),
      metric('a', 'correccion', 50, 60),
      { ...metric('b', 'x', 0, 0), dimension: null, subcriterion_id: null },
    ];
    expect(differenceByCriterion(metrics)).toEqual([
      { key: 'correccion', points: 10 },
      { key: 'claridad', points: 4 },
    ]);
  });

  it('compares the teacher and the evaluator case by case', () => {
    const metrics = [
      metric('a', 'claridad', 20, 30),
      metric('a', 'correccion', 30, 40),
      metric('b', 'claridad', 90, 60),
    ];
    expect(comparisonByCase(metrics)).toEqual([
      { caseId: 'a', teacher: 25, evaluator: 35, difference: 10, tone: 'success' },
      { caseId: 'b', teacher: 90, evaluator: 60, difference: -30, tone: 'danger' },
    ]);
  });

  it('offers only the published test cases prepared for the chosen rubric, newest first', () => {
    const set = (
      id: string,
      version: number,
      extra: Partial<GoldenSetVersion>,
    ): GoldenSetVersion => ({
      id,
      family_id: 'f',
      name: 'Casos',
      version,
      state: 'PUBLISHED',
      ...extra,
    });
    const sets = [
      set('a', 1, { prepared_for_rubric_version_id: 'r1' }),
      set('b', 2, { prepared_for_rubric_version_id: 'r1' }),
      set('c', 3, { prepared_for_rubric_version_id: 'r2' }),
      set('d', 4, { prepared_for_rubric_version_id: 'r1', state: 'DRAFT' }),
      set('e', 5, {}),
    ];
    expect(casesForRubric(sets, 'r1').map(item => item.id)).toEqual(['b', 'a']);
  });
});

describe('startingCasesId', () => {
  const sets = [{ id: 'g2' }, { id: 'g1' }];

  it('keeps the saved cases while they are offered, even when a newer set exists', () => {
    expect(startingCasesId(sets, 'g1')).toBe('g1');
  });

  it('falls back to the first set when none is saved or the saved one is not offered', () => {
    expect(startingCasesId(sets, null)).toBe('g2');
    expect(startingCasesId(sets, 'g9')).toBe('g2');
    expect(startingCasesId([], 'g1')).toBe('');
  });
});
