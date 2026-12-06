import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { GenericFormSkeleton } from './form-skeleton';
import { GenericStepsSkeleton } from './steps-skeleton';

@Component({
  imports: [GenericFormSkeleton],
  template: `<generic-form-skeleton label="Cargando formulario" showSteps showActions />`,
})
class BooleanAttrsHost {}

describe('GenericFormSkeleton', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericFormSkeleton);
    fixture.componentRef.setInput('label', 'Cargando desafío');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture;
  }

  it('announces the translated label once inside a single busy status region', () => {
    const el = setup().nativeElement as HTMLElement;
    const regions = el.querySelectorAll('[role="status"]');
    expect(regions.length).toBe(1);
    const status = regions[0];
    expect(status.getAttribute('aria-busy')).toBe('true');
    expect(status.getAttribute('aria-live')).toBe('polite');
    expect(status.getAttribute('aria-atomic')).toBe('true');

    const srLabels = status.querySelectorAll('.tpi-sr-only');
    expect(srLabels.length).toBe(1);
    expect(srLabels[0].textContent?.trim()).toBe('Cargando desafío');
    expect(status.querySelector('.skeleton-body')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('defaults to the form layout without steps or action bar', () => {
    const el = setup().nativeElement as HTMLElement;
    expect(el.querySelector('.skeleton-card')).toBeTruthy();
    expect(el.querySelector('.split-grid')).toBeNull();
    expect(el.querySelector('.editor-workspace')).toBeNull();
    expect(el.querySelector('.source-grid')).toBeNull();
    expect(el.querySelector('generic-steps-skeleton')).toBeNull();
    expect(el.querySelector('.actions-bar')).toBeNull();
  });

  it.each([
    ['split', '.split-grid'],
    ['editor', '.editor-workspace'],
    ['source', '.source-grid'],
    ['form', '.chip-row'],
  ] as const)('renders the distinct %s layout structure', (layout, selector) => {
    const el = setup({ layout }).nativeElement as HTMLElement;
    expect(el.querySelector(selector)).toBeTruthy();
  });

  it('shows inline steps and footer actions when enabled, supporting bare boolean attributes', () => {
    const fixture = TestBed.createComponent(BooleanAttrsHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('generic-steps-skeleton .step-item').length).toBe(3);
    expect(el.querySelector('.actions-bar')).toBeTruthy();
  });

  it('forwards the steps count to the inline GenericStepsSkeleton', () => {
    const el = setup({ showSteps: true, steps: 5 }).nativeElement as HTMLElement;
    expect(el.querySelectorAll('generic-steps-skeleton .step-item').length).toBe(5);
    expect(el.querySelectorAll('generic-steps-skeleton .step-line').length).toBe(4);
  });

  it('respects prefers-reduced-motion in stylesheets', () => {
    const formCss = readFileSync(
      'projects/tpi-ui/lib/form-skeleton/form-skeleton.css',
      'utf8',
    ) as string;
    const stepsCss = readFileSync(
      'projects/tpi-ui/lib/form-skeleton/steps-skeleton.css',
      'utf8',
    ) as string;
    expect(formCss).toContain('@media (prefers-reduced-motion: reduce)');
    expect(stepsCss).toContain('@media (prefers-reduced-motion: reduce)');
  });
});

describe('GenericStepsSkeleton', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericStepsSkeleton);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture;
  }

  it('stays hidden from assistive technology and renders 3 steps by default', () => {
    const el = setup().nativeElement as HTMLElement;
    expect(el.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelectorAll('.step-item').length).toBe(3);
    expect(el.querySelectorAll('.step-line').length).toBe(2);
  });

  it('renders custom counts and clamps values below 1', () => {
    expect(setup({ count: 4 }).nativeElement.querySelectorAll('.step-item').length).toBe(4);
    expect(setup({ count: 0 }).nativeElement.querySelectorAll('.step-item').length).toBe(1);
    expect(setup({ count: -3 }).nativeElement.querySelectorAll('.step-line').length).toBe(0);
  });
});
