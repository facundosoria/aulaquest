import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EMPTY_FILTER_BAR_VALUE, GenericFilterBar } from './filter-bar';

const STATUSES = [
  { value: 'open', label: 'Open' },
  { value: 'closed', label: 'Closed' },
];

describe('GenericFilterBar', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericFilterBar);
    fixture.componentRef.setInput('multiSelects', [
      { key: 'status', label: 'Status', options: STATUSES },
    ]);
    fixture.componentRef.setInput('dateRanges', [{ key: 'created', label: 'Created' }]);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const search = el.querySelector('input[type=search]') as HTMLInputElement | null;
    const type = (text: string) => {
      if (!search) return;
      search.value = text;
      search.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    return { fixture, el, search, type, bar: fixture.componentInstance };
  }

  it('renders a labelled group with search, multi-select and two date fields', () => {
    const { el } = setup();
    expect(el.querySelector('[role=group]')?.getAttribute('aria-label')).toBe(
      'Filtros de la lista',
    );
    expect(el.querySelector('generic-combobox')).not.toBeNull();
    expect(el.querySelectorAll('generic-date-field').length).toBe(2);
  });

  it('debounces the search before updating the value', () => {
    const { fixture, type, bar } = setup({ debounce: 200 });
    type('a');
    type('ab');
    vi.advanceTimersByTime(199);
    expect(bar.value().search).toBe('');
    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    expect(bar.value().search).toBe('ab');
  });

  it('updates the search immediately when debounce is 0', () => {
    const { type, bar } = setup({ debounce: 0 });
    type('x');
    expect(bar.value().search).toBe('x');
  });

  it('writes multi-select values under their key', () => {
    const { fixture, el, bar } = setup();
    (el.querySelector('input[role=combobox]') as HTMLElement).click();
    fixture.detectChanges();
    (el.querySelectorAll('[role=option]')[1] as HTMLElement).click();
    fixture.detectChanges();
    expect(bar.value().filters['status']).toEqual(['closed']);
  });

  it('writes a date range edge under its key', () => {
    const { fixture, el, bar } = setup();
    const fields = el.querySelectorAll<HTMLInputElement>('generic-date-field input.tpi-control');
    fields[0].value = '01/02/2026';
    fields[0].dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
    expect(bar.value().ranges['created']).toEqual({ from: '2026-02-01', to: '' });
  });

  it('shows the clear button only when active and resets everything', () => {
    const { fixture, el, bar } = setup();
    expect(el.querySelector('generic-button')).toBeNull();
    bar.value.set({ ...EMPTY_FILTER_BAR_VALUE, filters: { status: ['open'] } });
    fixture.detectChanges();
    (el.querySelector('generic-button button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(bar.value()).toEqual(EMPTY_FILTER_BAR_VALUE);
    expect(el.querySelector('generic-button')).toBeNull();
  });

  it('follows an external value change in the search field', () => {
    const { fixture, search, bar } = setup();
    bar.value.set({ ...EMPTY_FILTER_BAR_VALUE, search: 'preset' });
    fixture.detectChanges();
    expect(search?.value).toBe('preset');
  });

  it('hides the search field and disables controls when asked', () => {
    const { el } = setup({ showSearch: false, disabled: true });
    expect(el.querySelector('generic-search-field')).toBeNull();
    expect(el.querySelector<HTMLInputElement>('generic-date-field input')?.disabled).toBe(true);
  });
});
