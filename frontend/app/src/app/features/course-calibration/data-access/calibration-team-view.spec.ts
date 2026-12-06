import { describe, expect, it } from 'vitest';

import { teamAttemptOf } from './calibration-team-view';
import { RunMetric, RunTeam, TeamDimension, TeamReading } from './calibration.models';

const reading = (level: 'low' | 'medium' | 'high', score: number): TeamReading => ({
  level,
  score,
  turn: 2,
  citation: 'porque el contador no cambia',
});

const row = (caseId: string, dimension: string, team?: TeamDimension): RunMetric => ({
  run_id: 'r1',
  case_id: caseId,
  dimension,
  human_score: 60,
  model_score: 60,
  absolute_error: 0,
  threshold: 10,
  ...(team ? { team } : {}),
});

const caseLabel = (id: string): string => `Caso ${id}`;
const criterion = (key: string): string => key.toLowerCase();
const full: RunTeam = { complete: true, missing: [], doubtful_cases: 0 };

describe('team reading of a calibration run', () => {
  it('reads a case where A and B agree as a hit against the teacher', () => {
    const team: TeamDimension = {
      resolution: 'AGREED',
      reference_level: 'medium',
      level: 'medium',
      a: reading('medium', 60),
      b: reading('medium', 62),
    };
    const view = teamAttemptOf([row('1', 'AUTONOMY', team)], full, caseLabel, criterion);
    const item = view?.cases[0];
    expect(item?.doubt).toBe(false);
    expect(item?.criteria[0]).toMatchObject({
      arbitrated: false,
      matches: true,
      teamLevel: 'medium',
    });
    expect(view?.incomplete).toBe(false);
  });

  it('shows the arbiter when A and B differ and it sides with one', () => {
    const team: TeamDimension = {
      resolution: 'ARBITER_B',
      reference_level: 'high',
      level: 'high',
      a: reading('medium', 55),
      b: reading('high', 85),
      arbiter: { decision: 'CHOSEN', side: 'B', rule: 'skill:bloom' },
    };
    const item = teamAttemptOf([row('1', 'CLARITY', team)], full, caseLabel, criterion)?.cases[0];
    expect(item?.criteria[0]).toMatchObject({ arbitrated: true, matches: true, teamLevel: 'high' });
    expect(item?.criteria[0].arbiter?.rule).toBe('skill:bloom');
    expect(item?.criteria[0].a?.citation).toContain('contador');
  });

  it('counts a doubt as a doubt, never as a hit', () => {
    const team: TeamDimension = {
      resolution: 'DOUBT',
      reference_level: 'low',
      a: reading('low', 20),
      b: reading('high', 85),
      arbiter: { decision: 'DOUBT', reason: 'ninguna regla lo resuelve' },
    };
    const metrics = [
      row('1', 'AUTONOMY', team),
      row('1', 'CLARITY', { resolution: 'AGREED', level: 'low', reference_level: 'low' }),
    ];
    const view = teamAttemptOf(
      metrics,
      { complete: true, missing: [], doubtful_cases: 1 },
      caseLabel,
      criterion,
    );
    expect(view?.cases[0].doubt).toBe(true);
    expect(view?.cases[0].criteria[0]).toMatchObject({
      doubt: true,
      matches: null,
      teamLevel: null,
    });
    expect(view?.doubtfulCases).toBe(1);
  });

  it('tells an incomplete team without blocking anything', () => {
    const view = teamAttemptOf(
      [row('1', 'AUTONOMY')],
      { complete: false, missing: ['EVALUATOR_B', 'EVALUATOR_ARBITER'], doubtful_cases: 0 },
      caseLabel,
      criterion,
    );
    expect(view).toEqual({ cases: [], incomplete: true, doubtfulCases: 0 });
  });

  it('returns nothing for a run without team data (older runs)', () => {
    expect(teamAttemptOf([row('1', 'AUTONOMY')], null, caseLabel, criterion)).toBeNull();
    expect(teamAttemptOf([row('1', 'AUTONOMY')], undefined, caseLabel, criterion)).toBeNull();
  });
});
