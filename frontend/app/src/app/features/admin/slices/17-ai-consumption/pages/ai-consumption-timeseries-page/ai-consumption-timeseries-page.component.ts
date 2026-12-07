import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import {
  GenericButton,
  GenericPagination,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelectOption,
  GenericSpinner,
  GenericTitle,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { I18nParams, I18nPort, TPipe } from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { RegionalFormatService } from '../../../../../../core/format';

import {
  LISTED_DOMAINS,
  AiDomain,
  ConsumptionTimeseries,
  Granularity,
  TimeseriesPoint,
  TimeseriesQuery,
  isAiDomain,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { ConsumptionProblem, toConsumptionProblem } from '../../data-access/consumption-error';
import {
  USD_SCALE,
  averageUsd,
  formatUsd,
  percentChange,
  sumUsd,
} from '../../data-access/decimal-usd';
import {
  formatUtcDate,
  hasNoConsumption,
  periodLabel,
  toChartValue,
} from '../../data-access/timeseries-format';
import {
  defaultRange,
  localToday,
  previousRange,
  rangeProblemField,
  validateRange,
} from '../../data-access/timeseries-range';
import { ConsumptionPageHeadComponent } from '../../ui/consumption-page-head/consumption-page-head.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  TimeseriesBar,
  TimeseriesChartComponent,
  TimeseriesLegendItem,
} from '../../ui/timeseries-chart/timeseries-chart.component';
import { TimeseriesFiltersComponent } from '../../ui/timeseries-filters/timeseries-filters.component';
import {
  TimeseriesSummaryComponent,
  TimeseriesSummaryItem,
} from '../../ui/timeseries-summary/timeseries-summary.component';
import {
  TimeseriesTableComponent,
  TimeseriesTableRow,
} from '../../ui/timeseries-table/timeseries-table.component';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';

/** Granularity the screen opens with: weeks read well over the default three months. */
export const DEFAULT_GRANULARITY: Granularity = 'week';

const GRANULARITIES: readonly Granularity[] = ['day', 'week', 'month'];

/**
 * Periods per page of the chart. The server sends every period of the range at once (at most 366
 * days), so the slicing is done here.
 */
export const PERIODS_PER_PAGE = 12;

/** Decimals of the amounts in the chart and the summary: cents, so the column lines up. */
const SHORT_USD_DIGITS = 2;

/**
 * Names of the filters in the URL, so a view can be reloaded, bookmarked or shared. They are the
 * names of the contract, as the other screens of the slice read them. `include_non_ai` is only
 * cleared: the screen no longer offers it and always leaves the courses without AI out.
 */
const QUERY_KEYS = {
  granularity: 'granularity',
  domain: 'domain',
  from: 'from',
  to: 'to',
  includeNonAi: 'include_non_ai',
} as const;

/** What a figure that cannot be computed shows (the cost per call of a range without calls). */
const NO_VALUE = '—';

function isGranularity(value: string): value is Granularity {
  return (GRANULARITIES as readonly string[]).includes(value);
}

/** Two requests with the same filters: the comparison is not asked again for them. */
function sameQuery(a: TimeseriesQuery | undefined, b: TimeseriesQuery | undefined): boolean {
  return (
    a === b ||
    (!!a &&
      !!b &&
      a.granularity === b.granularity &&
      a.from === b.from &&
      a.to === b.to &&
      a.includeNonAi === b.includeNonAi &&
      a.domain === b.domain)
  );
}

/** Why a period does not count all its days, or `null` when it is complete. */
type IncompleteReason = 'partial' | 'upcoming' | 'clipped' | null;

/** How the periods are shown: as bars, or as a table with every exact figure. */
export type TimeseriesView = 'chart' | 'table';

const VIEWS: readonly TimeseriesView[] = ['chart', 'table'];

/** States of a period, in the order the legend lists them. */
const PERIOD_STATES = ['closed', 'partial', 'clipped', 'upcoming'] as const;

/** One period of the page on screen, with what both the chart and the table read from it. */
interface PagePeriod {
  readonly point: TimeseriesPoint;
  readonly reason: IncompleteReason;
  /** Period label without the state suffix. */
  readonly label: string;
  /** Exact cost per call, already formatted, or "—" for a period without calls. */
  readonly average: string;
}

/**
 * A running period is partial; one that starts after today has not come yet (a `to` in the future),
 * so its zero is not a closed result; a closed one that starts before `from` or ends after `to` is
 * cut by the range (an ISO week that began before the 1st), so it only adds the days inside it.
 */
function incompleteReason(
  point: TimeseriesPoint,
  response: ConsumptionTimeseries,
  today: string,
): IncompleteReason {
  if (point.isPartial) {
    return 'partial';
  }
  if (point.periodStart > today) {
    return 'upcoming';
  }
  const { from, to } = response.period;
  return point.periodStart < from || point.periodEnd > to ? 'clipped' : null;
}

/**
 * Evolution of the AI consumption (subscreen of "Consumo de IA", ADMIN): cost per day, week or
 * month, for every domain or one, read from llm-service (Servicio de LLM / Inteligencia Artificial). Periods are cut and shown in
 * UTC; the server sends every period of the range, also the empty ones, so nothing is filled in or
 * dropped here. The totals of the range lead, compared with the range of the same length right
 * before. Below, one row per period ({@link PERIODS_PER_PAGE} per page) with its cost; the exact
 * figures of a period open inline under its row, on demand. The same page can be switched to a table
 * with every exact figure, the text alternative of the bars: one view at a time, never the periods
 * twice on screen. The filters live in the URL, both ways: a view survives a reload, can be shared,
 * and follows the URL when it changes under the screen (Back/Forward, a clean link of the menu).
 *
 * Built on the base of the slice: `AiConsumptionService` for the request, its models and domain
 * labels, `consumption-error` and `ConsumptionStateComponent` for the loading, error and empty
 * states, and `decimal-usd` for every amount.
 */
@Component({
  selector: 'app-ai-consumption-timeseries-page',
  standalone: true,
  imports: [
    GenericSubtitle,
    ConsumptionPageHeadComponent,
    AnnouncePaginationDirective,
    ConsumptionStateComponent,
    HelpHintComponent,
    GenericButton,
    GenericPagination,
    GenericSegmented,
    GenericSpinner,
    GenericTitle,
    TPipe,
    TimeseriesChartComponent,
    TimeseriesFiltersComponent,
    TimeseriesSummaryComponent,
    TimeseriesTableComponent,
  ],
  templateUrl: './ai-consumption-timeseries-page.component.html',
  styleUrl: './ai-consumption-timeseries-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiConsumptionTimeseriesPageComponent {
  private readonly service = inject(AiConsumptionService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly injector = inject(Injector);

  /** Heading of the chart; the focus lands on it after a page change. */
  private readonly chartHeading = viewChild<string, ElementRef<HTMLElement>>('chartHeading', {
    read: ElementRef,
  });

  /** Filters in the URL, read again on every navigation that changes them. */
  private readonly params = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  /*
   * Each filter starts from its URL parameter and goes back to it whenever that parameter changes
   * (Back/Forward, a clean link of the menu); in between it holds what the admin picks or types. The
   * source is the text of the parameter, not the whole map: the URL this screen writes for itself
   * changes nothing, so a date being typed (not written yet, see `syncUrl`) is not overwritten.
   */
  readonly granularity = linkedSignal<string | null, Granularity>({
    source: () => this.params().get(QUERY_KEYS.granularity),
    computation: value => (value && isGranularity(value) ? value : DEFAULT_GRANULARITY),
  });

  /** Selected domain; `''` shows the total of every domain. */
  readonly domain = linkedSignal<string | null, AiDomain | ''>({
    source: () => this.params().get(QUERY_KEYS.domain),
    computation: value => (value && isAiDomain(value) ? value : ''),
  });

  readonly from = linkedSignal<string | null, string>({
    source: () => this.params().get(QUERY_KEYS.from),
    // An empty parameter (`?from=`) also falls back to the default range, read when it is needed.
    computation: value => (value === null || value === '' ? defaultRange(new Date()).from : value),
  });

  readonly to = linkedSignal<string | null, string>({
    source: () => this.params().get(QUERY_KEYS.to),
    computation: value => (value === null || value === '' ? defaultRange(new Date()).to : value),
  });

  /** Problem of the range, checked before asking: an invalid range sends no request. */
  readonly rangeProblem = computed(() => validateRange(this.from(), this.to()));

  /** Filters of the request, or `undefined` while the range is invalid. */
  readonly query = computed<TimeseriesQuery | undefined>(
    () => {
      if (this.rangeProblem()) {
        return undefined;
      }
      const domain = this.domain();
      return {
        granularity: this.granularity(),
        from: this.from(),
        to: this.to(),
        // The courses without AI consume nothing on purpose; the screen always leaves them out.
        includeNonAi: false,
        ...(domain ? { domain } : {}),
      };
    },
    { equal: sameQuery },
  );

  readonly timeseries = this.service.timeseriesResource(() => this.query());

  /** Range of the same length right before, for the comparison of the total cost. */
  readonly previousPeriod = computed(() => {
    const query = this.query();
    return query?.from && query.to ? previousRange(query.from, query.to) : null;
  });

  /**
   * Request of the previous range the current filters call for. Only its total is read, so it is
   * asked by months whatever the granularity: switching day, week or month asks nothing new.
   */
  private readonly wantedComparison = computed<TimeseriesQuery | undefined>(
    () => {
      const query = this.query();
      const period = this.previousPeriod();
      return query && period ? { ...query, ...period, granularity: 'month' as const } : undefined;
    },
    { equal: sameQuery },
  );

  /**
   * Request of the previous range actually sent. It moves to the wanted one only once the current
   * series has arrived, so a change of filters sends one request at a time; until then it keeps the
   * last one, so its answer stays on screen (dimmed, with the totals it belongs to) instead of
   * blinking to "no comparison" on every change of filters or retry.
   */
  readonly comparedQuery = linkedSignal<
    { wanted: TimeseriesQuery | undefined; arrived: boolean },
    TimeseriesQuery | undefined
  >({
    source: () => ({
      wanted: this.wantedComparison(),
      arrived: this.timeseries.status() === 'resolved',
    }),
    computation: ({ wanted, arrived }, previous) => (arrived ? wanted : previous?.value),
    equal: sameQuery,
  });

  /**
   * Same filters over the previous range, by months.
   * TODO(llm-service): a total of the previous range in the timeseries answer would save this request.
   */
  readonly previousTimeseries = this.service.timeseriesResource(() => this.comparedQuery());

  private readonly locale = computed(() => this.i18n.locale());

  /** Number formatters of the active locale, built once per locale instead of on every recount. */
  private readonly formats = computed(() => {
    // locale tracked via regionalFormat
    return {
      count: { format: (n: number): string => this.regionalFormat.number(n) },
      compact: new Intl.NumberFormat(this.regionalFormat.numberLocale(), {
        notation: 'compact',
        maximumFractionDigits: 1,
      }),
      percent: new Intl.NumberFormat(this.regionalFormat.numberLocale(), {
        maximumFractionDigits: 1,
        signDisplay: 'exceptZero',
      }),
    };
  });

  /**
   * Last answer of the server, or `undefined`. Read through `hasValue()`: `value()` throws while the
   * resource is in an error state, and the page must still render the error.
   */
  readonly response = computed(() =>
    this.timeseries.hasValue() ? this.timeseries.value() : undefined,
  );

  /**
   * Answer on screen: the last one stays, dimmed, while the next filters load, so the page keeps
   * its height and the admin can compare; an error or an invalid range clears it.
   */
  readonly shown = linkedSignal<
    { response: ConsumptionTimeseries | undefined; keep: boolean },
    ConsumptionTimeseries | undefined
  >({
    source: () => ({
      response: this.response(),
      keep: this.timeseries.isLoading() && !this.rangeProblem(),
    }),
    computation: ({ response, keep }, previous) => response ?? (keep ? previous?.value : undefined),
  });

  /**
   * Today on the admin's calendar, read again with every answer: a period that starts after it has
   * not come yet. A screen left open past midnight updates it with the next answer.
   */
  private readonly today = computed(() => {
    this.shown();
    return localToday(new Date());
  });

  /** New filters are loading over the answer still on screen. */
  readonly isRefreshing = computed(() => this.timeseries.isLoading() && !!this.shown());

  readonly points = computed(() => this.shown()?.points ?? []);

  readonly isEmpty = computed(() => hasNoConsumption(this.points()));

  /** Failure of the request as the base reads it, or `null`. */
  readonly problem = computed<ConsumptionProblem | null>(() => {
    const error = this.timeseries.error();
    return error ? toConsumptionProblem(error) : null;
  });

  private readonly rangeMessage = computed(() => {
    const problem = this.rangeProblem();
    return problem ? this.i18n.t(`admin.aiConsumption.timeseries.range.${problem}`) : '';
  });

  /** Range problem on "Desde", or `''`. */
  readonly fromError = computed(() => this.rangeErrorOn('from'));

  /** Range problem on "Hasta", or `''`. */
  readonly toError = computed(() => this.rangeErrorOn('to'));

  readonly granularityOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return GRANULARITIES.map(value => ({
      value,
      label: this.i18n.t(`admin.aiConsumption.timeseries.granularity.${value}`),
    }));
  });

  readonly domainOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('admin.aiConsumption.timeseries.allDomains') },
      ...LISTED_DOMAINS.map(value => ({ value, label: domainLabel(value, this.i18n) })),
    ];
  });

  /**
   * Domain the shown data belongs to, from the response; `null` is every domain. The selection is
   * read only while there is no answer on screen, so the label changes together with the data.
   */
  readonly domainLabel = computed(() => {
    const shown = this.shown();
    const domain = shown ? shown.domain : this.domain() || null;
    return domain
      ? domainLabel(domain, this.i18n)
      : this.i18n.t('admin.aiConsumption.timeseries.allDomains');
  });

  /** Heading of the chart, after the granularity of the data on screen. */
  readonly chartCaption = computed(() => {
    const granularity = this.shown()?.granularity ?? this.granularity();
    return this.i18n.t(`admin.aiConsumption.timeseries.chartCaption.${granularity}`);
  });

  /**
   * Zero-based page of the chart. It goes back to the first one when the answer of new filters
   * arrives, not when they are picked: the previous answer stays on its page (and with its open
   * details) while the new one loads.
   */
  readonly page = linkedSignal<unknown, number>({
    source: () => [this.shown(), this.view(), this.tablePerPage()],
    computation: () => 0,
  });

  /** Periods per page chosen for the table; the chart keeps a fixed number of bars. */
  private readonly tablePerPage = persistedPageSize(PAGE_SIZE.dense);

  /** Periods on a page: the chart draws a fixed number of bars, the table lets the admin choose. */
  readonly perPage = computed(() =>
    this.view() === 'table' ? this.tablePerPage() : PERIODS_PER_PAGE,
  );

  /** Rows per page offered in the table view; the chart has none, so its pager has no selector. */
  readonly pageSizeOptions = computed<number[]>(() =>
    this.view() === 'table' ? PAGE_SIZE_OPTIONS.dense : [],
  );

  /** The newest period first, in the chart and in the table, so the latest news is what opens. */
  private readonly newestFirst = computed(() => [...this.points()].reverse());

  /** Periods on screen ("Períodos 9 a 12 de 12"), read with the chart heading; `''` with one page. */
  readonly pageRange = computed(() => {
    const total = this.points().length;
    if (total <= this.perPage()) {
      return '';
    }
    const perPage = this.perPage();
    const pages = Math.ceil(total / perPage);
    const first = Math.min(this.page(), pages - 1) * perPage + 1;
    const last = Math.min(total, first + perPage - 1);
    return this.i18n.t('admin.aiConsumption.timeseries.pageAnnouncement', { first, last, total });
  });

  /**
   * Text of the live region: what each new answer brings once it arrives (the spinner only says it
   * is updating). The first answer says the results loaded and the next ones that they updated. A
   * page change is not announced here: the focus moves to the chart heading, which already reads
   * the periods on screen.
   */
  readonly announcement = linkedSignal<ConsumptionTimeseries | undefined, string>({
    source: () => this.response(),
    computation: (response, previous) => {
      const said = previous?.value ?? '';
      return response ? untracked(() => this.resultsAnnouncement(response, said === '')) : said;
    },
  });

  /** Title of the info button: the screen's own. */
  readonly helpTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('admin.aiConsumption.timeseries.title');
  });

  /**
   * What the screen used to say in lines of its own, now behind the info button: what it shows, that
   * the amounts are estimated, how to read the chart and what each color means.
   */
  readonly helpSteps = computed<string[]>(() => {
    const t = (key: string): string => this.i18n.t(`admin.aiConsumption.${key}`);
    return [
      t('timeseries.subtitle'),
      `${t('estimated.title')}. ${t('estimated.body')}`,
      t('timeseries.chartNote'),
      ...this.legendItems().map(item => `${item.label} ${item.description}`),
    ];
  });

  /** The periods do not fit in one page, so the pager is shown. */
  readonly hasPages = computed(
    () =>
      this.points().length >
      (this.view() === 'table' ? PAGE_SIZE_OPTIONS.dense[0] : PERIODS_PER_PAGE),
  );

  /**
   * Most expensive period of the whole range, so a bar keeps its length on every page. Read from the
   * amounts directly: only the bars of the page on screen are built.
   */
  readonly chartScale = computed(
    () => Math.max(0, ...this.points().map(point => toChartValue(point.costUsd))) || 1,
  );

  /**
   * Bars or table. It is the admin's choice for the visit, so new filters or another page keep it;
   * both read the same page of periods and share the pager.
   */
  readonly view = signal<TimeseriesView>('chart');

  readonly viewOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return VIEWS.map(value => ({
      value,
      label: this.i18n.t(`admin.aiConsumption.timeseries.view.${value}`),
    }));
  });

  /**
   * One entry per state some period of the range is in, read over the whole range and not the page,
   * so the legend does not change from page to page. Each state is named with the word its periods
   * carry in their label, and says what it means for the amount.
   */
  readonly legendItems = computed<TimeseriesLegendItem[]>(() => {
    this.i18n.lang();
    const response = this.shown();
    if (!response) {
      return [];
    }
    const today = this.today();
    const present = new Set(
      response.points.map(point => incompleteReason(point, response, today) ?? 'closed'),
    );
    return PERIOD_STATES.filter(state => present.has(state)).map(state => ({
      key: state,
      label: this.i18n.t(`admin.aiConsumption.timeseries.status.${state}`),
      description: this.i18n.t(`admin.aiConsumption.timeseries.legend.${state}`),
      isIncomplete: state !== 'closed',
    }));
  });

  /**
   * Periods of the page on screen, with their state, label and cost per call: what both the chart
   * and the table are built from.
   */
  private readonly pagePeriods = computed<PagePeriod[]>(() => {
    const response = this.shown();
    if (!response) {
      return [];
    }
    const locale = this.locale();
    const today = this.today();
    return this.pageOf(this.newestFirst()).map(point => {
      const average = averageUsd(point.costUsd, point.calls);
      return {
        point,
        reason: incompleteReason(point, response, today),
        label: periodLabel(point, response.granularity, locale),
        average: average ? formatUsd(average, locale, USD_SCALE) : NO_VALUE,
      };
    });
  });

  /** Total cost of the range, or `null` when an amount of the answer cannot be read. */
  readonly totalCost = computed(() => sumUsd(this.points().map(point => point.costUsd)));

  /** The request of the previous range failed: the comparison says so and can be asked again. */
  readonly comparisonFailed = computed(() => this.previousTimeseries.status() === 'error');

  /** Totals of the range: cost (with the comparison), calls, cost per call and tokens. */
  readonly summaryItems = computed<TimeseriesSummaryItem[]>(() => {
    const locale = this.locale();
    const { count, compact } = this.formats();
    const points = this.points();
    const calls = points.reduce((total, point) => total + point.calls, 0);
    const tokensIn = points.reduce((total, point) => total + point.tokensIn, 0);
    const tokensOut = points.reduce((total, point) => total + point.tokensOut, 0);
    const total = this.totalCost();
    const average = total === null ? null : averageUsd(total, calls);
    const t = (key: string, params?: I18nParams): string => this.summaryText(key, params);
    return [
      {
        key: 'cost',
        label: t('cost'),
        value: total === null ? NO_VALUE : formatUsd(total, locale, SHORT_USD_DIGITS),
        hint: this.comparisonHint(),
      },
      {
        key: 'calls',
        label: t('calls'),
        value: count.format(calls),
        hint: t('callsHint', { periods: count.format(points.length) }),
      },
      {
        key: 'average',
        label: t('average'),
        value: average ? formatUsd(average, locale, USD_SCALE) : NO_VALUE,
        hint: t('averageHint'),
      },
      {
        key: 'tokens',
        label: t('tokens'),
        value: compact.format(tokensIn + tokensOut),
        hint: t('tokensHint', { in: compact.format(tokensIn), out: compact.format(tokensOut) }),
      },
    ];
  });

  /**
   * One bar per period of the page on screen (a range of days has up to 366, only
   * {@link PERIODS_PER_PAGE} are shown); its length is measured against {@link chartScale}. An
   * incomplete period says why in its label, not only in a color. Each bar carries the exact figures
   * of its period (every decimal the server sends), shown under its row only when the admin opens
   * its detail.
   */
  readonly pageBars = computed<TimeseriesBar[]>(() => {
    const locale = this.locale();
    const { count } = this.formats();
    const term = (key: string): string =>
      this.i18n.t(`admin.aiConsumption.timeseries.detail.${key}`);
    return this.pagePeriods().map(({ point, reason, label, average }) => ({
      key: point.periodStart,
      shortLabel: label,
      label: reason
        ? `${label} ${this.i18n.t(`admin.aiConsumption.timeseries.suffix.${reason}`)}`
        : label,
      value: toChartValue(point.costUsd),
      amount: formatUsd(point.costUsd, locale, SHORT_USD_DIGITS),
      state: reason ?? 'closed',
      isIncomplete: reason !== null,
      details: [
        { term: term('periodStart'), value: formatUtcDate(point.periodStart, locale) },
        { term: term('periodEnd'), value: formatUtcDate(point.periodEnd, locale) },
        { term: term('cost'), value: formatUsd(point.costUsd, locale, USD_SCALE) },
        { term: term('calls'), value: count.format(point.calls) },
        { term: term('average'), value: average },
        { term: term('tokensIn'), value: count.format(point.tokensIn) },
        { term: term('tokensOut'), value: count.format(point.tokensOut) },
        { term: term('status'), value: this.statusText(reason) },
      ],
    }));
  });

  /**
   * The same page of periods as rows of the table, with every exact figure; the state has its own
   * column instead of a suffix in the label.
   */
  readonly tableRows = computed<TimeseriesTableRow[]>(() => {
    const locale = this.locale();
    const { count } = this.formats();
    return this.pagePeriods().map(({ point, reason, label, average }) => ({
      key: point.periodStart,
      period: label,
      status: this.statusText(reason),
      cost: formatUsd(point.costUsd, locale, USD_SCALE),
      calls: count.format(point.calls),
      average,
      tokensIn: count.format(point.tokensIn),
      tokensOut: count.format(point.tokensOut),
    }));
  });

  /** Accessible name of the table: the heading of the block and the periods on screen. */
  readonly tableCaption = computed(() => {
    const range = this.pageRange();
    return range ? `${this.chartCaption()}. ${range}` : this.chartCaption();
  });

  /**
   * Keeps the URL in step with the filters, replacing the entry so Back leaves the screen. Only a
   * valid query is written: while a date is being typed (or the range is invalid) the URL keeps the
   * last valid view instead of navigating on every key.
   */
  private readonly syncUrl = effect(() => {
    const query = this.query();
    if (!query) {
      return;
    }
    const queryParams = {
      [QUERY_KEYS.granularity]: query.granularity,
      [QUERY_KEYS.domain]: query.domain ?? null,
      [QUERY_KEYS.from]: query.from ?? null,
      [QUERY_KEYS.to]: query.to ?? null,
      [QUERY_KEYS.includeNonAi]: null,
    };
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  });

  setGranularity(value: string): void {
    if (isGranularity(value)) {
      this.granularity.set(value);
    }
  }

  setDomain(value: string): void {
    this.domain.set(isAiDomain(value) ? value : '');
  }

  setFrom(value: string): void {
    this.from.set(value);
  }

  setTo(value: string): void {
    this.to.set(value);
  }

  setView(value: string): void {
    if ((VIEWS as readonly string[]).includes(value)) {
      this.view.set(value as TimeseriesView);
    }
  }

  /**
   * Asks the series again. Its comparison is asked once the series arrives, so a comparison that
   * failed with the previous filters is not sent again (it has its own "Reintentar la comparación").
   */
  retry(): void {
    this.timeseries.reload();
  }

  /** Asks the previous range again after it failed; the totals on screen stay. */
  retryComparison(): void {
    if (this.comparisonFailed()) {
      this.previousTimeseries.reload();
    }
  }

  /** Changes the periods per page of the table view; the page starts over (see `page`). */
  setPerPage(size: number): void {
    this.tablePerPage.set(size);
  }

  /**
   * Shows another page and moves the focus to the heading of the chart, so a keyboard or screen
   * reader user lands on the new periods instead of on the pager. The heading reads the periods on
   * screen, so nothing else announces the change (one message, not two).
   *
   * The focus waits for the next render: rendering is asynchronous (zoneless), and a focus moved
   * right away would read the range of the page being left.
   *
   * @param page Zero-based page.
   */
  goToPage(page: number): void {
    this.page.set(page);
    afterNextRender(
      () => {
        // The heading role lives inside `generic-title`, not on its host.
        const host = this.chartHeading()?.nativeElement;
        const heading = host?.querySelector<HTMLElement>('[role="heading"]') ?? host;
        if (heading) {
          heading.tabIndex = -1;
          heading.focus();
        }
      },
      { injector: this.injector },
    );
  }

  /**
   * What a new answer brings, for the live region: the grouping, how many periods and the total
   * cost, or that the range had no consumption.
   *
   * @param response Answer that just arrived.
   * @param first Whether it is the first answer of the screen ("loaded") or a later one ("updated").
   */
  private resultsAnnouncement(response: ConsumptionTimeseries, first: boolean): string {
    const key = 'admin.aiConsumption.timeseries.resultsAnnouncement';
    const lead = this.i18n.t(
      `admin.aiConsumption.timeseries.resultsLead.${first ? 'loaded' : 'updated'}`,
    );
    if (hasNoConsumption(response.points)) {
      return this.i18n.t(`${key}Empty`, { lead });
    }
    const total = sumUsd(response.points.map(point => point.costUsd));
    return this.i18n.t(key, {
      lead,
      caption: this.i18n.t(`admin.aiConsumption.timeseries.chartCaption.${response.granularity}`),
      count: response.points.length,
      total: total === null ? NO_VALUE : formatUsd(total, this.locale(), SHORT_USD_DIGITS),
    });
  }

  private pageOf<T>(items: readonly T[]): T[] {
    const perPage = this.perPage();
    const pages = Math.max(1, Math.ceil(items.length / perPage));
    const start = Math.min(this.page(), pages - 1) * perPage;
    return items.slice(start, start + perPage);
  }

  private rangeErrorOn(field: 'from' | 'to'): string {
    const problem = this.rangeProblem();
    return problem && rangeProblemField(this.from(), this.to(), problem) === field
      ? this.rangeMessage()
      : '';
  }

  /**
   * Line under the total cost: the change against the previous range, or why there is none. While
   * the comparison loads it says so; while new filters load it keeps the last one, which belongs to
   * the dimmed totals still on screen.
   */
  private comparisonHint(): string {
    const t = (key: string, params?: I18nParams): string => this.summaryText(key, params);
    const compared = this.comparedQuery();
    if (this.previousTimeseries.isLoading() || (!compared && this.timeseries.isLoading())) {
      return t('comparing');
    }
    if (this.comparisonFailed()) {
      return t('comparisonFailed');
    }
    const previousAnswer = this.previousTimeseries.hasValue()
      ? this.previousTimeseries.value()
      : undefined;
    if (!compared?.from || !compared.to || !previousAnswer) {
      return t('noComparison');
    }
    const locale = this.locale();
    const range = `${formatUtcDate(compared.from, locale)}–${formatUtcDate(compared.to, locale)}`;
    const previous = sumUsd(previousAnswer.points.map(point => point.costUsd));
    const total = this.totalCost();
    const change = previous === null || total === null ? null : percentChange(total, previous);
    if (change === null) {
      return t('noPreviousCost', { range });
    }
    return t('change', { percent: this.formats().percent.format(change), range });
  }

  /** State of a period in words: "Cerrado", or why it is incomplete. */
  private statusText(reason: IncompleteReason): string {
    return this.i18n.t(`admin.aiConsumption.timeseries.status.${reason ?? 'closed'}`);
  }

  private summaryText(key: string, params?: I18nParams): string {
    return this.i18n.t(`admin.aiConsumption.timeseries.summary.${key}`, params);
  }
}
