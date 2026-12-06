import { DestroyRef, Injectable, computed, effect, inject, untracked } from '@angular/core';

import { TokenStoreService } from '../../../core/services/token-store.service';
import { ChatActivityService } from './chat-activity.service';
import { ChatPanelDataService } from './chat-panel-data.service';

/** How often the unread counts are refreshed while the tab is visible. */
export const CHAT_UNREAD_POLL_MS = 30_000;

/** How often they are refreshed as a safety net while the live connection is up. */
export const CHAT_UNREAD_SLOW_POLL_MS = 120_000;

/**
 * Keeps the unread counts fresh. While the live connection is up the server tells the client when
 * something arrives, so the polling is only a slow safety net; without it, it asks the backend every
 * {@link CHAT_UNREAD_POLL_MS}. It stays quiet while the tab is hidden, refreshing once as soon as the
 * tab is visible again. Starting it also opens the live connection. `total` is the number for the
 * topbar badge. It also stops by itself when the session closes or a gate (password, onboarding,
 * terms) is pending: the gateway refuses the chat then, and a refused call from a service that
 * outlives the topbar would send the person away from the screen they are on (e.g. the 2FA).
 */
@Injectable({ providedIn: 'root' })
export class ChatUnreadPollingService {
  private readonly data = inject(ChatPanelDataService);
  private readonly activity = inject(ChatActivityService);
  private readonly tokenStore = inject(TokenStoreService);

  private timer: ReturnType<typeof setInterval> | null = null;
  private lastRefresh = 0;

  /** The session is open and no gate blocks the chat: the only state in which it may be asked. */
  readonly sessionOpen = computed(
    () =>
      this.tokenStore.isAuthenticated() &&
      !this.tokenStore.mustChangePassword() &&
      !this.tokenStore.onboardingPending() &&
      !this.tokenStore.termsReacceptanceRequired(),
  );

  /** Unread messages across every channel of the caller. */
  readonly total = computed(() => {
    let sum = 0;
    for (const count of this.data.unread().values()) {
      sum += count;
    }
    return sum;
  });

  private readonly onVisibilityChange = (): void => {
    if (this.isVisible()) {
      this.refresh();
    }
  };

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
    // The topbar is destroyed with the layout, so on logout nobody else would stop the timer.
    effect(() => {
      if (!this.sessionOpen()) {
        untracked(() => this.stop());
      }
    });
  }

  /** Starts polling and the live connection. Calling it again while running does nothing. */
  start(): void {
    if (this.timer !== null) {
      return;
    }
    this.timer = setInterval(() => this.tick(), CHAT_UNREAD_POLL_MS);
    document.addEventListener('visibilitychange', this.onVisibilityChange);
    this.activity.start();
    this.tick();
  }

  /** Stops polling and the live connection, and stops listening to the tab visibility. */
  stop(): void {
    if (this.timer === null) {
      return;
    }
    clearInterval(this.timer);
    this.timer = null;
    document.removeEventListener('visibilitychange', this.onVisibilityChange);
    this.activity.stop();
  }

  private tick(): void {
    if (!this.isVisible()) {
      return;
    }
    if (this.activity.live() && Date.now() - this.lastRefresh < CHAT_UNREAD_SLOW_POLL_MS) {
      return;
    }
    this.refresh();
  }

  private refresh(): void {
    this.lastRefresh = Date.now();
    this.data.refreshUnread();
  }

  private isVisible(): boolean {
    return document.visibilityState === 'visible';
  }
}
