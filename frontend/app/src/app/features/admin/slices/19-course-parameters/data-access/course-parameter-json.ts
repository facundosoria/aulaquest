/** Result of reading the JSON the admin typed for a parameter value. */
export type JsonValueResult =
  | { readonly ok: true; readonly value: unknown }
  | { readonly ok: false; readonly reason: 'syntax'; readonly detail: string }
  | { readonly ok: false; readonly reason: 'type' }
  | { readonly ok: false; readonly reason: 'blank'; readonly fields: readonly string[] }
  | { readonly ok: false; readonly reason: 'fields'; readonly fields: readonly string[] };

/**
 * Parameters whose set of options the admin can grow or shrink, as in the visual editor
 * (`ADDABLE_OPTION_KEYS` of `ParameterValueDraft`). Any other object has fixed fields.
 */
const OPEN_OPTION_KEYS: ReadonlySet<string> = new Set(['PAR-01', 'PAR-02', 'PAR-09']);

/** The JSON text of a value, indented so it can be edited by hand. */
export function stringifyValue(value: unknown): string {
  return value === undefined ? '' : JSON.stringify(value, null, 2);
}

/**
 * Reads the JSON text of a value. It also keeps the kind of the value (number, text, object,
 * list...) the parameter has now: changing it is never an edit of that parameter, and the visual
 * editor could not draw it afterwards. An object may not leave a field as `null`, and a parameter
 * with fixed fields keeps exactly the ones in force: those are its contract with its consumers.
 *
 * @param text what the admin typed
 * @param current value the parameter has now
 * @param key key of the parameter, e.g. "PAR-12"; it tells whether its fields are fixed, and
 *   without it the fields are not compared
 */
export function parseJsonValue(text: string, current: unknown, key = ''): JsonValueResult {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch (error) {
    return { ok: false, reason: 'syntax', detail: error instanceof Error ? error.message : '' };
  }
  if (kindOf(parsed) !== kindOf(current)) {
    return { ok: false, reason: 'type' };
  }
  const blank = nullFields(parsed);
  if (blank.length > 0) {
    return { ok: false, reason: 'blank', fields: blank };
  }
  const expected = expectedFields(key, current, parsed);
  return expected ? { ok: false, reason: 'fields', fields: expected } : { ok: true, value: parsed };
}

/** Fields of an object left as `null`: JSON has no way to say "missing", so it is never saved. */
function nullFields(value: unknown): string[] {
  return isRecord(value)
    ? Object.entries(value)
        .filter(([, entry]) => entry === null)
        .map(([field]) => field)
    : [];
}

/** The fields in force when a fixed-field object lost or gained any; null when they match. */
function expectedFields(key: string, current: unknown, value: unknown): string[] | null {
  if (!key || OPEN_OPTION_KEYS.has(key) || !isRecord(current) || !isRecord(value)) return null;
  const expected = Object.keys(current);
  const found = new Set(Object.keys(value));
  const same = found.size === expected.length && expected.every(field => found.has(field));
  return same ? null : expected;
}

function kindOf(value: unknown): string {
  if (value === null) return 'null';
  return Array.isArray(value) ? 'array' : typeof value;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}
