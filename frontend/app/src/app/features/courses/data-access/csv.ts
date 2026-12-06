import { neutralizeCsvFormula } from '../../../core/utils/csv-formula';

/** Spreadsheets in es-AR split on `;`, since the decimal separator is the comma. */
export const CSV_SEPARATOR = ';';

/** Byte order mark, so spreadsheets read the accents of the file as UTF-8. */
const BOM = '\uFEFF';

/**
 * One CSV field: a text a spreadsheet would run as a formula opens as plain text (CSV injection),
 * and the field is quoted when it holds the separator, a quote or a line break.
 */
export function csvField(value: string): string {
  const safe = neutralizeCsvFormula(value);
  return /[";\r\n]/.test(safe) ? `"${safe.replace(/"/g, '""')}"` : safe;
}

/** A whole CSV file: the rows (header first) joined with CRLF, starting with a BOM. */
export function csvDocument(rows: readonly (readonly string[])[]): string {
  return BOM + rows.map(row => row.map(csvField).join(CSV_SEPARATOR)).join('\r\n') + '\r\n';
}
