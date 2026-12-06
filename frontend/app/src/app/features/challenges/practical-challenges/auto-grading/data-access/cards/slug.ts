/**
 * Maximum length of a suite id, matching the Sandbox limit.
 */
export const MAX_SLUG_LENGTH = 64;

/**
 * Slug used when a name has no letter or digit left.
 */
export const DEFAULT_SLUG = 'prueba';

/**
 * Builds the suite id of a card name: lower case, accents stripped (NFD without marks), every run
 * of characters outside `[a-z0-9]` turned into one `-`, no `-` at either end, at most 64 characters.
 * Dashes are trimmed again after the cut, so the slug never ends in `-`.
 * @param name card name as typed by the author
 * @returns the slug, or `prueba` when nothing is left
 */
export function slugify(name: string): string {
  const slug = trimDashes(
    trimDashes(
      name
        .toLowerCase()
        .normalize('NFD')
        .replace(/\p{M}/gu, '')
        .replace(/[^a-z0-9]+/g, '-'),
    ).slice(0, MAX_SLUG_LENGTH),
  );
  return slug || DEFAULT_SLUG;
}

/**
 * Makes a slug unique among the taken ids, compared without case: the first free of `base`,
 * `base-2`, `base-3`... The base is shortened (and its trailing dashes trimmed) so the result
 * never exceeds 64 characters.
 * @param base slug to make unique, as returned by `slugify`
 * @param takenIds ids already used by other cards
 * @returns the unique slug
 */
export function uniqueSlug(base: string, takenIds: Iterable<string>): string {
  const taken = new Set(Array.from(takenIds, id => id.toLowerCase()));
  if (!taken.has(base.toLowerCase())) {
    return base;
  }

  for (let counter = 2; ; counter++) {
    const suffix = `-${counter}`;
    const candidate = `${trimDashes(base.slice(0, MAX_SLUG_LENGTH - suffix.length))}${suffix}`;
    if (!taken.has(candidate.toLowerCase())) {
      return candidate;
    }
  }
}

/**
 * Removes the dashes at both ends of a text.
 * @param text text to trim
 * @returns the text without leading or trailing dashes
 */
function trimDashes(text: string): string {
  return text.replace(/^-+|-+$/g, '');
}
