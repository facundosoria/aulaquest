import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { disabled, form, FormField, required } from '@angular/forms/signals';
import { describe, expect, it } from 'vitest';
import { GenericCheckbox } from '../checkbox/checkbox';
import { GenericDateField } from '../date-field/date-field';
import { GenericInput } from '../input/input';
import { GenericSelect } from '../select/select';
import { GenericTextarea } from '../textarea/textarea';

@Component({
  imports: [
    FormField,
    GenericInput,
    GenericSelect,
    GenericCheckbox,
    GenericDateField,
    GenericTextarea,
  ],
  template: `
    <generic-input id="i" label="Name" [formField]="f.name" />
    <generic-select
      id="s"
      label="Role"
      [options]="[
        { value: 'a', label: 'A' },
        { value: 'b', label: 'B' },
      ]"
      [formField]="f.role"
    />
    <generic-checkbox id="c" label="Accept" [formField]="f.accept" />
    <generic-date-field id="d" label="Date" [formField]="f.date" />
    <generic-textarea id="t" label="Notes" [formField]="f.notes" />
  `,
})
class Host {
  readonly model = signal({ name: 'Ada', role: 'a', accept: false, date: '', notes: '' });
  readonly locked = signal(false);
  readonly f = form(this.model, path => {
    required(path.name);
    disabled(path.notes, () => this.locked());
  });
}

describe('Signal Forms support', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const native = <T extends HTMLElement>(selector: string) => el.querySelector(selector) as T;
    return { fixture, el, host: fixture.componentInstance, native };
  }

  it('writes the form value into each control', () => {
    const { native } = setup();
    expect(native<HTMLInputElement>('#i input').value).toBe('Ada');
    expect(native<HTMLSelectElement>('#s select').value).toBe('a');
  });

  it('writes the control value back into the form model', () => {
    const { fixture, host, native } = setup();
    const input = native<HTMLInputElement>('#i input');
    input.value = 'Grace';
    input.dispatchEvent(new Event('input'));
    const select = native<HTMLSelectElement>('#s select');
    select.value = 'b';
    select.dispatchEvent(new Event('change'));
    const checkbox = native<HTMLInputElement>('#c input');
    checkbox.checked = true;
    checkbox.dispatchEvent(new Event('change'));
    const area = native<HTMLTextAreaElement>('#t textarea');
    area.value = 'hello';
    area.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(host.model()).toMatchObject({ name: 'Grace', role: 'b', accept: true, notes: 'hello' });
  });

  it('keeps the date field in sync with the form', () => {
    const { fixture, host, native } = setup();
    host.f.date().value.set('2026-03-04');
    fixture.detectChanges();
    expect(native<HTMLInputElement>('#d input').value).toContain('04');
  });

  it('marks the field as touched when the control loses focus', () => {
    const { fixture, host, native } = setup();
    expect(host.f.name().touched()).toBe(false);
    native<HTMLInputElement>('#i input').dispatchEvent(new Event('blur'));
    fixture.detectChanges();
    expect(host.f.name().touched()).toBe(true);
    native<HTMLSelectElement>('#s select').dispatchEvent(new Event('blur'));
    native<HTMLInputElement>('#c input').dispatchEvent(new Event('blur'));
    native<HTMLTextAreaElement>('#t textarea').dispatchEvent(new Event('blur'));
    native<HTMLInputElement>('#d input').dispatchEvent(new Event('blur'));
    fixture.detectChanges();
    expect(host.f.role().touched()).toBe(true);
    expect(host.f.accept().touched()).toBe(true);
    expect(host.f.notes().touched()).toBe(true);
    expect(host.f.date().touched()).toBe(true);
  });

  it('disables the control from a form rule', () => {
    const { fixture, host, native } = setup();
    host.locked.set(true);
    fixture.detectChanges();
    expect(native<HTMLTextAreaElement>('#t textarea').disabled).toBe(true);
  });

  it('passes the required rule to the control', () => {
    const { native } = setup();
    expect(native<HTMLInputElement>('#i input').required).toBe(true);
  });

  it('treats an undefined min/max on the date field as no limit', () => {
    const fixture = TestBed.createComponent(GenericDateField);
    fixture.componentRef.setInput('min', undefined);
    fixture.componentRef.setInput('max', undefined);
    fixture.componentRef.setInput('value', '2026-03-04');
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('2026-03-04');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[aria-invalid="true"]'),
    ).toBeNull();
  });

  it('still works without a form through value and valueChange', () => {
    const fixture = TestBed.createComponent(GenericInput);
    const emitted: string[] = [];
    fixture.componentInstance.value.subscribe(value => emitted.push(value));
    const touches: unknown[] = [];
    fixture.componentInstance.touch.subscribe(() => touches.push(1));
    fixture.detectChanges();
    const input = (fixture.nativeElement as HTMLElement).querySelector('input') as HTMLInputElement;
    input.value = 'x';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    expect(emitted).toEqual(['x']);
    expect(touches).toHaveLength(1);
  });
});
