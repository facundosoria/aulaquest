import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { errorOf, focusFirstInvalid } from './index';

@Component({
  template: `
    <input id="ok-field" />
    <input id="first-invalid" aria-invalid="true" />
    <input id="second-invalid" aria-invalid="true" />
  `,
})
class FormTestHostComponent {}

function field(
  touched: boolean,
  kinds: string[],
): { touched: () => boolean; errors: () => { kind: string }[] } {
  return {
    touched: (): boolean => touched,
    errors: (): { kind: string }[] => kinds.map(kind => ({ kind })),
  };
}

const translate = (key: string): string => `t:${key}`;

describe('errorOf', () => {
  it('shows nothing before the field is touched', () => {
    expect(errorOf(field(false, ['required']), 'form.errors.email', translate)).toBe('');
  });

  it('translates the first error once the field is touched', () => {
    expect(errorOf(field(true, ['required', 'email']), 'form.errors.email', translate)).toBe(
      't:form.errors.email.required',
    );
  });

  it('shows nothing when a touched field has no errors', () => {
    expect(errorOf(field(true, []), 'form.errors.email', translate)).toBe('');
  });
});

describe('focusFirstInvalid', () => {
  it('moves focus in afterNextRender when an Injector instance is passed', () => {
    TestBed.configureTestingModule({ imports: [FormTestHostComponent] });
    const fixture = TestBed.createComponent(FormTestHostComponent);
    const root = fixture.nativeElement as HTMLElement;
    document.body.appendChild(root);

    focusFirstInvalid(root, fixture.componentRef.injector);
    fixture.detectChanges();

    expect(document.activeElement?.id).toBe('first-invalid');
    root.remove();
  });

  it('moves focus in afterNextRender when options with injector are passed', () => {
    TestBed.configureTestingModule({ imports: [FormTestHostComponent] });
    const fixture = TestBed.createComponent(FormTestHostComponent);
    const root = fixture.nativeElement as HTMLElement;
    document.body.appendChild(root);

    focusFirstInvalid(root, { injector: fixture.componentRef.injector });
    fixture.detectChanges();

    expect(document.activeElement?.id).toBe('first-invalid');
    root.remove();
  });

  it('focuses the first aria-invalid element via fallback when called without injector', () => {
    const host = document.createElement('div');
    host.innerHTML = `
      <input id="ok" />
      <input id="first" aria-invalid="true" />
      <input id="second" aria-invalid="true" />`;
    document.body.appendChild(host);

    vi.useFakeTimers({ toFake: ['requestAnimationFrame', 'cancelAnimationFrame'] });
    try {
      focusFirstInvalid(host);
      vi.advanceTimersToNextFrame();
    } finally {
      vi.useRealTimers();
    }

    expect(document.activeElement?.id).toBe('first');
    host.remove();
  });

  it('does nothing when no field is invalid', () => {
    const host = document.createElement('div');
    host.innerHTML = '<input id="ok" />';
    document.body.appendChild(host);

    const previousActive = document.activeElement;
    vi.useFakeTimers({ toFake: ['requestAnimationFrame', 'cancelAnimationFrame'] });
    try {
      focusFirstInvalid(host);
      vi.advanceTimersToNextFrame();
    } finally {
      vi.useRealTimers();
    }

    expect(document.activeElement).toBe(previousActive);
    host.remove();
  });
});
