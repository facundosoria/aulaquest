import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../testing/dom.testing';
import { CourseLookupService } from '../../../admin/data-access/course-lookup.service';
import { UserLookup, UserLookupService } from '../../../admin/data-access/user-lookup.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CourseCalibration } from '../../data-access/ia-governance.models';
import { IaGovernanceService } from '../../data-access/ia-governance.service';
import { CourseCalibrationPageComponent } from './course-calibration-page.component';

const CALIBRATION: CourseCalibration = {
  courseId: 'course-1',
  status: 'NO_CALIBRADA',
  lastDeviationScore: 12.5,
  approvedAt: null,
  approvedByDocenteId: null,
  courseStatus: 'DRAFT',
  startsAt: '2026-03-15T09:00:00Z',
  titularDocenteId: 'docente-1',
  updatedAt: '2026-03-08T05:30:00Z',
};

class IaGovernanceServiceStub {
  readonly valueSignal = signal<CourseCalibration | undefined>(CALIBRATION);
  readonly isLoadingSignal = signal(false);
  readonly errorSignal = signal<unknown>(undefined);

  reloadCalled = false;

  /**
   * Kept unevaluated on purpose: the real `httpResource` reads the request
   * function lazily, so calling it here would hit `courseId` before the router
   * binds the route parameter.
   */
  private courseIdFn: () => string | null = () => null;

  /** Course the page asked for, read after the input has been bound. */
  requestedCourseId(): string | null {
    return this.courseIdFn();
  }

  calibrationResource(
    courseId: () => string | null,
  ): HttpResourceRef<CourseCalibration | undefined> {
    this.courseIdFn = courseId;

    return {
      // Like the real httpResource of Angular 22, value() throws while the resource is in error.
      value: () => {
        if (this.errorSignal()) {
          throw new Error('Resource is currently in an error state');
        }
        return this.valueSignal();
      },
      hasValue: () => !this.errorSignal() && this.valueSignal() !== undefined,
      isLoading: this.isLoadingSignal,
      error: this.errorSignal,
      status: signal('resolved'),
      reload: () => {
        this.reloadCalled = true;
        return true;
      },
      destroy: () => void 0,
      set: () => void 0,
      update: () => void 0,
    } as unknown as HttpResourceRef<CourseCalibration | undefined>;
  }
}

class CourseLookupStub {
  readonly requested: string[] = [];

  request(ids: Iterable<string>): void {
    this.requested.push(...ids);
  }

  label(id: string): string {
    return id === 'course-1' ? 'Programación IV - 2026' : 'Curso sin nombre';
  }
}

class UserLookupStub {
  readonly requested: string[] = [];
  readonly users = signal<ReadonlyMap<string, UserLookup>>(new Map());
  readonly unknown = signal<ReadonlySet<string>>(new Set());
  readonly failed = signal<ReadonlySet<string>>(new Set());

  request(ids: Iterable<string>): void {
    this.requested.push(...ids);
  }
}

function httpError(status: number): HttpErrorResponse {
  return new HttpErrorResponse({ status, url: '/api/notifications/admin/courses/course-1' });
}

describe('CourseCalibrationPageComponent', () => {
  let fixture: ComponentFixture<CourseCalibrationPageComponent>;
  let serviceStub: IaGovernanceServiceStub;
  let courseLookup: CourseLookupStub;
  let userLookup: UserLookupStub;

  beforeEach(async () => {
    serviceStub = new IaGovernanceServiceStub();
    courseLookup = new CourseLookupStub();
    userLookup = new UserLookupStub();

    await TestBed.configureTestingModule({
      imports: [CourseCalibrationPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: IaGovernanceService, useValue: serviceStub },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    })
      .overrideComponent(CourseCalibrationPageComponent, {
        set: {
          providers: [
            { provide: CourseLookupService, useValue: courseLookup },
            { provide: UserLookupService, useValue: userLookup },
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(CourseCalibrationPageComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
  });

  it('reads the calibration of the course named by the route', () => {
    expect(serviceStub.requestedCourseId()).toBe('course-1');
  });

  it('names the course instead of showing its id', () => {
    expect(courseLookup.requested).toContain('course-1');
    expect(textOf(fixture)).toContain('Programación IV - 2026');
    expect(textOf(fixture)).not.toContain('course-1');
  });

  it('names the docentes instead of showing their ids', () => {
    serviceStub.valueSignal.set({
      ...CALIBRATION,
      status: 'APROBADA',
      approvedAt: '2026-03-10T12:00:00Z',
      approvedByDocenteId: 'docente-2',
    });
    fixture.detectChanges();
    expect(userLookup.requested).toContain('docente-1');
    expect(userLookup.requested).toContain('docente-2');
    expect(textOf(fixture)).toContain('...');

    userLookup.users.set(
      new Map([
        ['docente-1', { id: 'docente-1', firstNames: 'Ana', lastNames: 'Pérez', email: null }],
      ]),
    );
    userLookup.unknown.set(new Set(['docente-2']));
    fixture.detectChanges();

    const text = textOf(fixture);
    expect(text).toContain('Ana Pérez');
    expect(text).toContain('Docente sin nombre');
    expect(text).not.toContain('docente-1');
    expect(text).not.toContain('docente-2');
  });

  it('renders the calibration status and the projected lifecycle status', () => {
    expect(fixture.componentInstance.statusLabel()).toBe('Sin calibrar');
    expect(fixture.componentInstance.statusView().tone).toBe('danger');
    expect(textOf(fixture)).toContain('En preparación');
  });

  it('shows an approved calibration as a success', () => {
    serviceStub.valueSignal.set({ ...CALIBRATION, status: 'APROBADA' });
    fixture.detectChanges();

    expect(fixture.componentInstance.statusView().tone).toBe('success');
    expect(fixture.componentInstance.statusLabel()).toBe('Aprobada');
  });

  it('explains the 403 a docente gets instead of showing a generic failure', () => {
    serviceStub.errorSignal.set(httpError(403));
    serviceStub.valueSignal.set(undefined);
    fixture.detectChanges();

    expect(fixture.componentInstance.isForbidden()).toBe(true);
    expect(textOf(fixture)).toContain('reservada a los administradores');
  });

  it('treats a course with no projection as empty, not as an error', () => {
    serviceStub.errorSignal.set(httpError(404));
    serviceStub.valueSignal.set(undefined);
    fixture.detectChanges();

    expect(fixture.componentInstance.isNotFound()).toBe(true);
    expect(fixture.componentInstance.isForbidden()).toBe(false);
    expect(textOf(fixture)).toContain('Sin datos de calibración');
  });

  it('shows the failure, not the previous card, when a loaded projection fails to reload', () => {
    serviceStub.errorSignal.set(httpError(500));
    fixture.detectChanges();

    expect(fixture.componentInstance.calibration()).toBeUndefined();
    expect(textOf(fixture)).not.toContain('Aprobada');
    expect((fixture.nativeElement as HTMLElement).querySelector('.calibration-card')).toBeNull();
  });

  it('offers a retry on any other failure', () => {
    serviceStub.errorSignal.set(httpError(500));
    serviceStub.valueSignal.set(undefined);
    fixture.detectChanges();

    expect(fixture.componentInstance.isForbidden()).toBe(false);
    expect(fixture.componentInstance.isNotFound()).toBe(false);

    fixture.componentInstance.onRetry();

    expect(serviceStub.reloadCalled).toBe(true);
  });

  it('keeps the old failure out of sight under the page loading while a retry runs', () => {
    // Angular keeps error() during the retry until the new read settles.
    serviceStub.errorSignal.set(httpError(500));
    serviceStub.valueSignal.set(undefined);
    serviceStub.isLoadingSignal.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[role="alert"]')).toBeNull();
    expect(host.querySelector('generic-page-loading')!.textContent).toContain(
      'Cargando el estado de calibración...',
    );

    serviceStub.isLoadingSignal.set(false);
    fixture.detectChanges();
    expect(host.querySelector('[role="alert"]')).not.toBeNull();
  });
});

describe('CourseCalibrationPageComponent in English', () => {
  let fixture: ComponentFixture<CourseCalibrationPageComponent>;
  let serviceStub: IaGovernanceServiceStub;
  let userLookup: UserLookupStub;

  beforeEach(async () => {
    serviceStub = new IaGovernanceServiceStub();
    userLookup = new UserLookupStub();

    await TestBed.configureTestingModule({
      imports: [CourseCalibrationPageComponent],
      providers: [
        provideRouter([]),
        provideEnglishI18n(),
        { provide: IaGovernanceService, useValue: serviceStub },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    })
      .overrideComponent(CourseCalibrationPageComponent, {
        set: {
          providers: [
            { provide: CourseLookupService, useValue: new CourseLookupStub() },
            { provide: UserLookupService, useValue: userLookup },
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(CourseCalibrationPageComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
  });

  it('renders the calibration card in English', () => {
    const text = textOf(fixture);

    expect(fixture.componentInstance.statusLabel()).toBe('Not calibrated');
    expect(text).toContain('Course calibration');
    expect(text).toContain('Last measured deviation');
    expect(text).toContain('In preparation');
    expect(text).toContain('Not approved');
    expect(text).not.toContain('Sin calibrar');
    expect(text).not.toContain('iaGovernance.');
  });

  it('names an unknown docente in English', () => {
    userLookup.unknown.set(new Set(['docente-1']));
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Unnamed teacher');
  });

  it('explains the 403 and the missing projection in English', () => {
    serviceStub.valueSignal.set(undefined);
    serviceStub.errorSignal.set(httpError(403));
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('reserved for platform administrators');

    serviceStub.errorSignal.set(httpError(404));
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('No calibration data');
  });

  it('tells a network failure from a server failure in English', () => {
    serviceStub.valueSignal.set(undefined);
    serviceStub.errorSignal.set(httpError(0));
    fixture.detectChanges();
    expect(textOf(fixture)).toContain("We couldn't reach the calibration server");

    serviceStub.errorSignal.set(httpError(500));
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('The calibration server is not responding');
  });
});

describe('CourseCalibrationPageComponent alerts link', () => {
  function render(canSeeAlerts: boolean): HTMLElement {
    TestBed.configureTestingModule({
      imports: [CourseCalibrationPageComponent],
      providers: [
        provideRouter([]),
        provideEnglishI18n(),
        { provide: IaGovernanceService, useValue: new IaGovernanceServiceStub() },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'manageAlertThresholds' && canSeeAlerts,
          },
        },
      ],
    }).overrideComponent(CourseCalibrationPageComponent, {
      set: {
        providers: [
          { provide: CourseLookupService, useValue: new CourseLookupStub() },
          { provide: UserLookupService, useValue: new UserLookupStub() },
        ],
      },
    });
    const fixture = TestBed.createComponent(CourseCalibrationPageComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('offers the alerts screen to who can open it', () => {
    expect(textOf(render(true))).toContain('See all alerts');
  });

  it('keeps the alerts link from a teacher, whose role cannot open that screen', () => {
    expect(textOf(render(false))).not.toContain('See all alerts');
  });
});
