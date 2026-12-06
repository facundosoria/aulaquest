import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import localePt from '@angular/common/locales/pt';
import { Provider, Signal, computed, signal } from '@angular/core';

import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import pt from '../../../assets/i18n/pt.json';
import { I18nParams, LangCode, SUPPORTED_LANGS } from './i18n.models';
import { I18nPort } from './i18n.port';

// The app registers `es-AR` in `provideI18n()`; specs that format dates with the
// active locale need the same data, so the fake mirrors it.
registerLocaleData(localeEsAr, 'es-AR');
registerLocaleData(localePt, 'pt-BR');

/** In-memory `I18nPort` for specs: returns dictionary values or the key. */
export class FakeI18nPort extends I18nPort {
  private readonly current = signal<LangCode>('es');
  private readonly currentDefault = signal<LangCode>('es');

  readonly lang = this.current.asReadonly();
  readonly defaultLang = this.currentDefault.asReadonly();
  readonly availableLangs: readonly LangCode[] = SUPPORTED_LANGS;

  private readonly dictionary: Record<string, string>;

  constructor(dictionary: Record<string, string> = {}) {
    super();
    this.dictionary = dictionary;
  }

  setLang(lang: LangCode): Promise<void> {
    this.current.set(lang);
    return Promise.resolve();
  }

  setDefaultLang(lang: LangCode): Promise<void> {
    this.currentDefault.set(lang);
    return Promise.resolve();
  }

  t(key: string, params?: I18nParams): string {
    this.lang();
    const template = this.dictionary[key] ?? key;
    return Object.entries(params ?? {}).reduce(
      (text, [name, value]) => text.replaceAll(`{{ ${name} }}`, String(value)),
      template,
    );
  }

  translate(key: string, params?: I18nParams): Signal<string> {
    return computed(() => {
      this.lang();
      return this.t(key, params);
    });
  }

  has(key: string): boolean {
    return key in this.dictionary;
  }
}

/** Provides `FakeI18nPort` (optionally with a flat key -> text dictionary) to a TestBed. */
export function provideFakeI18n(dictionary: Record<string, string> = {}): Provider {
  return { provide: I18nPort, useValue: new FakeI18nPort(dictionary) };
}

/**
 * Flattens a nested dictionary into dot-separated keys, e.g. `navbar.items.chat`. It writes into
 * one object instead of spreading per key, which made it quadratic on the whole dictionary.
 */
function flatten(
  node: unknown,
  prefix = '',
  into: Record<string, string> = {},
): Record<string, string> {
  if (typeof node !== 'object' || node === null) {
    into[prefix] = String(node);
    return into;
  }
  for (const [key, value] of Object.entries(node)) {
    flatten(value, prefix ? `${prefix}.${key}` : key, into);
  }
  return into;
}

/** The Spanish dictionary flattened once: specs ask for it many times per run. */
let flatSpanish: Readonly<Record<string, string>> | null = null;

function spanishEntries(): Readonly<Record<string, string>> {
  flatSpanish ??= flatten(es);
  return flatSpanish;
}

/**
 * The entries of the real Spanish dictionary under some prefixes, flat, for specs that run on
 * `provideFakeI18n` (keys echoed back) but need the real text of a few groups.
 * @param prefixes top-level groups to keep, e.g. `'attemptResult'`
 * @returns the flat key -> text entries of those groups
 */
export function spanishSubset(...prefixes: string[]): Record<string, string> {
  return Object.fromEntries(
    Object.entries(spanishEntries()).filter(([key]) =>
      prefixes.some(prefix => key.startsWith(`${prefix}.`)),
    ),
  );
}

/**
 * `FakeI18nPort` backed by the real Spanish dictionary, for plain functions tested outside a TestBed.
 * Registers `es-AR` like `provideI18n()` does, so pipes formatting with `locale()` work in specs.
 */
export function spanishI18n(extra: Record<string, string> = {}): FakeI18nPort {
  registerLocaleData(localeEsAr, 'es-AR');
  return new FakeI18nPort({ ...spanishEntries(), ...extra });
}

/** Provides `FakeI18nPort` backed by the real Spanish dictionary, for specs that assert on copy. */
export function provideSpanishI18n(extra: Record<string, string> = {}): Provider {
  return { provide: I18nPort, useValue: spanishI18n(extra) };
}

/**
 * `FakeI18nPort` that serves the real Spanish or English dictionary by its live `lang()`, so a spec
 * can switch the language on a mounted page. Starts in Spanish.
 */
export function switchableI18n(): FakeI18nPort {
  const spanish = spanishI18n();
  const english = englishI18n();
  return new (class extends FakeI18nPort {
    override t(key: string, params?: I18nParams): string {
      return (this.lang() === 'en' ? english : spanish).t(key, params);
    }
  })();
}

/** The English dictionary flattened once, like the Spanish one. */
let flatEnglish: Readonly<Record<string, string>> | null = null;

/** `FakeI18nPort` backed by the real English dictionary, with `lang()` set to `'en'`. */
export function englishI18n(extra: Record<string, string> = {}): FakeI18nPort {
  flatEnglish ??= flatten(en);
  const port = new FakeI18nPort({ ...flatEnglish, ...extra });
  void port.setLang('en');
  return port;
}

/** Provides `FakeI18nPort` backed by the real English dictionary, for specs that check the English copy. */
export function provideEnglishI18n(extra: Record<string, string> = {}): Provider {
  return { provide: I18nPort, useValue: englishI18n(extra) };
}

/**
 * Provides a port that answers from the real Spanish or English dictionary by its current `lang()`,
 * for specs that switch the language at runtime with `setLang()`. It starts in Spanish.
 */

/** The Portuguese dictionary flattened once, like the Spanish and English ones. */
let flatPortuguese: Readonly<Record<string, string>> | null = null;

/** `FakeI18nPort` backed by the real Portuguese dictionary, with `lang()` set to `'pt'`. */
export function portugueseI18n(extra: Record<string, string> = {}): FakeI18nPort {
  flatPortuguese ??= flatten(pt);
  const port = new FakeI18nPort({ ...flatPortuguese, ...extra });
  void port.setLang('pt');
  return port;
}

/** Provides `FakeI18nPort` backed by the real Portuguese dictionary. */
export function providePortugueseI18n(extra: Record<string, string> = {}): Provider {
  return { provide: I18nPort, useValue: portugueseI18n(extra) };
}

export function provideSwitchableI18n(): Provider {
  const es = spanishI18n();
  const en = englishI18n();
  const pt = portugueseI18n();
  class SwitchablePort extends FakeI18nPort {
    override t(key: string, params?: I18nParams): string {
      const current = this.lang();
      const port = current === 'pt' ? pt : current === 'en' ? en : es;
      return port.t(key, params);
    }
  }
  return { provide: I18nPort, useValue: new SwitchablePort() };
}
