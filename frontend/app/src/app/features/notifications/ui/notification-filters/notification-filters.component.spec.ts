import type { DebugElement } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { vi } from 'vitest';

import { GenericCheckbox, GenericInput, GenericSearchField } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import type { NotificationCategorySummary } from '../../data-access/models/notification.model';
import {
  EMPTY_NOTIFICATION_FILTERS,
  type NotificationFilters,
} from '../../data-access/notification-filters';
import { NotificationFiltersComponent, SEARCH_DEBOUNCE_MS } from './notification-filters.component';

const DICTIONARY = {
  'notifications.filters.tabs.GRADES': 'Calificaciones',
  'notifications.filters.tabs.CHALLENGES': 'Desafíos',
  'notifications.filters.tabs.ALERTS': 'Alertas',
  'notifications.filters.tabs.BIENESTAR': 'Bienestar',
  'notifications.filters.tabs.CHAT': 'Mensajes',
  'notifications.filters.tabs.MARKET': 'Mercado',
  'notifications.filters.tabs.COMMUNITY': 'Comunidad',
  'notifications.filters.tabs.SYSTEM': 'Sistema',
  'notifications.filters.unreadShort': 'No leídas',
  'notifications.filters.invalidRange': 'Rango inválido',
};

const CATEGORIES: NotificationCategorySummary[] = [
  { code: 'CHAT', defaultLabel: 'Chat', sortOrder: 30, total: 4, unread: 2 },
  { code: 'CUSTOM', defaultLabel: 'Personalizada', sortOrder: 70, total: 1, unread: 0 },
];

describe('NotificationFiltersComponent', () => {
  let fixture: ComponentFixture<NotificationFiltersComponent>;
  let emitted: NotificationFilters[];

  function create(variant: 'compact' | 'full', filters = EMPTY_NOTIFICATION_FILTERS): void {
    TestBed.configureTestingModule({
      imports: [NotificationFiltersComponent],
      providers: [provideFakeI18n(DICTIONARY)],
    });
    fixture = TestBed.createComponent(NotificationFiltersComponent);
    fixture.componentRef.setInput('variant', variant);
    fixture.componentRef.setInput('filters', filters);
    fixture.componentRef.setInput('categories', CATEGORIES);
    emitted = [];
    fixture.componentInstance.filtersChange.subscribe(value => emitted.push(value));
    fixture.detectChanges();
  }

  function child(type: new (...args: never[]) => unknown, index = 0): DebugElement {
    const match = fixture.debugElement.queryAll(By.directive(type))[index];
    if (!match) {
      throw new Error(`No ${type.name} at index ${index}`);
    }
    return match;
  }

  /** Fires an output the way the template listens to it, whether it is an output or a model. */
  function fire(
    type: new (...args: never[]) => unknown,
    event: string,
    value: unknown,
    index = 0,
  ): void {
    child(type, index).triggerEventHandler(event, value);
  }

  function tabs(): HTMLButtonElement[] {
    const root = fixture.nativeElement as ParentNode;
    return [...root.querySelectorAll<HTMLButtonElement>('.filters-tab')];
  }

  /** The date fields live in the popover panel, which is only rendered once opened. */
  interface DateInternals {
    setFrom(value: string): void;
    setTo(value: string): void;
    fromDraft(): string;
    toDraft(): string;
    invalidRange(): boolean;
  }

  function dates(): DateInternals {
    return fixture.componentInstance as unknown as DateInternals;
  }

  afterEach(() => {
    vi.useRealTimers();
  });

  it('waits for the user to stop typing before searching', () => {
    vi.useFakeTimers();
    create('full');
    fire(GenericSearchField, 'valueChange', 'par');
    fire(GenericSearchField, 'valueChange', 'parcial');
    expect(emitted).toEqual([]);

    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    expect(emitted).toEqual([{ ...EMPTY_NOTIFICATION_FILTERS, q: 'parcial' }]);
  });

  it('clears the search at once', () => {
    vi.useFakeTimers();
    create('full', { ...EMPTY_NOTIFICATION_FILTERS, q: 'parcial' });

    fire(GenericSearchField, 'valueChange', '');

    expect(emitted).toEqual([EMPTY_NOTIFICATION_FILTERS]);
  });

  it('shows the seven category tabs across the row, without Mensajes', () => {
    create('compact');

    expect(tabs().map(tab => tab.textContent?.trim())).toEqual([
      'Calificaciones',
      'Desafíos',
      'Alertas',
      'Bienestar',
      'Mercado',
      'Comunidad',
      'Sistema',
    ]);
    expect((fixture.nativeElement as ParentNode).querySelector('generic-checkbox')).toBeNull();
  });

  it('has no search box or dates in the compact version', () => {
    create('compact');

    expect(fixture.debugElement.query(By.directive(GenericSearchField))).toBeNull();
    expect(fixture.debugElement.query(By.directive(GenericInput))).toBeNull();
  });

  it('picks one category with a tab and goes back to all when pressed again', () => {
    create('compact');
    tabs()[4]?.click();
    fixture.detectChanges();
    tabs()[4]?.click();

    expect(emitted.map(filters => filters.categories)).toEqual([['MARKET'], []]);
  });

  it('marks the tab whose codes are applied', () => {
    create('full', { ...EMPTY_NOTIFICATION_FILTERS, categories: ['MARKET'] });
    expect(tabs()[4]?.classList.contains('is-on')).toBe(true);
    expect(tabs()[4]?.getAttribute('aria-selected')).toBe('true');

    fixture.componentRef.setInput('filters', {
      ...EMPTY_NOTIFICATION_FILTERS,
      categories: ['MARKET', 'CUSTOM'],
    });
    fixture.detectChanges();

    expect(tabs().some(tab => tab.classList.contains('is-on'))).toBe(false);
  });

  it('keeps No leídas beside the mark-all action', () => {
    create('full');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No leídas');
  });

  it('asks to mark every notice as read', () => {
    create('full');
    let calls = 0;
    fixture.componentInstance.markAllRead.subscribe(() => (calls += 1));

    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.filters-mark-all')?.click();

    expect(calls).toBe(1);
  });

  it('disables the mark-all action when there is nothing unread', () => {
    create('full');
    fixture.componentRef.setInput('markAllDisabled', true);
    fixture.detectChanges();

    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.filters-mark-all button',
    );
    expect(button?.disabled).toBe(true);
  });

  it('toggles unread-only', () => {
    create('full');

    fire(GenericCheckbox, 'checkedChange', true);

    expect(emitted).toEqual([{ ...EMPTY_NOTIFICATION_FILTERS, unreadOnly: true }]);
  });

  it('sends the date range and does not send an inverted one', () => {
    create('full', { ...EMPTY_NOTIFICATION_FILTERS, to: '2026-10-10' });

    dates().setFrom('2026-10-01');
    dates().setFrom('2026-10-20');

    expect(emitted).toEqual([
      { ...EMPTY_NOTIFICATION_FILTERS, from: '2026-10-01', to: '2026-10-10' },
    ]);
  });

  it('explains an inverted range', () => {
    create('full', { ...EMPTY_NOTIFICATION_FILTERS, from: '2026-10-20', to: '2026-10-10' });

    expect(dates().invalidRange()).toBe(true);
  });

  it('shows invalid range error interactively and emits when corrected without losing draft', () => {
    create('full', { ...EMPTY_NOTIFICATION_FILTERS, to: '2026-10-10' });

    // User enters a 'from' date that is after 'to'
    dates().setFrom('2026-10-20');
    fixture.detectChanges();

    expect(dates().invalidRange()).toBe(true);
    expect(emitted).toEqual([]);

    // User adjusts 'to' to be after 'from'
    dates().setTo('2026-10-25');
    fixture.detectChanges();

    expect(dates().invalidRange()).toBe(false);
    expect(emitted).toEqual([
      { ...EMPTY_NOTIFICATION_FILTERS, from: '2026-10-20', to: '2026-10-25' },
    ]);
  });

  it('opens "Hasta" on today without applying it, and keeps today out of the filters', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 3, 22, 30));
    create('full');

    expect(dates().fromDraft()).toBe('');
    expect(dates().toDraft()).toBe('2026-11-03');
    expect(emitted).toEqual([]);

    // "Desde" alone keeps the whole history up to now: today is not sent as the end.
    dates().setFrom('2026-10-01');
    expect(emitted).toEqual([{ ...EMPTY_NOTIFICATION_FILTERS, from: '2026-10-01', to: null }]);

    // A "Desde" after the "Hasta" on screen is an inverted range, as with any other end.
    dates().setFrom('2026-11-10');
    fixture.detectChanges();
    expect(dates().invalidRange()).toBe(true);
    expect(emitted).toEqual([{ ...EMPTY_NOTIFICATION_FILTERS, from: '2026-10-01', to: null }]);
  });

  it('allows filtering by only "to" date when "from" is empty', () => {
    create('full');

    dates().setTo('2026-10-20');

    expect(emitted).toEqual([{ ...EMPTY_NOTIFICATION_FILTERS, from: null, to: '2026-10-20' }]);
  });

  it('does not offer a clear button', () => {
    create('full', { ...EMPTY_NOTIFICATION_FILTERS, unreadOnly: true });

    expect((fixture.nativeElement as HTMLElement).querySelector('.filters-clear')).toBeNull();
  });
});
