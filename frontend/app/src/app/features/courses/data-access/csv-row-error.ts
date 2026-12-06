import { CsvImportRowError } from './csv-import.models';

/**
 * Texts the backend sends for a rejected roster row (`StudentRosterProcessingService` of
 * tpi-course). They come in English and with no `code`, so they are never shown: each one picks a
 * translated key instead.
 */
const KNOWN_ROW_MESSAGES: readonly (readonly [prefix: string, key: string])[] = [
  ['The row must contain exactly one', 'courses.csvSummary.rowErrors.columnCount'],
  ['institutional_email is required', 'courses.csvSummary.rowErrors.emailRequired'],
  ['institutional_email must be a valid email', 'courses.csvSummary.rowErrors.emailInvalid'],
  ['The student is already enrolled', 'courses.csvSummary.rowErrors.alreadyEnrolled'],
  ['The student appears more than once', 'courses.csvSummary.rowErrors.duplicated'],
  ['The cohort would exceed the maximum', 'courses.csvSummary.rowErrors.capacity'],
];

/**
 * i18n key that explains why a roster row was skipped. Falls back to the field the backend
 * reported, and then to a generic text, so an unknown reason still reads in the user's language.
 *
 * @param error a skipped row of the import summary
 * @returns the key to translate
 */
export function csvRowErrorKey(error: Pick<CsvImportRowError, 'field' | 'message'>): string {
  const message = error.message.trim();
  const known = KNOWN_ROW_MESSAGES.find(([prefix]) => message.startsWith(prefix));
  if (known) return known[1];
  if (error.field === 'institutional_email') return 'courses.csvSummary.rowErrors.emailInvalid';
  return 'courses.csvSummary.rowErrors.generic';
}
