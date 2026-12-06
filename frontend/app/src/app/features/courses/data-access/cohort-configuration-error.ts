import { I18nPort } from '../../../core/i18n';
import { errorCodeMessageKey } from '../../../core/models/problem-details.model';

import { courseCodeMessage, errorDetail, errorStatus, nameConflictOf } from './http-error.utils';

/**
 * Message for a failed configuration update. The backend `code` decides, through the shared
 * dictionary (`errors.byCode`); for deployments that do not send the code yet, the detail is only
 * matched (never shown) to pick a key.
 */
export function configurationErrorMessage(error: unknown, i18n: I18nPort): string {
  return courseCodeMessage(error, i18n) ?? i18n.t(configurationErrorKey(error));
}

/** Key for a configuration failure without a known code, by status and legacy detail wording. */
function configurationErrorKey(error: unknown): string {
  const detail = errorDetail(error, '');
  switch (errorStatus(error)) {
    case 400:
      return detail.includes('enrollmentDeadline')
        ? 'courses.settings.configErrors.enrollmentPeriod'
        : 'courses.settings.configErrors.invalidFormat';
    case 403:
      return 'courses.settings.configErrors.forbidden';
    case 409:
      if (detail.includes('calibration')) {
        return 'courses.settings.configErrors.calibration';
      }
      if (nameConflictOf(error) === 'COURSE_COHORT_NAME_TAKEN') {
        return errorCodeMessageKey('COURSE_COHORT_NAME_TAKEN');
      }
      return detail.includes('maxStudents')
        ? 'courses.settings.configErrors.maxStudents'
        : 'courses.settings.configErrors.archived';
    default:
      return 'courses.settings.configErrors.generic';
  }
}
