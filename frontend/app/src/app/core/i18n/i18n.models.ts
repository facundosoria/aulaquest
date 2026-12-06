/** Languages the application ships dictionaries for. Single source of truth. */
export const SUPPORTED_LANGS = ['es', 'en', 'pt'] as const;

/** Language code accepted by the i18n layer. */
export type LangCode = (typeof SUPPORTED_LANGS)[number];

/** Language used on first load and as the missing-translation fallback. */
export const DEFAULT_LANG: LangCode = 'es';

/** Interpolation values for a translation, e.g. `{ name: 'Ana' }`. */
export type I18nParams = Record<string, string | number>;

/** Type guard for values coming from storage, the browser or user input. */
export function isSupportedLang(value: unknown): value is LangCode {
  return typeof value === 'string' && (SUPPORTED_LANGS as readonly string[]).includes(value);
}

/** Value for `<html lang>` per supported language. */
export const HTML_LANG: Record<LangCode, string> = {
  es: 'es-AR',
  en: 'en',
  pt: 'pt-BR',
};
