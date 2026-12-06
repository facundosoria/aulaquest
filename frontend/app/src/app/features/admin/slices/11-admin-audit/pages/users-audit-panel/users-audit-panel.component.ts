import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  DestroyRef,
  Injector,
  inject,
  linkedSignal,
  input,
  ResourceRef,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import {
  Observable,
  catchError,
  filter,
  map,
  of,
  switchMap,
  take,
  throwError,
  timeout,
  timer,
} from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCombobox,
  GenericComboboxOption,
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericSelectOption,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { parsePageSize, persistedPageSize } from '../../../../../../core/pagination';
import { MultiSelectDropdownComponent } from '../../../../../../shared/ui/multi-select-dropdown/multi-select-dropdown.component';
import type { MultiSelectOption } from '../../../../../../shared/ui/multi-select-dropdown/multi-select-dropdown.models';
import { createLinkedDateRange, todayIsoDate } from '../../../../utils/date-range.util';
import { RegionalFormatService } from '../../../../../../core/format';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CsvColumn, ExportService } from '../../../../../../core/services/export.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import {
  AUDIT_PAGE_SIZE_OPTIONS,
  AuditExportFormat,
  MAX_EXPORT_ROWS,
} from '../../data-access/admin-audit.models';
import { MISSING_VALUE } from '../../data-access/audit-entry.view';
import { AdminAuditExportComponent } from '../../ui/admin-audit-export/admin-audit-export.component';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import {
  AuditErrorView,
  describeAuditError,
  describeUsersAuditError,
} from '../../data-access/audit-error';
import { backofficeErrorStatus } from '../../../08-resilience-error-api';
import {
  AuditPerson,
  ORGANIZATION_AUDIT_KINDS,
  UserAuditEntry,
  UserAuditPage,
  USERS_AUDIT_PAGE_SIZE,
  UserAuditQuery,
  UsersAuditPdfRequest,
} from '../../data-access/users-audit.models';
import {
  UserAuditExportRow,
  toUserAuditExportRow,
  toUserAuditRowTexts,
  userAuditActionLabel,
  userAuditActorLabel,
  userAuditKindLabel,
  userAuditSubjectLabel,
} from '../../data-access/users-audit.labels';
import { refreshWhileVisible } from '../../data-access/audit-live-refresh';
import { UsersAuditService } from '../../data-access/users-audit.service';
import { userAuditPersonIds } from '../../data-access/users-audit.view';
import {
  DEFAULT_PERIOD,
  PERIOD_OPTIONS,
  calculatePeriodBounds,
  customRangeError,
  customRangeErrorParams,
  defaultCustomRange,
} from '../../ui/admin-audit-filters/admin-audit-filters.component';
import {
  PreviousStateStatus,
  UsersAuditDrawerComponent,
} from '../../ui/users-audit-drawer/users-audit-drawer.component';
import { UsersAuditTableComponent } from '../../ui/users-audit-table/users-audit-table.component';

/** How long a CSV export waits for the names of its accounts before going on with the ones it has. */
const EXPORT_NAMES_TIMEOUT_MS = 10_000;

/** How long the people search waits after the last key before it asks. */
export const PEOPLE_SEARCH_DEBOUNCE_MS = 300;

/** Fewest characters the people search asks for: one letter matches half the directory. */
const PEOPLE_SEARCH_MIN_CHARS = 2;

export const USERS_AUDIT_VIEW_KEY = 'tpi.adminAudit.users.viewMode';

/** Longest period and filters text the Backoffice accepts for the PDF (UsersAuditPdfRequestDto). */
const PDF_COVER_TEXT_MAX = 500;

/** Longest text of one cell the Backoffice accepts for the PDF (UsersAuditPdfRowDto). */
const PDF_CELL_TEXT_MAX = 500;

/** A text within a length, ending in "…" when it had to be cut. */
function shortened(text: string, max: number): string {
  return text.length <= max ? text : `${text.slice(0, Math.max(0, max - 1)).trimEnd()}…`;
}

/**
 * Users and access tab of the audit screen: the history users-service keeps of accounts, the
 * whitelist, access requests, staff invitations, service clients, Git links and settings
 * (`GET /api/users/admin/audit`). users-service orders, filters and counts the whole log, so the
 * tab pages on the server. The page that hosts it provides the name lookup, so both tabs share the
 * names already read.
 */
@Component({
  selector: 'app-users-audit-panel',
  standalone: true,
  imports: [
    AdminAuditExportComponent,
    AnnouncePaginationDirective,
    ErrorStateComponent,
    GenericButton,
    GenericCallout,
    GenericCombobox,
    GenericInput,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericViewToggle,
    MultiSelectDropdownComponent,
    TPipe,
    UsersAuditDrawerComponent,
    UsersAuditTableComponent,
  ],
  templateUrl: './users-audit-panel.component.html',
  styleUrl: './users-audit-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UsersAuditPanelComponent {
  private readonly service = inject(UsersAuditService);
  private readonly i18n = inject(I18nPort);
  protected readonly userLookup = inject(UserLookupService);
  private readonly exportService = inject(ExportService);
  private readonly format = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly systemSettings = inject(SystemSettingsService, { optional: true });

  readonly reportLimits = computed(
    () => this.systemSettings?.settings().reportLimits ?? DEFAULT_SYSTEM_SETTINGS.reportLimits,
  );

  private readonly defaultCustomRangeSignal = computed(() =>
    defaultCustomRange(new Date(), this.reportLimits().defaultDays),
  );

  private readonly customRange = createLinkedDateRange(this.defaultCustomRangeSignal, {
    from: '',
    to: '',
  });

  /**
   * Whether the tab is the one on screen. The page keeps this panel mounted while another tab is
   * shown, so the ten-second refresh asks only while it is active.
   */
  readonly active = input(true);

  /**
   * Changes whenever the session becomes another account or organization. users-service reads the
   * history of the session's organization, so the rows, the page and the people chosen of the
   * previous one must not stay on screen: everything keyed on it starts over.
   */
  private readonly scope = computed(() => this.tokenStore.scopeRevision());

  /** JSON and CSV are made in the browser; the PDF is printed by the Backoffice from the same rows. */
  readonly exportFormats: AuditExportFormat[] = ['json', 'csv', 'pdf'];
  /** True while the history is being read for an export. */
  readonly exporting = signal(false);
  private readonly exportTruncated = signal(false);
  /** The last export was cut and had a search: it searched only the rows it read. */
  private readonly exportSearchedCut = signal(false);
  private readonly exportError = signal<unknown>(null);

  /** Whether the page shows as a table or as cards. */
  readonly view = signal<ViewMode>(readPersistedViewMode(USERS_AUDIT_VIEW_KEY, 'list'));

  protected setView(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(USERS_AUDIT_VIEW_KEY, mode);
  }

  /**
   * Rows per page the ADMIN picked, remembered across reloads; users-service pages by number, so
   * changing it starts over.
   */
  readonly pageSize = persistedPageSize(USERS_AUDIT_PAGE_SIZE, 'admin.audit.users');
  readonly pageSizeOptions = AUDIT_PAGE_SIZE_OPTIONS;
  /** Modules chosen; none means every module. */
  readonly kinds = signal<string[]>([]);
  readonly period = signal(DEFAULT_PERIOD);
  /** Period the filter falls back to if its dropdown reports no choice. */
  protected readonly defaultPeriod = DEFAULT_PERIOD;
  /** Days of the custom range (`yyyy-MM-dd`, local), used only when the period is `custom`. */
  readonly customFrom = this.customRange.from;
  readonly customTo = this.customRange.to;
  readonly page = linkedSignal({ source: this.scope, computation: () => 0 });

  /** Account id of the responsible person chosen, or '' for anyone. */
  readonly actorId = linkedSignal({ source: this.scope, computation: () => '' });
  /** Account id whose own changes are chosen, or '' for any. */
  readonly accountId = linkedSignal({ source: this.scope, computation: () => '' });

  // users-service has no text search over its audit: the ADMIN finds an active account by name,
  // email or file number in the directory, and the history is filtered by its id on the server.
  // TODO(ui-kit): GenericCombobox has no output for the typed text; its public `query` is read.
  private readonly actorPicker = viewChild('actorPicker', { read: GenericCombobox });
  private readonly accountPicker = viewChild('accountPicker', { read: GenericCombobox });
  private readonly actorSearch = this.peopleSearch(() => this.actorPicker());
  private readonly accountSearch = this.peopleSearch(() => this.accountPicker());
  /**
   * The first accounts of the directory, asked once for both pickers: until a text is typed they
   * list these, so the ADMIN picks a name instead of guessing one.
   */
  private readonly directory = rxResource({
    stream: () => this.service.searchPeople(''),
  });
  /** The people chosen, kept so their names stay on screen after a new search. */
  private readonly actorPerson = linkedSignal<number, AuditPerson | null>({
    source: this.scope,
    computation: () => null,
  });
  private readonly accountPerson = linkedSignal<number, AuditPerson | null>({
    source: this.scope,
    computation: () => null,
  });

  readonly actorOptions = computed(() =>
    this.personOptions(
      this.actorSearch.value() ?? this.directory.value() ?? [],
      this.actorPerson(),
    ),
  );
  readonly accountOptions = computed(() =>
    this.personOptions(
      this.accountSearch.value() ?? this.directory.value() ?? [],
      this.accountPerson(),
    ),
  );

  readonly kindOptions = computed<MultiSelectOption[]>(() => {
    this.i18n.lang();
    return ORGANIZATION_AUDIT_KINDS.map(kind => ({
      value: kind,
      label: userAuditKindLabel(this.i18n, kind),
    }));
  });

  readonly periodOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return PERIOD_OPTIONS.map(option => ({
      value: option.value,
      label: this.i18n.t(option.labelKey),
    }));
  });

  /** i18n key of what is wrong with the custom range, or '' (the same rules as the other tab). */
  readonly rangeError = computed(() =>
    this.period() === 'custom'
      ? customRangeError(this.customFrom(), this.customTo(), todayIsoDate(), this.reportLimits())
      : '',
  );

  /** Interpolation parameters for `rangeError`, passing only the relevant bound. */
  readonly rangeErrorParams = computed(() =>
    customRangeErrorParams(this.rangeError(), this.reportLimits()),
  );

  /** Data identity excludes the page and order, so those loads keep the sorted header mounted. */
  private readonly dataScope = computed(() => ({
    scope: this.scope(),
    kinds: this.kinds(),
    period: this.period(),
    from: this.customFrom(),
    to: this.customTo(),
    actor: this.actorId(),
    account: this.accountId(),
    pageSize: this.pageSize(),
  }));

  /** Unspecified means newest first; reset when a view or filter rebuilds the header. */
  readonly sort = linkedSignal<unknown, string | undefined>({
    source: () => ({ data: this.dataScope(), view: this.view(), search: this.search() }),
    computation: () => undefined,
  });

  /** The request of the tab; none while the custom range is invalid, so nothing wrong is asked. */
  readonly query = computed<UserAuditQuery | undefined>(() => {
    if (this.rangeError() !== '') {
      return undefined;
    }
    // Another session asks again even with the same filters: the history is of its organization.
    this.scope();
    const { from, to } = calculatePeriodBounds(this.period(), this.customFrom(), this.customTo());
    return {
      kinds: this.kinds(),
      from,
      to,
      page: this.page(),
      pageSize: this.pageSize(),
      actor: this.actorId(),
      account: this.accountId(),
      sort: this.sort(),
    };
  });

  readonly auditResource = this.service.usersAuditResource(() => this.query());

  /**
   * The last page read for the query on screen. A failed refresh leaves the resource in error,
   * where it holds no value; this keeps the rows already read so the failure can show inline above
   * them. New filters drop it; a page or sort keeps it so the header retains its direction.
   */
  private readonly lastPage = linkedSignal<unknown, UserAuditPage | undefined>({
    source: this.dataScope,
    computation: () => undefined,
  });

  /**
   * The page to show. `value()` throws while a resource is in error, so it is only read once
   * `hasValue()` says so; after a failure the page of the last successful read stays.
   */
  private readonly loadedPage = computed<UserAuditPage | undefined>(() =>
    this.auditResource.hasValue() ? this.auditResource.value() : this.lastPage(),
  );

  /** Only the first load shows the skeleton: a refresh keeps the table on screen. */
  readonly loading = computed(
    () => this.auditResource.isLoading() && this.loadedPage() === undefined,
  );
  readonly entries = computed(() => this.loadedPage()?.items ?? []);
  readonly total = computed(() => this.loadedPage()?.total ?? 0);

  /**
   * Text typed in the search box. users-service has no text search over its audit, so it narrows
   * the rows of the page on screen only (by who, what, module, record, date and time); a new
   * session starts without it.
   */
  readonly search = linkedSignal({ source: this.scope, computation: () => '' });

  /** The rows of the page whose texts (as the table shows them) contain the search. */
  readonly visibleEntries = computed<UserAuditEntry[]>(() => {
    this.i18n.lang();
    const naming = { names: this.names(), resolving: this.userLookup.pending() };
    return this.matchingSearch(this.entries(), this.search(), naming);
  });

  /**
   * The entries whose texts, as the table shows them, contain the search. The page and the export
   * use the same rule, so a downloaded file never holds rows the screen would hide.
   */
  private matchingSearch(
    entries: UserAuditEntry[],
    search: string,
    naming: { names: ReadonlyMap<string, string>; resolving: boolean },
  ): UserAuditEntry[] {
    const wanted = search.trim().toLocaleLowerCase();
    if (wanted === '') {
      return entries;
    }
    return entries.filter(entry =>
      [
        userAuditActorLabel(this.i18n, entry, naming),
        userAuditActionLabel(this.i18n, entry),
        userAuditKindLabel(this.i18n, entry.entityType),
        userAuditSubjectLabel(this.i18n, entry),
        // The date and time as the table shows them, so "14:05" or "31/10" find their rows.
        this.format.dateTime(entry.changedAt),
      ].some(text => text.toLocaleLowerCase().includes(wanted)),
    );
  }

  readonly failure = computed<AuditErrorView | null>(() => {
    const error: unknown = this.auditResource.error();
    this.i18n.lang();
    return error ? describeUsersAuditError(error, this.i18n) : null;
  });

  /** Full name of each account read so far, by account id. */
  readonly names = computed<ReadonlyMap<string, string>>(
    () =>
      new Map(
        [...this.userLookup.users()].map(([id, user]) => [
          id,
          `${user.firstNames} ${user.lastNames}`.trim(),
        ]),
      ),
  );

  constructor() {
    // No service pushes audit events: the tab asks again by itself, keeping what is on screen.
    refreshWhileVisible(
      () => {
        if (!this.auditResource.isLoading()) {
          this.auditResource.reload();
        }
      },
      () => this.active(),
    );
    // The actors and the people inside the snapshots of the page on screen are asked by name.
    effect(() => this.userLookup.request(userAuditPersonIds(this.entries())));
    // Remembers the page of every successful read, for the case where the next refresh fails.
    effect(() => {
      if (this.auditResource.hasValue()) {
        this.lastPage.set(this.auditResource.value());
      }
    });
  }

  readonly rangeLabel = computed(() => {
    const count = this.entries().length;
    if (count === 0) {
      return '';
    }
    const first = this.page() * this.pageSize() + 1;
    this.i18n.lang();
    if (this.total() === 1) {
      return this.i18n.t('admin.backoffice.audit.table.rangeSingle');
    }
    return this.i18n.t('admin.backoffice.audit.users.table.range', {
      from: first,
      to: first + count - 1,
      total: this.total(),
    });
  });

  /** `rowId` of the entry whose detail is open. */
  readonly openRowId = signal<string | null>(null);
  readonly openEntry = computed(
    () => this.entries().find(entry => entry.rowId === this.openRowId()) ?? null,
    // A refresh brings new objects for the same rows: the open detail does not read its previous
    // state again.
    { equal: (a, b) => a?.rowId === b?.rowId },
  );

  /** The record's state right before the open entry, read only when a detail is open. */
  readonly previousResource = rxResource({
    params: () => this.openEntry() ?? undefined,
    stream: ({ params }) => this.service.previousState(params),
  });

  readonly previousStatus = computed<PreviousStateStatus>(() => {
    if (this.openEntry() === null) {
      return 'idle';
    }
    if (this.previousResource.isLoading()) {
      return 'loading';
    }
    return this.previousResource.error() ? 'failed' : 'loaded';
  });

  readonly previous = computed(() =>
    this.previousResource.error() ? null : (this.previousResource.value() ?? null),
  );

  readonly openActor = computed(() => {
    this.i18n.lang();
    const entry = this.openEntry();
    if (!entry || (!entry.actorUser && !entry.actorService)) {
      return '';
    }
    return userAuditActorLabel(this.i18n, entry, {
      names: this.names(),
      resolving: this.userLookup.pending(),
    });
  });

  /** Requests whole-history ordering and starts on the first page, closing any open detail. */
  setSort(sort: string): void {
    this.sort.set(sort);
    this.restart();
  }

  /** A new filter starts from the first page and closes the open detail. */
  setKinds(kinds: string[]): void {
    this.kinds.set(kinds);
    this.restart();
  }

  /**
   * A preset drops the days of the custom range, so they are never sent by mistake. The custom
   * range opens with the configured SYS-05 default reporting period, like the other tab, so its
   * fields start filled in and valid.
   */
  setPeriod(period: string): void {
    this.period.set(period);
    if (period !== 'custom') {
      this.customRange.clear();
    } else if (!this.customFrom() && !this.customTo()) {
      this.customRange.reset();
    } else {
      const range = this.defaultCustomRangeSignal();
      this.customFrom.update(from => from || range.from);
      this.customTo.update(to => to || range.to);
    }
    this.restart();
  }

  /** Filters by who wrote the states; '' for anyone. */
  setActor(id: string): void {
    this.actorPerson.set(this.findPerson(this.actorSearch.value() ?? this.directory.value(), id));
    this.actorId.set(id);
    this.restart();
  }

  /** Filters by the account whose own changes are wanted; '' for any. */
  setAccount(id: string): void {
    this.accountPerson.set(
      this.findPerson(this.accountSearch.value() ?? this.directory.value(), id),
    );
    this.accountId.set(id);
    this.restart();
  }

  /** Nothing to export while the first page loads, after a failure or without entries. */
  readonly exportDisabled = computed(
    () => this.loading() || this.failure() !== null || this.entries().length === 0,
  );

  /** Notice that the cap cut the last export short, in the active language. */
  readonly exportNotice = computed<string | null>(() => {
    this.i18n.lang();
    if (!this.exportTruncated()) {
      return null;
    }
    // users-service has no text search: the search runs over the rows the export read.
    return this.exportSearchedCut()
      ? this.i18n.t('admin.backoffice.audit.users.export.searchTruncated', { max: MAX_EXPORT_ROWS })
      : this.i18n.t('admin.backoffice.audit.export.truncated', { max: MAX_EXPORT_ROWS });
  });

  /** Why the last export failed, if it did. */
  readonly exportFailure = computed<AuditErrorView | null>(() => {
    this.i18n.lang();
    const error = this.exportError();
    if (error === null) {
      return null;
    }
    return error instanceof UsersAuditPdfFailure
      ? this.describePdfFailure(error.cause)
      : describeUsersAuditError(error, this.i18n);
  });

  /**
   * Why the PDF could not be printed. The Backoffice prints it, not users-service, so its failures
   * are worded as the Backoffice's, and a 404 (the endpoint is not deployed) says the PDF is not
   * available instead of reading as an empty history.
   */
  private describePdfFailure(cause: unknown): AuditErrorView {
    if (backofficeErrorStatus(cause) === 404) {
      return {
        message: this.i18n.t('admin.backoffice.audit.users.export.pdfUnavailable'),
        retryable: false,
      };
    }
    return describeAuditError(cause, this.i18n);
  }

  /**
   * Downloads every entry that matches the filters on screen (up to {@link MAX_EXPORT_ROWS}), not
   * only the page, as JSON, CSV or PDF. All hold the rows of the table (its texts, every person
   * named, no ids): the raw entries carry snapshots and traces that the screen never shows. The PDF
   * is printed by the Backoffice from those same rows, with the cover of its other reports.
   */
  exportHistory(format: AuditExportFormat): void {
    const query = this.query();
    if (this.exporting() || this.exportDisabled() || query === undefined) {
      return;
    }
    // The filters stay editable while the export reads: what it prints is fixed now, so the rows
    // and the cover of the PDF always come from the same choice.
    const scope = this.exportScope();
    this.exporting.set(true);
    this.exportTruncated.set(false);
    this.exportSearchedCut.set(false);
    this.exportError.set(null);
    this.service
      .fetchForExport(query)
      .pipe(
        // Every file names every actor of the export, not only the ones of the page on screen.
        switchMap(result => this.withNames(result)),
        map(result => ({
          ...result,
          entries: this.matchingSearch(result.entries, scope.search, {
            names: this.names(),
            resolving: false,
          }),
        })),
        switchMap(result =>
          format === 'pdf'
            ? this.service.exportPdf(this.pdfRequest(result.entries, scope, result.truncated)).pipe(
                catchError((error: unknown) => throwError(() => new UsersAuditPdfFailure(error))),
                map(pdf => ({ kind: 'pdf' as const, pdf, truncated: result.truncated })),
              )
            : of({ kind: 'file' as const, entries: result.entries, truncated: result.truncated }),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => {
          if (result.kind === 'pdf') {
            this.exportService.saveBlob(result.pdf, `${this.fileName()}.pdf`);
          } else {
            this.save(result.entries, format);
          }
          this.exportTruncated.set(result.truncated);
          this.exportSearchedCut.set(result.truncated && scope.search.trim() !== '');
          this.exporting.set(false);
        },
        error: (error: unknown) => {
          this.exportError.set(error);
          this.exporting.set(false);
        },
      });
  }

  goToPage(index: number): void {
    this.openRowId.set(null);
    this.page.set(Math.max(0, index));
  }

  /** Changes the rows per page and goes back to the first page: the old page number has no meaning. */
  setPageSize(size: number): void {
    if (parsePageSize(size, 0) === 0 || size === this.pageSize()) {
      return;
    }
    this.openRowId.set(null);
    this.pageSize.set(size);
    this.page.set(0);
  }

  showDetail(rowId: string): void {
    this.openRowId.set(rowId);
  }

  closeDetail(): void {
    this.openRowId.set(null);
  }

  retry(): void {
    this.auditResource.reload();
  }

  /** Asks for the names the export mentions and waits for them, up to a limit. */
  private withNames<T extends { entries: UserAuditEntry[] }>(result: T): Observable<T> {
    const ids = userAuditPersonIds(result.entries);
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

  /**
   * Name of a downloaded file, without its extension: the history, the day and the time, so two
   * exports of the same day do not overwrite each other.
   */
  private fileName(): string {
    const now = new Date();
    const pad = (part: number): string => String(part).padStart(2, '0');
    const day = [now.getFullYear(), now.getMonth() + 1, now.getDate()].map(pad).join('-');
    return `auditoria-usuarios-accesos-${day}-${pad(now.getHours())}${pad(now.getMinutes())}`;
  }

  /** The choice an export prints, read once when it starts. */
  private exportScope(): UsersAuditExportScope {
    return {
      period: this.period(),
      customFrom: this.customFrom(),
      customTo: this.customTo(),
      kinds: [...this.kinds()],
      actorId: this.actorId(),
      accountId: this.accountId(),
      search: this.search(),
    };
  }

  /**
   * What the Backoffice prints: the rows as the table words them (no spreadsheet escaping), the
   * period as its select says it, and the filters chosen, by their names.
   */
  private pdfRequest(
    entries: UserAuditEntry[],
    scope: UsersAuditExportScope,
    truncated: boolean,
  ): UsersAuditPdfRequest {
    const naming = { names: this.names(), resolving: false };
    // A cut export says so on its cover too, not only on the screen that made it; with a search,
    // that the search ran over the rows it read.
    const cutKey = scope.search.trim() !== '' ? 'searchTruncated' : 'pdfTruncated';
    const cut = truncated
      ? this.i18n.t(`admin.backoffice.audit.users.export.${cutKey}`, { max: MAX_EXPORT_ROWS })
      : '';
    // The Backoffice accepts at most PDF_COVER_TEXT_MAX characters each: the cover keeps the notice
    // of the cut whole and shortens the list of filters. The rows were chosen with the full search.
    const room = cut === '' ? PDF_COVER_TEXT_MAX : PDF_COVER_TEXT_MAX - cut.length - 2;
    const filters = shortened(this.filtersText(scope), room);
    return {
      language: this.i18n.lang(),
      period: shortened(this.periodText(scope), PDF_COVER_TEXT_MAX),
      filters: [filters, cut].filter(part => part !== '').join('. '),
      rows: entries.map(entry => {
        const texts = toUserAuditRowTexts(
          this.i18n,
          entry,
          naming,
          this.format.dateTime(entry.changedAt) || MISSING_VALUE,
        );
        // Each cell within what the Backoffice accepts: one long list of changed fields must not
        // refuse the whole PDF. Only the PDF is shortened; the CSV and the JSON keep every text.
        return {
          changedAt: shortened(texts.changedAt, PDF_CELL_TEXT_MAX),
          actor: shortened(texts.actor, PDF_CELL_TEXT_MAX),
          action: shortened(texts.action, PDF_CELL_TEXT_MAX),
          kind: shortened(texts.kind, PDF_CELL_TEXT_MAX),
          subject: shortened(texts.subject, PDF_CELL_TEXT_MAX),
          changes: shortened(texts.changes, PDF_CELL_TEXT_MAX),
        };
      }),
    };
  }

  // The period as its select says it, or the two moments of a custom range, as the table writes
  // dates; an open side is "…".
  private periodText(scope: UsersAuditExportScope): string {
    if (scope.period === 'custom') {
      const side = (value: string): string => (value ? this.format.dateTime(value) || value : '…');
      return `${side(scope.customFrom)} – ${side(scope.customTo)}`;
    }
    return this.periodOptions().find(option => option.value === scope.period)?.label ?? '';
  }

  // The filters chosen, by their names: modules, responsible, account and search. A person who is
  // no longer among the options is still named, from the names read, never dropped.
  private filtersText(scope: UsersAuditExportScope): string {
    const label = (options: { value: string; label: string }[], value: string): string =>
      value === ''
        ? ''
        : (options.find(option => option.value === value)?.label ?? this.names().get(value) ?? '');
    const parts = [
      ...scope.kinds.map(kind => userAuditKindLabel(this.i18n, kind)),
      label(this.actorOptions(), scope.actorId),
      label(this.accountOptions(), scope.accountId),
      scope.search.trim(),
    ];
    return parts.filter(part => part !== '').join(', ');
  }

  private save(entries: UserAuditEntry[], format: AuditExportFormat): void {
    const fileName = this.fileName();
    const naming = { names: this.names(), resolving: false };
    const rows = entries.map(entry =>
      toUserAuditExportRow(
        this.i18n,
        entry,
        naming,
        this.format.dateTime(entry.changedAt) || MISSING_VALUE,
      ),
    );
    if (format === 'json') {
      this.exportService.exportToJson(rows, fileName);
      return;
    }
    const header = (key: string): string => this.i18n.t(`admin.backoffice.audit.users.${key}`);
    const columns: CsvColumn<UserAuditExportRow>[] = [
      { key: 'changedAt', header: header('table.columns.changedAt') },
      { key: 'actor', header: header('table.columns.actor') },
      { key: 'action', header: header('table.columns.action') },
      { key: 'kind', header: header('table.columns.kind') },
      { key: 'subject', header: header('table.columns.subject') },
      { key: 'changes', header: header('export.changes') },
    ];
    this.exportService.exportToCsv(rows, fileName, columns);
  }

  private restart(): void {
    this.openRowId.set(null);
    this.page.set(0);
  }

  /** Searches the directory with what is typed in a picker, once the typing stops. */
  private peopleSearch(
    picker: () => GenericCombobox | undefined,
  ): ResourceRef<AuditPerson[] | undefined> {
    return rxResource({
      // Only a text long enough asks: before it, the picker lists the shared directory.
      params: () => {
        const text = picker()?.query().trim() ?? '';
        return text.length >= PEOPLE_SEARCH_MIN_CHARS ? text : undefined;
      },
      // A newer text cancels the wait, so only the last one is asked for.
      stream: ({ params }) =>
        timer(PEOPLE_SEARCH_DEBOUNCE_MS).pipe(switchMap(() => this.service.searchPeople(params))),
    });
  }

  /** "Anyone" first, then the person already chosen, then the matches of the last search. */
  private personOptions(found: AuditPerson[], chosen: AuditPerson | null): GenericComboboxOption[] {
    this.i18n.lang();
    const people =
      chosen && !found.some(person => person.id === chosen.id) ? [chosen, ...found] : found;
    return [
      { value: '', label: this.i18n.t('admin.backoffice.audit.users.filters.anyone') },
      ...people.map(person => ({
        value: person.id,
        label: person.name || (person.email ?? person.id),
        description: [person.email, person.legajo].filter(Boolean).join(' · '),
      })),
    ];
  }

  private findPerson(found: AuditPerson[] | undefined, id: string): AuditPerson | null {
    return id === '' ? null : (found?.find(person => person.id === id) ?? null);
  }
}

/** The filters an export prints, as they were when it started. */
interface UsersAuditExportScope {
  period: string;
  customFrom: string;
  customTo: string;
  kinds: string[];
  actorId: string;
  accountId: string;
  search: string;
}

/** A failure of the Backoffice printing the PDF, told apart from one of reading the history. */
class UsersAuditPdfFailure {
  constructor(readonly cause: unknown) {}
}
