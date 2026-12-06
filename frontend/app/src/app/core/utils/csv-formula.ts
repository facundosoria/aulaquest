/** First characters that make Excel or Sheets read a cell as a formula. */
const FORMULA_START = /^[=+\-@\t\r]/;

/**
 * Makes a text cell safe against CSV injection: a text a spreadsheet would run as a formula
 * (`=`, `+`, `-`, `@`, tab or CR first) gets a leading apostrophe, so it opens as plain text.
 * Any other text is returned unchanged. Quoting for the CSV format is a separate step.
 *
 * @param text cell text, before it is quoted
 * @returns the same text, or the text with a leading apostrophe when it would run as a formula
 */
export function neutralizeCsvFormula(text: string): string {
  return FORMULA_START.test(text) ? `'${text}` : text;
}
