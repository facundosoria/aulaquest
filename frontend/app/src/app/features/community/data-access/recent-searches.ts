/** Most searches kept per community; the oldest one falls off. */
export const MAX_RECENT_SEARCHES = 8;

/** Shortest and longest term worth remembering (the backend accepts up to 200 characters). */
const MIN_TERM_LENGTH = 2;
const MAX_TERM_LENGTH = 80;

/** Namespaced `localStorage` key: a per-viewer convenience, one list per cohort. */
export function recentSearchesKey(cohortId: string): string {
  return `tpi.community.recentSearches.${cohortId}`;
}

/**
 * Adds a term at the front of the list: trimmed, de-duplicated without regard to case and capped.
 * @param list the terms remembered so far, newest first
 * @param term what the person searched
 * @returns the new list; the same one when the term is not worth remembering
 */
export function pushRecentSearch(list: readonly string[], term: string): string[] {
  const clean = term.trim().replace(/\s+/g, ' ');
  // Typing "Para" settles as "Pa", "Par", "Para": the latest term only grows or shrinks, so the new
  // one replaces it. Only the most recent entry is compared; older ones are never dropped for this.
  const key = clean.toLowerCase();
  const latest = list[0]?.trim().replace(/\s+/g, ' ').toLowerCase();
  const collapses = latest !== undefined && (key.startsWith(latest) || latest.startsWith(key));
  return addRecentSearch(collapses ? list.slice(1) : list, term, list);
}

/** Normalizes, de-duplicates and caps; `fallback` is returned when the term is not worth keeping. */
function addRecentSearch(
  base: readonly string[],
  term: string,
  fallback: readonly string[] = base,
): string[] {
  const clean = term.trim().replace(/\s+/g, ' ');
  if (clean.length < MIN_TERM_LENGTH || clean.length > MAX_TERM_LENGTH) return [...fallback];
  const key = clean.toLowerCase();
  const others = base.filter(item => item.toLowerCase() !== key);
  return [clean, ...others].slice(0, MAX_RECENT_SEARCHES);
}

/**
 * Reads the remembered searches. Blocked storage or a corrupt value only means there are none.
 * @param cohortId the community
 * @returns the terms, newest first
 */
export function loadRecentSearches(cohortId: string): string[] {
  if (!cohortId) return [];
  try {
    const raw = localStorage.getItem(recentSearchesKey(cohortId));
    const parsed: unknown = raw ? JSON.parse(raw) : [];
    if (!Array.isArray(parsed)) return [];
    // Stored newest first: pushing the oldest first rebuilds it, de-duplicated and capped.
    const terms = parsed.filter((item): item is string => typeof item === 'string');
    return terms.reduceRight<string[]>((list, item) => addRecentSearch(list, item), []);
  } catch {
    return [];
  }
}

/**
 * Remembers the searches. Failing to store them is not worth bothering the person with.
 * @param cohortId the community
 * @param list the terms, newest first
 */
export function saveRecentSearches(cohortId: string, list: readonly string[]): void {
  if (!cohortId) return;
  try {
    if (list.length === 0) localStorage.removeItem(recentSearchesKey(cohortId));
    else localStorage.setItem(recentSearchesKey(cohortId), JSON.stringify(list));
  } catch {
    // Blocked storage: the list only lives until the page closes.
  }
}
