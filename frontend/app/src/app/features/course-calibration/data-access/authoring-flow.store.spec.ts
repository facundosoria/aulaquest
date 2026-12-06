import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { AuthoringFlowStore, RubricStart } from './authoring-flow.store';
import { RubricBundle } from './rubric-authoring.models';

const template: RubricStart = {
  id: 'platform:t1',
  name: 'Plantilla',
  version: 1,
  criteria: [
    { name: 'Claridad', weight: 50, description: 'Explica con sus palabras qué hace.' },
    { name: 'Corrección', weight: 50, description: 'Funciona en los casos borde.' },
  ],
};

const bundle = (keys: string[]): RubricBundle => ({
  schema_version: 1,
  dimensions: keys.map(key => ({
    key,
    name: key,
    weight: 50,
    description: 'x',
    levels: {
      low: { behavior: 'b', example: 'e', reference_score: 20 },
      medium: { behavior: 'b', example: 'e', reference_score: 50 },
      high: { behavior: 'b', example: 'e', reference_score: 90 },
    },
  })),
  golden_cases: [0, 1, 2].map(() => ({
    level_hint: 'MEDIUM' as const,
    transcript: [
      { role: 'STUDENT', content: 'Hola' },
      { role: 'TUTOR', content: '¿Qué probaste?' },
    ],
    reference_scores: Object.fromEntries(keys.map(key => [key, 60])),
    score_justifications: {},
  })),
});

describe('AuthoringFlowStore', () => {
  let store: AuthoringFlowStore;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [AuthoringFlowStore] });
    store = TestBed.inject(AuthoringFlowStore);
    store.start('ai', null);
  });

  it('starts blank with one criterion of 100 and asks for a confirmed name', () => {
    expect(store.criteria()).toEqual([{ name: '', weight: 100, description: '' }]);
    expect(store.block()).toBe('name');
    store.takenNames.set(['Entrega TP1']);
    store.setName('entrega tp1');
    expect(store.lockName()).toBe(false);
    expect(store.nameTried()).toBe(true);
    store.setName('  Entrega TP2 ');
    expect(store.lockName()).toBe(true);
    expect(store.rubricName()).toBe('Entrega TP2');
    expect(store.block()).toBe('criterionName');
  });

  it('cuts a new name at 30 characters', () => {
    store.setName('x'.repeat(45));
    expect(store.rubricName()).toHaveLength(30);
    expect(store.lockName()).toBe(true);
  });

  it('keeps the longer name of an existing rubric when a next version starts', () => {
    const longName = 'x'.repeat(120);
    store.start('ai', { ...template, name: longName });
    expect(store.rubricName()).toBe(longName);
    expect(store.nameProblem()).toBeNull();
    expect(store.nameReady()).toBe(true);
  });

  it('blocks a template loaded without changes, and lets it go once something changed', () => {
    store.setName('TP2');
    store.lockName();
    store.applyTemplate(template);
    expect(store.templateUnchanged()).toBe(true);
    expect(store.block()).toBe('templateUnchanged');
    store.editCriterion(0, 'weight', 40);
    store.editCriterion(1, 'weight', 60);
    expect(store.block()).toBeNull();
  });

  it('lets the platform template go unchanged, but never a copy of a course rubric', () => {
    store.setName('TP2');
    store.lockName();
    store.applyTemplate(template, true);
    expect(store.templateUnchanged()).toBe(true);
    expect(store.templateReusable()).toBe(true);
    expect(store.block()).toBeNull();
    store.courseRubrics.set([{ ...template, id: 'p1', name: 'TP1' }]);
    expect(store.block()).toBe('duplicate');
    store.applyTemplate(null, true);
    expect(store.templateReusable()).toBe(false);
  });

  it('counts a changed weight as a change, also after adjusting to 100', () => {
    store.setName('TP2');
    store.lockName();
    store.applyTemplate(template);
    store.editCriterion(1, 'weight', 70);
    expect(store.block()).toBe('weights');
    store.adjustWeights();
    expect(store.criteria().map(item => item.weight)).toEqual([41.67, 58.33]);
    expect(store.templateUnchanged()).toBe(false);
    expect(store.block()).toBeNull();
  });

  it('blocks criteria equal to a published rubric of the course', () => {
    store.setName('TP2');
    store.lockName();
    store.courseRubrics.set([{ ...template, id: 'p1', name: 'TP1' }]);
    store.criteria.set(structuredClone(template.criteria));
    expect(store.duplicateOf()?.name).toBe('TP1');
    expect(store.block()).toBe('duplicate');
  });

  it('undoes field by field down to the starting point, never past it', () => {
    store.applyTemplate(template);
    store.editCriterion(0, 'name', 'Clari');
    store.editCriterion(0, 'name', 'Claridad total');
    store.removeCriterion(1);
    expect(store.undoLabel()).toEqual({
      key: 'calibrationFlow.undo.remove',
      params: { name: 'Corrección' },
    });
    store.undo();
    expect(store.criteria()).toHaveLength(2);
    expect(store.criteria()[0].name).toBe('Claridad total');
    store.undo();
    expect(store.criteria()).toEqual(template.criteria);
    expect(store.canUndo()).toBe(false);
    store.undo();
    expect(store.criteria()).toEqual(template.criteria);
  });

  it('keeps the draft only while the criteria and the case count are the ones it was made for', () => {
    store.criteria.set(structuredClone(template.criteria));
    store.setDraft(bundle(['claridad', 'correccion']), 'prompt');
    expect(store.draftReady()).toBe(true);
    expect(store.problems()).toEqual([]);
    const key = store.confirmKey();

    store.updateLevel(0, 1, { score: 10 });
    expect(store.problems().map(problem => problem.what.key)).toEqual([
      'calibrationFlow.problems.levelsNotOrdered',
    ]);

    store.editCriterion(0, 'description', 'Otra descripción del criterio.');
    expect(store.draftReady()).toBe(false);
    expect(store.problems()).toEqual([]);

    store.setDraft(bundle(['claridad', 'correccion']), 'prompt');
    expect(store.confirmKey()).not.toBe(key);
    store.setCaseCount(20);
    expect(store.caseCount()).toBe(12);
    expect(store.draftReady()).toBe(false);
  });

  it('keeps the levels and cases when only weights or scores change', () => {
    store.criteria.set(structuredClone(template.criteria));
    store.setDraft(bundle(['claridad', 'correccion']), 'prompt');
    store.updateLevel(0, 0, { score: 15 });
    store.updateCase(0, { ...store.draft()!.cases[0], scores: [80, 70] });

    store.editCriterion(0, 'weight', 30);
    store.editCriterion(1, 'weight', 70);
    expect(store.draftReady()).toBe(true);

    store.startManualDraft();
    expect(store.draft()!.dimensions[0].levels[0].score).toBe(15);
    expect(store.draft()!.cases[0].scores).toEqual([80, 70]);
    expect(store.draft()!.dimensions[0].levels[0].behavior).toBe('b');
  });

  it('keeps the origin the draft was made with, not the mode or the prompt written after', () => {
    store.start('external', null);
    store.setDraft(bundle(['claridad', 'correccion']), 'Texto copiado', 'EXTERNAL_AI');
    expect(store.origin()).toBe('EXTERNAL_AI');
    store.start('ai', { ...template, id: 'p1', name: 'TP1' });
    store.loadBaseDraft(
      [0, 1].map(() => ({
        levels: [
          { behavior: 'b', example: 'e', score: 20 },
          { behavior: 'b', example: 'e', score: 50 },
          { behavior: 'b', example: 'e', score: 90 },
        ],
      })),
      null,
    );
    store.userPrompt.set('Un prompt regenerado para los criterios');
    expect(store.origin()).toBe('MANUAL');
    store.setDraft(bundle(['claridad', 'correccion']), 'Armá una rúbrica', 'AI_ASSISTED');
    expect(store.origin()).toBe('AI_ASSISTED');
    store.setDraft(bundle(['claridad', 'correccion']), '', 'EXTERNAL_AI');
    expect(store.origin()).toBe('MANUAL');
  });

  it('saves a draft that asked no AI as MANUAL, and one made from a prompt with its mode', () => {
    store.start('ai', { ...template, id: 'p1', name: 'TP1' });
    store.loadBaseDraft(
      [0, 1].map(() => ({
        levels: [
          { behavior: 'b', example: 'e', score: 20 },
          { behavior: 'b', example: 'e', score: 50 },
          { behavior: 'b', example: 'e', score: 90 },
        ],
      })),
      null,
    );
    expect(store.userPrompt()).toBe('');
    expect(store.origin()).toBe('MANUAL');
    store.setDraft(bundle(['claridad', 'correccion']), 'Armá una rúbrica');
    expect(store.origin()).toBe('AI_ASSISTED');
    store.start('external', null);
    expect(store.savedPrompt()).toBeUndefined();
  });

  it('lists the changes of the next version of a rubric, which is never blocked for being equal', () => {
    store.start('external', { ...template, id: 'p1', name: 'TP1' });
    expect(store.nameReady()).toBe(true);
    expect(store.block()).toBeNull();
    expect(store.changes()).toEqual([]);
    store.editCriterion(1, 'weight', 30);
    expect(store.changes()).toEqual([{ kind: 'weight', name: 'Corrección', from: 50, to: 30 }]);
  });

  it('rebuilds a rubric left waiting for the platform AI', () => {
    store.restore({
      rubricName: 'TP2',
      criteria: template.criteria,
      caseCount: 4,
      templateId: 'platform:t1',
    });
    expect(store.rubricName()).toBe('TP2');
    expect(store.nameLocked()).toBe(true);
    expect(store.caseCount()).toBe(4);
    expect(store.criteria()).toEqual(template.criteria);
  });

  it('drops the draft when a criterion is removed and another one is written in its place', () => {
    store.criteria.set(structuredClone(template.criteria));
    store.setDraft(bundle(['claridad', 'correccion']), 'prompt');
    expect(store.draftReady()).toBe(true);

    // The same two criteria as before, but in another order: the levels of each one are now on
    // the other criterion. The set is unchanged, so only an order-aware signature sees it.
    store.removeCriterion(0);
    store.addCriterion();
    store.editCriterion(1, 'name', 'Claridad');
    store.editCriterion(1, 'description', 'Explica con sus palabras qué hace.');
    store.editCriterion(1, 'weight', 50);
    expect(store.criteria()).toHaveLength(2);
    expect(store.draftReady()).toBe(false);
    expect(store.problems()).toEqual([]);
  });
});
