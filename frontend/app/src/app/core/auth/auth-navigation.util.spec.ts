import { afterEach, describe, expect, it } from 'vitest';

import {
  authScopedPath,
  defaultAuthenticatedPath,
  gateReturnUrl,
  safeAuthReturnUrl,
  sessionNamespaceFromLocation,
  signOutLoginPath,
} from './auth-navigation.util';

describe('auth navigation utilities', () => {
  it('never returns to a sign-in step after a gate redirect', () => {
    expect(gateReturnUrl('/platform/verify-code')).toBeUndefined();
    expect(gateReturnUrl('/o/tup/login?reason=session-closed')).toBeUndefined();
    expect(gateReturnUrl('/platform/accounts?page=2')).toBe('/platform/accounts?page=2');
    expect(gateReturnUrl('/o/tup/courses')).toBe('/o/tup/courses');
  });

  it('keeps auth steps inside the current organization', () => {
    const router = { url: '/o/tup/login?campaign=welcome#step' };

    expect(authScopedPath(router, 'verify-code')).toBe('/o/tup/verify-code');
    expect(defaultAuthenticatedPath(router)).toBe('/o/tup/dashboard');
    expect(safeAuthReturnUrl(router, '/o/tup/courses?tab=active#current')).toBe(
      '/o/tup/courses?tab=active#current',
    );
  });

  it('rejects a return destination that crosses an organization boundary', () => {
    const router = { url: '/o/tup/login' };

    expect(safeAuthReturnUrl(router, '/o/facultad-demo/dashboard')).toBeNull();
    expect(safeAuthReturnUrl(router, '/dashboard')).toBeNull();
  });

  it('keeps platform auth links and safe return destinations in /platform', () => {
    const router = { url: '/platform/login' };

    expect(authScopedPath(router, 'forgot-password')).toBe('/platform/forgot-password');
    expect(defaultAuthenticatedPath(router)).toBe('/platform');
    expect(safeAuthReturnUrl(router, '/platform?tab=users#list')).toBe('/platform?tab=users#list');
    expect(safeAuthReturnUrl(router, '/o/tup/dashboard')).toBeNull();
  });

  it('signs out into the login of the organization in the url', () => {
    const session = { organizationSlug: () => 'tup', organizationId: () => 'org-tup' };

    expect(signOutLoginPath({ url: '/o/uba/dashboard?x=1#a' }, session)).toBe('/o/uba/login');
  });

  it('signs out into the login of the session organization when the url has no slug', () => {
    const session = { organizationSlug: () => 'tup', organizationId: () => 'org-tup' };

    expect(signOutLoginPath({ url: '/profile' }, session)).toBe('/o/tup/login');
  });

  it('signs out of the platform into the platform login', () => {
    const platform = { organizationSlug: () => null, organizationId: () => null };

    expect(signOutLoginPath({ url: '/platform' }, platform)).toBe('/platform/login');
    expect(signOutLoginPath({ url: '/profile' }, platform)).toBe('/platform/login');
  });

  it('falls back to the root login when nothing identifies the organization', () => {
    expect(
      signOutLoginPath(
        { url: '/profile' },
        { organizationSlug: () => null, organizationId: () => undefined },
      ),
    ).toBe('/login');
  });
});

describe('sessionNamespaceFromLocation', () => {
  afterEach(() => history.replaceState({}, '', '/'));

  it('reads the platform namespace from the browser URL before the router resolves', () => {
    history.replaceState({}, '', '/platform/organizations');

    expect(sessionNamespaceFromLocation()).toBe('platform');
  });

  it('reads an organization namespace from the /o/:slug path', () => {
    history.replaceState({}, '', '/o/tup/dashboard?tab=grades#top');

    expect(sessionNamespaceFromLocation()).toBe('organization');
  });

  it('reads a root auth screen as platform and its organization return target as organization', () => {
    history.replaceState({}, '', '/login');
    expect(sessionNamespaceFromLocation()).toBe('platform');

    history.replaceState({}, '', '/login?returnUrl=%2Fo%2Ftup%2Fdashboard');
    expect(sessionNamespaceFromLocation()).toBe('organization');
  });

  it('treats the bare root as the platform entry it redirects to', () => {
    history.replaceState({}, '', '/');

    expect(sessionNamespaceFromLocation()).toBe('platform');
  });
});
