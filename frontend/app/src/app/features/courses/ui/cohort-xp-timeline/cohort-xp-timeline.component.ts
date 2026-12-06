import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericChartPoint,
  GenericEmptyState,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { BlockState } from '../../../../core/utils/block-state';
import {
  DashboardAccessibleChartComponent,
  DashboardAccessibleChartTableData,
} from '../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import { formatGeneratedAt } from '../../data-access/cohort-dashboard.view';
import { RoadmapXpTimeline } from '../../data-access/cohort-progress.models';
import { XpTimelineView, toXpTimelineView } from '../../data-access/cohort-progress.view';
import {
  XpPeriodUnit,
  buildPeriodUnitOptions,
  buildTargetOptions,
  transformTimelineForPeriod,
} from '../../data-access/cohort-xp-filter';
import { dayInStudentZone, formatDayText } from '../../data-access/cohort-xp-weeks';
import { CohortSummarySectionComponent } from '../cohort-summary-section/cohort-summary-section.component';

/** Prefix of the texts of this block in the dictionaries. */
const KEYS = 'dashboards.course.summary.xp';

/** Height of the chart in pixels: enough to read twelve weeks without crowding a phone. */
const CHART_HEIGHT = 280;

/**
 * The weekly XP of the cohort, in a closed section whose summary line names the weeks it covers.
 * Opened, it shows a chart that always comes with the same data in a table; the chart is drawn
 * after the first opening, so it is measured on a visible box and its accessible view state is
 * preserved when the section is closed again. It is presentational: the
 * page decides when to read and in what state the request is, and a failed read replaces the
 * section with an error, so it is on screen and not behind a closed section. The series is a flow
 * per ISO week, not accumulated XP, and it does not filter the rest of the summary. When Roadmap
 * hides the weeks (no data, or a sample too small) the section says so; it never draws zeros that
 * Roadmap did not send.
 */
@Component({
  selector: 'app-cohort-xp-timeline',
  imports: [
    CohortSummarySectionComponent,
    DashboardAccessibleChartComponent,
    ErrorStateComponent,
    GenericEmptyState,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    TPipe,
  ],
  templateUrl: './cohort-xp-timeline.component.html',
  styleUrl: './cohort-xp-timeline.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortXpTimelineComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /** How the request of the series is doing. */
  readonly state = input.required<BlockState>();
  /** The series; only read while `state` is `ready`. */
  readonly timeline = input<RoadmapXpTimeline>();
  /** The request was refused (403): there is nothing to retry. */
  readonly forbidden = input(false);
  /** Name of the student the series belongs to; `null` for the whole cohort. */
  readonly student = input<string | null>(null);
  /**
   * The series is the reader's own ("Mi progreso"): the texts speak to them in the second person
   * instead of naming them, and nothing mentions the student picked in a cohort.
   */
  readonly own = input(false);
  /** Whether the section is open when it first draws; it stays closed by default. */
  readonly startOpen = input(false);
  /** Whether to show dynamic period/date filters (e.g. for student progress). */
  readonly showFilters = input(false);
  /** Optional initial chart type; defaults to 'line' for staff / standard views. */
  readonly chartType = input<'bar' | 'line' | 'donut' | 'bar-horizontal'>('line');
  /** Optional cohort start date for bounding past filter options. */
  readonly cohortStartDate = input<string | undefined>(undefined);
  readonly retry = output<void>();
  readonly filterRangeChange = output<{ unit: XpPeriodUnit; target: string }>();

  /**
   * The effective chart type: switches to 'line' when year is selected in dynamic filter view
   * to show the annual monthly progression, while keeping the base chartType ('bar-horizontal')
   * for weeks and months.
   */
  protected readonly activeChartType = computed<'bar' | 'line' | 'donut' | 'bar-horizontal'>(() => {
    if (this.showFilters() && this.periodUnit() === 'year') {
      return 'line';
    }
    return this.chartType();
  });

  /** Dynamic filter period unit: week, month, year. */
  readonly periodUnit = signal<XpPeriodUnit>('week');

  protected readonly unitOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return buildPeriodUnitOptions(this.i18n);
  });

  protected readonly targetOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    if (this.showFilters()) {
      const unit = this.periodUnit();
      const counts = [1, 2, 4, 6, 8, 10, 12];
      return counts.map(count => {
        const key =
          unit === 'year'
            ? count === 1
              ? `${KEYS}.filters.lastYearOne`
              : `${KEYS}.filters.lastYearsMany`
            : unit === 'month'
              ? count === 1
                ? `${KEYS}.filters.lastMonthOne`
                : `${KEYS}.filters.lastMonthsMany`
              : count === 1
                ? `${KEYS}.filters.lastWeekOne`
                : `${KEYS}.filters.lastWeeksMany`;
        return {
          value: String(count),
          label: this.i18n.t(key, { count }),
        };
      });
    }
    const today = dayInStudentZone();
    return buildTargetOptions(this.periodUnit(), today, this.cohortStartDate(), this.i18n);
  });

  /** Dynamic filter target: selected count of weeks/months/years, defaulting to 12. */
  readonly selectedTarget = linkedSignal<GenericSelectOption[], string>({
    source: () => this.targetOptions(),
    computation: (opts, previous) => {
      if (previous && opts.some(o => o.value === previous.value)) {
        return previous.value;
      }
      return opts.some(o => o.value === '12') ? '12' : (opts[0]?.value ?? '12');
    },
  });

  protected readonly selectedTargetLabel = computed<string>(() => {
    const val = this.selectedTarget();
    return this.targetOptions().find(o => o.value === val)?.label ?? '';
  });

  protected onUnitChange(unit: string): void {
    const validUnit = unit as XpPeriodUnit;
    this.periodUnit.set(validUnit);
    const opts = this.targetOptions();
    const target = opts.some(o => o.value === '12') ? '12' : (opts[0]?.value ?? '12');
    this.selectedTarget.set(target);
    this.filterRangeChange.emit({ unit: validUnit, target });
  }

  protected onTargetChange(target: string): void {
    this.selectedTarget.set(target);
    this.filterRangeChange.emit({ unit: this.periodUnit(), target });
  }

  /** The title names the student, so the series is never taken for the one of the cohort. */
  protected readonly title = computed<string>(() => {
    this.i18n.lang();
    if (this.own()) {
      if (this.showFilters()) {
        const u = this.periodUnit();
        if (u === 'year') return this.i18n.t(`${KEYS}.own.titleYear`);
        if (u === 'month') return this.i18n.t(`${KEYS}.own.titleMonth`);
        return this.i18n.t(`${KEYS}.own.titleWeek`);
      }
      return this.i18n.t(`${KEYS}.own.title`);
    }
    const student = this.student();
    return student
      ? this.i18n.t(`${KEYS}.studentTitle`, { name: student })
      : this.i18n.t(`${KEYS}.title`);
  });

  protected readonly chartHeight = CHART_HEIGHT;

  protected readonly view = computed<XpTimelineView | null>(() => {
    const timeline = this.timeline();
    return timeline ? toXpTimelineView(timeline, this.i18n.locale()) : null;
  });

  /** Reason the series is empty, as the key of the empty state; `null` while it is drawn. */
  protected readonly emptyKey = computed<string | null>(() => {
    const view = this.view();
    return view && view.kind !== 'ready' ? view.kind : null;
  });

  /**
   * The chart scale starts at 0, so a week with negative XP (a correction of one student) is drawn
   * at 0; the table keeps the real value and the caption says so.
   */
  protected readonly chartData = computed<GenericChartPoint[]>(() => {
    const timeline = this.timeline();
    if (this.showFilters() && timeline?.status === 'AVAILABLE') {
      const transformed = transformTimelineForPeriod(
        timeline,
        this.periodUnit(),
        this.i18n.locale(),
      );
      return transformed.map(pt => ({ label: pt.label, value: Math.max(0, pt.xp) }));
    }
    const view = this.view();
    return view?.kind === 'ready'
      ? view.rows.map(row => ({ label: row.label, value: Math.max(0, row.xp) }))
      : [];
  });

  /** Whether a week lost XP, which the chart cannot draw below 0. */
  private readonly hasNegativeWeek = computed<boolean>(() => {
    const view = this.view();
    return view?.kind === 'ready' && view.rows.some(row => row.xp < 0);
  });

  /** The same points as the chart, with the week range and the active students beside the XP. */
  protected readonly viewMode = signal<'bar' | 'table'>('bar');

  protected readonly viewOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'bar', label: this.i18n.t('dashboards.common.views.barVertical') },
      { value: 'table', label: this.i18n.t('dashboards.common.views.table') },
    ];
  });

  protected readonly emptyStateReason = computed(() => {
    const u = this.periodUnit();
    if (this.showFilters() && u === 'year') {
      return 'noDataYear';
    }
    if (this.showFilters() && u === 'month') {
      return 'noDataMonth';
    }
    return 'noData';
  });

  protected readonly periodColumnKey = computed(() => {
    const u = this.periodUnit();
    if (u === 'year') {
      return `${KEYS}.yearColumn`;
    }
    if (u === 'month') {
      return `${KEYS}.monthColumn`;
    }
    return `${KEYS}.weekColumn`;
  });

  protected readonly changeColumnKey = computed(() => {
    const u = this.periodUnit();
    if (u === 'year') {
      return `${KEYS}.changeColumnYear`;
    }
    if (u === 'month') {
      return `${KEYS}.changeColumnMonth`;
    }
    return `${KEYS}.changeColumn`;
  });

  protected readonly displayPoints = computed<GenericChartPoint[]>(() => {
    const limit = Math.max(1, Number(this.selectedTarget()) || 12);
    return this.chartData().slice(-limit);
  });

  protected readonly hasNonZeroData = computed(() => this.displayPoints().some(pt => pt.value > 0));

  protected readonly figmaBarChart = computed(() => {
    const points = this.displayPoints();
    const rawMax = Math.max(100, ...points.map(p => p.value));
    const max = Math.ceil(rawMax / 100) * 100;
    const mid = Math.round(max / 2);
    const fmt = this.valueFormat();
    const bars = points.map((pt, index) => ({
      label: pt.label,
      value: pt.value,
      valueText: this.i18n.t(`${KEYS}.xpValue`, { value: fmt(pt.value) }),
      heightPct: Math.max(pt.value > 0 ? 4 : 0, Math.round((pt.value / max) * 100)),
      isCurrent: index === points.length - 1,
    }));
    return { maxText: fmt(max), midText: fmt(mid), zeroText: fmt(0), bars };
  });

  protected setViewMode(mode: string): void {
    this.viewMode.set(mode === 'table' ? 'table' : 'bar');
  }

  protected readonly figmaTableRows = computed(() => {
    this.i18n.lang();
    const timeline = this.timeline();
    const limit = Math.max(1, Number(this.selectedTarget()) || 12);
    const points =
      this.showFilters() && timeline?.status === 'AVAILABLE'
        ? transformTimelineForPeriod(timeline, this.periodUnit(), this.i18n.locale()).slice(-limit)
        : this.displayPoints().map(p => ({ label: p.label, xp: p.value }));
    const maxXp = Math.max(1, ...points.map(p => Math.max(0, p.xp)));
    let runningTotal = 0;
    const computedRows = points.map((pt, index) => {
      runningTotal += pt.xp;
      const delta = index === 0 ? null : pt.xp - points[index - 1].xp;
      const isCurrent = index === points.length - 1;
      const deltaTone: 'positive' | 'negative' | 'neutral' =
        delta === null || delta === 0 ? 'neutral' : delta > 0 ? 'positive' : 'negative';
      const deltaText =
        delta === null
          ? '—'
          : delta > 0
            ? this.i18n.t(`${KEYS}.xpDeltaUp`, { value: this.valueFormat()(delta) })
            : delta < 0
              ? this.i18n.t(`${KEYS}.xpDeltaDown`, {
                  value: this.valueFormat()(Math.abs(delta)),
                })
              : this.i18n.t(`${KEYS}.xpValue`, { value: '0' });
      return {
        label: pt.label,
        xpText: this.i18n.t(`${KEYS}.xpValue`, { value: this.valueFormat()(pt.xp) }),
        barPct: Math.max(0, Math.round((Math.max(0, pt.xp) / maxXp) * 100)),
        deltaText,
        deltaTone,
        isCurrent,
        accumulatedText: this.i18n.t(`${KEYS}.xpValue`, {
          value: this.valueFormat()(runningTotal),
        }),
      };
    });
    return [...computedRows].reverse();
  });

  protected readonly tableData = computed<DashboardAccessibleChartTableData | null>(() => {
    const view = this.view();
    if (view?.kind !== 'ready') {
      return null;
    }
    const columns: GenericTableColumn[] = [
      { key: 'week', header: this.i18n.t(`${KEYS}.weekColumn`) },
      { key: 'xp', header: this.i18n.t(`${KEYS}.xpColumn`), align: 'right' },
    ];
    // One student has no active students to count.
    if (!this.student()) {
      columns.push({ key: 'active', header: this.i18n.t(`${KEYS}.activeColumn`), align: 'right' });
    }
    const rows: GenericTableRow[] = view.rows.map(row => ({
      week: this.i18n.t(`${KEYS}.weekLabel`, { week: row.week, range: row.rangeText }),
      xp: this.regionalFormat.number(row.xp),
      active:
        row.activeStudents === null
          ? this.i18n.t(`${KEYS}.notAvailable`)
          : this.regionalFormat.number(row.activeStudents),
    }));
    return { columns, rows };
  });

  protected readonly valueFormat = computed<(value: number) => string>(() => {
    return (value: number): string => this.regionalFormat.number(value);
  });

  /** The period the series covers, written so nobody takes it for a filter of the whole tab. */
  protected readonly periodParams = computed<{ weeks: number; to: string } | null>(() => {
    const timeline = this.timeline();
    const view = this.view();
    if (!timeline || view?.kind !== 'ready') {
      return null;
    }
    return { weeks: view.rows.length, to: formatDayText(timeline.to, this.i18n.locale()) };
  });

  protected readonly caption = computed<string>(() => {
    const params = this.periodParams();
    const student = this.student();
    if (!params) {
      return '';
    }
    if (this.showFilters()) {
      const selected = this.targetOptions().find(o => o.value === this.selectedTarget());
      const label = selected?.label ?? this.selectedTarget();
      const u = this.periodUnit();
      if (u === 'year') {
        return this.i18n.t(`${KEYS}.own.yearCaption`, { label });
      }
      if (u === 'month') {
        return this.i18n.t(`${KEYS}.own.monthCaption`, { label });
      }
      return this.i18n.t(`${KEYS}.own.weekCaption`, { label });
    }
    const caption = this.own()
      ? this.i18n.t(`${KEYS}.own.caption`, params)
      : student
        ? this.i18n.t(`${KEYS}.studentCaption`, { ...params, name: student })
        : this.i18n.t(`${KEYS}.caption`, params);
    return this.hasNegativeWeek() ? `${caption}. ${this.i18n.t(`${KEYS}.negativeNote`)}` : caption;
  });

  protected readonly generatedAt = computed<string>(() =>
    formatGeneratedAt(this.timeline()?.generatedAt, this.regionalFormat),
  );

  /** Key of the line above the chart: the cohort one says it does not filter the rest of the tab. */
  protected readonly periodKey = computed<string>(() =>
    this.own() ? `${KEYS}.own.period` : `${KEYS}.period`,
  );

  /** Key of the explanation of an empty series; the own one speaks to the reader. */
  protected emptyDescriptionKey(reason: string): string {
    return this.own() && reason === 'noData'
      ? `${KEYS}.own.noData.description`
      : `${KEYS}.${reason}.description`;
  }

  /** Whether the section is open: closed unless `startOpen`, then whatever the reader chose. */
  protected readonly open = linkedSignal<boolean>(() => this.startOpen());

  /** Keep the chart mounted after the first opening so closing the section does not reset it. */
  protected readonly hasBeenOpened = signal(false);

  readonly rememberFirstOpening = effect(() => {
    if (this.open()) {
      this.hasBeenOpened.set(true);
    }
  });

  /** The line under the title while the section is closed: the weeks, or why there are none. */
  protected readonly summary = computed<string>(() => {
    this.i18n.lang();
    const period = this.periodParams();
    if (period) {
      return this.i18n.t(`${KEYS}.summary`, period);
    }
    const reason = this.emptyKey();
    return reason
      ? this.i18n.t(`${KEYS}.${reason}.title`)
      : this.i18n.t('dashboards.course.summary.sectionLoading');
  });
}
