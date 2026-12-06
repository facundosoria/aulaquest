import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  Navigation,
  PartialMatchRouteSnapshot,
  Router,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { EMPTY, Observable, firstValueFrom, of } from 'rxjs';
import { vi } from 'vitest';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { Role } from '../models/auth.model';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../services/user-capabilities.service';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import { authGuard, guestGuard } from '../auth/auth.guard';
import { SessionNoticeService } from '../auth/session-notice.service';
import { gatesGuard } from './gates.guard';
import { permissionGuard } from './permission.guard';
import { safeReturnUrl } from '../utils/safe-return-url';

type AccountStatus = 'PENDING' | 'ACTIVE' | 'SUSPENDED';

interface GatesState {
  accountStatus?: AccountStatus | null;
  mustChangePassword?: boolean;
  onboardingPending?: boolean;
  termsReacceptanceRequired?: boolean;
}

/** Only the slice of TokenStoreService the guards and PermissionsService read. */
function stubStore(
  authenticated: boolean,
  roles: Role[] = [],
  gates: GatesState = {},
): Pick<
  TokenStoreService,
  | 'isAuthenticated'
  | 'roles'
  | 'isAdmin'
  | 'organizationId'
  | 'organizationSlug'
  | 'hasAnyRole'
  | 'accountStatus'
  | 'mustChangePassword'
  | 'onboardingPending'
  | 'termsReacceptanceRequired'
  | 'clear'
> {
  const authenticatedSignal = signal(authenticated);
  const rolesSignal = signal(roles);
  return {
    isAuthenticated: authenticatedSignal.asReadonly(),
    roles: rolesSignal.asReadonly(),
    isAdmin: signal(roles.includes('ADMIN')).asReadonly(),
    organizationId: signal<string | null>('org-1').asReadonly(),
    organizationSlug: signal<string | null>(null).asReadonly(),
    hasAnyRole: (allowed: Role[]) => roles.some(role => allowed.includes(role)),
    accountStatus: signal(gates.accountStatus ?? 'ACTIVE').asReadonly(),
    mustChangePassword: signal(gates.mustChangePassword ?? false).asReadonly(),
    onboardingPending: signal(gates.onboardingPending ?? false).asReadonly(),
    termsReacceptanceRequired: signal(gates.termsReacceptanceRequired ?? false).asReadonly(),
    clear: vi.fn(),
  };
}

/** A route with no ancestors, so no `:slug` param is on the way to the guarded page. */
function routeStub(): never {
  return { pathFromRoot: [] } as never;
}

function setup(authenticated: boolean, roles: Role[] = [], gates: GatesState = {}): Router {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: (): CapabilityLoadState => 'error',
          ensureLoaded: (): Observable<CapabilityLoadState> => of('error'),
          has: (_permission: string): boolean => false,
        },
      },
      { provide: TokenStoreService, useValue: stubStore(authenticated, roles, gates) },
    ],
  });
  return TestBed.inject(Router);
}

/** Guards return boolean | UrlTree; the assertions below need the UrlTree branch. */
function asUrlTree(result: unknown): UrlTree {
  expect(result).toBeInstanceOf(UrlTree);
  return result as UrlTree;
}

describe('safeReturnUrl', () => {
  it('keeps a same-origin relative path', () => {
    expect(safeReturnUrl('/perfil')).toBe('/perfil');
    expect(safeReturnUrl('/admin/users?page=2')).toBe('/admin/users?page=2');
  });

  it('rejects an absolute URL, so it cannot become an open redirect', () => {
    expect(safeReturnUrl('https://evil.example/login')).toBeNull();
  });

  it('rejects a protocol-relative path', () => {
    expect(safeReturnUrl('//evil.example')).toBeNull();
  });

  it('rejects a backslash, which parsers disagree about', () => {
    expect(safeReturnUrl('/\\evil.example')).toBeNull();
    expect(safeReturnUrl('/perfil\\@evil.example')).toBeNull();
  });

  it('rejects an absent value', () => {
    expect(safeReturnUrl(null)).toBeNull();
    expect(safeReturnUrl('')).toBeNull();
  });
});

describe('authGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lets an authenticated visitor through', () => {
    setup(true);
    const result = TestBed.runInInjectionContext(() =>
      authGuard(routeStub(), { url: '/perfil' } as never),
    );
    expect(result).toBe(true);
  });

  it('sends an anonymous visitor on a link naming no organization to the platform login, never to a default one', () => {
    setup(false);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => authGuard(routeStub(), { url: '/perfil' } as never)),
    );
    expect(tree.toString().startsWith('/platform/login')).toBe(true);
    expect(tree.toString()).not.toContain('/o/');
  });

  it('keeps an anonymous visitor of a platform page on the platform login', () => {
    setup(false);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() =>
        authGuard(routeStub(), { url: '/platform/organizations' } as never),
      ),
    );
    expect(tree.toString().startsWith('/platform/login')).toBe(true);
  });

  it('sends an anonymous visitor to /login carrying where they were headed', () => {
    setup(false);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => authGuard(routeStub(), { url: '/perfil' } as never)),
    );
    expect(tree.toString()).toContain('/login');
    expect(tree.queryParams['returnUrl']).toBe('/perfil');
    expect(tree.queryParams['reason']).toBeUndefined();
  });

  it('sends an anonymous visitor of an organization page to a login with no banner', () => {
    setup(false);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() =>
        authGuard(routeStub(), { url: '/o/tup/dashboard' } as never),
      ),
    );
    expect(tree.toString().startsWith('/o/tup/login')).toBe(true);
    expect(tree.queryParams['reason']).toBeUndefined();
  });

  it('gives the login the reason a session was lost at boot', () => {
    setup(false);
    TestBed.inject(SessionNoticeService).lossReason.set('session-expired');
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => authGuard(routeStub(), { url: '/perfil' } as never)),
    );
    expect(tree.queryParams['reason']).toBe('session-expired');
  });
});

describe('guestGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('lets an anonymous visitor reach the auth screens', () => {
    setup(false);
    expect(TestBed.runInInjectionContext(() => guestGuard(routeStub(), {} as never))).toBe(true);
  });

  it('bounces an authenticated visitor to /dashboard', () => {
    setup(true);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => guestGuard(routeStub(), {} as never)),
    );
    expect(tree.toString()).toBe('/dashboard');
  });

  it('tells an authenticated visitor why they were sent away when they navigated in the app', () => {
    TestBed.configureTestingModule({
      providers: [provideFakeI18n({ 'auth.session.alreadySignedIn': 'already signed in' })],
    });
    const router = setup(true);
    vi.spyOn(router, 'currentNavigation').mockReturnValue({ previousNavigation: {} } as never);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    TestBed.runInInjectionContext(() => guestGuard(routeStub(), {} as never));
    expect(info).toHaveBeenCalledWith('already signed in');
  });

  it('shows no toast instead of a raw key while the dictionary is still loading', () => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    const router = setup(true);
    vi.spyOn(router, 'currentNavigation').mockReturnValue({ previousNavigation: {} } as never);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    TestBed.runInInjectionContext(() => guestGuard(routeStub(), {} as never));
    expect(info).not.toHaveBeenCalled();
  });

  it('stays quiet on a first load, such as the root redirect', () => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    setup(true);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    TestBed.runInInjectionContext(() => guestGuard(routeStub(), {} as never));
    expect(info).not.toHaveBeenCalled();
  });
});

describe('gatesGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('sends an anonymous visitor to /login', () => {
    setup(false);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/login');
  });

  it('sends a non-ACTIVE account to /account-pending', () => {
    setup(true, ['STUDENT'], { accountStatus: 'PENDING' });
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/account-pending');
  });

  it('ends a suspended session and sends it to the login, never to /account-pending', () => {
    setup(true, ['STUDENT'], { accountStatus: 'SUSPENDED' });
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/login?reason=account-suspended');
    expect(TestBed.inject(TokenStoreService).clear).toHaveBeenCalledTimes(1);
  });

  it('sends a forced password change to /change-password', () => {
    setup(true, ['STUDENT'], { mustChangePassword: true });
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/change-password');
  });

  it('keeps a gate redirect inside the organization from the first navigation', () => {
    const router = setup(true, ['STUDENT'], { mustChangePassword: true });
    const target = router.parseUrl('/o/tup/courses?page=2');
    vi.spyOn(router, 'currentNavigation').mockReturnValue({ initialUrl: target } as Navigation);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );

    expect(tree.toString()).toBe('/o/tup/change-password');
  });

  it('sends pending onboarding to /onboarding', () => {
    setup(true, ['STUDENT'], { onboardingPending: true });
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/onboarding');
  });

  it('sends a pending terms reacceptance to /accept-terms', () => {
    setup(true, ['STUDENT'], { termsReacceptanceRequired: true });
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/accept-terms');
  });

  it('sends terms AND onboarding pending at once to /accept-terms, not /onboarding', () => {
    // DEC-T01: first acceptance is always blocking, no exception - nobody
    // sees the welcome tour before deciding on the terms, bootstrap ADMIN
    // included (both pending at once is exactly that account's birth state).
    setup(true, ['STUDENT'], { onboardingPending: true, termsReacceptanceRequired: true });
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/accept-terms');
  });

  it('keeps /desktop-setup closed while onboarding is pending, and opens it once it is done', () => {
    setup(true, ['STUDENT'], { onboardingPending: true });
    const closed = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(closed.toString()).toBe('/onboarding');

    TestBed.resetTestingModule();
    setup(true, ['STUDENT'], { onboardingPending: false });
    expect(TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never))).toBe(true);
  });

  it('lets an ACTIVE, gate-clear visitor through', () => {
    setup(true, ['STUDENT']);
    expect(TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never))).toBe(true);
  });

  const gateNotices: [GatesState, string][] = [
    [{ accountStatus: 'PENDING' }, 'auth.gates.accountPending'],
    [{ mustChangePassword: true }, 'auth.gates.passwordChange'],
    [{ termsReacceptanceRequired: true }, 'auth.gates.termsPending'],
    [{ onboardingPending: true }, 'auth.gates.onboardingPending'],
  ];

  for (const [gates, key] of gateNotices) {
    it(`explains the redirect with ${key}`, () => {
      TestBed.configureTestingModule({ providers: [provideFakeI18n({ [key]: `notice ${key}` })] });
      setup(true, ['STUDENT'], gates);
      const info = vi.spyOn(TestBed.inject(ToastService), 'info');
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never));
      expect(info.mock.calls).toEqual([[`notice ${key}`]]);
    });
  }

  it('still redirects, without a toast, while the dictionary is not loaded', () => {
    TestBed.configureTestingModule({ providers: [provideFakeI18n()] });
    setup(true, ['STUDENT'], { mustChangePassword: true });
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never)),
    );
    expect(tree.toString()).toBe('/change-password');
    expect(info).not.toHaveBeenCalled();
  });

  it('does not toast a gate-clear visitor', () => {
    TestBed.configureTestingModule({
      providers: [provideFakeI18n({ 'auth.gates.termsPending': 'notice' })],
    });
    setup(true, ['STUDENT']);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');
    TestBed.runInInjectionContext(() => gatesGuard({} as never, {} as never));
    expect(info).not.toHaveBeenCalled();
  });
});

describe('permissionGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('matches the route when the visitor holds the capability', () => {
    setup(true, ['GESTOR']);
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard('manageUsers')({}, [], {} as PartialMatchRouteSnapshot),
    );
    expect(result).toBe(true);
  });

  it('redirects to /dashboard when the visitor lacks it', () => {
    setup(true, ['STUDENT']);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() =>
        permissionGuard('manageUsers')({}, [], {} as PartialMatchRouteSnapshot),
      ),
    );
    expect(tree.toString()).toBe('/dashboard');
  });

  /** The nav used to offer global config to a GESTOR while the route refused it. */
  it('keeps a GESTOR out of the ADMIN-only global config', () => {
    setup(true, ['GESTOR']);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() =>
        permissionGuard('editGlobalConfig')({}, [], {} as PartialMatchRouteSnapshot),
      ),
    );
    expect(tree.toString()).toBe('/dashboard');
  });

  it('keeps a GESTOR out of user creation (createUsers)', () => {
    setup(true, ['GESTOR']);
    const tree = asUrlTree(
      TestBed.runInInjectionContext(() =>
        permissionGuard('createUsers')({}, [], {} as PartialMatchRouteSnapshot),
      ),
    );
    expect(tree.toString()).toBe('/dashboard');
  });

  it('redirects instead of throwing when the capability load ends without a value', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: UserCapabilitiesService,
          useValue: {
            state: (): CapabilityLoadState => 'loading',
            ensureLoaded: (): Observable<CapabilityLoadState> => EMPTY,
            has: (_permission: string): boolean => false,
          },
        },
        { provide: TokenStoreService, useValue: stubStore(true, ['PROFESSOR']) },
      ],
    });
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard('readOrganizationPacks')({}, [], {} as PartialMatchRouteSnapshot),
    );

    const tree = asUrlTree(await firstValueFrom(result as Observable<unknown>));
    expect(tree.toString()).toBe('/dashboard');
  });

  it('lets an ADMIN into user creation (createUsers)', () => {
    setup(true, ['ADMIN']);
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard('createUsers')({}, [], {} as PartialMatchRouteSnapshot),
    );
    expect(result).toBe(true);
  });

  it('lets the parent authGuard answer when the session ends while the snapshot loads', async () => {
    const authenticated = signal(true);
    const store = { ...stubStore(true, ['ADMIN']), isAuthenticated: authenticated.asReadonly() };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: UserCapabilitiesService,
          useValue: {
            state: (): CapabilityLoadState => 'loading',
            ensureLoaded: (): Observable<CapabilityLoadState> => of('error'),
            has: (_permission: string): boolean => false,
          },
        },
        { provide: TokenStoreService, useValue: store },
      ],
    });

    const result = TestBed.runInInjectionContext(() =>
      permissionGuard('manageUsers')({}, [], {} as PartialMatchRouteSnapshot),
    );
    // A 401 on GET /me/capabilities makes the interceptor clear the session while the guard waits.
    authenticated.set(false);

    expect(await firstValueFrom(result as Observable<unknown>)).toBe(true);
  });
});

@Component({ standalone: true, template: '' })
class Blank {}

/**
 * The guards above are exercised as plain functions, which cannot see WHEN the
 * router runs them. That matters here: canMatch is evaluated during
 * recognition and canActivate during activation, so a child's canMatch runs
 * BEFORE its parent's canActivate. If the role guard rejects an anonymous
 * visitor, the router abandons the requested navigation and starts a new one,
 * and authGuard — which builds the returnUrl — only ever sees the fallback.
 * These tests navigate for real so that ordering is pinned.
 */
describe('returnUrl through a real navigation', () => {
  afterEach(() => TestBed.resetTestingModule());

  function routerWithShell(): Router {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          // A visitor with no organization in the URL or the session signs in at the platform login.
          { path: 'platform/login', component: Blank },
          {
            path: '',
            canActivate: [authGuard],
            children: [
              { path: 'dashboard', component: Blank },
              { path: 'perfil', component: Blank },
              {
                path: 'admin/users',
                canMatch: [permissionGuard('manageUsers')],
                component: Blank,
              },
            ],
          },
        ]),
        { provide: TokenStoreService, useValue: stubStore(false) },
      ],
    });
    return TestBed.inject(Router);
  }

  it('keeps the destination of a plain guarded route', async () => {
    const router = routerWithShell();
    await router.navigateByUrl('/perfil');
    expect(router.url).toBe('/platform/login?returnUrl=%2Fperfil');
  });

  it('keeps the destination of a ROLE-guarded route for an anonymous visitor', async () => {
    const router = routerWithShell();
    await router.navigateByUrl('/admin/users');
    expect(router.url).toBe('/platform/login?returnUrl=%2Fadmin%2Fusers');
  });
});
