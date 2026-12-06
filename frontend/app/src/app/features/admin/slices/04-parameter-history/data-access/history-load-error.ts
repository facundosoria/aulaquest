import { I18nPort } from '../../../../../core/i18n';
import { backofficeErrorStatus, backofficeErrorText } from '../../08-resilience-error-api';

/** Failures whose own text says more than "the history could not be read". */
const TOLD_BY_STATUS: ReadonlySet<number> = new Set([0, 403, 404]);

/**
 * What the admin reads when the history of a parameter cannot be read: no connection, no
 * permission or a parameter that no longer exists are told as such; any other failure says the
 * history could not be read and to retry. The server's own text is never shown: the Backoffice
 * writes it in English for its logs.
 *
 * @param error what the history request failed with
 * @param i18n the translation layer
 */
export function historyLoadErrorMessage(error: unknown, i18n: I18nPort): string {
  const status = backofficeErrorStatus(error);
  return status !== null && TOLD_BY_STATUS.has(status)
    ? backofficeErrorText(error, i18n).message
    : i18n.t('admin.backoffice.parameters.history.loadError');
}
