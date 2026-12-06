import { ComponentFixture, TestBed } from '@angular/core/testing';

import { CodeVerdictComponent } from './code-verdict.component';

describe('CodeVerdictComponent', () => {
  let fixture: ComponentFixture<CodeVerdictComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (verdict: 'bad' | 'good', label = ''): void => {
    fixture = TestBed.createComponent(CodeVerdictComponent);
    fixture.componentRef.setInput('verdict', verdict);
    fixture.componentRef.setInput('label', label);
    fixture.detectChanges();
  };

  it('exposes the verdict as a data attribute', () => {
    render('bad');
    expect(host().getAttribute('data-verdict')).toBe('bad');

    render('good');
    expect(host().getAttribute('data-verdict')).toBe('good');
  });

  it('is a labelled group only when it has a label', () => {
    render('bad', 'Example that does not comply');
    expect(host().getAttribute('role')).toBe('group');
    expect(host().getAttribute('aria-label')).toBe('Example that does not comply');

    render('good');
    expect(host().getAttribute('role')).toBeNull();
    expect(host().getAttribute('aria-label')).toBeNull();
  });
});
