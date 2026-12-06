import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { convertToParamMap, provideRouter, type Params } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import { RankingCoursePickerComponent } from './ranking-course-picker.component';

function course(
  id: string,
  name: string,
  start: string,
  over: Partial<CourseCohortItem> = {},
): CourseCohortItem {
  return {
    id,
    courseBaseName: name,
    status: 'ACTIVE',
    startDate: start,
    endDate: start.replace(/-\d\d-\d\d$/, '-12-15'),
    professorRole: 'OWNER',
    ...over,
  } as CourseCohortItem;
}

/**
 * The picker on `/ranking?<params>`, played by the test as the page would: every `stateChange`
 * is applied to the URL (back to page 1 when it says so) and handed back through `params`.
 */
function open(
  courses: CourseCohortItem[],
  params: Params = {},
  student = false,
): {
  fixture: ComponentFixture<RankingCoursePickerComponent>;
  el: HTMLElement;
  url: () => Params;
  opened: string[];
} {
  let current: Params = { ...params };
  const opened: string[] = [];
  TestBed.configureTestingModule({
    imports: [RankingCoursePickerComponent],
    // Any path resolves: the card's routerLink navigates on a plain click, as it does in the app.
    providers: [
      provideSystemSettingsTesting(),
      provideRouter([{ path: '**', children: [] }]),
      provideSpanishI18n(),
    ],
  });
  const fixture = TestBed.createComponent(RankingCoursePickerComponent);
  fixture.componentRef.setInput('courses', courses);
  fixture.componentRef.setInput('student', student);
  fixture.componentRef.setInput('params', convertToParamMap(current));
  fixture.componentInstance.stateChange.subscribe(({ changes, firstPage }) => {
    const next: Params = { ...current, ...changes, ...(firstPage ? { page: null } : {}) };
    current = Object.fromEntries(Object.entries(next).filter(([, v]) => v !== null));
    fixture.componentRef.setInput('params', convertToParamMap(current));
  });
  fixture.componentInstance.opened.subscribe(id => opened.push(id));
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement, url: () => current, opened };
}

const titles = (el: HTMLElement): string[] =>
  [...el.querySelectorAll('.course-title')].map(t => t.textContent?.trim() ?? '');

describe('RankingCoursePickerComponent', () => {
  beforeEach(() => localStorage.setItem('tpi.view.ranking.picker', 'list'));
  afterEach(() => {
    localStorage.removeItem('tpi.view.ranking.picker');
    vi.useRealTimers();
  });

  it('groups the courses by year, newest first, counting courses (not students)', () => {
    const { el } = open([
      course('a', 'Algoritmos', '2025-03-01'),
      course('b', 'Bases de datos', '2026-03-01'),
      course('c', 'Compiladores', '2026-08-01'),
    ]);
    const headers = [...el.querySelectorAll('.year-header')].map(h =>
      h.textContent?.replace(/\s+/g, ' ').trim(),
    );

    expect(headers).toEqual(['2026 2 cursos', '2025 1 curso']);
    // Inside a year, the most recent course first.
    expect(titles(el)).toEqual(['Compiladores', 'Bases de datos', 'Algoritmos']);
  });

  it('labels the commission and shows the period of every course', () => {
    const { el } = open([
      course('a', 'Programación IV', '2026-03-01', { settings: { classroom: '809' } }),
      course('b', 'Programación IV', '2026-08-01', { settings: { classroom: '810' } }),
      course('c', 'Redes', '2026-03-01'),
    ]);
    const cards = [...el.querySelectorAll('.course')];

    expect(cards[0].textContent).toContain('Com. 810');
    expect(cards[1].textContent).toContain('Com. 809');
    expect(cards[0].querySelector('.course-period')?.textContent).toMatch(/2026 – .*2026/);
    expect(cards[2].querySelector('.course-period')?.textContent).toMatch(/2026/);
  });

  it('orders the courses of each year by name, both ways, from the URL', () => {
    const courses = [
      course('a', 'Bases de datos', '2026-03-01'),
      course('b', 'Algoritmos', '2026-08-01'),
    ];
    expect(titles(open(courses, { sort: 'nameAsc' }).el)).toEqual(['Algoritmos', 'Bases de datos']);
    TestBed.resetTestingModule();
    expect(titles(open(courses, { sort: 'nameDesc' }).el)).toEqual([
      'Bases de datos',
      'Algoritmos',
    ]);
  });

  it('filters by year and keeps the choice in the URL, back on the first page', () => {
    const { fixture, el, url } = open(
      [course('a', 'Algoritmos', '2025-03-01'), course('b', 'Bases de datos', '2026-03-01')],
      { page: '2' },
    );
    const select = el.querySelector<HTMLSelectElement>('generic-select.year select')!;
    expect([...select.options].map(o => o.textContent?.trim())).toEqual(['Todos', '2026', '2025']);

    select.value = '2025';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(url()).toEqual({ year: '2025' });
    expect(titles(el)).toEqual(['Algoritmos']);
  });

  it('searches 300 ms after the last key, with a button to clear it', () => {
    vi.useFakeTimers();
    const { fixture, el, url } = open([
      course('a', 'Algoritmos', '2026-03-01'),
      course('b', 'Bases de datos', '2026-03-01'),
    ]);
    const input = el.querySelector<HTMLInputElement>('generic-search-field input')!;

    input.value = 'base';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    vi.advanceTimersByTime(299);
    expect(url()).toEqual({});

    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    expect(url()).toEqual({ q: 'base' });
    expect(titles(el)).toEqual(['Bases de datos']);
    expect(el.querySelector('generic-search-field button')).not.toBeNull();
  });

  it('says there are no results and clears every filter at once', () => {
    const { fixture, el, url } = open([course('a', 'Algoritmos', '2026-03-01')], {
      q: 'zzz',
      year: '2026',
    });

    expect(el.textContent).toContain('Sin resultados');
    // The button lives in the bar, next to the search.
    const clear = el.querySelector<HTMLButtonElement>('.toolbar .clear-filters button')!;
    expect(clear.disabled).toBe(false);
    clear.click();
    fixture.detectChanges();

    expect(url()).toEqual({});
    expect(titles(el)).toEqual(['Algoritmos']);
    expect(clear.disabled).toBe(true);
  });

  it('hides the archived courses until the switch shows them; a student never sees them', () => {
    const courses = [
      course('a', 'Algoritmos', '2026-03-01'),
      course('b', 'Viejo', '2024-03-01', { status: 'ARCHIVED' }),
    ];
    expect(titles(open(courses).el)).toEqual(['Algoritmos']);
    TestBed.resetTestingModule();

    const shown = open(courses, { archived: '1' }).el;
    expect(titles(shown)).toEqual(['Algoritmos', 'Viejo']);
    expect(shown.textContent).toContain('Archivado');
    TestBed.resetTestingModule();

    const asStudent = open(courses, { archived: '1' }, true).el;
    expect(titles(asStudent)).toEqual(['Algoritmos']);
    expect(asStudent.querySelector('generic-switch')).toBeNull();
  });

  it('pages 10 rows or 15 cards, with the page in the URL, and the pager even on a single page', () => {
    const courses = Array.from({ length: 12 }, (_, i) =>
      course(`c${i}`, `Curso ${String(i).padStart(2, '0')}`, '2026-03-01'),
    );
    const rows = open(courses, { sort: 'nameAsc', page: '2' }).el;
    expect(titles(rows)).toEqual(['Curso 10', 'Curso 11']);
    expect(rows.querySelector('generic-pagination')).not.toBeNull();
    TestBed.resetTestingModule();

    const cards = open(courses, { view: 'cards' }).el;
    expect(titles(cards)).toHaveLength(12);
    expect(cards.querySelector('generic-pagination')).not.toBeNull();
  });

  it('opens the ranking from the whole card, not from a nested button', () => {
    const { el, opened } = open([course('a', 'Algoritmos', '2026-03-01')]);
    const link = el.querySelector<HTMLAnchorElement>('a.course')!;

    expect(link.getAttribute('href')).toBe('/courses/a/ranking');
    expect(link.textContent).toContain('Algoritmos');
    expect(link.textContent).toContain('Ver ranking de Algoritmos');
    expect(link.querySelector('a, button')).toBeNull();

    // A plain click asks the page to open it; Ctrl+click is left to the browser (new tab).
    link.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true }));
    expect(opened).toEqual([]);
    link.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    expect(opened).toEqual(['a']);
  });

  it('keeps what is typed while the URL catches up with an earlier search', () => {
    vi.useFakeTimers();
    const { fixture, el, url } = open([course('a', 'Algoritmos', '2026-03-01')]);
    const input = el.querySelector<HTMLInputElement>('generic-search-field input')!;
    const type = (value: string): void => {
      input.value = value;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };

    type('alg');
    vi.advanceTimersByTime(300);
    // The URL took 'alg', and the student kept typing before the field was synced from it.
    type('algo');
    fixture.detectChanges();

    expect(url()).toEqual({ q: 'alg' });
    expect(input.value).toBe('algo');
  });
});

// Register the locale used by the real regional formatter.
beforeEach(() => registerLocaleData(localeEsAr, 'es-AR'));
