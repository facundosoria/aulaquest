import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericStatusLabel } from './status-label';

describe('GenericStatusLabel', () => {
  it('keeps status and explanation readable without depending on color or live announcements', () => {
    const fixture = TestBed.createComponent(GenericStatusLabel);
    fixture.componentRef.setInput('label', 'Cancelled');
    fixture.componentRef.setInput('detail', 'The balance was restored');
    fixture.componentRef.setInput('tone', 'danger');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.textContent).toContain('Cancelled');
    expect(el.textContent).toContain('The balance was restored');
    expect(el.querySelector('generic-status-icon')?.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelector('[role="alert"], [role="status"]')).toBeNull();
  });

  it('renders a neutral idle status with a distinct decorative glyph', () => {
    const fixture = TestBed.createComponent(GenericStatusLabel);
    fixture.componentRef.setInput('label', 'Pending');
    fixture.componentRef.setInput('tone', 'neutral');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.tone-neutral')?.textContent).toContain('Pending');
    expect(el.querySelector('generic-status-icon')?.classList.contains('tone-neutral')).toBe(true);
    expect(el.querySelector('generic-status-icon path.glyph')?.getAttribute('d')).toBe('M8 12h8');
    expect(el.querySelector('generic-status-icon')?.getAttribute('aria-hidden')).toBe('true');
  });
});
