import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericText } from './text';

describe('GenericText', () => {
  it('projects content and exposes typography state', () => {
    const fixture = TestBed.createComponent(GenericText);
    fixture.componentRef.setInput('size', 'lg');
    fixture.componentRef.setInput('muted', true);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('p')?.textContent).toBe('');
    expect(fixture.nativeElement.querySelector('p')?.dataset.size).toBe('lg');
    expect(fixture.nativeElement.querySelector('p')?.dataset.muted).toBe('');
  });
});
