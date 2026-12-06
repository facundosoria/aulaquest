/** Schemes the toolbar can create. */
const LINK_PROTOCOLS = new Set(['http:', 'https:', 'mailto:']);
/** Schemes that can execute script or embed active content. */
const BLOCKED_PROTOCOLS = new Set(['javascript:', 'data:', 'vbscript:']);

/** The address to link to, or `null` when it is not a valid http, https or mailto URL. */
export function parseLinkUrl(raw: string): string | null {
  const href = raw.trim();
  try {
    return LINK_PROTOCOLS.has(new URL(href).protocol) ? href : null;
  } catch {
    return null;
  }
}

/**
 * Whether an address uses a dangerous scheme. Safe custom protocols such as `tel:`, `ftp:` and
 * application-specific schemes are preserved. The URL parser ignores tabs, line breaks and leading
 * spaces used to disguise a blocked scheme.
 */
export function hasBlockedScheme(raw: string): boolean {
  try {
    return BLOCKED_PROTOCOLS.has(new URL(raw.trim()).protocol);
  } catch {
    return false;
  }
}
