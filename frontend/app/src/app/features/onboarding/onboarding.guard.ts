import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { authScopedPath, defaultAuthenticatedPath } from '../../core/auth/auth-navigation.util';
import { organizationPathPrefix } from '../../core/organization/organization-route.util';
import { TokenStoreService } from '../../core/services/token-store.service';

/**
 * The onboarding flow is a one-way door: once the backend cleared first_login
 * (tour done + at least one provider link), nobody comes back to these
 * screens. Claims are null until `/me` answers (the boot restore and the
 * shell's `authGuard` run before this one, so a hard reload has them by now);
 * an unknown state is allowed through and the backend stays the real gate.
 *
 * The terms come first (DEC-T01): an account that still owes them is sent to
 * `/accept-terms` instead, whoever pointed it here (a link, a refused call).
 * The password change comes before both (`gatesGuard` and the backend order PASSWORD before TERMS), and
 * that check runs before the "onboarding is done" one too, as `gatesGuard` does.
 *
 * The OAuth return (`/onboarding/github/callback`, also under `/o/<slug>`) is exempt: it is a one-shot
 * exchange, not a screen, and a completed account re-linking a provider from
 * the profile may still come back through this path.
 *
 * The last step, `/onboarding/equipo` (prepare the computer), is the other way round: it comes right
 * after the link, which is what closes the onboarding, so it opens only once the flow is done (while
 * it is pending the wizard comes first) and a finished account may still see it. It keeps the
 * password and terms checks, which come before everything.
 */
/** `/onboarding/equipo` itself, not a path that only starts with it. */
const EQUIPMENT_PATH = /^\/onboarding\/equipo(?:[/?#]|$)/;

export const onboardingGuard: CanActivateFn = (_route, state) => {
  const tokenStore = inject(TokenStoreService);
  const router = inject(Router);

  const unscopedUrl = state.url.slice(organizationPathPrefix(state.url).length);
  if (unscopedUrl.startsWith('/onboarding/github/callback')) return true;
  if (tokenStore.claims() !== null && tokenStore.mustChangePassword()) {
    return router.parseUrl(authScopedPath({ url: state.url || router.url }, '/change-password'));
  }
  if (tokenStore.claims() !== null && tokenStore.termsReacceptanceRequired()) {
    return router.parseUrl(authScopedPath({ url: state.url || router.url }, '/accept-terms'));
  }
  if (EQUIPMENT_PATH.test(unscopedUrl)) {
    return tokenStore.claims() !== null && tokenStore.onboardingPending()
      ? router.parseUrl(authScopedPath({ url: state.url || router.url }, '/onboarding'))
      : true;
  }
  if (tokenStore.claims() !== null && !tokenStore.onboardingPending()) {
    return router.parseUrl(defaultAuthenticatedPath({ url: state.url || router.url }));
  }
  return true;
};
