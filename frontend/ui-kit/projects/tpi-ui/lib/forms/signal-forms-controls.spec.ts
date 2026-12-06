import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { disabled, form, FormField, required } from '@angular/forms/signals';
import { describe, expect, it } from 'vitest';
import { GenericDateTimeField } from '../date-time-field/date-time-field';
import { GenericRadioGroup } from '../radio-group/radio-group';
import { GenericTimeField } from '../time-field/time-field';
import { focusLeft } from './field-state';

@Component({
  imports: [FormField, GenericTimeField, GenericDateTimeField, GenericRadioGroup],
  template: `
    <generic-time-field id="tm" label="Time" [formField]="f.time" />
    <generic-date-time-field id="dt" label="Start" [formField]="f.start" />
    <generic-radio-group
      id="rg"
      label="Plan"
      [options]="[
        { value: 'free', label: 'Free' },
        { value: 'pro', label: 'Pro' },
      ]"
      [formField]="f.plan"
    />
  `,
})
class DateHost {
  readonly model = signal({ time: '09:30', start: '2026-03-04T10:00', plan: 'free' });
  readonly locked = signal(false);
  readonly f = form(this.model, path => {
    required(path.time);
    disabled(path.plan, () => this.locked());
  });
}

function blur(target: Element): void {
  target.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: null }));
}

describe('Signal Forms: time, date-time and radio controls', () => {
  function setup() {
    const fixture = TestBed.createComponent(DateHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const q = <T extends Element>(selector: string) => el.querySelector(selector) as T;
    return { fixture, host: fixture.componentInstance, q };
  }

  it('writes the form value into the time field and back', () => {
    const { fixture, host, q } = setup();
    const [hour, minute] = Array.from(
      (q('#tm') as HTMLElement).querySelectorAll('select'),
    ) as HTMLSelectElement[];
    expect(hour.value).toBe('09');
    expect(minute.value).toBe('30');
    hour.value = '11';
    hour.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(host.model().time).toBe('11:30');
  });

  it('passes the required rule to the time field', () => {
    const { q } = setup();
    expect((q('#tm select') as HTMLSelectElement).required).toBe(true);
  });

  it('writes the form value into the date-time field and back', () => {
    const { fixture, host, q } = setup();
    const date = q<HTMLInputElement>('#dt input[type="date"]');
    expect(date.value).toBe('2026-03-04');
    date.value = '2026-04-05';
    date.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(host.model().start).toBe('2026-04-05T10:00');
  });

  it('writes the form value into the radio group and back', () => {
    const { fixture, host, q } = setup();
    const radios = Array.from(
      (q('#rg') as HTMLElement).querySelectorAll('input[type="radio"]'),
    ) as HTMLInputElement[];
    expect(radios[0].checked).toBe(true);
    radios[1].checked = true;
    radios[1].dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(host.model().plan).toBe('pro');
  });

  it('disables the radio group options from a form rule', () => {
    const { fixture, host, q } = setup();
    host.locked.set(true);
    fixture.detectChanges();
    expect(host.f.plan().disabled()).toBe(true);
    expect(q<HTMLInputElement>('#rg input[type="radio"]').disabled).toBe(true);
  });

  it('marks each field as touched once focus leaves the whole control', () => {
    const { fixture, host, q } = setup();
    const [hour, minute] = Array.from(
      (q('#tm') as HTMLElement).querySelectorAll('select'),
    ) as HTMLSelectElement[];
    // Moving between the parts of one control is not leaving it.
    hour.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: minute }));
    fixture.detectChanges();
    expect(host.f.time().touched()).toBe(false);
    blur(minute);
    blur(q('#dt input[type="date"]'));
    blur(q('#rg input[type="radio"]'));
    fixture.detectChanges();
    expect(host.f.time().touched()).toBe(true);
    expect(host.f.start().touched()).toBe(true);
    expect(host.f.plan().touched()).toBe(true);
  });

  it('keeps focusLeft true when nothing receives focus', () => {
    const el = document.createElement('div');
    let result: boolean | null = null;
    el.addEventListener('focusout', event => (result = focusLeft(event as FocusEvent)));
    el.dispatchEvent(new FocusEvent('focusout'));
    expect(result).toBe(true);
  });
});
