/**
 * Online presence contract of the chat (HU3/18 T07).
 *
 * The backend answers presence with three values, not two: `UNKNOWN` and
 * `available: false` mean "we could not find out", which is NOT a soft
 * `OFFLINE`. Two different situations produce them — the caller is not allowed
 * to see that presence (no shared active course), or the store could not be
 * read (Redis down) — and in both the interface must show no indicator at all.
 * Collapsing them into a boolean would paint the screen with grey dots during
 * an outage and lie to the user, so the unknown case is part of the type.
 */

/** Presence of one person as the backend reports it. */
export type PresenceStatus = 'ONLINE' | 'OFFLINE' | 'UNKNOWN';

/** One entry of `GET /notifications/chat/presence?userIds=...`. */
export interface UserPresence {
  /** Person the entry is about. */
  readonly userId: string;
  /** Their presence, or `UNKNOWN` when it could not be determined. */
  readonly status: PresenceStatus;
}

/**
 * Online count of a group channel, from
 * `GET /notifications/chat/channels/{channelId}/presence/count`.
 *
 * A discriminated union, so an unavailable count has no `online` field to read:
 * the compiler stops `available: false` from being rendered as zero.
 */
export type ChannelPresenceCount =
  { readonly available: true; readonly online: number } | { readonly available: false };

/** The count is not known: nothing is rendered for it. */
export const PRESENCE_COUNT_UNAVAILABLE: ChannelPresenceCount = { available: false };

/** Wire shape of the channel count, before it is narrowed into the union. */
export interface ChannelPresenceCountResponse {
  readonly available?: boolean | null;
  readonly online?: number | null;
}
