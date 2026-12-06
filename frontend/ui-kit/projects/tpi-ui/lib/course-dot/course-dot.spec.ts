import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCourseDot } from './course-dot';

describe('GenericCourseDot', () => {
  it('maps a named course colour to its CSS custom property and renders the name', () => {
    const fixture = TestBed.createComponent(GenericCourseDot);
    fixture.componentRef.setInput('name', 'Base de Datos I');
    fixture.componentRef.setInput('color', 'petroleo');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const dot = el.querySelector('.cd-dot') as HTMLElement;
    expect(dot.getAttribute('aria-hidden')).toBe('true');
    expect(dot.style.background).toBe('var(--course-petroleo)');
    expect(el.querySelector('.cd-name')?.textContent?.trim()).toBe('Base de Datos I');
  });
});
