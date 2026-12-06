import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { Observable, Subject } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { ExportService } from '../../../../../../core/services/export.service';
import { ReportConfig } from '../../../../data-access/reports.models';
import { ReportExportJob } from '../../services/report-export.models';
import {
  ExportFollowTimeoutError,
  ReportExportService,
} from '../../services/report-export.service';
import { ReportExportPanelComponent } from '../../ui/report-export-panel/report-export-panel.component';
import { ReportExportSectionComponent } from './report-export-section.component';

/** Report of the builder that the dynamic metrics export runs. */
const REPORT: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE'],
  groupBy: ['WEEK'],
  riskLevels: [],
  from: '2026-10-01',
  to: '2026-10-28',
};

describe('ReportExportSectionComponent', () => {
  let fixture: ComponentFixture<ReportExportSectionComponent>;
  let requests: Subject<ReportExportJob>;
  let tracking: Subject<ReportExportJob>;
  let api: {
    request: ReturnType<typeof vi.fn>;
    track: ReturnType<typeof vi.fn>;
    download: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    requests = new Subject<ReportExportJob>();
    tracking = new Subject<ReportExportJob>();
    api = {
      request: vi.fn((): Observable<ReportExportJob> => requests.asObservable()),
      track: vi.fn((): Observable<ReportExportJob> => tracking.asObservable()),
      download: vi.fn(),
    };
    await TestBed.configureTestingModule({
      imports: [ReportExportSectionComponent],
      providers: [
        { provide: ReportExportService, useValue: api },
        { provide: ExportService, useValue: { exportToJson: vi.fn(), exportToCsv: vi.fn() } },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(new Map<string, string>()),
            entries: signal([]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportExportSectionComponent);
    fixture.detectChanges();
  });

  const panel = (): ReportExportPanelComponent =>
    fixture.debugElement.query(By.directive(ReportExportPanelComponent))
      .componentInstance as ReportExportPanelComponent;

  it('hands the panel no report until the host has one on display', () => {
    expect(panel().definition()).toBeNull();
  });

  it('hands the panel the report on display and sends the dynamic metrics export with it', () => {
    fixture.componentRef.setInput('definition', REPORT);
    fixture.detectChanges();

    expect(panel().definition()).toEqual(REPORT);

    panel().exportRequested.emit({ exportType: 'DYNAMIC_METRICS', config: REPORT });

    expect(api.request).toHaveBeenCalledWith({ exportType: 'DYNAMIC_METRICS', config: REPORT });
  });

  it('sends the export asked in the panel and lists the accepted job (09-T2)', () => {
    panel().exportRequested.emit({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
    requests.next({
      jobId: 'job-1',
      status: 'PENDING',
      exportType: 'COHORT_SUMMARY',
      format: 'CSV',
      courseId: 'CURS-2W2',
      downloadUrl: null,
      expiresAt: null,
      createdAt: null,
      completedAt: null,
      errorMessage: null,
    });
    fixture.detectChanges();

    expect(api.request).toHaveBeenCalledWith({
      exportType: 'COHORT_SUMMARY',
      courseId: 'CURS-2W2',
    });
    expect(api.track).toHaveBeenCalledWith('job-1');
    expect(
      panel()
        .jobs()
        .map(job => job.jobId),
    ).toEqual(['job-1']);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Pendiente');
  });

  it('announces a safe localized tracking timeout through the panel', () => {
    panel().exportRequested.emit({ exportType: 'COHORT_SUMMARY', courseId: 'CURS-2W2' });
    requests.next({
      jobId: 'job-1',
      status: 'PENDING',
      exportType: 'COHORT_SUMMARY',
      format: 'CSV',
      courseId: 'CURS-2W2',
      downloadUrl: null,
      expiresAt: null,
      createdAt: null,
      completedAt: null,
      errorMessage: null,
    });

    tracking.error(new ExportFollowTimeoutError());
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('li.job [role="status"]')?.textContent?.trim()).toBe(
      'El export sigue en proceso. Volvé a generarlo en unos minutos.',
    );
    expect(host.textContent).not.toContain('after the follow-up timeout');
  });

  it('names the course of every export it lists, instead of showing its identifier', () => {
    // Only a cohort UUID is looked up in T02; a course code keeps the unnamed-course label.
    const cohortId = '0b9e3c1a-6f2d-4c8e-9a7b-2d5f1e3c4a6b';
    panel().exportRequested.emit({ exportType: 'COHORT_SUMMARY', courseId: cohortId });
    requests.next({
      jobId: 'job-1',
      status: 'PENDING',
      exportType: 'COHORT_SUMMARY',
      format: 'CSV',
      courseId: cohortId,
      downloadUrl: null,
      expiresAt: null,
      createdAt: null,
      completedAt: null,
      errorMessage: null,
    });
    fixture.detectChanges();

    TestBed.inject(HttpTestingController)
      .expectOne(`/api/course/course-cohorts/${cohortId}`)
      .flush({ courseBaseName: 'Programación IV' });
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Programación IV');
    expect(text).not.toContain(cohortId);
  });
});
