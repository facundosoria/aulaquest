import { Injectable, Signal, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { TranslocoService } from '@jsverse/transloco';
import { filter, firstValueFrom } from 'rxjs';

import { DEFAULT_LANG, I18nParams, LangCode, SUPPORTED_LANGS } from './i18n.models';
import { I18nPort } from './i18n.port';

/** `I18nPort` implementation backed by Transloco. The only file that talks to it. */
@Injectable()
export class TranslocoI18nAdapter extends I18nPort {
  private readonly transloco = inject(TranslocoService);

  /** Bumped whenever a dictionary finishes loading or fallback changes, so `translate()` re-evaluates. */
  private readonly dictionaryVersion = signal(0);

  readonly lang: Signal<LangCode> = toSignal(this.transloco.langChanges$, {
    initialValue: this.transloco.getActiveLang(),
  }) as Signal<LangCode>;

  private readonly currentDefaultLang = signal<LangCode>(DEFAULT_LANG);
  readonly defaultLang = this.currentDefaultLang.asReadonly();

  readonly availableLangs: readonly LangCode[] = SUPPORTED_LANGS;

  constructor() {
    super();
    // A dictionary may finish loading after `langChanges$` already emitted (for example when
    // `setLang()` pre-loads another language while a translation is on screen). Keep reactive
    // translations up to date with any loaded dictionary.
    this.transloco.events$
      .pipe(
        filter(event => event.type === 'translationLoadSuccess'),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.dictionaryVersion.update(version => version + 1));
  }

  /** Number of the latest `setLang()` call, so the last call wins whatever the load order. */
  private latestRequest = 0;

  async setLang(lang: LangCode): Promise<void> {
    const request = ++this.latestRequest;
    await firstValueFrom(this.transloco.load(lang));
    // A later call (the person's pick, SYS-01 arriving) may have finished loading first:
    // activating this one now would bring an outdated language back.
    if (request === this.latestRequest) this.transloco.setActiveLang(lang);
  }

  /** Number of the latest `setDefaultLang()` call, so the last call wins whatever the load order. */
  private latestDefaultRequest = 0;

  async setDefaultLang(lang: LangCode): Promise<void> {
    const request = ++this.latestDefaultRequest;
    const hasTranslation = Object.keys(this.transloco.getTranslation(lang)).length > 0;
    if (!hasTranslation) {
      await firstValueFrom(this.transloco.load(lang));
    }
    if (request !== this.latestDefaultRequest) return;
    this.currentDefaultLang.set(lang);
    this.transloco.setDefaultLang(lang);
    this.transloco.setFallbackLangForMissingTranslation({ fallbackLang: lang });
    this.dictionaryVersion.update(version => version + 1);
  }

  t(key: string, params?: I18nParams): string {
    // Read the signals so a `computed` or `effect` that translates runs again when the language
    // changes or a dictionary finishes loading or fallback changes. Outside a reactive context they are ignored.
    this.lang();
    this.dictionaryVersion();
    const result = this.transloco.translate(key, params);
    // If the active language and the configured default language (SYS-01) do not have the translation,
    // Transloco returns the raw key. Fall back to Spanish (DEFAULT_LANG) as ultimate recourse.
    if (
      result === key &&
      this.transloco.getActiveLang() !== DEFAULT_LANG &&
      this.defaultLang() !== DEFAULT_LANG
    ) {
      const spanishResult = this.transloco.translate(key, params, DEFAULT_LANG);
      if (spanishResult !== key) {
        return spanishResult;
      }
    }
    return result;
  }

  translate(key: string, params?: I18nParams): Signal<string> {
    return computed(() => this.t(key, params));
  }

  /**
   * Looks the key up in the loaded dictionaries instead of translating it: a translation of a
   * missing key goes through Transloco's missing handler, which warns on the console, and
   * `resolveErrorMessage` asks for `errors.byCode.<code>` on every error. The fallback language
   * counts too, as `t()` falls back to it (`useFallbackTranslation`). Spanish (DEFAULT_LANG) is also
   * checked as ultimate recourse.
   */
  has(key: string): boolean {
    const fallback = this.defaultLang();
    const langs = [this.transloco.getActiveLang(), fallback, DEFAULT_LANG];
    return langs.some(lang => {
      const value: unknown = this.transloco.getTranslation(lang)?.[key];
      return typeof value === 'string' && value !== '';
    });
  }
}
