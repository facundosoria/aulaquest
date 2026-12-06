import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { StudentProgressLayoutPageComponent } from './student-progress-layout-page.component';

@Component({ standalone: true, template: '' })
class DummyRouteComponent {}

describe('StudentProgressLayoutPageComponent', () => {
  let fixture: ComponentFixture<StudentProgressLayoutPageComponent>;
  const cohort = signal<{ id: string } | null>({ id: 'cohort-1' });

  beforeEach(async () => {
    cohort.set({ id: 'cohort-1' });
    await TestBed.configureTestingModule({
      imports: [StudentProgressLayoutPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([{ path: '**', component: DummyRouteComponent }]),
        { provide: CohortContextFacade, useValue: { cohort } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(StudentProgressLayoutPageComponent);
    fixture.detectChanges();
  });

  function links(): HTMLAnchorElement[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>(
        'generic-nav-tabs a',
      ),
    );
  }

  it('shows the four sections of "Mi progreso" under one named navigation', () => {
    const nav = (fixture.nativeElement as HTMLElement).querySelector('generic-nav-tabs nav');

    expect(nav?.getAttribute('aria-label')).toBe('Mi progreso');
    expect(links().map(link => link.textContent?.trim())).toEqual([
      'Resumen',
      'Mis intentos',
      'Asistencias',
      'Bienestar',
    ]);
  });

  it('links every section inside the progress of the loaded course', () => {
    expect(links().map(link => link.getAttribute('href'))).toEqual([
      '/courses/cohort-1/progress',
      '/courses/cohort-1/progress/attempts',
      '/courses/cohort-1/progress/attendance',
      '/courses/cohort-1/progress/wellbeing',
    ]);
  });

  it('follows the course when it changes', () => {
    cohort.set({ id: 'cohort-2' });
    fixture.detectChanges();

    expect(links()[0].getAttribute('href')).toBe('/courses/cohort-2/progress');
  });

  it('marks the open section, not the summary whose path contains it', async () => {
    await TestBed.inject(Router).navigateByUrl('/courses/cohort-1/progress/attempts');
    fixture.detectChanges();

    expect(links().map(link => link.getAttribute('aria-current'))).toEqual([
      null,
      'page',
      null,
      null,
    ]);
  });

  it('marks the summary on the progress root', async () => {
    await TestBed.inject(Router).navigateByUrl('/courses/cohort-1/progress');
    fixture.detectChanges();

    expect(links()[0].getAttribute('aria-current')).toBe('page');
  });

  it('keeps the organization of the URL in every link and marks the open section', async () => {
    await TestBed.inject(Router).navigateByUrl('/o/tup/courses/cohort-1/progress/attendance');
    fixture.detectChanges();

    expect(links().map(link => link.getAttribute('href'))).toEqual([
      '/o/tup/courses/cohort-1/progress',
      '/o/tup/courses/cohort-1/progress/attempts',
      '/o/tup/courses/cohort-1/progress/attendance',
      '/o/tup/courses/cohort-1/progress/wellbeing',
    ]);
    expect(links().map(link => link.getAttribute('aria-current'))).toEqual([
      null,
      null,
      'page',
      null,
    ]);
  });
});
