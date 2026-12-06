import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ReportExportTracker } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export-tracker.service';
import type {
  ReportExportJob,
  ReportExportRequest,
} from '../../../admin/slices/07-admin-dashboard-shell/services/report-export.models';
import { PlatformOrganizationSummaryExportService } from '../../data-access/platform-organization-summary-export.service';
import { PlatformOrganizationPeriodReportSectionComponent } from './platform-organization-period-report-section.component';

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

describe('PlatformOrganizationPeriodReportSectionComponent', () => {
  let fixture: ComponentFixture<PlatformOrganizationPeriodReportSectionComponent>;
  let element: HTMLElement;
  let forOrganization: ReturnType<typeof vi.fn<(organizationId: string) => void>>;
  let tracker: {
    jobs: ReturnType<typeof signal<ReportExportJob[]>>;
    submitting: ReturnType<typeof signal<boolean>>;
    error: ReturnType<typeof signal<string | null>>;
    request: ReturnType<typeof vi.fn<(request: ReportExportRequest) => void>>;
    download: ReturnType<typeof vi.fn<(job: ReportExportJob) => void>>;
  };

  beforeEach(() => {
    forOrganization = vi.fn();
    tracker = {
      jobs: signal<ReportExportJob[]>([]),
      submitting: signal(false),
      error: signal<string | null>(null),
      request: vi.fn(),
      download: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [PlatformOrganizationPeriodReportSectionComponent],
      providers: [provideSpanishI18n()],
    });
    // The section provides its own data access and tracker: swap them for fakes.
    TestBed.overrideComponent(PlatformOrganizationPeriodReportSectionComponent, {
      set: {
        providers: [
          { provide: PlatformOrganizationSummaryExportService, useValue: { forOrganization } },
          { provide: ReportExportTracker, useValue: tracker },
        ],
      },
    });
    fixture = TestBed.createComponent(PlatformOrganizationPeriodReportSectionComponent);
    fixture.componentRef.setInput('organizationId', 'org-1');
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  });

  const generate = (): void => {
    element.querySelector<HTMLButtonElement>('generic-button button')!.click();
    fixture.detectChanges();
  };

  it('points the requests at the organization of the page, and follows a change of page', () => {
    expect(forOrganization).toHaveBeenLastCalledWith('org-1');

    fixture.componentRef.setInput('organizationId', 'org-2');
    fixture.detectChanges();

    expect(forOrganization).toHaveBeenLastCalledWith('org-2');
  });

  it('requests the PDF with the period only: the Backoffice reads the courses', () => {
    generate();

    expect(tracker.request).toHaveBeenCalledTimes(1);
    const request = tracker.request.mock.calls[0][0];
    expect(request.exportType).toBe('ORGANIZATION_SUMMARY');
    expect(request.format).toBe('PDF');
    expect(request.organizationSummary?.courses).toEqual([]);
    expect(request.organizationSummary?.from).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(request).not.toHaveProperty('organizationId');
  });

  it('does not request anything when the period is not valid', () => {
    const inputs = element.querySelectorAll<HTMLInputElement>('input[type="date"]');
    inputs[0].value = '';
    inputs[0].dispatchEvent(new Event('input'));
    fixture.detectChanges();

    generate();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('dos fechas');
    expect(tracker.request).not.toHaveBeenCalled();
  });

  it('shows the refusal of the request the tracker reports', () => {
    tracker.error.set('No pudimos leer los cursos de la organización.');
    fixture.detectChanges();

    expect(element.querySelector('generic-callout')?.textContent).toContain(
      'No pudimos leer los cursos',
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
