import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, of } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  AttendanceClass,
  CreateAttendanceClassRequest,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceTodayCardComponent } from './attendance-today-card.component';

function attendanceClass(
  id: string,
  method: AttendanceClass['method'] = 'MANUAL',
): AttendanceClass {
  return {
    id,
    courseCohortId: 'cohort-1',
    classDate: '2026-10-15',
    method,
    status: 'OPEN',
  };
}

describe('AttendanceTodayCardComponent', () => {
  let fixture: ComponentFixture<AttendanceTodayCardComponent>;
  let router: Router;
  let existing: AttendanceClass[];
  let todayError: unknown;
  const reload = vi.fn();
  const createClass = vi.fn<
    (cohortId: string, request: CreateAttendanceClassRequest) => Observable<AttendanceClass>
  >((_cohortId, request) => of(attendanceClass('new-class', request.method)));

  function buttonWithText(text: string): HTMLElement {
    return Array.from(document.querySelectorAll<HTMLElement>('generic-button button')).find(
      button => button.textContent?.includes(text),
    )!;
  }

  beforeEach(async () => {
    existing = [];
    todayError = undefined;
    reload.mockClear();
    createClass.mockClear();
    await TestBed.configureTestingModule({
      imports: [AttendanceTodayCardComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: AttendanceSettingsStore,
          useValue: { settings: signal(undefined), activeStatuses: signal([]) },
        },
        {
          provide: AttendanceService,
          useValue: {
            classesOfDay: () => of(existing),
            classesOfDayResource: (): unknown => ({
              value: signal(existing),
              error: signal(todayError),
              isLoading: signal(false),
              reload,
            }),
            createClass,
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
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(AttendanceTodayCardComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  });

  it('explains the QR attendance next to the title of the card', () => {
    const host = fixture.nativeElement as HTMLElement;
    const labels = [...host.querySelectorAll('.title-row app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Asistencia con QR']);
  });

  it('offers every way of taking attendance while today has no class', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Todavía no tomaste asistencia');
    expect(buttonWithText('Carga manual')).toBeDefined();
    expect(buttonWithText('Código QR')).toBeDefined();
    expect(buttonWithText('QR de salida')).toBeDefined();
  });

  it('creates the class and opens the list when there is none today', () => {
    buttonWithText('Carga manual').click();
    fixture.detectChanges();

    expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'MANUAL' });
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'attendance', 'manual'], {
      queryParams: { classId: 'new-class' },
    });
  });

  it('asks before creating a second class for the same date', () => {
    existing = [attendanceClass('today-1')];

    buttonWithText('Carga manual').click();
    fixture.detectChanges();

    expect(document.body.textContent).toContain('Ya hay una clase hoy');
    expect(createClass).not.toHaveBeenCalled();
  });

  it('continues with the existing class', () => {
    existing = [attendanceClass('today-1')];
    buttonWithText('Carga manual').click();
    fixture.detectChanges();

    buttonWithText('Usar la existente').click();
    fixture.detectChanges();

    expect(createClass).not.toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'attendance', 'manual'], {
      queryParams: { classId: 'today-1' },
    });
  });

  it('creates another class when asked', () => {
    existing = [attendanceClass('today-1')];
    buttonWithText('Carga manual').click();
    fixture.detectChanges();

    buttonWithText('Crear clase').click();
    fixture.detectChanges();

    expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'MANUAL' });
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'attendance', 'manual'], {
      queryParams: { classId: 'new-class' },
    });
  });

  describe('with several classes of the same kind today', () => {
    function classRadios(): HTMLInputElement[] {
      return Array.from(
        document.querySelectorAll<HTMLInputElement>('generic-radio-group input[type="radio"]'),
      );
    }

    beforeEach(() => {
      existing = [
        { ...attendanceClass('first-manual'), status: 'CLOSED' },
        { ...attendanceClass('second-manual'), label: 'Después del descanso' },
      ];
      buttonWithText('Carga manual').click();
      fixture.detectChanges();
    });

    it('lists each class of that kind, numbered and with its state', () => {
      const text = document.body.textContent ?? '';

      const radios: HTMLInputElement[] = classRadios();

      expect(text).toContain('varias clases de este tipo');
      expect(radios.length).toBe(2);
      expect(text).toContain('Clase 1 · Carga manual');
      expect(text).toContain('Clase 2 · Carga manual · Después del descanso');
      expect(text).toContain('Cerrada');
      expect(text).toContain('En curso');
    });

    it('continues with the latest class unless another one is picked', () => {
      expect(classRadios().map(radio => radio.checked)).toEqual([false, true]);

      buttonWithText('Usar la existente').click();
      fixture.detectChanges();

      expect(router.navigate).toHaveBeenCalledWith(
        ['/courses', 'cohort-1', 'attendance', 'manual'],
        {
          queryParams: { classId: 'second-manual' },
        },
      );
    });

    it('continues with the class the professor picks', () => {
      classRadios()[0].click();
      fixture.detectChanges();

      buttonWithText('Usar la existente').click();
      fixture.detectChanges();

      expect(createClass).not.toHaveBeenCalled();
      expect(router.navigate).toHaveBeenCalledWith(
        ['/courses', 'cohort-1', 'attendance', 'manual'],
        {
          queryParams: { classId: 'first-manual' },
        },
      );
    });

    it('still creates another class when asked', () => {
      buttonWithText('Crear clase').click();
      fixture.detectChanges();

      expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'MANUAL' });
    });
  });

  it('asks nothing about which class to continue when today has only one of that kind', () => {
    existing = [attendanceClass('today-1')];
    buttonWithText('Carga manual').click();
    fixture.detectChanges();

    expect(document.querySelector('generic-radio-group')).toBeNull();
    expect(document.body.textContent).toContain('¿Querés continuar con esa o crear otra?');
  });

  it('opens a QR class labelled "QR" and goes to its panel', () => {
    buttonWithText('Código QR').click();
    fixture.detectChanges();

    expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'QR', label: 'QR' });
    expect(router.navigate).toHaveBeenCalledWith([
      '/courses',
      'cohort-1',
      'attendance',
      'qr',
      'new-class',
    ]);
  });

  it('does not count a manual class of today as an existing QR class', () => {
    existing = [attendanceClass('today-manual', 'MANUAL')];

    buttonWithText('Código QR').click();
    fixture.detectChanges();

    expect(document.body.textContent).not.toContain('Ya hay una clase hoy');
    expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'QR', label: 'QR' });
  });

  it('continues with the existing QR class when there is one', () => {
    existing = [attendanceClass('today-qr', 'QR')];
    buttonWithText('Código QR').click();
    fixture.detectChanges();

    buttonWithText('Usar la existente').click();
    fixture.detectChanges();

    expect(createClass).not.toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith([
      '/courses',
      'cohort-1',
      'attendance',
      'qr',
      'today-qr',
    ]);
  });

  it('opens an exit QR class on its own page', () => {
    buttonWithText('QR de salida').click();
    fixture.detectChanges();

    expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'QR_EXIT' });
    expect(router.navigate).toHaveBeenCalledWith([
      '/courses',
      'cohort-1',
      'attendance',
      'exit',
      'new-class',
    ]);
  });

  it('only offers to continue an exit class of the same kind', () => {
    existing = [attendanceClass('today-qr', 'QR')];

    buttonWithText('QR de salida').click();
    fixture.detectChanges();

    expect(document.body.textContent).not.toContain('Ya hay una clase hoy');
    expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'QR_EXIT' });
  });

  describe('with classes today', () => {
    function recreate(classes: AttendanceClass[]): void {
      existing = classes;
      fixture.destroy();
      fixture = TestBed.createComponent(AttendanceTodayCardComponent);
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();
    }

    it('leads back to a class still running and still offers to open another one', () => {
      recreate([{ ...attendanceClass('running-qr', 'QR'), label: 'QR' }]);
      const host = fixture.nativeElement as HTMLElement;

      expect(host.textContent).toContain('Hay una clase en curso: Código QR.');
      expect(host.querySelector('a')?.getAttribute('href')).toBe(
        '/courses/cohort-1/attendance/qr/running-qr',
      );
      expect(buttonWithText('Carga manual')).toBeDefined();
      expect(buttonWithText('Código QR')).toBeDefined();
      expect(buttonWithText('QR de salida')).toBeDefined();
    });

    it('opens another class of another kind while one is running', () => {
      recreate([{ ...attendanceClass('running-qr', 'QR'), label: 'QR' }]);

      buttonWithText('Carga manual').click();
      fixture.detectChanges();

      expect(createClass).toHaveBeenCalledWith('cohort-1', { method: 'MANUAL' });
    });

    it('asks before opening a second class of the kind that is running', () => {
      recreate([{ ...attendanceClass('running-qr', 'QR'), label: 'QR' }]);

      buttonWithText('Código QR').click();
      fixture.detectChanges();

      expect(document.body.textContent).toContain('Ya hay una clase hoy');
      expect(createClass).not.toHaveBeenCalled();
    });

    it('keeps the id of a running manual class in the link', () => {
      recreate([attendanceClass('running-manual', 'MANUAL')]);

      expect((fixture.nativeElement as HTMLElement).querySelector('a')?.getAttribute('href')).toBe(
        '/courses/cohort-1/attendance/manual?classId=running-manual',
      );
    });

    it('says the day is taken and still offers another class once every class is closed', () => {
      recreate([{ ...attendanceClass('closed-qr', 'QR'), status: 'CLOSED' }]);
      const host = fixture.nativeElement as HTMLElement;

      expect(host.textContent).toContain('Ya tomaste asistencia hoy');
      expect(buttonWithText('Código QR')).toBeDefined();
    });
  });

  it("says when it could not read today's classes and lets the professor retry or go on", () => {
    todayError = new Error('offline');
    fixture.destroy();
    fixture = TestBed.createComponent(AttendanceTodayCardComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No pudimos ver si ya hay clases hoy',
    );
    buttonWithText('Reintentar').click();
    expect(reload).toHaveBeenCalled();
    expect(buttonWithText('Código QR')).toBeDefined();
  });
});
