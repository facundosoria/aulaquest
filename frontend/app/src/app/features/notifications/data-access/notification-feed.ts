import { signal } from '@angular/core';

import { type Observable, finalize } from 'rxjs';

import type { UserNotification, UserNotificationsPage } from './models/notification.model';
import {
  EMPTY_NOTIFICATION_FILTERS,
  acceptsLiveNotification,
  matchesCategoryFilter,
  type NotificationFilters,
} from './notification-filters';

/** Loads one page of the history for the given filters. */
export type NotificationPageLoader = (
  page: number,
  size: number,
  filters: NotificationFilters,
) => Observable<UserNotificationsPage>;

/** Hooks a feed needs from its owner. */
export interface NotificationFeedOptions {
  readonly load: NotificationPageLoader;
  /** Items the feed must never show (blocked chat alerts). */
  readonly hides: (notification: UserNotification) => boolean;
  /** Translation key shown when a page fails to load. */
  readonly loadErrorMessage: string;
  /**
   * Keeps only unread items, as the bell does: it asks the server for unread ones, and an item
   * leaves the list as soon as it is read. The history page keeps read items.
   */
  readonly unreadOnly?: boolean;
}

/**
 * What a feed shows at one moment: the list and its paging. A read or read-all changes both
 * before the server answers, so a failure has to put both back.
 */
export interface NotificationFeedSnapshot {
  readonly items: UserNotification[];
  readonly hasMore: boolean;
  readonly currentPage: number;
  readonly total: number;
}

/**
 * One filtered, paged view of the notification history.
 *
 * The bell and the history page each own one, so filtering the page does not filter the
 * bell. The service keeps every live feed in step with reads and live arrivals.
 * A response that arrives after a newer request is dropped, so typing in the search box
 * never shows the results of an older query.
 */
export class NotificationFeed {
  private readonly itemsState = signal<UserNotification[]>([]);
  private readonly hasMoreState = signal(false);
  private readonly currentPageState = signal(0);
  private readonly totalState = signal(0);
  private readonly isLoadingState = signal(false);
  private readonly loadErrorState = signal<string | null>(null);
  private readonly filtersState = signal<NotificationFilters>(EMPTY_NOTIFICATION_FILTERS);
  private latestRequest = 0;
  /** Size of the last page asked for, to fill the list again after items leave it. */
  private lastSize = 0;

  readonly items = this.itemsState.asReadonly();
  readonly hasMore = this.hasMoreState.asReadonly();
  readonly currentPage = this.currentPageState.asReadonly();
  /** Items matching the filters on the server, across every page. */
  readonly total = this.totalState.asReadonly();
  readonly isLoading = this.isLoadingState.asReadonly();
  readonly loadError = this.loadErrorState.asReadonly();
  readonly filters = this.filtersState.asReadonly();

  constructor(private readonly options: NotificationFeedOptions) {}

  /**
   * Loads one page with the current filters. In `append` mode (the bell's "load more") page 0
   * replaces the list and later pages append; in `replace` mode (the history page's pager)
   * every page replaces the list.
   */
  fetch(page: number, size: number, mode: 'append' | 'replace' = 'append'): void {
    const request = ++this.latestRequest;
    this.lastSize = size;
    this.isLoadingState.set(true);
    this.loadErrorState.set(null);
    const filters = this.filtersState();
    this.options
      .load(page, size, this.options.unreadOnly ? { ...filters, unreadOnly: true } : filters)
      .pipe(
        finalize(() => {
          if (request === this.latestRequest) {
            this.isLoadingState.set(false);
          }
        }),
      )
      .subscribe({
        next: response => {
          if (request === this.latestRequest) {
            this.applyPage(page, response, mode);
          }
        },
        error: () => {
          if (request === this.latestRequest) {
            this.loadErrorState.set(this.options.loadErrorMessage);
          }
        },
      });
  }

  /** Replaces the filters and reloads from the first page. */
  setFilters(filters: NotificationFilters, size: number): void {
    this.filtersState.set(filters);
    this.fetch(0, size);
  }

  /** Shows exactly one page for the given filters, as a paged list does. */
  showPage(filters: NotificationFilters, page: number, size: number): void {
    this.filtersState.set(filters);
    this.fetch(page, size, 'replace');
  }

  /**
   * Marks one item read. Returns the item as it was, if this feed holds it.
   * A list of unread items keeps the item until its next load, so the list does not jump.
   * An unread-only feed drops it instead.
   */
  applyRead(id: string): UserNotification | undefined {
    const target = this.itemsState().find(item => item.id === id);
    if (!target) {
      return undefined;
    }
    if (this.options.unreadOnly) {
      this.itemsState.update(items => items.filter(item => item.id !== id));
      this.totalState.update(total => Math.max(0, total - 1));
    } else {
      this.itemsState.update(items =>
        items.map(item => (item.id === id ? { ...item, isRead: true } : item)),
      );
    }
    return target;
  }

  applyAllRead(): void {
    if (this.options.unreadOnly) {
      this.itemsState.set([]);
      this.totalState.set(0);
      this.hasMoreState.set(false);
      return;
    }
    this.itemsState.update(items => items.map(item => ({ ...item, isRead: true })));
  }

  /**
   * After the server confirmed a read, an unread-only feed that had more unread items than it
   * shows loads its first page again, so the ones that were left out take the free places.
   */
  refill(): void {
    if (this.options.unreadOnly && this.hasMoreState() && this.lastSize > 0) {
      this.fetch(0, this.lastSize);
    }
  }

  /** Adds a live arrival on top when it matches the filters. Returns whether it was added. */
  applyReceived(notification: UserNotification): boolean {
    if (
      this.options.hides(notification) ||
      (this.options.unreadOnly && notification.isRead) ||
      !acceptsLiveNotification(this.filtersState(), notification)
    ) {
      return false;
    }
    if (this.itemsState().some(item => item.id === notification.id)) {
      return false;
    }
    this.itemsState.update(items => [notification, ...items]);
    this.totalState.update(total => total + 1);
    return true;
  }

  /** Updates an existing live notification without counting it as a new arrival. */
  applyUpdated(notification: UserNotification): void {
    this.itemsState.update(items =>
      items.map(item => (item.id === notification.id ? notification : item)),
    );
  }

  /** Whether the feed holds an item with this id. */
  holds(id: string): boolean {
    return this.itemsState().some(item => item.id === id);
  }

  snapshot(): NotificationFeedSnapshot {
    return {
      items: this.itemsState(),
      hasMore: this.hasMoreState(),
      currentPage: this.currentPageState(),
      total: this.totalState(),
    };
  }

  /** Puts back the list and its paging as {@link snapshot} captured them. */
  restore(snapshot: NotificationFeedSnapshot): void {
    this.itemsState.set(snapshot.items);
    this.hasMoreState.set(snapshot.hasMore);
    this.currentPageState.set(snapshot.currentPage);
    this.totalState.set(snapshot.total);
  }

  private applyPage(
    requestedPage: number,
    response: UserNotificationsPage,
    mode: 'append' | 'replace',
  ): void {
    const filters = this.filtersState();
    const sourceItems = response.items ?? response.notifications ?? [];
    const items = sourceItems.filter(
      item =>
        !this.options.hides(item) &&
        !(this.options.unreadOnly && item.isRead) &&
        matchesCategoryFilter(filters, item),
    );
    this.currentPageState.set(response.page);
    this.hasMoreState.set(response.hasNext);
    this.totalState.set(response.total ?? response.totalElements ?? 0);
    if (requestedPage === 0 || mode === 'replace') {
      this.itemsState.set(items);
      return;
    }
    this.itemsState.update(current => [...current, ...items]);
  }
}
