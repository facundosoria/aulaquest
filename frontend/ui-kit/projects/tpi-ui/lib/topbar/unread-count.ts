/** Highest unread count shown as a number; above it the badge reads "99+". */
const MAX_COUNT = 99;

/**
 * Badge text for an unread count: empty for `null`, `0` or negatives, "99+" above 99.
 * Internal helper shared by the topbar and the app shell; not part of the public API.
 */
export function unreadCountText(value: number | null): string {
  if (!value || value < 1) return '';
  return value > MAX_COUNT ? `${MAX_COUNT}+` : String(Math.floor(value));
}
