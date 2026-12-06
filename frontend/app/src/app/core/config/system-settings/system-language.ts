import { I18nPort, isSupportedLang, readStoredLang } from '../../i18n';
import {
  EnvironmentProviders,
  computed,
  effect,
  inject,
  provideAppInitializer,
  untracked,
} from '@angular/core';

import { LoggerService } from '../../logger/logger.service';
import { SystemSettingsService } from './system-settings.service';

/**
 * Makes the system language (SYS-01) the language of the app for whoever has not picked one.
 *
 * Precedence: the person's pick (`tpi.lang`, saved by the navbar switcher, or still loading in
 * `I18nPort.pendingLang`) > SYS-01 > the browser's supported language > `es`. A pick that fails to
 * load is forgotten, so SYS-01 applies again.
 * The settings only load once signed in, so before that `provideI18n()` starts in the browser's
 * language (or `es`), and SYS-01 replaces it when the settings arrive: it is the language the
 * organization chose for whoever has not picked one. SYS-01 is applied with `setLang()`, which
 * does not remember it: the person keeps following the system until they pick a language
 * themselves. It runs again only when the system language changes, so a reload of the settings
 * with the same value never switches the language under anyone.
 *
 * SYS-01 also acts as the fallback language for missing translations via `i18n.setDefaultLang()`.
 */
export function provideSystemLanguage(): EnvironmentProviders {
  return provideAppInitializer(() => {
    const i18n = inject(I18nPort);
    const settingsService = inject(SystemSettingsService);
    const logger = inject(LoggerService);

    /** SYS-01 once it came from the backend; null while the settings are the defaults or invalid. */
    const systemLanguage = computed(() => {
      if (!settingsService.isLoaded()) return null;
      const lang = settingsService.settings().language;
      return isSupportedLang(lang) ? lang : null;
    });

    effect(() => {
      const language = systemLanguage();
      // Tracked: a pick still downloading hides SYS-01, and when it fails this runs again.
      const picking = i18n.pendingLang();
      if (language === null || picking !== null) return;
      // Untracked: a later language change (the person's pick, the settings preview) must not
      // run this again and bring SYS-01 back over it.
      untracked(() => {
        // A dictionary that fails to load keeps the previous fallback and language, which still
        // work: the failure is only logged.
        void i18n
          .setDefaultLang(language)
          .catch((error: unknown) =>
            logger.warn('Could not load the system language (SYS-01) as fallback', error),
          );

        if (readStoredLang() !== null || i18n.lang() === language) return;
        void i18n
          .setLang(language)
          .catch((error: unknown) =>
            logger.warn('Could not apply the system language (SYS-01)', error),
          );
      });
    });
  });
}
