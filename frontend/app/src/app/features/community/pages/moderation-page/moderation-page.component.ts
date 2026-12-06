import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Title } from '@angular/platform-browser';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, type Params } from '@angular/router';

import { Observable, filter } from 'rxjs';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericPagination,
  GenericSelect,
  GenericSkeleton,
  GenericTabs,
  type GenericSelectOption,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import {
  COMMUNITY_MAX_PAGE_SIZE,
  COMMUNITY_TABLE_PAGE_SIZES,
  type ModerationActionResponse,
  type ReportItem,
  type ReportStatus,
} from '../../data-access/community.models';
import { describeCommunityFailure } from '../../data-access/community.errors';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { CommunityService } from '../../data-access/community.service';
import { DebouncedSearch, SEARCH_DEBOUNCE_MS } from '../../data-access/debounced-search';
import type { ModerationDecision } from '../../data-access/community.view';
import { ModerationQueueStore } from '../../data-access/moderation-queue.store';
import { ModerationDecisionModalComponent } from '../../ui/moderation-decision-modal/moderation-decision-modal.component';
import { ModerationFiltersComponent } from '../../ui/moderation-filters/moderation-filters.component';
import { ModerationIntroComponent } from '../../ui/moderation-intro/moderation-intro.component';
import { COMMUNITY_HELP_TOPICS } from '../../help-topics';
import { ModerationAuditTableComponent } from '../../ui/moderation-audit-table/moderation-audit-table.component';
import {
  ModerationTableComponent,
  type ModerationRowEvent,
} from '../../ui/moderation-table/moderation-table.component';
import { ModerationAuditStore } from '../../data-access/moderation-audit.store';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import {
  moderationQuery,
  readModerationQuery,
  threadFromModerationQuery,
  type ModerationPlace,
} from '../../data-access/moderation-return';
import { ModeratorsPanelComponent } from './moderators-panel/moderators-panel.component';

/** Sections of the moderation screen. */
type ModerationTab = 'REPORTS' | 'AUDIT' | 'MODERATORS';

/** `?tab=` value of each section; Reportes is the default and leaves the URL clean. */
const TAB_QUERY: Record<ModerationTab, string | null> = {
  REPORTS: null,
  AUDIT: 'auditoria',
  MODERATORS: 'moderadores',
};

/** Statuses of the report select, in the order they are offered. */
const REPORT_STATUSES: readonly ReportStatus[] = ['PENDING', 'RESOLVED', 'DISMISSED'];

/**
 * Moderation tray of a cohort community: the pending, resolved and dismissed reports of
 * its questions, answers and comments, and the decisions a moderator runs on them. The screen
 * has up to three tabs, Reportes, Auditoría and Moderadores, each one only with its
 * permission; the status of the reports is a select inside the first one, so the other tabs
 * never sit beside three report states as if they were a fourth. The tab travels in `?tab=`,
 * so a link (or the old `moderators` route) can open one directly.
 *
 * The permission lives in the page rather than in a route guard: a reader without
 * `canManageReports` reaches the screen and is told there, instead of being redirected
 * to a route that never says why.
 *
 * One list convention is deliberately dropped, and the reviewer should know why: the tray
 * has no cards/list toggle (a report is a decision with a state and three actions, not a
 * browsable card). Its search runs from the second character, once the moderator stops
 * typing for a moment (debounce), and travels to the backend as
 * `search`, next to `status`, `page` and `size`; pressing Enter searches with the term as
 * it stands, however short; there is still no reason filter.
 */
@Component({
  selector: 'app-community-moderation-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    AnnouncePaginationDirective,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericPagination,
    GenericSelect,
    GenericSkeleton,
    GenericTabs,
    ModerationAuditTableComponent,
    ModerationDecisionModalComponent,
    ModerationFiltersComponent,
    ModerationIntroComponent,
    ModerationTableComponent,
    ModeratorsPanelComponent,
    PageComponent,
    TPipe,
  ],
  providers: [ModerationQueueStore, ModerationAuditStore],
  template: `
    <!-- The page header draws the title and the back link to its parent crumb, Comunidad. -->
    <app-page [title]="'community.moderation.title' | t" [titleLevel]="2" [subtitle]="subtitle()">
      <section class="moderation">
        @if (loading()) {
          <div
            class="moderation-loading"
            role="status"
            [attr.aria-label]="'community.moderation.loading' | t"
          >
            <generic-skeleton [lines]="6" />
          </div>
        } @else if (permissionsFailed()) {
          <generic-callout
            tone="danger"
            [title]="'community.moderation.permissionsError.title' | t"
            [live]="true"
          >
            <p class="load-error">{{ 'community.moderation.permissionsError.description' | t }}</p>
            <button genericButton type="button" variant="secondary" (click)="retryPermissions()">
              {{ 'community.moderation.permissionsError.retry' | t }}
            </button>
          </generic-callout>
        } @else if (denied()) {
          <generic-callout
            tone="danger"
            [title]="'community.moderation.denied.title' | t"
            [live]="true"
          >
            {{ 'community.moderation.denied.description' | t }}
          </generic-callout>
        } @else {
          @if (store.isReadOnly()) {
            <generic-callout tone="warning" [title]="'community.errors.readOnly' | t" [live]="true">
              {{ 'community.moderation.readOnlyDescription' | t }}
            </generic-callout>
          }

          @if (loadErrorMessage()) {
            <generic-callout
              tone="danger"
              [title]="'community.moderation.load.title' | t"
              [live]="true"
            >
              <p class="load-error">{{ loadErrorMessage() }}</p>
              <button genericButton type="button" variant="secondary" (click)="reload()">
                {{ 'community.moderation.load.retry' | t }}
              </button>
            </generic-callout>
          }

          <!-- With only the reports there is a single section, and a lone tab would be noise. -->
          @if (hasTabs()) {
            <generic-tabs
              idPrefix="community-moderation"
              [tabs]="tabs()"
              [activeId]="activeTab()"
              (tabChange)="selectTab($event)"
            />
          }

          @if (activeTab() === 'MODERATORS') {
            <div
              class="moderation-panel"
              role="tabpanel"
              [attr.id]="panelId('MODERATORS')"
              [attr.aria-labelledby]="tabId('MODERATORS')"
            >
              <app-community-moderators-panel />
            </div>
          } @else if (activeTab() === 'AUDIT') {
            <div
              class="moderation-panel"
              role="tabpanel"
              [attr.id]="panelId('AUDIT')"
              [attr.aria-labelledby]="tabId('AUDIT')"
            >
              <app-community-moderation-intro
                [text]="'community.moderation.intro.audit' | t"
                [topic]="help.audit"
              />
              <app-community-moderation-audit-table
                [items]="auditStore.items()"
                [loading]="auditStore.isLoading()"
                [total]="auditStore.total()"
                [page]="auditStore.page()"
                [pageSize]="auditStore.pageSize()"
                [actionFilter]="auditStore.action()"
                [moderatorFilter]="auditStore.moderatorUserId()"
                [cohortId]="cohortId()"
                [targetQuery]="auditThreadQuery()"
                [searchValue]="auditSearch.input()"
                [searchTerm]="auditStore.search()"
                [searchFeedback]="auditSearchFeedback()"
                (pageChange)="auditStore.selectPage($event)"
                (pageSizeChange)="auditStore.setPageSize($event)"
                (actionFilterChange)="auditStore.filterByAction($event)"
                (moderatorFilterChange)="auditStore.filterByModerator($event)"
                (searchChange)="auditSearch.change($event)"
                (searchSubmit)="auditSearch.submit($event)"
                (searchClear)="auditSearch.clear()"
                (resetFilters)="resetAuditFilters()"
              />
            </div>
          } @else {
            <app-community-moderation-intro
              [text]="'community.moderation.intro.reports' | t"
              [topic]="help.reports"
            />
            <app-community-moderation-filters
              [searchValue]="reportSearch.input()"
              [searchLabel]="'community.moderation.search.label' | t"
              [searchPlaceholder]="'community.moderation.search.placeholder' | t"
              [clearLabel]="'community.moderation.search.clear' | t"
              [searchFeedback]="reportSearchFeedback()"
              (searchChange)="reportSearch.change($event)"
              (searchSubmit)="reportSearch.submit($event)"
              (searchClear)="reportSearch.clear()"
            >
              <generic-select
                class="moderation-status"
                [label]="'community.moderation.statusFilter.label' | t"
                [options]="statusOptions()"
                [value]="store.status()"
                (valueChange)="selectStatus($event)"
              />
            </app-community-moderation-filters>

            <div
              class="moderation-panel"
              [attr.role]="hasTabs() ? 'tabpanel' : null"
              [attr.id]="panelId('REPORTS')"
              [attr.aria-labelledby]="tabId('REPORTS')"
            >
              @if (filteredOut()) {
                <generic-empty-state
                  [title]="'community.moderation.search.noResultsTitle' | t"
                  [description]="noResultsDescription()"
                >
                  <button
                    action
                    genericButton
                    type="button"
                    variant="secondary"
                    (click)="clearSearch()"
                  >
                    {{ 'community.moderation.search.clear' | t }}
                  </button>
                </generic-empty-state>
              } @else {
                <div class="moderation-list" [attr.aria-busy]="store.isLoading()">
                  <app-community-moderation-table
                    [items]="store.reports()"
                    [status]="store.status()"
                    [pageSize]="store.pageSize()"
                    [loading]="store.isLoading()"
                    [canDecide]="canDecide()"
                    (actionSelected)="onRowAction($event)"
                  />
                </div>
              }
            </div>

            @if (showPagination()) {
              <!-- Full width on purpose: the approved prototype keeps the pager unwrapped, which
                 takes precedence over the centered wrapper of the list-views skill. -->
              <generic-pagination
                appAnnouncePagination
                [total]="store.total()"
                [noun]="'community.moderation.pagination.noun' | t"
                [showingLabel]="'community.moderation.pagination.showing' | t"
                [ofLabel]="'community.moderation.pagination.of' | t"
                [pageSizeLabel]="'community.moderation.pagination.pageSize' | t"
                [navLabel]="'community.moderation.pagination.nav' | t"
                [previousLabel]="'community.moderation.pagination.previous' | t"
                [nextLabel]="'community.moderation.pagination.next' | t"
                [pageLabel]="'community.moderation.pagination.page' | t"
                [pageSize]="store.pageSize()"
                [pageSizeOptions]="pageSizeOptions"
                allowCustomPageSize
                [maxPageSize]="maxPageSize"
                [page]="store.page()"
                (pageChange)="store.selectPage($event)"
                (pageSizeChange)="store.setPageSize($event)"
              />
            }
          }
        }
      </section>
    </app-page>

    <app-community-moderation-decision-modal
      [open]="decision() !== null"
      [decision]="decision() ?? 'hide'"
      [author]="decisionItem()?.targetAuthorDisplayName ?? null"
      [reporter]="decisionItem()?.reporterDisplayName ?? null"
      [quoted]="decisionItem()?.targetExcerpt ?? null"
      [submitting]="submitting()"
      [errorKey]="decisionError()"
      (openChange)="onDecisionOpenChange($event)"
      (confirmed)="confirmDecision($event)"
    />
  `,
  styleUrl: './moderation-page.component.css',
})
export class ModerationPageComponent {
  private readonly document = inject(DOCUMENT);
  private readonly community = inject(CommunityService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly pageTitle = inject(Title);
  private readonly cohortLoader = inject(CommunityCohortLoader);

  /** Store of the tray; the page owns it, so leaving the screen drops the state. */
  protected readonly store = inject(ModerationQueueStore);

  /** Store of the moderation audit logs. */
  protected readonly auditStore = inject(ModerationAuditStore);

  private readonly route = inject(ActivatedRoute);
  /** Whether the last page visibility state was hidden, so we reload only on a return. */
  private wasHidden = this.document.visibilityState === 'hidden';

  /** Tab asked for, by the user or by `?tab=`; it only shows when the caller may see it. */
  private readonly requestedTab = signal<ModerationTab>(
    tabFromQuery(this.route.snapshot.queryParamMap.get('tab')),
  );

  /** Tab on screen: the requested one, or Reportes when the caller lacks its permission. */
  protected readonly activeTab = computed<ModerationTab>(() => {
    const requested = this.requestedTab();
    return this.tabs().some(tab => tab.id === requested) ? requested : 'REPORTS';
  });

  /** The tab row, only rendered when there is more than one section. */
  private readonly tabsRef = viewChild(GenericTabs);

  /** Refresh the reports when the moderator returns; the list never polls in the background. */
  private readonly refreshReportsOnReturn = (): void => {
    if (this.document.visibilityState === 'hidden') {
      this.wasHidden = true;
      return;
    }
    if (this.document.visibilityState !== 'visible' || !this.wasHidden) return;
    this.wasHidden = false;
    if (this.activeTab() !== 'REPORTS' || !this.store.canManageReports()) return;
    this.store.reload();
  };

  /** Cohort the community access guard resolved (`courses/:cohortId/community/moderation`). */
  protected readonly cohortId = this.store.cohortId;

  protected readonly decision = signal<ModerationDecision | null>(null);
  protected readonly decisionItem = signal<ReportItem | null>(null);
  protected readonly submitting = signal(false);
  protected readonly decisionError = signal<string | null>(null);

  /** Toast left behind by a decision, dismissed when the screen goes away. */
  private toastId: string | null = null;

  /** Whether the user has permission to view the audit tab. */
  protected readonly canViewAudit = computed(
    () => this.store.me()?.permissions.canViewAudit === true,
  );

  /** Sections the caller may open, each one behind its own permission. */
  protected readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const items: GenericTabItem[] = [
      { id: 'REPORTS', label: this.i18n.t('community.moderation.tabs.reports') },
    ];
    if (this.canViewAudit()) {
      items.push({ id: 'AUDIT', label: this.i18n.t('community.moderation.tabs.audit') });
    }
    if (this.canAssignModerators()) {
      items.push({ id: 'MODERATORS', label: this.i18n.t('community.moderation.tabs.moderators') });
    }
    return items;
  });

  protected readonly hasTabs = computed(() => this.tabs().length > 1);

  /** Statuses of the reports, picked in the select of the Reportes tab. */
  protected readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return REPORT_STATUSES.map(status => ({
      value: status,
      label: this.i18n.t(`community.moderation.statusFilter.${status.toLowerCase()}`),
    }));
  });

  protected readonly subtitle = computed(() => {
    const name = this.store.cohortCommunity()?.name;
    return name
      ? this.message('community.moderation.subtitleNamed', { cohort: name })
      : this.message('community.moderation.subtitle');
  });

  /** The screen is waiting for the caller's permissions; a failure ends the wait. */
  protected readonly loading = computed(
    () => this.store.permissionsLoading() && !this.store.permissionsError(),
  );

  /**
   * The caller's view of the cohort could not be loaded. It is not a denial: without the
   * permissions the screen cannot tell, so it says so and offers to retry.
   */
  protected readonly permissionsFailed = computed(
    () => !this.loading() && !!this.store.permissionsError(),
  );

  /** The cohort does not grant the caller `canManageReports`. */
  protected readonly denied = computed(
    () => !this.loading() && !this.permissionsFailed() && !this.store.canManageReports(),
  );

  /** Message of the failed list, or an empty string while there is nothing to show. */
  protected readonly loadErrorMessage = computed(() => {
    const error = this.store.pageError();
    if (!error || this.denied()) return '';
    return this.message(describeCommunityFailure(error, 'load'));
  });

  /** Only who may assign moderators is offered the Moderadores tab. */
  protected readonly canAssignModerators = computed(
    () => this.store.me()?.permissions.canAssignModerators === true,
  );

  /** An archived community takes no writes, so no decision is offered. */
  protected readonly canDecide = computed(() => !this.store.isReadOnly());

  /**
   * The pager stays under the reports even with one page, like in the other tabs, so the
   * total is always in sight; only an empty list goes without it.
   */
  protected readonly showPagination = computed(() => this.store.total() > 0);

  protected readonly pageSizeOptions = COMMUNITY_TABLE_PAGE_SIZES;
  protected readonly maxPageSize = COMMUNITY_MAX_PAGE_SIZE;

  protected readonly help = COMMUNITY_HELP_TOPICS;

  /** Pause after the last keystroke before a list searches; kept here for the specs. */
  static readonly SEARCH_DEBOUNCE_MS = SEARCH_DEBOUNCE_MS;

  /** Search field of the Reportes tab: it narrows the reports of the selected status. */
  protected readonly reportSearch = new DebouncedSearch(term => this.store.setSearch(term));

  /** Search field of the Auditoría tab: it narrows the audit entries. */
  protected readonly auditSearch = new DebouncedSearch(term => this.auditStore.setSearch(term));

  /** Status of the reports field while it types: the result count, or the wait for the backend. */
  protected readonly reportSearchFeedback = computed(() =>
    this.searchFeedback(
      this.reportSearch,
      this.store.search(),
      this.store.isLoading(),
      this.store.total(),
      'community.moderation.search.results',
    ),
  );

  /** Status of the audit field while it types: the result count, or the wait for the backend. */
  protected readonly auditSearchFeedback = computed(() =>
    this.searchFeedback(
      this.auditSearch,
      this.auditStore.search(),
      this.auditStore.isLoading(),
      this.auditStore.total(),
      'community.moderation.audit.search.results',
    ),
  );

  /** Description of the empty state shown when the search matched nothing. */
  protected readonly noResultsDescription = computed(() =>
    this.message('community.moderation.search.noResultsDescription', {
      term: this.store.search(),
    }),
  );

  private applyPageTitle(): void {
    this.pageTitle.setTitle(
      `${this.i18n.t('community.moderation.title')} · ${this.i18n.t('community.title')}`,
    );
  }

  /**
   * The tray is empty because of the search, not because the tab has no reports: the two
   * states need different copy, and only this one offers to clear the filter.
   */
  protected readonly filteredOut = computed(
    () =>
      this.store.search().length > 0 &&
      !this.reportSearch.pending() &&
      !this.store.isLoading() &&
      !this.store.pageError() &&
      this.store.total() === 0,
  );

  constructor() {
    this.document.addEventListener('visibilitychange', this.refreshReportsOnReturn);
    inject(DestroyRef).onDestroy(() =>
      this.document.removeEventListener('visibilitychange', this.refreshReportsOnReturn),
    );
    effect(() => {
      this.i18n.lang();
      this.applyPageTitle();
    });
    // The title strategy writes the parent route title after every navigation, also when only
    // a query param changes (the status filter), right after it emits NavigationEnd; the route
    // has no title on purpose, so the page writes its own once that strategy has run.
    this.router.events
      .pipe(
        filter(event => event instanceof NavigationEnd),
        takeUntilDestroyed(),
      )
      .subscribe(() => queueMicrotask(() => this.applyPageTitle()));
    // Like the thread: the page owns its whole tail, Comunidad then Moderación.
    inject(BreadcrumbService).bindPageCrumbs(() => [
      {
        label: this.i18n.t('community.title'),
        path: `/courses/${this.cohortId()}/community`,
      },
      { label: this.i18n.t('community.moderation.title') },
    ]);
    this.restorePlace(readModerationQuery(this.route.snapshot.queryParamMap));
    // The place lives in the address, so the browser's back button returns to the same tab,
    // status, page, search and filters, like the back link of a thread does. It only reacts to
    // the place itself, and never competes with another navigation: opening a thread makes the
    // route guard reload the cohort, and a sync launched then would cancel the thread's route.
    effect(() => {
      const wanted = this.address();
      untracked(() => this.syncAddress(wanted));
    });
    inject(DestroyRef).onDestroy(() => {
      this.reportSearch.cancel();
      this.auditSearch.cancel();
      if (this.toastId) this.toast.dismiss(this.toastId);
    });
  }

  /**
   * Writes the place into the address when it differs from it, replacing the history entry. It
   * waits for the permissions (until then only Reportes is offered, and a `?tab=` would be
   * overwritten) and gives way to any navigation already under way.
   */
  private syncAddress(wanted: Params): void {
    if (this.loading() || this.permissionsFailed() || this.router.getCurrentNavigation()) return;
    const current = this.router.parseUrl(this.router.url).queryParams as Record<string, unknown>;
    const differs = Object.entries(wanted).some(
      ([key, value]) => (value === null ? undefined : String(value)) !== current[key],
    );
    if (!differs) return;
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: wanted,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  /** Opens a tab; the address follows, so a reload or a shared link lands on it. */
  protected selectTab(tab: GenericTabItem): void {
    this.requestedTab.set(tabFromId(tab.id));
  }

  /** Lists the reports of another status; an unknown value from the select is ignored. */
  protected selectStatus(value: string): void {
    const status = REPORT_STATUSES.find(candidate => candidate === value);
    if (status) this.store.selectStatus(status);
  }

  /** ID of the panel a tab controls, or `null` while the tab row is not rendered. */
  protected panelId(tab: ModerationTab): string | null {
    return this.tabsRef()?.panelId(tab) ?? null;
  }

  /** ID of the tab that labels a panel, or `null` while the tab row is not rendered. */
  protected tabId(tab: ModerationTab): string | null {
    return this.tabsRef()?.tabId(tab) ?? null;
  }

  /** Drops the search of the reports and brings the whole status back. */
  protected clearSearch(): void {
    this.reportSearch.clear();
  }

  /** Clears every filter of the audit, the search included. */
  protected resetAuditFilters(): void {
    this.auditSearch.clear();
    this.auditStore.resetFilters();
  }

  /**
   * What a screen reader hears about a search: the wait while it types or loads, then the
   * count; nothing while no search is applied.
   */
  private searchFeedback(
    search: DebouncedSearch,
    applied: string,
    loading: boolean,
    total: number,
    resultsKey: string,
  ): string {
    if (search.pending() && search.applied()) {
      return this.message('community.moderation.search.searching');
    }
    if (!applied) return '';
    if (loading) return this.message('community.moderation.search.searching');
    return this.message(resultsKey, { count: String(total) });
  }

  /** Reloads the cohort permissions without reloading the page. */
  protected retryPermissions(): void {
    const cohortId = this.cohortId();
    if (cohortId) this.cohortLoader.retry(cohortId, null);
  }

  protected reload(): void {
    this.store.reload();
  }

  /** Opens the thread of the report, or asks to confirm a decision first. */
  protected onRowAction(event: ModerationRowEvent): void {
    if (event.action === 'view') {
      // The thread gets where the moderator was, so its back link returns to this same place.
      void this.router.navigateByUrl(
        this.threadPath(event.item, threadFromModerationQuery(this.reportsPlace())),
      );
      return;
    }
    this.decisionError.set(null);
    this.decisionItem.set(event.item);
    this.decision.set(event.action);
  }

  protected onDecisionOpenChange(open: boolean): void {
    if (open) return;
    this.closeDecision();
  }

  /** Runs the confirmed decision and applies it to the loaded tray: the report changed status. */
  protected confirmDecision(reason: string): void {
    const decision = this.decision();
    const item = this.decisionItem();
    // A double click lands before the disabled button is rendered: one decision, one request.
    if (!decision || !item || this.submitting()) return;

    this.submitting.set(true);
    this.decisionError.set(null);

    const request: Observable<ReportItem | ModerationActionResponse> =
      decision === 'dismiss'
        ? this.community.resolveReport(item.id, { status: 'DISMISSED', resolutionNotes: reason })
        : this.community.moderate(item.targetType, item.targetId, {
            action: decision === 'hide' ? 'HIDE' : 'RESTORE',
            reason,
            reportId: item.id,
          });

    request.subscribe({
      next: res => {
        this.submitting.set(false);
        this.closeDecision();
        this.toastId = this.toast.success(this.message(this.toastKey(decision)));
        if ('reportStatus' in res)
          this.store.applyDecision(item, res.reportStatus ?? item.status, res.hidden);
        else this.store.applyDecision(item, res.status, res.targetHidden);
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.decisionError.set(describeCommunityFailure(error, decision));
      },
    });
  }

  private closeDecision(): void {
    this.decision.set(null);
    this.decisionItem.set(null);
    this.decisionError.set(null);
  }

  private toastKey(decision: ModerationDecision): string {
    if (decision === 'hide') return 'community.toast.hidden';
    if (decision === 'restore') return 'community.toast.restored';
    return 'community.toast.dismissed';
  }

  /**
   * Address of the reported content. A question opens its thread. An answer or a comment opens
   * the thread of its question at the content itself: the fragment is the id the thread gives to
   * that answer or comment, and the thread page scrolls to it. When the question is gone
   * (`targetPostId` is null) there is no thread to open, and the feed of the cohort is the
   * closest place.
   *
   * @param item Report of the moderation tray.
   * @param query Query the thread gets: where the moderator was, for its back link.
   * @returns Absolute path of the thread behind the report, with the fragment when it has one.
   */
  private threadPath(item: ReportItem, query: Params): string {
    const cohortId = this.cohortId();
    if (!cohortId) return '/courses';
    const community = ['/courses', cohortId, 'community'];
    if (item.targetType === 'POST') {
      return this.url([...community, 'posts', item.targetId], query);
    }
    if (!item.targetPostId) return this.url(community, {});
    const anchor = item.targetType === 'ANSWER' ? 'answer' : 'comment';
    return this.url(
      [...community, 'posts', item.targetPostId],
      query,
      `${anchor}-${item.targetId}`,
    );
  }

  private url(commands: string[], queryParams: Params, fragment?: string): string {
    return this.router.serializeUrl(
      this.router.createUrlTree(commands, { queryParams, ...(fragment ? { fragment } : {}) }),
    );
  }

  /**
   * The address of the screen as it is now: the tab and, for Reportes and Auditoría, the status,
   * page, search and filters. What does not apply is `null`, which removes it from the address.
   */
  private readonly address = computed<Params>(() => {
    const tab = this.activeTab();
    let place: ModerationPlace | null = null;
    if (tab === 'REPORTS') place = this.reportsPlace();
    if (tab === 'AUDIT') place = this.auditPlace();
    return {
      status: null,
      page: null,
      search: null,
      action: null,
      moderator: null,
      ...(place ? moderationQuery(place) : {}),
      tab: TAB_QUERY[tab],
    };
  });

  /** Where the moderator is in the Auditoría tab: page, search and filters. */
  private readonly auditPlace = computed<ModerationPlace>(() => ({
    tab: 'AUDIT',
    page: this.auditStore.page(),
    ...(this.auditStore.search() ? { search: this.auditStore.search() } : {}),
    ...(this.auditStore.action() ? { action: this.auditStore.action() ?? undefined } : {}),
    ...(this.auditStore.moderatorUserId()
      ? { moderator: this.auditStore.moderatorUserId() ?? undefined }
      : {}),
  }));

  /** Where the moderator is in the Reportes tab: status, page and search. */
  private readonly reportsPlace = computed<ModerationPlace>(() => ({
    tab: 'REPORTS',
    status: this.store.status(),
    page: this.store.page(),
    ...(this.store.search() ? { search: this.store.search() } : {}),
  }));

  /** Query of the threads the audit opens: where the moderator is in the Auditoría tab. */
  protected readonly auditThreadQuery = computed(() =>
    threadFromModerationQuery(this.auditPlace()),
  );

  /**
   * Reopens the tab where the moderator was, as the back link of a thread asked: the filters
   * first, since each one returns to the first page, and the page last.
   */
  private restorePlace(place: ModerationPlace): void {
    if (place.tab === 'AUDIT') {
      if (place.search) this.auditSearch.submit(place.search);
      if (place.action) this.auditStore.filterByAction(place.action);
      if (place.moderator) this.auditStore.filterByModerator(place.moderator);
      this.auditStore.selectPage(place.page);
      return;
    }
    if (place.status) this.store.selectStatus(place.status);
    if (place.search) this.reportSearch.submit(place.search);
    this.store.selectPage(place.page);
  }

  /** Translates with the active language as the reactivity anchor of the caller. */
  private message(key: string, params?: Record<string, string>): string {
    this.i18n.lang();
    return this.i18n.t(key, params);
  }
}

/** Tab named by `?tab=`; anything else opens Reportes. */
function tabFromQuery(value: string | null): ModerationTab {
  const entry = Object.entries(TAB_QUERY).find(([, query]) => query !== null && query === value);
  return (entry?.[0] as ModerationTab | undefined) ?? 'REPORTS';
}

function tabFromId(id: string): ModerationTab {
  return id === 'AUDIT' || id === 'MODERATORS' ? id : 'REPORTS';
}
