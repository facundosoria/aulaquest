import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericButton,
  GenericCallout,
  GenericChartPoint,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericSubtitle,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  MAX_PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  persistedViewPageSize,
} from '../../../../../../core/pagination';
import { foldText } from '../../../../../../core/utils/fold-text';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { DashboardAccessibleChartComponent } from '../../../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import { backofficeErrorText } from '../../../08-resilience-error-api';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService, isCohortId } from '../../../../data-access/course-lookup.service';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { isCourseInRange } from '../../../../utils/date-range.util';
import { formatCount, formatNps, formatPercent } from '../../../../utils/kpi-format.util';
import { ToastService } from '../../../../../../core/services/toast.service';
import { ExportService } from '../../../../../../core/services/export.service';
import { CsatKpi, CsatKpiStatus, NpsKpi, csatKpiStatus } from '../../data-access/csat-kpi.models';
import {
  CourseKpiPage,
  CourseKpiPageQuery,
  CourseKpiSortColumn,
  KpiExportRequest,
  kpiExportFileName,
} from '../../data-access/kpi-dashboard.service';
import { CsatKpiReadService } from '../../data-access/csat-kpi-read.service';
import { SURVEY_COMMENTS_ENABLED } from '../../data-access/survey-comments.flag';
import { KPI_DASHBOARD_HELP_TOPICS } from '../../help-topics';
import { CourseKpiCardComponent } from '../../ui/course-kpi-card/course-kpi-card.component';
import {
  CourseKpiSort,
  CourseKpiTableComponent,
} from '../../ui/course-kpi-table/course-kpi-table.component';
import { KpiExportMenuComponent } from '../../ui/kpi-export-menu/kpi-export-menu.component';
import { KpiStatCardComponent } from '../../ui/kpi-stat-card/kpi-stat-card.component';
import { SurveyCommentsBlockComponent } from '../survey-comments-block/survey-comments-block.component';

/** Star keys shown in the distribution, "1" to "5". */
const STAR_KEYS = ['1', '2', '3', '4', '5'];

/** Height in pixels of the charts: without it the kit stretches them to the width of the page. */
const CHART_HEIGHT = 240;

/** Fixed height in pixels of each chart view (drawing + caption), so both side-by-side blocks stay aligned across views. */
const CHART_VIEW_HEIGHT = 293;

/** NPS scores of each group, as the Backoffice counts them: promoters 9-10, passives 7-8, detractors 1-6. */
const NPS_PROMOTER_SCORES = ['9', '10'];
const NPS_PASSIVE_SCORES = ['7', '8'];
const NPS_DETRACTOR_SCORES = ['1', '2', '3', '4', '5', '6'];

/** Answers of a group of NPS scores; a score nobody gave counts as zero. */
const countScores = (distribution: Partial<Record<string, number>>, scores: string[]): number =>
  scores.reduce((total, score) => total + (distribution[score] ?? 0), 0);

/**
 * Column the Backoffice sorts each table header by. The course name is not here: the names live in
 * Courses, so the screen orders the ids it sends by name instead.
 */
const COURSE_KPI_SORT_COLUMNS: Readonly<Record<string, CourseKpiSortColumn | undefined>> = {
  satisfiedPct: 'satisfied_pct',
  detractorPct: 'detractor_pct',
  responses: 'responses',
  abstentions: 'abstentions',
  npsScore: 'nps',
  participationPct: 'participation',
  status: 'status',
};

/** Whether two lists of course ids are the same, in the same order (null for every course). */
const sameIds = (left: readonly string[] | null, right: readonly string[] | null): boolean =>
  left === right ||
  (left !== null &&
    right !== null &&
    left.length === right.length &&
    left.every((id, index) => id === right[index]));

/** Tabs of the page: the consolidated view and one card per course (HU22 / S3-25). */
export type KpiTab = 'general' | 'courses';

/** Ids of the tabs, in order; each one has its label under `admin.kpiDashboard.tabs`. */
const KPI_TAB_IDS: readonly KpiTab[] = ['general', 'courses'];

/** Storage key for the per-course layout preference; falls back to the System Settings default. */
export const KPI_COURSES_VIEW_KEY = 'tpi.view.admin.kpiCourses';

/** Storage key suffix for per-view page sizes in Cursos, synced with System Settings default limit. */
export const KPI_COURSES_PAGE_SIZE_KEY = 'admin.kpiCourses';

/**
 * KPI dashboard page (HU13 / #322, HU22 / S3-25 and S3-26): the CSAT cards with the
 * sample-insufficient and course-close warnings, plus the per-star distribution and the
 * "Descargar" menu (CSV, PDF, Excel) of the course on screen or of the whole platform. The
 * "General" tab shows the consolidated ones of the platform until the admin picks a course by
 * its name, which shows that course's; the "Cursos" tab shows one card or table row per course.
 * The "General" tab reads the Backoffice platform endpoint, which answers one entry per course; the
 * "Cursos" tab asks the Backoffice for one page at a time, filtered and sorted there.
 */
@Component({
  selector: 'app-kpi-dashboard-page',
  imports: [
    AnnouncePaginationDirective,
    GenericSubtitle,
    CourseKpiCardComponent,
    CourseKpiTableComponent,
    CoursePickerComponent,
    DashboardAccessibleChartComponent,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericTabs,
    GenericTitle,
    GenericViewToggle,
    HelpHintComponent,
    KpiExportMenuComponent,
    KpiStatCardComponent,
    SurveyCommentsBlockComponent,
    TPipe,
  ],
  providers: [CourseLookupService],
  templateUrl: './kpi-dashboard-page.component.html',
  styleUrl: './kpi-dashboard-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KpiDashboardPageComponent {
  private readonly commentsEnabled = inject(SURVEY_COMMENTS_ENABLED);
  private readonly service = inject(CsatKpiReadService);
  private readonly courses = inject(CourseLookupService);
  private readonly courseCatalog = inject(AdminCourseCatalogService, { optional: true });
  private readonly exportService = inject(ExportService);
  private readonly toastService = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Help of the heading of the page and of the distribution. */
  protected readonly help = KPI_DASHBOARD_HELP_TOPICS;

  /** Height of the star chart and of the NPS chart. */
  protected readonly chartHeight = CHART_HEIGHT;

  /** Shared view height of both charts across bar, donut, horizontal and table modes. */
  protected readonly chartViewHeight = CHART_VIEW_HEIGHT;

  /** Formatters of the KPI values, shared with the course cards. */
  readonly formatPercent = formatPercent;
  readonly formatCount = formatCount;
  readonly formatNps = formatNps;

  /** Tabs of the page, named in the language on screen. */
  readonly tabs = computed<GenericTabItem[]>(() =>
    KPI_TAB_IDS.map(id => ({ id, label: this.i18n.t(`admin.kpiDashboard.tabs.${id}`) })),
  );

  /** Tab on screen: the page opens on the consolidated KPIs. */
  readonly activeTab = signal<KpiTab>('general');

  /** Id of the course picked; empty for the whole platform. */
  readonly course = signal('');

  /** The consolidated KPIs of the platform, which the "General" tab opens on. */
  private readonly consolidated = this.service.consolidatedResource();

  /** The KPIs of the course picked in the "General" tab; nothing is asked for the platform. */
  private readonly pickedCourse = this.service.courseResource(() =>
    this.course() === '' ? undefined : this.course(),
  );

  /** The read behind the "General" tab: the consolidated, or the course picked. */
  private readonly generalRead = computed(() =>
    this.course() === '' ? this.consolidated : this.pickedCourse,
  );

  /** Courses view layout, initialized from the per-screen preference or System Settings default. */
  readonly coursesViewMode = signal<ViewMode>(readPersistedViewMode(KPI_COURSES_VIEW_KEY, 'cards'));

  /** Items per page for the active Cursos layout, synchronized with System Settings. */
  readonly coursesPageSize = persistedViewPageSize(
    () => this.coursesViewMode(),
    KPI_COURSES_PAGE_SIZE_KEY,
  );

  /** Preset page-size options offered in the Cursos pager alongside custom input. */
  protected readonly coursesPageSizeOptions = computed<number[]>(() =>
    this.coursesViewMode() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );

  protected readonly maxPageSize = MAX_PAGE_SIZE;

  /** Search query filtering the Cursos list by resolved course name. */
  readonly courseSearch = signal('');

  /** Inclusive lower cohort date bound (`yyyy-MM-dd`) filtering the Cursos list. */
  readonly courseFromDate = signal('');

  /** Inclusive upper cohort date bound (`yyyy-MM-dd`) filtering the Cursos list. */
  readonly courseToDate = signal('');

  /** Validation key when the Cursos date range is inverted (`to < from`). */
  readonly coursePeriodError = computed<string | null>(() => {
    const from = this.courseFromDate();
    const to = this.courseToDate();
    return from !== '' && to !== '' && to < from ? 'admin.kpiDashboard.period.reversed' : null;
  });

  /** Catalog metadata keyed by course id for cohort start/end date filtering. */
  private readonly catalogByCourseId = computed<ReadonlyMap<string, CourseCatalogEntry>>(() => {
    const entries = this.courseCatalog?.entries() ?? [];
    return new Map(entries.map(entry => [entry.id, entry]));
  });

  /** Resolved course names keyed by course id for the list table view of the page on screen. */
  protected readonly courseNamesMap = computed<ReadonlyMap<string, string>>(() => {
    const map = new Map<string, string>();
    for (const entry of this.visibleCourseKpis()) {
      if (entry.courseId !== null) {
        map.set(entry.courseId, this.courseName(entry.courseId));
      }
    }
    return map;
  });

  /** Sort applied to the whole filtered collection, shared by list and card views. */
  readonly coursesSort = signal<CourseKpiSort>({ key: '', direction: 'asc' });

  /**
   * Courses the Backoffice is asked for, in the order to show them; null asks for every course.
   * The names and the dates of the courses live in Courses, so the search, the dates and the order
   * by name are resolved here over the courses of the catalog. When the date range is reversed
   * (`coursePeriodError() !== null`), only the search applies, so the user sees the warning without
   * losing the results.
   */
  readonly requestedCourseIds = computed<readonly string[] | null>(
    () => {
      const query = foldText(this.courseSearch());
      const periodInvalid = this.coursePeriodError() !== null;
      const from = periodInvalid ? '' : this.courseFromDate();
      const to = periodInvalid ? '' : this.courseToDate();
      const { key, direction } = this.coursesSort();
      const byName = key === 'courseName';
      if (query === '' && from === '' && to === '' && !byName) {
        return null;
      }
      const catalog = this.catalogByCourseId();
      const language = this.i18n.lang();
      const matching = [...catalog.keys()].filter(id => {
        if (query !== '' && !foldText(this.courseName(id)).includes(query)) {
          return false;
        }
        const catalogEntry = catalog.get(id);
        return from === '' && to === ''
          ? true
          : catalogEntry === undefined || isCourseInRange(catalogEntry, from, to);
      });
      const sign = direction === 'desc' ? -1 : 1;
      return matching
        .map(id => ({ id, name: this.courseName(id) }))
        .sort(
          (left, right) =>
            sign *
            (left.name.localeCompare(right.name, language, {
              sensitivity: 'base',
              numeric: true,
            }) || left.id.localeCompare(right.id)),
        )
        .map(entry => entry.id);
    },
    { equal: sameIds },
  );

  /** Zero-based current page in Cursos; resets to 0 whenever filters, sort or page size change. */
  readonly coursesPage = linkedSignal({
    source: () => ({
      ids: this.requestedCourseIds(),
      sort: this.coursesSort(),
      size: this.coursesPageSize(),
    }),
    computation: () => 0,
  });

  /** What the Cursos tab asks the Backoffice for; nothing outside the tab or when no course matches. */
  private readonly coursePageQuery = computed<CourseKpiPageQuery | undefined>(() => {
    const courseIds = this.requestedCourseIds();
    if (this.activeTab() !== 'courses' || courseIds?.length === 0) {
      return undefined;
    }
    const { key, direction } = this.coursesSort();
    const column = COURSE_KPI_SORT_COLUMNS[key];
    return {
      courseIds,
      sort: column ? { column, direction } : null,
      page: this.coursesPage(),
      size: this.coursesPageSize(),
    };
  });

  /** The page of the Cursos tab, filtered, sorted and paged by the Backoffice. */
  readonly coursePage = this.service.coursePageResource(() => this.coursePageQuery());

  /** The last page that arrived, kept while the next one loads so the list does not blink. */
  private readonly lastCoursePage = linkedSignal<
    CourseKpiPage | undefined,
    CourseKpiPage | undefined
  >({
    source: () => (this.coursePage.hasValue() ? this.coursePage.value() : undefined),
    computation: (next, previous) => next ?? previous?.value,
  });

  /** Whether no known course matches the search or the dates: nothing is asked. */
  private readonly noMatchingCourse = computed(() => this.requestedCourseIds()?.length === 0);

  /** Courses shown on the active page in Cursos. */
  readonly visibleCourseKpis = computed<CsatKpi[]>(() =>
    this.noMatchingCourse() ? [] : (this.lastCoursePage()?.items ?? []),
  );

  /** Courses that match the search and the dates, on every page. */
  readonly coursesTotal = computed(() =>
    this.noMatchingCourse() ? 0 : (this.lastCoursePage()?.total ?? 0),
  );

  /** Whether the first page of the Cursos tab is still on its way. */
  readonly coursesLoading = computed(
    () =>
      !this.noMatchingCourse() && this.lastCoursePage() === undefined && !this.coursePage.error(),
  );

  /** Load failure of the page of the Cursos tab. */
  readonly coursesError = computed(() =>
    this.noMatchingCourse() ? undefined : this.coursePage.error(),
  );

  /** Why the page of the Cursos tab could not be read, in the user's language. */
  readonly coursesErrorReason = computed(() => {
    this.i18n.lang();
    const error = this.coursesError();
    return error ? backofficeErrorText(error, this.i18n).message : '';
  });

  /** Shows the pager only once items exceed the smallest preset option or the chosen size. */
  protected readonly showCoursesPagination = computed(
    () =>
      this.coursesTotal() > this.coursesPageSizeOptions()[0] ||
      this.coursesTotal() > this.coursesPageSize(),
  );

  /** Course the "General" menu downloads: the one picked, or null for the whole platform. */
  readonly generalExportCourseId = computed(() => (this.course() === '' ? null : this.course()));

  /** Whether the file of the "General" menu is the one on its way, not a card's. */
  readonly generalDownloading = computed(
    () => this.isDownloading() && this.downloadingCourseId() === this.generalExportCourseId(),
  );

  /** CSAT KPIs on screen: the ones of the course picked, or the consolidated ones of the platform. */
  readonly kpi = computed<CsatKpi | null>(() => {
    const read = this.generalRead();
    // A failed read has no value to give: reading it would throw.
    const kpi = read.hasValue() ? (read.value() ?? null) : null;
    // The consolidated carries the platform marker ("ALL") as its course id: no course is on screen.
    return kpi !== null && this.course() === '' ? { ...kpi, courseId: null } : kpi;
  });

  /** Points of the star chart, one per star, with the same labels as the text list under it. */
  readonly starChartPoints = computed<GenericChartPoint[]>(() => {
    const distribution = this.kpi()?.distribution ?? {};
    // `lang()` makes the labels follow the language, which `t()` alone does not.
    this.i18n.lang();
    return STAR_KEYS.map(star => ({
      label: this.i18n.t(
        star === '1'
          ? 'admin.kpiDashboard.distribution.oneStar'
          : 'admin.kpiDashboard.distribution.stars',
        { count: star },
      ),
      value: distribution[star] ?? 0,
    }));
  });

  /**
   * Points of the NPS donut, in answers: the donut writes the sum of its points in the center, so
   * counts show the real total, where rounded shares would add up to 99.9 %. Empty while any share
   * is hidden, so no chart shows partial data.
   */
  readonly npsChartPoints = computed<GenericChartPoint[]>(() => {
    const nps: Partial<NpsKpi> = this.kpi()?.nps ?? {};
    const {
      promotersPct = null,
      passivesPct = null,
      detractorsPct = null,
      distribution = {},
    } = nps;
    this.i18n.lang();
    if (promotersPct === null || passivesPct === null || detractorsPct === null) {
      return [];
    }
    return [
      {
        label: this.i18n.t('admin.kpiDashboard.npsChart.promoters'),
        value: countScores(distribution, NPS_PROMOTER_SCORES),
      },
      {
        label: this.i18n.t('admin.kpiDashboard.npsChart.passives'),
        value: countScores(distribution, NPS_PASSIVE_SCORES),
      },
      {
        label: this.i18n.t('admin.kpiDashboard.npsChart.detractors'),
        value: countScores(distribution, NPS_DETRACTOR_SCORES),
      },
    ];
  });

  /** Whether a KPI file is being downloaded. */
  readonly isDownloading = signal(false);

  /** Course whose file is being downloaded, so only its card says so; null for none or the platform. */
  readonly downloadingCourseId = signal<string | null>(null);

  /** Whether the KPIs of the "General" tab are loading; the "Cursos" tab tells its own. */
  readonly isLoading = computed(
    () => this.activeTab() === 'general' && this.generalRead().isLoading(),
  );

  /** Load failure of the KPIs of the "General" tab; the "Cursos" tab tells its own. */
  readonly loadError = computed(() =>
    this.activeTab() === 'general' ? this.generalRead().error() : undefined,
  );

  /**
   * Whether the platform has no course with KPIs at all: the page asked now, with no search and no
   * dates, came back empty. It reads the page of the current query, never the last one kept while the
   * next loads, so clearing a search that found nothing does not hide the toolbar being typed in.
   */
  readonly noCourseKpis = computed(
    () =>
      this.requestedCourseIds() === null &&
      this.coursePage.hasValue() &&
      this.coursePage.value()?.total === 0,
  );

  /** Why the KPIs could not be read and what to do, in the user's language (never the server text). */
  readonly loadErrorReason = computed(() => {
    this.i18n.lang();
    const error = this.loadError();
    return error ? backofficeErrorText(error, this.i18n).message : '';
  });

  /** Why the values on screen are shown or hidden; null while there is no KPI. */
  readonly status = computed<CsatKpiStatus | null>(() => {
    const kpi = this.kpi();
    return kpi ? csatKpiStatus(kpi) : null;
  });

  /** Whether no survey reached the Backoffice yet: there is nothing to show, not even zeros. */
  readonly noData = computed(() => this.status() === 'NO_DATA');

  /** Whether the answers are below the PAR-18 threshold. */
  readonly insufficientSample = computed(() => this.status() === 'INSUFFICIENT_SAMPLE');

  /** Whether the scores are only visible after the course closes. */
  readonly availableAfterCourseClose = computed(
    () => this.status() === 'AVAILABLE_AFTER_COURSE_CLOSE',
  );

  /**
   * Cohort whose open comments are shown: the course picked, when it is a cohort id (T02 reads a
   * cohort by UUID only) and its values are visible. T02 would answer an empty page otherwise, so
   * the block is not offered at all while the sample is short or the survey is still open, nor while
   * the {@link SURVEY_COMMENTS_ENABLED} flag is off (then nothing is asked of T02).
   */
  protected readonly commentsCohortId = computed<string | null>(() => {
    const id = this.course();
    return this.commentsEnabled && id !== '' && isCohortId(id) && this.status() === 'AVAILABLE'
      ? id
      : null;
  });

  constructor() {
    // Each card and row names its course: ask for the names of the courses on the page on screen.
    effect(() =>
      this.courses.request(
        this.visibleCourseKpis()
          .map(entry => entry.courseId)
          .filter((id): id is string => id !== null),
      ),
    );
  }

  /**
   * Shows the course picked in the "General" tab, or the whole platform.
   *
   * @param id the course picked; empty for the whole platform.
   */
  pickCourse(id: string): void {
    // The consolidated is read once: coming back to it from a course asks it again, so the figures of
    // the platform are never older than the visit to the course.
    if (id === '' && this.course() !== '') {
      this.consolidated.reload();
    }
    this.course.set(id);
  }

  /**
   * Switches the tab on screen; an id that is not a tab of the page is ignored.
   *
   * @param id the id of the tab the user picked.
   */
  selectTab(id: string): void {
    if (id === 'general' || id === 'courses') {
      this.activeTab.set(id);
    }
  }

  /** Switches between card grid and list table layouts in Cursos and persists the preference. */
  protected setCoursesViewMode(mode: ViewMode): void {
    this.coursesViewMode.set(mode);
    persistViewMode(KPI_COURSES_VIEW_KEY, mode);
  }

  /** Moves to another Cursos page and returns keyboard focus to the results container. */
  protected changeCoursesPage(nextPage: number): void {
    this.coursesPage.set(nextPage);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('.courses-results')?.focus(),
      { injector: this.injector },
    );
  }

  /** Updates the page size for the active Cursos layout and persists it via System Settings. */
  protected changeCoursesPageSize(nextSize: number): void {
    this.coursesPageSize.set(nextSize);
  }

  /** Resets the search and cohort date filters in the Cursos tab. */
  clearCourseFilters(): void {
    this.courseSearch.set('');
    this.courseFromDate.set('');
    this.courseToDate.set('');
  }

  /**
   * Name the card of a course shows: the one the lookup gives, never a piece of the id.
   *
   * @param courseId the course the card belongs to, or null.
   * @returns the readable name, or an unnamed-course text while it is unknown.
   */
  courseName(courseId: string | null): string {
    return this.courses.label(courseId ?? '');
  }

  /**
   * Downloads the KPIs of a course, or of the platform, in the format picked (HU22). The KPIs
   * have no period: cohort dates filter the Courses collection, not the exported metrics.
   *
   * @param request the course (null for the platform) and the format.
   */
  downloadExport(request: KpiExportRequest): void {
    if (this.isDownloading()) {
      return;
    }
    // A blank course id downloads the platform, like a null one.
    const courseId =
      request.courseId === null || request.courseId.trim() === '' ? null : request.courseId.trim();
    this.isDownloading.set(true);
    this.downloadingCourseId.set(courseId);

    const filename = kpiExportFileName(
      courseId === null ? 'platform' : 'course',
      request.format,
      new Date(),
    );
    const target =
      courseId === null
        ? this.i18n.t('admin.kpiDashboard.export.platformName')
        : this.courseName(courseId);

    this.service
      .downloadKpisExport(courseId, request.format)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: blob => {
          if (!blob || blob.size === 0) {
            this.finishDownload();
            this.downloadFailed('emptyFile');
            return;
          }

          // An error answered as JSON is not a file.
          if (blob.type.includes('application/json') || blob.type.includes('text/json')) {
            this.finishDownload();
            this.downloadFailed('notFile');
            return;
          }

          try {
            this.exportService.saveBlob(blob, filename);
            this.toastService.success(
              this.i18n.t('admin.kpiDashboard.toast.downloaded.title'),
              this.i18n.t('admin.kpiDashboard.toast.downloaded.body', { course: target }),
            );
          } catch {
            this.toastService.error(
              this.i18n.t('admin.kpiDashboard.toast.saveFailed.title'),
              this.i18n.t('admin.kpiDashboard.toast.saveFailed.body'),
            );
          } finally {
            this.finishDownload();
          }
        },
        error: () => {
          this.finishDownload();
          this.downloadFailed('requestFailed');
        },
      });
  }

  /** Retries the read of the "General" tab after a failure: the consolidated or the course picked. */
  reload(): void {
    this.generalRead().reload();
  }

  /** Retries the page of the Cursos tab after a failure. */
  reloadCoursePage(): void {
    this.coursePage.reload();
  }

  /**
   * Tells the user that the file could not be downloaded.
   *
   * @param reason which failure it was; its text lives under `admin.kpiDashboard.toast.downloadFailed`.
   */
  private downloadFailed(reason: 'emptyFile' | 'notFile' | 'requestFailed'): void {
    this.toastService.error(
      this.i18n.t('admin.kpiDashboard.toast.downloadFailed.title'),
      this.i18n.t(`admin.kpiDashboard.toast.downloadFailed.${reason}`),
    );
  }

  /**
   * Ends the download in course: every download menu is free again.
   */
  private finishDownload(): void {
    this.isDownloading.set(false);
    this.downloadingCourseId.set(null);
  }
}
