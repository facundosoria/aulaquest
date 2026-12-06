import { computed, inject, Injectable, Signal } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { I18nPort } from '../../../core/i18n';
import { QUIET_WIRE, safe } from './course-calibration-api';

/** One concept of the teacher glossary, in the language the screen is using. */
export interface GlossaryTerm {
  /** Stable id, the same in every language. */
  readonly id: string;
  /** Name in teacher language. */
  readonly name: string;
  /** One-line explanation. */
  readonly brief: string;
  /** What it is, why it matters, an example and what happens if the teacher does not decide. */
  readonly extended: string;
}

/** `GET /llm/calibration-glossary`. */
export interface GlossaryResponse {
  readonly lang: string;
  readonly version: number;
  readonly terms: readonly GlossaryTerm[];
}

/** Languages the glossary comes in; anything else is asked in Spanish. */
const GLOSSARY_LANGS: readonly string[] = ['es', 'en', 'pt'];

/**
 * @param lang active language of the app
 * @returns the language to ask the glossary in
 */
export const glossaryLangOf = (lang: string): string =>
  GLOSSARY_LANGS.includes(lang) ? lang : 'es';

/**
 * The single glossary of the calibration screens. The texts live in llm-service (the same ones the
 * AI package carries), so the screens never repeat them in the dictionaries. It is read once, in
 * the active language, and read again when the language changes.
 *
 * A failed read is not told: the help buttons just do not draw, and the screens work without them.
 */
@Injectable({ providedIn: 'root' })
export class CalibrationGlossaryService {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  // error-toast-exempt: the help is optional; without the glossary the "i" buttons are not drawn.
  private readonly glossary = safe(
    this.http.resource<GlossaryResponse>(() => ({
      url: '/llm/calibration-glossary',
      params: { lang: glossaryLangOf(this.i18n.lang()) },
      context: QUIET_WIRE.context,
    })),
  );

  /** Every term of the active language, empty while it loads or if it could not be read. */
  readonly terms = computed<readonly GlossaryTerm[]>(() => this.glossary.value()?.terms ?? []);

  /**
   * @param id id of the term
   * @returns the term, or undefined while the glossary is not there or does not have it
   */
  term(id: string): Signal<GlossaryTerm | undefined> {
    return computed(() => this.terms().find(item => item.id === id));
  }
}
