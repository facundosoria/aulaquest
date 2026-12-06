import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { ToastService } from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceClassDetail,
  AttendanceRecordInput,
  AttendanceSettings,
  AttendanceStatus,
  DEFAULT_ALERT_RULES,
  UpdateAttendanceSettingsRequest,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceManualPageComponent } from './attendance-manual-page.component';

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

function detail(marks: Record<string, string | null>): AttendanceClassDetail {
  return {
    id: 'class-1',
    courseCohortId: 'cohort-1',
    classDate: '2026-10-15',
    method: 'MANUAL',
    status: 'OPEN',
    students: [
      { studentId: 's1', fullName: 'Ana Lopez', statusId: marks['s1'] ?? null },
      { studentId: 's2', fullName: 'Bruno Diaz', statusId: marks['s2'] ?? null },
    ],
  };
}

describe('AttendanceManualPageComponent', () => {
  let fixture: ComponentFixture<AttendanceManualPageComponent>;
  const saveRecords =
    vi.fn<
      (classId: string, records: AttendanceRecordInput[]) => Observable<AttendanceClassDetail>
    >();
  const saveSettings = vi.fn<
    (request: UpdateAttendanceSettingsRequest) => Observable<AttendanceSettings>
  >(request => of({ ...request, statuses }));

  function modeButton(label: string): HTMLElement {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
        'generic-segmented button',
      ),
    ).find(button => button.textContent?.includes(label))!;
  }

  /** The list opens with the checkboxes; the keys need the keyboard mode. */
  function useKeys(): void {
    if (modeButton('Teclado').getAttribute('aria-pressed') !== 'true') {
      modeButton('Teclado').click();
      fixture.detectChanges();
    }
  }

  function press(key: string): void {
    useKeys();
    const zone = (fixture.nativeElement as HTMLElement).querySelector('.focus-zone')!;
    zone.dispatchEvent(new Event('focusin', { bubbles: true }));
    zone.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    fixture.detectChanges();
  }

  function saveButton(): HTMLButtonElement {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'generic-button button',
      ),
    ).find(button => button.textContent?.includes('Guardar asistencia'))!;
  }

  beforeEach(async () => {
    saveRecords.mockReset();
    saveSettings.mockClear();
    await TestBed.configureTestingModule({
      imports: [AttendanceManualPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: AttendanceSettingsStore,
          useValue: {
            settings: signal(settings),
            statuses: signal(statuses),
            activeStatuses: signal(statuses),
            groups: signal(groups),
            saveSettings,
          },
        },
        {
          provide: AttendanceService,
          useValue: {
            classDetail: () => ({
              value: signal(detail({ s2: 'absent' })),
              isLoading: signal(false),
              error: signal(undefined),
              reload: vi.fn(),
              set: vi.fn(),
            }),
            saveRecords,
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
    fixture = TestBed.createComponent(AttendanceManualPageComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.detectChanges();
  });

  function counts(): (string | undefined)[] {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('.legend .count'),
    ).map(count => count.textContent?.trim());
  }

  it('starts from the saved marks with nothing to save', () => {
    // Present, absent and the tag: nobody is present, both students are absent.
    expect(counts()).toEqual(['0', '2', '0']);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('alumnos presentes');
    expect(saveButton().disabled).toBe(true);
  });

  it('keeps marks as a draft and sends only the ones that changed', () => {
    saveRecords.mockReturnValue(of(detail({ s1: 'present', s2: 'absent' })));

    press('p');
    expect(saveRecords).not.toHaveBeenCalled();
    expect(counts()).toEqual(['1', '1', '0']);

    saveButton().click();
    fixture.detectChanges();

    expect(saveRecords).toHaveBeenCalledWith('class-1', [
      { studentId: 's1', statusId: 'present', tagIds: [], observation: null },
    ]);
    // The confirmation is a toast, not a callout in the page.
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'Asistencia guardada.',
    );
    expect(
      TestBed.inject(ToastService)
        .toasts()
        .map(toast => toast.message),
    ).toEqual(['Asistencia guardada.']);
  });

  it('sends the tags a student got together with the present mark', () => {
    saveRecords.mockReturnValue(of(detail({ s1: 'present', s2: 'absent' })));

    press('p');
    // The selection moved to the second student; go back to tag the first one.
    press('ArrowUp');
    press('t');
    saveButton().click();

    expect(saveRecords).toHaveBeenCalledWith('class-1', [
      { studentId: 's1', statusId: 'present', tagIds: ['late'], observation: null },
    ]);
  });

  it('does not send a student who is still absent as the class says', () => {
    press('a');

    expect(saveButton().disabled).toBe(true);
  });

  it('explains how to mark in a "?" next to the status labels, not in a paragraph', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.legend-group app-attendance-help')).not.toBeNull();
    expect(host.querySelector('p.hint')).toBeNull();
    expect(host.textContent).not.toContain('Hacé clic en un alumno para elegirlo');
  });

  it('keeps the state chips on the same line as the way to take attendance', () => {
    const row = (fixture.nativeElement as HTMLElement).querySelector('.method-row')!;

    expect(row.querySelector('ul.legend')).not.toBeNull();
    expect(row.querySelector('generic-segmented')).not.toBeNull();
  });

  it('always opens with the checkboxes, even when the cohort settings say keyboard', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelectorAll('generic-checkbox').length).toBeGreaterThan(0);
    expect(modeButton('Casillas').getAttribute('aria-pressed')).toBe('true');
    expect(modeButton('Teclado').getAttribute('aria-pressed')).not.toBe('true');
  });

  it('switches to the keyboard only for as long as the page is open, without touching the settings', () => {
    const host = fixture.nativeElement as HTMLElement;

    modeButton('Teclado').click();
    fixture.detectChanges();

    expect(host.querySelectorAll('generic-checkbox').length).toBe(0);
    expect(modeButton('Teclado').getAttribute('aria-pressed')).toBe('true');
    expect(saveSettings).not.toHaveBeenCalled();
  });

  it('goes back to the start without saving, the route guard asks about the draft', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
    press('p');

    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        'generic-button button',
      ),
    )
      .find(button => button.textContent?.includes('Volver'))!
      .click();

    expect(saveRecords).not.toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'attendance']);
  });
});
