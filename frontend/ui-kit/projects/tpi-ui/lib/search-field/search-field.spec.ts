import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericSearchField } from './search-field';

describe('GenericSearchField', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericSearchField);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const box: HTMLInputElement = fixture.nativeElement.querySelector('input');
    return { fixture, box };
  }

  it('should fall back to the placeholder as accessible name', () => {
    expect(setup().box.getAttribute('aria-label')).toBe('Buscar');
    expect(setup({ label: 'Buscar curso' }).box.getAttribute('aria-label')).toBe('Buscar curso');
  });

  describe('showLabel', () => {
    it('should keep the label out of the DOM by default', () => {
      const { fixture, box } = setup({ label: 'Buscar curso' });
      expect(fixture.nativeElement.querySelector('label')).toBeNull();
      expect(box.getAttribute('aria-label')).toBe('Buscar curso');
    });

    it('should render a visible label bound to the input', () => {
      const { fixture, box } = setup({ label: 'Buscar curso', showLabel: true });
      const label: HTMLLabelElement = fixture.nativeElement.querySelector('label');
      expect(label.textContent?.trim()).toBe('Buscar curso');
      expect(label.htmlFor).toBe(box.id);
      expect(box.labels).toHaveLength(1);
    });

    it('should name the input through the label, not a duplicate aria-label', () => {
      const { box } = setup({ label: 'Buscar curso', showLabel: true });
      expect(box.hasAttribute('aria-label')).toBe(false);
    });

    it('should fall back to the aria-label when there is no label text to show', () => {
      const { fixture, box } = setup({ showLabel: true });
      expect(fixture.nativeElement.querySelector('label')).toBeNull();
      expect(box.getAttribute('aria-label')).toBe('Buscar');
    });

    it('should give each field its own input id', () => {
      const first = setup({ label: 'A', showLabel: true }).box;
      const second = setup({ label: 'B', showLabel: true }).box;
      expect(first.id).not.toBe(second.id);
    });
  });

  it('should push typed text into the value model', () => {
    const { fixture, box } = setup();
    box.value = 'angular';
    box.dispatchEvent(new Event('input'));
    expect(fixture.componentInstance.value()).toBe('angular');
  });

  it('should show the clear button only when there is a value', () => {
    expect(setup().fixture.nativeElement.querySelector('.tpi-search-clear')).toBeNull();
    const withValue = setup({ value: 'angular' });
    expect(withValue.fixture.nativeElement.querySelector('.tpi-search-clear')).toBeTruthy();
  });

  it('should empty the value when the clear button is pressed', () => {
    const { fixture } = setup({ value: 'angular' });
    fixture.nativeElement.querySelector('.tpi-search-clear').click();
    expect(fixture.componentInstance.value()).toBe('');
  });

  it('should disable the field and the clear button', () => {
    const { fixture, box } = setup({ value: 'x', disabled: true });
    expect(box.disabled).toBe(true);
    expect(
      (fixture.nativeElement.querySelector('.tpi-search-clear') as HTMLButtonElement).disabled,
    ).toBe(true);
  });

  it('should show the shortcut hint only while empty', () => {
    expect(
      setup({ shortcut: '⌘K' }).fixture.nativeElement.querySelector('.tpi-search-kbd'),
    ).toBeTruthy();
    const filled = setup({ shortcut: '⌘K', value: 'x' });
    expect(filled.fixture.nativeElement.querySelector('.tpi-search-kbd')).toBeNull();
  });
});
