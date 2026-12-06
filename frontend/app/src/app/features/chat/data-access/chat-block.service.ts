import { HttpContext } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, finalize, map, tap } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST, skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { ChatUserBlock } from './chat.models';

const BLOCKS_API = '/notifications/chat/blocks';

/** The list is read for the screen's own sake: a failure leaves the controls as they were. */
const QUIET_FAILURE = { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };

/**
 * People the signed-in person blocked (HU-13). A block cuts a 1:1 chat both ways, so the
 * conversation reads this list to lock its composer and to offer "Desbloquear".
 *
 * The list is read once per session and then kept in step with the person's own changes.
 */
@Injectable({ providedIn: 'root' })
export class ChatBlockService {
  private readonly http = inject(HttpGenericService);

  private readonly blockedState = signal<ReadonlySet<string>>(new Set());
  private readonly pendingState = signal<ReadonlySet<string>>(new Set());
  private requested = false;

  /** Ids of the people the signed-in person blocks. */
  readonly blocked = this.blockedState.asReadonly();

  /** Reads the list the first time a conversation needs it. A failure lets a later call retry. */
  load(): void {
    if (this.requested) {
      return;
    }
    this.requested = true;
    // error-toast-exempt: a background read; a failure lets the next conversation retry it.
    this.http.get<ChatUserBlock[]>(BLOCKS_API, QUIET_FAILURE).subscribe({
      next: blocks =>
        this.blockedState.set(
          new Set(blocks.filter(block => block.active).map(block => block.blockedUserId)),
        ),
      error: () => {
        this.requested = false;
      },
    });
  }

  isBlocked(userId: string | null | undefined): boolean {
    return userId ? this.blockedState().has(userId) : false;
  }

  isPending(userId: string | null | undefined): boolean {
    return userId ? this.pendingState().has(userId) : false;
  }

  /**
   * Blocks a person (`POST /blocks/{userId}`). Blocking again is answered like the first time.
   * The conversation reports a failure itself, so there is no global toast.
   */
  block(userId: string): Observable<void> {
    this.setPending(userId, true);
    return this.http
      .post<ChatUserBlock, Record<string, never>>(
        `${BLOCKS_API}/${userId}`,
        {},
        { context: skipErrorToast() },
      )
      .pipe(
        tap(() => this.remember(userId, true)),
        map(() => undefined),
        finalize(() => this.setPending(userId, false)),
      );
  }

  /**
   * Removes a block (`DELETE /blocks/{userId}`). Unblocking somebody not blocked changes nothing.
   * The conversation reports a failure itself.
   */
  unblock(userId: string): Observable<void> {
    this.setPending(userId, true);
    return this.http.delete<void>(`${BLOCKS_API}/${userId}`, { context: skipErrorToast() }).pipe(
      tap(() => this.remember(userId, false)),
      finalize(() => this.setPending(userId, false)),
    );
  }

  private remember(userId: string, blocked: boolean): void {
    this.blockedState.update(current => {
      const next = new Set(current);
      if (blocked) {
        next.add(userId);
      } else {
        next.delete(userId);
      }
      return next;
    });
  }

  private setPending(userId: string, pending: boolean): void {
    this.pendingState.update(current => {
      const next = new Set(current);
      if (pending) {
        next.add(userId);
      } else {
        next.delete(userId);
      }
      return next;
    });
  }
}
