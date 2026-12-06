// The language of the student-facing copy: which catalog `t` reads, and the choice the student made.
//
// Three catalogs (`es`, `en`, `pt`) share the keys of the Spanish one; the type of the other two
// makes a missing key a compile error. `t` reads the current locale on every call, so nothing may
// call it at import time and keep the result: a language change would not reach that text.
// The finished sentences that `packages/core` and the main process build have their own catalog
// (`packages/core/src/messages`, read with `m`), in the language the renderer reports to main.
import { en } from './en';
import { es, type MessageKey, type MessageParams } from './es';
import { DEFAULT_LOCALE, LOCALES, isLocale, type Locale } from '../../shared/locale';
import { pt } from './pt';

export type { MessageKey, MessageParams };

export { DEFAULT_LOCALE, LOCALES, isLocale, type Locale };

/** Where the choice is kept (the renderer's own storage, which survives restarts of the app). */
export const LOCALE_STORAGE_KEY = 'tpi.locale';

/** Each language in its own name, with the short label of the selector. */
export const LOCALE_NAMES: Readonly<
  Record<Locale, { readonly short: string; readonly name: string }>
> = {
  es: { short: 'ES', name: 'Español' },
  en: { short: 'EN', name: 'English' },
  pt: { short: 'PT', name: 'Português' },
};

const CATALOGS: Readonly<Record<Locale, Readonly<Record<MessageKey, string>>>> = { es, en, pt };

let current: Locale = DEFAULT_LOCALE;
const listeners = new Set<(locale: Locale) => void>();

export function getLocale(): Locale {
  return current;
}

/** Switches the language and tells the listeners. Does nothing when it is already the current one. */
export function setLocale(locale: Locale): void {
  if (locale === current) return;
  current = locale;
  for (const listener of [...listeners]) listener(locale);
}

/** Calls `listener` after every language change. Returns the function that stops it. */
export function onLocaleChange(listener: (locale: Locale) => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/** The part of `Storage` that the saved choice needs. */
export interface LocaleStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

/** The saved language, or `undefined` when there is none, it is not one of ours or storage fails. */
export function readSavedLocale(
  storage: Pick<LocaleStorage, 'getItem'> | undefined,
): Locale | undefined {
  try {
    const saved = storage?.getItem(LOCALE_STORAGE_KEY);
    return isLocale(saved) ? saved : undefined;
  } catch {
    return undefined;
  }
}

/** Saves the choice. Returns false when storage refuses (private window, blocked site data). */
export function saveLocale(
  storage: Pick<LocaleStorage, 'setItem'> | undefined,
  locale: Locale,
): boolean {
  try {
    if (storage === undefined) return false;
    storage.setItem(LOCALE_STORAGE_KEY, locale);
    return true;
  } catch {
    return false;
  }
}

/** Looks a message up in the current language and fills its `{name}` placeholders. An unknown placeholder stays visible. */
export function t(key: MessageKey, params?: MessageParams): string {
  const template = CATALOGS[current][key];
  if (params === undefined) return template;
  return template.replace(/\{([a-zA-Z]+)\}/g, (whole, name: string) => {
    const value = params[name];
    return value === undefined ? whole : String(value);
  });
}

/** Picks the singular or plural message by count (`n === 1` is singular). */
export function tn(one: MessageKey, many: MessageKey, n: number, params?: MessageParams): string {
  return t(n === 1 ? one : many, { ...params, n });
}

/** The decimal mark of the current language: a comma in Spanish and Portuguese, a point in English. */
export function decimalMark(): string {
  return current === 'en' ? '.' : ',';
}

/** One message of a given language, for tests and for tools that must not follow the current one. */
export function messageIn(locale: Locale, key: MessageKey): string {
  return CATALOGS[locale][key];
}

/** Every catalog, to check that they stay in step. */
export function catalogOf(locale: Locale): Readonly<Record<MessageKey, string>> {
  return CATALOGS[locale];
}
