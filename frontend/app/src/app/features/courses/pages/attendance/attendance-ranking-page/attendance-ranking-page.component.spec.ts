import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AuthService } from '../../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceRanking } from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { AttendanceRankingPageComponent } from './attendance-ranking-page.component';

const ranking: AttendanceRanking = {
  classesGiven: 4,
  entries: [
    { position: 1, studentId: 's1', fullName: 'Ana Gómez', attendancePercent: 100 },
    { position: 2, studentId: 's2', fullName: 'Bruno Díaz', attendancePercent: 75 },
    { position: 2, studentId: 's3', fullName: 'Carla Paz', attendancePercent: 75 },
  ],
};

describe('AttendanceRankingPageComponent', () => {
  let fixture: ComponentFixture<AttendanceRankingPageComponent>;
  let value: ReturnType<typeof signal<AttendanceRanking | undefined>>;

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    value = signal<AttendanceRanking | undefined>(ranking);
    await TestBed.configureTestingModule({
      imports: [AttendanceRankingPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttendanceService,
          useValue: {
            ranking: (): unknown => ({
              value,
              isLoading: signal(false),
              error: signal<unknown>(undefined),
              reload: (): void => undefined,
            }),
          },
        },
        { provide: AuthService, useValue: { currentUser: signal({ id: 's2' }) } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceRankingPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  });

  it('explains the ranking next to its title, not inside it', () => {
    const labels = [...host().querySelectorAll('.title-row app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Ranking de asistencias']);
    expect(host().querySelector('generic-title app-help-hint')).toBeNull();
  });

  it('has a name for screen readers', () => {
    expect(host().querySelector('section')?.getAttribute('aria-label')).toBe(
      'Ranking de asistencia',
    );
  });

  it('lists the students in the order of the ranking with their percent', () => {
    const rows = Array.from(host().querySelectorAll('tbody tr')).map(row => row.textContent);

    expect(rows.length).toBe(3);
    expect(rows[0]).toContain('Ana Gómez');
    expect(rows[0]).toContain('100 %');
    expect(rows[1]).toContain('Bruno Díaz');
    expect(rows[2]).toContain('Carla Paz');
  });

  it('shows the signed-in student their own position', () => {
    expect(host().textContent).toContain('Tu posición');
    const own = host().querySelector('.me-mark');

    expect(own?.textContent).toContain('Vos');
    expect(own?.closest('tr')?.textContent).toContain('Bruno Díaz');
  });

  it('keeps the shared position of students with the same percent', () => {
    const positions = Array.from(host().querySelectorAll('tbody tr')).map(row =>
      row.querySelector('td')?.textContent?.trim(),
    );

    expect(positions).toEqual(['1', '2', '2']);
  });

  it('finds a student typing part of the name, without caring about accents or case', () => {
    const search = host().querySelector<HTMLInputElement>('input')!;
    search.value = 'diaz';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    const rows = host().querySelectorAll('tbody tr');
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('Bruno Díaz');
  });

  it('says so when the search matches nobody', () => {
    const search = host().querySelector<HTMLInputElement>('input')!;
    search.value = 'zzz';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(host().textContent).toContain('Ningún alumno coincide con la búsqueda');
  });

  it('says so when no class was given yet', () => {
    value.set({ ...ranking, classesGiven: 0 });
    fixture.detectChanges();

    expect(host().textContent).toContain('Todavía no hay clases dadas');
  });
});
