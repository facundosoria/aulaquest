import { Injectable, inject, signal } from '@angular/core';
import { Observable, finalize, map, tap } from 'rxjs';

import { MessageRequest, MessageRequestFolder, SentMessageRequest } from './chat.models';
import { ChatService } from './chat.service';

/** Requests and how many there are in all, for one folder. */
interface FolderState {
  readonly requests: readonly MessageRequest[];
  readonly total: number;
}

const EMPTY_FOLDER: FolderState = { requests: [], total: 0 };

/**
 * Message requests the signed-in person received: "{Nombre} quiere enviarte un mensaje". The
 * panel reads both folders when it opens (INBOX, from people who share a course; SPAM, from the
 * rest) and keeps them in step with the person's answers. Accepting one reloads the rooms, so the
 * conversation is ready to open.
 */
@Injectable({ providedIn: 'root' })
export class ChatMessageRequestsService {
  private readonly chat = inject(ChatService);

  private readonly inboxState = signal<FolderState>(EMPTY_FOLDER);
  private readonly spamState = signal<FolderState>(EMPTY_FOLDER);
  private readonly pendingState = signal<ReadonlySet<string>>(new Set());
  private readonly sentState = signal<readonly SentMessageRequest[]>([]);
  private readonly failedState = signal(false);

  /** Requests from people who share a course with the caller. */
  readonly inbox = this.inboxState.asReadonly();
  /** Requests from people who share no course with the caller. */
  readonly spam = this.spamState.asReadonly();
  /** Ids of the requests whose answer is in flight. */
  readonly pending = this.pendingState.asReadonly();
  /** Requests the caller sent that nobody has answered yet, one per room. */
  readonly sent = this.sentState.asReadonly();

  /** A folder could not be read, so an empty list may not mean there are no requests. */
  readonly failed = this.failedState.asReadonly();

  /**
   * Reads both folders and the sent requests again. A failed read keeps what is on screen and says
   * it failed.
   */
  load(): void {
    this.failedState.set(false);
    this.loadFolder('INBOX');
    this.loadFolder('SPAM');
    this.loadSent();
  }

  /**
   * Reads the requests the caller sent again: after sending one, when the panel opens, when the
   * person refuses, and on every refresh of the counts. A request that left the list was accepted,
   * so the rooms are read again: the person who accepted is a member of the room only from then on.
   */
  loadSent(): void {
    this.chat.sentMessageRequests().subscribe({
      next: page => {
        const stillThere = new Set(page.content.map(request => request.requestId));
        const answered = this.sentState().some(request => !stillThere.has(request.requestId));
        this.sentState.set(page.content);
        if (answered) this.chat.conversations.reload();
      },
      error: () => undefined,
    });
  }

  /** Accepts a request and answers the room both people may now write in. */
  accept(requestId: string): Observable<string> {
    this.setPending(requestId, true);
    return this.chat.acceptMessageRequest(requestId).pipe(
      tap(() => {
        this.forget(requestId);
        this.chat.conversations.reload();
      }),
      map(outcome => outcome.channelId),
      finalize(() => this.setPending(requestId, false)),
    );
  }

  /** Declines a request. The back tells the requester through their bell. */
  decline(requestId: string): Observable<void> {
    this.setPending(requestId, true);
    return this.chat.declineMessageRequest(requestId).pipe(
      tap(() => this.forget(requestId)),
      finalize(() => this.setPending(requestId, false)),
    );
  }

  private loadFolder(folder: MessageRequestFolder): void {
    const state = folder === 'INBOX' ? this.inboxState : this.spamState;
    this.chat.messageRequests(folder).subscribe({
      next: page => state.set({ requests: page.content, total: page.totalElements }),
      error: () => this.failedState.set(true),
    });
  }

  private forget(requestId: string): void {
    for (const state of [this.inboxState, this.spamState]) {
      state.update(current => {
        const requests = current.requests.filter(request => request.requestId !== requestId);
        return requests.length === current.requests.length
          ? current
          : { requests, total: Math.max(0, current.total - 1) };
      });
    }
  }

  private setPending(requestId: string, pending: boolean): void {
    this.pendingState.update(current => {
      const next = new Set(current);
      if (pending) {
        next.add(requestId);
      } else {
        next.delete(requestId);
      }
      return next;
    });
  }
}
