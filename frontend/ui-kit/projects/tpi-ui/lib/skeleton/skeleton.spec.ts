import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSkeleton } from './skeleton';

describe('GenericSkeleton', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericSkeleton);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture;
  }

  it('should be hidden from assistive technology', () => {
    expect(setup().nativeElement.getAttribute('aria-hidden')).toBe('true');
  });

  it('should render one text line by default', () => {
    expect(setup().nativeElement.querySelectorAll('.tpi-skeleton-text').length).toBe(1);
  });

  it('should render the requested number of lines and shorten the last one', () => {
    const el = setup({ lines: 3 }).nativeElement;
    const lines = el.querySelectorAll('.tpi-skeleton-text');
    expect(lines.length).toBe(3);
    expect(lines[2].classList.contains('short')).toBe(true);
    expect(lines[0].classList.contains('short')).toBe(false);
  });

  it('should clamp a non-positive line count to one', () => {
    expect(setup({ lines: 0 }).nativeElement.querySelectorAll('.tpi-skeleton-text').length).toBe(1);
  });

  it('should render the avatar and card variants', () => {
    expect(
      setup({ variant: 'avatar' }).nativeElement.querySelector('.tpi-skeleton-avatar'),
    ).toBeTruthy();
    expect(
      setup({ variant: 'card' }).nativeElement.querySelector('.tpi-skeleton-card'),
    ).toBeTruthy();
  });
});
