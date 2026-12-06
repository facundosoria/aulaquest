import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';

import { authScopedPath } from '../auth/auth-navigation.util';
import { I18nPort } from '../i18n';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';

/** The screens a gate sends people to, with the notice that explains the detour. */
const GATE_NOTICE_KEYS = {
  '/account-pending': 'auth.gates.accountPending',
  '/change-password': 'auth.gates.passwordChange',
  '/accept-terms': 'auth.gates.termsPending',
  '/onboarding': 'auth.gates.onboardingPending',
} as const;

export type GatePath = keyof typeof GATE_NOTICE_KEYS;

/**
 * Tells the person why the page they asked for gave way to a gate screen. Shared by
 * `gatesGuard` and the auth interceptor, which redirect to the same screens. Without the
 * i18n layer, or while the dictionary loads, the toast is skipped and the redirect still happens.
 * A page that fires several requests gets several gate 403s at once: the notice shows only once.
 */
export function announceGate(path: GatePath, toast: ToastService, i18n: I18nPort | null): void {
  const key = GATE_NOTICE_KEYS[path];
  if (!i18n?.has(key)) return;
  const message = i18n.t(key);
  if (!toast.toasts().some(current => current.message === message)) toast.info(message);
}

/**
 * Client-side shortcut for the backend gates (§2 of the handoff, + TERMS).
 * The token claims (est/pwd/onb/termsReacceptanceRequired) only reflect the
 * state as of the last login, so this only prevents an obviously-pointless
 * navigation — the backend is what actually enforces it on every call (the
 * interceptor redirects on a `terms-pending` 403 at any time, scenario 6).
 */
export const gatesGuard: CanActivateFn = () => {
  const tokenStore = inject(TokenStoreService);
  const router = inject(Router);
  const navigation = router.currentNavigation();
  const attemptedUrl = navigation?.finalUrl ?? navigation?.initialUrl;
  const routeRouter = {
    url: attemptedUrl ? router.serializeUrl(attemptedUrl) : router.url,
  };

  if (!tokenStore.isAuthenticated()) {
    return router.parseUrl(authScopedPath(routeRouter, 'login'));
  }
  const toast = inject(ToastService);
  const i18n = inject(I18nPort, { optional: true });
  const redirect = (path: GatePath): UrlTree => {
    announceGate(path, toast, i18n);
    return router.parseUrl(authScopedPath(routeRouter, path));
  };

  // AuthService never stores a suspended account; if one slips through, the session ends here and
  // the login explains it. A suspension is never a pending validation.
  if (tokenStore.accountStatus() === 'SUSPENDED') {
    tokenStore.clear();
    return router.parseUrl(`${authScopedPath(routeRouter, 'login')}?reason=account-suspended`);
  }
  if (tokenStore.accountStatus() !== 'ACTIVE') {
    return redirect('/account-pending');
  }
  if (tokenStore.mustChangePassword()) {
    return redirect('/change-password');
  }
  // TERMS before ONBOARDING (DEC-T01: first acceptance is always blocking,
  // with no exception) - nobody sees the welcome tour before deciding on
  // the terms, bootstrap ADMIN included. PASSWORD stays first: it is a
  // security concern, not a legal one, and the one-time bootstrap password
  // must be changed before anything else regardless of terms state.
  if (tokenStore.termsReacceptanceRequired()) {
    return redirect('/accept-terms');
  }
  if (tokenStore.onboardingPending()) {
    return redirect('/onboarding');
  }
  return true;
};
