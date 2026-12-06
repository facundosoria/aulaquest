import type {
  ChannelPresenceCount,
  ChannelPresenceCountResponse,
  PresenceStatus,
  UserPresence,
} from './presence.models';
import { PRESENCE_COUNT_UNAVAILABLE } from './presence.models';

/**
 * Maximum ids the batch presence endpoint accepts in one call; more than this
 * answers 400, so a longer list is split into several calls.
 */
export const PRESENCE_BATCH_LIMIT = 50;

/**
 * How often the interface re-reads presence, in milliseconds.
 *
 * The server expires a presence record 60 s after the last heartbeat and the
 * client beats every 25 s. Polling at 20 s sits below the heartbeat period, so
 * a person who is still online is never shown as offline because a poll landed
 * between two beats, and it is a third of the 60 s expiry, so a person who
 * leaves is reflected well within the window the server itself guarantees.
 * Faster would only add calls: the server's own view cannot change sooner.
 */
export const PRESENCE_REFRESH_MS = 20_000;

/** Whether two id lists hold the same ids, whatever order they are in. */
export function sameUserIdSet(a: readonly string[], b: readonly string[]): boolean {
  if (a.length !== b.length) {
    return false;
  }
  const set = new Set(a);
  return b.every(id => set.has(id));
}

/**
 * Whether two presence states say the same thing. A watch change or a round
 * that confirms what was already on screen must not hand out a new map: signals
 * compare by reference, so a fresh map of equal content would wake every
 * consumer and re-render the list for nothing.
 */
export function samePresence(
  a: ReadonlyMap<string, PresenceStatus>,
  b: ReadonlyMap<string, PresenceStatus>,
): boolean {
  if (a.size !== b.size) {
    return false;
  }
  for (const [userId, status] of a) {
    if (b.get(userId) !== status) {
      return false;
    }
  }
  return true;
}

/** Whether two channel-count states say the same thing. */
export function sameCounts(
  a: ReadonlyMap<string, ChannelPresenceCount>,
  b: ReadonlyMap<string, ChannelPresenceCount>,
): boolean {
  if (a.size !== b.size) {
    return false;
  }
  for (const [channelId, count] of a) {
    const other = b.get(channelId);
    if (other?.available !== count.available) {
      return false;
    }
    if (count.available && other.available && other.online !== count.online) {
      return false;
    }
  }
  return true;
}

/** Distinct ids, blank ones dropped, in the order they were first seen. */
export function distinctUserIds(userIds: readonly string[]): readonly string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const userId of userIds) {
    const trimmed = userId.trim();
    if (!trimmed || seen.has(trimmed)) {
      continue;
    }
    seen.add(trimmed);
    result.push(trimmed);
  }
  return result;
}

/**
 * Splits the ids into batches the endpoint accepts. The list is de-duplicated
 * first, because the endpoint answers one entry per distinct person.
 */
export function presenceBatches(
  userIds: readonly string[],
  limit: number = PRESENCE_BATCH_LIMIT,
): readonly (readonly string[])[] {
  const unique = distinctUserIds(userIds);
  const batches: (readonly string[])[] = [];
  for (let index = 0; index < unique.length; index += limit) {
    batches.push(unique.slice(index, index + limit));
  }
  return batches;
}

/**
 * Narrows one wire entry into the model, defaulting to `UNKNOWN`.
 * An unrecognised status is treated as unknown rather than as offline: a value
 * this frontend does not understand is exactly a case of "we cannot tell".
 */
export function presenceStatusOf(status: unknown): PresenceStatus {
  return status === 'ONLINE' || status === 'OFFLINE' ? status : 'UNKNOWN';
}

/**
 * Index of the presence entries by person, keeping only the ids that were asked
 * for. An id the backend left out stays out of the map, and `statusFor` reads
 * it as `UNKNOWN` — a missing answer is not an offline answer.
 */
export function presenceMap(
  entries: readonly UserPresence[] | null | undefined,
): ReadonlyMap<string, PresenceStatus> {
  const map = new Map<string, PresenceStatus>();
  for (const entry of entries ?? []) {
    const userId = entry?.userId?.trim();
    if (!userId) {
      continue;
    }
    map.set(userId, presenceStatusOf(entry.status));
  }
  return map;
}

/** Merges a freshly loaded batch over the statuses already known. */
export function mergePresence(
  current: ReadonlyMap<string, PresenceStatus>,
  loaded: ReadonlyMap<string, PresenceStatus>,
): ReadonlyMap<string, PresenceStatus> {
  const merged = new Map(current);
  for (const [userId, status] of loaded) {
    merged.set(userId, status);
  }
  return merged;
}

/**
 * The presence state after one polled round, from the ids the round asked about
 * and the entries that came back.
 *
 * The answer is authoritative for the ids it was asked about: someone asked
 * about but not answered becomes `UNKNOWN`, so a round that stops mentioning
 * them — a permission that changed, a presence store that could not be read —
 * drops their indicator instead of leaving the previous one on screen. Merging
 * over the old state instead would keep a stale dot for as long as the fault
 * lasts, which is the exact failure the three-value response exists to prevent.
 *
 * Ids the round did not ask about are dropped, so the state never outlives what
 * is being watched and someone watched again is unknown until they are read.
 */
export function presenceRound(
  requestedIds: readonly string[],
  loaded: ReadonlyMap<string, PresenceStatus>,
): ReadonlyMap<string, PresenceStatus> {
  const next = new Map<string, PresenceStatus>();
  for (const userId of distinctUserIds(requestedIds)) {
    next.set(userId, loaded.get(userId) ?? 'UNKNOWN');
  }
  return next;
}

/**
 * Presence of one person; `UNKNOWN` when nothing is known about them.
 * Every read of the presence map goes through here, so an absent entry can
 * never be mistaken for `OFFLINE`.
 */
export function statusFor(
  presence: ReadonlyMap<string, PresenceStatus>,
  userId: string | null | undefined,
): PresenceStatus {
  if (!userId) {
    return 'UNKNOWN';
  }
  return presence.get(userId) ?? 'UNKNOWN';
}

/**
 * Whether a presence state is worth drawing an indicator for. `UNKNOWN` is not:
 * the interface shows nothing at all, neither a green nor a grey dot.
 */
export function hasPresenceIndicator(status: PresenceStatus): boolean {
  return status === 'ONLINE' || status === 'OFFLINE';
}

/**
 * Narrows the channel count response into the union.
 * Anything other than `available: true` with a finite, non-negative count is
 * unavailable, so a malformed body hides the line instead of showing zero.
 */
export function channelPresenceCount(
  response: ChannelPresenceCountResponse | null | undefined,
): ChannelPresenceCount {
  if (response?.available !== true) {
    return PRESENCE_COUNT_UNAVAILABLE;
  }
  const online = response.online;
  if (typeof online !== 'number' || !Number.isFinite(online) || online < 0) {
    return PRESENCE_COUNT_UNAVAILABLE;
  }
  return { available: true, online: Math.trunc(online) };
}
