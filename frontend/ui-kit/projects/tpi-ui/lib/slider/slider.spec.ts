import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSlider } from './slider';

describe('GenericSlider', () => {
  it('renders native range semantics and the configured range', () => {
    const fixture = TestBed.createComponent(GenericSlider);
    fixture.componentRef.setInput('label', 'Score');
    fixture.componentRef.setInput('min', 0);
    fixture.componentRef.setInput('max', 100);
    fixture.componentRef.setInput('step', 0.5);
    fixture.componentRef.setInput('tone', 'success');
    fixture.detectChanges();

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.type).toBe('range');
    expect(input.getAttribute('aria-label')).toBe('Score');
    expect(input.min).toBe('0');
    expect(input.max).toBe('100');
    expect(input.step).toBe('0.5');
    expect(fixture.nativeElement.classList.contains('tone-success')).toBe(true);
  });

  it('updates the model and emits valueChange when the thumb moves', () => {
    const fixture = TestBed.createComponent(GenericSlider);
    fixture.componentRef.setInput('label', 'Score');
    fixture.componentRef.setInput('max', 100);
    fixture.detectChanges();
    const values: number[] = [];
    fixture.componentInstance.value.subscribe(value => values.push(value));

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    input.value = '75';
    input.dispatchEvent(new Event('input'));

    expect(values).toEqual([75]);
  });

  it('emits valueChange on programmatic set, and once per user input', () => {
    const fixture = TestBed.createComponent(GenericSlider);
    fixture.componentRef.setInput('label', 'Score');
    fixture.detectChanges();
    const values: number[] = [];
    fixture.componentInstance.value.subscribe(value => values.push(value));

    fixture.componentInstance.value.set(30);
    expect(values).toEqual([30]);

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    input.value = '60';
    input.dispatchEvent(new Event('input'));
    expect(values).toEqual([30, 60]);
    expect(fixture.componentInstance.value()).toBe(60);
  });

  it('clamps the rendered value and supports disabled state', () => {
    const fixture = TestBed.createComponent(GenericSlider);
    fixture.componentRef.setInput('label', 'Score');
    fixture.componentRef.setInput('value', 150);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.value).toBe('100');
    expect(input.disabled).toBe(true);
    expect(fixture.nativeElement.classList.contains('is-disabled')).toBe(true);
  });

  it('renders zones, marks, value text, and the active zone tone', () => {
    const fixture = TestBed.createComponent(GenericSlider);
    fixture.componentRef.setInput('label', 'Score');
    fixture.componentRef.setInput('value', 72);
    fixture.componentRef.setInput('zones', [
      { to: 39, tone: 'danger', label: 'Low' },
      { to: 69, tone: 'warning', label: 'Medium' },
      { to: 100, tone: 'success', label: 'High' },
    ]);
    fixture.componentRef.setInput('marks', [0, 40, 70, 100]);
    fixture.componentRef.setInput('valueText', '72 %, high zone');
    fixture.componentRef.setInput('showValue', true);
    fixture.componentRef.setInput('toneFromZones', true);
    fixture.detectChanges();

    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.getAttribute('aria-valuetext')).toBe('72 %, high zone');
    expect(fixture.nativeElement.querySelector('.slider-value')?.textContent.trim()).toBe(
      '72 %, high zone',
    );
    expect(fixture.nativeElement.querySelectorAll('.slider-zone')).toHaveLength(3);
    expect(fixture.nativeElement.querySelector('.slider-zone-labels')?.textContent).toContain(
      'Low',
    );
    expect(fixture.nativeElement.querySelector('.slider-zone-labels')?.textContent).toContain(
      'High',
    );
    expect(fixture.nativeElement.querySelectorAll('.slider-mark')).toHaveLength(4);
    expect(fixture.nativeElement.classList.contains('tone-success')).toBe(true);
  });

  it('keeps the configured tone when zone tone tracking is disabled', () => {
    const fixture = TestBed.createComponent(GenericSlider);
    fixture.componentRef.setInput('label', 'Score');
    fixture.componentRef.setInput('value', 72);
    fixture.componentRef.setInput('tone', 'neutral');
    fixture.componentRef.setInput('zones', [{ to: 100, tone: 'success' }]);
    fixture.detectChanges();

    expect(fixture.nativeElement.classList.contains('tone-neutral')).toBe(true);
  });
});
