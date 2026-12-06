import { describe, expect, it } from 'vitest';

import { Criterion } from './authoring-criteria';
import {
  addMessage,
  BundleDraft,
  blankDraft,
  bundleFromDraft,
  CaseDraft,
  caseProblemCount,
  draftFromBundle,
  draftProblems,
  parseScore,
  zoneOf,
} from './bundle-draft';
import { RubricBundle } from './rubric-authoring.models';

const criteria: Criterion[] = [
  { name: 'Claridad', weight: 60, description: 'Explica con sus palabras qué hace.' },
  { name: 'Corrección técnica', weight: 40, description: 'Funciona en los casos borde.' },
];

const level = (score: number) => ({ behavior: 'Hace algo', example: 'Un ejemplo', score });

const caseOf = (overrides: Partial<CaseDraft> = {}): CaseDraft => ({
  hint: 'LOW',
  messages: [
    { role: 'STUDENT', text: 'No me anda.' },
    { role: 'TUTOR', text: '¿Qué probaste?' },
  ],
  scores: [20, 30],
  justifications: ['Bajo', 'Bajo'],
  ...overrides,
});

const draft = (): BundleDraft => ({
  dimensions: [
    { levels: [level(20), level(55), level(90)] },
    { levels: [level(25), level(60), level(85)] },
  ],
  cases: [caseOf(), caseOf({ hint: 'MEDIUM' }), caseOf({ hint: 'HIGH' })],
});

describe('score zones', () => {
  it('splits 0-100 into low, medium and high', () => {
    expect([0, 39, 40, 69, 70, 100].map(zoneOf)).toEqual([
      'low',
      'low',
      'medium',
      'medium',
      'high',
      'high',
    ]);
  });

  it('reads a typed score as a whole number between 0 and 100', () => {
    expect(parseScore('72')).toBe(72);
    expect(parseScore('72.6')).toBe(73);
    expect(parseScore('150')).toBe(100);
    expect(parseScore('-3')).toBe(0);
    expect(parseScore('')).toBeNull();
    expect(parseScore('abc')).toBeNull();
  });
});

describe('bundle and draft', () => {
  it('goes from draft to bundle and back without losing anything', () => {
    const bundle = bundleFromDraft(criteria, draft());
    expect(bundle.schema_version).toBe(1);
    expect(bundle.dimensions.map(item => item.key)).toEqual(['claridad', 'correccion_tecnica']);
    expect(bundle.dimensions[0].levels.medium).toEqual({
      behavior: 'Hace algo',
      example: 'Un ejemplo',
      reference_score: 55,
    });
    expect(bundle.golden_cases[1]).toEqual({
      level_hint: 'MEDIUM',
      transcript: [
        { role: 'STUDENT', content: 'No me anda.' },
        { role: 'TUTOR', content: '¿Qué probaste?' },
      ],
      reference_scores: { claridad: 20, correccion_tecnica: 30 },
      score_justifications: { claridad: 'Bajo', correccion_tecnica: 'Bajo' },
    });
    expect(draftFromBundle(bundle, criteria)).toEqual(draft());
  });

  it('keeps the level the bundle brings and leaves the case without one otherwise', () => {
    const bundle: RubricBundle = {
      schema_version: 1,
      dimensions: [],
      golden_cases: [
        { level_hint: 'HIGH', transcript: [], reference_scores: {}, score_justifications: {} },
        { transcript: [], reference_scores: {}, score_justifications: {} },
        { transcript: [], reference_scores: {}, score_justifications: {} },
      ],
    };
    expect(draftFromBundle(bundle, criteria).cases.map(item => item.hint)).toEqual([
      'HIGH',
      null,
      null,
    ]);
  });

  it('starts a blank draft with no level chosen in any case', () => {
    expect(blankDraft(2, 3).cases.map(item => item.hint)).toEqual([null, null, null]);
  });

  it('does not send a level for a case that has none', () => {
    const value = draft();
    value.cases[0] = caseOf({ hint: null });
    const [first, second] = bundleFromDraft(criteria, value).golden_cases;
    expect('level_hint' in first).toBe(false);
    expect(second.level_hint).toBe('MEDIUM');
  });

  it('leaves blanks for what the bundle does not bring', () => {
    const bundle: RubricBundle = {
      schema_version: 1,
      dimensions: [],
      golden_cases: [
        { transcript: [], reference_scores: { claridad: 50 }, score_justifications: {} },
      ],
    };
    const result = draftFromBundle(bundle, criteria);
    expect(result.dimensions[1].levels[2]).toEqual({ behavior: '', example: '', score: 0 });
    expect(result.cases[0]).toEqual({
      hint: null,
      messages: [],
      scores: [50, null],
      justifications: ['', ''],
    });
  });
});

describe('draft problems', () => {
  it('finds nothing in a complete draft', () => {
    expect(draftProblems(criteria, draft())).toEqual([]);
  });

  it('lists levels first and then cases, with where to go', () => {
    const value = draft();
    value.dimensions[1].levels[1] = { behavior: ' ', example: '', score: 95 };
    value.cases[2] = caseOf({ messages: [{ role: 'STUDENT', text: '' }], scores: [10, null] });
    const problems = draftProblems(criteria, value);
    expect(problems.map(item => [item.step, item.index, item.what.key])).toEqual([
      ['levels', 1, 'calibrationFlow.problems.missingBehavior'],
      ['levels', 1, 'calibrationFlow.problems.missingExample'],
      ['levels', 1, 'calibrationFlow.problems.levelsNotOrdered'],
      ['cases', 2, 'calibrationFlow.problems.fewMessages'],
      ['cases', 2, 'calibrationFlow.problems.emptyMessage'],
      ['cases', 2, 'calibrationFlow.problems.missingScore'],
    ]);
    expect(problems[0].where).toEqual({
      key: 'calibrationFlow.problems.whereLevel.medium',
      params: { criterion: 'Corrección técnica' },
    });
    expect(caseProblemCount(value.cases[2])).toBe(3);
  });

  it('blocks the draft while a case has no level chosen', () => {
    const value = draft();
    value.cases[1] = caseOf({ hint: null });
    const problems = draftProblems(criteria, value);
    expect(problems.map(item => [item.step, item.index, item.what.key])).toEqual([
      ['cases', 1, 'calibrationFlow.problems.missingLevel'],
    ]);
    expect(caseProblemCount(value.cases[1])).toBe(1);
  });

  it('blocks a message longer than 300 characters and accepts one of exactly 300', () => {
    const value = draft();
    value.cases[0] = caseOf({
      messages: [
        { role: 'STUDENT', text: 'x'.repeat(300) },
        { role: 'TUTOR', text: 'x'.repeat(301) },
      ],
    });
    const problems = draftProblems(criteria, value);
    expect(problems.map(item => [item.step, item.index, item.what.key])).toEqual([
      ['cases', 0, 'calibrationFlow.problems.messageTooLong'],
    ]);
    expect(problems[0].what.params).toEqual({ max: 300 });
    expect(caseProblemCount(value.cases[0])).toBe(1);
  });

  it('asks for both roles in the conversation', () => {
    const item = caseOf({
      messages: [
        { role: 'TUTOR', text: 'Hola' },
        { role: 'TUTOR', text: '¿Qué hiciste?' },
      ],
    });
    expect(draftProblems(criteria, { ...draft(), cases: [item] })[0].what.key).toBe(
      'calibrationFlow.problems.rolesMissing',
    );
  });

  it('adds messages up to twelve', () => {
    let item = caseOf();
    for (let n = 0; n < 15; n++) item = addMessage(item, 'TUTOR');
    expect(item.messages).toHaveLength(12);
    expect(item.messages.at(-1)).toEqual({ role: 'TUTOR', text: '' });
  });
});
