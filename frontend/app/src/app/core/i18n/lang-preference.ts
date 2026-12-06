import { InjectionToken } from '@angular/core';

import { DEFAULT_LANG, LangCode, isSupportedLang } from './i18n.models';

const STORAGE_KEY = 'tpi.lang';

function getStorage(): Storage | null {
  try {
    return typeof localStorage !== 'undefined' ? localStorage : null;
  } catch {
    return null;
  }
}

/** Reads the language the user picked in a previous visit, if any. */
export function readStoredLang(): LangCode | null {
  try {
    const storage = getStorage();
    if (!storage) return null;
    const value = storage.getItem(STORAGE_KEY);
    return isSupportedLang(value) ? value : null;
  } catch {
    return null;
  }
}

/** Remembers the user's language choice. Storage failures are ignored. */
export function storeLang(lang: LangCode): void {
  try {
    const storage = getStorage();
    if (!storage) return;
    storage.setItem(STORAGE_KEY, lang);
  } catch {
    // Storage can be unavailable (private mode, blocked site data): not critical.
  }
}

/**
 * Detects the first supported language from the browser preferences (`navigator.languages`
 * or `navigator.language`), returning null when none of them is supported.
 */
export function detectBrowserSupportedLang(
  nav?: Pick<Navigator, 'languages' | 'language'> | null,
): LangCode | null {
  const browserNav =
    nav === undefined ? (typeof navigator !== 'undefined' ? navigator : null) : nav;
  if (!browserNav) return null;

  const candidates: string[] = [];
  if (Array.isArray(browserNav.languages) && browserNav.languages.length > 0) {
    for (const item of browserNav.languages as readonly unknown[]) {
      if (typeof item === 'string') {
        candidates.push(item);
      }
    }
  } else if (typeof browserNav.language === 'string') {
    candidates.push(browserNav.language);
  }

  for (const tag of candidates) {
    if (typeof tag !== 'string') continue;
    const primary = tag.trim().toLowerCase().split('-')[0];
    if (isSupportedLang(primary)) {
      return primary;
    }
  }
  return null;
}

/**
 * Resolves the language the app boots in, before the system settings load, following the
 * precedence:
 * 1. User's explicitly stored preference (`stored`)
 * 2. Browser language if supported (`browser`)
 * 3. Configured platform default (`configured`, defaults to DEFAULT_LANG)
 *
 * Once signed in, `provideSystemLanguage()` replaces the browser's language with SYS-01 for
 * whoever has no stored preference.
 */
export function resolveActiveLang(
  stored: LangCode | null,
  browser: LangCode | null,
  configured: LangCode = DEFAULT_LANG,
): LangCode {
  if (stored !== null) return stored;
  if (browser !== null) return browser;
  return configured;
}

/**
 * Injection token for obtaining the browser's supported language, allowing unit tests
 * to mock browser language deterministically.
 */
export const BROWSER_LANG = new InjectionToken<() => LangCode | null>('BROWSER_LANG', {
  providedIn: 'root',
  factory: (): (() => LangCode | null) => (): LangCode | null => detectBrowserSupportedLang(),
});
