import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import {
  GenericBadge,
  GenericCard,
  GenericInput,
  GenericPagination,
  GenericSelect,
  GenericSelectOption,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import {
  PAGE_SIZE,
  PAGE_SIZE_OPTIONS,
  parsePageSize,
  persistedPageSize,
} from '../../../../../../core/pagination';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { RegionalFormatService } from '../../../../../../core/format';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { formatPercent, formatUsd, percentOf } from '../../data-access/decimal-usd';
import { ConsumptionProblem, toConsumptionProblem } from '../../data-access/consumption-error';
import {
  ConsumptionFilters,
  CredentialFunds,
  CredentialsQuery,
  normalizeConsumptionFilters,
  ProviderConsumption,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';
import { ConsumptionPageHeadComponent } from '../../ui/consumption-page-head/consumption-page-head.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { KeyFundsDrawerComponent } from '../../ui/key-funds-drawer/key-funds-drawer.component';
import {
  ProviderBalanceListComponent,
  ProviderBalanceRow,
  ProviderSortField,
} from '../../ui/provider-balance-list/provider-balance-list.component';
import {
  KeyFundsRequest,
  KeyFundsTableComponent,
} from '../../ui/key-funds-table/key-funds-table.component';
import { GLOBAL_SCOPE } from '../../../09-llm-providers/data-access/llm-provider.models';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { readConfiguredDefaultViewMode } from '../../../../../../core/utils/persisted-view-mode.util';
import { todayIsoDate } from '../../../../utils/date-range.util';

/** A provider as the table and the cards show it: every amount already formatted once. */
export interface ProviderView extends ProviderBalanceRow {
  /** "2 keys · US$ 0,08 sin key": what the provider adds up, and its usage that has no balance. */
  keysSummary: string;
}

type SortDirection = 'asc' | 'desc';

const DEFAULT_SORT = 'name-asc';

/**
 * Order of the keys table that matches an order of the providers, by field. The fields the keys
 * do not have (status, % consumed) are left out: with them the keys keep their own order.
 */
const KEY_SORT_FIELDS: Readonly<Record<string, string>> = {
  name: 'key',
  funded: 'funded',
  consumed: 'consumed',
  remaining: 'remaining',
  periodSpent: 'periodSpent',
  lastUpdate: 'lastMovement',
};

/** The order of the keys that matches `sort` of the providers, or null when there is none. */
function keySortFor(sort: string): string | null {
  const { field, direction } = parseSort(sort);
  const keyField = KEY_SORT_FIELDS[field];
  return keyField ? `${keyField}-${direction}` : null;
}

/** How long the search waits before it updates the URL and the server-side credential query. */
export const SEARCH_DEBOUNCE_MS = 350;

/** Splits `funded-desc` into its field and direction; anything but `desc` is ascending. */
function parseSort(sort: string): { field: string; direction: SortDirection } {
  const cut = sort.lastIndexOf('-');
  const field = cut > 0 ? sort.slice(0, cut) : sort;
  return { field, direction: sort.slice(cut + 1) === 'desc' ? 'desc' : 'asc' };
}

/** The value a provider is ordered by under a sort field: text for names, numbers otherwise. */
function sortValue(item: ProviderConsumption, field: string): string | number {
  switch (field) {
    case 'name':
      return item.displayName;
    case 'funded':
      return Number(item.fundedUsd) || 0;
    case 'consumed':
      return Number(item.consumedUsd) || 0;
    case 'remaining':
      return Number(item.remainingUsd) || 0;
    case 'consumedPct':
      return percentOf(item.consumedUsd, item.fundedUsd) ?? 0;
    case 'periodSpent':
      return Number(item.periodSpentUsd) || 0;
    case 'status':
      return item.liveStatus;
    case 'lastUpdate':
      return item.lastFundsUpdate ? new Date(item.lastFundsUpdate.at).getTime() || 0 : 0;
    default:
      return 0;
  }
}

/**
 * Administration screen: Balance per provider.
 * Route: /admin/ai-consumption/providers
 *
 * Since 4.17.0 the balance is kept per key, so a provider's money is the sum of its global and
 * course keys: the providers above are the subtotals, and the keys below carry the balance, with
 * "Agregar saldo" and "Corregir saldo" on each one. A provider's usage without a key (older
 * calls) is shown apart, since it has no balance to come off. "Gasto del período" is what the
 * keys spent between the dates of the filter (the current month by default), per key and summed
 * by provider; the balances do not depend on it. The view (`view=cards`), period (`from`, `to`),
 * search, status and sort filters live in the URL. The search box filters both lists, providers
 * and keys, and says so; the order picked for the providers also orders the keys, which can then
 * be reordered on their own column titles.
 */
@Component({
  selector: 'app-consumption-providers-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericBadge,
    GenericCard,
    GenericInput,
    GenericPagination,
    GenericSelect,
    GenericTitle,
    GenericViewToggle,
    ConsumptionPageHeadComponent,
    TPipe,
    ConsumptionStateComponent,
    HelpHintComponent,
    KeyFundsDrawerComponent,
    KeyFundsTableComponent,
    ProviderBalanceListComponent,
  ],
  template: `
    <section class="providers-page" aria-labelledby="providers-page-title">
      <app-consumption-page-head>
        <generic-title id="providers-page-title" [level]="1">
          {{ 'admin.aiConsumption.providers.title' | t }}
        </generic-title>
        <app-help-hint [topic]="help.balanceByProvider" />
        <div
          filters
          class="filter-controls"
          role="search"
          [attr.aria-label]="'admin.aiConsumption.providers.filtersAria' | t"
        >
          <div class="filter-search">
            <generic-input
              type="search"
              [placeholder]="'admin.aiConsumption.providers.filters.searchPlaceholder' | t"
              [ariaLabel]="'admin.aiConsumption.providers.filters.search' | t"
              [value]="searchTerm()"
              (valueChange)="onSearchChange($event)"
            />
          </div>

          <div class="filter-item filter-date">
            <generic-input
              type="date"
              [label]="'admin.aiConsumption.providers.filters.from' | t"
              labelHidden
              [prefix]="'admin.aiConsumption.providers.filters.from' | t"
              [value]="from()"
              [max]="to()"
              (valueChange)="onFromChange($event)"
            />
          </div>

          <div class="filter-item filter-date">
            <generic-input
              type="date"
              [label]="'admin.aiConsumption.providers.filters.to' | t"
              labelHidden
              [prefix]="'admin.aiConsumption.providers.filters.to' | t"
              [value]="to()"
              [min]="from()"
              [max]="today"
              (valueChange)="onToChange($event)"
            />
          </div>

          <!-- With every provider in the same state there is nothing to tell apart. -->
          @if (hasSeveralStatuses()) {
            <div class="filter-item">
              <generic-select
                variant="native"
                [ariaLabel]="'admin.aiConsumption.providers.filters.status' | t"
                [options]="statusOptions()"
                [value]="statusFilter()"
                (valueChange)="onStatusFilterChange($event)"
              />
            </div>
          }

          <div class="filter-item">
            <generic-select
              variant="native"
              [ariaLabel]="'admin.aiConsumption.providers.filters.sort' | t"
              [options]="sortOptions()"
              [value]="sortBy()"
              (valueChange)="onSortChange($event)"
            />
          </div>

          <generic-view-toggle
            [mode]="viewMode()"
            (modeChange)="onViewModeChange($event)"
            [groupLabel]="'admin.aiConsumption.providers.viewMode' | t"
            [cardsLabel]="'admin.aiConsumption.providers.viewCards' | t"
            [listLabel]="'admin.aiConsumption.providers.viewList' | t"
          />
        </div>
      </app-consumption-page-head>

      <app-consumption-state
        [loading]="query.isLoading()"
        [problem]="problem()"
        [empty]="rawItems().length === 0"
        [emptyTitleKey]="'admin.aiConsumption.providers.emptyTitle'"
        [emptyDescriptionKey]="'admin.aiConsumption.providers.emptyDescription'"
        (retry)="query.reload()"
      >
        @if (rawItems().length > 0 && filteredItems().length === 0) {
          <div class="no-results" role="status">
            <p>{{ 'admin.aiConsumption.providers.noFilteredResults' | t }}</p>
          </div>
        } @else if (viewMode() === 'list') {
          <app-provider-balance-list
            [items]="cards()"
            [sort]="sortState()"
            (sortBy)="onColumnSort($event)"
          />
        } @else {
          <div class="cards-grid" role="list">
            @for (item of cards(); track item.providerKey) {
              <generic-card role="listitem" class="provider-card" padding="none">
                <article class="card-content">
                  <header class="card-header">
                    <div class="card-identity">
                      <h2 class="card-title">{{ item.displayName }}</h2>
                      @if (item.displayName.toLowerCase() !== item.providerKey.toLowerCase()) {
                        <span class="provider-key">{{ item.providerKey }}</span>
                      }
                    </div>
                    @if (item.liveStatus === 'LIVE') {
                      <generic-badge tone="success" size="sm">
                        {{ 'admin.aiConsumption.providers.status.live' | t }}
                      </generic-badge>
                    } @else {
                      <generic-badge tone="neutral" size="sm">
                        {{ 'admin.aiConsumption.providers.status.declaredOnly' | t }}
                      </generic-badge>
                    }
                  </header>

                  <dl class="card-metrics">
                    <div class="metric">
                      <dt class="metric-label">
                        {{ 'admin.aiConsumption.providers.cards.funded' | t }}
                      </dt>
                      <dd class="metric-value">{{ item.funded }}</dd>
                    </div>
                    <div class="metric">
                      <dt class="metric-label">
                        {{ 'admin.aiConsumption.providers.cards.consumed' | t }}
                      </dt>
                      <dd class="metric-value">{{ item.consumed }}</dd>
                    </div>
                    <div class="metric">
                      <dt class="metric-label">
                        {{ 'admin.aiConsumption.providers.cards.remaining' | t }}
                      </dt>
                      <dd class="metric-value remaining">{{ item.remaining }}</dd>
                    </div>
                    <div class="metric">
                      <dt class="metric-label">
                        {{ 'admin.aiConsumption.providers.cards.consumedPct' | t }}
                      </dt>
                      <dd class="metric-value">{{ item.consumedPct }}</dd>
                    </div>
                    <div class="metric">
                      <dt class="metric-label">
                        {{ 'admin.aiConsumption.providers.cards.periodSpent' | t }}
                      </dt>
                      <dd class="metric-value">
                        {{ item.periodSpent }}
                        @if (item.periodWithoutKey; as withoutKey) {
                          <span class="period-without-key">{{ withoutKey }}</span>
                        }
                      </dd>
                    </div>
                  </dl>

                  <footer class="card-footer">
                    <div class="update-info">
                      <span class="update-label">
                        {{ 'admin.aiConsumption.providers.cards.lastUpdate' | t }}:
                      </span>
                      <span class="update-value">{{ item.lastUpdate ?? '-' }}</span>
                    </div>
                    <span class="keys-cell">{{ item.keysSummary }}</span>
                  </footer>
                </article>
              </generic-card>
            }
          </div>
        }

        @if (filteredItems().length > pageSizeOptions[0]) {
          <div class="pagination-row">
            <generic-pagination
              appAnnouncePagination
              [noun]="'admin.aiConsumption.providers.pagination.noun' | t"
              [page]="page()"
              [pageSize]="pageSize()"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [total]="filteredItems().length"
              [pageSizeLabel]="'common.pagination.pageSize' | t"
              [navLabel]="'admin.aiConsumption.providers.pagination.nav' | t"
              [previousLabel]="'admin.aiConsumption.providers.pagination.previous' | t"
              [nextLabel]="'admin.aiConsumption.providers.pagination.next' | t"
              [showingLabel]="'admin.aiConsumption.providers.pagination.showing' | t"
              [ofLabel]="'admin.aiConsumption.providers.pagination.of' | t"
              (pageChange)="onPageChange($event)"
              (pageSizeChange)="onPageSizeChange($event)"
            />
          </div>
        }
      </app-consumption-state>

      <section class="keys-section" aria-labelledby="keys-section-title">
        <div class="keys-head">
          <h2 id="keys-section-title" class="section-title">
            {{ 'admin.aiConsumption.keys.title' | t }}
          </h2>
          <app-help-hint [topic]="help.balanceByProvider" />
        </div>
        <app-consumption-state
          [loading]="credentials.isLoading()"
          [problem]="credentialsProblem()"
          [empty]="false"
          (retry)="credentials.reload()"
        >
          <app-key-funds-table
            [items]="allKeys()"
            [total]="credentials.value()?.page?.totalItems ?? allKeys().length"
            [page]="credentials.value()?.page?.number ?? keyPage()"
            [pageSize]="credentials.value()?.page?.size ?? keyPageSize()"
            [sort]="keySort()"
            [query]="credentialsQuery().q"
            [editable]="canEditFunds()"
            (loadRequest)="onKeyLoad($event)"
            (pageChange)="onKeyPageChange($event)"
            (pageSizeChange)="onKeyPageSizeChange($event)"
            (sortChange)="onKeySortChange($event)"
          />
        </app-consumption-state>
      </section>

      <app-key-funds-drawer (fundsUpdated)="onFundsUpdated()" />
    </section>
  `,
  styleUrl: './consumption-providers-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConsumptionProvidersPageComponent {
  private readonly format = inject(RegionalFormatService);
  private readonly service = inject(AiConsumptionService);
  private readonly i18n = inject(I18nPort);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly permissions = inject(PermissionsService);

  /**
   * The global key funds are written with `llm.consumption.write`, a code only the platform pack
   * holds: an organization ADMIN reads the balances without the load and correct actions.
   */
  readonly canEditFunds = computed(() => this.permissions.can('manageAiFunds'));

  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  readonly keyFundsDrawer = viewChild.required(KeyFundsDrawerComponent);

  private readonly queryParamMap = toSignal(this.route.queryParamMap, { requireSync: true });

  /**
   * Text of the search box. It is the local source of truth while the admin types and only
   * follows the URL on external changes, so a resolved navigation never rewrites the field
   * mid-typing (that made the input lose focus after each letter).
   */
  readonly searchTerm = signal('');

  /** Last query written to the URL, so a stale navigation cannot overwrite what is being typed. */
  private appliedSearch = '';

  /** Pending debounce for writing the query into the URL; `undefined` when nothing is pending. */
  private searchTimer: ReturnType<typeof setTimeout> | undefined;

  /**
   * Filter by balance status: `all`, or `DECLARED_ONLY` (the only one llm-service returns today).
   * A deep link to a state the service cannot return falls back to every provider instead of
   * leaving the table empty.
   */
  readonly statusFilter = computed(() => {
    const status = this.queryParamMap().get('status');
    return status === 'DECLARED_ONLY' ? status : 'all';
  });

  /** Sort order */
  readonly sortBy = computed(() => this.queryParamMap().get('sort') ?? DEFAULT_SORT);

  readonly sortState = computed(() => parseSort(this.sortBy()));

  constructor() {
    this.destroyRef.onDestroy(() => this.cancelPendingSearch());
    // The box follows the URL only on external changes (deep link, back/forward). Our own writes
    // are mirrored in `appliedSearch`, so a resolved navigation never overwrites the typing.
    effect(() => {
      const urlSearch = this.queryParamMap().get('search') ?? '';
      if (urlSearch !== this.appliedSearch) {
        this.appliedSearch = urlSearch;
        this.searchTerm.set(urlSearch);
      }
    });
    // A state the service cannot return is removed from the URL, so the filter and the address
    // never disagree (an old ?status=LIVE keeps showing every provider).
    effect(() => {
      const status = this.queryParamMap().get('status');
      if (status && status !== 'DECLARED_ONLY') {
        this.navigate({ status: null });
      }
    });
    // Drop obsolete key filter bookmarks; credential search now uses the shared `search` query.
    effect(() => {
      if (this.queryParamMap().has('key')) {
        this.navigate({ key: null });
      }
    });
  }

  /** Current zero-based page, kept inside the pages the filtered list still has. */
  readonly page = computed(() => {
    const p = parseInt(this.queryParamMap().get('page') ?? '0', 10);
    const requested = Number.isNaN(p) || p < 0 ? 0 : p;
    const lastPage = Math.max(0, Math.ceil(this.filteredItems().length / this.pageSize()) - 1);
    return Math.min(requested, lastPage);
  });

  /** Page size */
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  readonly today = todayIsoDate();

  /** The spending is of the current month by default, as llm-service resolves a missing start. */
  readonly defaultFrom = monthStartIsoDate();

  // A date in the URL that is not a real day falls back to the default instead of reaching the API.
  readonly from = computed(() => validDay(this.queryParamMap().get('from')) ?? this.defaultFrom);
  readonly to = computed(() => validDay(this.queryParamMap().get('to')) ?? this.today);

  /** Period of "Gasto del período", for the providers and the keys; the balances ignore it. */
  readonly filters = computed<ConsumptionFilters>(() =>
    normalizeConsumptionFilters({ from: this.from(), to: this.to(), includeNonAi: false }),
  );

  readonly keyPage = computed(() => this.nonNegativeQueryInt('keys_page', 0));
  readonly keyPageSize = computed(() => {
    return parsePageSize(this.queryParamMap().get('keys_size'), PAGE_SIZE.dense);
  });
  readonly keySort = computed(() => {
    const sort = this.queryParamMap().get('keys_sort') ?? 'key-asc';
    return /^(key|funded|consumed|remaining|periodSpent|lastMovement)-(asc|desc)$/.test(sort)
      ? sort
      : 'key-asc';
  });
  /** Search applied to the keys: the one in the URL, written after the typing pause. */
  private readonly keySearch = computed(() => (this.queryParamMap().get('search') ?? '').trim());

  /**
   * Query of the keys. It only changes when one of its values does: a URL change that is not about
   * the keys (view, page or status of the providers) must not ask for them again.
   */
  readonly credentialsQuery = computed<CredentialsQuery>(() => ({
    ...this.filters(),
    page: this.keyPage(),
    size: this.keyPageSize(),
    q: this.keySearch(),
    sort: this.keySort(),
  }));

  /** Table by default; `view=cards` in the URL or user default preference when omitted. */
  readonly viewMode = computed<ViewMode>(() => {
    const fromUrl = this.queryParamMap().get('view');
    if (fromUrl === 'cards' || fromUrl === 'list') {
      return fromUrl;
    }
    return readConfiguredDefaultViewMode() ?? 'list';
  });

  readonly query = this.service.providersResource(this.filters);

  readonly rawItems = computed<ProviderConsumption[]>(() =>
    this.query.hasValue() ? (this.query.value()?.items ?? []) : [],
  );

  readonly filteredItems = computed<ProviderConsumption[]>(() => {
    let list = this.rawItems();

    const search = this.searchTerm().trim().toLowerCase();
    if (search) {
      list = list.filter(
        p =>
          p.displayName.toLowerCase().includes(search) ||
          p.providerKey.toLowerCase().includes(search),
      );
    }

    const status = this.statusFilter();
    if (status !== 'all') {
      list = list.filter(p => p.liveStatus === status);
    }

    const { field, direction } = parseSort(this.sortBy());
    const factor = direction === 'asc' ? 1 : -1;
    return [...list].sort((a, b) => {
      const left = sortValue(a, field);
      const right = sortValue(b, field);
      if (typeof left === 'number' && typeof right === 'number') {
        return (left - right) * factor;
      }
      return String(left).localeCompare(String(right)) * factor;
    });
  });

  /** Items alias for backward compatibility */
  readonly items = this.filteredItems;

  readonly paginatedItems = computed<ProviderConsumption[]>(() => {
    const all = this.filteredItems();
    const start = this.page() * this.pageSize();
    return all.slice(start, start + this.pageSize());
  });

  readonly problem = computed<ConsumptionProblem | null>(() => {
    const error = this.query.error();
    return error ? toConsumptionProblem(error) : null;
  });

  /** Global and course keys with their approximate balance. */
  readonly credentials = this.service.credentialsResource(this.credentialsQuery);

  readonly credentialsProblem = computed<ConsumptionProblem | null>(() => {
    const error = this.credentials.error();
    return error ? toConsumptionProblem(error) : null;
  });

  readonly allKeys = computed<CredentialFunds[]>(() =>
    this.credentials.hasValue() ? (this.credentials.value()?.items ?? []) : [],
  );

  /** Whether the providers differ in their balance state: otherwise the state filter has no use. */
  readonly hasSeveralStatuses = computed(
    () => new Set(this.rawItems().map(provider => provider.liveStatus)).size > 1,
  );

  readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'all',
        label: this.i18n.t('admin.aiConsumption.providers.filters.statusAll'),
      },
      {
        value: 'DECLARED_ONLY',
        label: this.i18n.t('admin.aiConsumption.providers.status.declaredOnly'),
      },
    ];
  });

  readonly sortOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'name-asc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortNameAsc'),
      },
      {
        value: 'name-desc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortNameDesc'),
      },
      {
        value: 'funded-desc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortFundedDesc'),
      },
      {
        value: 'consumed-desc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortConsumedDesc'),
      },
      {
        value: 'remaining-desc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortRemainingDesc'),
      },
      {
        value: 'remaining-asc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortRemainingAsc'),
      },
      {
        value: 'periodSpent-desc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortPeriodSpentDesc'),
      },
      {
        value: 'lastUpdate-desc',
        label: this.i18n.t('admin.aiConsumption.providers.filters.sortLastUpdateDesc'),
      },
    ];
  });

  /** Every provider formatted once for the active locale; the table and the cards both read it. */
  readonly cards = computed<ProviderView[]>(() => {
    const locale = this.i18n.locale();
    return this.paginatedItems().map(item => ({
      providerKey: item.providerKey,
      displayName: item.displayName,
      funded: formatUsd(item.fundedUsd, locale),
      consumed: formatUsd(item.consumedUsd, locale),
      remaining: formatUsd(item.remainingUsd, locale),
      consumedPct: formatPercent(percentOf(item.consumedUsd, item.fundedUsd), locale),
      consumedPercent: percentOf(item.consumedUsd, item.fundedUsd),
      periodSpent: formatUsd(item.periodSpentUsd ?? '0', locale),
      periodWithoutKey: this.periodWithoutKey(item, locale),
      liveStatus: item.liveStatus,
      lastUpdate: item.lastFundsUpdate ? this.format.dateTime(item.lastFundsUpdate.at) : null,
      keysSummary: this.keysSummary(item, locale),
    }));
  });

  onViewModeChange(mode: ViewMode): void {
    this.navigate({ view: mode === 'cards' ? 'cards' : null });
  }

  /** Providers filter immediately; the URL and server-side credential query update after a pause. */
  onSearchChange(search: string): void {
    this.searchTerm.set(search);
    this.cancelPendingSearch();
    this.searchTimer = setTimeout(() => this.applySearch(), SEARCH_DEBOUNCE_MS);
  }

  onStatusFilterChange(status: string): void {
    this.navigate({ status: status !== 'all' ? status : null, page: null });
  }

  /**
   * Orders the providers and, when the keys have the same field, the keys too: one order picked,
   * one order on the whole screen. An order only the providers have leaves the keys as they are.
   */
  onSortChange(sort: string): void {
    const keySort = keySortFor(sort);
    this.navigate({
      sort: sort !== DEFAULT_SORT ? sort : null,
      page: null,
      ...(keySort ? { keys_sort: keySort === 'key-asc' ? null : keySort, keys_page: null } : {}),
    });
  }

  /** A click on a column title: ascending first, flipped when it already orders the list. */
  onColumnSort(field: ProviderSortField): void {
    const current = this.sortState();
    const direction = current.field === field && current.direction === 'asc' ? 'desc' : 'asc';
    this.onSortChange(`${field}-${direction}`);
  }

  onPageChange(page: number): void {
    this.navigate({ page: page > 0 ? String(page) : null });
  }

  onPageSizeChange(size: number): void {
    this.pageSize.set(size);
    this.navigate({ page: null });
  }

  onKeyPageChange(page: number): void {
    this.navigate({ keys_page: page > 0 ? String(page) : null });
  }

  onKeyPageSizeChange(size: number): void {
    this.navigate({ keys_size: size === PAGE_SIZE.dense ? null : String(size), keys_page: null });
  }

  onKeySortChange(sort: string): void {
    this.navigate({ keys_sort: sort === 'key-asc' ? null : sort, keys_page: null });
  }

  /** A new start, never after today; the end moves with it when it would be left before. */
  onFromChange(value: string): void {
    if (!value) {
      return;
    }
    const from = value > this.today ? this.today : value;
    this.navigate({ from, to: from > this.to() ? from : this.to() });
  }

  /** A new end, never after today; the start moves with it when it would be left after. */
  onToChange(value: string): void {
    if (!value) {
      return;
    }
    const to = value > this.today ? this.today : value;
    this.navigate({ from: to < this.from() ? to : this.from(), to });
  }

  /**
   * "Agregar saldo" or "Corregir saldo" on a key: the admin loads global and course keys alike
   * through the consumption API.
   *
   * @param request the key and the picked load
   */
  onKeyLoad(request: KeyFundsRequest): void {
    const { credential, kind } = request;
    this.keyFundsDrawer().openFor(
      {
        scope: GLOBAL_SCOPE,
        credentialId: credential.credentialId,
        displayName: credential.displayName,
        funds: credential,
      },
      kind,
    );
  }

  /** A key changed: its provider's subtotal changed with it. */
  onFundsUpdated(): void {
    this.credentials.reload();
    this.query.reload();
  }

  private keysSummary(item: ProviderConsumption, locale: string): string {
    const count = item.keys ?? 0;
    const keys = this.i18n.t(
      count === 1
        ? 'admin.aiConsumption.providers.keysOne'
        : 'admin.aiConsumption.providers.keysMany',
      { count },
    );
    const withoutKey = item.withoutKeyUsd;
    if (!withoutKey || Number(withoutKey) <= 0) {
      return keys;
    }
    return this.i18n.t('admin.aiConsumption.providers.keysWithoutKey', {
      keys,
      amount: formatUsd(withoutKey, locale),
    });
  }

  /** "+ US$ 0,02 sin key" when the provider also spent without a key in the period. */
  private periodWithoutKey(item: ProviderConsumption, locale: string): string | null {
    const amount = item.periodWithoutKeyUsd;
    if (!amount || Number(amount) <= 0) {
      return null;
    }
    return this.i18n.t('admin.aiConsumption.providers.periodWithoutKey', {
      amount: formatUsd(amount, locale),
    });
  }

  /** Writes the typed query to the URL once, after the pause. */
  private applySearch(): void {
    this.cancelPendingSearch();
    const query = this.searchTerm().trim();
    if (query === this.appliedSearch) {
      return;
    }
    this.appliedSearch = query;
    this.navigate({ search: query || null, page: null, keys_page: null });
  }

  private cancelPendingSearch(): void {
    clearTimeout(this.searchTimer);
    this.searchTimer = undefined;
  }

  /** Keeps the view and the filter in the URL, without a new history entry per click. */
  private navigate(queryParams: Record<string, string | null>): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  private nonNegativeQueryInt(name: string, fallback: number): number {
    const value = Number.parseInt(this.queryParamMap().get(name) ?? '', 10);
    return Number.isInteger(value) && value >= 0 ? value : fallback;
  }
}

/** First day of the month of `now`, `yyyy-MM-dd` in local time. */
function monthStartIsoDate(now: Date = new Date()): string {
  return todayIsoDate(new Date(now.getFullYear(), now.getMonth(), 1));
}

/** The value when it is a real `yyyy-MM-dd` day, else null. */
function validDay(value: string | null): string | null {
  return value && /^\d{4}-\d{2}-\d{2}$/.test(value) && !Number.isNaN(Date.parse(value))
    ? value
    : null;
}
