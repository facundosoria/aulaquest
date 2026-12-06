import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';

import { persistPageSize, persistedPageSize } from '../../../core/pagination';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import {
  COMMUNITY_MAX_PAGE_SIZE,
  MODERATION_PAGE_SIZE,
  type ReportItem,
  type ReportPageQuery,
  type ReportStatus,
} from './community.models';

/**
 * State of the moderation tray: the status tab, the page and the reports query. The
 * cohort, the caller's permissions and the community name come from the
 * {@link CommunityStore} that the community access guard already filled. The page
 * provides this store, so leaving the screen drops the state with it.
 */
@Injectable()
export class ModerationQueueStore {
  private readonly community = inject(CommunityService);
  private readonly communityStore = inject(CommunityStore);

  /** Cohort the community access guard resolved, or `null` while there is none. */
  readonly cohortId = this.communityStore.currentCohortId;

  /** Status tab the tray is showing. */
  readonly status = signal<ReportStatus>('PENDING');

  /** Zero-based page of the tray. */
  readonly page = signal(0);

  /** Reports per page; the moderator picks it in the pager. */
  readonly pageSize = persistedPageSize(MODERATION_PAGE_SIZE, 'community.moderation.reports');

  /** Free-text term the tray searches for; empty when the moderator is not searching. */
  readonly search = signal('');

  private readonly pageQuery = this.community.reportPage(() => this.trayQuery());

  /** Display data of the cohort community: its name and whether it is archived. */
  readonly cohortCommunity = this.communityStore.community;

  /** Caller view of the cohort: role, read-only flag and permission matrix. */
  readonly me = this.communityStore.me;

  /** Whether the caller may list and resolve reports of this cohort. */
  readonly canManageReports = computed(() => this.me()?.permissions.canManageReports === true);

  /** Whether the community is archived and accepts no writes. */
  readonly isReadOnly = this.communityStore.isReadOnly;

  /** Whether the guard is still resolving the caller's view of the cohort. */
  readonly permissionsLoading = this.communityStore.isLoading;

  /** Translation key of the failed cohort load, or `null` while it is fine. */
  readonly permissionsError = this.communityStore.error;

  // value() throws while a resource is in error, so it is only read once hasValue() says so:
  // a failed page must reach the page's error callout, not break the table and the pager.

  /** Reports of the current page, newest first; empty while the page failed. */
  readonly reports = computed<readonly ReportItem[]>(() =>
    this.pageQuery.hasValue() ? (this.pageQuery.value()?.items ?? []) : [],
  );

  /** Reports of the cohort in the current status; zero while the page failed. */
  readonly total = computed(() =>
    this.pageQuery.hasValue() ? (this.pageQuery.value()?.total ?? 0) : 0,
  );

  /** Whether the current page is still loading. */
  readonly isLoading = this.pageQuery.isLoading;

  /** Failure of the page query, or `undefined` while it is fine. */
  readonly pageError = this.pageQuery.error;

  constructor() {
    // If a previously stored preference exceeds the backend cap (e.g. 100), clamp back to default.
    if (this.pageSize() > COMMUNITY_MAX_PAGE_SIZE) {
      this.pageSize.set(MODERATION_PAGE_SIZE);
      persistPageSize(MODERATION_PAGE_SIZE, MODERATION_PAGE_SIZE, 'community.moderation.reports');
    }

    // A decision can take the last report of the last page away: the re-read then answers
    // an empty page while reports remain, and the tray would say "no reports" with the pager
    // gone. The tray moves back to the last page that still has reports.
    effect(() => {
      if (!this.pageQuery.hasValue()) return;
      const answered = this.pageQuery.value();
      if (!answered || answered.items.length > 0 || answered.total === 0) return;
      const lastPage = Math.max(0, Math.ceil(answered.total / this.pageSize()) - 1);
      if (untracked(this.page) > lastPage) this.page.set(lastPage);
    });
  }

  /**
   * Switches the tab and returns to the first page: the tray never keeps an offset that
   * a different status may not have.
   *
   * @param status Status the tray should list.
   */
  selectStatus(status: ReportStatus): void {
    if (this.status() === status) return;
    this.status.set(status);
    this.page.set(0);
  }

  /**
   * Searches the tray and returns to the first page: an offset of the previous results
   * would point at a different report.
   *
   * @param term Term to search for. The page sends it empty until it reaches two
   *     characters, or the term confirmed with Enter whatever its length.
   */
  setSearch(term: string): void {
    const next = term.trim();
    if (this.search() === next) return;
    this.search.set(next);
    this.page.set(0);
  }

  /**
   * Moves to another page of the current status; the pager calls it.
   *
   * @param page Zero-based page index.
   */
  selectPage(page: number): void {
    this.page.set(Math.max(0, page));
  }

  /**
   * Changes how many reports a page holds and returns to the first page: the previous
   * offset would point at different reports. The size already active changes nothing.
   *
   * @param size Reports per page the pager picked.
   */
  setPageSize(size: number): void {
    if (!Number.isFinite(size)) return;
    const clamped = Math.min(Math.max(1, Math.trunc(size)), COMMUNITY_MAX_PAGE_SIZE);
    if (this.pageSize() === clamped) return;
    this.pageSize.set(clamped);
    this.page.set(0);
  }

  /** Re-reads the tray: the moderator list and the reports. */
  reload(): void {
    this.pageQuery.reload();
  }

  /**
   * Applies a decision to the loaded page instead of fetching it again.
   *
   * A report that stays in the current tab only gets the new hidden flag, on every report
   * of the same content. One that leaves it is removed; on the pending tab its siblings go
   * too, because the backend closes the other pending reports of the same content. The page
   * is read again only when that empties it while reports remain on a page that still exists;
   * past the last page the page effect of the constructor already moves back and reads it.
   *
   * @param decided Report the moderator decided.
   * @param reportStatus Status the backend left the report in.
   * @param targetHidden Whether moderation hides the reported content after the decision.
   */
  applyDecision(
    decided: ReportItem,
    reportStatus: ReportStatus,
    targetHidden: boolean | null,
  ): void {
    if (!this.pageQuery.hasValue()) return;
    const sameTarget = (item: ReportItem): boolean =>
      item.targetType === decided.targetType && item.targetId === decided.targetId;

    if (reportStatus === this.status()) {
      this.pageQuery.update(current =>
        current
          ? {
              ...current,
              items: current.items.map(item =>
                sameTarget(item) ? { ...item, targetHidden } : item,
              ),
            }
          : current,
      );
      return;
    }

    const drops = (item: ReportItem): boolean =>
      item.id === decided.id || (this.status() === 'PENDING' && sameTarget(item));
    this.pageQuery.update(current => {
      if (!current) return current;
      const items = current.items.filter(item => !drops(item));
      return {
        ...current,
        items,
        total: Math.max(0, current.total - (current.items.length - items.length)),
      };
    });

    const answered = this.pageQuery.value();
    if (!answered || answered.items.length > 0 || answered.total === 0) return;
    const lastPage = Math.max(0, Math.ceil(answered.total / this.pageSize()) - 1);
    if (this.page() <= lastPage) this.reload();
  }

  /** Query of the tray, or `undefined` while the caller may not read it. */
  private trayQuery(): ReportPageQuery | undefined {
    const cohortId = this.cohortId();
    if (!cohortId || !this.canManageReports()) return undefined;
    const search = this.search();
    return {
      cohortId,
      status: this.status(),
      page: this.page(),
      size: this.pageSize(),
      ...(search ? { search } : {}),
    };
  }
}
