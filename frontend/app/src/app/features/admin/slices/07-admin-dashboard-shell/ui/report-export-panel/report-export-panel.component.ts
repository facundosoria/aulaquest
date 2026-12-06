import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import {
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  parsePageSize,
  persistedPageSize,
} from '../../../../../../core/pagination';
import { AppDateTimePipe } from '../../../../../../core/format';
import { I18nParams, I18nPort, TPipe } from '../../../../../../core/i18n';
import { StatusFamily, StatusView, statusView } from '../../../../../../core/ui/status/status-tone';
import { ReportConfig } from '../../../../data-access/reports.models';
import { ListFilterBarComponent } from '../../../../../../shared/ui/list-filter-bar/list-filter-bar.component';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import {
  isPlatformOnly,
  needsDefinition,
  REPORT_EXPORT_FORMATS,
  REPORT_EXPORT_OPTIONS,
  ReportExportFormat,
  ReportExportJob,
  ReportExportNotice,
  ReportExportRequest,
  ReportExportStatus,
  ReportExportType,
  requiresCourse,
} from '../../services/report-export.models';
import {
  NO_JOB_FILTERS,
  ReportExportJobFilters,
  activeDateBounds,
  activeJobFilterCount,
  jobMatches,
  normalizeSearchText,
} from '../../services/report-export-job-filter';
import { reportDefinitionSummary } from '../../services/report-export-summary';

/**
 * i18n key of the label and shared status family of each export status. The family decides the
 * tone, appearance and icon of the badge (core/ui/status/status-tone.ts), never this feature.
 */
const STATUS_PRESENTATION: Record<ReportExportStatus, { labelKey: string; family: StatusFamily }> =
  {
    PENDING: { labelKey: 'admin.reportExport.status.pending', family: 'idle' },
    PROCESSING: { labelKey: 'admin.reportExport.status.processing', family: 'running' },
    COMPLETED: { labelKey: 'admin.reportExport.status.completed', family: 'done' },
    FAILED: { labelKey: 'admin.reportExport.status.failed', family: 'failed' },
    EXPIRED: { labelKey: 'admin.reportExport.status.expired', family: 'idle' },
  };

const NOTICE_KEYS: Record<ReportExportNotice, string> = {
  expired: 'admin.reportExport.errors.expired',
  stillRunning: 'admin.reportExport.errors.stillRunning',
  forbiddenCourse: 'admin.reportExport.errors.forbiddenCourse',
  forbiddenReport: 'admin.reportExport.errors.forbiddenReport',
  notFound: 'admin.reportExport.errors.notFound',
  generic: 'admin.reportExport.errors.generic',
};

/**
 * Requests asynchronous exports of the reports (HU09, 09-T2) and lists the
 * ones asked for in this session with their state. It offers the available
 * formats (CSV, PDF, XLSX), disables the button while a request is sent and shows a
 * notice with the download link when an export becomes ready.
 * Presentational: the host page sends the requests and downloads the files.
 */
@Component({
  selector: 'app-report-export-panel',
  imports: [
    AnnouncePaginationDirective,
    CoursePickerComponent,
    AppDateTimePipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericIcon,
    GenericInput,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericTitle,
    ListFilterBarComponent,
    TPipe,
  ],
  templateUrl: './report-export-panel.component.html',
  styleUrls: [
    '../../../../../../shared/ui/table-pager/table-pager.css',
    './report-export-panel.component.css',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportExportPanelComponent {
  private readonly i18n = inject(I18nPort);

  /** Exports requested in this session, newest first. */
  readonly jobs = input<ReportExportJob[]>([]);

  /** Trusted notice keys produced by the tracker, never copied from the worker payload. */
  readonly jobNotices = input<ReadonlyMap<string, ReportExportNotice>>(new Map());

  /** True while a request is being sent. */
  readonly submitting = input(false);

  /** Id of the export being downloaded, if any. */
  readonly downloadingJobId = input<string | null>(null);

  /** Last error of a request or a download. */
  readonly error = input<string | null>(null);

  /** Export that just became ready, shown as a notice with its download link (#299). */
  readonly readyJob = input<ReportExportJob | null>(null);

  /** Names of the courses by id: an export is shown by the name of its course, never by its id. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /**
   * Report the dynamic metrics export runs: the one on screen in the builder, null when there is
   * none. The course of the export is the one of this report, so the panel does not ask for it.
   */
  readonly definition = input<ReportConfig | null>(null);

  /** Emits when the admin closes the ready notice. */
  readonly readyDismissed = output<void>();

  /** Id of the live region that says which report the dynamic export comes from, or why it cannot. */
  protected readonly dynamicNoteId = 'report-export-dynamic-note';

  /** Formats of the export panel. */
  readonly formats = REPORT_EXPORT_FORMATS;

  /** Report types as options of the select. */
  readonly typeOptions = computed<GenericSelectOption[]>(() =>
    REPORT_EXPORT_OPTIONS.map(option => ({
      value: option.type,
      label: this.text(option.labelKey),
    })),
  );

  /**
   * Formats the server generates, as options of the format dropdown. A format it cannot generate
   * yet is not offered at all, and with a single one left there is nothing to choose: the dropdown
   * is hidden.
   */
  readonly formatOptions: GenericSelectOption[] = REPORT_EXPORT_FORMATS.filter(
    option => option.available,
  ).map(option => ({ value: option.format, label: option.label }));

  /** Format selected in the form. */
  readonly selectedFormat = signal<ReportExportFormat>('CSV');

  /** Emits the export the admin asked for. */
  readonly exportRequested = output<ReportExportRequest>();

  /** Course picker of the form, to point focus at it when the course is missing. */
  private readonly coursePicker = viewChild(CoursePickerComponent);

  /** Submit button of the form: the stable place focus returns to when the ready notice closes. */
  private readonly submitButton = viewChild<GenericButton>('submitButton');

  /** Emits the export the admin wants to download. */
  readonly downloadRequested = output<ReportExportJob>();

  /** Reports offered in the select. */
  readonly options = REPORT_EXPORT_OPTIONS;

  /** Report selected in the form. */
  readonly selectedType = signal<ReportExportType>('COHORT_SUMMARY');

  /** Id of the course picked in the form; empty for the whole platform. */
  readonly courseId = signal('');

  /** Whether the course field is flagged as missing; the template says why. */
  readonly courseMissing = signal(false);

  /** Whether the selected report needs a course. */
  readonly courseRequired = computed(() => requiresCourse(this.selectedType()));

  /** Whether the selected report is strictly platform-wide and never takes a course. */
  readonly platformOnly = computed(() => isPlatformOnly(this.selectedType()));

  /** Whether the selected report is exported from the report of the builder, not from a course. */
  readonly definitionRequired = computed(() => needsDefinition(this.selectedType()));

  /** Whether the selected report needs the report of the builder and there is none yet. */
  readonly definitionMissing = computed(() => this.definitionRequired() && !this.definition());

  /** Course the field shows: the one of the report with a definition, the picked one otherwise. */
  readonly shownCourseId = computed(() => {
    if (this.definitionRequired()) {
      return this.definition()?.courseId ?? '';
    }
    return this.platformOnly() ? '' : this.courseId();
  });

  /** What the report of the builder holds, in words; empty without one. */
  readonly definitionSummary = computed(() => {
    const report = this.definition();
    this.i18n.lang();
    return report ? reportDefinitionSummary(report, this.i18n) : '';
  });

  /** Search and filters of the list of exports. */
  protected readonly jobFilters = signal<ReportExportJobFilters>(NO_JOB_FILTERS);

  /** Zero-based page of the list asked for; the one shown is clamped to the exports left. */
  private readonly requestedJobPage = signal(0);

  protected readonly jobPageSize = persistedPageSize(PAGE_SIZE.list);

  /** Rows per page to choose from. */
  protected readonly jobPageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** The exports left by the search and the filters. */
  readonly matchingJobs = computed(() => {
    const filters = this.jobFilters();
    return this.jobs().filter(job =>
      jobMatches(job, normalizeSearchText(this.searchText(job)), filters),
    );
  });

  /** Page of the list on screen, zero-based. */
  protected readonly jobPage = computed(() => {
    const last = Math.max(0, Math.ceil(this.matchingJobs().length / this.jobPageSize()) - 1);
    return Math.min(this.requestedJobPage(), last);
  });

  /** The exports of the page on screen. */
  readonly pageJobs = computed(() => {
    const start = this.jobPage() * this.jobPageSize();
    return this.matchingJobs().slice(start, start + this.jobPageSize());
  });

  /** Everything fits in the smallest page: no pager. */
  protected readonly showJobPager = computed(
    () => this.matchingJobs().length > PAGE_SIZE_OPTIONS.list[0],
  );

  /** Filters and search in force, for "Clear filters (n)". */
  protected readonly activeJobFilters = computed(() => activeJobFilterCount(this.jobFilters()));

  /** Bounds of the range of dates in force: they live in the disclosure of the bar. */
  protected readonly activeDates = computed(() => activeDateBounds(this.jobFilters()));

  /** States to filter by, after "all". */
  protected readonly statusFilterOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.text('common.filters.all') },
    ...(Object.keys(STATUS_PRESENTATION) as ReportExportStatus[]).map(status => ({
      value: status,
      label: this.text(STATUS_PRESENTATION[status].labelKey),
    })),
  ]);

  /** Formats to filter by, after "all". */
  protected readonly formatFilterOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.text('common.filters.all') },
    ...this.formatOptions,
  ]);

  onTypeChange(value: string): void {
    const known = this.options.find(option => option.type === value);
    if (known) {
      this.selectedType.set(known.type);
      this.courseMissing.set(false);
    }
  }

  onCourseChange(value: string): void {
    this.courseId.set(value);
    this.courseMissing.set(false);
  }

  /**
   * What the panel says about the course of an export: its name, or the whole platform with none.
   *
   * @param courseId id of the course of the export; null for the whole platform.
   */
  courseLabel(courseId: string | null): string {
    return courseId === null
      ? this.text('admin.reportExport.wholePlatform')
      : (this.courseNames().get(courseId) ?? this.text('admin.reportExport.unnamedCourse'));
  }

  onFormatChange(value: string | undefined): void {
    const known = this.formats.find(option => option.format === value && option.available);
    if (known) {
      this.selectedFormat.set(known.format);
    }
  }

  /**
   * Emits the export request; a per-course report without a course is not sent.
   */
  submit(): void {
    if (this.submitting()) {
      return;
    }
    const report = this.definitionRequired() ? this.definition() : null;
    if (this.definitionRequired() && !report) {
      return;
    }
    const courseId = this.platformOnly() || report ? '' : this.courseId().trim();
    if (this.courseRequired() && !courseId) {
      this.courseMissing.set(true);
      // The error is shown under the picker: take the keyboard there instead of leaving it on the button.
      this.coursePicker()?.focus();
      return;
    }
    this.exportRequested.emit({
      exportType: this.selectedType(),
      format: this.selectedFormat(),
      ...(courseId ? { courseId } : {}),
      ...(report ? { config: report } : {}),
    });
  }

  /**
   * Asks the host page to download a completed export.
   *
   * @param job the export job
   */
  download(job: ReportExportJob): void {
    if (job.status === 'COMPLETED' && this.downloadingJobId() === null) {
      this.downloadRequested.emit(job);
    }
  }

  /**
   * Downloads the export offered in the ready notice. The notice closes in response to the
   * download, which would drop the focus on the page, so it goes to the submit button first.
   *
   * @param job the ready export
   */
  downloadReady(job: ReportExportJob): void {
    this.download(job);
    this.submitButton()?.focus();
  }

  /** Closes the ready notice and keeps the focus on the submit button, which stays in the page. */
  dismissReady(): void {
    this.readyDismissed.emit();
    this.submitButton()?.focus();
  }

  /**
   * Accessible name of the download button of an export: the visible "Download" says nothing when
   * several rows have one, so the name adds the report, the course (never its id) and the format.
   *
   * @param job the export job
   * @param key i18n key of the label; the notice uses its own so the name starts with its visible text
   */
  downloadLabel(job: ReportExportJob, key = 'admin.reportExport.jobs.downloadLabel'): string {
    return this.text(key, {
      report: this.reportLabel(job),
      course: this.courseLabel(job.courseId),
      format: job.format,
    });
  }

  reportLabel(job: ReportExportJob): string {
    const option = REPORT_EXPORT_OPTIONS.find(candidate => candidate.type === job.exportType);
    return option ? this.text(option.labelKey) : job.exportType;
  }

  statusLabel(job: ReportExportJob): string {
    return this.text(STATUS_PRESENTATION[job.status].labelKey);
  }

  /**
   * What the list says about a failed export. The server's own detail is never shown; a dynamic
   * metrics report that fails most likely covers too much data, so it also says what to narrow.
   */
  failureDetail(job: ReportExportJob): string {
    return this.text(
      needsDefinition(job.exportType)
        ? 'admin.reportExport.failedDynamicDetail'
        : 'admin.reportExport.failedDetail',
    );
  }

  /** Safe, localized notice for an expired link or a tracked synthetic failure. */
  jobNotice(job: ReportExportJob): string {
    const notice = job.status === 'EXPIRED' ? 'expired' : this.jobNotices().get(job.jobId);
    return notice ? this.text(NOTICE_KEYS[notice]) : '';
  }

  /** Tone, appearance and icon of the badge of a job, from the shared status map. */
  badgeFor(job: ReportExportJob): StatusView {
    return statusView(STATUS_PRESENTATION[job.status].family);
  }

  protected onJobQueryChange(query: string): void {
    this.updateJobFilters({ query });
  }

  protected onJobStatusChange(value: string | undefined): void {
    const status = (Object.keys(STATUS_PRESENTATION) as ReportExportStatus[]).find(
      candidate => candidate === value,
    );
    this.updateJobFilters({ status: status ?? '' });
  }

  protected onJobFormatChange(value: string | undefined): void {
    const known = this.formats.find(option => option.format === value && option.available);
    this.updateJobFilters({ format: known?.format ?? '' });
  }

  protected onJobFromChange(from: string): void {
    this.updateJobFilters({ from });
  }

  protected onJobToChange(to: string): void {
    this.updateJobFilters({ to });
  }

  protected clearJobFilters(): void {
    this.jobFilters.set(NO_JOB_FILTERS);
    this.requestedJobPage.set(0);
  }

  protected onJobPageChange(page: number): void {
    this.requestedJobPage.set(Math.max(0, page));
  }

  protected onJobPageSizeChange(size: number): void {
    if (parsePageSize(size, 0) > 0) {
      this.jobPageSize.set(size);
      this.requestedJobPage.set(0);
    }
  }

  private updateJobFilters(patch: Partial<ReportExportJobFilters>): void {
    this.jobFilters.update(current => ({ ...current, ...patch }));
    this.requestedJobPage.set(0);
  }

  // What the list says about an export, so the search finds it by any of those words.
  private searchText(job: ReportExportJob): string {
    return [
      this.reportLabel(job),
      this.courseLabel(job.courseId),
      job.format,
      this.statusLabel(job),
    ].join(' ');
  }

  // Reads the active language first, so a view that calls this refreshes when it changes.
  private text(key: string, params?: I18nParams): string {
    this.i18n.lang();
    return this.i18n.t(key, params);
  }
}
