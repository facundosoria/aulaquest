import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { GenericInput } from '../input/input';
import { GenericSelect } from '../select/select';
import { GenericTextarea } from '../textarea/textarea';

@Component({
  imports: [GenericInput, GenericSelect, GenericTextarea],
  template: `
    <generic-input label="Puntaje" [labelInfo]="info()" [disabled]="disabled()" [required]="true" />
    <generic-input label="Oculto" labelHidden labelInfo="Texto" />
    <generic-select label="Nivel" [labelInfo]="info()" [options]="options" />
    <generic-select label="Dificultad" variant="listbox" [labelInfo]="info()" [options]="options" />
    <generic-textarea label="Enunciado" [labelInfo]="info()" />
  `,
})
class Host {
  readonly info = signal('Puntos que suma el desafío.');
  readonly disabled = signal(false);
  readonly options = [{ value: 'a', label: 'A' }];
}

describe('label info', () => {
  afterEach(() => document.querySelectorAll('[role="tooltip"]').forEach(node => node.remove()));

  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const field = (tag: string, index = 0) => el.querySelectorAll(tag)[index] as HTMLElement;
    return { fixture, el, field, host: fixture.componentInstance };
  }

  it('should draw a button after the label, named after the field, outside the label', () => {
    const { field } = setup();
    const button = field('generic-input').querySelector('button.info') as HTMLButtonElement;
    expect(button.getAttribute('aria-label')).toBe('Más información sobre Puntaje');
    expect(button.closest('label')).toBeNull();
    expect(button.type).toBe('button');
    expect(field('generic-input').querySelector('label')?.textContent?.trim()).toBe('Puntaje');
  });

  it('should link the text to the control with aria-describedby', () => {
    const { field } = setup();
    const input = field('generic-input').querySelector('input') as HTMLInputElement;
    const id = input
      .getAttribute('aria-describedby')!
      .split(' ')
      .find(t => t.endsWith('label-info'))!;
    expect(field('generic-input').querySelector(`#${id}`)?.textContent?.trim()).toBe(
      'Puntos que suma el desafío.',
    );
  });

  it('should keep the label pointing at the control', () => {
    const { field } = setup();
    const root = field('generic-input');
    expect(root.querySelector('label')?.getAttribute('for')).toBe(root.querySelector('input')?.id);
  });

  it('should keep the icon usable when the field is disabled', () => {
    const { fixture, field, host } = setup();
    host.disabled.set(true);
    fixture.detectChanges();
    expect(
      (field('generic-input').querySelector('button.info') as HTMLButtonElement).disabled,
    ).toBe(false);
  });

  it('should draw nothing without text, or when the label is hidden', () => {
    const { fixture, field, host } = setup();
    const hidden = field('generic-input', 1);
    expect(hidden.querySelector('button.info')).toBeNull();
    expect(hidden.querySelector('input')?.getAttribute('aria-describedby')).toBeNull();
    host.info.set('');
    fixture.detectChanges();
    expect(field('generic-input').querySelector('button.info')).toBeNull();
    expect(
      field('generic-input').querySelector('input')?.getAttribute('aria-describedby'),
    ).toBeNull();
  });

  it('should work in the native and listbox select and in the textarea', () => {
    const { field } = setup();
    for (const [tag, index, name] of [
      ['generic-select', 0, 'Nivel'],
      ['generic-select', 1, 'Dificultad'],
      ['generic-textarea', 0, 'Enunciado'],
    ] as const) {
      const root = field(tag, index);
      expect(root.querySelector('button.info')?.getAttribute('aria-label')).toBe(
        `Más información sobre ${name}`,
      );
      const control = root.querySelector('select, [role="combobox"], textarea')!;
      expect(control.getAttribute('aria-describedby')).toContain('label-info');
    }
  });

  it('should show the text in a tooltip on focus and close it with Escape', () => {
    const { fixture, field } = setup();
    const button = field('generic-input').querySelector('button.info') as HTMLButtonElement;
    button.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')?.textContent).toContain(
      'Puntos que suma el desafío.',
    );
    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')).toBeNull();
  });

  it('should show the text again on click after Escape, and focus the button', () => {
    const { fixture, field } = setup();
    const button = field('generic-input').querySelector('button.info') as HTMLButtonElement;
    button.focus();
    fixture.detectChanges();
    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')).toBeNull();
    button.click();
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')).not.toBeNull();
    expect(document.activeElement).toBe(button);
  });

  it('should read the label info after the hint in aria-describedby', () => {
    const { field } = setup();
    for (const tag of ['generic-input', 'generic-select', 'generic-textarea']) {
      const ids = field(tag)
        .querySelector('select, [role="combobox"], input, textarea')!
        .getAttribute('aria-describedby')!
        .split(' ');
      const info = ids.findIndex(id => id.endsWith('-label-info'));
      const hint = ids.findIndex(id => id.includes('hint'));
      if (hint >= 0) expect(info).toBeGreaterThan(hint);
      expect(info).toBeGreaterThanOrEqual(0);
    }
  });

  it('should show the text on hover', () => {
    const { fixture, field } = setup();
    const root = field('generic-input');
    root.querySelector('generic-tooltip')!.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(document.querySelector('[role="tooltip"]')?.textContent).toContain('Puntos que suma');
  });

  it('should leave the label untouched when there is no info', () => {
    const { fixture, field, host } = setup();
    host.info.set('');
    fixture.detectChanges();
    for (const tag of ['generic-input', 'generic-select', 'generic-textarea']) {
      const root = field(tag);
      expect(root.querySelector('.tpi-label-row')).toBeNull();
      expect(root.querySelector('label')?.parentElement?.classList).toContain('tpi-field');
    }
  });

  it('should have the field render every id its control points at', () => {
    const { el } = setup();
    for (const control of Array.from(
      el.querySelectorAll('input, select, [role="combobox"], textarea'),
    )) {
      for (const id of (control.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .filter(Boolean)) {
        expect(el.querySelector(`#${id}`), id).not.toBeNull();
      }
    }
  });
});
