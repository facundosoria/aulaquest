import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';

import { persistPageSize, persistedPageSize } from '../../../core/pagination';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';
import {
  COMMUNITY_MAX_PAGE_SIZE,
  MODERATION_AUDIT_PAGE_SIZE,
  type ModerationAuditItem,
  type ModerationAuditQuery,
} from './community.models';

/**
 * State of the moderation audit log view (HU-C6.6): filters by action and moderator, a
 * free-text search, pagination, and the reactive query resource.
 */
@Injectable()
export class ModerationAuditStore {
  private readonly community = inject(CommunityService);
  private readonly communityStore = inject(CommunityStore);

  /** Cohort the community access guard resolved. */
  readonly cohortId = this.communityStore.currentCohortId;

  /** Zero-based page of the audit table. */
  readonly page = signal(0);

  /** Records per page. */
  readonly pageSize = persistedPageSize(MODERATION_AUDIT_PAGE_SIZE, 'community.moderation.audit');

  /** Action filter; null when no filter is active. */
  readonly action = signal<string | null>(null);

  /** Moderator user ID filter; null when no filter is active. */
  readonly moderatorUserId = signal<string | null>(null);

  /** Free-text term the backend matches against any field of an entry; empty when not searching. */
  readonly search = signal('');

  /** Caller view of the cohort. */
  readonly me = this.communityStore.me;

  /** Whether the caller has permission to view the audit log. */
  readonly canViewAudit = computed(() => this.me()?.permissions.canViewAudit === true);

  /** Whether the community context is still resolving. */
  readonly permissionsLoading = this.communityStore.isLoading;

  private readonly auditQuery = computed<ModerationAuditQuery | undefined>(() => {
    const cohort = this.cohortId();
    // Whoever cannot read the audit never asks for it: the backend would answer 403.
    if (!cohort || !this.canViewAudit()) return undefined;
    return {
      cohortId: cohort,
      page: this.page(),
      size: this.pageSize(),
      action: this.action() ?? undefined,
      moderatorUserId: this.moderatorUserId() ?? undefined,
      search: this.search() || undefined,
    };
  });

  private readonly pageQuery = this.community.moderationAuditPage(() => this.auditQuery());

  /** Audit log items of the current page. */
  readonly items = computed<readonly ModerationAuditItem[]>(() =>
    this.pageQuery.hasValue() ? (this.pageQuery.value()?.items ?? []) : [],
  );

  /** Total matching records in the backend. */
  readonly total = computed(() =>
    this.pageQuery.hasValue() ? (this.pageQuery.value()?.total ?? 0) : 0,
  );

  /** Whether the query is in flight. */
  readonly isLoading = this.pageQuery.isLoading;

  /** Failure of the audit page query, if any. */
  readonly error = this.pageQuery.error;

  constructor() {
    // If a previously stored preference exceeds the backend cap (e.g. 100), clamp back to default.
    if (this.pageSize() > COMMUNITY_MAX_PAGE_SIZE) {
      this.pageSize.set(MODERATION_AUDIT_PAGE_SIZE);
      persistPageSize(
        MODERATION_AUDIT_PAGE_SIZE,
        MODERATION_AUDIT_PAGE_SIZE,
        'community.moderation.audit',
      );
    }

    effect(() => {
      if (!this.pageQuery.hasValue()) return;
      const answered = this.pageQuery.value();
      if (!answered || answered.items.length > 0 || answered.total === 0) return;
      const lastPage = Math.max(0, Math.ceil(answered.total / this.pageSize()) - 1);
      if (untracked(this.page) > lastPage) {
        this.page.set(lastPage);
      }
    });
  }

  /**
   * Sets the active page.
   *
   * @param page Zero-based page index.
   */
  selectPage(page: number): void {
    this.page.set(page);
  }

  /**
   * Changes how many records a page holds and resets pagination to page 0. The size
   * already active changes nothing.
   *
   * @param size Records per page the pager picked.
   */
  setPageSize(size: number): void {
    if (!Number.isFinite(size)) return;
    const clamped = Math.min(Math.max(1, Math.trunc(size)), COMMUNITY_MAX_PAGE_SIZE);
    if (this.pageSize() === clamped) return;
    this.pageSize.set(clamped);
    this.page.set(0);
  }

  /**
   * Applies a filter by moderation action and resets pagination to page 0.
   *
   * @param action Moderation action string or null to clear.
   */
  filterByAction(action: string | null): void {
    const next = action && action.trim() !== '' ? action.trim() : null;
    if (this.action() === next) return;
    this.action.set(next);
    this.page.set(0);
  }

  /**
   * Applies a filter by moderator user ID and resets pagination to page 0.
   *
   * @param moderatorUserId Moderator user ID or null to clear.
   */
  filterByModerator(moderatorUserId: string | null): void {
    const next = moderatorUserId && moderatorUserId.trim() !== '' ? moderatorUserId.trim() : null;
    if (this.moderatorUserId() === next) return;
    this.moderatorUserId.set(next);
    this.page.set(0);
  }

  /**
   * Searches the audit with a free-text term and resets pagination to page 0.
   *
   * @param term Term to search; an empty one drops the search.
   */
  setSearch(term: string): void {
    const next = term.trim();
    if (this.search() === next) return;
    this.search.set(next);
    this.page.set(0);
  }

  /**
   * Clears all filters, the search included, and resets pagination to page 0.
   */
  resetFilters(): void {
    this.action.set(null);
    this.moderatorUserId.set(null);
    this.search.set('');
    this.page.set(0);
  }

  /**
   * Triggers a reload of the current query resource.
   */
  reload(): void {
    this.pageQuery.reload();
  }
}
