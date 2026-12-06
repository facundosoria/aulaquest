import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';

import { BlankAnswerChange, BlankAnswerViewComponent } from './blank-answer-view.component';

describe('BlankAnswerViewComponent', () => {
  let fixture: ComponentFixture<BlankAnswerViewComponent>;
  let changes: BlankAnswerChange[];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [BlankAnswerViewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(BlankAnswerViewComponent);
    fixture.componentRef.setInput('source', 'int total = [[1]](8, 3);\nSystem.out.[[2]](total);');
    fixture.componentRef.setInput('language', 'java');
    fixture.componentRef.setInput('label', 'Código del desafío');
    fixture.componentRef.setInput('blanks', [
      { blankId: 'call', number: 1, kind: 'OPTIONS', options: ['restar', 'sumar'] },
      { blankId: 'print', number: 2, kind: 'OPTIONS', options: ['print', 'println'] },
    ]);
    changes = [];
    fixture.componentInstance.answerChange.subscribe(change => changes.push(change));
    fixture.detectChanges();
  });

  const selects = (): HTMLSelectElement[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLSelectElement>('select'));

  it('answers each blank in its place, named by its number', () => {
    expect(selects().length).toBe(2);
    expect(selects()[0].labels?.[0]?.textContent).toContain('Hueco 1');
    expect(textOf(fixture)).toContain('int total =');
    expect(textOf(fixture)).not.toContain('[[1]]');

    selects()[1].value = 'println';
    selects()[1].dispatchEvent(new Event('change'));

    expect(changes).toEqual([{ blankId: 'print', value: 'println' }]);
  });

  it('writes a blank without options in a field that grows with the answer', () => {
    fixture.componentRef.setInput('blanks', [
      { blankId: 'call', number: 1, kind: 'FREE_TEXT', options: [] },
      { blankId: 'print', number: 2, kind: 'FREE_TEXT', options: [] },
    ]);
    fixture.componentRef.setInput('answers', { call: 'sumar' });
    fixture.detectChanges();

    const inputs = Array.from(elementOf(fixture).querySelectorAll<HTMLInputElement>('input'));
    expect(inputs.map(input => input.value)).toEqual(['sumar', '']);
    expect(inputs[0].maxLength).toBe(500);
    inputs[1].value = 'println';
    inputs[1].dispatchEvent(new Event('input'));

    expect(changes).toEqual([{ blankId: 'print', value: 'println' }]);
  });

  it('says whether each graded blank was right with a word and an icon', () => {
    fixture.componentRef.setInput('answers', { call: 'sumar', print: 'print' });
    fixture.componentRef.setInput('verdicts', { call: 'right', print: 'wrong' });
    fixture.componentRef.setInput('readonly', true);
    fixture.detectChanges();

    const verdicts = Array.from(elementOf(fixture).querySelectorAll('.verdict')).map(verdict =>
      verdict.textContent?.trim(),
    );
    expect(verdicts).toEqual(['Correcto', 'Incorrecto']);
    expect(selects().every(select => select.disabled)).toBe(true);
  });

  it('moves the focus to a blank asked for by the progress list', () => {
    document.body.appendChild(elementOf(fixture));

    fixture.componentInstance.focusBlank('print');

    expect(document.activeElement).toBe(selects()[1]);
  });
});
