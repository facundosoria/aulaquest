import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, tap, throwError } from 'rxjs';

import { valueOr } from '../../../core/http';
import type { ChannelMuteState } from './chat.models';
import { ChatService } from './chat.service';

/**
 * Mute state of the chat rooms for the signed-in person (HU3/17 T06).
 *
 * The loaded conversations carry the stored flag; a change made here is applied to a
 * local override first, so the list and the open conversation follow the switch without
 * reloading anything, and the override is rolled back when the backend refuses the call.
 */
@Injectable({ providedIn: 'root' })
export class ChatMuteService {
  private readonly chat = inject(ChatService);

  private readonly overridesState = signal<ReadonlyMap<string, boolean>>(new Map());
  private readonly pendingState = signal<ReadonlySet<string>>(new Set());

  /** Flag every loaded conversation reports, keyed by channel id. */
  private readonly storedMuted = computed<ReadonlyMap<string, boolean>>(() => {
    const map = new Map<string, boolean>();
    for (const conversation of valueOr(this.chat.conversations, undefined) ?? []) {
      map.set(conversation.id, conversation.muted);
    }
    return map;
  });

  /** Mute flag per channel id: what the backend reported, with the local changes applied. */
  readonly muted = computed<ReadonlyMap<string, boolean>>(() => {
    const merged = new Map(this.storedMuted());
    for (const [channelId, muted] of this.overridesState()) {
      merged.set(channelId, muted);
    }
    return merged;
  });

  /**
   * Whether a channel is silenced. `fallback` answers for a channel the conversations do
   * not list yet, so a view that resolved the room on its own can supply what it knows.
   */
  isMuted(channelId: string | null | undefined, fallback = false): boolean {
    if (!channelId) {
      return false;
    }
    return this.muted().get(channelId) ?? fallback;
  }

  /** Whether a mute change of this channel is still in flight. */
  isPending(channelId: string | null | undefined): boolean {
    return channelId ? this.pendingState().has(channelId) : false;
  }

  /**
   * Silences or unsilences a channel. The new state shows immediately and the backend
   * answer replaces it; a failure restores what was there before and is re-thrown, so the
   * caller can tell the person it did not work.
   */
  setMuted(channelId: string, muted: boolean): Observable<ChannelMuteState> {
    const previous = this.overridesState().get(channelId);
    this.remember(channelId, muted);
    this.setPending(channelId, true);
    return this.chat.setMuted(channelId, muted).pipe(
      tap(state => this.remember(state.channelId, state.muted)),
      catchError((error: unknown) => {
        this.restore(channelId, previous);
        return throwError(() => error);
      }),
      finalize(() => this.setPending(channelId, false)),
    );
  }

  /** Stores the local flag of one channel. */
  private remember(channelId: string, muted: boolean): void {
    this.overridesState.update(current => new Map(current).set(channelId, muted));
  }

  /**
   * Puts back the override a failed call replaced. Without a previous override the entry
   * is dropped, so the channel follows the loaded conversation again.
   */
  private restore(channelId: string, previous: boolean | undefined): void {
    this.overridesState.update(current => {
      const next = new Map(current);
      if (previous === undefined) {
        next.delete(channelId);
      } else {
        next.set(channelId, previous);
      }
      return next;
    });
  }

  private setPending(channelId: string, pending: boolean): void {
    this.pendingState.update(current => {
      const next = new Set(current);
      if (pending) {
        next.add(channelId);
      } else {
        next.delete(channelId);
      }
      return next;
    });
  }
}
