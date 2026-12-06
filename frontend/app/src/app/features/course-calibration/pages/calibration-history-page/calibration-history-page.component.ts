import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericPagination,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  Tone,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe, translateOr } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import {
  failureAnswer,
  formatScore,
  HistoryPage,
  HistoryRun,
  isFinalRun,
  meetsPar14,
  RunState,
  runTone,
} from '../../data-access/calibration.models';
import {
  CourseCalibrationVerificationService,
  verificationErrorCode,
} from '../../data-access/calibration-verification-api';
import {
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  IdempotencyKeys,
  QUIET_WIRE,
} from '../../data-access/course-calibration-api';
import { ReasonDrawerComponent } from '../../ui/reason-drawer/reason-drawer.component';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

/** Runs per page of the history. */
export const HISTORY_PAGE_SIZE: number = PAGE_SIZE.dense;

/** State filters of the history, offered while the whole history fits on one page. */
export const HISTORY_FILTERS = ['ALL', 'QUEUED', 'RUNNING', 'PASSED', 'FAILED'] as const;
export type HistoryFilter = (typeof HISTORY_FILTERS)[number];

type HistoryResult = Pick<HistoryPage, 'items' | 'total_elements'>;

/** A version of a rubric or a Golden Set, as the course lists it. */
interface NamedVersion {
  id: string;
  name: string;
  version: number;
}

/**
 * Calibration history of a course (`/courses/:cohortId/ai-consumption/calibration/history`) or,
 * with `scope="platform"`, of the platform (`/admin/llm/golden-set/history`): the same table over
 * the platform's runs, which have nothing to reactivate.
 *
 * Runs are read newest first and one page at a time, with their state, PAR-14
 * numbers and a link to its detail. The backend pages the whole history and does not filter it, so
 * the state filter is only offered while every run is on screen: on one page of many it would say
 * there are no runs of a state that other pages have.
 */
@Component({
  selector: 'app-calibration-history-page',
  imports: [
    AnnouncePaginationDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericPagination,
    GenericSegmented,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    ReasonDrawerComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './calibration-history-page.component.html',
  styleUrl: './calibration-history-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationHistoryPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly runs = inject(CourseCalibrationRunsService);
  private readonly rubricsApi = inject(CourseRubricsService);
  private readonly goldenSetsApi = inject(CourseGoldenSetsService);
  private readonly verification = inject(CourseCalibrationVerificationService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly calibration = inject(CALIBRATION_SCOPE, { optional: true });

  /** Whose history it is; the admin's routes say `platform`. */
  readonly scope = input<'course' | 'platform'>('course');
  readonly platform = computed(() => this.scope() === 'platform' && !!this.calibration?.flow);

  readonly pageSize = persistedPageSize(HISTORY_PAGE_SIZE);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  readonly courseId = computed(() => (this.platform() ? undefined : this.facade.cohort()?.id));
  readonly canWrite = computed(() => this.facade.canWrite());
  /**
   * The active calibration: its run is the only approved one that cannot be reactivated. A 404
   * (none yet) is expected, so its failure is not toasted.
   */
  readonly active = this.runs.activeResource(() => this.courseId(), QUIET_WIRE);
  private readonly courseRubrics = this.rubricsApi.rubricsResource(
    () => this.courseId(),
    QUIET_WIRE,
  );
  private readonly courseGoldenSets = this.goldenSetsApi.goldenSetsResource(
    () => this.courseId(),
    QUIET_WIRE,
  );
  /** Versions of the scope, to name the rubric and the Golden Set of each run. */
  readonly rubrics = {
    value: computed<{ items: NamedVersion[] } | undefined>(() =>
      this.platform() ? this.calibration?.rubrics.value() : this.courseRubrics.value(),
    ),
    error: computed(() =>
      this.platform() ? this.calibration?.rubrics.error() : this.courseRubrics.error(),
    ),
    reload: (): void =>
      void (this.platform() ? this.calibration?.rubrics.reload() : this.courseRubrics.reload()),
  };
  readonly goldenSets = {
    value: computed<{ items: NamedVersion[] } | undefined>(() =>
      this.platform() ? this.calibration?.cases.value() : this.courseGoldenSets.value(),
    ),
    error: computed(() =>
      this.platform() ? this.calibration?.cases.error() : this.courseGoldenSets.error(),
    ),
    reload: (): void =>
      void (this.platform() ? this.calibration?.cases.reload() : this.courseGoldenSets.reload()),
  };
  /** A list of versions that failed: its runs would read "not available" as if it did not exist. */
  readonly versionsFailed = computed(() => !!this.rubrics.error() || !!this.goldenSets.error());
  /** The run being reactivated, while its reason panel is open. */
  readonly reactivating = signal<string | null>(null);
  readonly reactivateBusy = signal(false);
  readonly reactivateError = signal('');
  private readonly reactivateKeys = new IdempotencyKeys();
  readonly page = signal(0);
  readonly filter = signal<HistoryFilter>('ALL');

  private readonly courseHistory = this.runs.historyResource(() => {
    const courseId = this.courseId();
    return courseId ? { courseId, page: this.page(), size: this.pageSize() } : undefined;
  }, QUIET_WIRE);
  private readonly readPage = computed<HistoryResult | undefined>(() => {
    if (!this.platform()) return this.courseHistory.value();
    const runs = this.calibration?.runs;
    const groups = runs?.groups();
    const total = runs?.total();
    return groups === undefined || total === undefined
      ? undefined
      : { items: groups.flatMap(group => group.runs), total_elements: total };
  });
  private readonly displayedPage = linkedSignal<
    { scope: string | undefined; answer: HistoryResult | undefined },
    HistoryResult | undefined
  >({
    source: () => ({
      scope: this.platform() ? 'platform' : this.courseId(),
      answer: this.readPage(),
    }),
    computation: ({ scope, answer }, previous) => {
      if (!scope) return undefined;
      if (previous?.source.scope === scope) return answer ?? previous?.value;
      return previous?.source.answer === answer ? undefined : answer;
    },
  });

  /** The page shows a failed read itself (an error state, or a callout over the last page). */
  readonly history = {
    value: this.displayedPage.asReadonly(),
    error: computed(() =>
      this.platform() ? this.calibration?.runs.error() : this.courseHistory.error(),
    ),
    isLoading: computed(() =>
      this.platform() ? !!this.calibration?.runs.isLoading() : this.courseHistory.isLoading(),
    ),
    reload: (): void =>
      void (this.platform() ? this.calibration?.runs.reload() : this.courseHistory.reload()),
  };

  readonly items = computed(() => this.history.value()?.items ?? []);
  readonly total = computed(() => this.history.value()?.total_elements ?? 0);
  /** How many pages the whole history has. */
  readonly pageCount = computed(() => Math.max(1, Math.ceil(this.total() / this.pageSize())));
  /** Every run is on screen, so filtering them by state tells the truth about the history. */
  readonly filterable = computed(() => this.pageCount() === 1);
  readonly filtered = computed(() => {
    const filter = this.filterable() ? this.filter() : 'ALL';
    return filter === 'ALL' ? this.items() : this.items().filter(run => run.state === filter);
  });
  /** Nothing to show yet: the first load, before any page arrived. */
  readonly firstLoad = computed(() => this.history.isLoading() && !this.history.value());

  readonly filterOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return HISTORY_FILTERS.map(value => ({
      value,
      label: this.i18n.t(`courses.calibration.history.filters.${value}`),
      count:
        value === 'ALL'
          ? this.items().length
          : this.items().filter(run => run.state === value).length,
    }));
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`courses.calibration.history.columns.${key}`);
    return [
      { key: 'created', header: header('created') },
      { key: 'state', header: header('state') },
      { key: 'mae', header: header('mae'), align: 'right' },
      { key: 'max_error', header: header('maxError'), align: 'right' },
      { key: 'rubric', header: header('rubric') },
      { key: 'golden_set', header: header('goldenSet') },
      { key: 'detail', header: header('detail') },
    ];
  });

  readonly rows = computed<GenericTableRow[]>(() => {
    const rubrics = this.rubrics.value()?.items ?? [];
    const goldenSets = this.goldenSets.value()?.items ?? [];
    return this.filtered().map(run => ({
      id: run.id,
      created: run.created_at ? this.date(run.created_at) : '—',
      state: run.state,
      mae: formatScore(run.mae_final, this.i18n.locale()),
      max_error: formatScore(run.max_individual_error, this.i18n.locale()),
      rubric: this.versionLabel(rubrics, run.rubric_version_id),
      golden_set: this.versionLabel(goldenSets, run.golden_set_version_id),
      verdict: this.verdict(run),
    }));
  });

  constructor() {
    effect(() => {
      if (!this.platform()) return;
      const page = this.page();
      const size = this.pageSize();
      untracked(() => this.calibration?.runs.setPage(page, size));
    });
    effect(() => {
      const answer = this.readPage();
      if (!answer) return;
      const lastPage = Math.max(0, Math.ceil(answer.total_elements / this.pageSize()) - 1);
      if (this.page() > lastPage) this.page.set(lastPage);
    });
  }

  /** Reads again only the lists that failed. */
  retryVersions(): void {
    if (this.rubrics.error()) this.rubrics.reload();
    if (this.goldenSets.error()) this.goldenSets.reload();
  }

  /**
   * @param versions the versions the course lists
   * @param id the version a run used
   * @returns its name and version; "not available" when the course does not list it, and a dash
   * when the run has none. Never a piece of the id.
   */
  private versionLabel(versions: readonly NamedVersion[], id: string | undefined): string {
    if (!id) {
      return '—';
    }
    const version = versions.find(item => item.id === id);
    return version
      ? this.i18n.t('courses.calibration.start.versionOption', {
          name: version.name,
          version: version.version,
        })
      : this.i18n.t('courses.calibration.history.versionUnavailable');
  }

  /** @param value a filter the segmented control emitted */
  setFilter(value: string): void {
    if ((HISTORY_FILTERS as readonly string[]).includes(value)) {
      this.filter.set(value as HistoryFilter);
    }
  }

  /** @param page the zero-based page the pager asked for */
  setPage(page: number): void {
    this.page.set(page);
  }

  /** @param size the rows per page the pager asked for; the history goes back to its first page */
  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  /** @param row a table row @returns the detail route of its run */
  runLink(row: GenericTableRow): string {
    const flow = this.calibration?.flow;
    if (this.platform() && flow) return flow.runLink(String(row['id'])).join('/');
    return `/courses/${this.courseId() ?? ''}/ai-consumption/calibration/runs/${String(row['id'])}`;
  }

  /** @param row a table row @returns the text of its state, never color alone */
  stateText(row: GenericTableRow): string {
    const state = row['state'] as RunState;
    const verdict = row['verdict'];
    const text = translateOr(
      this.i18n,
      `courses.calibration.run.state.${state}`,
      'common.unknownValue',
    );
    return verdict ? `${text} · ${this.i18n.t(String(verdict))}` : text;
  }

  /** @param row a table row @returns the badge tone of its state */
  stateTone(row: GenericTableRow): Tone {
    return runTone(row['state'] as RunState);
  }

  /**
   * @param row a table row
   * @returns whether the teacher can bring that run back as the active calibration: an approved
   *   run that is not the active one (llm-service checks its resources are still valid)
   */
  canReactivate(row: GenericTableRow): boolean {
    return (
      !this.platform() &&
      this.canWrite() &&
      row['state'] === 'PASSED' &&
      row['id'] !== this.active.value()?.calibration_run_id
    );
  }

  /** @param row the run whose reason panel opens */
  openReactivate(row: GenericTableRow): void {
    this.reactivateError.set('');
    this.reactivating.set(String(row['id']));
  }

  /** @param open whether the reason panel stays open */
  setReactivateOpen(open: boolean): void {
    if (!open) {
      this.reactivating.set(null);
    }
  }

  /** @param reason why the teacher brings that calibration back, kept in the audit trail */
  reactivate(reason: string): void {
    const courseId = this.courseId();
    const runId = this.reactivating();
    if (!courseId || !runId) {
      return;
    }
    this.reactivateBusy.set(true);
    this.reactivateError.set('');
    this.reactivateKeys
      .send(`reactivate|${courseId}|${runId}|${reason}`, key =>
        this.verification.reactivate(courseId, runId, reason, key),
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.reactivateBusy.set(false);
          this.reactivating.set(null);
          this.toast.success(this.i18n.t('courses.calibration.reactivation.done'));
          this.active.reload();
          this.history.reload();
        },
        error: (failure: unknown) => {
          this.reactivateBusy.set(false);
          const code = verificationErrorCode(failure);
          this.reactivateError.set(
            this.i18n.t(
              code
                ? `courses.calibration.verification.errors.${code}`
                : failureAnswer(failure)?.status === 403
                  ? 'courses.calibration.verification.errors.forbidden'
                  : 'courses.calibration.verification.errors.generic',
            ),
          );
        },
      });
  }

  /** A finished run with numbers says whether it meets PAR-14; any other says nothing more. */
  private verdict(run: HistoryRun): string | null {
    if (!isFinalRun(run.state) || run.mae_final === undefined) {
      return null;
    }
    return meetsPar14(run) ? 'courses.calibration.run.pass' : 'courses.calibration.run.fail';
  }

  private date(value: string): string {
    return this.regionalFormat.dateTime(value);
  }
}
