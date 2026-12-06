import { I18nPort } from '../../../../../core/i18n';
import {
  ownValue,
  PARAMETER_VALUE_DISPLAY,
  ParameterValueDisplay,
} from '../../01-parameters-catalog/data-access/parameter-value-labels';
import {
  buildParameterValueView,
  orderKeys,
  ParameterValueView,
} from '../../01-parameters-catalog/data-access/parameter-value-view';

/** One value that is different between two versions, ready to render. */
export interface ValueChange {
  readonly label: string;
  /** Text of the value before, or `null` when the option did not exist. */
  readonly before: string | null;
  /** Text of the value after, or `null` when the option was removed. */
  readonly after: string | null;
}

/** What changed between two versions of a parameter. */
export interface ValueDiff {
  readonly changes: readonly ValueChange[];
  /** Labels of the options that kept their value; not worth a row. */
  readonly unchanged: readonly string[];
}

/** Key of the only entry of a single value, which has no property name. */
const SINGLE_VALUE_KEY = '__value';

interface DiffEntry {
  readonly label: string;
  readonly text: string;
}

/**
 * Compares two versions of a parameter value property by property, with the labels
 * and units the catalog shows. Pass `undefined` as `previous` for the first version:
 * every option then counts as a change.
 *
 * @param parameterKey key of the parameter, e.g. "PAR-01"; `null` when unknown
 * @param previous value of the earlier version, `undefined` for the first one
 * @param current value of this version
 * @param i18n translation port: labels and units follow the active language
 * @returns the diff, or `null` when a value is not a flat object nor a single value
 */
export function buildValueDiff(
  parameterKey: string | null,
  previous: unknown,
  current: unknown,
  i18n: I18nPort,
): ValueDiff | null {
  const before = toEntries(buildParameterValueView(parameterKey, previous, i18n), i18n);
  const after = toEntries(buildParameterValueView(parameterKey, current, i18n), i18n);
  if (before === null || after === null) {
    return null;
  }
  const display: ParameterValueDisplay =
    (parameterKey ? ownValue(PARAMETER_VALUE_DISPLAY, parameterKey) : undefined) ?? {};
  const keys = orderKeys([...new Set([...before.keys(), ...after.keys()])], display);

  const changes: ValueChange[] = [];
  const unchanged: string[] = [];
  for (const key of keys) {
    const was = before.get(key);
    const now = after.get(key);
    if (was && was.text === now?.text) {
      unchanged.push(now.label);
    } else {
      changes.push({
        label: (now ?? was)?.label ?? key,
        before: was?.text ?? null,
        after: now?.text ?? null,
      });
    }
  }
  return { changes, unchanged };
}

/** Entries of a view by property key; `null` for a shape that cannot be compared. */
function toEntries(view: ParameterValueView, i18n: I18nPort): Map<string, DiffEntry> | null {
  switch (view.kind) {
    case 'empty':
      return new Map();
    case 'scalar':
      return new Map([
        [
          SINGLE_VALUE_KEY,
          { label: i18n.t('admin.parameterValues.single'), text: withUnit(view.text, view.unit) },
        ],
      ]);
    case 'entries':
      return new Map(
        view.entries.map(entry => [
          entry.key,
          { label: entry.label, text: withUnit(entry.text, entry.unit) },
        ]),
      );
    case 'raw':
      return null;
  }
}

function withUnit(text: string, unit: string | undefined): string {
  return unit ? `${text} ${unit}` : text;
}
