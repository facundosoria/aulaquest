// The language of the code editor (Monaco). Monaco words its own menus and its find widget from a
// table of messages that it reads when its modules load, so its language is the one the app had when
// it was opened: it cannot follow a change made afterwards. Monaco 0.57 ships a complete Spanish
// table and an empty Portuguese one, so Portuguese gets the editor in English.
import { DEFAULT_LOCALE, readSavedLocale, type Locale } from './i18n';

export type MonacoLanguage = 'es' | 'en';

/** The editor speaks Spanish when the app does, and English otherwise (Portuguese included). */
export function monacoLanguageFor(locale: Locale): MonacoLanguage {
  return locale === 'es' ? 'es' : 'en';
}

function savedLocale(): Locale | undefined {
  if (typeof window === 'undefined') return undefined;
  try {
    return readSavedLocale(window.localStorage);
  } catch {
    return undefined;
  }
}

/**
 * The language the editor loads in: the one of the saved choice, read when this module is first
 * evaluated (before Monaco's modules are, see `monaco-nls.ts`), the same way for everyone who asks.
 */
export const monacoLanguageAtLoad: MonacoLanguage = monacoLanguageFor(
  savedLocale() ?? DEFAULT_LOCALE,
);

/** The globals Monaco's message table lives in. */
export interface MonacoNlsGlobals {
  _VSCODE_NLS_MESSAGES?: unknown;
  _VSCODE_NLS_LANGUAGE?: unknown;
}

/**
 * The Spanish table is always loaded first (it sets the globals); for English there is nothing to
 * load, so the table is dropped and Monaco falls back to the English text that is in its code.
 */
export function applyMonacoLanguage(language: MonacoLanguage, target: MonacoNlsGlobals): void {
  if (language === 'es') return;
  delete target._VSCODE_NLS_MESSAGES;
  delete target._VSCODE_NLS_LANGUAGE;
}
