import type { EgressBlockedPayload } from '@tpi/contracts';

const sameDestination = (a: EgressBlockedPayload, b: EgressBlockedPayload): boolean =>
  a.destinationHost === b.destinationHost &&
  a.destinationPort === b.destinationPort &&
  a.protocol === b.protocol &&
  a.origin === b.origin &&
  a.runId === b.runId;

/**
 * Adds an `EGRESS_BLOCKED` event to the list the panel shows: the same destination (of the same origin and run)
 * keeps one row whose count grows, and the most recently blocked comes first. At most `limit` rows.
 */
export function mergeBlocked(
  list: readonly EgressBlockedPayload[],
  blocked: EgressBlockedPayload,
  limit = 50,
): readonly EgressBlockedPayload[] {
  const previous = list.find((entry) => sameDestination(entry, blocked));
  const merged = { ...blocked, count: blocked.count + (previous?.count ?? 0) };
  return [merged, ...list.filter((entry) => entry !== previous)].slice(0, limit);
}
