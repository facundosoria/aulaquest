import { Provider } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { Observable, of, throwError } from 'rxjs';

import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PublicProfile } from '../../../../core/models/auth.model';
import { MiniProfile } from '../../../../core/models/mini-profile.model';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import { AdminUser } from '../../../admin/data-access/admin-users.model';
import { AdminUsersService } from '../../../admin/data-access/admin-users.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { OtherProfileDetails } from '../../data-access/profile-details.models';
import { ProfileService } from '../../data-access/profile.service';
import { PublicProfilePageComponent } from './public-profile-page.component';

describe('PublicProfilePageComponent', () => {
  const crumbs = (): string[] =>
    TestBed.inject(BreadcrumbService)
      .items()
      .map(crumb => crumb.label);

  let fixture: ComponentFixture<PublicProfilePageComponent>;
  let compiled: HTMLElement;

  const publicProfile: PublicProfile = {
    id: 'u-1',
    firstNames: 'Ana',
    lastNames: 'Perez',
    githubUsername: 'anap',
    avatarRef: null,
    email: null,
    legajo: null,
    accountStatus: null,
  };

  const adminViewOfProfile: PublicProfile = {
    id: 'u-2',
    firstNames: 'Beto',
    lastNames: 'Quiroga',
    githubUsername: 'betoq',
    avatarRef: null,
    email: 'usuario113@example.com',
    legajo: '12345',
    accountStatus: 'ACTIVE',
    role: 'ADMIN',
    description: 'Docente apasionado de Programación IV.',
    country: 'AR',
    city: 'Córdoba',
    timeZone: 'America/Argentina/Cordoba',
    emailVisibleToCourse: true,
    firstAccessAt: '2026-10-04T20:22:00Z',
    lastAccessAt: '2026-10-09T00:19:00Z',
  };

  /** What users-service answers an ADMIN about the optional profile of an account. */
  const adminDetails: OtherProfileDetails = {
    country: 'AR',
    city: 'Córdoba',
    timeZone: 'America/Argentina/Cordoba',
    description: null,
    workplace: 'UTN FRC',
    socialLinks: ['https://www.linkedin.com/in/betoq'],
    emailVisibleToCourse: true,
    email: 'usuario113@example.com',
    firstAccessAt: '2026-10-04T20:22:00Z',
    lastAccessAt: '2026-10-09T00:19:00Z',
  };

  /** What it answers a PROFESSOR: no e-mail and no access dates. */
  const professorDetails: OtherProfileDetails = {
    ...adminDetails,
    email: null,
    firstAccessAt: null,
    lastAccessAt: null,
  };

  let profileRequests = 0;
  let detailsRequests = 0;
  let adminListings = 0;
  /** How the mini profile fails when the test gives no mini profile. */
  let miniFailure: () => unknown = () => new Error('404');
  /** Answers of the mini profile after the first one, for the retry tests. */
  let laterMini: MiniProfile | null = null;
  let miniRequests = 0;
  /** Options of the last full-profile request, to check it skips the global toast. */
  let profileOptions: { quiet?: boolean } | undefined;

  // Reset here, not at the end of a test: a failed expect would otherwise leak them to the next one.
  afterEach(() => {
    miniFailure = (): unknown => new Error('404');
    laterMini = null;
  });

  function miniOf(profile: PublicProfile): MiniProfile {
    return {
      id: profile.id,
      firstNames: profile.firstNames,
      lastNames: profile.lastNames,
      githubUsername: profile.githubUsername ?? null,
      avatarUrl: profile.avatarUrl ?? null,
      bannerUrl: profile.bannerUrl ?? null,
      description: profile.description ?? null,
    };
  }

  function setUp(
    profile: PublicProfile,
    adminUsers: AdminUser[] = [],
    viewerRole = 'ADMIN',
    mini: MiniProfile | null = miniOf(profile),
    i18n: Provider = provideSpanishI18n(),
    details: OtherProfileDetails | null = null,
  ): void {
    profileRequests = 0;
    detailsRequests = 0;
    adminListings = 0;
    miniRequests = 0;

    class ProfileServiceStub {
      getPublicProfile(_id: string, options?: { quiet?: boolean }): Observable<PublicProfile> {
        profileRequests += 1;
        profileOptions = options;
        return viewerRole === 'STUDENT'
          ? throwError(() => new Error('403: closed to a STUDENT'))
          : of(profile);
      }

      getOtherProfileDetails(): Observable<OtherProfileDetails> {
        detailsRequests += 1;
        return details ? of(details) : throwError(() => new Error('403'));
      }
    }

    class MiniProfileServiceStub {
      get(_id: string): Observable<MiniProfile> {
        miniRequests += 1;
        const answer = miniRequests > 1 && laterMini ? laterMini : mini;
        return answer ? of(answer) : throwError(miniFailure);
      }
    }

    class AdminUsersServiceStub {
      listUsers(): Observable<AdminUser[]> {
        adminListings += 1;
        return of(adminUsers);
      }
    }

    TestBed.configureTestingModule({
      imports: [PublicProfilePageComponent],
      providers: [
        provideRouter([]),
        { provide: ProfileService, useClass: ProfileServiceStub },
        { provide: MiniProfileService, useClass: MiniProfileServiceStub },
        { provide: AdminUsersService, useClass: AdminUsersServiceStub },
        // Same spelling as `AuthService.storeCurrentUser`: the legacy role, in lower case.
        {
          provide: AuthService,
          useValue: { currentUser: (): { role: string } => ({ role: viewerRole.toLowerCase() }) },
        },
        {
          provide: TokenStoreService,
          useValue: {
            roles: (): string[] => [viewerRole],
            hasAnyRole: (allowed: readonly string[]): boolean => allowed.includes(viewerRole),
            // An organization session: the platform one (null) gets the platform menu instead.
            organizationId: (): string | null => 'org-1',
          },
        },
        i18n,
      ],
    });

    fixture = TestBed.createComponent(PublicProfilePageComponent);
    fixture.componentRef.setInput('ref', profile.id);
    fixture.detectChanges();
    compiled = fixture.nativeElement as HTMLElement;
  }

  it('shows only the public fields for a PROFESSOR/GESTOR caller', () => {
    setUp(publicProfile);

    expect(compiled.textContent).toContain('Ana');
    expect(compiled.textContent).toContain('Perez');
    expect(compiled.textContent).toContain('perfil público');
    expect(compiled.querySelector('.extended-fields')).toBeFalsy();
  });

  it('does not offer the users directory to a PROFESSOR, who cannot open it', () => {
    setUp(publicProfile, [], 'PROFESSOR');

    expect(crumbs()).not.toContain('Usuarios');
  });

  it('keeps the page loading status mounted once the profile is shown', () => {
    setUp(publicProfile);

    expect(compiled.querySelector('generic-page-loading [role="status"]')).not.toBeNull();
    expect(compiled.querySelector('generic-page-loading generic-spinner')).toBeNull();
    expect(compiled.textContent).toContain('Ana');
  });

  it('shows the details in the language of the page, labels and values together', () => {
    setUp(
      adminViewOfProfile,
      [],
      'ADMIN',
      miniOf(adminViewOfProfile),
      provideEnglishI18n(),
      adminDetails,
    );

    const text = compiled.textContent ?? '';
    expect(text).toContain('Time zone');
    expect(text).toContain('GMT-03:00 · Argentina');
    expect(text).toContain('Email visible to the course');
    expect(text).not.toContain('Zona horaria');
    expect(text).not.toContain('Email visible para el curso');
  });

  it('names the country in the language of the page, not only the labels around it', () => {
    // Brazil reads differently in the two languages, so a stale Spanish name would show.
    const brazilian = { ...adminViewOfProfile, country: 'BR' };

    setUp(brazilian, [], 'ADMIN', miniOf(brazilian), provideEnglishI18n(), {
      ...adminDetails,
      country: 'BR',
    });
    expect(compiled.textContent).toContain('Brazil');
    expect(compiled.textContent).not.toContain('Brasil');
  });

  it('shows a country code that is not an ISO one as it is, like the profile card', () => {
    const legacy = { ...adminViewOfProfile, country: 'zz' };

    setUp(legacy, [], 'ADMIN', miniOf(legacy), provideSpanishI18n(), {
      ...adminDetails,
      country: 'zz',
    });

    expect(compiled.textContent).toContain('zz');
  });

  it('names the country in Spanish when the page is in Spanish', () => {
    const brazilian = { ...adminViewOfProfile, country: 'BR' };

    setUp(brazilian, [], 'ADMIN', miniOf(brazilian), provideSpanishI18n(), {
      ...adminDetails,
      country: 'BR',
    });
    expect(compiled.textContent).toContain('Brasil');
    expect(compiled.textContent).not.toContain('Brazil');
  });

  it('adds email, legajo and accountStatus for an ADMIN caller', () => {
    setUp(
      adminViewOfProfile,
      [],
      'ADMIN',
      miniOf(adminViewOfProfile),
      provideSpanishI18n(),
      adminDetails,
    );

    expect(compiled.textContent).toContain('usuario113@example.com');
    expect(compiled.textContent).toContain('12345');
    expect(compiled.textContent).toContain('Cuenta activa');
    expect(compiled.querySelector('.hint')).toBeFalsy();
  });

  it('displays description, role badge, details grid, breadcrumb and activity timestamps when available', () => {
    setUp(
      adminViewOfProfile,
      [],
      'ADMIN',
      miniOf(adminViewOfProfile),
      provideSpanishI18n(),
      adminDetails,
    );

    expect(crumbs()).toContain('Usuarios');
    expect(compiled.textContent).toContain('Docente apasionado de Programación IV.');
    expect(compiled.textContent).toContain('Datos del perfil');
    expect(compiled.textContent).toContain('Argentina');
    expect(compiled.textContent).toContain('Córdoba');
    expect(compiled.textContent).toContain('GMT-03:00 · Argentina');
    expect(compiled.textContent).toContain('Actividad de la cuenta');
  });

  it('shows the public banner without depending on the mini-profile flow', () => {
    setUp({ ...adminViewOfProfile, bannerUrl: 'https://storage.example/banner.webp' });

    const banner = compiled.querySelector<HTMLImageElement>('.profile-banner img');
    expect(banner?.src).toBe('https://storage.example/banner.webp');
    expect(banner?.alt).toBe('');
  });

  it('falls back to the same banner surface when the image cannot be loaded', () => {
    setUp({ ...adminViewOfProfile, bannerUrl: 'https://storage.example/missing.webp' });

    compiled
      .querySelector<HTMLImageElement>('.profile-banner img')
      ?.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(compiled.querySelector('.profile-banner')?.classList).toContain('fallback');
    expect(compiled.querySelector('.profile-banner img')).toBeNull();
  });

  it('shows the personal links and workplace the account filled in, like its own profile', () => {
    setUp(
      adminViewOfProfile,
      [],
      'ADMIN',
      miniOf(adminViewOfProfile),
      provideSpanishI18n(),
      adminDetails,
    );

    const links = compiled.querySelectorAll<HTMLAnchorElement>('.extended-fields a.social-link');
    expect(links.length).toBe(1);
    expect(links[0].href).toBe('https://www.linkedin.com/in/betoq');
    expect(compiled.textContent).toContain('UTN FRC');
  });

  it('offers no way to edit the account, since the cards are read only', () => {
    setUp(
      adminViewOfProfile,
      [],
      'ADMIN',
      miniOf(adminViewOfProfile),
      provideSpanishI18n(),
      adminDetails,
    );

    expect(compiled.querySelector('.extended-fields button')).toBeNull();
    expect(compiled.querySelector('.extended-fields form')).toBeNull();
    expect(compiled.querySelector('.extended-fields input')).toBeNull();
    expect(compiled.textContent).not.toContain('Editar');
  });

  describe('a PROFESSOR looking at an account', () => {
    it('draws the optional data and the flag, but no e-mail and no activity', () => {
      setUp(
        publicProfile,
        [],
        'PROFESSOR',
        miniOf(publicProfile),
        provideSpanishI18n(),
        professorDetails,
      );

      expect(compiled.querySelector('.extended-fields')).not.toBeNull();
      expect(compiled.textContent).toContain('Datos del perfil');
      expect(compiled.textContent).toContain('Email visible para el curso');
      expect(compiled.textContent).not.toContain('usuario113@example.com');
      expect(compiled.textContent).not.toContain('Actividad de la cuenta');
    });
  });

  describe('a GESTOR looking at an account', () => {
    it('shows the e-mail the backend sent when the person made it visible', () => {
      const withEmail = { ...professorDetails, email: 'usuario25@example.com' };
      setUp(publicProfile, [], 'GESTOR', miniOf(publicProfile), provideSpanishI18n(), withEmail);

      expect(compiled.textContent).toContain('usuario25@example.com');
      expect(compiled.textContent).not.toContain('Actividad de la cuenta');
    });
  });

  it('shows the hint, and no cards, when the backend gave no extended profile', () => {
    setUp(publicProfile, [], 'PROFESSOR');

    expect(detailsRequests).toBe(1);
    expect(compiled.querySelector('.extended-fields')).toBeNull();
    expect(compiled.querySelector('.hint')).not.toBeNull();
  });

  describe('a STUDENT looking at a classmate', () => {
    const classmate: PublicProfile = {
      ...publicProfile,
      id: 'u-3',
      firstNames: 'Bruno',
      lastNames: 'Diaz',
      githubUsername: 'brunod',
      description: 'Cursando Programación IV.',
      bannerUrl: 'https://storage.example/classmate-banner.webp',
    };

    it('shows the public profile built from the mini profile', () => {
      setUp(classmate, [], 'STUDENT');

      expect(compiled.textContent).toContain('Bruno');
      expect(compiled.textContent).toContain('Diaz');
      expect(compiled.textContent).toContain('brunod');
      expect(compiled.textContent).toContain('Cursando Programación IV.');
      expect(compiled.textContent).toContain('perfil público');
      expect(compiled.querySelector('.extended-fields')).toBeFalsy();
      expect(compiled.querySelector<HTMLImageElement>('.profile-banner img')?.src).toBe(
        'https://storage.example/classmate-banner.webp',
      );
    });

    it('does not ask for the staff profile or the users directory, which are closed to them', () => {
      setUp(classmate, [], 'STUDENT');

      expect(profileRequests).toBe(0);
      expect(detailsRequests).toBe(0);
      expect(adminListings).toBe(0);
    });

    it('starts the breadcrumb at the profile, not at the users directory', () => {
      setUp(classmate, [], 'STUDENT');

      expect(crumbs()).not.toContain('Usuarios');
    });

    it('says the profile was not found when the account does not exist', () => {
      miniFailure = (): unknown => new HttpErrorResponse({ status: 404 });
      setUp(classmate, [], 'STUDENT', null);

      expect(compiled.textContent).toContain('No encontramos este perfil.');
      expect(compiled.textContent).not.toContain('Reintentar');
    });

    it('says the server could not be reached, not that the account is missing, and retries', () => {
      miniFailure = (): unknown => new HttpErrorResponse({ status: 0 });
      laterMini = miniOf(classmate);
      setUp(classmate, [], 'STUDENT', null);

      expect(compiled.textContent).toContain('No pudimos comunicarnos con el servidor');
      expect(compiled.textContent).not.toContain('No encontramos este perfil.');

      compiled.querySelector<HTMLElement>('generic-empty-state generic-button')?.click();
      fixture.detectChanges();

      expect(miniRequests).toBe(2);
      expect(compiled.textContent).toContain('Bruno');
    });
  });

  it('shows the full profile with a warning when the mini profile got no answer', () => {
    miniFailure = (): unknown => new HttpErrorResponse({ status: 503 });
    setUp(adminViewOfProfile, [], 'ADMIN', null);

    expect(compiled.querySelector('generic-callout')?.textContent).toContain(
      'No pudimos cargar toda la información de este perfil',
    );
  });

  it('still asks staff for the full profile and the directory', () => {
    setUp(
      adminViewOfProfile,
      [],
      'ADMIN',
      miniOf(adminViewOfProfile),
      provideSpanishI18n(),
      adminDetails,
    );

    expect(profileRequests).toBe(1);
    expect(detailsRequests).toBe(1);
    expect(profileOptions).toEqual({ quiet: true });
    expect(adminListings).toBe(1);
  });
});
