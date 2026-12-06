import { I18nParams, I18nPort } from '../../../../core/i18n';

import { FeedbackItem } from './attempt-feedback.models';

/** Prefix of the dictionary entries of the stable finding codes. */
const CODE_KEY_PREFIX = 'practicalReview.findingCodes.';

/** Prefix of the singular variants of those entries, read when the count of the finding is one. */
const SINGULAR_KEY_PREFIX = 'practicalReview.findingCodesSingular.';

/**
 * The param that holds the count of each finding whose text has a singular variant, so one test
 * reads "el test que fallaba" and not "los 1 tests".
 */
const COUNT_PARAM: Readonly<Record<string, string>> = {
  PRACTICAL_FEEDBACK_ALL_CASES_PASSED: 'total',
  PRACTICAL_FEEDBACK_MORE_CASES_FAILED: 'count',
  PRACTICAL_FEEDBACK_BUG_FIXED: 'required',
  PRACTICAL_FEEDBACK_BUG_NOT_FIXED: 'required',
  PRACTICAL_FEEDBACK_BUG_FIX_REGRESSIONS: 'count',
};

function paramsOf(item: FeedbackItem): I18nParams {
  return Object.fromEntries(
    Object.entries(item.params ?? {}).map(([name, value]) => [
      name,
      typeof value === 'number' ? value : String(value),
    ]),
  );
}

/** The dictionary entry of a coded finding: its singular variant when its count is one. */
function keyOf(i18n: I18nPort, code: string, item: FeedbackItem): string {
  const countParam = COUNT_PARAM[code];
  const singular = `${SINGULAR_KEY_PREFIX}${code}`;
  if (countParam && item.params?.[countParam] === 1 && i18n.has(singular)) return singular;
  return `${CODE_KEY_PREFIX}${code}`;
}

/**
 * Text of a finding. One that carries a stable `code` is written from that code and its `params`;
 * one without a code shows the message the back sent, which for legacy findings may be in another
 * language and is shown as stored. It never branches on text.
 */
export function findingText(i18n: I18nPort, item: FeedbackItem): string {
  const key = item.code ? keyOf(i18n, item.code, item) : null;
  if (key && i18n.has(key)) return i18n.t(key, paramsOf(item));
  const message = item.message?.trim();
  if (message) return message;
  return i18n.t('practicalReview.findings.noText');
}

/** `File.java · method() · line 12`, or null when the finding points nowhere. */
export function findingLocation(i18n: I18nPort, item: FeedbackItem): string | null {
  const parts: string[] = [];
  if (item.file) parts.push(item.file);
  if (item.method) parts.push(`${item.method}()`);
  if (item.line !== null && item.line !== undefined) {
    parts.push(i18n.t('practicalReview.findings.line', { line: item.line }));
  }
  return parts.length > 0 ? parts.join(' · ') : null;
}
