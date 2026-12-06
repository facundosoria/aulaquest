import { I18nPort } from '../../../../../core/i18n';
import { backofficeErrorStatus, backofficeErrorText } from '../../08-resilience-error-api';

/**
 * What the admin reads when a parameter request fails: the screen's own text for the statuses it
 * words itself (`fixed`, e.g. a 409 on create), the Backoffice text of the failure otherwise
 * (for example "El valor tiene que estar entre 1 y 10."). Never the server's own message: the
 * Backoffice writes it in English for its logs.
 *
 * @param error what the request failed with
 * @param i18n the translation layer
 * @param fixed i18n key per HTTP status, for the statuses this screen words itself
 */
export function parameterErrorMessage(
  error: unknown,
  i18n: I18nPort,
  fixed: Readonly<Partial<Record<number, string>>> = {},
): string {
  const status = backofficeErrorStatus(error);
  const key = status === null ? undefined : fixed[status];
  return key ? i18n.t(key) : backofficeErrorText(error, i18n).message;
}
