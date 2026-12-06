import { I18nParams } from './i18n.models';
import { I18nPort } from './i18n.port';

/**
 * @param i18n the translator
 * @param key the key built from a value the backend sends
 * @param fallbackKey the key to read when the dictionary does not know `key`
 * @param params the values of the sentence
 * @returns the sentence of `key`, or the one of `fallbackKey`; never the raw value or the key
 */
export function translateOr(
  i18n: I18nPort,
  key: string,
  fallbackKey: string,
  params?: I18nParams,
): string {
  return i18n.has(key) ? i18n.t(key, params) : i18n.t(fallbackKey, params);
}
