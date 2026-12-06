import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceHistory,
  AttendanceSettings,
  AttendanceStatus,
  DEFAULT_ALERT_RULES,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceInlineNoteComponent } from '../../../ui/attendance/attendance-inline-note/attendance-inline-note.component';
import { AttendanceHelpComponent } from '../../../ui/attendance/attendance-help/attendance-help.component';
import { AttendanceObservationComponent } from '../../../ui/attendance/attendance-observation/attendance-observation.component';
import { AttendanceHistoryPageComponent } from './attendance-history-page.component';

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

const groups = { present: statuses[0], absent: statuses[1], tags: [statuses[2]] };

const settings: AttendanceSettings = {
  entryMode: 'KEYS',
  nextStudentKey: 'ArrowDown',
  absenceThresholdType: 'COUNT',
  absenceThresholdCount: 3,
  absenceThresholdPercent: 25,
  qrStepSeconds: 4,
  alertRules: [...DEFAULT_ALERT_RULES],
  statuses,
};

const history: AttendanceHistory = {
  classes: [
    {
      id: 'c1',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-13',
      method: 'MANUAL',
      status: 'OPEN',
    },
    {
      id: 'c2',
      courseCohortId: 'cohort-1',
      classDate: '2026-10-14',
      label: 'Tarde',
      method: 'MANUAL',
      status: 'OPEN',
    },
  ],
  students: [
    {
      studentId: 's1',
      fullName: 'Ana Lopez',
      statusByClass: { c1: 'present', c2: 'present' },
      absences: 0,
      attendancePercent: 100,
      flagged: false,
    },
    {
      studentId: 's2',
      fullName: 'Bruno Diaz',
      statusByClass: { c1: 'absent' },
      absences: 3,
      attendancePercent: 25,
      flagged: true,
    },
  ],
  summary: { classesGiven: 2, averageAttendancePercent: 62.5, flaggedCount: 1 },
};

const saveRecords = vi.fn<(classId: string, records: unknown[]) => Observable<unknown>>();
const saveStudentObservation =
  vi.fn<(cohortId: string, studentId: string, observation: string) => Observable<void>>();

describe('AttendanceHistoryPageComponent', () => {
  let fixture: ComponentFixture<AttendanceHistoryPageComponent>;

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  // The matrix opens on the current week and the fixtures are fixed dates (13 and 14 October),
  // so the clock is pinned inside that week. Only Date is faked: timers keep running.
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 9, 14, 12, 0, 0));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  beforeEach(async () => {
    // The page opens on "this week" and the fixture classes are from the week of 12 October 2026:
    // without a fixed day this suite only passes during that week.
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 9, 14, 12));
    saveRecords.mockReset();
    saveStudentObservation.mockReset();
    await TestBed.configureTestingModule({
      imports: [AttendanceHistoryPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttendanceSettingsStore,
          useValue: {
            settings: signal(settings),
            statuses: signal(statuses),
            activeStatuses: signal(statuses),
            groups: signal(groups),
          },
        },
        {
          provide: AttendanceService,
          useValue: {
            history: () => ({
              value: signal(history),
              isLoading: signal(false),
              error: signal(undefined),
              reload: vi.fn(),
            }),
            saveRecords,
            saveStudentObservation,
          },
        },
      ],
    }).compileComponents();
    TestBed.inject(CohortContextFacade).setCohort({
      id: 'cohort-1',
      courseBaseId: 'base-1',
      courseBaseName: 'Course',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-07-01',
    });
    TestBed.inject(CohortContextFacade).setMembership({
      courseCohortId: 'cohort-1',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    fixture = TestBed.createComponent(AttendanceHistoryPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('shows the totals of the cohort', () => {
    expect(text()).toContain('Clases');
    expect(text()).toContain('62.5%');
  });

  it('keeps the alert list closed until the button is pressed', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('section[aria-labelledby="alerts-title"]')).toBeNull();

    const button = Array.from(host.querySelectorAll<HTMLElement>('generic-button button')).find(
      candidate => candidate.textContent?.includes('Ver alumnos'),
    )!;
    button.click();
    fixture.detectChanges();

    expect(host.querySelector('section[aria-labelledby="alerts-title"]')).not.toBeNull();
    expect(host.textContent).toContain('Ocultar alumnos');
  });

  function openAlerts(): HTMLElement {
    const host = fixture.nativeElement as HTMLElement;
    Array.from(host.querySelectorAll<HTMLElement>('generic-button button'))
      .find(candidate => candidate.textContent?.includes('Ver alumnos'))!
      .click();
    fixture.detectChanges();
    return host.querySelector('section[aria-labelledby="alerts-title"]')!;
  }

  it('sorts the table of alerts by its student, absences and attendance columns', () => {
    const alerts = openAlerts();
    const sortable = Array.from(alerts.querySelectorAll('thead th button')).map(button =>
      button.textContent?.trim(),
    );

    for (const name of ['Alumno', 'Faltas', 'Asistencia']) {
      expect(sortable).toContain(name);
    }
    expect(sortable).not.toContain('Observaciones');
  });

  it('has an observations column with the general note about the absences of each student', () => {
    const alerts = openAlerts();

    expect(alerts.querySelector('thead')?.textContent).toContain('Observaciones');
    expect(alerts.querySelectorAll('tbody app-attendance-inline-note').length).toBe(1);
    // The note is plain text, not an icon, and it is cut with dots like in the other tables.
    expect(alerts.querySelector('tbody .note-btn')?.textContent?.trim()).toBe(
      'Añadir observación…',
    );
    expect(alerts.querySelector('tbody app-attendance-observation')).toBeNull();
    expect(alerts.querySelector('tbody')?.textContent).toContain('Bruno Diaz');
  });

  it('saves the general note of a student and reads the history again', () => {
    saveStudentObservation.mockReturnValue(of(undefined));
    const alerts = openAlerts();
    const noteWindow = fixture.debugElement
      .queryAll(By.directive(AttendanceInlineNoteComponent))
      .find(element => alerts.contains(element.nativeElement as Node))!
      .componentInstance as AttendanceInlineNoteComponent;

    noteWindow.saved.emit('Justificó por salud');

    expect(saveStudentObservation).toHaveBeenCalledWith('cohort-1', 's2', 'Justificó por salud');
  });

  it('explains the absence alert next to the title of the alerts, not inside it', () => {
    const alerts = openAlerts();
    const labels = [...alerts.querySelectorAll('.title-row app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Alerta por faltas']);
    expect(alerts.querySelector('h2 app-help-hint')).toBeNull();
    expect(alerts.querySelector('app-attendance-help')).toBeNull();
  });

  it('lists only the flagged students in the alerts', () => {
    const host = fixture.nativeElement as HTMLElement;
    Array.from(host.querySelectorAll<HTMLElement>('generic-button button'))
      .find(candidate => candidate.textContent?.includes('Ver alumnos'))!
      .click();
    fixture.detectChanges();

    const alerts = host.querySelector('section[aria-labelledby="alerts-title"]')!;

    expect(alerts.textContent).toContain('Bruno Diaz');
    expect(alerts.textContent).not.toContain('Ana Lopez');
  });

  it('draws one column per class with the status letter of each student', () => {
    const matrix = (fixture.nativeElement as HTMLElement).querySelector(
      'section[aria-labelledby="matrix-title"]',
    )!;

    expect(matrix.textContent).toContain('13/10/2026');
    expect(matrix.textContent).toContain('14/10/2026 · Tarde');
    const cells = matrix.querySelectorAll('tbody button');
    expect(cells.length).toBe(4);
    expect(cells[0].textContent).toContain('P');
    expect(cells[2].textContent).toContain('A');
    // A student nobody saved is absent, not unmarked.
    expect(cells[3].textContent).toContain('A');
    expect(cells[3].textContent).not.toContain('–');
  });

  function cellButtons(): HTMLButtonElement[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'section[aria-labelledby="matrix-title"] tbody .cell-btn',
      ),
    );
  }

  function pressKey(key: string): void {
    document.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    fixture.detectChanges();
  }

  it('lists present, absent and the tags next to the search, with no unmarked state', () => {
    const legend = (fixture.nativeElement as HTMLElement).querySelector('.toolbar ul.legend')!;

    expect(legend.textContent).toContain('Presente');
    expect(legend.textContent).toContain('Ausente');
    expect(legend.textContent).toContain('Llegó tarde');
    expect(text()).not.toContain('Sin marcar');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.toolbar generic-search-field'),
    ).not.toBeNull();
  });

  it('explains how to edit in a "?" next to the status labels instead of a paragraph', () => {
    const host = fixture.nativeElement as HTMLElement;
    const help = fixture.debugElement.query(By.directive(AttendanceHelpComponent))
      .componentInstance as AttendanceHelpComponent;

    expect(host.querySelector('.legend-group app-attendance-help')).not.toBeNull();
    expect(host.querySelector('p.hint')).toBeNull();
    expect(help.text()).toContain('también podés usar las letras de los estados y las flechas');
    expect(help.text()).toContain('Hacé clic en el ícono de la observación para verla');
  });

  it('selects a cell without opening any panel under the table', () => {
    cellButtons()[3].click();
    fixture.detectChanges();

    expect(cellButtons()[3].classList.contains('selected')).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('.cell-panel')).toBeNull();
  });

  function searchFor(value: string): void {
    const field = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'generic-search-field input',
    )!;
    field.value = value;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  function studentNames(): string[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll(
        'section[aria-labelledby="matrix-title"] tbody tr td:nth-child(2)',
      ),
    ).map(cell => cell.textContent?.trim() ?? '');
  }

  it('filters the students by name without caring about accents or capitals', () => {
    expect(studentNames()).toEqual(['Ana Lopez', 'Bruno Diaz']);

    searchFor('BRUNO');

    expect(studentNames()).toEqual(['Bruno Diaz']);
  });

  it('says so when no student matches the search', () => {
    searchFor('zzz');

    expect(text()).toContain('Ningún alumno coincide con la búsqueda.');
    expect(studentNames()).toEqual([]);
  });

  it('sorts the students alphabetically from the header of the name column', () => {
    const header = (): HTMLElement =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
          'section[aria-labelledby="matrix-title"] thead th button',
        ),
      ).find(button => button.textContent?.includes('Alumno'))!;

    header().click();
    fixture.detectChanges();
    expect(studentNames()).toEqual(['Ana Lopez', 'Bruno Diaz']);

    header().click();
    fixture.detectChanges();
    expect(studentNames()).toEqual(['Bruno Diaz', 'Ana Lopez']);
  });

  it('saves the note the professor writes in the window of the cell', () => {
    saveRecords.mockReturnValue(of(undefined));
    cellButtons()[0].click();
    fixture.detectChanges();

    const noteWindow = fixture.debugElement.query(By.directive(AttendanceObservationComponent))
      .componentInstance as AttendanceObservationComponent;
    noteWindow.saved.emit('Se retiró a las 21');

    expect(saveRecords).toHaveBeenCalledWith('c1', [
      { studentId: 's1', statusId: 'present', tagIds: [], observation: 'Se retiró a las 21' },
    ]);
  });

  it('shows every class of the cohort, with no date filter', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.filter')).toBeNull();
    expect(host.querySelector('input[type="date"]')).toBeNull();
    expect(text()).toContain('13/10/2026');
    expect(text()).toContain('14/10/2026 · Tarde');
  });

  it('toggles a tag with its letter and stays on the cell', () => {
    saveRecords.mockReturnValue(of(undefined));
    cellButtons()[0].click();
    fixture.detectChanges();

    pressKey('t');

    expect(saveRecords).toHaveBeenCalledWith('c1', [
      { studentId: 's1', statusId: 'present', tagIds: ['late'], observation: null },
    ]);
    expect(cellButtons()[0].classList.contains('selected')).toBe(true);
  });

  it('changes the clicked mark with the letter of a status and moves down', () => {
    saveRecords.mockReturnValue(of(undefined));
    cellButtons()[3].click();
    fixture.detectChanges();

    pressKey('p');

    expect(saveRecords).toHaveBeenCalledWith('c2', [
      { studentId: 's2', statusId: 'present', tagIds: [], observation: null },
    ]);
    expect(cellButtons()[3].textContent).toContain('P');
  });

  it('ignores the letters until a cell was clicked', () => {
    pressKey('p');

    expect(saveRecords).not.toHaveBeenCalled();
  });

  it('moves between classes with the left and right arrows', () => {
    saveRecords.mockReturnValue(of(undefined));
    cellButtons()[0].click();
    fixture.detectChanges();

    pressKey('ArrowRight');
    pressKey('a');

    expect(saveRecords).toHaveBeenCalledWith('c2', [
      { studentId: 's1', statusId: 'absent', tagIds: [], observation: null },
    ]);
  });
});
