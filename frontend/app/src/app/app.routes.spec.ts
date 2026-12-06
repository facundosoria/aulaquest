import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { routes } from './app.routes';
import { provideSpanishI18n, spanishI18n } from './core/i18n/i18n-testing';
import { MainLayoutComponent } from './core/layout/main-layout/main-layout.component';
import { Role } from './core/models/auth.model';
import { TokenStoreService } from './core/services/token-store.service';

/**
 * Navigates the REAL route table, so wiring mistakes that unit-tested guards
 * cannot see show up here: an unmounted routes file, a redirect to a path that
 * does not exist, or a guard that drops a single-use token from an email link.
 * No router-outlet is rendered, so pages are resolved but never instantiated.
 */
async function navigateAs(
  authenticated: boolean,
  url: string,
  gates: { onboardingPending?: boolean; termsReacceptanceRequired?: boolean } = {},
): Promise<string> {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes),
      provideHttpClient(),
      provideHttpClientTesting(),
      // The section routes title the tab from the sidebar names, read through I18nPort.
      provideSpanishI18n(),
      {
        provide: TokenStoreService,
        useValue: {
          isAuthenticated: (): boolean => authenticated,
          roles: (): string[] => ['STUDENT'],
          isAdmin: (): boolean => false,
          hasAnyRole: (allowed: readonly Role[]): boolean => allowed.includes('STUDENT'),
          // An organization session from a token without the slug claim, so the root URLs apply.
          organizationId: (): string | null | undefined => (authenticated ? 'org-tup' : undefined),
          organizationSlug: (): string | null => null,
          accountStatus: (): string | null => (authenticated ? 'ACTIVE' : null),
          mustChangePassword: (): boolean => false,
          onboardingPending: (): boolean => gates.onboardingPending ?? false,
          termsReacceptanceRequired: (): boolean => gates.termsReacceptanceRequired ?? false,
          claims: (): Record<string, unknown> | null =>
            authenticated ? { onb: gates.onboardingPending ?? false } : null,
        },
      },
    ],
  });
  const router = TestBed.inject(Router);
  const http = TestBed.inject(HttpTestingController);
  let settled = false;
  const navigation = router.navigateByUrl(url).finally(() => (settled = true));
  // A student's course shortcuts ask for their active courses: this student has none.
  while (!settled) {
    http
      .match(req => req.url.includes('/course/course-cohorts/me'))
      .forEach(req => req.flush({ content: [] }));
    await new Promise(resolve => setTimeout(resolve));
  }
  await navigation;
  return router.url;
}

/** Whether the route the router settled on renders inside the navbar shell. */
function shellMatched(): boolean {
  let route = TestBed.inject(Router).routerState.snapshot.root;
  for (;;) {
    if (route.component === MainLayoutComponent) return true;
    const child = route.firstChild;
    if (!child) return false;
    route = child;
  }
}

const AUTH_SCREENS = ['/login', '/verify-code', '/resend-activation'];
/**
 * The root auth entry points (and the password recovery) belong to the platform namespace: with no
 * organization in the URL or in the `returnUrl`, they are moved under `/platform`.
 */
const platformPath = (url: string): string => `/platform${url}`;
/** The login an anonymous visitor is sent to, carrying where they were headed. */
const platformLogin = (returnUrl: string): string =>
  `/platform/login?returnUrl=${encodeURIComponent(returnUrl)}`;
const PUBLIC_SCREENS = ['/activate?token=abc', '/reset?token=abc', '/secondary-email?token=abc'];
const GATE_SCREENS = ['/account-pending', '/change-password', '/accept-terms'];
const GITHUB_RETURNS = [
  '/onboarding/github/callback?code=c&state=s',
  '/vinculacion/callback?code=c&state=s',
];

describe('app routes', () => {
  afterEach(() => TestBed.resetTestingModule());

  describe('anonymous visitor', () => {
    for (const url of AUTH_SCREENS) {
      it(`reaches the auth screen ${url} in the platform namespace`, async () => {
        expect(await navigateAs(false, url)).toBe(platformPath(url));
      });
    }

    it('reaches the password recovery in the platform namespace', async () => {
      expect(await navigateAs(false, '/forgot-password')).toBe('/platform/forgot-password');
    });

    for (const url of PUBLIC_SCREENS) {
      it(`reaches the public screen ${url} with its URL intact`, async () => {
        expect(await navigateAs(false, url)).toBe(url);
      });
    }

    for (const url of [...GATE_SCREENS, '/dashboard', '/attempts']) {
      it(`is sent to login from ${url}`, async () => {
        expect(await navigateAs(false, url)).toBe(platformLogin(url));
      });
    }

    it('sends the old attempt history path to its own screen', async () => {
      expect(await navigateAs(false, '/challenges/attempts')).toBe(platformLogin('/attempts'));
    });

    for (const url of ['/register', '/register/confirmation']) {
      it(`has no self-registration: ${url} is an unknown path`, async () => {
        expect(await navigateAs(false, url)).toBe(url);
      });
    }

    it('stays on the not-found page for an unknown path', async () => {
      expect(await navigateAs(false, '/does-not-exist')).toBe('/does-not-exist');
    });

    it('sees the public not-found page, outside the shell', async () => {
      await navigateAs(false, '/does-not-exist');

      expect(shellMatched()).toBe(false);
    });
  });

  describe('authenticated visitor', () => {
    for (const url of ['/', ...AUTH_SCREENS]) {
      it(`is sent to the dashboard from ${url}`, async () => {
        expect(await navigateAs(true, url)).toBe('/dashboard');
      });
    }

    it('stays on the not-found page for an unknown path', async () => {
      expect(await navigateAs(true, '/does-not-exist')).toBe('/does-not-exist');
    });

    it('keeps the shell around the not-found page', async () => {
      await navigateAs(true, '/does-not-exist');

      expect(shellMatched()).toBe(true);
    });

    for (const [url, titleKey] of [
      ['/accounting', 'accounting.page.wallet'],
      ['/accounting/movements', 'accounting.page.movements'],
      ['/accounting/inventory', 'accounting.page.inventory'],
    ]) {
      // The wallet is a global page that picks the course on its own: a student who opened no
      // course stays on it instead of being sent to their courses.
      it(`keeps a student on the global wallet page ${url} when they opened no course`, async () => {
        expect(await navigateAs(true, url)).toBe(url);
        // Titled by its section, so it is the wallet page and not the not-found page.
        expect(TestBed.inject(Title).getTitle()).toBe(spanishI18n().t(titleKey));
      });
    }

    for (const url of PUBLIC_SCREENS) {
      it(`still reaches the public screen ${url} with its URL intact`, async () => {
        expect(await navigateAs(true, url)).toBe(url);
      });
    }

    it('still reaches the password recovery, in the platform namespace', async () => {
      expect(await navigateAs(true, '/forgot-password')).toBe('/platform/forgot-password');
    });

    for (const url of GATE_SCREENS) {
      it(`reaches the gate screen ${url}`, async () => {
        expect(await navigateAs(true, url)).toBe(url);
      });
    }

    for (const url of GITHUB_RETURNS) {
      it(`returns from GitHub to ${url} during onboarding`, async () => {
        expect(await navigateAs(true, url, { onboardingPending: true })).toBe(url);
      });
    }

    it('is sent to /accept-terms when the active version blocks it', async () => {
      expect(await navigateAs(true, '/dashboard', { termsReacceptanceRequired: true })).toBe(
        '/accept-terms',
      );
    });

    it('cannot re-enter the onboarding flow once the backend closed it', async () => {
      expect(await navigateAs(true, '/onboarding/github', { onboardingPending: false })).toBe(
        '/dashboard',
      );
    });

    it('still processes the OAuth callback once onboarding is closed', async () => {
      const url = '/onboarding/github/callback?code=c&state=s';
      expect(await navigateAs(true, url, { onboardingPending: false })).toBe(url);
    });
  });
});
