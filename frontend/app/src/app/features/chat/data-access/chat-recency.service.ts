import { Injectable, signal } from '@angular/core';

import { onSessionReset } from '../../../core/auth/session-reset';

/**
 * When each room last had a message, as seen live in this visit: the activity queue for the
 * messages of others, and the room topic for the person's own. The list sorts with it until the
 * conversations are read again, which brings the same times from the server.
 */
@Injectable({ providedIn: 'root' })
export class ChatRecencyService {
  private readonly latestState = signal<ReadonlyMap<string, string>>(new Map());

  /** Time of the newest message seen live, by channel id. */
  readonly latest = this.latestState.asReadonly();

  constructor() {
    onSessionReset(() => this.reset());
  }

  /** Forgets every time; logout runs it, so the next person starts from the server's order. */
  reset(): void {
    this.latestState.set(new Map());
  }

  /** Records a message of `channelId` written at `at` (now when absent), unless a newer one is known. */
  touch(channelId: string | null | undefined, at?: string | null): void {
    if (!channelId) return;
    const time = at && !Number.isNaN(Date.parse(at)) ? at : new Date().toISOString();
    const known = this.latestState().get(channelId);
    if (known && Date.parse(known) >= Date.parse(time)) return;
    this.latestState.update(current => new Map(current).set(channelId, time));
  }
}
