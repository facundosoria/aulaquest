import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { SentCheckComponent } from './sent-check.component';

describe('SentCheckComponent (HU74)', () => {
  it('draws a decorative tick the size it is given, hidden from screen readers', () => {
    const fixture = TestBed.createComponent(SentCheckComponent);
    fixture.componentRef.setInput('size', '5rem');
    fixture.detectChanges();

    const svg = (fixture.nativeElement as HTMLElement).querySelector('svg')!;
    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(svg.style.width).toBe('5rem');
    expect(svg.querySelector('.tick')).not.toBeNull();
    expect(svg.querySelector('.ring')).not.toBeNull();
  });
});
