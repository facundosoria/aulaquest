import { httpStatusOf } from '../../../../core/models/problem-details.model';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';

import {
  GenericAvatar,
  GenericButton,
  GenericCallout,
  GenericDropdown,
  GenericEmptyState,
  GenericFilter,
  GenericFilterChips,
  GenericFilterGroup,
  GenericFilterSelection,
  GenericMenuItem,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericStatusLabel,
  GenericStatusTone,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { LocalDayPipe } from '../../../../core/format/local-date.pipes';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, parsePageSize } from '../../../../core/pagination';
import { SpringPage } from '../../../../core/pagination/pagination';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { AccountStatus, Role } from '../../../../core/models/auth.model';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { PhotoLoadState } from '../../../../core/utils/photo-load-state';
import { RoleLabelPipe } from '../../../../core/utils/role-label.pipe';
import { UserMiniProfileComponent } from '../../../../shared/ui/user-mini-profile/user-mini-profile.component';
import { AdminUser, UsersListQuery, UsersListSortKey } from '../../data-access/admin-users.model';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { UserCreatePageComponent } from '../user-create-page/user-create-page.component';
import {
  UserDeleteDialogComponent,
  UserDeleteTarget,
} from '../user-delete-dialog/user-delete-dialog.component';
import { UserRolePageComponent } from '../user-role-page/user-role-page.component';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

const ROLES: readonly Role[] = ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'];
/** How long the search waits before it writes the query to the URL. The local filter reacts to
 *  every keystroke; only the navigate is deferred, so a fast typist never loses the caret. */
export const SEARCH_DEBOUNCE_MS = 350;

type SortKey = UsersListSortKey;
type SortDir = 'asc' | 'desc';

/** Newest accounts first; textual columns read naturally from A to Z. */
const DEFAULT_SORT: SortKey = 'createdAt';
const DEFAULT_DIR: Record<SortKey, SortDir> = {
  name: 'asc',
  email: 'asc',
  createdAt: 'desc',
  role: 'asc',
  status: 'asc',
};

/** Every order the "Ordenar por" select offers, each column in both directions, default first. */
const SORT_OPTIONS: readonly { key: SortKey; dir: SortDir; label: string }[] = [
  { key: 'createdAt', dir: 'desc', label: 'admin.usersList.sort.options.createdAtDesc' },
  { key: 'createdAt', dir: 'asc', label: 'admin.usersList.sort.options.createdAtAsc' },
  { key: 'name', dir: 'asc', label: 'admin.usersList.sort.options.nameAsc' },
  { key: 'name', dir: 'desc', label: 'admin.usersList.sort.options.nameDesc' },
  { key: 'email', dir: 'asc', label: 'admin.usersList.sort.options.emailAsc' },
  { key: 'email', dir: 'desc', label: 'admin.usersList.sort.options.emailDesc' },
  { key: 'role', dir: 'asc', label: 'admin.usersList.sort.options.roleAsc' },
  { key: 'role', dir: 'desc', label: 'admin.usersList.sort.options.roleDesc' },
  { key: 'status', dir: 'asc', label: 'admin.usersList.sort.options.statusAsc' },
  { key: 'status', dir: 'desc', label: 'admin.usersList.sort.options.statusDesc' },
];

/** Value of a sort option in the select: the column and the direction (`createdAt:desc`). */
function sortOptionValue(key: SortKey, dir: SortDir): string {
  return `${key}:${dir}`;
}

const STATUS_ORDER: readonly AccountStatus[] = [
  'ACTIVE',
  'DEACTIVATED',
  'PENDING_EMAIL',
  'PENDING_COURSE',
];

interface StatusMeta {
  label: string;
  tone: GenericStatusTone | 'neutral';
}

/** Only the states that need attention carry warm colour; the normal state is green. */
const STATUS_META: Record<string, StatusMeta> = {
  ACTIVE: { label: 'admin.usersList.status.ACTIVE', tone: 'success' },
  PENDING_EMAIL: {
    label: 'admin.usersList.status.PENDING_EMAIL',
    tone: 'warning',
  },
  PENDING_COURSE: {
    label: 'admin.usersList.status.PENDING_COURSE',
    tone: 'warning',
  },
  DEACTIVATED: {
    label: 'admin.usersList.status.DEACTIVATED',
    tone: 'neutral',
  },
};

/** Ids of the row menu; the labels come from the dictionary, see `menus`. */
type RowAction = 'profile' | 'role' | 'delete' | 'access';

/** Query params that `updateParams` may write; `null` removes the param from the URL. */
type ParamsPatch = Partial<
  Record<'q' | 'role' | 'status' | 'page' | 'size' | 'sort' | 'dir', string | null>
>;

/** Splits a comma-joined query param into its allowed values, dropping unknown entries. */
function toValueList(raw: string | undefined, allowed: readonly string[]): string[] {
  return (raw ?? '').split(',').filter(value => value !== '' && allowed.includes(value));
}

/** Splits and validates the role filter against the roles the select offers. */
function roleValues(raw: string | undefined, allowed: readonly string[]): string[] {
  return toValueList(raw, allowed);
}

/** Splits and validates the status filter against the known account statuses. */
function statusValues(raw: string | undefined): string[] {
  return toValueList(raw, STATUS_ORDER);
}

/**
 * Users directory of the Backoffice. Lists every platform account with its role and status in a
 * `GenericTable`, lets the ADMIN filter by role and status (multi-select) and sort by user, email,
 * creation date, role or status from the "Ordenar por" select. Pagination is fixed at 10 rows:
 * the pager shows up once there are more and lets the ADMIN flip pages but not change how many
 * rows it shows.
 */
@Component({
  selector: 'app-users-list-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    LocalDayPipe,
    RoleLabelPipe,
    RouterLink,
    GenericAvatar,
    GenericButton,
    GenericCallout,
    GenericDropdown,
    UserDeleteDialogComponent,
    UserMiniProfileComponent,
    UserRolePageComponent,
    UserCreatePageComponent,
    GenericEmptyState,
    GenericFilter,
    GenericFilterChips,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericStatusLabel,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './users-list-page.component.html',
  styleUrl: './users-list-page.component.css',
})
export class UsersListPageComponent {
  private readonly router = inject(Router);
  private readonly adminUsers = inject(AdminUsersService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly perms = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);

  // Filter state lives in the URL (bound by `withComponentInputBinding`), so a deep link or a
  // back/forward rebuilds it. A search still waiting on the debounce is not written before the
  // admin leaves, so it is intentionally dropped on navigation.
  readonly q = input<string>();
  readonly role = input<string>();
  readonly status = input<string>();
  readonly page = input<string>();
  readonly size = input<string>();
  readonly sort = input<string>();
  readonly dir = input<string>();

  /** The page explains a failed read in its own callout, so it raises no global toast. */
  protected readonly users = rxResource<SpringPage<AdminUser>, UsersListQuery>({
    params: () => ({
      page: this.pageIndex(),
      size: this.pageSize(),
      q: this.debouncedQuery() || undefined,
      roles: this.roleFilter(),
      statuses: this.statusFilter(),
      sort: this.sortKey(),
      direction: this.sortDir(),
    }),
    stream: ({ params }) => this.adminUsers.listUsersPage(params, { quiet: true }),
  });
  protected readonly errorMessage = computed(() => {
    const error: unknown = this.users.error();
    if (!error) return '';
    const status = httpStatusOf(error) ?? 0;
    this.i18n.lang();
    if (status === 0) return this.i18n.t('admin.usersList.errors.network');
    if (status >= 500) return this.i18n.t('admin.usersList.errors.server');
    return this.i18n.t('admin.usersList.errors.generic');
  });
  /** User whose role is being changed in the side panel; `null` hides the panel. */
  protected readonly roleUser = signal<AdminUser | null>(null);
  /** The new-admin form is open in the side panel; it replaces a role panel and vice versa. */
  protected readonly creating = signal(false);
  /** Account being deleted in the confirmation modal; `null` hides it. */
  protected readonly deleteTarget = signal<UserDeleteTarget | null>(null);

  /** Rows per page from the URL (`?size=`), so a deep link or back/forward keeps the same slice; an unknown value falls back to the default. */
  protected readonly pageSize = computed(() => {
    const requested = Number(this.size());
    return parsePageSize(requested, PAGE_SIZE.list);
  });
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  /** One placeholder per row of the page, so the loading state has the height of the real one. */
  protected readonly skeletonRows = computed(() =>
    Array.from({ length: this.pageSize() }, (_, index) => index),
  );
  protected readonly statusOptions = computed(() => {
    this.i18n.lang();
    return STATUS_ORDER.map(status => ({
      value: status,
      label: this.i18n.t(STATUS_META[status].label),
    }));
  });

  protected readonly statusFilterGroups = computed<readonly GenericFilterGroup[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'status',
        label: this.i18n.t('admin.usersList.columns.status'),
        options: this.statusOptions(),
      },
    ];
  });

  protected readonly statusFilterSelection = computed<GenericFilterSelection>(() => ({
    status: this.statusFilter(),
  }));

  /**
   * Constant arrays per language: a new one per change detection pass would re-render the
   * dropdown every time.
   */
  private readonly menus = computed(() => {
    this.i18n.lang();
    return {
      profile: {
        id: 'profile' satisfies RowAction,
        label: this.i18n.t('admin.usersList.menu.profile'),
      },
      role: { id: 'role' satisfies RowAction, label: this.i18n.t('admin.usersList.menu.role') },
      delete: {
        id: 'delete' satisfies RowAction,
        label: this.i18n.t('admin.usersList.menu.delete'),
        danger: true,
      },
    };
  });

  protected readonly roleOptions = computed(() => {
    this.i18n.lang();
    // Only an ADMIN gets administrators in the list: for anyone else that filter is always empty.
    const roles = this.tokenStore.isAdmin() ? ROLES : ROLES.filter(role => role !== 'ADMIN');
    return roles.map(value => ({ value, label: this.i18n.t(`navbar.roles.${value}`) }));
  });

  /**
   * Text of the search box. It is the local source of truth while the admin types and only
   * follows the URL on external changes, so a resolved navigation never rewrites the field
   * mid-typing (that was the lost-caret bug).
   */
  protected readonly searchText = signal('');
  /** Debounced query sent to `GET /api/users/paged` so typing does not fire a request per key. */
  private readonly debouncedQuery = signal('');
  /** Last query written to the URL, so a stale navigation cannot overwrite what is being typed. */
  private appliedQuery = '';
  /** Pending debounce for writing the query into the URL; `undefined` when nothing is pending. */
  private searchTimer: ReturnType<typeof setTimeout> | undefined;
  protected readonly roleFilter = computed(() =>
    roleValues(
      this.role(),
      this.roleOptions().map(option => option.value),
    ),
  );
  protected readonly statusFilter = computed(() => statusValues(this.status()));

  protected readonly sortKey = computed<SortKey>(() => {
    const requested = this.sort();
    return requested === 'name' ||
      requested === 'email' ||
      requested === 'role' ||
      requested === 'status'
      ? requested
      : DEFAULT_SORT;
  });

  protected readonly sortDir = computed<SortDir>(() => {
    const dir = this.dir();
    return dir === 'asc' || dir === 'desc' ? dir : DEFAULT_DIR[this.sortKey()];
  });

  /** The order in effect, so the select always says how the list is sorted. */
  protected readonly sortValue = computed(() => sortOptionValue(this.sortKey(), this.sortDir()));

  /**
   * Columns of the table. Sortable headers emit `sortChange` under `[manualSort]="true"` so
   * `sorted()` orders the full filtered list before pagination and keeps the URL in sync.
   */
  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (column: string): string => this.i18n.t(`admin.usersList.columns.${column}`);
    return [
      { key: 'name', header: header('user'), sortable: true },
      { key: 'role', header: header('role'), priority: 'secondary', width: '1%', sortable: true },
      { key: 'status', header: header('status'), width: '1%', sortable: true },
      {
        key: 'createdAt',
        header: header('createdAt'),
        priority: 'secondary',
        width: '1%',
        sortable: true,
      },
      { key: 'actions', header: header('actions'), align: 'right', width: '1%' },
    ];
  });

  /** Zero-based page from the URL; writable so a new search returns to the first page at once. */
  protected readonly pageIndex = linkedSignal(() => Math.max(0, (Number(this.page()) || 1) - 1));

  protected readonly pageRows = computed<AdminUser[]>(() => this.users.value()?.content ?? []);

  protected readonly totalElements = computed(() => this.users.value()?.totalElements ?? 0);

  protected readonly totalPages = computed(() => this.users.value()?.totalPages ?? 0);

  /** The page actually shown, clamped so a stale `?page=` never lands past the last page. */
  protected readonly visiblePageIndex = computed(() => {
    const last = Math.max(0, this.totalPages() - 1);
    return Math.min(this.pageIndex(), last);
  });

  protected readonly hasActiveFilters = computed(
    () =>
      this.debouncedQuery().length > 0 ||
      this.roleFilter().length > 0 ||
      this.statusFilter().length > 0,
  );

  /**
   * Rows of the current page. Every cell renders from its template through `userOf`, so a row only
   * carries the id (and the email, the one cell read straight from the row).
   */
  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.pageRows().map(user => ({ id: user.id, email: user.email })),
  );

  private readonly usersById = computed(
    () => new Map(this.pageRows().map(user => [user.id, user])),
  );

  /** Which photo urls load: an expired or unreachable one leaves the initials instead of a broken image. */
  private readonly photos = new PhotoLoadState();

  /** The pagination, with its "x of y" summary, shows whenever there are results. */
  protected readonly showPager = computed(() => this.totalElements() > 0);

  constructor() {
    this.destroyRef.onDestroy(() => this.cancelPendingSearch());
    // The box follows the URL only on external changes (deep link, back/forward, coming back
    // from a profile). Our own writes are mirrored in `appliedQuery`, so a resolved navigation
    // never overwrites what the admin is still typing.
    effect(() => {
      const urlQuery = this.q() ?? '';
      if (urlQuery !== this.appliedQuery) {
        this.appliedQuery = urlQuery;
        this.searchText.set(urlQuery);
        this.debouncedQuery.set(urlQuery.trim());
      }
    });
    // Only the rows on screen are probed; the avatar draws a photo once its url is known to load.
    effect(() => {
      if (!this.users.hasValue()) return;
      for (const user of this.pageRows()) this.photos.preload(user.avatarUrl);
    });
  }

  /** The account a table row stands for. */
  protected userOf(row: GenericTableRow): AdminUser {
    return this.usersById().get(String(row['id']))!;
  }

  /** The photo of an account once it loads, or nothing (the initials) while it loads or if it fails. */
  protected avatarSrc(user: AdminUser): string | undefined {
    return this.photos.srcFor(user.avatarUrl);
  }

  protected statusMeta(status: AccountStatus): StatusMeta {
    const meta = STATUS_META[status] as StatusMeta | undefined;
    // An unknown status the backend adds later shows as typed instead of a missing key.
    return meta ? { ...meta, label: this.i18n.t(meta.label) } : { label: status, tone: 'neutral' };
  }

  /** Each account action appears only when the current permission allows that specific change. */
  protected menuFor(user: AdminUser): GenericMenuItem[] {
    const menus = this.menus();
    const items: GenericMenuItem[] = [menus.profile];
    if (this.perms.can('readOrganizationAccess')) {
      items.push({
        id: 'access' satisfies RowAction,
        label: this.i18n.t('organization.permissions.accountTitle'),
      });
    }
    if (this.perms.canChangeUserRole(user)) items.push(menus.role);
    if (this.perms.canDeactivateUser(user)) items.push(menus.delete);
    return items;
  }

  /** Writes the picked order to the URL (defaults omitted) and returns to the first page. */
  protected setSort(value: string): void {
    const option = SORT_OPTIONS.find(entry => sortOptionValue(entry.key, entry.dir) === value);
    if (!option || value === this.sortValue()) return;
    this.updateParams({
      sort: option.key === DEFAULT_SORT ? null : option.key,
      dir: option.dir === DEFAULT_DIR[option.key] ? null : option.dir,
      page: null,
    });
  }

  /** Connects GenericTable header clicks to the global URL-backed sort before pagination. */
  protected onTableSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    this.setSort(sortOptionValue(event.key as SortKey, event.direction));
  }

  protected setQuery(q: string): void {
    this.searchText.set(q);
    this.pageIndex.set(0);
    this.cancelPendingSearch();
    this.searchTimer = setTimeout(() => this.applySearch(), SEARCH_DEBOUNCE_MS);
  }

  protected setRole(roles: string[]): void {
    this.updateParams({ role: roles.length ? roles.join(',') : null, page: null });
  }

  protected setStatus(statuses: string[]): void {
    this.updateParams({ status: statuses.length ? statuses.join(',') : null, page: null });
  }

  protected onStatusFilterChange(selection: GenericFilterSelection): void {
    this.setStatus([...(selection['status'] ?? [])]);
  }

  protected setPage(index: number): void {
    this.updateParams({ page: index > 0 ? String(index + 1) : null });
  }

  protected setPageSize(size: number): void {
    // Both in one navigation: the kit also emits `pageChange(0)`, and two merged navigations
    // against the same URL would leave the later one's params and a stale `?page=`.
    this.pageIndex.set(0);
    this.updateParams({ size: size === PAGE_SIZE.list ? null : String(size), page: null });
  }

  protected onAction(user: AdminUser, item: GenericMenuItem): void {
    if (item.id === 'profile') {
      void this.router.navigateByUrl(this.profilePath(user.publicRef ?? user.id));
    } else if (item.id === 'access') {
      if (!this.perms.can('readOrganizationAccess')) return;
      void this.router.navigateByUrl(
        this.scopedPath(`/admin/users/${encodeURIComponent(user.id)}/access`),
      );
    } else if (item.id === 'role') {
      if (!this.perms.canChangeUserRole(user)) return;
      this.creating.set(false);
      this.roleUser.set(user);
    } else if (item.id === 'delete') {
      if (!this.perms.canDeactivateUser(user)) return;
      this.deleteTarget.set({
        id: user.id,
        email: user.email,
        name: `${user.firstNames} ${user.lastNames}`,
      });
    }
  }

  protected openCreate(): void {
    this.roleUser.set(null);
    this.creating.set(true);
  }

  protected onUserCreated(): void {
    this.creating.set(false);
    this.users.reload();
  }

  protected onUserDeleted(): void {
    this.deleteTarget.set(null);
    this.users.reload();
  }

  protected onRoleSaved(): void {
    this.closeRole();
    this.users.reload();
  }

  /**
   * Closes the role drawer. The menu item that opened it is gone by then, so the focus goes back
   * to the menu button of the same row instead of falling to the page body.
   */
  protected closeRole(): void {
    const id = this.roleUser()?.id;
    this.roleUser.set(null);
    if (!id) return;
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(`generic-dropdown[data-user-id="${CSS.escape(id)}"] button`)
          ?.focus(),
      { injector: this.injector },
    );
  }

  private updateParams(patch: ParamsPatch): void {
    void this.router.navigate([], {
      queryParams: patch,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected scopedPath(path: string): string {
    return scopeOrganizationPath(organizationPathPrefix(this.router.url), path);
  }

  protected profilePath(userId: string): string {
    return this.scopedPath(`/profile/public/${encodeURIComponent(userId)}`);
  }

  /** Writes the typed query to the URL once, after the pause (or from the clear button). */
  private applySearch(): void {
    this.cancelPendingSearch();
    const query = this.searchText().trim();
    if (query === this.appliedQuery) {
      return;
    }
    this.appliedQuery = query;
    this.debouncedQuery.set(query);
    this.updateParams({ q: query || null, page: null });
  }

  private cancelPendingSearch(): void {
    clearTimeout(this.searchTimer);
    this.searchTimer = undefined;
  }
}
