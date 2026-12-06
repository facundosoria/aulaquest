import { I18nPort } from '../../../../core/i18n';

import { formatCents, GradeScale, toScaleCents } from './grade-scale';

/** The two decimals the service keeps for every score (CI-69). */
export const MAX_DECIMALS = 2;

/** What a grade needs to be validated: the question's maximum (out of 100) and the scale it is read in. */
export interface GradedQuestion {
  readonly points: number;
  readonly gradeScale: GradeScale;
}

/** A plain decimal number: digits with an optional fraction, and an optional minus sign. */
const PLAIN_NUMBER = /^-?(\d+(\.\d*)?|\.\d+)$/;

/**
 * Reads a grade typed in the content's scale, with "," or "." as decimal separator.
 * @param typed what the professor typed
 * @returns the grade in cents of the scale, e.g. 225 for "2,25"; NaN when it is not a plain
 * number (letters, "1e2", "0x10")
 */
export const typedCents = (typed: string): number => {
  const text = typed.trim().replace(',', '.');
  return PLAIN_NUMBER.test(text) ? Math.round(Number(text) * 100) : Number.NaN;
};

/**
 * Whether a typed grade has more decimals than the service keeps (it would be rounded silently).
 * @param typed what the professor typed
 * @returns true with 3 decimals or more
 */
export const hasTooManyDecimals = (typed: string): boolean => {
  const fraction = typed.trim().replace(',', '.').split('.')[1];
  return fraction !== undefined && fraction.length > MAX_DECIMALS;
};

/**
 * Validates a grade typed in the content's scale. It compares in cents, like
 * the rest of the slice, so the maximum is the same one the card shows.
 * @param i18n translation port, read in the active language
 * @param typed what the professor typed
 * @param item the question being graded
 * @returns the error message, or null when the grade can be sent
 */
export const gradeError = (i18n: I18nPort, typed: string, item: GradedQuestion): string | null => {
  const text = typed.trim().replace(',', '.');
  if (!text) {
    return i18n.t('manualCorrection.validation.gradeRequired');
  }
  const cents = typedCents(text);
  const maxCents = toScaleCents(item.points, item.gradeScale);
  if (!Number.isFinite(cents) || cents < 0 || cents > maxCents) {
    return i18n.t('manualCorrection.validation.gradeRange', {
      max: formatCents(maxCents, i18n.locale()),
    });
  }
  const decimals = text.includes('.') ? text.split('.')[1].length : 0;
  return decimals > MAX_DECIMALS ? i18n.t('manualCorrection.validation.gradeDecimals') : null;
};
