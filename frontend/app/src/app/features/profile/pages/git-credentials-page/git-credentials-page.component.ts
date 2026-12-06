import { HttpResourceRef } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  Injector,
  runInInjectionContext,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { forkJoin, map, Observable, switchMap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCombobox,
  GenericConfirmModal,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  type GenericComboboxOption,
  type GenericSelectOption,
  GenericSkeleton,
  type GenericTabItem,
  GenericTabs,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { userErrorMessage } from '../../../../core/http/user-error-message';
import { LocalDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  MAX_PAGE_SIZE,
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  persistedPageSize,
} from '../../../../core/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import type { ApiResponse, PaginatedResponse } from '../../../../core/models';
import {
  GitCredential,
  GitCredentialActivity,
  GitCredentialActivityAction,
  GitCredentialActivityOutcome,
  GitCredentialFilters,
  GitCredentialGroup,
  GitCredentialMetadataPatch,
  GitCredentialRevocationResult,
  GitCredentialRevocationSelector,
  GitCredentialSort,
  GitCredentialStatus,
  GitCredentialSummary,
  gitCredentialActivityActionKey,
  gitCredentialActivityOutcomeKey,
} from '../../data-access/git-credentials.models';
import { GitCredentialsService } from '../../data-access/git-credentials.service';
import { PROFILE_HELP_TOPICS } from '../../help-topics';
import { GitActivityTableComponent } from '../../ui/git-credentials/git-activity-table.component';
import { GitCredentialDetailDrawerComponent } from '../../ui/git-credentials/git-credential-detail-drawer.component';
import { GitCredentialFiltersComponent } from '../../ui/git-credentials/git-credential-filters.component';
import { GitGroupAssignComponent } from '../../ui/git-credentials/git-group-assign.component';
import { GitHistoryFiltersComponent } from '../../ui/git-credentials/git-history-filters.component';
import {
  historyPeriodRange,
  type HistoryPeriod,
} from '../../ui/git-credentials/git-history-period';
import {
  GROUP_PICKER_ALL,
  GROUP_PICKER_NONE,
} from '../../ui/git-credentials/git-group-picker.component';

const PICKER_PAGE_SIZE = 8;
const MAX_SELECTION = 100;
const SEARCH_DEBOUNCE_MS = 300;

/** Scoped in-app route of the challenge, only for an accessible challenge. */
function buildChallengeHref(
  credential: GitCredential,
  organizationSlug: string | null,
): string | null {
  if (!credential.challengeAccessible || !credential.challengeId) {
    return null;
  }
  const path = `/challenges/practical/edit/${encodeURIComponent(credential.challengeId)}`;
  return organizationSlug ? `/o/${organizationSlug}${path}` : path;
}

type ConfirmState =
  | { readonly kind: 'reduce'; readonly credential: GitCredential }
  | { readonly kind: 'revoke'; readonly credential: GitCredential }
  | { readonly kind: 'revokeSelected' }
  | { readonly kind: 'revokeAll' };

/** Destroys a resource ref when the test double provides it; the real one always does. */
interface Destroyable {
  destroy?: () => void;
}

function destroyResource(ref: unknown): void {
  if (typeof ref === 'object' && ref !== null) {
    (ref as Destroyable).destroy?.();
  }
}

/**
 * Profile → My Git credentials. It only manages credentials created from a challenge clone
 * drawer: there is no issuance here, no secret reveal and no expiration editor.
 */
@Component({
  selector: 'app-git-credentials-page',
  standalone: true,
  imports: [
    ErrorStateComponent,
    GenericButton,
    GenericCallout,
    GenericCombobox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericTabs,
    GenericTable,
    GenericTableCell,
    GitActivityTableComponent,
    GitCredentialDetailDrawerComponent,
    GitCredentialFiltersComponent,
    GitGroupAssignComponent,
    GitHistoryFiltersComponent,
    HelpHintComponent,
    PageComponent,
    LocalDateTimePipe,
    RouterLink,
    TPipe,
  ],
  templateUrl: './git-credentials-page.component.html',
  styleUrl: './git-credentials-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitCredentialsPageComponent {
  private readonly service = inject(GitCredentialsService);
  private readonly permissions = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly helpTopics = PROFILE_HELP_TOPICS;
  readonly canRead = computed(() => this.permissions.can('viewPersonalGitCredentials'));
  readonly canWrite = computed(() => this.permissions.can('manageChallengeGitAuthorizations'));
  private readonly hasOrganization = computed(() => this.tokenStore.organizationId() != null);

  readonly skeletons = Array.from({ length: PAGE_SIZE.list }, (_, index) => index);
  readonly tab = signal<string>('credentials');
  readonly pageSize = persistedPageSize(PAGE_SIZE.list, 'profile.gitCredentials.tokens');
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  readonly searchDraft = signal('');
  private readonly search = signal('');
  readonly statusFilter = signal<GitCredentialStatus | ''>('');
  readonly modeFilter = signal<'READ_ONLY' | 'READ_WRITE' | ''>('');
  readonly groupFilter = signal<string>(GROUP_PICKER_ALL);
  readonly challengeFilter = signal<string>('');
  private readonly challengeFilterLabel = signal('');
  readonly sort = signal<GitCredentialSort>('created_at_desc');
  readonly page = signal(0);

  readonly pickerQuery = signal('');
  readonly pickerPage = signal(0);

  /** `authorizationId` the history is narrowed to, or '' for every credential. */
  readonly historyCredential = signal('');
  /** Label of `historyCredential` when it came from the detail, in case it is not among the options. */
  private readonly historyCredentialLabel = signal('');
  readonly historyAction = signal<GitCredentialActivityAction | ''>('');
  readonly historyOutcome = signal<GitCredentialActivityOutcome | ''>('');
  readonly historyPeriod = signal<HistoryPeriod>('all');
  readonly historyFrom = signal('');
  readonly historyTo = signal('');
  readonly historyPage = signal(0);
  readonly historyPageSize = persistedPageSize(PAGE_SIZE.list, 'profile.gitCredentials.history');
  readonly historyPageSizeOptions = PAGE_SIZE_OPTIONS.list;

  readonly detailId = signal<string | null>(null);

  readonly mutationBusy = signal(false);
  readonly mutationError = signal<string | null>(null);
  readonly mutationNotice = signal<string | null>(null);
  readonly selectionNotice = signal<string | null>(null);
  readonly saveNotice = signal<string | null>(null);
  readonly saveError = signal<string | null>(null);
  private readonly savedChallengeLabels = signal<Readonly<Record<string, string>>>({});

  readonly selectedIds = signal<ReadonlySet<string>>(new Set());

  private readonly injector = inject(Injector);
  /** Bumped on every account/org change; late callbacks and old resources belong to older values. */
  private readonly generation = signal(0);
  private readonly contextKey = computed(
    () => `${this.tokenStore.organizationId() ?? 'platform'}:${this.auth.currentUser()?.id ?? ''}`,
  );
  private lastContext = '';

  readonly filters = computed<GitCredentialFilters | undefined>(() => {
    if (!this.canLoad()) {
      return undefined;
    }
    const group = this.groupFilter();
    return {
      q: this.search().trim() || undefined,
      status: this.statusFilter() || undefined,
      accessMode: this.modeFilter() || undefined,
      challengeId: this.challengeFilter() || undefined,
      groupId: group !== GROUP_PICKER_ALL && group !== GROUP_PICKER_NONE ? group : undefined,
      ungrouped: group === GROUP_PICKER_NONE ? true : undefined,
      sort: this.sort(),
      page: this.page(),
      pageSize: this.pageSize(),
    };
  });

  private readonly canLoad = computed(() => this.canRead() && this.hasOrganization());

  private readonly credentialsRef = signal<
    HttpResourceRef<PaginatedResponse<GitCredential> | undefined> | undefined
  >(undefined);
  private readonly summaryRef = signal<
    HttpResourceRef<ApiResponse<GitCredentialSummary> | undefined> | undefined
  >(undefined);
  private readonly pickerGroupsRef = signal<
    HttpResourceRef<PaginatedResponse<GitCredentialGroup> | undefined> | undefined
  >(undefined);
  private readonly historyRef = signal<
    HttpResourceRef<PaginatedResponse<GitCredentialActivity> | undefined> | undefined
  >(undefined);
  private readonly detailRef = signal<
    HttpResourceRef<ApiResponse<GitCredential> | undefined> | undefined
  >(undefined);
  private readonly historyCredentialsRef = signal<
    HttpResourceRef<PaginatedResponse<GitCredential> | undefined> | undefined
  >(undefined);

  private resourceView<T>(ref: () => HttpResourceRef<T | undefined> | undefined): {
    isLoading: () => boolean;
    error: () => unknown;
    reload: () => void;
    value: () => T | undefined;
    hasValue: () => boolean;
  } {
    return {
      isLoading: (): boolean => ref()?.isLoading() ?? true,
      error: (): unknown => ref()?.error(),
      reload: (): void => {
        ref()?.reload();
      },
      value: (): T | undefined => ref()?.value(),
      hasValue: (): boolean => ref()?.hasValue() ?? false,
    };
  }

  readonly credentials = this.resourceView(() => this.credentialsRef());
  readonly summary = this.resourceView(() => this.summaryRef());
  readonly pickerGroups = this.resourceView(() => this.pickerGroupsRef());
  readonly history = this.resourceView(() => this.historyRef());
  readonly detailResource = this.resourceView(() => this.detailRef());

  readonly credentialsData = computed(() => this.safeValue(this.credentialsRef())?.data ?? []);
  readonly credentialRows = computed<GenericTableRow[]>(() =>
    this.credentialsData().map(credential => ({
      id: credential.authorizationId,
      deviceLabel: credential.deviceLabel,
      statusCode: credential.status,
      status: this.statusLabel(credential.status),
    })),
  );

  readonly credentialColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'name',
        header: this.i18n.t('profile.gitCredentials.detail.fields.name'),
      },
      {
        key: 'group',
        header: this.i18n.t('profile.gitCredentials.detail.fields.group'),
      },
      {
        key: 'status',
        header: this.i18n.t('profile.gitCredentials.detail.fields.status'),
        dot: (row: GenericTableRow): string | null => this.statusDot(row),
      },
      {
        key: 'challenge',
        header: this.i18n.t('profile.gitCredentials.detail.fields.challenge'),
      },
      {
        key: 'expiresAt',
        header: this.i18n.t('profile.gitCredentials.detail.fields.expiresAt'),
      },
      {
        key: 'actions',
        header: this.i18n.t('kit.table.actions'),
      },
    ];
  });

  statusDot(row: GenericTableRow): string | null {
    const code = row['statusCode'];
    if (code === 'ACTIVE') {
      return 'var(--tpi-success)';
    }
    if (code === 'EXPIRED') {
      return 'var(--tpi-warning)';
    }
    if (code === 'REVOKED') {
      return 'var(--tpi-text-secondary)';
    }
    return null;
  }

  statusLabel(status: GitCredentialStatus): string {
    switch (status) {
      case 'ACTIVE':
        return this.i18n.t('profile.gitCredentials.status.active');
      case 'EXPIRED':
        return this.i18n.t('profile.gitCredentials.status.expired');
      case 'REVOKED':
        return this.i18n.t('profile.gitCredentials.status.revoked');
      default:
        return this.i18n.t('profile.gitCredentials.status.unknown');
    }
  }

  credentialOf(row: GenericTableRow): GitCredential | undefined {
    return this.credentialsData().find(credential => credential.authorizationId === row['id']);
  }

  readonly credentialsTotal = computed(
    () => this.safeValue(this.credentialsRef())?.pagination.totalItems ?? 0,
  );
  readonly summaryData = computed<GitCredentialSummary | null>(
    () => this.safeValue(this.summaryRef())?.data ?? null,
  );
  readonly pickerGroupsData = computed(() => this.safeValue(this.pickerGroupsRef())?.data ?? []);
  readonly pickerGroupsTotal = computed(
    () => this.safeValue(this.pickerGroupsRef())?.pagination.totalItems ?? 0,
  );
  readonly activityData = computed(() => this.safeValue(this.historyRef())?.data ?? []);
  readonly activityTotal = computed(
    () => this.safeValue(this.historyRef())?.pagination.totalItems ?? 0,
  );
  /** Credentials offered by the history "Credencial" filter (the most recent `MAX_PAGE_SIZE`). */
  readonly historyCredentialOptions = computed<GenericComboboxOption[]>(() => {
    this.i18n.lang();
    const options: GenericComboboxOption[] = (
      this.safeValue(this.historyCredentialsRef())?.data ?? []
    ).map(item => ({ value: item.authorizationId, label: item.deviceLabel }));
    const selected = this.historyCredential();
    if (selected && !options.some(option => option.value === selected)) {
      options.unshift({ value: selected, label: this.historyCredentialLabel() || selected });
    }
    return [
      { value: '', label: this.i18n.t('profile.gitCredentials.history.filters.allCredentials') },
      ...options,
    ];
  });
  readonly detailCredential = computed<GitCredential | null>(() => {
    const fresh = this.safeValue(this.detailRef())?.data;
    if (fresh) {
      return fresh;
    }
    const id = this.detailId();
    return id ? (this.credentialsData().find(item => item.authorizationId === id) ?? null) : null;
  });

  private safeValue<T>(ref: HttpResourceRef<T | undefined> | undefined): T | undefined {
    if (!ref || ref.error()) {
      return undefined;
    }
    return ref.value();
  }

  private rebuildResources(): void {
    destroyResource(this.credentialsRef());
    destroyResource(this.summaryRef());
    destroyResource(this.pickerGroupsRef());
    destroyResource(this.historyRef());
    destroyResource(this.detailRef());
    destroyResource(this.historyCredentialsRef());

    runInInjectionContext(this.injector, () => {
      this.credentialsRef.set(this.service.credentialsResource(() => this.filters()));
      this.summaryRef.set(this.service.summaryResource(() => this.canLoad()));
      this.pickerGroupsRef.set(
        this.service.groupsResource(() =>
          this.canLoad() && (this.tab() === 'credentials' || this.detailId() !== null)
            ? {
                q: this.pickerQuery().trim() || undefined,
                page: this.pickerPage(),
                pageSize: PICKER_PAGE_SIZE,
              }
            : undefined,
        ),
      );
      this.historyRef.set(
        this.service.activityResource(() => {
          if (!this.canLoad() || this.tab() !== 'history') {
            return undefined;
          }
          const range = historyPeriodRange(
            this.historyPeriod(),
            this.historyFrom(),
            this.historyTo(),
          );
          return {
            authorizationId: this.historyCredential() || undefined,
            action: this.historyAction() || undefined,
            outcome: this.historyOutcome() || undefined,
            from: range.from,
            to: range.to,
            page: this.historyPage(),
            pageSize: this.historyPageSize(),
          };
        }),
      );
      this.detailRef.set(
        this.service.credentialResource(() =>
          this.canLoad() && this.detailId() ? this.detailId()! : undefined,
        ),
      );
      this.historyCredentialsRef.set(
        this.service.credentialsResource(() =>
          this.canLoad() && this.tab() === 'history'
            ? { sort: 'created_at_desc', page: 0, pageSize: MAX_PAGE_SIZE }
            : undefined,
        ),
      );
    });
  }

  readonly hasHistoryFilters = computed(
    () =>
      this.historyCredential() !== '' ||
      this.historyAction() !== '' ||
      this.historyOutcome() !== '' ||
      this.historyPeriod() !== 'all' ||
      this.historyFrom() !== '' ||
      this.historyTo() !== '',
  );

  readonly hasFilters = computed(
    () =>
      this.search().trim().length > 0 ||
      this.statusFilter() !== '' ||
      this.modeFilter() !== '' ||
      this.groupFilter() !== GROUP_PICKER_ALL ||
      this.challengeFilter() !== '',
  );

  readonly hasPopoverFilters = computed(
    () =>
      this.statusFilter() !== '' ||
      this.modeFilter() !== '' ||
      this.groupFilter() !== GROUP_PICKER_ALL ||
      this.challengeFilter() !== '',
  );

  readonly selectedCount = computed(() => this.selectedIds().size);
  readonly selectedOnPage = computed(() =>
    this.credentialsData().filter(
      item => this.selectedIds().has(item.authorizationId) && this.isSelectable(item),
    ),
  );
  readonly allPageSelected = computed(
    () =>
      this.selectableOnPage().length > 0 &&
      this.selectableOnPage().every(item => this.selectedIds().has(item.authorizationId)),
  );
  readonly selectableOnPage = computed(() =>
    this.credentialsData().filter(item => this.isSelectable(item)),
  );
  readonly selectedIdsList = computed(() => [...this.selectedIds()]);
  readonly activeOrExpiredCount = computed(() => {
    const summary = this.summaryData();
    return summary ? summary.activeCount + summary.expiredCount : 0;
  });

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'credentials', label: this.i18n.t('profile.gitCredentials.tabs.credentials') },
      { id: 'history', label: this.i18n.t('profile.gitCredentials.tabs.history') },
    ];
  });

  readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('profile.gitCredentials.filters.status.all') },
      { value: 'ACTIVE', label: this.i18n.t('profile.gitCredentials.status.active') },
      { value: 'EXPIRED', label: this.i18n.t('profile.gitCredentials.status.expired') },
      { value: 'REVOKED', label: this.i18n.t('profile.gitCredentials.status.revoked') },
    ];
  });

  readonly modeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('profile.gitCredentials.filters.mode.all') },
      { value: 'READ_ONLY', label: this.i18n.t('profile.gitCredentials.mode.readOnly') },
      { value: 'READ_WRITE', label: this.i18n.t('profile.gitCredentials.mode.readWrite') },
    ];
  });

  readonly sortOptions = computed<GenericComboboxOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'created_at_desc',
        label: this.i18n.t('profile.gitCredentials.filters.sort.createdDesc'),
      },
      {
        value: 'created_at_asc',
        label: this.i18n.t('profile.gitCredentials.filters.sort.createdAsc'),
      },
      {
        value: 'last_used_at_desc',
        label: this.i18n.t('profile.gitCredentials.filters.sort.lastUsedDesc'),
      },
      {
        value: 'expires_at_asc',
        label: this.i18n.t('profile.gitCredentials.filters.sort.expiresAsc'),
      },
      {
        value: 'device_label_asc',
        label: this.i18n.t('profile.gitCredentials.filters.sort.nameAsc'),
      },
    ];
  });

  readonly challengeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const options: GenericSelectOption[] = [
      { value: '', label: this.i18n.t('profile.gitCredentials.filters.challenge.all') },
    ];
    const labels = this.savedChallengeLabels();
    const seen = new Set<string>();
    for (const credential of this.credentialsData()) {
      if (
        !credential.challengeAccessible ||
        !credential.challengeId ||
        seen.has(credential.challengeId)
      ) {
        continue;
      }
      seen.add(credential.challengeId);
      options.push({
        value: credential.challengeId,
        label: this.challengeLabel(credential),
      });
    }
    const selected = this.challengeFilter();
    if (selected && !seen.has(selected)) {
      options.push({
        value: selected,
        label:
          this.challengeFilterLabel() ||
          labels[selected] ||
          this.i18n.t('profile.gitCredentials.credential.challengeUnavailable'),
      });
    }
    return options;
  });

  readonly historyActionOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const actions: GitCredentialActivityAction[] = [
      'CREATED',
      'RENAMED',
      'GROUP_CHANGED',
      'ACCESS_REDUCED',
      'REVOKED',
      'GROUP_CREATED',
      'GIT_DISCOVERY',
      'GIT_READ',
      'GIT_WRITE',
      'GIT_AUTHENTICATION',
    ];
    return [
      { value: '', label: this.i18n.t('profile.gitCredentials.history.filters.allActions') },
      ...actions.map(action => ({
        value: action,
        label: this.i18n.t(gitCredentialActivityActionKey(action)),
      })),
    ];
  });

  readonly historyOutcomeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('profile.gitCredentials.history.filters.allOutcomes') },
      ...(['SUCCEEDED', 'REJECTED', 'FAILED'] as const).map(outcome => ({
        value: outcome,
        label: this.i18n.t(gitCredentialActivityOutcomeKey(outcome)),
      })),
    ];
  });

  readonly confirm = signal<ConfirmState | null>(null);
  readonly confirmBusy = computed(() => this.mutationBusy());

  readonly isSelectionDisabled = (row: GenericTableRow): boolean =>
    row['statusCode'] === 'REVOKED' || this.mutationBusy();

  readonly rowSelectionLabel = (row: GenericTableRow): string => {
    const name = typeof row['deviceLabel'] === 'string' ? row['deviceLabel'] : '';
    return this.i18n.t('profile.gitCredentials.credential.select', { name });
  };

  constructor() {
    effect(onCleanup => {
      const draft = this.searchDraft();
      const timer = setTimeout(() => {
        if (this.search() !== draft) {
          this.search.set(draft);
          this.resetListContext();
        }
      }, SEARCH_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });

    effect(() => {
      const key = this.contextKey();
      if (key === this.lastContext) {
        return;
      }
      this.lastContext = key;
      untracked(() => {
        this.generation.update(value => value + 1);
        this.resetForContext();
        this.rebuildResources();
      });
    });

    effect(() => {
      const total = this.credentialsTotal();
      const size = this.pageSize();
      const lastPage = Math.max(0, Math.ceil(total / size) - 1);
      if (!this.credentials.isLoading() && this.page() > lastPage) {
        this.page.set(lastPage);
      }
    });

    effect(() => {
      const total = this.activityTotal();
      const size = this.historyPageSize();
      const lastPage = Math.max(0, Math.ceil(total / size) - 1);
      if (!this.history.isLoading() && this.historyPage() > lastPage) {
        this.historyPage.set(lastPage);
      }
    });
  }

  isSelectable(credential: GitCredential): boolean {
    return credential.status !== 'REVOKED';
  }

  private resetForContext(): void {
    this.searchDraft.set('');
    this.search.set('');
    this.statusFilter.set('');
    this.modeFilter.set('');
    this.groupFilter.set(GROUP_PICKER_ALL);
    this.challengeFilter.set('');
    this.challengeFilterLabel.set('');
    this.sort.set('created_at_desc');
    this.page.set(0);
    this.pickerQuery.set('');
    this.pickerPage.set(0);
    this.historyCredential.set('');
    this.historyCredentialLabel.set('');
    this.historyAction.set('');
    this.historyOutcome.set('');
    this.historyPeriod.set('all');
    this.historyFrom.set('');
    this.historyTo.set('');
    this.historyPage.set(0);
    this.detailId.set(null);
    this.selectedIds.set(new Set());
    this.mutationBusy.set(false);
    this.mutationError.set(null);
    this.mutationNotice.set(null);
    this.selectionNotice.set(null);
    this.saveError.set(null);
    this.saveNotice.set(null);
    this.savedChallengeLabels.set({});
    this.confirm.set(null);
  }

  private resetListContext(): void {
    this.page.set(0);
    this.clearSelection();
  }

  private reloadAll(): void {
    this.credentials.reload();
    this.summary.reload();
    this.pickerGroups.reload();
    if (this.tab() === 'history') {
      this.history.reload();
    }
    if (this.detailId()) {
      this.detailResource.reload();
    }
  }

  setSearch(value: string): void {
    this.searchDraft.set(value);
    this.clearSelection();
  }

  setStatus(value: string): void {
    this.statusFilter.set(value as GitCredentialStatus | '');
    this.resetListContext();
  }

  setMode(value: string): void {
    this.modeFilter.set(value as 'READ_ONLY' | 'READ_WRITE' | '');
    this.resetListContext();
  }

  setGroupFilter(value: string): void {
    this.groupFilter.set(value);
    this.resetListContext();
  }

  setChallengeFilter(value: string): void {
    this.challengeFilter.set(value);
    const label = this.challengeOptions().find(option => option.value === value)?.label ?? '';
    this.challengeFilterLabel.set(label);
    if (value && label) {
      this.savedChallengeLabels.set({ ...this.savedChallengeLabels(), [value]: label });
    }
    this.resetListContext();
  }

  setSort(value: string): void {
    this.sort.set(value as GitCredentialSort);
    this.resetListContext();
  }

  setPage(page: number): void {
    this.page.set(Math.max(0, page));
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  setPickerQuery(value: string): void {
    this.pickerQuery.set(value);
    this.pickerPage.set(0);
  }

  setPickerPage(page: number): void {
    this.pickerPage.set(Math.max(0, page));
  }

  setHistoryCredential(value: string): void {
    this.historyCredential.set(value);
    this.historyCredentialLabel.set('');
    this.historyPage.set(0);
  }

  setHistoryAction(value: string): void {
    this.historyAction.set(value as GitCredentialActivityAction | '');
    this.historyPage.set(0);
  }

  setHistoryOutcome(value: string): void {
    this.historyOutcome.set(value as GitCredentialActivityOutcome | '');
    this.historyPage.set(0);
  }

  setHistoryPeriod(value: HistoryPeriod): void {
    this.historyPeriod.set(value);
    this.historyPage.set(0);
  }

  setHistoryFrom(value: string): void {
    this.historyFrom.set(value);
    this.historyPage.set(0);
  }

  setHistoryTo(value: string): void {
    this.historyTo.set(value);
    this.historyPage.set(0);
  }

  setHistoryPage(page: number): void {
    this.historyPage.set(Math.max(0, page));
  }

  setHistoryPageSize(size: number): void {
    this.historyPageSize.set(size);
    this.historyPage.set(0);
  }

  clearHistoryFilters(): void {
    this.historyCredential.set('');
    this.historyCredentialLabel.set('');
    this.historyAction.set('');
    this.historyOutcome.set('');
    this.historyPeriod.set('all');
    this.historyFrom.set('');
    this.historyTo.set('');
    this.historyPage.set(0);
  }

  clearFilters(): void {
    this.searchDraft.set('');
    this.search.set('');
    this.statusFilter.set('');
    this.modeFilter.set('');
    this.groupFilter.set(GROUP_PICKER_ALL);
    this.challengeFilter.set('');
    this.resetListContext();
  }

  clearPopoverFilters(): void {
    this.statusFilter.set('');
    this.modeFilter.set('');
    this.groupFilter.set(GROUP_PICKER_ALL);
    this.challengeFilter.set('');
    this.resetListContext();
  }

  toggleSelection(id: string, checked: boolean): void {
    const next = new Set(this.selectedIds());
    if (checked) {
      if (next.size >= MAX_SELECTION) {
        this.selectionNotice.set(
          this.i18n.t('profile.gitCredentials.credential.selectionLimit', { max: MAX_SELECTION }),
        );
        return;
      }
      next.add(id);
    } else {
      next.delete(id);
    }
    this.selectionNotice.set(null);
    this.selectedIds.set(next);
  }

  selectPage(): void {
    const next = new Set(this.selectedIds());
    for (const credential of this.selectableOnPage()) {
      if (next.size >= MAX_SELECTION) {
        this.selectionNotice.set(
          this.i18n.t('profile.gitCredentials.credential.selectionLimit', { max: MAX_SELECTION }),
        );
        break;
      }
      next.add(credential.authorizationId);
    }
    this.selectedIds.set(next);
  }

  clearSelection(): void {
    this.selectedIds.set(new Set());
    this.selectionNotice.set(null);
  }

  onSelectionChange(newKeys: string[]): void {
    if (newKeys.length > MAX_SELECTION) {
      this.selectedIds.set(new Set(newKeys.slice(0, MAX_SELECTION)));
      this.selectionNotice.set(
        this.i18n.t('profile.gitCredentials.credential.selectionLimit', {
          max: MAX_SELECTION,
        }),
      );
    } else {
      this.selectedIds.set(new Set(newKeys));
      this.selectionNotice.set(null);
    }
  }

  openDetail(credential: GitCredential): void {
    this.detailId.set(credential.authorizationId);
    this.saveError.set(null);
    this.saveNotice.set(null);
  }

  closeDetail(): void {
    this.detailId.set(null);
    this.saveError.set(null);
    this.saveNotice.set(null);
  }

  /** Opens the History tab narrowed to the credential of the detail, with no other filter. */
  viewCredentialHistory(): void {
    const credential = this.detailCredential();
    if (!credential) {
      return;
    }
    this.clearHistoryFilters();
    this.historyCredential.set(credential.authorizationId);
    this.historyCredentialLabel.set(credential.deviceLabel);
    this.closeDetail();
    this.tab.set('history');
  }

  retryPickerGroups(): void {
    this.pickerGroups.reload();
  }

  retryHistory(): void {
    this.history.reload();
  }

  challengeHref(credential: GitCredential): string | null {
    return buildChallengeHref(credential, this.tokenStore.organizationSlug());
  }

  challengeLabel(credential: GitCredential): string {
    const title = credential.challengeTitle?.trim();
    if (title) {
      return title;
    }
    return this.i18n.t('profile.gitCredentials.credential.openChallenge');
  }

  moveToGroup(targetGroupId: string | null): void {
    const ids = this.selectedIdsList();
    if (ids.length === 0) {
      return;
    }
    const calls = ids.map(id => this.service.updateCredential(id, { groupId: targetGroupId }));
    this.runMutation(
      forkJoin(calls),
      () => {
        this.mutationNotice.set(
          this.i18n.t('profile.gitCredentials.assign.success', { count: ids.length }),
        );
        this.clearSelection();
        this.reloadAll();
      },
      failure => this.mutationError.set(this.errorText(failure)),
    );
  }

  createAndMoveToGroup(name: string): void {
    const trimmed = name.trim();
    if (!trimmed) {
      return;
    }
    const ids = this.selectedIdsList();
    if (ids.length === 0) {
      return;
    }
    this.runMutation(
      this.service
        .createGroup(trimmed)
        .pipe(
          switchMap((response: ApiResponse<GitCredentialGroup>) =>
            forkJoin(
              ids.map(id => this.service.updateCredential(id, { groupId: response.data.groupId })),
            ).pipe(map(() => response.data)),
          ),
        ),
      (group: GitCredentialGroup) => {
        this.mutationNotice.set(
          this.i18n.t('profile.gitCredentials.assign.createSuccess', {
            name: group.name,
            count: ids.length,
          }),
        );
        this.clearSelection();
        this.reloadAll();
      },
      failure => this.mutationError.set(this.errorText(failure)),
    );
  }

  saveMetadata(patch: GitCredentialMetadataPatch): void {
    const credential = this.detailCredential();
    if (!credential || this.mutationBusy()) {
      return;
    }
    this.saveError.set(null);
    this.saveNotice.set(null);
    this.runMutation(
      this.service.updateCredential(credential.authorizationId, patch),
      () => {
        this.saveNotice.set(this.i18n.t('profile.gitCredentials.edit.saved'));
        this.reloadAll();
      },
      failure => this.saveError.set(this.errorText(failure)),
    );
  }

  askReduce(credential: GitCredential): void {
    this.mutationError.set(null);
    this.confirm.set({ kind: 'reduce', credential });
  }

  askRevoke(credential: GitCredential): void {
    this.mutationError.set(null);
    this.confirm.set({ kind: 'revoke', credential });
  }

  askRevokeSelected(): void {
    if (this.selectedCount() === 0) {
      return;
    }
    this.mutationError.set(null);
    this.confirm.set({ kind: 'revokeSelected' });
  }

  askRevokeAll(): void {
    this.mutationError.set(null);
    this.confirm.set({ kind: 'revokeAll' });
  }

  cancelConfirm(): void {
    if (this.mutationBusy()) {
      return;
    }
    this.confirm.set(null);
  }

  confirmTitle(): string {
    this.i18n.lang();
    const state = this.confirm();
    switch (state?.kind) {
      case 'reduce':
        return this.i18n.t('profile.gitCredentials.reduce.title');
      case 'revoke':
        return this.i18n.t('profile.gitCredentials.revoke.title');
      case 'revokeSelected':
        return this.i18n.t('profile.gitCredentials.revokeSelected.title');
      case 'revokeAll':
        return this.i18n.t('profile.gitCredentials.revokeAll.title');
      default:
        return '';
    }
  }

  confirmMessage(): string {
    this.i18n.lang();
    const state = this.confirm();
    switch (state?.kind) {
      case 'reduce':
        return this.i18n.t('profile.gitCredentials.reduce.message');
      case 'revoke':
        return this.i18n.t('profile.gitCredentials.revoke.message');
      case 'revokeSelected':
        return this.i18n.t('profile.gitCredentials.revokeSelected.message', {
          count: this.selectedCount(),
        });
      case 'revokeAll':
        return this.i18n.t('profile.gitCredentials.revokeAll.message', {
          count: this.activeOrExpiredCount(),
        });
      default:
        return '';
    }
  }

  confirmLabel(): string {
    this.i18n.lang();
    const kind = this.confirm()?.kind;
    switch (kind) {
      case 'reduce':
        return this.i18n.t('profile.gitCredentials.reduce.confirm');
      case 'revoke':
        return this.i18n.t('profile.gitCredentials.revoke.confirm');
      case 'revokeSelected':
        return this.i18n.t('profile.gitCredentials.revoke.selectedAction');
      case 'revokeAll':
        return this.i18n.t('profile.gitCredentials.revoke.allAction');
      default:
        return this.i18n.t('common.actions.confirm');
    }
  }

  runConfirmed(): void {
    const state = this.confirm();
    if (!state || this.mutationBusy()) {
      return;
    }
    switch (state.kind) {
      case 'reduce': {
        this.runMutation(this.service.reduceAccess(state.credential.authorizationId), () => {
          this.mutationNotice.set(this.i18n.t('profile.gitCredentials.reduce.done'));
          this.confirm.set(null);
          this.reloadAll();
        });
        return;
      }
      case 'revoke': {
        this.runMutation(this.service.revokeCredential(state.credential.authorizationId), () => {
          this.mutationNotice.set(
            this.i18n.t('profile.gitCredentials.revokeSelected.done', { count: 1 }),
          );
          this.confirm.set(null);
          this.reloadAll();
        });
        return;
      }
      case 'revokeSelected': {
        const selector: GitCredentialRevocationSelector = {
          scope: 'SELECTED',
          authorizationIds: this.selectedIdsList(),
        };
        this.runMutation(this.service.revokeCredentials(selector), result => {
          this.applyRevocationNotice(result.data);
          this.clearSelection();
          this.confirm.set(null);
          this.reloadAll();
        });
        return;
      }
      case 'revokeAll': {
        this.runMutation(this.service.revokeCredentials({ scope: 'ALL' }), result => {
          this.applyRevocationNotice(result.data);
          this.clearSelection();
          this.confirm.set(null);
          this.reloadAll();
        });
        return;
      }
    }
  }

  private applyRevocationNotice(result: GitCredentialRevocationResult): void {
    const parts: string[] = [];
    if (result.revokedCount > 0) {
      parts.push(
        this.i18n.t('profile.gitCredentials.revokeSelected.done', {
          count: result.revokedCount,
        }),
      );
    }
    if (result.cancelledBootstrapCount > 0) {
      parts.push(
        this.i18n.t('profile.gitCredentials.revoke.bootstrapCancelled', {
          count: result.cancelledBootstrapCount,
        }),
      );
    }
    this.mutationNotice.set(
      parts.length > 0 ? parts.join(' ') : this.i18n.t('profile.gitCredentials.revoke.none'),
    );
  }

  private runMutation<T>(
    request: Observable<T>,
    onSuccess: (result: T) => void,
    onError?: (failure: unknown) => void,
  ): void {
    if (this.mutationBusy()) {
      return;
    }
    this.mutationBusy.set(true);
    this.mutationError.set(null);
    this.mutationNotice.set(null);
    const generation = this.generation();
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: result => {
        if (generation !== this.generation()) {
          return;
        }
        this.mutationBusy.set(false);
        onSuccess(result);
      },
      error: (failure: unknown) => {
        if (generation !== this.generation()) {
          return;
        }
        this.mutationBusy.set(false);
        if (onError) {
          onError(failure);
        } else {
          this.mutationError.set(this.errorText(failure));
        }
      },
    });
  }

  private errorText(failure: unknown): string {
    return userErrorMessage(
      failure,
      this.i18n,
      this.i18n.t('profile.gitCredentials.feedback.error'),
    );
  }
}
