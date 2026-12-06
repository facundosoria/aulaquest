import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { StudentPeriodAttendance } from '../../data-access/cohort-student-period';
import { CohortStudentAttendanceComponent } from './cohort-student-attendance.component';

const ATTENDANCE: StudentPeriodAttendance = {
  from: '2026-09-01',
  to: '2026-09-30',
  present: 2,
  total: 3,
  percent: 66.67,
};

describe('CohortStudentAttendanceComponent', () => {
  let fixture: ComponentFixture<CohortStudentAttendanceComponent>;
  let retried: number;

  const el = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => el().textContent?.replace(/\s+/g, ' ') ?? '';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortStudentAttendanceComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortStudentAttendanceComponent);
    fixture.componentRef.setInput('studentName', 'Ada Lovelace');
    retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);
  });

  it('attendance_ready_namesTheStudentAndCarriesThePercentInTheSummaryLine', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('state', 'ready');
    fixture.componentRef.setInput('attendance', ATTENDANCE);
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Asistencia de Ada Lovelace');
    expect(text()).toContain('66,7% · Presente en 2 de 3 clases');
  });

  it('attendance_noClassesInThePeriod_saysSoInsteadOfZero', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('state', 'ready');
    fixture.componentRef.setInput('attendance', {
      ...ATTENDANCE,
      present: 0,
      total: 0,
      percent: null,
    });
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Sin clases en el período');
    expect(text()).not.toContain('0%');
  });

  it('attendance_studentNotInTheHistory_explainsIt', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('state', 'ready');
    fixture.componentRef.setInput('attendance', null);
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('Este alumno no figura en la asistencia del curso.');
  });

  it('attendance_loading_isAnnouncedAndBusy', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('state', 'loading');
    fixture.detectChanges();

    // THEN
    expect(el().querySelector('[role="status"]')?.textContent).toContain(
      'Cargando la asistencia del alumno',
    );
    expect(el().querySelector('app-cohort-summary-section')?.getAttribute('aria-busy')).toBe(
      'true',
    );
  });

  it('attendance_failed_offersRetry', () => {
    // GIVEN
    fixture.componentRef.setInput('state', 'error');
    fixture.detectChanges();

    // WHEN
    el().querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN
    expect(text()).toContain('No pudimos cargar la asistencia del alumno');
    expect(retried).toBe(1);
  });

  it('attendance_forbidden_hasNothingToRetry', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('state', 'error');
    fixture.componentRef.setInput('forbidden', true);
    fixture.detectChanges();

    // THEN
    expect(text()).toContain('No tenés acceso a la asistencia del alumno');
    expect(el().querySelector('app-error-state button')).toBeNull();
  });
});
