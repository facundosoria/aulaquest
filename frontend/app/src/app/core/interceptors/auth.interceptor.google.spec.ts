import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DefaultUrlSerializer, Router, UrlTree } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../auth/auth.service';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { ToastService } from '../services/toast.service';
import { authInterceptor } from './auth.interceptor';

const GOOGLE_TYPES = [
  ['replacement-required', 409],
  ['google-unlink-required', 409],
  ['google-already-linked', 409],
  ['google-subject-taken', 409],
  ['invalid-google-credential', 400],
  ['google-not-linked', 401],
  ['google-email-unusable', 409],
  ['google-unavailable', 503],
] as const;

describe('authInterceptor with the Google types', () => {
  let http: HttpClient;
  let controller: HttpTestingController;
  let router: {
    navigate: ReturnType<typeof vi.fn>;
    navigateByUrl: ReturnType<typeof vi.fn>;
    currentNavigation: ReturnType<typeof vi.fn>;
    parseUrl: (url: string) => UrlTree;
    createUrlTree: ReturnType<typeof vi.fn>;
    url: string;
  };
  let toast: { error: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    router = {
      navigate: vi.fn().mockResolvedValue(true),
      navigateByUrl: vi.fn().mockResolvedValue(true),
      currentNavigation: vi.fn((): null => null),
      parseUrl: (url: string): UrlTree => new DefaultUrlSerializer().parse(url),
      createUrlTree: vi.fn((commands: readonly string[]): UrlTree =>
        new DefaultUrlSerializer().parse(commands.join('/')),
      ),
      url: '/login',
    };
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: router },
        { provide: ToastService, useValue: toast },
        provideFakeI18n(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    controller.verify();
    TestBed.resetTestingModule();
  });

  function fail(slug: string, status: number): void {
    http.post('/api/users/public/auth/google', {}).subscribe({ error: () => undefined });
    controller.expectOne('/api/users/public/auth/google').flush(
      {
        type: `https://tpi.utn.frc/errors/${slug}`,
        title: slug,
        status,
        detail: 'detail',
        instance: '/x',
        requestId: 'r',
      },
      { status, statusText: slug },
    );
  }

  for (const [slug, status] of GOOGLE_TYPES) {
    it(`leaves ${slug} to the screen that asked, with no toast of its own`, () => {
      fail(slug, status);
      expect(toast.error).not.toHaveBeenCalled();
    });
  }

  it('a Google that is not linked does not send the person to /login as a lost session', () => {
    router.url = '/dashboard';
    fail('google-not-linked', 401);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('still opens the platform /account-pending for a pending account, with no toast', () => {
    // The bare /login belongs to the platform namespace, so its gate stays under /platform.
    router.url = '/login';
    fail('pending-account', 403);
    expect(router.createUrlTree).toHaveBeenCalledWith(
      ['/platform', 'account-pending'],
      expect.anything(),
    );
    expect(String(router.navigateByUrl.mock.calls[0]?.[0])).toBe('/platform/account-pending');
    expect(toast.error).not.toHaveBeenCalled();
  });
});
