import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCellName } from './cell-name';

describe('GenericCellName', () => {
  function render(inputs: Record<string, unknown>): HTMLElement {
    const fixture = TestBed.createComponent(GenericCellName);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('should render the name and the sub line', () => {
    const el = render({ name: 'Ada Lovelace', sub: 'usuario16@example.com' });
    expect(el.querySelector('.name')?.textContent).toBe('Ada Lovelace');
    expect(el.querySelector('.sub')?.textContent).toBe('usuario16@example.com');
  });

  it('should omit the sub line when it is empty', () => {
    expect(render({ name: 'Ada Lovelace' }).querySelector('.sub')).toBeNull();
  });
});
