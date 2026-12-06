import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTimeField } from './time-field';

const setup = (inputs: Record<string, unknown> = {}) => {
  const fixture = TestBed.createComponent(GenericTimeField);
  for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
  fixture.detectChanges();
  const [hour, minute] = Array.from(
    fixture.nativeElement.querySelectorAll('select') as NodeListOf<HTMLSelectElement>,
  );
  const pick = (select: HTMLSelectElement, value: string) => {
    select.value = value;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  };
  return { fixture, field: fixture.componentInstance, hour, minute, pick };
};

describe('GenericTimeField', () => {
  it('offers the 24 hours from 00 to 23, never AM/PM', () => {
    const { hour } = setup();
    const hours = Array.from(hour.options, option => option.value).filter(Boolean);
    expect(hours).toHaveLength(24);
    expect(hours[0]).toBe('00');
    expect(hours.at(-1)).toBe('23');
  });

  it('emits HH:mm, filling the minutes with 00 when the hour comes first', () => {
    const { field, hour, minute, pick } = setup();
    pick(hour, '14');
    expect(field.value()).toBe('14:00');
    pick(minute, '35');
    expect(field.value()).toBe('14:35');
    pick(hour, '');
    expect(field.value()).toBe('');
  });

  it('shows an outside value, even off the minute step', () => {
    const { fixture, field } = setup({ value: '08:07', minuteStep: 15 });
    fixture.detectChanges();
    expect(field.hour()).toBe('08');
    expect(field.minute()).toBe('07');
    expect(field.minutes()).toEqual(['00', '07', '15', '30', '45']);
  });

  it('names the group with the label and each select on its own', () => {
    const { fixture, hour, minute } = setup({ label: 'Hora de inicio', hint: 'Formato 24 h' });
    const group = fixture.nativeElement.querySelector('[role="group"]') as HTMLElement;
    const labelId = group.getAttribute('aria-labelledby')!;
    expect(fixture.nativeElement.querySelector(`#${labelId}`).textContent.trim()).toBe(
      'Hora de inicio',
    );
    expect(group.getAttribute('aria-describedby')).toBeTruthy();
    expect(hour.getAttribute('aria-label')).toBe('Hora');
    expect(minute.getAttribute('aria-label')).toBe('Minutos');
  });

  it('reports hasSelection() when either hour or minute is picked', () => {
    const { field, hour, minute, pick } = setup();
    expect(field.hasSelection()).toBe(false);

    pick(minute, '30');
    expect(field.value()).toBe('');
    expect(field.hasSelection()).toBe(true);

    pick(hour, '10');
    expect(field.value()).toBe('10:30');
    expect(field.hasSelection()).toBe(true);

    field.clear();
    expect(field.hasSelection()).toBe(false);
  });
});
