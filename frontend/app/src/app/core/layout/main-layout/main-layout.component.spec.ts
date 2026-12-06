import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NavigationEnd, provideRouter, Router } from '@angular/router';
import { filter, firstValueFrom, Observable, of, take } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { NOTIFICATION_EVENT_SOURCE_FACTORY } from '../../../features/notifications/data-access/services/notifications.service';
import { AuthService } from '../../auth/auth.service';
import { provideSystemSettingsTesting } from '../../config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { Role } from '../../models/auth.model';
import { PermissionsService } from '../../services/permissions.service';
import { TokenStoreService } from '../../services/token-store.service';
import { NAVIGATION_BY_ROLE } from '../navigation/navigation';
import { TermsNoticeSyncService } from '../../../features/auth/data-access/terms-notice-sync.service';
import { CohortContextFacade } from '../../../features/courses/data-access/cohort-context.facade';
import { NotificationsService } from '../../../features/notifications/data-access/services/notifications.service';
import { MainLayoutComponent } from './main-layout.component';

@Component({ standalone: true, template: '<p>page</p>' })
class PageStub {}

describe('MainLayoutComponent', () => {
  let fixture: ComponentFixture<MainLayoutComponent>;
  let host: HTMLElement;
  let router: Router;
  let logout: ReturnType<typeof vi.fn>;
  let refreshAvatarUrl: ReturnType<typeof vi.fn>;
  let termsCheck: ReturnType<typeof vi.fn>;
  let streamSource: {
    onopen: (() => void) | null;
    addEventListener: () => void;
    close: () => void;
  };

  const main = (): HTMLElement => host.querySelector('main#main')!;

  function create(
    role: Role = 'STUDENT',
    avatarUrl: string | null = null,
    terms: { termsNoticePending?: boolean } = {},
    organizationId: string | null = 'org-tup',
    organizationSlug: string | null = null,
  ): void {
    refreshAvatarUrl = vi.fn();
    termsCheck = vi.fn();
    streamSource = {
      onopen: null,
      addEventListener: (): void => undefined,
      close: (): void => undefined,
    };
    logout = vi.fn((): Observable<void> => of(undefined));
    TestBed.configureTestingModule({
      imports: [MainLayoutComponent],
      providers: [
        provideRouter([
          { path: 'one', component: PageStub },
          { path: 'two', component: PageStub },
          { path: 'dashboard', component: PageStub },
          { path: 'platform', component: PageStub },
          { path: 'login', component: PageStub },
          { path: 'courses/:cohortId/market', component: PageStub },
          { path: 'o/:slug/courses/:cohortId/market', component: PageStub },
          { path: 'accounting/movements', component: PageStub },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        {
          // The bell in the top bar opens an SSE stream on creation; jsdom has no EventSource.
          provide: NOTIFICATION_EVENT_SOURCE_FACTORY,
          useValue: (): EventSource => streamSource as unknown as EventSource,
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({ firstName: 'Ana', lastName: 'Perez', role, avatarUrl }),
            logout,
            refreshAvatarUrl,
          },
        },
        {
          provide: TokenStoreService,
          useValue: {
            roles: signal<Role[]>([role]),
            userId: signal('user-1'),
            organizationId: signal<string | null>(organizationId),
            organizationSlug: signal<string | null>(organizationSlug),
            // The chat polling opens only with a session and no pending gate.
            isAuthenticated: signal(true),
            mustChangePassword: signal(false),
            onboardingPending: signal(false),
            termsReacceptanceRequired: signal(false),
            hasAnyRole: (allowed: Role[]): boolean => allowed.includes(role),
            isAdmin: (): boolean => role === 'ADMIN',
            // The shell reads this for the account dots; no pending notice by default.
            termsNoticePending: (): boolean => terms.termsNoticePending ?? false,
          },
        },
        ...(organizationId === null
          ? [{ provide: PermissionsService, useValue: { can: (): boolean => true } }]
          : []),
        {
          provide: TermsNoticeSyncService,
          useValue: { serverChanges: signal(0), check: termsCheck },
        },
        // No course on screen: the rail links through the last-course shortcuts.
        { provide: CohortContextFacade, useValue: { cohort: signal(null) } },
      ],
    });
    router = TestBed.inject(Router);
    fixture = TestBed.createComponent(MainLayoutComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
  });

  it('offers a skip link that moves the focus to the main content', () => {
    create();
    const link = host.querySelector<HTMLAnchorElement>('a.skip-link');

    expect(link?.getAttribute('href')).toBe('#main');
    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    link?.dispatchEvent(click);

    expect(click.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(main());
  });

  it('describes the panel separator with its keyboard help instead of a native title', () => {
    create();
    const separator = host.querySelector<HTMLElement>('[role="separator"]');
    const helpId = separator?.getAttribute('aria-describedby') ?? '';

    expect(separator?.hasAttribute('title')).toBe(false);
    expect(host.querySelector(`#${helpId}`)?.textContent).toContain('flechas izquierda y derecha');
  });

  it.each(['/courses/c1/market', '/o/tup/courses/c1/market'])(
    'lets the course market at %s scroll instead of locking the shell',
    async url => {
      vi.stubGlobal('matchMedia', () => Object.assign(new EventTarget(), { matches: true }));
      create();
      const shell = (): Element => host.querySelector('.shell')!;

      await router.navigateByUrl('/one');
      fixture.detectChanges();
      expect(shell().classList).toContain('market-fixed-viewport');

      await router.navigateByUrl(url);
      fixture.detectChanges();
      expect(shell().classList).not.toContain('market-fixed-viewport');

      vi.unstubAllGlobals();
    },
  );

  it('drops "Volver al inicio" when the market was opened from the roadmap', async () => {
    create();
    const backHome = (): boolean => host.querySelector('app-back-link') !== null;

    await router.navigateByUrl('/courses/c1/market');
    fixture.detectChanges();
    expect(backHome()).toBe(true);

    const world = encodeURIComponent('/roadmap/play/c1');
    await router.navigateByUrl(`/courses/c1/market?returnTo=${world}`);
    fixture.detectChanges();
    expect(backHome()).toBe(false);
  });

  it('makes the main content programmatically focusable only', () => {
    create();

    expect(main().getAttribute('tabindex')).toBe('-1');
  });

  it('leaves the focus alone on the first navigation and moves it on the next ones', async () => {
    create();

    await router.navigateByUrl('/one');
    fixture.detectChanges();
    expect(document.activeElement).not.toBe(main());

    await router.navigateByUrl('/two');
    fixture.detectChanges();
    expect(document.activeElement).toBe(main());
  });

  it('leaves the focus in the field when the navigation only changes the query', async () => {
    create();
    await router.navigateByUrl('/one');
    fixture.detectChanges();

    // The user is typing in the search of the screen: the query it writes goes to the URL.
    const field = document.createElement('input');
    document.body.appendChild(field);
    field.focus();
    expect(document.activeElement).toBe(field);

    await router.navigateByUrl('/one?q=search');
    fixture.detectChanges();

    expect(document.activeElement).toBe(field);
    field.remove();
  });

  describe('shell scroll', () => {
    const scroller = (): HTMLElement =>
      host.querySelector<HTMLElement>('.shell-body')!.parentElement!;

    it('sends the scroller back to the top when the path changes', async () => {
      create();
      await router.navigateByUrl('/one');
      fixture.detectChanges();
      scroller().scrollTop = 500;
      expect(scroller().scrollTop).toBe(500);

      await router.navigateByUrl('/two');
      fixture.detectChanges();

      expect(scroller().scrollTop).toBe(0);
    });

    it('keeps the scroll when the navigation only changes the query or the fragment', async () => {
      create();
      await router.navigateByUrl('/one');
      fixture.detectChanges();
      scroller().scrollTop = 500;

      await router.navigateByUrl('/one?q=search');
      await router.navigateByUrl('/one?q=search#part');
      fixture.detectChanges();

      expect(scroller().scrollTop).toBe(500);
    });

    it('does not touch the scroll on the first navigation', async () => {
      create();
      scroller().scrollTop = 500;

      await router.navigateByUrl('/one');
      fixture.detectChanges();

      expect(scroller().scrollTop).toBe(500);
    });
  });

  it('builds the navigation of the primary role of the user', () => {
    create('PROFESSOR');

    const links = Array.from(host.querySelectorAll('app-bottom-nav a.item')).map(link =>
      link.getAttribute('href'),
    );
    // The professor's two items fit in the phone bar, so there is no "More" button.
    expect(links).toEqual(NAVIGATION_BY_ROLE.PROFESSOR.primary.map(item => item.path));
    expect(host.querySelector('app-bottom-nav button.item')).toBeNull();
  });

  it('gives a GESTOR only the home, the users and the courses', () => {
    create('GESTOR');

    const links = Array.from(host.querySelectorAll('app-bottom-nav a.item')).map(link =>
      link.getAttribute('href'),
    );
    expect(links).toEqual(['/admin', '/admin/users', '/courses']);
  });

  const railLinks = (group: 'primary' | 'secondary' = 'primary'): (string | null)[] =>
    Array.from(host.querySelectorAll(`generic-app-shell .shell-${group} a.shell-item`)).map(link =>
      link.getAttribute('href'),
    );

  it('gives an ADMIN the overview and every Backoffice group', () => {
    create('ADMIN');

    // The rail lists every destination; the phone bar keeps five tabs and moves the rest to "More".
    expect(railLinks()).toEqual(NAVIGATION_BY_ROLE.ADMIN.primary.map(item => item.path));
  });

  it('keeps the rail for every role, the student included, in the order of the menu', () => {
    create('STUDENT');

    expect(railLinks()).toEqual(NAVIGATION_BY_ROLE.STUDENT.primary.map(item => item.path));

    TestBed.resetTestingModule();
    create('ADMIN');
    expect(host.querySelector('generic-app-shell')).not.toBeNull();
  });

  it('shows the breadcrumb for a student as well as other roles', () => {
    create('STUDENT');
    expect(host.querySelector('app-shell-crumbs')).not.toBeNull();

    TestBed.resetTestingModule();
    create('PROFESSOR');
    expect(host.querySelector('app-shell-crumbs')).not.toBeNull();
  });

  it('returns from challenge editing to the course that opened it, with the correct label and context', async () => {
    create('PROFESSOR');
    router.resetConfig([
      ...router.config,
      { path: 'courses/:cohortId/general', component: PageStub, title: 'General' },
      {
        path: 'courses/:cohortId/general/challenge/:nodeId/edit',
        component: PageStub,
        title: 'Edit challenge',
      },
    ]);
    const course = '/courses/c/general?roadmap=map-2#unit-1';
    await router.navigateByUrl(course);
    fixture.detectChanges();
    await router.navigateByUrl('/courses/c/general/challenge/n/edit');
    fixture.detectChanges();

    const back = host.querySelector<HTMLAnchorElement>('.shell-back-link a');
    expect(back?.getAttribute('href')).toBe(course);
    expect(back?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Volver al Curso');
    expect(back?.textContent).not.toContain('Edit challenge');
    const returned = firstValueFrom(
      router.events.pipe(
        filter(event => event instanceof NavigationEnd),
        take(1),
      ),
    );
    back?.click();
    await returned;
    expect(router.url).toBe(course);
  });

  it('pins the help center at the bottom of the rail for an organization session', () => {
    create('STUDENT');

    expect(railLinks('secondary')).toContain('/help');
  });

  it('draws every rail item with the glyph of the shell sprite, help included', () => {
    create('STUDENT');

    const glyphs = Array.from(
      host.querySelectorAll('generic-app-shell a.shell-item svg.tpi-icon use'),
    ).map(use => use.getAttribute('href'));
    const sprite = (icon: string): string => `#nav-${icon}`;

    expect(glyphs).toEqual([
      ...NAVIGATION_BY_ROLE.STUDENT.primary.map(item => sprite(item.icon)),
      sprite('help'),
    ]);
    expect(host.querySelector(`app-nav-icon-sprite symbol[id="nav-help"]`)).not.toBeNull();
  });

  it('marks the destination that owns the current route as the page on screen', async () => {
    create('STUDENT');
    await router.navigateByUrl('/accounting/movements');
    fixture.detectChanges();

    const current = host.querySelectorAll('generic-app-shell a.shell-item[aria-current="page"]');
    expect(current).toHaveLength(1);
    expect(current[0].getAttribute('href')).toBe('/accounting');
  });

  it('navigates through the router, not with a page reload, when a destination is picked', () => {
    create('STUDENT');
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const link = host.querySelector<HTMLAnchorElement>('generic-app-shell .shell-primary a')!;

    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(click);

    expect(click.defaultPrevented).toBe(true);
    expect(navigate).toHaveBeenCalledWith(link.getAttribute('href'));
  });

  it('signs out from the account menu once the person confirms', () => {
    create();
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    host.querySelector<HTMLButtonElement>('app-topbar .me-chip')!.click();
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('app-topbar button.signout')!.click();
    fixture.detectChanges();
    const dialog = host.querySelector('app-topbar generic-confirm-modal [role="alertdialog"]');
    expect(dialog).not.toBeNull();
    expect(logout).not.toHaveBeenCalled();

    const buttons = Array.from(dialog!.querySelectorAll<HTMLButtonElement>('button'));
    buttons[buttons.length - 1].click();
    fixture.detectChanges();

    expect(logout).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith('/login');
  });

  it('uses the platform home and omits organization courses for a platform session', async () => {
    create('ADMIN', null, {}, null);
    await router.navigateByUrl('/platform');
    fixture.detectChanges();

    const links = Array.from(host.querySelectorAll('app-bottom-nav a.item')).map(link =>
      link.getAttribute('href'),
    );

    expect(links).not.toContain('/courses');
    expect(host.querySelector('generic-app-shell .shell-brand a')?.getAttribute('href')).toBe(
      '/platform',
    );
    expect(host.querySelector('app-topbar app-notification-bell')).toBeNull();
  });

  it('shows the photo of the user and asks for a fresh url when it stops loading', () => {
    create('STUDENT', 'https://files.example/ana.png');
    const photo = host.querySelector('app-topbar img.me-photo');
    expect(photo?.getAttribute('src')).toBe('https://files.example/ana.png');

    photo!.dispatchEvent(new Event('error'));

    expect(refreshAvatarUrl).toHaveBeenCalledTimes(1);
  });

  it('signs out and goes to the login page', () => {
    create();
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    (fixture.componentInstance as unknown as { signOut(): void }).signOut();

    expect(logout).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith('/login');
  });

  function signOutTarget(
    url: string,
    slug: string | null,
    orgId: string | null = 'org-tup',
  ): unknown {
    create('ADMIN', null, {}, orgId, slug);
    vi.spyOn(router, 'url', 'get').mockReturnValue(url);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    (fixture.componentInstance as unknown as { signOut(): void }).signOut();

    expect(logout).toHaveBeenCalled();
    return navigate.mock.calls[0]?.[0];
  }

  it('signs out of an organization page into that organization login', () => {
    const target = signOutTarget('/o/tup/dashboard', 'tup');
    expect(target).toBe('/o/tup/login');
  });

  it('keeps the slug of the page, not the session, when they differ', () => {
    const target = signOutTarget('/o/uba/courses?tab=1', 'tup');
    expect(target).toBe('/o/uba/login');
  });

  it('falls back to the session slug when the page url has none', () => {
    const target = signOutTarget('/profile', 'tup');
    expect(target).toBe('/o/tup/login');
  });

  it('signs a platform session out into the platform login', () => {
    const target = signOutTarget('/platform/organizations', null, null);
    expect(target).toBe('/platform/login');
  });

  it('asks whether the terms have news when the shell starts, with no timer', () => {
    vi.useFakeTimers();
    try {
      create();
      // One read when the shell starts, so later changes are told apart from what was already there.
      expect(termsCheck).toHaveBeenCalledTimes(1);

      vi.advanceTimersByTime(3_600_000);

      expect(termsCheck).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('looks again when the live notifications stream (re)connects', () => {
    create();
    expect(termsCheck).toHaveBeenCalledTimes(1);

    streamSource.onopen?.();
    fixture.detectChanges();

    expect(termsCheck).toHaveBeenCalledTimes(2);
  });

  it('looks again at once when a terms notice arrives on the live notifications stream', () => {
    create();
    expect(termsCheck).toHaveBeenCalledTimes(1);

    // The stream parser is private: stand in for it by moving the counter it moves.
    const arrivals = (
      TestBed.inject(NotificationsService) as unknown as {
        termsNoticesState: WritableSignal<number>;
      }
    ).termsNoticesState;
    arrivals.update(count => count + 1);
    fixture.detectChanges();

    expect(termsCheck).toHaveBeenCalledTimes(2);
  });

  it('shows no terms banner, and no dot on the account chip when nothing is pending', () => {
    create('STUDENT', null, { termsNoticePending: false });

    expect(host.querySelector('app-terms-notice-banner')).toBeNull();
    expect(host.querySelector('.me-chip app-notice-dot')).toBeNull();
  });

  it('puts a dot on the account chip instead of a banner while a terms notice is pending', () => {
    create('STUDENT', null, { termsNoticePending: true });

    expect(host.querySelector('app-terms-notice-banner')).toBeNull();
    expect(host.querySelector('.me-chip app-notice-dot')).not.toBeNull();
  });
});
