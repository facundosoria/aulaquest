import { DOCUMENT, registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import localePt from '@angular/common/locales/pt';
import {
  EnvironmentProviders,
  effect,
  inject,
  isDevMode,
  makeEnvironmentProviders,
  provideAppInitializer,
} from '@angular/core';

import { provideTransloco } from '@jsverse/transloco';

import { DEFAULT_LANG, HTML_LANG, LangCode, SUPPORTED_LANGS } from './i18n.models';
import { I18nPort } from './i18n.port';
import {
  BROWSER_LANG,
  detectBrowserSupportedLang,
  readStoredLang,
  resolveActiveLang,
} from './lang-preference';
import { TranslocoHttpLoader } from './transloco-http.loader';
import { TranslocoI18nAdapter } from './transloco-i18n.adapter';

/**
 * Registers the whole i18n layer. To change translation library, replace the
 * adapter (and the library providers) here; nothing else in the app changes.
 */
export function provideI18n(): EnvironmentProviders {
  // Angular ships `en` built in; `es-AR` must be registered so its pipes and
  // `formatNumber` / `formatDate` can format with `I18nPort.locale`.
  registerLocaleData(localeEsAr, 'es-AR');
  registerLocaleData(localePt, 'pt-BR');
  return makeEnvironmentProviders([
    provideTransloco({
      config: {
        availableLangs: [...SUPPORTED_LANGS],
        defaultLang: DEFAULT_LANG,
        fallbackLang: DEFAULT_LANG,
        reRenderOnLangChange: true,
        missingHandler: { useFallbackTranslation: true },
        prodMode: !isDevMode(),
      },
      loader: TranslocoHttpLoader,
    }),
    { provide: I18nPort, useClass: TranslocoI18nAdapter },
    // Restores the saved language (default otherwise) before the first render, then keeps
    // <html lang> in sync. Only `I18nPort.selectLang()` remembers a language: the ones the app
    // applies on its own (SYS-01, the settings preview) must not become the person's choice.
    provideAppInitializer(() => {
      const i18n = inject(I18nPort);
      const document = inject(DOCUMENT);

      effect(() => {
        document.documentElement.lang = HTML_LANG[i18n.lang()];
      });

      const getBrowserLang: () => LangCode | null =
        inject(BROWSER_LANG, { optional: true }) ??
        ((): LangCode | null => detectBrowserSupportedLang());
      const initialLang = resolveActiveLang(readStoredLang(), getBrowserLang(), DEFAULT_LANG);
      return i18n.setLang(initialLang);
    }),
  ]);
}
