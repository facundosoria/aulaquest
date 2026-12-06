/** A canonical UUID. */
const UUID = /\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi;

/** A W3C `traceparent` (`00-<trace id>-<span id>-<flags>`), the way the gateway stamps a request. */
const TRACEPARENT = /\b[0-9a-f]{2}-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}\b/gi;

/** A long run of hex digits: a hash, a trace id or an id without dashes. */
const LONG_HEX = /\b[0-9a-f]{24,}\b/gi;

/** What is left of a quoted or bracketed id once the id is gone: `''`, `""`, `()`, `[]`, `<>`. */
const EMPTY_WRAPPERS = /(''|""|``|\(\s*\)|\[\s*\]|<\s*>)/g;

/**
 * The text without the technical ids it carries (UUIDs, traceparents, long hex ids), for a message
 * that comes from the backend and must reach the user. The words around an id stay, so
 * "Parameter 3fa85f64-… not found" reads "Parameter not found".
 *
 * @param text message to clean.
 * @param fallback what to return when nothing readable is left.
 */
export function redactTechnicalIds(text: string, fallback = ''): string {
  const cleaned = text
    .replace(TRACEPARENT, '')
    .replace(UUID, '')
    .replace(LONG_HEX, '')
    .replace(EMPTY_WRAPPERS, '')
    .replace(/\s+([,.;:])/g, '$1')
    .replace(/\s{2,}/g, ' ')
    .trim();
  return cleaned === '' ? fallback : cleaned;
}
