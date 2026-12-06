import { I18nPort } from '../../../../core/i18n';

/** Trims an optional text and returns `null` when empty or missing. */
export function nonBlank(value: string | null | undefined): string | null {
  const text = value?.trim();
  return text && text.length > 0 ? text : null;
}

/** Normalizes a language tag (`es`, `en`, `pt`) to its base code, or `null` when blank. */
export function normalizeLanguage(value: string | null | undefined): string | null {
  const text = nonBlank(value);
  if (!text) return null;
  return text.toLowerCase().split(/[-_]/)[0] || null;
}

/**
 * Returns a discreet note when stored criterion feedback is in a different language than the
 * active UI language, or `null` when the language is absent or matches the UI.
 */
export function feedbackLanguageNote(
  i18n: I18nPort,
  language: string | null | undefined,
): string | null {
  const normalized = normalizeLanguage(language);
  if (!normalized || normalized === i18n.lang()) return null;
  const nameKey = `practicalReview.feedbackLanguage.names.${normalized}`;
  const label = i18n.has(nameKey) ? i18n.t(nameKey) : normalized;
  return i18n.t('practicalReview.feedbackLanguage.note', { language: label });
}
