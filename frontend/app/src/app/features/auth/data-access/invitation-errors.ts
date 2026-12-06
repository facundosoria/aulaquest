import { I18nPort } from '../../../core/i18n';
import { ApiError, hasAgreedMessage } from '../../../core/models/problem-details.model';

/**
 * User-facing message for a failed invitation request, with a per-screen fallback. The agreed
 * message comes already translated in the `ApiError` the interceptor builds; a rejected e-mail
 * domain lists the ones the backend accepts instead.
 */
export function invitationErrorMessage(error: unknown, fallback: string, i18n: I18nPort): string {
  const allowedDomains = allowedDomainsOf(error);
  if (allowedDomains.length > 0) {
    const domains = new Intl.ListFormat(i18n.locale(), {
      style: 'long',
      type: 'conjunction',
    }).format(allowedDomains);
    return i18n.t('invitation.register.emailNotWhitelisted', { domains });
  }
  return error instanceof ApiError && hasAgreedMessage(error.slug) ? error.message : fallback;
}

/** Errors that leave the invitation unusable, so its form must close. */
export function isFatalInvitationError(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    (error.slug === 'invalid-invitation' || error.slug === 'invitation-locked')
  );
}

/**
 * The e-mail domains the backend would have accepted, sent with `email-not-whitelisted`.
 * Empty when the error is another one or carries none (blank entries do not count), so the
 * caller keeps its generic text.
 */
export function allowedDomainsOf(error: unknown): string[] {
  if (!(error instanceof ApiError) || error.slug !== 'email-not-whitelisted') {
    return [];
  }
  const domains = error.problem.params?.['allowedDomains'];
  if (!Array.isArray(domains) || !domains.every(domain => typeof domain === 'string')) {
    return [];
  }
  return domains.map(domain => domain.trim()).filter(domain => domain !== '');
}
