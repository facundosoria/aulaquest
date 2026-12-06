/**
 * Helpers to read the invitation token from the URL fragment and to wipe it
 * from the address bar as soon as it was read.
 *
 * The token travels in the fragment (`/invitation#token=...`) on purpose:
 * nginx, the API gateway and access logs never see it, and it is never sent
 * as a query parameter. It must not be written to localStorage, sessionStorage
 * or any other persistent place.
 */

/**
 * Reads the `token` value of a fragment such as `#token=abc` or
 * `#token=abc&extra=1`. Returns an empty string when there is none.
 */
export function readInvitationToken(fragment: string): string {
  const normalized = fragment.startsWith('#') ? fragment.slice(1) : fragment;
  if (!normalized) return '';
  return (new URLSearchParams(normalized).get('token') ?? '').trim();
}

/** Same URL — absolute or not — without its fragment. */
export function urlWithoutFragment(url: string): string {
  const hashIndex = url.indexOf('#');
  const withoutFragment = hashIndex === -1 ? url : url.slice(0, hashIndex);
  return withoutFragment || '/';
}

/**
 * Reads the token from the current window fragment and immediately removes it
 * from the address bar with `history.replaceState` (no navigation, no reload,
 * no referrer leak). Returns the token that was in the fragment.
 */
export function consumeInvitationToken(win: Window = window): string {
  const token = readInvitationToken(win.location.hash);
  if (win.location.hash) {
    win.history.replaceState(null, '', urlWithoutFragment(win.location.href));
  }
  return token;
}
