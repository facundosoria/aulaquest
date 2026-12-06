import { DEFAULT_LANG, HTML_LANG } from '../i18n/i18n.models';

/** Locale used to order text when a caller has no active language to pass. */
export const DEFAULT_COMPARE_LOCALE = HTML_LANG[DEFAULT_LANG];

const collators = new Map<string, Intl.Collator>();

/**
 * Collator for `locale`, built once: a sort calls it for every pair, and `localeCompare` with a
 * locale argument would build a new one each time.
 */
export function textCollator(
  locale: string = DEFAULT_COMPARE_LOCALE,
  options: Intl.CollatorOptions = {},
): Intl.Collator {
  const key = `${locale}|${JSON.stringify(options)}`;
  let collator = collators.get(key);
  if (!collator) {
    collator = new Intl.Collator(locale, options);
    collators.set(key, collator);
  }
  return collator;
}

/**
 * Orders two texts the way the active language does (`ñ` after `n` in Spanish, for example),
 * not the way the browser's own language does. Pass `I18nPort.locale()` as `locale`.
 * Identifiers, paths and ISO dates do not need it: they sort the same in every language.
 */
export function compareText(
  a: string,
  b: string,
  locale: string = DEFAULT_COMPARE_LOCALE,
  options: Intl.CollatorOptions = {},
): number {
  return textCollator(locale, options).compare(a, b);
}
