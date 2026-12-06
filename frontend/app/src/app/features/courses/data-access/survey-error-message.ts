import { I18nPort } from '../../../core/i18n';
import { courseErrorMessage } from './http-error.utils';

/**
 * Turn a survey load or submission failure into a message the student can act on, through the
 * shared course parser (`courseErrorMessage`). When the contract has nothing specific (field
 * validation, a service without `code`, a network failure) the screen's own copy is used.
 */
export function surveyErrorMessage(error: unknown, i18n: I18nPort, fallbackKey: string): string {
  return courseErrorMessage(error, i18n, { fallbackKey });
}
