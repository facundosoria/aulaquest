import { Router, UrlTree } from '@angular/router';

import {
  organizationSegmentFromPath,
  organizationSlugFromUrl,
} from '../organization/organization-slug.util';
import { safeReturnUrl } from '../utils/safe-return-url';

const ROOT_PLATFORM_PATHS: ReadonlySet<string> = new Set([
  '/login',
  '/verify-code',
  '/forgot-password',
  '/resend-activation',
  '/account-pending',
  '/change-password',
  '/accept-terms',
]);

/**
 * The URL a navigation that is still in flight is heading to, or `null` when none is. While it runs
 * `router.url` is still the previous page (or '/' at boot), so a redirect that must keep the
 * requested destination reads it here instead.
 */
export function attemptedNavigationUrl(router: Pick<Router, 'currentNavigation'>): UrlTree | null {
  const navigation = router.currentNavigation();
  return navigation?.finalUrl ?? navigation?.initialUrl ?? null;
}

/** Returns the active auth namespace, including the browser path before router startup. */
export function isPlatformNamespace(router: Pick<Router, 'url'> | null): boolean {
  const url = currentUrl(router);
  const path = url.split(/[?#]/, 1)[0] ?? '';
  if (path.startsWith('/platform')) return true;

  if (!ROOT_PLATFORM_PATHS.has(path)) return false;

  const query = url.split('?', 2)[1]?.split('#', 1)[0] ?? '';
  const returnUrl = new URLSearchParams(query).get('returnUrl');
  return !organizationSlugFromUrl(returnUrl ?? '');
}

/** The cookie-backed session a tab belongs to: the platform or one organization. */
export type SessionNamespace = 'platform' | 'organization';

/**
 * The session namespace named by the real browser URL. The app boot runs before the router
 * resolves, so `router.url` is still `/`; this reads `location` instead. `/platform` and the root
 * auth screens belong to the platform (the root guard normalizes them there), the bare root
 * redirects to the platform login, and every organization path is scoped under `/o/:slug`.
 */
export function sessionNamespaceFromLocation(): SessionNamespace {
  if (typeof location === 'undefined') return 'organization';
  if (location.pathname === '/') return 'platform';
  return isPlatformNamespace(null) ? 'platform' : 'organization';
}

/** Builds an auth URL inside the active organization or platform route tree. */
export function authScopedPath(router: Pick<Router, 'url'>, path: string): string {
  const cleanPath = path.replace(/^\/+/, '');
  const scope = authScopeBase(router);
  return scope ? `${scope}/${cleanPath}` : `/${cleanPath}`;
}

/** The session claims that decide where a signed-out person lands. */
export interface SignOutSession {
  organizationId(): string | null | undefined;
  organizationSlug(): string | null;
}

/**
 * The login a person returns to after signing out. The URL namespace wins (`/o/<slug>` or
 * `/platform`); on a URL with no slug (`/profile`) the session's organization slug stands in, so an
 * organization member never lands on the platform login. Read it before the session is cleared.
 */
export function signOutLoginPath(router: Pick<Router, 'url'>, session: SignOutSession): string {
  const scope = authScopeBase(router);
  if (scope) return `${scope}/login`;
  const slug = session.organizationSlug();
  if (slug) return `/o/${encodeURIComponent(slug)}/login`;
  return session.organizationId() === null ? '/platform/login' : '/login';
}

/** Returns the appropriate landing page when an auth flow has no saved destination. */
export function defaultAuthenticatedPath(router: Pick<Router, 'url'>): string {
  if (isPlatformNamespace(router)) return '/platform';
  const scope = authScopeBase(router);
  return scope ? `${scope}/dashboard` : '/dashboard';
}

/** Public steps of the sign-in flow: they are never a place to come back to after a gate. */
const AUTH_FLOW_STEPS: ReadonlySet<string> = new Set(['login', 'verify-code']);

/**
 * The `returnUrl` a gate redirect (change password, terms, onboarding) should carry: the page the
 * person was trying to reach, or `undefined` when that page is a sign-in step such as
 * `/platform/verify-code`, which would only send them back into a finished login.
 */
export function gateReturnUrl(url: string): string | undefined {
  const path = url.split(/[?#]/, 1)[0] ?? '';
  const lastSegment = path.split('/').filter(Boolean).pop() ?? '';
  return AUTH_FLOW_STEPS.has(lastSegment) ? undefined : url;
}

/** Screens of the sign-in and account-gate flows: pages a person passes through, not a place to stay. */
const PRE_SESSION_PAGES: ReadonlySet<string> = new Set([
  'login',
  'verify-code',
  'forgot-password',
  'resend-activation',
  'activate',
  'reset',
  'secondary-email',
  'account-pending',
  'change-password',
  'accept-terms',
  'staff-invitation',
  'invitation',
]);

/**
 * Whether `url` is a sign-in or account-gate screen. A person who lands elsewhere right after
 * leaving one of them has no app screen to stay on, so a refused destination sends them home.
 */
export function isPreSessionPage(url: string): boolean {
  const path = url.split(/[?#]/, 1)[0] ?? '';
  const lastSegment = path.split('/').filter(Boolean).pop() ?? '';
  return PRE_SESSION_PAGES.has(lastSegment);
}

/** Keeps a return destination in the platform namespace after a platform sign-in. */
export function safeAuthReturnUrl(
  router: Pick<Router, 'url'>,
  candidate: string | null | undefined,
): string | null {
  const safe = safeReturnUrl(candidate ?? null);
  if (!safe) return null;
  const path = safe.split(/[?#]/, 1)[0] ?? '';
  const scope = authScopeBase(router);
  if (scope === '/platform') {
    return path === '/platform' || path.startsWith('/platform/') ? safe : null;
  }
  if (scope.startsWith('/o/')) {
    return path === scope || path.startsWith(`${scope}/`) ? safe : null;
  }
  return safe;
}

function authScopeBase(router: Pick<Router, 'url'>): string {
  const path = currentPath(router);
  if (isPlatformNamespace(router)) return '/platform';
  const segment = organizationSegmentFromPath(path);
  if (segment) return `/o/${segment}`;
  const returnUrlOrganization = organizationSlugFromUrl(currentUrl(router));
  return returnUrlOrganization ? `/o/${encodeURIComponent(returnUrlOrganization)}` : '';
}

function currentPath(router: Pick<Router, 'url'> | null): string {
  return currentUrl(router).split(/[?#]/, 1)[0] ?? '';
}

function currentUrl(router: Pick<Router, 'url'> | null): string {
  const routedUrl = router?.url ?? '';
  if (routedUrl && routedUrl !== '/') return routedUrl;
  if (typeof location === 'undefined') return routedUrl;
  return `${location.pathname}${location.search}${location.hash}`;
}
