import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCallout } from './callout';

describe('GenericCallout', () => {
  function render(inputs: Record<string, unknown>): HTMLElement {
    const fixture = TestBed.createComponent(GenericCallout);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('.tpi-alert') as HTMLElement;
  }

  it('should be an alert for the danger tone', () => {
    expect(render({ tone: 'danger' }).getAttribute('role')).toBe('alert');
  });

  it('should be a status for the other tones', () => {
    expect(render({ tone: 'info' }).getAttribute('role')).toBe('status');
  });

  it('should drop its live role when live is false', () => {
    expect(render({ tone: 'danger', live: false }).hasAttribute('role')).toBe(false);
  });

  it('preserves title and live-region control in compact density', () => {
    const el = render({ tone: 'warning', title: 'Notice', density: 'compact', live: false });
    expect(el.classList).toContain('tpi-alert-compact');
    expect(el.textContent).toContain('Notice');
    expect(el.hasAttribute('role')).toBe(false);
  });

  it.each([2, 3, 4, 5, 6] as const)('renders titleLevel %s as a heading', level => {
    const el = render({ title: 'Notice', titleLevel: level, live: false });
    expect(el.querySelector(`h${level}.tpi-alert-title`)?.textContent).toBe('Notice');
  });

  it('keeps the title as plain text when titleLevel is omitted', () => {
    const el = render({ title: 'Notice', live: false });
    expect(el.querySelector('.tpi-alert-title')?.tagName).toBe('DIV');
  });
});
