import { describe, expect, it } from 'vitest';

import {
  isPlatformRoute,
  organizationPathPrefix,
  scopeOrganizationPath,
} from './organization-route.util';

describe('organizationPathPrefix', () => {
  it('returns the organization prefix and drops URL suffixes', () => {
    expect(organizationPathPrefix('/o/utn/admin/users?sort=name#top')).toBe('/o/utn');
  });

  it('returns an empty prefix for root and platform URLs', () => {
    expect(organizationPathPrefix('/dashboard')).toBe('');
    expect(organizationPathPrefix('/platform/accounts')).toBe('');
  });
});

describe('isPlatformRoute', () => {
  it('matches the platform root and its descendants', () => {
    expect(isPlatformRoute('/platform')).toBe(true);
    expect(isPlatformRoute('/platform/accounts?search=ana')).toBe(true);
  });

  it('does not match similarly named root or organization paths', () => {
    expect(isPlatformRoute('/platforms')).toBe(false);
    expect(isPlatformRoute('/o/utn/platform')).toBe(false);
  });
});

describe('scopeOrganizationPath', () => {
  it('adds the slug to a feature route and leaves unscoped paths alone', () => {
    expect(scopeOrganizationPath('/o/utn', '/admin')).toBe('/o/utn/admin');
    expect(scopeOrganizationPath('', '/admin')).toBe('/admin');
  });

  it('does not duplicate an organization prefix', () => {
    expect(scopeOrganizationPath('/o/utn', '/o/utn/admin')).toBe('/o/utn/admin');
  });
});
