/**
 * What the professor leaves for the no-AI corrector of Servicio de LLM / Inteligencia Artificial (llm 4.109.0): the key terms of an
 * open question, adjusted while grading.
 */

/** One key term the professor keeps, with the other words that count as it. */
export interface KeyTerm {
  readonly term: string;
  readonly synonyms: readonly string[];
}

/** Body of `GET|PUT …/corrections/{id}/key-terms`. */
export interface KeyTermsResponse {
  /** Wire: `content_item_id`. */
  readonly contentItemId: number;
  /** Wire: `key_terms`. Empty when Servicio de LLM / Inteligencia Artificial picks them on its own. */
  readonly keyTerms: readonly KeyTerm[];
  /** How many times the terms or the contents of the questionnaire changed. */
  readonly revision: number;
  /** How many waiting answers of the question ask for their suggestion again; 0 on a read. */
  readonly requested: number;
}

/** Body sent to `PUT …/corrections/{id}/key-terms`. */
export interface UpdateKeyTermsRequest {
  /** Wire: `key_terms`. Empty goes back to the terms Servicio de LLM / Inteligencia Artificial picks. */
  readonly keyTerms: readonly KeyTerm[];
}

/** The longest term or synonym the corrector takes. */
export const KEY_TERM_MAX_LENGTH = 100;

/** The most terms a question takes. */
export const MAX_KEY_TERMS = 50;

/** The most synonyms one term takes. */
export const MAX_SYNONYMS = 10;

/**
 * The terms the editor starts with: the ones the professor already kept or, when there are none,
 * the ones the corrector used for the suggestion, so the professor edits instead of typing.
 * @param saved the terms the professor kept, if any
 * @param suggested the terms the suggestion matched and missed, as shown
 * @returns the starting terms, without repeated ones
 */
export const startingTerms = (
  saved: readonly KeyTerm[] | undefined,
  suggested: readonly string[],
): KeyTerm[] => {
  if (saved && saved.length > 0) {
    return saved.map(term => ({ term: term.term, synonyms: [...term.synonyms] }));
  }
  const seen = new Set<string>();
  return suggested
    .map(term => term.trim())
    .filter(term => {
      const key = term.toLocaleLowerCase();
      if (term.length === 0 || seen.has(key)) return false;
      seen.add(key);
      return true;
    })
    .map(term => ({ term, synonyms: [] }));
};
