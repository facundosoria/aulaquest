import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';
import { AttendanceMark } from '../../../data-access/attendance/attendance-marks';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceAlertLevel,
  AttendanceClass,
  AttendanceClassDetail,
  AttendanceLive,
  AttendanceNetworkZone,
  AttendanceStatus,
  ATTENDANCE_LIVE_POLL_SECONDS,
} from '../../../data-access/attendance/attendance.models';
import {
  AttendanceService,
  STATIC_QR_AVAILABLE,
} from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceQrPageComponent } from './attendance-qr-page.component';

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
];

function detail(status: 'OPEN' | 'CLOSED'): AttendanceClassDetail {
  return {
    id: 'class-1',
    courseCohortId: 'cohort-1',
    classDate: '2026-10-15',
    method: 'QR',
    status,
    students: [
      { studentId: 's1', fullName: 'Ana Lopez' },
      { studentId: 's2', fullName: 'Bruno Diaz' },
    ],
  };
}

function live(overrides: Partial<AttendanceLive> = {}): AttendanceLive {
  return {
    present: 1,
    total: 2,
    classStatus: 'OPEN',
    records: [{ studentId: 's1', statusId: 'present' }],
    alerts: [
      {
        id: 'alert-1',
        type: 'EXTERNAL_NETWORK',
        level: 'LOW',
        networkZone: 'EXTERNAL',
        studentId: 's1',
        createdDatetime: '2026-10-15T12:00:00Z',
      },
    ],
    hiddenAlertsCount: 2,
    ...overrides,
  };
}

describe('AttendanceQrPageComponent', () => {
  let fixture: ComponentFixture<AttendanceQrPageComponent>;

  const liveCall =
    vi.fn<
      (
        classId: string,
        level?: AttendanceAlertLevel,
        network?: AttendanceNetworkZone,
      ) => Observable<AttendanceLive>
    >();
  const resolveAlert = vi.fn<(...args: unknown[]) => Observable<void>>(() => of(undefined));
  const closeClass = vi.fn<(id: string) => Observable<AttendanceClass>>();
  const reopenClass = vi.fn((id: string): Observable<AttendanceClass> => {
    void id;
    return of({ id: 'class-1', status: 'OPEN' } as AttendanceClass);
  });
  const qrToken = vi.fn(() => of({ token: 'abcd', expiresInSeconds: 4 }));
  const saveRecords = vi.fn((classId: string, records: unknown[]) => {
    void classId;
    void records;
    return of(detail('OPEN'));
  });

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function button(label: string): HTMLElement {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button button'),
    ).find(element => element.textContent?.includes(label))!;
  }

  function create(status: 'OPEN' | 'CLOSED' = 'OPEN', staticQrAvailable = true): void {
    TestBed.configureTestingModule({
      imports: [AttendanceQrPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: STATIC_QR_AVAILABLE, useValue: staticQrAvailable },
        {
          provide: AttendanceSettingsStore,
          useValue: {
            settings: signal(undefined),
            statuses: signal(statuses),
            activeStatuses: signal(statuses),
            groups: signal({ present: statuses[0], absent: statuses[1], tags: [] }),
          },
        },
        {
          provide: AttendanceService,
          useValue: {
            classDetail: () => ({
              value: signal(detail(status)),
              isLoading: signal(false),
              error: signal(undefined),
              reload: vi.fn(),
              set: vi.fn(),
            }),
            live: liveCall,
            resolveAlert,
            closeClass,
            reopenClass,
            saveRecords,
            qrToken,
            setStaticQr: (): Observable<void> => of(undefined),
          },
        },
      ],
    });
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
    fixture = TestBed.createComponent(AttendanceQrPageComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.detectChanges();
  }

  /** Moves the fake clock and lets the pending promises settle. */
  async function advance(milliseconds: number): Promise<void> {
    await vi.advanceTimersByTimeAsync(milliseconds);
    fixture.detectChanges();
  }

  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
  });

  beforeEach(() => {
    vi.useFakeTimers();
    liveCall.mockReset().mockReturnValue(of(live()));
    resolveAlert.mockClear();
    saveRecords.mockClear();
    closeClass.mockReset();
    reopenClass.mockClear();
  });

  it('keeps the leave confirmation from being cancelled while the class is closing', async () => {
    create();
    await advance(0);
    const closing = new Subject<AttendanceClass>();
    closeClass.mockReturnValue(closing);

    const leave = fixture.componentInstance.canLeave();
    fixture.detectChanges();
    const buttons = (): HTMLButtonElement[] =>
      Array.from(document.querySelectorAll<HTMLButtonElement>('[role="alertdialog"] button'));
    // Cancelar on the left, the destructive confirm on the right.
    buttons().at(-1)!.click();
    fixture.detectChanges();

    // The close is on its way: neither staying nor Esc may drop the navigation now.
    expect(buttons().every(button => button.disabled)).toBe(true);
    expect(leave).toBeInstanceOf(Promise);
    closing.complete();
  });

  it('polls the live state every 3 seconds while the class is open', async () => {
    create();
    await advance(0);
    expect(liveCall).toHaveBeenCalledTimes(1);

    await advance(3000);
    await advance(3000);

    expect(liveCall).toHaveBeenCalledTimes(3);
  });

  it('skips a poll tick while the previous live read is still pending', async () => {
    const pending = new Subject<ReturnType<typeof live>>();
    liveCall.mockReturnValueOnce(pending);
    create();
    await advance(0);
    expect(liveCall).toHaveBeenCalledTimes(1);

    await advance(9000);
    expect(liveCall).toHaveBeenCalledTimes(1);

    pending.next(live());
    pending.complete();
    await advance(3000);
    expect(liveCall).toHaveBeenCalledTimes(2);
  });

  it('does not poll while the tab is hidden and reads again when it comes back', async () => {
    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    create();
    await advance(0);
    expect(liveCall).toHaveBeenCalledTimes(1);

    await advance(9000);
    expect(liveCall).toHaveBeenCalledTimes(1);

    visibility.mockReturnValue('visible');
    document.dispatchEvent(new Event('visibilitychange'));
    expect(liveCall).toHaveBeenCalledTimes(2);
    visibility.mockRestore();
  });

  /** Opens the panel with its first three live reads failing, the point where it warns. */
  async function failThreeLiveReads(): Promise<void> {
    const failure = (): Observable<AttendanceLive> => throwError(() => new Error('request failed'));
    liveCall
      .mockReturnValueOnce(failure())
      .mockReturnValueOnce(failure())
      .mockReturnValueOnce(failure());
    create();
    await advance(0);
    await advance(3000);
    expect(text()).not.toContain('No se pudo actualizar la asistencia en vivo.');
    await advance(3000);
  }

  it('shows a sync warning after three failed polls and clears it after a successful refresh', async () => {
    await failThreeLiveReads();

    expect(text()).toContain('No se pudo actualizar la asistencia en vivo.');
    expect(text()).toContain('La lista puede estar desactualizada.');

    await advance(3000);

    expect(text()).not.toContain('No se pudo actualizar la asistencia en vivo.');
    expect(liveCall).toHaveBeenCalledTimes(4);
  });

  it('clears the sync warning when the manual retry succeeds', async () => {
    await failThreeLiveReads();

    expect(text()).toContain('No se pudo actualizar la asistencia en vivo.');
    button('Reintentar').click();
    await advance(0);

    expect(text()).not.toContain('No se pudo actualizar la asistencia en vivo.');
  });

  it('keeps the sync warning when the manual retry fails too', async () => {
    await failThreeLiveReads();
    liveCall.mockReturnValueOnce(throwError(() => new Error('request failed')));

    button('Reintentar').click();
    await advance(0);

    expect(liveCall).toHaveBeenCalledTimes(4);
    expect(text()).toContain('No se pudo actualizar la asistencia en vivo.');
  });

  it('warns at once when the single read of a closed class fails, without polling it', async () => {
    liveCall.mockReturnValueOnce(throwError(() => new Error('request failed')));
    create('CLOSED');
    await advance(0);
    await advance(9000);

    expect(liveCall).toHaveBeenCalledTimes(1);
    expect(text()).toContain('No se pudo actualizar la asistencia en vivo.');

    button('Reintentar').click();
    await advance(0);

    expect(text()).not.toContain('No se pudo actualizar la asistencia en vivo.');
  });

  it('reads a class that is closed once instead of polling it', async () => {
    liveCall.mockReturnValue(of(live({ classStatus: 'CLOSED' })));
    create('CLOSED');

    await advance(10_000);

    expect(liveCall).toHaveBeenCalledTimes(1);
  });

  /** The alerts open collapsed: the tests that read them open them first. */
  function openAlerts(): void {
    (
      fixture.componentInstance as unknown as { showAlerts: WritableSignal<boolean> }
    ).showAlerts.set(true);
    fixture.detectChanges();
  }

  it('stops polling once the server reports the class closed', async () => {
    liveCall.mockReturnValue(of(live({ classStatus: 'CLOSED' })));
    create();
    await advance(0);
    fixture.detectChanges();

    await advance(10_000);

    // The poll that learned the class is closed, plus the one read that replaces polling.
    expect(liveCall).toHaveBeenCalledTimes(2);
    expect(text()).toContain('Cerrada');
  });

  it('shows the alerts collapsed until the professor opens them', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.alert-list')).toBeNull();
    expect(text()).not.toContain('Se siguen registrando.');

    openAlerts();

    expect(host.querySelector('.alert-list')).not.toBeNull();
  });

  it('shows the counters, the alert with its student and the hidden alerts note', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    openAlerts();

    expect(text()).toContain('Presentes');
    expect(text()).toContain('Red externa');
    expect(text()).toContain('Ana Lopez');
    expect(text()).toContain('Hay 2 alertas ocultas por tu configuración. Se siguen registrando.');
    expect(text()).toContain('En vivo');
  });

  it('narrows only the list of alerts when a filter is chosen, never the roster', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    openAlerts();
    const host = fixture.nativeElement as HTMLElement;
    const callsBefore = liveCall.mock.calls.length;

    (
      fixture.componentInstance as unknown as { levelFilter: WritableSignal<string> }
    ).levelFilter.set('HIGH');
    fixture.detectChanges();
    await advance(0);

    // The only alert is LOW: the list of alerts empties, but the roster keeps showing it.
    expect(host.querySelector('.alert-list')).toBeNull();
    expect(host.querySelector('section.roster tbody')?.textContent).toContain('Red externa');
    // The filter is applied here, not asked of the server.
    expect(liveCall.mock.calls.slice(callsBefore).every(call => call.length === 1)).toBe(true);
  });

  describe('closing the class', () => {
    const dialog = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector(
        'generic-confirm-modal [role="alertdialog"]',
      );

    it('asks before closing the class and closes it only on confirm', async () => {
      closeClass.mockReturnValue(of({ id: 'class-1', status: 'CLOSED' } as AttendanceClass));
      create();
      await advance(0);

      button('Cerrar clase').click();
      fixture.detectChanges();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Los alumnos ya no podrán registrar su asistencia');
      expect(closeClass).not.toHaveBeenCalled();

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      await advance(0);

      expect(closeClass).toHaveBeenCalledTimes(1);
      expect(closeClass).toHaveBeenCalledWith('class-1');
    });

    it('does nothing, and never reopens it, when the class was closed meanwhile', async () => {
      create();
      await advance(0);
      button('Cerrar clase').click();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();

      // Another teacher closes the class while the question is open: the next poll says so.
      liveCall.mockReturnValue(of(live({ classStatus: 'CLOSED' })));
      await advance(3000);

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      await advance(0);

      expect(closeClass).not.toHaveBeenCalled();
      expect(reopenClass).not.toHaveBeenCalled();
    });

    it('keeps the class open when the closing is cancelled', async () => {
      create();
      await advance(0);

      button('Cerrar clase').click();
      fixture.detectChanges();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      await advance(0);

      expect(closeClass).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
    });

    it('does not ask to reopen a closed class', async () => {
      liveCall.mockReturnValue(of(live({ classStatus: 'CLOSED' })));
      create('CLOSED');
      await advance(0);

      button('Reabrir clase').click();
      await advance(0);

      expect(dialog()).toBeNull();
    });
  });

  it('sends the review of an alert once even if the button is pressed twice', async () => {
    const pending = new Subject<void>();
    resolveAlert.mockReturnValueOnce(pending);
    create();
    await advance(0);
    fixture.detectChanges();
    openAlerts();

    const confirm = button('Confirmar presente');
    confirm.click();
    fixture.detectChanges();
    expect(button('Confirmar presente').hasAttribute('disabled')).toBe(true);
    button('Confirmar presente').click();
    fixture.detectChanges();

    expect(resolveAlert).toHaveBeenCalledTimes(1);

    pending.next();
    pending.complete();
    fixture.detectChanges();
    expect(text()).not.toContain('Red externa');
  });

  it('reviews an alert and takes it off the list', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    openAlerts();

    button('Confirmar presente').click();
    fixture.detectChanges();

    expect(resolveAlert).toHaveBeenCalledWith('class-1', 'alert-1', 'CONFIRM_PRESENT', undefined);
    expect(text()).not.toContain('Red externa');
  });

  it('shows the students as a table with their status icon and their alerts', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    const rows = (fixture.nativeElement as HTMLElement).querySelectorAll('section.roster tbody tr');

    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Ana Lopez');
    expect(rows[0].querySelector('app-attendance-status-chip')?.textContent).toContain('P');
    expect(rows[0].textContent).toContain('Red externa');
    // A student nobody marked is absent, not unmarked.
    expect(rows[1].querySelector('app-attendance-status-chip')?.textContent).toContain('A');
    expect(rows[1].textContent).not.toContain('Sin marcar');
  });

  it('explains the roster in a "?" next to the status labels and not in a paragraph', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('section.roster .legend-group app-attendance-help')).not.toBeNull();
    expect(host.querySelector('section.roster p.hint')).toBeNull();
    expect(host.textContent).not.toContain('Letras:');
  });

  it('puts a dash between the name of an alert and the students involved', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    openAlerts();
    const copy = (fixture.nativeElement as HTMLElement).querySelector('.alert-copy')!;

    expect(copy.querySelector('.dash')?.textContent?.trim()).toBe('–');
    expect(copy.textContent).toContain('Red externa');
  });

  it('filters the roster by name from a search next to the state chips', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const toolbar = host.querySelector('section.roster .roster-toolbar')!;
    const field = toolbar.querySelector<HTMLInputElement>('generic-search-field input')!;

    expect(toolbar.querySelector('ul.legend')).not.toBeNull();
    field.value = 'bruno';
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();

    const rows = host.querySelectorAll('section.roster tbody tr');
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('Bruno Diaz');
  });

  it('saves the mark chosen with the keys in the table', async () => {
    create();
    await advance(0);
    fixture.detectChanges();
    const buttons = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      'section.roster .status-btn',
    );

    buttons[1].click();
    fixture.detectChanges();
    buttons[1].dispatchEvent(
      new KeyboardEvent('keydown', { key: 'p', bubbles: true, cancelable: true }),
    );
    fixture.detectChanges();

    expect(saveRecords).toHaveBeenCalledWith('class-1', [
      { studentId: 's2', statusId: 'present', tagIds: [], observation: null },
    ]);
  });

  interface PageWithMarks {
    onMarkChange(change: { studentId: string; mark: AttendanceMark }): void;
    marks(): Record<string, AttendanceMark>;
  }

  it('sends the saves one at a time, the next one starting from the edit that is pending', async () => {
    create();
    await advance(0);
    const first = new Subject<AttendanceClassDetail>();
    saveRecords.mockReturnValueOnce(first).mockReturnValueOnce(of(detail('OPEN')));
    const page = fixture.componentInstance as unknown as PageWithMarks;

    page.onMarkChange({
      studentId: 's2',
      mark: { present: false, tagIds: ['late'], observation: '' },
    });
    // The table builds the next mark from what it shows now, before the first answer arrives.
    page.onMarkChange({
      studentId: 's2',
      mark: { ...page.marks()['s2'], observation: 'Salió a las 21' },
    });

    expect(saveRecords).toHaveBeenCalledTimes(1);

    first.next(detail('OPEN'));
    first.complete();
    await advance(0);

    expect(saveRecords).toHaveBeenCalledTimes(2);
    expect(saveRecords.mock.calls[1][1]).toEqual([
      { studentId: 's2', statusId: 'absent', tagIds: ['late'], observation: 'Salió a las 21' },
    ]);
  });

  it('keeps showing a newer edit when the answer of the previous one arrives', async () => {
    create();
    await advance(0);
    const first = new Subject<AttendanceClassDetail>();
    const second = new Subject<AttendanceClassDetail>();
    saveRecords.mockReturnValueOnce(first).mockReturnValueOnce(second);
    const page = fixture.componentInstance as unknown as PageWithMarks;

    page.onMarkChange({
      studentId: 's2',
      mark: { present: false, tagIds: ['late'], observation: '' },
    });
    page.onMarkChange({
      studentId: 's2',
      mark: { ...page.marks()['s2'], observation: 'Salió a las 21' },
    });
    // The first answer is the state before the note: it must not draw over the pending edit.
    first.next(detail('OPEN'));
    first.complete();
    await advance(0);

    expect(page.marks()['s2']).toEqual({
      present: false,
      tagIds: ['late'],
      observation: 'Salió a las 21',
    });
  });

  it('goes back to what the server has when a save fails, and the queue keeps working', async () => {
    create();
    await advance(0);
    saveRecords
      .mockReturnValueOnce(throwError(() => new Error('rejected')))
      .mockReturnValueOnce(of(detail('OPEN')));
    const page = fixture.componentInstance as unknown as PageWithMarks;
    const failed = vi.spyOn(TestBed.inject(ToastService), 'error');

    page.onMarkChange({
      studentId: 's2',
      mark: { present: false, tagIds: ['late'], observation: '' },
    });
    await advance(0);

    expect(page.marks()['s2'].tagIds).toEqual([]);
    // The page tells why: the request skips the global toast.
    expect(failed).toHaveBeenCalledTimes(1);

    page.onMarkChange({ studentId: 's2', mark: { present: true, tagIds: [], observation: '' } });
    await advance(0);

    expect(saveRecords).toHaveBeenCalledTimes(2);
  });

  it('tells the students to use the wifi of the university on the projector view', async () => {
    create();
    await advance(0);
    clickButton('Proyectar QR');

    expect(text()).toContain('usá el wifi de la facultad');
  });

  it('does not show names or alerts on the projector view', async () => {
    create();
    await advance(0);
    clickButton('Proyectar QR');

    const projected = projector()?.textContent ?? '';
    expect(projected).not.toContain('Ana Lopez');
    expect(projected).not.toContain('Red externa');
    expect(projected).toContain('Presentes');
  });

  it('shows the projector over the page and leaves it with its own button', async () => {
    create();
    await advance(0);
    clickButton('Proyectar QR');

    expect(projector()).not.toBeNull();
    clickButton('Salir de pantalla completa');
    expect(projector()).toBeNull();
  });

  it('does not offer the projector for a closed class', async () => {
    liveCall.mockReturnValue(of(live({ classStatus: 'CLOSED' })));
    create('CLOSED');
    await advance(0);

    expect(buttonWith('Proyectar QR')).toBeUndefined();
  });

  it('only says the fixed QR is coming while the backend cannot keep it', async () => {
    create('OPEN', false);
    await advance(0);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    clickButton('Proyectar QR');
    clickButton('Dejar QR fijo');

    expect(text()).not.toContain('¿Dejar el QR fijo?');
    expect(buttonWith('Dejar QR fijo')).toBeDefined();
    expect(info.mock.calls[0]?.[0]).toBe('Disponible pronto');
  });

  it('asks before leaving the code fixed and can make it rotate again at once', async () => {
    create();
    await advance(0);
    clickButton('Proyectar QR');
    clickButton('Dejar QR fijo');

    expect(text()).toContain('¿Dejar el QR fijo?');
    clickButton('Dejar fijo');

    expect(text()).toContain('QR fijo');
    expect(buttonWith('Volver al QR que cambia')).toBeDefined();
    clickButton('Volver al QR que cambia');
    expect(buttonWith('Dejar QR fijo')).toBeDefined();
  });

  it('goes back to the rotating code once the class closes', async () => {
    create();
    await advance(0);
    clickButton('Proyectar QR');
    clickButton('Dejar QR fijo');
    clickButton('Dejar fijo');
    expect(text()).toContain('QR fijo');

    liveCall.mockReturnValue(of(live({ classStatus: 'CLOSED' })));
    await advance(ATTENDANCE_LIVE_POLL_SECONDS * 1000);
    liveCall.mockReturnValue(of(live({ classStatus: 'OPEN' })));
    await advance(ATTENDANCE_LIVE_POLL_SECONDS * 1000);

    expect(text()).not.toContain('QR fijo');
  });

  it('leaves the browser full screen when the projector closed before it was granted', async () => {
    let grant: () => void = () => undefined;
    const root = document.documentElement;
    const exitFullscreen = vi.fn(() => Promise.resolve());
    let fullscreenElement: Element | null = null;
    Object.defineProperty(root, 'requestFullscreen', {
      configurable: true,
      value: (): Promise<void> =>
        new Promise<void>(resolve => {
          grant = (): void => {
            fullscreenElement = root;
            resolve();
          };
        }),
    });
    Object.defineProperty(document, 'fullscreenElement', {
      configurable: true,
      get: () => fullscreenElement,
    });
    Object.defineProperty(document, 'exitFullscreen', {
      configurable: true,
      value: exitFullscreen,
    });
    try {
      create();
      await advance(0);
      clickButton('Proyectar QR');
      clickButton('Salir de pantalla completa');

      grant();
      await advance(0);

      expect(exitFullscreen).toHaveBeenCalledTimes(1);
    } finally {
      delete (root as unknown as Record<string, unknown>)['requestFullscreen'];
      delete (document as unknown as Record<string, unknown>)['fullscreenElement'];
      delete (document as unknown as Record<string, unknown>)['exitFullscreen'];
    }
  });

  function projector(): Element | null {
    return (fixture.nativeElement as HTMLElement).querySelector('app-attendance-qr-projector');
  }

  function buttonWith(label: string): HTMLButtonElement | undefined {
    return [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      button => button.textContent?.trim() === label,
    );
  }

  function clickButton(label: string): void {
    const button = buttonWith(label);
    if (!button) throw new Error(`No button «${label}»`);
    button.click();
    fixture.detectChanges();
  }
});
