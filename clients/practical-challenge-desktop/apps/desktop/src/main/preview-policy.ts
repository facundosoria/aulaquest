/**
 * Which URLs the preview window may load or request. The preview is a single loopback origin:
 * everything else (other hosts, other ports, custom schemes) is refused, so a page or an
 * extension inside the preview cannot make the window talk to the outside world.
 */
const INLINE_SCHEMES = new Set(['data:', 'blob:', 'about:', 'devtools:']);

export function isAllowedPreviewUrl(rawUrl: string, origin: string): boolean {
  let url: URL;
  try {
    url = new URL(rawUrl);
  } catch {
    return false;
  }
  // Inline schemes are rejected for both requests and navigations.
  if (INLINE_SCHEMES.has(url.protocol)) return false;
  const allowed = new URL(origin);
  const sameHost = url.hostname === allowed.hostname && url.port === allowed.port;
  if (!sameHost) return false;
  // WebSocket traffic to the same host:port is part of the preview.
  return ['http:', 'ws:'].includes(url.protocol) && ['http:', 'ws:'].includes(allowed.protocol);
}

/**
 * Navigations the preview window may follow. Inline schemes are rejected.
 */
export function isAllowedPreviewNavigationUrl(rawUrl: string, origin: string): boolean {
  let url: URL;
  try {
    url = new URL(rawUrl);
  } catch {
    return false;
  }
  if (INLINE_SCHEMES.has(url.protocol)) return false;
  return isAllowedPreviewUrl(rawUrl, origin);
}

/** Permissions the preview window may use; everything else is denied. */
export const PREVIEW_PERMISSIONS: ReadonlySet<string> = new Set();
