import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericDateTimeField } from './date-time-field';

const setup = (inputs: Record<string, unknown> = {}) => {
  const fixture = TestBed.createComponent(GenericDateTimeField);
  for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
  fixture.detectChanges();
  const root: HTMLElement = fixture.nativeElement;
  const date = root.querySelector('input[type="date"]') as HTMLInputElement;
  const [hour, minute] = Array.from(root.querySelectorAll('select'));
  const type = (value: string, badInput = false) => {
    Object.defineProperty(date, 'validity', {
      value: { badInput },
      configurable: true,
    });
    date.value = value;
    date.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const pick = (select: HTMLSelectElement, value: string) => {
    select.value = value;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  };
  return { fixture, field: fixture.componentInstance, date, hour, minute, type, pick };
};

describe('GenericDateTimeField', () => {
  it('emits the datetime-local format only once date and time are set', () => {
    const { field, hour, minute, type, pick } = setup();
    type('2026-05-20');
    expect(field.value()).toBe('');
    pick(hour, '18');
    pick(minute, '30');
    expect(field.value()).toBe('2026-05-20T18:30');
  });

  it('clear() empties a half-filled field', () => {
    const { fixture, field, date, hour, minute, type } = setup();
    type('2026-03-05');
    field.clear();
    fixture.detectChanges();
    expect([date.value, hour.value, minute.value, field.value()]).toEqual(['', '', '', '']);
  });

  it('clear() resets the native date input DOM value even when the date was half-typed (badInput)', () => {
    const { fixture, field, date, type } = setup();
    type('', true);
    expect(field.partial()).toBe(true);

    const setValue = vi.spyOn(date, 'value', 'set');
    field.clear();
    fixture.detectChanges();

    expect(setValue).toHaveBeenCalledWith('');
    expect(date.value).toBe('');
    expect(field.partial()).toBe(false);
  });

  it('splits an outside value into its date and time', () => {
    const { fixture, field, date } = setup({ value: '2026-04-01T09:15' });
    fixture.detectChanges();
    expect(field.date()).toBe('2026-04-01');
    expect(field.time()).toBe('09:15');
    expect(date.value).toBe('2026-04-01');
  });

  it('limits the calendar with the date part of min and max', () => {
    const { date } = setup({ min: '2026-03-01T00:00', max: '2026-07-31T23:59' });
    expect(date.getAttribute('min')).toBe('2026-03-01');
    expect(date.getAttribute('max')).toBe('2026-07-31');
  });

  it('clears the time selects and emits empty value when the date input is cleared', () => {
    const { fixture, field, date, hour, minute, type } = setup({ value: '2026-05-20T23:38' });
    fixture.detectChanges();
    expect([date.value, hour.value, minute.value]).toEqual(['2026-05-20', '23', '38']);

    type('');

    expect([date.value, hour.value, minute.value]).toEqual(['', '', '']);
    expect([field.date(), field.time(), field.value()]).toEqual(['', '', '']);
    expect(field.partial()).toBe(false);
  });

  it('preserves the time while editing a single date segment (badInput)', () => {
    const { fixture, field, hour, minute, type } = setup({ value: '2026-05-20T23:38' });
    fixture.detectChanges();

    type('', true);

    expect([hour.value, minute.value]).toEqual(['23', '38']);
    expect([field.date(), field.time(), field.value()]).toEqual(['', '23:38', '']);
    expect(field.partial()).toBe(true);

    type('2026-05-21');

    expect(field.value()).toBe('2026-05-21T23:38');
    expect(field.partial()).toBe(false);
  });

  it('preserves the time when clearTimeOnDateClear is false', () => {
    const { fixture, field, date, hour, minute, type } = setup({
      value: '2026-05-20T23:38',
      clearTimeOnDateClear: false,
    });
    fixture.detectChanges();

    type('');

    expect([date.value, hour.value, minute.value]).toEqual(['', '23', '38']);
    expect([field.date(), field.time(), field.value()]).toEqual(['', '23:38', '']);
    expect(field.partial()).toBe(true);

    type('2026-05-21');
    expect(field.value()).toBe('2026-05-21T23:38');
    expect(field.partial()).toBe(false);
  });

  it('reports partial() for any incomplete combination, including minutes-only or badInput date', () => {
    const { field, hour, minute, type, pick } = setup();
    expect(field.partial()).toBe(false);

    type('', true);
    expect(field.value()).toBe('');
    expect(field.partial()).toBe(true);

    type('');
    expect(field.partial()).toBe(false);

    pick(minute, '30');
    expect(field.value()).toBe('');
    expect(field.partial()).toBe(true);

    pick(minute, '');
    expect(field.partial()).toBe(false);

    type('2026-05-20');
    expect(field.partial()).toBe(true);

    pick(hour, '18');
    pick(minute, '30');
    expect(field.partial()).toBe(false);

    pick(hour, '');
    expect(field.partial()).toBe(true);

    type('');
    expect(field.partial()).toBe(false);

    pick(hour, '10');
    expect(field.partial()).toBe(true);
  });
});
