import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { GenericDisclosure } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { ReportExportTracker } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export-tracker.service';
import type { ReportExportJob } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export.models';
import {
  ORGANIZATION_SUMMARY_MAX_COURSES,
  OrganizationSummaryCoursesService,
  SUMMARY_PERIOD_PROBLEM_KEYS,
  SummaryPeriod,
  coursesInPeriod,
  defaultSummaryPeriod,
  displaySummaryDate,
  summaryPeriodProblem,
} from '../../data-access/organization-summary-report';
import { OrganizationPeriodReportFormComponent } from '../../ui/organization-period-report-form/organization-period-report-form.component';

/**
 * Period report of the signed-in organization (container). It reads the courses the session can
 * list, asks the Backoffice for the PDF without naming an organization (the token carries it) and
 * saves the file when the export is ready. Mount it only for a session that holds the capability.
 */
@Component({
  selector: 'app-organization-period-report-section',
  standalone: true,
  imports: [GenericDisclosure, OrganizationPeriodReportFormComponent, TPipe],
  templateUrl: './organization-period-report-section.component.html',
  styleUrl: './organization-period-report-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // Own tracker: the export's requests and downloads live while the section is on screen.
  providers: [ReportExportTracker],
})
export class OrganizationPeriodReportSectionComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly courses = inject(OrganizationSummaryCoursesService);
  protected readonly tracker = inject(ReportExportTracker);

  /** Closed by default, like the settings groups. */
  protected readonly open = signal(false);
  protected readonly period = signal<SummaryPeriod>(defaultSummaryPeriod(new Date()));
  /** Period shown in the closed summary, as dd/MM/yyyy. */
  protected readonly summaryFrom = computed(() => displaySummaryDate(this.period().from));
  protected readonly summaryTo = computed(() => displaySummaryDate(this.period().to));
  /** Key of the message when the courses could not be read; empty otherwise. */
  protected readonly courseErrorKey = signal('');
  protected readonly loadingCourses = signal(false);
  private readonly downloadedJobId = signal<string | null>(null);

  /** The latest period report of this section: the tracker keeps the newest first. */
  private readonly job = computed<ReportExportJob | null>(
    () => this.tracker.jobs().find(job => job.exportType === 'ORGANIZATION_SUMMARY') ?? null,
  );
  protected readonly busy = computed(() => {
    const status = this.job()?.status;
    return (
      this.loadingCourses() ||
      this.tracker.submitting() ||
      status === 'PENDING' ||
      status === 'PROCESSING'
    );
  });
  /** Key of the message for the period as it stands; null when it can be generated. */
  protected readonly problemKey = computed(() => {
    const problem = summaryPeriodProblem(this.period(), new Date());
    return problem === null ? null : SUMMARY_PERIOD_PROBLEM_KEYS[problem];
  });

  constructor() {
    // Saves the report as soon as its export is ready, once per job.
    effect(() => {
      const job = this.job();
      if (job?.status === 'COMPLETED' && this.downloadedJobId() !== job.jobId) {
        untracked(() => {
          this.downloadedJobId.set(job.jobId);
          this.tracker.download(job);
        });
      }
    });
  }

  protected setFrom(value: string): void {
    this.period.update(period => ({ ...period, from: value }));
  }

  protected setTo(value: string): void {
    this.period.update(period => ({ ...period, to: value }));
  }

  /**
   * Reads the session's courses, then asks for the report of the period. No `organizationId` is
   * sent: the Backoffice takes the organization from the token, so a request can only name its own.
   */
  protected generate(): void {
    if (this.busy() || this.problemKey() !== null) {
      return;
    }
    const period = this.period();
    this.courseErrorKey.set('');
    this.loadingCourses.set(true);
    this.courses
      .readCourses()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: all => {
          this.loadingCourses.set(false);
          const courses = coursesInPeriod(all, period);
          // More than one request may carry: the backend would refuse it with a generic 400.
          if (courses.length > ORGANIZATION_SUMMARY_MAX_COURSES) {
            this.courseErrorKey.set('admin.settings.periodReport.errors.tooManyCourses');
            return;
          }
          this.tracker.request({
            exportType: 'ORGANIZATION_SUMMARY',
            format: 'PDF',
            organizationSummary: { from: period.from, to: period.to, courses },
          });
        },
        error: () => {
          this.loadingCourses.set(false);
          this.courseErrorKey.set('admin.settings.periodReport.errors.courses');
        },
      });
  }
}
