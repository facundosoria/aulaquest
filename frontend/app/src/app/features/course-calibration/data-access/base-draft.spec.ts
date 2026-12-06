import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { AuthoringFlowStore, RubricStart } from './authoring-flow.store';
import {
  casesFromGoldenSet,
  draftSignature,
  goldenSetPreparedFor,
  levelsFromAnchors,
} from './base-draft';
import { GoldenSetCase, GoldenSetVersion } from './calibration.models';

const anchors = {
  low: { behavior: 'No avanza', example: 'Pide todo', reference_score: 20 },
  medium: { behavior: 'A medias', example: 'Prueba algo', reference_score: 55 },
  high: { behavior: 'Avanza solo', example: 'Resuelve', reference_score: 90 },
};

const goldenCase = (order: number, score: number): GoldenSetCase => ({
  id: `c${order}`,
  order,
  transcript: [
    { role: 'TUTOR', content: '¿Qué probaste?', position: 1 },
    { role: 'STUDENT', content: 'No me anda.', position: 0 },
  ],
  reference_scores: { claridad: score },
  score_justifications: { claridad: 'Confuso' },
  metadata: { level_hint: 'MEDIUM' },
});

const base: RubricStart = {
  id: 'p1',
  name: 'Entrega TP1',
  version: 1,
  criteria: [{ name: 'Claridad', weight: 100, description: 'Explica con sus palabras qué hace.' }],
  keys: ['claridad'],
  levels: [levelsFromAnchors(anchors)],
};

describe('base draft', () => {
  it('reads the levels of a rubric, empty where an anchor is missing', () => {
    expect(levelsFromAnchors(anchors).levels.map(item => item.score)).toEqual([20, 55, 90]);
    expect(levelsFromAnchors(null).levels[0]).toEqual({ behavior: '', example: '', score: 0 });
  });

  it('picks the latest published Golden Set prepared for the rubric', () => {
    const item = (id: string, version: number, state: string, rubric: string) =>
      ({
        id,
        version,
        state,
        prepared_for_rubric_version_id: rubric,
      }) as GoldenSetVersion;
    const found = goldenSetPreparedFor(
      [
        item('a', 1, 'PUBLISHED', 'p1'),
        item('b', 2, 'PUBLISHED', 'p1'),
        item('c', 3, 'DRAFT', 'p1'),
      ],
      'p1',
    );
    expect(found?.id).toBe('b');
    expect(goldenSetPreparedFor([item('a', 1, 'PUBLISHED', 'p2')], 'p1')).toBeNull();
  });

  it('turns the cases into drafts by position of the criteria', () => {
    const [first] = casesFromGoldenSet([goldenCase(1, 30)], ['claridad']);
    expect(first.hint).toBe('MEDIUM');
    expect(first.messages.map(message => message.text)).toEqual(['No me anda.', '¿Qué probaste?']);
    expect(first.scores).toEqual([30]);
    expect(first.justifications).toEqual(['Confuso']);
  });

  it('leaves a case saved without a level without one, for the teacher to choose', () => {
    const [first, second] = casesFromGoldenSet(
      [
        { ...goldenCase(1, 30), metadata: null },
        { ...goldenCase(2, 40), metadata: { level_hint: 'WRONG' } },
      ],
      ['claridad'],
    );
    expect(first.hint).toBeNull();
    expect(second.hint).toBeNull();
  });

  it('ignores spacing, capitals, case order and the hint when comparing', () => {
    const cases = [goldenCase(0, 30), goldenCase(1, 40)];
    const a = casesFromGoldenSet(cases, ['claridad']);
    const b = casesFromGoldenSet([...cases].reverse(), ['claridad']);
    b[0] = { ...b[0], hint: 'HIGH', justifications: ['  CONFUSO '] };
    const draft = (list: typeof a) => ({ dimensions: [levelsFromAnchors(anchors)], cases: list });
    expect(draftSignature(draft(a))).toBe(draftSignature(draft(b)));
    b[1] = { ...b[1], scores: [31] };
    expect(draftSignature(draft(a))).not.toBe(draftSignature(draft(b)));
  });
});

describe('AuthoringFlowStore (next version from a base)', () => {
  let store: AuthoringFlowStore;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [AuthoringFlowStore] });
    store = TestBed.inject(AuthoringFlowStore);
    store.start('manual', base);
  });

  const load = () =>
    store.loadBaseDraft(base.levels ?? [], casesFromGoldenSet([goldenCase(0, 30)], ['claridad']));

  it('flags an untouched base as unchanged and not as edited work', () => {
    load();
    expect(store.draftReady()).toBe(true);
    expect(store.unchangedFromBase()).toBe(true);
    expect(store.draftEdited()).toBe(false);
  });

  it.each([
    ['a level', () => store.updateLevel(0, 1, { behavior: 'Otra cosa' })],
    ['a case', () => store.updateCase(0, { ...store.draft()!.cases[0], scores: [80] })],
    [
      'a criterion',
      () => store.editCriterion(0, 'description', 'Explica qué hace con sus palabras.'),
    ],
  ])('stops being unchanged when %s changes', (_name, change) => {
    load();
    change();
    expect(store.unchangedFromBase()).toBe(false);
    expect(store.draftEdited()).toBe(true);
  });

  it('is unchanged again when the edit is undone by hand', () => {
    load();
    store.updateLevel(0, 1, { behavior: 'Otra cosa' });
    store.updateLevel(0, 1, { behavior: 'A medias' });
    expect(store.unchangedFromBase()).toBe(true);
  });

  it('never blocks without the cases of the base to compare against', () => {
    store.loadBaseDraft(base.levels ?? [], null);
    expect(store.draftReady()).toBe(true);
    expect(store.unchangedFromBase()).toBe(false);
    expect(store.draft()?.cases).toHaveLength(store.caseCount());
  });

  it('does not block a new rubric', () => {
    store.start('manual', null);
    expect(store.unchangedFromBase()).toBe(false);
  });
});
