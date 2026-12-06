import { I18nPort } from '../../../../core/i18n';
import { errorCodeMessage, errorStatus } from '../../../../core/http';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { CorrectionAnswer } from './manual-correction.models';
import { parseBackendError } from './theory-bank.models';

/** Minimum characters of the reason when modifying a grade; kept at 10 so the manual correction does not change. */
export const MIN_REASON_LENGTH = 10;

/** Rejection of a grade, with field problems kept next to the professor's input. */
export function correctionFailure(
  i18n: I18nPort,
  error: unknown,
): {
  message: string;
  reason?: string;
  points?: string;
} {
  const fields = errorStatus(error) === 400 ? parseBackendError(i18n, error).fieldErrors : {};
  const key =
    (
      {
        403: 'manualCorrection.errors.forbidden',
        404: 'manualCorrection.errors.notAvailable',
        409: 'manualCorrection.errors.conflict',
      } as Readonly<Record<number, string>>
    )[errorStatus(error)] ?? 'manualCorrection.errors.operationFailed';
  return {
    message:
      errorCodeMessage(error, i18n) ??
      i18n.t(httpStatusOf(error) === 0 ? 'manualCorrection.settleFailed' : key),
    reason: fields['reason'],
    points: fields['points'],
  };
}

/** A zero grade also counts as previously settled. */
export const isAlreadySettled = (item: CorrectionAnswer): boolean =>
  item.currentScore !== null && item.currentScore !== undefined;

/**
 * Validates the reason that is required to modify an already settled grade.
 * The grade itself is validated by `gradeError` in `grade-input.ts`, the single source of that rule.
 * @param i18n translation port, read in the active language
 * @param reason typed reason
 * @param isSettled whether the grade was already settled before
 * @returns the error message, or null when it can be sent
 */
export const reasonError = (
  i18n: I18nPort,
  reason: string | null | undefined,
  isSettled: boolean,
): string | null => {
  if (!isSettled) {
    return null;
  }
  const trimmed = (reason ?? '').trim();
  if (!trimmed) {
    return i18n.t('manualCorrection.validation.reasonRequired');
  }
  if (trimmed.length < MIN_REASON_LENGTH) {
    return i18n.t('manualCorrection.validation.reasonTooShort', { min: MIN_REASON_LENGTH });
  }
  if (!/[a-zA-Z0-9áéíóúÁÉÍÓÚñÑ]/.test(trimmed)) {
    return i18n.t('manualCorrection.validation.reasonInvalid');
  }
  return null;
};
