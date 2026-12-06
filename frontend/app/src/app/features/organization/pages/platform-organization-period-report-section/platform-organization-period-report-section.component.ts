import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';

import { GenericDisclosure } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { ReportExportTracker } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export-tracker.service';
import type { ReportExportJob } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export.models';
import { ReportExportService } from '../../../admin/slices/07-admin-dashboard-shell/services/report-export.service';
import {
  SUMMARY_PERIOD_PROBLEM_KEYS,
  SummaryPeriod,
  defaultSummaryPeriod,
  displaySummaryDate,
  summaryPeriodProblem,
} from '../../data-access/organization-summary-report';
import { PlatformOrganizationSummaryExportService } from '../../data-access/platform-organization-summary-export.service';
import { OrganizationPeriodReportFormComponent } from '../../ui/organization-period-report-form/organization-period-report-form.component';

/**
 * Period report of one organization, from its platform detail (container). It sends only the
 * period: the Backoffice reads the organization's courses itself, because a platform session
 * cannot list them. Mount it only for a session that holds `exportPlatformOrganizationSummary`.
 */
@Component({
  selector: 'app-platform-organization-period-report-section',
  standalone: true,
  imports: [GenericDisclosure, OrganizationPeriodReportFormComponent, TPipe],
  templateUrl: './platform-organization-period-report-section.component.html',
  styleUrl: './platform-organization-period-report-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // Own tracker on the platform route: requests and downloads live while the section is on screen.
  providers: [
    PlatformOrganizationSummaryExportService,
    { provide: ReportExportService, useExisting: PlatformOrganizationSummaryExportService },
    ReportExportTracker,
  ],
})
export class PlatformOrganizationPeriodReportSectionComponent {
  private readonly api = inject(PlatformOrganizationSummaryExportService);
  protected readonly tracker = inject(ReportExportTracker);

  /** The organization of the detail page. */
  readonly organizationId = input.required<string>();

  /** Closed by default, like the other groups of the detail. */
  protected readonly open = signal(false);
  protected readonly period = signal<SummaryPeriod>(defaultSummaryPeriod(new Date()));
  protected readonly summaryFrom = computed(() => displaySummaryDate(this.period().from));
  protected readonly summaryTo = computed(() => displaySummaryDate(this.period().to));
  private readonly downloadedJobId = signal<string | null>(null);

  /** The latest report of this section: the tracker keeps the newest first. */
  private readonly job = computed<ReportExportJob | null>(() => this.tracker.jobs()[0] ?? null);
  protected readonly busy = computed(() => {
    const status = this.job()?.status;
    return this.tracker.submitting() || status === 'PENDING' || status === 'PROCESSING';
  });
  /** Key of the message for the period as it stands; null when it can be generated. */
  protected readonly problemKey = computed(() => {
    const problem = summaryPeriodProblem(this.period(), new Date());
    return problem === null ? null : SUMMARY_PERIOD_PROBLEM_KEYS[problem];
  });

  constructor() {
    // Every request and follow-up goes to the organization of the page.
    effect(() => this.api.forOrganization(this.organizationId()));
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

  /** Asks for the report of the period; the organization travels in the route, not in the body. */
  protected generate(): void {
    if (this.busy() || this.problemKey() !== null) {
      return;
    }
    const period = this.period();
    this.tracker.request({
      exportType: 'ORGANIZATION_SUMMARY',
      format: 'PDF',
      organizationSummary: { from: period.from, to: period.to, courses: [] },
    });
  }
}
