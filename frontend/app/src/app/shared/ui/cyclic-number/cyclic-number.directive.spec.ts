import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { GenericInput } from '@2026-p4-fe/ui';

import { CyclicNumberDirective } from './cyclic-number.directive';

@Component({
  imports: [GenericInput, CyclicNumberDirective],
  template: `
    <generic-input
      class="hour"
      type="number"
      [stepper]="false"
      label="Hora"
      [appCyclicNumber]="23"
      [value]="hour()"
      (valueChange)="hour.set($event)"
    />
    <generic-input
      class="minute"
      type="number"
      [stepper]="false"
      label="Minutos"
      [appCyclicNumber]="59"
      [cyclicPad]="2"
      [value]="minute()"
      (valueChange)="minute.set($event)"
    />
  `,
})
class HostComponent {
  readonly hour = signal('0');
  readonly minute = signal('00');
}

describe('CyclicNumberDirective', () => {
  async function render(): Promise<{
    host: HostComponent;
    hour: HTMLInputElement;
    minute: HTMLInputElement;
  }> {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;
    return {
      host: fixture.componentInstance,
      hour: element.querySelector<HTMLInputElement>('.hour input')!,
      minute: element.querySelector<HTMLInputElement>('.minute input')!,
    };
  }

  function press(control: HTMLInputElement, key: string): KeyboardEvent {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
    control.dispatchEvent(event);
    return event;
  }

  function type(control: HTMLInputElement, text: string): void {
    control.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    control.value = text;
    control.dispatchEvent(new Event('input', { bubbles: true }));
  }

  it('wraps the hour around: down from 0 is 23 and up from 23 is 0', async () => {
    const { host, hour } = await render();

    press(hour, 'ArrowDown');
    expect(host.hour()).toBe('23');
    press(hour, 'ArrowUp');
    expect(host.hour()).toBe('0');
    press(hour, 'ArrowUp');
    expect(host.hour()).toBe('1');
  });

  it('wraps the minutes with two digits', async () => {
    const { host, minute } = await render();

    press(minute, 'ArrowDown');
    expect(host.minute()).toBe('59');
    press(minute, 'ArrowUp');
    expect(host.minute()).toBe('00');
    press(minute, 'ArrowUp');
    expect(host.minute()).toBe('01');
  });

  it('only lets digits be typed', async () => {
    const { hour } = await render();

    expect(press(hour, '-').defaultPrevented).toBe(true);
    expect(press(hour, 'e').defaultPrevented).toBe(true);
    expect(press(hour, '.').defaultPrevented).toBe(true);
    expect(press(hour, '7').defaultPrevented).toBe(false);
    expect(press(hour, 'Tab').defaultPrevented).toBe(false);
  });

  it('keeps the last digits when typing over a value, and refuses what is out of range', async () => {
    const { host, hour, minute } = await render();

    type(minute, '5');
    expect(host.minute()).toBe('5');
    type(minute, '059');
    expect(host.minute()).toBe('59');
    type(minute, '597');
    expect(host.minute()).toBe('59');

    type(hour, '20');
    type(hour, '97');
    expect(host.hour()).toBe('20');
    expect(hour.value).toBe('20');
  });

  it('brings back the last value when the field is left empty', async () => {
    const { host, hour } = await render();

    type(hour, '8');
    type(hour, '');
    expect(host.hour()).toBe('');
    hour.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));

    expect(host.hour()).toBe('8');
  });

  it('pads the minutes when leaving the field', async () => {
    const { host, minute } = await render();

    type(minute, '7');
    minute.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));

    expect(host.minute()).toBe('07');
  });
});
