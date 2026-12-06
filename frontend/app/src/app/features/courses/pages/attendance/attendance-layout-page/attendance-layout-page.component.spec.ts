import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import {
  AttendanceLayoutPageComponent,
  attendanceLayoutMode,
} from './attendance-layout-page.component';

@Component({ standalone: true, template: '' })
class DummyRouteComponent {}

/** The parts of the settings store the shell reads. */
class StoreStub {
  readonly cohortId = signal<string | undefined>(undefined);
  readonly isLoading = signal(false);
  readonly settings = signal<unknown>(null);
  readonly hasError = signal(false);
}

/** Today's classes as the card reads them: none, loaded. */
function emptyTodayResource(): {
  value: ReturnType<typeof signal<never[]>>;
  error: ReturnType<typeof signal<undefined>>;
  isLoading: ReturnType<typeof signal<boolean>>;
  reload: () => boolean;
} {
  return {
    value: signal<never[]>([]),
    error: signal<undefined>(undefined),
    isLoading: signal(false),
    reload: () => true,
  };
}

describe('AttendanceLayoutPageComponent', () => {
  let fixture: ComponentFixture<AttendanceLayoutPageComponent>;
  let store: StoreStub;

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    store = new StoreStub();
    await TestBed.configureTestingModule({
      imports: [AttendanceLayoutPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([{ path: 'courses/:cohortId/attendance', component: DummyRouteComponent }]),
        {
          provide: AttendanceService,
          useValue: { classesOfDayResource: emptyTodayResource },
        },
      ],
    })
      .overrideComponent(AttendanceLayoutPageComponent, {
        set: { providers: [{ provide: AttendanceSettingsStore, useValue: store }] },
      })
      .compileComponents();
    TestBed.inject(CohortContextFacade).setMembership({
      courseCohortId: 'cohort-1',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    fixture = TestBed.createComponent(AttendanceLayoutPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
  });

  it("puts today's class above the views and leaves the settings as the header action", () => {
    const action = host().querySelector('.tab-header-actions a');
    const tabs = Array.from(host().querySelectorAll('generic-nav-tabs a')).map(link =>
      link.textContent?.trim(),
    );

    expect(host().textContent).toContain('Asistencias');
    expect(action?.textContent).toContain('Configuración');
    expect(host().querySelector('app-attendance-today-card')).not.toBeNull();
    expect(tabs).toEqual(['Historial y alertas', 'Ranking']);
  });

  it('marks the history as the current view when no other one is open', () => {
    const current = Array.from(host().querySelectorAll('generic-nav-tabs a')).map(link =>
      link.getAttribute('aria-current'),
    );

    expect(current).toEqual(['page', null]);
  });

  it('explains the attendance percentage next to the title, not inside it', () => {
    const labels = [...host().querySelectorAll('.tab-header-title-row app-help-hint button')].map(
      button => button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Porcentaje de asistencia']);
    expect(host().querySelector('generic-title app-help-hint')).toBeNull();
  });

  it('tells the settings store which cohort to load', () => {
    expect(store.cohortId()).toBe('cohort-1');
  });
});

let classPageCreations = 0;

@Component({ standalone: true, template: 'class page' })
class CountingClassPageComponent {
  constructor() {
    classPageCreations++;
  }
}

describe('AttendanceLayoutPageComponent routing', () => {
  it('creates the page of a class once when it leaves the history for it', async () => {
    classPageCreations = 0;
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([
          {
            path: 'courses/:cohortId/attendance',
            component: AttendanceLayoutPageComponent,
            children: [
              { path: 'history', component: DummyRouteComponent },
              { path: 'qr/:classId', component: CountingClassPageComponent },
            ],
          },
        ]),
        { provide: AttendanceService, useValue: { classesOfDayResource: emptyTodayResource } },
      ],
    }).overrideComponent(AttendanceLayoutPageComponent, {
      set: { providers: [{ provide: AttendanceSettingsStore, useValue: new StoreStub() }] },
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/courses/cohort-1/attendance/history');
    expect(harness.routeNativeElement?.querySelector('app-attendance-today-card')).not.toBeNull();

    await harness.navigateByUrl('/courses/cohort-1/attendance/qr/class-1');

    expect(classPageCreations).toBe(1);
    expect(harness.routeNativeElement?.querySelector('app-attendance-today-card')).toBeNull();
  });
});

describe('attendanceLayoutMode', () => {
  it("shows the views under today's class on the history, the ranking and the root", () => {
    expect(attendanceLayoutMode('history')).toBe('browse');
    expect(attendanceLayoutMode('ranking')).toBe('browse');
    expect(attendanceLayoutMode(undefined)).toBe('browse');
  });

  it('gives a class being taken the whole width', () => {
    expect(attendanceLayoutMode('qr/:classId')).toBe('class');
    expect(attendanceLayoutMode('manual')).toBe('class');
    expect(attendanceLayoutMode('exit/:classId')).toBe('class');
  });

  it('tells the settings apart', () => {
    expect(attendanceLayoutMode('settings')).toBe('settings');
  });
});
