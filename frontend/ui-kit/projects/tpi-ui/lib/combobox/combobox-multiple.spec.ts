import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCombobox, GenericComboboxOption } from './combobox';

const OPTIONS: GenericComboboxOption[] = [
  { value: 'a', label: 'Alpha' },
  { value: 'b', label: 'Beta' },
  { value: 'c', label: 'Gamma' },
];

describe('GenericCombobox multiple and async', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCombobox);
    fixture.componentRef.setInput('label', 'Tags:');
    fixture.componentRef.setInput('multiple', true);
    fixture.componentRef.setInput('options', OPTIONS);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const trigger = (el.querySelector('button.tpi-combobox-trigger') ??
      el.querySelector('input')) as HTMLElement;
    const options = () => Array.from(el.querySelectorAll<HTMLElement>('[role=option]'));
    return { fixture, el, trigger, options };
  }

  it('keeps the single-mode label when async options no longer hold the value', () => {
    const fixture = TestBed.createComponent(GenericCombobox);
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.componentRef.setInput('filterLocally', false);
    fixture.detectChanges();
    fixture.componentInstance.pick(OPTIONS[1]);
    fixture.componentRef.setInput('options', [{ value: 'z', label: 'Zeta' }]);
    fixture.detectChanges();
    expect(fixture.componentInstance.selectedLabel()).toBe('Beta');
  });

  it('moves focus to the next chip after removing one, and does not repeat the selection', async () => {
    const { fixture, el } = setup({ values: ['a', 'b', 'c'] });
    document.body.appendChild(el);
    expect(el.querySelector('.tpi-combobox-selected-text')?.textContent).toBe('');
    const remove = () => Array.from(el.querySelectorAll<HTMLElement>('.tpi-combobox-chip-remove'));
    remove()[0].focus();
    remove()[0].click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(remove()[0]);
    expect(document.activeElement?.getAttribute('aria-label')).toContain('Beta');
    el.remove();
  });

  it('toggles options, keeps the list open and renders chips', () => {
    const { fixture, el, trigger, options } = setup();
    trigger.click();
    fixture.detectChanges();
    options()[0].click();
    fixture.detectChanges();
    options()[2].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.values()).toEqual(['a', 'c']);
    expect(el.querySelector('[role=listbox]')?.getAttribute('aria-multiselectable')).toBe('true');
    expect(options()[0].getAttribute('aria-selected')).toBe('true');
    expect(el.querySelectorAll('.tpi-combobox-chip').length).toBe(2);
    options()[0].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.values()).toEqual(['c']);
  });

  it('removes a value from its chip button, which has an accessible name', () => {
    const { fixture, el } = setup({ values: ['a', 'b'] });
    const remove = el.querySelectorAll<HTMLButtonElement>('.tpi-combobox-chip-remove');
    expect(remove[1].getAttribute('aria-label')).toBe('Quitar Beta');
    remove[0].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.values()).toEqual(['b']);
  });

  it('keeps single-select behaviour by default', () => {
    const fixture = TestBed.createComponent(GenericCombobox);
    fixture.componentRef.setInput('options', OPTIONS);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('[role=listbox]')?.hasAttribute('aria-multiselectable')).toBe(false);
    (el.querySelectorAll('[role=option]')[1] as HTMLElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('b');
    expect(el.querySelector('.tpi-combobox-chips')).toBeNull();
  });

  it('emits searchChange and skips local filtering when filterLocally is off', () => {
    const { fixture, el, options } = setup({ searchable: true, filterLocally: false });
    const emitted: string[] = [];
    fixture.componentInstance.searchChange.subscribe(text => emitted.push(text));
    const input = el.querySelector('input') as HTMLInputElement;
    input.value = 'zzz';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(emitted).toEqual(['zzz']);
    expect(options().length).toBe(3);
  });

  it('shows a loading row with aria-busy instead of the empty state', () => {
    const { fixture, el, trigger } = setup({ searchable: true, options: [], loading: true });
    trigger.click();
    fixture.detectChanges();
    const input = el.querySelector('input') as HTMLInputElement;
    input.value = 'x';
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(el.querySelector('.tpi-combobox-loading')?.textContent).toContain('Cargando');
    expect(el.querySelector('[role=listbox]')?.getAttribute('aria-busy')).toBe('true');
    expect(el.querySelector('.tpi-combobox-empty')).toBeNull();
  });

  it('remembers the label of a picked option that async results no longer include', () => {
    const { fixture, el, trigger, options } = setup();
    trigger.click();
    fixture.detectChanges();
    options()[1].click();
    fixture.detectChanges();
    fixture.componentRef.setInput('options', [{ value: 'z', label: 'Zeta' }]);
    fixture.detectChanges();
    expect(el.querySelector('.tpi-combobox-chip span')?.textContent).toBe('Beta');
  });
});
