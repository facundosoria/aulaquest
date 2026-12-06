import { By } from '@angular/platform-browser';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StudentCourse } from '../../data-access/student-courses.models';
import { StudentCoursesComponent } from './student-courses.component';

const COURSES: readonly StudentCourse[] = [
  {
    id: 'c-1',
    name: 'Metodología de Sistemas II',
    subject: 'Metodología de Sistemas II',
    period: '1/3/2026 – 30/6/2026',
    startDate: '2026-03-01',
    endDate: '2026-07-01',
    active: true,
    status: 'ACTIVE',
  },
  {
    id: 'c-2',
    name: 'Programación IV',
    subject: 'Programación IV',
    period: '1/3/2026 – 30/6/2026',
    startDate: '2026-03-01',
    endDate: '2026-07-01',
    active: true,
    status: 'ACTIVE',
  },
  {
    id: 'c-3',
    name: 'Legislación',
    subject: 'Legislación',
    period: '1/3/2025 – 30/6/2025',
    startDate: '2026-03-01',
    endDate: '2026-07-01',
    active: false,
    status: 'ARCHIVED',
  },
];

describe('StudentCoursesComponent', () => {
  let fixture: ComponentFixture<StudentCoursesComponent>;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function visibleCount(): number {
    return element().querySelectorAll('generic-course-card').length;
  }

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), provideRouter([])],
      imports: [StudentCoursesComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(StudentCoursesComponent);
    fixture.componentRef.setInput('courses', COURSES);
    fixture.componentRef.setInput('enterLabel', 'Continuar cursada');
    fixture.detectChanges();
  });

  it('renders the header with the active tab subtitle', () => {
    expect(element().textContent).toContain('Mis Cursos');
    expect(element().textContent).toContain('activas en curso');
    expect(element().textContent).not.toContain('Ir a Desafíos');
    const hintButton = element().querySelector('.title-row app-help-hint button');
    expect(hintButton?.getAttribute('aria-label')).toBe('Ayuda: Tus cursos y modos de vista');
    expect(element().querySelector('generic-title app-help-hint')).toBeNull();
  });

  it('shows the kit course card with level, XP left and lives', () => {
    fixture.componentRef.setInput('courses', [
      {
        ...COURSES[0],
        stats: {
          lives: 2,
          maxLives: 3,
          coins: 0,
          xp: 450,
          level: 5,
          currentXp: 450,
          levelXp: 1000,
        },
      },
    ]);
    fixture.detectChanges();

    const card = element().querySelector('generic-course-card');
    expect(card?.textContent).toContain('Metodología de Sistemas II');
    expect(card?.textContent).toContain('45% · Faltan 550 XP');
    expect(card?.textContent).toContain('2/3');
    expect(card?.querySelector('a')?.getAttribute('href')).toBe('/courses/c-1');
  });

  it('shows only the active courses by default', () => {
    expect(visibleCount()).toBe(2);
  });

  it('shows every course on the Todas tab', () => {
    fixture.componentInstance.onTabChange('all');
    fixture.detectChanges();

    expect(visibleCount()).toBe(3);
  });

  it('shows the previous courses on the Historial tab', () => {
    fixture.componentInstance.onTabChange('history');
    fixture.detectChanges();

    expect(visibleCount()).toBe(1);
    expect(element().textContent).toContain('Legislación');
  });

  it('shows the empty state when there are no courses', () => {
    fixture.componentRef.setInput('courses', []);
    fixture.detectChanges();

    expect(element().querySelector('generic-empty-state')).not.toBeNull();
  });

  it('leaves the free-text search to the server and does not filter the list itself', () => {
    fixture.componentInstance.onTabChange('all');
    fixture.detectChanges();
    const all = visibleCount();

    fixture.componentInstance.search.set('zzz');
    fixture.detectChanges();

    expect(all).toBe(3);
    expect(visibleCount()).toBe(3);
  });

  it('carries what is typed in the search field to the search state', () => {
    const field = fixture.debugElement.query(By.css('generic-search-field'));
    expect(field).not.toBeNull();

    (field.componentInstance as { value: { set(value: string): void } }).value.set('program');
    fixture.detectChanges();

    expect(fixture.componentInstance.search()).toBe('program');
  });

  it('toggles between cards and list view', () => {
    expect(element().querySelector('.courses-grid')).not.toBeNull();
    expect(element().querySelector('.toolbar generic-view-toggle')).not.toBeNull();
    expect(element().querySelector('.toolbar generic-select')).not.toBeNull();

    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();

    expect(element().querySelector('.courses-grid')).toBeNull();
    expect(element().querySelector('.courses-rows')).not.toBeNull();
    expect(element().querySelectorAll('.student-course-row')).toHaveLength(2);
  });

  afterEach(() => {
    localStorage.clear();
  });

  it('re-emits the opened cohort id', () => {
    const opened: string[] = [];
    fixture.componentInstance.opened.subscribe(id => opened.push(id));

    element().querySelector<HTMLElement>('generic-course-card a')!.click();

    expect(opened).toEqual(['c-1']);
  });

  it('navigates once when clicking the link in list view and exposes accessible level', () => {
    fixture.componentRef.setInput('courses', [
      {
        ...COURSES[0],
        stats: { level: 3, lives: 3, maxLives: 5, coins: 10 },
      },
    ]);
    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();

    const row = element().querySelector<HTMLElement>('.student-course-row');
    expect(row).not.toBeNull();
    expect(row?.getAttribute('tabindex')).toBeNull();
    expect(row?.getAttribute('role')).toBeNull();

    const level = element().querySelector<HTMLElement>('.row-level');
    expect(level).not.toBeNull();
    expect(level?.getAttribute('aria-hidden')).toBeNull();

    const opened: string[] = [];
    fixture.componentInstance.opened.subscribe(id => opened.push(id));

    const link = element().querySelector<HTMLAnchorElement>('.student-course-row .course-link')!;
    link.click();

    expect(opened).toEqual(['c-1']);
  });
  it('ignores unknown toolbar values', () => {
    fixture.componentInstance.onTabChange('unknown');
    fixture.detectChanges();

    expect(visibleCount()).toBe(2);
  });
});
