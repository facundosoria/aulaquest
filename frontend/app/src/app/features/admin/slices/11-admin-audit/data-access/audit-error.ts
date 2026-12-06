import { I18nPort } from '../../../../../core/i18n';
import { backofficeErrorStatus } from '../../08-resilience-error-api';

/** What the audit screen shows for a failed query. */
export interface AuditErrorView {
  /** What happened and what to do, in the language of the ADMIN. */
  message: string;
  /** Whether retrying the same query can succeed. */
  retryable: boolean;
}

/**
 * Maps a failed `GET /backoffice/audit` to a message for the ADMIN.
 *
 * The Backoffice answers 400 for an invalid filter, 401 without a valid session and 403 without
 * the ADMIN role, and 404 when the request carries no organization. It serves the history itself, so a 502 or 503 comes from the Gateway when the
 * Backoffice cannot answer. A 401 is not redirected here: the session flow of the app owns that.
 *
 * Only the status is read. The text of the answer is never shown: the Backoffice writes it in
 * English for its logs, and it may name internal fields or services.
 */
export function describeAuditError(error: unknown, i18n: I18nPort): AuditErrorView {
  return describeByStatus(error, i18n, 'admin.backoffice.audit.errors');
}

/**
 * Maps a failed `GET /api/users/admin/audit` to a message for the ADMIN. The statuses and the
 * rules are the ones of {@link describeAuditError}; the wording is the users service's, because
 * this tab is not served by the Backoffice and its 403 is about another permission.
 */
export function describeUsersAuditError(error: unknown, i18n: I18nPort): AuditErrorView {
  return describeByStatus(error, i18n, 'admin.backoffice.audit.users.errors');
}

/**
 * Reads the status of the failure and words it with the texts under `prefix`.
 *
 * @param error the failure
 * @param i18n translations
 * @param prefix i18n key that holds the eight texts (`invalidFilter`... `generic`)
 */
function describeByStatus(error: unknown, i18n: I18nPort, prefix: string): AuditErrorView {
  const t = (key: string): string => i18n.t(`${prefix}.${key}`);
  switch (backofficeErrorStatus(error)) {
    case 400:
      return {
        message: t('invalidFilter'),
        retryable: false,
      };
    case 401:
      return {
        message: t('invalidSession'),
        retryable: false,
      };
    case 403:
      return {
        message: t('forbidden'),
        retryable: false,
      };
    case 404:
      return {
        message: t('notFound'),
        retryable: false,
      };
    case 0:
      return {
        message: t('network'),
        retryable: true,
      };
    case 503:
      return {
        message: t('unavailable'),
        retryable: true,
      };
    case 502:
      return {
        message: t('timeout'),
        retryable: true,
      };
    default:
      return {
        message: t('generic'),
        retryable: true,
      };
  }
}
