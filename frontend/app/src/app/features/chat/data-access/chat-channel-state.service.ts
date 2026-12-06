import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { Subscription, catchError, forkJoin, map, of, switchMap } from 'rxjs';

import { NotificationSoundEngineService } from '../../../core/services/notification-sound-engine.service';
import { AGENT_ROLE } from '../../../shared/agent/agent.models';
import {
  AudioMessageSent,
  ChannelEvent,
  ChannelMessage,
  ChatAudioAttachment,
  ChatLiveMessage,
  ChatPoll,
  PinnedMessage,
  PollSnapshot,
  SeenReadState,
  LocalChatMessage,
  MessageBlockedFeedback,
  SendStompChatMessagePayload,
} from './chat.models';
import {
  channelEventsTopic,
  isChannelEvent,
  mergePollEvent,
  mergeReadState,
  typingRemainingMs,
} from './chat-channel-events';
import { referenceTo } from './chat-reply.logic';
import { ChatMuteService } from './chat-mute.service';
import { ChatRecencyService } from './chat-recency.service';
import { ChatMessageModeratedEvent } from './chat-reports.models';
import { ChatSoundService } from './chat-sound.service';
import { chatSoundboardSoundById } from './chat-soundboard.catalog';
import { ChatStompService } from './chat-stomp.service';
import { ChatService, READ_STATE_PAGE_SIZE } from './chat.service';

/** Private feedback of the old @agente mentions, which the channel no longer offers. */
const OLD_AGENT_EVENTS: ReadonlySet<unknown> = new Set(['AGENT_PENDING', 'AGENT_UNAVAILABLE']);

/** Identifier the server gives a stored message; a local one cannot be answered yet. */
const SERVER_MESSAGE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Least time between two "typing" frames. The server note lasts three seconds and its limiter drops
 * frames inside two seconds, so a little margin keeps the indicator alive without being discarded.
 */
export const TYPING_SEND_INTERVAL_MS = 2400;

/** Wait before telling the server that the lines that just arrived were read. */
export const READ_MARK_DELAY_MS = 1000;

/** Private destination for moderation feedback guaranteed by Spring Security STOMP resolver. */
export const CHAT_FEEDBACK_DESTINATION = '/user/queue/chat-feedback';

/** Frame fields of a send that answers a message; none for a plain one. */
function replyFields(
  message: LocalChatMessage,
): Pick<SendStompChatMessagePayload, 'parentMessageId' | 'replyType'> {
  return message.replyTo ? { parentMessageId: message.replyTo.messageId, replyType: 'QUOTE' } : {};
}

/**
 * The full poll is the caller's view, but a live event with more votes may have arrived while the
 * request was in flight: keep those counts and take only the caller fields from the answer.
 */
function preferNewestPoll(full: ChatPoll, current: ChatPoll | undefined): ChatPoll {
  if (!current || full.totalVoters >= current.totalVoters) return full;
  return {
    ...current,
    myOptionIds: full.myOptionIds,
    canClose: full.status === 'OPEN' && full.canClose,
    status: full.status,
    closedAt: full.closedAt,
  };
}

/**
 * State manager for chat room channels implementing HU 4/4 and RF-CHT-12.
 *
 * Coordinates:
 * 1. Optimistic message publishing with unique `clientMessageId` tracking.
 * 2. Subscription to private STOMP queue `/user/queue/chat-feedback`.
 * 3. Immutable status correlation when blocked feedback arrives with `deliveryStatus: "BLOCKED"`.
 * 4. Recovery actions for authors: retry with new correlation UUID, edit and resend, or discard.
 */
@Injectable({ providedIn: 'root' })
export class ChatChannelStateService {
  private readonly stomp = inject(ChatStompService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly sound = inject(ChatSoundService, { optional: true });
  private readonly chat = inject(ChatService, { optional: true });
  private readonly recency = inject(ChatRecencyService, { optional: true });
  private readonly mute = inject(ChatMuteService, { optional: true });
  private readonly soundEngine = inject(NotificationSoundEngineService, { optional: true });

  /** Active channel/room identifier currently loaded in the session. */
  readonly currentChannelId = signal<string | null>(null);

  /** List of local chat messages including optimistic, delivered, and blocked items. */
  readonly messages = signal<readonly LocalChatMessage[]>([]);

  /** Message the next send answers (HU3/22), by its identifier; null when the next one is plain. */
  private readonly replyToId = signal<string | null>(null);

  /** Message the next send answers, while it is still in the channel. */
  readonly replyTarget = computed<LocalChatMessage | null>(() => {
    const id = this.replyToId();
    return id === null ? null : (this.messages().find(message => message.id === id) ?? null);
  });

  /** Notice holding the latest blocked feedback event for user-facing alert banners. */
  readonly latestBlockedFeedback = signal<MessageBlockedFeedback | null>(null);

  /** Pinned messages of the open course channel, newest pin first as the server orders them. */
  readonly pinnedMessages = signal<readonly PinnedMessage[]>([]);

  /**
   * When each member last read the open channel, from `GET /read-state` and the
   * `READ_STATE_UPDATED` events. Null until the first answer: the views keep the local notes.
   */
  readonly readState = signal<SeenReadState | null>(null);

  /** Other members writing in the open channel right now, by user id. */
  readonly typingUserIds = signal<readonly string[]>([]);

  /** Connection status mirrored from the STOMP protocol service. */
  readonly connectionStatus = this.stomp.status;

  /** Set of message ids the viewer reported in the current channel session. */
  readonly reportedMessageIds = signal<ReadonlySet<string>>(new Set());
  /** Reports the moderation let stand. The message keeps a reviewed mark and cannot be reported again. */
  readonly clearedReportIds = signal<ReadonlySet<string>>(new Set());

  /** Computed flag indicating whether any messages in this channel are currently blocked. */
  readonly hasBlockedMessages = computed(() =>
    this.messages().some(msg => msg.status === 'BLOCKED'),
  );

  /** Filtered list containing only the blocked messages in the current view. */
  readonly blockedMessages = computed(() =>
    this.messages().filter(msg => msg.status === 'BLOCKED'),
  );

  /** Count of messages currently in flight (`SENDING`). */
  readonly pendingCount = computed(
    () => this.messages().filter(msg => msg.status === 'SENDING').length,
  );

  /** Count of messages currently held under asynchronous moderation review (`PENDING_REVIEW`). */
  readonly pendingReviewCount = computed(
    () => this.messages().filter(msg => msg.status === 'PENDING_REVIEW').length,
  );

  /** Internal RxJS subscription to the private `/user/queue/chat-feedback` queue. */
  private feedbackSubscription: Subscription | null = null;
  /** Internal subscription to the public channel broadcast. */
  private channelSubscription: Subscription | null = null;
  /** Subscription to the channel events (pins, polls, voice notes, reads, typing). */
  private eventsSubscription: Subscription | null = null;
  /** Answers about the open channel still in flight (read state, a poll the viewer did not know). */
  private readonly requests = new Set<Subscription>();
  /** Signed-in person, learnt from the history seed; their own lines are never "them". */
  private viewerId: string | null = null;
  /** Polls and voice notes whose event arrived before their message, by message id. */
  private readonly pendingPolls = new Map<string, ChatPoll>();
  private readonly pendingAudio = new Map<string, ChatAudioAttachment>();
  /** Polls whose full, caller-specific state is already being read. */
  private readonly pendingPollFetches = new Set<string>();
  /** Polls that had a new event while their read was in flight, so they are read once more. */
  private readonly stalePollFetches = new Set<string>();
  /** Expiry of each typing note of another member. */
  private readonly typingTimers = new Map<string, ReturnType<typeof setTimeout>>();
  /** When this tab last told the channel it is typing; 0 when it is not. */
  private typingSentAt = 0;
  /** Pending "read" mark of the lines that arrived while the channel is open. */
  private readTimer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.stopTyping();
      this.teardownSubscriptions();
      this.clearChannelEvents();
    });
  }

  /**
   * Initializes the state for a specific channel ID, subscribes to the private
   * feedback queue and public messages, and sets up STOMP transport.
   *
   * @param channelId Target room/channel identifier.
   */
  initializeChannel(channelId: string): void {
    if (this.currentChannelId() === channelId && this.feedbackSubscription) {
      return;
    }

    this.teardownSubscriptions();
    this.currentChannelId.set(channelId);
    this.messages.set([]);
    this.latestBlockedFeedback.set(null);
    this.replyToId.set(null);
    this.reportedMessageIds.set(new Set());
    this.clearedReportIds.set(new Set());
    this.clearChannelEvents();

    // Ensure STOMP is connected
    this.stomp.connect();

    // 1. Subscribe to private feedback queue (/user/queue/chat-feedback)
    this.feedbackSubscription = this.stomp
      .subscribe<MessageBlockedFeedback>(CHAT_FEEDBACK_DESTINATION)
      .subscribe({
        next: feedback => {
          this.handleFeedback(feedback);
        },
      });

    const channelTopic = `/topic/channels/${channelId}`;
    this.channelSubscription = this.stomp
      .subscribe<ChatLiveMessage | ChatMessageModeratedEvent>(channelTopic)
      .subscribe({
        next: broadcast => {
          this.handlePublicBroadcast(broadcast);
        },
      });

    this.eventsSubscription = this.stomp
      .subscribe<unknown>(channelEventsTopic(channelId))
      .subscribe({
        next: event => {
          if (isChannelEvent(event)) this.handleChannelEvent(event);
        },
      });

    this.loadReadState(channelId);
  }

  /**
   * Stops listening to a channel when the person is no longer looking at it.
   *
   * Listening is what the server reads as "this person has the chat open": it does not announce
   * the messages of that channel to them and counts them as already read. The service lives as
   * long as the app, so a conversation that closed without leaving would keep both going.
   * Leaving a channel that is not the current one does nothing, so a view that is torn down after
   * the next one opened cannot cut it off.
   *
   * @param channelId Channel the view was showing.
   */
  leaveChannel(channelId: string): void {
    if (this.currentChannelId() !== channelId) {
      return;
    }
    this.stopTyping();
    this.teardownSubscriptions();
    this.clearChannelEvents();
    this.currentChannelId.set(null);
    this.messages.set([]);
    this.latestBlockedFeedback.set(null);
    this.replyToId.set(null);
    this.reportedMessageIds.set(new Set());
    this.clearedReportIds.set(new Set());
  }

  /**
   * Empties the local thread of the channel on screen, without touching the live subscriptions.
   * The server already hides the history for this person; dropping the local lines first keeps
   * {@link seedDelivered} from merging them back when the history is fetched again.
   */
  clearLocalMessages(): void {
    this.messages.set([]);
    this.latestBlockedFeedback.set(null);
    this.replyToId.set(null);
  }

  /**
   * Makes the next send an answer to a message. Only a delivered message the server has stored can be
   * answered: the backend refuses a parent it does not know.
   *
   * @param messageId Identifier of the message to answer.
   */
  startReply(messageId: string): void {
    const target = this.messages().find(message => message.id === messageId);
    if (target?.status === 'DELIVERED' && SERVER_MESSAGE_ID.test(target.id)) {
      this.replyToId.set(target.id);
    }
  }

  /** Leaves the next send as a plain message. */
  cancelReply(): void {
    this.replyToId.set(null);
  }

  /**
   * Sends a message with optimistic delivery tracking.
   * Generates a new `clientMessageId` (UUIDv4) and publishes to `/app/channels/{channelId}/send`.
   *
   * @param authorId Current authenticated user UUID.
   * @param text Message body string.
   * @param mentions People the message mentions (HU3/16); left out of the frame when empty.
   * @returns The generated `clientMessageId` used for correlation.
   */
  sendMessage(authorId: string, text: string, mentions: readonly string[] = []): string {
    const channelId = this.currentChannelId();
    if (!channelId) {
      throw new Error('Cannot send message: No active channel initialized.');
    }

    const trimmed = text.trim();
    if (!trimmed) {
      throw new Error('Cannot send empty message.');
    }

    const clientMessageId = crypto.randomUUID();
    const nowIso = new Date().toISOString();
    const parent = this.replyTarget();
    const replyTo = parent ? referenceTo(parent) : null;

    const optimisticMessage: LocalChatMessage = {
      id: clientMessageId,
      clientMessageId,
      channelId,
      authorId,
      text: trimmed,
      status: 'SENDING',
      from: 'me',
      createdAt: nowIso,
      ...(mentions.length > 0 ? { mentions } : {}),
      ...(replyTo ? { replyTo } : {}),
    };

    // Append optimistic message to local state
    this.messages.update(current => [...current, optimisticMessage]);

    const payload: SendStompChatMessagePayload = {
      content: trimmed,
      clientMessageId,
      ...(mentions.length > 0 ? { mentions } : {}),
      ...(replyTo ? { parentMessageId: replyTo.messageId, replyType: 'QUOTE' as const } : {}),
    };

    this.stomp.send(`/app/channels/${channelId}/send`, payload);
    // One message answers one message: the next send is plain again.
    this.replyToId.set(null);
    // The text left the field: the others stop reading "escribiendo…".
    this.stopTyping();

    return clientMessageId;
  }

  /**
   * Places the newest-first history page ahead of lines that are still local.
   * Lines already present keep the optimistic copy when it is not delivered yet.
   */
  seedDelivered(items: readonly ChannelMessage[], viewerId: string): void {
    this.viewerId = viewerId;
    const channelId = this.currentChannelId() ?? '';
    const historical = [...items]
      .reverse()
      .map(item => this.toDelivered(item, channelId, viewerId));
    const historicalIds = new Set(historical.map(item => item.id));

    this.messages.update(current => {
      const extras = current.filter(
        message => message.status !== 'DELIVERED' && !historicalIds.has(message.id),
      );
      return [...historical, ...extras];
    });

    this.restoreReportMarks(items);
  }

  /**
   * Re-marks the lines the viewer reported before a reload. The server keeps the report, so a
   * reported line that stands again (the moderation cleared it) gets its reviewed mark and, like
   * one still in review or taken down, cannot be reported twice.
   */
  private restoreReportMarks(items: readonly ChannelMessage[]): void {
    const reported = items.filter(item => item.reported === true);
    if (reported.length === 0) {
      return;
    }
    this.reportedMessageIds.update(set => new Set([...set, ...reported.map(item => item.id)]));
    const cleared = reported.filter(item => !item.moderation).map(item => item.id);
    if (cleared.length > 0) {
      this.clearedReportIds.update(set => new Set([...set, ...cleared]));
    }
  }

  /** Dispatches the private feedback: a message of the viewer was blocked. */
  handleFeedback(feedback: MessageBlockedFeedback): void {
    if (!feedback || OLD_AGENT_EVENTS.has((feedback as { eventType?: unknown }).eventType)) {
      // The queue may still carry the old @agente states: the channel no longer offers it.
      return;
    }
    this.handleBlockedFeedback(feedback);
  }

  /**
   * Correlates blocked feedback with the optimistic line by `clientMessageId`,
   * then by `messageId`.
   *
   * @returns `true` when a local line was updated.
   */
  handleBlockedFeedback(feedback: MessageBlockedFeedback): boolean {
    if (feedback?.deliveryStatus !== 'BLOCKED') {
      return false;
    }

    const correlationId = feedback.clientMessageId ?? feedback.messageId;
    if (!correlationId) {
      return false;
    }

    let updated = false;

    this.messages.update(list =>
      list.map(msg => {
        if (msg.clientMessageId === correlationId || msg.id === correlationId) {
          updated = true;
          return {
            ...msg,
            id: feedback.messageId,
            status: 'BLOCKED',
            moderationStatus: 'BLOCKED',
            isPendingLocal: false,
            displayMessage: feedback.displayMessage,
            blockedAt: feedback.timestamp,
          };
        }
        return msg;
      }),
    );

    if (updated) {
      this.latestBlockedFeedback.set(feedback);
    }

    return updated;
  }

  /**
   * Marks a message as held under asynchronous moderation review (F1).
   *
   * @param correlationId clientMessageId or server messageId.
   */
  markPendingReview(correlationId: string): boolean {
    let updated = false;
    this.messages.update(list =>
      list.map(msg => {
        if (
          (msg.clientMessageId === correlationId || msg.id === correlationId) &&
          msg.status === 'SENDING'
        ) {
          updated = true;
          return {
            ...msg,
            status: 'PENDING_REVIEW',
            moderationStatus: 'PENDING_REVIEW',
            isPendingLocal: true,
          };
        }
        return msg;
      }),
    );
    return updated;
  }

  /**
   * Retries delivery of a blocked or failed message.
   * Generates a NEW `clientMessageId` (UUIDv4), resets status to `'SENDING'`,
   * and dispatches a new STOMP frame.
   *
   * @param clientMessageId The original correlation ID of the message to retry.
   * @returns The newly assigned correlation UUID, or `null` if the message was not found.
   */
  retryMessage(clientMessageId: string): string | null {
    const target = this.messages().find(m => m.clientMessageId === clientMessageId);
    if (!target) {
      return null;
    }

    const newCorrelationId = crypto.randomUUID();
    const nowIso = new Date().toISOString();

    this.messages.update(list =>
      list.map(msg => {
        if (msg.clientMessageId === clientMessageId) {
          return {
            ...msg,
            id: newCorrelationId,
            clientMessageId: newCorrelationId,
            status: 'SENDING',
            moderationStatus: undefined,
            conductBlock: undefined,
            createdAt: nowIso,
            displayMessage: undefined,
            blockedAt: undefined,
            errorMessage: undefined,
          };
        }
        return msg;
      }),
    );

    this.stomp.send(`/app/channels/${target.channelId}/send`, {
      content: target.text,
      clientMessageId: newCorrelationId,
      ...(target.mentions?.length ? { mentions: target.mentions } : {}),
      ...replyFields(target),
    });

    return newCorrelationId;
  }

  /**
   * Edits the body of a previously blocked message and attempts resubmission.
   * Generates a new correlation UUID to prevent collisions with prior moderation records.
   *
   * @param clientMessageId Correlation ID of the message being edited.
   * @param newText Revised message text content.
   * @returns The new correlation UUID, or `null` if not found.
   */
  editMessage(clientMessageId: string, newText: string): string | null {
    const target = this.messages().find(m => m.clientMessageId === clientMessageId);
    if (!target) {
      return null;
    }

    const trimmed = newText.trim();
    if (!trimmed) {
      return null;
    }

    const newCorrelationId = crypto.randomUUID();
    const nowIso = new Date().toISOString();

    this.messages.update(list =>
      list.map(msg => {
        if (msg.clientMessageId === clientMessageId) {
          return {
            ...msg,
            id: newCorrelationId,
            clientMessageId: newCorrelationId,
            text: trimmed,
            status: 'SENDING',
            moderationStatus: undefined,
            conductBlock: undefined,
            createdAt: nowIso,
            displayMessage: undefined,
            blockedAt: undefined,
            errorMessage: undefined,
          };
        }
        return msg;
      }),
    );

    // The new text may no longer name the people the first one mentioned, so it mentions nobody.
    this.stomp.send(`/app/channels/${target.channelId}/send`, {
      content: trimmed,
      clientMessageId: newCorrelationId,
      ...replyFields(target),
    });

    return newCorrelationId;
  }

  /**
   * Permanently discards a blocked or failed message from the local thread.
   *
   * @param clientMessageId Correlation ID of the message to remove.
   */
  discardMessage(clientMessageId: string): void {
    this.messages.update(list => list.filter(m => m.clientMessageId !== clientMessageId));

    if (this.latestBlockedFeedback()?.clientMessageId === clientMessageId) {
      this.latestBlockedFeedback.set(null);
    }
  }

  /**
   * Clears the active top-level blocked notice banner.
   */
  clearBlockedNotice(): void {
    this.latestBlockedFeedback.set(null);
  }

  /** Records a message the viewer reported, so the view can show the review state. */
  markReported(messageId: string): void {
    this.reportedMessageIds.update(set => new Set([...set, messageId]));
  }

  /** The report was turned down: the message stands, with a reviewed mark, and cannot be reported again. */
  markReportCleared(messageId: string): void {
    this.markReported(messageId);
    this.clearedReportIds.update(set => new Set([...set, messageId]));
  }

  /** The report was accepted: the message is blocked for breaking the conduct rules. */
  markReportDenied(messageId: string): void {
    this.markReported(messageId);
    this.messages.update(list =>
      list.map(message => {
        const id = message.id || message.clientMessageId;
        if (id !== messageId) {
          return message;
        }
        return { ...message, status: 'BLOCKED', moderationStatus: 'BLOCKED', conductBlock: true };
      }),
    );
  }

  /**
   * Internal dispatcher for incoming public broadcast messages and moderation events from the channel topic.
   */
  handlePublicBroadcast(payload: ChatLiveMessage | ChatMessageModeratedEvent): void {
    if (!payload) {
      return;
    }

    if ('eventType' in payload && payload.eventType === 'MESSAGE_MODERATED') {
      this.handleMessageModeratedEvent(payload);
      return;
    }

    this.handlePublicMessageBroadcast(payload as ChatLiveMessage);
  }

  /**
   * Updates state when a real-time moderation event arrives from /topic/channels/{channelId}.
   */
  handleMessageModeratedEvent(event: ChatMessageModeratedEvent | null | undefined): boolean {
    if (!event?.messageId) {
      return false;
    }

    const currentList = this.messages();
    const exists = currentList.some(
      msg => msg.id === event.messageId || msg.clientMessageId === event.messageId,
    );
    if (!exists) {
      return false;
    }

    this.messages.update(list =>
      list.map(msg => {
        if (msg.id !== event.messageId && msg.clientMessageId !== event.messageId) {
          return msg;
        }
        if (event.moderationStatus === 'PENDING') {
          // A report put the line in review for the whole room: it stays, with the review copy.
          return {
            ...msg,
            status: 'DELIVERED',
            moderationStatus: 'PENDING_REVIEW',
            text: event.displayMessage,
          };
        }
        if (event.moderationStatus === 'ALLOWED') {
          // The verdict cleared the line: its original text comes back.
          return {
            ...msg,
            status: 'DELIVERED',
            moderationStatus: 'ALLOWED',
            text: event.displayMessage,
            conductBlock: false,
            displayMessage: undefined,
          };
        }
        return {
          ...msg,
          status: 'BLOCKED',
          moderationStatus: 'BLOCKED',
          displayMessage: event.displayMessage,
          conductBlock: true,
          blockedAt: event.timestamp,
        };
      }),
    );
    if (event.moderationStatus === 'ALLOWED' && this.reportedMessageIds().has(event.messageId)) {
      this.markReportCleared(event.messageId);
    }
    return true;
  }

  /**
   * Internal handler for incoming public broadcast messages from the channel topic.
   */
  private handlePublicMessageBroadcast(broadcast: ChatLiveMessage): void {
    if (!broadcast?.messageId) {
      return;
    }
    // Every published message moves its room to the top of the list, the person's own included:
    // the activity queue does not tell an author about their own message.
    this.recency?.touch(broadcast.channelId || this.currentChannelId(), broadcast.createdAt);

    const pending = this.messages().find(
      message =>
        (message.status === 'SENDING' || message.status === 'PENDING_REVIEW') &&
        message.authorId === broadcast.authorId &&
        message.text === broadcast.body,
    );
    if (pending) {
      this.messages.update(list =>
        list.map(message =>
          message.clientMessageId === pending.clientMessageId
            ? {
                ...message,
                id: broadcast.messageId,
                status: 'DELIVERED',
                moderationStatus: 'ALLOWED',
                isPendingLocal: false,
                // The server time, so the read marks of the others compare with the same clock.
                ...(broadcast.createdAt ? { createdAt: broadcast.createdAt } : {}),
                ...(broadcast.replyTo ? { replyTo: broadcast.replyTo } : {}),
              }
            : message,
        ),
      );
      return;
    }

    const existing = this.messages().find(message => message.id === broadcast.messageId);
    if (existing) {
      if (existing.status !== 'BLOCKED' && existing.moderationStatus !== 'BLOCKED') {
        return;
      }
      // A blocked message is published only when the server releases its text for the
      // same author. Without that text, or from someone else, the block stays.
      const text = broadcast.body?.trim() ? broadcast.body : null;
      const sameAuthor = !existing.authorId || existing.authorId === broadcast.authorId;
      if (!text || !sameAuthor) {
        return;
      }
      this.messages.update(list =>
        list.map(message =>
          message.id === broadcast.messageId
            ? {
                ...message,
                text,
                status: 'DELIVERED',
                moderationStatus: 'ALLOWED',
              }
            : message,
        ),
      );
      if (this.reportedMessageIds().has(broadcast.messageId)) {
        this.markReportCleared(broadcast.messageId);
      }
      return;
    }

    const channelId = broadcast.channelId ? broadcast.channelId : (this.currentChannelId() ?? '');
    const agent = broadcast.authorType === 'AGENT' || broadcast.authorRole === AGENT_ROLE;
    // A poll or a voice note sent from this tab over HTTP comes back on the topic too.
    const own = this.viewerId !== null && broadcast.authorId === this.viewerId;
    const incomingMessage: LocalChatMessage = this.withAttachments({
      id: broadcast.messageId,
      clientMessageId: broadcast.messageId,
      channelId,
      authorId: broadcast.authorId,
      text: broadcast.body,
      status: 'DELIVERED',
      from: own ? 'me' : 'them',
      createdAt: broadcast.createdAt,
      ...(broadcast.mentions?.length ? { mentions: broadcast.mentions } : {}),
      ...(broadcast.replyTo ? { replyTo: broadcast.replyTo } : {}),
      ...(agent ? { agent: true, citations: broadcast.citations ?? [] } : {}),
      ...(broadcast.broadcast ? { broadcast: true } : {}),
    });

    this.messages.update(list => [...list, incomingMessage]);
    if (!own) {
      this.dropTyping(broadcast.authorId);
      this.scheduleReadMark();
    }
    this.sound?.onIncomingMessage(channelId, broadcast.authorId, broadcast.messageId);
  }

  /**
   * Tells the others that the viewer is writing, at most every {@link TYPING_SEND_INTERVAL_MS}
   * while it lasts; `false` ends it at once (send, blur, leaving the room).
   */
  notifyTyping(typing: boolean): void {
    const channelId = this.currentChannelId();
    if (!channelId) return;
    if (!typing) {
      this.stopTyping();
      return;
    }
    const now = Date.now();
    if (this.typingSentAt !== 0 && now - this.typingSentAt < TYPING_SEND_INTERVAL_MS) return;
    this.typingSentAt = now;
    this.stomp.send(`/app/channels/${channelId}/typing`, { typing: true });
  }

  /** Pinned messages of the open course channel. A failure keeps the list it had. */
  loadPins(): void {
    const channelId = this.currentChannelId();
    if (!channelId || !this.chat) return;
    this.track(
      this.chat.pins(channelId).subscribe({
        next: answer => {
          if (this.currentChannelId() === channelId) {
            this.pinnedMessages.set(answer.pinnedMessages ?? []);
          }
        },
        error: () => undefined,
      }),
    );
  }

  /** The pins after a change the viewer made, as the server answered it. */
  setPins(pins: readonly PinnedMessage[]): void {
    this.pinnedMessages.set(pins);
  }

  /**
   * Places a poll in its line: the one the viewer just created or voted, or one read again. The
   * line is added when the live message has not arrived yet; it then finds it and does not repeat.
   */
  upsertPoll(poll: ChatPoll, authorId: string | null = this.viewerId): void {
    const exists = this.messages().some(message => message.id === poll.messageId);
    if (!exists) {
      if (!authorId) {
        this.pendingPolls.set(poll.messageId, poll);
        return;
      }
      this.messages.update(list => [
        ...list,
        {
          id: poll.messageId,
          clientMessageId: poll.messageId,
          channelId: poll.channelId,
          authorId,
          text: poll.question,
          status: 'DELIVERED',
          from: authorId === this.viewerId ? 'me' : 'them',
          createdAt: poll.createdAt,
          kind: 'POLL',
          poll,
        },
      ]);
      return;
    }
    this.messages.update(list =>
      list.map(message =>
        message.id === poll.messageId ? { ...message, kind: 'POLL', poll } : message,
      ),
    );
  }

  /**
   * Places a voice note the viewer just sent. The backend also broadcasts its placeholder line,
   * which then finds this one and does not repeat.
   */
  upsertAudio(sent: AudioMessageSent, authorId: string): void {
    if (this.messages().some(message => message.id === sent.messageId)) {
      this.attachAudio(sent.messageId, sent.audio);
      return;
    }
    this.messages.update(list => [
      ...list,
      {
        id: sent.messageId,
        clientMessageId: sent.messageId,
        channelId: sent.channelId,
        authorId,
        text: '',
        status: 'DELIVERED',
        from: 'me',
        createdAt: new Date().toISOString(),
        kind: 'AUDIO',
        audio: sent.audio,
      },
    ]);
  }

  /** Dispatches one event of `/topic/channels/{channelId}/events`. */
  handleChannelEvent(event: ChannelEvent): void {
    const channelId = this.currentChannelId();
    if (!channelId || (event.channelId && event.channelId !== channelId)) return;
    switch (event.eventType) {
      case 'PINNED_CHANGED':
        this.pinnedMessages.set(event.pinnedMessages ?? []);
        return;
      case 'POLL_UPDATED':
        this.handlePollEvent(event.poll);
        return;
      case 'AUDIO_MESSAGE':
        this.attachAudio(event.messageId, event.audio);
        return;
      case 'READ_STATE_UPDATED':
        this.readState.update(current =>
          mergeReadState(current ?? new Map(), [
            { userId: event.userId, lastReadAt: event.lastReadAt },
          ]),
        );
        return;
      case 'TYPING':
        this.handleTyping(event.userId, event.typing, event.expiresAt);
        return;
      case 'SOUND_EFFECT':
        if (event.userId !== this.viewerId && !(this.mute?.isMuted(channelId) ?? false)) {
          this.playSoundboardEffect(event.soundId);
        }
        return;
    }
  }

  /**
   * Plays a soundboard effect on this device, at the volume of the app and only while the
   * sounds are not muted, so it follows the same switch and slider as the rest of the sounds.
   */
  private playSoundboardEffect(soundId: string): void {
    const sound = chatSoundboardSoundById(soundId);
    if (!sound) {
      return;
    }
    this.soundEngine?.playLocalSound(encodeURI(sound.path));
  }

  /**
   * Sends an ephemeral soundboard effect to the open channel. The sound is not persisted as a
   * message; receivers play it only if they have the chat open.
   */
  sendSoundEffect(soundId: string): boolean {
    const channelId = this.currentChannelId();
    if (!channelId || !soundId) {
      return false;
    }
    this.stomp.send(`/app/channels/${channelId}/sound-effect`, { soundId });
    if (!(this.mute?.isMuted(channelId) ?? false)) {
      this.playSoundboardEffect(soundId);
    }
    return true;
  }

  private handlePollEvent(incoming: PollSnapshot): void {
    const line = this.messages().find(message => message.id === incoming.messageId);
    if (line?.poll) {
      // The counts are shown at once; the viewer's vote stays the one already known until the full
      // poll below answers.
      this.upsertPoll(mergePollEvent(line.poll, incoming));
    } else {
      // The live event has no caller fields. Show a neutral poll at once (no vote, no close right)
      // while the full poll is read, so the card never receives an undefined vote or close right.
      const neutral = mergePollEvent(undefined, incoming);
      if (line) {
        this.upsertPoll(neutral);
      } else {
        this.pendingPolls.set(incoming.messageId, neutral);
      }
    }
    // The event does not say who voted, so a vote the viewer cast from another session or device
    // can only be learnt from the full poll, which is the only answer that carries `myOptionIds`.
    this.readFullPoll(incoming.pollId);
  }

  /**
   * Reads the caller's view of a poll. One read runs at a time per poll: an event that arrives while
   * it is in flight marks the poll to be read again, so the answer of the first read never leaves
   * older counts or an older vote on screen.
   */
  private readFullPoll(pollId: string): void {
    if (!this.chat) return;
    if (this.pendingPollFetches.has(pollId)) {
      this.stalePollFetches.add(pollId);
      return;
    }
    this.pendingPollFetches.add(pollId);
    const channelId = this.currentChannelId();
    const finish = (): void => {
      this.pendingPollFetches.delete(pollId);
      if (this.stalePollFetches.delete(pollId) && this.currentChannelId() === channelId) {
        this.readFullPoll(pollId);
      }
    };
    this.track(
      this.chat.poll(pollId).subscribe({
        next: poll => {
          if (poll && this.currentChannelId() === channelId) {
            const current = this.messages().find(message => message.id === poll.messageId)?.poll;
            const next = preferNewestPoll(poll, current);
            if (this.messages().some(message => message.id === next.messageId)) {
              this.upsertPoll(next);
            } else {
              this.pendingPolls.set(next.messageId, next);
            }
          }
          finish();
        },
        error: finish,
      }),
    );
  }

  private attachAudio(messageId: string, audio: ChatAudioAttachment): void {
    if (!this.messages().some(message => message.id === messageId)) {
      this.pendingAudio.set(messageId, audio);
      return;
    }
    this.messages.update(list =>
      list.map(message =>
        message.id === messageId ? { ...message, kind: 'AUDIO', audio } : message,
      ),
    );
  }

  /** A line that arrives after its poll or voice note takes them. */
  private withAttachments(message: LocalChatMessage): LocalChatMessage {
    const poll = this.pendingPolls.get(message.id);
    if (poll) {
      this.pendingPolls.delete(message.id);
      return { ...message, kind: 'POLL', poll };
    }
    const audio = this.pendingAudio.get(message.id);
    if (audio) {
      this.pendingAudio.delete(message.id);
      return { ...message, kind: 'AUDIO', audio };
    }
    return message;
  }

  private handleTyping(userId: string, typing: boolean, expiresAt: string): void {
    if (!userId || userId === this.viewerId) return;
    const remaining = typing ? typingRemainingMs(expiresAt, Date.now()) : 0;
    if (remaining <= 0) {
      this.dropTyping(userId);
      return;
    }
    clearTimeout(this.typingTimers.get(userId));
    this.typingTimers.set(
      userId,
      setTimeout(() => this.dropTyping(userId), remaining),
    );
    if (!this.typingUserIds().includes(userId)) {
      this.typingUserIds.update(ids => [...ids, userId]);
    }
  }

  private dropTyping(userId: string): void {
    clearTimeout(this.typingTimers.get(userId));
    this.typingTimers.delete(userId);
    if (this.typingUserIds().includes(userId)) {
      this.typingUserIds.update(ids => ids.filter(id => id !== userId));
    }
  }

  /** Ends the viewer's typing note, if this tab had started one. */
  private stopTyping(): void {
    const channelId = this.currentChannelId();
    if (!channelId || this.typingSentAt === 0) return;
    this.typingSentAt = 0;
    this.stomp.send(`/app/channels/${channelId}/typing`, { typing: false });
  }

  private loadReadState(channelId: string): void {
    if (!this.chat) return;
    const chat = this.chat;
    this.track(
      chat
        .readState(channelId, 0, READ_STATE_PAGE_SIZE)
        .pipe(
          switchMap(first => {
            if (first.totalPages <= 1) return of([first]);
            const rest = Array.from({ length: first.totalPages - 1 }, (_, index) =>
              chat.readState(channelId, index + 1, READ_STATE_PAGE_SIZE),
            );
            return forkJoin(rest).pipe(map(pages => [first, ...pages]));
          }),
          catchError(() => of(null)),
        )
        .subscribe(pages => {
          // A partial map cannot answer "everyone read it": keep the local fallback instead.
          if (!pages || this.currentChannelId() !== channelId) return;
          const members = pages.flatMap(page => page.members ?? []);
          this.readState.update(current =>
            mergeReadState(current ?? new Map<string, string | null>(), members),
          );
        }),
    );
  }

  /**
   * Lines that arrive while the channel is open count as read: the server is told once they
   * settle, so the others see "visto" without the viewer leaving and coming back. A hidden tab
   * reads nothing: the mark waits for the next line that arrives while it is on screen.
   */
  private scheduleReadMark(): void {
    const channelId = this.currentChannelId();
    if (!channelId || !this.chat || this.readTimer !== null) return;
    this.readTimer = setTimeout(() => {
      this.readTimer = null;
      if (this.currentChannelId() !== channelId || !this.chat) return;
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return;
      this.track(
        this.chat
          .markRead(channelId)
          .pipe(catchError(() => of(null)))
          .subscribe(),
      );
    }, READ_MARK_DELAY_MS);
  }

  /** Keeps an answer about the open channel, so leaving it cancels what is still in flight. */
  private track(subscription: Subscription): void {
    if (subscription.closed) return;
    this.requests.add(subscription);
    subscription.add(() => this.requests.delete(subscription));
  }

  /** Forgets everything the events of the previous channel left. */
  private clearChannelEvents(): void {
    this.requests.forEach(subscription => subscription.unsubscribe());
    this.requests.clear();
    this.pinnedMessages.set([]);
    this.readState.set(null);
    this.typingTimers.forEach(timer => clearTimeout(timer));
    this.typingTimers.clear();
    if (this.typingUserIds().length > 0) this.typingUserIds.set([]);
    this.pendingPolls.clear();
    this.pendingAudio.clear();
    this.pendingPollFetches.clear();
    this.stalePollFetches.clear();
    this.typingSentAt = 0;
    if (this.readTimer !== null) {
      clearTimeout(this.readTimer);
      this.readTimer = null;
    }
  }

  private toDelivered(item: ChannelMessage, channelId: string, viewerId: string): LocalChatMessage {
    const kind =
      item.kind === 'POLL' && item.poll
        ? 'POLL'
        : item.kind === 'AUDIO' && item.audio
          ? 'AUDIO'
          : null;
    // The server already swapped the text for the in-review or removal copy of a moderated line.
    const taken = item.moderation === 'BLOCKED';
    const reviewing = item.moderation === 'PENDING';
    return {
      id: item.id,
      clientMessageId: item.id,
      channelId,
      authorId: item.authorId,
      text: item.content,
      status: taken ? 'BLOCKED' : 'DELIVERED',
      ...(taken
        ? { moderationStatus: 'BLOCKED' as const, conductBlock: true, displayMessage: item.content }
        : reviewing
          ? { moderationStatus: 'PENDING_REVIEW' as const }
          : {}),
      from: item.authorId === viewerId ? 'me' : 'them',
      createdAt: item.createdAt,
      ...(item.mentions?.length ? { mentions: item.mentions } : {}),
      ...(item.replyTo ? { replyTo: item.replyTo } : {}),
      ...(item.authorType === 'AGENT' || item.authorRole === AGENT_ROLE
        ? { agent: true, citations: item.citations ?? [] }
        : {}),
      ...(kind === 'POLL' && item.poll ? { kind, poll: item.poll } : {}),
      ...(kind === 'AUDIO' && item.audio ? { kind, audio: item.audio } : {}),
      ...(item.broadcast ? { broadcast: true } : {}),
    };
  }

  /**
   * Tears down active topic and feedback subscriptions.
   */
  private teardownSubscriptions(): void {
    if (this.feedbackSubscription) {
      this.feedbackSubscription.unsubscribe();
      this.feedbackSubscription = null;
    }

    if (this.channelSubscription) {
      this.channelSubscription.unsubscribe();
      this.channelSubscription = null;
    }

    if (this.eventsSubscription) {
      this.eventsSubscription.unsubscribe();
      this.eventsSubscription = null;
    }
  }
}
