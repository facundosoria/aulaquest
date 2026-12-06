/** Pure helpers for `GenericCommandPalette`. */

/** Lowercases and strips accents, so "Configuración" matches "configuracion". */
export function normalizeSearch(text: string): string {
  return text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

/**
 * Fuzzy score of `query` against `text`: the query characters must appear in order (a
 * subsequence). Higher is better: consecutive characters and matches at the start of a word score
 * more, later matches less. Returns `null` when `text` does not match. An empty query matches
 * everything with score 0.
 */
export function fuzzyScore(query: string, text: string): number | null {
  const needle = normalizeSearch(query).replace(/\s+/g, '');
  if (!needle) return 0;
  const haystack = normalizeSearch(text);
  let score = 0;
  let from = 0;
  let previous = -2;
  for (const char of needle) {
    const at = haystack.indexOf(char, from);
    if (at === -1) return null;
    const wordStart = at === 0 || /[\s\-_/.]/.test(haystack[at - 1]);
    score += 10;
    if (at === previous + 1) score += 15;
    if (wordStart) score += 8;
    score -= Math.min(at, 20) * 0.1;
    previous = at;
    from = at + 1;
  }
  return score;
}
