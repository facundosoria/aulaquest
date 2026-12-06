import { DOCUMENT } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericNavTabItem,
  GenericNavTabLink,
  GenericNavTabs,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericSubtitle,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { BreadcrumbService } from '../../../../../../core/layout/breadcrumb/breadcrumb.service';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { MONITOR_KEY } from '../../data-access/ingestion-guidance';
import { sourceLabel } from '../../data-access/ingestion-labels';
import {
  ALL_HISTORY_FROM,
  DEFAULT_INGESTION_PERIOD,
  INGESTION_PERIODS,
  IngestionOverview,
  IngestionPeriodKey,
} from '../../data-access/ingestion-monitor.model';
import { IngestionMonitorService } from '../../data-access/ingestion-monitor.service';
import { pageOfQuery } from '../../data-access/ingestion-paging';
import { INGESTION_MONITOR_HELP_TOPICS } from '../../help-topics';
import { IngestionFailuresPanelComponent } from '../../ui/ingestion-failures-panel/ingestion-failures-panel.component';
import { IngestionHistoryPanelComponent } from '../../ui/ingestion-history-panel/ingestion-history-panel.component';
import {
  IngestionSourcesTableComponent,
  SourceAction,
} from '../../ui/ingestion-sources-table/ingestion-sources-table.component';
import { IngestionSummaryComponent } from '../../ui/ingestion-summary/ingestion-summary.component';

/** How often the overview and the first page of the open list are read again while visible. */
export const MONITOR_REFRESH_MS = 10_000;

/** Views of the monitor: the sources, their errors and the received events. */
export type MonitorView = 'sources' | 'failures' | 'history';

/** Value of the `view` query parameter of each view; the sources need none. */
const VIEW_PARAM: Readonly<Record<MonitorView, string | null>> = {
  sources: null,
  failures: 'errors',
  history: 'events',
};

/** The view a `view` query parameter names; anything else is the sources. */
export function viewOf(param: string): MonitorView {
  if (param === VIEW_PARAM.failures) {
    return 'failures';
  }
  return param === VIEW_PARAM.history ? 'history' : 'sources';
}

function periodOf(param: string): IngestionPeriodKey {
  return param in INGESTION_PERIODS ? (param as IngestionPeriodKey) : DEFAULT_INGESTION_PERIOD;
}

/**
 * Ingestion monitor (S7, HU08/HU10/HU21; period, failures and history since backend V57): the
 * state of every source the Backoffice knows, the failures of the period with their reason, and
 * the accepted events. Everything on screen comes from the backend over one explicit period that
 * ends now, or over the whole history; nothing is estimated here.
 *
 * The sources, the errors and the received events are three views of the same screen, each with
 * the whole width: the summary stays on top and the view travels in the URL (`?view=errors`,
 * `?view=events`) with the period and the source, so a view can be linked to and the browser's
 * back button returns to the previous one. Staying on the same route keeps the polling and the
 * figures already loaded when the admin switches views.
 */
@Component({
  selector: 'app-ingestion-monitor-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericNavTabLink,
    GenericNavTabs,
    GenericSegmented,
    GenericSkeleton,
    GenericSubtitle,
    GenericTitle,
    HelpHintComponent,
    IngestionFailuresPanelComponent,
    IngestionHistoryPanelComponent,
    IngestionSourcesTableComponent,
    IngestionSummaryComponent,
    RouterLink,
    TPipe,
  ],
  providers: [CourseLookupService],
  templateUrl: './ingestion-monitor-page.component.html',
  styleUrl: './ingestion-monitor-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IngestionMonitorPageComponent {
  protected readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(IngestionMonitorService);
  private readonly document = inject(DOCUMENT);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private timer: ReturnType<typeof setInterval> | undefined;
  /** True when a refresh was skipped with the tab hidden: coming back reads everything at once. */
  private missedWhileHidden = false;

  /** Source from the old `ingestion/:team` route: it opens the received events of that source. */
  readonly team = input('', { transform: (value: string | undefined) => value ?? '' });
  /** `view` query parameter: `errors`, `events`, or none for the sources. */
  readonly view = input('', { transform: (value: string | undefined) => value ?? '' });
  /** `source` query parameter: the lists open filtered by it. */
  readonly source = input('', { transform: (value: string | undefined) => value ?? '' });
  /** `period` query parameter; the whole history when absent or unknown. */
  readonly period = input('', { transform: (value: string | undefined) => value ?? '' });

  /** View on screen; the old team route opens the received events. */
  readonly activeView = computed<MonitorView>(() =>
    this.view() === '' && this.team() !== '' ? 'history' : viewOf(this.view()),
  );

  /** Period on screen: the URL's at first, then the one the admin picks. */
  readonly selectedPeriod = linkedSignal<IngestionPeriodKey>(() => periodOf(this.period()));
  /** Instant the period ends at; each refresh moves it to now. */
  private readonly now = signal(Date.now());

  /** End of the preset period (exclusive), to the second, as the backend reads it. */
  private readonly presetTo = computed(() =>
    new Date(Math.floor(this.now() / 1000) * 1000).toISOString(),
  );
  /** Start of the preset period, to the second; the whole history has a fixed start the requests replace. */
  private readonly presetFrom = computed(() => {
    const length = INGESTION_PERIODS[this.selectedPeriod()];
    return length === null
      ? ALL_HISTORY_FROM
      : new Date(Date.parse(this.presetTo()) - length).toISOString();
  });

  /** End of the active period (exclusive). */
  readonly to = this.presetTo;
  /** Start of the active period (inclusive). */
  readonly from = this.presetFrom;

  /** Source the lists are filtered by: the URL's at first, then the one the admin picks. */
  readonly sourceTeam = linkedSignal(() => this.source() || this.team());
  /** Name of the filtered source, as the heading of the view says it; empty without a filter. */
  readonly sourceName = computed(() => {
    this.i18n.lang();
    const team = this.sourceTeam();
    return team === '' ? '' : sourceLabel(team, this.i18n);
  });

  readonly overviewResource = this.service.overviewResource(() => this.from());

  private readonly overviewQueryKey = computed(() =>
    JSON.stringify({
      period: this.selectedPeriod(),
    }),
  );

  // Resource.value() throws while the resource is in error, and a failed reload is routine with
  // the polling: read it only through hasValue(). A reload of the same period, even a failed one,
  // keeps the last data; another period never shows the figures of the previous one.
  private readonly lastOverview = pageOfQuery<IngestionOverview>(
    () => this.overviewQueryKey(),
    () => (this.overviewResource.hasValue() ? this.overviewResource.value() : undefined),
  );

  readonly overview = computed(() => this.lastOverview());
  readonly refreshFailed = computed(
    () => this.overview() !== undefined && Boolean(this.overviewResource.error()),
  );
  /** When the backend computed the figures on screen, in local time. */
  readonly updatedAt = computed(() => {
    const overview = this.overview();
    return overview === undefined ? '' : this.format.time(overview.generatedAt);
  });

  readonly periodOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return (Object.keys(INGESTION_PERIODS) as IngestionPeriodKey[]).map(key => ({
      value: key,
      label: this.i18n.t(`${MONITOR_KEY}.period.${key}`),
    }));
  });

  /** One link per view; the period and the source go with them, so the admin keeps what they chose. */
  readonly views = computed<GenericNavTabItem[]>(() => {
    this.i18n.lang();
    const label = (view: MonitorView): string => this.i18n.t(`${MONITOR_KEY}.views.${view}`);
    return (['sources', 'failures', 'history'] as MonitorView[]).map(view => ({
      id: view,
      label: label(view),
      href: '',
      queryParams: this.queryParams(view),
    }));
  });

  protected readonly help = INGESTION_MONITOR_HELP_TOPICS;

  constructor() {
    // The breadcrumb names the source of the old team route after the "Ingestión" crumb.
    inject(BreadcrumbService).bindPageCrumbs(() => {
      const team = this.team();
      return team ? [{ label: sourceLabel(team, this.i18n) }] : [];
    });
    // The period and the source live in the URL too, so a reload or a shared link opens the same
    // thing. Replacing the entry keeps the back button for the views.
    effect(() => {
      const params = this.queryParams(this.activeView());
      untracked(() => {
        void this.router.navigate([], {
          relativeTo: this.route,
          queryParams: params,
          replaceUrl: true,
        });
      });
    });
    this.startPolling();
    const onVisibilityChange = (): void => {
      if (this.missedWhileHidden && this.document.visibilityState === 'visible') {
        this.missedWhileHidden = false;
        this.refresh();
      }
    };
    this.document.addEventListener('visibilitychange', onVisibilityChange);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(this.timer);
      this.document.removeEventListener('visibilitychange', onVisibilityChange);
    });
  }

  /**
   * Moves the end of the period to now: the overview and the first page of the open list are read
   * again. A later page keeps the period it was opened with, so its rows do not shift.
   */
  refresh(): void {
    const before = this.from();
    this.now.set(Date.now());
    // Twice within the same second, or over the whole history, the start does not move: ask again.
    if (this.from() === before) {
      this.overviewResource.reload();
    }
  }

  protected setPeriod(value: string): void {
    if (value in INGESTION_PERIODS) {
      this.selectedPeriod.set(value as IngestionPeriodKey);
      this.refresh();
    }
  }

  /**
   * A source row asks for its failures or its events: that view opens filtered by it, and the
   * focus moves to its heading, which names the source, so the admin lands on the list.
   *
   * The source travels only in the URL and reaches `sourceTeam` when the navigation lands. Setting
   * it here first would rerun the effect that writes the URL before the view changed, and its
   * navigation to the sources view would cancel this one: the menu would seem to do nothing.
   */
  protected onSourceAction(event: { sourceTeam: string; action: SourceAction }): void {
    void this.router
      .navigate([], {
        relativeTo: this.route,
        queryParams: this.queryParams(event.action, event.sourceTeam),
      })
      .then(navigated => {
        if (navigated) {
          this.focusViewHeading();
        }
      });
  }

  // The defaults (sources, whole history, every source) are left out of the URL.
  private queryParams(
    view: MonitorView,
    source = this.sourceTeam(),
  ): Record<string, string | null> {
    const period = this.selectedPeriod();
    return {
      view: VIEW_PARAM[view],
      period: period === DEFAULT_INGESTION_PERIOD ? null : period,
      source: source || null,
    };
  }

  /** Focuses the heading of the open view once it is rendered (rendering is asynchronous). */
  private focusViewHeading(): void {
    afterNextRender(
      () => {
        // The heading role lives inside `generic-title`, not on its host.
        const heading = this.host.nativeElement.querySelector<HTMLElement>(
          '#ingestion-view-title [role="heading"]',
        );
        if (heading) {
          heading.tabIndex = -1;
          heading.focus();
        }
      },
      { injector: this.injector },
    );
  }

  // A tab in the background skips the refresh: nobody is looking at it.
  private startPolling(): void {
    this.timer = setInterval(() => {
      if (this.document.visibilityState === 'hidden') {
        this.missedWhileHidden = true;
        return;
      }
      this.refresh();
    }, MONITOR_REFRESH_MS);
  }
}
