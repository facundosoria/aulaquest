import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EMPTY, of } from 'rxjs';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { OpenAnswerRubricService } from '../../data-access/open-answer-rubric.service';
import { TheoryItem, TheoryItemType } from '../../data-access/theory-bank.models';
import { provideOpenAnswerRubricStub } from '../open-answer-criterion/open-answer-criterion.testing';
import {
  MissingWordGapDraft,
  TheoryItemFormComponent,
  newMissingWordGap,
} from './theory-item-form.component';

/** A gap draft with the given options, as the form would hold it. */
const gapDraft = (options: string[], correctIndex: number): MissingWordGapDraft => ({
  ...newMissingWordGap(),
  options,
  correctIndex,
  optionIds: options.map((_, i) => `test-${i}`),
});

describe('TheoryItemFormComponent authoring operations', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([]), ...provideOpenAnswerRubricStub()],
    });
  });

  const render = (type: TheoryItemType): TheoryItemFormComponent => {
    const fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', type);
    fixture.detectChanges();
    fixture.componentInstance.statement.set('An authored question');
    return fixture.componentInstance;
  };

  // HU122: one row per pair; the answers after the pairs are the distractors.
  const matching = (): TheoryItemFormComponent => {
    const form = render('MATCHING');
    form.matchingLeft.set(['TCP', 'UDP']);
    form.matchingRight.set(['Reliable', 'Datagrams']);
    return form;
  };

  const savedMatching = (): TheoryItemFormComponent => {
    const fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', 'MATCHING');
    fixture.componentRef.setInput('item', {
      itemId: 1,
      itemVersionId: 10,
      versionNumber: 1,
      totalVersions: 1,
      statement: 'Match each protocol',
      type: 'MATCHING',
      authorId: 'prof-1',
      createdAt: '2026-09-01T10:00:00Z',
      payload: { left: ['TCP', 'UDP'], right: ['Connectionless', 'Datagrams', 'Reliable'] },
      criterion: {
        pairs: [
          { left: 'TCP', right: 'Reliable' },
          { left: 'UDP', right: 'Datagrams' },
        ],
      },
    });
    fixture.detectChanges();
    return fixture.componentInstance;
  };

  it('opens a saved numeric question with its right value, as the HTTP client camel-cases it (QA H-04)', () => {
    const fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', 'NUMERIC');
    fixture.componentRef.setInput('item', {
      itemId: 2,
      itemVersionId: 20,
      versionNumber: 1,
      totalVersions: 1,
      statement: 'How much is 5 / 2?',
      type: 'NUMERIC',
      authorId: 'prof-1',
      createdAt: '2026-09-01T10:00:00Z',
      payload: {},
      criterion: { expectedValue: 2.5, tolerance: 0.1 },
    });
    fixture.detectChanges();
    const form = fixture.componentInstance;
    expect(form.numExpectedValue()).toBe('2.5');
    expect(form.numTolerance()).toBe('0.1');
  });

  it('HU122: opens a saved matching question with each answer beside its concept', () => {
    const form = savedMatching();
    expect(form.matchingRight()).toEqual(['Reliable', 'Datagrams', 'Connectionless']);
    expect(form.matchingPairs()).toEqual([
      { left: 'TCP', right: 'Reliable' },
      { left: 'UDP', right: 'Datagrams' },
    ]);
  });

  it('HU122: keeps the saved order of the answers while they do not change', () => {
    const form = savedMatching();
    form.statement.set('Match each protocol with what it does');
    expect(form.buildRequest().payload).toEqual({
      left: ['TCP', 'UDP'],
      right: ['Connectionless', 'Datagrams', 'Reliable'],
    });
  });

  it('HU122: shuffles the answers of new pairs, so their order does not give the pairs away', () => {
    const form = matching();
    form.matchingLeft.set(['A', 'B', 'C']);
    form.matchingRight.set(['1', '2', '3']);
    const payload = form.buildRequest().payload as { right: string[] };
    expect([...payload.right].sort()).toEqual(['1', '2', '3']);
    expect(payload.right).not.toEqual(['1', '2', '3']);
    expect(form.buildRequest().criterion).toEqual({
      pairs: [
        { left: 'A', right: '1' },
        { left: 'B', right: '2' },
        { left: 'C', right: '3' },
      ],
    });
  });

  it('HU122: adds a pair before the distractors, without moving the existing pairs', () => {
    const form = matching();
    form.addMatchingDistractor();
    form.updateMatchingDistractor(0, 'Encrypted');
    form.addMatchingPair();
    expect(form.matchingLeft()).toEqual(['TCP', 'UDP', '']);
    expect(form.matchingRight()).toEqual(['Reliable', 'Datagrams', '', 'Encrypted']);
    expect(form.matchingPairs()[0]).toEqual({ left: 'TCP', right: 'Reliable' });
  });

  it('HU122: removes a pair with its answer and leaves the distractors alone', () => {
    const form = matching();
    form.addMatchingDistractor();
    form.updateMatchingDistractor(0, 'Encrypted');
    form.removeMatchingPair(0);
    expect(form.matchingLeft()).toEqual(['UDP']);
    expect(form.matchingRight()).toEqual(['Datagrams', 'Encrypted']);
    expect(form.matchingPairs()).toEqual([{ left: 'UDP', right: 'Datagrams' }]);
  });

  it('HU122: renames a concept or an answer and the pair follows it', () => {
    const form = matching();
    form.updateMatchingLeft(0, 'Transmission Control Protocol');
    form.updateMatchingRight(0, 'Ordered and reliable');
    expect(form.buildRequest().criterion).toEqual({
      pairs: [
        { left: 'Transmission Control Protocol', right: 'Ordered and reliable' },
        { left: 'UDP', right: 'Datagrams' },
      ],
    });
  });

  it('HU122: removes a distractor without touching the pairs', () => {
    const form = matching();
    form.addMatchingDistractor();
    form.updateMatchingDistractor(0, 'Encrypted');
    form.removeMatchingDistractor(0);
    expect(form.matchingRight()).toEqual(['Reliable', 'Datagrams']);
  });

  it('HU122: marks a pair without its answer as incomplete', () => {
    const form = matching();
    form.updateMatchingRight(1, '');
    expect(form.isComplete()).toBe(false);
  });

  it('HU122: a distractor left blank does not stop the question from saving, and is not sent', () => {
    const form = matching();
    form.addMatchingDistractor();
    form.addMatchingDistractor();
    form.updateMatchingDistractor(1, 'Encrypted');

    expect(form.problems()).toEqual([]);
    const payload = form.buildRequest().payload as { right: string[] };
    expect([...payload.right].sort()).toEqual(['Datagrams', 'Encrypted', 'Reliable']);
  });

  it('trims the matching payload and correction together when saving', () => {
    const form = render('MATCHING');
    form.matchingLeft.set([' TCP ']);
    form.matchingRight.set([' Reliable ']);
    expect(form.buildRequest()).toMatchObject({
      payload: { left: ['TCP'], right: ['Reliable'] },
      criterion: { pairs: [{ left: 'TCP', right: 'Reliable' }] },
    });
  });

  it('marks an ordering question incomplete after removing its second item', () => {
    const form = render('ORDERING');
    form.orderingItems.set(['First', 'Second']);
    expect(form.isComplete()).toBe(true);
    form.removeOrderingItem(1);
    expect(form.orderingItems()).toEqual(['First']);
    expect(form.isComplete()).toBe(false);
  });

  it('adds and edits an ordering item before including it in the saved key', () => {
    const form = render('ORDERING');
    form.orderingItems.set(['First', 'Second']);
    form.addOrderingItem();
    form.updateOrderingItem(2, ' Third ');
    expect(form.buildRequest()).toMatchObject({
      payload: { items: ['First', 'Second', 'Third'] },
      criterion: { order: ['First', 'Second', 'Third'] },
    });
    expect(form.isComplete()).toBe(true);
  });

  it('moves ordering elements both ways and preserves the boundaries', () => {
    const form = render('ORDERING');
    form.orderingItems.set(['First', 'Second', 'Third']);
    form.moveOrderingItemUp(0);
    expect(form.orderingItems()).toEqual(['First', 'Second', 'Third']);
    form.moveOrderingItemUp(2);
    expect(form.orderingItems()).toEqual(['First', 'Third', 'Second']);
    form.moveOrderingItemDown(1);
    form.moveOrderingItemDown(2);
    expect(form.buildRequest().criterion).toEqual({ order: ['First', 'Second', 'Third'] });
  });

  it('removes an accepted short answer without losing the remaining synonyms', () => {
    const form = render('SHORT_ANSWER');
    form.saAnswers.set([' JVM ', 'Java Virtual Machine']);
    form.removeSaAnswer(0);
    expect(form.buildRequest().criterion).toEqual({ answers: ['Java Virtual Machine'] });
    expect(form.isComplete()).toBe(true);
    form.removeSaAnswer(0);
    expect(form.isComplete()).toBe(false);
  });

  it('drops blank synonyms from the saved short-answer correction', () => {
    const form = render('SHORT_ANSWER');
    form.saAnswers.set(['JVM']);
    form.addSaAnswer();
    form.updateSaAnswer(1, '  Java Virtual Machine  ');
    form.addSaAnswer();
    expect(form.buildRequest().criterion).toEqual({ answers: ['JVM', 'Java Virtual Machine'] });
    expect(form.problems()).not.toEqual([]);
  });

  it('rejects a missing statement even when a numeric correction is ready', () => {
    const form = render('NUMERIC');
    form.numExpectedValue.set('12');
    form.numTolerance.set('0');
    expect(form.isComplete()).toBe(true);
    form.statement.set('   ');
    expect(form.isComplete()).toBe(false);
  });

  it.each(['', 'not-a-number'])('rejects a numeric expected answer of %s', expected => {
    const form = render('NUMERIC');
    form.numExpectedValue.set(expected);
    form.numTolerance.set('0');
    expect(form.isComplete()).toBe(false);
    expect(form.problems().length).toBeGreaterThan(0);
  });

  it.each(['', 'not-a-number', '-0.01'])('rejects invalid numeric tolerance %s', tolerance => {
    const form = render('NUMERIC');
    form.numExpectedValue.set('12');
    form.numTolerance.set(tolerance);
    expect(form.isComplete()).toBe(false);
    expect(form.problems().length).toBeGreaterThan(0);
  });

  it('saves zero tolerance and negative expected values as numbers', () => {
    const form = render('NUMERIC');
    form.numExpectedValue.set(' -12.5 ');
    form.numTolerance.set('0');
    expect(form.isComplete()).toBe(true);
    expect(form.buildRequest().criterion).toEqual({ expected_value: -12.5, tolerance: 0 });
  });

  it('omits the correction entirely for an open answer without a rubric', () => {
    const form = render('OPEN_ANSWER');
    form.openInstructions.set('  Explain the trade-off  ');
    form.openRubric.set('   ');
    const request = form.buildRequest();
    expect(request.payload).toEqual({ instructions: 'Explain the trade-off' });
    expect(request).not.toHaveProperty('criterion');
  });

  it('keeps an open answer rubric in the correction rather than the student payload', () => {
    const form = render('OPEN_ANSWER');
    form.openInstructions.set(' Explain ');
    form.openRubric.set(' Compare both options ');
    expect(form.buildRequest()).toMatchObject({
      payload: { instructions: 'Explain' },
      criterion: { rubric: 'Compare both options' },
    });
    expect(form.buildRequest().payload).not.toHaveProperty('rubric');
  });

  it('creates a missing-word gap when a new marker is inserted', () => {
    const form = render('MISSING_WORD');
    form.mwText.set('Java uses');
    form.mwGaps.set([]);
    form.insertMwMarker();
    expect(form.mwText()).toBe('Java uses ___ ');
    expect(form.mwGaps()).toMatchObject([{ options: ['', ''], correctIndex: 0 }]);
  });

  it('does not duplicate a configured gap when inserting its first marker', () => {
    const form = render('MISSING_WORD');
    form.mwText.set('');
    form.mwGaps.set([gapDraft(['JVM', 'CLR'], 0)]);
    form.insertMwMarker();
    expect(form.mwText()).toBe('___ ');
    expect(form.mwGaps()).toHaveLength(1);
    expect(form.mwGaps()[0].options).toEqual(['JVM', 'CLR']);
  });

  it('edits one missing-word option without changing other gaps', () => {
    const form = render('MISSING_WORD');
    form.mwGaps.set([gapDraft(['A', 'B'], 0), gapDraft(['C', 'D'], 1)]);
    form.addMwGapOption(0);
    form.updateMwGapOption(0, 2, 'E');
    form.setMwGapCorrectIndex(0, 2);
    expect(form.mwGaps()).toMatchObject([
      { options: ['A', 'B', 'E'], correctIndex: 2 },
      { options: ['C', 'D'], correctIndex: 1 },
    ]);
  });

  it('keeps the missing-word correction index in range when its last option is removed', () => {
    const form = render('MISSING_WORD');
    form.mwGaps.set([gapDraft(['A', 'B', 'C'], 2), gapDraft(['D', 'E'], 0)]);
    form.removeMwGapOption(0, 2);
    expect(form.mwGaps()[0]).toMatchObject({ options: ['A', 'B'], correctIndex: 1 });
    expect(form.mwGaps()[1]).toMatchObject({ options: ['D', 'E'], correctIndex: 0 });
  });

  it('HU122: keeps one gap per marker of the text, like the cloze', () => {
    const form = render('MISSING_WORD');
    form.setMwText('Java uses ___ and ___ ');
    expect(form.mwGaps()).toHaveLength(2);
    form.updateMwGapOption(0, 0, ' JVM ');
    form.updateMwGapOption(0, 1, ' CLR ');

    form.setMwText('  Java uses ___  ');

    expect(form.mwGaps()).toHaveLength(1);
    expect(form.buildRequest()).toMatchObject({
      payload: { text: 'Java uses ___', gaps: [{ options: ['JVM', 'CLR'] }] },
      criterion: { gaps: [{ correct_index: 0 }] },
    });
  });

  it('HU122: starts a missing word with no gap until the text has a marker', () => {
    const form = render('MISSING_WORD');
    expect(form.mwGaps()).toEqual([]);
    form.setMwText('Java uses no marker yet');
    expect(form.mwGaps()).toEqual([]);
  });

  it('splits CLOZE points across three blanks without losing a point', () => {
    const form = render('CLOZE');
    form.setClozeText('___ then ___ then ___');
    form.splitClozePointsEvenly();
    expect(form.clozeBlanks().map(blank => blank.points)).toEqual([
      '33.33333',
      '33.33333',
      '33.33334',
    ]);
    expect(form.clozePointsSum()).toBe(100);
    expect(form.clozeBlanks()).toHaveLength(3);
    expect(form.clozeProblems().some(problem => problem.includes('suman'))).toBe(false);
  });

  it('accepts CLOZE points 33,33 three times (99,99) as 100, within the 0,05 tolerance', () => {
    const form = render('CLOZE');
    form.setClozeText('___ then ___ then ___');
    form.splitClozePointsEvenly();
    form.updateClozeBlank(0, { points: '33.33' });
    form.updateClozeBlank(1, { points: '33.33' });
    form.updateClozeBlank(2, { points: '33.33' });

    expect(form.clozePointsSum()).toBe(99.99);
    expect(form.clozeProblems().some(problem => problem.includes('suman'))).toBe(false);
  });

  it('rejects CLOZE points 33,3 three times (99,9) as 100', () => {
    const form = render('CLOZE');
    form.setClozeText('___ then ___ then ___');
    form.splitClozePointsEvenly();
    form.updateClozeBlank(0, { points: '33.3' });
    form.updateClozeBlank(1, { points: '33.3' });
    form.updateClozeBlank(2, { points: '33.3' });

    expect(form.clozePointsSum()).toBe(99.9);
    expect(form.clozeProblems()).toContain(
      'Los espacios suman 99,9 puntos y tienen que sumar 100.',
    );
  });

  it('leaves a CLOZE without blanks unchanged when splitting points', () => {
    const form = render('CLOZE');
    form.setClozeText('No blanks');
    form.splitClozePointsEvenly();
    expect(form.clozeBlanks()).toEqual([]);
    expect(form.clozePointsSum()).toBe(0);
  });

  it('adds and edits options only in the requested CLOZE blank', () => {
    const form = render('CLOZE');
    form.setClozeText('___ and ___');
    const second = form.clozeBlanks()[1];
    form.updateClozeBlank(0, { type: 'MULTIPLE_CHOICE', options: ['A', 'B'] });
    form.addClozeOption(0);
    form.updateClozeOption(0, 2, 'C');
    form.setClozeCorrectOption(0, 2);
    expect(form.clozeBlanks()[0].options).toEqual(['A', 'B', 'C']);
    expect(form.clozeBlanks()[0].correctIndex).toBe(2);
    expect(form.clozeBlanks()[1]).toBe(second);
  });

  it('preserves the selected CLOZE option when an earlier option is removed', () => {
    const form = render('CLOZE');
    form.setClozeText('___');
    form.updateClozeBlank(0, {
      type: 'MULTIPLE_CHOICE',
      options: ['A', 'B', 'C'],
      correctIndex: 2,
    });
    form.removeClozeOption(0, 0);
    expect(form.clozeBlanks()[0].options).toEqual(['B', 'C']);
    expect(form.clozeBlanks()[0].correctIndex).toBe(1);
    expect(form.buildRequest().criterion).toMatchObject({
      blanks: [{ criterion: { correctIndex: 1 } }],
    });
  });

  it('keeps the CLOZE correction index valid when its last option is removed', () => {
    const form = render('CLOZE');
    form.setClozeText('___');
    form.updateClozeBlank(0, {
      type: 'MULTIPLE_CHOICE',
      options: ['A', 'B', 'C'],
      correctIndex: 2,
    });
    form.removeClozeOption(0, 2);
    expect(form.clozeBlanks()[0].options).toEqual(['A', 'B']);
    expect(form.clozeBlanks()[0].correctIndex).toBe(1);
  });

  it('edits CLOZE accepted answers without mutating neighboring blanks', () => {
    const form = render('CLOZE');
    form.setClozeText('___ and ___');
    form.updateClozeBlank(0, { type: 'SHORT_ANSWER', answers: ['JVM'] });
    const second = form.clozeBlanks()[1];
    form.addClozeAnswer(0);
    form.updateClozeAnswer(0, 1, 'Java Virtual Machine');
    form.removeClozeAnswer(0, 0);
    expect(form.clozeBlanks()[0].answers).toEqual(['Java Virtual Machine']);
    expect(form.clozeBlanks()[1]).toBe(second);
    expect(form.buildRequest().criterion).toMatchObject({
      blanks: [
        { type: 'SHORT_ANSWER', criterion: { answers: ['Java Virtual Machine'] } },
        expect.anything(),
      ],
    });
  });

  it('ignores edits addressed to a nonexistent CLOZE blank', () => {
    const form = render('CLOZE');
    form.setClozeText('___');
    const before = form.clozeBlanks();
    form.updateClozeBlank(8, { points: '80' });
    expect(form.clozeBlanks()).toEqual(before);
    expect(form.clozeBlanks()).toHaveLength(1);
  });

  it('retains at least one calculated variable when removing rows', () => {
    const form = render('CALCULATED');
    form.calcVariables.set([
      { name: 'x', min: '1', max: '4', type: 'INTEGER', id: 'test-x' },
      { name: 'y', min: '2', max: '8', type: 'INTEGER', id: 'test-y' },
    ]);
    form.removeCalcVariable(0);
    expect(form.calcVariables().map(row => row.name)).toEqual(['y']);
    form.removeCalcVariable(0);
    expect(form.calcVariables().map(row => row.name)).toEqual(['y']);
  });

  it('does not add calculated variables beyond the documented limit', () => {
    const form = render('CALCULATED');
    for (let i = 0; i <= form.calcMaxVariables; i++) form.addCalcVariable();
    expect(form.calcVariables()).toHaveLength(form.calcMaxVariables);
    expect(form.calcVariables().every(row => row.type === 'INTEGER')).toBe(true);
  });

  it('carries correct answers when switching from multiple answers to a single answer', () => {
    const form = render('MULTIPLE_CHOICE');
    form.mcOptions.set(['A', 'B', 'C']);
    form.setMcMode('ALL_OR_NOTHING');
    form.mcCorrectSet.set([2, 1]);
    form.setMcKind('SINGLE');
    expect(form.mcCorrectIndex()).toBe(1);
    expect(form.isMcOptionCorrect(1)).toBe(true);
    expect(form.isMcOptionCorrect(2)).toBe(false);
    expect(form.buildRequest().criterion).toEqual({ correctIndex: 1 });
  });

  it('does not unmark the last correct weighted answer', () => {
    const form = render('MULTIPLE_CHOICE');
    form.setMcMode('WEIGHTED');
    form.mcWeights.set([0, 100]);
    form.toggleMcCorrectOption(1);
    expect(form.mcWeights()).toEqual([0, 100]);
    expect(form.isMcOptionCorrect(1)).toBe(true);
    expect(form.getMcWeight(4)).toBe('0');
  });

  describe('grading criterion of an open answer (D19)', () => {
    const open = (criterion?: Record<string, unknown>): TheoryItemFormComponent => {
      const fixture = TestBed.createComponent(TheoryItemFormComponent);
      fixture.componentRef.setInput('type', 'OPEN_ANSWER');
      fixture.componentRef.setInput('item', {
        itemId: 1,
        itemVersionId: 10,
        versionNumber: 1,
        totalVersions: 1,
        statement: 'Explain dependency inversion',
        type: 'OPEN_ANSWER',
        authorId: 'prof-1',
        createdAt: '2026-09-01T10:00:00Z',
        payload: { instructions: 'Use an example' },
        criterion,
      });
      fixture.detectChanges();
      return fixture.componentInstance;
    };

    it('saves the rubric of the professor and the criterion of the AI as two texts', () => {
      const form = open();
      form.openRubric.set('  Look at the example  ');
      form.openGradingInstructions.set('  Mentions abstractions  ');

      expect(form.buildRequest().criterion).toEqual({
        rubric: 'Look at the example',
        gradingInstructions: 'Mentions abstractions',
      });
    });

    it('saves only the text that was written', () => {
      const onlyRubric = open();
      onlyRubric.openRubric.set('Look at the example');
      const onlyAi = open();
      onlyAi.openGradingInstructions.set('Mentions abstractions');

      expect(onlyRubric.buildRequest().criterion).toEqual({ rubric: 'Look at the example' });
      expect(onlyAi.buildRequest().criterion).toEqual({
        gradingInstructions: 'Mentions abstractions',
      });
    });

    it('saves which predefined rubric the criterion of the AI still is', () => {
      const form = open();
      form.openGradingInstructions.set('Compare both');
      form.openRubricRef.set({ id: 'comparison', version: 1 });

      expect(form.buildRequest().criterion).toEqual({
        gradingInstructions: 'Compare both',
        rubricRef: { id: 'comparison', version: 1 },
      });
    });

    it('opens a saved criterion with both texts and its reference', () => {
      const form = open({
        rubric: 'Look at the example',
        gradingInstructions: 'Compare both',
        rubricRef: { id: 'comparison', version: 1 },
      });

      expect(form.openRubric()).toBe('Look at the example');
      expect(form.openGradingInstructions()).toBe('Compare both');
      expect(form.openRubricRef()).toEqual({ id: 'comparison', version: 1 });
      expect(form.dirty()).toBe(false);
    });

    it('keeps the rubric of the professor when only the criterion of the AI changes', () => {
      const form = open({ rubric: 'Look at the example', gradingInstructions: 'Compare both' });
      form.openGradingInstructions.set('Compare both, with an example');

      expect(form.buildRequest().criterion).toEqual({
        rubric: 'Look at the example',
        gradingInstructions: 'Compare both, with an example',
      });
    });

    it('opens a question that only has the old rubric without copying it to the AI', () => {
      const form = open({ rubric: 'Old rubric' });

      expect(form.openRubric()).toBe('Old rubric');
      expect(form.openGradingInstructions()).toBe('');
      expect(form.openRubricRef()).toBeNull();
      expect(form.dirty()).toBe(false);
      expect(form.buildRequest().criterion).toEqual({ rubric: 'Old rubric' });
    });

    // The service answers rubric_ref_requires_grading_instructions to a reference without text (D24).
    it.each([
      ['with the old rubric', { rubric: 'Old rubric' }, { rubric: 'Old rubric' }],
      ['with nothing else', {}, undefined],
    ])(
      'does not send again the reference of an old question without instructions (%s)',
      (_label, saved, sent) => {
        const form = open({ ...saved, rubricRef: { id: 'comparison', version: 1 } });

        expect(form.openRubricRef()).toBeNull();
        expect(form.dirty()).toBe(false);
        expect(form.buildRequest().criterion).toEqual(sent);
      },
    );

    it('sends no criterion when both texts are cleared, and no reference without text', () => {
      const form = open({
        rubric: 'Look at the example',
        gradingInstructions: 'Compare both',
        rubricRef: { id: 'comparison', version: 1 },
      });
      form.openRubric.set('   ');
      form.openGradingInstructions.set('   ');

      expect(form.buildRequest().criterion).toBeUndefined();
    });

    it('drops the reference when the criterion of the AI is cleared', () => {
      const form = open({
        rubric: 'Look at the example',
        gradingInstructions: 'Compare both',
        rubricRef: { id: 'comparison', version: 1 },
      });
      form.openGradingInstructions.set('');

      expect(form.buildRequest().criterion).toEqual({ rubric: 'Look at the example' });
    });

    it('does not count the default rubric of a new question as an edit, but saves it', () => {
      TestBed.overrideProvider(OpenAnswerRubricService, {
        useValue: {
          list: () =>
            of({
              rubrics: [
                {
                  id: 'general',
                  version: 2,
                  title: 'General',
                  description: '',
                  gradingInstructions: 'Explains the concept',
                  default: true,
                },
              ],
            }),
          suggest: () => EMPTY,
        },
      });
      const fixture = TestBed.createComponent(TheoryItemFormComponent);
      fixture.componentRef.setInput('type', 'OPEN_ANSWER');
      // The criterion, and so its default rubric, is there only when the AI corrects the question.
      fixture.componentRef.setInput('courseHasAi', true);
      fixture.detectChanges();
      const form = fixture.componentInstance;
      // The AI correction starts off: turning it on is an edit by itself, so it is turned on to
      // load the rubric and back off to check that the rubric alone is not counted.
      form.aiCorrection.set(true);
      fixture.detectChanges();

      expect(form.openGradingInstructions()).toBe('Explains the concept');
      expect(form.buildRequest().criterion).toEqual({
        gradingInstructions: 'Explains the concept',
        rubricRef: { id: 'general', version: 2 },
      });

      form.aiCorrection.set(false);
      expect(form.dirty()).toBe(false);

      form.openGradingInstructions.set('Explains the concept with an example');
      expect(form.dirty()).toBe(true);
    });

    it('counts a changed reference as an edit', () => {
      const form = open({ gradingInstructions: 'Compare both' });
      form.openRubricRef.set({ id: 'comparison', version: 1 });

      expect(form.dirty()).toBe(true);
    });
  });
});

describe('AI correction switch of an open answer', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([]), ...provideOpenAnswerRubricStub()],
    });
  });

  const savedOpen = (aiCorrection?: boolean): TheoryItem => ({
    itemId: 1,
    itemVersionId: 10,
    versionNumber: 1,
    totalVersions: 1,
    statement: 'Explain dependency inversion',
    type: 'OPEN_ANSWER',
    authorId: 'prof-1',
    createdAt: '2026-09-01T10:00:00Z',
    payload: { instructions: 'Use an example' },
    criterion: { rubric: 'Look at the example' },
    ...(aiCorrection === undefined ? {} : { aiCorrection }),
  });

  const open = (
    options: { type?: TheoryItemType; item?: TheoryItem | null; courseHasAi?: boolean } = {},
  ): ComponentFixture<TheoryItemFormComponent> => {
    const fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', options.type ?? 'OPEN_ANSWER');
    fixture.componentRef.setInput('item', options.item ?? null);
    fixture.componentRef.setInput('courseHasAi', options.courseHasAi ?? false);
    fixture.detectChanges();
    return fixture;
  };

  const switchOf = (fixture: ComponentFixture<TheoryItemFormComponent>): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('generic-switch');

  it('shows the switch on an open answer of a course with AI', () => {
    expect(switchOf(open({ courseHasAi: true }))).not.toBeNull();
  });

  it('hides the switch in a course without AI', () => {
    expect(switchOf(open({ courseHasAi: false }))).toBeNull();
  });

  it('hides the switch on the other types', () => {
    expect(switchOf(open({ type: 'TRUE_FALSE', courseHasAi: true }))).toBeNull();
  });

  it('starts off for a new question and that alone is not an edit', () => {
    const form = open({ courseHasAi: true }).componentInstance;

    expect(form.aiCorrection()).toBe(false);
    expect(form.dirty()).toBe(false);
  });

  it('opens a saved question with the value it was saved with', () => {
    expect(
      open({ item: savedOpen(false), courseHasAi: true }).componentInstance.aiCorrection(),
    ).toBe(false);
    expect(
      open({ item: savedOpen(true), courseHasAi: true }).componentInstance.aiCorrection(),
    ).toBe(true);
  });

  it('opens a saved question that never said as off', () => {
    expect(open({ item: savedOpen(), courseHasAi: true }).componentInstance.aiCorrection()).toBe(
      false,
    );
  });

  it('counts a toggle as an unsaved edit', () => {
    const form = open({ item: savedOpen(true), courseHasAi: true }).componentInstance;
    form.aiCorrection.set(false);

    expect(form.dirty()).toBe(true);

    form.aiCorrection.set(true);

    expect(form.dirty()).toBe(false);
  });

  it('sends the choice for an open answer of a course with AI', () => {
    const form = open({ courseHasAi: true }).componentInstance;
    form.statement.set('Explain');
    form.openInstructions.set('Use an example');

    expect(form.buildRequest().aiCorrection).toBe(false);

    form.aiCorrection.set(true);

    expect(form.buildRequest().aiCorrection).toBe(true);
  });

  it('omits the field without AI, so an edit keeps the saved value', () => {
    const form = open({ item: savedOpen(true), courseHasAi: false }).componentInstance;
    form.statement.set('Explain');

    expect(form.buildRequest()).not.toHaveProperty('aiCorrection');
  });

  it('leaves out a value it never read, so an edit does not overwrite it', () => {
    const form = open({ item: savedOpen(), courseHasAi: true }).componentInstance;
    form.statement.set('Explain again');

    expect(form.buildRequest()).not.toHaveProperty('aiCorrection');
  });

  it('sends a value it never read once the professor changes it', () => {
    const form = open({ item: savedOpen(), courseHasAi: true }).componentInstance;
    form.aiCorrection.set(true);

    expect(form.buildRequest().aiCorrection).toBe(true);
  });

  it('sends the saved value it read on an edit', () => {
    const form = open({ item: savedOpen(false), courseHasAi: true }).componentInstance;
    form.statement.set('Explain again');

    expect(form.buildRequest().aiCorrection).toBe(false);
  });

  it('never sends it for another type', () => {
    const form = open({ type: 'TRUE_FALSE', courseHasAi: true }).componentInstance;
    form.statement.set('Is it?');

    expect(form.buildRequest()).not.toHaveProperty('aiCorrection');
  });

  describe('clears server fieldErrors when the teacher edits the affected field (R2-M3)', () => {
    const renderWithErrors = (
      type: TheoryItemType,
      fieldErrors: Record<string, string>,
    ): ComponentFixture<TheoryItemFormComponent> => {
      const fixture = TestBed.createComponent(TheoryItemFormComponent);
      fixture.componentRef.setInput('type', type);
      fixture.componentRef.setInput('fieldErrors', fieldErrors);
      fixture.detectChanges();
      return fixture;
    };

    it('hides the calculated formula error as soon as calcFormula changes, and shows it again on new errors', () => {
      const fixture = renderWithErrors('CALCULATED', {
        'criterion.formula': 'La fórmula no es válida.',
        'criterion.tolerance': 'Falta la tolerancia',
      });
      const form = fixture.componentInstance;
      const host = fixture.nativeElement as HTMLElement;

      expect(form.getFieldError('criterion.formula')).toBe('La fórmula no es válida.');
      expect(host.querySelector('.calc-formula-input')?.textContent).toContain(
        'La fórmula no es válida.',
      );
      expect(form.getFieldError('criterion.tolerance')).toBe('Falta la tolerancia');

      form.calcFormula.set('x * 2');
      fixture.detectChanges();

      expect(form.getFieldError('criterion.formula')).toBe('');
      expect(host.querySelector('.calc-formula-input')?.textContent).not.toContain(
        'La fórmula no es válida.',
      );
      expect(form.getFieldError('criterion.tolerance')).toBe('Falta la tolerancia');

      fixture.componentRef.setInput('fieldErrors', {
        'criterion.formula': 'La fórmula no es válida.',
      });
      fixture.detectChanges();

      expect(form.getFieldError('criterion.formula')).toBe('La fórmula no es válida.');
    });

    it('clears a specific calculated variable error only when that variable changes', () => {
      const fixture = renderWithErrors('CALCULATED', {
        'payload.variables[1].name': 'Nombre inválido',
      });
      const form = fixture.componentInstance;
      form.addCalcVariable();
      fixture.componentRef.setInput('fieldErrors', {
        'payload.variables[1].name': 'Nombre inválido',
      });
      fixture.detectChanges();

      form.updateCalcVariable(0, { name: 'a' });
      expect(form.getCalcVariableError(1)).toBe('Nombre inválido');

      form.updateCalcVariable(1, { name: 'b' });
      expect(form.getCalcVariableError(1)).toBe('');
    });

    it('clears child editor and cloze blank errors when their fields change', () => {
      const matchingFixture = renderWithErrors('MATCHING', {
        'payload.left': 'Existen elementos duplicados en la columna izquierda',
        statement: 'El enunciado es obligatorio',
      });
      const matchingForm = matchingFixture.componentInstance;
      const matchingHost = matchingFixture.nativeElement as HTMLElement;
      expect(matchingHost.textContent).toContain(
        'Existen elementos duplicados en la columna izquierda',
      );
      matchingForm.updateMatchingLeft(0, 'TCP');
      matchingFixture.detectChanges();
      expect(matchingHost.textContent).not.toContain(
        'Existen elementos duplicados en la columna izquierda',
      );
      expect(matchingForm.getFieldError('statement')).toBe('El enunciado es obligatorio');

      matchingForm.statement.set('Nuevo enunciado');
      expect(matchingForm.getFieldError('statement')).toBe('');

      const clozeFixture = renderWithErrors('CLOZE', {});
      const clozeForm = clozeFixture.componentInstance;
      clozeForm.setClozeText('___ y ___');
      clozeFixture.componentRef.setInput('fieldErrors', {
        'criterion.blanks[0].points': 'Faltan los puntos',
        'criterion.blanks[1].points': 'Faltan los puntos del segundo',
      });
      clozeFixture.detectChanges();

      clozeForm.updateClozeBlank(0, { points: '50' });
      expect(clozeForm.getClozeBlankError(0)).toBe('');
      expect(clozeForm.getClozeBlankError(1)).toBe('Faltan los puntos del segundo');
    });
  });
});
