import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDateField,
  GenericDisclosure,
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
import {
  FAILURE_STATUS_GUIDE,
  MONITOR_KEY,
  reasonGuide,
  stageKey,
} from '../../data-access/ingestion-guidance';
import { eventLabel, sourceLabel } from '../../data-access/ingestion-labels';
import {
  INGESTION_PAGE_SIZE,
  IngestionFailure,
  IngestionFailureFilters,
  IngestionFailureStage,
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
 * Errors of the period (backend V57), in words the admin understands: when, which source, which
 * event, what happened and whether it is resolved. The list opens on the unresolved ones. A row
 * opens a drawer that explains what happened and what to do; the technical detail (system message,
 * where the message is in Kafka, whether a copy was kept) is folded at the end, for the team that
 * investigates. No identifier is shown. Errors from before V57 have no row: the screen says how
 * many there are instead of inventing their detail.
 */
/** Id of the "View detail" action of the row menu. */
const VIEW_DETAIL_ACTION = 'view-detail';

/**
 * The status the list opens with for a source: the unresolved errors, or every error when that
 * source has none unresolved, which would open an empty list although it may have solved ones.
 */
function openingStatus(
  sourceTeam: string,
  sources: readonly IngestionSourceOverview[],
): IngestionFailureFilters['status'] {
  const source = sourceTeam ? sources.find(found => found.sourceTeam === sourceTeam) : undefined;
  return source?.openFailures === 0 ? '' : 'FAILED';
}

@Component({
  selector: 'app-ingestion-failures-panel',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericDateField,
    GenericDisclosure,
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
  templateUrl: './ingestion-failures-panel.component.html',
  styleUrl: './ingestion-failures-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IngestionFailuresPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly systemSettings = inject(SystemSettingsService);
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(IngestionMonitorService);

  /** Period chosen by the admin; changing it goes back to the first page. */
  readonly period = input.required<IngestionPeriodKey>();
  /** Start of the period; it moves on every refresh of the page. */
  readonly from = input.required<string>();
  /** End of the period (exclusive); it moves with `from`. */
  readonly to = input.required<string>();
  /** Every known source, for the source filter and the count of errors without detail. */
  readonly sources = input.required<IngestionSourceOverview[]>();
  /** Source filter, shared with the sources table and the received events. */
  readonly sourceTeam = model('');

  /** Custom date range filters (`YYYY-MM-DD` in SYS-02). */
  readonly dateFrom = signal('');
  readonly dateTo = signal('');

  /**
   * Opens on the unresolved errors, or on all of them for a source that has none unresolved (see
   * `openingStatus`). It is worked out again only when the source filter changes, so the refresh of
   * the sources that the page does on its own never takes back what the admin chose.
   */
  readonly status = linkedSignal<string, IngestionFailureFilters['status']>({
    source: () => this.sourceTeam(),
    computation: sourceTeam => untracked(() => openingStatus(sourceTeam, this.sources())),
  });
  readonly stage = signal<IngestionFailureFilters['stage']>('');
  /** What the admin types in the search box; the list searches once they stop typing. */
  readonly searchText = signal('');
  private readonly searchQuery = debouncedText(() => this.searchText());
  /** Rows per page chosen by the admin in the pager. */
  readonly pageSize = signal(INGESTION_PAGE_SIZE);
  /** Column chosen with the arrow of its header; the newest error first while none. */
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

  // The sources come back on every refresh: the search only changes when what it resolves to does,
  // so a later page is not asked again nor sent back to the first one.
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
        this.status(),
        this.stage(),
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

  /** Whether anything narrows the list beyond what it opens with (see `openingStatus`). */
  readonly hasFilters = computed(
    () =>
      this.searchText() !== '' ||
      this.sourceTeam() !== '' ||
      this.status() !== openingStatus(this.sourceTeam(), this.sources()) ||
      this.stage() !== '' ||
      this.dateFrom() !== '' ||
      this.dateTo() !== '',
  );

  private readonly filters = computed<IngestionFailureFilters>(() => ({
    sourceTeam: this.sourceTeam(),
    status: this.status(),
    stage: this.stage(),
    search: this.search(),
  }));

  /** What the list shows: the polling moves the window, never the query. */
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

  readonly resource = this.service.failuresResource(() => ({
    ...this.window(),
    page: this.page(),
    size: this.pageSize(),
    sort: this.sort(),
    filters: this.filters(),
  }));

  /** Last page of this query that loaded fine: a reload, even a failed one, keeps it on screen. */
  private readonly lastPage = pageOfQuery(
    () => this.queryKey(),
    () => (this.resource.hasValue() ? this.resource.value() : undefined),
  );

  /** Error open in the drawer; another query closes it. */
  readonly selected = linkedSignal<string, IngestionFailure | null>({
    source: () => this.queryKey(),
    computation: () => null,
  });

  readonly hasPage = computed(() => this.lastPage() !== undefined);
  readonly reloadFailed = computed(() => this.hasPage() && Boolean(this.resource.error()));
  readonly total = computed(() => this.lastPage()?.totalElements ?? 0);
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** Errors counted before V57, of the filtered source or of every source. */
  readonly withoutDetail = computed(() =>
    this.sources()
      .filter(source => this.sourceTeam() === '' || source.sourceTeam === this.sourceTeam())
      .reduce((sum, source) => sum + source.deadLetteredWithoutDetail, 0),
  );

  /** Why the list is empty: the filtered source by its name, or every source. */
  readonly emptyDescription = computed(() => {
    this.i18n.lang();
    const team = this.sourceTeam();
    return team === ''
      ? this.i18n.t(`${MONITOR_KEY}.failures.emptyDescription`)
      : this.i18n.t(`${MONITOR_KEY}.failures.emptySourceDescription`, {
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

  readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'FAILED', label: this.i18n.t(`${MONITOR_KEY}.filters.statusOpen`) },
      { value: 'RECOVERED', label: this.i18n.t(`${MONITOR_KEY}.filters.statusRecovered`) },
      { value: '', label: this.i18n.t(`${MONITOR_KEY}.filters.statusAll`) },
    ];
  });

  readonly stageOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const stages: IngestionFailureStage[] = ['ENVELOPE', 'PAYLOAD', 'PROCESSING'];
    return [
      { value: '', label: this.i18n.t(`${MONITOR_KEY}.filters.allStages`) },
      ...stages.map(stage => ({ value: stage, label: this.i18n.t(stageKey(stage)) })),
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
    const header = (key: string): string => this.i18n.t(`${MONITOR_KEY}.failures.${key}`);
    // The keys are the backend's columns: the arrow of a header sorts the whole list by it.
    return [
      { key: 'failedAt', header: header('colFailedAt'), priority: 'primary', sortable: true },
      { key: 'sourceTeam', header: header('colSource'), sortable: true },
      { key: 'eventType', header: header('colEventType'), sortable: true },
      { key: 'reasonCode', header: header('colReason'), priority: 'primary', sortable: true },
      { key: 'status', header: header('colStatus'), priority: 'primary', sortable: true },
    ];
  });

  // The table also sorts the rows of the page it shows, so each sortable cell holds what the
  // backend sorts by (an instant, a code) and its template shows the words.
  readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.lastPage()?.content ?? []).map(failure => ({
      id: failure.id,
      failedAt: failure.failedAt,
      failedAtLabel: this.format.dateTime(failure.failedAt),
      // The ⋮ of each row is named after its event and its moment: many rows share an event, and
      // a screen reader must tell their menus apart (WCAG 2.4.6, 4.1.2).
      actionsLabel: [this.eventName(failure), this.format.dateTime(failure.failedAt)]
        .filter(Boolean)
        .join(' · '),
      sourceTeam: failure.sourceTeam,
      sourceLabel: sourceLabel(failure.sourceTeam, this.i18n),
      eventType: failure.eventType,
      eventLabel: this.eventName(failure),
      reasonCode: failure.reasonCode,
      reasonLabel: this.i18n.t(reasonGuide(failure.reasonCode).labelKey),
      status: failure.status,
      statusLabel: this.i18n.t(FAILURE_STATUS_GUIDE[failure.status].labelKey),
      tone: FAILURE_STATUS_GUIDE[failure.status].tone,
    }));
  });

  /** What the drawer says of the open error: plain words first, the technical part folded. */
  readonly detail = computed(() => {
    this.i18n.lang();
    const failure = this.selected();
    if (failure === null) {
      return null;
    }
    const guide = reasonGuide(failure.reasonCode);
    const status = FAILURE_STATUS_GUIDE[failure.status];
    const source = sourceLabel(failure.sourceTeam, this.i18n);
    return {
      failure,
      title: this.i18n.t(guide.labelKey),
      subtitle: `${source} · ${this.format.dateTime(failure.failedAt)}`,
      cause: this.i18n.t(guide.causeKey),
      causeKnown: guide.causeKnown,
      action: this.i18n.t(guide.actionKey, { source }),
      status: this.i18n.t(status.labelKey),
      tone: status.tone,
      source,
      eventType: this.eventName(failure),
      problem: this.i18n.t(stageKey(failure.stage)),
      failedAt: this.format.dateTime(failure.failedAt),
      recoveredAt: failure.recoveredAt === null ? null : this.format.dateTime(failure.recoveredAt),
      // Only a processing error is retried: one attempt says nothing to the admin.
      attempts:
        failure.attempts > 1
          ? this.i18n.t(`${MONITOR_KEY}.failures.attempts`, { attempts: failure.attempts })
          : null,
      location: this.i18n.t(`${MONITOR_KEY}.failures.techLocationValue`, {
        topic: failure.topic,
        partition: failure.partition,
        offset: failure.offset,
      }),
      copy: failure.deadLettered
        ? this.i18n.t(`${MONITOR_KEY}.failures.copyYes`, { topic: `${failure.topic}.DLT` })
        : this.i18n.t(`${MONITOR_KEY}.failures.copyNo`),
    };
  });

  /** Reloads the current page. */
  reload(): void {
    this.resource.reload();
  }

  protected setSource(value: string): void {
    this.sourceTeam.set(value);
  }

  protected setStatus(value: string): void {
    this.status.set(value as IngestionFailureFilters['status']);
  }

  protected setStage(value: string): void {
    this.stage.set(value as IngestionFailureFilters['stage']);
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size || INGESTION_PAGE_SIZE);
  }

  protected setSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    this.sort.set(sortOf(event));
  }

  /** Back to what the list opens with: the unresolved errors of every source, no search. */
  protected clearFilters(): void {
    this.searchText.set('');
    this.sourceTeam.set('');
    this.status.set('FAILED');
    this.stage.set('');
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
    const failure = this.lastPage()?.content.find(item => item.id === row['id']) ?? null;
    this.selected.set(failure);
  }

  protected close(): void {
    this.selected.set(null);
  }

  /** The event by its name; one whose message could not be read is "Desconocido". */
  private eventName(failure: IngestionFailure): string {
    return failure.eventType === null
      ? this.i18n.t(`${MONITOR_KEY}.failures.unknownType`)
      : eventLabel(failure.eventType, this.i18n);
  }
}
