/**
 * Which URLs the editor window may load or request. The editor is code-server on one loopback
 * origin: everything else (other hosts, other ports, custom schemes) is refused, so a page or an
 * extension inside the editor cannot make the window talk to the outside world.
 */
const INLINE_SCHEMES = new Set(['data:', 'blob:', 'about:', 'devtools:']);

export function isAllowedEditorUrl(rawUrl: string, origin: string): boolean {
  let url: URL;
  try {
    url = new URL(rawUrl);
  } catch {
    return false;
  }
  if (INLINE_SCHEMES.has(url.protocol)) return true;
  const allowed = new URL(origin);
  const sameHost = url.hostname === allowed.hostname && url.port === allowed.port;
  if (!sameHost) return false;
  // WebSocket traffic to the same host:port is part of the editor.
  return ['http:', 'ws:'].includes(url.protocol) && ['http:', 'ws:'].includes(allowed.protocol);
}

/**
 * Navigations the editor window may follow. Inline schemes are refused here even though requests
 * may use them: a `data:`/`blob:` document would run outside the editor origin's own URL, and
 * `devtools:`/`about:` navigations have no business in the window.
 */
export function isAllowedEditorNavigationUrl(rawUrl: string, origin: string): boolean {
  let url: URL;
  try {
    url = new URL(rawUrl);
  } catch {
    return false;
  }
  if (INLINE_SCHEMES.has(url.protocol)) return false;
  return isAllowedEditorUrl(rawUrl, origin);
}

/** Permissions the editor window may use; everything else is denied. */
export const EDITOR_PERMISSIONS: ReadonlySet<string> = new Set([
  'clipboard-sanitized-write',
  'clipboard-read',
]);
