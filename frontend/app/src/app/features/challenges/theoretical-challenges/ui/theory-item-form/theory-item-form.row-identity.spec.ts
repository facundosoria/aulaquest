import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryItemType } from '../../data-access/theory-bank.models';
import { provideOpenAnswerRubricStub } from '../open-answer-criterion/open-answer-criterion.testing';
import { TheoryItemFormComponent } from './theory-item-form.component';

/**
 * Issue #1528: the editors tracked their rows by `$index`, so after deleting or moving a row
 * Angular reused the wrong DOM node and the typed value or focus ended up on another row.
 * These specs drive the real form and check that each row keeps its own DOM node.
 */
describe('TheoryItemFormComponent row identity (#1528)', () => {
  let fixture: ComponentFixture<TheoryItemFormComponent>;
  let form: TheoryItemFormComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([]), ...provideOpenAnswerRubricStub()],
    });
  });

  const render = (type: TheoryItemType): void => {
    fixture = TestBed.createComponent(TheoryItemFormComponent);
    fixture.componentRef.setInput('type', type);
    fixture.detectChanges();
    form = fixture.componentInstance;
    form.statement.set('An authored question');
  };

  const rows = (selector: string): HTMLElement[] => [
    ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(selector),
  ];

  const inputValues = (row: HTMLElement): string[] =>
    [...row.querySelectorAll<HTMLInputElement>('input')].map(input => input.value);

  /** The points a cloze blank shows: its points control is a select, not an `<input>`. */
  const pointsShown = (card: HTMLElement): string | null =>
    card.querySelector<HTMLSelectElement>('.cloze-blank-points select')?.value ?? null;

  const flush = (): void => fixture.detectChanges();

  /** Whether any id, anywhere in the request that goes to the backend, is a client-only one. */
  const leaksDraftIds = (): boolean => JSON.stringify(form.buildRequest()).includes('draft-');

  describe('multiple choice', () => {
    const fill = (): void => {
      render('MULTIPLE_CHOICE');
      form.addMcOption();
      ['A', 'B', 'C'].forEach((value, i) => form.updateMcOption(i, value));
      flush();
    };

    it('keeps the second option on its own row after deleting the first', () => {
      fill();
      const [, second] = rows('.option-row');
      form.removeMcOption(0);
      flush();
      const after = rows('.option-row');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toContain('B');
    });

    it('keeps ids unique after add, delete, add and out of the request', () => {
      fill();
      form.removeMcOption(1);
      form.addMcOption();
      const ids = form.mcOptionIds();
      expect(ids).toHaveLength(form.mcOptions().length);
      expect(new Set(ids).size).toBe(ids.length);
      expect(leaksDraftIds()).toBe(false);
    });
  });

  describe('matching', () => {
    const fill = (): void => {
      render('MATCHING');
      form.addMatchingPair();
      ['A', 'B', 'C'].forEach((value, i) => {
        form.updateMatchingLeft(i, value);
        form.updateMatchingRight(i, value.toLowerCase());
      });
      flush();
    };

    it('keeps the second pair on its own row after deleting the first', () => {
      fill();
      const [, second] = rows('.pair-row');
      form.removeMatchingPair(0);
      flush();
      const after = rows('.pair-row');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['B', 'b']);
    });

    it('keeps the second distractor on its own row after deleting the first', () => {
      fill();
      form.addMatchingDistractor();
      form.addMatchingDistractor();
      form.updateMatchingDistractor(0, 'x');
      form.updateMatchingDistractor(1, 'y');
      flush();
      const [, second] = rows('.distractor-row');
      form.removeMatchingDistractor(0);
      flush();
      const after = rows('.distractor-row');
      expect(after).toHaveLength(1);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['y']);
    });

    it('keeps ids unique after add, delete, add and out of the request', () => {
      fill();
      form.addMatchingDistractor();
      form.removeMatchingPair(1);
      form.removeMatchingDistractor(0);
      form.addMatchingPair();
      form.addMatchingDistractor();
      const ids = [...form.matchingPairIds(), ...form.matchingDistractorIds()];
      expect(form.matchingPairIds()).toHaveLength(form.matchingLeft().length);
      expect(form.matchingDistractorIds()).toHaveLength(
        form.matchingRight().length - form.matchingLeft().length,
      );
      expect(new Set(ids).size).toBe(ids.length);
      expect(leaksDraftIds()).toBe(false);
    });
  });

  describe('ordering', () => {
    const fill = (): void => {
      render('ORDERING');
      form.addOrderingItem();
      ['A', 'B', 'C'].forEach((value, i) => form.updateOrderingItem(i, value));
      flush();
    };

    it('keeps the second item on its own row after deleting the first', () => {
      fill();
      const [, second] = rows('.row-list > .row');
      form.removeOrderingItem(0);
      flush();
      const after = rows('.row-list > .row');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['B']);
    });

    it('moves the row with its item instead of rewriting another row', () => {
      fill();
      const [first, second] = rows('.row-list > .row');
      form.moveOrderingItemUp(1);
      flush();
      const after = rows('.row-list > .row');
      expect(after[0]).toBe(second);
      expect(after[1]).toBe(first);
      expect(inputValues(after[0])).toEqual(['B']);
      expect(inputValues(after[1])).toEqual(['A']);
    });

    it('keeps ids unique after add, delete, add, moves included, and out of the request', () => {
      fill();
      form.moveOrderingItemDown(0);
      form.removeOrderingItem(0);
      form.addOrderingItem();
      const ids = form.orderingIds();
      expect(ids).toHaveLength(form.orderingItems().length);
      expect(new Set(ids).size).toBe(ids.length);
      expect(leaksDraftIds()).toBe(false);
    });
  });

  describe('cloze', () => {
    const fill = (): void => {
      render('CLOZE');
      form.setClozeText('One ___ two ___ three ___');
      flush();
    };

    it('keeps the second blank on its own card after its marker neighbour is removed', () => {
      fill();
      form.updateClozeBlank(1, { points: '40' });
      flush();
      const [, second] = rows('.row-list > .sub-card');
      form.setClozeText('One two ___ three ___');
      flush();
      const after = rows('.row-list > .sub-card');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(pointsShown(after[0])).toBe('40');
      expect(form.clozeBlanks()[0].points).toBe('40');
    });

    it('keeps the second option on its own row after deleting the first', () => {
      fill();
      form.addClozeOption(0);
      ['A', 'B', 'C'].forEach((value, i) => form.updateClozeOption(0, i, value));
      flush();
      const optionRows = (): HTMLElement[] => rows('.sub-card:first-child div.row');
      const [, second] = optionRows();
      form.removeClozeOption(0, 0);
      flush();
      const after = optionRows();
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['B']);
    });

    it('keeps the second accepted answer on its own row after deleting the first', () => {
      fill();
      form.updateClozeBlank(0, { type: 'SHORT_ANSWER' });
      form.addClozeAnswer(0);
      ['A', 'B'].forEach((value, i) => form.updateClozeAnswer(0, i, value));
      flush();
      const answerRows = (): HTMLElement[] => rows('.sub-card:first-child div.row');
      const [, second] = answerRows();
      form.removeClozeAnswer(0, 0);
      flush();
      const after = answerRows();
      expect(after).toHaveLength(1);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['B']);
    });

    it('keeps ids unique after add, delete, add and out of the request', () => {
      fill();
      form.addClozeOption(0);
      form.removeClozeOption(0, 0);
      form.addClozeOption(0);
      form.addClozeAnswer(1);
      form.removeClozeAnswer(1, 0);
      form.addClozeAnswer(1);
      const blanks = form.clozeBlanks();
      const ids = blanks.flatMap(blank => [blank.id, ...blank.optionIds, ...blank.answerIds]);
      for (const blank of blanks) {
        expect(blank.optionIds).toHaveLength(blank.options.length);
        expect(blank.answerIds).toHaveLength(blank.answers.length);
      }
      expect(new Set(ids).size).toBe(ids.length);
      expect(leaksDraftIds()).toBe(false);
    });
  });

  describe('short answer', () => {
    const fill = (): void => {
      render('SHORT_ANSWER');
      form.addSaAnswer();
      form.addSaAnswer();
      ['A', 'B', 'C'].forEach((value, i) => form.updateSaAnswer(i, value));
      flush();
    };

    it('keeps the second answer on its own row after deleting the first', () => {
      fill();
      const [, second] = rows('.row-list > .row');
      form.removeSaAnswer(0);
      flush();
      const after = rows('.row-list > .row');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['B']);
    });

    it('keeps ids unique after add, delete, add and out of the request', () => {
      fill();
      form.removeSaAnswer(1);
      form.addSaAnswer();
      const ids = form.saAnswerIds();
      expect(ids).toHaveLength(form.saAnswers().length);
      expect(new Set(ids).size).toBe(ids.length);
      expect(leaksDraftIds()).toBe(false);
    });
  });

  describe('missing word', () => {
    const fill = (): void => {
      render('MISSING_WORD');
      form.setMwText('One ___ two ___ three ___');
      flush();
    };

    it('keeps the second gap on its own card after its marker neighbour is removed', () => {
      fill();
      form.updateMwGapOption(1, 0, 'kept');
      flush();
      const [, second] = rows('.row-list > .sub-card');
      form.setMwText('One two ___ three ___');
      flush();
      const after = rows('.row-list > .sub-card');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toContain('kept');
    });

    it('keeps the second option on its own row after deleting the first', () => {
      fill();
      form.addMwGapOption(0);
      ['A', 'B', 'C'].forEach((value, i) => form.updateMwGapOption(0, i, value));
      flush();
      const optionRows = (): HTMLElement[] => rows('.sub-card:first-child div.row');
      const [, second] = optionRows();
      form.removeMwGapOption(0, 0);
      flush();
      const after = optionRows();
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toEqual(['B']);
    });

    it('keeps ids unique after add, delete, add and out of the request', () => {
      fill();
      form.addMwGapOption(0);
      form.removeMwGapOption(0, 0);
      form.addMwGapOption(0);
      form.setMwText('One two ___ three ___ four ___');
      const gaps = form.mwGaps();
      const ids = gaps.flatMap(gap => [gap.id, ...gap.optionIds]);
      for (const gap of gaps) {
        expect(gap.optionIds).toHaveLength(gap.options.length);
      }
      expect(new Set(ids).size).toBe(ids.length);
      expect(leaksDraftIds()).toBe(false);
    });
  });

  describe('calculated', () => {
    const fill = (): void => {
      render('CALCULATED');
      form.addCalcVariable();
      form.addCalcVariable();
      ['a', 'b', 'c'].forEach((name, i) => form.updateCalcVariable(i, { name }));
      flush();
    };

    it('keeps the second variable on its own row after deleting the first', () => {
      fill();
      const [, second] = rows('.calc-variable-row');
      form.removeCalcVariable(0);
      flush();
      const after = rows('.calc-variable-row');
      expect(after).toHaveLength(2);
      expect(after[0]).toBe(second);
      expect(inputValues(after[0])).toContain('b');
    });

    it('keeps ids unique after add, delete, add and out of the request', () => {
      fill();
      form.removeCalcVariable(1);
      form.addCalcVariable();
      const ids = form.calcVariables().map(variable => variable.id);
      expect(new Set(ids).size).toBe(ids.length);
      expect(ids).toHaveLength(3);
      expect(leaksDraftIds()).toBe(false);
    });
  });
});
