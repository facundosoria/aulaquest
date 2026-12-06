import { Provider, untracked } from '@angular/core';

import { I18nParams } from '../../../../../core/i18n/i18n.models';
import { I18nPort } from '../../../../../core/i18n/i18n.port';
import { FakeI18nPort, spanishSubset } from '../../../../../core/i18n/i18n-testing';

/**
 * Fake translations that prefix every text with the active language when it is not Spanish, e.g.
 * `[en] Prueba 1 de 1`. It reads the language without tracking it, like the real `t()`, so a
 * computed text only follows a language change when it reads `lang()` itself.
 */
export class LangTaggedI18nPort extends FakeI18nPort {
  override t(key: string, params?: I18nParams): string {
    const text = super.t(key, params);
    const lang = untracked(() => this.lang());
    return lang === 'es' ? text : `[${lang}] ${text}`;
  }
}

/** Provides {@link LangTaggedI18nPort} with the real Spanish texts of the auto-grading group. */
export function provideLangTaggedI18n(): Provider {
  return { provide: I18nPort, useValue: new LangTaggedI18nPort(spanishSubset('autoGrading')) };
}
