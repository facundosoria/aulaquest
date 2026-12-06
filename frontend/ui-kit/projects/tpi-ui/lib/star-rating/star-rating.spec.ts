import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericStarRating } from './star-rating';

describe('GenericStarRating', () => {
  it('exposes slider semantics and commits clicks', () => {
    const fixture = TestBed.createComponent(GenericStarRating);
    fixture.componentRef.setInput('label', 'Course rating');
    fixture.componentRef.setInput('max', 5);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.getAttribute('role')).toBe('slider');
    expect(host.getAttribute('aria-valuemax')).toBe('5');
    host.querySelectorAll('svg')[2].dispatchEvent(new MouseEvent('click', { bubbles: true }));
    expect(fixture.componentInstance.value()).toBe(3);
  });

  it('clamps keyboard changes and removes focusability when read-only', () => {
    const fixture = TestBed.createComponent(GenericStarRating);
    fixture.componentRef.setInput('value', 5);
    fixture.componentRef.setInput('readonly', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.getAttribute('tabindex')).toBeNull();
    host.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
    expect(fixture.componentInstance.value()).toBe(5);
  });
});
