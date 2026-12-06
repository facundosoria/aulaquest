import { inject } from '@angular/core';
import { CanMatchFn, Router } from '@angular/router';

import { I18nPort } from '../i18n';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { announceGate } from './gates.guard';

/**
 * The screens of `PLATFORM_AUTH_ROUTES`: siblings of the console shell, not part of the console.
 * They fall through to their own route; the guard only decides about console destinations.
 */
const PLATFORM_AUTH_PATHS: ReadonlySet<string> = new Set([
  'login',
  'verify-code',
  'forgot-password',
  'resend-activation',
  'reset',
  'account-pending',
  'change-password',
  'accept-terms',
]);

/** PASSWORD before TERMS, as in `gatesGuard` and the backend. */
function pendingGate(tokenStore: TokenStoreService): 'change-password' | 'accept-terms' | null {
  if (tokenStore.mustChangePassword()) return 'change-password';
  return tokenStore.termsReacceptanceRequired() ? 'accept-terms' : null;
}

/**
 * The platform console does not run `gatesGuard` (it has no onboarding screen to send people to),
 * but a platform account can still owe the terms: the recovered ADMIN never accepted any version
 * (DEC-T08). Declared as CanMatchFn on the console shell on purpose: the router evaluates it during
 * recognition, before the `canMatch` capability checks of the pages below it. Those checks read
 * `/me/capabilities`, which the backend refuses while the terms are owed, and would otherwise send
 * the person to access-denied before any `canActivate` could send them to the terms.
 *
 * PASSWORD comes before TERMS, as in `gatesGuard` and the backend, and each is checked on its own: an
 * account that owes only the password change would otherwise reach the capability matchers, fail
 * closed on the refused snapshot and land on access-denied, which cannot send it back. An account
 * that owes both is sent to the password change first. Only those two gates are applied here; the
 * rest is left to the backend.
 */
export const platformGatesGuard: CanMatchFn = (_route, segments) => {
  const tokenStore = inject(TokenStoreService);
  const first = segments[0]?.path;
  if (first !== undefined && PLATFORM_AUTH_PATHS.has(first)) return true;
  const gate = pendingGate(tokenStore);
  if (gate === null) return true;
  announceGate(`/${gate}`, inject(ToastService), inject(I18nPort, { optional: true }));
  return inject(Router).createUrlTree(['/platform', gate]);
};
