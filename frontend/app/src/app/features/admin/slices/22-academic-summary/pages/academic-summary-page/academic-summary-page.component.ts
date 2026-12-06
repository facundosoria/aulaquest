import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  OnInit,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { Subscription } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericSubtitle,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { TPipe } from '../../../../../../core/i18n';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { pollEvery } from '../../../../../../core/utils/poll-every';
import { defaultPeriodStartIsoDate, todayIsoDate } from '../../../../utils/date-range.util';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import {
  REPORT_CONFIG_ERROR_MESSAGES,
  validateReportPeriod,
} from '../../../15-report-builder/data-access/report-config.validation';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { foldText } from '../../../../../../core/utils/fold-text';
import { ReportMetric } from '../../../../data-access/reports.models';
import { AcademicCourseRow } from '../../data-access/academic-summary.models';
import {
  AcademicSummaryQuery,
  AcademicSummaryService,
} from '../../data-access/academic-summary.service';
import { ACADEMIC_SUMMARY_HELP_TOPICS } from '../../help-topics';
import { AcademicCourseCardComponent } from '../../ui/academic-course-card/academic-course-card.component';
import { AcademicCourseDetailDrawerComponent } from '../../ui/academic-course-detail-drawer/academic-course-detail-drawer.component';
import { AcademicCoursesTableComponent } from '../../ui/academic-courses-table/academic-courses-table.component';
import { AcademicKpiSummaryComponent } from '../../ui/academic-kpi-summary/academic-kpi-summary.component';

/** Polling interval for whole-organization academic summary data (30 seconds). */
export const ACADEMIC_SUMMARY_POLL_INTERVAL_MS = 30_000;

export const ACADEMIC_SUMMARY_VIEW_KEY = 'tpi.academicSummary.viewMode';

/** Metric the Backoffice sorts each column by; the name is sorted here and sent as ids. */
const ACADEMIC_SORT_METRICS: Readonly<Record<string, ReportMetric | undefined>> = {
  activeStudents: 'ACTIVE_STUDENTS',
  approvalRate: 'APPROVAL_RATE',
  failureRate: 'FAILURE_RATE',
  promotionRate: 'PROMOTION_RATE',
  dropoutRate: 'DROPOUT_RATE',
  lateSubmissions: 'LATE_SUBMISSIONS',
};

/** Whether two lists of course ids are the same, in the same order (null for every course). */
const sameIds = (left: readonly string[] | null, right: readonly string[] | null): boolean =>
  left === right ||
  (left !== null &&
    right !== null &&
    left.length === right.length &&
    left.every((id, index) => id === right[index]));

@Component({
  selector: 'app-academic-summary-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericSubtitle,
    GenericTitle,
    GenericCallout,
    GenericEmptyState,
    GenericSkeleton,
    GenericInput,
    GenericSearchField,
    GenericViewToggle,
    GenericPagination,
    AcademicKpiSummaryComponent,
    AcademicCourseCardComponent,
    AcademicCoursesTableComponent,
    AcademicCourseDetailDrawerComponent,
    CoursePickerComponent,
    HelpHintComponent,
    TPipe,
  ],
  providers: [AcademicSummaryService],
  templateUrl: './academic-summary-page.component.html',
  styleUrl: './academic-summary-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AcademicSummaryPageComponent implements OnInit {
  protected readonly help = ACADEMIC_SUMMARY_HELP_TOPICS;
  protected readonly service = inject(AcademicSummaryService);
  private readonly catalog = inject(AdminCourseCatalogService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  private loadSubscription?: Subscription;
  private stopPollingFn?: () => void;

  /** Course a link asks for (`?courseId=`), such as the risk links of the home. */
  readonly courseId = input<string | undefined>(undefined);
  /** Course picked in the filter: the one of the link at first, then the one the admin picks. */
  readonly selectedCourseId = linkedSignal<string>(() => this.courseId() ?? '');
  readonly fromDate = signal(defaultPeriodStartIsoDate());
  readonly toDate = signal(todayIsoDate());
  readonly searchQuery = signal('');
  readonly viewMode = signal<ViewMode>(readPersistedViewMode(ACADEMIC_SUMMARY_VIEW_KEY));

  protected setViewMode(mode: ViewMode): void {
    this.viewMode.set(mode);
    persistViewMode(ACADEMIC_SUMMARY_VIEW_KEY, mode);
  }
  readonly page = signal(0);
  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly sortKey = signal<string>('courseName');
  readonly sortDirection = signal<'asc' | 'desc'>('asc');

  readonly selectedCourse = signal<AcademicCourseRow | null>(null);
  readonly drawerOpen = signal(false);

  readonly approvalRate = computed(() => this.service.overview()?.approvalRate ?? null);
  readonly riskDistribution = computed(() => this.service.overview()?.riskDistribution ?? null);
  readonly generatedAt = computed(() => {
    const raw = this.service.overview()?.generatedAt;
    if (!raw) return null;
    return this.regionalFormat.dateTime(raw);
  });

  readonly periodError = computed(() => {
    // Its metrics and grouping are fixed: the only thing the user can get wrong is the period.
    const errors = validateReportPeriod(this.fromDate(), this.toDate(), todayIsoDate());
    if (errors.length === 0) return null;
    return REPORT_CONFIG_ERROR_MESSAGES[errors[0]];
  });

  /**
   * Courses the Backoffice is asked for, in the order to show them; null asks for every course.
   * The names live in Courses, so the course picked, the search and the order by name are resolved
   * here over the catalog and sent as ids. Until the catalog arrives, the engine order stays.
   */
  readonly includedCourseIds = computed<readonly string[] | null>(
    () => {
      const picked = this.selectedCourseId();
      if (picked) {
        return [picked];
      }
      const query = foldText(this.searchQuery());
      if (query === '' || this.catalog.state() !== 'ready') {
        return null;
      }
      return this.catalogByName()
        .filter(entry => foldText(entry.name).includes(query))
        .map(entry => entry.id);
    },
    { equal: sameIds },
  );

  /**
   * Order of the courses when the column is the name: every course of the catalog by its name. It
   * never filters: a course the catalog does not list goes after them. Null for any other column.
   */
  readonly orderedCourseIds = computed<readonly string[] | null>(
    () =>
      this.sortKey() === 'courseName' && this.catalog.state() === 'ready'
        ? this.catalogByName().map(entry => entry.id)
        : null,
    { equal: sameIds },
  );

  /** Courses of the catalog by name, in the direction picked. */
  private readonly catalogByName = computed(() => {
    const sign = this.sortDirection() === 'desc' ? -1 : 1;
    return this.catalog
      .entries()
      .map(entry => ({ id: entry.id, name: entry.name || entry.id }))
      .sort(
        (a, b) =>
          sign *
          (a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' }) ||
            a.id.localeCompare(b.id)),
      );
  });

  /**
   * Whether the search or the order by name waits for the catalog, where the names live: asking
   * now would ask again once it arrives, and a search would come back with every course.
   */
  readonly waitingForCatalog = computed(() => {
    const state = this.catalog.state();
    const needsNames = foldText(this.searchQuery()) !== '' || this.sortKey() === 'courseName';
    return needsNames && (state === 'idle' || state === 'loading') && !this.selectedCourseId();
  });

  /** Whether a search is typed but the catalog failed: it cannot be resolved, and the page says so. */
  readonly searchUnavailable = computed(
    () =>
      foldText(this.searchQuery()) !== '' &&
      this.catalog.state() === 'error' &&
      !this.selectedCourseId(),
  );

  /** Whether no course of the catalog matches the search: nothing is asked. */
  readonly noMatchingCourse = computed(() => this.includedCourseIds()?.length === 0);

  /** The page the Backoffice is asked for: it filters, sorts and pages every course. */
  readonly serverQuery = computed<AcademicSummaryQuery>(() => {
    const metric = ACADEMIC_SORT_METRICS[this.sortKey()];
    const ids = this.includedCourseIds();
    const order = this.orderedCourseIds();
    return {
      page: this.page(),
      size: this.pageSize(),
      ...(metric ? { sort: [`${metric},${this.sortDirection()}`] } : {}),
      ...(order ? { order: { dimension: 'COURSE', values: [...order] } } : {}),
      ...(ids ? { include: [{ dimension: 'COURSE', values: [...ids] }] } : {}),
    };
  });

  /** The courses of the page on screen. */
  readonly paginatedCourses = computed(() =>
    this.noMatchingCourse() ? [] : this.service.courses(),
  );

  /** Courses that match, on every page. */
  readonly totalCourses = computed(() =>
    this.noMatchingCourse() ? 0 : this.service.totalElements(),
  );

  constructor() {
    this.catalog.ensureLoaded();
    this.destroyRef.onDestroy(() => {
      this.loadSubscription?.unsubscribe();
      this.stopPollingFn?.();
    });
    // A new page, order, search or course asks the Backoffice again; so does the catalog arriving.
    effect(() => {
      this.serverQuery();
      this.waitingForCatalog();
      untracked(() => this.refresh());
    });
    // A page past the last one (the courses changed meanwhile) comes back empty with courses left:
    // it moves to the last page that has them, so the pager never disappears.
    effect(() => {
      const total = this.service.totalElements();
      if (this.service.isLoading() || this.service.courses().length > 0 || total === 0) {
        return;
      }
      const last = Math.max(0, Math.ceil(total / this.pageSize()) - 1);
      if (untracked(() => this.page()) > last) {
        untracked(() => this.page.set(last));
      }
    });
  }

  ngOnInit(): void {
    this.setupPolling();
  }

  protected setupPolling(): () => void {
    this.stopPollingFn = pollEvery(
      () => {
        if (!this.periodError()) {
          this.refresh();
        }
      },
      {
        injector: this.injector,
        intervalMs: ACADEMIC_SUMMARY_POLL_INTERVAL_MS,
        isBusy: () => this.service.isLoading(),
      },
    );
    return this.stopPollingFn;
  }

  protected onCourseFilterChange(courseId: string): void {
    this.selectedCourseId.set(courseId);
    this.page.set(0);
  }

  protected onDateChange(): void {
    this.page.set(0);
    if (!this.periodError()) {
      this.refresh();
    }
  }

  protected refresh(): void {
    if (this.periodError() || this.waitingForCatalog()) return;
    this.loadSubscription?.unsubscribe();
    if (this.noMatchingCourse()) {
      this.service.clearCourses();
      return;
    }
    this.loadSubscription = this.service
      .load(this.fromDate(), this.toDate(), this.serverQuery())
      .subscribe();
  }

  protected onSortChange(sort: { key: string; direction: 'asc' | 'desc' }): void {
    this.sortKey.set(sort.key);
    this.sortDirection.set(sort.direction);
    this.page.set(0);
  }

  protected openDetail(course: AcademicCourseRow): void {
    this.selectedCourse.set(course);
    this.drawerOpen.set(true);
  }
}
