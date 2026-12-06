import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericStatNumber } from './stat-number';

describe('GenericStatNumber', () => {
  it('renders value, unit, size class, and tone', () => {
    const fixture = TestBed.createComponent(GenericStatNumber);
    fixture.componentRef.setInput('value', 2);
    fixture.componentRef.setInput('unit', 'días');
    fixture.componentRef.setInput('size', 'xl');
    fixture.componentRef.setInput('tone', 'accent');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const val = el.querySelector('.sn-value')!;
    expect(val.textContent?.trim()).toBe('2');
    expect(val.classList.contains('t-num-xl')).toBe(true);
    expect(val.getAttribute('data-tone')).toBe('accent');
    expect(el.querySelector('.sn-unit')?.textContent?.trim()).toBe('días');
  });

  it('sets accessible role and label when ariaLabel is provided', () => {
    const fixture = TestBed.createComponent(GenericStatNumber);
    fixture.componentRef.setInput('value', '8 de 12');
    fixture.componentRef.setInput('ariaLabel', 'Presentes 8 de 12');
    fixture.detectChanges();

    const wrap = (fixture.nativeElement as HTMLElement).querySelector('.sn-wrap')!;
    expect(wrap.getAttribute('role')).toBe('img');
    expect(wrap.getAttribute('aria-label')).toBe('Presentes 8 de 12');
  });
});
