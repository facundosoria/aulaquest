import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { CanMatchFn, provideRouter, Route, Router, UrlSegment, UrlTree } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';
import { Observable, of } from 'rxjs';

import { ADMIN_ROUTES } from '../admin/admin.routes';
import { platformNavigation, navigationForRole } from '../../core/layout/navigation/navigation';
import { Capability, PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { UserCapabilitiesService } from '../../core/services/user-capabilities.service';
import { organizationAdminAccessGuard } from './organization.routes';
import { PLATFORM_ROUTES } from './platform.routes';

/** A session that holds exactly `granted` permissions and no admin role at all. */
function session(granted: readonly string[], organizationId: string | null): void {
  const permissions = signal(new Set(granted));
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: TokenStoreService,
        useValue: {
          isAuthenticated: (): boolean => true,
          organizationId: (): string | null => organizationId,
          hasAnyRole: (): boolean => false,
          isAdmin: (): boolean => false,
        },
      },
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: (): 'ready' => 'ready',
          has: (permission: string): boolean => permissions().has(permission),
          ensureLoaded: (): Observable<'ready'> => of('ready'),
        },
      },
    ],
  });
}

function adminChild(path: string): Route {
  const shell = ADMIN_ROUTES.find(route => route.path === '' && route.children);
  const child = shell?.children?.find(route => route.path === path);
  if (!child) throw new Error(`Missing admin route ${path}`);
  return child;
}

function platformChild(path: string): Route {
  const layout = PLATFORM_ROUTES.find(route => route.path === '')?.children?.find(
    route => route.path === '' && route.component,
  );
  const child = layout?.children?.find(route => route.path === path);
  if (!child) throw new Error(`Missing platform route ${path}`);
  return child;
}

/** Runs the route's canMatch guards the way the router would. */
function opens(route: Route): boolean {
  return TestBed.runInInjectionContext(() =>
    (route.canMatch ?? []).every(guard => {
      const result = (guard as CanMatchFn)(route, [], {} as never);
      if (result instanceof UrlTree) return false;
      return result === true;
    }),
  );
}

const ORGANIZATION_SCREENS = [
  { permission: 'users.users.read', capability: 'readUsers', path: 'users' },
  { permission: 'users.whitelist.read', capability: 'manageWhitelist', path: 'whitelist' },
  {
    permission: 'users.organization.read',
    capability: 'readOrganizationEmailDomains',
    path: 'organization',
  },
  { permission: 'users.pack.read', capability: 'readOrganizationPacks', path: 'permissions' },
] as const satisfies readonly { permission: string; capability: Capability; path: string }[];

describe('a loose permission opens its capability without any role', () => {
  afterEach(() => TestBed.resetTestingModule());

  for (const screen of ORGANIZATION_SCREENS) {
    it(`${screen.permission} → ${screen.capability} → /admin/${screen.path}`, () => {
      session([screen.permission], 'org-1');
      const permissions = TestBed.inject(PermissionsService);

      expect(permissions.can(screen.capability)).toBe(true);
      for (const other of ORGANIZATION_SCREENS.filter(item => item !== screen)) {
        expect(permissions.can(other.capability)).toBe(false);
      }

      // The capability is granted, but /admin itself needs the write code of the staff packs.
      const segments = [new UrlSegment('admin', {})];
      expect(permissions.can('openBackoffice')).toBe(false);
      expect(
        TestBed.runInInjectionContext(() =>
          organizationAdminAccessGuard({ path: 'admin' }, segments, {} as never),
        ),
      ).toBeInstanceOf(UrlTree);
      expect(navigationForRole('PROFESSOR', capability => permissions.can(capability))).toEqual(
        navigationForRole('PROFESSOR', () => false),
      );
      for (const other of ORGANIZATION_SCREENS.filter(item => item !== screen)) {
        expect(opens(adminChild(other.path))).toBe(false);
      }
    });
  }

  it('opens /admin to a pack holding users.users.write, whatever its role', () => {
    session(['users.users.write'], 'org-1');
    const permissions = TestBed.inject(PermissionsService);
    const segments = [new UrlSegment('admin', {})];

    expect(permissions.can('openBackoffice')).toBe(true);
    expect(
      TestBed.runInInjectionContext(() =>
        organizationAdminAccessGuard({ path: 'admin' }, segments, {} as never),
      ),
    ).toBe(true);
  });

  it('keeps /admin shut and the menu unchanged for a person without any of them', () => {
    session(['users.courses.read'], 'org-1');
    const permissions = TestBed.inject(PermissionsService);
    const segments = ['admin', 'whitelist'].map(path => new UrlSegment(path, {}));

    expect(permissions.can('openBackoffice')).toBe(false);
    expect(
      TestBed.runInInjectionContext(() =>
        organizationAdminAccessGuard({ path: 'admin' }, segments, {} as never),
      ),
    ).toBeInstanceOf(UrlTree);
    expect(navigationForRole('PROFESSOR', capability => permissions.can(capability))).toEqual(
      navigationForRole('PROFESSOR', () => false),
    );
  });
});

describe('a platform account with only platform.organization.read', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('sees the organization list and nothing else of the platform', () => {
    session(['platform.organization.read'], null);
    const permissions = TestBed.inject(PermissionsService);
    const can = (capability: Capability): boolean => permissions.can(capability);

    expect(can('readPlatformOrganizations')).toBe(true);
    expect(can('createPlatformOrganization')).toBe(false);
    expect(can('readPlatformAccounts')).toBe(false);
    expect(can('readPlatformAccess')).toBe(false);
    expect(platformNavigation(can).primary.map(item => item.path)).toEqual(['/platform']);
  });

  it('is sent to the platform access-denied page, not to organization-not-found', () => {
    session(['platform.organization.read'], null);
    const router = TestBed.inject(Router);

    for (const path of ['accounts', 'permissions', 'organizations/new']) {
      const route = platformChild(path);
      const result = TestBed.runInInjectionContext(() =>
        (route.canMatch?.[0] as CanMatchFn)(route, [], {} as never),
      );
      expect(result).toBeInstanceOf(UrlTree);
      expect(router.serializeUrl(result as UrlTree)).toBe('/platform/access-denied');
    }
    expect(opens(platformChild(''))).toBe(true);
  });

  it('gets nothing from the role fallback while its permissions are not loaded', () => {
    TestBed.configureTestingModule({
      providers: [
        {
          provide: TokenStoreService,
          useValue: {
            organizationId: (): null => null,
            hasAnyRole: (): boolean => true,
            isAdmin: (): boolean => true,
          },
        },
        {
          provide: UserCapabilitiesService,
          useValue: { state: (): 'loading' => 'loading', has: (): boolean => false },
        },
      ],
    });
    const permissions = TestBed.inject(PermissionsService);

    expect(permissions.can('readPlatformOrganizations')).toBe(false);
    expect(permissions.can('createPlatformOrganization')).toBe(false);
  });
});
