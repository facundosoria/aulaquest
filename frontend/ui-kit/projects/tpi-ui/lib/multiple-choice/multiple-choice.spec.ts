import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericMultipleChoice } from './multiple-choice';

describe('GenericMultipleChoice', () => {
  const options = [
    { id: 'a', label: 'Alpha' },
    { id: 'b', label: 'Beta', disabled: true },
  ];

  it('selects an enabled option and ignores disabled options', () => {
    const fixture = TestBed.createComponent(GenericMultipleChoice);
    fixture.componentRef.setInput('question', 'Pick one');
    fixture.componentRef.setInput('options', options);
    fixture.detectChanges();
    fixture.componentInstance.select(options[0]);
    expect(fixture.componentInstance.value()).toBe('a');
    fixture.componentInstance.select(options[1]);
    expect(fixture.componentInstance.value()).toBe('a');
  });

  it('marks the correct and selected wrong answers in result mode', () => {
    const fixture = TestBed.createComponent(GenericMultipleChoice);
    fixture.componentRef.setInput('question', 'Pick one');
    fixture.componentRef.setInput('options', options);
    fixture.componentRef.setInput('value', 'b');
    fixture.componentRef.setInput('correctOptionId', 'a');
    fixture.componentRef.setInput('showResult', true);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.tpi-choice.correct')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('.tpi-choice.incorrect')).not.toBeNull();
  });
});
