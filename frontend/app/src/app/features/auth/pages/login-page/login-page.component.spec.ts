import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, MockInstance, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { SessionNoticeService } from '../../../../core/auth/session-notice.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { LoginPageComponent } from './login-page.component';

interface LoginChallenge {
  challengeId: string;
  message: string;
  maskedEmail: string;
  channel: 'INSTITUTIONAL';
  alternateAvailable: boolean;
}

function apiError(
  slug: 'invalid-credentials' | 'too-many-attempts' | 'account-suspended',
): ApiError {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: slug,
    status: slug === 'too-many-attempts' ? 429 : slug === 'account-suspended' ? 403 : 401,
    detail: slug,
    instance: '/auth/login',
    requestId: 'req-1',
    ...(slug === 'too-many-attempts' ? { retryAfterSeconds: 30 } : {}),
  };
  return new ApiError(problem, slug);
}

describe('LoginPageComponent', () => {
  let fixture: ComponentFixture<LoginPageComponent>;
  let host: HTMLElement;
  let navigate: MockInstance<Router['navigateByUrl']>;
  let login: ReturnType<typeof vi.fn>;

  function create(query: Record<string, string> = {}): void {
    const queryParamMap = convertToParamMap(query);
    login = vi.fn(
      (): Observable<{
        challengeId: string;
        message: string;
        maskedEmail: string;
        channel: 'INSTITUTIONAL';
        alternateAvailable: boolean;
      }> =>
        of({
          challengeId: 'c-1',
          message: 'sent',
          maskedEmail: 'a****@frc.utn.edu.ar',
          channel: 'INSTITUTIONAL',
          alternateAvailable: false,
        }),
    );
    TestBed.configureTestingModule({
      imports: [LoginPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { login } },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: of(queryParamMap), snapshot: { queryParamMap } },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(LoginPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function submit(): void {
    (fixture.componentInstance as unknown as { submit(): void }).submit();
    fixture.detectChanges();
  }

  function fill(email: string, password: string): void {
    const inputs = host.querySelectorAll<HTMLInputElement>('input');
    inputs[0].value = email;
    inputs[0].dispatchEvent(new Event('input'));
    inputs[1].value = password;
    inputs[1].dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
  });

  it('has no sign-up link', () => {
    create();

    expect(host.querySelector('a[href="/register"]')).toBeNull();
  });

  it('reveals and hides the password with the eye button', () => {
    create();
    const input = host.querySelectorAll<HTMLInputElement>('input')[1];
    const eye = host.querySelector<HTMLButtonElement>('button.reveal')!;

    expect(input.type).toBe('password');
    expect(eye.type).toBe('button');
    expect(eye.getAttribute('aria-label')).toBe('Mostrar contraseña');
    expect(eye.getAttribute('aria-pressed')).toBe('false');

    eye.click();
    fixture.detectChanges();
    expect(input.type).toBe('text');
    expect(eye.getAttribute('aria-label')).toBe('Ocultar contraseña');
    expect(eye.getAttribute('aria-pressed')).toBe('true');

    eye.click();
    fixture.detectChanges();
    expect(input.type).toBe('password');
    expect(eye.getAttribute('aria-label')).toBe('Mostrar contraseña');
  });

  it('shows no banner without a reason', () => {
    create();

    expect(host.textContent).not.toContain('Iniciaste sesión desde otro dispositivo');
  });

  it('explains why the session ended when the route carries a known reason', () => {
    create({ reason: 'session-superseded' });

    expect(host.textContent).toContain('Iniciaste sesión desde otro dispositivo');
  });

  it('explains a session lost at boot when the login is opened without a reason', () => {
    create();
    TestBed.inject(SessionNoticeService).lossReason.set('session-expired');
    fixture.detectChanges();

    expect(host.textContent).toContain('Tu sesión ya no es válida');
  });

  it('ignores an unknown reason', () => {
    create({ reason: 'made-up' });

    expect(host.textContent).not.toContain('made-up');
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('tells the browser which field is the username and which the current password', () => {
    create();

    const email = host.querySelector<HTMLInputElement>('input[type="email"]');
    const password = host.querySelector<HTMLInputElement>('input[type="password"]');

    expect(email?.getAttribute('autocomplete')).toBe('username');
    expect(password?.getAttribute('autocomplete')).toBe('current-password');
  });

  it('does not submit an invalid form', () => {
    create();

    submit();

    expect(login).not.toHaveBeenCalled();
  });

  it('starts the second step with the credentials challenge and the safe return url', () => {
    create({ returnUrl: '/courses' });
    fill('usuario25@example.com', 'secret');

    submit();

    expect(login).toHaveBeenCalledWith({ email: 'usuario25@example.com', password: 'secret' });
    expect(TestBed.inject(LoginFlowState).pending()).toEqual({
      challengeId: 'c-1',
      email: 'usuario25@example.com',
      returnUrl: '/courses',
      maskedEmail: 'a****@frc.utn.edu.ar',
      channel: 'INSTITUTIONAL',
      alternateAvailable: false,
      secondFactor: 'EMAIL',
      rememberDeviceAllowed: false,
    });
    expect(navigate).toHaveBeenCalledWith('/verify-code');
  });

  it('carries the remember-device permission to the code screen', () => {
    create();
    login.mockReturnValue(
      of({
        challengeId: 'c-2',
        message: 'sent',
        maskedEmail: null,
        channel: null,
        alternateAvailable: false,
        rememberDeviceAllowed: true,
      }),
    );
    fill('usuario25@example.com', 'secret');

    submit();

    expect(TestBed.inject(LoginFlowState).pending()?.rememberDeviceAllowed).toBe(true);
  });

  it('goes straight to the return url when a trusted device skips the second factor', () => {
    create({ returnUrl: '/courses' });
    login.mockReturnValue(of({ expiresIn: 900, trustedDevice: true }));
    fill('usuario25@example.com', 'secret');

    submit();

    expect(navigate).toHaveBeenCalledWith('/courses');
    expect(TestBed.inject(LoginFlowState).pending()).toBeNull();
  });

  it('falls back to the dashboard when a trusted device signs in without a return url', () => {
    create();
    login.mockReturnValue(of({ expiresIn: 900, trustedDevice: true }));
    fill('usuario25@example.com', 'secret');

    submit();

    expect(navigate).toHaveBeenCalledWith('/dashboard');
  });

  it('keeps that the code comes from an authenticator app and that no address is shown', () => {
    create();
    login.mockReturnValue(
      of({
        challengeId: 'c-2',
        message: 'app',
        maskedEmail: null,
        channel: null,
        alternateAvailable: false,
        secondFactor: 'TOTP',
      }),
    );
    fill('usuario25@example.com', 'secret');

    submit();

    expect(TestBed.inject(LoginFlowState).pending()).toMatchObject({
      challengeId: 'c-2',
      maskedEmail: null,
      channel: null,
      secondFactor: 'TOTP',
    });
    expect(navigate).toHaveBeenCalledWith('/verify-code');
  });

  it('does not request a second challenge while the code screen is still opening', async () => {
    let finishNavigation: (value: boolean) => void = () => undefined;
    navigate.mockReturnValue(new Promise<boolean>(resolve => (finishNavigation = resolve)));
    create();
    fill('usuario25@example.com', 'secret');

    submit();
    submit();
    expect(login).toHaveBeenCalledTimes(1);

    finishNavigation(true);
    await Promise.resolve();
    submit();
    expect(login).toHaveBeenCalledTimes(2);
  });

  it('drops a return url that points outside the app', () => {
    create({ returnUrl: 'https://evil.example/phish' });
    fill('usuario25@example.com', 'secret');

    submit();

    expect(TestBed.inject(LoginFlowState).pending()?.returnUrl ?? null).toBeNull();
  });
  const challenge: LoginChallenge = {
    challengeId: 'c-2',
    message: 'sent',
    maskedEmail: 'a****@frc.utn.edu.ar',
    channel: 'INSTITUTIONAL',
    alternateAvailable: false,
  };
  const loading = (): boolean =>
    (fixture.componentInstance as unknown as { loading(): boolean }).loading();
  const typedPassword = (): string =>
    (
      fixture.componentInstance as unknown as {
        form: { controls: { password: { value: string } } };
      }
    ).form.controls.password.value;

  it('keeps spaces inside the password', () => {
    create();
    fill('usuario25@example.com', 'Secret 123!');
    submit();
    expect(login).toHaveBeenCalledWith({ email: 'usuario25@example.com', password: 'Secret 123!' });
    expect(login).toHaveBeenCalledOnce();
  });

  it('explains a session ended by a suspension', () => {
    create({ reason: 'account-suspended' });

    expect(host.textContent).toContain('Tu cuenta fue suspendida');
  });

  it('refuses a suspended account at the password step without opening the code screen', () => {
    create();
    login.mockReturnValue(throwError(() => apiError('account-suspended')));
    fill('usuario25@example.com', 'Secret123!');
    submit();

    expect(host.textContent).toContain('Tu cuenta está suspendida');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('does not retry a rejected password without edge spaces', () => {
    create();
    login.mockReturnValue(throwError(() => apiError('invalid-credentials')));
    fill('usuario25@example.com', 'Secret123!');
    submit();
    expect(login).toHaveBeenCalledWith({ email: 'usuario25@example.com', password: 'Secret123!' });
    expect(login).toHaveBeenCalledOnce();
  });

  it('spends a single attempt on an account whose valid password has edge spaces', () => {
    create();
    login.mockReturnValue(of(challenge));
    fill('usuario25@example.com', '  Secret123!  ');

    submit();

    expect(login).toHaveBeenCalledOnce();
    expect(login).toHaveBeenCalledWith({
      email: 'usuario25@example.com',
      password: '  Secret123!  ',
    });
  });

  it('retries the trimmed password after the exact one is rejected and stays loading', () => {
    create();
    const trimmedAttempt = new Subject<LoginChallenge>();
    login
      .mockReturnValueOnce(throwError(() => apiError('invalid-credentials')))
      .mockReturnValueOnce(trimmedAttempt);
    fill('usuario25@example.com', '  Secret123!  ');

    submit();

    expect(login).toHaveBeenNthCalledWith(1, {
      email: 'usuario25@example.com',
      password: '  Secret123!  ',
    });
    expect(login).toHaveBeenNthCalledWith(2, {
      email: 'usuario25@example.com',
      password: 'Secret123!',
    });
    expect(login).toHaveBeenCalledTimes(2);
    expect(loading()).toBe(true);
    submit();
    expect(login).toHaveBeenCalledTimes(2);

    trimmedAttempt.next(challenge);
    trimmedAttempt.complete();
  });

  it('shows one error and stops loading when both password forms are rejected', () => {
    create();
    login
      .mockReturnValueOnce(throwError(() => apiError('invalid-credentials')))
      .mockReturnValueOnce(throwError(() => apiError('invalid-credentials')));
    fill('usuario25@example.com', '  Secret123!  ');

    submit();

    expect(login).toHaveBeenCalledTimes(2);
    expect(host.textContent?.match(/El mail o la contraseña no coinciden\./g)).toHaveLength(1);
    expect(loading()).toBe(false);
  });

  it('does not retry when the first login error is a rate limit', () => {
    create();
    login.mockReturnValue(throwError(() => apiError('too-many-attempts')));
    fill('usuario25@example.com', '  Secret123!  ');

    submit();

    expect(login).toHaveBeenCalledOnce();
    expect(login).toHaveBeenCalledWith({
      email: 'usuario25@example.com',
      password: '  Secret123!  ',
    });
    expect(host.textContent).toContain('Demasiados intentos. Probá de nuevo en un rato.');
  });

  it('shows the lockout, not a wrong-password error, when the retry hits the attempt limit', () => {
    create();
    login
      .mockReturnValueOnce(throwError(() => apiError('invalid-credentials')))
      .mockReturnValueOnce(throwError(() => apiError('too-many-attempts')));
    fill('usuario25@example.com', '  Secret123!  ');

    submit();

    expect(login).toHaveBeenCalledTimes(2);
    expect(host.textContent).toContain('Demasiados intentos. Probá de nuevo en un rato.');
    expect(host.textContent).not.toContain('El mail o la contraseña no coinciden.');
    expect(loading()).toBe(false);
  });

  it('says the server could not be reached only when no answer came back', () => {
    create();
    login.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    fill('usuario25@example.com', 'Secret123!');

    submit();

    expect(host.textContent).toContain('No pudimos conectar con el servidor. Probá de nuevo.');
  });

  it('tells a server failure without ProblemDetails apart from a connection problem', () => {
    create();
    login.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 502, error: '<html>Bad Gateway</html>' })),
    );
    fill('usuario25@example.com', 'Secret123!');

    submit();

    expect(host.textContent).toContain('El servicio no está respondiendo bien en este momento.');
    expect(host.textContent).not.toContain('No pudimos conectar con el servidor.');
  });

  it('keeps what the user typed in the field, also when the login fails', () => {
    create();
    login.mockReturnValue(throwError(() => apiError('invalid-credentials')));
    fill('usuario25@example.com', '  Secret123!  ');

    submit();

    expect(typedPassword()).toBe('  Secret123!  ');
  });
});
