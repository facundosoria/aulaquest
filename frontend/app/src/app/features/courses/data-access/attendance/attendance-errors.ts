import { I18nPort } from '../../../../core/i18n';
import { courseErrorMessage } from '../http-error.utils';

/**
 * User-facing explanation of a rejected attendance request, resolved by the shared course parser
 * (`courseErrorMessage`): the backend code first, then the attendance texts for 403 and 409.
 */
export function attendanceErrorMessage(error: unknown, i18n: I18nPort): string {
  return courseErrorMessage(error, i18n, {
    fallbackKey: 'courses.attendance.errors.generic',
    byStatus: {
      403: 'courses.attendance.errors.forbidden',
      409: 'courses.attendance.errors.conflict',
    },
  });
}
