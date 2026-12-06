import { provideHttpClient } from '@angular/common/http';
import { EnvironmentProviders, Provider } from '@angular/core';

import { TRANSLOCO_LOADER, Translation } from '@jsverse/transloco';
import { Observable, Subject, of } from 'rxjs';

import { LangCode } from './i18n.models';
import { provideI18n } from './provide-i18n';

/** Real i18n layer whose held dictionaries download only when a spec says so. */
export interface DeferredI18n {
  /** Providers for the TestBed: `provideI18n()` over the controlled loader. */
  providers: (Provider | EnvironmentProviders)[];
  /** Completes the download of `lang`, so a pending `setLang(lang)` can activate it. */
  finish(lang: LangCode): void;
  /** Fails the download of `lang`, as a 404 or a network error would. */
  fail(lang: LangCode): void;
}

/**
 * Builds the real i18n layer (Transloco adapter included) with controlled downloads, to test the
 * order in which languages applied by the person and by the app finish loading. Languages not
 * listed in `held` answer at once.
 * @param dictionaries one flat dictionary per language
 * @param held languages whose download waits for `finish()` or `fail()`
 */
export function provideDeferredI18n(
  dictionaries: Record<LangCode, Translation>,
  held: readonly LangCode[],
): DeferredI18n {
  const downloads = new Map<string, Subject<Translation>>(
    held.map(lang => [lang, new Subject<Translation>()]),
  );
  return {
    providers: [
      provideHttpClient(),
      provideI18n(),
      {
        provide: TRANSLOCO_LOADER,
        useValue: {
          getTranslation: (lang: LangCode): Observable<Translation> =>
            downloads.get(lang) ?? of(dictionaries[lang]),
        },
      },
    ],
    finish: (lang: LangCode): void => {
      downloads.get(lang)?.next(dictionaries[lang]);
      downloads.get(lang)?.complete();
    },
    fail: (lang: LangCode): void => downloads.get(lang)?.error(new Error(`404 ${lang}`)),
  };
}
