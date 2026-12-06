import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CLOZE_BLANK_TYPES } from '../../data-access/theory-bank.models';
import { TheoryClozeEditorComponent } from './theory-cloze-editor.component';
import { ClozeBlankDraft, newClozeBlank } from './theory-item-form.component';

describe('TheoryClozeEditorComponent', () => {
  let fixture: ComponentFixture<TheoryClozeEditorComponent>;
  let component: TheoryClozeEditorComponent;
  let blanks: ClozeBlankDraft[];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    blanks = [
      {
        ...newClozeBlank(),
        type: 'MULTIPLE_CHOICE',
        points: '25',
        options: ['JVM', 'CLR', 'V8'],
        optionIds: ['o1', 'o2', 'o3'],
        correctIndex: 0,
      },
      { ...newClozeBlank(), type: 'TRUE_FALSE', points: '25', correctValue: false },
      {
        ...newClozeBlank(),
        type: 'SHORT_ANSWER',
        points: '25',
        answers: ['JVM', 'Java Virtual Machine'],
        answerIds: ['a1', 'a2'],
      },
      { ...newClozeBlank(), type: 'NUMERIC', points: '25', expectedValue: '12', tolerance: '0.5' },
    ];
    fixture = TestBed.createComponent(TheoryClozeEditorComponent);
    component = fixture.componentInstance;
    for (const [name, value] of Object.entries({
      text: '___ then ___ then ___ then ___',
      blanks,
      pointsSum: 100,
      totalPoints: 100,
      errors: {},
      blankErrors: [],
      typeOptions: CLOZE_BLANK_TYPES.map(type => ({ value: type, label: type })),
    }))
      fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  });

  it('renders a separate editor for each subtype and preserves the author values', () => {
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.row-list > .sub-card'),
    ).toHaveLength(4);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-segmented'),
    ).not.toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.cloze-numeric-row'),
    ).not.toBeNull();
    expect(component.blanks()[2].answers).toEqual(['JVM', 'Java Virtual Machine']);
    expect(component.blanks()[3].expectedValue).toBe('12');
  });

  it.each(CLOZE_BLANK_TYPES)('forwards a supported subtype change to %s', type => {
    const changed = vi.fn();
    component.blankChanged.subscribe(changed);
    fixture.debugElement
      .queryAll(By.css('generic-select.cloze-blank-type'))[1]
      .triggerEventHandler('valueChange', type);
    expect(changed).toHaveBeenCalledExactlyOnceWith({ index: 1, patch: { type } });
    expect(component.blanks()[1].type).toBe('TRUE_FALSE');
  });

  it.each(['', 'OPEN_ANSWER', 'FUTURE_TYPE'])('ignores unsupported blank subtype %s', type => {
    const changed = vi.fn();
    component.blankChanged.subscribe(changed);
    fixture.debugElement
      .query(By.css('generic-select.cloze-blank-type'))
      .triggerEventHandler('valueChange', type);
    expect(changed).not.toHaveBeenCalled();
  });

  it('forwards text changes without replacing the input-owned text', () => {
    const changed = vi.fn();
    component.textChanged.subscribe(changed);
    fixture.debugElement
      .query(By.css('generic-textarea'))
      .triggerEventHandler('valueChange', 'New ___ text');
    expect(changed).toHaveBeenCalledExactlyOnceWith('New ___ text');
    expect(component.text()).toBe('___ then ___ then ___ then ___');
  });

  it('forwards a point edit to its exact blank, retaining the raw typed text', () => {
    const changed = vi.fn();
    component.blankChanged.subscribe(changed);
    fixture.debugElement
      .queryAll(By.css('generic-select.cloze-blank-points'))[2]
      .triggerEventHandler('valueChange', '30');
    expect(changed).toHaveBeenCalledExactlyOnceWith({ index: 2, patch: { points: '30' } });
    expect(blanks[2].points).toBe('25');
  });

  it('offers the even shares of the blanks as points, and keeps a blank own points in the list', () => {
    fixture.componentRef.setInput('blanks', [
      { ...blanks[0], points: '33.33' },
      { ...blanks[1], points: '33.33' },
      { ...blanks[2], points: '33.34' },
    ]);
    fixture.detectChanges();
    const options = component.pointsOptions({ ...blanks[0], points: '33.34' });
    expect(options).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: '33.33333', label: '33,33' })]),
    );
    expect(options).toEqual(
      expect.arrayContaining([expect.objectContaining({ value: '33.34', label: '33,34' })]),
    );
    expect(options.find(option => option.value === '0')).toBeUndefined();
    expect(options[0].value).toBe('100');
  });

  it('forwards the selected correct option with both blank and option indexes', () => {
    const selected = vi.fn();
    component.correctOptionSet.subscribe(selected);
    fixture.debugElement.queryAll(By.css('.correct-mark'))[2].triggerEventHandler('click');
    expect(selected).toHaveBeenCalledExactlyOnceWith({ blankIndex: 0, optionIndex: 2 });
    expect(blanks[0].correctIndex).toBe(0);
  });

  it('forwards changes to multiple-choice option text', () => {
    const changed = vi.fn();
    component.optionChanged.subscribe(changed);
    fixture.debugElement
      .queryAll(By.css('.row generic-input'))[1]
      .triggerEventHandler('valueChange', 'Dalvik');
    expect(changed).toHaveBeenCalledExactlyOnceWith({
      blankIndex: 0,
      optionIndex: 1,
      value: 'Dalvik',
    });
    expect(blanks[0].options[1]).toBe('CLR');
  });

  it('forwards option addition and removal without mutating the authored array', () => {
    const added = vi.fn();
    const removed = vi.fn();
    component.optionAdded.subscribe(added);
    component.optionRemoved.subscribe(removed);
    const card = fixture.debugElement.queryAll(By.css('.row-list > .sub-card'))[0];
    card.query(By.css('button.add-row')).triggerEventHandler('click');
    card.queryAll(By.css('button.remove-row'))[1].triggerEventHandler('click');
    expect(added).toHaveBeenCalledExactlyOnceWith(0);
    expect(removed).toHaveBeenCalledExactlyOnceWith({ blankIndex: 0, optionIndex: 1 });
    expect(blanks[0].options).toHaveLength(3);
  });

  it('forwards both true and false corrections from the boolean controls', () => {
    const changed = vi.fn();
    component.blankChanged.subscribe(changed);
    const control = fixture.debugElement.query(By.css('generic-segmented'));
    control.triggerEventHandler('valueChange', 'true');
    control.triggerEventHandler('valueChange', 'false');
    expect(changed.mock.calls).toEqual([
      [{ index: 1, patch: { correctValue: true } }],
      [{ index: 1, patch: { correctValue: false } }],
    ]);
  });

  it('forwards short-answer changes with the answer position', () => {
    const changed = vi.fn();
    component.answerChanged.subscribe(changed);
    fixture.debugElement
      .queryAll(By.css('.row-list > .sub-card'))[2]
      .queryAll(By.css('.row generic-input'))[1]
      .triggerEventHandler('valueChange', 'Virtual machine');
    expect(changed).toHaveBeenCalledExactlyOnceWith({
      blankIndex: 2,
      answerIndex: 1,
      value: 'Virtual machine',
    });
    expect(blanks[2].answers[1]).toBe('Java Virtual Machine');
  });

  it('forwards short-answer addition and removal for their own blank', () => {
    const added = vi.fn();
    const removed = vi.fn();
    component.answerAdded.subscribe(added);
    component.answerRemoved.subscribe(removed);
    const card = fixture.debugElement.queryAll(By.css('.row-list > .sub-card'))[2];
    card.query(By.css('button.add-row')).triggerEventHandler('click');
    card.queryAll(By.css('button.remove-row'))[1].triggerEventHandler('click');
    expect(added).toHaveBeenCalledExactlyOnceWith(2);
    expect(removed).toHaveBeenCalledExactlyOnceWith({ blankIndex: 2, answerIndex: 1 });
    expect(blanks[2].answers).toHaveLength(2);
  });

  it('keeps the expected numeric value and tolerance separate in edit events', () => {
    const changed = vi.fn();
    component.blankChanged.subscribe(changed);
    const fields = fixture.debugElement.queryAll(By.css('.cloze-numeric-row generic-input'));
    fields[0].triggerEventHandler('valueChange', '-12.5');
    fields[1].triggerEventHandler('valueChange', '0');
    expect(changed.mock.calls).toEqual([
      [{ index: 3, patch: { expectedValue: '-12.5' } }],
      [{ index: 3, patch: { tolerance: '0' } }],
    ]);
  });

  it('offers splitting points only while the draft has blanks', () => {
    const split = vi.fn();
    component.splitPoints.subscribe(split);
    fixture.debugElement.query(By.css('.cloze-points generic-button')).triggerEventHandler('click');
    expect(split).toHaveBeenCalledOnce();
    fixture.componentRef.setInput('blanks', []);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.cloze-points generic-button'),
    ).toBeNull();
  });

  it('paints the points bar green for three shares of 33,33 and gold for 33,3 (0,05 tolerance)', () => {
    fixture.componentRef.setInput('pointsSum', 99.99);
    fixture.detectChanges();
    expect(component.pointsTone()).toBe('success');

    fixture.componentRef.setInput('pointsSum', 99.9);
    fixture.detectChanges();
    expect(component.pointsTone()).toBe('gold');
  });

  it('shows a backend error beside the affected blank and a payload error beside the text', () => {
    fixture.componentRef.setInput('blankErrors', ['', 'Choose a boolean answer']);
    fixture.componentRef.setInput('errors', { 'payload.text': 'Text needs a marker' });
    fixture.detectChanges();
    const cards = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.row-list > .sub-card',
    );
    expect(cards[0].querySelector('.field-error-banner')).toBeNull();
    expect(cards[1].querySelector('.field-error-banner')?.textContent).toContain(
      'Choose a boolean answer',
    );
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Text needs a marker');
    expect(component.blankError(3)).toBe('');
  });
});
