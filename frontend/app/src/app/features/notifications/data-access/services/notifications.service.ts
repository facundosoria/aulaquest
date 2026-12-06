import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import type { Observable } from 'rxjs';

import {
  HttpGenericService,
  type RequestOptions,
} from '../../../../core/http/http-generic.service';
import { I18nPort } from '../../../../core/i18n';
import { skipErrorToast } from '../../../../core/interceptors/auth.interceptor';
import { ApiError, type ErrorTypeSlug } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  NotificationSoundEngineService,
  resolveSoundKindFromCategory,
} from '../../../../core/services/notification-sound-engine.service';
import { NotificationStreamService } from '../../../../core/realtime/notification-stream.service';
import { snakeToCamel, transformKeys } from '../../../../core/utils/case-converter.util';
import {
  isNotificationStreamEvent,
  type NotificationCategoriesResponse,
  type NotificationCategorySummary,
  type NotificationStreamEvent,
  type NotificationStreamEventType,
  type UnreadCountResponse,
  type UserNotification,
  type UserNotificationsPage,
} from '../models/notification.model';
import { NotificationMuteService } from '../notification-mute.service';
import { NotificationFeed, type NotificationFeedSnapshot } from '../notification-feed';
import { type NotificationFilters, toFilterParams } from '../notification-filters';

export {
  NOTIFICATION_EVENT_SOURCE_FACTORY,
  type NotificationEventSourceFactory,
} from '../../../../core/realtime/notification-stream.service';

const NOTIFICATIONS_API = '/api/notifications';

/** Notice types of the terms of service: `TERMS_VERSION_SCHEDULED`, `..._SCHEDULE_CANCELLED`, ... */
const TERMS_NOTICE_PREFIX = 'TERMS_VERSION_';

/** Notice type the back sends to the requester when a person declines their message request. */
const REQUEST_DECLINED_NOTICE = 'CHAT_MESSAGE_REQUEST_DECLINED';
const NOTIFICATIONS_CHANNEL = 'notifications_channel';
/** Translation key of the history load error; components render it with the `t` pipe. */
const LOAD_ERROR_KEY = 'notifications.errors.load';
const OTHER_CATEGORY = 'OTHER';

const STREAM_EVENT_TYPES: readonly NotificationStreamEventType[] = [
  'NOTIFICATION_RECEIVED',
  'NOTIFICATION_UPDATED',
  'NOTIFICATION_READ',
  'ALL_NOTIFICATIONS_READ',
];

type NotificationBroadcastMessage =
  { type: 'NOTIFICATION_READ'; notificationId: string } | { type: 'ALL_NOTIFICATIONS_READ' };

/** 403s the interceptor answers by moving the person to a gate page, which tells them why. */
const GATE_SLUGS: ReadonlySet<ErrorTypeSlug> = new Set([
  'pending-account',
  'password-change-required',
  'onboarding-pending',
  'terms-pending',
]);

/**
 * Signal state and HTTP/SSE access for the in-app notification bell.
 * REST bodies stay camelCase in the app. The case converter writes snake_case on the wire.
 * SSE bypasses that interceptor, so the stream parser uses the same key transform.
 *
 * The history lives in {@link NotificationFeed}s: the bell uses the default one, and the
 * history page creates its own with {@link createFeed} so their filters stay independent.
 * Unread count, categories, reads and the live stream are shared and applied to every feed.
 */
@Injectable({ providedIn: 'root' })
export class NotificationsService {
  private readonly http = inject(HttpGenericService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  /**
   * These calls tell their own failures ({@link reportFailure}), so the interceptor's toast is off:
   * it stays quiet for some answered errors (rate limit, forbidden), and would double the rest.
   */
  private get quietOptions(): RequestOptions {
    return { context: skipErrorToast() };
  }
  /** A failed background read is told once, until a read works again. */
  private unreadCountWarned = false;
  private categoriesWarned = false;
  /** Same for marking read; one and all are separate actions, so each is told on its own. */
  private markReadWarned = false;
  private markAllReadWarned = false;
  private readonly stream = inject(NotificationStreamService);
  private streamListening = false;
  private readonly soundEngine = inject(NotificationSoundEngineService);
  private readonly mute = inject(NotificationMuteService);
  private readonly channel =
    typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel(NOTIFICATIONS_CHANNEL) : null;

  private readonly unreadCountState = signal(0);
  private readonly termsNoticesState = signal(0);
  private readonly requestDeclinedNoticesState = signal(0);
  private readonly isPanelOpenState = signal(false);
  private readonly categoriesState = signal<NotificationCategorySummary[]>([]);
  private readonly categoriesLoadedState = signal(false);
  private readonly feeds = new Set<NotificationFeed>();
  /** The bell lists unread notices only: one leaves it as soon as it is read. */
  private readonly bellFeed = this.createFeed({ unreadOnly: true });

  readonly unreadCount = this.unreadCountState.asReadonly();
  /**
   * Counts the terms notices the live stream delivered (a version scheduled, cancelled, published
   * or enforced). The terms dots read it to look again right away instead of waiting for a timer.
   */
  readonly termsNotices = this.termsNoticesState.asReadonly();
  /**
   * Counts the notices that tell the person a message request they sent was declined. The chat reads
   * it to look at its sent requests again right away, instead of showing "Pendiente" until it opens.
   */
  readonly requestDeclinedNotices = this.requestDeclinedNoticesState.asReadonly();
  /** Counts the times the live stream connected, the first one and every reconnection. */
  readonly streamOpens = this.stream.opens;
  readonly notifications = this.bellFeed.items;
  readonly hasMore = this.bellFeed.hasMore;
  readonly currentPage = this.bellFeed.currentPage;
  readonly isLoading = this.bellFeed.isLoading;
  readonly loadError = this.bellFeed.loadError;
  readonly filters = this.bellFeed.filters;
  readonly isPanelOpen = this.isPanelOpenState.asReadonly();
  /** Categories the user has notifications in, in filter order, with their counters. */
  readonly categories = this.categoriesState.asReadonly();
  readonly categoriesLoaded = this.categoriesLoadedState.asReadonly();
  readonly badgeLabel = computed(() => {
    const count = this.unreadCountState();
    return count > 99 ? '99+' : String(count);
  });

  constructor() {
    this.channel?.addEventListener('message', (event: MessageEvent<unknown>) => {
      if (this.isBroadcastMessage(event.data)) {
        this.applyBroadcast(event.data);
      }
    });
  }

  /** Loads `GET /api/notifications/unread-count` into {@link unreadCount}. */
  fetchUnreadCount(): void {
    this.http
      .get<UnreadCountResponse>(`${NOTIFICATIONS_API}/unread-count`, this.quietOptions)
      .subscribe({
        next: response => {
          this.unreadCountWarned = false;
          this.unreadCountState.set(response.count);
        },
        error: (error: unknown) => {
          if (this.unreadCountWarned) return;
          this.unreadCountWarned = true;
          this.reportFailure(error, 'notifications.errors.unreadCount');
        },
      });
  }

  /**
   * Loads one page of the bell history with the bell's filters.
   * Page 0 replaces the list. Any later page is appended.
   */
  fetchNotifications(page: number, size: number): void {
    this.bellFeed.fetch(page, size);
  }

  /** Replaces the bell's filters and reloads its first page. */
  setFilters(filters: NotificationFilters, size: number): void {
    this.bellFeed.setFilters(filters, size);
  }

  /**
   * Creates an independent filtered view of the history that follows reads and live
   * arrivals. Call {@link releaseFeed} when its owner is destroyed.
   */
  createFeed(options: { unreadOnly?: boolean } = {}): NotificationFeed {
    const feed = new NotificationFeed({
      unreadOnly: options.unreadOnly,
      // The bell and the history page show the feed's own load error, so no global toast.
      load: (page, size, filters): Observable<UserNotificationsPage> =>
        this.http.get<UserNotificationsPage>(NOTIFICATIONS_API, {
          ...this.quietOptions,
          params: { page, size, ...toFilterParams(filters) },
        }),
      hides: (notification): boolean => this.isBlockedChatNotification(notification),
      loadErrorMessage: LOAD_ERROR_KEY,
    });
    this.feeds.add(feed);
    return feed;
  }

  /** Stops keeping a feed in step. The bell's own feed is never released. */
  releaseFeed(feed: NotificationFeed): void {
    if (feed !== this.bellFeed) {
      this.feeds.delete(feed);
    }
  }

  /** Loads `GET /api/notifications/categories` for the category filter. */
  fetchCategories(): void {
    this.http
      .get<NotificationCategoriesResponse>(`${NOTIFICATIONS_API}/categories`, this.quietOptions)
      .subscribe({
        next: response => {
          this.categoriesState.set(
            [...(response.categories ?? [])].sort((a, b) => a.sortOrder - b.sortOrder),
          );
          this.categoriesLoadedState.set(true);
          this.categoriesWarned = false;
        },
        error: (error: unknown) => {
          if (this.categoriesWarned) return;
          this.categoriesWarned = true;
          this.reportFailure(error, 'notifications.errors.categories');
        },
      });
  }

  /** Marks one notification read in every feed, updates the counters, then tells other tabs. */
  markAsRead(id: string, options: { silent?: boolean } = {}): void {
    const snapshots = this.snapshotFeeds();
    const snapshotCount = this.unreadCountState();
    const snapshotCategories = this.categoriesState();
    const target = this.applyReadEverywhere(id);
    if (target && !target.isRead) {
      this.unreadCountState.set(Math.max(0, snapshotCount - 1));
    }

    this.http.patch<unknown>(`${NOTIFICATIONS_API}/${id}/read`, {}, this.quietOptions).subscribe({
      next: () => {
        this.markReadWarned = false;
        this.publish({ type: 'NOTIFICATION_READ', notificationId: id });
        this.refillFeeds();
      },
      error: (error: unknown) => {
        this.restoreFeeds(snapshots);
        this.unreadCountState.set(snapshotCount);
        this.categoriesState.set(snapshotCategories);
        // A read the app made by itself (an open chat) is not worth telling the person about.
        if (!options.silent && !this.markReadWarned) {
          this.markReadWarned = true;
          this.reportFailure(error, 'notifications.errors.markRead');
        }
      },
    });
  }

  /** Marks every notification read in every feed, then tells other tabs. */
  markAllAsRead(): void {
    const snapshots = this.snapshotFeeds();
    const snapshotCount = this.unreadCountState();
    const snapshotCategories = this.categoriesState();
    this.applyAllReadEverywhere();
    this.unreadCountState.set(0);

    this.http.post<unknown>(`${NOTIFICATIONS_API}/read-all`, {}, this.quietOptions).subscribe({
      next: () => {
        this.markAllReadWarned = false;
        this.publish({ type: 'ALL_NOTIFICATIONS_READ' });
      },
      error: (error: unknown) => {
        this.restoreFeeds(snapshots);
        this.unreadCountState.set(snapshotCount);
        this.categoriesState.set(snapshotCategories);
        if (this.markAllReadWarned) return;
        this.markAllReadWarned = true;
        this.reportFailure(error, 'notifications.errors.markAllRead');
      },
    });
  }

  /**
   * Subscribes to `GET /api/notifications/stream`.
   * The connection opens for the first subscriber and is reused by the rest.
   */
  connectStream(): EventSource {
    if (!this.streamListening) {
      this.streamListening = true;
      const consume = (data: string): void => this.consumeStreamData(data);
      for (const type of STREAM_EVENT_TYPES) {
        this.stream.on(type, consume);
      }
      this.stream.on('message', consume);
    }
    return this.stream.connect();
  }

  /**
   * Releases one stream subscriber.
   * The connection closes only after the last subscriber leaves.
   */
  disconnectStream(): void {
    this.stream.disconnect();
  }

  openPanel(): void {
    this.isPanelOpenState.set(true);
  }

  closePanel(): void {
    this.isPanelOpenState.set(false);
  }

  private applyStreamEvent(event: NotificationStreamEvent): void {
    this.unreadCountState.set(event.unreadCount);
    if (event.type === 'ALL_NOTIFICATIONS_READ') {
      this.applyAllReadEverywhere();
      return;
    }
    if (!event.notification) {
      return;
    }
    const incoming = event.notification;
    if (this.isBlockedChatNotification(incoming)) {
      return;
    }
    if (event.type === 'NOTIFICATION_UPDATED') {
      for (const feed of this.feeds) feed.applyUpdated(incoming);
      return;
    }
    if (event.type === 'NOTIFICATION_RECEIVED') {
      const isNew = ![...this.feeds].some(feed => feed.holds(incoming.id));
      for (const feed of this.feeds) {
        feed.applyReceived(incoming);
      }
      if (isNew) {
        this.countReceivedInCategories(incoming);
        this.handleReceivedNotification(incoming);
      }
      return;
    }
    this.applyReadEverywhere(incoming.id);
    this.refillFeeds();
  }

  private applyBroadcast(message: NotificationBroadcastMessage): void {
    if (message.type === 'ALL_NOTIFICATIONS_READ') {
      this.applyAllReadEverywhere();
      this.unreadCountState.set(0);
      return;
    }
    const target = this.applyReadEverywhere(message.notificationId);
    if (target && !target.isRead) {
      this.unreadCountState.update(count => Math.max(0, count - 1));
    }
    this.refillFeeds();
  }

  /** Lets every unread-only feed take back the places its read items left. */
  private refillFeeds(): void {
    for (const feed of this.feeds) {
      feed.refill();
    }
  }

  /**
   * Marks the item read in every feed and, when it was unread, discounts it from its
   * category. Returns the item as it was before, from whichever feed held it.
   */
  private applyReadEverywhere(id: string): UserNotification | undefined {
    let target: UserNotification | undefined;
    for (const feed of this.feeds) {
      const previous = feed.applyRead(id);
      if (previous && (!target || !previous.isRead)) {
        target = previous;
      }
    }
    if (target && !target.isRead) {
      this.adjustCategory(target.category ?? OTHER_CATEGORY, { unread: -1, total: 0 });
    }
    return target;
  }

  private applyAllReadEverywhere(): void {
    for (const feed of this.feeds) {
      feed.applyAllRead();
    }
    this.categoriesState.update(categories =>
      categories.map(category => ({ ...category, unread: 0 })),
    );
  }

  /** A new arrival counts in its category; an unknown category means the list must reload. */
  private countReceivedInCategories(notification: UserNotification): void {
    if (!this.categoriesLoadedState()) {
      return;
    }
    const code = notification.category ?? OTHER_CATEGORY;
    if (this.categoriesState().some(category => category.code === code)) {
      this.adjustCategory(code, { unread: notification.isRead ? 0 : 1, total: 1 });
      return;
    }
    this.fetchCategories();
  }

  private adjustCategory(code: string, delta: { unread: number; total: number }): void {
    this.categoriesState.update(categories =>
      categories.map(category =>
        category.code === code
          ? {
              ...category,
              unread: Math.max(0, category.unread + delta.unread),
              total: Math.max(0, category.total + delta.total),
            }
          : category,
      ),
    );
  }

  private snapshotFeeds(): Map<NotificationFeed, NotificationFeedSnapshot> {
    return new Map([...this.feeds].map(feed => [feed, feed.snapshot()]));
  }

  private restoreFeeds(snapshots: Map<NotificationFeed, NotificationFeedSnapshot>): void {
    for (const [feed, snapshot] of snapshots) {
      feed.restore(snapshot);
    }
  }

  private consumeStreamData(raw: string): void {
    const trimmed = raw.trim();
    if (trimmed.length === 0 || trimmed.startsWith(':')) {
      return;
    }
    try {
      const parsed: unknown = transformKeys(JSON.parse(trimmed), snakeToCamel);
      if (!isNotificationStreamEvent(parsed)) {
        return;
      }
      this.applyStreamEvent(parsed);
    } catch {
      return;
    }
  }

  private handleReceivedNotification(notification: UserNotification): void {
    if (notification.notificationType?.startsWith(TERMS_NOTICE_PREFIX)) {
      this.termsNoticesState.update(count => count + 1);
    }
    if (notification.notificationType === REQUEST_DECLINED_NOTICE) {
      this.requestDeclinedNoticesState.update(count => count + 1);
    }
    if (!this.mute.isMuted(notification.category)) {
      const soundKind = resolveSoundKindFromCategory(
        notification.category,
        notification.notificationType,
      );
      if (soundKind) {
        this.soundEngine.playSound(soundKind, notification.id);
      }
    }
    if (!this.isChatNotification(notification)) {
      return;
    }
    if (this.isActiveFocusedChat(notification)) {
      this.markAsRead(notification.id, { silent: true });
    }
  }

  private isChatNotification(notification: UserNotification): boolean {
    return this.normalizeUrl(notification.targetUrl).startsWith('/chat/');
  }

  private isBlockedChatNotification(notification: UserNotification): boolean {
    if (!this.isChatNotification(notification)) {
      return false;
    }
    const { deliveryStatus, moderationStatus, notificationType } = notification;
    if (
      deliveryStatus?.trim().toUpperCase() === 'BLOCKED' ||
      moderationStatus?.trim().toUpperCase() === 'BLOCKED'
    ) {
      return true;
    }
    const type = notificationType?.trim().toUpperCase() ?? '';
    return type === 'BLOCKED' || type.endsWith('_BLOCKED');
  }

  private isActiveFocusedChat(notification: UserNotification): boolean {
    return (
      document.hasFocus() &&
      this.normalizeUrl(this.router.url) === this.normalizeUrl(notification.targetUrl)
    );
  }

  private normalizeUrl(url: string | null): string {
    return (url ?? '').split(/[?#]/, 1)[0];
  }

  private publish(message: NotificationBroadcastMessage): void {
    this.channel?.postMessage(message);
  }

  /**
   * Tells the person a request failed. An answered error ({@link ApiError}) already carries its
   * text, resolved from `errors.byCode`, the type or the status; one that never got an answer
   * (offline, timeout) gets the message of the action that failed.
   */
  private reportFailure(error: unknown, key: string): void {
    // A lost session already sends the person to /login, and a pending gate to its own page with
    // its own notice; a toast on top would be noise.
    if (
      error instanceof ApiError &&
      (error.problem.status === 401 || (error.slug !== null && GATE_SLUGS.has(error.slug)))
    ) {
      return;
    }
    this.toast.warning(error instanceof ApiError ? error.message : this.i18n.t(key));
  }

  private isBroadcastMessage(value: unknown): value is NotificationBroadcastMessage {
    if (typeof value !== 'object' || value === null) {
      return false;
    }
    const candidate = value as { type?: unknown; notificationId?: unknown };
    if (candidate.type === 'ALL_NOTIFICATIONS_READ') {
      return true;
    }
    return candidate.type === 'NOTIFICATION_READ' && typeof candidate.notificationId === 'string';
  }
}
