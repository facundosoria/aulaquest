import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ProfileService } from '../../../profile/data-access/profile.service';
import { Verify2faPageComponent } from './verify-2fa-page.component';

function problem(slug: string, retryAfterSeconds?: number): ApiError {
  return new ApiError(
    {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: slug,
      status: 409,
      detail: '',
      instance: '',
      requestId: '',
      retryAfterSeconds,
    },
    slug as never,
  );
}

describe('Verify2faPageComponent alternate mailbox', () => {
  let fixture: ComponentFixture<Verify2faPageComponent>;
  let host: HTMLElement;
  let sendAlternateCode: ReturnType<typeof vi.fn>;
  let verify2fa: ReturnType<typeof vi.fn>;
  let toast: { error: ReturnType<typeof vi.fn>; success: ReturnType<typeof vi.fn> };
  let profile: { me: ReturnType<typeof vi.fn> };

  function create(alternateAvailable: boolean): void {
    sendAlternateCode = vi.fn(() =>
      of({ maskedEmail: 'b****@gmail.com', channel: 'SECONDARY', alternateAvailable: true }),
    );
    verify2fa = vi.fn();
    toast = { error: vi.fn(), success: vi.fn() };
    profile = { me: vi.fn() };
    TestBed.configureTestingModule({
      imports: [Verify2faPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { sendAlternateCode, verify2fa } },
        { provide: ToastService, useValue: toast },
        { provide: ProfileService, useValue: profile },
      ],
    });
    TestBed.inject(LoginFlowState).set({
      challengeId: 'c-1',
      email: 'usuario25@example.com',
      maskedEmail: 'a****@frc.utn.edu.ar',
      channel: 'INSTITUTIONAL',
      alternateAvailable,
    });
    fixture = TestBed.createComponent(Verify2faPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  const countdown = (): string =>
    host.querySelector('.countdown strong')?.textContent?.trim() ?? '';

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
  });

  it('does not call the profile and shows the mask from the backend', () => {
    create(false);
    expect(profile.me).not.toHaveBeenCalled();
    expect(host.textContent).toContain('a****@frc.utn.edu.ar');
  });

  it('sends the code to the backup from the text link and confirms it with a toast', () => {
    create(true);
    const secondary = button('enviar al secundario');
    expect(secondary).toBeTruthy();
    expect(button('Enviar al institucional')).toBeUndefined();
    secondary?.click();
    fixture.detectChanges();
    expect(sendAlternateCode).toHaveBeenCalledWith({ challengeId: 'c-1', channel: 'SECONDARY' });
    expect(toast.success).toHaveBeenCalledWith('Enviamos el código al correo secundario.');
    expect(host.textContent).toContain('b****@gmail.com');
  });

  it('replaces the mask and the channel and restarts the five minutes', () => {
    create(true);
    vi.advanceTimersByTime(60_000);
    fixture.detectChanges();
    expect(countdown()).toBe('4:00');
    button('enviar al secundario')?.click();
    fixture.detectChanges();
    expect(host.textContent).toContain('b****@gmail.com');
    expect(countdown()).toBe('5:00');
  });

  it('ignores a second tap while the first send is still going', () => {
    create(true);
    const pending = new Subject<void>();
    sendAlternateCode.mockReturnValue(pending.asObservable());
    const link = button('enviar al secundario');
    link?.click();
    fixture.detectChanges();
    expect(link?.disabled).toBe(true);
    link?.click();
    expect(sendAlternateCode).toHaveBeenCalledTimes(1);
  });

  it('says how long to wait when another code cannot be sent yet', () => {
    create(true);
    sendAlternateCode.mockReturnValue(throwError(() => problem('too-many-attempts', 30)));
    button('enviar al secundario')?.click();
    fixture.detectChanges();
    expect(host.textContent).toContain('Esperá 30 segundos');
    expect(button('enviar al secundario')?.disabled).toBe(false);
  });

  it('says the account is suspended when another code is asked for after a suspension', () => {
    create(true);
    sendAlternateCode.mockReturnValue(throwError(() => problem('account-suspended')));
    button('enviar al secundario')?.click();
    fixture.detectChanges();
    expect(host.textContent).toContain('Tu cuenta está suspendida');
    expect(host.textContent).not.toContain('No pudimos reenviar');
  });

  it('says the account is suspended when the code is refused after a suspension', () => {
    create(false);
    verify2fa.mockReturnValue(throwError(() => problem('account-suspended')));
    fixture.componentInstance.updateCode('123456');
    fixture.detectChanges();
    expect(host.textContent).toContain('Tu cuenta está suspendida');
  });

  it('sends SECONDARY again when the backup is requested once more', () => {
    create(true);
    button('enviar al secundario')?.click();
    button('enviar al secundario')?.click();
    expect(sendAlternateCode).toHaveBeenLastCalledWith({
      challengeId: 'c-1',
      channel: 'SECONDARY',
    });
  });

  it('hides the requests when alternate is not available', () => {
    create(false);
    expect(button('enviar al secundario')).toBeUndefined();
    expect(button('Enviar al institucional')).toBeUndefined();
  });

  it('shows a toast and keeps the mask when the backup is not verified', () => {
    create(true);
    sendAlternateCode.mockReturnValue(throwError(() => problem('secondary-not-verified')));
    button('enviar al secundario')?.click();
    fixture.detectChanges();
    expect(toast.error).toHaveBeenCalledWith('No hay un correo secundario verificado');
    expect(host.textContent).toContain('a****@frc.utn.edu.ar');
    expect(host.textContent).not.toContain('b****@gmail.com');
  });

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes(label),
    );
  }
});
