import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';
import { GenericPageLoading } from '../../public-api';
import { GenericSpinner } from '../spinner/spinner';

describe('GenericPageLoading', () => {
  it('renders a named page heading and one accessible status with a decorative spinner', () => {
    const fixture = TestBed.createComponent(GenericPageLoading);
    fixture.componentRef.setInput('title', 'Preparing your repository');
    fixture.detectChanges();

    const host: HTMLElement = fixture.nativeElement;
    const status = host.querySelector('[role="status"]');
    expect(status?.getAttribute('role')).toBe('status');
    expect(status?.getAttribute('aria-live')).toBe('polite');
    expect(status?.getAttribute('aria-atomic')).toBe('true');
    expect(host.querySelector('[role="heading"][aria-level="1"]')?.textContent?.trim()).toBe(
      'Preparing your repository',
    );
    const spinner = fixture.debugElement.query(By.directive(GenericSpinner));
    expect(spinner.componentInstance.size()).toBe('lg');
    expect(spinner.nativeElement.getAttribute('aria-hidden')).toBe('true');
    expect(host.querySelector('generic-text')).toBeNull();
  });

  it.each([1, 2, 3] as const)('supports heading level %s', level => {
    const fixture = TestBed.createComponent(GenericPageLoading);
    fixture.componentRef.setInput('title', 'Loading challenges');
    fixture.componentRef.setInput('level', level);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    expect(host.querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe(String(level));
  });

  it('keeps the same live region empty before and after loading', () => {
    const fixture = TestBed.createComponent(GenericPageLoading);
    fixture.componentRef.setInput('title', 'Preparing your repository');
    fixture.componentRef.setInput('loading', false);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    const status = host.querySelector('[role="status"]');
    expect(status?.textContent?.trim()).toBe('');
    expect(host.querySelector('generic-spinner')).toBeNull();

    fixture.componentRef.setInput('loading', true);
    fixture.detectChanges();
    expect(host.querySelector('[role="status"]')).toBe(status);
    expect(status?.textContent).toContain('Preparing your repository');
    const accessibleStatuses = [...host.querySelectorAll('[role="status"]')].filter(
      element => !element.closest('[aria-hidden="true"]'),
    );
    expect(accessibleStatuses).toEqual([status]);

    fixture.componentRef.setInput('loading', false);
    fixture.detectChanges();
    expect(host.querySelector('[role="status"]')).toBe(status);
    expect(status?.textContent?.trim()).toBe('');
    expect(host.querySelector('.page-loading')).toBeNull();
  });

  it('updates translated messages without replacing the spinner or introducing an action', () => {
    const fixture = TestBed.createComponent(GenericPageLoading);
    fixture.componentRef.setInput('title', 'Preparing your repository');
    fixture.componentRef.setInput('description', 'This may take a few seconds.');
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    const spinner = host.querySelector('generic-spinner');
    expect(host.querySelector('generic-text')?.textContent).toContain(
      'This may take a few seconds.',
    );

    fixture.componentRef.setInput('title', 'Estamos preparando tu repositorio');
    fixture.componentRef.setInput('description', 'Esto puede tardar unos segundos.');
    fixture.detectChanges();
    expect(host.textContent).toContain('Estamos preparando tu repositorio');
    expect(host.textContent).toContain('Esto puede tardar unos segundos.');
    expect(host.querySelector('generic-spinner')).toBe(spinner);
    expect(host.querySelector('button, a, [tabindex]')).toBeNull();

    fixture.componentRef.setInput('description', '');
    fixture.detectChanges();
    expect(host.querySelector('generic-text')).toBeNull();
  });
});
