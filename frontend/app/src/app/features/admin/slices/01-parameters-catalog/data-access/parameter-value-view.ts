import { formatPlatformNumber } from '../../../../../core/format';
import { I18nPort } from '../../../../../core/i18n';
import {
  entryLabelOf,
  ownValue,
  PARAMETER_VALUE_DISPLAY,
  ParameterValueDisplay,
  unitOf,
} from './parameter-value-labels';

/** Shown in place of a value that is missing. */
const EMPTY_TEXT = '—';

type Primitive = string | number | boolean | null;

/** One labelled value of an object parameter, ready to render. */
export interface ParameterValueEntry {
  readonly key: string;
  readonly label: string;
  readonly text: string;
  /** Unit shown next to the number; absent for text, booleans, dashes and unitless parameters. */
  readonly unit?: string;
}

/**
 * What the admin sees for the value of a parameter: nothing, a single value,
 * a list of labelled values, or the raw JSON when the shape is not a flat
 * object (arrays and nested objects).
 */
export type ParameterValueView =
  | { readonly kind: 'empty' }
  | { readonly kind: 'scalar'; readonly text: string; readonly unit?: string }
  | { readonly kind: 'entries'; readonly entries: readonly ParameterValueEntry[] }
  | { readonly kind: 'raw'; readonly json: string };

/**
 * Builds the readable view of a parameter value. The database stores objects as
 * jsonb, which reorders their keys, so the labelled entries follow the order of
 * the parameter's label dictionary instead of the order they arrive in.
 *
 * @param parameterKey key of the parameter, e.g. "PAR-01"; `null` when unknown
 * @param value the value as the backend sends it
 * @param i18n translation port: labels, units and numbers follow the active language
 */
export function buildParameterValueView(
  parameterKey: string | null,
  value: unknown,
  i18n: I18nPort,
): ParameterValueView {
  if (value === null || value === undefined) {
    return { kind: 'empty' };
  }
  const display: ParameterValueDisplay =
    (parameterKey ? ownValue(PARAMETER_VALUE_DISPLAY, parameterKey) : undefined) ?? {};

  if (isPrimitive(value)) {
    return { kind: 'scalar', ...formatPrimitive(value, display, i18n) };
  }
  if (isFlatRecord(value)) {
    return { kind: 'entries', entries: buildEntries(value, display, i18n) };
  }
  return { kind: 'raw', json: JSON.stringify(withoutTechnicalIds(value), null, 2) };
}

/** Property names that hold an entity id: `id`, `userId`, `user_id`, `uuid`. */
const ID_KEY = /^(id|uuid)$|([a-z0-9]Id|_id|Uuid|_uuid)$/;

/** A canonical UUID, the shape every entity id travels in. */
const UUID_VALUE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * The value without the entity ids it carries, so the folded JSON an admin can open never shows a
 * UUID: properties named like an id and strings shaped like a UUID are left out.
 */
export function withoutTechnicalIds(value: unknown): unknown {
  if (Array.isArray(value)) {
    return value
      .filter(item => !(typeof item === 'string' && UUID_VALUE.test(item)))
      .map(withoutTechnicalIds);
  }
  if (typeof value === 'object' && value !== null) {
    return Object.fromEntries(
      Object.entries(value)
        .filter(
          ([key, item]) =>
            !ID_KEY.test(key) && !(typeof item === 'string' && UUID_VALUE.test(item)),
        )
        .map(([key, item]) => [key, withoutTechnicalIds(item)]),
    );
  }
  return value;
}

function buildEntries(
  record: Readonly<Record<string, Primitive>>,
  display: ParameterValueDisplay,
  i18n: I18nPort,
): ParameterValueEntry[] {
  return orderKeys(Object.keys(record), display, record).map(key => ({
    key,
    label: entryLabelOf(i18n, display, key),
    ...formatPrimitive(record[key], display, i18n),
  }));
}

/**
 * Known keys first, in dictionary order; unknown ones keep the order they came in. When the
 * display sorts by value (difficulties go by the XP they grant) and the record is given, the
 * entries go from the lowest number to the highest instead, so a new difficulty lands where its
 * XP puts it. An entry without a number goes last.
 * Shared by the value view and the edit modal so both list an object parameter the same way.
 */
export function orderKeys(
  keys: string[],
  display: ParameterValueDisplay,
  record?: Readonly<Record<string, unknown>>,
): string[] {
  if (display.sortByValue && record) {
    const rank = (key: string): number => {
      const value = record[key];
      return typeof value === 'number' ? value : Number.POSITIVE_INFINITY;
    };
    return [...keys].sort((a, b) => (rank(a) === rank(b) ? 0 : rank(a) < rank(b) ? -1 : 1));
  }
  const dictionaryOrder = display.entryLabelKeys ? Object.keys(display.entryLabelKeys) : [];
  if (dictionaryOrder.length === 0) {
    return keys;
  }
  const rank = (key: string): number => {
    const position = dictionaryOrder.indexOf(key);
    return position === -1 ? dictionaryOrder.length : position;
  };
  return [...keys].sort((a, b) => rank(a) - rank(b));
}

/** Splits a value into its text and, for numbers, the unit that goes next to it. */
function formatPrimitive(
  value: Primitive,
  display: ParameterValueDisplay,
  i18n: I18nPort,
): { text: string; unit?: string } {
  if (value === null) {
    return { text: EMPTY_TEXT };
  }
  if (typeof value === 'boolean') {
    return { text: i18n.t(value ? 'admin.parameterValues.yes' : 'admin.parameterValues.no') };
  }
  if (typeof value === 'string') {
    return { text: value };
  }
  const text = `${display.prefix ?? ''}${formatPlatformNumber(value, undefined, i18n.locale())}`;
  const unit = unitOf(i18n, display);
  return unit ? { text, unit } : { text };
}

function isPrimitive(value: unknown): value is string | number | boolean {
  return typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean';
}

/** An object with at least one property whose values are all primitives or null. */
function isFlatRecord(value: unknown): value is Record<string, Primitive> {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    return false;
  }
  const values = Object.values(value);
  return values.length > 0 && values.every(entry => entry === null || isPrimitive(entry));
}
