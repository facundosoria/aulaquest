import { describe, expect, it } from 'vitest';

import {
  candidateLabel,
  errorsByDimension,
  historyRunsOf,
  profilePairOf,
  versionLabel,
} from './institutional-calibration-view';

describe('institutional calibration view', () => {
  it('reads the profile pair only when both versions came', () => {
    expect(profilePairOf({ rubric_version_id: 't1', golden_set_version_id: 'g1' })).toEqual({
      rubricId: 't1',
      goldenSetId: 'g1',
    });
    expect(profilePairOf({ rubric_version_id: 't1' })).toBeNull();
    expect(profilePairOf(null)).toBeNull();
  });

  it('keeps only the runs with an id and a state', () => {
    const runs = historyRunsOf({ items: [{ id: 'r1', state: 'PASSED' }, { state: 'QUEUED' }] });

    expect(runs.map(item => item.id)).toEqual(['r1']);
  });

  it('names versions and candidates the way the selects show them', () => {
    expect(versionLabel({ name: 'Institucional', version: 2 })).toBe('Institucional · v2');
    expect(versionLabel(undefined)).toBe('');
    expect(candidateLabel({ id: 'd1', provider_key: 'groq', model_id: 'llama' })).toBe(
      'groq · llama',
    );
    expect(
      candidateLabel({
        id: 'd1',
        display_name: 'Groq Lara Test',
        credential_name: 'Groq Credential',
        provider_key: 'groq',
        model_id: 'qwen3.8',
      }),
    ).toBe('Groq Lara Test · qwen3.8');
    expect(
      candidateLabel({
        id: 'd1',
        display_name: '',
        credential_name: 'Groq Credential',
        model_id: 'm',
      }),
    ).toBe('Groq Credential · m');
    expect(candidateLabel({ id: 'd1' })).toBe('d1');
  });

  it('supports run_id/runId id fallbacks in historyRunsOf', () => {
    const runs = historyRunsOf({
      items: [
        { run_id: 'r-alt-1', status: 'COMPLETED' },
        { runId: 'r-alt-2', status: 'FAILED' },
      ],
    });

    expect(runs).toEqual([
      expect.objectContaining({ id: 'r-alt-1', state: 'COMPLETED' }),
      expect.objectContaining({ id: 'r-alt-2', state: 'FAILED' }),
    ]);
  });

  it('does not read a verdict as the run state', () => {
    expect(historyRunsOf({ items: [{ id: 'r1', verdict: 'PASSED' }] })).toEqual([]);
  });

  it('sorts the error per dimension, the largest first, rounded to one decimal', () => {
    expect(errorsByDimension({ errors_by_dimension: { A: 1.26, B: 4, C: 'x' } })).toEqual([
      { key: 'B', points: 4 },
      { key: 'A', points: 1.3 },
    ]);
    expect(errorsByDimension({})).toEqual([]);
  });
});
