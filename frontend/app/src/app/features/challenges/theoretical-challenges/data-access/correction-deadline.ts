import { I18nPort } from '../../../../core/i18n';
import { errorCode, errorStatus } from '../../../../core/http';

/**
 * The message of the 409 the service answers when a grade arrives after the
 * correction cutoff: the HU82 deadline, or since HU96 a few minutes earlier,
 * when the system settles the suggestions. The answer leaves the queue for good.
 */
export const CORRECTION_EXPIRED_MESSAGE = 'vencio el plazo de correccion';

const MS_PER_HOUR = 3_600_000;
const HOURS_PER_DAY = 24;

/** From this many hours on, the time left reads in days. */
const HOURS_BEFORE_DAYS = 48;

/**
 * Says how long is left until a correction deadline, in plain words.
 * @param i18n translation port, read in the active language
 * @param dueAt the deadline, as the service sends it (ISO-8601 UTC)
 * @param now the current instant
 * @returns e.g. "en 5 h", "en 3 días", "en menos de 1 h" or "ya venció"
 */
export const formatTimeLeft = (i18n: I18nPort, dueAt: string, now: Date): string => {
  const hours = Math.floor((new Date(dueAt).getTime() - now.getTime()) / MS_PER_HOUR);
  if (new Date(dueAt).getTime() <= now.getTime()) {
    return i18n.t('manualCorrection.timeLeft.expired');
  }
  if (hours < 1) {
    return i18n.t('manualCorrection.timeLeft.lessThanHour');
  }
  if (hours < HOURS_BEFORE_DAYS) {
    return i18n.t('manualCorrection.timeLeft.hours', { hours });
  }
  return i18n.t('manualCorrection.timeLeft.days', { days: Math.floor(hours / HOURS_PER_DAY) });
};

/**
 * Only the stable domain code proves that the correction cutoff passed.
 * A generic conflict or a legacy sentence cannot establish that cause.
 * @param error the failed `POST /corrections/{id}`
 * @returns true for the cutoff 409, false for any other error
 */
export const isCorrectionExpired = (error: unknown): boolean => {
  return errorStatus(error) === 409 && errorCode(error) === 'THEORY_CORRECTION_DEADLINE_PASSED';
};
