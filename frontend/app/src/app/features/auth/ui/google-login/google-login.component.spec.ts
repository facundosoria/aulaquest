import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, MockInstance, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { GoogleButtonComponent } from '../../../../core/google/google-button.component';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { ToastService } from '../../../../core/services/toast.service';
import { GoogleLoginComponent } from './google-login.component';

function problem(slug: string, status = 401, extra: Partial<ProblemDetails> = {}): ApiError {
  const body: ProblemDetails = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: slug,
    status,
    detail: '',
    instance: '',
    requestId: '',
    ...extra,
  };
  return new ApiError(body, slug as never);
}

describe('GoogleLoginComponent', () => {
  let fixture: ComponentFixture<GoogleLoginComponent>;
  let auth: { loginWithGoogle: ReturnType<typeof vi.fn> };
  let toast: { error: ReturnType<typeof vi.fn> };
  let navigate: MockInstance<Router['navigateByUrl']>;

  function create(query: Record<string, string> = {}): void {
    const queryParamMap = convertToParamMap(query);
    auth = { loginWithGoogle: vi.fn(() => of({ expiresIn: 600 })) };
    toast = { error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [GoogleLoginComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: auth },
        { provide: ToastService, useValue: toast },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: of(queryParamMap), snapshot: { queryParamMap } },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(GoogleLoginComponent);
    fixture.detectChanges();
  }

  function googleButton(): GoogleButtonComponent {
    return fixture.debugElement.query(By.directive(GoogleButtonComponent))
      .componentInstance as GoogleButtonComponent;
  }

  /** Google's button hands the token to the component. */
  function pick(credential = 'token'): void {
    googleButton().credential.emit(credential);
    fixture.detectChanges();
  }

  beforeEach(() => TestBed.resetTestingModule());
  afterEach(() => fixture?.destroy());

  it('shows Continue with Google in its own component', () => {
    create();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Continuar con Google');
    expect(fixture.debugElement.query(By.directive(GoogleButtonComponent))).toBeTruthy();
  });

  it('a trusted browser signs in and goes where a correct code would, without the code screen', () => {
    create();
    pick();
    expect(auth.loginWithGoogle).toHaveBeenCalledWith('token');
    expect(navigate).toHaveBeenCalledWith('/dashboard');
    expect(navigate).not.toHaveBeenCalledWith('/verify-code');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('an untrusted browser is asked for the code on the same screen as after a password', () => {
    create({ returnUrl: '/courses' });
    auth.loginWithGoogle.mockReturnValue(
      of({
        challengeId: 'c-1',
        maskedEmail: 'a***@utn.edu.ar',
        channel: 'INSTITUTIONAL',
        alternateAvailable: true,
        secondFactor: 'EMAIL',
        rememberDeviceAllowed: true,
      }),
    );
    pick();

    expect(TestBed.inject(LoginFlowState).pending()).toMatchObject({
      challengeId: 'c-1',
      maskedEmail: 'a***@utn.edu.ar',
      channel: 'INSTITUTIONAL',
      alternateAvailable: true,
      secondFactor: 'EMAIL',
      rememberDeviceAllowed: true,
      returnUrl: '/courses',
    });
    expect(navigate).toHaveBeenCalledWith('/verify-code');
    expect(navigate).not.toHaveBeenCalledWith('/courses');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('asks for the app code, not a mailed one, when the account has an authenticator app', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(
      of({
        challengeId: 'c-2',
        maskedEmail: null,
        channel: null,
        alternateAvailable: false,
        secondFactor: 'TOTP',
        rememberDeviceAllowed: false,
      }),
    );
    pick();

    expect(TestBed.inject(LoginFlowState).pending()).toMatchObject({
      challengeId: 'c-2',
      secondFactor: 'TOTP',
      maskedEmail: null,
    });
    expect(navigate).toHaveBeenCalledWith('/verify-code');
  });

  it('does not leave a pending challenge behind when the sign-in fails', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('google-not-linked')));
    pick();

    expect(TestBed.inject(LoginFlowState).pending()).toBeNull();
  });

  it('goes back to the page the person was heading to', () => {
    create({ returnUrl: '/courses' });
    pick();
    expect(navigate).toHaveBeenCalledWith('/courses');
  });

  it('a Google that is not linked says to use the institutional account and does not navigate', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('google-not-linked')));
    pick();
    expect(toast.error).toHaveBeenCalledWith(
      'Entrá con tu correo institucional y vinculá Google desde el perfil',
    );
    expect(navigate).not.toHaveBeenCalled();
  });

  it('says the account is suspended and does not enter', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('account-suspended', 403)));
    pick();
    expect(toast.error).toHaveBeenCalledWith(
      'Tu cuenta está suspendida. Contactá a la administración de la plataforma para reactivarla.',
    );
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows a toast for a token that does not verify', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(
      throwError(() => problem('invalid-google-credential', 400)),
    );
    pick();
    expect(toast.error).toHaveBeenCalledWith('No pudimos validar Google');
  });

  it('shows a toast when Google sign-in is not available', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('google-unavailable', 503)));
    pick();
    expect(toast.error).toHaveBeenCalledWith('Entrar con Google no está disponible');
  });

  it('shows a toast, and does not enter, when Google reports an address that cannot be used', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('google-email-unusable', 409)));
    pick();
    expect(toast.error).toHaveBeenCalledWith('Google informó un correo que no se puede usar');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows no toast for a pending account: the interceptor opens /account-pending', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('pending-account', 403)));
    pick();
    expect(toast.error).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('adds the seconds to wait when the limit is hit', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(
      throwError(() => problem('too-many-attempts', 429, { retryAfterSeconds: 30 })),
    );
    pick();
    expect(String(toast.error.mock.calls[0][0])).toContain('30');
  });

  it('uses a generic toast for a type it does not know', () => {
    create();
    auth.loginWithGoogle.mockReturnValue(throwError(() => problem('something-new', 500)));
    pick();
    expect(toast.error).toHaveBeenCalledWith('No pudimos completar la acción');
  });

  it('tells the person that Google is not available when the stand-in button is pressed', () => {
    create();
    googleButton().unavailable.emit();
    expect(toast.error).toHaveBeenCalledWith('Entrar con Google no está disponible');
    expect(auth.loginWithGoogle).not.toHaveBeenCalled();
  });
});
