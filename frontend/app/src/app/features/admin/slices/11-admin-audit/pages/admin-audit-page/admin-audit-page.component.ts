import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  Injector,
  LOCALE_ID,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { Observable, filter, last, map, of, switchMap, take, throwError, timeout } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericPagination,
  GenericSkeleton,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { parsePageSize, persistedPageSize } from '../../../../../../core/pagination';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { ExportService } from '../../../../../../core/services/export.service';
import { ReportExportJob } from '../../../07-admin-dashboard-shell/services/report-export.models';
import {
  ExportFollowTimeoutError,
  ReportExportService,
} from '../../../07-admin-dashboard-shell/services/report-export.service';
import {
  AuditExport,
  AuditExportFormat,
  AUDIT_PAGE_SIZE,
  AUDIT_PAGE_SIZE_OPTIONS,
  AuditFilters,
  AuditPage,
  AuditQuery,
  EMPTY_AUDIT_FILTERS,
  MAX_EXPORT_ROWS,
} from '../../data-access/admin-audit.models';
import { AdminAuditService, toExportFilters } from '../../data-access/admin-audit.service';
import {
  AUDIT_CSV_COLUMNS,
  MISSING_VALUE,
  auditActorDisplay,
  courseCohortDisplayName,
  meaningfulSummaryLabel,
  personIdsOf,
  toAuditExportRow,
} from '../../data-access/audit-entry.view';
import { AuditErrorView, describeAuditError } from '../../data-access/audit-error';
import { NO_AUTHOR_LABEL_KEY, eventLabelKey } from '../../data-access/audit-event-types';
import { AdminAuditExportComponent } from '../../ui/admin-audit-export/admin-audit-export.component';
import { AdminAuditFiltersComponent } from '../../ui/admin-audit-filters/admin-audit-filters.component';
import { AdminAuditTableComponent } from '../../ui/admin-audit-table/admin-audit-table.component';
import { AuditChangeDrawerComponent } from '../../ui/audit-change-drawer/audit-change-drawer.component';
import { refreshWhileVisible } from '../../data-access/audit-live-refresh';
import { ADMIN_AUDIT_HELP_TOPICS } from '../../help-topics';
import { CoinGrantsAuditPanelComponent } from '../coin-grants-audit-panel/coin-grants-audit-panel.component';
import { UsersAuditPanelComponent } from '../users-audit-panel/users-audit-panel.component';

/** The audit sources the screen shows, one tab each. */
export type AuditTab = 'parameters' | 'users' | 'coinGrants';

const AUDIT_TABS: readonly AuditTab[] = ['parameters', 'users', 'coinGrants'];

function isAuditTab(id: string): id is AuditTab {
  return (AUDIT_TABS as readonly string[]).includes(id);
}

/** What the records on screen belong to: another one of these drops them, a sort or window does not. */
interface AuditDataScope {
  readonly scope: number;
  readonly filters: AuditFilters;
  readonly pageSize: number | undefined;
}

/** Shown when the export stopped at the cap: the file does not hold every match. */

/** How long a CSV export waits for the names of its accounts before going on with the ones it has. */
export const EXPORT_NAMES_TIMEOUT_MS = 10_000;

/** File name of an export, without extension: one per local day, the zone of the dates inside. */
export function auditExportFileName(today: Date = new Date()): string {
  const month = `${today.getMonth() + 1}`.padStart(2, '0');
  const day = `${today.getDate()}`.padStart(2, '0');
  return `auditoria-administrativa-${today.getFullYear()}-${month}-${day}`;
}

/** A PDF export job that ended without a file: FAILED or EXPIRED. */
export class AuditPdfJobError extends Error {
  constructor(readonly job: ReportExportJob) {
    super(`Audit PDF export ended as ${job.status}`);
    this.name = 'AuditPdfJobError';
  }
}

export const AUDIT_VIEW_KEY = 'tpi.adminAudit.viewMode';

/**
 * Administrative audit screen (S2, HU03): the ADMIN filters the history the
 * Backoffice keeps (FX-03) through `GET /backoffice/audit`, pages it on the
 * server with `offset` and `nextOffset` and exports it as JSON or CSV (FX-02).
 * Default view: a table only (list-views allows it for dense admin data such as the audit).
 */
// UI-070: audit records are compared, not browsed (ui-standardization §13, decision 8).
// UI-071: a page takes no max-width (standards §1). UI-072: skeleton, empty message, error callout.
// ui-review: UI-070, UI-071 and UI-072 are justified in the two lines above.
@Component({
  selector: 'app-admin-audit-page',
  standalone: true,
  imports: [
    GenericSubtitle,
    GenericSkeleton,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericPagination,
    GenericTabs,
    GenericTitle,
    GenericViewToggle,
    ErrorStateComponent,
    AdminAuditExportComponent,
    AdminAuditFiltersComponent,
    AdminAuditTableComponent,
    AuditChangeDrawerComponent,
    CoinGrantsAuditPanelComponent,
    UsersAuditPanelComponent,
    TPipe,
    HelpHintComponent,
  ],
  // The page owns the lookup, so the names it has read live as long as the page does.
  providers: [UserLookupService],
  templateUrl: './admin-audit-page.component.html',
  styleUrl: './admin-audit-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAuditPageComponent {
  private readonly service = inject(AdminAuditService);
  private readonly exportService = inject(ExportService);
  private readonly reportExports = inject(ReportExportService);
  private readonly locale = inject(LOCALE_ID);
  private readonly destroyRef = inject(DestroyRef);
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly format = inject(RegionalFormatService);
  private readonly systemSettings = inject(SystemSettingsService);
  protected readonly userLookup = inject(UserLookupService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly permissions = inject(PermissionsService);

  protected readonly help = ADMIN_AUDIT_HELP_TOPICS;

  /**
   * The session has no organization (a platform account). The audit is the organization's: the
   * Backoffice answers it only with an `X-Organization-Id`, so here the page asks nothing and
   * explains it. Strictly `null`: `undefined` is a session without claims yet, not the platform.
   */
  readonly platformScope = computed(() => this.tokenStore.organizationId() === null);

  /**
   * Changes whenever the session becomes another account or organization. The Backoffice reads the
   * history of the session's organization, so the rows and the page of the previous one must not
   * stay on screen: the query and the page start over.
   */
  private readonly catalog = inject(AdminCourseCatalogService);
  readonly courseNames = computed(() => this.catalog.names());
  private readonly scope = computed(() => this.tokenStore.scopeRevision());

  /**
   * Whether the users and access history is offered. It needs `users.audit.read`, apart from the
   * Backoffice code the route asks: without it users-service would answer 403.
   */
  readonly canReadUsersAudit = computed(() => this.permissions.can('readUsersAudit'));

  /**
   * Whether the manual coin adjustments are offered: the economy of the organization
   * (`accounting.economy.read`), apart from the Backoffice code the route asks.
   */
  readonly canReadCoinGrants = computed(() => this.permissions.can('viewOrganizationEconomy'));

  /** More than one source to show: then the screen has tabs. */
  readonly hasTabs = computed(() => this.canReadUsersAudit() || this.canReadCoinGrants());

  /** What the session may read, so losing or getting a code starts the tabs over. */
  private readonly readableTabs = computed(
    () => `${this.canReadUsersAudit()}|${this.canReadCoinGrants()}`,
  );

  /**
   * The tab on screen: the Backoffice parameters, users and access (users-service) or the manual
   * coin adjustments (Accounting). It starts over on the parameters whenever a code is lost or
   * granted, so a session is never left on a tab it cannot read.
   */
  readonly activeTab = linkedSignal<string, AuditTab>({
    source: this.readableTabs,
    computation: () => 'parameters',
  });
  /**
   * Whether the users tab was ever opened: its history is asked for only once it is wanted. It is
   * forgotten with the users code, so its panel is unmounted and stops asking users-service.
   */
  readonly usersTabOpened = linkedSignal<boolean, boolean>({
    source: this.canReadUsersAudit,
    computation: () => false,
  });
  /** The same for the coin adjustments: Accounting is asked only once the tab is wanted. */
  readonly coinGrantsTabOpened = linkedSignal<boolean, boolean>({
    source: this.canReadCoinGrants,
    computation: () => false,
  });

  readonly tabs = computed<GenericTabItem[]>(() => {
    // t() does not read the language signal: reading it here re-labels the tabs on a switch.
    this.i18n.lang();
    return [
      { id: 'parameters', label: this.i18n.t('admin.backoffice.audit.tabs.parameters') },
      ...(this.canReadUsersAudit()
        ? [{ id: 'users', label: this.i18n.t('admin.backoffice.audit.tabs.users') }]
        : []),
      ...(this.canReadCoinGrants()
        ? [{ id: 'coinGrants', label: this.i18n.t('admin.backoffice.audit.tabs.coinGrants') }]
        : []),
    ];
  });

  selectTab(id: string): void {
    if (!isAuditTab(id) || this.platformScope()) {
      return;
    }
    if (id === 'users' && !this.canReadUsersAudit()) {
      return;
    }
    if (id === 'coinGrants' && !this.canReadCoinGrants()) {
      return;
    }
    this.closeChange();
    this.activeTab.set(id);
    if (id === 'users') {
      this.usersTabOpened.set(true);
    }
    if (id === 'coinGrants') {
      this.coinGrantsTabOpened.set(true);
    }
  }

  readonly skeletonRows = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9];
  /** The headers of the loaded table, in its order, so the skeleton has its shape. */
  readonly skeletonColumns = [
    'admin.backoffice.audit.table.columns.occurredAt',
    'admin.backoffice.audit.table.columns.user',
    'admin.backoffice.audit.table.columns.event',
    'admin.backoffice.audit.table.columns.resource',
    'admin.backoffice.audit.table.columns.change',
    'admin.backoffice.audit.table.columns.kind',
    'admin.backoffice.audit.table.columns.reason',
  ];
  /**
   * Filters of the query, as the filter bar emits them. Null until its first emission, which
   * carries the period it shows: the page asks nothing before, so it never queries twice on start.
   */
  readonly appliedFilters = signal<AuditFilters | null>(null);
  /** Starts over with the session, the view: the window of the other view means nothing. */
  readonly offset = linkedSignal({
    source: () => ({ scope: this.scope(), view: this.view() }),
    computation: () => 0,
  });
  /** Whether the page shows as a table or as cards. */
  readonly view = signal<ViewMode>(readPersistedViewMode(AUDIT_VIEW_KEY, 'list'));

  protected setView(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(AUDIT_VIEW_KEY, mode);
  }
  /**
   * Rows per page the ADMIN picked, remembered across reloads; the backend pages by offset, so
   * changing it starts over.
   */
  readonly pageSize = persistedPageSize(AUDIT_PAGE_SIZE, 'admin.audit');
  readonly pageSizeOptions = AUDIT_PAGE_SIZE_OPTIONS;

  /** What the page asks for; nothing in a platform session or before the filters are known. */
  private readonly query = computed<AuditQuery | undefined>(() => {
    // Another session asks again even with the same filters: the history is of its organization.
    this.scope();
    const filters = this.appliedFilters();
    return filters && !this.platformScope()
      ? { filters, offset: this.offset(), pageSize: this.pageSize(), sort: this.sort() }
      : undefined;
  });

  /**
   * Order the ADMIN picked on a header, as the backend names it (`entity_name,asc`); `undefined`
   * is the newest first the backend answers by itself. It starts over whenever the table comes
   * back without its sorted header (the kit cannot draw a sort it was not given): another session,
   * other filters, another page size or the other view. Its source reads those directly, not the
   * query, which already holds the sort.
   */
  readonly sort = linkedSignal<unknown, string | undefined>({
    source: () => ({
      scope: this.scope(),
      filters: this.appliedFilters(),
      pageSize: this.pageSize(),
      view: this.view(),
    }),
    computation: () => undefined,
  });

  /**
   * Formats offered by the export menu: the Backoffice PDF report supports the same search text,
   * resource types, course, and sort order as CSV and JSON.
   */
  readonly exportFormats = computed<AuditExportFormat[]>(() => ['json', 'csv', 'pdf']);

  readonly auditResource = this.service.auditResource(() => this.query());

  /** What the records on screen belong to: the filters and the page size, not the order or window. */
  private readonly dataScope = computed<AuditDataScope | undefined>(
    () => {
      const query = this.query();
      return query
        ? { scope: this.scope(), filters: query.filters, pageSize: query.pageSize }
        : undefined;
    },
    {
      equal: (a, b) =>
        a?.scope === b?.scope && a?.filters === b?.filters && a?.pageSize === b?.pageSize,
    },
  );

  /**
   * The last page read for the query on screen. A failed refresh leaves the resource in error,
   * where it holds no value; this keeps the records already read so the failure can show inline
   * above them (UI-072: keep loaded records visible during a partial refresh failure). Other
   * filters (or another page size or session) drop it: the records of another filter never sit
   * under this one. A header sort or a page does not: the resource loses its value while the new
   * window loads, and showing nothing would rebuild the table and its sorted header. Consequence,
   * on purpose: when a sort or a page fails, the rows are the last ones read, under the failure
   * notice, while the header shows the order asked for.
   */
  private readonly lastRead = linkedSignal<
    AuditDataScope | undefined,
    { readonly page: AuditPage; readonly offset: number } | undefined
  >({
    source: this.dataScope,
    computation: () => undefined,
  });

  /**
   * The page to show. `value()` throws while a resource is in error, so it is only read once
   * `hasValue()` says so; after a failure the page of the last successful read stays.
   */
  private readonly loadedPage = computed<AuditPage | undefined>(() =>
    this.auditResource.hasValue() ? this.auditResource.value() : this.lastRead()?.page,
  );

  /** Whether the rows on screen are the held ones, not the page the resource holds now. */
  private readonly rowsAreHeld = computed(
    () => !this.auditResource.hasValue() && this.lastRead() !== undefined,
  );

  /**
   * The next page is being read while the last one stays on screen. A silent refresh keeps the
   * resource's value, so it is not this. Nor is a read that runs again after a failure: the error
   * stays until the read answers, and the background refresh would otherwise announce "Loading"
   * every few seconds while the person reads the error.
   */
  readonly showingHeldPage = computed(
    () => this.rowsAreHeld() && this.auditResource.isLoading() && !this.auditResource.error(),
  );

  /** Offset of the rows on screen: the held page was read at its own offset, not the asked one. */
  private readonly shownOffset = computed(() =>
    this.rowsAreHeld() ? (this.lastRead()?.offset ?? this.offset()) : this.offset(),
  );

  /** Loading: the filters are not known yet, or the first page is on its way. */
  readonly loading = computed(
    () =>
      this.appliedFilters() === null ||
      (this.auditResource.isLoading() && this.loadedPage() === undefined),
  );

  readonly entries = computed(() => this.loadedPage()?.items ?? []);
  /** Only an explicit backend fallback needs a notice; older backends omit the flag. */
  readonly sortUnavailable = computed(() => this.loadedPage()?.sortApplied === false);
  readonly total = computed(() => this.loadedPage()?.total ?? null);
  readonly nextOffset = computed(() => this.loadedPage()?.nextOffset ?? null);

  /** Full name of each account the page has read, by account id: the screen never shows the id. */
  readonly personNames = computed<ReadonlyMap<string, string>>(
    () =>
      new Map(
        [...this.userLookup.users()].map(([id, user]) => [
          id,
          `${user.firstNames} ${user.lastNames}`.trim(),
        ]),
      ),
  );

  constructor() {
    this.catalog.explainFailuresWhileOnDisplay(inject(DestroyRef));
    // No service pushes audit events: the page asks again by itself, keeping what is on screen.
    // Only the tab on screen asks: the other one stays mounted, hidden.
    refreshWhileVisible(
      () => this.refreshInBackground(),
      () => this.activeTab() === 'parameters',
    );
    // The actors (and account-id resources) of the page on screen are asked for by name.
    effect(() => this.userLookup.request(personIdsOf(this.entries())));
    // Remembers the page of every successful read, for the case where the next refresh fails.
    effect(() => {
      // Read the scope too: a scope change resets what is held, so what the resource holds for the
      // new scope is recorded again.
      this.dataScope();
      if (this.auditResource.hasValue()) {
        // The value belongs to the query it answered, so its offset is the one asked now.
        this.lastRead.set({
          page: this.auditResource.value(),
          offset: untracked(() => this.offset()),
        });
      }
    });
  }

  readonly failure = computed<AuditErrorView | null>(() => {
    const error: unknown = this.auditResource.error();
    this.i18n.lang();
    return error ? describeAuditError(error, this.i18n) : null;
  });

  /** `eventId` of the entry whose before/after comparison is open in the drawer (S3-15). */
  readonly openChangeId = signal<string | null>(null);

  /** Entry of the open comparison; null while none is open or its page is not on screen. */
  readonly openChange = computed(
    () => this.entries().find(entry => entry.eventId === this.openChangeId()) ?? null,
  );

  /**
   * Drawer title: the current name of what changed, else its key. An entry without either (one
   * that opens only for its trace) is titled by its event, so the drawer never opens untitled.
   */
  readonly openChangeTitle = computed(() => {
    this.i18n.lang();
    const entry = this.openChange();
    if (!entry) {
      return '';
    }
    const summaryLabel = meaningfulSummaryLabel(entry);
    if (summaryLabel !== '') {
      return summaryLabel;
    }
    if (entry.entityType === 'COURSE_COHORT') {
      const resolved = courseCohortDisplayName(entry, this.catalog.names());
      return resolved !== ''
        ? resolved
        : this.i18n.t('admin.backoffice.audit.diff.values.unnamedCourse');
    }
    const entityKey = entry.entityKey?.trim() ?? '';
    if (entityKey !== '') {
      return entityKey;
    }
    const labelKey = eventLabelKey(entry.eventType);
    return labelKey ? this.i18n.t(labelKey) : entry.eventType || MISSING_VALUE;
  });

  /**
   * The drawer subtitle names its area; event, key and time have labelled context rows.
   */
  readonly openChangeSubtitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('admin.backoffice.audit.tabs.parameters');
  });

  /** Event time, following the same regional settings as the rest of the detail. */
  readonly openChangeMoment = computed(() => {
    const entry = this.openChange();
    if (!entry) {
      return '';
    }
    return this.format.dateTime(entry.occurredAt) || MISSING_VALUE;
  });

  /**
   * Who made the open change, as the table names them: the platform itself, else the person's
   * name (never the account id). Empty when the entry records no actor, so the drawer words its
   * sentence without one instead of naming "—".
   */
  readonly openChangeActor = computed(() => {
    this.i18n.lang();
    const entry = this.openChange();
    if (!entry) {
      return '';
    }
    return auditActorDisplay(entry, {
      names: this.personNames(),
      naming: {
        unnamed: this.i18n.t('admin.backoffice.audit.table.unnamedPerson'),
        resolving: this.userLookup.pending(),
      },
      translate: key => this.i18n.t(key),
      empty: '',
    });
  });

  showChange(eventId: string): void {
    this.openChangeId.set(eventId);
  }

  closeChange(): void {
    this.openChangeId.set(null);
  }

  /** Zero-based page of the library paginator, derived from the offset on screen. */
  readonly pageIndex = computed(() => Math.floor(this.shownOffset() / this.pageSize()));

  /**
   * Page the paginator marks. While a page is on its way it marks the one asked for; once the read
   * fails, the rows on screen are the held ones, so it marks those again.
   */
  readonly paginatorPage = computed(() =>
    this.failure() === null ? Math.floor(this.offset() / this.pageSize()) : this.pageIndex(),
  );

  /**
   * Records the paginator counts. Without a backend total it knows only what was read so far,
   * plus one more page while the backend still reports a `nextOffset`.
   */
  readonly pagerTotal = computed(() => {
    const total = this.total();
    if (total !== null) {
      return total;
    }
    const seen = this.shownOffset() + this.entries().length;
    return this.nextOffset() === null ? seen : seen + this.pageSize();
  });

  readonly rangeLabel = computed(() => {
    const count = this.entries().length;
    if (count === 0) {
      return '';
    }
    const first = this.shownOffset() + 1;
    const last = this.shownOffset() + count;
    const total = this.total();
    this.i18n.lang();
    if (total === 1) {
      return this.i18n.t('admin.backoffice.audit.table.rangeSingle');
    }
    return total === null
      ? this.i18n.t('admin.backoffice.audit.table.rangeOpen', { from: first, to: last })
      : this.i18n.t('admin.backoffice.audit.table.range', { from: first, to: last, total });
  });

  /** True while the history is being read for an export (FX-02). */
  readonly exporting = signal(false);
  /** Whether the last export was cut short by the cap. */
  private readonly exportTruncated = signal(false);
  /** The error the last export failed with, if it did; the words are made when they are read. */
  private readonly exportError = signal<{ error: unknown; pdf: boolean } | null>(null);
  /** Notice of the last export, e.g. that the cap cut it short, in the active language. */
  readonly exportNotice = computed<string | null>(() => {
    this.i18n.lang();
    return this.exportTruncated()
      ? this.i18n.t('admin.backoffice.audit.export.truncated', { max: MAX_EXPORT_ROWS })
      : null;
  });
  /** Why the last export failed, if it did, in the active language. */
  readonly exportFailure = computed<AuditErrorView | null>(() => {
    this.i18n.lang();
    const failed = this.exportError();
    if (!failed) return null;
    return failed.pdf
      ? this.describePdfError(failed.error)
      : describeAuditError(failed.error, this.i18n);
  });

  /** Nothing to export while the page loads, after a failure or without records. */
  readonly exportDisabled = computed(
    () => this.loading() || this.failure() !== null || this.entries().length === 0,
  );

  /**
   * A new search always starts from the first page and drops the notices of
   * the last export, which no longer describe what is on screen.
   */
  applyFilters(filters: AuditFilters): void {
    this.exportTruncated.set(false);
    this.exportError.set(null);
    this.closeChange();
    this.appliedFilters.set(filters);
    this.offset.set(0);
  }

  /**
   * Jumps to a page of the paginator: the backend pages by offset, one page size per step.
   * The open comparison is forgotten, so coming back to its page does not open it again.
   */
  goToPage(index: number): void {
    this.closeChange();
    this.offset.set(Math.max(0, index) * this.pageSize());
  }

  /** Orders the whole history on the server by a column and goes back to the first page. */
  setSort(sort: string): void {
    // No early return for the same value: a header rebuilt without its arrow emits its first click
    // as ascending, which may be the order already held, and it must still start from page one.
    this.closeChange();
    this.sort.set(sort);
    this.offset.set(0);
  }

  /** Changes the rows per page and goes back to the first page: the old offset has no meaning. */
  setPageSize(size: number): void {
    if (parsePageSize(size, 0) === 0 || size === this.pageSize()) {
      return;
    }
    this.closeChange();
    this.pageSize.set(size);
    this.offset.set(0);
  }

  /** Asks for the page on screen again, unless the filters are not known or it is on its way. */
  private refreshInBackground(): void {
    if (this.query() !== undefined && !this.auditResource.isLoading()) {
      this.auditResource.reload();
    }
  }

  /**
   * "Reintentar" of the error state. With no records the table was replaced, so it comes back
   * without its sorted header: the order starts over and the new query is the retry.
   */
  retry(): void {
    if (this.entries().length === 0 && this.sort() !== undefined) {
      this.sort.set(undefined);
      return;
    }
    this.auditResource.reload();
  }

  /**
   * Downloads every record that matches the applied filters, not only the
   * page on screen, as JSON (the records as the front reads them: camelCase
   * field names, with `payload`, `oldValue` and `newValue` keeping their keys
   * as stored) or CSV ({@link AUDIT_CSV_COLUMNS}: who, what, the full trace,
   * Antes, Después and the payload, with the hour in the SYS-02 zone).
   */
  exportHistory(format: AuditExportFormat): void {
    if (this.exporting() || this.exportDisabled()) {
      return;
    }
    this.exporting.set(true);
    this.exportTruncated.set(false);
    this.exportError.set(null);
    if (format === 'pdf') {
      this.exportPdf();
      return;
    }
    this.service
      .fetchForExport(this.appliedFilters() ?? EMPTY_AUDIT_FILTERS, this.sort())
      .pipe(
        // The CSV names every actor of the export, not only the ones of the page on screen.
        switchMap(result => (format === 'csv' ? this.withNames(result) : of(result))),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => {
          this.saveExport(result, format);
          this.exportTruncated.set(result.truncated);
          this.exporting.set(false);
        },
        error: (error: unknown) => {
          this.exportError.set({ error, pdf: false });
          this.exporting.set(false);
        },
      });
  }

  /**
   * The PDF is generated by the Backoffice (#11866): it asks for the PARAMETERS_AUDIT export with
   * the filters applied on screen, follows the job until it ends and saves the file. The backend
   * reads every record that matches, so the PDF has no {@link MAX_EXPORT_ROWS} cap.
   */
  private exportPdf(): void {
    const filters = toExportFilters(this.appliedFilters() ?? EMPTY_AUDIT_FILTERS, this.sort());
    this.reportExports
      .request({ exportType: 'PARAMETERS_AUDIT', format: 'PDF', filters })
      .pipe(
        switchMap(job => this.reportExports.track(job.jobId).pipe(last())),
        switchMap(job =>
          job.status === 'COMPLETED'
            ? this.reportExports.download(job.jobId)
            : throwError(() => new AuditPdfJobError(job)),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: blob => {
          this.exportService.saveBlob(blob, `${auditExportFileName()}.pdf`);
          this.exporting.set(false);
        },
        error: (error: unknown) => {
          this.exportError.set({ error, pdf: true });
          this.exporting.set(false);
        },
      });
  }

  /** What went wrong with the PDF: the job, its follow-up, or the request, as the others say it. */
  private describePdfError(error: unknown): AuditErrorView {
    if (error instanceof AuditPdfJobError) {
      return {
        message: this.i18n.t('admin.backoffice.audit.export.pdfFailed'),
        retryable: false,
      };
    }
    if (error instanceof ExportFollowTimeoutError) {
      return {
        message: this.i18n.t('admin.backoffice.audit.export.pdfTimeout'),
        retryable: false,
      };
    }
    return describeAuditError(error, this.i18n);
  }

  /**
   * Asks for the names of the accounts the export mentions and waits until each one is answered
   * (named, unknown or failed), so the CSV does not call "unnamed" an actor whose name was simply
   * not read yet. After {@link EXPORT_NAMES_TIMEOUT_MS} it goes on with the names it has.
   */
  private withNames(result: AuditExport): Observable<AuditExport> {
    const ids = personIdsOf(result.entries);
    this.userLookup.request(ids);
    const answered = computed(() =>
      ids.every(
        id =>
          this.userLookup.users().has(id) ||
          this.userLookup.unknown().has(id) ||
          this.userLookup.failed().has(id),
      ),
    );
    if (answered()) {
      return of(result);
    }
    return toObservable(answered, { injector: this.injector }).pipe(
      filter(Boolean),
      take(1),
      timeout({ first: EXPORT_NAMES_TIMEOUT_MS, with: () => of(true) }),
      map(() => result),
    );
  }

  private saveExport(result: AuditExport, format: AuditExportFormat): void {
    const fileName = auditExportFileName();
    if (format === 'json') {
      this.exportService.exportToJson(result.entries, fileName);
      return;
    }
    const naming = {
      names: this.personNames(),
      unnamed: this.i18n.t('admin.backoffice.audit.table.unnamedPerson'),
      noAuthor: this.i18n.t(NO_AUTHOR_LABEL_KEY),
    };
    const { timeZone } = this.systemSettings.settings();
    const rows = result.entries.map(entry =>
      toAuditExportRow(entry, this.locale, naming, timeZone, this.i18n),
    );
    this.exportService.exportToCsv(
      rows,
      fileName,
      AUDIT_CSV_COLUMNS.map(column => ({ ...column, header: this.i18n.t(column.header) })),
    );
  }
}
