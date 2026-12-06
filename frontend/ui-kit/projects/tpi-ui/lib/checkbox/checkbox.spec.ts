import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCheckbox } from './checkbox';

describe('GenericCheckbox', () => {
  it('renders its accessible label, description and validation state', () => {
    const fixture = TestBed.createComponent(GenericCheckbox);
    fixture.componentRef.setInput('label', 'Remember me');
    fixture.componentRef.setInput('description', 'Keep this device signed in');
    fixture.componentRef.setInput('error', 'Required');
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.closest('label')?.textContent).toContain('Remember me');
    expect(input.closest('label')?.textContent).toContain('Keep this device signed in');
    expect(input.getAttribute('aria-invalid')).toBe('true');
    const error = fixture.nativeElement.querySelector('.tpi-err') as HTMLElement;
    expect(input.getAttribute('aria-describedby')).toBe(error.id);
    expect(input.closest('label')?.textContent).not.toContain('Required');
  });

  it('hides the label visually and keeps it in the accessible name', () => {
    const fixture = TestBed.createComponent(GenericCheckbox);
    fixture.componentRef.setInput('label', 'Question 1');
    fixture.componentRef.setInput('labelHidden', true);
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    const text = fixture.nativeElement.querySelector('.tpi-check-text > span') as HTMLElement;
    expect(text.classList.contains('tpi-sr-only')).toBe(true);
    expect(input.labels?.[0]?.textContent).toContain('Question 1');
  });

  it('updates checked on native change and respects disabled', () => {
    const fixture = TestBed.createComponent(GenericCheckbox);
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    input.checked = true;
    input.dispatchEvent(new Event('change'));
    expect(fixture.componentInstance.checked()).toBe(true);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect(input.disabled).toBe(true);
    input.checked = false;
    input.dispatchEvent(new Event('change'));
    expect(fixture.componentInstance.checked()).toBe(true);
    expect(input.checked).toBe(true);
  });
});
