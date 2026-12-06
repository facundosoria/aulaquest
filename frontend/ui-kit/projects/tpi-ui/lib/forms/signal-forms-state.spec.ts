import { Component, Type, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { form, FormField, readonly, required, validate } from '@angular/forms/signals';
import { describe, expect, it } from 'vitest';
import { GenericCheckbox } from '../checkbox/checkbox';
import { GenericColorField } from '../color-field/color-field';
import { GenericDateField } from '../date-field/date-field';
import { GenericDateTimeField } from '../date-time-field/date-time-field';
import { GenericInput } from '../input/input';
import { GenericMarkdownEditor } from '../markdown-editor/markdown-editor';
import { GenericOtpInput } from '../otp-input/otp-input';
import { GenericRadioGroup } from '../radio-group/radio-group';
import { GenericSelect } from '../select/select';
import { GenericTagInput } from '../tag-input/tag-input';
import { GenericTextarea } from '../textarea/textarea';
import { GenericTimeField } from '../time-field/time-field';
import { fieldErrorMessage, fieldInvalid } from './field-state';

@Component({
  imports: [FormField, GenericInput, GenericTextarea, GenericDateField],
  template: `
    <generic-input id="n" label="Name" [formField]="f.name" />
    <generic-input id="r" label="Code" [formField]="f.code" />
    <generic-textarea id="t" label="Notes" [formField]="f.notes" />
    <generic-date-field id="d" label="Date" [formField]="f.date" />
  `,
})
class Host {
  readonly model = signal({ name: '', code: '', notes: 'fixed', date: '' });
  readonly locked = signal(true);
  readonly f = form(this.model, path => {
    validate(path.name, ctx =>
      ctx.value() ? undefined : { kind: 'name', message: 'Name is required' },
    );
    required(path.code);
    readonly(path.notes, () => this.locked());
    validate(path.date, ctx =>
      ctx.value() ? undefined : { kind: 'date', message: 'Pick a date' },
    );
  });
}

describe('Signal Forms: field state in controls', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const q = <T extends Element>(selector: string) => el.querySelector(selector) as T | null;
    const blur = (selector: string) => {
      q(selector)?.dispatchEvent(new Event('blur'));
      fixture.detectChanges();
    };
    return { fixture, host: fixture.componentInstance, q, blur };
  }

  it('keeps the field message hidden until the field is touched', () => {
    const { q } = setup();
    expect(q('#n .tpi-err')).toBeNull();
    expect(q('#n input')?.getAttribute('aria-invalid')).toBeNull();
  });

  it('shows the first error message and marks the control invalid once touched', () => {
    const { q, blur } = setup();
    blur('#n input');
    expect(q('#n .tpi-err')?.textContent).toContain('Name is required');
    expect(q('#n input')?.getAttribute('aria-invalid')).toBe('true');
    expect(q('#n input')?.getAttribute('aria-describedby')).toContain(
      q('#n .tpi-err')?.id as string,
    );
  });

  it('marks a touched invalid field as invalid even when its error has no message', () => {
    const { q, blur } = setup();
    blur('#r input');
    expect(q('#r input')?.getAttribute('aria-invalid')).toBe('true');
    expect(q('#r .tpi-err')).toBeNull();
  });

  it('clears the invalid state when the field becomes valid', () => {
    const { fixture, host, q, blur } = setup();
    blur('#n input');
    host.f.name().value.set('Ada');
    fixture.detectChanges();
    expect(q('#n .tpi-err')).toBeNull();
    expect(q('#n input')?.getAttribute('aria-invalid')).toBeNull();
  });

  it('shows errors on every control after touchAll-style marking', () => {
    const { fixture, host, q } = setup();
    host.f.name().markAsTouched();
    host.f.date().markAsTouched();
    fixture.detectChanges();
    expect(q('#n .tpi-err')?.textContent).toContain('Name is required');
    expect(q('#d .tpi-err')?.textContent).toContain('Pick a date');
    expect(q('#d input')?.getAttribute('aria-invalid')).toBe('true');
  });

  it('makes the controls read-only from a readonly rule', () => {
    const { fixture, host, q } = setup();
    expect(q<HTMLTextAreaElement>('#t textarea')?.readOnly).toBe(true);
    host.locked.set(false);
    fixture.detectChanges();
    expect(q<HTMLTextAreaElement>('#t textarea')?.readOnly).toBe(false);
  });

  it('does not read the field state when used without a form', () => {
    const fixture = TestBed.createComponent(GenericInput);
    fixture.componentRef.setInput('errors', [{ message: 'Hidden' }]);
    fixture.componentRef.setInput('invalid', true);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tpi-err')).toBeNull();
    expect(el.querySelector('input')?.readOnly).toBe(false);
  });

  it('lets an explicit error input win over the field message', () => {
    const fixture = TestBed.createComponent(GenericInput);
    fixture.componentRef.setInput('error', 'Mine');
    fixture.componentRef.setInput('errors', [{ message: 'Theirs' }]);
    fixture.componentRef.setInput('touched', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.tpi-err')?.textContent).toContain(
      'Mine',
    );
  });
});

describe('Signal Forms: state inputs on every control with an error display', () => {
  const cases: { name: string; type: Type<unknown>; inputs?: Record<string, unknown> }[] = [
    { name: 'input', type: GenericInput },
    { name: 'textarea', type: GenericTextarea },
    { name: 'select', type: GenericSelect },
    { name: 'checkbox', type: GenericCheckbox },
    { name: 'date-field', type: GenericDateField },
    { name: 'time-field', type: GenericTimeField },
    { name: 'date-time-field', type: GenericDateTimeField },
    { name: 'color-field', type: GenericColorField },
    { name: 'otp-input', type: GenericOtpInput },
    { name: 'tag-input', type: GenericTagInput, inputs: { label: 'Tags' } },
    { name: 'markdown-editor', type: GenericMarkdownEditor, inputs: { label: 'Body' } },
    {
      name: 'radio-group',
      type: GenericRadioGroup,
      inputs: { name: 'g', options: [{ value: 'a', label: 'A' }] },
    },
  ];

  for (const { name, type, inputs = {} } of cases) {
    describe(name, () => {
      function render(extra: Record<string, unknown>) {
        const fixture = TestBed.createComponent(type);
        for (const [key, value] of Object.entries({ ...inputs, ...extra })) {
          fixture.componentRef.setInput(key, value);
        }
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
      }

      it('shows the field message and is invalid once touched', () => {
        const el = render({ errors: [{ message: 'Bad value' }], invalid: true, touched: true });
        expect(el.textContent).toContain('Bad value');
        expect(el.querySelector('[aria-invalid="true"], .is-invalid, .is-error')).not.toBeNull();
      });

      it('shows nothing from the field before it is touched', () => {
        const el = render({ errors: [{ message: 'Bad value' }], invalid: true });
        expect(el.textContent).not.toContain('Bad value');
        expect(el.querySelector('[aria-invalid="true"]')).toBeNull();
      });
    });
  }

  it('computes the message and invalid state from the field', () => {
    expect(fieldErrorMessage('', [{ message: 'A' }], false)).toBe('');
    expect(fieldErrorMessage('', [{}, { message: 'B' }], true)).toBe('B');
    expect(fieldErrorMessage('Own', [{ message: 'A' }], true)).toBe('Own');
    expect(fieldInvalid('', [], true, true)).toBe(true);
    expect(fieldInvalid('', [{}], false, true)).toBe(true);
    expect(fieldInvalid('', [{}], true, false)).toBe(false);
    expect(fieldInvalid('Own', [], false, false)).toBe(true);
  });
});
