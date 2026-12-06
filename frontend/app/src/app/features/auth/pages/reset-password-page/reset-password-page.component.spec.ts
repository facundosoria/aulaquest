import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { OrganizationBrandAccentClaims } from '../../../../core/organization/organization-brand-accent';
import { ResetPasswordPageComponent } from './reset-password-page.component';

function invalidCode(): ApiError {
  const problem: ProblemDetails = {
    type: 'https://tpi.utn.edu.ar/errors/invalid-code',
    title: 'invalid-code',
    status: 400,
    detail: 'invalid-code',
    instance: '',
    requestId: 'req-1',
  };
  return new ApiError(problem, 'invalid-code');
}

function render(
  token: string | null,
  confirmPasswordReset: () => Observable<void>,
): ComponentFixture<ResetPasswordPageComponent> {
  TestBed.configureTestingModule({
    imports: [ResetPasswordPageComponent],
    providers: [
      provideFakeI18n(),
      provideRouter([]),
      { provide: AuthService, useValue: { confirmPasswordReset } },
      {
        provide: ActivatedRoute,
        useValue: { snapshot: { queryParamMap: convertToParamMap(token ? { token } : {}) } },
      },
    ],
  });
  const fixture = TestBed.createComponent(ResetPasswordPageComponent);
  fixture.detectChanges();
  return fixture;
}

describe('ResetPasswordPageComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('offers a new link instead of the submit button when the link has no code', () => {
    const fixture = render(null, () => of(undefined));
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('auth.resetPassword.errors.invalidToken');
    expect(host.querySelector('a[href="/forgot-password"]')?.textContent).toContain(
      'auth.resetPassword.requestNewLink',
    );
    expect(host.querySelector('button[type="submit"]')).toBeNull();
  });

  it('asks for the organization colour while it is on screen and stops when it goes away', () => {
    const fixture = render('abc', () => of(undefined));
    const claims = TestBed.inject(OrganizationBrandAccentClaims);
    expect(claims.active()).toBe(true);

    fixture.destroy();

    expect(claims.active()).toBe(false);
  });

  it('offers the language switch before signing in, next to the theme and appearance ones', () => {
    const fixture = render('abc', () => of(undefined));
    const host = fixture.nativeElement as HTMLElement;

    expect(
      host.querySelector('app-auth-prefs app-language-switcher generic-select'),
    ).not.toBeNull();
  });

  it('offers a new link once the backend says the link was used or expired', () => {
    const fixture = render('reset-token', () => throwError(() => invalidCode()));
    const component = fixture.componentInstance as unknown as {
      form: {
        controls: {
          newPassword: { setValue(value: string): void };
          confirmPassword: { setValue(value: string): void };
        };
      };
      submit(): void;
    };
    component.form.controls.newPassword.setValue('Secret12345!');
    component.form.controls.confirmPassword.setValue('Secret12345!');
    component.submit();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('auth.resetPassword.errors.expiredLink');
    expect(host.querySelector('a[href="/forgot-password"]')).not.toBeNull();
    expect(host.querySelector('button[type="submit"]')).toBeNull();
  });

  it('matches and trims outer password spaces before reset', () => {
    const confirmPasswordReset = vi.fn(() => of(undefined));
    TestBed.configureTestingModule({
      imports: [ResetPasswordPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: AuthService, useValue: { confirmPasswordReset } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({ token: 'reset-token' }) } },
        },
      ],
    });
    const fixture = TestBed.createComponent(ResetPasswordPageComponent);
    const component = fixture.componentInstance as unknown as {
      form: {
        controls: {
          newPassword: { setValue(value: string): void };
          confirmPassword: { setValue(value: string): void };
        };
        hasError(error: string): boolean;
      };
      submit(): void;
    };
    component.form.controls.newPassword.setValue('  Secret12345!  ');
    component.form.controls.confirmPassword.setValue('Secret12345!');
    expect(component.form.hasError('mismatch')).toBe(false);
    component.submit();
    expect(confirmPasswordReset).toHaveBeenCalledWith({
      token: 'reset-token',
      newPassword: 'Secret12345!',
    });
  });

  it('returns to the login route for the current organization', () => {
    TestBed.configureTestingModule({
      imports: [ResetPasswordPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: AuthService, useValue: { confirmPasswordReset: vi.fn() } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({ token: 'reset-token' }) } },
        },
      ],
    });
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/o/tup/reset?token=reset-token');
    const fixture = TestBed.createComponent(ResetPasswordPageComponent);
    const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    const component = fixture.componentInstance as unknown as { goLogin(): void };

    component.goLogin();

    expect(navigate).toHaveBeenCalledWith('/o/tup/login');
    fixture.destroy();
  });

  it('warns about a predictable new password without blocking the reset', async () => {
    const confirmPasswordReset = vi.fn(() => of(undefined));
    TestBed.configureTestingModule({
      imports: [ResetPasswordPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: AuthService, useValue: { confirmPasswordReset } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({ token: 'reset-token' }) } },
        },
      ],
    });
    const fixture = TestBed.createComponent(ResetPasswordPageComponent);
    const component = fixture.componentInstance as unknown as {
      updateNewPassword(value: string): void;
      form: { controls: { confirmPassword: { setValue(value: string): void } } };
      submit(): void;
    };
    component.updateNewPassword('Juan123456789');
    component.form.controls.confirmPassword.setValue('Juan123456789');
    await fixture.whenStable();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'auth.passwordStrength.predictable.sequence',
    );
    component.submit();
    expect(confirmPasswordReset).toHaveBeenCalledWith({
      token: 'reset-token',
      newPassword: 'Juan123456789',
    });
  });
});
