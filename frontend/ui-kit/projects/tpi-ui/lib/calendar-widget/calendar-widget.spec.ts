import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCalendarEvent, GenericCalendarWidget } from './calendar-widget';

const EVENTS: readonly GenericCalendarEvent[] = [
  {
    date: new Date(2026, 10, 17),
    type: 'class',
    title: 'Base de Datos I',
    detail: '14:30 · Aula 304',
  },
  {
    date: new Date(2026, 10, 23),
    type: 'close',
    title: 'Consultas con JOIN y subconsultas',
    detail: 'Base de Datos I',
  },
  {
    date: new Date(2026, 10, 23),
    type: 'survey',
    title: 'Encuesta de cursada',
    detail: 'Análisis Matemático I',
  },
  {
    date: new Date(2026, 10, 26),
    type: 'ai',
    title: 'IA corrige TP 3',
    detail: 'Base de Datos I',
  },
];

describe('GenericCalendarWidget', () => {
  it('renders 2x2 month grid with 42 cells, today circle, event dots, and no Ver calendario link', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 21));
    fixture.componentRef.setInput('locale', 'es');
    fixture.componentRef.setInput('events', EVENTS);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.cal-title')?.textContent?.trim()).toBe('Noviembre 2026');
    expect(el.querySelectorAll('.cal-day').length).toBe(42);
    expect(el.querySelector('.cal-day.is-today .cal-dn')?.textContent?.trim()).toBe('21');
    expect(el.querySelectorAll('.cal-dot').length).toBeGreaterThanOrEqual(4);
    expect(el.textContent).not.toContain('Ver calendario');
  });

  it('skips events with unreadable dates instead of pinning them to today', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 21));
    fixture.componentRef.setInput('events', [
      { date: '', type: EVENTS[0].type, title: 'Sin fecha', detail: '' },
      { date: 'no-date', type: EVENTS[0].type, title: 'Fecha rota', detail: '' },
      { date: new Date(Number.NaN), type: EVENTS[0].type, title: 'Fecha NaN', detail: '' },
      { date: '2026-11-31', type: EVENTS[0].type, title: 'Día imposible', detail: '' },
      { date: '2026-13-01', type: EVENTS[0].type, title: 'Mes imposible', detail: '' },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.cal-dot').length).toBe(0);
  });

  it('shows hover/focus tooltip with events and opens upward on bottom rows', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 21));
    fixture.componentRef.setInput('events', EVENTS);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const day23 = Array.from(el.querySelectorAll<HTMLButtonElement>('.cal-day')).find(
      b => !b.classList.contains('is-other') && b.querySelector('.cal-dn')?.textContent === '23',
    )!;
    day23.dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();

    const tip = el.querySelector('.cal-tip');
    expect(tip).toBeTruthy();
    expect(tip?.classList.contains('is-above')).toBe(true);
    expect(tip?.textContent).toContain('Consultas con JOIN y subconsultas');
    expect(tip?.textContent).toContain('Encuesta de cursada');

    // Escape dismisses the hover/focus tooltip without moving focus (WCAG 1.4.13)
    const esc = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    el.dispatchEvent(esc);
    fixture.detectChanges();
    expect(esc.defaultPrevented).toBe(true);
    expect(el.querySelector('.cal-tip')).toBeNull();
  });

  it('renders 1x1 as a compact full 6x7 month grid with today highlighted', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('size', '1x1');
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 21));
    fixture.componentRef.setInput('events', EVENTS);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.cal-day').length).toBe(42);
    expect(el.querySelector('.cal-day.is-today .cal-dn')?.textContent?.trim()).toBe('21');
  });

  it('navigates months via chevrons and emits monthChange', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 21));
    fixture.detectChanges();

    const emitted: (Date | string | null)[] = [];
    fixture.componentInstance.month.subscribe(d => emitted.push(d));

    const el = fixture.nativeElement as HTMLElement;
    const buttons = el.querySelectorAll<HTMLButtonElement>('.cal-icon-btn');
    buttons[1].click(); // Next month
    fixture.detectChanges();

    expect(emitted.length).toBe(1);
    expect((emitted[0] as Date).getMonth()).toBe(11);
    expect(el.querySelector('.cal-title')?.textContent?.trim()).toBe('Diciembre 2026');
  });

  it('marks today with both is-today and has-events when it has events', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 22));
    fixture.componentRef.setInput('events', [
      {
        date: new Date(2026, 10, 22),
        type: 'class',
        title: 'Clase de hoy',
        detail: '18:00',
      },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const todayBtn = el.querySelector<HTMLButtonElement>('.cal-day.is-today');
    expect(todayBtn).toBeTruthy();
    expect(todayBtn?.classList.contains('has-events')).toBe(true);
    expect(todayBtn?.querySelectorAll('.cal-dot').length).toBe(1);
  });

  it('caps hover/focus tooltip events at maxTooltipEvents and shows overflow hint', () => {
    const manyEvents: GenericCalendarEvent[] = Array.from({ length: 7 }, (_, i) => ({
      date: new Date(2026, 10, 27),
      type: 'close',
      title: `Entrega ${i + 1}`,
      detail: 'Programación V',
    }));

    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 22));
    fixture.componentRef.setInput('locale', 'es');
    fixture.componentRef.setInput('events', manyEvents);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const day27 = Array.from(el.querySelectorAll<HTMLButtonElement>('.cal-day')).find(
      b => !b.classList.contains('is-other') && b.querySelector('.cal-dn')?.textContent === '27',
    )!;
    day27.dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();

    const tip = el.querySelector('.cal-tip');
    expect(tip?.getAttribute('role')).toBe('tooltip');
    expect(tip?.querySelectorAll('.cal-tip-ev').length).toBe(4);
    expect(tip?.querySelector('.cal-tip-more')?.textContent?.trim()).toBe(
      '+3 más · Seleccioná para ver todos',
    );

    fixture.componentRef.setInput('maxTooltipEvents', '2');
    fixture.componentRef.setInput('locale', 'en');
    fixture.detectChanges();

    expect(el.querySelectorAll('.cal-tip-ev').length).toBe(2);
    expect(el.querySelector('.cal-tip-more')?.textContent?.trim()).toBe(
      '+5 more · Select to view all',
    );
  });

  it('pins a scrollable dialog popover with all events on click, manages focus, and closes cleanly', () => {
    const manyEvents: GenericCalendarEvent[] = [
      ...Array.from({ length: 6 }, (_, i) => ({
        date: new Date(2026, 10, 27),
        type: 'close' as const,
        title: `Entrega ${i + 1}`,
        detail: 'Programación V',
      })),
      {
        date: new Date(2026, 10, 23),
        type: 'class',
        title: 'Clase 23',
        detail: '08:00',
      },
    ];

    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 22));
    fixture.componentRef.setInput('events', manyEvents);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const findDay = (num: string) =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('.cal-day')).find(
        b => !b.classList.contains('is-other') && b.querySelector('.cal-dn')?.textContent === num,
      )!;

    const day27 = findDay('27');
    expect(day27.getAttribute('aria-haspopup')).toBe('dialog');
    expect(day27.getAttribute('aria-expanded')).toBe('false');

    // Pin day 27
    day27.click();
    fixture.detectChanges();

    const dialog = el.querySelector('.cal-tip.is-pinned');
    expect(dialog).toBeTruthy();
    expect(dialog?.getAttribute('role')).toBe('dialog');
    expect(day27.getAttribute('aria-expanded')).toBe('true');
    const list = el.querySelector<HTMLElement>('.cal-tip.is-pinned .cal-tip-list')!;
    // Without overflow, the list is not an extra tab stop
    expect(list.getAttribute('tabindex')).toBeNull();
    expect(list.getAttribute('role')).toBeNull();
    expect(dialog?.querySelectorAll('.cal-tip-ev').length).toBe(6);
    expect(dialog?.querySelector('.cal-tip-more')).toBeNull();
    expect(document.activeElement).toBe(dialog?.querySelector('.cal-tip-close'));

    // When the list overflows, it becomes a focusable named region
    Object.defineProperty(list, 'scrollHeight', { value: 400, configurable: true });
    Object.defineProperty(list, 'clientHeight', { value: 240, configurable: true });
    fixture.componentRef.setInput('events', [...manyEvents]);
    fixture.detectChanges();
    expect(list.getAttribute('tabindex')).toBe('0');
    expect(list.getAttribute('role')).toBe('region');
    expect(list.getAttribute('aria-label')).toContain('Eventos de');

    // Switch to day 23 directly
    const day23 = findDay('23');
    day23.click();
    fixture.detectChanges();

    expect(day27.getAttribute('aria-expanded')).toBe('false');
    expect(day23.getAttribute('aria-expanded')).toBe('true');
    expect(el.querySelector('.cal-tip.is-pinned')?.textContent).toContain('Clase 23');

    // Close via Escape stops propagation, prevents default, and restores focus to day button
    const esc = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    el.dispatchEvent(esc);
    fixture.detectChanges();
    expect(esc.defaultPrevented).toBe(true);
    expect(el.querySelector('.cal-tip.is-pinned')).toBeNull();
    expect(document.activeElement).toBe(day23);
    expect(el.querySelector('.cal-tip[role="tooltip"]')).toBeTruthy();

    // Re-open and close via close button restores focus to day 27
    day27.click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.cal-tip-close')?.click();
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeNull();
    expect(document.activeElement).toBe(day27);

    // Re-open and close via outside click
    day27.click();
    fixture.detectChanges();
    document.body.click();
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeNull();

    // Re-open and close via clicking same day again restores tooltip
    day27.click();
    fixture.detectChanges();
    day27.click();
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeNull();
    expect(el.querySelector('.cal-tip[role="tooltip"]')).toBeTruthy();
  });

  it('closes the pinned popover when focus leaves the day and leaves page-level Escape alone', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 22));
    fixture.componentRef.setInput('events', [
      { date: new Date(2026, 10, 27), type: 'close', title: 'Entrega', detail: '' },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const day27 = Array.from(el.querySelectorAll<HTMLButtonElement>('.cal-day')).find(
      b => !b.classList.contains('is-other') && b.querySelector('.cal-dn')?.textContent === '27',
    )!;
    day27.click();
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeTruthy();

    // A click on non-focusable popover text (no relatedTarget) keeps it open.
    const close = el.querySelector<HTMLButtonElement>('.cal-tip-close')!;
    close.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: null }));
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeTruthy();

    // Tabbing out to another control of the page closes it.
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    close.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: outside }));
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeNull();

    // Escape elsewhere on the page is not taken by the calendar.
    outside.focus();
    const esc = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    outside.dispatchEvent(esc);
    expect(esc.defaultPrevented).toBe(false);
    expect(document.activeElement).toBe(outside);
    outside.remove();
  });

  it('clears stale pinned state when month or events change externally so tooltips keep working', () => {
    const fixture = TestBed.createComponent(GenericCalendarWidget);
    fixture.componentRef.setInput('month', new Date(2026, 10, 1));
    fixture.componentRef.setInput('today', new Date(2026, 10, 22));
    fixture.componentRef.setInput('events', [
      { date: new Date(2026, 10, 27), type: 'close', title: 'Nov event', detail: '' },
      { date: new Date(2026, 11, 5), type: 'class', title: 'Dec event', detail: '' },
    ]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const findDay = (num: string) =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('.cal-day')).find(
        b => !b.classList.contains('is-other') && b.querySelector('.cal-dn')?.textContent === num,
      )!;

    // Pin Nov 27
    findDay('27').click();
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeTruthy();

    // External month change to December
    fixture.componentRef.setInput('month', new Date(2026, 11, 1));
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip.is-pinned')).toBeNull();

    // Hover/focus on Dec 5 must still show tooltip
    findDay('5').dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();
    expect(el.querySelector('.cal-tip[role="tooltip"]')?.textContent).toContain('Dec event');
  });
});
