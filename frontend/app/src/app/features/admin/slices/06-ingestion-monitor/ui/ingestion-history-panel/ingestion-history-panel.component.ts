import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  model,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDateField,
  GenericDrawer,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericStatusLabel,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { RegionalFormatService } from '../../../../../../core/format';
import { PAGE_SIZE_OPTIONS } from '../../../../../../core/pagination';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { eventScope, IngestedEvent } from '../../data-access/ingestion-event.model';
import {
  FAILURE_STATUS_GUIDE,
  MONITOR_KEY,
  reasonGuide,
} from '../../data-access/ingestion-guidance';
import { eventLabel, sourceLabel } from '../../data-access/ingestion-labels';
import {
  INGESTION_PAGE_SIZE,
  IngestionHistoryFilters,
  IngestionPeriodKey,
  IngestionSearch,
  IngestionSort,
  IngestionSourceOverview,
} from '../../data-access/ingestion-monitor.model';
import { IngestionMonitorService } from '../../data-access/ingestion-monitor.service';
import {
  IngestionDateRangeProblem,
  ingestionDateRangeProblem,
  IngestionWindow,
  pageOfQuery,
  resolveCustomWindow,
  sortOf,
  stableWindow,
} from '../../data-access/ingestion-paging';
import { debouncedText, resolveIngestionSearch } from '../../data-access/ingestion-search';

/**
 * Events received in the period, newest first, filtered by source and event. Only the events that
 * were stored are listed, so every row arrived fine: the errors have their own list. A row opens
 * the event in a drawer, in plain words, with its history: the errors of the same event before it
 * arrived fine. No identifier or technical name is shown.
 */
/** Id of the "View detail" action of the row menu. */
const VIEW_DETAIL_ACTION = 'view-detail';

@Component({
  selector: 'app-ingestion-history-panel',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDateField,
    GenericDrawer,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericStatusLabel,
    GenericTable,
    GenericTableCell,
    OverlayFocusDirective,
    AnnouncePaginationDirective,
    TPipe,
  ],
  templateUrl: './ingestion-history-panel.component.html',
  styleUrl: '../ingestion-failures-panel/ingestion-failures-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IngestionHistoryPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly systemSettings = inject(SystemSettingsService);
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(IngestionMonitorService);
  protected readonly courses = inject(CourseLookupService);

  /** Period chosen by the admin; changing it goes back to the first page. */
  readonly period = input.required<IngestionPeriodKey>();
  /** Start of the period; it moves on every refresh of the page. */
  readonly from = input.required<string>();
  /** End of the period (exclusive); it moves with `from`. */
  readonly to = input.required<string>();
  /** Every known source, for the source filter and the events seen in the period. */
  readonly sources = input.required<IngestionSourceOverview[]>();
  /** Source filter, shared with the sources table and the errors. */
  readonly sourceTeam = model('');

  /** Custom date range filters (`YYYY-MM-DD` in SYS-02). */
  readonly dateFrom = signal('');
  readonly dateTo = signal('');

  readonly eventType = signal('');
  /** What the admin types in the search box; the list searches once they stop typing. */
  readonly searchText = signal('');
  private readonly searchQuery = debouncedText(() => this.searchText());
  /** Rows per page chosen by the admin in the pager. */
  readonly pageSize = signal(INGESTION_PAGE_SIZE);
  /** Column chosen with the arrow of its header; the newest event first while none. */
  readonly sort = signal<IngestionSort | undefined>(undefined);

  private readonly timeZone = computed(() => this.systemSettings.settings().timeZone);

  readonly dateRangeProblem = computed<IngestionDateRangeProblem | null>(() =>
    ingestionDateRangeProblem(this.dateFrom(), this.dateTo(), this.to(), this.timeZone()),
  );

  readonly dateToError = computed<string>(() => {
    this.i18n.lang();
    const problem = this.dateRangeProblem();
    return problem ? this.i18n.t(`${MONITOR_KEY}.filters.dateRangeProblem.${problem}`) : '';
  });

  readonly hasCustomDates = computed(
    () => this.dateFrom().trim() !== '' || this.dateTo().trim() !== '',
  );

  /** Last valid window resolved from the global period or custom dates. */
  private readonly resolvedWindow = linkedSignal<IngestionWindow | null, IngestionWindow>({
    source: () =>
      resolveCustomWindow(
        this.dateFrom(),
        this.dateTo(),
        { from: this.from(), to: this.to() },
        this.timeZone(),
      ),
    computation: (current, previous) =>
      current ?? previous?.value ?? { from: this.from(), to: this.to() },
  });

  // Same rule as the errors: a refresh of the sources does not change the search.
  readonly search = computed<IngestionSearch>(
    () => {
      this.i18n.lang();
      return resolveIngestionSearch(this.searchQuery(), this.sources(), this.i18n);
    },
    { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) },
  );

  /**
   * Zero-based page; a new period, filter, search, sort, page size or valid custom date range,
   * here or from the sources table, starts over.
   */
  readonly page = linkedSignal<{ sources: unknown[]; valid: boolean }, number>({
    source: () => ({
      sources: [
        this.period(),
        this.sourceTeam(),
        this.eventType(),
        this.search(),
        this.sort(),
        this.pageSize(),
        this.dateFrom(),
        this.dateTo(),
      ],
      valid: this.dateRangeProblem() === null,
    }),
    computation: (current, previous) =>
      !current.valid && previous !== undefined ? previous.value : 0,
  });

  /** Whether anything narrows the list. */
  readonly hasFilters = computed(
    () =>
      this.searchText() !== '' ||
      this.sourceTeam() !== '' ||
      this.eventType() !== '' ||
      this.dateFrom() !== '' ||
      this.dateTo() !== '',
  );

  private readonly filters = computed<IngestionHistoryFilters>(() => ({
    sourceTeam: this.sourceTeam(),
    eventType: this.eventType(),
    search: this.search(),
  }));

  // Same rules as the errors: the polling moves the window, never the query.
  private readonly queryKey = computed(() =>
    JSON.stringify({
      period: this.period(),
      page: this.page(),
      size: this.pageSize(),
      sort: this.sort(),
      filters: this.filters(),
      dateFrom: this.dateRangeProblem() === null ? this.dateFrom().trim() : undefined,
      dateTo: this.dateRangeProblem() === null ? this.dateTo().trim() : undefined,
    }),
  );

  private readonly window = stableWindow(
    () => this.resolvedWindow(),
    () => this.page(),
  );

  readonly resource = this.service.historyResource(() => ({
    ...this.window(),
    page: this.page(),
    size: this.pageSize(),
    sort: this.sort(),
    filters: this.filters(),
  }));

  /** Row of the event open in the drawer; empty while closed. Another query closes it. */
  readonly selectedId = linkedSignal<string, string>({
    source: () => this.queryKey(),
    computation: () => '',
  });

  readonly detailResource = this.service.eventDetailResource(() => this.selectedId());

  private readonly lastPage = pageOfQuery(
    () => this.queryKey(),
    () => (this.resource.hasValue() ? this.resource.value() : undefined),
  );

  readonly hasPage = computed(() => this.lastPage() !== undefined);
  readonly reloadFailed = computed(() => this.hasPage() && Boolean(this.resource.error()));
  readonly total = computed(() => this.lastPage()?.totalElements ?? 0);
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** Why the list is empty: the filtered source by its name, or every source. */
  readonly emptyDescription = computed(() => {
    this.i18n.lang();
    const team = this.sourceTeam();
    return team === ''
      ? this.i18n.t(`${MONITOR_KEY}.history.emptyDescription`)
      : this.i18n.t(`${MONITOR_KEY}.history.emptySourceDescription`, {
          source: sourceLabel(team, this.i18n),
        });
  });

  readonly sourceOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t(`${MONITOR_KEY}.filters.allSources`) },
      ...this.sources().map(source => ({
        value: source.sourceTeam,
        label: sourceLabel(source.sourceTeam, this.i18n),
      })),
    ];
  });

  /** Events seen in the period, of the filtered source or of every source, by their name. */
  readonly typeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const types = new Set<string>();
    for (const source of this.sources()) {
      if (this.sourceTeam() === '' || source.sourceTeam === this.sourceTeam()) {
        source.eventTypes.forEach(count => types.add(count.eventType));
      }
    }
    if (this.eventType() !== '') {
      types.add(this.eventType());
    }
    return [
      { value: '', label: this.i18n.t(`${MONITOR_KEY}.filters.allTypes`) },
      ...[...types]
        .map(type => ({ value: type, label: eventLabel(type, this.i18n) }))
        .sort((a, b) => a.label.localeCompare(b.label)),
    ];
  });

  /**
   * The ⋮ menu of every row: "View detail" opens the same drawer as a click on the row, so the
   * detail is offered as an action and not only hidden behind the click.
   */
  readonly rowActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [
      {
        id: VIEW_DETAIL_ACTION,
        label: this.i18n.t(`${MONITOR_KEY}.rowActions.viewDetail`),
      },
    ];
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`${MONITOR_KEY}.history.${key}`);
    // The keys are the backend's columns: the arrow of a header sorts the whole list by it. The
    // scope is a course name only this screen knows, so it has no arrow.
    return [
      { key: 'receivedAt', header: header('colReceivedAt'), priority: 'primary', sortable: true },
      { key: 'sourceTeam', header: header('colSource'), sortable: true },
      { key: 'eventType', header: header('colEventType'), priority: 'primary', sortable: true },
      { key: 'scope', header: header('colScope'), priority: 'secondary' },
    ];
  });

  // Same as the errors: each sortable cell holds what the backend sorts by, its template the words.
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const names = this.courses.names();
    return (this.lastPage()?.content ?? []).map((event, index) => ({
      id: event.id ?? `row-${index}`,
      receivedAt: event.receivedAt,
      receivedAtLabel: this.format.dateTime(event.receivedAt),
      // The ⋮ of each row is named after its event and its moment: many rows share an event, and
      // a screen reader must tell their menus apart (WCAG 2.4.6, 4.1.2).
      actionsLabel: [eventLabel(event.eventType, this.i18n), this.format.dateTime(event.receivedAt)]
        .filter(Boolean)
        .join(' · '),
      sourceTeam: event.sourceTeam,
      sourceLabel: sourceLabel(event.sourceTeam, this.i18n),
      eventType: event.eventType,
      eventLabel: eventLabel(event.eventType, this.i18n),
      scopeKind: eventScope(event),
      scope: this.scopeText(event, names),
    }));
  });

  /** What the drawer says of the open event, once its detail loaded. */
  readonly detail = computed(() => {
    this.i18n.lang();
    const loaded = this.detailResource.hasValue() ? this.detailResource.value() : undefined;
    if (loaded?.event.id !== this.selectedId()) {
      return null;
    }
    const event = loaded.event;
    return {
      title: eventLabel(event.eventType, this.i18n),
      subtitle: `${sourceLabel(event.sourceTeam, this.i18n)} · ${this.format.dateTime(event.receivedAt)}`,
      source: sourceLabel(event.sourceTeam, this.i18n),
      eventType: eventLabel(event.eventType, this.i18n),
      receivedAt: this.format.dateTime(event.receivedAt),
      occurredAt: this.format.dateTime(event.occurredAt),
      scope: this.scopeText(event, this.courses.names()),
      // Shown as its identifier: this screen has no name for a challenge (#223).
      challengeId: (event.challengeId ?? '').trim(),
      failures: loaded.failures.map(failure => ({
        id: failure.id,
        reason: this.i18n.t(`${MONITOR_KEY}.history.traceFailed`, {
          reason: this.i18n.t(reasonGuide(failure.reasonCode).labelKey),
        }),
        failedAt: this.format.dateTime(failure.failedAt),
        status: this.i18n.t(FAILURE_STATUS_GUIDE[failure.status].labelKey),
        tone: FAILURE_STATUS_GUIDE[failure.status].tone,
      })),
    };
  });

  constructor() {
    effect(() => {
      this.sourceTeam();
      untracked(() => this.eventType.set(''));
    });
    // A course is shown by its name: ask for the courses of the page once it loaded.
    effect(() => {
      const ids = new Set<string>();
      for (const event of this.lastPage()?.content ?? []) {
        const courseId = (event.courseId ?? '').trim();
        if (eventScope(event) === 'COURSE' && courseId !== '') {
          ids.add(courseId);
        }
      }
      if (ids.size > 0) {
        untracked(() => this.courses.request(ids));
      }
    });
  }

  /** Reloads the current page. */
  reload(): void {
    this.resource.reload();
  }

  protected setSource(value: string): void {
    this.sourceTeam.set(value);
  }

  protected setType(value: string): void {
    this.eventType.set(value);
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size || INGESTION_PAGE_SIZE);
  }

  protected setSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    this.sort.set(sortOf(event));
  }

  /** Back to every event of every source, no search. */
  protected clearFilters(): void {
    this.searchText.set('');
    this.sourceTeam.set('');
    this.eventType.set('');
    this.dateFrom.set('');
    this.dateTo.set('');
  }

  protected setDateFrom(value: string): void {
    this.dateFrom.set(value);
  }

  protected setDateTo(value: string): void {
    this.dateTo.set(value);
  }

  /** An action of the ⋮ menu of a row: only "View detail" opens the drawer. */
  protected onRowAction(event: { row: GenericTableRow; action: GenericTableAction }): void {
    if (event.action.id === VIEW_DETAIL_ACTION) {
      this.open(event.row);
    }
  }

  protected open(row: GenericTableRow): void {
    const id = String(row['id']);
    // A backend without the row id (before V57) cannot open the detail of an event.
    this.selectedId.set(id.startsWith('row-') ? '' : id);
  }

  protected close(): void {
    this.selectedId.set('');
  }

  // The course name, or "Curso sin nombre": never a piece of the id.
  private scopeText(event: IngestedEvent, names: ReadonlyMap<string, string>): string {
    switch (eventScope(event)) {
      case 'PLATFORM':
        return this.i18n.t('admin.backoffice.ingestion.scopePlatform');
      case 'COURSE':
        return (
          names.get((event.courseId ?? '').trim()) ??
          this.i18n.t(`${MONITOR_KEY}.history.unnamedCourse`)
        );
      default:
        return this.i18n.t('admin.backoffice.ingestion.scopeUnknown');
    }
  }
}
