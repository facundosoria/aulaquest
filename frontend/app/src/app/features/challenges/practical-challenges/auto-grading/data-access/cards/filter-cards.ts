import { TestCard } from './test-card.model';
import { foldText } from '../../../../../../core/utils/fold-text';

/**
 * Normalizes text for case- and accent-insensitive search.
 * @param text input text
 * @returns lowercased trimmed text with diacritics stripped
 */
export function normalizeText(text: string): string {
  return foldText(String(text ?? ''));
}

/**
 * Checks whether a card matches the search query and error filter.
 *
 * @param card the test card to test
 * @param query search text for name, class or method
 * @param onlyErrors whether only cards with errors should match
 * @param hasErrors whether this specific card has any validation errors
 * @returns true if the card matches
 */
export function matchesCard(
  card: TestCard,
  query: string,
  onlyErrors: boolean,
  hasErrors: boolean,
): boolean {
  if (onlyErrors && !hasErrors) {
    return false;
  }
  const normalizedQuery = normalizeText(query);
  if (!normalizedQuery) {
    return true;
  }
  if (normalizeText(card.name).includes(normalizedQuery)) {
    return true;
  }
  if (normalizeText(card.className).includes(normalizedQuery)) {
    return true;
  }
  return card.methods.some(method => normalizeText(method).includes(normalizedQuery));
}

/**
 * Filters a list of test cards by search query and error status.
 *
 * @param cards collection of cards
 * @param query search query
 * @param onlyErrors filter flag
 * @param hasErrorsPredicate callback determining if a card has errors
 * @returns filtered list of cards
 */
export function filterCards(
  cards: readonly TestCard[],
  query: string,
  onlyErrors: boolean,
  hasErrorsPredicate: (card: TestCard) => boolean,
): TestCard[] {
  return cards.filter(card => matchesCard(card, query, onlyErrors, hasErrorsPredicate(card)));
}
