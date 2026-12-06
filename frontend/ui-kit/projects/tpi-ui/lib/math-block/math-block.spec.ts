import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericMathBlock } from './math-block';

describe('GenericMathBlock', () => {
  it('renders the expression inline or as a block', () => {
    const fixture = TestBed.createComponent(GenericMathBlock);
    fixture.componentRef.setInput('expression', 'x + y');
    fixture.componentRef.setInput('display', 'inline');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-inline]')?.textContent).toBe('x + y');
    expect(fixture.nativeElement.querySelector('div')).toBeNull();
  });
});
