import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../../core/models/problem-details.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { StudentTourService } from '../../../student-tour/student-tour.service';
import { GitLinkNotice, GitLinkService } from '../../data-access/git-link.service';
import { GitLinkCallbackPageComponent } from './git-link-callback-page.component';

function apiError(slug: ErrorTypeSlug, extra: Record<string, unknown> = {}): ApiError {
  const problem = {
    type: `https://example/${slug}`,
    title: slug,
    status: 409,
    detail: slug,
    instance: '/',
    requestId: 'r',
    ...extra,
  } as ProblemDetails;
  return new ApiError(problem, slug);
}

describe('GitLinkCallbackPageComponent', () => {
  const queueAfterOnboarding = vi.fn();
  let navigate: ReturnType<typeof vi.fn>;
  let rememberNotice: ReturnType<typeof vi.fn>;
  let rememberReturn: ReturnType<typeof vi.fn>;
  let rememberProvider: ReturnType<typeof vi.fn>;
  let start: ReturnType<typeof vi.fn>;
  let callback: ReturnType<typeof vi.fn>;
  let onboardingPending = false;
  let gitLinkRequired = true;
  let roles: string[] = ['STUDENT'];
  let patchOnboardingClaims: ReturnType<typeof vi.fn>;
  let returnTo: 'onboarding' | 'profile' = 'profile';
  let storedProvider = 'GITHUB';

  beforeEach(() => {
    patchOnboardingClaims = vi.fn();
    storedProvider = 'GITHUB';
    returnTo = 'profile';
    onboardingPending = false;
    gitLinkRequired = true;
    roles = ['STUDENT'];
  });

  function create(
    state = 'abc.BITBUCKET',
    extra: Record<string, string> = {},
  ): ComponentFixture<GitLinkCallbackPageComponent> {
    navigate = vi.fn().mockResolvedValue(true);
    rememberNotice = vi.fn();
    rememberReturn = vi.fn();
    rememberProvider = vi.fn();
    start = vi.fn();
    TestBed.configureTestingModule({
      imports: [GitLinkCallbackPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: convertToParamMap({ code: 'c', state, ...extra }) },
          },
        },
        { provide: Router, useValue: { navigateByUrl: navigate } },
        { provide: StudentTourService, useValue: { queueAfterOnboarding } },
        {
          provide: GitLinkService,
          useValue: {
            takeProvider: (): string => storedProvider,
            takeReturn: (): 'onboarding' | 'profile' => returnTo,
            callback,
            rememberNotice,
            rememberReturn,
            rememberProvider,
            start,
          },
        },
        {
          provide: AuthService,
          useValue: {
            refresh: (): Observable<{ expiresIn: number }> => of({ expiresIn: 60 }),
            patchOnboardingClaims,
          },
        },
        {
          provide: TokenStoreService,
          useValue: {
            onboardingPending: (): boolean => onboardingPending,
            gitLinkRequired: (): boolean => gitLinkRequired,
            roles: (): string[] => roles,
          },
        },
      ],
    });
    return TestBed.createComponent(GitLinkCallbackPageComponent);
  }

  function buttonByText(host: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes(text),
    );
  }

  it('does not override the login redirect when the session already ended', () => {
    callback = vi.fn((): Observable<never> => throwError(() => apiError('session-closed')));
    create();

    expect(rememberNotice).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('stores the link error and returns to the profile', () => {
    callback = vi.fn((): Observable<never> => throwError(() => apiError('invalid-link-state')));
    create();

    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'error',
      message: 'La vinculación venció o ya se usó. Volvé a intentar.',
    } satisfies GitLinkNotice);
    expect(navigate).toHaveBeenCalledWith('/profile');
  });

  it('stores the U8 copy when the GitHub account is already used by another account', () => {
    callback = vi.fn((): Observable<never> => throwError(() => apiError('provider-account-taken')));
    create('abc.GITHUB');

    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'error',
      message: 'Este GitHub ya está usado por otra cuenta.',
    } satisfies GitLinkNotice);
    expect(navigate).toHaveBeenCalledWith('/profile');
  });

  it('stores the copy when this account already has that provider linked', () => {
    callback = vi.fn((): Observable<never> =>
      throwError(() => apiError('provider-already-linked')),
    );
    create('abc.GITHUB');

    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'error',
      message: 'Ya tenés una cuenta de GitHub vinculada a esta cuenta.',
    } satisfies GitLinkNotice);
    expect(navigate).toHaveBeenCalledWith('/profile');
  });

  it('stores a success notice after linking Bitbucket from the profile', () => {
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'BITBUCKET', username: 'ada' }),
    );
    create();

    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'success',
      message: 'Listo, vinculamos tu cuenta de Bitbucket.',
    } satisfies GitLinkNotice);
    expect(navigate).toHaveBeenCalledWith('/profile');
  });

  it('goes home after an onboarding link when the backend already closed it', () => {
    onboardingPending = false;
    returnTo = 'onboarding';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITHUB', username: 'ada' }),
    );
    create('abc.GITHUB');

    expect(navigate).toHaveBeenCalledWith('/onboarding/equipo');
    expect(rememberNotice).not.toHaveBeenCalled();
    // The provider redirect skipped the wizard's own exit: the student tour is queued here.
    expect(queueAfterOnboarding).toHaveBeenCalled();
  });

  it('shows the mismatch message with the masked emails and a retry button', () => {
    callback = vi.fn((): Observable<never> =>
      throwError(() =>
        apiError('github-email-mismatch', {
          provider: 'GITHUB',
          providerUsername: 'ada',
          providerEmail: 'a***@gmail.com',
          accountEmail: 'a***@frc.utn.edu.ar',
        }),
      ),
    );
    const fixture = create('abc.GITHUB');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('El GitHub @ada tiene el mail a***@gmail.com');
    expect(host.textContent).toContain('pero tu cuenta usa a***@frc.utn.edu.ar');
    expect(host.textContent).toContain(
      'Cambiá el mail principal verificado de tu GitHub (o usá otra cuenta de GitHub) y reintentá',
    );
    expect(buttonByText(host, 'Reintentar')).toBeDefined();
    expect(rememberNotice).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('names GitLab in the mismatch message', () => {
    callback = vi.fn((): Observable<never> =>
      throwError(() =>
        apiError('github-email-mismatch', {
          provider: 'GITLAB',
          providerUsername: 'ada',
          providerEmail: 'p***@gmail.com',
          accountEmail: 'a***@frc.utn.edu.ar',
        }),
      ),
    );
    const fixture = create('abc.GITLAB');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('El GitLab @ada tiene el mail p***@gmail.com');
    expect(host.textContent).toContain(
      'Cambiá el mail principal verificado de tu GitLab (o usá otra cuenta de GitLab) y reintentá',
    );
    expect(buttonByText(host, 'Reintentar')).toBeDefined();
    expect(rememberNotice).not.toHaveBeenCalled();
  });

  it('names Bitbucket in the generic mismatch message', () => {
    callback = vi.fn((): Observable<never> => throwError(() => apiError('github-email-mismatch')));
    const fixture = create('abc.BITBUCKET');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El mail de tu Bitbucket no coincide con el de tu cuenta',
    );
  });

  it('falls back to the generic mismatch message when the extensions are missing', () => {
    callback = vi.fn((): Observable<never> => throwError(() => apiError('github-email-mismatch')));
    const fixture = create('abc.GITHUB');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('El mail de tu GitHub no coincide con el de tu cuenta');
    expect(buttonByText(host, 'Reintentar')).toBeDefined();
  });

  it('restarts the OAuth flow with a fresh code when retrying', () => {
    callback = vi.fn((): Observable<never> =>
      throwError(() =>
        apiError('github-email-mismatch', {
          provider: 'GITHUB',
          providerUsername: 'ada',
          providerEmail: 'a***@gmail.com',
          accountEmail: 'a***@frc.utn.edu.ar',
        }),
      ),
    );
    const fixture = create('abc.GITHUB');
    start.mockReturnValue(of({ authorizationUrl: 'https://github.com/login/oauth/authorize?x=2' }));
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const redirect = vi
      .spyOn(
        fixture.componentInstance as unknown as { redirectTo(url: string): void },
        'redirectTo',
      )
      .mockImplementation(() => undefined);

    buttonByText(host, 'Reintentar')?.click();
    fixture.detectChanges();

    expect(start).toHaveBeenCalledWith('GITHUB');
    expect(rememberReturn).toHaveBeenCalledWith('profile');
    expect(rememberProvider).toHaveBeenCalledWith('GITHUB');
    expect(redirect).toHaveBeenCalledWith('https://github.com/login/oauth/authorize?x=2');
  });

  it('stores a success notice after linking GitLab from the profile', () => {
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITLAB', username: 'ada' }),
    );
    create('abc.GITLAB');

    expect(callback).toHaveBeenCalledWith('GITLAB', { code: 'c', state: 'abc.GITLAB' });
    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'success',
      message: 'Listo, vinculamos tu cuenta de GitLab.',
    } satisfies GitLinkNotice);
    expect(navigate).toHaveBeenCalledWith('/profile');
  });

  it('takes the GitLab provider from the state even if the tab remembered GitHub', () => {
    storedProvider = 'GITHUB';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITLAB', username: 'ada' }),
    );
    create('abc.GITLAB');

    expect(callback).toHaveBeenCalledWith('GITLAB', { code: 'c', state: 'abc.GITLAB' });
  });

  it('uses the remembered provider when the state has no known suffix', () => {
    storedProvider = 'GITLAB';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITLAB', username: 'ada' }),
    );
    create('bare-state');

    expect(callback).toHaveBeenCalledWith('GITLAB', { code: 'c', state: 'bare-state' });
  });

  it('ignores an unknown suffix and uses the remembered provider', () => {
    storedProvider = 'BITBUCKET';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'BITBUCKET', username: 'ada' }),
    );
    create('abc.GITEA');

    expect(callback).toHaveBeenCalledWith('BITBUCKET', { code: 'c', state: 'abc.GITEA' });
  });

  const gitlabErrors: readonly (readonly [ErrorTypeSlug, string])[] = [
    ['provider-account-taken', 'Este GitLab ya está usado por otra cuenta.'],
    ['provider-already-linked', 'Ya tenés una cuenta de GitLab vinculada a esta cuenta.'],
    ['provider-not-supported', 'GitLab no está disponible ahora.'],
    ['provider-unavailable', 'GitLab no respondió. Probá de nuevo en unos minutos.'],
    ['provider-not-linked', 'No hay una cuenta de GitLab para desvincular.'],
  ];

  for (const [slug, message] of gitlabErrors) {
    it(`names GitLab in the ${slug} error`, () => {
      callback = vi.fn((): Observable<never> => throwError(() => apiError(slug)));
      create('abc.GITLAB');

      expect(rememberNotice).toHaveBeenCalledWith({
        kind: 'error',
        message,
      } satisfies GitLinkNotice);
      expect(navigate).toHaveBeenCalledWith('/profile');
    });
  }

  it('goes to the dashboard after an onboarding link when linking is not required', () => {
    onboardingPending = false;
    gitLinkRequired = false;
    returnTo = 'onboarding';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITHUB', username: 'ada' }),
    );
    create('abc.GITHUB');

    expect(navigate).toHaveBeenCalledWith('/dashboard');
    expect(navigate).not.toHaveBeenCalledWith('/onboarding/equipo');
  });

  it('sends a student who must link Git on to prepare the computer', () => {
    onboardingPending = false;
    roles = ['STUDENT'];
    returnTo = 'onboarding';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITHUB', username: 'ada' }),
    );
    create('abc.GITHUB');

    expect(navigate).toHaveBeenCalledWith('/onboarding/equipo');
  });

  it('sends a professor who must link Git to the dashboard', () => {
    onboardingPending = false;
    roles = ['PROFESSOR'];
    returnTo = 'onboarding';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITHUB', username: 'ada' }),
    );
    create('abc.GITHUB');

    expect(navigate).toHaveBeenCalledWith('/dashboard');
    expect(navigate).not.toHaveBeenCalledWith('/onboarding/equipo');
  });

  it('goes home after an onboarding GitLab link', () => {
    onboardingPending = false;
    returnTo = 'onboarding';
    callback = vi.fn((): Observable<{ provider: string; username: string }> =>
      of({ provider: 'GITLAB', username: 'ada' }),
    );
    create('abc.GITLAB');

    expect(patchOnboardingClaims).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith('/onboarding/equipo');
    expect(rememberNotice).not.toHaveBeenCalled();
    // The provider redirect skipped the wizard's own exit: the student tour is queued here.
    expect(queueAfterOnboarding).toHaveBeenCalled();
  });

  it('returns to onboarding with the GitLab error notice when the link failed there', () => {
    returnTo = 'onboarding';
    callback = vi.fn((): Observable<never> => throwError(() => apiError('provider-account-taken')));
    create('abc.GITLAB');

    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'error',
      message: 'Este GitLab ya está usado por otra cuenta.',
    } satisfies GitLinkNotice);
    expect(navigate).toHaveBeenCalledWith('/onboarding');
  });

  it('tells the person when they cancelled the authorization on GitLab', () => {
    callback = vi.fn();
    create('abc.GITLAB', { error: 'access_denied' });

    expect(callback).not.toHaveBeenCalled();
    expect(rememberNotice).toHaveBeenCalledWith({
      kind: 'error',
      message: 'Cancelaste la autorización. Podés volver a intentar.',
    } satisfies GitLinkNotice);
  });
});
