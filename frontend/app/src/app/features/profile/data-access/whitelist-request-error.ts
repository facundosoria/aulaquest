import { I18nPort } from '../../../core/i18n';
import { ApiError } from '../../../core/models/problem-details.model';

/** Translated message for a failed whitelist request, picked by the backend's error slug. */
export function whitelistRequestErrorMessage(error: unknown, i18n: I18nPort): string {
  const slug = error instanceof ApiError ? error.slug : null;
  if (slug === 'validation') return i18n.t('profile.whitelistRequest.errors.validation');
  if (slug === 'access-denied') return i18n.t('profile.whitelistRequest.errors.accessDenied');
  if (slug === 'duplicate-email') return i18n.t('profile.whitelistRequest.errors.duplicate');
  if (slug === 'already-registered') {
    return i18n.t('profile.whitelistRequest.errors.alreadyRegistered');
  }
  if (slug === 'already-registered-other-role' && error instanceof ApiError) {
    const role = error.problem.currentRole ?? '';
    const roleName = role ? i18n.t(`navbar.roles.${role}`) : '';
    return i18n.t('profile.whitelistRequest.errors.alreadyRegisteredOtherRole', {
      role: roleName,
    });
  }
  if (slug === 'email-not-whitelisted') {
    return i18n.t('profile.whitelistRequest.errors.institutional');
  }
  return i18n.t('profile.whitelistRequest.errors.generic');
}
