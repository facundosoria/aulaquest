import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, Subject, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ReportExportTracker } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export-tracker.service';
import type {
  OrganizationSummaryCourse,
  ReportExportJob,
  ReportExportRequest,
} from '../../../admin/slices/07-admin-dashboard-shell/services/report-export.models';
import {
  OrganizationSummaryCoursesService,
  isoDay,
} from '../../data-access/organization-summary-report';
import { OrganizationPeriodReportSectionComponent } from './organization-period-report-section.component';

/** A course that starts today, inside the default period (the last thirty days). */
const COURSE: OrganizationSummaryCourse = {
  id: 'cohort-1',
  name: 'Programación IV',
  startDate: isoDay(new Date()),
};

/** A course that ended long before the default period. */
const OLD_COURSE: OrganizationSummaryCourse = {
  id: 'cohort-0',
  name: 'Programación I',
  startDate: '2020-03-01',
  endDate: '2020-07-31',
};

function job(overrides: Partial<ReportExportJob> = {}): ReportExportJob {
  return {
    jobId: 'job-1',
    status: 'PENDING',
    exportType: 'ORGANIZATION_SUMMARY',
    format: 'PDF',
    courseId: null,
    downloadUrl: null,
    expiresAt: null,
    createdAt: null,
    completedAt: null,
    errorMessage: null,
    ...overrides,
  };
}

describe('OrganizationPeriodReportSectionComponent', () => {
  let fixture: ComponentFixture<OrganizationPeriodReportSectionComponent>;
  let element: HTMLElement;
  let readCourses: ReturnType<typeof vi.fn<() => Observable<OrganizationSummaryCourse[]>>>;
  let tracker: {
    jobs: ReturnType<typeof signal<ReportExportJob[]>>;
    submitting: ReturnType<typeof signal<boolean>>;
    error: ReturnType<typeof signal<string | null>>;
    request: ReturnType<typeof vi.fn<(request: ReportExportRequest) => void>>;
    download: ReturnType<typeof vi.fn<(job: ReportExportJob) => void>>;
  };

  beforeEach(() => {
    readCourses = vi.fn(() => of([COURSE]));
    tracker = {
      jobs: signal<ReportExportJob[]>([]),
      submitting: signal(false),
      error: signal<string | null>(null),
      request: vi.fn(),
      download: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [OrganizationPeriodReportSectionComponent],
      providers: [
        provideSpanishI18n(),
        { provide: OrganizationSummaryCoursesService, useValue: { readCourses } },
      ],
    });
    // The section provides its own tracker: swap it for the fake.
    TestBed.overrideComponent(OrganizationPeriodReportSectionComponent, {
      set: { providers: [{ provide: ReportExportTracker, useValue: tracker }] },
    });
    fixture = TestBed.createComponent(OrganizationPeriodReportSectionComponent);
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  });

  it('starts collapsed like the settings groups and summarizes the period', () => {
    const toggle = element.querySelector<HTMLButtonElement>('generic-disclosure button.toggle')!;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(toggle.textContent).toContain('Informe del período de la organización');
    expect(toggle.textContent).toMatch(/Período: \d{2}\/\d{2}\/\d{4} – \d{2}\/\d{2}\/\d{4}/);

    toggle.click();
    fixture.detectChanges();

    expect(toggle.getAttribute('aria-expanded')).toBe('true');
  });

  const generate = (): void => {
    element.querySelector<HTMLButtonElement>('generic-button button')!.click();
    fixture.detectChanges();
  };

  it('requests the PDF with the period and the courses, and no organization of its own', () => {
    generate();

    expect(readCourses).toHaveBeenCalledTimes(1);
    expect(tracker.request).toHaveBeenCalledTimes(1);
    const request = tracker.request.mock.calls[0][0];
    expect(request.exportType).toBe('ORGANIZATION_SUMMARY');
    expect(request.format).toBe('PDF');
    expect(request.organizationSummary?.courses).toEqual([COURSE]);
    expect(request.organizationSummary?.from).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(request).not.toHaveProperty('organizationId');
  });

  it('sends only the courses of the period', () => {
    readCourses.mockReturnValue(of([OLD_COURSE, COURSE]));

    generate();

    expect(tracker.request.mock.calls[0][0].organizationSummary?.courses).toEqual([COURSE]);
  });

  it('asks for a shorter period when it has more courses than one report can carry', () => {
    const many = Array.from({ length: 201 }, (_, index) => ({ ...COURSE, id: `cohort-${index}` }));
    readCourses.mockReturnValue(of(many));

    generate();

    expect(element.querySelector('generic-callout')?.textContent).toContain('más de 200 cursos');
    expect(tracker.request).not.toHaveBeenCalled();
  });

  it('does not request anything when the period is not valid', () => {
    const inputs = element.querySelectorAll<HTMLInputElement>('input[type="date"]');
    inputs[0].value = '';
    inputs[0].dispatchEvent(new Event('input'));
    fixture.detectChanges();

    generate();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('dos fechas');
    expect(readCourses).not.toHaveBeenCalled();
    expect(tracker.request).not.toHaveBeenCalled();
  });

  it('says the courses could not be read and requests nothing', () => {
    const failing = new Subject<OrganizationSummaryCourse[]>();
    readCourses.mockReturnValue(failing.asObservable());
    generate();
    failing.error(new Error('boom'));
    fixture.detectChanges();

    expect(element.querySelector('generic-callout')?.textContent).toContain(
      'No pudimos leer los cursos',
    );
    expect(tracker.request).not.toHaveBeenCalled();
  });

  it('shows the refusal of the request the tracker reports', () => {
    tracker.error.set('La organización o los cursos elegidos no pertenecen a tu sesión.');
    fixture.detectChanges();

    expect(element.querySelector('generic-callout')?.textContent).toContain(
      'no pertenecen a tu sesión',
    );
  });

  it('waits while the export is generated', () => {
    tracker.jobs.set([job({ status: 'PROCESSING' })]);
    fixture.detectChanges();

    expect(element.querySelector<HTMLButtonElement>('generic-button button')!.disabled).toBe(true);
  });

  it('saves the file once, when the export is ready', () => {
    const ready = job({ status: 'COMPLETED' });
    tracker.jobs.set([ready]);
    fixture.detectChanges();
    tracker.jobs.set([{ ...ready }]);
    fixture.detectChanges();

    expect(tracker.download).toHaveBeenCalledTimes(1);
    expect(tracker.download).toHaveBeenCalledWith(ready);
  });
});
