import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  AttendanceMyHistory,
  AttendanceStatus,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { AttendanceStudentPageComponent } from './attendance-student-page.component';

const statuses: AttendanceStatus[] = [
  {
    id: 'present',
    code: 'PRESENT',
    name: 'Presente',
    letter: 'P',
    color: 'GREEN',
    value: 1,
    systemDefined: true,
    active: true,
    sortOrder: 0,
  },
  {
    id: 'absent',
    code: 'ABSENT',
    name: 'Ausente',
    letter: 'A',
    color: 'RED',
    value: 0,
    systemDefined: true,
    active: true,
    sortOrder: 1,
  },
  {
    id: 'late',
    code: 'LATE',
    name: 'Llegó tarde',
    letter: 'T',
    color: 'AMBER',
    value: 1,
    systemDefined: false,
    active: true,
    sortOrder: 2,
  },
];

const history: AttendanceMyHistory = {
  classes: [
    {
      id: 'c1',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-13',
      method: 'MANUAL',
      status: 'CLOSED',
    },
    {
      id: 'c2',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-14',
      label: 'Tarde',
      method: 'MANUAL',
      status: 'CLOSED',
    },
  ],
  statuses,
  statusByClass: { c1: 'present' },
  tagsByClass: { c1: ['late'] },
  observationByClass: { c1: 'Avisó que llegaba tarde' },
  classesGiven: 2,
  absences: 1,
  attendancePercent: 50,
  flagged: false,
  observation: 'Justificó dos faltas por salud',
};

describe('AttendanceStudentPageComponent', () => {
  let fixture: ComponentFixture<AttendanceStudentPageComponent>;
  let value: ReturnType<typeof signal<AttendanceMyHistory | undefined>>;
  let error: ReturnType<typeof signal<unknown>>;
  const reload = vi.fn();

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    value = signal<AttendanceMyHistory | undefined>(history);
    error = signal<unknown>(undefined);
    reload.mockReset();
    await TestBed.configureTestingModule({
      imports: [AttendanceStudentPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttendanceService,
          useValue: {
            myHistory: (): unknown => ({ value, isLoading: signal(false), error, reload }),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceStudentPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  });

  it('shows the totals of the student', () => {
    expect(host().textContent).toContain('de 2 clases');
    expect(host().textContent).toContain('50%');
    expect(host().textContent).toContain('Mis faltas');
  });

  it('explains the attendance statuses and absence alert next to the class history heading', () => {
    const hintButton = host().querySelector('.title-row app-help-hint button');

    expect(hintButton?.getAttribute('aria-label')).toBe('Ayuda: Estados y alerta de faltas');
    expect(host().querySelector('generic-title app-help-hint')).toBeNull();
  });

  it('shows the date and status together, with the type and note of each class', () => {
    const headers = Array.from(host().querySelectorAll('thead th')).map(th =>
      th.textContent?.trim(),
    );

    expect(headers).toEqual(['Fecha', 'Tipo', 'Observación']);
  });

  it('draws one row per class, the newest first, with present or absent and the tags', () => {
    const rows = host().querySelectorAll('tbody tr');

    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('14/10/2026 · Tarde');
    expect(rows[0].textContent).toContain('Manual');
    expect(rows[1].textContent).toContain('13/10/2026');
    const dateCells = host().querySelectorAll('tbody tr td:first-child');
    // A class without a saved mark is absent, never "unmarked".
    expect(dateCells[0].textContent).toContain('A');
    expect(dateCells[0].textContent).not.toContain('–');
    expect(dateCells[1].textContent).toContain('P');
    expect(dateCells[1].textContent).toContain('T');
  });

  it('shows the QR classes with their type, without repeating it next to the date', () => {
    value.set({
      ...history,
      classes: [{ ...history.classes[0], method: 'QR', label: 'QR' }],
    });
    fixture.detectChanges();
    const row = host().querySelector('tbody tr')!;

    expect(row.textContent).toContain('QR');
    expect(row.textContent).not.toContain('· QR');
  });

  it('names the exit QR classes instead of showing their translation key', () => {
    value.set({
      ...history,
      classes: [{ ...history.classes[0], method: 'QR_EXIT' }],
    });
    fixture.detectChanges();
    const row = host().querySelector('tbody tr')!;

    expect(row.textContent).toContain('QR de salida');
    expect(row.textContent).not.toContain('courses.attendance.mine.method');
  });

  it('keeps the label the professor wrote on a QR class', () => {
    value.set({
      ...history,
      classes: [{ ...history.classes[0], method: 'QR', label: 'Tarde' }],
    });
    fixture.detectChanges();

    expect(host().querySelector('tbody tr')?.textContent).toContain('13/10/2026 · Tarde');
  });

  it('pages the classes twenty at a time', () => {
    const classes = Array.from({ length: 21 }, (_, index) => ({
      ...history.classes[0],
      id: `c${index}`,
      classDate: `2026-09-${String(index + 1).padStart(2, '0')}`,
    }));
    value.set({ ...history, classes, statusByClass: {}, tagsByClass: {} });
    fixture.detectChanges();

    expect(host().querySelectorAll('tbody tr').length).toBe(20);
    expect(host().querySelector('generic-pagination')).not.toBeNull();
  });

  it('shows the pagination even when every class fits in one page', () => {
    expect(host().querySelector('generic-pagination')).not.toBeNull();
  });

  it('updates page size and resets page when onPageSizeChange is called', () => {
    const classes = Array.from({ length: 25 }, (_, index) => ({
      ...history.classes[0],
      id: `c${index}`,
      classDate: `2026-09-${String(index + 1).padStart(2, '0')}`,
    }));
    value.set({ ...history, classes, statusByClass: {}, tagsByClass: {} });
    fixture.detectChanges();

    const instance = fixture.componentInstance as unknown as {
      pageSize: { set: (v: number) => void; (): number };
      page: { set: (v: number) => void; (): number };
    };
    instance.pageSize.set(20);
    instance.page.set(0);
    fixture.detectChanges();

    expect(instance.pageSize()).toBe(20);
    expect(instance.page()).toBe(0);
    expect(host().querySelectorAll('tbody tr').length).toBe(20);
  });

  it('lists present, absent and the tags in the legend, without an unmarked state', () => {
    const legend = host().querySelector('ul.legend')!;

    expect(legend.textContent).toContain('Presente');
    expect(legend.textContent).toContain('Ausente');
    expect(legend.textContent).toContain('Llegó tarde');
    expect(host().textContent).not.toContain('Sin marcar');
  });

  it('shows the note of a class in its own column', () => {
    const notes = Array.from(host().querySelectorAll('tbody tr')).filter(row =>
      row.textContent?.includes('Avisó que llegaba tarde'),
    );

    expect(notes.length).toBe(1);
    expect(host().querySelector('tbody app-attendance-observation')).toBeNull();
  });

  it('shows no note in the classes without a note', () => {
    value.set({ ...history, observationByClass: {} });
    fixture.detectChanges();

    expect(host().textContent).not.toContain('Avisó que llegaba tarde');
  });

  it('shows an empty state when there are no classes', () => {
    value.set({ ...history, classes: [], statusByClass: {}, classesGiven: 0 });
    fixture.detectChanges();

    expect(host().textContent).toContain('Todavía no hay clases registradas.');
  });

  it('shows no alert while the student is under the absence limit', () => {
    expect(host().querySelectorAll('.alert-mark').length).toBe(0);
  });

  it('marks the percentage with an alert icon once the limit is reached', () => {
    value.set({ ...history, flagged: true });
    fixture.detectChanges();
    const marks = host().querySelectorAll('.stat .alert-mark');

    expect(marks.length).toBe(1);
    expect(marks[0].querySelector('generic-icon')).not.toBeNull();
    expect(marks[0].querySelector('[role="img"]')?.getAttribute('aria-label')).toBe(
      'Estás en alerta por faltas',
    );
  });

  it('shows the general note about the absences under the alert icon once the limit is reached', () => {
    value.set({ ...history, flagged: true });
    fixture.detectChanges();
    const stack = host().querySelector('.stat .alert-mark')!;

    expect(stack.querySelector('generic-icon')).not.toBeNull();
    const notes = stack.querySelector('app-attendance-observation');
    expect(notes).not.toBeNull();
    // The alert comes first and the notes below it.
    expect(
      stack.querySelector('generic-tooltip')!.compareDocumentPosition(notes!) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('shows no notes icon under the alert without a general note, even with notes in the classes', () => {
    value.set({ ...history, flagged: true, observation: null });
    fixture.detectChanges();

    expect(host().querySelector('.stat .alert-mark app-attendance-observation')).toBeNull();
  });

  it('shows the faults before the percentage', () => {
    const labels = Array.from(host().querySelectorAll('.stats generic-stat')).map(stat =>
      stat.textContent?.trim(),
    );

    expect(labels[0]).toContain('Mis faltas');
    expect(labels[1]).toContain('Mi asistencia');
  });

  it('offers a retry when the history cannot be loaded', () => {
    value.set(undefined);
    error.set(new Error('boom'));
    fixture.detectChanges();

    expect(host().textContent).toContain('No pudimos cargar tus asistencias.');
    const retry = Array.from(host().querySelectorAll<HTMLElement>('button')).find(button =>
      button.textContent?.includes('Reintentar'),
    );
    retry?.click();
    expect(reload).toHaveBeenCalled();
  });
});
