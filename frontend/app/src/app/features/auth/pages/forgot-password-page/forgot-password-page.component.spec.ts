import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { ProfileService } from '../../../profile/data-access/profile.service';
import { ForgotPasswordPageComponent } from './forgot-password-page.component';

describe('ForgotPasswordPageComponent backup reset', () => {
  let fixture: ComponentFixture<ForgotPasswordPageComponent>;
  let host: HTMLElement;
  let requestPasswordReset: ReturnType<typeof vi.fn>;
  let requestSecondaryPasswordReset: ReturnType<typeof vi.fn>;
  let toast: { error: ReturnType<typeof vi.fn>; success: ReturnType<typeof vi.fn> };
  let profile: { me: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    requestPasswordReset = vi.fn(() => of(undefined));
    requestSecondaryPasswordReset = vi.fn(() => of({ sent: true, maskedEmail: 'm****@gmail.com' }));
    toast = { error: vi.fn(), success: vi.fn() };
    profile = { me: vi.fn() };
    TestBed.configureTestingModule({
      imports: [ForgotPasswordPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: AuthService,
          useValue: {
            requestPasswordReset,
            requestSecondaryPasswordReset,
          },
        },
        { provide: ToastService, useValue: toast },
        { provide: ProfileService, useValue: profile },
      ],
    });
    fixture = TestBed.createComponent(ForgotPasswordPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    const input = host.querySelector('input');
    input!.value = 'usuario14@example.com';
    input!.dispatchEvent(new Event('input'));
    fixture.componentInstance.form.controls.email.setValue('usuario14@example.com');
  });

  afterEach(() => fixture.destroy());

  it('does not call the profile and the field stays the institutional address', () => {
    expect(profile.me).not.toHaveBeenCalled();
    expect(host.textContent).toContain('Correo institucional');
  });

  it('shows send to the backup even when it is unknown whether one exists', () => {
    expect(host.textContent).toContain('Enviar al secundario');
    expect(host.textContent).toContain('Volver a iniciar sesión');
  });

  it('shows the mask on the page when sent is true', () => {
    click('Enviar al secundario');
    expect(host.textContent).toContain('m****@gmail.com');
    expect(toast.success).not.toHaveBeenCalled();
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('shows the support text without a toast when sent is false', () => {
    requestSecondaryPasswordReset.mockReturnValue(of({ sent: false }));
    click('Enviar al secundario');
    expect(host.textContent).toContain('Comunicate con el soporte');
    expect(toast.success).not.toHaveBeenCalled();
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('shows a toast when that request fails', () => {
    requestSecondaryPasswordReset.mockReturnValue(throwError(() => new Error('down')));
    click('Enviar al secundario');
    expect(toast.error).toHaveBeenCalledWith(
      'No pudimos enviar el enlace al correo secundario. Probá de nuevo en unos minutos.',
    );
  });

  it('says how long to wait when the reset was asked for too many times', () => {
    requestPasswordReset.mockReturnValue(throwError(() => tooManyAttempts(120)));
    click('Enviar enlace');
    expect(host.textContent).toContain(
      'Pediste el enlace varias veces seguidas. Esperá 2 min y probá de nuevo.',
    );
  });

  it('says how to continue when the reset request fails for another reason', () => {
    requestPasswordReset.mockReturnValue(throwError(() => new Error('down')));
    click('Enviar enlace');
    expect(host.textContent).toContain(
      'Revisá que el correo esté bien escrito y probá de nuevo en unos minutos.',
    );
  });

  function tooManyAttempts(retryAfterSeconds: number): ApiError {
    const problem: ProblemDetails = {
      type: 'https://tpi.utn.edu.ar/errors/too-many-attempts',
      title: 'too-many-attempts',
      status: 429,
      detail: 'too-many-attempts',
      instance: '',
      requestId: 'req-1',
      retryAfterSeconds,
    };
    return new ApiError(problem, 'too-many-attempts');
  }

  function click(label: string): void {
    Array.from(host.querySelectorAll('button'))
      .find(item => item.textContent?.includes(label))
      ?.click();
    fixture.detectChanges();
  }
});
