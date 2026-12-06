import { SqlItemFeedback } from './sql-attempt.models';
import { SqlTranslate, describeSqlError } from './sql-error-text';

/** Reasons the visible dataset explains with its own numbers or names. */
const VISIBLE_REASONS: ReadonlySet<string> = new Set([
  'MATCH',
  'ROW_COUNT_DIFFERS',
  'COLUMN_COUNT_DIFFERS',
  'COLUMN_NAMES_DIFFER',
  'VALUES_DIFFER',
  'ORDER_DIFFERS',
  'NO_RESULT',
]);

/** A count that the service may send as a number or as the list that was counted. */
const countOf = (value: unknown): number | string =>
  Array.isArray(value) ? value.length : typeof value === 'number' ? value : '?';

/** A list of names that the service may send as an array or as one text. */
const namesOf = (value: unknown): string =>
  Array.isArray(value) ? value.map(String).join(', ') : typeof value === 'string' ? value : '?';

/**
 * Explains the verdict of a dataset with the reason the service gives. The
 * visible dataset explains the difference with its numbers; a hidden one only
 * gets one fixed sentence, because nothing more may be said about data the
 * student does not see.
 * @param feedback what the result says about the dataset
 * @param visible whether it is the dataset the student sees
 * @param t looks a text up in the dictionaries
 * @returns the explanation, or null when the service gave no reason (an older back)
 */
export const describeSqlFeedback = (
  feedback: SqlItemFeedback,
  visible: boolean,
  t: SqlTranslate,
): string | null => {
  const reason = feedback.reason;
  if (!reason) return null;
  if (!visible) {
    return reason === 'MATCH'
      ? t('sqlAttempt.reasons.hiddenMatch')
      : t('sqlAttempt.reasons.hidden');
  }
  const params = feedback.params;
  if (reason === 'SCRIPT_ERROR') {
    const inner = (params['params'] ?? {}) as Record<string, unknown>;
    const code = typeof params['code'] === 'string' ? params['code'] : null;
    return describeSqlError({ kind: 'SCRIPT_ERROR', code, params: inner }, t).body;
  }
  if (!VISIBLE_REASONS.has(reason)) return null;
  return t(`sqlAttempt.reasons.${reason}`, {
    expected_rows: countOf(params['expected_rows']),
    actual_rows: countOf(params['actual_rows']),
    expected_columns: countOf(params['expected_columns']),
    actual_columns: countOf(params['actual_columns']),
    expected_names: namesOf(params['expected_columns']),
    actual_names: namesOf(params['actual_columns']),
  });
};
