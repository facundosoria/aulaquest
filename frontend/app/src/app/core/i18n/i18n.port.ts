import { Signal, computed, signal } from '@angular/core';

import { HTML_LANG, I18nParams, LangCode } from './i18n.models';
import { storeLang } from './lang-preference';

/**
 * Translation layer contract. The rest of the app depends on this class only;
 * the concrete library lives behind an adapter, so swapping it means writing a
 * new adapter and changing one provider in `provideI18n()`.
 */
export abstract class I18nPort {
  /** Active language. */
  abstract readonly lang: Signal<LangCode>;

  /** Default language of the platform (SYS-01) used as fallback for missing translations. */
  abstract readonly defaultLang: Signal<LangCode>;

  /** Languages that can be selected. */
  abstract readonly availableLangs: readonly LangCode[];

  /**
   * Locale of the active language (`es-AR`, `en`), to format numbers and dates with
   * `formatNumber`, `formatDate` or `Intl` so they follow the language the user picked.
   */
  readonly locale: Signal<string> = computed(() => HTML_LANG[this.lang()]);

  /**
   * Loads the dictionary for `lang` and, once ready, makes it the active
   * language (so the UI never renders raw keys while it downloads). It does not remember
   * `lang` as the person's choice: use it for languages the app applies on its own, such as
   * the system language (SYS-01) or the admin's preview on the settings screen.
   */
  abstract setLang(lang: LangCode): Promise<void>;

  /**
   * Updates the platform's default language (SYS-01). This also sets the fallback language
   * used when a key is missing in the active dictionary.
   */
  abstract setDefaultLang(lang: LangCode): Promise<void>;

  /** Language the person picked whose dictionary is still downloading, null otherwise. */
  private readonly pendingChoice = signal<LangCode | null>(null);

  /** Number of the latest `selectLang()` call, so an older pick finishing late cannot clear a newer one. */
  private latestChoice = 0;

  /**
   * The language the person picked while it is still loading, null when no pick is in flight.
   * It is set the moment `selectLang()` starts, before the preference is stored, so the languages
   * the app applies on its own (SYS-01) can see the pick and stand down: a human choice wins over
   * them whatever the order the dictionaries arrive in. It goes back to null when the pick
   * finishes, whether it was applied (and stored) or failed.
   */
  readonly pendingLang: Signal<LangCode | null> = this.pendingChoice.asReadonly();

  /**
   * The language the person picked: applies it and remembers it as their preference, which
   * from then on wins over the system language (SYS-01). While it loads it is held in
   * `pendingLang`. Nothing is remembered when the dictionary fails to load (the promise
   * rejects) or another language became active meanwhile.
   */
  async selectLang(lang: LangCode): Promise<void> {
    const choice = ++this.latestChoice;
    this.pendingChoice.set(lang);
    try {
      await this.setLang(lang);
      if (this.lang() === lang) storeLang(lang);
    } finally {
      if (choice === this.latestChoice) this.pendingChoice.set(null);
    }
  }

  /**
   * Translates `key` in the active language. Returns `key` when missing. Called inside a
   * `computed` or `effect`, it makes that computation depend on the language, so it runs again
   * when the person switches it.
   */
  abstract t(key: string, params?: I18nParams): string;

  /** Reactive translation: re-evaluates when the language or dictionary changes. */
  abstract translate(key: string, params?: I18nParams): Signal<string>;

  /** Whether `key` has a translation in the active language. */
  abstract has(key: string): boolean;
}
