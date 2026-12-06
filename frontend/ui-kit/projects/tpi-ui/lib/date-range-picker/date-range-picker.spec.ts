import { Component, viewChild } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericDateRangePicker } from './date-range-picker';

@Component({
  imports: [GenericDateRangePicker],
  template: `
    <generic-date-range-picker [(start)]="start" [(end)]="end" min="2026-10-05" max="2026-10-28">
      <button
        presets
        type="button"
        class="preset"
        (click)="picker().setRange('2026-10-10', '2026-10-12')"
      >
        Three days
      </button>
    </generic-date-range-picker>
  `,
})
class Host {
  readonly picker = viewChild.required(GenericDateRangePicker);
  start = '2026-10-01';
  end = '';
}

function setup(start = '') {
  const fixture = TestBed.createComponent(Host);
  fixture.componentInstance.start = start;
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const day = (n: number) =>
    [...el.querySelectorAll<HTMLButtonElement>('button.day')].find(
      b => b.textContent?.trim() === String(n),
    )!;
  return { fixture, el, host: fixture.componentInstance, day };
}

describe('GenericDateRangePicker', () => {
  it('sets start on the first click and end on the second', () => {
    const { fixture, host, day } = setup();
    const done = vi.fn();
    host.picker().rangeSelected.subscribe(done);
    day(12).click();
    fixture.detectChanges();
    expect(host.picker().start()).toBe('2026-10-12');
    expect(host.picker().end()).toBe('');
    day(15).click();
    fixture.detectChanges();
    expect(host.picker().end()).toBe('2026-10-15');
    expect(done).toHaveBeenCalledWith({ start: '2026-10-12', end: '2026-10-15' });
  });

  it('orders the range when the second click is earlier', () => {
    const { fixture, host, day } = setup('2026-10-20');
    day(10).click();
    fixture.detectChanges();
    expect(host.picker().start()).toBe('2026-10-10');
    expect(host.picker().end()).toBe('2026-10-20');
  });

  it('starts a new range on a third click', () => {
    const { fixture, host, day } = setup();
    day(12).click();
    fixture.detectChanges();
    day(14).click();
    fixture.detectChanges();
    expect(host.picker().end()).toBe('2026-10-14');
    day(20).click();
    fixture.detectChanges();
    expect(host.picker().start()).toBe('2026-10-20');
    expect(host.picker().end()).toBe('');
  });

  it('marks start, end and in-between days without relying on colour', () => {
    const { fixture, host, day } = setup('2026-10-10');
    host.picker().setRange('2026-10-10', '2026-10-12');
    fixture.detectChanges();
    expect(day(10).classList.contains('is-start')).toBe(true);
    expect(day(11).classList.contains('is-range')).toBe(true);
    expect(day(12).classList.contains('is-end')).toBe(true);
    expect(day(11).closest('td')?.getAttribute('aria-selected')).toBe('true');
  });

  it('disables days outside min and max and ignores picks on them', () => {
    const { fixture, host, day } = setup();
    expect(day(2).disabled).toBe(true);
    expect(day(30).disabled).toBe(true);
    host.picker().pick('2026-10-02');
    fixture.detectChanges();
    expect(host.picker().start()).toBe('');
  });

  it('lets a projected preset set the whole range', () => {
    const { fixture, el, host } = setup();
    el.querySelector<HTMLButtonElement>('.preset')!.click();
    fixture.detectChanges();
    expect(host.picker().start()).toBe('2026-10-10');
    expect(host.picker().end()).toBe('2026-10-12');
    expect(el.querySelector('.summary')?.textContent).toContain('10/10/2026');
  });

  it('clamps preset days to min and max', () => {
    const { host } = setup();
    host.picker().setRange('2026-09-01', '2026-12-01');
    expect(host.picker().start()).toBe('2026-10-05');
    expect(host.picker().end()).toBe('2026-10-28');
  });

  it('moves with the keyboard and keeps the roving tab stop', () => {
    const { fixture, el, day } = setup('2026-10-10');
    const grid = el.querySelector('table') as HTMLElement;
    grid.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(day(11).getAttribute('tabindex')).toBe('0');
    expect(day(10).getAttribute('tabindex')).toBe('-1');
    grid.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(day(18).getAttribute('tabindex')).toBe('0');
  });

  it('clears the range and names the group, grid and nav buttons', () => {
    const { fixture, el, host } = setup('2026-10-10');
    expect(el.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe('Rango de fechas');
    expect(el.querySelector('table')?.getAttribute('aria-labelledby')).toBeTruthy();
    expect(el.querySelector('.nav')?.getAttribute('aria-label')).toBe('Mes anterior');
    el.querySelector<HTMLButtonElement>('.clear')!.click();
    fixture.detectChanges();
    expect(host.picker().start()).toBe('');
    expect(el.querySelector('.summary')?.textContent).toBe('Elegí un rango de fechas');
  });
});

describe('GenericDateRangePicker disabled attribute', () => {
  it('coerces the bare disabled attribute', () => {
    @Component({
      imports: [GenericDateRangePicker],
      template: `<generic-date-range-picker disabled />`,
    })
    class BareDisabled {}
    const fixture = TestBed.createComponent(BareDisabled);
    fixture.detectChanges();
    const picker = fixture.debugElement.children[0].componentInstance as GenericDateRangePicker;
    expect(picker.disabled()).toBe(true);
  });
});
