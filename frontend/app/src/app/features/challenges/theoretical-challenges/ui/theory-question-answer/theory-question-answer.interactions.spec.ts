import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it } from 'vitest';

import { GenericPopover, GenericRadioGroup, GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryQuestionAnswerComponent } from './theory-question-answer.component';

describe('TheoryQuestionAnswerComponent student interactions', () => {
  let fixture: ComponentFixture<TheoryQuestionAnswerComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (
    type: string,
    payload: unknown,
    response?: unknown,
    disabled = false,
  ): TheoryQuestionAnswerComponent => {
    fixture = TestBed.createComponent(TheoryQuestionAnswerComponent);
    const inputs = { index: 1, statement: 'Question', type, payload, points: 10, disabled };
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    if (response !== undefined) fixture.componentRef.setInput('response', response);
    fixture.detectChanges();
    return fixture.componentInstance;
  };

  const change = (selector: string, value: unknown, index = 0): void => {
    const controls = fixture.debugElement.queryAll(By.css(selector));
    expect(controls.length).toBeGreaterThan(index);
    controls[index].triggerEventHandler('valueChange', value);
    fixture.detectChanges();
  };

  it('keeps a long CLOZE choice inline and uses a wide floating option panel', () => {
    render('CLOZE', {
      text: 'Java ___ works',
      blanks: [
        { type: 'MULTIPLE_CHOICE', payload: { options: ['long option '.repeat(100), 'second'] } },
      ],
    });
    const picker = fixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(picker.width()).toBe(640);
    expect((fixture.nativeElement as HTMLElement).querySelector('.cloze-blank-wide')).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-popover.cloze-choice'),
    ).not.toBeNull();
  });

  it('selects multiple long answers through actual checkbox clicks', () => {
    const component = render('MULTIPLE_CHOICE', {
      multipleAnswers: true,
      options: ['long option '.repeat(100), 'second option '.repeat(100)],
    });
    const inputs = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
      'input[type="checkbox"]',
    );
    inputs[0].click();
    fixture.detectChanges();
    inputs[1].click();
    fixture.detectChanges();
    expect(component.response()).toEqual({ selectedIndexes: [0, 1] });
  });

  it('selects a long dropdown answer by opening the list and clicking its option', () => {
    const component = render('MISSING_WORD', {
      text: 'Complete ___',
      gaps: [{ options: ['long option '.repeat(100), 'second option '.repeat(100)] }],
    });
    const host = fixture.nativeElement as HTMLElement;
    host.querySelector<HTMLButtonElement>('button[aria-haspopup="listbox"]')!.click();
    fixture.detectChanges();
    const option = Array.from(host.querySelectorAll<HTMLElement>('[role="option"]')).find(entry =>
      entry.textContent?.includes('second option'),
    );
    expect(option).toBeDefined();
    option!.click();
    fixture.detectChanges();
    expect(component.response()).toEqual({ selectedIndexes: [1] });
  });

  it('offers long gap options through a bounded listbox without changing answer indexes', () => {
    const long = 'A long option with several words. '.repeat(30);
    const component = render('MISSING_WORD', {
      text: 'Complete ___',
      gaps: [{ options: [long, 'short'] }],
    });
    const control = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(control.variant()).toBe('listbox');
    change('generic-select', '1');
    expect(component.response()).toEqual({ selectedIndexes: [1] });
    expect(control.options()[0].label).toContain(long);
  });

  it('stores a true/false selection as a boolean rather than its label', () => {
    const component = render('TRUE_FALSE', {});
    change('generic-multiple-choice', 'false');
    expect(component.response()).toEqual({ value: false });
    change('generic-multiple-choice', 'true');
    expect(component.response()).toEqual({ value: true });
  });

  it('ignores a true/false event after the attempt is locked', () => {
    const component = render('TRUE_FALSE', {}, { value: false }, true);
    change('generic-multiple-choice', 'true');
    expect(component.response()).toEqual({ value: false });
  });

  it('does not erase a true/false answer when the group emits undefined', () => {
    const component = render('TRUE_FALSE', {}, { value: true });
    change('generic-multiple-choice', undefined);
    expect(component.response()).toEqual({ value: true });
  });

  it('stores a selected single-choice option as its numeric index', () => {
    const component = render('MULTIPLE_CHOICE', { options: ['First', 'Second'] });
    change('generic-multiple-choice', '1');
    expect(component.response()).toEqual({ selectedIndex: 1 });
    change('generic-multiple-choice', null);
    expect(component.response()).toBeUndefined();
  });

  it('stores the text of a short answer through its rendered input', () => {
    const component = render('SHORT_ANSWER', {});
    change('generic-input', '  JVM  ');
    expect(component.response()).toEqual({ answer: '  JVM  ' });
  });

  it.each(['', '  ', 'not-a-number', 'Infinity'])(
    'clears a numeric answer for invalid input %s',
    raw => {
      const component = render('NUMERIC', {}, { value: 12 });
      change('generic-input', raw);
      expect(component.response()).toBeUndefined();
    },
  );

  it('tells the student when a numeric field holds text that is not a number', () => {
    const component = render('NUMERIC', {});
    const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text()).not.toContain('Escribí solo un número');
    change('generic-input', 'abc');
    expect(component.response()).toBeUndefined();
    expect(text()).toContain('Escribí solo un número');
    change('generic-input', '12,5');
    expect(component.response()).toEqual({ value: 12.5 });
    expect(text()).not.toContain('Escribí solo un número');
  });

  it('accepts a decimal comma and zero in a numeric answer', () => {
    const component = render('NUMERIC', {});
    change('generic-input', '-12,5');
    expect(component.response()).toEqual({ value: -12.5 });
    change('generic-input', '0');
    expect(component.response()).toEqual({ value: 0 });
  });

  it('answers a calculated multiple choice through the same option-index contract', () => {
    const component = render('CALCULATED_MULTIPLE_CHOICE', { values: { x: 2 }, options: [4, 6] });
    change('generic-multiple-choice', '0');
    expect(component.response()).toEqual({ selectedIndex: 0 });
  });

  it('moves an ordering answer through the rendered down and up buttons', () => {
    const component = render('ORDERING', { items: ['First', 'Second', 'Third'] });
    fixture.debugElement
      .queryAll(By.css('.ordering-row generic-button'))[1]
      .triggerEventHandler('click');
    fixture.detectChanges();
    expect(component.response()).toEqual({ order: ['Second', 'First', 'Third'] });
    fixture.debugElement
      .queryAll(By.css('.ordering-row generic-button'))[2]
      .triggerEventHandler('click');
    fixture.detectChanges();
    expect(component.response()).toEqual({ order: ['First', 'Second', 'Third'] });
  });

  it('offers to confirm an untouched order, which then counts as the answer', () => {
    const component = render('ORDERING', { items: ['First', 'Second'] });
    expect(component.response()).toBeUndefined();
    const confirm = fixture.debugElement.query(By.css('.ordering-pending generic-button'));
    expect(confirm).not.toBeNull();
    confirm.triggerEventHandler('click');
    fixture.detectChanges();
    expect(component.response()).toEqual({ order: ['First', 'Second'] });
    expect(fixture.debugElement.query(By.css('.ordering-pending'))).toBeNull();
  });

  it('does not offer to confirm an order that is already answered or submitted', () => {
    render('ORDERING', { items: ['First', 'Second'] }, { order: ['Second', 'First'] });
    expect(fixture.debugElement.query(By.css('.ordering-pending'))).toBeNull();
    render('ORDERING', { items: ['First', 'Second'] }, undefined, true);
    expect(fixture.debugElement.query(By.css('.ordering-pending'))).toBeNull();
  });

  it('restores a complete saved ordering into the displayed rows', () => {
    const component = render(
      'ORDERING',
      { items: ['First', 'Second'] },
      { order: ['Second', 'First'] },
    );
    const rows = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.ordering-row > span:first-child'),
    );
    expect(rows.map(row => row.textContent?.trim())).toEqual(['B · Second', 'A · First']);
    expect(component.response()).toEqual({ order: ['Second', 'First'] });
  });

  it('uses the original order when the saved answer has the wrong number of items', () => {
    render('ORDERING', { items: ['First', 'Second'] }, { order: ['Second'] });
    const rows = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.ordering-row > span:first-child'),
    );
    expect(rows.map(row => row.textContent?.trim())).toEqual(['A · First', 'B · Second']);
  });

  it('offers no reordering actions after submission', () => {
    const component = render(
      'ORDERING',
      { items: ['First', 'Second'] },
      { order: ['Second', 'First'] },
      true,
    );
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.ordering-actions'),
    ).toHaveLength(0);
    expect(component.response()).toEqual({ order: ['Second', 'First'] });
  });

  it.each(['MATCHING', 'RANDOM_MATCHING'])('saves independent pairs for %s', type => {
    const component = render(type, { left: ['TCP', 'UDP'], right: ['Reliable', 'Datagrams'] });
    change('generic-select', 'Reliable', 0);
    change('generic-select', 'Datagrams', 1);
    expect(component.response()).toEqual({
      pairs: [
        { left: 'TCP', right: 'Reliable' },
        { left: 'UDP', right: 'Datagrams' },
      ],
    });
    change('generic-select', '', 0);
    expect(component.response()).toEqual({ pairs: [{ left: 'UDP', right: 'Datagrams' }] });
  });

  it('restores a saved matching pair into its own selector', () => {
    render(
      'MATCHING',
      { left: ['TCP', 'UDP'], right: ['Reliable', 'Datagrams'] },
      { pairs: [{ left: 'UDP', right: 'Datagrams' }] },
    );
    const selects = fixture.debugElement.queryAll(By.directive(GenericSelect));
    expect((selects[0].componentInstance as GenericSelect).value()).toBe('');
    expect((selects[1].componentInstance as GenericSelect).value()).toBe('Datagrams');
  });

  it('answers one missing-word gap without marking the remaining gaps answered', () => {
    const component = render('MISSING_WORD', {
      text: '___ then ___',
      gaps: [{ options: ['A', 'B'] }, { options: ['C', 'D'] }],
    });
    change('generic-select', '1', 1);
    expect(component.response()).toEqual({ selectedIndexes: [-1, 1] });
    change('generic-select', '0', 0);
    expect(component.response()).toEqual({ selectedIndexes: [0, 1] });
  });

  it('restores selected gap indexes and allows clearing one while preserving another', () => {
    const component = render(
      'MISSING_WORD',
      { text: '___ then ___', gaps: [{ options: ['A', 'B'] }, { options: ['C', 'D'] }] },
      { selectedIndexes: [0, 1] },
    );
    const controls = fixture.debugElement.queryAll(By.directive(GenericSelect));
    expect((controls[0].componentInstance as GenericSelect).value()).toBe('0');
    expect((controls[1].componentInstance as GenericSelect).value()).toBe('1');
    change('generic-select', '', 0);
    expect(component.response()).toEqual({ selectedIndexes: [-1, 1] });
  });

  it('leaves an unanswered missing-word gap unselected instead of selecting option zero', () => {
    render(
      'MISSING_WORD',
      { text: '___', gaps: [{ options: ['A', 'B'] }] },
      { selectedIndexes: [-1] },
    );
    const control = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(control.value()).toBe('');
  });

  it('handles a missing-word payload without gap descriptions', () => {
    render('MISSING_WORD', { text: 'Text without gaps' });
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('generic-select')).toHaveLength(
      0,
    );
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Text without gaps');
  });

  it('does not offer a response control for a type this front cannot answer', () => {
    const component = render('FUTURE_QUESTION_TYPE', {});
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-input')).toBeNull();
    expect(component.response()).toBeUndefined();
  });

  it('does not change a CLOZE answer when a locked control emits an event', () => {
    const saved = { blanks: [{ index: 0, response: { answer: 'JVM' } }] };
    const component = render(
      'CLOZE',
      { text: '___', blanks: [{ type: 'SHORT_ANSWER' }] },
      saved,
      true,
    );
    change('generic-input', 'CLR');
    expect(component.response()).toEqual(saved);
  });

  describe('read-only (the review of a submitted attempt)', () => {
    it('does not change a choice from the keyboard or the pointer', () => {
      const component = render('TRUE_FALSE', {}, { value: true }, true);
      const picked = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        'input[type="radio"]:checked',
      );
      expect(picked).not.toBeNull();
      picked?.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
      picked?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      fixture.detectChanges();
      expect(component.response()).toEqual({ value: true });
    });

    it('does not change a multiple choice, a calculated choice or a number from its controls', () => {
      const multiple = render(
        'MULTIPLE_CHOICE',
        { options: ['A', 'B'] },
        { selectedIndex: 0 },
        true,
      );
      change('generic-multiple-choice', '1');
      expect(multiple.response()).toEqual({ selectedIndex: 0 });

      const calculated = render(
        'CALCULATED_MULTIPLE_CHOICE',
        { values: { a: 1 }, options: [3, 4] },
        { selectedIndex: 1 },
        true,
      );
      change('generic-multiple-choice', '0');
      expect(calculated.response()).toEqual({ selectedIndex: 1 });

      const number = render('NUMERIC', {}, { value: 0 }, true);
      change('generic-input', '5');
      expect(number.response()).toEqual({ value: 0 });
      change('generic-input', 'abc');
      expect(number.response()).toEqual({ value: 0 });
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'Escribí solo un número',
      );

      const short = render('SHORT_ANSWER', {}, { answer: 'JVM' }, true);
      change('generic-input', 'CLR');
      expect(short.response()).toEqual({ answer: 'JVM' });
    });

    it('lets a student read a long CLOZE choice in read-only mode without allowing edits', () => {
      const longOption = 'long option '.repeat(10);
      const saved = { blanks: [{ index: 0, response: { selectedIndex: 0 } }] };
      const component = render(
        'CLOZE',
        {
          text: 'Java ___ works',
          blanks: [{ type: 'MULTIPLE_CHOICE', payload: { options: [longOption, 'second'] } }],
        },
        saved,
        true,
      );
      const picker = fixture.debugElement.query(By.directive(GenericPopover))
        .componentInstance as GenericPopover;
      expect(picker.disabled()).toBe(false);
      expect(picker.triggerLabel()).toContain(longOption);
      const trigger = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        '[popoverTrigger]',
      );
      expect(trigger?.getAttribute('title')).toContain(longOption);

      picker.open.set(true);
      fixture.detectChanges();
      const radio = fixture.debugElement.query(By.directive(GenericRadioGroup))
        .componentInstance as GenericRadioGroup;
      expect(radio.disabled()).toBe(true);
      change('generic-radio-group', '1');
      expect(component.response()).toEqual(saved);
    });

    it('does not change a pairing or a gap of a missing word', () => {
      const matching = render(
        'MATCHING',
        { left: ['a'], right: ['1', '2'] },
        { pairs: [{ left: 'a', right: '1' }] },
        true,
      );
      change('generic-select', '2');
      expect(matching.response()).toEqual({ pairs: [{ left: 'a', right: '1' }] });

      const gap = render(
        'MISSING_WORD',
        { text: 'Hola ___', gaps: [{ options: ['x', 'y'] }] },
        { selectedIndexes: [0] },
        true,
      );
      change('generic-select', '1');
      expect(gap.response()).toEqual({ selectedIndexes: [0] });
    });

    it('shows no control that moves an ordering, and no drag handle in any type', () => {
      render('ORDERING', { items: ['x', 'y'] }, { order: ['y', 'x'] }, true);
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelectorAll('generic-button').length).toBe(0);
      expect(el.querySelector('.ordering-pending')).toBeNull();
      expect(el.querySelectorAll('[draggable="true"], [cdkDrag]').length).toBe(0);

      render('MATCHING', { left: ['a'], right: ['1'] }, { pairs: [] }, true);
      expect(
        (fixture.nativeElement as HTMLElement).querySelectorAll('[draggable="true"], [cdkDrag]')
          .length,
      ).toBe(0);
    });
  });
});
