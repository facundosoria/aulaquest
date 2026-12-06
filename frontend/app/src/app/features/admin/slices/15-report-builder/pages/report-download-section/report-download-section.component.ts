import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  untracked,
} from '@angular/core';

import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { ReportConfig } from '../../../../data-access/reports.models';
import {
  ReportExportFormat,
  isTerminalExportStatus,
} from '../../../07-admin-dashboard-shell/services/report-export.models';
import { ReportExportTracker } from '../../../07-admin-dashboard-shell/services/report-export-tracker.service';
import {
  ReportDownloadBarComponent,
  ReportDownloadState,
} from '../../ui/report-download-bar/report-download-bar.component';

/**
 * Download of the report on display (dynamic metrics export): asks the server for the file with the
 * definition the report was run with, follows it and saves it as soon as it is ready. Smart wrapper
 * of the download bar; it owns its tracker, so leaving the screen stops following the file. It
 * reuses the course names of the host screen, which name the file.
 */
@Component({
  selector: 'app-report-download-section',
  imports: [ReportDownloadBarComponent],
  providers: [ReportExportTracker],
  template: `
    <app-report-download-bar
      [state]="state()"
      [error]="reportExports.error()"
      [saved]="saved()"
      (downloadRequested)="request($event)"
      (readyDownloadRequested)="saveReady()"
    />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportDownloadSectionComponent {
  protected readonly reportExports = inject(ReportExportTracker);
  private readonly courses = inject(CourseLookupService);

  /** Definition the report on display was run with. */
  readonly definition = input.required<ReportConfig>();

  protected readonly state = computed<ReportDownloadState>(() => {
    if (this.reportExports.downloadingJobId() !== null) {
      return 'downloading';
    }
    const generating =
      this.reportExports.submitting() ||
      this.reportExports.jobs().some(job => !isTerminalExportStatus(job.status));
    if (generating) {
      return 'generating';
    }
    return this.reportExports.readyJob() ? 'ready' : 'idle';
  });

  /**
   * True from the moment a download ends without a failure until the next file is asked for.
   * Coming back to idle from a download is not enough: a file that expired before it could be saved
   * ends the same way, with a notice and no error, so an expired job rules the announcement out.
   */
  protected readonly saved = linkedSignal<ReportDownloadState, boolean>({
    source: this.state,
    computation: (state, previous) => {
      if (state !== 'idle') {
        return false;
      }
      if (previous?.source === 'downloading') {
        return (
          this.reportExports.error() === null && this.reportExports.jobs()[0]?.status !== 'EXPIRED'
        );
      }
      return previous?.value ?? false;
    },
  });

  constructor() {
    // The file is named after its course, so the name is looked up before it is saved.
    effect(() => {
      const courseId = this.definition().courseId;
      if (courseId) {
        this.courses.request([courseId]);
      }
    });

    // Every export of this tracker was asked here, so the one that becomes ready is the admin's.
    // It is saved right away; if that fails the bar keeps a button to try again. The save itself is
    // untracked: it moves the signals this effect would otherwise re-run on, and a failed save
    // would loop.
    effect(() => {
      const ready = this.reportExports.readyJob();
      if (ready) {
        untracked(() => this.reportExports.download(ready));
      }
    });
  }

  protected request(format: ReportExportFormat): void {
    this.reportExports.dismissReady();
    this.reportExports.request({
      exportType: 'DYNAMIC_METRICS',
      format,
      config: this.definition(),
    });
  }

  protected saveReady(): void {
    const ready = this.reportExports.readyJob();
    if (ready) {
      this.reportExports.download(ready);
    }
  }
}
