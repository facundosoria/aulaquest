// The language of the sentences that the core and the main process build for the student (check
// remediations, session and pairing errors, setup and submit failures, supervision notices...).
//
// `m` reads the current language on every call, so a sentence is worded when it is needed. It must
// not be called at import time and kept: a module-level constant would stay in one language. Use a
// function (or a table of getters) there instead. Spanish is the default, and the text the tests
// assert; the main process sets the language the student chose.
import { en } from './en';
import { es, type CoreMessageKey } from './es';
import { pt } from './pt';

export type MessageLocale = 'es' | 'en' | 'pt';
export type { CoreMessageKey };
export type MessageParams = Readonly<Record<string, string | number>>;

const CATALOGS: Readonly<Record<MessageLocale, Readonly<Record<CoreMessageKey, string>>>> = {
  es,
  en,
  pt,
};

let current: MessageLocale = 'es';

export function setMessageLocale(locale: MessageLocale): void {
  current = locale;
}

export function getMessageLocale(): MessageLocale {
  return current;
}

function fill(template: string, params?: MessageParams): string {
  if (params === undefined) return template;
  return template.replace(/\{([a-zA-Z]+)\}/g, (whole, name: string) => {
    const value = params[name];
    return value === undefined ? whole : String(value);
  });
}

/** Looks a sentence up in the current language and fills its `{name}` placeholders. */
export function m(key: CoreMessageKey, params?: MessageParams): string {
  return fill(CATALOGS[current][key], params);
}

/** One sentence in a given language, for tests and tools that must not follow the current one. */
export function messageIn(
  locale: MessageLocale,
  key: CoreMessageKey,
  params?: MessageParams,
): string {
  return fill(CATALOGS[locale][key], params);
}

export function catalogFor(locale: MessageLocale): Readonly<Record<CoreMessageKey, string>> {
  return CATALOGS[locale];
}
