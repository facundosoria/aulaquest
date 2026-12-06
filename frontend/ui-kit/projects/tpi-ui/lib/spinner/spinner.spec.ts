import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSpinner } from './spinner';

describe('GenericSpinner', () => {
  it('renders an accessible status with the configured size and label', () => {
    const fixture = TestBed.createComponent(GenericSpinner);
    fixture.componentRef.setInput('size', 'lg');
    fixture.componentRef.setInput('label', 'Loading results');
    fixture.detectChanges();
    const status = fixture.nativeElement.querySelector('[role="status"]');
    expect(status.getAttribute('aria-label')).toBe('Loading results');
    expect(status.classList.contains('tpi-spinner-lg')).toBe(true);
  });
});
