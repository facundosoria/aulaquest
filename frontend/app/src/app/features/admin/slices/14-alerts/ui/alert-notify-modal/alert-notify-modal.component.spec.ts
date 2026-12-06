import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { HttpGenericService } from '../../../../../../core/http';
import {
  provideEnglishI18n,
  provideSpanishI18n,
  provideSwitchableI18n,
} from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n';
import {
  AffectedStudentItem,
  Alert,
  AlertNotificationRequest,
} from '../../data-access/alerts.models';
import { AlertNotifyModalComponent } from './alert-notify-modal.component';

describe('AlertNotifyModalComponent', () => {
  let component: AlertNotifyModalComponent;
  let fixture: ComponentFixture<AlertNotifyModalComponent>;
  let httpSpy: Pick<HttpGenericService, 'get' | 'post'>;

  const mockAlert: Alert = {
    id: 'al-1',
    thresholdId: 'th-1',
    indicator: 'HIGH_RISK_STUDENTS_RATE',
    courseId: 'CURS-2W2',
    currentValue: 35,
    status: 'ACTIVE',
    triggeredAt: '2026-10-15T10:00:00Z',
    resolvedAt: null,
    details: 'Se superó el umbral de alumnos en alto riesgo.',
  };

  const mockStudents: AffectedStudentItem[] = [
    { id: 'stu-1', name: 'Ana Gómez', riskTone: 'danger', riskLabel: 'Alto riesgo' },
    { id: 'stu-2', name: 'Carlos Díaz', riskTone: 'danger', riskLabel: 'Alto riesgo' },
    { id: 'stu-3', name: 'Lucía Fernández', riskTone: 'danger', riskLabel: 'Alto riesgo' },
  ];

  beforeEach(async () => {
    httpSpy = { get: vi.fn(), post: vi.fn() };
    vi.mocked(httpSpy.get).mockReturnValue(
      of({
        courseId: 'CURS-2W2',
        students: [
          {
            courseId: 'CURS-2W2',
            studentId: 'stu-1',
            lastActivityAt: null,
            attempts: 5,
            passed: 1,
            failed: 4,
            livesExhausted: 2,
            riskLevel: 'RED',
            riskFactors: 'FALLOS',
            riskComputedAt: '2026-10-15T09:00:00Z',
            previousRiskLevel: 'YELLOW',
          },
        ],
        riskDistribution: { RED: 1 },
        courseApprovalRate: 40,
        freshness: { asOf: null, stale: false, thresholdMinutes: 15, sources: [] },
      }),
    );

    await TestBed.configureTestingModule({
      imports: [AlertNotifyModalComponent],
      providers: [provideSpanishI18n(), { provide: HttpGenericService, useValue: httpSpy }],
    }).compileComponents();

    fixture = TestBed.createComponent(AlertNotifyModalComponent);
    component = fixture.componentInstance;
  });

  it('renders modal when open is true', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const modal = root.querySelector('generic-modal');
    expect(modal).toBeTruthy();
    expect(modal?.querySelector('[role="dialog"]')?.getAttribute('aria-label')).toBe(
      'Notificar alumnos en riesgo',
    );
    // Bound, not a static attribute: no native tooltip over the whole dialog.
    expect(modal?.hasAttribute('title')).toBe(false);
  });

  it('shows the course of the alert by its name, never by its identifier', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Programación IV');
    expect(root.textContent).not.toContain('CURS-2W2');
  });

  it('says the course has no name when it cannot be read, instead of showing its identifier', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Curso sin nombre');
    expect(root.textContent).not.toContain('CURS-2W2');
  });

  it('displays affected student names and never shows raw UUIDs', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('affectedStudents', mockStudents);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const studentItems = root.querySelectorAll('.student-item');

    expect(studentItems.length).toBe(3);
    expect(studentItems[0].textContent).toContain('Ana Gómez');
    expect(studentItems[1].textContent).toContain('Carlos Díaz');
    expect(studentItems[2].textContent).toContain('Lucía Fernández');

    // Strict CA2 verification: raw IDs must never appear in DOM text
    expect(root.textContent).not.toContain('stu-1');
    expect(root.textContent).not.toContain('stu-2');
    expect(root.textContent).not.toContain('stu-3');
  });

  it('emits confirmed event with student IDs and typed reason on submit', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('affectedStudents', mockStudents);
    fixture.detectChanges();
    component.reason.set('Por favor asistan a la clase de apoyo el viernes.');
    fixture.detectChanges();

    let capturedRequest: AlertNotificationRequest | undefined;
    component.confirmed.subscribe((req: AlertNotificationRequest) => {
      capturedRequest = req;
    });

    component.submit();

    expect(capturedRequest).toEqual({
      studentIds: ['stu-1', 'stu-2', 'stu-3'],
      reason: 'Por favor asistan a la clase de apoyo el viernes.',
    });
  });

  it('emits closed event when closing the modal', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.detectChanges();

    let closed = false;
    component.closed.subscribe(() => {
      closed = true;
    });

    component.close();
    expect(closed).toBe(true);
  });

  it('does not emit closed when a submission is in flight', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('sending', true);
    fixture.detectChanges();

    let closed = false;
    component.closed.subscribe(() => {
      closed = true;
    });

    component.close();
    expect(closed).toBe(false);
  });

  it('fetches cohort students from teacher panel when no explicit list is provided', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('affectedStudents', null);
    fixture.detectChanges();

    expect(httpSpy.get).toHaveBeenCalledWith(
      '/backoffice/reports/courses/CURS-2W2/teacher',
      expect.any(Object),
    );
  });

  it('handles error gracefully when cohort students request fails', () => {
    vi.mocked(httpSpy.get).mockReturnValue(throwError(() => new Error('Network error')));

    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('affectedStudents', null);
    fixture.detectChanges();

    expect(component.isLoadingStudents()).toBe(false);
    expect(component.loadedStudents().length).toBe(0);
  });

  it('never notifies the whole cohort because the students could not be read', () => {
    vi.mocked(httpSpy.get).mockReturnValue(throwError(() => new Error('Network error')));
    const emitted: unknown[] = [];
    component.confirmed.subscribe(payload => emitted.push(payload));

    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('alert', mockAlert);
    fixture.componentRef.setInput('affectedStudents', null);
    fixture.detectChanges();

    const text = document.body.textContent ?? '';
    expect(component.studentsLoadFailed()).toBe(true);
    expect(text).toContain('No se pudieron cargar los alumnos afectados');
    expect(text).not.toContain('Se notificará a los alumnos activos de la cohorte');
    expect(component.canSend()).toBe(false);
    component.submit();
    expect(emitted).toEqual([]);

    // A retry that reads them lets the notice go to those students only.
    vi.mocked(httpSpy.get).mockReturnValue(
      of({
        courseId: 'CURS-2W2',
        students: [
          {
            courseId: 'CURS-2W2',
            studentId: 'stu-1',
            lastActivityAt: null,
            attempts: 5,
            passed: 1,
            failed: 4,
            livesExhausted: 2,
            riskLevel: 'RED',
            riskFactors: 'FALLOS',
            riskComputedAt: '2026-10-15T09:00:00Z',
            previousRiskLevel: 'YELLOW',
          },
        ],
        riskDistribution: { RED: 1 },
        courseApprovalRate: 40,
        freshness: { asOf: null, stale: false, thresholdMinutes: 15, sources: [] },
      }),
    );
    component.retryStudents();
    fixture.detectChanges();

    expect(component.canSend()).toBe(true);
    component.submit();
    expect(emitted).toEqual([{ studentIds: ['stu-1'], reason: undefined }]);
  });

  it('names the course in the subtitle, and the global scope, in Spanish', () => {
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    fixture.componentRef.setInput('alert', mockAlert);
    expect(component.modalSubtitle()).toBe('Curso: Programación IV');

    fixture.componentRef.setInput('alert', { ...mockAlert, courseId: null });
    expect(component.modalSubtitle()).toBe('Alcance: Global');
  });
});

describe('AlertNotifyModalComponent in English', () => {
  const alert: Alert = {
    id: 'al-1',
    thresholdId: 'th-1',
    indicator: 'INACTIVITY_DAYS',
    courseId: 'CURS-2W2',
    currentValue: 12,
    status: 'ACTIVE',
    triggeredAt: '2026-10-15T10:00:00Z',
    resolvedAt: null,
    details: '',
  };

  it('says the subtitle, the indicator, the unit and the student risk in English', async () => {
    const httpSpy: Pick<HttpGenericService, 'get' | 'post'> = { get: vi.fn(), post: vi.fn() };
    vi.mocked(httpSpy.get).mockReturnValue(
      of({
        courseId: 'CURS-2W2',
        students: [
          {
            courseId: 'CURS-2W2',
            studentId: 'stu-1',
            lastActivityAt: null,
            attempts: 5,
            passed: 1,
            failed: 4,
            livesExhausted: 2,
            riskLevel: 'RED',
            riskFactors: 'FALLOS',
            riskComputedAt: '2026-10-15T09:00:00Z',
            previousRiskLevel: 'YELLOW',
          },
        ],
        riskDistribution: { RED: 1 },
        courseApprovalRate: 40,
        freshness: { asOf: null, stale: false, thresholdMinutes: 15, sources: [] },
      }),
    );
    await TestBed.configureTestingModule({
      imports: [AlertNotifyModalComponent],
      providers: [provideEnglishI18n(), { provide: HttpGenericService, useValue: httpSpy }],
    }).compileComponents();
    const fixture = TestBed.createComponent(AlertNotifyModalComponent);
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programming IV']]));
    fixture.componentRef.setInput('alert', alert);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    const component = fixture.componentInstance;

    expect(component.modalSubtitle()).toBe('Course: Programming IV');
    expect(component.indicatorLabel()).toBe('Days of inactivity');
    expect(component.metricValue()).toBe('12 days');
    expect(component.affectedStudentsList().map(student => student.riskLabel)).toEqual([
      'High risk',
    ]);

    fixture.componentRef.setInput('alert', { ...alert, courseId: null });
    expect(component.modalSubtitle()).toBe('Scope: Global');
  });
});

describe('AlertNotifyModalComponent language switch', () => {
  it('re-words the value and its unit when the language changes with the modal open', async () => {
    const httpSpy: Pick<HttpGenericService, 'get' | 'post'> = { get: vi.fn(), post: vi.fn() };
    vi.mocked(httpSpy.get).mockReturnValue(
      of({
        courseId: 'CURS-2W2',
        students: [
          {
            courseId: 'CURS-2W2',
            studentId: 'stu-1',
            lastActivityAt: null,
            attempts: 2,
            passed: 1,
            failed: 1,
            livesExhausted: 0,
            riskLevel: null,
            riskFactors: '',
            riskComputedAt: '2026-10-15T09:00:00Z',
            previousRiskLevel: null,
          },
        ],
        riskDistribution: {},
        courseApprovalRate: 50,
        freshness: { asOf: null, stale: false, thresholdMinutes: 15, sources: [] },
      }),
    );
    await TestBed.configureTestingModule({
      imports: [AlertNotifyModalComponent],
      providers: [provideSwitchableI18n(), { provide: HttpGenericService, useValue: httpSpy }],
    }).compileComponents();
    const fixture = TestBed.createComponent(AlertNotifyModalComponent);
    fixture.componentRef.setInput('alert', {
      id: 'al-1',
      thresholdId: 'th-1',
      indicator: 'INACTIVITY_DAYS',
      courseId: 'CURS-2W2',
      currentValue: 12,
      status: 'ACTIVE',
      triggeredAt: '2026-10-15T10:00:00Z',
      resolvedAt: null,
      details: '',
    } satisfies Alert);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    const component = fixture.componentInstance;
    expect(component.metricValue()).toBe('12 días');
    expect(component.affectedStudentsList().map(student => student.riskLabel)).toEqual(['1 fallo']);

    await TestBed.inject(I18nPort).setLang('en');

    expect(component.metricValue()).toBe('12 days');
    expect(component.affectedStudentsList().map(student => student.riskLabel)).toEqual([
      '1 failure',
    ]);
  });
});
