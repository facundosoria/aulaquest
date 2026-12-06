import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import {
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  parsePageSize,
  persistedPageSize,
} from '../../../../../../core/pagination';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { ListFilterBarComponent } from '../../../../../../shared/ui/list-filter-bar/list-filter-bar.component';

import {
  ReportDimension,
  ReportDimensionFilter,
  ReportMetric,
  ReportRange,
  ReportRunResponse,
  RiskLevel,
} from '../../../../data-access/reports.models';
import { RISK_LEVEL_LABELS, riskLevelLabel } from '../../../../data-access/risk-labels';

import { FreshnessNotice, buildFreshnessNotice } from '../../data-access/freshness';
import { dimensionLabel, metricLabel } from '../../data-access/report-builder.models';
import {
  NO_FILTERS,
  ReportRangeFilter,
  ReportTableFilters,
  activeFilterCount,
  activeRangeCount,
  normalizeText,
  parseBound,
} from '../../data-access/report-table-filter';
import { hasSurveyMetric } from '../../data-access/cohort-metrics';
import { REPORT_BUILDER_HELP_TOPICS } from '../../help-topics';

/** Shown in a cell when the backend has no value for that metric and group. */
export const MISSING_VALUE = '—';

/** The values a dimension of the report takes, by dimension: the value the engine groups by and its text. */
/** Whether the values of the dimensions of a report are known, on their way or failed. */
export type ReportOptionsState = 'ready' | 'loading' | 'error';

export type ReportDimensionOptions = Partial<
  Record<ReportDimension, readonly GenericSelectOption[]>
>;

/**
 * What the table asks the Backoffice for: the page and its filters. The engine filters every row
 * before it cuts the page, so the page and the total cover the whole report.
 */
export interface ReportResultsQuery {
  /** Zero-based page. */
  page: number;
  size: number;
  /** The value chosen in each dimension select. */
  include?: ReportDimensionFilter[];
  /** The search, resolved to the values of each dimension whose text matches it. */
  includeAny?: ReportDimensionFilter[];
  ranges?: ReportRange[];
}

/** A select of the filter bar: one dimension of the report and the values it takes. */
interface DimensionFilter {
  readonly dimension: ReportDimension;
  readonly label: string;
  readonly options: GenericSelectOption[];
}

/** A pair of number fields: the bounds of one metric column. */
interface MetricRange {
  readonly metric: string;
  readonly minLabel: string;
  readonly maxLabel: string;
}

/**
 * Presentational result of a report run (15-T8): one page of the report, the data freshness and
 * the metrics whose source contract is not available yet. The search, the selects and the bounds of
 * the filter bar travel to the Backoffice (`queryChange`), which filters and pages every row: the
 * names of courses and challenges live in other services, so the search is resolved here over the
 * texts of the values each dimension takes (`dimensionOptions`) and sent as those values. The
 * help of the survey metrics sits beside the heading. Whatever the host projects goes between the
 * heading and the notices (the download of the file).
 */
@Component({
  selector: 'app-report-results',
  imports: [
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericTable,
    GenericTitle,
    HelpHintComponent,
    ListFilterBarComponent,
    TPipe,
  ],
  templateUrl: './report-results.component.html',
  styleUrls: [
    '../../../../../../shared/ui/table-pager/table-pager.css',
    './report-results.component.css',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportResultsComponent {
  private readonly format = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  /** The page of the report the Backoffice answered for the query on screen. */
  readonly response = input.required<ReportRunResponse>();

  /** True while the report loads; marks the results busy for assistive technology. */
  readonly loading = input(false);

  /** Run on display: a new run starts with no search, no filter and the first page. */
  readonly runId = input(0);

  /** Resolved course names by id, when the caller has them. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Resolved challenge titles by id, when the caller has them. */
  readonly challengeNames = input<ReadonlyMap<string, string>>(new Map());

  /**
   * The values each dimension takes, for its select and for the search. A dimension whose values
   * are not known yet, or could not be read, is left out: the search never sends it.
   */
  readonly dimensionOptions = input<ReportDimensionOptions>({});

  /** Whether the values a dimension is missing are still on their way or could not be read. */
  readonly optionsState = input<ReportOptionsState>('ready');

  /** Asks again for the values that could not be read. */
  readonly retryOptions = output<void>();

  /** The page and the filters to ask for; emitted whenever they change. */
  readonly queryChange = output<ReportResultsQuery>();

  protected readonly help = REPORT_BUILDER_HELP_TOPICS;

  /** Rows per page to choose from. */
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** Search and filters in force; a new run clears them. */
  protected readonly filters = linkedSignal<number, ReportTableFilters>({
    source: () => this.runId(),
    computation: () => NO_FILTERS,
  });

  /** Zero-based page asked for; a new run, a filter or a new size goes back to the first. */
  private readonly requestedPage = linkedSignal<unknown, number>({
    source: () => ({ run: this.runId(), filters: this.filters(), size: this.pageSize() }),
    computation: () => 0,
  });

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);

  /** The query of the table, as the Backoffice reads it. */
  private readonly query = computed<ReportResultsQuery>(
    () => {
      const filters = this.filters();
      const { groupBy, metrics } = this.response();
      return {
        page: this.requestedPage(),
        size: this.pageSize(),
        ...optional('include', includeOf(filters, groupBy)),
        ...optional('includeAny', searchOf(filters.query, groupBy, this.dimensionOptions())),
        ...optional('ranges', rangesOf(filters, metrics)),
      };
    },
    { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) },
  );

  /**
   * Why the search leaves some dimension out: its values are on their way, or could not be read.
   * Null when nothing is typed or every dimension can be searched, so a search that matches nothing
   * is never mistaken for one that could not be made.
   */
  protected readonly searchNotice = computed<'loading' | 'error' | null>(() => {
    if (this.filters().query.trim() === '' || this.optionsState() === 'ready') {
      return null;
    }
    const options = this.dimensionOptions();
    return this.response().groupBy.some(dimension => options[dimension] === undefined)
      ? (this.optionsState() as 'loading' | 'error')
      : null;
  });

  constructor() {
    effect(() => {
      const query = this.query();
      untracked(() => this.queryChange.emit(query));
    });
  }

  /** Dimension columns first, then one column per metric, in the order requested. */
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      ...this.response().groupBy.map(dimension => ({
        key: dimension,
        header: dimensionLabel(dimension, this.i18n),
      })),
      ...this.response().metrics.map(metric => ({
        key: metric,
        header: metricLabel(metric, this.i18n),
        align: 'right' as const,
      })),
    ];
  });

  /** The rows of the page on screen: what the table draws. */
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const { groupBy, metrics, rows } = this.response();
    const names: DimensionNames = {
      courses: this.courseNames(),
      challenges: this.challengeNames(),
    };
    return rows.map(row => {
      const cells: Record<string, string | number> = {};
      for (const dimension of groupBy) {
        cells[dimension] = dimensionCell(dimension, row.dimensions[dimension], names, this.i18n);
      }
      for (const metric of metrics) {
        cells[metric] = row.values[metric] ?? MISSING_VALUE;
      }
      return cells;
    });
  });

  /** Rows the search and the filters leave, on every page. */
  protected readonly total = computed(() => this.response().totalElements);

  /**
   * Whether the report itself has no row, before any filter: then there is nothing to filter. A
   * Backoffice that predates `unfiltered_elements` is read by its total.
   */
  protected readonly reportEmpty = computed(
    () => (this.response().unfilteredElements ?? this.response().totalElements) === 0,
  );

  /** Page on screen, zero-based, as the Backoffice answered it. */
  protected readonly page = computed(() => this.response().page);

  /** Everything fits in the smallest page: no pager. */
  protected readonly showPager = computed(() => this.total() > PAGE_SIZE_OPTIONS.dense[0]);

  /** Filters and search in force, for "Clear filters (n)". */
  protected readonly activeCount = computed(() => activeFilterCount(this.filters()));

  /** Metrics with a bound in force; they live in the disclosure of the bar. */
  protected readonly activeRanges = computed(() => activeRangeCount(this.filters()));

  /** One select per dimension of the report, with the values it takes. */
  protected readonly dimensionFilters = computed<DimensionFilter[]>(() => {
    this.i18n.lang();
    const all: GenericSelectOption = { value: '', label: this.i18n.t('common.filters.all') };
    const options = this.dimensionOptions();
    return this.response().groupBy.map(dimension => ({
      dimension,
      label: dimensionLabel(dimension, this.i18n),
      options: [all, ...(options[dimension] ?? [])],
    }));
  });

  /** One pair of bounds per metric column. */
  protected readonly metricRanges = computed<MetricRange[]>(() => {
    this.i18n.lang();
    return this.response().metrics.map(metric => {
      const label = metricLabel(metric, this.i18n);
      return {
        metric,
        minLabel: this.i18n.t('admin.reportBuilder.results.filters.rangeMin', { metric: label }),
        maxLabel: this.i18n.t('admin.reportBuilder.results.filters.rangeMax', { metric: label }),
      };
    });
  });

  readonly unavailableLabels = computed(() => {
    this.i18n.lang();
    return this.response().unavailableMetrics.map(metric => metricLabel(metric, this.i18n));
  });

  /**
   * The one freshness notice of the run: the cut-off and the late sources when the data is
   * stale, plus the metrics the engine cannot compute yet. It is null when everything is fresh
   * and complete, so nothing is rendered.
   */
  readonly freshnessNotice = computed<FreshnessNotice | null>(() => {
    this.i18n.lang();
    return buildFreshnessNotice(
      this.response().freshness,
      this.unavailableLabels(),
      this.i18n,
      this.format,
    );
  });

  /** Whether the run has a survey metric, which is what the help beside the heading explains. */
  protected readonly hasSurvey = computed(() => hasSurveyMetric(this.response().metrics));

  /** The metrics and the grouping of the report, read under the heading. */
  protected readonly subtitle = computed(() => {
    this.i18n.lang();
    const { metrics, groupBy } = this.response();
    const key = 'admin.reportExport.dynamic.summary';
    const grouping =
      groupBy.length === 0
        ? this.i18n.t(`${key}.ungrouped`)
        : this.i18n.t(`${key}.grouping`, {
            grouping: groupBy.map(dimension => dimensionLabel(dimension, this.i18n)).join(', '),
          });
    const named = this.i18n.t(`${key}.metrics`, {
      metrics: metrics.map(metric => metricLabel(metric, this.i18n)).join(', '),
    });
    return `${named} ${grouping}`;
  });

  protected rangeOf(metric: string): ReportRangeFilter {
    return this.filters().ranges[metric] ?? { min: '', max: '' };
  }

  protected onQueryChange(query: string): void {
    this.filters.update(current => ({ ...current, query }));
  }

  protected onDimensionChange(dimension: string, chosen: string | undefined): void {
    this.filters.update(current => ({
      ...current,
      dimensions: { ...current.dimensions, [dimension]: chosen ?? '' },
    }));
  }

  /** Sets one bound ("min" or "max") of the range filter of a metric column. */
  onBoundChange(metric: string, bound: keyof ReportRangeFilter, value: string): void {
    this.filters.update(current => ({
      ...current,
      ranges: { ...current.ranges, [metric]: { ...this.rangeOf(metric), [bound]: value } },
    }));
  }

  protected clearFilters(): void {
    this.filters.set(NO_FILTERS);
  }

  protected onPageChange(page: number): void {
    this.requestedPage.set(Math.max(0, page));
  }

  protected onPageSizeChange(size: number): void {
    if (parsePageSize(size, 0) > 0) {
      this.pageSize.set(size);
    }
  }
}

/** The field only when it has something to say, so an empty filter is not sent. */
function optional<K extends string, T>(key: K, value: T[]): Partial<Record<K, T[]>> {
  return value.length > 0 ? ({ [key]: value } as Partial<Record<K, T[]>>) : {};
}

/** The value chosen in each select of a dimension of the report. */
function includeOf(
  filters: ReportTableFilters,
  groupBy: readonly ReportDimension[],
): ReportDimensionFilter[] {
  return groupBy
    .filter(dimension => (filters.dimensions[dimension] ?? '') !== '')
    .map(dimension => ({ dimension, values: [filters.dimensions[dimension]] }));
}

/**
 * The search as the Backoffice reads it: for each dimension, the values whose text holds the
 * search, accents and case aside. A row stays when one dimension matches. A search that matches no
 * value of any dimension still sends the dimensions, empty, so no row stays. A dimension whose
 * values are unknown is left out, and with none known nothing is sent: an empty list would keep no
 * row and read as "no match".
 */
function searchOf(
  query: string,
  groupBy: readonly ReportDimension[],
  options: ReportDimensionOptions,
): ReportDimensionFilter[] {
  const needle = normalizeText(query);
  if (needle === '') {
    return [];
  }
  return groupBy
    .filter(dimension => options[dimension] !== undefined)
    .map(dimension => ({
      dimension,
      values: (options[dimension] ?? [])
        .filter(option => normalizeText(option.label).includes(needle))
        .map(option => String(option.value)),
    }));
}

/** The bounds typed for each metric column that are numbers. */
function rangesOf(filters: ReportTableFilters, metrics: readonly ReportMetric[]): ReportRange[] {
  const ranges: ReportRange[] = [];
  for (const metric of metrics) {
    const range = filters.ranges[metric];
    const min = range ? parseBound(range.min) : null;
    const max = range ? parseBound(range.max) : null;
    if (min !== null || max !== null) {
      ranges.push({
        metric,
        ...(min === null ? {} : { min }),
        ...(max === null ? {} : { max }),
      });
    }
  }
  return ranges;
}

/** Names resolved by the caller for the dimensions that only carry an id. */
interface DimensionNames {
  readonly courses: ReadonlyMap<string, string>;
  readonly challenges: ReadonlyMap<string, string>;
}

/**
 * Text of a dimension cell: a risk level shows the same words as the teacher
 * panel, a course or a challenge shows its resolved name or a translated
 * placeholder (never its id), and the week its raw value. A challenge without
 * a resolved title, the backend's `UNKNOWN` included, reads as unidentified.
 */
export function dimensionCell(
  dimension: ReportDimension,
  value: string | null | undefined,
  names: DimensionNames,
  i18n: I18nPort,
): string {
  if (value == null || value.trim() === '') {
    return MISSING_VALUE;
  }
  const trimmed = value.trim();
  if (dimension === 'RISK_LEVEL' && Object.hasOwn(RISK_LEVEL_LABELS, trimmed)) {
    return riskLevelLabel(trimmed as RiskLevel, i18n);
  }
  if (dimension === 'COURSE') {
    if (trimmed.toUpperCase() === 'ALL') {
      return i18n.t('admin.reportBuilder.results.allCourses');
    }
    return names.courses.get(trimmed) ?? i18n.t('admin.reportBuilder.results.unnamedCourse');
  }
  if (dimension === 'CHALLENGE') {
    // `UNKNOWN` is never a key of the map, so it falls into the same placeholder.
    return names.challenges.get(trimmed) ?? i18n.t('admin.reportBuilder.results.unknownChallenge');
  }
  return trimmed;
}
