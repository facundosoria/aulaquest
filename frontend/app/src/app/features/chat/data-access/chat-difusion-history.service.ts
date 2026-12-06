import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, Subscription, forkJoin, map, tap } from 'rxjs';

import { onSessionReset } from '../../../core/auth/session-reset';
import {
  BroadcastCreated,
  BroadcastDetail,
  BroadcastMessageResult,
  BroadcastMessageSummary,
  BroadcastPageOf,
  BroadcastRecipient,
  BroadcastSummary,
} from './chat.models';
import { BROADCAST_MESSAGES_PAGE_SIZE, ChatService } from './chat.service';

/** A campaign of the history: its name, its audience size and its newest message. */
export type DifusionHistoryItem = BroadcastSummary;

/** The campaign open on screen: its audience and one page of its messages, newest first. */
export interface DifusionThread {
  readonly broadcastId: string;
  readonly name: string;
  readonly courseNames: readonly string[];
  readonly recipients: readonly BroadcastRecipient[];
  readonly messageCount: number;
  readonly messages: readonly BroadcastMessageSummary[];
  /** Zero-based page of `messages`. */
  readonly page: number;
  readonly totalPages: number;
}

/** Whether the history list could be read. */
export type DifusionHistoryStatus = 'idle' | 'loading' | 'ready' | 'error';

/**
 * The diffusion campaigns of the signed-in person, read from and written to
 * `/api/notifications/chat/broadcasts`. Nothing is kept in the browser: each change waits for the
 * server and only then shows up, so the history after a reload is the same one.
 */
@Injectable({ providedIn: 'root' })
export class ChatDifusionHistoryService {
  private readonly chat = inject(ChatService);

  private readonly itemsState = signal<readonly DifusionHistoryItem[]>([]);
  private readonly statusState = signal<DifusionHistoryStatus>('idle');
  private readonly threadState = signal<DifusionThread | null>(null);
  private readonly threadLoadingState = signal(false);
  private readonly threadFailedState = signal(false);
  private readonly lastResultState = signal<BroadcastMessageResult | null>(null);
  private threadRequest: Subscription | null = null;
  /** The campaign last asked for, so a failed read can be retried. */
  private requestedId: string | null = null;
  private listRequest: Subscription | null = null;
  /** Page whose read failed, so the retry asks for that one and not the one on screen. */
  private failedPage: number | null = null;

  /** Campaigns, newest first. */
  readonly items = this.itemsState.asReadonly();
  readonly status = this.statusState.asReadonly();
  /** The campaign open on screen, or null for a new one. */
  readonly thread = this.threadState.asReadonly();
  readonly threadLoading = this.threadLoadingState.asReadonly();
  /**
   * The open campaign or its messages could not be read. Nothing may be sent until it is read
   * again or a new campaign is started: the audience on screen may still be the previous one.
   */
  readonly threadFailed = this.threadFailedState.asReadonly();
  /** Result of the last message sent from this screen, with the recipients that failed. */
  readonly lastResult = this.lastResultState.asReadonly();
  readonly selectedId = computed(() => this.threadState()?.broadcastId ?? null);

  constructor() {
    onSessionReset(() => this.reset());
  }

  /** Drops what was read. Called when the session ends. */
  reset(): void {
    this.listRequest?.unsubscribe();
    this.threadRequest?.unsubscribe();
    this.itemsState.set([]);
    this.statusState.set('idle');
    this.clearThread();
  }

  /** Reads the history again. */
  load(): void {
    this.listRequest?.unsubscribe();
    this.statusState.set('loading');
    this.listRequest = this.chat.broadcasts().subscribe({
      next: page => {
        this.itemsState.set(page.content ?? []);
        this.statusState.set('ready');
      },
      error: () => this.statusState.set('error'),
    });
  }

  /** Opens a campaign: its audience and its newest messages. */
  open(broadcastId: string): void {
    this.threadRequest?.unsubscribe();
    this.requestedId = broadcastId;
    this.failedPage = null;
    this.lastResultState.set(null);
    this.threadFailedState.set(false);
    this.threadLoadingState.set(true);
    this.threadRequest = forkJoin({
      detail: this.chat.broadcastDetail(broadcastId),
      page: this.chat.broadcastMessages(broadcastId, 0),
    }).subscribe({
      next: ({ detail, page }) => {
        this.threadState.set(threadOf(detail, page));
        this.threadLoadingState.set(false);
      },
      error: () => {
        this.threadState.set(null);
        this.threadFailedState.set(true);
        this.threadLoadingState.set(false);
      },
    });
  }

  /** Shows another page of the messages of the open campaign. */
  showPage(page: number): void {
    const thread = this.threadState();
    if (!thread || page < 0 || page >= thread.totalPages) return;
    if (page === thread.page) {
      // Back to the page on screen before another one arrived: drop that read, or it would
      // land later and move the screen to the page the person left.
      if (this.threadLoadingState()) {
        this.threadRequest?.unsubscribe();
        this.threadLoadingState.set(false);
      }
      return;
    }
    this.loadThreadPage(thread.broadcastId, page);
  }

  /** Tries the campaign, or the failed page of it, again without leaving the screen. */
  retryThread(): void {
    const thread = this.threadState();
    if (thread) {
      this.loadThreadPage(thread.broadcastId, this.failedPage ?? thread.page);
      return;
    }
    if (this.requestedId) this.open(this.requestedId);
  }

  private loadThreadPage(broadcastId: string, page: number): void {
    this.threadRequest?.unsubscribe();
    this.threadFailedState.set(false);
    this.threadLoadingState.set(true);
    this.threadRequest = this.chat.broadcastMessages(broadcastId, page).subscribe({
      next: result => {
        this.failedPage = null;
        this.threadState.update(current =>
          current?.broadcastId === broadcastId ? withPage(current, result) : current,
        );
        this.threadLoadingState.set(false);
      },
      error: () => {
        this.failedPage = page;
        this.threadFailedState.set(true);
        this.threadLoadingState.set(false);
      },
    });
  }

  /** Leaves the open campaign, so the next send creates a new one. */
  clearThread(): void {
    this.threadRequest?.unsubscribe();
    this.requestedId = null;
    this.failedPage = null;
    this.threadState.set(null);
    this.threadLoadingState.set(false);
    this.threadFailedState.set(false);
    this.lastResultState.set(null);
  }

  /** Creates a campaign with its first message. It is listed only once the server stored it. */
  create(
    name: string,
    body: string,
    recipients: readonly BroadcastRecipient[],
    idempotencyKey?: string,
  ): Observable<BroadcastCreated> {
    return this.chat.createBroadcast({ name, body, recipients }, idempotencyKey).pipe(
      tap(created => {
        const summary = summaryOf(created.message);
        const echoed = created.name?.trim() ?? '';
        const storedName = !echoed || echoed === body.trim() ? name : echoed;
        this.itemsState.update(items => [
          {
            broadcastId: created.broadcastId,
            name: storedName,
            createdAt: created.createdAt,
            recipientCount: created.recipientCount,
            courseNames: created.courseNames ?? [],
            messageCount: 1,
            lastMessage: summary,
          },
          ...items.filter(item => item.broadcastId !== created.broadcastId),
        ]);
        this.threadRequest?.unsubscribe();
        this.requestedId = created.broadcastId;
        this.failedPage = null;
        this.threadFailedState.set(false);
        this.threadState.set({
          broadcastId: created.broadcastId,
          name: storedName,
          courseNames: created.courseNames ?? [],
          recipients,
          messageCount: 1,
          messages: [summary],
          page: 0,
          totalPages: 1,
        });
        this.lastResultState.set(created.message);
      }),
    );
  }

  /**
   * Sends one more message to the audience of the open campaign. The thread shows it once the
   * server answered; a failure leaves everything as it was.
   */
  append(
    broadcastId: string,
    body: string,
    idempotencyKey?: string,
  ): Observable<BroadcastMessageResult> {
    return this.chat.appendBroadcastMessage(broadcastId, body, idempotencyKey).pipe(
      tap(result => {
        const summary = summaryOf(result);
        const current = this.itemsState().find(item => item.broadcastId === broadcastId);
        const alreadyCounted = current?.lastMessage?.messageId === summary.messageId;
        if (current) {
          const moved = {
            ...current,
            messageCount: current.messageCount + (alreadyCounted ? 0 : 1),
            lastMessage: summary,
          };
          this.itemsState.update(items => [
            moved,
            ...items.filter(item => item.broadcastId !== broadcastId),
          ]);
        }
        this.threadState.update(thread => {
          if (thread?.broadcastId !== broadcastId) return thread;
          const alreadyInPage = thread.messages.some(
            message => message.messageId === summary.messageId,
          );
          if (alreadyInPage) {
            return {
              ...thread,
              messages: thread.messages.map(message =>
                message.messageId === summary.messageId ? summary : message,
              ),
            };
          }
          const messageCount = thread.messageCount + 1;
          return {
            ...thread,
            messageCount,
            // The newest message opens the first page, where the person sees what they just sent.
            messages: [summary, ...(thread.page === 0 ? thread.messages : [])].slice(
              0,
              BROADCAST_MESSAGES_PAGE_SIZE,
            ),
            page: 0,
            totalPages: Math.max(1, Math.ceil(messageCount / BROADCAST_MESSAGES_PAGE_SIZE)),
          };
        });
        this.lastResultState.set(result);
      }),
    );
  }

  /**
   * Deletes a campaign and its history; the private messages already sent stay in each chat. It
   * leaves the list only after the server confirmed it.
   */
  remove(broadcastId: string): Observable<void> {
    return this.chat.deleteBroadcast(broadcastId).pipe(
      tap(() => {
        this.itemsState.update(items => items.filter(item => item.broadcastId !== broadcastId));
        if (this.selectedId() === broadcastId) this.clearThread();
      }),
      map(() => undefined),
    );
  }
}

function summaryOf(message: BroadcastMessageResult): BroadcastMessageSummary {
  return {
    messageId: message.messageId,
    body: message.body,
    sentAt: message.sentAt,
    recipientCount: message.recipientCount,
    sentCount: message.sentCount,
    failedCount: message.failedCount,
  };
}

function threadOf(
  detail: BroadcastDetail,
  page: BroadcastPageOf<BroadcastMessageSummary>,
): DifusionThread {
  return withPage(
    {
      broadcastId: detail.broadcastId,
      name: detail.name,
      courseNames: detail.courseNames ?? [],
      recipients: detail.recipients ?? [],
      messageCount: detail.messageCount,
      messages: [],
      page: 0,
      totalPages: 1,
    },
    page,
  );
}

function withPage(
  thread: DifusionThread,
  page: BroadcastPageOf<BroadcastMessageSummary>,
): DifusionThread {
  return {
    ...thread,
    messages: page.content ?? [],
    page: page.page ?? 0,
    totalPages: Math.max(1, page.totalPages ?? 1),
    messageCount: page.totalElements ?? thread.messageCount,
  };
}
