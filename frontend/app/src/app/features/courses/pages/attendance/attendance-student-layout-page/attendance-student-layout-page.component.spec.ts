import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceStudentLayoutPageComponent } from './attendance-student-layout-page.component';

@Component({ standalone: true, template: '' })
class DummyRouteComponent {}

describe('AttendanceStudentLayoutPageComponent', () => {
  let fixture: ComponentFixture<AttendanceStudentLayoutPageComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttendanceStudentLayoutPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([
          { path: 'courses/:cohortId/progress/attendance', component: DummyRouteComponent },
          { path: 'courses/:cohortId/progress/attendance/ranking', component: DummyRouteComponent },
        ]),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceStudentLayoutPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  });

  it('explains the attendance percentage next to the title, not inside it', () => {
    const host = fixture.nativeElement as HTMLElement;
    const labels = [...host.querySelectorAll('.title-row app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Porcentaje de asistencia']);
    expect(host.querySelector('generic-title app-help-hint')).toBeNull();
  });

  it('shows the title and the two sections a student can open', () => {
    const host = fixture.nativeElement as HTMLElement;
    const links = Array.from(host.querySelectorAll('generic-nav-tabs a'));

    expect(host.textContent).toContain('Mis asistencias');
    expect(links.map(link => link.textContent?.trim())).toEqual(['Mi asistencia', 'Ranking']);
    expect(links.map(link => link.getAttribute('href'))).toEqual([
      '/courses/cohort-1/progress/attendance',
      '/courses/cohort-1/progress/attendance/ranking',
    ]);
  });

  it('uses the same tabs as the teaching staff layout, with a named navigation', () => {
    const host = fixture.nativeElement as HTMLElement;
    const nav = host.querySelector('generic-nav-tabs nav');

    expect(nav?.getAttribute('aria-label')).toBe('Secciones de asistencia');
    expect(host.querySelectorAll('generic-nav-tabs a.tpi-tab').length).toBe(2);
    expect(host.querySelector('nav.tabs')).toBeNull();
  });
});
