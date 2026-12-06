import { DestroyRef, Injectable, Injector, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, catchError, finalize, forkJoin, map, of } from 'rxjs';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { pollEvery } from '../../../core/utils/poll-every';
import {
  PRESENCE_REFRESH_MS,
  channelPresenceCount,
  distinctUserIds,
  mergePresence,
  presenceBatches,
  presenceMap,
  presenceRound,
  sameCounts,
  samePresence,
  sameUserIdSet,
  statusFor,
} from './presence.logic';
import type {
  ChannelPresenceCount,
  ChannelPresenceCountResponse,
  PresenceStatus,
  UserPresence,
} from './presence.models';
import { PRESENCE_COUNT_UNAVAILABLE } from './presence.models';

/** Base path of the chat endpoints, the same one `ChatService` uses. */
const CHAT_API = '/notifications/chat';

/**
 * Online presence of the chat (HU3/18 T07).
 *
 * Several views want presence at once — the panel list, an open direct
 * conversation, a group channel header — so each registers under its own owner
 * key and the service polls the union of what they ask for on a single timer.
 * People are read in batches of at most `PRESENCE_BATCH_LIMIT` per call, never
 * one call per row: the endpoint is a batch endpoint precisely for that.
 *
 * Every failure resolves to "unknown" rather than to "offline": a request that
 * did not come back tells us nothing about whether the person is there.
 */
@Injectable({ providedIn: 'root' })
export class PresenceService {
  private readonly http = inject(HttpGenericService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  /** User ids each owner is interested in. */
  private readonly watchedUsers = signal<ReadonlyMap<string, readonly string[]>>(new Map());
  /** Channel each owner is interested in. */
  private readonly watchedChannels = signal<ReadonlyMap<string, string>>(new Map());

  private readonly presenceState = signal<ReadonlyMap<string, PresenceStatus>>(new Map());
  private readonly countsState = signal<ReadonlyMap<string, ChannelPresenceCount>>(new Map());

  /** Stops the shared timer; `null` while nothing is watched. */
  private stopPoll: (() => void) | null = null;

  /** Reads still in flight; while any is, a timer tick is skipped so rounds never pile up. */
  private pendingReads = 0;

  /**
   * Generation of the latest people round, and of the latest round per channel.
   * Rounds overlap — a watch change reads immediately while the timer's round is
   * still in flight — and they can answer out of order, a round of two batches
   * taking longer than a later round of one. The answer of a round that is no
   * longer the latest is dropped, so an older round cannot overwrite a newer
   * one and strand people who are still being watched.
   */
  private usersRound = 0;
  private readonly channelRounds = new Map<string, number>();

  /** Presence of every person currently known, keyed by user id. */
  readonly presence = this.presenceState.asReadonly();

  /** Online count of every watched channel, keyed by channel id. */
  readonly counts = this.countsState.asReadonly();

  /** The union of every owner's people, de-duplicated. */
  private readonly trackedUsers = computed(() =>
    distinctUserIds([...this.watchedUsers().values()].flat()),
  );

  /** Every distinct channel some owner is watching. */
  private readonly trackedChannels = computed(() => [...new Set(this.watchedChannels().values())]);

  /**
   * Declares the people one view needs presence for, replacing that view's
   * previous list. Call it with an empty array when the view goes away.
   */
  watchUsers(owner: string, userIds: readonly string[]): void {
    const next = distinctUserIds(userIds);
    const current = this.watchedUsers().get(owner) ?? [];
    // Compared as a set: the panel sorts its rows by unread count, so every
    // incoming message reorders the same people. Treating that as a change
    // would fire a full round per message, which is what the batch endpoint
    // and the refresh window exist to avoid.
    if (sameUserIdSet(current, next)) {
      return;
    }
    this.watchedUsers.update(watched => {
      const map = new Map(watched);
      if (next.length === 0) {
        map.delete(owner);
      } else {
        map.set(owner, next);
      }
      return map;
    });
    this.syncPolling();
  }

  /** Declares the channel one view needs an online count for; `null` clears it. */
  watchChannel(owner: string, channelId: string | null): void {
    const trimmed = channelId?.trim() ?? '';
    const current = this.watchedChannels().get(owner) ?? null;
    if ((trimmed || null) === current) {
      return;
    }
    this.watchedChannels.update(watched => {
      const map = new Map(watched);
      if (!trimmed) {
        map.delete(owner);
      } else {
        map.set(owner, trimmed);
      }
      return map;
    });
    this.syncPolling();
  }

  /** Presence of one person; `UNKNOWN` while nothing is known about them. */
  statusOf(userId: string | null | undefined): PresenceStatus {
    return statusFor(this.presenceState(), userId);
  }

  /** Online count of one channel; unavailable while nothing is known about it. */
  countOf(channelId: string | null | undefined): ChannelPresenceCount {
    if (!channelId) {
      return PRESENCE_COUNT_UNAVAILABLE;
    }
    return this.countsState().get(channelId) ?? PRESENCE_COUNT_UNAVAILABLE;
  }

  /** Reads every watched person and channel once, outside the timer. */
  refresh(): void {
    this.loadUsers(this.trackedUsers());
    for (const channelId of this.trackedChannels()) {
      this.loadChannelCount(channelId);
    }
  }

  /**
   * Presence of a list of people, split into batches the endpoint accepts.
   * A batch that fails contributes no entry, so its people stay unknown.
   */
  presenceOf(userIds: readonly string[]): Observable<ReadonlyMap<string, PresenceStatus>> {
    const batches = presenceBatches(userIds);
    if (batches.length === 0) {
      return of(new Map<string, PresenceStatus>());
    }
    return forkJoin(batches.map(batch => this.batch$(batch))).pipe(
      map(results => results.reduce<ReadonlyMap<string, PresenceStatus>>(mergePresence, new Map())),
    );
  }

  /** Online count of a group channel; unavailable when the call fails. */
  channelCountOf(channelId: string): Observable<ChannelPresenceCount> {
    return this.http
      .get<ChannelPresenceCountResponse>(
        `${CHAT_API}/channels/${encodeURIComponent(channelId)}/presence/count`,
        // A poll the person never asked for: a failure only leaves the count unavailable.
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => channelPresenceCount(response)),
        catchError(() => of(PRESENCE_COUNT_UNAVAILABLE)),
      );
  }

  /** One batch of at most `PRESENCE_BATCH_LIMIT` people. */
  private batch$(userIds: readonly string[]): Observable<ReadonlyMap<string, PresenceStatus>> {
    return this.http
      .get<readonly UserPresence[]>(`${CHAT_API}/presence`, {
        params: { userIds: userIds.join(',') },
        // A poll the person never asked for: a failure only leaves these people unknown.
        context: skipErrorToast(),
      })
      .pipe(
        map(entries => presenceMap(entries)),
        catchError(() => of<ReadonlyMap<string, PresenceStatus>>(new Map())),
      );
  }

  /**
   * Starts the shared timer while something is watched and stops it once
   * nothing is, so a closed panel does not keep polling in the background.
   */
  private syncPolling(): void {
    this.forgetUnwatched();
    const watching = this.trackedUsers().length > 0 || this.trackedChannels().length > 0;
    if (!watching) {
      this.stopPoll?.();
      this.stopPoll = null;
      return;
    }
    // Read what is watched now, so a view that just opened does not wait a
    // whole window before it can show anything.
    this.refresh();
    if (this.stopPoll) {
      return;
    }
    // Paused while the tab is hidden (read again when it comes back), and a tick that finds the
    // previous round still in flight is skipped.
    this.stopPoll = pollEvery(() => this.refresh(), {
      intervalMs: PRESENCE_REFRESH_MS,
      isBusy: () => this.pendingReads > 0,
      injector: this.injector,
    });
  }

  /**
   * Reads the given people and replaces the presence state with the answer.
   * The round is authoritative: anyone it asked about but did not answer for
   * becomes unknown, rather than keeping the status of an earlier round.
   */
  private loadUsers(userIds: readonly string[]): void {
    const round = ++this.usersRound;
    if (userIds.length === 0) {
      this.setPresence(new Map());
      return;
    }
    this.pendingReads++;
    this.presenceOf(userIds)
      .pipe(
        finalize(() => this.pendingReads--),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(loaded => {
        if (round !== this.usersRound) {
          return;
        }
        this.setPresence(presenceRound(userIds, loaded));
      });
  }

  /** Publishes a presence state, unless it says exactly what is on screen. */
  private setPresence(next: ReadonlyMap<string, PresenceStatus>): void {
    if (samePresence(this.presenceState(), next)) {
      return;
    }
    this.presenceState.set(next);
  }

  /** Publishes a count state, unless it says exactly what is on screen. */
  private setCounts(next: ReadonlyMap<string, ChannelPresenceCount>): void {
    if (sameCounts(this.countsState(), next)) {
      return;
    }
    this.countsState.set(next);
  }

  /**
   * Drops what nobody watches any more, so a view opened again starts unknown
   * instead of showing the figure of its previous visit for up to one round.
   */
  private forgetUnwatched(): void {
    const users = new Set(this.trackedUsers());
    const keptUsers = new Map<string, PresenceStatus>();
    for (const [userId, status] of this.presenceState()) {
      if (users.has(userId)) {
        keptUsers.set(userId, status);
      }
    }
    this.setPresence(keptUsers);

    const channels = new Set(this.trackedChannels());
    const keptCounts = new Map<string, ChannelPresenceCount>();
    for (const [channelId, count] of this.countsState()) {
      if (channels.has(channelId)) {
        keptCounts.set(channelId, count);
      }
    }
    this.setCounts(keptCounts);
    for (const channelId of this.channelRounds.keys()) {
      if (!channels.has(channelId)) {
        this.channelRounds.delete(channelId);
      }
    }
  }

  /** Loads the online count of one channel, ignoring a round it has outlived. */
  private loadChannelCount(channelId: string): void {
    const round = (this.channelRounds.get(channelId) ?? 0) + 1;
    this.channelRounds.set(channelId, round);
    this.pendingReads++;
    this.channelCountOf(channelId)
      .pipe(
        finalize(() => this.pendingReads--),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(count => {
        if (round !== this.channelRounds.get(channelId)) {
          return;
        }
        this.setCounts(new Map(this.countsState()).set(channelId, count));
      });
  }
}
