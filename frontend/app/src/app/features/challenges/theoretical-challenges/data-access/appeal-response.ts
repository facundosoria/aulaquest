import { I18nPort } from '../../../../core/i18n';

import { MAX_APPEAL_RESPONSE_LENGTH, MIN_APPEAL_RESPONSE_LENGTH } from './appeal.models';

/**
 * Validates the answer a professor gives when resolving an appeal (HU122): from 5 to 2000
 * characters once the edge spaces are out, counted in Unicode code points like the back.
 * @param i18n translation port, read in the active language
 * @param response what the professor typed
 * @returns the error message, or null when it can be sent
 */
export const appealResponseError = (
  i18n: I18nPort,
  response: string | null | undefined,
): string | null => {
  const length = [...(response ?? '').trim()].length;
  if (length === 0) {
    return i18n.t('teacherAppeals.validation.responseRequired');
  }
  if (length < MIN_APPEAL_RESPONSE_LENGTH) {
    return i18n.t('teacherAppeals.validation.responseTooShort', {
      min: MIN_APPEAL_RESPONSE_LENGTH,
    });
  }
  return length > MAX_APPEAL_RESPONSE_LENGTH
    ? i18n.t('teacherAppeals.validation.responseTooLong', { max: MAX_APPEAL_RESPONSE_LENGTH })
    : null;
};
