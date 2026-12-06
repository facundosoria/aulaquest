import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericDropdown,
  GenericMenuItem,
  GenericPagination,
  GenericStatusLabel,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericViewToggle,
  Tone,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { formatRelativeTime, RegionalFormatService } from '../../../../../../core/format';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import {
  connectionKey,
  disabledReasonKey,
  errorRatePercent,
  MONITOR_KEY,
  MonitorTone,
  SOURCE_STATUS_BADGE_TONE,
  SOURCE_STATUS_GUIDE,
  SOURCE_STATUS_ORDER,
} from '../../data-access/ingestion-guidance';
import { sourceLabel } from '../../data-access/ingestion-labels';
import {
  IngestionSourceOverview,
  IngestionSourceStatus,
} from '../../data-access/ingestion-monitor.model';

export const INGESTION_SOURCES_VIEW_KEY = 'tpi.ingestionMonitor.sources.viewMode';

/** Action of a source: open the failures or the received events filtered by it. */
export type SourceAction = 'failures' | 'history';

/** How the sources are shown: the kit's view toggle values. */
export type SourcesView = 'cards' | 'list';

/** What the table row and the card of one source show. */

interface SourceView {
  sourceTeam: string;
  name: string;
  statusKind: IngestionSourceStatus;
  status: string;
  tone: MonitorTone;
  badgeTone: Tone;
  statusDetail: string;
  /** Instant of the last event, for sorting; empty when the source never sent one. */
  lastEvent: string;
  /** What the cell says: the relative age, or that the source never published. */
  lastEventLabel: string;
  /** Relative age of the last event; null when the source never sent one. */
  lastEventAge: string | null;
  lastEventExact: string;
  /** Errors over received + errors of the period, as "12,5 %"; null without any. */
  errorRate: string | null;
  processed: number;
  openFailures: number;
  recoveredFailures: number;
  totalDuplicates: number;
}

/**
 * Every known source, the ones that need attention first, as a table or as cards (the kit's view
 * toggle). Each one says what it is, whether it works, when its last event arrived and how many
 * events and errors it had in the period; the menu of each one opens its errors or its events.
 * No technical name (topic, consumer) is shown: the source is named as the admin knows it.
 */
@Component({
  selector: 'app-ingestion-sources-table',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericBadge,
    GenericDropdown,
    GenericPagination,
    GenericStatusLabel,
    GenericTable,
    GenericTableCell,
    GenericViewToggle,
    TPipe,
  ],
  templateUrl: './ingestion-sources-table.component.html',
  styleUrl: './ingestion-sources-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IngestionSourcesTableComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly sources = input.required<IngestionSourceOverview[]>();
  /** Instant the overview was computed: the relative times are measured from it. */
  readonly generatedAt = input.required<string>();
  /** Source the lists below are filtered by; it is highlighted. */
  readonly selectedTeam = input('');

  readonly sourceAction = output<{ sourceTeam: string; action: SourceAction }>();

  readonly view = signal<SourcesView>(readPersistedViewMode(INGESTION_SOURCES_VIEW_KEY, 'list'));
  /** Rows per page chosen in the pager. */
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  /** Zero-based page; another sort or page size starts over. */
  readonly page = linkedSignal({
    source: () => [this.sort(), this.pageSize()],
    computation: () => 0,
  });
  /** Column chosen with the arrow of its header; the sources that need attention first while none. */
  readonly sort = signal<{ key: string; direction: 'asc' | 'desc' } | null>(null);

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`${MONITOR_KEY}.sources.${key}`);
    return [
      { key: 'name', header: header('colSource'), priority: 'primary', sortable: true },
      { key: 'status', header: header('colStatus'), priority: 'primary', sortable: true },
      { key: 'lastEvent', header: header('colLastEvent'), sortable: true },
      { key: 'processed', header: header('colProcessed'), align: 'right', sortable: true },
      { key: 'openFailures', header: header('colOpenFailures'), align: 'right', sortable: true },
      {
        key: 'recoveredFailures',
        header: header('colRecovered'),
        align: 'right',
        priority: 'secondary',
        sortable: true,
      },
      {
        key: 'totalDuplicates',
        header: header('colDuplicates'),
        align: 'right',
        priority: 'secondary',
        sortable: true,
      },
    ];
  });

  readonly menuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'failures', label: this.i18n.t(`${MONITOR_KEY}.sources.viewFailures`) },
      { id: 'history', label: this.i18n.t(`${MONITOR_KEY}.sources.viewHistory`) },
    ];
  });

  readonly actions = computed<GenericTableAction[]>(() =>
    this.menuItems().map(item => ({ id: item.id, label: item.label })),
  );

  readonly views = computed<SourceView[]>(() => {
    this.i18n.lang();
    const now = Date.parse(this.generatedAt());
    return [...this.sources()]
      .sort((a, b) => SOURCE_STATUS_ORDER[a.status] - SOURCE_STATUS_ORDER[b.status])
      .map(source => {
        const guide = SOURCE_STATUS_GUIDE[source.status];
        const age =
          source.lastEventAt === null
            ? null
            : formatRelativeTime(source.lastEventAt, { locale: this.i18n.locale(), now });
        const total = source.eventsProcessed + source.failures;
        // Same formula as the summary, per source: errors over received + errors of the period.
        const rate = total > 0 ? errorRatePercent(source.failures / total) : null;
        return {
          sourceTeam: source.sourceTeam,
          name: sourceLabel(source.sourceTeam, this.i18n),
          statusKind: source.status,
          status: this.i18n.t(guide.labelKey),
          tone: guide.tone,
          badgeTone: SOURCE_STATUS_BADGE_TONE[source.status],
          statusDetail: this.statusDetail(source),
          // The instant sorts the column; the relative age is what the cell shows.
          lastEvent: source.lastEventAt ?? '',
          lastEventLabel: age ?? this.i18n.t(`${MONITOR_KEY}.sources.neverPublished`),
          lastEventAge: age,
          lastEventExact:
            source.lastEventAt === null ? '' : this.format.dateTime(source.lastEventAt),
          errorRate: rate === null ? null : `${this.format.number(rate, '1.0-2')} %`,
          processed: source.eventsProcessed,
          openFailures: source.openFailures,
          recoveredFailures: source.recoveredFailures,
          totalDuplicates: source.totalDuplicates,
        };
      });
  });

  // Every source is here, so the whole list is sorted before it is cut into pages; the kit then
  // sorts the page it shows by the same values, which keeps the same order.
  private readonly sortedViews = computed<SourceView[]>(() => {
    const sort = this.sort();
    if (sort === null) {
      return this.views();
    }
    const direction = sort.direction === 'asc' ? 1 : -1;
    const key = sort.key as keyof SourceView;
    return [...this.views()].sort((a, b) => {
      const av = a[key];
      const bv = b[key];
      if (typeof av === 'number' && typeof bv === 'number') {
        return (av - bv) * direction;
      }
      return String(av ?? '').localeCompare(String(bv ?? ''), this.i18n.locale()) * direction;
    });
  });

  /** The sources of the page on screen, in the table or as cards. */
  readonly pageViews = computed<SourceView[]>(() => {
    const start = this.page() * this.pageSize();
    return this.sortedViews().slice(start, start + this.pageSize());
  });

  readonly total = computed(() => this.views().length);

  readonly rows = computed<GenericTableRow[]>(() => this.pageViews().map(view => ({ ...view })));

  protected setSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    this.sort.set(event);
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size || PAGE_SIZE.dense);
  }

  /** The line under a state: why it is off, why nothing arrives, or what the state means. */
  private statusDetail(source: IngestionSourceOverview): string {
    if (source.status === 'DISABLED' && source.disabledReason !== null) {
      return this.i18n.t(disabledReasonKey(source.disabledReason));
    }
    if (source.status === 'DISCONNECTED' && source.connection !== 'CONNECTED') {
      return this.i18n.t(connectionKey(source.connection));
    }
    return this.i18n.t(SOURCE_STATUS_GUIDE[source.status].descriptionKey);
  }

  protected actionsLabel(name: string): string {
    return this.i18n.t(`${MONITOR_KEY}.sources.actionsOf`, { source: name });
  }

  protected setView(mode: SourcesView): void {
    this.view.set(mode);
    persistViewMode(INGESTION_SOURCES_VIEW_KEY, mode);
  }

  protected run(sourceTeam: string, action: string): void {
    if (action === 'failures' || action === 'history') {
      this.sourceAction.emit({ sourceTeam, action });
    }
  }

  protected onTableAction(row: GenericTableRow, action: string): void {
    this.run(String(row['sourceTeam']), action);
  }
}
