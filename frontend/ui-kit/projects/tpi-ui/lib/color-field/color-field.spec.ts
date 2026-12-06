import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericColorField } from './color-field';

describe('GenericColorField', () => {
  it('renders the swatch and the hex, and reflects the value', () => {
    const fixture = TestBed.createComponent(GenericColorField);
    fixture.componentRef.setInput('label', 'Color');
    fixture.componentRef.setInput('value', '#22c55e');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const swatch = host.querySelector('input.swatch') as HTMLInputElement;
    const hex = host.querySelector('input.tpi-control') as HTMLInputElement;
    expect(swatch.value).toBe('#22c55e');
    expect(hex.value).toBe('#22c55e');
    expect(hex.labels).toHaveLength(1);
  });

  it('updates the model from the swatch and from the text', () => {
    const fixture = TestBed.createComponent(GenericColorField);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const swatch = host.querySelector('input.swatch') as HTMLInputElement;
    swatch.value = '#ff0000';
    swatch.dispatchEvent(new Event('input'));
    expect(fixture.componentInstance.value()).toBe('#ff0000');

    const hex = host.querySelector('input.tpi-control') as HTMLInputElement;
    hex.value = '#00ff00';
    hex.dispatchEvent(new Event('input'));
    expect(fixture.componentInstance.value()).toBe('#00ff00');
  });

  it('falls back to black on the swatch when the value is malformed', () => {
    const fixture = TestBed.createComponent(GenericColorField);
    fixture.componentRef.setInput('value', 'not-a-color');
    fixture.detectChanges();
    const swatch = fixture.nativeElement.querySelector('input.swatch') as HTMLInputElement;
    expect(swatch.value).toBe('#000000');
  });

  it('uses an English default swatch name and marks the hex invalid on error', () => {
    const fixture = TestBed.createComponent(GenericColorField);
    fixture.componentRef.setInput('error', 'Color inválido');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const swatch = host.querySelector('input.swatch') as HTMLInputElement;
    const hex = host.querySelector('input.tpi-control') as HTMLInputElement;
    expect(swatch.getAttribute('aria-label')).toBe('Choose color');
    expect(hex.getAttribute('aria-invalid')).toBe('true');
  });

  it('accepts a localized swatch name from the consumer', () => {
    const fixture = TestBed.createComponent(GenericColorField);
    fixture.componentRef.setInput('swatchLabel', 'Elegir color');
    fixture.detectChanges();
    const swatch = fixture.nativeElement.querySelector('input.swatch') as HTMLInputElement;
    expect(swatch.getAttribute('aria-label')).toBe('Elegir color');
  });

  it('links the hex control to its error and hint, and disables both controls', () => {
    const fixture = TestBed.createComponent(GenericColorField);
    fixture.componentRef.setInput('label', 'Color');
    fixture.componentRef.setInput('error', 'Invalid color');
    fixture.componentRef.setInput('hint', 'Use #rrggbb');
    fixture.componentRef.setInput('required', true);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const swatch = host.querySelector('input.swatch') as HTMLInputElement;
    const hex = host.querySelector('input.tpi-control') as HTMLInputElement;
    expect(swatch.disabled).toBe(true);
    expect(hex.disabled).toBe(true);
    expect(hex.required).toBe(true);
    expect(hex.labels?.[0].textContent?.trim()).toBe('Color');
    expect(
      (hex.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .map(id => host.querySelector(`#${id}`)?.textContent),
    ).toEqual(['Invalid color', 'Use #rrggbb']);
  });
});
