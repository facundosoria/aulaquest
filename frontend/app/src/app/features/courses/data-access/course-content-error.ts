import type { I18nPort } from '../../../core/i18n';

import { courseErrorMessage } from './http-error.utils';

/** Maps a failed content request to a safe, localized message for the owning screen. */
export function contentErrorMessage(error: unknown, i18n: I18nPort): string {
  return courseErrorMessage(error, i18n, {
    fallbackKey: 'courses.sectionSettings.errors.contentGeneric',
    byStatus: {
      400: 'courses.sectionSettings.errors.contentInvalid',
      403: 'courses.sectionSettings.errors.contentForbidden',
    },
  });
}
