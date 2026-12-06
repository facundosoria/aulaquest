import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import {
  GenericInput,
  GenericPagination,
  GenericSearchField,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../../../core/organization/organization-route.util';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { todayIsoDate, weekAgoIsoDate } from '../../../../utils/date-range.util';

import {
  ConsumptionFilters,
  DomainConsumption,
  isAiDomain,
  normalizeConsumptionFilters,
  withAllDomains,
} from '../../data-access/ai-consumption.models';
import { readConfiguredDefaultViewMode } from '../../../../../../core/utils/persisted-view-mode.util';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { toConsumptionProblem } from '../../data-access/consumption-error';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';
import { ConsumptionPageHeadComponent } from '../../ui/consumption-page-head/consumption-page-head.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { DomainsRankingCardsComponent } from '../../ui/domains-ranking-cards/domains-ranking-cards.component';
import { DomainsRankingTableComponent } from '../../ui/domains-ranking-table/domains-ranking-table.component';

/**
 * Container page for the AI consumption ranking by functional domain.
 * Manages query parameters, 1-week default date filters with validations,
 * unified toolbar with search, date filters and view toggle,
 * contextual help-hint ("i") for estimated amounts,
 * and the domain ranking table/cards, whose detail opens its own page (`domains/:domain`).
 */
@Component({
  selector: 'app-domains-ranking-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericInput,
    GenericPagination,
    GenericSearchField,
    GenericTitle,
    GenericViewToggle,
    HelpHintComponent,
    TPipe,
    ConsumptionPageHeadComponent,
    ConsumptionStateComponent,
    DomainsRankingCardsComponent,
    DomainsRankingTableComponent,
  ],
  template: `
    <section class="domains-ranking-page" aria-labelledby="domains-page-title">
      <app-consumption-page-head>
        <generic-title id="domains-page-title" [level]="1">
          {{ 'admin.aiConsumption.domainsRanking.title' | t }}
        </generic-title>
        <app-help-hint [topic]="help.domainUsage" />
        <div
          filters
          class="toolbar-row"
          role="search"
          [attr.aria-label]="'admin.aiConsumption.domainsRanking.filtersAria' | t"
        >
          <generic-input
            class="filter-from"
            type="date"
            [label]="'admin.aiConsumption.domainsRanking.filterFrom' | t"
            labelHidden
            [prefix]="'admin.aiConsumption.domainsRanking.filterFrom' | t"
            [value]="from()"
            [max]="to()"
            (valueChange)="onFromChange($event)"
          />

          <generic-input
            class="filter-to"
            type="date"
            [label]="'admin.aiConsumption.domainsRanking.filterTo' | t"
            labelHidden
            [prefix]="'admin.aiConsumption.domainsRanking.filterTo' | t"
            [value]="to()"
            [min]="from()"
            [max]="today"
            (valueChange)="onToChange($event)"
          />

          <div class="search-field">
            <generic-search-field
              class="domain-search"
              [label]="'admin.aiConsumption.domainsRanking.searchPlaceholder' | t"
              [placeholder]="'admin.aiConsumption.domainsRanking.searchPlaceholder' | t"
              [value]="searchTerm()"
              (valueChange)="onSearchChange($event)"
            />
          </div>

          <generic-view-toggle
            [mode]="viewMode()"
            (modeChange)="onViewModeChange($event)"
            [groupLabel]="'admin.aiConsumption.domainsRanking.viewMode' | t"
            [cardsLabel]="'admin.aiConsumption.domainsRanking.viewCards' | t"
            [listLabel]="'admin.aiConsumption.domainsRanking.viewList' | t"
          />
        </div>
      </app-consumption-page-head>

      <app-consumption-state
        [loading]="query.isLoading()"
        [problem]="problem()"
        [empty]="usedItems().length === 0"
        [emptyTitleKey]="'admin.aiConsumption.domainsRanking.emptyTitle'"
        [emptyDescriptionKey]="'admin.aiConsumption.domainsRanking.emptyDescription'"
        (retry)="query.reload()"
      >
        <!-- "Consumo por curso" counts attempts and this screen counts calls: the figures differ. -->
        <p class="measure-note">{{ 'admin.aiConsumption.domainsRanking.callsNote' | t }}</p>
        @if (viewMode() === 'list') {
          <app-domains-ranking-table
            [items]="paginatedItems()"
            [filters]="filters()"
            [viewMode]="viewMode()"
            (detailRequested)="openDetail($event)"
          />
        } @else {
          <app-domains-ranking-cards
            [items]="paginatedItems()"
            [filters]="filters()"
            [viewMode]="viewMode()"
            (detailRequested)="openDetail($event)"
          />
        }

        @if (filteredItems().length > pageSizeOptions[0]) {
          <div class="pagination-row">
            <generic-pagination
              appAnnouncePagination
              [noun]="'admin.aiConsumption.domainsRanking.pagination.noun' | t"
              [page]="page()"
              [pageSize]="pageSize()"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [total]="filteredItems().length"
              [pageSizeLabel]="'common.pagination.pageSize' | t"
              [navLabel]="'admin.aiConsumption.domainsRanking.pagination.nav' | t"
              [previousLabel]="'admin.aiConsumption.domainsRanking.pagination.previous' | t"
              [nextLabel]="'admin.aiConsumption.domainsRanking.pagination.next' | t"
              [showingLabel]="'admin.aiConsumption.domainsRanking.pagination.showing' | t"
              [ofLabel]="'admin.aiConsumption.domainsRanking.pagination.of' | t"
              (pageChange)="onPageChange($event)"
              (pageSizeChange)="onPageSizeChange($event)"
            />
          </div>
        }
      </app-consumption-state>
    </section>
  `,
  styleUrl: './domains-ranking-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainsRankingPageComponent {
  private readonly service = inject(AiConsumptionService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  private readonly queryParamMap = toSignal(this.route.queryParamMap, { requireSync: true });

  readonly today = todayIsoDate();
  readonly defaultFrom = weekAgoIsoDate();

  readonly from = computed(() => this.queryParamMap().get('from') ?? this.defaultFrom);
  readonly to = computed(() => this.queryParamMap().get('to') ?? this.today);
  readonly searchTerm = signal<string>(this.queryParamMap().get('q') ?? '');
  readonly viewMode = computed<ViewMode>(() => {
    const v = this.queryParamMap().get('view');
    if (v === 'cards' || v === 'list') {
      return v;
    }
    return readConfiguredDefaultViewMode() ?? 'list';
  });

  readonly filters = computed<ConsumptionFilters>(() => {
    return normalizeConsumptionFilters({
      from: this.from(),
      to: this.to(),
      // Courses without AI still call models (the material search, which is always on, and work
      // made before the course switched AI off): the ranking counts them so nothing is hidden.
      includeNonAi: true,
    });
  });

  readonly query = this.service.domainsResource(this.filters);

  /** Domains with calls, as the service sent them; drives the empty state. */
  readonly usedItems = computed(() =>
    this.query.hasValue() ? (this.query.value()?.items ?? []) : [],
  );

  /** Every domain of the closed list: the ones without usage come in zero, after the rest. */
  readonly items = computed(() => withAllDomains(this.usedItems()));

  readonly filteredItems = computed<readonly DomainConsumption[]>(() => {
    this.i18n.lang();
    const term = this.searchTerm().trim().toLowerCase();
    const all = this.items();
    if (!term) {
      return all;
    }
    return all.filter(item => {
      const label = domainLabel(item.domain, this.i18n).toLowerCase();
      return label.includes(term) || item.domain.toLowerCase().includes(term);
    });
  });

  /** Page size */
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** Current zero-based page (`page` in the URL), kept inside the pages the search still leaves. */
  readonly page = computed(() => {
    const requested = Math.max(0, parseInt(this.queryParamMap().get('page') ?? '0', 10) || 0);
    const lastPage = Math.max(0, Math.ceil(this.filteredItems().length / this.pageSize()) - 1);
    return Math.min(requested, lastPage);
  });

  readonly paginatedItems = computed(() => {
    const start = this.page() * this.pageSize();
    return this.filteredItems().slice(start, start + this.pageSize());
  });

  readonly problem = computed(() => {
    const error = this.query.error();
    return error ? toConsumptionProblem(error) : null;
  });

  /**
   * The detail is its own page, so the browser Back button and the page's back link both work. The
   * query (period, filters, view, search) goes along so the way back restores the ranking as it was.
   * The period is always written: when the list shows its default week the URL has no dates, and
   * the detail would fall back to the default of the service (the month so far).
   */
  openDetail(domain: string): void {
    if (isAiDomain(domain)) {
      // The search box does not write to the URL, so the current term is merged in here.
      const base = scopeOrganizationPath(
        organizationPathPrefix(this.router.url),
        '/admin/ai-consumption/domains',
      );
      void this.router.navigate([base, domain], {
        queryParams: { from: this.from(), to: this.to(), q: this.searchTerm().trim() || null },
        queryParamsHandling: 'merge',
      });
    }
  }

  /** A new search starts again from the first page. */
  onSearchChange(term: string): void {
    this.searchTerm.set(term);
    if (this.queryParamMap().has('page')) {
      this.onPageChange(0);
    }
  }

  onPageChange(page: number): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { page: page > 0 ? String(page) : null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  onPageSizeChange(size: number): void {
    this.pageSize.set(size);
    this.onPageChange(0);
  }

  onViewModeChange(mode: ViewMode): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { view: mode === 'cards' ? 'cards' : null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  onFromChange(value: string): void {
    let val = value;
    if (!val) {
      return;
    }
    if (val > this.today) {
      val = this.today;
    }
    const currentTo = this.to();
    let newTo = currentTo;
    if (val > currentTo) {
      newTo = val;
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        from: val,
        to: newTo,
      },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  onToChange(value: string): void {
    let val = value;
    if (!val) {
      return;
    }
    if (val > this.today) {
      val = this.today;
    }
    const currentFrom = this.from();
    let newFrom = currentFrom;
    if (val < currentFrom) {
      newFrom = val;
    }
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        from: newFrom,
        to: val,
      },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
