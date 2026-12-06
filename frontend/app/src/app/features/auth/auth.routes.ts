import { inject } from '@angular/core';
import { ResolveFn, Routes } from '@angular/router';

import { authGuard, guestGuard, rootAuthNamespaceGuard } from '../../core/auth/auth.guard';
import { I18nPort } from '../../core/i18n';
import { organizationBrandResolver } from '../../core/organization/organization-context.guard';

/** Tab title of an auth screen, read again when the language changes (`LocalizedTitleStrategy`). */
const authTitle =
  (key: string): ResolveFn<string> =>
  () =>
    inject(I18nPort).t(key);

/**
 * Routes for the Auth feature — the single place where auth screens are
 * registered. Mounted at the root, outside the navbar shell.
 *
 * Three access levels:
 * - Guest only (`guestGuard`): screens that make no sense with a session.
 * - Public, no guard: email links and password recovery. See `activate` and `reset`.
 * - Session required, gates skipped (`authGuard`, no `gatesGuard`): the
 *   screens `gatesGuard` sends people to. Gating them would loop.
 */
export const AUTH_ROUTES: Routes = [
  // ── Guest only ─────────────────────────────────────────────────
  {
    // Login steps share the stage (mascot + spinning card), which stays mounted
    // between them. A pathless parent keeps the public URLs unchanged.
    path: '',
    loadComponent: () => import('./ui/auth-stage/auth-stage').then(m => m.AuthStage),
    children: [
      {
        path: 'login',
        title: authTitle('auth.login.title'),
        canActivate: [rootAuthNamespaceGuard, guestGuard],
        loadComponent: () =>
          import('./pages/login-page/login-page.component').then(m => m.LoginPageComponent),
      },
      {
        // guestGuard only checks for a session. Being mid-login is enforced by the
        // page itself, which sends people back to /login without a pending challenge.
        path: 'verify-code',
        title: authTitle('auth.verify.title'),
        canActivate: [rootAuthNamespaceGuard, guestGuard],
        loadComponent: () =>
          import('./pages/verify-2fa-page/verify-2fa-page.component').then(
            m => m.Verify2faPageComponent,
          ),
      },
      {
        // No session guard: an unusable public reset link must still offer recovery when a
        // session is open.
        path: 'forgot-password',
        title: authTitle('auth.passwordReset.title'),
        canActivate: [rootAuthNamespaceGuard],
        loadComponent: () =>
          import('./pages/forgot-password-page/forgot-password-page.component').then(
            m => m.ForgotPasswordPageComponent,
          ),
      },
      // ── Invitation flows: public email links, deliberately NO guard ──
      {
        // `/staff-invitation#token=`. No guestGuard: a session must not drop the fragment
        // before the page reads it.
        path: 'staff-invitation',
        title: authTitle('auth.staffInvitation.title'),
        data: { authWide: true },
        loadComponent: () =>
          import('./pages/staff-invitation-page/staff-invitation.component').then(
            m => m.StaffInvitationComponent,
          ),
      },
      {
        // Invitation magic link: `{FRONT_URL}/invitation#token=...`. The token
        // travels in the FRAGMENT, so nginx, the gateway and access logs never see
        // it; the page wipes it with history.replaceState as soon as it reads it.
        // Like `activate` and `reset` it has no guard: a session in the browser
        // (own or someone else's on a shared machine) would build a redirect URL
        // without the fragment and the token would never reach the page.
        path: 'invitation',
        data: { authWide: true },
        loadComponent: () =>
          import('./pages/invitation-page/invitation-page.component').then(
            m => m.InvitationPageComponent,
          ),
      },
      {
        // Steps of the same magic link. They also have no guard, and each one
        // sends the visitor back to /invitation when the in-memory flow state is
        // empty (a reload on a step page loses the token by design).
        path: 'invitation/register',
        data: { authWide: true },
        loadComponent: () =>
          import('./pages/invitation-register-page/invitation-register-page.component').then(
            m => m.InvitationRegisterPageComponent,
          ),
      },
      {
        path: 'invitation/verify',
        data: { authWide: true },
        loadComponent: () =>
          import('./pages/invitation-verify-page/invitation-verify-page.component').then(
            m => m.InvitationVerifyPageComponent,
          ),
      },
      {
        path: 'invitation/redeem',
        data: { authWide: true },
        loadComponent: () =>
          import('./pages/invitation-redeem-page/invitation-redeem-page.component').then(
            m => m.InvitationRedeemPageComponent,
          ),
      },
    ],
  },
  {
    path: 'resend-activation',
    title: authTitle('auth.resendActivation.title'),
    canActivate: [rootAuthNamespaceGuard, guestGuard],
    loadComponent: () =>
      import('./pages/resend-activation-page/resend-activation-page.component').then(
        m => m.ResendActivationPageComponent,
      ),
  },
  // ── Public email links: deliberately NO guard ──────────────────
  // The backend emails `{FRONT_URL}/activate?token=...` and
  // `{FRONT_URL}/reset?token=...` (users-service RegistrationService and
  // PasswordService). A guard redirect builds a new URL without the query
  // string, so the token never reaches the page. With guestGuard, anyone who
  // opens the email in a browser that still holds a session (their own or
  // someone else's, on a shared machine) lands on the dashboard, and the link
  // keeps bouncing them for as long as that session lives. The pages validate
  // the token against the backend themselves, so no guard is needed.
  // These paths are an external contract: do not rename them without changing
  // the backend emails first.
  {
    path: 'activate',
    title: authTitle('auth.activate.title'),
    loadComponent: () =>
      import('./pages/activate-page/activate-page.component').then(m => m.ActivatePageComponent),
  },
  {
    path: 'reset',
    title: authTitle('auth.resetPassword.title'),
    loadComponent: () =>
      import('./pages/reset-password-page/reset-password-page.component').then(
        m => m.ResetPasswordPageComponent,
      ),
  },
  {
    path: 'secondary-email',
    title: authTitle('auth.secondaryEmailLink.title'),
    loadComponent: () =>
      import('./pages/secondary-email-page/secondary-email-page.component').then(
        m => m.SecondaryEmailPageComponent,
      ),
  },
  // ── Session required, gates skipped ────────────────────────────
  {
    path: 'account-pending',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./pages/account-pending-page/account-pending-page.component').then(
        m => m.AccountPendingPageComponent,
      ),
  },
  {
    path: 'change-password',
    title: authTitle('auth.changePassword.title'),
    canActivate: [authGuard],
    loadComponent: () =>
      import('./pages/change-password-page/change-password-page.component').then(
        m => m.ChangePasswordPageComponent,
      ),
  },
  {
    path: 'accept-terms',
    title: authTitle('auth.acceptTerms.title'),
    canActivate: [authGuard],
    loadComponent: () =>
      import('./pages/accept-terms-page/accept-terms-page.component').then(
        m => m.AcceptTermsPageComponent,
      ),
  },
];

/** Login and recovery routes for platform accounts without an organization. */
export const PLATFORM_AUTH_ROUTES: Routes = [
  {
    path: 'login',
    title: authTitle('auth.login.title'),
    resolve: { organization: organizationBrandResolver },
    loadComponent: () => import('./ui/auth-stage/auth-stage').then(m => m.AuthStage),
    children: [
      {
        path: '',
        pathMatch: 'full',
        canActivate: [guestGuard],
        loadComponent: () =>
          import('./pages/login-page/login-page.component').then(m => m.LoginPageComponent),
      },
    ],
  },
  {
    path: 'verify-code',
    title: authTitle('auth.verify.title'),
    resolve: { organization: organizationBrandResolver },
    loadComponent: () => import('./ui/auth-stage/auth-stage').then(m => m.AuthStage),
    children: [
      {
        path: '',
        pathMatch: 'full',
        canActivate: [guestGuard],
        loadComponent: () =>
          import('./pages/verify-2fa-page/verify-2fa-page.component').then(
            m => m.Verify2faPageComponent,
          ),
      },
    ],
  },
  {
    // Like the organization route: recovery stays reachable with an open session.
    path: 'forgot-password',
    title: authTitle('auth.passwordReset.title'),
    resolve: { organization: organizationBrandResolver },
    loadComponent: () => import('./ui/auth-stage/auth-stage').then(m => m.AuthStage),
    children: [
      {
        path: '',
        pathMatch: 'full',
        loadComponent: () =>
          import('./pages/forgot-password-page/forgot-password-page.component').then(
            m => m.ForgotPasswordPageComponent,
          ),
      },
    ],
  },
  {
    // `/platform/staff-invitation#token=`: the mail that invites a platform account. No guard, like
    // the organization one: a session would build a redirect URL without the fragment.
    path: 'staff-invitation',
    title: authTitle('auth.staffInvitation.title'),
    resolve: { organization: organizationBrandResolver },
    loadComponent: () => import('./ui/auth-stage/auth-stage').then(m => m.AuthStage),
    children: [
      {
        path: '',
        pathMatch: 'full',
        data: { authWide: true },
        loadComponent: () =>
          import('./pages/staff-invitation-page/staff-invitation.component').then(
            m => m.StaffInvitationComponent,
          ),
      },
    ],
  },
  {
    path: 'resend-activation',
    title: authTitle('auth.resendActivation.title'),
    canActivate: [guestGuard],
    loadComponent: () =>
      import('./pages/resend-activation-page/resend-activation-page.component').then(
        m => m.ResendActivationPageComponent,
      ),
  },
  {
    path: 'reset',
    title: authTitle('auth.resetPassword.title'),
    loadComponent: () =>
      import('./pages/reset-password-page/reset-password-page.component').then(
        m => m.ResetPasswordPageComponent,
      ),
  },
  {
    path: 'account-pending',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./pages/account-pending-page/account-pending-page.component').then(
        m => m.AccountPendingPageComponent,
      ),
  },
  {
    path: 'change-password',
    title: authTitle('auth.changePassword.title'),
    canActivate: [authGuard],
    loadComponent: () =>
      import('./pages/change-password-page/change-password-page.component').then(
        m => m.ChangePasswordPageComponent,
      ),
  },
  {
    path: 'accept-terms',
    title: authTitle('auth.acceptTerms.title'),
    canActivate: [authGuard],
    loadComponent: () =>
      import('./pages/accept-terms-page/accept-terms-page.component').then(
        m => m.AcceptTermsPageComponent,
      ),
  },
];
