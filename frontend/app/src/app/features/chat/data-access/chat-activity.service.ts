import { DestroyRef, Injectable, computed, effect, inject, untracked } from '@angular/core';
import type { Subscription } from 'rxjs';

import { ChatPanelDataService } from './chat-panel-data.service';
import { ChatRecencyService } from './chat-recency.service';
import { ChatSoundService } from './chat-sound.service';
import { ChatStompService } from './chat-stomp.service';

/** Private queue where the server tells the person a message entered one of their channels. */
export const CHAT_ACTIVITY_DESTINATION = '/user/queue/chat-activity';

/** Wait after the last event before reading the counts, so a burst of messages is one read. */
export const CHAT_ACTIVITY_DEBOUNCE_MS = 400;

/** A message entered one of the channels of the person. It carries no text and no counter. */
export interface ChatActivity {
  readonly channelId: string;
  readonly messageId: string;
  readonly authorId: string;
  readonly createdAt: string;
}

/**
 * The global chat connection.
 *
 * It keeps one STOMP connection open for as long as the person can use the chat, not only while a
 * conversation is open, and listens on the activity queue. Each event means "something arrived":
 * the unread counts are read again from the server, which stays the single source of truth, instead
 * of being added up here from the events. A connection that comes back after a drop reads them again
 * too, for what it missed while it was down.
 *
 * Being connected is also what makes the person show as online to the others.
 */
@Injectable({ providedIn: 'root' })
export class ChatActivityService {
  private readonly stomp = inject(ChatStompService);
  private readonly data = inject(ChatPanelDataService);
  private readonly sound = inject(ChatSoundService, { optional: true });
  private readonly recency = inject(ChatRecencyService);

  private subscription: Subscription | null = null;
  private refreshTimer: ReturnType<typeof setTimeout> | null = null;

  /** Whether the connection is up right now. */
  readonly live = computed(() => this.stomp.status() === 'CONNECTED');

  constructor() {
    effect(() => {
      if (this.live() && this.subscription !== null) {
        untracked(() => this.refreshSoon());
      }
    });
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  /** Opens the connection and listens to the activity queue. Calling it twice changes nothing. */
  start(): void {
    if (this.subscription !== null) {
      return;
    }
    this.stomp.connect();
    this.subscription = this.stomp
      .subscribe<ChatActivity>(CHAT_ACTIVITY_DESTINATION)
      .subscribe(activity => {
        this.refreshSoon();
        if (activity) {
          this.recency.touch(activity.channelId, activity.createdAt);
          const isGroup = this.data.isGroupChannel?.(activity.channelId) ?? false;
          this.sound?.onIncomingMessage(
            activity.channelId,
            activity.authorId,
            activity.messageId,
            isGroup,
          );
        }
      });
  }

  /** Stops listening, drops a pending read and closes the connection. */
  stop(): void {
    if (this.subscription === null) {
      return;
    }
    this.subscription.unsubscribe();
    this.subscription = null;
    this.clearRefresh();
    this.stomp.disconnect();
  }

  private refreshSoon(): void {
    this.clearRefresh();
    this.refreshTimer = setTimeout(() => {
      this.refreshTimer = null;
      this.data.refreshUnread();
    }, CHAT_ACTIVITY_DEBOUNCE_MS);
  }

  private clearRefresh(): void {
    if (this.refreshTimer !== null) {
      clearTimeout(this.refreshTimer);
      this.refreshTimer = null;
    }
  }
}
