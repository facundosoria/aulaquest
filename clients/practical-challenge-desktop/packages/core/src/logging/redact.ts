/**
 * Redaction of free text and structured fields before anything is written to a log or put in a
 * diagnostics bundle (DSK-011, DSK-025). Pure and dependency free. It is a safety net: callers are
 * still expected never to log a secret; this removes the shapes a secret takes if one slips in.
 *
 * Removed: bearer and Basic credentials, token/secret/password style key-value pairs (including the
 * authorization headers and `installId`), pairing codes (`XXXX-XXXX`), JWT shaped session tokens, userinfo and
 * query strings of URLs, attempt keys, long hex strings (image digests after `sha256:` are kept) and long base64
 * style strings that mix upper case, lower case and digits.
 */

export const REDACTED = '[REDACTED]';

/** Longest value a structured field keeps; the rest is cut after redaction. */
export const MAX_FIELD_LENGTH = 500;

const URL_PATTERN = /\b[a-z][a-z0-9+.-]*:\/\/[^\s"'<>`\\]+/gi;
const SESSION_USERINFO = /\bsession:[^\s@/]+@/gi;
const BEARER = /\bBearer\s+[^\s"',;]+/gi;
const BASIC_AFTER_AUTHORIZATION = /(authorization["']?\s*[:=]\s*["']?)basic\s+[^\s"',;]+/gi;
const BASIC = /\bBasic\s+(?=[A-Za-z0-9+/_-]*[0-9A-Z+/=])[A-Za-z0-9+/=_-]{6,}/g;
/**
 * `token`, `secret`, `password`... followed by `:` or `=` and a value. The leading characters of the
 * key are not part of the match (they stay as they were), which keeps this linear on long input.
 */
const KEY_VALUE =
  /((?:token|secret|passw(?:or)?d|api[-_]?key|private[-_]?key|device[-_]?key|install[-_]?id|credential|cookie|authorization|pairing[-_]?code)[\w-]*["']?\s*[:=]\s*["']?)(?!\[REDACTED\]|Bearer\s|Basic\s)([^\s"',;&}\]]+)/gi;
const JWT = /\beyJ[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]*/g;
const PAIRING_CODE = /(?<![A-Za-z0-9-])[A-Z0-9]{4}-[A-Z0-9]{4}(?![A-Za-z0-9-])/g;
/**
 * Attempt keys (`a-1001`, `s-<session id>`; format `^[as]-[A-Za-z0-9][A-Za-z0-9_-]{0,63}$`). Anchored so
 * ordinary hyphenated words survive: `[as]-` must start a token, the tail needs at least 2 characters
 * and at least one digit (real keys are numeric ids or UUIDs), so "s-curve" or "a-priori" are kept.
 * A purely alphabetic key is therefore not caught in free text; callers fingerprint it instead.
 */
const ATTEMPT_KEY =
  /(?<![A-Za-z0-9_])[as]-(?=[A-Za-z0-9_-]*\d)[A-Za-z0-9][A-Za-z0-9_-]{1,63}(?![A-Za-z0-9_-])/g;
const LONG_HEX = /(?<!sha256:)(?<![A-Za-z0-9])[0-9a-fA-F]{32,}(?![A-Za-z0-9])/g;
const LONG_BASE64 = /[A-Za-z0-9+/_=-]{32,}/g;

/** Keeps scheme, host and path of a URL; drops userinfo, query and fragment. */
function redactUrl(url: string): string {
  const schemeEnd = url.indexOf('://') + 3;
  const rest = url.slice(schemeEnd);
  const authorityEnd = rest.search(/[/?#]/);
  const authority = authorityEnd === -1 ? rest : rest.slice(0, authorityEnd);
  const afterAuthority = authorityEnd === -1 ? '' : rest.slice(authorityEnd);
  const at = authority.lastIndexOf('@');
  const host = at === -1 ? authority : authority.slice(at + 1);
  const queryStart = afterAuthority.search(/[?#]/);
  const path = queryStart === -1 ? afterAuthority : afterAuthority.slice(0, queryStart);
  const marker = queryStart === -1 ? '' : `${afterAuthority[queryStart] ?? '?'}${REDACTED}`;
  const userinfo = at === -1 ? '' : `${REDACTED}@`;
  return `${url.slice(0, schemeEnd)}${userinfo}${host}${path}${marker}`;
}

function looksLikeSecret(candidate: string): boolean {
  return /[A-Z]/.test(candidate) && /[a-z]/.test(candidate) && /[0-9]/.test(candidate);
}

/** Removes secret shapes from free text. Idempotent and never throws. */
export function redactText(text: string): string {
  if (text === '') return text;
  return text
    .replace(URL_PATTERN, redactUrl)
    .replace(SESSION_USERINFO, `session:${REDACTED}@`)
    .replace(BEARER, `Bearer ${REDACTED}`)
    .replace(BASIC_AFTER_AUTHORIZATION, `$1Basic ${REDACTED}`)
    .replace(BASIC, `Basic ${REDACTED}`)
    .replace(KEY_VALUE, `$1${REDACTED}`)
    .replace(JWT, REDACTED)
    .replace(PAIRING_CODE, REDACTED)
    .replace(ATTEMPT_KEY, REDACTED)
    .replace(LONG_HEX, REDACTED)
    .replace(LONG_BASE64, (candidate) => (looksLikeSecret(candidate) ? REDACTED : candidate));
}

/** A field name that says its value is a secret: the value is replaced whatever it looks like. */
const SECRET_FIELD_NAME =
  /token|secret|passw(?:or)?d|authorization|credential|cookie|api[-_]?key|private[-_]?key|device[-_]?key|install[-_]?id|pairing[-_]?code|attempt[-_]?(?:key|id)|confirmation[-_]?key|consent|^key$|^code$/i;

/** A bare `attempt` field is a retry counter when numeric; it is a key (and redacted) when it is text. */
const ATTEMPT_FIELD = /^attempt$/i;

export type LogFieldValue = string | number | boolean | null;

function truncate(value: string): string {
  return value.length > MAX_FIELD_LENGTH
    ? `${value.slice(0, MAX_FIELD_LENGTH)}...[truncated]`
    : value;
}

/**
 * Structured fields allow-list by shape: only primitives survive, objects and arrays become
 * `[object]` (a payload, a stored session or a consent record never gets written by accident), a
 * field whose name looks secret is replaced, and every string is redacted and bounded.
 */
export function redactFields(
  fields: Readonly<Record<string, unknown>>,
): Record<string, LogFieldValue> {
  const out: Record<string, LogFieldValue> = {};
  for (const [name, value] of Object.entries(fields)) {
    if (SECRET_FIELD_NAME.test(name) || (ATTEMPT_FIELD.test(name) && typeof value === 'string')) {
      out[name] = REDACTED;
    } else if (typeof value === 'string') {
      out[name] = truncate(redactText(value));
    } else if (typeof value === 'number') {
      out[name] = Number.isFinite(value) ? value : String(value);
    } else if (typeof value === 'boolean' || value === null) {
      out[name] = value;
    } else if (value === undefined) {
      continue;
    } else {
      out[name] = '[object]';
    }
  }
  return out;
}
