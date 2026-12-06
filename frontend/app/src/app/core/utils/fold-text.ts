/**
 * Lower case without accents or other combining marks and without surrounding spaces, so
 * "  Programación " finds "programacion": the way every local search of the app compares texts.
 *
 * A slug, a file name or a key that must match the backend has its own rules: it does not use this.
 * @param text the text to compare
 * @returns the same text, folded
 */
export function foldText(text: string): string {
  return text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().trim();
}
