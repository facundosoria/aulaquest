import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { GenericInput } from '@2026-p4-fe/ui';

import { WholeNumberFieldDirective } from './whole-number-field.directive';

@Component({
  imports: [GenericInput, WholeNumberFieldDirective],
  template: `
    <generic-input [appWholeNumber]="300" [value]="value()" (valueChange)="value.set($event)" />
  `,
})
class HostComponent {
  readonly value = signal('');
}

describe('WholeNumberFieldDirective', () => {
  let fixture: ComponentFixture<HostComponent>;
  let input: HTMLInputElement;

  /** Sends what a keystroke or a paste sends before the browser applies it, at the caret. */
  function insert(data: string, inputType = 'insertText'): boolean {
    const event = new InputEvent('beforeinput', {
      data,
      inputType,
      bubbles: true,
      cancelable: true,
    });
    input.dispatchEvent(event);
    if (!event.defaultPrevented) input.value += data;
    return event.defaultPrevented;
  }

  function create(value = ''): void {
    fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.value.set(value);
    fixture.detectChanges();
    input = (fixture.nativeElement as HTMLElement).querySelector('input')!;
    input.setSelectionRange(input.value.length, input.value.length);
  }

  it('lets a digit through while the number stays within the maximum', () => {
    create('30');

    expect(insert('0')).toBe(false);
    expect(input.value).toBe('300');
  });

  it('refuses the keystroke that would pass the maximum', () => {
    create('300');

    expect(insert('1')).toBe(true);
    expect(input.value).toBe('300');
  });

  it('refuses letters, signs and decimal marks', () => {
    create('5');

    for (const typed of ['a', '-', '+', '.', ',', 'e']) {
      expect(insert(typed)).toBe(true);
    }
    expect(input.value).toBe('5');
  });

  it('refuses leading zeros past the length of the maximum', () => {
    create('005');

    expect(insert('0')).toBe(true);
    expect(input.value).toBe('005');
  });

  it('cleans a pasted number of its marks and keeps it when it fits', () => {
    create();

    expect(insert(' 2 5 ', 'insertFromPaste')).toBe(true);
    expect(input.value).toBe('25');
    expect(fixture.componentInstance.value()).toBe('25');
  });

  it('refuses a pasted number above the maximum as a whole', () => {
    create('1');

    expect(insert('1.000', 'insertFromPaste')).toBe(true);
    expect(input.value).toBe('1');
  });

  it('replaces the selected digits instead of adding to them', () => {
    create('300');
    input.setSelectionRange(0, 3);

    expect(insert('9')).toBe(false);
  });

  it('leaves deleting alone', () => {
    create('300');
    const event = new InputEvent('beforeinput', {
      inputType: 'deleteContentBackward',
      bubbles: true,
      cancelable: true,
    });
    input.dispatchEvent(event);

    expect(event.defaultPrevented).toBe(false);
  });

  describe('on a number field with a stepper', () => {
    @Component({
      imports: [GenericInput, WholeNumberFieldDirective],
      template: `
        <generic-input
          type="number"
          [appWholeNumber]="max()"
          [value]="value()"
          (valueChange)="value.set($event)"
        />
      `,
    })
    class NumberHostComponent {
      readonly value = signal('');
      readonly max = signal<number | null>(300);
    }

    let numberFixture: ComponentFixture<NumberHostComponent>;
    let field: HTMLInputElement;

    function createNumber(value: string, max: number | null = 300): void {
      numberFixture = TestBed.createComponent(NumberHostComponent);
      numberFixture.componentInstance.value.set(value);
      numberFixture.componentInstance.max.set(max);
      numberFixture.detectChanges();
      field = (numberFixture.nativeElement as HTMLElement).querySelector('input')!;
    }

    /** Types as the browser does on a number field: beforeinput, the change, then input. */
    function type(next: string): void {
      field.dispatchEvent(
        new InputEvent('beforeinput', { data: '0', inputType: 'insertText', bubbles: true }),
      );
      field.value = next;
      field.dispatchEvent(new Event('input', { bubbles: true }));
    }

    it('keeps a value within the maximum', () => {
      createNumber('30');
      type('300');

      expect(field.value).toBe('300');
      expect(numberFixture.componentInstance.value()).toBe('300');
    });

    it('puts back the previous value when the keystroke passes the maximum', () => {
      createNumber('300');
      type('3000');

      expect(field.value).toBe('300');
      expect(numberFixture.componentInstance.value()).toBe('300');
    });

    it('falls back to the maximum when the previous value did not fit either', () => {
      createNumber('9999');
      type('99999');

      expect(field.value).toBe('300');
      expect(numberFixture.componentInstance.value()).toBe('300');
    });

    /** Changes the value as the native stepper or an arrow key does: an input with no beforeinput. */
    function step(next: string): void {
      field.value = next;
      field.dispatchEvent(new Event('input', { bubbles: true }));
    }

    it('limits a stepper change from a preloaded maximum to the maximum, never emptying it', () => {
      createNumber('300');
      step('301');

      expect(field.value).toBe('300');
      expect(numberFixture.componentInstance.value()).toBe('300');
    });

    it('does not put back the value of an earlier keystroke on a later stepper change', () => {
      createNumber('20');
      type('25');
      numberFixture.componentInstance.value.set('290');
      numberFixture.detectChanges();
      step('301');

      expect(field.value).toBe('300');
      expect(numberFixture.componentInstance.value()).toBe('300');
    });

    it('puts back the previous value on decimals, signs and exponents', () => {
      for (const typed of ['1.5', '-1', '1e2']) {
        createNumber('5');
        type(typed);

        expect(field.value).toBe('5');
        expect(numberFixture.componentInstance.value()).toBe('5');
      }
    });

    it('puts back the previous value when the browser cannot read the text as a number', () => {
      createNumber('1');
      vi.spyOn(field, 'validity', 'get').mockReturnValueOnce({ badInput: true } as ValidityState);
      type('');
      vi.restoreAllMocks();

      expect(field.value).toBe('1');
      expect(numberFixture.componentInstance.value()).toBe('1');
    });

    it('leaves the field alone without a maximum', () => {
      createNumber('300', null);
      type('3000');

      expect(field.value).toBe('3000');
    });
  });
});
