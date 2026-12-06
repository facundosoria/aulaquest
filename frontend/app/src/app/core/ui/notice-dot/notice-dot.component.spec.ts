import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { NoticeDotComponent } from './notice-dot.component';

describe('NoticeDotComponent', () => {
  function render(label?: string): HTMLElement {
    const fixture = TestBed.createComponent(NoticeDotComponent);
    if (label !== undefined) fixture.componentRef.setInput('label', label);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('is decorative, hidden from screen readers, when it has no label', () => {
    const dot = render().querySelector('.dot');

    expect(dot?.getAttribute('aria-hidden')).toBe('true');
    expect(dot?.getAttribute('role')).toBeNull();
  });

  it('is announced as an image with its label when it has one', () => {
    const dot = render('Hay novedades').querySelector('.dot');

    expect(dot?.getAttribute('role')).toBe('img');
    expect(dot?.getAttribute('aria-label')).toBe('Hay novedades');
    expect(dot?.getAttribute('aria-hidden')).toBeNull();
  });
});
