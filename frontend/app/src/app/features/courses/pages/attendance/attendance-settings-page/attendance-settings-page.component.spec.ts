import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject, of, tap, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { ToastService } from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceSettings,
  AttendanceAlertRule,
  AttendanceStatus,
  DEFAULT_ALERT_RULES,
  UpdateAttendanceSettingsRequest,
} from '../../../data-access/attendance/attendance.models';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceSettingsPageComponent } from './attendance-settings-page.component';
import { isDisclosureOpen } from '../../../../../testing/disclosure.testing';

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

function settings(overrides: Partial<AttendanceSettings> = {}): AttendanceSettings {
  return {
    entryMode: 'KEYS',
    nextStudentKey: 'ArrowDown',
    absenceThresholdType: 'COUNT',
    absenceThresholdCount: 3,
    absenceThresholdPercent: 25,
    qrStepSeconds: 4,
    alertRules: [...DEFAULT_ALERT_RULES],
    statuses,
    ...overrides,
  };
}

class StoreStub {
  readonly settings = signal<AttendanceSettings | undefined>(settings());
  readonly statuses = signal(statuses);
  readonly activeStatuses = signal(statuses);
  saveSettings = vi.fn<
    (request: UpdateAttendanceSettingsRequest) => Observable<AttendanceSettings>
  >(request => of({ ...request, statuses }).pipe(tap(saved => this.settings.set(saved))));
  reload = vi.fn();
  createStatus = vi.fn();
  updateStatus = vi.fn();
  deleteStatus = vi.fn();
}

describe('AttendanceSettingsPageComponent', () => {
  let fixture: ComponentFixture<AttendanceSettingsPageComponent>;
  let store: StoreStub;

  function dom(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function bodyText(): string {
    return document.body.textContent ?? '';
  }

  /** Row of an alert type, found by the name it shows. */
  function ruleRow(name: string): HTMLElement {
    return Array.from(dom().querySelectorAll<HTMLElement>('li.rule')).find(row =>
      row.querySelector('.rule-name')?.textContent?.includes(name),
    )!;
  }

  function switchFor(name: string): HTMLInputElement {
    return ruleRow(name).querySelector<HTMLInputElement>('generic-switch input')!;
  }

  function rulesWith(changes: Record<string, Partial<AttendanceAlertRule>>): AttendanceAlertRule[] {
    return DEFAULT_ALERT_RULES.map(rule => ({ ...rule, ...changes[rule.type] }));
  }

  function buttonWithText(text: string): HTMLElement {
    return Array.from(document.querySelectorAll<HTMLElement>('generic-button button')).find(
      button => button.textContent?.includes(text),
    )!;
  }

  async function create(initial: AttendanceSettings = settings()): Promise<void> {
    store = new StoreStub();
    store.settings.set(initial);
    await TestBed.configureTestingModule({
      imports: [AttendanceSettingsPageComponent],
      providers: [provideSpanishI18n(), { provide: AttendanceSettingsStore, useValue: store }],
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
    fixture = TestBed.createComponent(AttendanceSettingsPageComponent);
    fixture.detectChanges();
  }

  it('serializes rapid edits and keeps queued changes when an earlier response arrives', async () => {
    await create();
    const responses = [
      new Subject<AttendanceSettings>(),
      new Subject<AttendanceSettings>(),
      new Subject<AttendanceSettings>(),
    ];
    store.saveSettings
      .mockImplementationOnce(() => responses[0].pipe(tap(saved => store.settings.set(saved))))
      .mockImplementationOnce(() => responses[1].pipe(tap(saved => store.settings.set(saved))))
      .mockImplementationOnce(() => responses[2].pipe(tap(saved => store.settings.set(saved))));
    const select = ruleRow('Red externa').querySelector<HTMLSelectElement>('select')!;
    const setLevel = (level: string): void => {
      select.value = level;
      select.dispatchEvent(new Event('change', { bubbles: true }));
      fixture.detectChanges();
    };

    setLevel('HIGH');
    setLevel('MEDIUM');
    expect(store.saveSettings).toHaveBeenCalledTimes(1);
    responses[0].next({ ...store.saveSettings.mock.calls[0][0], statuses });
    fixture.detectChanges();
    expect(select.value).toBe('MEDIUM');
    // A third edit must build on the queued level, not the response for the first edit.
    const switches = switchFor('Red externa');
    switches.click();
    fixture.detectChanges();

    responses[0].complete();
    expect(store.saveSettings).toHaveBeenCalledTimes(2);
    responses[1].next({ ...store.saveSettings.mock.calls[1][0], statuses });
    responses[1].complete();
    expect(store.saveSettings).toHaveBeenCalledTimes(3);
    const last = store.saveSettings.mock.calls[2][0];
    const queuedRule = last.alertRules.find(rule => rule.type === 'EXTERNAL_NETWORK');
    expect(queuedRule?.level).toBe('MEDIUM');
    expect(queuedRule?.visible).toBe(false);
    responses[2].next({ ...last, statuses });
    responses[2].complete();
    fixture.detectChanges();
    const savedRule = store.settings()?.alertRules.find(rule => rule.type === 'EXTERNAL_NETWORK');
    expect(savedRule?.level).toBe('MEDIUM');
    expect(savedRule?.visible).toBe(false);
  });

  it('continues saving newer edits after a failed request', async () => {
    await create();
    const first = new Subject<AttendanceSettings>();
    store.saveSettings.mockReturnValueOnce(first);
    const select = ruleRow('Red externa').querySelector<HTMLSelectElement>('select')!;
    for (const level of ['HIGH', 'MEDIUM']) {
      select.value = level;
      select.dispatchEvent(new Event('change', { bubbles: true }));
      fixture.detectChanges();
    }
    first.error(new Error('network down'));
    fixture.detectChanges();

    expect(store.saveSettings).toHaveBeenCalledTimes(2);
    expect(select.value).toBe('MEDIUM');
    expect(store.reload).not.toHaveBeenCalled();
  });

  it('explains the statuses, the QR and the suspicion alerts beside their headings', async () => {
    await create();
    const labels = [...dom().querySelectorAll('.title-row app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual([
      'Ayuda: Estados de asistencia',
      'Ayuda: Asistencia con QR',
      'Ayuda: Alertas de sospecha',
    ]);
    expect(dom().querySelector('h3 app-help-hint')).toBeNull();
  });

  it('lists every alert type with its level and a switch', async () => {
    await create();

    expect(dom().querySelectorAll('li.rule').length).toBe(6);
    expect(ruleRow('Red externa')).toBeDefined();
    expect(switchFor('Red externa').checked).toBe(true);
  });

  it('asks before hiding an alert of the high level and saves only after confirming', async () => {
    await create();

    switchFor('Dispositivo compartido').click();
    fixture.detectChanges();

    expect(bodyText()).toContain('Se recomienda no desactivar las alertas altas');
    expect(store.saveSettings).not.toHaveBeenCalled();

    buttonWithText('Desactivar igual').click();
    fixture.detectChanges();

    expect(store.saveSettings).toHaveBeenCalledTimes(1);
    const saved = store.saveSettings.mock.calls[0][0].alertRules;
    expect(saved.find(rule => rule.type === 'SHARED_DEVICE')?.visible).toBe(false);
    expect(saved.find(rule => rule.type === 'EXTERNAL_NETWORK')?.visible).toBe(true);
    expect(
      TestBed.inject(ToastService)
        .toasts()
        .map(toast => toast.message),
    ).toEqual(['Cambios guardados. Se aplican a todo el curso.']);
  });

  it('keeps the alert visible when the dialog is cancelled', async () => {
    await create();

    switchFor('Dispositivo compartido').click();
    fixture.detectChanges();
    buttonWithText('Cancelar').click();
    fixture.detectChanges();

    expect(store.saveSettings).not.toHaveBeenCalled();
    expect(switchFor('Dispositivo compartido').checked).toBe(true);
  });

  it('hides a lower level alert without asking while another one stays visible', async () => {
    await create();

    switchFor('Red externa').click();
    fixture.detectChanges();

    expect(store.saveSettings).toHaveBeenCalledTimes(1);
    const saved = store.saveSettings.mock.calls[0][0].alertRules;
    expect(saved.find(rule => rule.type === 'EXTERNAL_NETWORK')?.visible).toBe(false);
  });

  it('warns that no alerts will be received when the last visible one is hidden', async () => {
    const hidden = rulesWith(
      Object.fromEntries(
        DEFAULT_ALERT_RULES.filter(rule => rule.type !== 'EXTERNAL_NETWORK').map(rule => [
          rule.type,
          { visible: false },
        ]),
      ),
    );
    await create(settings({ alertRules: hidden }));

    switchFor('Red externa').click();
    fixture.detectChanges();

    expect(bodyText()).toContain('No vas a recibir alertas');
    expect(store.saveSettings).not.toHaveBeenCalled();

    buttonWithText('Desactivar todas').click();
    fixture.detectChanges();

    const saved = store.saveSettings.mock.calls[0][0].alertRules;
    expect(saved.every(rule => !rule.visible)).toBe(true);
  });

  it('turns an alert back on without asking', async () => {
    await create(settings({ alertRules: rulesWith({ EXTERNAL_NETWORK: { visible: false } }) }));

    switchFor('Red externa').click();
    fixture.detectChanges();

    const saved = store.saveSettings.mock.calls[0][0].alertRules;
    expect(saved.find(rule => rule.type === 'EXTERNAL_NETWORK')?.visible).toBe(true);
  });

  it('changes the level of one alert type', async () => {
    await create();
    const select = ruleRow('Red externa').querySelector<HTMLSelectElement>('select')!;

    select.value = 'HIGH';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();

    const saved = store.saveSettings.mock.calls[0][0].alertRules;
    expect(saved.find(rule => rule.type === 'EXTERNAL_NETWORK')?.level).toBe('HIGH');
    expect(saved.find(rule => rule.type === 'SHARED_DEVICE')?.level).toBe('HIGH');
  });

  describe('QR time', () => {
    function secondsInput(): HTMLInputElement {
      return Array.from(dom().querySelectorAll('generic-input'))
        .find(host => host.textContent?.includes('Segundos hasta que cambie'))!
        .querySelector<HTMLInputElement>('input')!;
    }

    function type(value: string): void {
      const input = secondsInput();
      input.value = value;
      input.dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    }

    it('saves the seconds after the professor stops typing', async () => {
      vi.useFakeTimers();
      try {
        await create();

        type('5');
        expect(store.saveSettings).not.toHaveBeenCalled();
        vi.advanceTimersByTime(700);

        expect(store.saveSettings.mock.calls[0][0].qrStepSeconds).toBe(5);
      } finally {
        vi.useRealTimers();
      }
    });

    it('rejects a time out of range', async () => {
      vi.useFakeTimers();
      try {
        await create();

        type('2');
        vi.advanceTimersByTime(700);
        fixture.detectChanges();

        expect(store.saveSettings).not.toHaveBeenCalled();
        expect(dom().textContent).toContain('Ingresá un número entero entre 3 y 5.');
      } finally {
        vi.useRealTimers();
      }
    });
  });

  it('restores the default values and keeps how the list is marked', async () => {
    await create(
      settings({
        entryMode: 'CHECKS',
        nextStudentKey: 'Enter',
        absenceThresholdCount: 9,
        qrStepSeconds: 5,
        alertRules: rulesWith({ SHARED_DEVICE: { visible: false } }),
      }),
    );
    const reset = Array.from(dom().querySelectorAll<HTMLElement>('generic-button button')).find(
      button => button.textContent?.includes('Restablecer valores'),
    )!;

    reset.click();
    fixture.detectChanges();

    expect(store.saveSettings.mock.calls[0][0]).toEqual({
      entryMode: 'CHECKS',
      nextStudentKey: 'Enter',
      absenceThresholdType: 'COUNT',
      absenceThresholdCount: 10,
      absenceThresholdPercent: 50,
      qrStepSeconds: 4,
      alertRules: [...DEFAULT_ALERT_RULES],
    });
  });

  it('no longer configures how the list is marked', async () => {
    await create();

    expect(dom().textContent).not.toContain('Forma de marcar');
    expect(dom().textContent).not.toContain('Tecla para pasar al siguiente alumno');
  });

  it('folds the settings in three groups that start closed', async () => {
    await create();
    const groups = Array.from(dom().querySelectorAll('generic-disclosure'));

    expect(groups.length).toBe(3);
    expect(groups[0].textContent).toContain('Toma manual');
    expect(groups[1].textContent).toContain('Toma por QR');
    expect(groups[2].textContent).toContain('Alerta por faltas');
    expect(groups.every(group => !isDisclosureOpen(group))).toBe(true);
  });

  it('keeps the statuses under manual attendance and the QR time and alerts under QR', async () => {
    await create();
    const [manual, qr] = Array.from(dom().querySelectorAll('generic-disclosure'));

    expect(manual.querySelector('app-attendance-statuses-editor')).not.toBeNull();
    expect(manual.querySelector('li.rule')).toBeNull();
    expect(qr.querySelectorAll('li.rule').length).toBe(6);
    expect(qr.textContent).toContain('Cada cuántos segundos cambia el código');
  });

  describe('absence count', () => {
    function countField(): HTMLInputElement {
      const field = Array.from(dom().querySelectorAll('generic-input')).find(
        candidate => candidate.querySelector('label')?.textContent?.trim() === 'Faltas',
      )!;
      return field.querySelector('input')!;
    }

    function type(value: string): void {
      countField().value = value;
      countField().dispatchEvent(new Event('input', { bubbles: true }));
      vi.advanceTimersByTime(700);
      fixture.detectChanges();
    }

    it('has no upper bound in its label and accepts a number above 30', async () => {
      vi.useFakeTimers();
      try {
        await create();

        type('45');

        expect(dom().textContent).not.toContain('de 1 a 30');
        expect(store.saveSettings.mock.calls[0][0].absenceThresholdCount).toBe(45);
      } finally {
        vi.useRealTimers();
      }
    });

    it('only asks for a number greater than zero', async () => {
      vi.useFakeTimers();
      try {
        await create();

        type('0');

        expect(store.saveSettings).not.toHaveBeenCalled();
        expect(dom().textContent).toContain('Ingresá un número entero mayor que 0.');
      } finally {
        vi.useRealTimers();
      }
    });
  });

  it('does not offer colors and locks the name of present and absent', async () => {
    await create();
    const editor = dom().querySelector('app-attendance-statuses-editor')!;
    const names = Array.from(
      editor.querySelectorAll<HTMLInputElement>('generic-input input'),
    ).filter(input => input.maxLength === 24);

    expect(editor.querySelector('generic-select')).toBeNull();
    expect(editor.textContent).not.toContain('Color');
    expect(names.length).toBe(2);
    expect(names.every(input => input.disabled)).toBe(true);
  });

  it('asks before removing a status and does not delete it until confirmed', async () => {
    await create();
    store.deleteStatus.mockReturnValueOnce(of(undefined));
    const editor = fixture.debugElement.query(By.css('app-attendance-statuses-editor'));

    editor.triggerEventHandler('remove', 'absent');
    fixture.detectChanges();

    expect(bodyText()).toContain('¿Querés quitar el estado «Ausente»?');
    expect(store.deleteStatus).not.toHaveBeenCalled();

    buttonWithText('Quitar').click();
    fixture.detectChanges();

    expect(store.deleteStatus).toHaveBeenCalledTimes(1);
    expect(store.deleteStatus).toHaveBeenCalledWith('absent', false);
    expect(bodyText()).not.toContain('¿Querés quitar el estado');
  });

  it('keeps the status when the professor cancels the first question', async () => {
    await create();
    const editor = fixture.debugElement.query(By.css('app-attendance-statuses-editor'));

    editor.triggerEventHandler('remove', 'absent');
    fixture.detectChanges();
    buttonWithText('Cancelar').click();
    fixture.detectChanges();

    expect(store.deleteStatus).not.toHaveBeenCalled();
    expect(bodyText()).not.toContain('¿Querés quitar el estado');
  });

  it('asks again when the status already has records, and removes it when confirmed', async () => {
    await create();
    store.deleteStatus
      .mockReturnValueOnce(
        throwError(
          () => new HttpErrorResponse({ status: 409, error: { code: 'STATUS_HAS_RECORDS' } }),
        ),
      )
      .mockReturnValueOnce(of(undefined));
    const editor = fixture.debugElement.query(By.css('app-attendance-statuses-editor'));

    editor.triggerEventHandler('remove', 'absent');
    fixture.detectChanges();
    buttonWithText('Quitar').click();
    fixture.detectChanges();

    expect(store.deleteStatus).toHaveBeenCalledWith('absent', false);
    expect(bodyText()).toContain('Hay asistencias con este estado');

    buttonWithText('Quitar').click();
    fixture.detectChanges();

    expect(store.deleteStatus.mock.lastCall).toEqual(['absent', true]);
    expect(bodyText()).not.toContain('Hay asistencias con este estado');
  });

  it('keeps the status when the professor does not confirm the records warning', async () => {
    await create();
    store.deleteStatus.mockReturnValueOnce(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { code: 'STATUS_HAS_RECORDS' } }),
      ),
    );
    const editor = fixture.debugElement.query(By.css('app-attendance-statuses-editor'));

    editor.triggerEventHandler('remove', 'absent');
    fixture.detectChanges();
    buttonWithText('Quitar').click();
    fixture.detectChanges();
    buttonWithText('Cancelar').click();
    fixture.detectChanges();

    expect(store.deleteStatus).toHaveBeenCalledTimes(1);
    expect(bodyText()).not.toContain('Hay asistencias con este estado');
  });
});
