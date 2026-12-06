import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it } from 'vitest';

import {
  organizationLoginTree,
  stripOrganizationRoutePrefix,
  withoutOrganizationPrefix,
} from './organization-route.util';

describe('stripOrganizationRoutePrefix', () => {
  it('removes the organization slug and URL suffix before matching a feature route', () => {
    expect(stripOrganizationRoutePrefix('/o/tup/admin/users?sort=name#top')).toBe('/admin/users');
    expect(stripOrganizationRoutePrefix('/o/tup')).toBe('/');
  });

  it('keeps platform and unscoped routes intact', () => {
    expect(stripOrganizationRoutePrefix('/platform/accounts')).toBe('/platform/accounts');
    expect(stripOrganizationRoutePrefix('/admin/users')).toBe('/admin/users');
  });
});

describe('withoutOrganizationPrefix', () => {
  it('drops the organization segment and keeps the path, the query and the fragment', () => {
    expect(withoutOrganizationPrefix('/o/tup/roadmap/play/c1/u1?unit=u2#npc')).toBe(
      '/roadmap/play/c1/u1?unit=u2#npc',
    );
    expect(withoutOrganizationPrefix('/o/tup?x=1')).toBe('?x=1');
  });

  it('leaves an unscoped URL as it is', () => {
    expect(withoutOrganizationPrefix('/roadmap/play/c1?unit=u2')).toBe('/roadmap/play/c1?unit=u2');
    expect(withoutOrganizationPrefix('/organizations/tup')).toBe('/organizations/tup');
  });
});

describe('organizationLoginTree', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));
  afterEach(() => TestBed.resetTestingModule());

  it('keeps the organization slug, query, and token fragment in the login return path', () => {
    const router = TestBed.inject(Router);
    const tree = organizationLoginTree(
      router,
      '/o/tup/activate?campaign=fall#activation-token',
      'tup',
      'session-closed',
    );

    const parsed = router.parseUrl(router.serializeUrl(tree));
    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'tup',
      'login',
    ]);
    expect(parsed.queryParams['campaign']).toBe('fall');
    expect(parsed.queryParams['reason']).toBe('session-closed');
    expect(parsed.queryParams['returnUrl']).toBe('/o/tup/activate?campaign=fall#activation-token');
    expect(parsed.fragment).toBe('activation-token');
  });

  it('routes platform sessions to platform login and keeps the full return URL', () => {
    const router = TestBed.inject(Router);
    const tree = organizationLoginTree(router, '/platform?next=users#section', null);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'platform',
      'login',
    ]);
    expect(parsed.queryParams['next']).toBe('users');
    expect(parsed.queryParams['returnUrl']).toBe('/platform?next=users#section');
    expect(parsed.fragment).toBe('section');
  });

  it('keeps the organization from the entry URL when no session slug is available', () => {
    const router = TestBed.inject(Router);
    const tree = organizationLoginTree(router, '/o/missing/reset?token=x#secret', null);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'missing',
      'login',
    ]);
    expect(parsed.queryParams['token']).toBe('x');
    expect(parsed.queryParams['returnUrl']).toBe('/o/missing/reset?token=x#secret');
    expect(parsed.fragment).toBe('secret');
  });

  it('routes an unscoped entry to platform login with its return destination', () => {
    const router = TestBed.inject(Router);
    const tree = organizationLoginTree(router, '/dashboard?tab=users#list', null);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'platform',
      'login',
    ]);
    expect(parsed.queryParams['returnUrl']).toBe('/dashboard?tab=users#list');
    expect(parsed.queryParams['tab']).toBe('users');
    expect(parsed.fragment).toBe('list');
  });

  it('uses the organization in a root login returnUrl', () => {
    const router = TestBed.inject(Router);
    const tree = organizationLoginTree(router, '/login?returnUrl=%2Fo%2Ftup%2Fdashboard', null);
    const parsed = router.parseUrl(router.serializeUrl(tree));

    expect(parsed.root.children['primary']?.segments.map(segment => segment.path)).toEqual([
      'o',
      'tup',
      'login',
    ]);
    expect(parsed.queryParams['returnUrl']).toBe('/o/tup/dashboard');
  });
});
