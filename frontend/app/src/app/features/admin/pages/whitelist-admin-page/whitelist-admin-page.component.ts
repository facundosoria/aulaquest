import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, Observable, of, Subscription } from 'rxjs';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { BackofficeStatusService } from '../../slices/07-admin-dashboard-shell/data-access/backoffice-status.service';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { ToastService } from '../../../../core/services/toast.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { LocalDayPipe, LocalDateTimePipe } from '../../../../core/format/local-date.pipes';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import { scrollContainerOf, scrollMetrics } from '../../../../core/utils/scroll-to-top';
import { errorSlug } from '../../data-access/user-facing-error';
import {
  ReviewWhitelistRequest,
  WhitelistableRole,
  WhitelistEntry,
  WhitelistListQuery,
  WhitelistRequest,
  WhitelistRequestStatus,
} from '../../data-access/admin-users.model';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericFilterChipOption,
  GenericFilterChips,
  GenericModal,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericTable,
  GenericTableAction,
  GenericTableCell,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
  GenericTextarea,
  GenericTitle,
} from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

/** The back answers a repeated email with the `duplicate-email` problem type. */
function isDuplicateEmail(error: unknown): boolean {
  return errorSlug(error) === 'duplicate-email';
}

type WhitelistView = 'enabled' | 'pending' | 'done';

/** Quiet time after the last keystroke before the backend is asked for the matching emails. */
export const SEARCH_DEBOUNCE_MS = 300;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const SKELETON_LINES = 5;
/** Roles an entry can be filtered by; ADMIN only for whoever may see admin entries. */
const FILTER_ROLES: readonly WhitelistableRole[] = ['PROFESSOR', 'GESTOR', 'ADMIN'];
/** Columns the backend can order the whitelist by. */
type EntrySortKey = NonNullable<WhitelistListQuery['sort']>;
const ENTRY_SORT_KEYS: readonly string[] = ['email', 'createdAt'] satisfies EntrySortKey[];

/** Statuses shown in the resolved requests tab. */
const RESOLVED_STATUSES: readonly WhitelistRequestStatus[] = ['APPROVED', 'REJECTED', 'EXPIRED'];

/** Tone of the badge that tells how a finished request ended. */
const STATUS_TONES: Record<string, 'success' | 'danger' | 'neutral'> = {
  APPROVED: 'success',
  REJECTED: 'danger',
};

@Component({
  selector: 'app-whitelist-admin-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    LocalDateTimePipe,
    LocalDayPipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericFilterChips,
    GenericModal,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTextarea,
    GenericTitle,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './whitelist-admin-page.component.html',
  styleUrl: './whitelist-admin-page.component.css',
})
export class WhitelistAdminPageComponent {
  private readonly adminService = inject(AdminUsersService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly perms = inject(PermissionsService);
  private readonly backofficeStatus = inject(BackofficeStatusService, { optional: true });
  private entriesRequest?: Subscription;
  private pendingRequest?: Subscription;
  private doneRequest?: Subscription;
  private searchTimer?: ReturnType<typeof setTimeout>;
  /** A deadline rejection is authoritative even before the scheduler updates stored status. */
  private readonly confirmedExpiredIds = new Set<string>();
  /** The first view follows what needs attention; later it follows the user. */
  private initialViewChosen = false;
  /** Where focus goes back to when a dialog closes. */
  private dialogTrigger: HTMLElement | null = null;

  protected readonly skeletonLines = SKELETON_LINES;
  /** Rows per page of the server-paged enabled list. */
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list, 'admin.whitelist.enabled');
  /** Rows per page of the client-paged request tables (pending and resolved). */
  protected readonly requestsPageSize = persistedPageSize(
    PAGE_SIZE.list,
    'admin.whitelist.requests',
  );
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  protected readonly view = signal<WhitelistView>('enabled');
  protected readonly query = signal('');
  /** Roles the enabled list is narrowed to by the backend; empty means every role. */
  protected readonly roles = signal<WhitelistableRole[]>([]);
  /** Results the resolved requests are narrowed to, in the page bar; empty means every result. */
  protected readonly results = signal<string[]>([]);
  /** Order the backend sorts the enabled list by; `null` keeps its default (newest first). */
  private readonly entrySort = signal<Pick<WhitelistListQuery, 'sort' | 'direction'> | null>(null);

  protected readonly requests = signal<WhitelistRequest[] | null | undefined>(undefined);
  protected readonly requestsError = signal('');
  protected readonly donePage = signal(0);
  protected readonly doneTotalElements = signal(0);
  protected readonly doneTotalPages = signal(0);
  protected readonly doneLoading = signal(false);
  protected readonly pendingItems = signal<WhitelistRequest[] | null | undefined>(undefined);
  protected readonly pendingPage = signal(0);
  protected readonly pendingTotalElements = signal(0);
  protected readonly pendingTotalPages = signal(0);
  protected readonly pendingLoading = signal(false);
  protected readonly pendingError = signal('');
  protected readonly processingId = signal<string | null>(null);
  protected readonly rejectTarget = signal<WhitelistRequest | null>(null);
  protected readonly rejectReason = signal('');
  private readonly rejectReasonMissing = signal(false);
  /** Reason error text; derived from the flag so it follows the language. */
  protected readonly rejectError = computed(() =>
    this.rejectReasonMissing() ? this.i18n.t('admin.whitelist.rejectModal.reasonRequired') : '',
  );

  protected readonly entries = signal<WhitelistEntry[] | null | undefined>(undefined);
  protected readonly page = signal(0);
  protected readonly totalElements = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly entriesLoading = signal(false);
  protected readonly entriesError = signal('');
  protected readonly adding = signal<WhitelistableRole | null>(null);
  protected readonly removingId = signal<string | null>(null);
  protected readonly removeTarget = signal<WhitelistEntry | null>(null);

  /**
   * The email search the enabled list was last asked with. It trails the field by the debounce,
   * and the backend filters the whole whitelist with it, so no entry is out of its reach.
   */
  private readonly searchedEmail = signal('');

  protected readonly searching = computed(() => this.query().trim() !== '');
  private readonly term = computed(() => this.query().trim().toLowerCase());

  protected readonly pending = computed(() => this.pendingItems() ?? []);
  protected readonly resolved = computed(
    () => this.requests()?.filter(r => r.status !== 'PENDING') ?? [],
  );

  protected readonly viewOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'enabled',
        label: this.i18n.t('admin.whitelist.views.enabled'),
      },
      {
        value: 'pending',
        label: this.i18n.t('admin.whitelist.views.pending'),
        // The number only shows while something waits for review.
        count: this.pendingTotalElements() > 0 ? this.pendingTotalElements() : undefined,
      },
      {
        value: 'done',
        label: this.i18n.t('admin.whitelist.views.done'),
      },
    ];
  });

  protected readonly visiblePending = computed(() =>
    this.pending().filter(request => this.matches(request.email)),
  );
  protected readonly visibleResolved = computed(() => {
    const results = this.results();
    return this.resolved().filter(
      request =>
        this.matches(request.email) && (!results.length || results.includes(request.status)),
    );
  });

  /** The results present among the resolved requests, as filter chips of the page bar. */
  protected readonly resultOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    const statuses = [...new Set(this.resolved().map(request => request.status))];
    return statuses.map(status => ({ value: status, label: this.statusLabel(status) }));
  });

  /**
   * Rows of the enabled view: the backend page, already filtered by the last search. While the
   * debounce runs, the field also narrows that page on the client, as a visual refinement only.
   */
  protected readonly visibleEntries = computed(() =>
    (this.entries() ?? []).filter(entry => this.matches(entry.email)),
  );

  /** Loading, failed or ready, for the enabled list. */
  protected readonly enabledState = computed<'loading' | 'error' | 'ready'>(() => {
    const list = this.entries();
    if (list === undefined) return 'loading';
    return list === null ? 'error' : 'ready';
  });

  /**
   * A complete email can be enabled straight away only once the backend searched for that very
   * email and answered that it is not enabled. Its search is a contains over the whole whitelist,
   * so the exact email, if enabled, is among the results; when they span more than one page it
   * may sit on another one, so nothing is offered then.
   */
  protected readonly proposedEmail = computed(() => {
    const email = this.query().trim();
    // A role filter hides entries, so an empty answer proves nothing about the email.
    if (!EMAIL_PATTERN.test(email) || this.roles().length) return null;
    if (this.searchedEmail() !== email || this.entriesLoading()) return null;
    const entries = this.entries();
    if (!entries || this.totalPages() > 1) return null;
    const lower = email.toLowerCase();
    return entries.some(entry => entry.email.toLowerCase() === lower) ? null : email;
  });

  protected readonly showPager = computed(
    () => this.view() === 'enabled' && !!this.entries() && this.totalElements() > 0,
  );

  protected readonly showPendingPager = computed(
    () => this.view() === 'pending' && !!this.pendingItems() && this.pendingTotalElements() > 0,
  );

  protected readonly showDonePager = computed(
    () => this.view() === 'done' && !!this.requests() && this.doneTotalElements() > 0,
  );

  protected readonly roleOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    const seesAdmins = this.perms.canEditUser({ role: 'ADMIN' });
    return FILTER_ROLES.filter(role => role !== 'ADMIN' || seesAdmins).map(role => ({
      value: role,
      label: this.i18n.t(`navbar.roles.${role}`),
    }));
  });

  /** Texts of the pager the request tables draw themselves, in the active language. */
  protected readonly requestsPagination = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    return {
      noun: this.i18n.t('admin.whitelist.nounRequests'),
      showingLabel: this.i18n.t('common.pagination.showing'),
      ofLabel: this.i18n.t('common.pagination.of'),
      pageSizeLabel: this.i18n.t('common.pagination.pageSize'),
      navLabel: this.i18n.t('common.pagination.nav'),
      previousLabel: this.i18n.t('common.pagination.previous'),
      nextLabel: this.i18n.t('common.pagination.next'),
      pageLabel: this.i18n.t('common.pagination.page'),
    };
  });

  /** Announcement of the visible range of a request table. */
  protected readonly requestsRange = (range: { from: number; to: number; total: number }): string =>
    this.i18n.t('admin.whitelist.requestsRange', range);

  protected readonly enabledColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'email', header: this.i18n.t('admin.whitelist.columns.email'), sortable: true },
      { key: 'reason', header: this.i18n.t('admin.whitelist.columns.reason') },
      { key: 'role', header: this.i18n.t('admin.whitelist.columns.role') },
      { key: 'createdAt', header: this.i18n.t('admin.whitelist.columns.added'), sortable: true },
    ];
  });

  /**
   * The whitelist entry has no description of its own: the reason lives on the request that got
   * it approved, so it is matched by email. Entries added directly have none.
   */
  private readonly approvedReasons = computed(() => {
    const reasons = new Map<string, string>();
    for (const request of this.requests() ?? []) {
      if (request.status === 'APPROVED' && request.reason) {
        reasons.set(request.email.toLowerCase(), request.reason);
      }
    }
    return reasons;
  });

  protected readonly enabledRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const reasons = this.approvedReasons();
    return this.visibleEntries().map(entry => ({
      id: entry.id,
      email: entry.email,
      reason: reasons.get(entry.email.toLowerCase()) ?? null,
      role: this.i18n.t(`navbar.roles.${entry.role}`),
      createdAt: entry.createdAt ?? null,
    }));
  });

  protected readonly enabledActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [{ id: 'remove', label: this.i18n.t('admin.whitelist.remove'), danger: true }];
  });

  protected readonly pendingColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'email', header: this.i18n.t('admin.whitelist.columns.email'), sortable: true },
      { key: 'reason', header: this.i18n.t('admin.whitelist.columns.reason') },
      {
        key: 'createdAt',
        header: this.i18n.t('admin.whitelist.columns.requested'),
        sortable: true,
      },
      { key: 'expiresAt', header: this.i18n.t('admin.whitelist.columns.expires'), sortable: true },
    ];
  });

  protected readonly pendingRows = computed<GenericTableRow[]>(() =>
    this.visiblePending().map(request => ({
      id: request.id,
      email: request.email,
      reason: request.reason ?? null,
      createdAt: request.createdAt ?? null,
      expiresAt: request.expiresAt ?? null,
    })),
  );

  protected readonly pendingActions = computed<GenericTableAction[]>(() => {
    this.i18n.lang();
    return [
      { id: 'reject', label: this.i18n.t('admin.whitelist.reject') },
      { id: 'approve', label: this.i18n.t('admin.whitelist.approve') },
    ];
  });

  protected readonly doneColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'email', header: this.i18n.t('admin.whitelist.columns.email'), sortable: true },
      { key: 'reason', header: this.i18n.t('admin.whitelist.columns.reason') },
      { key: 'result', header: this.i18n.t('admin.whitelist.columns.result') },
      { key: 'detail', header: this.i18n.t('admin.whitelist.columns.detail') },
      { key: 'date', header: this.i18n.t('admin.whitelist.columns.date'), sortable: true },
    ];
  });

  protected readonly doneRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.visibleResolved().map(request => ({
      id: request.id,
      email: request.email,
      status: request.status,
      result: this.statusLabel(request.status),
      reason: request.reason ?? null,
      expiresAt: request.expiresAt ?? null,
      rejectionReason: request.rejectionReason ?? null,
      detail: request.rejectionReason ?? '',
      date: request.reviewedAt ?? request.expiresAt ?? request.createdAt ?? null,
    }));
  });

  constructor() {
    this.loadPending();
    this.load();
    this.loadEntries();
    this.destroyRef.onDestroy(() => clearTimeout(this.searchTimer));
  }

  private matches(email: string): boolean {
    return !this.term() || email.toLowerCase().includes(this.term());
  }

  protected setView(value: string): void {
    this.initialViewChosen = true;
    this.view.set(value as WhitelistView);
  }

  /**
   * The field filters the request lists at once and searches the whitelist on the backend after
   * a short pause; emptying it goes back to the full list straight away.
   */
  protected onQueryChange(value: string): void {
    this.query.set(value);
    clearTimeout(this.searchTimer);
    const email = value.trim();
    if (email === this.searchedEmail()) return;
    if (!email) {
      this.search('');
      return;
    }
    this.searchTimer = setTimeout(() => this.search(email), SEARCH_DEBOUNCE_MS);
  }

  /** Asks for the first page of the entries that match `email` (all of them when empty). */
  private search(email: string): void {
    this.searchTimer = undefined;
    this.searchedEmail.set(email);
    this.page.set(0);
    this.loadEntries(true, false, 0);
  }

  /** Empties the field and forgets the search, without loading anything yet. */
  private clearSearch(): void {
    clearTimeout(this.searchTimer);
    this.searchTimer = undefined;
    this.query.set('');
    this.searchedEmail.set('');
  }

  /** Narrows the enabled list to these roles, asking the backend for the first page. */
  protected setRoles(value: string[]): void {
    this.roles.set(value as WhitelistableRole[]);
    this.page.set(0);
    this.loadEntries(false, false, 0);
  }

  /** Orders the enabled list on the backend, so the order holds across every page. */
  protected onSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    if (!ENTRY_SORT_KEYS.includes(event.key)) return;
    this.entrySort.set({ sort: event.key as EntrySortKey, direction: event.direction });
    this.page.set(0);
    this.loadEntries(false, false, 0);
  }

  protected onEnabledAction(row: GenericTableRow): void {
    const entry = this.entries()?.find(item => item.id === row['id']);
    if (!entry) return;
    this.rememberActiveElement();
    this.removeTarget.set(entry);
  }

  protected onPendingAction(row: GenericTableRow, action: string): void {
    const request = this.pending().find(item => item.id === row['id']);
    if (!request || this.processingId() !== null) return;
    if (action === 'approve') {
      this.approve(request);
      return;
    }
    this.rememberActiveElement();
    this.rejectReason.set('');
    this.rejectReasonMissing.set(false);
    this.rejectTarget.set(request);
  }

  protected statusTone(status: string): 'success' | 'danger' | 'neutral' {
    return STATUS_TONES[status] ?? 'neutral';
  }

  protected addDirect(email: string, role: WhitelistableRole): void {
    const value = email.trim();
    if (!value || this.adding()) return;
    this.adding.set(role);
    this.adminService
      .addEmailToWhitelist({ email: value, role })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.adding.set(null);
          this.clearSearch();
          this.toast.success(this.i18n.t('admin.whitelist.toasts.added'));
          this.page.set(0);
          this.loadEntries();
        },
        error: (error: unknown) => {
          this.adding.set(null);
          this.toast.error(
            this.i18n.t(
              isDuplicateEmail(error)
                ? 'admin.whitelist.toasts.alreadyEnabled'
                : 'admin.whitelist.toasts.addFailed',
            ),
          );
        },
      });
  }

  protected cancelRemove(): void {
    this.removeTarget.set(null);
    this.restoreFocus();
  }

  protected confirmRemove(): void {
    const entry = this.removeTarget();
    this.removeTarget.set(null);
    if (entry) this.removeEntry(entry);
  }

  private removeEntry(entry: WhitelistEntry): void {
    if (this.removingId()) return;
    this.removingId.set(entry.id);
    this.adminService
      .removeWhitelistEntry(entry.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.removingId.set(null);
          this.toast.success(this.i18n.t('admin.whitelist.toasts.removed'));
          if (this.entries()?.length === 1 && this.page() > 0) {
            this.page.update(page => page - 1);
          }
          this.loadEntries();
        },
        error: () => {
          this.removingId.set(null);
          this.toast.error(this.i18n.t('admin.whitelist.toasts.removeFailed'));
        },
      });
  }

  /** Moves to a page of the whitelist; ignored while another request is in flight or out of range. */
  protected goToPage(target: number): void {
    if (this.entriesLoading() || this.entries() == null) return;
    if (target < 0 || target >= this.totalPages() || target === this.page()) return;
    this.loadEntries(true, false, target);
  }

  /** Changes the rows per page of the enabled list and goes back to its first page. */
  protected setPageSize(size: number): void {
    if (size === this.pageSize()) return;
    this.pageSize.set(size);
    this.page.set(0);
    this.loadEntries(false, false, 0);
  }

  protected retryEntries(): void {
    if (!this.entriesLoading()) this.loadEntries();
  }

  protected retryRequests(): void {
    if (!this.doneLoading()) this.load();
  }

  /** Moves to a page of resolved requests; ignored while loading or out of range. */
  protected goToDonePage(target: number): void {
    if (this.doneLoading() || this.requests() == null) return;
    if (target < 0 || target >= this.doneTotalPages() || target === this.donePage()) return;
    this.load(true, target);
  }

  /** Changes rows per page of the resolved list and goes back to its first page. */
  protected setDonePageSize(size: number): void {
    if (size === this.requestsPageSize()) return;
    this.requestsPageSize.set(size);
    this.donePage.set(0);
    this.load(false, 0);
  }

  /** Updates the resolved-status filter chips; queries the server when results span multiple pages. */
  protected onResultsChange(statuses: string[]): void {
    this.results.set(statuses);
    if (this.doneTotalPages() > 1) {
      this.donePage.set(0);
      this.load(false, 0);
    }
  }

  protected retryPending(): void {
    if (!this.pendingLoading()) this.loadPending();
  }

  /** Moves to a page of pending requests; ignored while loading or out of range. */
  protected goToPendingPage(target: number): void {
    if (this.pendingLoading() || this.pendingItems() == null) return;
    if (target < 0 || target >= this.pendingTotalPages() || target === this.pendingPage()) return;
    this.loadPending(true, target);
  }

  /** Changes rows per page of the pending list and goes back to its first page. */
  protected setPendingPageSize(size: number): void {
    if (size === this.requestsPageSize()) return;
    this.requestsPageSize.set(size);
    this.pendingPage.set(0);
    this.loadPending(false, 0);
  }

  private loadEntries(
    showLoading = true,
    preserveScroll = false,
    requestedPage = this.page(),
  ): void {
    this.entriesRequest?.unsubscribe();
    const query = this.entriesQuery();
    const scrollPosition = preserveScroll ? this.scrollTop() : null;
    this.entriesLoading.set(true);
    this.entriesError.set('');
    // Only a first load or a retry swaps the table for a skeleton: while an order or a page
    // changes, the table stays mounted and keeps its sort state and focus.
    if (showLoading && this.entries() == null) this.entries.set(undefined);
    this.entriesRequest = this.adminService
      .listWhitelist(requestedPage, this.pageSize(), query)
      .pipe(
        catchError((error: unknown) => {
          if (requestedPage > 0 && errorSlug(error) === 'validation') {
            this.page.set(0);
            this.toast.info(this.i18n.t('admin.whitelist.toasts.listChanged'));
            return this.adminService
              .listWhitelist(0, this.pageSize(), query)
              .pipe(catchError((fallbackError: unknown) => this.entriesFailure(fallbackError)));
          }
          return this.entriesFailure(error);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(response => {
        this.entriesLoading.set(false);
        this.entries.set(response?.content ?? null);
        if (response) {
          this.page.set(response.page);
          this.totalElements.set(response.totalElements);
          this.totalPages.set(response.totalPages);
        }
        if (scrollPosition !== null) this.restoreScrollPosition(scrollPosition);
      });
  }

  /** What the backend is asked to filter and order the enabled list by. */
  private entriesQuery(): WhitelistListQuery {
    return { email: this.searchedEmail() || undefined, roles: this.roles(), ...this.entrySort() };
  }

  private entriesFailure(error: unknown): Observable<null> {
    this.entriesError.set(
      errorSlug(error) === 'validation'
        ? this.i18n.t('admin.whitelist.errors.listChanged')
        : userErrorMessage(error, this.i18n, this.i18n.t('admin.whitelist.errors.loadEntries')),
    );
    return of(null);
  }

  /** Label of a request status; an unknown status shows as it came instead of a raw key. */
  protected statusLabel(status: string): string {
    const key = `admin.whitelist.status.${status}`;
    return this.i18n.has(key) ? this.i18n.t(key) : status;
  }

  protected approve(request: WhitelistRequest): void {
    this.review(request, { approve: true });
  }

  protected closeReject(): void {
    this.rejectTarget.set(null);
    this.restoreFocus();
  }

  protected onRejectReason(value: string): void {
    this.rejectReason.set(value);
    if (value.trim()) this.rejectReasonMissing.set(false);
  }

  protected confirmReject(): void {
    const request = this.rejectTarget();
    if (!request) return;
    const reason = this.rejectReason().trim();
    if (!reason) {
      // The field says what is missing; a toast would repeat it.
      this.rejectReasonMissing.set(true);
      return;
    }
    this.review(request, { approve: false, rejectionReason: reason });
  }

  private review(request: WhitelistRequest, body: ReviewWhitelistRequest): void {
    if (this.processingId() || request.status !== 'PENDING') return;
    this.processingId.set(request.id);
    this.adminService
      .reviewWhitelistRequest(request.id, body)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          const scrollPosition = this.scrollTop();
          this.processingId.set(null);
          this.toast.success(
            this.i18n.t(
              body.approve ? 'admin.whitelist.toasts.approved' : 'admin.whitelist.toasts.rejected',
            ),
          );
          this.rejectTarget.set(null);
          this.rejectReason.set('');
          this.pendingItems.update(
            current => current?.filter(item => item.id !== request.id) ?? current,
          );
          this.pendingTotalElements.update(total => Math.max(0, total - 1));
          this.requests.update(
            current =>
              current?.map(item =>
                item.id === request.id
                  ? {
                      ...item,
                      status: body.approve ? 'APPROVED' : 'REJECTED',
                      rejectionReason: body.approve ? undefined : body.rejectionReason,
                    }
                  : item,
              ) ?? current,
          );
          if (this.view() === 'pending' && this.pendingTotalElements() === 0) {
            this.view.set('enabled');
          }
          this.restoreScrollPosition(scrollPosition);
          // Keep the tab's pending counter in step with the review that just landed.
          this.backofficeStatus?.reloadPendingWhitelist();
          if (this.pendingTotalPages() > 1) {
            if (this.pendingItems()?.length === 0 && this.pendingPage() > 0) {
              this.pendingPage.update(page => page - 1);
            }
            this.loadPending(false);
          }
          if (body.approve) {
            this.page.set(0);
            this.loadEntries(false, true);
          }
        },
        error: (error: unknown) => {
          this.processingId.set(null);
          if (error instanceof ApiError && error.slug === 'whitelist-request-expired') {
            this.confirmedExpiredIds.add(request.id);
            this.rejectTarget.set(null);
            this.rejectReason.set('');
            this.toast.error(this.i18n.t('admin.whitelist.toasts.requestExpired'));
            this.loadPending();
            this.load();
            return;
          }
          this.toast.error(this.i18n.t('admin.whitelist.toasts.reviewFailed'));
        },
      });
  }

  /** The table reports the action, not the click, so the focused control is the trigger. */
  private rememberActiveElement(): void {
    const active = document.activeElement;
    this.dialogTrigger = active instanceof HTMLElement ? active : null;
  }

  private restoreFocus(): void {
    const trigger = this.dialogTrigger;
    this.dialogTrigger = null;
    queueMicrotask(() => {
      if (trigger?.isConnected) trigger.focus();
    });
  }

  /** The shell scrolls inside, not the window: read and restore the offset of that scroller. */
  private scrollTop(): number {
    return scrollMetrics(scrollContainerOf(this.host.nativeElement)).top;
  }

  private restoreScrollPosition(scrollPosition: number): void {
    requestAnimationFrame(() => {
      if (!this.destroyRef.destroyed) {
        scrollContainerOf(this.host.nativeElement).scrollTo(0, scrollPosition);
      }
    });
  }

  /**
   * Loads one server-paginated page of pending requests (`status=PENDING`) without draining the
   * whole review queue.
   */
  private loadPending(showLoading = true, requestedPage = this.pendingPage()): void {
    this.pendingRequest?.unsubscribe();
    this.pendingLoading.set(true);
    this.pendingError.set('');
    if (showLoading && this.pendingItems() == null) this.pendingItems.set(undefined);
    this.pendingRequest = this.adminService
      .listWhitelistRequestsPage({
        status: 'PENDING',
        page: requestedPage,
        size: this.requestsPageSize(),
        quiet: true,
      })
      .pipe(
        catchError((error: unknown) => {
          this.pendingError.set(
            userErrorMessage(error, this.i18n, this.i18n.t('admin.whitelist.errors.loadEntries')),
          );
          return of(null);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(response => {
        this.pendingLoading.set(false);
        if (!response) {
          this.pendingItems.set(null);
          return;
        }
        const items = response.content.filter(request => !this.confirmedExpiredIds.has(request.id));
        const expiredDropped = response.content.length - items.length;
        const totalElements = Math.max(0, response.totalElements - expiredDropped);
        this.pendingItems.set(items);
        this.pendingPage.set(response.page);
        this.pendingTotalElements.set(totalElements);
        this.pendingTotalPages.set(response.totalPages);
        if (!this.initialViewChosen) {
          this.initialViewChosen = true;
          if (totalElements > 0) this.view.set('pending');
        }
      });
  }

  /**
   * Loads one server-paginated page of resolved requests (`status=APPROVED,REJECTED,EXPIRED`, or
   * the active result-filter subset) without draining the whole review queue.
   */
  private load(showLoading = true, requestedPage = this.donePage()): void {
    this.doneRequest?.unsubscribe();
    this.doneLoading.set(true);
    this.requestsError.set('');
    if (showLoading && this.requests() == null) this.requests.set(undefined);
    const activeStatuses = this.results().length
      ? (this.results() as WhitelistRequestStatus[])
      : RESOLVED_STATUSES;
    this.doneRequest = this.adminService
      .listWhitelistRequestsPage({
        status: activeStatuses,
        page: requestedPage,
        size: this.requestsPageSize(),
        quiet: true,
      })
      .pipe(
        catchError((error: unknown) => {
          this.requestsError.set(
            userErrorMessage(error, this.i18n, this.i18n.t('admin.whitelist.errors.loadEntries')),
          );
          return of(null);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(response => {
        this.doneLoading.set(false);
        if (!response) {
          this.requests.set(null);
          return;
        }
        const next = response.content.map(request =>
          request.status === 'PENDING' && this.confirmedExpiredIds.has(request.id)
            ? { ...request, status: 'EXPIRED' as const }
            : request,
        );
        this.requests.set(next);
        this.donePage.set(response.page);
        this.doneTotalElements.set(response.totalElements);
        this.doneTotalPages.set(response.totalPages);
      });
  }
}
