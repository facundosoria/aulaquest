import { ChangeDetectionStrategy, Component, effect, inject, input } from '@angular/core';

import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { ReportConfig } from '../../../../data-access/reports.models';
import { ReportExportTracker } from '../../services/report-export-tracker.service';
import { ReportExportPanelComponent } from '../../ui/report-export-panel/report-export-panel.component';

/**
 * Asynchronous report exports (HU09, 09-T2): asks the server for a file and follows it until it is
 * ready to download. Smart wrapper of the export panel; it owns its own tracker, so leaving the
 * screen that shows it stops following every export. It also names the course of each export,
 * which the server answers with an id only. The screen that hosts it hands it the report on
 * display, which is what the dynamic metrics export runs.
 */
@Component({
  selector: 'app-report-export-section',
  standalone: true,
  imports: [ReportExportPanelComponent],
  providers: [ReportExportTracker, CourseLookupService],
  template: `
    <app-report-export-panel
      [jobs]="reportExports.jobs()"
      [jobNotices]="reportExports.jobNotices()"
      [submitting]="reportExports.submitting()"
      [downloadingJobId]="reportExports.downloadingJobId()"
      [error]="reportExports.error()"
      [readyJob]="reportExports.readyJob()"
      [courseNames]="courses.names()"
      [definition]="definition()"
      (exportRequested)="reportExports.request($event)"
      (downloadRequested)="reportExports.download($event)"
      (readyDismissed)="reportExports.dismissReady()"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportExportSectionComponent {
  readonly reportExports = inject(ReportExportTracker);
  protected readonly courses = inject(CourseLookupService);

  /** Report on display in the host screen; null when it shows none. */
  readonly definition = input<ReportConfig | null>(null);

  constructor() {
    // An export is shown by the name of its course: ask for the name of each one listed.
    effect(() => {
      const ids = [
        ...this.reportExports.jobs().map(job => job.courseId),
        this.reportExports.readyJob()?.courseId,
      ].filter((id): id is string => !!id);
      this.courses.request(ids);
    });
  }
}
