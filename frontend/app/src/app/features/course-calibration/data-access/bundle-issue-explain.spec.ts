import { describe, expect, it } from 'vitest';

import { criteriaOfBundle, explainBundleIssue, summarizeBundle } from './bundle-issue-explain';

const CRITERIA = [
  { key: 'autonomia', name: 'Autonomía' },
  { key: 'razonamiento', name: 'Razonamiento' },
];
const X = 'calibrationFlow.bundle.explain';

describe('explainBundleIssue', () => {
  it('names the criterion and the level of a missing level', () => {
    const issue = explainBundleIssue('/dimensions/0/levels/medium', CRITERIA);
    expect(issue.group).toEqual({
      id: 'criterion-0',
      label: { key: `${X}.group.criterion`, params: { name: 'Autonomía' } },
    });
    expect(issue.title.key).toBe(`${X}.levelMissing`);
    expect(issue.title.params).toEqual({ criterion: 'Autonomía', level: `${X}.level.medium` });
    expect(issue.fix.key).toBe(`${X}.levelFix`);
  });

  it('says which part of a level is wrong', () => {
    expect(explainBundleIssue('/dimensions/1/levels/high/example', CRITERIA).title.key).toBe(
      `${X}.levelField.example`,
    );
    expect(explainBundleIssue('/dimensions/1/levels', CRITERIA).title.key).toBe(
      `${X}.levelsMissing`,
    );
  });

  it('numbers the criterion when the file gives it no name', () => {
    const issue = explainBundleIssue('/dimensions/3/weight', CRITERIA);
    expect(issue.group.label.params).toEqual({ name: '4' });
    expect(issue.title.key).toBe(`${X}.weight`);
    expect(explainBundleIssue('/dimensions/0/other', CRITERIA).title.key).toBe(`${X}.criterion`);
  });

  it('groups what is wrong with a case under its number', () => {
    const score = explainBundleIssue('/golden_cases/1/reference_scores/razonamiento', CRITERIA);
    expect(score.group.id).toBe('case-2');
    expect(score.title).toEqual({
      key: `${X}.scoreOf`,
      params: { n: 2, criterion: 'Razonamiento' },
    });
    expect(explainBundleIssue('/golden_cases/2/reference_scores', CRITERIA).title.key).toBe(
      `${X}.scoresMissing`,
    );
    expect(explainBundleIssue('/golden_cases/0/rehearsal_scores', CRITERIA).title.key).toBe(
      `${X}.rehearsal`,
    );
    expect(explainBundleIssue('/golden_cases/0/transcript/1', CRITERIA).title.key).toBe(
      `${X}.transcript`,
    );
    expect(explainBundleIssue('/golden_cases/0/score_justifications/x', CRITERIA).title.key).toBe(
      `${X}.justification`,
    );
    expect(explainBundleIssue('/golden_cases/0/level_hint', CRITERIA).title.key).toBe(
      `${X}.caseGeneric`,
    );
  });

  it('keeps an unknown score key as the agent wrote it', () => {
    const issue = explainBundleIssue('/golden_cases/0/reference_scores/extra', CRITERIA);
    expect(issue.title.params).toEqual({ n: 1, criterion: 'extra' });
  });

  it('falls back to sentences about the whole file', () => {
    expect(explainBundleIssue('/dimensions', CRITERIA).title.key).toBe(`${X}.criteria`);
    expect(explainBundleIssue('/golden_cases', CRITERIA).title.key).toBe(`${X}.cases`);
    expect(explainBundleIssue('/skills/0', CRITERIA).title.key).toBe(`${X}.skills`);
    const unknown = explainBundleIssue('/schema_version', CRITERIA);
    expect(unknown.group.id).toBe('file');
    expect(unknown.title.key).toBe(`${X}.generic`);
    expect(explainBundleIssue('', CRITERIA).fix.key).toBe(`${X}.genericFix`);
  });
});

describe('summarizeBundle', () => {
  it('reads the criteria, the cases and the guidelines of the file', () => {
    expect(
      summarizeBundle({
        dimensions: [{ name: 'Autonomía' }, { name: 7 }, null],
        golden_cases: [{}, {}, {}],
        skills: [{}],
      }),
    ).toEqual({ criteria: ['Autonomía', '', ''], cases: 3, skills: 1 });
  });

  it('reads an empty or foreign file as nothing', () => {
    expect(summarizeBundle(null)).toEqual({ criteria: [], cases: 0, skills: 0 });
    expect(summarizeBundle({ dimensions: 'x' })).toEqual({ criteria: [], cases: 0, skills: 0 });
  });
});

describe('criteriaOfBundle', () => {
  it('pairs each criterion with the key its scores use', () => {
    expect(criteriaOfBundle({ dimensions: [{ key: 'a', name: 'A' }, { key: 1 }, null] })).toEqual([
      { key: 'a', name: 'A' },
      { key: '', name: '' },
      { key: '', name: '' },
    ]);
    expect(criteriaOfBundle(null)).toEqual([]);
  });
});
